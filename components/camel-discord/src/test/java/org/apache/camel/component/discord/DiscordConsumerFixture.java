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
import java.time.Duration;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;

import org.apache.camel.CamelContext;
import org.apache.camel.Exchange;
import org.apache.camel.Processor;
import org.apache.camel.builder.RouteBuilder;
import org.apache.camel.component.discord.MockDiscordServer.Response;
import org.apache.camel.component.discord.client.RawWebSocketServer;
import org.apache.camel.component.discord.client.RawWebSocketServer.Peer;
import org.apache.camel.impl.DefaultCamelContext;
import org.apache.camel.spi.ExceptionHandler;
import org.apache.camel.support.LifecycleStrategySupport;
import org.apache.camel.util.json.JsonObject;
import org.apache.camel.util.json.Jsoner;
import org.awaitility.Awaitility;
import org.awaitility.core.ConditionFactory;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Runs consumers against a local gateway and a local REST API.
 */
abstract class DiscordConsumerFixture {

    static final String TOKEN = "s3cret";
    static final String OWN_ID = "42";
    static final String ROUTE = "in";
    static final long WAIT = 20;

    final DefaultCamelContext context = new DefaultCamelContext();
    final List<Exchange> received = new CopyOnWriteArrayList<>();
    final RecordingExceptionHandler failures = new RecordingExceptionHandler();
    // the thread pools of the consumers
    final List<ThreadPoolExecutor> pools = new CopyOnWriteArrayList<>();
    MockDiscordServer rest;
    RawWebSocketServer gateway;

    @BeforeEach
    void startServers() throws IOException {
        rest = new MockDiscordServer();
        rest.respondWith(request -> new Response(
                200, request.uri().startsWith("/gateway")
                        ? "{\"url\":\"wss://unused.test\",\"session_start_limit\":{\"remaining\":1000}}" : "{\"id\":\"9\"}"));
        gateway = new RawWebSocketServer();
        context.getRegistry().bind("failures", failures);
        context.addLifecycleStrategy(new LifecycleStrategySupport() {
            @Override
            public void onThreadPoolAdd(
                    CamelContext camelContext, ThreadPoolExecutor threadPool, String id, String sourceId, String routeId,
                    String threadPoolProfileId) {
                if ("DiscordConsumer".equals(sourceId)) {
                    pools.add(threadPool);
                }
            }
        });
    }

    @AfterEach
    void stopEverything() throws Exception {
        context.close();
        gateway.close();
        rest.close();
    }

    static ConditionFactory waitFor() {
        return Awaitility.await().atMost(WAIT, TimeUnit.SECONDS).pollInterval(Duration.ofMillis(10));
    }

    String uri(String channelId, String options) {
        return "discord:" + channelId + "?token=" + TOKEN + "&restBaseUrl=" + rest.baseUrl() + "&gatewayUrl="
               + gateway.uri() + options;
    }

    /** Adds a route from channel 1. */
    void addRoute(boolean autoStartup, String options, Processor processor) throws Exception {
        context.addRoutes(new RouteBuilder() {
            @Override
            public void configure() {
                errorHandler(noErrorHandler());
                from(uri("1", "&exceptionHandler=#failures" + options)).routeId(ROUTE).autoStartup(autoStartup)
                        .process(processor);
            }
        });
    }

    /** Runs a route from channel 1. */
    Peer startRoute(String options, Processor processor) throws Exception {
        addRoute(true, options, processor);
        return connect(context::start);
    }

    Peer startAgain() throws Exception {
        return connect(() -> context.getRouteController().startRoute(ROUTE));
    }

    /** Runs a start, which waits for the gateway, and plays the part of the gateway. */
    Peer connect(Step start) throws Exception {
        CompletableFuture<Void> started = inBackground(start);
        Peer peer = acceptLogin();
        started.get(WAIT, TimeUnit.SECONDS);
        return peer;
    }

    Peer acceptLogin() throws InterruptedException {
        Peer peer = gateway.accept();
        hello(peer);
        peer.sendText("{\"op\":0,\"s\":1,\"t\":\"READY\",\"d\":{\"session_id\":\"session-1\",\"user\":{\"id\":\"" + OWN_ID
                      + "\"}}}");
        return peer;
    }

    static void hello(Peer peer) {
        peer.sendText("{\"op\":10,\"d\":{\"heartbeat_interval\":40000}}");
    }

    static void send(Peer peer, String message) {
        peer.sendText("{\"op\":0,\"s\":2,\"t\":\"MESSAGE_CREATE\",\"d\":" + message + "}");
    }

    static CompletableFuture<Void> inBackground(Step step) {
        return CompletableFuture.runAsync(() -> {
            try {
                step.run();
            } catch (Exception e) {
                throw new CompletionException(e);
            }
        });
    }

    DiscordConsumer consumer() {
        return (DiscordConsumer) context.getRoute(ROUTE).getConsumer();
    }

    void deliver(String message) {
        consumer().onMessage(json(message), OWN_ID);
    }

    List<Object> bodies() {
        return received.stream().map(exchange -> exchange.getMessage().getBody()).toList();
    }

    void awaitBodies(Object... expected) {
        waitFor().untilAsserted(() -> assertThat(bodies()).containsExactly(expected));
    }

    static void awaitLatch(CountDownLatch latch) throws InterruptedException {
        assertThat(latch.await(WAIT, TimeUnit.SECONDS)).isTrue();
    }

    /** A message of a person in channel 1. */
    static String text(String content) {
        return message("0", "{\"id\":\"7\",\"username\":\"ann\"}", "\"content\":\"" + content + "\"");
    }

    static String message(String type, String author, String fields) {
        return "{\"id\":\"5\",\"channel_id\":\"1\",\"type\":" + type + ",\"author\":" + author + "," + fields + "}";
    }

    static JsonObject json(String text) {
        return Jsoner.deserialize(text, new JsonObject());
    }

    interface Step {
        void run() throws Exception;
    }

    static final class RecordingExceptionHandler implements ExceptionHandler {

        final List<Throwable> exceptions = new CopyOnWriteArrayList<>();
        final List<String> threads = new CopyOnWriteArrayList<>();

        @Override
        public void handleException(Throwable exception) {
            handleException(null, null, exception);
        }

        @Override
        public void handleException(String message, Throwable exception) {
            handleException(message, null, exception);
        }

        @Override
        public void handleException(String message, Exchange exchange, Throwable exception) {
            threads.add(Thread.currentThread().getName());
            exceptions.add(exception);
        }
    }
}
