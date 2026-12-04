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

import org.apache.camel.ContextTestSupport;
import org.apache.camel.Exchange;
import org.apache.camel.builder.RouteBuilder;
import org.apache.camel.builder.RouteConfigurationBuilder;
import org.apache.camel.spi.Resource;
import org.apache.camel.support.ResourceHelper;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Global route configurations (without an id) must stay global when route configurations are looked up, updated and
 * removed.
 */
public class RoutesConfigurationGlobalUpdateTest extends ContextTestSupport {

    @Override
    public boolean isUseRouteBuilder() {
        return false;
    }

    private static RouteConfigurationBuilder configuration(String id, String uri) {
        return configuration(id, uri, null);
    }

    private static RouteConfigurationBuilder configuration(String id, String uri, Resource resource) {
        return new RouteConfigurationBuilder() {
            @Override
            public void configuration() {
                RouteConfigurationDefinition rc = id != null ? routeConfiguration(id) : routeConfiguration();
                rc.setResource(resource);
                rc.onException(IllegalArgumentException.class).handled(true).to(uri);
            }
        };
    }

    private static RouteBuilder failingRoute(String routeId, String routeConfigurationId) {
        return new RouteBuilder() {
            @Override
            public void configure() {
                RouteDefinition route = from("direct:" + routeId).routeId(routeId);
                if (routeConfigurationId != null) {
                    route.routeConfigurationId(routeConfigurationId);
                }
                route.throwException(new IllegalArgumentException("Forced"));
            }
        };
    }

    @Test
    public void testLookupDoesNotChangeGlobalConfiguration() throws Exception {
        context.addRoutes(configuration(null, "mock:global"));
        context.start();

        assertNull(context.getRouteConfigurationDefinition("doesNotExist"));
        RouteConfigurationDefinition global = context.getRouteConfigurationDefinitions().get(0);
        assertNull(global.getId(), "A lookup must not assign an id to a global route configuration");
        assertSame(global, context.getRouteConfigurationDefinition(null));

        // a route added after the lookup still uses the global route configuration
        context.addRoutes(failingRoute("a", null));
        getMockEndpoint("mock:global").expectedBodiesReceived("Hello");
        template.sendBody("direct:a", "Hello");
        assertMockEndpointsSatisfied();
    }

    @Test
    public void testRemoveGlobalConfiguration() throws Exception {
        context.addRoutes(configuration(null, "mock:global"));
        context.start();

        RouteConfigurationDefinition global = context.getRouteConfigurationDefinitions().get(0);
        context.removeRouteConfiguration(global);
        assertTrue(context.getRouteConfigurationDefinitions().isEmpty());

        // a route added afterwards has no route configuration
        context.addRoutes(failingRoute("a", null));
        getMockEndpoint("mock:global").expectedMessageCount(0);
        Exchange out = template.send("direct:a", e -> e.getMessage().setBody("Hello"));
        assertInstanceOf(IllegalArgumentException.class, out.getException());
        assertMockEndpointsSatisfied();
    }

    @Test
    public void testRemoveGlobalConfigurationByAnotherInstance() throws Exception {
        context.addRoutes(configuration(null, "mock:global"));
        context.addRoutes(configuration("myConfig", "mock:myConfig"));
        context.start();

        // remove by a global route configuration that is not in the model (as a reload does)
        context.removeRouteConfiguration(new RouteConfigurationDefinition());
        assertEquals(1, context.getRouteConfigurationDefinitions().size());
        assertEquals("myConfig", context.getRouteConfigurationDefinitions().get(0).getId());
    }

    @Test
    public void testUpdateGlobalConfiguration() throws Exception {
        context.addRoutes(configuration(null, "mock:global"));
        context.start();

        configuration(null, "mock:global2").updateRouteConfigurationsToCamelContext(context);
        assertEquals(1, context.getRouteConfigurationDefinitions().size(), "The global configuration is replaced");
        assertNull(context.getRouteConfigurationDefinitions().get(0).getId());

        configuration(null, "mock:global3").updateRouteConfigurationsToCamelContext(context);
        assertEquals(1, context.getRouteConfigurationDefinitions().size(), "The global configuration is replaced");

        context.addRoutes(failingRoute("a", null));
        getMockEndpoint("mock:global").expectedMessageCount(0);
        getMockEndpoint("mock:global2").expectedMessageCount(0);
        getMockEndpoint("mock:global3").expectedBodiesReceived("Hello");
        template.sendBody("direct:a", "Hello");
        assertMockEndpointsSatisfied();
    }

    @Test
    public void testUpdateGlobalConfigurationOfSameResource() throws Exception {
        Resource a = ResourceHelper.fromString("mem:a.yaml", "");
        Resource b = ResourceHelper.fromString("mem:b.yaml", "");
        context.addRoutes(configuration(null, "mock:a", a));
        context.addRoutes(configuration(null, "mock:b", b));
        context.start();

        // only the global configuration of resource a is replaced
        configuration(null, "mock:a2", a).updateRouteConfigurationsToCamelContext(context);
        assertEquals(2, context.getRouteConfigurationDefinitions().size());
        RouteConfigurationDefinition first = context.getRouteConfigurationDefinitions().get(0);
        RouteConfigurationDefinition second = context.getRouteConfigurationDefinitions().get(1);
        assertEquals("mem:b.yaml", first.getResource().getLocation());
        assertEquals("mem:a.yaml", second.getResource().getLocation());
        assertEquals("mock:a2", ((ToDefinition) second.getOnExceptions().get(0).getOutputs().get(0)).getUri());
    }

    @Test
    public void testUpdateNamedConfigurationKeepsGlobal() throws Exception {
        context.addRoutes(configuration(null, "mock:global"));
        context.addRoutes(configuration("myConfig", "mock:myConfig"));
        context.addRoutes(failingRoute("a", null));
        context.start();

        // a reload of the file with the named configuration
        configuration("myConfig", "mock:myConfig2").updateRouteConfigurationsToCamelContext(context);
        assertEquals(2, context.getRouteConfigurationDefinitions().size());
        assertFalse(context.getRouteConfigurationDefinitions().stream().anyMatch(rc -> rc.getId() != null
                && !rc.getId().equals("myConfig")),
                "The global configuration must not get an id");

        // the routes are added again after the reload
        context.getRouteController().removeAllRoutes();
        context.addRoutes(failingRoute("a", null));
        context.addRoutes(failingRoute("b", "myConfig"));

        getMockEndpoint("mock:global").expectedBodiesReceived("Hello a");
        getMockEndpoint("mock:myConfig").expectedMessageCount(0);
        getMockEndpoint("mock:myConfig2").expectedBodiesReceived("Hello b");
        template.sendBody("direct:a", "Hello a");
        template.sendBody("direct:b", "Hello b");
        assertMockEndpointsSatisfied();
    }
}
