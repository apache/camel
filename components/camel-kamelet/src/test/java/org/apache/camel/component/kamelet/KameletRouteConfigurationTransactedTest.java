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
package org.apache.camel.component.kamelet;

import java.util.concurrent.atomic.AtomicInteger;

import org.apache.camel.NamedNode;
import org.apache.camel.Processor;
import org.apache.camel.Route;
import org.apache.camel.RoutesBuilder;
import org.apache.camel.builder.RouteConfigurationBuilder;
import org.apache.camel.component.mock.MockEndpoint;
import org.apache.camel.model.RouteDefinition;
import org.apache.camel.model.TransactedDefinition;
import org.apache.camel.spi.Policy;
import org.apache.camel.spi.Registry;
import org.apache.camel.test.junit6.CamelTestSupport;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;

/**
 * The transacted of a route configuration wraps the route that calls a Kamelet, not the Kamelet route, which inherits
 * the route configuration of the route that created it, so the exchange is not wrapped twice.
 */
public class KameletRouteConfigurationTransactedTest extends CamelTestSupport {

    private final CountingPolicy policy = new CountingPolicy();

    @Override
    protected void bindToRegistry(Registry registry) {
        registry.bind("configPolicy", policy);
    }

    @Test
    public void testKameletRouteIsNotWrapped() throws Exception {
        getMockEndpoint("mock:result").expectedBodiesReceived("Hello World");

        template.sendBody("direct:start", "World");

        MockEndpoint.assertIsSatisfied(context);

        // only the calling route is wrapped, and the exchange passes through the policy once
        assertEquals(1, policy.wraps.get());
        assertEquals(1, policy.calls.get());
        assertInstanceOf(TransactedDefinition.class, context.getRouteDefinition("test").getOutputs().get(0));
        RouteDefinition kamelet = context.getRouteDefinitions().stream()
                .filter(r -> Boolean.TRUE.equals(r.isKamelet()))
                .findFirst().orElseThrow();
        assertEquals("tx", kamelet.getRouteConfigurationId());
        assertFalse(kamelet.getOutputs().stream().anyMatch(TransactedDefinition.class::isInstance));
    }

    @Override
    protected RoutesBuilder createRouteBuilder() {
        return new RouteConfigurationBuilder() {
            @Override
            public void configure() {
                routeTemplate("greet")
                        .from("kamelet:source")
                        .setBody(simple("Hello ${body}"));

                from("direct:start").routeId("test")
                        .routeConfigurationId("tx")
                        .to("kamelet:greet")
                        .to("mock:result");
            }

            @Override
            public void configuration() {
                routeConfiguration("tx").transacted("configPolicy");
            }
        };
    }

    /**
     * Counts the routes it wraps and the exchanges that pass through it
     */
    private static final class CountingPolicy implements Policy {

        private final AtomicInteger wraps = new AtomicInteger();
        private final AtomicInteger calls = new AtomicInteger();

        @Override
        public void beforeWrap(Route route, NamedNode definition) {
            // noop
        }

        @Override
        public Processor wrap(Route route, Processor processor) {
            wraps.incrementAndGet();
            return exchange -> {
                calls.incrementAndGet();
                processor.process(exchange);
            };
        }
    }
}
