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
package org.apache.camel.throttling;

import java.util.LinkedHashSet;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.locks.Lock;
import java.util.concurrent.locks.ReentrantLock;

import org.apache.camel.CamelContext;
import org.apache.camel.CamelContextAware;
import org.apache.camel.Consumer;
import org.apache.camel.Exchange;
import org.apache.camel.LoggingLevel;
import org.apache.camel.NonManagedService;
import org.apache.camel.Route;
import org.apache.camel.StatefulService;
import org.apache.camel.spi.CamelEvent;
import org.apache.camel.spi.CamelEvent.ExchangeCompletedEvent;
import org.apache.camel.spi.CamelEvent.ExchangeEvent;
import org.apache.camel.spi.CamelEvent.ExchangeFailedEvent;
import org.apache.camel.spi.CamelLogger;
import org.apache.camel.spi.Configurer;
import org.apache.camel.spi.Metadata;
import org.apache.camel.support.EventNotifierSupport;
import org.apache.camel.support.RoutePolicySupport;
import org.apache.camel.support.service.ServiceHelper;
import org.apache.camel.util.ObjectHelper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * A throttle based {@link org.apache.camel.spi.RoutePolicy} which is capable of dynamic throttling a route based on
 * number of current inflight exchanges.
 * <p>
 * This implementation supports two scopes {@link ThrottlingScope#Context} and {@link ThrottlingScope#Route} (is
 * default). If context scope is selected then this implementation will use a {@link org.apache.camel.spi.EventNotifier}
 * to listen for events when {@link Exchange}s are done, and trigger the
 * {@link #throttle(org.apache.camel.Route, org.apache.camel.Exchange)} method. If the route scope is selected then
 * <b>no</b> {@link org.apache.camel.spi.EventNotifier} is in use, as there is already a
 * {@link org.apache.camel.spi.Synchronization} callback on the current {@link Exchange} which triggers the
 * {@link #throttle(org.apache.camel.Route, org.apache.camel.Exchange)} when the current {@link Exchange} is done.
 */
@Metadata(label = "bean",
          description = "Throttles a route by suspending its consumer when the number of in-flight exchanges exceeds"
                        + " maxInflightExchanges, and resuming it when the number drops to resumePercentOfMax of that.",
          annotations = { "interfaceName=org.apache.camel.spi.RoutePolicy" })
@Configurer(metadataOnly = true)
public class ThrottlingInflightRoutePolicy extends RoutePolicySupport implements CamelContextAware {

    private static final Logger LOG = LoggerFactory.getLogger(ThrottlingInflightRoutePolicy.class);

    public enum ThrottlingScope {
        Context,
        Route
    }

    private final Set<Route> routes = new LinkedHashSet<>();
    // the consumers this policy has suspended (or stopped), as only those can be resumed (or started) by this policy
    private final Set<Consumer> suspendedConsumers = ConcurrentHashMap.newKeySet();
    private ContextScopedEventNotifier eventNotifier;
    private CamelContext camelContext;
    private final Lock lock = new ReentrantLock();
    @Metadata(description = "Whether the in-flight exchanges are counted for the route (Route) or for the whole"
                            + " CamelContext (Context).",
              enums = "Context,Route", defaultValue = "Route")
    private volatile ThrottlingScope scope = ThrottlingScope.Route;
    @Metadata(description = "The number of in-flight exchanges above which the consumer of the route is suspended (or"
                            + " stopped when it cannot be suspended), checked each time an exchange is done. 0 or less"
                            + " disables the throttling.",
              defaultValue = "1000")
    private volatile int maxInflightExchanges = 1000;
    @Metadata(description = "The percentage (0 to 100) of maxInflightExchanges at or below which the suspended consumer is"
                            + " resumed. The resulting number of exchanges is at least 1.",
              defaultValue = "70")
    private volatile int resumePercentOfMax = 70;

    // immutable holder for throttling limits that must be visible atomically on routing threads
    private record ThrottlingLimits(int maxInflightExchanges, int resumeInflightExchanges) {
    }

    private volatile ThrottlingLimits throttlingLimits
            = new ThrottlingLimits(maxInflightExchanges, Math.max(resumePercentOfMax * maxInflightExchanges / 100, 1));

    @Metadata(description = "The logging level of the messages logged when the consumer is suspended or resumed.",
              javaType = "org.apache.camel.LoggingLevel", defaultValue = "INFO", enums = "TRACE,DEBUG,INFO,WARN,ERROR,OFF")
    private LoggingLevel loggingLevel = LoggingLevel.INFO;
    private CamelLogger logger;

    public ThrottlingInflightRoutePolicy() {
    }

    @Override
    public String toString() {
        return "ThrottlingInflightRoutePolicy[" + maxInflightExchanges + " / " + resumePercentOfMax + "% using scope " + scope
               + "]";
    }

    @Override
    public CamelContext getCamelContext() {
        return camelContext;
    }

    @Override
    public void setCamelContext(CamelContext camelContext) {
        this.camelContext = camelContext;
    }

    @Override
    public void onInit(Route route) {
        // we need to remember the routes we apply for
        routes.add(route);
    }

    @Override
    public void onStart(Route route) {
        routeControllerTookOver(route);
    }

    @Override
    public void onStop(Route route) {
        routeControllerTookOver(route);
    }

    @Override
    public void onSuspend(Route route) {
        routeControllerTookOver(route);
    }

    @Override
    public void onResume(Route route) {
        routeControllerTookOver(route);
    }

    @Override
    protected boolean isConsumerKeptSuspended(Route route) {
        Consumer consumer = route.getConsumer();
        return consumer != null && suspendedConsumers.contains(consumer);
    }

    private void routeControllerTookOver(Route route) {
        // the route controller has started, stopped, suspended or resumed the consumer, so it is no longer suspended by
        // this policy
        Consumer consumer = route.getConsumer();
        if (consumer != null) {
            suspendedConsumers.remove(consumer);
        }
    }

    @Override
    public void onExchangeDone(Route route, Exchange exchange) {
        // if route scoped then throttle directly
        // as context scoped is handled using an EventNotifier instead
        if (scope == ThrottlingScope.Route) {
            throttle(route, exchange);
        }
    }

    /**
     * Throttles the route when {@link Exchange}s is done.
     *
     * @param route    the route
     * @param exchange the exchange
     */
    protected void throttle(Route route, Exchange exchange) {
        // this works the best when this logic is executed when the exchange is done
        Consumer consumer = route.getConsumer();

        // snapshot the volatile holder once for consistent reads
        ThrottlingLimits limits = this.throttlingLimits;
        int maxInflight = limits.maxInflightExchanges();
        int resumeInflight = limits.resumeInflightExchanges();

        int size = getSize(route, exchange);
        boolean stop = maxInflight > 0 && size > maxInflight;
        if (LOG.isTraceEnabled()) {
            LOG.trace("{} > 0 && {} > {} evaluated as {}", maxInflight, size, maxInflight, stop);
        }
        if (stop) {
            try {
                lock.lock();
                stopConsumer(size, consumer, maxInflight);
            } catch (Exception e) {
                handleException(e);
            } finally {
                lock.unlock();
            }
        }

        // fast path: nothing to resume unless this policy has suspended a consumer (a consumer that this thread has just
        // suspended above is already in the set, and every later completion checks again)
        if (suspendedConsumers.isEmpty()) {
            return;
        }

        // reload size in case a race condition with too many at once being invoked
        // so we need to ensure that we read the most current size and start the consumer if we are already to low
        size = getSize(route, exchange);
        boolean start = size <= resumeInflight;
        if (LOG.isTraceEnabled()) {
            LOG.trace("{} <= {} evaluated as {}", size, resumeInflight, start);
        }
        if (start) {
            try {
                lock.lock();
                startConsumer(route, size, consumer, resumeInflight);
            } catch (Exception e) {
                handleException(e);
            } finally {
                lock.unlock();
            }
        }
    }

    public int getMaxInflightExchanges() {
        return maxInflightExchanges;
    }

    /**
     * The number of in-flight exchanges above which the consumer of the route is suspended (or stopped when it cannot
     * be suspended), checked each time an exchange is done. 0 or less disables the throttling.
     * <p>
     * Is default 1000.
     *
     * @param maxInflightExchanges the upper limit of concurrent inflight exchanges
     */
    public synchronized void setMaxInflightExchanges(int maxInflightExchanges) {
        this.maxInflightExchanges = maxInflightExchanges;
        // recalculate, must be at least at 1
        int resume = Math.max(resumePercentOfMax * maxInflightExchanges / 100, 1);
        // atomically publish both values for routing threads
        this.throttlingLimits = new ThrottlingLimits(maxInflightExchanges, resume);
    }

    public int getResumePercentOfMax() {
        return resumePercentOfMax;
    }

    /**
     * The percentage (0 to 100) of maxInflightExchanges at or below which the suspended consumer is resumed. The
     * resulting number of exchanges is at least 1.
     * <p>
     * Will by default use 70%.
     *
     * @param resumePercentOfMax the percentage must be between 0 and 100
     */
    public synchronized void setResumePercentOfMax(int resumePercentOfMax) {
        if (resumePercentOfMax < 0 || resumePercentOfMax > 100) {
            throw new IllegalArgumentException("Must be a percentage between 0 and 100, was: " + resumePercentOfMax);
        }

        this.resumePercentOfMax = resumePercentOfMax;
        // recalculate, must be at least at 1
        int resume = Math.max(resumePercentOfMax * maxInflightExchanges / 100, 1);
        // atomically publish both values for routing threads
        this.throttlingLimits = new ThrottlingLimits(maxInflightExchanges, resume);
    }

    public ThrottlingScope getScope() {
        return scope;
    }

    /**
     * Whether the in-flight exchanges are counted for the route (Route) or for the whole CamelContext (Context).
     *
     * @param scope the scope
     */
    public void setScope(ThrottlingScope scope) {
        this.scope = scope;
    }

    public LoggingLevel getLoggingLevel() {
        return loggingLevel;
    }

    public CamelLogger getLogger() {
        if (logger == null) {
            logger = createLogger();
        }
        return logger;
    }

    /**
     * Sets the logger to use for logging throttling activity.
     *
     * @param logger the logger
     */
    public void setLogger(CamelLogger logger) {
        this.logger = logger;
    }

    /**
     * The logging level of the messages logged when the consumer is suspended or resumed.
     * <p>
     * Is default <code>INFO</code> level.
     *
     * @param loggingLevel the logging level
     */
    public void setLoggingLevel(LoggingLevel loggingLevel) {
        this.loggingLevel = loggingLevel;
    }

    protected CamelLogger createLogger() {
        return new CamelLogger(LOG, getLoggingLevel());
    }

    private int getSize(Route route, Exchange exchange) {
        if (scope == ThrottlingScope.Context) {
            return exchange.getContext().getInflightRepository().size();
        } else {
            return exchange.getContext().getInflightRepository().size(route.getId());
        }
    }

    private void startConsumer(Route route, int size, Consumer consumer, int resumeInflight) throws Exception {
        // only resume a consumer this policy has suspended, and not one the route controller has suspended or stopped
        // (such as when it is stopping or suspending the route and waits for the inflight exchanges to complete)
        if (!suspendedConsumers.contains(consumer) || !isResumeOrStartConsumerAllowed(route)) {
            return;
        }
        // this policy lets go of the consumer before it checks the other policies of the route, so that when one of them
        // lets go at the same time, at least one of the two resumes the consumer
        suspendedConsumers.remove(consumer);
        if (isConsumerKeptSuspendedByAnotherPolicy(route)) {
            // such as ThrottlingExceptionRoutePolicy with an open circuit: that policy resumes the consumer
            LOG.debug("Not resuming consumer: {} as another route policy keeps it suspended", consumer);
            return;
        }
        boolean started;
        try {
            started = resumeOrStartConsumer(consumer);
        } catch (Exception e) {
            // still suspended by this policy, so the next exchange that is done tries again
            suspendedConsumers.add(consumer);
            throw e;
        }
        if (started) {
            getLogger().log("Throttling consumer: " + size + " <= " + resumeInflight
                            + " inflight exchange by resuming consumer: " + consumer);
        }
    }

    private void stopConsumer(int size, Consumer consumer, int maxInflight) throws Exception {
        // only suspend (and so later resume) a consumer that is started: suspendOrStopConsumer also returns true for a
        // consumer that is already stopped, such as one the shutdown strategy has stopped, which must stay stopped.
        // A consumer that is not a StatefulService has no state to check, so it is always throttled
        if (consumer instanceof StatefulService ss && !ServiceHelper.isStarted(ss)) {
            return;
        }
        boolean stopped = suspendOrStopConsumer(consumer);
        if (stopped) {
            suspendedConsumers.add(consumer);
            getLogger().log("Throttling consumer: " + size + " > " + maxInflight
                            + " inflight exchange by suspending consumer: " + consumer);
        }
    }

    @Override
    protected void doStart() throws Exception {
        ObjectHelper.notNull(camelContext, "CamelContext", this);
        if (scope == ThrottlingScope.Context) {
            eventNotifier = new ContextScopedEventNotifier();
            // must start the notifier before it can be used
            ServiceHelper.startService(eventNotifier);
            // we are in context scope, so we need to use an event notifier to keep track
            // when any exchanges is done on the camel context.
            // This ensures we can trigger accordingly to context scope
            camelContext.getManagementStrategy().addEventNotifier(eventNotifier);
        }
    }

    @Override
    protected void doStop() throws Exception {
        ObjectHelper.notNull(camelContext, "CamelContext", this);
        if (scope == ThrottlingScope.Context) {
            camelContext.getManagementStrategy().removeEventNotifier(eventNotifier);
        }
    }

    /**
     * {@link org.apache.camel.spi.EventNotifier} to keep track on when {@link Exchange} is done, so we can throttle
     * accordingly.
     */
    private class ContextScopedEventNotifier extends EventNotifierSupport implements NonManagedService {

        @Override
        public void notify(CamelEvent event) {
            ExchangeEvent exchangeEvent = (ExchangeEvent) event;
            for (Route route : routes) {
                throttle(route, exchangeEvent.getExchange());
            }
        }

        @Override
        public boolean isEnabled(CamelEvent event) {
            // an exchange that is done with an exception is failed instead of completed, and like with the route scope
            // it must be throttled as well, otherwise a consumer this policy suspended is not resumed when the
            // exchanges that are still inflight fail
            return event instanceof ExchangeCompletedEvent || event instanceof ExchangeFailedEvent;
        }

        @Override
        public String toString() {
            return "ContextScopedEventNotifier";
        }
    }

}
