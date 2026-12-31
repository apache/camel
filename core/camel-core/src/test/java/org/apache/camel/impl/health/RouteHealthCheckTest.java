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

import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.concurrent.TimeUnit;

import org.apache.camel.CamelContext;
import org.apache.camel.Consumer;
import org.apache.camel.Endpoint;
import org.apache.camel.Processor;
import org.apache.camel.Producer;
import org.apache.camel.Route;
import org.apache.camel.builder.RouteBuilder;
import org.apache.camel.health.HealthCheck;
import org.apache.camel.health.HealthCheckResultBuilder;
import org.apache.camel.impl.DefaultCamelContext;
import org.apache.camel.spi.SupervisingRouteController;
import org.apache.camel.support.DefaultComponent;
import org.apache.camel.support.DefaultConsumer;
import org.apache.camel.support.DefaultEndpoint;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;

import static org.awaitility.Awaitility.await;

class RouteHealthCheckTest {

    private static final String TEST_ROUTE_ID = "Test-Route";

    @Test
    void testDoCallDoesNotHaveNPEWhenJmxDisabled() throws Exception {
        CamelContext context = new DefaultCamelContext();
        context.addRoutes(new RouteBuilder() {
            @Override
            public void configure() {
                from("direct:input").id(TEST_ROUTE_ID).log("Message");
            }
        });
        context.start();

        Route route = context.getRoute(TEST_ROUTE_ID);

        RouteHealthCheck healthCheck = new RouteHealthCheck(route);
        final HealthCheckResultBuilder builder = HealthCheckResultBuilder.on(healthCheck);

        healthCheck.doCall(builder, Collections.emptyMap());
        HealthCheck.Result result = builder.build();

        Assertions.assertEquals(HealthCheck.State.UP, result.getState());

        context.stop();
    }

    @Test
    public void testHealthCheckIsUpWhenRouteIsNotAutoStartup() throws Exception {
        CamelContext context = new DefaultCamelContext();
        context.addRoutes(new RouteBuilder() {
            @Override
            public void configure() {
                from("direct:input").id(TEST_ROUTE_ID).autoStartup(false).log("Message");
            }
        });
        context.start();

        Route route = context.getRoute(TEST_ROUTE_ID);

        RouteHealthCheck healthCheck = new RouteHealthCheck(route);
        final HealthCheckResultBuilder builder = HealthCheckResultBuilder.on(healthCheck);

        healthCheck.doCall(builder, Collections.emptyMap());
        HealthCheck.Result result = builder.build();

        Assertions.assertEquals(HealthCheck.State.UP, result.getState());

        context.stop();
    }

    /**
     * With unhealthyOnRestarting=false a route that the supervising route controller is restarting, and its consumer,
     * are reported UP, as the option promises for the application (CAMEL-29067)
     */
    @Test
    public void testRestartingRouteIsUpWhenUnhealthyOnRestartingIsFalse() throws Exception {
        Assertions.assertEquals(
                List.of(HealthCheck.State.UP, HealthCheck.State.UP, HealthCheck.State.UP),
                restartingRouteStates(false));
    }

    /**
     * With unhealthyOnRestarting=true (the default) the same restarting route, its consumer and the route controller
     * are reported DOWN (CAMEL-29067)
     */
    @Test
    public void testRestartingRouteIsDownWhenUnhealthyOnRestartingIsTrue() throws Exception {
        Assertions.assertEquals(
                List.of(HealthCheck.State.DOWN, HealthCheck.State.DOWN, HealthCheck.State.DOWN),
                restartingRouteStates(true));
    }

    /**
     * An exhausted route is not a restarting route: with unhealthyOnRestarting=false but unhealthyOnExhausted=true it
     * is still reported DOWN (CAMEL-29067)
     */
    @Test
    public void testExhaustedRouteIsDownWhenUnhealthyOnExhaustedIsTrue() throws Exception {
        Assertions.assertEquals(
                List.of(HealthCheck.State.DOWN, HealthCheck.State.DOWN, HealthCheck.State.DOWN),
                routeStates(false, true, true));
    }

