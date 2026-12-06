/*
 * Licensed to the Apache Software Foundation (ASF) under one or more
 * contributor license agreements.  See the NOTICE file distributed with
 * this work for additional information regarding copyright ownership.
 * The ASF licenses this file to You under the Apache License, Version 2.0
 * (the "License"); you may not use this file except in compliance with
 * the License.  You may obtain a copy of the License at
 *
 *      http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */
package org.apache.camel.impl.engine;

import java.time.Duration;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentMap;
import java.util.concurrent.ConcurrentSkipListSet;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.locks.Lock;
import java.util.concurrent.locks.ReentrantLock;

import org.apache.camel.CamelContext;
import org.apache.camel.ExtendedStartupListener;
import org.apache.camel.FailedToStartRouteException;
import org.apache.camel.NamedNode;
import org.apache.camel.NonManagedService;
import org.apache.camel.Route;
import org.apache.camel.RuntimeCamelException;
import org.apache.camel.ServiceStatus;
import org.apache.camel.StartupSummaryLevel;
import org.apache.camel.spi.HasId;
import org.apache.camel.spi.RouteController;
import org.apache.camel.spi.RouteError;
import org.apache.camel.spi.RoutePolicy;
import org.apache.camel.spi.RoutePolicyFactory;
import org.apache.camel.spi.SupervisingRouteController;
import org.apache.camel.support.EventHelper;
import org.apache.camel.support.PatternHelper;
import org.apache.camel.support.PluginHelper;
import org.apache.camel.support.RoutePolicySupport;
import org.apache.camel.support.service.ServiceHelper;
import org.apache.camel.util.ObjectHelper;
import org.apache.camel.util.URISupport;
import org.apache.camel.util.backoff.BackOff;
import org.apache.camel.util.backoff.BackOffTimer;
import org.apache.camel.util.function.ThrowingConsumer;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * A supervising capable {@link RouteController} that delays the startup of the routes after the camel context startup
 * and takes control of starting the routes in a safe manner. This controller is able to retry starting failing routes,
 * and have various options to configure settings for backoff between restarting routes.
 * <p>
 * When a route has been successfully started, then this supervising controller will no longer manage the route and
 * afterward the route is managed by the default route controller. The supervising capabilities are designed to only be
 * in use during the startup of the application.
 *
 * @see DefaultRouteController
 */
public class DefaultSupervisingRouteController extends DefaultRouteController implements SupervisingRouteController {

    private static final Logger LOG = LoggerFactory.getLogger(DefaultSupervisingRouteController.class);
    private final Lock lock;
    private final AtomicBoolean contextStarted;
    private final AtomicInteger routeCount;
    private final Set<RouteHolder> routes;
    private final Set<String> nonSupervisedRoutes;
    private final RouteManager routeManager;
    private volatile CamelContextStartupListener listener;
    private volatile boolean startingRoutes = true; // state during starting routes on bootstrap
    private volatile boolean reloadingRoutes;
    private volatile BackOffTimer timer;
    private volatile ScheduledExecutorService executorService;
    private volatile BackOff backOff;
    private String includeRoutes;
    private String excludeRoutes;
    private int threadPoolSize = 1;
    private long initialDelay;
    private long backOffDelay = 2000;
    private long backOffMaxDelay;
    private long backOffMaxElapsedTime;
    private long backOffMaxAttempts;
    private double backOffMultiplier = 1.0d;
    private boolean unhealthyOnExhausted = true;
    private boolean unhealthyOnRestarting = true;

    public DefaultSupervisingRouteController() {
        this.lock = new ReentrantLock();
        this.contextStarted = new AtomicBoolean();
        this.routeCount = new AtomicInteger();
        // other threads (JMX, the developer console, a route reload, a start or stop of a route) read these sets
        // without a lock while routes are added and removed at runtime: concurrent sets, ordered as before (startup
        // order, then the order of initialization)
        this.routes = new ConcurrentSkipListSet<>();
        this.nonSupervisedRoutes = ConcurrentHashMap.newKeySet();
        this.routeManager = new RouteManager();
    }

    @Override
    public void startRoutes(boolean reloaded) {
        reloadingRoutes = reloaded;
        try {
            startNonSupervisedRoutes();
            startSupervisedRoutes();
        } finally {
            reloadingRoutes = false;
        }
    }

    // *********************************
    // Properties
    // *********************************

    public String getIncludeRoutes() {
        return includeRoutes;
    }

    public void setIncludeRoutes(String includeRoutes) {
        this.includeRoutes = includeRoutes;
    }

    public String getExcludeRoutes() {
        return excludeRoutes;
    }

    public void setExcludeRoutes(String excludeRoutes) {
        this.excludeRoutes = excludeRoutes;
    }

    public int getThreadPoolSize() {
        return threadPoolSize;
    }

    public void setThreadPoolSize(int threadPoolSize) {
        this.threadPoolSize = threadPoolSize;
    }

