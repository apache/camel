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

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpHeaders;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.TimeUnit;
import java.util.function.Function;

import javax.net.ssl.SSLSession;

import org.apache.camel.component.discord.DiscordException;
import org.apache.camel.util.json.JsonObject;
import org.awaitility.Awaitility;
import org.awaitility.core.ConditionFactory;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Plays Discord and the time for a {@link PostQueue}. Answers are handled on other threads, so the effect of one must
 * be awaited, but nothing happens without an answer or a move of the time.
 */
abstract class PostQueueFixture {

    static final long WAIT = 20;
    static final String OK = "{\"id\":\"9\"}";

    final FakeScheduler time = new FakeScheduler();
    final List<Sent> sent = new CopyOnWriteArrayList<>();
    final RestClock clock = new RestClock() {
        @Override
        public long millis() {
            return time.now();
        }

        @Override
        public void start(CompletableFuture<Boolean> timer, long delayMillis) {
            Runnable canceller = time.schedule(() -> timer.complete(true), delayMillis);
            timer.whenComplete((due, failure) -> canceller.run());
        }
    };
    PostQueue queue = queue(3);

    PostQueue queue(int maxRetries) {
        return queue(maxRetries, request -> {
            Sent next = new Sent(request);
            sent.add(next);
            return next.answer;
        });
    }

    PostQueue queue(int maxRetries, Function<HttpRequest, CompletableFuture<HttpResponse<String>>> sender) {
        return new PostQueue(sender, maxRetries, clock);
    }

    CompletableFuture<JsonObject> post(String channel, String name) {
        return queue.post(channel, HttpRequest.newBuilder(URI.create("http://discord.test/" + channel + "/" + name)).build());
    }

    /** The posts that were sent, as channel/name. */
    List<String> sentPosts() {
        return sent.stream().map(Sent::toString).toList();
    }

    void awaitSent(String... posts) {
        waitFor().untilAsserted(() -> assertThat(sentPosts()).containsExactly(posts));
    }

    /** Waits until the queue does nothing before the given time has passed, and moves the time there. */
    void assertWaits(long millis) {
        int before = sent.size();
        // the answer before it is handled when the timer is there
        waitFor().untilAsserted(() -> assertThat(time.untilNextTimer()).isEqualTo(millis));
        assertThat(sent).hasSize(before);
        time.advance(millis);
        waitFor().until(() -> sent.size() == before + 1);
    }

    /** Nothing is left behind once all posts have ended and the limits are over. */
    void assertIdle() {
        waitFor().until(() -> queue.activeChannels() == 0);
        waitFor().until(() -> time.activeTimers() == 0);
    }

    static ConditionFactory waitFor() {
        return Awaitility.await().atMost(WAIT, TimeUnit.SECONDS).pollDelay(Duration.ZERO)
                .pollInterval(Duration.ofMillis(2));
    }

    static void assertCreated(CompletableFuture<JsonObject> post) throws Exception {
        assertThat(post.get(WAIT, TimeUnit.SECONDS)).containsEntry("id", "9");
    }

    static DiscordException failure(CompletableFuture<JsonObject> post) throws Exception {
        Throwable failure = post.handle((created, error) -> error).get(WAIT, TimeUnit.SECONDS);
        assertThat(failure).isInstanceOf(DiscordException.class);
        return (DiscordException) failure;
    }

    static void assertRateLimited(CompletableFuture<JsonObject> post) throws Exception {
        DiscordException failure = failure(post);
        assertThat(failure).hasMessageContaining("rate limit").hasNoCause();
        assertThat(failure.getStatus()).isZero();
    }

    static Map<String, String> usedUp(String resetAfter) {
        return Map.of("X-RateLimit-Remaining", "0", "X-RateLimit-Reset-After", resetAfter);
    }

    /** A request, which the test answers. */
    static final class Sent {

        final CompletableFuture<HttpResponse<String>> answer = new CompletableFuture<>();
        private final HttpRequest request;

        Sent(HttpRequest request) {
            this.request = request;
        }

        void answer(int status, String body) {
            answer(status, body, Map.of());
        }

        void answer(int status, String body, Map<String, String> headers) {
            answer.complete(new Response(request, status, body, headers));
        }

        @Override
        public String toString() {
            return request.uri().getPath().substring(1);
        }
    }

    record Response(HttpRequest request, int statusCode, String body, Map<String, String> fields)
            implements
                HttpResponse<String> {

        @Override
        public HttpHeaders headers() {
            Map<String, List<String>> values = new HashMap<>();
            fields.forEach((name, value) -> values.put(name, List.of(value)));
            return HttpHeaders.of(values, (name, value) -> true);
        }

        @Override
        public Optional<HttpResponse<String>> previousResponse() {
            return Optional.empty();
        }

        @Override
        public Optional<SSLSession> sslSession() {
            return Optional.empty();
        }

        @Override
        public URI uri() {
            return request.uri();
        }

        @Override
        public HttpClient.Version version() {
            return HttpClient.Version.HTTP_1_1;
        }
    }
}
