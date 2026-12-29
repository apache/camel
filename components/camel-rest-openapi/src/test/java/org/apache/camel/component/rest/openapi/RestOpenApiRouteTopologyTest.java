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
package org.apache.camel.component.rest.openapi;

import java.util.List;

import io.swagger.v3.oas.models.OpenAPI;
import io.swagger.v3.oas.models.Operation;
import org.apache.camel.AsyncCallback;
import org.apache.camel.Exchange;
import org.apache.camel.Processor;
import org.apache.camel.builder.RouteBuilder;
import org.apache.camel.component.platform.http.PlatformHttpConstants;
import org.apache.camel.component.platform.http.PlatformHttpEndpoint;
import org.apache.camel.component.platform.http.spi.PlatformHttpConsumer;
import org.apache.camel.component.platform.http.spi.PlatformHttpEngine;
import org.apache.camel.impl.DefaultCamelContext;
import org.apache.camel.spi.RouteTopologyDumper.TopologyEdge;
import org.apache.camel.support.DefaultConsumer;
import org.apache.camel.support.PluginHelper;
import org.apache.camel.support.processor.RestBindingAdvice;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * CAMEL-28999: the route topology has the calls from a contract-first Rest DSL to the routes of its operations.
 */
class RestOpenApiRouteTopologyTest {

    private DefaultCamelContext context;

    @BeforeEach
    void setUp() {
        context = new DefaultCamelContext();
        context.getRegistry().bind(PlatformHttpConstants.PLATFORM_HTTP_ENGINE_NAME, new NoopPlatformHttpEngine());
    }

    @AfterEach
    void tearDown() {
        context.stop();
    }

    private void addRoutes(boolean autoStartup) throws Exception {
        context.addRoutes(new RouteBuilder() {
            @Override
            public void configure() {
                from("direct:createOrder").routeId("createOrder").to("mock:out");
                from("direct:listUsers").routeId("listUsers").to("mock:out");
                from("direct:other").routeId("other").to("mock:out");
                from("rest-openapi:unmatched-request-handler.yaml?missingOperation=ignore").routeId("api")
                        .autoStartup(autoStartup).to("mock:api");
            }
        });
    }

    private List<TopologyEdge> edges() {
        return PluginHelper.getRouteTopologyDumper(context).dumpTopology(context).edges();
    }

    @Test
    void theOperationsThatHaveARouteAreCalled() throws Exception {
        addRoutes(true);
        context.start();

        assertThat(edges()).containsExactlyInAnyOrder(
                new TopologyEdge("api", "listUsers", "direct:listUsers", "internal", "call", null, null, true),
                new TopologyEdge("api", "createOrder", "direct:createOrder", "internal", "call", null, null, true));
    }

    @Test
    void aRouteThatIsNotStarted() throws Exception {
        addRoutes(false);
        context.start();

        assertThat(edges()).extracting(TopologyEdge::toRouteId).containsExactlyInAnyOrder("listUsers", "createOrder");
    }

    @Test
    void theComponentOfTheStrategy() throws Exception {
        DefaultRestOpenapiProcessorStrategy strategy = new DefaultRestOpenapiProcessorStrategy();
        strategy.setComponent("seda");
        context.getComponent("rest-openapi", RestOpenApiComponent.class).setRestOpenapiProcessorStrategy(strategy);
        addRoutes(true);
        context.addRoutes(new RouteBuilder() {
            @Override
            public void configure() {
                from("seda:listOrders").routeId("listOrders").to("mock:out");
            }
        });
        context.start();

        assertThat(edges()).extracting(TopologyEdge::toRouteId).containsExactly("listOrders");
    }

    @Test
    void aCustomStrategyCanSendSomewhereElse() throws Exception {
        context.getComponent("rest-openapi", RestOpenApiComponent.class)
                .setRestOpenapiProcessorStrategy(new DefaultRestOpenapiProcessorStrategy() {
                    @Override
                    public boolean process(
                            OpenAPI openAPI, Operation operation, String verb, String path, RestBindingAdvice binding,
                            Exchange exchange, AsyncCallback callback) {
                        callback.done(true);
                        return true;
                    }
                });
        addRoutes(true);
        context.start();

        assertThat(edges()).isEmpty();
    }

    private static final class NoopPlatformHttpEngine implements PlatformHttpEngine {
        @Override
        public PlatformHttpConsumer createConsumer(PlatformHttpEndpoint platformHttpEndpoint, Processor processor) {
            return new NoopPlatformHttpConsumer(platformHttpEndpoint, processor);
        }
    }

    private static final class NoopPlatformHttpConsumer extends DefaultConsumer implements PlatformHttpConsumer {
        NoopPlatformHttpConsumer(PlatformHttpEndpoint endpoint, Processor processor) {
            super(endpoint, processor);
        }

        @Override
        public PlatformHttpEndpoint getEndpoint() {
            return (PlatformHttpEndpoint) super.getEndpoint();
        }
    }
}
