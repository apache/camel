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
package org.apache.camel.component.nats;

import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CopyOnWriteArrayList;

import io.nats.client.Connection;
import io.nats.client.Message;
import io.nats.client.Subscription;
import io.nats.client.impl.Headers;
import org.apache.camel.CamelContext;
import org.apache.camel.Exchange;
import org.apache.camel.test.junit6.CamelTestSupport;
import org.junit.jupiter.api.Test;

import static org.apache.camel.component.nats.NatsConsumerPullConsumerDeletedTest.FakeServer.proxy;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;

/**
 * The headers that the default header filter strategy maps between a Camel message and a NATS message: the Camel
 * headers (names starting with Camel or camel, in any case) stay on the Camel side, the other headers are mapped (no
 * server: the connection and the messages are stubs).
 */
class NatsHeaderFilterStrategyDefaultTest extends CamelTestSupport {

    private final List<Message> published = new CopyOnWriteArrayList<>();

    @Override
    protected CamelContext createCamelContext() throws Exception {
        CamelContext context = super.createCamelContext();
        context.getRegistry().bind("conn", proxy(Connection.class, (name, args) -> {
            if ("publish".equals(name) && args.length == 1 && args[0] instanceof Message message) {
                published.add(message);
            }
            return null;
        }));
        return context;
    }

    @Test
    void producerDoesNotSendCamelHeaders() {
        template.sendBodyAndHeaders("nats:out?connection=#conn", "hello", Map.of(
                "CamelHttpUri", "http://localhost/other",
                "camelFileName", "other.txt",
                "CAMELSQLQUERY", "select 1",
                "X-Business-Id", "42"));

        assertEquals(1, published.size());
        Headers headers = published.get(0).getHeaders();
        assertNotNull(headers);
        assertEquals(List.of("42"), headers.get("X-Business-Id"));
        assertFalse(headers.containsKeyIgnoreCase("CamelHttpUri"));
        assertFalse(headers.containsKeyIgnoreCase("camelFileName"));
        assertFalse(headers.containsKeyIgnoreCase("CAMELSQLQUERY"));
    }

    @Test
    void consumerDoesNotTakeCamelHeadersFromNatsMessage() throws Exception {
        Headers headers = new Headers()
                .add("CamelHttpUri", "http://localhost/other")
                .add("camelFileName", "other.txt")
                .add("cAmElHttpPath", "/other")
                .add(NatsConstants.NATS_SUBJECT, "other-subject")
                .add("X-Business-Id", "42");

        Exchange exchange = onMessage(headers);

        assertEquals("42", exchange.getMessage().getHeader("X-Business-Id"));
        assertNull(exchange.getMessage().getHeader("CamelHttpUri"));
        assertNull(exchange.getMessage().getHeader("camelFileName"));
        assertNull(exchange.getMessage().getHeader("cAmElHttpPath"));
        // the subject the message was received on, set by the consumer, is kept
        assertEquals("in", exchange.getMessage().getHeader(NatsConstants.NATS_SUBJECT));
    }

    private Exchange onMessage(Headers headers) throws Exception {
        List<Exchange> received = new CopyOnWriteArrayList<>();
        NatsEndpoint endpoint = context.getEndpoint("nats:in", NatsEndpoint.class);
        NatsConsumer consumer = (NatsConsumer) endpoint.createConsumer(received::add);
        Connection connection = proxy(Connection.class, (name, args) -> null);
        consumer.new NatsConsumingTask(
                connection, endpoint.getConfiguration(), consumer.new Run(null)).new CamelNatsMessageHandler()
                .onMessage(message(headers));
        assertEquals(1, received.size());
        return received.get(0);
    }

    private static Message message(Headers headers) {
        Subscription subscription = proxy(Subscription.class, (name, args) -> null);
        return proxy(Message.class, (name, args) -> switch (name) {
            case "getSubject" -> "in";
            case "getData" -> "hello".getBytes(StandardCharsets.UTF_8);
            case "getSubscription" -> subscription;
            case "getSID" -> "1";
            case "getHeaders" -> headers;
            case "hasHeaders" -> true;
            default -> null;
        });
    }
}
