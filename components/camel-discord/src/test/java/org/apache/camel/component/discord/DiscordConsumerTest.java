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

import java.util.List;
import java.util.Map;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.stream.IntStream;

import org.apache.camel.Exchange;
import org.apache.camel.Message;
import org.apache.camel.builder.RouteBuilder;
import org.apache.camel.component.discord.client.RawWebSocketServer.Peer;
import org.apache.camel.impl.engine.PooledExchangeFactory;
import org.apache.camel.util.json.JsonObject;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import static org.assertj.core.api.Assertions.assertThat;

/** What becomes an exchange, and how it looks. */
class DiscordConsumerTest extends DiscordConsumerFixture {

    private static final String PERSON = "{\"id\":\"7\",\"username\":\"ann\"}";
    private static final String BOT = "{\"id\":\"8\",\"username\":\"robot\",\"bot\":true}";
    private static final String MYSELF = "{\"id\":\"42\",\"username\":\"me\",\"bot\":true}";
    // is routed always, so whatever was sent before it has been handled when it arrives
    private static final String LAST = message("0", PERSON, "\"content\":\"last\"");

    @Test
    void buildsTheExchange() throws Exception {
        startRoute("", received::add);
        JsonObject message
                = json("""
                        {"id":"5","channel_id":"1","guild_id":"3","type":0,"content":"hello","timestamp":"2026-12-22T10:00:00.123000+00:00",
                         "author":{"id":"7","username":"ann","global_name":"Ann B.","bot":false},"attachments":[]}""");

        consumer().onMessage(message, OWN_ID);

        awaitBodies("hello");
        Exchange exchange = received.get(0);
        assertThat(exchange.getMessage().getHeaders()).containsOnly(
                header(DiscordConstants.MESSAGE_ID, "5"),
                header(DiscordConstants.CHANNEL_ID, "1"),
                header(DiscordConstants.GUILD_ID, "3"),
                header(DiscordConstants.AUTHOR_ID, "7"),
                header(DiscordConstants.AUTHOR_NAME, "Ann B."),
                header(DiscordConstants.AUTHOR_IS_BOT, false),
                header(DiscordConstants.TIMESTAMP, "2026-12-22T10:00:00.123000+00:00"));
        assertThat(exchange.getProperty(DiscordConstants.RAW_MESSAGE)).isEqualTo(message);
        assertThat(exchange.getFromRouteId()).isEqualTo(ROUTE);
    }

    @ParameterizedTest
    @ValueSource(strings = { PERSON, "{\"id\":\"7\",\"username\":\"ann\",\"global_name\":null}" })
    void theUserNameStandsInForAMissingDisplayName(String author) throws Exception {
        startRoute("", received::add);

        deliver(message("0", author, "\"content\":\"last\""));

        assertThat(awaitLast().getHeader(DiscordConstants.AUTHOR_NAME)).isEqualTo("ann");
    }

    @Test
    void aMessageOutsideAGuildHasNoGuildHeader() throws Exception {
        startRoute("", received::add);

        deliver(LAST);

        assertThat(awaitLast().getHeaders()).doesNotContainKey(DiscordConstants.GUILD_ID);
    }

    @ParameterizedTest
    @ValueSource(strings = { "true", "false" })
    void ignoresItsOwnMessages(String ignoreBots) throws Exception {
        startRoute("&ignoreBots=" + ignoreBots, received::add);

        deliver(message("0", MYSELF, "\"content\":\"own\""));
        deliver(message("0", "{\"id\":\"42\"}", "\"content\":\"own, without a bot flag\""));
        deliver(LAST);

        awaitLast();
    }

    @Test
    void ignoresBotsAndWebhooksByDefault() throws Exception {
        startRoute("", received::add);

        deliver(message("0", BOT, "\"content\":\"bot\""));
        deliver(message("0", PERSON, "\"content\":\"webhook\",\"webhook_id\":\"6\""));
        deliver(LAST);

        awaitLast();
    }

    @Test
    void readsBotsWhenAskedTo() throws Exception {
        startRoute("&ignoreBots=false", received::add);

        deliver(message("0", BOT, "\"content\":\"bot\""));
        deliver(message("0", PERSON, "\"content\":\"webhook\",\"webhook_id\":\"6\""));

        awaitBodies("bot", "webhook");
        assertThat(received.get(0).getMessage().getHeader(DiscordConstants.AUTHOR_IS_BOT)).isEqualTo(true);
    }

