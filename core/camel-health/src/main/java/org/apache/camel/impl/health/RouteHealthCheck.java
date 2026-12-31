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
package org.apache.camel.impl.health;

import java.util.Map;

import org.apache.camel.CamelContext;
import org.apache.camel.Route;
import org.apache.camel.ServiceStatus;
import org.apache.camel.health.HealthCheckResultBuilder;
import org.apache.camel.spi.SupervisingRouteController;

/**
 * {@link org.apache.camel.health.HealthCheck} for a given route.
 */
public class RouteHealthCheck extends AbstractHealthCheck {

    final Route route;

    public RouteHealthCheck(Route route) {
        this(route, "route:" + route.getId());
    }

    public RouteHealthCheck(Route route, String id) {
        super("camel", id);
        this.route = route;
    }

    @Override
    protected void doCall(HealthCheckResultBuilder builder, Map<String, Object> options) {
        if (route.getId() != null) {
            final CamelContext context = route.getCamelContext();
            final ServiceStatus status = context.getRouteController().getRouteStatus(route.getId());

            builder.detail("route.id", route.getId());
            if (status == null) {
                // the route has been removed
                builder.unknown();
                builder.message(String.format("Route %s is removed", route.getId()));
                return;
            }
            builder.detail("route.status", status.name());

            if (isRestartingButNotUnhealthy()) {
                // the supervising route controller is restarting the route, and unhealthyOnRestarting=false says
                // that this does not make the application unhealthy (CAMEL-29067)
                builder.detail("route.restarting", true);
                builder.up();
                builder.message(String.format("Route %s is restarting", route.getId()));
            } else if (isExhaustedButNotUnhealthy()) {
                // the supervising route controller gave up on the route, and unhealthyOnExhausted=false says that
                // this does not make the application unhealthy (CAMEL-29067)
                builder.detail("route.exhausted", true);
                builder.up();
                builder.message(String.format("Route %s is exhausted", route.getId()));
            } else if (route.getRouteController() != null || route.isAutoStartup()) {
                if (status.isStarted()) {
                    builder.up();
                } else {
                    // stopped, suspended, starting or stopping
                    builder.down();
                    builder.message(String.format("Route %s has status %s", route.getId(), status.name()));
                }
            } else {
                if (route.getRouteController() == null
                        && Boolean.TRUE == route.getProperties().getOrDefault(Route.SUPERVISED, Boolean.FALSE)) {
                    // the route has no route controller which mean it may be supervised and then failed
                    // all attempts and be exhausted, and if so then we are in unknown status

                    // the supervised route controller would store the last error if the route is regarded
                    // as unhealthy which we will use to signal it is down, otherwise we are in unknown state
                    builder.unknown();
                    if (route.getLastError() != null && route.getLastError().isUnhealthy()) {
                        builder.down();
                    }
                } else if (!route.isAutoStartup()) {
                    // if a route is configured to not to automatically start, then the
                    // route is always up as it is externally managed.
                    builder.up();
                } else {
                    // route in unknown state
                    builder.unknown();
                }
            }
        }

        doCallCheck(builder, options);
    }

    /**
     * Additional checks
     */
    protected void doCallCheck(HealthCheckResultBuilder builder, Map<String, Object> options) {
        // noop
    }

    /**
     * Whether this route is not started, the supervising route controller is restarting it and unhealthyOnRestarting is
     * false, so the restarting route does not make the application unhealthy. The route and the consumer check use the
     * same condition for a restarting route.
     */
    protected boolean isRestartingButNotUnhealthy() {
        return route.getId() != null
                && route.getCamelContext().getRouteController() instanceof SupervisingRouteController src
                && !src.isUnhealthyOnRestarting()
                && isNotStarted()
                // not getRestartingRouteState: that also returns the task of an exhausted route, which
                // unhealthyOnExhausted governs
                && src.getRestartingRoutes().stream()
                        .anyMatch(r -> r != null && route.getId().equals(r.getId()));
    }

    /**
     * Whether this route is not started, the supervising route controller gave up on it and unhealthyOnExhausted is
     * false, so the exhausted route does not make the application unhealthy. The route and the consumer check use the
     * same condition for an exhausted route.
     */
    protected boolean isExhaustedButNotUnhealthy() {
        return route.getId() != null
                && route.getCamelContext().getRouteController() instanceof SupervisingRouteController src
                && !src.isUnhealthyOnExhausted()
                && isNotStarted()
                && src.getExhaustedRoutes().stream()
                        .anyMatch(r -> r != null && route.getId().equals(r.getId()));
    }

    private boolean isNotStarted() {
        ServiceStatus status = route.getCamelContext().getRouteController().getRouteStatus(route.getId());
        return status != null && !status.isStarted();
    }

}
