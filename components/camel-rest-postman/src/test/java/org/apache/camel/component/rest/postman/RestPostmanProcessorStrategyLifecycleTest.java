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
package org.apache.camel.component.rest.postman;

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
 * A custom strategy set on the component is shared by every endpoint, so the component starts and stops it, while the
 * default strategy of an endpoint is started and stopped by its own consumer.
 */
class RestPostmanProcessorStrategyLifecycleTest {

    private static final String COLLECTION = "classpath:petstore-collection.json";
    private static final String PETS = "rest-postman:" + COLLECTION + "#getPetById";
    private static final String ADD = "rest-postman:" + COLLECTION + "#addPet?basePath=/v4";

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

    private void addRoutes() throws Exception {
        context.addRoutes(new RouteBuilder() {
            @Override
            public void configure() {
                from(PETS).routeId("pets").to("mock:pets");
                from(ADD).routeId("add").to("mock:add");
                from("direct:getPetById").to("mock:out");
                from("direct:addPet").to("mock:out");
            }
        });
    }

    private void removeRouteAdd() throws Exception {
        context.getRouteController().stopRoute("add");
        context.removeRoute("add");
    }

    @Test
    void testSharedStrategyOutlivesOneRoute() throws Exception {
        DefaultRestPostmanProcessorStrategy shared = new DefaultRestPostmanProcessorStrategy();
        shared.setMissingRequest("ignore");
        context.getComponent("rest-postman", RestPostmanComponent.class).setRestPostmanProcessorStrategy(shared);
        addRoutes();
        context.start();
        assertThat(shared.isStarted()).isTrue();

        // removing the route also stops and removes its endpoint, which must leave the shared strategy alone
        removeRouteAdd();
        assertThat(shared.isStarted()).isTrue();

        // the other endpoint still services its request with the shared strategy
        MockEndpoint out = context.getEndpoint("mock:out", MockEndpoint.class);
        out.expectedMessageCount(1);
        out.expectedHeaderReceived("petId", "42");
        RestPostmanEndpoint pets = context.getEndpoint(PETS, RestPostmanEndpoint.class);
        assertThat(pets.getPostmanProcessor().getStrategy()).isSameAs(shared);
        Exchange exchange = new DefaultExchange(context);
        exchange.getMessage().setHeader(Exchange.HTTP_PATH, "/v3/pet/42");
        exchange.getMessage().setHeader(Exchange.HTTP_METHOD, "GET");
        pets.getPostmanProcessor().process(exchange);
        out.assertIsSatisfied();

        // the component stops what it started
        context.stop();
        assertThat(shared.isStopped()).isTrue();
    }

    @Test
    void testDefaultStrategyIsStoppedWithItsRoute() throws Exception {
        addRoutes();
        context.start();

        RestPostmanProcessorStrategy pets
                = context.getEndpoint(PETS, RestPostmanEndpoint.class).getPostmanProcessor().getStrategy();
        RestPostmanProcessorStrategy add
                = context.getEndpoint(ADD, RestPostmanEndpoint.class).getPostmanProcessor().getStrategy();
        assertThat(pets).isNotSameAs(add);
        assertThat(((DefaultRestPostmanProcessorStrategy) add).isStarted()).isTrue();

        removeRouteAdd();
        assertThat(((DefaultRestPostmanProcessorStrategy) add).isStopped()).isTrue();
        assertThat(((DefaultRestPostmanProcessorStrategy) pets).isStarted()).isTrue();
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