    public long getInitialDelay() {
        return initialDelay;
    }

    public void setInitialDelay(long initialDelay) {
        this.initialDelay = initialDelay;
    }

    public long getBackOffDelay() {
        return backOffDelay;
    }

    public void setBackOffDelay(long backOffDelay) {
        this.backOffDelay = backOffDelay;
    }

    public long getBackOffMaxDelay() {
        return backOffMaxDelay;
    }

    public void setBackOffMaxDelay(long backOffMaxDelay) {
        this.backOffMaxDelay = backOffMaxDelay;
    }

    public long getBackOffMaxElapsedTime() {
        return backOffMaxElapsedTime;
    }

    public void setBackOffMaxElapsedTime(long backOffMaxElapsedTime) {
        this.backOffMaxElapsedTime = backOffMaxElapsedTime;
    }

    public long getBackOffMaxAttempts() {
        return backOffMaxAttempts;
    }

    public void setBackOffMaxAttempts(long backOffMaxAttempts) {
        this.backOffMaxAttempts = backOffMaxAttempts;
    }

    public double getBackOffMultiplier() {
        return backOffMultiplier;
    }

    public void setBackOffMultiplier(double backOffMultiplier) {
        this.backOffMultiplier = backOffMultiplier;
    }

    public boolean isUnhealthyOnExhausted() {
        return unhealthyOnExhausted;
    }

    public void setUnhealthyOnExhausted(boolean unhealthyOnExhausted) {
        this.unhealthyOnExhausted = unhealthyOnExhausted;
    }

    public boolean isUnhealthyOnRestarting() {
        return unhealthyOnRestarting;
    }

    public void setUnhealthyOnRestarting(boolean unhealthyOnRestarting) {
        this.unhealthyOnRestarting = unhealthyOnRestarting;
    }

    protected BackOff getBackOff(String id) {
        // currently all routes use the same backoff
        return backOff;
    }

    // *********************************
    // Lifecycle
    // *********************************

    @Override
    protected void doInit() throws Exception {
        this.listener = new CamelContextStartupListener();

        // prevent routes from automatic being started by default
        CamelContext context = getCamelContext();
        context.setAutoStartup(false);
        // use route policy to supervise the routes
        context.addRoutePolicyFactory(new ManagedRoutePolicyFactory());
        // use startup listener to hook into camel context to let this begin supervising routes after context is started
        context.addStartupListener(this.listener);
    }

    @Override
    protected void doStart() throws Exception {
        CamelContext context = getCamelContext();

        if (threadPoolSize == 1) {
            executorService
                    = context.getExecutorServiceManager().newSingleThreadScheduledExecutor(this, "SupervisingRouteController");
        } else {
            executorService = context.getExecutorServiceManager().newScheduledThreadPool(this, "SupervisingRouteController",
                    threadPoolSize);
        }
        backOff = new BackOff(
                Duration.ofMillis(backOffDelay),
                backOffMaxDelay > 0 ? Duration.ofMillis(backOffMaxDelay) : null,
                backOffMaxElapsedTime > 0 ? Duration.ofMillis(backOffMaxElapsedTime) : null,
                backOffMaxAttempts > 0 ? backOffMaxAttempts : Long.MAX_VALUE,
                backOffMultiplier, false);

        timer = PluginHelper.getBackOffTimerFactory(context.getCamelContextExtension())
                .newBackOffTimer("SupervisingRouteController", executorService);
        ServiceHelper.startService(timer);
    }

    @Override
    protected void doStop() throws Exception {
        if (getCamelContext() != null) {
            getCamelContext().getExecutorServiceManager().shutdown(executorService);
        }
        executorService = null;
        ServiceHelper.stopService(timer);
    }

    // *********************************
    // Route management
    // *********************************

    /**
     * The lock of this controller (for tests).
     */
    Lock getLock() {
        return lock;
    }

    @Override
    public boolean hasUnhealthyRoutes() {
        boolean answer = startingRoutes;

        // if we have started the routes first time, but some failed and are scheduled for restart
        // then we may report as still starting routes if we should be unhealthy on restarting
        if (!answer && isUnhealthyOnRestarting()) {
            // mark as still starting routes if we have routes to restart
            answer = !routeManager.routes.isEmpty();
        }
        if (!answer && isUnhealthyOnExhausted()) {
            // mark as still starting routes if we have exhausted routes that should be unhealthy
            answer = !routeManager.exhausted.isEmpty();
        }
        return answer;
    }

    @Override
    public boolean isStartingRoutes() {
        return startingRoutes;
    }

    @Override
    public void startRoute(String routeId) throws Exception {
        final Optional<RouteHolder> route = routes.stream().filter(r -> r.getId().equals(routeId)).findFirst();

        if (route.isEmpty()) {
            // This route is unknown to this controller, apply default behaviour
            // from super class.
            super.startRoute(routeId);
        } else {
            doStartRoute(route.get(), true, r -> super.startRoute(routeId));
        }
    }

