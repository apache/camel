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

import org.apache.camel.Exchange;
import org.apache.camel.Processor;
import org.apache.camel.builder.RouteBuilder;
import org.apache.camel.component.mock.MockEndpoint;
import org.apache.camel.component.platform.http.PlatformHttpConstants;
import org.apache.camel.component.platform.http.PlatformHttpEndpoint;
import org.apache.camel.component.platform.http.spi.PlatformHttpConsumer;
import org.apache.camel.component.platform.http.spi.PlatformHttpEngine;
import org.apache.camel.impl.DefaultCamelContext;
import org.apache.camel.support.DefaultConsumer;
import org.apache.camel.support.DefaultExchange;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * A custom strategy set on the component is shared by every endpoint, so the component starts and stops it, while a
 * default or endpoint-specific strategy is started and stopped by its own consumer.
 */
class RestOpenApiProcessorStrategyLifecycleTest {

    private static final String SPEC = "unmatched-request-handler.yaml";
    private static final String API1 = "rest-openapi:" + SPEC + "?basePath=/api1";
    private static final String API2 = "rest-openapi:" + SPEC + "?basePath=/api2";

    private DefaultCamelContext context;

    @BeforeEach
    void setUp() {
        context = new DefaultCamelContext();
        // a platform-http engine that serves nothing, so the consumers are created as in a real runtime
        context.getRegistry().bind(PlatformHttpConstants.PLATFORM_HTTP_ENGINE_NAME, new NoopPlatformHttpEngine());
    }

    @AfterEach
    void tearDown() {
        context.stop();
    }

    private void addRoutes(String api2Uri) throws Exception {
        context.addRoutes(new RouteBuilder() {
            @Override
            public void configure() {
                from("direct:listUsers").to("mock:out");
                from("direct:listOrders").to("mock:out");
                from("direct:createOrder").to("mock:out");
                from(API1).routeId("api1").to("mock:api1");
                from(api2Uri).routeId("api2").to("mock:api2");
            }
        });
    }

    private void removeRouteApi2() throws Exception {
        context.getRouteController().stopRoute("api2");
        context.removeRoute("api2");
    }

    @Test
    void testSharedStrategyOutlivesOneRoute() throws Exception {
        DefaultRestOpenapiProcessorStrategy shared = new DefaultRestOpenapiProcessorStrategy();
        context.getComponent("rest-openapi", RestOpenApiComponent.class).setRestOpenapiProcessorStrategy(shared);
        addRoutes(API2);
        context.start();
        assertThat(shared.isStarted()).isTrue();
        assertThat(shared.getCamelContext()).isSameAs(context);

        // removing the route also stops and removes its endpoint, which must leave the shared strategy alone
        removeRouteApi2();
        assertThat(shared.isStarted()).isTrue();

        // the other endpoint still services its request with the shared strategy
        MockEndpoint out = context.getEndpoint("mock:out", MockEndpoint.class);
        out.expectedMessageCount(1);
        RestOpenApiEndpoint api1 = context.getEndpoint(API1, RestOpenApiEndpoint.class);
        assertThat(api1.getOpenApiProcessor().getRestOpenapiProcessorStrategy()).isSameAs(shared);
        Exchange exchange = new DefaultExchange(context);
        exchange.getMessage().setHeader(Exchange.HTTP_PATH, "/api1/users");
        exchange.getMessage().setHeader(Exchange.HTTP_METHOD, "GET");
        api1.getOpenApiProcessor().process(exchange);
        out.assertIsSatisfied();

        // the component stops what it started
        context.stop();
        assertThat(shared.isStopped()).isTrue();
    }

    @Test
    void testDefaultStrategyIsStoppedWithItsRoute() throws Exception {
        addRoutes(API2);
        context.start();

        RestOpenapiProcessorStrategy api1
                = context.getEndpoint(API1, RestOpenApiEndpoint.class).getOpenApiProcessor()
                        .getRestOpenapiProcessorStrategy();
        RestOpenapiProcessorStrategy api2
                = context.getEndpoint(API2, RestOpenApiEndpoint.class).getOpenApiProcessor()
                        .getRestOpenapiProcessorStrategy();
        assertThat(api1).isNotSameAs(api2);
        assertThat(((DefaultRestOpenapiProcessorStrategy) api2).isStarted()).isTrue();

        removeRouteApi2();
        assertThat(((DefaultRestOpenapiProcessorStrategy) api2).isStopped()).isTrue();
        assertThat(((DefaultRestOpenapiProcessorStrategy) api1).isStarted()).isTrue();
    }

    @Test
    void testSharedStrategySetAfterComponentStartIsStarted() throws Exception {
        context.start();
        DefaultRestOpenapiProcessorStrategy shared = new DefaultRestOpenapiProcessorStrategy();
        context.getComponent("rest-openapi", RestOpenApiComponent.class).setRestOpenapiProcessorStrategy(shared);
        addRoutes(API2);
        assertThat(shared.getCamelContext()).isSameAs(context);
        assertThat(shared.isStarted()).isTrue();

        removeRouteApi2();
        assertThat(shared.isStarted()).isTrue();

        context.stop();
        assertThat(shared.isStopped()).isTrue();
    }

    @Test
    void testEndpointCustomStrategyIsStoppedWithItsRoute() throws Exception {
        DefaultRestOpenapiProcessorStrategy endpointStrategy = new DefaultRestOpenapiProcessorStrategy();
        context.getRegistry().bind("endpointStrategy", endpointStrategy);
        String api2Uri = API2 + "&restOpenapiProcessorStrategy=#endpointStrategy";
        addRoutes(api2Uri);
        context.start();

        RestOpenapiProcessorStrategy api1
                = context.getEndpoint(API1, RestOpenApiEndpoint.class).getOpenApiProcessor()
                        .getRestOpenapiProcessorStrategy();
        assertThat(api1).isNotSameAs(endpointStrategy);
        assertThat(endpointStrategy.isStarted()).isTrue();

        removeRouteApi2();
        assertThat(endpointStrategy.isStopped()).isTrue();
        assertThat(((DefaultRestOpenapiProcessorStrategy) api1).isStarted()).isTrue();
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
