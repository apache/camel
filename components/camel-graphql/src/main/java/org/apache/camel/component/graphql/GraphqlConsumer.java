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
import java.net.http.HttpClient;
import java.net.http.WebSocket;
import java.nio.ByteBuffer;
import java.time.Duration;
import java.util.ArrayDeque;
import java.util.Queue;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionStage;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;

import org.apache.camel.AsyncCallback;
import org.apache.camel.Exchange;
import org.apache.camel.Processor;
import org.apache.camel.ShutdownRunningTask;
import org.apache.camel.Suspendable;
import org.apache.camel.spi.ExecutorServiceManager;
import org.apache.camel.spi.ShutdownAware;
import org.apache.camel.spi.ShutdownStrategy;
import org.apache.camel.support.DefaultConsumer;
import org.apache.camel.util.json.JsonArray;
import org.apache.camel.util.json.JsonObject;
import org.apache.camel.util.json.Jsoner;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Receives one GraphQL subscription per WebSocket using the graphql-transport-ws protocol.
 */
public class GraphqlConsumer extends DefaultConsumer implements ShutdownAware, Suspendable {

    private static final String PROTOCOL = "graphql-transport-ws";
    private static final String ID = "1";
    private static final Logger LOG = LoggerFactory.getLogger(GraphqlConsumer.class);

    private volatile Subscription subscription;

    public GraphqlConsumer(GraphqlEndpoint endpoint, Processor processor) {
        super(endpoint, processor);
    }

    @Override
    public GraphqlEndpoint getEndpoint() {
        return (GraphqlEndpoint) super.getEndpoint();
    }

    @Override
    protected void doInit() throws Exception {
        super.doInit();
        if (getHealthCheck() == null) {
            setHealthCheck(new GraphqlConsumerHealthCheck(this));
        }
    }

    boolean isSubscribed() {
        Subscription current = subscription;
        return current != null && current.subscribed && !current.finished;
    }

    record Termination(String reason, Throwable failure) {
    }

    Termination termination() {
        Subscription current = subscription;
        return current == null ? null : current.termination;
    }

    CompletableFuture<WebSocket> sendPong(WebSocket socket, JsonObject ping) {
        JsonObject pong = new JsonObject();
        pong.put("type", "pong");
        if (ping.containsKey("payload")) {
            pong.put("payload", ping.get("payload"));
        }
        return socket.sendText(pong.toJson(), true);
    }

    @Override
    protected void doStart() throws Exception {
        super.doStart();
        startSubscription();
    }

    @Override
    protected void doSuspend() throws Exception {
        stopSubscription();
        super.doSuspend();
    }

    @Override
    protected void doResume() throws Exception {
        super.doResume();
        startSubscription();
    }

    private void startSubscription() throws Exception {
        if (!getEndpoint().isWebSocket()) {
            throw new IllegalArgumentException("GraphQL subscriptions require a ws or wss URL");
        }
        String query = getEndpoint().getQuery();
        if (query == null || query.isBlank()) {
            throw new IllegalArgumentException("GraphQL subscriptions require query or queryFile");
        }

        Subscription current = new Subscription();
        subscription = current;
        try {
            current.start(query);
        } catch (Exception e) {
            // A failed resume does not automatically invoke doStop.
            subscription = null;
            current.abort();
            throw e;
        }
    }

    private void stopSubscription() throws Exception {
        Subscription current = subscription;
        if (current != null) {
            try {
                current.stop();
            } finally {
                subscription = null;
            }
        }
    }

    @Override
    public boolean deferShutdown(ShutdownRunningTask shutdownRunningTask) {
        // Stop intake before Camel counts pending work. Stopping the consumer also stops its route processors.
        Subscription current = subscription;
        if (current != null) {
            current.finish(null, null);
        }
        return true;
    }

    @Override
    public int getPendingExchangesSize() {
        Subscription current = subscription;
        return current == null ? 0 : current.pending();
    }