    @Override
    public void stopRoute(String routeId) throws Exception {
        final Optional<RouteHolder> route = routes.stream().filter(r -> r.getId().equals(routeId)).findFirst();

        if (route.isEmpty()) {
            // This route is unknown to this controller, apply default behaviour
            // from super class.
            super.stopRoute(routeId);
        } else {
            doStopRoute(route.get(), true, r -> super.stopRoute(routeId));
        }
    }

    @Override
    public void stopRoute(String routeId, Throwable cause) throws Exception {
        final Optional<RouteHolder> route = routes.stream().filter(r -> r.getId().equals(routeId)).findFirst();

        if (route.isEmpty()) {
            // This route is unknown to this controller, apply default behaviour
            // from super class.
            super.stopRoute(routeId, cause);
        } else {
            doStopRoute(route.get(), true, r -> super.stopRoute(routeId, cause));
        }
    }

    @Override
    public void stopRoute(String routeId, long timeout, TimeUnit timeUnit) throws Exception {
        final Optional<RouteHolder> route = routes.stream().filter(r -> r.getId().equals(routeId)).findFirst();

        if (route.isEmpty()) {
            // This route is unknown to this controller, apply default behaviour
            // from super class.
            super.stopRoute(routeId, timeout, timeUnit);
        } else {
            doStopRoute(route.get(), true, r -> super.stopRoute(r.getId(), timeout, timeUnit));
        }
    }

    @Override
    public boolean stopRoute(String routeId, long timeout, TimeUnit timeUnit, boolean abortAfterTimeout) throws Exception {
        final Optional<RouteHolder> route = routes.stream().filter(r -> r.getId().equals(routeId)).findFirst();

        if (!route.isPresent()) {
            // This route is unknown to this controller, apply default behaviour
            // from super class.
            return super.stopRoute(routeId, timeout, timeUnit, abortAfterTimeout);
        } else {
            final AtomicBoolean result = new AtomicBoolean();

            doStopRoute(route.get(), true, r -> result.set(super.stopRoute(r.getId(), timeout, timeUnit, abortAfterTimeout)));
            return result.get();
        }
    }

    @Override
    public void suspendRoute(String routeId) throws Exception {
        final Optional<RouteHolder> route = routes.stream().filter(r -> r.getId().equals(routeId)).findFirst();

        if (route.isEmpty()) {
            // This route is unknown to this controller, apply default behaviour
            // from super class.
            super.suspendRoute(routeId);
        } else {
            doStopRoute(route.get(), true, r -> super.suspendRoute(r.getId()));
        }
    }

    @Override
    public void suspendRoute(String routeId, long timeout, TimeUnit timeUnit) throws Exception {
        final Optional<RouteHolder> route = routes.stream().filter(r -> r.getId().equals(routeId)).findFirst();

        if (route.isEmpty()) {
            // This route is unknown to this controller, apply default behaviour
            // from super class.
            super.suspendRoute(routeId, timeout, timeUnit);
        } else {
            doStopRoute(route.get(), true, r -> super.suspendRoute(r.getId(), timeout, timeUnit));
        }
    }

    @Override
    public void resumeRoute(String routeId) throws Exception {
        final Optional<RouteHolder> route = routes.stream().filter(r -> r.getId().equals(routeId)).findFirst();

        if (route.isEmpty()) {
            // This route is unknown to this controller, apply default behaviour
            // from super class.
            super.resumeRoute(routeId);
        } else {
            doStartRoute(route.get(), true, r -> super.startRoute(routeId));
        }
    }

    @Override
    public void startRouteGroup(String routeGroup) throws Exception {
        lock.lock();
        try {
            List<RouteHolder> group = routesOfGroup(routeGroup);
            for (RouteHolder route : group) {
                // as startRoute: the controller takes care that the route is started, and the manual start cancels a
                // restart task (and clears an exhausted state)
                route.get().setRouteController(this);
                routeManager.release(route);
            }
            try {
                super.startRouteGroup(routeGroup);
            } catch (Exception e) {
                // as startRoute: the routes of the group that did not start are moved to the controller supervision,
                // so they get (eventually) restarted
                for (RouteHolder route : group) {
                    if (route.getStatus().isStopped()) {
                        LOG.debug("Route {} of route group {} failed to start and is moved to the controller supervision",
                                route.getId(), routeGroup);
                        EventHelper.notifyRouteRestartingFailure(getCamelContext(), route.get(), 0, e, false);
                        routeManager.start(route);
                    }
                }
                throw e;
            }
        } finally {
            lock.unlock();
        }
    }