    /**
     * With unhealthyOnExhausted=false an exhausted route, its consumer and the route controller are reported UP, as the
     * option promises for the application; unhealthyOnRestarting=true here, so only the exhausted option can explain it
     * (CAMEL-29067)
     */
    @Test
    public void testExhaustedRouteIsUpWhenUnhealthyOnExhaustedIsFalse() throws Exception {
        Assertions.assertEquals(
                List.of(HealthCheck.State.UP, HealthCheck.State.UP, HealthCheck.State.UP),
                routeStates(true, false, true));
    }

    private List<HealthCheck.State> restartingRouteStates(boolean unhealthyOnRestarting) throws Exception {
        return routeStates(unhealthyOnRestarting, true, false);
    }

    private List<HealthCheck.State> routeStates(
            boolean unhealthyOnRestarting, boolean unhealthyOnExhausted, boolean exhausted)
            throws Exception {
        CamelContext context = new DefaultCamelContext();
        try {
            context.addComponent("broken", new BrokenComponent());
            context.addRoutes(new RouteBuilder() {
                @Override
                public void configure() {
                    from("broken:start").routeId("broken").to("mock:result");
                }
            });

            SupervisingRouteController src = context.getRouteController().supervising();
            src.setInitialDelay(10);
            // a long backoff keeps the route in the restarting state while the checks run; to exhaust it, the
            // backoff is short and gives up after the first attempt
            src.setBackOffDelay(exhausted ? 10 : 60000);
            if (exhausted) {
                src.setBackOffMaxAttempts(1);
            }
            src.setUnhealthyOnRestarting(unhealthyOnRestarting);
            src.setUnhealthyOnExhausted(unhealthyOnExhausted);

            context.start();
            if (exhausted) {
                await().atMost(10, TimeUnit.SECONDS)
                        .until(() -> !src.getExhaustedRoutes().isEmpty() && src.getRestartingRoutes().isEmpty());
            } else {
                await().atMost(10, TimeUnit.SECONDS)
                        .until(() -> src.getRestartingRouteState("broken") != null && !src.isStartingRoutes());
            }

            Route route = context.getRoute("broken");
            RouteControllerHealthCheck controllerCheck = new RouteControllerHealthCheck();
            controllerCheck.setCamelContext(context);
            return List.of(
                    stateOf(new RouteHealthCheck(route)),
                    stateOf(new ConsumerHealthCheck(route, "consumer:broken")),
                    stateOf(controllerCheck));
        } finally {
            context.stop();
        }
    }

    private HealthCheck.State stateOf(AbstractHealthCheck healthCheck) {
        HealthCheckResultBuilder builder = HealthCheckResultBuilder.on(healthCheck);
        healthCheck.doCall(builder, Collections.emptyMap());
        return builder.build().getState();
    }

    private static final class BrokenComponent extends DefaultComponent {

        @Override
        protected Endpoint createEndpoint(String uri, String remaining, Map<String, Object> parameters) {
            return new DefaultEndpoint(uri, this) {
                @Override
                public Producer createProducer() {
                    throw new UnsupportedOperationException();
                }

                @Override
                public Consumer createConsumer(Processor processor) {
                    DefaultConsumer consumer = new DefaultConsumer(this, processor) {
                        @Override
                        protected void doStart() {
                            throw new IllegalStateException("Cannot connect");
                        }
                    };
                    // the consumer has a health check of its own, and it says DOWN, as a stopped consumer does
                    consumer.setHealthCheck(new AbstractHealthCheck("camel", "broken-consumer") {
                        @Override
                        protected void doCall(HealthCheckResultBuilder builder, Map<String, Object> options) {
                            builder.down();
                            builder.message("Route broken has status Stopped");
                        }
                    });
                    return consumer;
                }
            };
        }
    }

}
