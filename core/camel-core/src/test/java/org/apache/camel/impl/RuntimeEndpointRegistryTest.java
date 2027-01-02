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
package org.apache.camel.impl;

import org.apache.camel.CamelContext;
import org.apache.camel.ContextTestSupport;
import org.apache.camel.builder.RouteBuilder;
import org.apache.camel.component.mock.MockEndpoint;
import org.apache.camel.impl.engine.DefaultErrorRegistry;
import org.apache.camel.impl.engine.DefaultRuntimeEndpointRegistry;
import org.apache.camel.spi.ErrorRegistry;
import org.apache.camel.spi.EventNotifier;
import org.apache.camel.spi.RuntimeEndpointRegistry;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

public class RuntimeEndpointRegistryTest extends ContextTestSupport {

    @Override
    protected CamelContext createCamelContext() throws Exception {
        CamelContext camelContext = super.createCamelContext();
        camelContext.setRuntimeEndpointRegistry(new DefaultRuntimeEndpointRegistry());
        return camelContext;
    }

    @Test
    public void testRuntimeEndpointRegistry() throws Exception {
        RuntimeEndpointRegistry registry = context.getRuntimeEndpointRegistry();

        assertEquals(0, registry.getAllEndpoints(false).size());
        // we have 2 at the start as we have all endpoints for the route
        // consumers
        assertEquals(2, registry.getAllEndpoints(true).size());

        MockEndpoint mock = getMockEndpoint("mock:foo2");
        mock.expectedMessageCount(1);
        template.sendBodyAndHeader("seda:foo", "Hello World", "slip", "mock:foo2");
        mock.assertIsSatisfied();

        assertEquals(4, registry.getAllEndpoints(true).size());
        assertEquals(3, registry.getEndpointsPerRoute("foo", true).size());
        assertEquals(1, registry.getEndpointsPerRoute("bar", true).size());

        mock = getMockEndpoint("mock:bar2");
        mock.expectedMessageCount(1);
        template.sendBodyAndHeader("seda:bar", "Bye World", "slip", "mock:bar2");
        mock.assertIsSatisfied();

        assertEquals(6, registry.getAllEndpoints(true).size());
        assertEquals(3, registry.getEndpointsPerRoute("foo", true).size());
        assertEquals(3, registry.getEndpointsPerRoute("bar", true).size());
    }

    @Test
    public void testRuntimeEndpointRegistryIsRegisteredOnceAsEventNotifier() throws Exception {
        // normal path: only setRuntimeEndpointRegistry, so doInit must add it
        assertEquals(1, countEventNotifier(context, context.getRuntimeEndpointRegistry()));

        // bean path: already added with the other EventNotifier beans, as DefaultConfigurationConfigurer does
        // in camel-main, so doInit must not add it a second time (CAMEL-29142)
        DefaultRuntimeEndpointRegistry registry = new DefaultRuntimeEndpointRegistry();
        try (DefaultCamelContext camelContext = new DefaultCamelContext()) {
            camelContext.setRuntimeEndpointRegistry(registry);
            camelContext.getManagementStrategy().addEventNotifier(registry);
            camelContext.start();
            assertEquals(1, countEventNotifier(camelContext, registry));
        }
    }

    @Test
    public void testErrorRegistryIsRegisteredOnceAsEventNotifier() throws Exception {
        ErrorRegistry errorRegistry = new DefaultErrorRegistry();
        try (DefaultCamelContext camelContext = new DefaultCamelContext()) {
            camelContext.setErrorRegistry(errorRegistry);
            camelContext.getManagementStrategy().addEventNotifier((EventNotifier) errorRegistry);
            camelContext.start();
            assertEquals(1, countEventNotifier(camelContext, errorRegistry));
        }
    }

    private long countEventNotifier(CamelContext camelContext, Object notifier) {
        return camelContext.getManagementStrategy().getEventNotifiers().stream()
                .filter(n -> n == notifier)
                .count();
    }

    @Override
    protected RouteBuilder createRouteBuilder() {
        return new RouteBuilder() {
            @Override
            public void configure() {
                from("seda:foo").routeId("foo").to("mock:foo").recipientList(header("slip"));

                from("seda:bar").routeId("bar").to("mock:bar").recipientList(header("slip"));
            }
        };
    }
}
