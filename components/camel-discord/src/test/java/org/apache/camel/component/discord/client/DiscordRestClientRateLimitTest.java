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
package org.apache.camel.component.discord.client;

import java.io.IOException;
import java.net.http.HttpClient;
import java.net.http.HttpTimeoutException;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.stream.IntStream;

import org.apache.camel.component.discord.DiscordException;
import org.apache.camel.component.discord.MockDiscordServer;
import org.apache.camel.component.discord.MockDiscordServer.Ending;
import org.apache.camel.component.discord.MockDiscordServer.Request;
import org.apache.camel.component.discord.MockDiscordServer.Response;
import org.apache.camel.util.json.JsonObject;
import org.apache.camel.util.json.Jsoner;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;

/**
 * Many posts at once, over HTTP.
 */
class DiscordRestClientRateLimitTest {

    private static final long WAIT = 20;

    private final HttpClient http = HttpClient.newHttpClient();
    private MockDiscordServer server;

    @BeforeEach
    void startServer() throws IOException {
        server = new MockDiscordServer();
    }

    @AfterEach
    void stopServer() {
        server.close();
        http.close();
    }

    @ParameterizedTest
    @ValueSource(booleans = { true, false })
    void manyPostsAtOnceDoNotCauseManyRejections(boolean withHeaders) throws Exception {
        Limiter limiter = new Limiter(5, Duration.ofMillis(300), withHeaders);
        server.respondWith(limiter::answer);

        List<CompletableFuture<JsonObject>> posts = post(client(3), "123", 20);
        CompletableFuture.allOf(posts.toArray(CompletableFuture[]::new)).get(WAIT, TimeUnit.SECONDS);

        assertThat(limiter.accepted).containsExactlyElementsOf(contents(20));
        // without the headers, the client only learns of the limit from one rejection in each period
        assertThat(limiter.rejected).hasValueLessThanOrEqualTo(withHeaders ? 1 : 4);
    }

    @Test
    void postsToOneChannelGoOneAtATimeAndInOrder() throws Exception {
        AtomicInteger running = new AtomicInteger();
        AtomicInteger most = new AtomicInteger();
        server.respondWith(request -> {
            most.accumulateAndGet(running.incrementAndGet(), Math::max);
            Response response = new Response(server.requests().size() % 7 == 0 ? 429 : 200, "{\"retry_after\":0.01}");
            running.decrementAndGet();
            return response;
        });

        List<CompletableFuture<JsonObject>> posts = post(client(3), "123", 100);
        CompletableFuture.allOf(posts.toArray(CompletableFuture[]::new)).get(WAIT, TimeUnit.SECONDS);

        assertThat(most).hasValue(1);
        // a post that is sent again follows itself
        List<String> sent = server.requests().stream().map(DiscordRestClientRateLimitTest::content).toList();
        assertThat(sent).hasSizeGreaterThan(100);
        assertThat(sent.stream().distinct().toList()).isEqualTo(contents(100));
        assertThat(sent).isSortedAccordingTo((a, b) -> Integer.compare(Integer.parseInt(a), Integer.parseInt(b)));
    }

    @Test
    void channelsDoNotBlockEachOther() throws Exception {
        CountDownLatch release = new CountDownLatch(1);
        server.respondWith(request -> {
            if (request.uri().contains("/1/")) {
                awaitLatch(release);
            }
            return new Response(200, "{\"id\":\"9\"}");
        });
        DiscordRestClient client = client(3);
        CompletableFuture<JsonObject> blocked = post(client, "1", 1).get(0);

        post(client, "2", 1).get(0).get(WAIT, TimeUnit.SECONDS);

        assertThat(blocked).isNotDone();
        release.countDown();
        blocked.get(WAIT, TimeUnit.SECONDS);
    }

