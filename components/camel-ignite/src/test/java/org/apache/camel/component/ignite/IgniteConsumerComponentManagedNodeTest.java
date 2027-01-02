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
package org.apache.camel.component.ignite;

import java.util.UUID;
import java.util.concurrent.TimeUnit;
import java.util.function.BiConsumer;

import org.apache.camel.CamelContext;
import org.apache.camel.builder.RouteBuilder;
import org.apache.camel.component.ignite.events.IgniteEventsComponent;
import org.apache.camel.component.ignite.messaging.IgniteMessagingComponent;
import org.apache.camel.component.mock.MockEndpoint;
import org.apache.camel.impl.DefaultCamelContext;
import org.apache.camel.test.infra.ignite.services.IgniteService;
import org.apache.camel.test.infra.ignite.services.IgniteServiceFactory;
import org.apache.ignite.Ignite;
import org.apache.ignite.configuration.IgniteConfiguration;
import org.apache.ignite.events.EventType;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.RegisterExtension;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * The component starts its own Ignite node when it starts, which is after the consumers of the routes are created.
 */
class IgniteConsumerComponentManagedNodeTest {

    @RegisterExtension
    static IgniteService igniteService = IgniteServiceFactory.createService();

    private final String name = "managed-" + UUID.randomUUID();

    @Test
    void testMessagingConsumer() throws Exception {
        consume("ignite-messaging:" + name, new IgniteMessagingComponent(),
                (ignite, body) -> ignite.message().send(name, body));
    }

    @Test
    void testEventsConsumer() throws Exception {
        consume("ignite-events:" + name + "?events=EVT_CACHE_OBJECT_PUT", new IgniteEventsComponent(),
                (ignite, body) -> ignite.getOrCreateCache(name).put(body, body));
    }

    private void consume(String uri, AbstractIgniteComponent component, BiConsumer<Ignite, String> send)
            throws Exception {
        component.setIgniteConfiguration(createConfiguration());
        try (CamelContext context = new DefaultCamelContext()) {
            context.addComponent(uri.substring(0, uri.indexOf(':')), component);
            context.addRoutes(new RouteBuilder() {
                @Override
                public void configure() {
                    from(uri).routeId("consumer").to("mock:result");
                }
            });
            context.start();

            MockEndpoint mock = context.getEndpoint("mock:result", MockEndpoint.class);
            mock.expectedMessageCount(1);
            Ignite first = component.getIgnite();
            send.accept(first, "one");
            MockEndpoint.assertIsSatisfied(context, 20, TimeUnit.SECONDS);

            // a restarted component has a new node
            context.getRouteController().stopRoute("consumer");
            component.stop();
            // Ignite does not start a node with the same configuration object again
            component.setIgniteConfiguration(createConfiguration());
            component.start();
            context.getRouteController().startRoute("consumer");

            assertThat(component.getIgnite()).isNotSameAs(first);
            mock.reset();
            mock.expectedMessageCount(1);
            send.accept(component.getIgnite(), "two");
            MockEndpoint.assertIsSatisfied(context, 20, TimeUnit.SECONDS);
        }
    }

    private static IgniteConfiguration createConfiguration() {
        IgniteConfiguration configuration = igniteService.createConfiguration();
        configuration.setIncludeEventTypes(EventType.EVT_CACHE_OBJECT_PUT);
        return configuration;
    }
}