    @Override
    public void stopRouteGroup(String routeGroup) throws Exception {
        lock.lock();
        try {
            for (RouteHolder route : routesOfGroup(routeGroup)) {
                // as stopRoute: a route stopped manually is no longer started by its restart task
                routeManager.release(route);
                route.get().setRouteController(null);
            }
            super.stopRouteGroup(routeGroup);
        } finally {
            lock.unlock();
        }
    }

    private List<RouteHolder> routesOfGroup(String routeGroup) {
        return routes.stream().filter(r -> routeGroup.equals(r.get().getGroup())).toList();
    }

    @Override
    public Collection<Route> getControlledRoutes() {
        return routes.stream()
                .map(RouteHolder::get)
                .toList();
    }

    @Override
    public Collection<Route> getRestartingRoutes() {
        return routeManager.routes.keySet().stream()
                .map(RouteHolder::get)
                .toList();
    }

    @Override
    public Collection<Route> getExhaustedRoutes() {
        return routeManager.exhausted.keySet().stream()
                .map(RouteHolder::get)
                .toList();
    }

    @Override
    public Set<String> getNonControlledRouteIds() {
        return Collections.unmodifiableSet(nonSupervisedRoutes);
    }

    @Override
    public BackOffTimer.Task getRestartingRouteState(String routeId) {
        return routeManager.getBackOffContext(routeId).orElse(null);
    }

    @Override
    public Throwable getRestartException(String routeId) {
        return routeManager.exceptions.get(routeId);
    }

    // *********************************
    // Helpers
    // *********************************

    private void doStopRoute(RouteHolder route, boolean checker, ThrowingConsumer<RouteHolder, Exception> consumer)
            throws Exception {
        lock.lock();
        try {
            if (checker) {
                // remove it from checked routes so the route don't get started
                // by the routes manager task as a manual operation on the routes
                // indicates that the route is then managed manually
                routeManager.release(route);
            }

            LOG.debug("Route {} has been requested to stop", route.getId());

            // Mark the route as un-managed
            route.get().setRouteController(null);

            consumer.accept(route);
        } finally {
            lock.unlock();
        }
    }

    private void doStartRoute(RouteHolder route, boolean checker, ThrowingConsumer<RouteHolder, Exception> consumer)
            throws Exception {
        lock.lock();
        try {
            // If a manual start is triggered, then the controller should take
            // care that the route is started
            route.get().setRouteController(this);

            try {
                if (checker) {
                    // remove it from checked routes as a manual start may trigger
                    // a new back off task if start fails
                    routeManager.release(route);
                }

                consumer.accept(route);
            } catch (VirtualMachineError e) {
                // VirtualMachineError must not be treated as a failed attempt — rethrow immediately
                throw e;
            } catch (Exception | Error e) {
                if (checker) {
                    // first attempt (starting, not restarting): place the route under supervision so it
                    // is eventually restarted. For an Error (e.g. ExceptionInInitializerError), the
                    // consumer was left in STARTING state by BaseService.start() (which only catches
                    // Exception), so stop it here to reset it to STOPPED; the next attempt must call
                    // doStart() again.
                    if (e instanceof Error) {
                        try {
                            ServiceHelper.stopService(route.get().getConsumer());
                        } catch (Exception stopEx) {
                            logger.debug("Error stopping consumer after failed start attempt for route {}: {}",
                                    route.getId(), stopEx.getMessage(), stopEx);
                        }
                    }
                    EventHelper.notifyRouteRestartingFailure(getCamelContext(), route.get(), 0, e, false);
                    routeManager.start(route);
                }

                throw e;
            }
        } finally {
            lock.unlock();
        }
    }

    private void startNonSupervisedRoutes() {
        if (!isRunAllowed()) {
            return;
        }

        final List<String> routeList;

        lock.lock();
        try {
            routeList = routes.stream()
                    .filter(r -> r.getStatus() == ServiceStatus.Stopped)
                    .filter(r -> !isSupervised(r.route))
                    .map(RouteHolder::getId)
                    .toList();
        } finally {
            lock.unlock();
        }

        for (String route : routeList) {
            try {
                // let non supervising controller start the route by calling super
                LOG.debug("Starting non-supervised route {}", route);
                super.startRoute(route);
            } catch (Exception e) {
                throw new FailedToStartRouteException(route, e.getMessage(), e);
            }
        }
    }

    private void startSupervisedRoutes() {
        try {
            doStartSupervisedRoutes();
        } finally {
            startingRoutes = false;
        }
    }

