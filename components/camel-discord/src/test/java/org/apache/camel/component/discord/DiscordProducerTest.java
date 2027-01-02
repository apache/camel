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

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

import org.apache.camel.AsyncProducer;
import org.apache.camel.CamelContext;
import org.apache.camel.Exchange;
import org.apache.camel.Producer;
import org.apache.camel.ProducerTemplate;
import org.apache.camel.builder.RouteBuilder;
import org.apache.camel.component.discord.MockDiscordServer.Request;
import org.apache.camel.component.discord.MockDiscordServer.Response;
import org.apache.camel.impl.DefaultCamelContext;
import org.apache.camel.support.DefaultExchange;
import org.apache.camel.util.json.JsonArray;
import org.apache.camel.util.json.JsonObject;
import org.apache.camel.util.json.Jsoner;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.NullSource;
import org.junit.jupiter.params.provider.ValueSource;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.awaitility.Awaitility.await;

class DiscordProducerTest {

    private final CamelContext context = new DefaultCamelContext();
    private MockDiscordServer server;
    private ProducerTemplate template;

    @BeforeEach
    void start() throws IOException {
        server = new MockDiscordServer();
        server.respondWith(request -> new Response(200, "{\"id\":\"9\"}"));
        context.start();
        template = context.createProducerTemplate();
    }

    @AfterEach
    void stop() {
        context.stop();
        server.close();
    }

    @Test
    void postsTheBodyAndSetsTheMessageId() {
        Exchange exchange = send("hello", Map.of());

        assertThat(exchange.getException()).isNull();
        assertThat(exchange.getMessage().getHeader(DiscordConstants.MESSAGE_ID)).isEqualTo("9");
        assertThat(exchange.getMessage().getBody()).isEqualTo("hello");
        Request request = singleRequest();
        assertThat(request.uri()).isEqualTo("/channels/123/messages");
        assertThat(request.headers().getFirst("Authorization")).isEqualTo("Bot test-token");
        assertThat(request.headers().getFirst("User-Agent"))
                .isEqualTo("DiscordBot (https://camel.apache.org, " + context.getVersion() + ")");
        assertThat(posted(request).get("content")).isEqualTo("hello");
        assertThat(posted(request)).doesNotContainKey("message_reference");
    }

    @Test
    void suppressesMentionsByDefault() {
        send("@everyone", Map.of());

        JsonObject allowed = (JsonObject) posted(singleRequest()).get("allowed_mentions");
        assertThat(allowed).containsOnlyKeys("parse");
        assertThat((JsonArray) allowed.get("parse")).isEmpty();
    }

    @Test
    void leavesMentionsAloneWhenAskedTo() {
        template.send(uri() + "&suppressMentions=false", e -> e.getIn().setBody("@everyone"));

        assertThat(posted(singleRequest())).doesNotContainKey("allowed_mentions");
    }

    @Test
    void repliesToAMessage() {
        send("hello", Map.of(DiscordConstants.REPLY_TO_MESSAGE_ID, "7"));

        JsonObject reference = (JsonObject) posted(singleRequest()).get("message_reference");
        assertThat(reference).containsOnlyKeys("message_id", "fail_if_not_exists");
        assertThat(reference.get("message_id")).isEqualTo("7");
        assertThat(reference.get("fail_if_not_exists")).isEqualTo(false);
    }

    @Test
    void theOverrideHeaderPicksTheChannel() {
        send("hello", Map.of(DiscordConstants.OVERRIDE_CHANNEL_ID, "456"));

        assertThat(singleRequest().uri()).isEqualTo("/channels/456/messages");
    }

    @Test
    void theHeadersOfAPostDoNotReachTheNextOne() throws Exception {
        addRoute(0);

        Exchange exchange = template.send("direct:in", e -> {
            e.getIn().setBody("hello");
            e.getIn().setHeader(DiscordConstants.OVERRIDE_CHANNEL_ID, "456");
            e.getIn().setHeader(DiscordConstants.REPLY_TO_MESSAGE_ID, "7");
        });

        assertThat(exchange.getException()).isNull();
        assertThat(server.requests()).extracting(Request::uri)
                .containsExactly("/channels/456/messages", "/channels/2/messages");
        assertThat(posted(server.requests().get(0))).containsKey("message_reference");
        assertThat(posted(server.requests().get(1))).doesNotContainKey("message_reference");
    }

    @Test
    void aRedeliveryKeepsTheHeaders() throws Exception {
        server.enqueue(new Response(400, "{}"));
        addRoute(1);

        template.send("direct:in", e -> {
            e.getIn().setBody("hello");
            e.getIn().setHeader(DiscordConstants.OVERRIDE_CHANNEL_ID, "456");
            e.getIn().setHeader(DiscordConstants.REPLY_TO_MESSAGE_ID, "7");
        });

        assertThat(server.requests()).extracting(Request::uri)
                .containsExactly("/channels/456/messages", "/channels/456/messages", "/channels/2/messages");
        assertThat(posted(server.requests().get(1))).containsKey("message_reference");
    }

    @Test
    void aReceivedChannelIdDoesNotRedirectThePost() {
        send("hello", Map.of(DiscordConstants.CHANNEL_ID, "999"));

        assertThat(singleRequest().uri()).isEqualTo("/channels/123/messages");
    }