    @ParameterizedTest
    @ValueSource(strings = { "DROPPED", "STALLED" })
    void aPostWithoutAnAnswerIsNotSentAgainAndDoesNotBlockTheNext(Ending ending) throws Exception {
        server.enqueue(new Response(200, "{", Map.of(), ending));
        server.respondWith(request -> new Response(200, "{\"id\":\"9\"}"));
        DiscordRestClient client = new DiscordRestClient(
                http, server.baseUrl(), "tok", "4.25.0", 3, Duration.ofSeconds(1));

        List<CompletableFuture<JsonObject>> posts = post(client, "123", 2);

        Throwable failure = posts.get(0).handle((value, error) -> error).get(WAIT, TimeUnit.SECONDS);
        assertThat(failure).isInstanceOf(DiscordException.class);
        // which of the two timeouts comes first depends on the Java version, and an HttpTimeoutException is an IOException
        assertThat(failure.getCause()).isInstanceOfAny(
                ending == Ending.DROPPED ? IOException.class : TimeoutException.class, HttpTimeoutException.class);
        assertThat(posts.get(1).get(WAIT, TimeUnit.SECONDS)).containsEntry("id", "9");
        assertThat(server.requests()).extracting(DiscordRestClientRateLimitTest::content).containsExactly("0", "1");
    }

    @Test
    void aCancelledPostEndsItsRequestAndDoesNotBlockTheNext() throws Exception {
        CountDownLatch release = new CountDownLatch(1);
        server.respondWith(request -> {
            if ("0".equals(content(request))) {
                awaitLatch(release);
            }
            return new Response(200, "{\"id\":\"9\"}");
        });
        List<CompletableFuture<JsonObject>> posts = post(client(3), "123", 3);
        await().atMost(WAIT, TimeUnit.SECONDS).until(() -> server.requests().size() == 1);

        posts.get(1).cancel(true);
        posts.get(0).cancel(true);

        posts.get(2).get(WAIT, TimeUnit.SECONDS);
        release.countDown();
        assertThat(server.requests()).extracting(DiscordRestClientRateLimitTest::content).containsExactly("0", "2");
    }

    private DiscordRestClient client(int maxRetries) {
        return new DiscordRestClient(http, server.baseUrl(), "tok", "4.25.0", maxRetries);
    }

    private static List<CompletableFuture<JsonObject>> post(DiscordRestClient client, String channel, int count) {
        List<CompletableFuture<JsonObject>> posts = new ArrayList<>();
        for (String content : contents(count)) {
            JsonObject message = new JsonObject();
            message.put("content", content);
            posts.add(client.createMessage(channel, message));
        }
        return posts;
    }

    private static List<String> contents(int count) {
        return IntStream.range(0, count).mapToObj(String::valueOf).toList();
    }

    private static String content(Request request) {
        return (String) Jsoner.deserialize(request.body(), new JsonObject()).get("content");
    }

    private static void awaitLatch(CountDownLatch latch) {
        try {
            latch.await(WAIT, TimeUnit.SECONDS);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }

    /** Allows a number of posts in each period, as Discord does. */
    private static final class Limiter {

        final List<String> accepted = new CopyOnWriteArrayList<>();
        final AtomicInteger rejected = new AtomicInteger();
        private final int limit;
        private final long period;
        private final boolean withHeaders;
        private long end;
        private int used;

        Limiter(int limit, Duration period, boolean withHeaders) {
            this.limit = limit;
            this.period = period.toNanos();
            this.withHeaders = withHeaders;
        }

        synchronized Response answer(Request request) {
            long now = System.nanoTime();
            if (used == 0 || now - end >= 0) {
                used = 0;
                end = now + period;
            }
            String left = String.valueOf(Math.max(0.001, (end - now) / 1e9));
            if (used == limit) {
                rejected.incrementAndGet();
                return new Response(429, "{\"global\":false,\"retry_after\":" + left + "}");
            }
            used++;
            accepted.add(content(request));
            Map<String, String> headers = withHeaders
                    ? Map.of("X-RateLimit-Remaining", String.valueOf(limit - used), "X-RateLimit-Reset-After", left)
                    : Map.of();
            return new Response(200, "{\"id\":\"9\"}", headers);
        }
    }
}
