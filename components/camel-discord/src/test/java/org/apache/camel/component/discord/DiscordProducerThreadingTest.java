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
import java.net.http.HttpTimeoutException;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;

import org.apache.camel.CamelContext;
import org.apache.camel.Exchange;
import org.apache.camel.component.discord.MockDiscordServer.Ending;
import org.apache.camel.component.discord.MockDiscordServer.Response;
import org.apache.camel.impl.DefaultCamelContext;
import org.apache.camel.support.DefaultExchange;
import org.apache.camel.support.LifecycleStrategySupport;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;

/** Where the route continues after a post, and what a stop does to the posts that are not finished. */
class DiscordProducerThreadingTest {

    private static final long WAIT = 20;
    private static final Response CREATED = new Response(200, "{\"id\":\"9\"}");

    private final CamelContext context = new DefaultCamelContext();
    private final List<ThreadPoolExecutor> pools = new CopyOnWriteArrayList<>();
    private final CountDownLatch answer = new CountDownLatch(1);
    private MockDiscordServer server;
    private DiscordProducer producer;

    @BeforeEach
    void start() throws Exception {
        server = new MockDiscordServer();
        server.respondWith(request -> CREATED);
        context.addLifecycleStrategy(new LifecycleStrategySupport() {
            @Override
            public void onThreadPoolAdd(
                    CamelContext camelContext, ThreadPoolExecutor threadPool, String id, String sourceId, String routeId,
                    String threadPoolProfileId) {
                if ("DiscordProducer".equals(sourceId)) {
                    pools.add(threadPool);
                }
            }
        });
        // a stop that waits for its own thread would take longer than the tests wait
        context.getExecutorServiceManager().setShutdownAwaitTermination(TimeUnit.MINUTES.toMillis(2));
        context.start();
        producer = (DiscordProducer) context
                .getEndpoint("discord:123?token=test-token&restBaseUrl=" + server.baseUrl()).createProducer();
    }

    @AfterEach
    void stop() throws IOException {
        answer.countDown();
        producer.stop();
        context.stop();
        server.close();
    }

    @Test
    void theRouteContinuesOnThePoolOfTheProducer() throws Exception {
        producer.start();

        Post post = new Post();

        assertThat(post.thread()).contains("DiscordProducer");
        assertThat(post.exchange.getException()).isNull();
    }

    @Test
    void theRouteContinuesOnThePoolAfterAnError() throws Exception {
        server.respondWith(request -> new Response(403, "{}"));
        producer.start();

        Post post = new Post();

        assertThat(post.thread()).contains("DiscordProducer");
        assertThat(post.exchange.getException()).isInstanceOf(DiscordException.class);
    }

    @Test
    void theRouteContinuesOnThePoolAfterATimeout() throws Exception {
        server.respondWith(request -> new Response(200, "{", Map.of(), Ending.STALLED));
        producer.setRequestTimeout(Duration.ofMillis(500));
        producer.start();

        Post post = new Post();

        assertThat(post.thread()).contains("DiscordProducer");
        // which of the two timeouts comes first depends on the Java version
        assertThat(post.exchange.getException().getCause()).isInstanceOfAny(TimeoutException.class, HttpTimeoutException.class);
    }

    @Test
    void aRouteStepCanStopTheProducer() throws Exception {
        producer.start();

        Post post = new Post(producer::stop);

        assertThat(post.thread()).contains("DiscordProducer");
        assertThat(producer.isStopped()).isTrue();
        await().atMost(WAIT, TimeUnit.SECONDS).until(() -> pools.get(0).isTerminated());
    }

    @Test
    void aStopFinishesThePostInFlightAndFailsTheWaitingOnes() throws Exception {
        holdTheAnswers();
        producer.start();
        Post inFlight = new Post();
        await().atMost(WAIT, TimeUnit.SECONDS).until(() -> server.requests().size() == 1);
        Post waiting = new Post();

        CompletableFuture<Void> stopped = CompletableFuture.runAsync(producer::stop);

        waiting.thread();
        assertThat(waiting.exchange.getException()).isInstanceOf(DiscordException.class);
        assertThat(inFlight.callbacks).isEmpty();
        answer.countDown();
        stopped.get(WAIT, TimeUnit.SECONDS);
        inFlight.thread();
        assertThat(inFlight.exchange.getMessage().getHeader(DiscordConstants.MESSAGE_ID)).isEqualTo("9");
        assertThat(pools).singleElement().matches(ThreadPoolExecutor::isShutdown);
        assertThat(server.requests()).hasSize(1);
        assertThat(inFlight.callbacks).containsExactly(false);
        assertThat(waiting.callbacks).containsExactly(false);
    }

    @Test
    void aPostThatThePoolRejectsStillEnds() throws Exception {
        holdTheAnswers();
        producer.start();
        Post post = new Post();
        pools.get(0).shutdown();

        answer.countDown();

        post.thread();
        assertThat(post.exchange.getMessage().getHeader(DiscordConstants.MESSAGE_ID)).isEqualTo("9");
        assertThat(post.callbacks).containsExactly(false);
    }

    @Test
    void aPostAfterTheStopFails() throws Exception {
        producer.start();
        producer.stop();

        Post post = new Post();

        post.thread();
        assertThat(post.exchange.getException()).isInstanceOf(DiscordException.class);
        assertThat(post.callbacks).hasSize(1);
        assertThat(server.requests()).isEmpty();
    }

    @Test
    void theProducerCanStartAgain() throws Exception {
        producer.start();
        producer.stop();
        producer.start();

        Post post = new Post();

        assertThat(post.thread()).contains("DiscordProducer");
        assertThat(post.exchange.getException()).isNull();
        assertThat(pools).hasSize(2);
    }

    private void holdTheAnswers() {
        server.respondWith(request -> {
            try {
                answer.await(WAIT, TimeUnit.SECONDS);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
            return CREATED;
        });
    }

    /** One call of the producer, with what its callback does. */
    private final class Post {

        final Exchange exchange = new DefaultExchange(context);
        final List<Boolean> callbacks = new CopyOnWriteArrayList<>();
        private final CompletableFuture<String> thread = new CompletableFuture<>();

        Post() {
            this(() -> {
            });
        }

        Post(Runnable routeStep) {
            exchange.getIn().setBody("hello");
            producer.process(exchange, doneSync -> {
                callbacks.add(doneSync);
                routeStep.run();
                thread.complete(Thread.currentThread().getName());
            });
        }

        String thread() throws Exception {
            return thread.get(WAIT, TimeUnit.SECONDS);
        }
    }
}