    @Override
    public void prepareShutdown(boolean suspendOnly, boolean forced) {
        Subscription current = subscription;
        if (current != null) {
            current.finish(null, null);
            if (forced) {
                current.abort();
            }
        }
    }

    @Override
    protected void doStop() throws Exception {
        try {
            stopSubscription();
        } finally {
            super.doStop();
        }
    }

    // Each start gets its own listener so callbacks from a previous connection cannot affect a restarted route.
    private final class Subscription implements WebSocket.Listener {
        private final ExecutorServiceManager executors = getEndpoint().getCamelContext().getExecutorServiceManager();
        private final long timeout = getEndpoint().getWebSocketTimeout();
        private final CompletableFuture<Void> acknowledged = new CompletableFuture<>();
        private final CompletableFuture<Void> closed = new CompletableFuture<>();
        private final CompletableFuture<Void> drained = new CompletableFuture<>();
        private final StringBuilder text = new StringBuilder();
        private final Queue<String> events = new ArrayDeque<>();
        private ExecutorService io;
        private ExecutorService worker;
        private HttpClient client;
        private WebSocket socket;
        private CompletableFuture<?> pendingPong = CompletableFuture.completedFuture(null);
        private CompletableFuture<Void> closing = CompletableFuture.completedFuture(null);
        private volatile boolean subscribed;
        private volatile boolean finished;
        private volatile boolean aborted;
        private volatile Termination termination;
        // Guarded by the subscription lock, shared by the listener, Camel shutdown and asynchronous route callbacks.
        private boolean delivering;
        private Throwable pendingFailure;

        void start(String query) throws Exception {
            io = executors.newCachedThreadPool(GraphqlConsumer.this, "GraphQLWebSocket");
            worker = executors.newSingleThreadExecutor(GraphqlConsumer.this, "GraphQLConsumer");
            client = HttpClient.newBuilder().executor(io).build();
            WebSocket.Builder builder = client.newWebSocketBuilder()
                    .connectTimeout(Duration.ofMillis(timeout)).subprotocols(PROTOCOL);
            GraphqlEndpoint endpoint = getEndpoint();
            if (endpoint.getAccessToken() != null) {
                String scheme = endpoint.getJwtAuthorizationType();
                String authorization = (scheme != null ? scheme : "Bearer") + " " + endpoint.getAccessToken();
                // The JDK includes the entire header value in its validation exception.
                if (authorization.chars().anyMatch(c -> c < 0x20 || c > 0x7e)) {
                    throw new IllegalArgumentException("Invalid GraphQL Authorization header");
                }
                builder.header(GraphqlConstants.AUTHORIZATION, authorization);
            }
            socket = builder.buildAsync(endpoint.getHttpUri(), this).get(timeout, TimeUnit.MILLISECONDS);
            if (!PROTOCOL.equals(socket.getSubprotocol())) {
                throw new IOException("GraphQL server did not negotiate " + PROTOCOL);
            }
            socket.sendText("{\"type\":\"connection_init\"}", true).get(timeout, TimeUnit.MILLISECONDS);
            socket.request(1);
            acknowledged.get(endpoint.getConnectionInitWaitTimeout(), TimeUnit.MILLISECONDS);

            JsonObject subscribe = new JsonObject();
            subscribe.put("id", ID);
            subscribe.put("type", "subscribe");
            subscribe.put("payload",
                    GraphqlEndpoint.createRequest(query, endpoint.getOperationName(), endpoint.getVariables()));
            socket.sendText(subscribe.toJson(), true).get(timeout, TimeUnit.MILLISECONDS);
            subscribed = true;
            socket.request(1);
        }

        @Override
        public void onOpen(WebSocket webSocket) {
            // start() requests the first message only after sending connection_init.
        }

