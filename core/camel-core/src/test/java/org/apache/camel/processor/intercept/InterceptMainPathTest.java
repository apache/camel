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
package org.apache.camel.processor.intercept;

import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;

import org.apache.camel.ContextTestSupport;
import org.apache.camel.Exchange;
import org.apache.camel.ExchangePropertyKey;
import org.apache.camel.builder.RouteBuilder;
import org.apache.camel.builder.RouteConfigurationBuilder;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

/**
 * Which steps an intercept intercepts: the steps of the main route path, and not the steps of onException,
 * onCompletion, interceptFrom and interceptSendToEndpoint. Also the order in which several intercepts run.
 */
public class InterceptMainPathTest extends ContextTestSupport {

    private final List<String> events = new CopyOnWriteArrayList<>();

    @Override
    public boolean isUseRouteBuilder() {
        return false;
    }

    private void intercepted(Exchange exchange) {
        events.add("intercept:" + exchange.getProperty(ExchangePropertyKey.INTERCEPTED_NODE_ID, String.class));
    }

    private List<String> send(String uri) {
        events.clear();
        template.send(uri, e -> e.getMessage().setBody("Hello"));
        return List.copyOf(events);
    }

    @Test
    public void testRouteSteps() throws Exception {
        context.addRoutes(new RouteBuilder() {
            @Override
            public void configure() {
                intercept().process(e -> intercepted(e));

                from("direct:a").routeId("a")
                        .process(e -> events.add("a1")).id("a1")
                        .filter(constant(true)).id("filter")
                        .process(e -> events.add("a2")).id("a2")
                        .end()
                        .process(e -> events.add("a3")).id("a3");
            }
        });
        context.start();

        assertEquals(List.of("intercept:a1", "a1", "intercept:filter", "intercept:a2", "a2", "intercept:a3", "a3"),
                send("direct:a"));
    }

    @Test
    public void testOnExceptionStepsAreNotIntercepted() throws Exception {
        context.addRoutes(new RouteBuilder() {
            @Override
            public void configure() {
                intercept().process(e -> intercepted(e));
                onException(IllegalArgumentException.class).handled(true)
                        .process(e -> events.add("oe1")).id("oe1")
                        .process(e -> events.add("oe2")).id("oe2");

                from("direct:a").routeId("a")
                        .process(e -> events.add("a1")).id("a1")
                        .throwException(new IllegalArgumentException("Forced")).id("boom");
            }
        });
        context.start();

        assertEquals(List.of("intercept:a1", "a1", "intercept:boom", "oe1", "oe2"), send("direct:a"));
    }

    @Test
    public void testInterceptFromStepsAreNotIntercepted() throws Exception {
        context.addRoutes(new RouteBuilder() {
            @Override
            public void configure() {
                intercept().process(e -> intercepted(e));
                interceptFrom().process(e -> events.add("if1")).id("if1");

                from("direct:a").routeId("a").process(e -> events.add("a1")).id("a1");
            }
        });
        context.start();

        assertEquals(List.of("if1", "intercept:a1", "a1"), send("direct:a"));
    }

    @Test
    public void testInterceptSendToEndpointStepsAreNotIntercepted() throws Exception {
        context.addRoutes(new RouteBuilder() {
            @Override
            public void configure() {
                intercept().process(e -> intercepted(e));
                interceptSendToEndpoint("mock:target").process(e -> events.add("ise1")).id("ise1");

                from("direct:a").routeId("a").to("mock:target").id("a1");
            }
        });
        context.start();

        assertEquals(List.of("intercept:a1", "ise1"), send("direct:a"));
    }

    @Test
    public void testOnCompletionStepsAreNotIntercepted() throws Exception {
        context.addRoutes(new RouteBuilder() {
            @Override
            public void configure() {
                intercept().process(e -> intercepted(e));
                onCompletion().id("oc")
                        .process(e -> events.add("oc1")).id("oc1")
                        .process(e -> events.add("oc2")).id("oc2");

                from("direct:a").routeId("a").process(e -> events.add("a1")).id("a1");
            }
        });
        context.start();

        assertEquals(List.of("intercept:a1", "a1", "oc1", "oc2"), send("direct:a"));
    }

