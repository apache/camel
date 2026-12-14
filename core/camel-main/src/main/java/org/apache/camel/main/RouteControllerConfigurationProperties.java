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
package org.apache.camel.main;

import org.apache.camel.spi.BootstrapCloseable;
import org.apache.camel.spi.Configurer;
import org.apache.camel.spi.Metadata;

/**
 * Route controller configuration.
 */
@Configurer(extended = true)
public class RouteControllerConfigurationProperties implements BootstrapCloseable {

    private MainConfigurationProperties parent;

    @Metadata(description = "To enable using supervising route controller which allows Camel to start up and then, the"
                            + " controller takes care of starting the routes in a safe manner. This can be used when you want"
                            + " to start up Camel despite a route may otherwise fail fast during startup and cause Camel to"
                            + " fail to start up as well. By delegating the route startup to the supervising route controller,"
                            + " then it manages the startup using a background thread. The controller allows to be configured"
                            + " with various settings to attempt to restart failing routes.")
    private boolean enabled;

    @Metadata(description = "Pattern for filtering routes to be included as supervised. The pattern is matching on route id,"
                            + " and endpoint uri for the route. Multiple patterns can be separated by comma. For example to"
                            + " include all kafka routes, you can say kafka:*. And to include routes with specific route ids"
                            + " myRoute,myOtherRoute. The pattern supports wildcards and uses the matcher from"
                            + " org.apache.camel.support.PatternHelper#matchPattern.")
    private String includeRoutes;

    @Metadata(description = "Pattern for filtering routes to be excluded as supervised. The pattern is matching on route id,"
                            + " and endpoint uri for the route. Multiple patterns can be separated by comma. For example to"
                            + " exclude all JMS routes, you can say jms:*. And to exclude routes with specific route ids"
                            + " mySpecialRoute,myOtherSpecialRoute. The pattern supports wildcards and uses the matcher from"
                            + " org.apache.camel.support.PatternHelper#matchPattern.")
    private String excludeRoutes;

    @Metadata(label = "advanced", defaultValue = "true",
              description = "Whether to mark the route as unhealthy (down) when all restarting attempts (backoff) have"
                            + " failed and the route is not successfully started and the route manager is giving up. If"
                            + " setting this to false will make health checks ignore this problem and allow to report the"
                            + " Camel application as UP.")
    private boolean unhealthyOnExhausted = true;

    @Metadata(label = "advanced", defaultValue = "true",
              description = "Whether to mark the route as unhealthy (down) when the route failed to initially start, and is"
                            + " being controlled for restarting (backoff). If setting this to false will make health checks"
                            + " ignore this problem and allow to report the Camel application as UP.")
    private boolean unhealthyOnRestarting = true;

    @Metadata(description = "The delay in millis, after CamelContext has started, before the route controller starts the"
                            + " supervised routes.")
    private long initialDelay;

    @Metadata(defaultValue = "2000",
              description = "The delay in millis between the attempts to restart a route that failed to start. With a"
                            + " backOffMultiplier above 1 this is the first delay, which then grows. The default is 2000.")
    private long backOffDelay;

    @Metadata(description = "The maximum delay in millis between the attempts to restart a route, as a cap when"
                            + " backOffMultiplier makes the delay grow. The default 0 means no maximum.")
    private long backOffMaxDelay;

    @Metadata(description = "The maximum time in millis to keep trying to restart a route that failed to start, after which"
                            + " the controller gives up and the route stays stopped. The default 0 means no limit.")
    private long backOffMaxElapsedTime;

    @Metadata(description = "The maximum number of attempts to restart a route that failed to start, after which the"
                            + " controller gives up and the route stays stopped. The default 0 means no limit.")
    private long backOffMaxAttempts;

    @Metadata(description = "The multiplier applied to the delay after each failed attempt to restart a route, for"
                            + " exponential backoff. The default 1 keeps the same delay between the attempts.")
    private double backOffMultiplier;

    @Metadata(label = "advanced", defaultValue = "1",
              description = "The number of threads used by the route controller scheduled thread pool that are used for"
                            + " restarting routes. The pool uses 1 thread by default, but you can increase this to allow the"
                            + " controller to concurrently attempt to restart multiple routes in case more than one route has"
                            + " problems starting.")
    private int threadPoolSize;

    public RouteControllerConfigurationProperties(MainConfigurationProperties parent) {
        this.parent = parent;
    }

    public MainConfigurationProperties end() {
        return parent;
    }

    @Override
    public void close() {
        parent = null;
    }

    public boolean isEnabled() {
        return enabled;
    }

    /**
     * To enable using supervising route controller which allows Camel to start up and then, the controller takes care
     * of starting the routes in a safe manner. This can be used when you want to start up Camel despite a route may
     * otherwise fail fast during startup and cause Camel to fail to start up as well. By delegating the route startup
     * to the supervising route controller, then it manages the startup using a background thread. The controller allows
     * to be configured with various settings to attempt to restart failing routes.
     */
    public void setEnabled(boolean enabled) {
        this.enabled = enabled;
    }