        @Override
        public CompletionStage<?> onText(WebSocket webSocket, CharSequence data, boolean last) {
            if (finished) {
                webSocket.request(1);
                return null;
            }
            if (data.length() > getEndpoint().getMaxMessageSize() - text.length()) {
                text.setLength(0);
                throw new IllegalArgumentException("GraphQL WebSocket message exceeds maxMessageSize");
            }
            text.append(data);
            if (!last) {
                webSocket.request(1);
                return null;
            }
            JsonObject message = Jsoner.deserialize(text.toString(), (JsonObject) null);
            text.setLength(0);
            if (message == null || !(message.get("type") instanceof String type)) {
                throw new IllegalArgumentException("Invalid GraphQL WebSocket message");
            }
            switch (type) {
                case "connection_ack" -> {
                    if (!acknowledged.complete(null)) {
                        throw new IllegalStateException("Duplicate GraphQL connection_ack");
                    }
                    // start() resumes demand after sending subscribe.
                }
                case "ping" -> {
                    return replyToPing(message).thenRun(() -> webSocket.request(1));
                }
                case "pong" -> webSocket.request(1);
                case "next", "error", "complete" -> processOperation(type, message);
                default -> throw new IllegalArgumentException("Unexpected GraphQL WebSocket message type");
            }
            return null;
        }

        // The JDK permits one pending text send. A route can stop while a pong is being written.
        private synchronized CompletionStage<?> replyToPing(JsonObject ping) {
            if (!finished) {
                // Both the next request and the close handshake must still run after a failed write.
                pendingPong = sendPong(socket, ping).orTimeout(timeout, TimeUnit.MILLISECONDS)
                        .exceptionally(failure -> {
                            finish("GraphQL pong could not be sent", failure);
                            return null;
                        });
            }
            return pendingPong;
        }

        private void processOperation(String type, JsonObject message) {
            if (!(message.get("id") instanceof String id) || id.isEmpty()) {
                throw new IllegalArgumentException("Missing GraphQL operation id");
            }
            if (!ID.equals(id)) {
                socket.request(1);
                return;
            }
            if (!subscribed) {
                throw new IllegalStateException("GraphQL operation received before subscription");
            }
            if ("next".equals(type)) {
                if (!(message.get("payload") instanceof JsonObject payload)) {
                    throw new IllegalArgumentException("Missing GraphQL result");
                }
                enqueue(payload.toJson());
            } else if ("error".equals(type)) {
                if (!(message.get("payload") instanceof JsonArray errors)) {
                    throw new IllegalArgumentException("Missing GraphQL error array");
                }
                finish("GraphQL subscription rejected by the server", new GraphqlSubscriptionException(errors));
            } else {
                finish("GraphQL subscription completed by the server", null);
            }
            // Keep reading control messages, including both kinds of ping and the peer's close frame.
            socket.request(1);
        }

        private synchronized void enqueue(String body) {
            if (finished) {
                return;
            }
            if (events.size() >= getEndpoint().getQueueSize()) {
                finish("GraphQL subscription queue full", new IOException("GraphQL event queue full, event rejected"));
                return;
            }
            events.add(body);
            if (!delivering) {
                dispatchNext();
            }
        }

        synchronized int pending() {
            return events.size() + (delivering ? 1 : 0);
        }

        // Only one task is submitted at a time. A route can complete asynchronously on an entirely different thread.
        private synchronized void dispatchNext() {
            if (aborted) {
                return;
            }
            String body = events.poll();
            if (body != null) {
                delivering = true;
                worker.execute(() -> processEvent(body));
            } else if (pendingFailure != null) {
                delivering = true;
                Throwable failure = pendingFailure;
                pendingFailure = null;
                worker.execute(() -> reportFailure(failure));
            } else {
                delivering = false;
                if (finished) {
                    drained.complete(null);
                    executors.shutdown(worker);
                }
            }
        }

        private void reportFailure(Throwable failure) {
            try {
                handleException("GraphQL subscription failed", failure);
            } finally {
                dispatchNext();
            }
        }