    @Test
    public void testRouteScopedOnCompletionStepsAreNotIntercepted() throws Exception {
        context.addRoutes(new RouteBuilder() {
            @Override
            public void configure() {
                intercept().process(e -> intercepted(e));

                from("direct:a").routeId("a")
                        .onCompletion().id("oc")
                        .choice().when(constant(true))
                        .process(e -> events.add("oc1")).id("oc1")
                        .end()
                        .end()
                        .process(e -> events.add("a1")).id("a1");
            }
        });
        context.start();

        assertEquals(List.of("intercept:a1", "a1", "oc1"), send("direct:a"));
    }

    @Test
    public void testRouteConfiguration() throws Exception {
        context.addRoutes(new RouteConfigurationBuilder() {
            @Override
            public void configuration() {
                routeConfiguration().intercept().process(e -> intercepted(e));
                routeConfiguration().onCompletion().process(e -> events.add("oc1")).id("oc1");
                routeConfiguration().onException(IllegalArgumentException.class).handled(true)
                        .process(e -> events.add("oe1")).id("oe1");
            }
        });
        context.addRoutes(new RouteBuilder() {
            @Override
            public void configure() {
                from("direct:a").routeId("a")
                        .process(e -> events.add("a1")).id("a1")
                        .throwException(new IllegalArgumentException("Forced")).id("boom");
            }
        });
        context.start();

        assertEquals(List.of("intercept:a1", "a1", "intercept:boom", "oe1", "oc1"), send("direct:a"));
    }

    @Test
    public void testOrderOfSeveralIntercepts() throws Exception {
        context.addRoutes(new RouteBuilder() {
            @Override
            public void configure() {
                intercept().onWhen(e -> record("first")).to("mock:never");
                intercept().onWhen(e -> record("second")).to("mock:never");

                from("direct:a").routeId("a").process(e -> events.add("a1")).id("a1");
            }
        });
        context.start();

        // the intercepts of a RouteBuilder run in the order they are declared
        assertEquals(List.of("first", "second", "a1"), send("direct:a"));
    }

    @Test
    public void testOrderOfSeveralInterceptsInRouteConfiguration() throws Exception {
        context.addRoutes(new RouteConfigurationBuilder() {
            @Override
            public void configuration() {
                routeConfiguration().intercept().onWhen(e -> record("config1")).to("mock:never");
                routeConfiguration().intercept().onWhen(e -> record("config2")).to("mock:never");
            }
        });
        context.addRoutes(new RouteBuilder() {
            @Override
            public void configure() {
                intercept().onWhen(e -> record("builder")).to("mock:never");

                from("direct:a").routeId("a").process(e -> events.add("a1")).id("a1");
            }
        });
        context.start();

        // the intercepts of a route configuration run in reverse declaration order, before those of the RouteBuilder
        assertEquals(List.of("config2", "config1", "builder", "a1"), send("direct:a"));
    }

    @Test
    public void testInterceptInterceptsTheOutputOfTheInterceptsAfterIt() throws Exception {
        context.addRoutes(new RouteBuilder() {
            @Override
            public void configure() {
                intercept().process(e -> events.add("first")).id("first");
                intercept().process(e -> events.add("second")).id("second");

                from("direct:a").routeId("a").process(e -> events.add("a1")).id("a1");
            }
        });
        context.start();

        // the first intercept also intercepts the output of the second intercept, but not the other way around
        assertEquals(List.of("first", "first", "second", "a1"), send("direct:a"));
    }

    /**
     * Records the intercept in its onWhen predicate, which returns false, so the intercepts are recorded without
     * running their outputs (which other intercepts would intercept)
     */
    private boolean record(String name) {
        events.add(name);
        return false;
    }
}
