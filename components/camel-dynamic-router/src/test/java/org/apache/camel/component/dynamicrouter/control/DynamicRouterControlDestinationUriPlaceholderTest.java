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
package org.apache.camel.component.dynamicrouter.control;

import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.util.Properties;

import org.apache.camel.CamelContext;
import org.apache.camel.Predicate;
import org.apache.camel.ProducerTemplate;
import org.apache.camel.builder.RouteBuilder;
import org.apache.camel.component.mock.MockEndpoint;
import org.apache.camel.test.infra.core.CamelContextExtension;
import org.apache.camel.test.infra.core.DefaultCamelContextExtension;
import org.apache.camel.test.infra.core.annotations.ContextFixture;
import org.apache.camel.test.infra.core.annotations.RouteFixture;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.RegisterExtension;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * The destination URI of a subscription set through a control message (its body or the
 * {@code CamelDynamicRouterDestinationUri} header) is Exchange content, so a property placeholder ({@code {{...}}}) in
 * it is kept literal when the Dynamic Router routes to it. This matches the shared recipient-list behaviour of
 * CAMEL-25810. A placeholder belongs in the route or in configuration (for example in the {@code destinationUri}
 * endpoint option), not in a value carried by a message.
 */
public class DynamicRouterControlDestinationUriPlaceholderTest {

    @RegisterExtension
    static CamelContextExtension contextExtension = new DefaultCamelContextExtension();

    CamelContext context;

    ProducerTemplate template;

    @ContextFixture
    public void setupContext(CamelContext context) {
        Properties properties = new Properties();
        properties.setProperty("a", "resolved");
        context.getPropertiesComponent().setInitialProperties(properties);
        context.getRegistry().bind("alwaysTrue", Predicate.class, (Predicate) exchange -> true);
    }

    @RouteFixture
    public void createRouteBuilder(CamelContext context) throws Exception {
        context.addRoutes(new RouteBuilder() {
            @Override
            public void configure() {
                from("direct:start").to("dynamic-router:test?synchronous=true");
            }
        });
    }

    @BeforeEach
    void setUp() {
        context = contextExtension.getContext();
        template = contextExtension.getProducerTemplate();
    }

    @Test
    void subscriptionDestinationUriFromMessageIsKeptLiteral() {
        // subscribe with a destinationUri that carries a placeholder, through the control message (Exchange content)
        DynamicRouterControlMessage subscription = DynamicRouterControlMessage.Builder.newBuilder()
                .subscribeChannel("test")
                .subscriptionId("literalDestination")
                .destinationUri("mock:{{a}}")
                .priority(1)
                .predicateBean("alwaysTrue")
                .build();
        template.sendBody("dynamic-router-control:subscribe", subscription);

        template.sendBody("direct:start", "hello");

        // the destinationUri is kept literal, so the endpoint uri still carries the (uri-encoded) {{a}} token
        MockEndpoint literal = context.getEndpoints().stream()
                .filter(e -> e.getEndpointUri().startsWith("mock:")
                        && URLDecoder.decode(e.getEndpointUri(), StandardCharsets.UTF_8).contains("{{a}}"))
                .map(MockEndpoint.class::cast)
                .findFirst()
                .orElse(null);
        assertNotNull(literal, "the subscription destinationUri must be kept literal (mock:{{a}})");
        assertEquals(1, literal.getReceivedCounter(), "the literal recipient received the message");
        assertTrue(context.getEndpoints().stream()
                .filter(e -> e.getEndpointUri().startsWith("mock:"))
                .noneMatch(e -> e.getEndpointUri().contains("resolved")),
                "the placeholder in the subscription destinationUri must not be resolved");
    }
}