        private void processEvent(String body) {
            Exchange exchange;
            try {
                exchange = createExchange(false);
            } catch (RuntimeException e) {
                reportFailure(e);
                return;
            }
            AsyncCallback callback = defaultConsumerCallback(exchange, false);
            // A custom AsyncProcessor may throw instead of calling back, or throw after a synchronous callback.
            // Only the winner can release the exchange and advance the queue.
            AtomicBoolean completed = new AtomicBoolean();
            try {
                exchange.getMessage().setBody(body);
                exchange.getMessage().setHeader(Exchange.CONTENT_TYPE, "application/json");
                getAsyncProcessor().process(exchange, doneSync -> {
                    if (completed.compareAndSet(false, true)) {
                        completeEvent(callback, doneSync);
                    }
                });
            } catch (RuntimeException e) {
                if (completed.compareAndSet(false, true)) {
                    exchange.setException(e);
                    completeEvent(callback, true);
                } else {
                    handleException(e);
                }
            }
        }

        private void completeEvent(AsyncCallback callback, boolean doneSync) {
            try {
                callback.done(doneSync);
            } finally {
                dispatchNext();
            }
        }

        @Override
        public CompletionStage<?> onBinary(WebSocket webSocket, ByteBuffer data, boolean last) {
            throw new IllegalArgumentException("GraphQL WebSocket messages must be text");
        }

        @Override
        public CompletionStage<?> onClose(WebSocket webSocket, int statusCode, String reason) {
            disconnected(new IOException("GraphQL WebSocket closed with status " + statusCode));
            return null;
        }

        @Override
        public void onError(WebSocket webSocket, Throwable error) {
            disconnected(error);
        }

        private void disconnected(Throwable error) {
            closed.complete(null);
            client.shutdown();
            finish("GraphQL WebSocket disconnected", error);
        }

        // A null reason means Camel requested the stop. A server error or complete already ends the operation.
        synchronized void finish(String reason, Throwable failure) {
            if (finished) {
                return;
            }
            if (reason != null) {
                termination = new Termination(reason, failure);
            }
            finished = true;
            if (failure != null) {
                if (!acknowledged.completeExceptionally(failure)) {
                    pendingFailure = failure;
                }
                LOG.warn("{} on route {}. Restart the route to subscribe again.", reason, getRouteId());
            } else if (reason != null) {
                LOG.info("{} on route {}. Restart the route to subscribe again.", reason, getRouteId());
            }
            if (subscribed && !closed.isDone() && !socket.isOutputClosed()) {
                closing = closeSocket(reason == null);
            }
            if (!delivering) {
                dispatchNext();
            }
        }

        private CompletableFuture<Void> closeSocket(boolean unsubscribe) {
            CompletableFuture<?> sent = pendingPong;
            if (unsubscribe) {
                sent = sent.thenCompose(ignored -> socket.sendText("{\"id\":\"" + ID + "\",\"type\":\"complete\"}", true));
            }
            return sent.thenCompose(ignored -> socket.sendClose(WebSocket.NORMAL_CLOSURE, ""))
                    .thenCompose(ignored -> closed)
                    .orTimeout(timeout, TimeUnit.MILLISECONDS)
                    .exceptionally(error -> {
                        LOG.warn("Could not close the GraphQL WebSocket gracefully on route {}", getRouteId());
                        socket.abort();
                        client.shutdownNow();
                        return null;
                    });
        }

        synchronized void abort() {
            if (aborted) {
                return;
            }
            aborted = true;
            finished = true;
            delivering = false;
            events.clear();
            pendingFailure = null;
            drained.complete(null);
            closed.complete(null);
            if (socket != null && !socket.isInputClosed()) {
                socket.abort();
            }
            if (client != null) {
                client.shutdownNow();
            }
            if (worker != null && !worker.isShutdown()) {
                executors.shutdownNow(worker);
            }
            if (io != null) {
                executors.shutdownNow(io);
            }
        }

        void stop() throws Exception {
            try {
                finish(null, null);
                ShutdownStrategy strategy = getEndpoint().getCamelContext().getShutdownStrategy();
                if (!strategy.isForceShutdown() && !aborted) {
                    // Camel normally already waited via ShutdownAware. Also cover a directly stopped consumer.
                    drained.get(strategy.getTimeout(), strategy.getTimeUnit());
                    closing.get();
                }
            } finally {
                abort();
            }
        }
    }
}