    @ParameterizedTest
    @ValueSource(strings = { "../1", "abc", "" })
    void rejectsAMalformedOverrideOrReplyId(String id) throws Exception {
        for (String header : new String[] { DiscordConstants.OVERRIDE_CHANNEL_ID, DiscordConstants.REPLY_TO_MESSAGE_ID }) {
            assertRejected("hello", Map.of(header, id), IllegalArgumentException.class);
        }
    }

    @ParameterizedTest
    @NullSource
    @ValueSource(strings = { "", "  " })
    void rejectsAnEmptyBody(String body) throws Exception {
        assertRejected(body, Map.of(), IllegalArgumentException.class);
    }

    @Test
    void acceptsExactly2000Characters() {
        Exchange exchange = send("a".repeat(2000), Map.of());

        assertThat(exchange.getException()).isNull();
        assertThat(posted(singleRequest()).get("content")).isEqualTo("a".repeat(2000));
    }

    @Test
    void rejects2001Characters() throws Exception {
        Exchange exchange = assertRejected("a".repeat(2001), Map.of(), DiscordException.class);

        assertThat(exchange.getException()).hasMessageContaining("2001").hasMessageContaining("2000");
    }

    @Test
    void countsAnEmojiAsOneCharacter() {
        Exchange exchange = send("\uD83D\uDE00".repeat(2000), Map.of());

        assertThat(exchange.getException()).isNull();
        assertThat(posted(singleRequest()).get("content")).isEqualTo("\uD83D\uDE00".repeat(2000));
    }

    @Test
    void aFailedPostFailsTheExchange() {
        server.respondWith(request -> new Response(403, "{\"message\":\"Missing Access\",\"code\":50001}"));

        Exchange exchange = send("hello", Map.of());

        assertThat(exchange.getException()).isInstanceOfSatisfying(DiscordException.class, e -> {
            assertThat(e.getStatus()).isEqualTo(403);
            assertThat(e.getCode()).isEqualTo(50001);
        });
        assertThat(exchange.getMessage().getHeader(DiscordConstants.MESSAGE_ID)).isNull();
    }

    @Test
    void completesAsynchronouslyWhenDiscordAnswers() throws Exception {
        CountDownLatch answer = new CountDownLatch(1);
        server.respondWith(request -> {
            try {
                // bounded, so that a producer that blocks fails the test instead of hanging it
                answer.await(10, TimeUnit.SECONDS);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
            return new Response(200, "{\"id\":\"9\"}");
        });
        AsyncProducer producer = (AsyncProducer) context.getEndpoint(uri()).createProducer();
        producer.start();
        try {
            Exchange exchange = new DefaultExchange(context);
            exchange.getIn().setBody("hello");
            List<Boolean> callbacks = new CopyOnWriteArrayList<>();

            boolean completedSynchronously = producer.process(exchange, callbacks::add);

            assertThat(completedSynchronously).isFalse();
            assertThat(callbacks).isEmpty();
            answer.countDown();
            await().atMost(10, TimeUnit.SECONDS).untilAsserted(() -> assertThat(callbacks).containsExactly(false));
            assertThat(exchange.getMessage().getHeader(DiscordConstants.MESSAGE_ID)).isEqualTo("9");
        } finally {
            answer.countDown();
            producer.stop();
        }
    }

    @Test
    void startFailsWithoutAToken() throws Exception {
        Producer producer = context.getEndpoint("discord:123").createProducer();

        assertThatThrownBy(producer::start)
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("token");
    }

    @Test
    void stopClosesTheHttpClient() throws Exception {
        DiscordProducer producer = (DiscordProducer) context.getEndpoint(uri()).createProducer();
        producer.start();
        var client = producer.getHttpClient();

        producer.stop();

        assertThat(client.isTerminated()).isTrue();
    }

    // posts to channel 1 and then to channel 2
    private void addRoute(int redeliveries) throws Exception {
        String options = "?token=test-token&restBaseUrl=" + server.baseUrl();
        context.addRoutes(new RouteBuilder() {
            @Override
            public void configure() {
                errorHandler(defaultErrorHandler().maximumRedeliveries(redeliveries).redeliveryDelay(0));
                from("direct:in").to("discord:1" + options).to("discord:2" + options);
            }
        });
    }

    private String uri() {
        return "discord:123?token=test-token&restBaseUrl=" + server.baseUrl();
    }

    private Exchange send(String body, Map<String, Object> headers) {
        return template.send(uri(), e -> {
            e.getIn().setBody(body);
            headers.forEach(e.getIn()::setHeader);
        });
    }

    // the failure is on the exchange, completed on the calling thread, and nothing was sent
    private Exchange assertRejected(String body, Map<String, Object> headers, Class<? extends Exception> type)
            throws Exception {
        AsyncProducer producer = (AsyncProducer) context.getEndpoint(uri()).createProducer();
        producer.start();
        try {
            Exchange exchange = new DefaultExchange(context);
            exchange.getIn().setBody(body);
            headers.forEach(exchange.getIn()::setHeader);

            List<Boolean> callbacks = new ArrayList<>();

            boolean completedSynchronously = producer.process(exchange, callbacks::add);

            assertThat(completedSynchronously).isTrue();
            assertThat(callbacks).containsExactly(true);
            assertThat(exchange.getException()).isExactlyInstanceOf(type);
            assertThat(server.requests()).isEmpty();
            return exchange;
        } finally {
            producer.stop();
        }
    }

    private Request singleRequest() {
        assertThat(server.requests()).hasSize(1);
        return server.requests().get(0);
    }

    private static JsonObject posted(Request request) {
        return Jsoner.deserialize(request.body(), new JsonObject());
    }
}