    @ParameterizedTest
    @ValueSource(strings = { PERSON, "{\"id\":\"7\",\"username\":\"ann\",\"bot\":null}" })
    void aMissingBotFlagIsAPerson(String author) throws Exception {
        startRoute("", received::add);

        deliver(message("0", author, "\"content\":\"last\",\"webhook_id\":null"));

        assertThat(awaitLast().getHeader(DiscordConstants.AUTHOR_IS_BOT)).isEqualTo(false);
    }

    @Test
    void ignoresSystemMessages() throws Exception {
        startRoute("", received::add);

        deliver(message("7", PERSON, "\"content\":\"joined\""));
        deliver(LAST);

        awaitLast();
    }

    @Test
    void routesReplies() throws Exception {
        startRoute("", received::add);

        deliver(message("19", PERSON, "\"content\":\"reply\""));

        awaitBodies("reply");
    }

    @ParameterizedTest
    @ValueSource(strings = { "\"content\":\"\",\"attachments\":[{\"id\":\"4\"}]", "\"content\":null", "\"embeds\":[]" })
    void routesAMessageWithoutText(String fields) throws Exception {
        startRoute("", received::add);

        deliver(message("0", PERSON, fields));

        awaitBodies("");
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "{}",
            "{\"type\":0,\"content\":\"no author\"}",
            "{\"type\":0,\"content\":\"odd author\",\"author\":\"ann\"}",
            "{\"type\":0,\"content\":\"no author id\",\"author\":{\"username\":\"ann\"}}",
            "{\"type\":0,\"content\":\"odd author id\",\"author\":{\"id\":7}}",
            "{\"type\":\"0\",\"content\":\"odd type\",\"author\":{\"id\":\"7\"}}",
            "{\"content\":\"no type\",\"author\":{\"id\":\"7\"}}" })
    void ignoresAMessageWithoutATypeOrAnAuthor(String message) throws Exception {
        startRoute("", received::add);

        deliver(message);
        deliver(LAST);

        awaitLast();
        assertThat(failures.exceptions).isEmpty();
    }

    @Test
    void leavesOutHeadersThatAreMissingOrMalformed() throws Exception {
        startRoute("", received::add);

        deliver("{\"type\":0,\"id\":5,\"timestamp\":{},\"guild_id\":null,\"content\":\"last\",\"author\":{\"id\":\"7\"}}");

        assertThat(awaitLast().getHeaders())
                .containsOnlyKeys(DiscordConstants.AUTHOR_ID, DiscordConstants.AUTHOR_IS_BOT);
    }

    @Test
    @SuppressWarnings("deprecation")
    void givesPooledExchangesBack() throws Exception {
        PooledExchangeFactory factory = new PooledExchangeFactory();
        context.getCamelContextExtension().setExchangeFactory(factory);
        startRoute("", exchange -> {
            received.add(exchange);
            if ("fails".equals(exchange.getMessage().getBody())) {
                throw new IllegalStateException("on purpose");
            }
        });

        deliver(text("fails"));
        IntStream.range(0, 3).forEach(i -> deliver(text("works")));

        waitFor().until(() -> received.size() == 4);
        assertThat(List.copyOf(received)).allSatisfy(exchange -> assertThat(exchange).isSameAs(received.get(0)));
    }

    private Message awaitLast() {
        awaitBodies("last");
        return received.get(0).getMessage();
    }

    private static Map.Entry<String, Object> header(String name, Object value) {
        return Map.entry(name, value);
    }

    @Test
    void severalRoutesCanConsumeTheSameChannel() throws Exception {
        List<Object> other = new CopyOnWriteArrayList<>();
        addRoute(true, "", received::add);
        context.addRoutes(new RouteBuilder() {
            @Override
            public void configure() {
                from(uri("1", "&exceptionHandler=#failures")).process(e -> other.add(e.getMessage().getBody()));
            }
        });
        Peer peer = connect(context::start);

        send(peer, text("a"));

        awaitBodies("a");
        waitFor().untilAsserted(() -> assertThat(other).containsExactly("a"));
    }
}