    private void doStartSupervisedRoutes() {
        if (!isRunAllowed()) {
            return;
        }

        final List<String> routeList;

        lock.lock();
        try {
            routeList = routes.stream()
                    .filter(r -> r.getStatus() == ServiceStatus.Stopped)
                    .filter(r -> isSupervised(r.route))
                    .map(RouteHolder::getId)
                    .toList();
        } finally {
            lock.unlock();
        }

        LOG.debug("Starting {} supervised routes", routeList.size());
        for (String route : routeList) {
            try {
                startRoute(route);
            } catch (VirtualMachineError e) {
                // VirtualMachineError must not be swallowed — rethrow immediately
                throw e;
            } catch (Exception e) {
                // ignored, exception handled by startRoute
            } catch (Error e) {
                // non-VirtualMachineError (e.g. ExceptionInInitializerError): treated as a failed start by
                // doStartRoute(), which creates a back-off task; subsequent routes are still attempted
            }
        }

        // reloading routes has its own summary
        if (!reloadingRoutes && getCamelContext().getStartupSummaryLevel() != StartupSummaryLevel.Off
                && getCamelContext().getStartupSummaryLevel() != StartupSummaryLevel.Oneline) {
            // log after first round of attempts (some routes may be scheduled for restart)
            logRouteStartupSummary();
        }

        // signal that routes have been started so other services can react
        EventHelper.notifyCamelContextRoutesStarted(getCamelContext());
    }

    private void logRouteStartupSummary() {
        int started = 0;
        int total = 0;
        int restarting = 0;
        int exhausted = 0;
        List<String> lines = new ArrayList<>();
        List<String> configs = new ArrayList<>();
        for (RouteHolder route : routes) {
            String id = route.getId();
            String status = getRouteStatus(id).name();
            if (ServiceStatus.Started.name().equals(status)) {
                // only include started routes as we pickup restarting/exhausted in the following
                total++;
                started++;
                // use basic endpoint uri to not log verbose details or potential sensitive data
                String uri = route.get().getEndpoint().getEndpointBaseUri();
                uri = URISupport.sanitizeUri(uri);
                lines.add(String.format("    %s %s (%s)", status, id, uri));
                String cid = route.get().getConfigurationId();
                if (cid != null) {
                    configs.add(String.format("    %s (%s)", id, cid));
                }
            }
        }
        for (RouteHolder route : routeManager.routes.keySet()) {
            total++;
            restarting++;
            String id = route.getId();
            String status = "Restarting";
            // use basic endpoint uri to not log verbose details or potential sensitive data
            String uri = route.get().getEndpoint().getEndpointBaseUri();
            uri = URISupport.sanitizeUri(uri);
            BackOff backOff = getBackOff(id);
            lines.add(String.format("    %s %s (%s) with %s", status, id, uri, backOff));
            String cid = route.get().getConfigurationId();
            if (cid != null) {
                configs.add(String.format("    %s (%s)", id, cid));
            }
        }
        for (RouteHolder route : routeManager.exhausted.keySet()) {
            total++;
            exhausted++;
            String id = route.getId();
            String status = "Exhausted";
            // use basic endpoint uri to not log verbose details or potential sensitive data
            String uri = route.get().getEndpoint().getEndpointBaseUri();
            uri = URISupport.sanitizeUri(uri);
            lines.add(String.format("    %s %s (%s)", status, id, uri));
            String cid = route.get().getConfigurationId();
            if (cid != null) {
                configs.add(String.format("    %s (%s)", id, cid));
            }
        }

        if (restarting == 0 && exhausted == 0) {
            LOG.info("Routes startup (total:{} started:{})", total, started);
        } else {
            LOG.info("Routes startup (total:{} started:{} restarting:{} exhausted:{})", total, started, restarting,
                    exhausted);
        }
        if (getCamelContext().getStartupSummaryLevel() == StartupSummaryLevel.Default
                || getCamelContext().getStartupSummaryLevel() == StartupSummaryLevel.Verbose) {
            for (String line : lines) {
                LOG.info(line);
            }
            if (getCamelContext().getStartupSummaryLevel() == StartupSummaryLevel.Verbose) {
                LOG.info("Routes configuration:");
                for (String line : configs) {
                    LOG.info(line);
                }
            }
        }
    }

    private boolean isSupervised(Route route) {
        return !nonSupervisedRoutes.contains(route.getId());
    }

    // *********************************
    // RouteChecker
    // *********************************

    private class RouteManager {
        private final Logger logger;
        private final ConcurrentMap<RouteHolder, BackOffTimer.Task> routes;
        private final ConcurrentMap<RouteHolder, BackOffTimer.Task> exhausted;
        private final ConcurrentMap<String, Throwable> exceptions;

        RouteManager() {
            this.logger = LoggerFactory.getLogger(RouteManager.class);
            this.routes = new ConcurrentHashMap<>();
            this.exhausted = new ConcurrentHashMap<>();
            this.exceptions = new ConcurrentHashMap<>();
        }

