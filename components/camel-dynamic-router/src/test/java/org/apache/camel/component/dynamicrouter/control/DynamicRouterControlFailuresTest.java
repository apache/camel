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

import java.util.Map;

import org.apache.camel.CamelContext;
import org.apache.camel.CamelExecutionException;
import org.apache.camel.ProducerTemplate;
import org.apache.camel.builder.RouteBuilder;
import org.apache.camel.test.infra.core.CamelContextExtension;
import org.apache.camel.test.infra.core.DefaultCamelContextExtension;
import org.apache.camel.test.infra.core.annotations.RouteFixture;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.RegisterExtension;

import static org.apache.camel.component.dynamicrouter.control.DynamicRouterControlConstants.CONTROL_SUBSCRIBE_CHANNEL;
import static org.apache.camel.component.dynamicrouter.control.DynamicRouterControlConstants.CONTROL_SUBSCRIPTION_ID;
import static org.apache.camel.component.dynamicrouter.control.DynamicRouterControlConstants.ERROR_NO_SUBSCRIBE_CHANNEL;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Control operations that cannot be done fail the exchange with an exception that names the channel and the
 * subscription ID, instead of returning an error text as the message body.
 */
public class DynamicRouterControlFailuresTest {

    @RegisterExtension
    static CamelContextExtension contextExtension = new DefaultCamelContextExtension();

    ProducerTemplate template;

    @RouteFixture
    public void createRouteBuilder(CamelContext context) throws Exception {
        context.addRoutes(new RouteBuilder() {
            @Override
            public void configure() {
                from("direct:subscribe")
                        .to("dynamic-router-control:subscribe?destinationUri=mock:a&priority=1&predicate=true");
                from("direct:update")
                        .to("dynamic-router-control:update?destinationUri=mock:b&priority=2&predicate=true");
                from("direct:unsubscribe").to("dynamic-router-control:unsubscribe");
                from("direct:list").to("dynamic-router-control:list");
                from("direct:statistics").to("dynamic-router-control:statistics");
            }
        });
    }

    @BeforeEach
    void setUp() {
        template = contextExtension.getProducerTemplate();
    }

    private Object send(String uri, String channel, String subscriptionId) {
        return template.requestBodyAndHeaders(uri, "",
                Map.of(CONTROL_SUBSCRIBE_CHANNEL, channel, CONTROL_SUBSCRIPTION_ID, subscriptionId));
    }

    private static IllegalArgumentException assertFails(Runnable runnable) {
        CamelExecutionException ex = assertThrows(CamelExecutionException.class, runnable::run);
        return assertInstanceOf(IllegalArgumentException.class, ex.getCause());
    }

    @Test
    void subscribeWithExistingIdFails() {
        assertEquals("sub", send("direct:subscribe", "duplicate", "sub"));

        IllegalArgumentException e = assertFails(() -> send("direct:subscribe", "duplicate", "sub"));
        assertEquals("Cannot subscribe with ID 'sub' on channel 'duplicate': a subscription with this ID already "
                     + "exists. Use update to change the subscription.",
                e.getMessage());

        // the same ID on another channel is another subscription
        assertEquals("sub", send("direct:subscribe", "duplicate2", "sub"));
        // to change the subscription, use update
        assertEquals("sub", send("direct:update", "duplicate", "sub"));
        assertTrue(send("direct:list", "duplicate", "sub").toString().contains("mock:b"));
    }

    @Test
    void updateOfMissingIdFails() {
        IllegalArgumentException e = assertFails(() -> send("direct:update", "updateMissing", "nope"));
        assertEquals("Cannot update the subscription with ID 'nope' on channel 'updateMissing': no subscription with "
                     + "this ID exists. Use subscribe to add a new subscription.",
                e.getMessage());
        assertEquals("[]", send("direct:list", "updateMissing", "nope"));
    }

    @Test
    void unsubscribeOfUnknownIdFails() {
        assertEquals("sub", send("direct:subscribe", "unsubscribe", "sub"));

        IllegalArgumentException e = assertFails(() -> send("direct:unsubscribe", "unsubscribe", "nope"));
        assertEquals("No subscription with ID 'nope' exists on channel 'unsubscribe'", e.getMessage());

        assertEquals(true, send("direct:unsubscribe", "unsubscribe", "sub"));
        // a second unsubscribe fails, the subscription is gone
        e = assertFails(() -> send("direct:unsubscribe", "unsubscribe", "sub"));
        assertEquals("No subscription with ID 'sub' exists on channel 'unsubscribe'", e.getMessage());
    }

    @Test
    void unsubscribeOnUnknownChannelFails() {
        IllegalArgumentException e = assertFails(() -> send("direct:unsubscribe", "unknownChannel", "sub"));
        assertEquals("No subscription with ID 'sub' exists: channel 'unknownChannel' has no subscriptions",
                e.getMessage());
    }

    @Test
    void subscribeWithoutChannelFails() {
        CamelExecutionException ex = assertThrows(CamelExecutionException.class,
                () -> template.requestBodyAndHeader("direct:subscribe", "", CONTROL_SUBSCRIPTION_ID, "sub"));
        IllegalArgumentException e = assertInstanceOf(IllegalArgumentException.class, ex.getCause());
        assertEquals(String.format(ERROR_NO_SUBSCRIBE_CHANNEL, "add"), e.getMessage());
    }

    @Test
    void listAndStatisticsOfUnknownChannelAreEmpty() {
        assertEquals("[]", template.requestBodyAndHeader("direct:list", "", CONTROL_SUBSCRIBE_CHANNEL, "nobody"));
        assertEquals("[]", template.requestBodyAndHeader("direct:statistics", "", CONTROL_SUBSCRIBE_CHANNEL, "nobody"));
    }
}
