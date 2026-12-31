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
package org.apache.camel.component.graphql;

import java.io.IOException;
import java.net.http.WebSocket;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.concurrent.atomic.AtomicInteger;

import org.apache.camel.AsyncCallback;
import org.apache.camel.Exchange;
import org.apache.camel.Processor;
import org.apache.camel.ServiceStatus;
import org.apache.camel.builder.RouteBuilder;
import org.apache.camel.component.graphql.server.GraphqlSubscriptionServer;
import org.apache.camel.component.mock.MockEndpoint;
import org.apache.camel.health.HealthCheck;
import org.apache.camel.support.AsyncProcessorSupport;
import org.apache.camel.support.LoggingExceptionHandler;
import org.apache.camel.test.junit6.CamelTestSupport;
import org.apache.camel.util.json.JsonObject;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

class GraphqlSubscriptionLifecycleTest extends CamelTestSupport {

    private final CompletableFuture<Void> entered = new CompletableFuture<>();
    private final CompletableFuture<Void> release = new CompletableFuture<>();
    private final AtomicInteger started = new AtomicInteger();

    @Test
    void shouldRespondToWebSocketPingDuringSlowExchange() throws Exception {
        try (GraphqlSubscriptionServer server = new GraphqlSubscriptionServer()) {
            try {
                startRoute(server, exchange -> {
                    entered.complete(null);
                    release.get(30, TimeUnit.SECONDS);
                });
                assertEquals(42, server.ping((byte) 42));
            } finally {
                release.complete(null);
            }
            context.getRouteController().stopRoute("books");
        }
    }

    @Test
    void shouldHandleGraphqlPingAndKeepAsyncEventsInOrder() throws Exception {
        try (GraphqlSubscriptionServer server = new GraphqlSubscriptionServer()) {
            MockEndpoint result = getMockEndpoint("mock:books");
            result.expectedBodiesReceived("{\"data\":1}", "{\"data\":2}");
            try {
                String id = startRoute(server, slowAsyncProcessor());
                sendEvent(server, id, 2);
                // The pong proves the second event has reached the client while the first is still in flight.
                server.send("{\"type\":\"ping\"}");
                assertEquals("pong", server.receive().get("type"));
                assertEquals(1, started.get());
            } finally {
                release.complete(null);
            }
            result.assertIsSatisfied();
            context.getRouteController().stopRoute("books");
        }
    }

    @ParameterizedTest
    @ValueSource(booleans = { false, true })
    void shouldEndSubscriptionWhenPongFails(boolean timeout) throws Exception {
        try (GraphqlSubscriptionServer server = new GraphqlSubscriptionServer()) {
            GraphqlEndpoint endpoint = context.getEndpoint(
                    server.start() + "?queryFile=bookAdded.graphql&webSocketTimeout=3000", GraphqlEndpoint.class);
            IOException failure = new IOException("pong write failed");
            try (GraphqlConsumer consumer = new GraphqlConsumer(endpoint, exchange -> started.incrementAndGet()) {
                @Override
                CompletableFuture<WebSocket> sendPong(WebSocket socket, JsonObject ping) {
                    // Fail only the pong write, keeping the real socket open for the close handshake.
                    return timeout ? new CompletableFuture<>() : CompletableFuture.failedFuture(failure);
                }
            }) {
                CompletableFuture<Throwable> reported = captureFailure(consumer);
                consumer.start();
                assertEquals("connection_init", server.receive().get("type"));
                assertEquals("subscribe", server.receive().get("type"));
                assertEquals(HealthCheck.State.UP, consumer.getHealthCheck().call().getState());

                server.send("{\"type\":\"ping\"}");
                Throwable cause = reported.get(15, TimeUnit.SECONDS);
                if (timeout) {
                    assertInstanceOf(TimeoutException.class, cause);
                } else {
                    assertSame(failure, cause);
                }
                assertFalse(consumer.isSubscribed());
                HealthCheck.Result health = consumer.getHealthCheck().call();
                assertEquals(HealthCheck.State.DOWN, health.getState());
                assertEquals("GraphQL pong could not be sent", health.getMessage().orElseThrow());
                assertSame(cause, health.getError().orElseThrow());
                assertEquals(WebSocket.NORMAL_CLOSURE, server.closeCode());
                assertEquals(0, started.get());
            }
        }
    }

