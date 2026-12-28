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
package org.apache.camel.component.discord;

import java.util.concurrent.CountDownLatch;

import org.apache.camel.Exchange;
import org.apache.camel.builder.RouteBuilder;
import org.apache.camel.component.discord.client.RawWebSocketServer.Peer;
import org.apache.camel.util.json.JsonArray;
import org.apache.camel.util.json.JsonObject;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

/** Each consumer has a message of its own, also when several get it from one session. */
class DiscordConsumerMessageCopyTest extends DiscordConsumerFixture {

    private static final String HELLO = message("0", "{\"id\":\"7\",\"username\":\"ann\"}",
            "\"content\":\"hello\",\"attachments\":[{\"id\":\"4\"}]");

    @Test
    void consumersOfOneChannelDoNotShareTheMessage() throws Exception {
        CountDownLatch changed = new CountDownLatch(1);
        context.addRoutes(new RouteBuilder() {
            @Override
            public void configure() {
                from(uri("1", "")).process(exchange -> {
                    if ("hello".equals(exchange.getMessage().getBody())) {
                        change(exchange.getProperty(DiscordConstants.RAW_MESSAGE, JsonObject.class));
                        changed.countDown();
                    }
                });
                from(uri("1", "&ignoreBots=false")).process(exchange -> {
                    // holds the first message, so that the second one is still queued when the other route changes it
                    awaitLatch(changed);
                    received.add(exchange);
                });
            }
        });
        Peer peer = connect(context::start);

        send(peer, text("blocker"));
        send(peer, HELLO);

        awaitBodies("blocker", "hello");
        assertUnchanged(received.get(1));
    }

    @Test
    void theMessageCanChangeOnceItIsDelivered() throws Exception {
        CountDownLatch changed = new CountDownLatch(1);
        startRoute("", exchange -> {
            awaitLatch(changed);
            received.add(exchange);
        });
        JsonObject message = json(HELLO);
        deliver(text("blocker"));

        consumer().onMessage(message, OWN_ID);
        change(message);
        changed.countDown();

        awaitBodies("blocker", "hello");
        assertUnchanged(received.get(1));
    }

    @Test
    void aMessageThatCannotBeCopiedIsReported() throws Exception {
        startRoute("", received::add);
        JsonObject endless = json(text("endless"));
        endless.put("self", endless);

        consumer().onMessage(endless, OWN_ID);
        deliver(text("good"));

        awaitBodies("good");
        assertThat(failures.exceptions).singleElement().isInstanceOf(DiscordException.class);
        assertThat(failures.exceptions.get(0)).hasNoCause().hasNoSuppressedExceptions();
        assertThat(failures.exceptions.get(0).toString()).doesNotContain("endless");
    }

    private static void change(JsonObject message) {
        message.remove("content");
        ((JsonObject) message.get("author")).put("username", "changed");
        ((JsonObject) ((JsonArray) message.get("attachments")).get(0)).put("id", "changed");
    }

    private static void assertUnchanged(Exchange exchange) {
        assertThat(exchange.getMessage().getHeader(DiscordConstants.AUTHOR_NAME)).isEqualTo("ann");
        assertThat(exchange.getProperty(DiscordConstants.RAW_MESSAGE)).isEqualTo(json(HELLO));
    }
}
