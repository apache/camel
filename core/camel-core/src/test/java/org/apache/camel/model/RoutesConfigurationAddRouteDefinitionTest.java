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
package org.apache.camel.model;

import java.util.List;

import org.apache.camel.ContextTestSupport;
import org.apache.camel.builder.DeadLetterChannelBuilder;
import org.apache.camel.builder.RouteBuilder;
import org.apache.camel.builder.RouteConfigurationBuilder;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

/**
 * A route added with {@link ModelCamelContext#addRouteDefinition(RouteDefinition)}, that is not prepared yet, gets the
 * route configurations of the CamelContext (CAMEL-28097).
 */
public class RoutesConfigurationAddRouteDefinitionTest extends ContextTestSupport {

    @Test
    public void testAddRouteDefinitionGlobalConfiguration() throws Exception {
        RouteDefinition route = new RouteDefinition();
        route.from("direct:added").routeId("added")
                .throwException(new IllegalArgumentException("Forced"));
        context.addRouteDefinition(route);

        getMockEndpoint("mock:global").expectedBodiesReceived("Hello World");
        getMockEndpoint("mock:named").expectedMessageCount(0);

        template.sendBody("direct:added", "Hello World");

        assertMockEndpointsSatisfied();
        assertEquals(List.of("<default>"), appliedIds("added"));
        assertEquals(1, onExceptions("added"));
    }

    @Test
    public void testAddRouteDefinitionNamedConfiguration() throws Exception {
        RouteDefinition route = new RouteDefinition();
        route.from("direct:addedNamed").routeId("addedNamed").routeConfigurationId("named")
                .throwException(new IllegalArgumentException("Forced"));
        context.addRouteDefinition(route);

        getMockEndpoint("mock:named").expectedBodiesReceived("Bye World");
        getMockEndpoint("mock:global").expectedMessageCount(0);

        template.sendBody("direct:addedNamed", "Bye World");

        assertMockEndpointsSatisfied();
        assertEquals(List.of("named"), appliedIds("addedNamed"));
        assertEquals(1, onExceptions("addedNamed"));
    }

    @Test
    public void testAddRouteDefinitionOwnErrorHandlerWins() throws Exception {
        RouteDefinition route = new RouteDefinition();
        route.from("direct:addedOwn").routeId("addedOwn").routeConfigurationId("dlc")
                .errorHandler(new DeadLetterChannelBuilder("mock:own"))
                .throwException(new IllegalArgumentException("Forced"));
        context.addRouteDefinition(route);

        getMockEndpoint("mock:own").expectedBodiesReceived("Hi World");
        getMockEndpoint("mock:dlc").expectedMessageCount(0);

        template.sendBody("direct:addedOwn", "Hi World");

        assertMockEndpointsSatisfied();
    }

    @Test
    public void testAddRouteDefinitionConfigurationErrorHandler() throws Exception {
        RouteDefinition route = new RouteDefinition();
        route.from("direct:addedDlc").routeId("addedDlc").routeConfigurationId("dlc")
                .throwException(new IllegalArgumentException("Forced"));
        context.addRouteDefinition(route);

        getMockEndpoint("mock:dlc").expectedBodiesReceived("Hi World");

        template.sendBody("direct:addedDlc", "Hi World");

        assertMockEndpointsSatisfied();
    }

    @Test
    public void testReAddPreparedRouteNotMergedTwice() throws Exception {
        RouteDefinition route = context.getRouteDefinition("builder");
        assertEquals(1, onExceptions("builder"));

        // the route from the route builder is prepared already, so adding it again does not merge again
        context.removeRouteDefinition(route);
        context.addRouteDefinition(route);

        getMockEndpoint("mock:global").expectedBodiesReceived("Hello Again");

        template.sendBody("direct:builder", "Hello Again");

        assertMockEndpointsSatisfied();
        assertEquals(1, onExceptions("builder"));
    }

    private List<String> appliedIds(String routeId) {
        return List.copyOf(context.getRouteDefinition(routeId).getAppliedRouteConfigurationIds());
    }

    private long onExceptions(String routeId) {
        return context.getRouteDefinition(routeId).getOutputs().stream()
                .filter(OnExceptionDefinition.class::isInstance)
                .count();
    }

    @Override
    protected RouteBuilder[] createRouteBuilders() {
        return new RouteBuilder[] {
                new RouteConfigurationBuilder() {
                    @Override
                    public void configuration() {
                        // global route configuration (no id)
                        routeConfiguration().onException(Exception.class).handled(true).to("mock:global");
                        // a route configuration with an id applies only to the routes that select it
                        routeConfiguration("named").onException(Exception.class).handled(true).to("mock:named");
                        routeConfiguration("dlc").errorHandler(deadLetterChannel("mock:dlc"));
                    }
                },
                new RouteBuilder() {
                    @Override
                    public void configure() {
                        from("direct:builder").routeId("builder")
                                .throwException(new IllegalArgumentException("Forced"));
                    }
                }
        };
    }

}