    @ParameterizedTest
    @ValueSource(booleans = { false, true })
    void shouldFinishAcceptedEventsWhenRouteStops(boolean queued) throws Exception {
        try (GraphqlSubscriptionServer server = new GraphqlSubscriptionServer()) {
            MockEndpoint result = getMockEndpoint("mock:books");
            CompletableFuture<Void> stopped;
            try {
                String id = startRoute(server, slowAsyncProcessor());
                GraphqlConsumer consumer = assertInstanceOf(GraphqlConsumer.class, context.getRoute("books").getConsumer());
                if (queued) {
                    result.expectedBodiesReceived("{\"data\":1}", "{\"data\":2}");
                    sendEvent(server, id, 2);
                    server.send("{\"type\":\"ping\"}");
                    assertEquals("pong", server.receive().get("type"));
                } else {
                    result.expectedBodiesReceived("{\"data\":1}");
                }

                stopped = CompletableFuture.runAsync(() -> {
                    try {
                        context.getRouteController().stopRoute("books");
                    } catch (Exception e) {
                        throw new CompletionException(e);
                    }
                });
                assertEquals("complete", server.receive().get("type"));
                assertEquals(1000, server.closeCode());
                assertFalse(stopped.isDone(), "Shutdown must wait for the exchange after the socket closes");
                assertTrue(consumer.isStarted(),
                        "The consumer must defer stopping its route processors until delivery completes");
            } finally {
                release.complete(null);
            }
            stopped.get(15, TimeUnit.SECONDS);
            result.assertIsSatisfied();
        }
    }

    @Test
    void shouldReportOverflowAndDrainOnlyAcceptedEvents() throws Exception {
        try (GraphqlSubscriptionServer server = new GraphqlSubscriptionServer()) {
            MockEndpoint result = getMockEndpoint("mock:books");
            result.expectedBodiesReceived("{\"data\":1}", "{\"data\":2}");
            MockEndpoint errors = getMockEndpoint("mock:errors");
            errors.expectedMessageCount(1);
            try {
                String id = startRoute(server, slowAsyncProcessor(), "&queueSize=1");
                sendEvent(server, id, 2);
                sendEvent(server, id, 3);
                assertEquals(1000, server.closeCode());
                GraphqlConsumer consumer = (GraphqlConsumer) context.getRoute("books").getConsumer();
                assertEquals(HealthCheck.State.DOWN, consumer.getHealthCheck().call().getState());
                assertEquals(1, started.get());
            } finally {
                release.complete(null);
            }
            errors.assertIsSatisfied();
            IOException failure = errors.getExchanges().get(0).getProperty(Exchange.EXCEPTION_CAUGHT, IOException.class);
            assertEquals("GraphQL event queue full, event rejected", failure.getMessage());
            context.getRouteController().stopRoute("books");
            result.assertIsSatisfied();
            assertEquals(2, started.get());
        }
    }

    @Test
    void shouldLimitTheWholeMessageAcrossFragments() throws Exception {
        try (GraphqlSubscriptionServer server = new GraphqlSubscriptionServer()) {
            MockEndpoint errors = getMockEndpoint("mock:errors");
            errors.expectedMessageCount(1);
            String id = startRoute(server, exchange -> entered.complete(null), "&maxMessageSize=64");
            // Each fragment fits, but the combined message exceeds the limit.
            server.sendFragments("{\"type\":\"next\",\"id\":\"" + id + "\",\"payload\":",
                    "{\"data\":\"012345678901234567890123456789\"}}");
            errors.assertIsSatisfied();
            Throwable failure = errors.getExchanges().get(0).getProperty(Exchange.EXCEPTION_CAUGHT, Throwable.class);
            assertEquals("GraphQL WebSocket message exceeds maxMessageSize", failure.getMessage());
            context.getRouteController().stopRoute("books");
            assertEquals(1, getMockEndpoint("mock:books").getReceivedCounter());
        }
    }

    @Test
    void shouldResubscribeAfterRouteSuspension() throws Exception {
        try (GraphqlSubscriptionServer server = new GraphqlSubscriptionServer()) {
            MockEndpoint result = getMockEndpoint("mock:books");
            result.expectedBodiesReceived("{\"data\":1}", "{\"data\":2}");
            String firstId = startRoute(server, exchange -> entered.complete(null));
            GraphqlConsumer consumer = (GraphqlConsumer) context.getRoute("books").getConsumer();

            context.getRouteController().suspendRoute("books");
            assertEquals(ServiceStatus.Suspended, context.getRouteController().getRouteStatus("books"));
            JsonObject complete = server.receive();
            assertEquals("complete", complete.get("type"));
            assertEquals(firstId, complete.get("id"));
            assertEquals(1000, server.closeCode());
            assertEquals(1, result.getReceivedCounter());
            assertEquals(0, consumer.getPendingExchangesSize());
            assertEquals(HealthCheck.State.UNKNOWN, consumer.getHealthCheck().call().getState());

            context.getRouteController().resumeRoute("books");
            assertEquals(ServiceStatus.Started, context.getRouteController().getRouteStatus("books"));
            assertEquals("connection_init", server.receive().get("type"));
            JsonObject subscribe = server.receive();
            assertEquals("subscribe", subscribe.get("type"));
            assertEquals(HealthCheck.State.UP, consumer.getHealthCheck().call().getState());
            sendEvent(server, subscribe.getString("id"), 2);
            result.assertIsSatisfied();
            context.getRouteController().stopRoute("books");
            assertEquals("complete", server.receive().get("type"));
            assertEquals(1000, server.closeCode());
        }
    }