        void start(RouteHolder route) {
            route.get().setRouteController(DefaultSupervisingRouteController.this);

            routes.computeIfAbsent(
                    route,
                    r -> {
                        BackOff backOff = getBackOff(r.getId());

                        logger.debug("Supervising route: {} with back-off: {}", r.getId(), backOff);

                        BackOffTimer.Task task = timer.schedule(backOff, context -> {
                            final BackOffTimer.Task state = getBackOffContext(r.getId()).orElse(null);
                            long attempt = state != null ? state.getCurrentAttempts() : 0;

                            if (!getCamelContext().isRunAllowed()) {
                                // Camel is shutting down so do not attempt to start route
                                logger.info("Restarting route: {} attempt: {} is cancelled due CamelContext is shutting down",
                                        r.getId(), attempt);
                                return true;
                            }

                            try {
                                logger.info("Restarting route: {} attempt: {}", r.getId(), attempt);
                                EventHelper.notifyRouteRestarting(getCamelContext(), r.get(), attempt);
                                lock.lock();
                                try {
                                    // the route may have been stopped or started manually (which cancels this task),
                                    // or Camel may be stopping, while this attempt waited for the lock
                                    if (routes.get(r) != context || context.getStatus() != BackOffTimer.Task.Status.Active
                                            || !getCamelContext().isRunAllowed()) {
                                        logger.info("Restarting route: {} attempt: {} is cancelled", r.getId(), attempt);
                                        return false;
                                    }
                                    doStartRoute(r, false,
                                            rx -> DefaultSupervisingRouteController.super.startRoute(rx.getId()));
                                } finally {
                                    lock.unlock();
                                }
                                logger.info("Route: {} started after {} attempts", r.getId(), attempt);
                                return false;
                            } catch (VirtualMachineError e) {
                                // VirtualMachineError must not be treated as a failed attempt — rethrow immediately
                                throw e;
                            } catch (Throwable e) {
                                // For a non-VirtualMachineError Error (e.g. ExceptionInInitializerError), BaseService.start()
                                // leaves the consumer in STARTING state (it only catches Exception). Stop the consumer now
                                // so the next attempt finds it STOPPED and calls doStart() again.
                                if (e instanceof Error) {
                                    try {
                                        ServiceHelper.stopService(r.get().getConsumer());
                                    } catch (Exception stopEx) {
                                        logger.debug("Error stopping consumer after failed restart attempt for route {}: {}",
                                                r.getId(), stopEx.getMessage(), stopEx);
                                    }
                                }
                                exceptions.put(r.getId(), e);
                                String cause = e.getClass().getName() + ": " + e.getMessage();
                                logger.info("Failed restarting route: {} attempt: {} due: {} (stacktrace in debug log level)",
                                        r.getId(), attempt, cause);
                                logger.debug("    Error restarting route caused by: {}", e.getMessage(), e);
                                EventHelper.notifyRouteRestartingFailure(getCamelContext(), r.get(), attempt, e, false);
                                return true;
                            }
                        });

                        task.whenComplete((backOffTask, throwable) -> {
                            // an exhausted restart task moves the route out of the supervisor control. Take the lock
                            // only for that: a cancelled task completes in the thread that cancels it, which may hold
                            // the route lock of the CamelContext (removeRoute), and must not wait for this lock then.
                            if (isExhaustedRestartTask(r, task, backOffTask)) {
                                lock.lock();
                                try {
                                    final ServiceStatus status = route.getStatus();
                                    final boolean stopped = status.isStopped() || status.isStopping();

                                    // check again, as a manual stop or start may have released the route meanwhile
                                    if (stopped && isExhaustedRestartTask(r, task, backOffTask)) {
                                        long attempts = backOffTask.getCurrentAttempts() - 1;
                                        LOG.warn(
                                                "Restarting route: {} is exhausted after {} attempts. No more attempts will be made"
                                                 + " and the route is no longer supervised by this route controller and remains as stopped.",
                                                route.getId(), attempts);
                                        r.get().setRouteController(null);
                                        // remember exhausted routes
                                        routeManager.exhausted.put(r, task);

                                        if (!isControlled(r)) {
                                            // the route was removed after the check above: removeRoute releases the
                                            // route without the lock of this controller (see onRemove), and nothing
                                            // would take the removed route out of exhausted again
                                            routeManager.exhausted.remove(r, task);
                                        } else {
                                            // store as last error on route as it was exhausted
                                            Throwable t = getRestartException(route.getId());
                                            EventHelper.notifyRouteRestartingFailure(getCamelContext(), r.get(), attempts, t,
                                                    true);

                                            if (unhealthyOnExhausted) {
                                                // store as last error on route as it was exhausted
                                                if (t != null) {
                                                    DefaultRouteError.set(getCamelContext(), r.getId(), RouteError.Phase.START,
                                                            t, true);
                                                }
                                            }
                                        }
                                    }
                                } finally {
                                    lock.unlock();
                                }
                            }

                            if (backOffTask != null && backOffTask.getStatus() == BackOffTimer.Task.Status.Failed) {
                                // the restart task failed (for example a VirtualMachineError
                                // or the scheduler rejecting a new attempt);
                                // log it at ERROR so the failure is visible (the route remains stopped)
                                LOG.error(
                                        "Route: {} restart task aborted due to an unrecoverable error. The route remains stopped.",
                                        route.getId(), throwable);
                            }

                            // a cancelled task completes again when its running attempt ends, and by then the route
                            // may have a new restart task, which must not be removed
                            routes.remove(r, task);
                        });

                        return task;
                    });

            if (!isControlled(route)) {
                // the route was removed meanwhile (a failed start releases the route lock of the CamelContext before
                // it gets here, and removeRoute releases the route without the lock of this controller, see onRemove):
                // do not leave a restart task for a removed route
                release(route);
            }
        }

