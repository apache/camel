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
import org.apache.camel.builder.AdviceWith;
import org.apache.camel.builder.RouteBuilder;
import org.apache.camel.builder.RouteConfigurationBuilder;
import org.apache.camel.model.ModelCamelContext;
import org.apache.camel.model.RouteDefinition;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

/**
 * The intercept of a route when the route is stopped and started, when it is created again from the same definition,
 * and when CamelContext is restarted.
 */
public class InterceptRouteLifecycleTest extends ContextTestSupport {

    private final List<String> events = new CopyOnWriteArrayList<>();

    @Override
    public boolean isUseRouteBuilder() {
        return false;
    }

    private List<String> send(String uri) {
        events.clear();
        template.send(uri, e -> e.getMessage().setBody("Hello"));
        return List.copyOf(events);
    }

    private void restartContext() {
        context.stop();
        context.start();
        // the producer template caches the producers of the endpoints from before the restart
        template.stop();
        template = context.createProducerTemplate();
    }

    private void addRoute() throws Exception {
        context.addRoutes(new RouteBuilder() {
            @Override
            public void configure() {
                intercept().process(e -> events.add("intercept"));

                from("direct:a").routeId("a").process(e -> events.add("a1")).id("a1");
            }
        });
    }

    @Test
    public void testStopStartRoute() throws Exception {
        addRoute();
        context.start();
        assertEquals(List.of("intercept", "a1"), send("direct:a"));

        context.getRouteController().stopRoute("a");
        context.getRouteController().startRoute("a");
        assertEquals(List.of("intercept", "a1"), send("direct:a"));
    }

    @Test
    public void testCamelContextRestart() throws Exception {
        addRoute();
        context.start();
        assertEquals(List.of("intercept", "a1"), send("direct:a"));

        restartContext();
        assertEquals(List.of("intercept", "a1"), send("direct:a"));

        restartContext();
        assertEquals(List.of("intercept", "a1"), send("direct:a"));
    }

    @Test
    public void testCamelContextRestartRouteConfiguration() throws Exception {
        context.addRoutes(new RouteConfigurationBuilder() {
            @Override
            public void configuration() {
                routeConfiguration().intercept().process(e -> events.add("intercept"));
            }
        });
        context.addRoutes(new RouteBuilder() {
            @Override
            public void configure() {
                from("direct:a").routeId("a").process(e -> events.add("a1")).id("a1");
            }
        });
        context.start();
        assertEquals(List.of("intercept", "a1"), send("direct:a"));

        restartContext();
        assertEquals(List.of("intercept", "a1"), send("direct:a"));
    }

    @Test
    public void testRemoveAndAddSameRouteDefinition() throws Exception {
        addRoute();
        context.start();
        assertEquals(List.of("intercept", "a1"), send("direct:a"));

        ModelCamelContext mcc = (ModelCamelContext) context;
        RouteDefinition definition = mcc.getRouteDefinition("a");
        mcc.removeRouteDefinition(definition);
        mcc.addRouteDefinition(definition);
        assertEquals(List.of("intercept", "a1"), send("direct:a"));
    }

    @Test
    public void testAdviceWithAfterStart() throws Exception {
        addRoute();
        context.start();
        assertEquals(List.of("intercept", "a1"), send("direct:a"));

        AdviceWith.adviceWith(context, "a", a -> a.weaveAddLast().process(e -> events.add("a2")).id("a2"));
        assertEquals(List.of("intercept", "a1", "intercept", "a2"), send("direct:a"));
    }

    @Test
    public void testAdviceWithAfterStartRouteConfiguration() throws Exception {
        context.addRoutes(new RouteConfigurationBuilder() {
            @Override
            public void configuration() {
                routeConfiguration().intercept().process(e -> events.add("intercept"));
            }
        });
        context.addRoutes(new RouteBuilder() {
            @Override
            public void configure() {
                from("direct:a").routeId("a").process(e -> events.add("a1")).id("a1");
            }
        });
        context.start();
        assertEquals(List.of("intercept", "a1"), send("direct:a"));

        AdviceWith.adviceWith(context, "a", a -> a.weaveAddLast().process(e -> events.add("a2")).id("a2"));
        assertEquals(List.of("intercept", "a1", "intercept", "a2"), send("direct:a"));
    }
}