    @ParameterizedTest
    @ValueSource(booleans = { false, true })
    void shouldContinueAfterProcessorThrows(boolean callbackFirst) throws Exception {
        try (GraphqlSubscriptionServer server = new GraphqlSubscriptionServer()) {
            GraphqlEndpoint endpoint
                    = context.getEndpoint(server.start() + "?queryFile=bookAdded.graphql", GraphqlEndpoint.class);
            IllegalStateException failure = new IllegalStateException("processor failed");
            AtomicInteger released = new AtomicInteger();
            CompletableFuture<String> delivered = new CompletableFuture<>();
            // Bypass the route's own exception handling to exercise a misbehaving AsyncProcessor directly.
            Processor processor = new AsyncProcessorSupport() {
                @Override
                public boolean process(Exchange exchange, AsyncCallback callback) {
                    if (started.incrementAndGet() == 1) {
                        if (callbackFirst) {
                            callback.done(true);
                        }
                        throw failure;
                    }
                    delivered.complete(exchange.getMessage().getBody(String.class));
                    callback.done(true);
                    return true;
                }
            };
            try (GraphqlConsumer consumer = new GraphqlConsumer(endpoint, processor) {
                @Override
                public void releaseExchange(Exchange exchange, boolean autoRelease) {
                    released.incrementAndGet();
                    super.releaseExchange(exchange, autoRelease);
                }
            }) {
                CompletableFuture<Throwable> reported = captureFailure(consumer);
                consumer.start();
                assertEquals("connection_init", server.receive().get("type"));
                String id = server.receive().getString("id");
                sendEvent(server, id, 1);
                sendEvent(server, id, 2);
                try {
                    assertSame(failure, reported.get(15, TimeUnit.SECONDS));
                    assertEquals("{\"data\":2}", delivered.get(15, TimeUnit.SECONDS));
                } finally {
                    if (!delivered.isDone()) {
                        consumer.prepareShutdown(false, true);
                    }
                }
                consumer.stop();
                assertEquals(2, started.get());
                assertEquals(2, released.get());
            }
            assertEquals("complete", server.receive().get("type"));
            assertEquals(1000, server.closeCode());
        }
    }

    private CompletableFuture<Throwable> captureFailure(GraphqlConsumer consumer) {
        CompletableFuture<Throwable> reported = new CompletableFuture<>();
        consumer.setExceptionHandler(new LoggingExceptionHandler(context, GraphqlConsumer.class) {
            @Override
            public void handleException(String message, Exchange exchange, Throwable exception) {
                reported.complete(exception);
            }
        });
        return reported;
    }

    private Processor slowAsyncProcessor() {
        return new AsyncProcessorSupport() {
            @Override
            public boolean process(Exchange exchange, AsyncCallback callback) {
                if (started.incrementAndGet() == 1) {
                    release.thenRun(() -> callback.done(false));
                    entered.complete(null);
                    return false;
                }
                callback.done(true);
                return true;
            }
        };
    }

    private String startRoute(GraphqlSubscriptionServer server, Processor processor) throws Exception {
        return startRoute(server, processor, "");
    }

    private String startRoute(GraphqlSubscriptionServer server, Processor processor, String options) throws Exception {
        String uri = server.start() + "?queryFile=bookAdded.graphql&bridgeErrorHandler=true" + options;
        context.addRoutes(new RouteBuilder() {
            @Override
            public void configure() {
                onException(Exception.class).handled(true).to("mock:errors");
                from(uri).routeId("books").process(processor).to("mock:books");
            }
        });
        assertEquals("connection_init", server.receive().get("type"));
        String id = server.receive().getString("id");
        sendEvent(server, id, 1);
        entered.get(10, TimeUnit.SECONDS);
        return id;
    }

    private void sendEvent(GraphqlSubscriptionServer server, String id, int value) throws Exception {
        server.send("{\"type\":\"next\",\"id\":\"" + id + "\",\"payload\":{\"data\":" + value + "}}");
    }
}