    public String getIncludeRoutes() {
        return includeRoutes;
    }

    /**
     * Pattern for filtering routes to be included as supervised. The pattern is matching on route id, and endpoint uri
     * for the route. Multiple patterns can be separated by comma. For example to include all kafka routes, you can say
     * kafka:*. And to include routes with specific route ids myRoute,myOtherRoute. The pattern supports wildcards and
     * uses the matcher from org.apache.camel.support.PatternHelper#matchPattern.
     */
    public void setIncludeRoutes(String includeRoutes) {
        this.includeRoutes = includeRoutes;
    }

    public String getExcludeRoutes() {
        return excludeRoutes;
    }

    /**
     * Pattern for filtering routes to be excluded as supervised. The pattern is matching on route id, and endpoint uri
     * for the route. Multiple patterns can be separated by comma. For example to exclude all JMS routes, you can say
     * jms:*. And to exclude routes with specific route ids mySpecialRoute,myOtherSpecialRoute. The pattern supports
     * wildcards and uses the matcher from org.apache.camel.support.PatternHelper#matchPattern.
     */
    public void setExcludeRoutes(String excludeRoutes) {
        this.excludeRoutes = excludeRoutes;
    }

    public int getThreadPoolSize() {
        return threadPoolSize;
    }

    /**
     * The number of threads used by the route controller scheduled thread pool that are used for restarting routes. The
     * pool uses 1 thread by default, but you can increase this to allow the controller to concurrently attempt to
     * restart multiple routes in case more than one route has problems starting.
     */
    public void setThreadPoolSize(int threadPoolSize) {
        this.threadPoolSize = threadPoolSize;
    }

    public long getInitialDelay() {
        return initialDelay;
    }

    /**
     * The delay in millis, after CamelContext has started, before the route controller starts the supervised routes.
     */
    public void setInitialDelay(long initialDelay) {
        this.initialDelay = initialDelay;
    }

    public long getBackOffDelay() {
        return backOffDelay;
    }

    /**
     * The delay in millis between the attempts to restart a route that failed to start. With a backOffMultiplier above
     * 1 this is the first delay, which then grows. The default is 2000.
     */
    public void setBackOffDelay(long backOffDelay) {
        this.backOffDelay = backOffDelay;
    }

    public long getBackOffMaxDelay() {
        return backOffMaxDelay;
    }

    /**
     * The maximum delay in millis between the attempts to restart a route, as a cap when backOffMultiplier makes the
     * delay grow. The default 0 means no maximum.
     */
    public void setBackOffMaxDelay(long backOffMaxDelay) {
        this.backOffMaxDelay = backOffMaxDelay;
    }

    public long getBackOffMaxElapsedTime() {
        return backOffMaxElapsedTime;
    }

    /**
     * The maximum time in millis to keep trying to restart a route that failed to start, after which the controller
     * gives up and the route stays stopped. The default 0 means no limit.
     */
    public void setBackOffMaxElapsedTime(long backOffMaxElapsedTime) {
        this.backOffMaxElapsedTime = backOffMaxElapsedTime;
    }

    public long getBackOffMaxAttempts() {
        return backOffMaxAttempts;
    }

    /**
     * The maximum number of attempts to restart a route that failed to start, after which the controller gives up and
     * the route stays stopped. The default 0 means no limit.
     */
    public void setBackOffMaxAttempts(long backOffMaxAttempts) {
        this.backOffMaxAttempts = backOffMaxAttempts;
    }

    public double getBackOffMultiplier() {
        return backOffMultiplier;
    }

    /**
     * The multiplier applied to the delay after each failed attempt to restart a route, for exponential backoff. The
     * default 1 keeps the same delay between the attempts.
     */
    public void setBackOffMultiplier(double backOffMultiplier) {
        this.backOffMultiplier = backOffMultiplier;
    }

    public boolean isUnhealthyOnExhausted() {
        return unhealthyOnExhausted;
    }

    /**
     * Whether to mark the route as unhealthy (down) when all restarting attempts (backoff) have failed and the route is
     * not successfully started and the route manager is giving up. If setting this to false will make health checks
     * ignore this problem and allow to report the Camel application as UP.
     */
    public void setUnhealthyOnExhausted(boolean unhealthyOnExhausted) {
        this.unhealthyOnExhausted = unhealthyOnExhausted;
    }

    public boolean isUnhealthyOnRestarting() {
        return unhealthyOnRestarting;
    }

    /**
     * Whether to mark the route as unhealthy (down) when the route failed to initially start, and is being controlled
     * for restarting (backoff). If setting this to false will make health checks ignore this problem and allow to
     * report the Camel application as UP.
     */
    public void setUnhealthyOnRestarting(boolean unhealthyOnRestarting) {
        this.unhealthyOnRestarting = unhealthyOnRestarting;
    }