        /**
         * Whether the route is still controlled by this controller, that is not removed. ManagedRoutePolicy.onRemove
         * removes the route from the controlled routes before it releases it (without the lock of this controller), so
         * a restart task or an exhausted entry added before this check returns false is removed by that release.
         */
        private boolean isControlled(RouteHolder route) {
            return DefaultSupervisingRouteController.this.routes.contains(route);
        }

        /**
         * Whether the task is exhausted and is still the restart task of the route (release() removes the task before
         * it cancels it).
         */
        private boolean isExhaustedRestartTask(RouteHolder route, BackOffTimer.Task task, BackOffTimer.Task backOffTask) {
            return backOffTask != null && backOffTask.getStatus() == BackOffTimer.Task.Status.Exhausted
                    && routes.get(route) == task;
        }

        boolean release(RouteHolder route) {
            exceptions.remove(route.getId());
            // the route is now managed manually, so it is no longer exhausted (and unhealthy) if it was
            exhausted.remove(route);
            BackOffTimer.Task task = routes.remove(route);
            if (task != null) {
                LOG.debug("Cancelling restart task for route: {}", route.getId());
                task.cancel();
            }

            return task != null;
        }

        public Optional<BackOffTimer.Task> getBackOffContext(String id) {
            Optional<BackOffTimer.Task> answer = routes.entrySet().stream()
                    .filter(e -> ObjectHelper.equal(e.getKey().getId(), id))
                    .findFirst()
                    .map(Map.Entry::getValue);
            if (!answer.isPresent()) {
                answer = exhausted.entrySet().stream()
                        .filter(e -> ObjectHelper.equal(e.getKey().getId(), id))
                        .findFirst()
                        .map(Map.Entry::getValue);
            }
            return answer;
        }
    }

    // *********************************
    //
    // *********************************

    private static class RouteHolder implements HasId, Comparable<RouteHolder> {
        private final int order;
        private final Route route;

        RouteHolder(Route route, int order) {
            this.route = route;
            this.order = order;
        }

        @Override
        public String getId() {
            return this.route.getId();
        }

        public Route get() {
            return this.route;
        }

        public ServiceStatus getStatus() {
            return route.getCamelContext().getRouteController().getRouteStatus(getId());
        }

        int getInitializationOrder() {
            return order;
        }

        public int getStartupOrder() {
            Integer order = route.getStartupOrder();
            if (order == null) {
                order = Integer.MAX_VALUE;
            }

            return order;
        }

        @Override
        public int compareTo(RouteHolder o) {
            int answer = Integer.compare(getStartupOrder(), o.getStartupOrder());
            if (answer == 0) {
                answer = Integer.compare(getInitializationOrder(), o.getInitializationOrder());
            }

            return answer;
        }

        @Override
        public boolean equals(Object o) {
            if (this == o) {
                return true;
            }
            if (o == null || getClass() != o.getClass()) {
                return false;
            }

            return this.route.equals(((RouteHolder) o).route);
        }

        @Override
        public int hashCode() {
            return route.hashCode();
        }
    }

    // *********************************
    // Policies
    // *********************************

    private class ManagedRoutePolicyFactory implements RoutePolicyFactory {
        private final RoutePolicy policy = new ManagedRoutePolicy();

        @Override
        public RoutePolicy createRoutePolicy(CamelContext camelContext, String routeId, NamedNode route) {
            return policy;
        }
    }

    private class ManagedRoutePolicy extends RoutePolicySupport implements NonManagedService {

        // we dont want this policy to be registered in JMX

        private void startRoute(RouteHolder holder) {
            try {
                DefaultSupervisingRouteController.this.doStartRoute(
                        holder,
                        true,
                        r -> DefaultSupervisingRouteController.super.startRoute(r.getId()));
            } catch (Exception e) {
                throw new RuntimeCamelException(e);
            }
        }

