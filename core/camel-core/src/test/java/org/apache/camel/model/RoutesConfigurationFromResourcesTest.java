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
import org.apache.camel.builder.RouteConfigurationBuilder;
import org.apache.camel.spi.Resource;
import org.apache.camel.support.ResourceHelper;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;

/**
 * CAMEL-28101: route configurations are removed by the resource they were loaded from.
 */
public class RoutesConfigurationFromResourcesTest extends ContextTestSupport {

    private final Resource a = ResourceHelper.fromString("mem:a.yaml", "");
    private final Resource b = ResourceHelper.fromString("mem:b.yaml", "");

    @Override
    public boolean isUseRouteBuilder() {
        return false;
    }

    /**
     * A builder loaded from the resource (as a routes loader does), with the given route configurations: null for a
     * global one.
     */
    private static RouteConfigurationBuilder builder(Resource resource, String... ids) {
        RouteConfigurationBuilder builder = new RouteConfigurationBuilder() {
            @Override
            public void configuration() {
                for (String id : ids) {
                    (id != null ? routeConfiguration(id) : routeConfiguration())
                            .onException(IllegalArgumentException.class).handled(true).to("mock:" + id);
                }
            }
        };
        builder.setResource(resource);
        return builder;
    }

    private static RouteConfigurationBuilder javaBuilder(String id) {
        return new RouteConfigurationBuilder() {
            @Override
            public void configuration() {
                routeConfiguration(id).onException(IllegalArgumentException.class).handled(true).to("mock:" + id);
            }
        };
    }

    private List<String> ids() {
        return context.getRouteConfigurationDefinitions().stream().map(RouteConfigurationDefinition::getId).toList();
    }

    @Test
    public void testConfigurationsGetTheResourceOfTheBuilder() throws Exception {
        context.addRoutes(builder(a, null, "a1"));
        context.addRoutes(javaBuilder("java"));

        List<RouteConfigurationDefinition> list = context.getRouteConfigurationDefinitions();
        assertEquals(3, list.size());
        assertSame(a, list.get(0).getResource());
        assertSame(a, list.get(1).getResource());
        assertNull(list.get(2).getResource());
    }

    @Test
    public void testRemoveRouteConfigurationsFromResources() throws Exception {
        context.addRoutes(builder(a, null, "a1"));
        context.addRoutes(builder(b, null, "b1"));
        context.addRoutes(javaBuilder("java"));
        context.start();
        assertEquals(5, context.getRouteConfigurationDefinitions().size());

        // the global route configuration of a is removed too, and not the one of b
        context.removeRouteConfigurationsFromResources("mem:a.yaml");
        assertEquals(List.of("b1", "java"), ids().stream().filter(id -> id != null).toList());
        assertEquals(3, ids().size());
        assertSame(b, context.getRouteConfigurationDefinitions().get(0).getResource());

        // all those from a resource, not those added from Java
        context.removeRouteConfigurationsFromResources("*");
        assertEquals(List.of("java"), ids());
    }

    @Test
    public void testUpdateRemovesTheConfigurationsTheResourceNoLongerDeclares() throws Exception {
        context.addRoutes(builder(a, null, "a1", "a2"));
        context.addRoutes(builder(b, "b1"));
        context.start();

        // a now declares a2 only
        builder(a, "a2").updateRouteConfigurationsToCamelContext(context);
        assertEquals(List.of("b1", "a2"), ids());

        // a declares no route configuration at all
        builder(a).updateRouteConfigurationsToCamelContext(context);
        assertEquals(List.of("b1"), ids());
    }
}
