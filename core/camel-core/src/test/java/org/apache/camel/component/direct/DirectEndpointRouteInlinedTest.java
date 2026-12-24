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
package org.apache.camel.component.direct;

import org.apache.camel.ContextTestSupport;
import org.apache.camel.FailedToStartRouteException;
import org.apache.camel.Route;
import org.apache.camel.builder.RouteBuilder;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

public class DirectEndpointRouteInlinedTest extends ContextTestSupport {

    @Test
    public void testDirect() throws Exception {
        context.addRoutes(new RouteBuilder() {
            @Override
            public void configure() {
                from("direct:start").to("mock:result");
            }
        });
        context.start();

        // invoke start a 2nd time wont break stuff
        context.start();

        getMockEndpoint("mock:result").expectedMessageCount(1);

        template.sendBody("direct:start", "Hello World");

        assertMockEndpointsSatisfied();
    }

    @Test
    public void testDirectExistingExists() {

        FailedToStartRouteException e = assertThrows(FailedToStartRouteException.class,
                () -> {
                    context.addRoutes(new RouteBuilder() {
                        @Override
                        public void configure() {
                            from("direct:start").to("mock:result");

                            from("direct:start").to("mock:bar");
                        }
                    });
                }, "Should have thrown exception");

        assertTrue(e.getMessage().matches(
                "Failed to start route: route[0-9]+ because: Multiple consumers for the same endpoint is not allowed: direct://start"
                                          + ", already consumed by route: route[0-9]+"));
    }

    @Test
    public void testDirectExistingExistsNamesBothRoutesAndTheirSources() throws Exception {
        context.setSourceLocationEnabled(true);
        context.addRoutes(new RouteBuilder() {
            @Override
            public void configure() {
                from("direct:start").routeId("first").to("mock:result");
            }
        });

        // the file name without its extension and the line of the from above, as the route knows it
        String source = context.getRoute("first").getSourceLocationShort();
        assertNotNull(source, "The route should know its source location");
        assertTrue(source.matches("DirectEndpointRouteInlinedTest:[0-9]+"), source);

        FailedToStartRouteException e = assertThrows(FailedToStartRouteException.class,
                () -> {
                    context.addRoutes(new RouteBuilder() {
                        @Override
                        public void configure() {
                            from("direct:start").routeId("second").to("mock:bar");
                        }
                    });
                }, "Should have thrown exception");

        // the route that fails to start has its own from, on another line
        String failed = e.getLocation();
        assertNotNull(failed, "The exception should know the source location of the route that fails to start");
        assertTrue(failed.matches("DirectEndpointRouteInlinedTest:[0-9]+"), failed);
        assertNotEquals(source, failed);

        assertEquals("second", e.getRouteId());
        String expected = "Failed to start route: second (source: " + failed + ") because: Multiple consumers for the"
                          + " same endpoint is not allowed: direct://start, already consumed by route: first (source: "
                          + source + ")";
        assertEquals(expected, e.getMessage());
    }

    @Test
    public void testSameRouteBuilderClassAddedTwiceNamesTheSameSourceTwice() throws Exception {
        context.setSourceLocationEnabled(true);
        context.addRoutes(new StartRouteBuilder());

        Route first = context.getRoutes().get(0);
        String source = first.getSourceLocationShort();
        assertNotNull(source, "The route should know its source location");

        FailedToStartRouteException e = assertThrows(FailedToStartRouteException.class,
                () -> context.addRoutes(new StartRouteBuilder()), "Should have thrown exception");

        // both routes come from the same line of the same class, and each has its own id
        assertEquals(source, e.getLocation());
        assertNotEquals(first.getId(), e.getRouteId());
        String expected = "Failed to start route: " + e.getRouteId() + " (source: " + source + ") because: Multiple"
                          + " consumers for the same endpoint is not allowed: direct://start, already consumed by"
                          + " route: " + first.getId() + " (source: " + source + ")";
        assertEquals(expected, e.getMessage());
    }

    private static class StartRouteBuilder extends RouteBuilder {
        @Override
        public void configure() {
            from("direct:start").to("mock:result");
        }
    }

}