        @Override
        public void onInit(Route route) {
            if (!route.isAutoStartup()) {
                LOG.info("Route: {} will not be supervised (Reason: has explicit auto-startup flag set to false)",
                        route.getId());
                return;
            }

            // exclude takes precedence
            if (excludeRoutes != null) {
                for (String part : excludeRoutes.split(",")) {
                    String id = route.getRouteId();
                    String uri = route.getEndpoint().getEndpointUri();
                    boolean exclude = PatternHelper.matchPattern(id, part) || PatternHelper.matchPattern(uri, part);
                    if (exclude) {
                        LOG.debug("Route: {} excluded from being supervised", route.getId());
                        RouteHolder holder = new RouteHolder(route, routeCount.incrementAndGet());
                        if (routes.add(holder)) {
                            nonSupervisedRoutes.add(route.getId());
                            holder.get().setRouteController(DefaultSupervisingRouteController.this);
                            // this route should be started
                            holder.get().setAutoStartup(true);
                        }
                        return;
                    }
                }
            }
            if (includeRoutes != null) {
                boolean include = false;
                for (String part : includeRoutes.split(",")) {
                    String id = route.getRouteId();
                    String uri = route.getEndpoint().getEndpointUri();
                    include = PatternHelper.matchPattern(id, part) || PatternHelper.matchPattern(uri, part);
                    if (include) {
                        break;
                    }
                }
                if (!include) {
                    LOG.debug("Route: {} excluded from being supervised", route.getId());
                    RouteHolder holder = new RouteHolder(route, routeCount.incrementAndGet());
                    if (routes.add(holder)) {
                        nonSupervisedRoutes.add(route.getId());
                        holder.get().setRouteController(DefaultSupervisingRouteController.this);
                        // this route should be started
                        holder.get().setAutoStartup(true);
                    }
                    return;
                }
            }

            RouteHolder holder = new RouteHolder(route, routeCount.incrementAndGet());
            if (routes.add(holder)) {
                holder.get().setRouteController(DefaultSupervisingRouteController.this);
                holder.get().setAutoStartup(false);
                holder.get().getProperties().put(Route.SUPERVISED, true); // mark route as being supervised

                if (contextStarted.get()) {
                    LOG.debug("Context is already started: attempt to start route {}", route.getId());

                    // Eventually delay the startup of the route a later time
                    if (initialDelay > 0) {
                        LOG.debug("Route {} will be started in {} millis", holder.getId(), initialDelay);
                        executorService.schedule(() -> startRoute(holder), initialDelay, TimeUnit.MILLISECONDS);
                    } else {
                        startRoute(holder);
                    }
                } else {
                    LOG.debug("CamelContext is not yet started. Deferring staring route: {}", holder.getId());
                }
            }
        }

        @Override
        public void onRemove(Route route) {
            // this is the lock of the policy, not the lock of the controller: removeRoute holds the route lock of the
            // CamelContext here, and a manual start or stop holds the lock of the controller while it waits for the
            // route lock, so taking the lock of the controller here could deadlock. The route manager checks that a
            // route is still controlled (isControlled) after it adds a restart task or an exhausted entry, and the route
            // is removed from the controlled routes before it is released, so the release or that check catches it.
            lock.lock();
            try {
                routes.removeIf(
                        r -> ObjectHelper.equal(r.get(), route) || ObjectHelper.equal(r.getId(), route.getId()));
                nonSupervisedRoutes.remove(route.getId());
                // a removed route is no longer restarting or exhausted (and unhealthy)
                routeManager.release(new RouteHolder(route, 0));
            } finally {
                lock.unlock();
            }
        }

    }

    private class CamelContextStartupListener implements ExtendedStartupListener {

        @Override
        public void onCamelContextStarting(CamelContext context, boolean alreadyStarted) throws Exception {
            // noop
        }

        @Override
        public void onCamelContextStarted(CamelContext context, boolean alreadyStarted) throws Exception {
            // noop
        }

        @Override
        public void onCamelContextFullyStarted(CamelContext context, boolean alreadyStarted) throws Exception {
            if (alreadyStarted) {
                // Invoke it only if the context was already started as this
                // method is not invoked at last event as documented but after
                // routes warm-up so this is useful for routes deployed after
                // the camel context has been started-up. For standard routes
                // configuration the notification of the camel context started
                // is provided by EventNotifier.
                //
                // We should check why this callback is not invoked at latest
                // stage, or maybe rename it as it is misleading and provide a
                // better alternative for intercept camel events.
                onCamelContextStarted();
            }
        }

        private void onCamelContextStarted() throws Exception {
            // Start managing the routes only when the camel context is started
            // so start/stop of managed routes do not clash with CamelContext
            // startup
            if (contextStarted.compareAndSet(false, true)) {
                // start non supervised routes first as if they fail then
                // camel context fails to start which is the behaviour of non-supervised routes
                startNonSupervisedRoutes();

                // Eventually delay the startup of the routes a later time
                if (initialDelay > 0) {
                    LOG.debug("Supervised routes will be started in {} millis", initialDelay);
                    executorService.schedule(DefaultSupervisingRouteController.this::startSupervisedRoutes, initialDelay,
                            TimeUnit.MILLISECONDS);
                } else {
                    startSupervisedRoutes();
                }
            }
        }
    }

}