    /**
     * To enable using supervising route controller which allows Camel to start up and then, the controller takes care
     * of starting the routes in a safe manner. This can be used when you want to start up Camel despite a route may
     * otherwise fail fast during startup and cause Camel to fail to start up as well. By delegating the route startup
     * to the supervising route controller, then it manages the startup using a background thread. The controller allows
     * to be configured with various settings to attempt to restart failing routes.
     */
    public RouteControllerConfigurationProperties withEnabled(boolean enabled) {
        this.enabled = enabled;
        return this;
    }

    /**
     * The delay in millis, after CamelContext has started, before the route controller starts the supervised routes.
     */
    public RouteControllerConfigurationProperties withInitialDelay(long initialDelay) {
        this.initialDelay = initialDelay;
        return this;
    }

    /**
     * The delay in millis between the attempts to restart a route that failed to start. With a backOffMultiplier above
     * 1 this is the first delay, which then grows. The default is 2000.
     */
    public RouteControllerConfigurationProperties withBackOffDelay(long backOffDelay) {
        this.backOffDelay = backOffDelay;
        return this;
    }

    /**
     * The maximum delay in millis between the attempts to restart a route, as a cap when backOffMultiplier makes the
     * delay grow. The default 0 means no maximum.
     */
    public RouteControllerConfigurationProperties withBackOffMaxDelay(long backOffMaxDelay) {
        this.backOffMaxDelay = backOffMaxDelay;
        return this;
    }

    /**
     * The maximum time in millis to keep trying to restart a route that failed to start, after which the controller
     * gives up and the route stays stopped. The default 0 means no limit.
     */
    public RouteControllerConfigurationProperties withBackOffMaxElapsedTime(long backOffMaxElapsedTime) {
        this.backOffMaxElapsedTime = backOffMaxElapsedTime;
        return this;
    }

    /**
     * The maximum number of attempts to restart a route that failed to start, after which the controller gives up and
     * the route stays stopped. The default 0 means no limit.
     */
    public RouteControllerConfigurationProperties withBackOffMaxAttempts(long backOffMaxAttempts) {
        this.backOffMaxAttempts = backOffMaxAttempts;
        return this;
    }

    /**
     * The multiplier applied to the delay after each failed attempt to restart a route, for exponential backoff. The
     * default 1 keeps the same delay between the attempts.
     */
    public RouteControllerConfigurationProperties withBackOffMultiplier(double backOffMultiplier) {
        this.backOffMultiplier = backOffMultiplier;
        return this;
    }

    /**
     * The number of threads used by the route controller scheduled thread pool that are used for restarting routes. The
     * pool uses 1 thread by default, but you can increase this to allow the controller to concurrently attempt to
     * restart multiple routes in case more than one route has problems starting.
     */
    public RouteControllerConfigurationProperties withThreadPoolSize(int threadPoolSize) {
        this.threadPoolSize = threadPoolSize;
        return this;
    }

    /**
     * Pattern for filtering routes to be included as supervised. The pattern is matching on route id, and endpoint uri
     * for the route. Multiple patterns can be separated by comma. For example to include all kafka routes, you can say
     * kafka:*. And to include routes with specific route ids myRoute,myOtherRoute. The pattern supports wildcards and
     * uses the matcher from org.apache.camel.support.PatternHelper#matchPattern.
     */
    public RouteControllerConfigurationProperties withIncludeRoutes(String includeRoutes) {
        this.includeRoutes = includeRoutes;
        return this;
    }

    /**
     * Pattern for filtering routes to be excluded as supervised. The pattern is matching on route id, and endpoint uri
     * for the route. Multiple patterns can be separated by comma. For example to exclude all JMS routes, you can say
     * jms:*. And to exclude routes with specific route ids mySpecialRoute,myOtherSpecialRoute. The pattern supports
     * wildcards and uses the matcher from org.apache.camel.support.PatternHelper#matchPattern.
     */
    public RouteControllerConfigurationProperties withExcludeRoutes(String excludeRoutes) {
        this.excludeRoutes = excludeRoutes;
        return this;
    }

    /**
     * Whether to mark the route as unhealthy (down) when all restarting attempts (backoff) have failed and the route is
     * not successfully started and the route manager is giving up. If setting this to false will make health checks
     * ignore this problem and allow to report the Camel application as UP.
     */
    public RouteControllerConfigurationProperties withUnhealthyOnExhausted(boolean unhealthyOnExhausted) {
        this.unhealthyOnExhausted = unhealthyOnExhausted;
        return this;
    }

    /**
     * Whether to mark the route as unhealthy (down) when the route failed to initially start, and is being controlled
     * for restarting (backoff). If setting this to false will make health checks ignore this problem and allow to
     * report the Camel application as UP.
     */
    public RouteControllerConfigurationProperties withUnhealthyOnRestarting(boolean unhealthyOnRestarting) {
        this.unhealthyOnRestarting = unhealthyOnRestarting;
        return this;
    }

}
