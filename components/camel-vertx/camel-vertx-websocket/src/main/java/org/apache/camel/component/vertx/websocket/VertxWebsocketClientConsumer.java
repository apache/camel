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
package org.apache.camel.component.vertx.websocket;

import java.util.concurrent.CompletableFuture;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import java.util.concurrent.locks.Lock;
import java.util.concurrent.locks.ReentrantLock;

import io.vertx.core.Context;
import io.vertx.core.Promise;
import io.vertx.core.Vertx;
import io.vertx.core.http.WebSocket;
import org.apache.camel.Endpoint;
import org.apache.camel.Exchange;
import org.apache.camel.Message;
import org.apache.camel.Processor;
import org.apache.camel.support.DefaultConsumer;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

public class VertxWebsocketClientConsumer extends DefaultConsumer {
    private static final Logger LOG = LoggerFactory.getLogger(VertxWebsocketClientConsumer.class);
    private static final long NO_TIMER = -1;

    private final Lock reconnectLock = new ReentrantLock();
    private final AtomicBoolean reconnecting = new AtomicBoolean();
    // id of the periodic reconnect timer, guarded by reconnectLock
    private long reconnectTimerId = NO_TIMER;
    // the WebSocket that a reconnect attempt closed because the consumer was stopped: its close event is not a lost
    // connection
    private volatile WebSocket discarded;
    // the connect of the reconnect attempt in flight, cancelled by a stop so that the stop does not wait for the
    // connect timeout of a server that does not answer the handshake
    private volatile CompletableFuture<WebSocket> pendingReconnect;

    public VertxWebsocketClientConsumer(Endpoint endpoint, Processor processor) {
        super(endpoint, processor);
    }

    @Override
    public VertxWebsocketEndpoint getEndpoint() {
        return (VertxWebsocketEndpoint) super.getEndpoint();
    }

    @Override
    protected void doStart() throws Exception {
        connect(false);
    }

    /**
     * Returns the WebSocket of the endpoint, connected with the handlers of this consumer. One call at a time for all
     * the client consumers of the endpoint (a route that is stopped and started again gets a new consumer): a start and
     * a reconnect attempt that both find no open WebSocket would each open one.
     *
     * @param reconnect whether this is a reconnect attempt. A reconnect attempt that gets the lock after its consumer
     *                  was stopped returns {@code null} without touching the WebSocket of the endpoint. A stop that
     *                  comes after that check waits for the lock, and then detaches the handlers this attempt set. A
     *                  reconnect attempt that opened a WebSocket and finds the consumer no longer started closes that
     *                  WebSocket and returns {@code null}. This is done while the lock is held: a start that waits for
     *                  the lock then finds the WebSocket closed and connects again, instead of taking over a WebSocket
     *                  that is about to be closed. A stop cancels the pending connect of a reconnect attempt, which
     *                  then fails with a CancellationException instead of holding the lock until the connect timeout:
     *                  {@code null} is only returned when the handshake completed before the cancel.
     */
    private WebSocket connect(boolean reconnect) throws Exception {
        Lock connectLock = getEndpoint().getClientConsumerConnectLock();
        connectLock.lock();
        try {
            if (reconnect && !isStarted()) {
                // Stopped before this attempt got the lock. The WebSocket of the endpoint may now belong to the
                // consumer of a restarted route, or to a producer: do not attach the handlers of this consumer to it.
                return null;
            }
            // Use the BiConsumer overload: getWebSocket tells the callback whether the socket was already open.
            // This avoids a racy external isWebSocketOpen() check: a producer (which does not hold connectLock)
            // could open and cache a WebSocket between that check and getWebSocket(), causing the consumer to
            // treat a pre-existing producer socket as its own and close it on stop.
            AtomicReference<WebSocket> opened = new AtomicReference<>();
            WebSocket webSocket = getEndpoint().getWebSocket((ws, wasAlreadyOpen) -> {
                configureWebSocketHandlers(ws);
                if (!wasAlreadyOpen) {
                    opened.set(ws);
                }
            }, reconnect ? this::reconnectPending : null);
            WebSocket mine = opened.get();
            if (reconnect && mine != null && !isStarted()) {
                // Stopped while connecting. Not for a WebSocket that was already open: it belongs to the endpoint.
                discarded = mine;
                getEndpoint().discardWebSocket(mine);
                return null;
            }
            sendConnectMessage(webSocket);
            return webSocket;
        } finally {
            if (reconnect) {
                pendingReconnect = null;
            }
            connectLock.unlock();
        }
    }

    private void reconnectPending(CompletableFuture<WebSocket> future) {
        pendingReconnect = future;
        // the stop may have looked for a pending connect before this one was set
        if (!isStarted()) {
            future.cancel(false);
        }
    }

    /**
     * Sends the connectMessage, such as a subscribe request, each time the consumer connects: when it starts and after
     * each reconnect.
     */
    private void sendConnectMessage(WebSocket webSocket) {
        String connectMessage = getEndpoint().getConfiguration().getConnectMessage();
        if (connectMessage == null || webSocket == null || webSocket.isClosed()) {
            return;
        }
        webSocket.writeTextMessage(connectMessage).onFailure(cause -> LOG.warn(
                "Failed to send the connectMessage to {} due to {}. It is sent again when the consumer reconnects.",
                webSocket.remoteAddress(), cause.getMessage(), cause));
    }

    @Override
    protected void doStop() throws Exception {
        // a stopped consumer does not reconnect
        cancelReconnect();
        // A reconnect attempt waiting for its handshake holds the connect lock: end its wait instead of waiting for
        // the connect timeout
        CompletableFuture<WebSocket> pending = pendingReconnect;
        if (pending != null) {
            pending.cancel(false);
        }
        // Detach this consumer's handlers so a stopped consumer no longer processes incoming messages.
        Lock connectLock = getEndpoint().getClientConsumerConnectLock();
        connectLock.lock();
        try {
            getEndpoint().clearWebSocketHandlers(this);
        } finally {
            connectLock.unlock();
        }
        super.doStop();
    }

    protected void configureWebSocketHandlers(WebSocket webSocket) {
        getEndpoint().setHandlerOwner(this);
        webSocket.binaryMessageHandler(buffer -> this.handleResult(buffer.getBytes()));
        webSocket.textMessageHandler(this::handleResult);
        webSocket.closeHandler(event -> {
            if (isStarted() && webSocket != discarded) {
                LOG.info("WebSocket disconnected from {}. Attempting to reconnect...", webSocket.remoteAddress());
                scheduleReconnect(webSocket);
            }
        });
        webSocket.exceptionHandler(exception -> {
            if (VertxWebsocketHelper.isConnectionClosed(exception)) {
                // Ignore as there's already a close handler registered
                return;
            }
            Exchange exchange = createExchange(false);
            getExceptionHandler().handleException("Error processing exchange", exchange, exception);
            releaseExchange(exchange, false);
        });
    }

    /**
     * Starts the periodic reconnect, unless it is already running: a consumer has one reconnect timer, whatever the
     * number of close events it gets.
     */
    private void scheduleReconnect(WebSocket closedWebSocket) {
        reconnectLock.lock();
        try {
            if (reconnectTimerId != NO_TIMER || !isStarted()) {
                return;
            }
            VertxWebsocketConfiguration configuration = getEndpoint().getConfiguration();
            AtomicInteger reconnectAttempts = new AtomicInteger();
            reconnectTimerId = getEndpoint().getVertx().setPeriodic(configuration.getReconnectInitialDelay(),
                    configuration.getReconnectInterval(),
                    timerId -> reconnect(timerId, closedWebSocket, configuration, reconnectAttempts));
        } finally {
            reconnectLock.unlock();
        }
    }

    private void reconnect(
            long timerId, WebSocket closedWebSocket, VertxWebsocketConfiguration configuration,
            AtomicInteger reconnectAttempts) {
        if (!isStarted()) {
            cancelReconnect(timerId);
            return;
        }
        // An attempt can take longer than the reconnect interval (up to the connect timeout). Attempts that
        // overlap would each open a WebSocket with the handlers of this consumer.
        if (!reconnecting.compareAndSet(false, true)) {
            return;
        }
        Vertx vertx = getEndpoint().getVertx();
        vertx.executeBlocking(() -> connect(true), false)
                .onComplete(result -> {
                    reconnecting.set(false);
                    if (result.succeeded()) {
                        cancelReconnect(timerId);
                        // null: the attempt closed its WebSocket because the consumer was stopped
                        if (result.result() != null && result.result().isClosed()) {
                            // closed again while its close event was ignored because this timer was still running
                            scheduleReconnect(result.result());
                        }
                    } else {
                        if (!isStarted()) {
                            // stopped: a stop cancels the pending connect, which is not a failed attempt
                            LOG.debug("WebSocket reconnect to {} abandoned as the consumer is stopped",
                                    closedWebSocket.remoteAddress());
                            return;
                        }
                        Throwable cause = result.cause();
                        if (cause != null) {
                            LOG.debug("WebSocket reconnect to {} failed due to {}", closedWebSocket.remoteAddress(),
                                    cause);
                        }

                        if (configuration.getMaxReconnectAttempts() > 0) {
                            if (reconnectAttempts.incrementAndGet() == configuration.getMaxReconnectAttempts()) {
                                LOG.warn(
                                        "Reconnect max attempts ({}) exhausted. Giving up trying to reconnect to {}",
                                        configuration.getMaxReconnectAttempts(), closedWebSocket.remoteAddress());
                                cancelReconnect(timerId);
                            }
                        }
                    }
                });
    }

    private void cancelReconnect() {
        reconnectLock.lock();
        try {
            if (reconnectTimerId != NO_TIMER) {
                getEndpoint().getVertx().cancelTimer(reconnectTimerId);
                reconnectTimerId = NO_TIMER;
            }
        } finally {
            reconnectLock.unlock();
        }
    }

    private void cancelReconnect(long timerId) {
        reconnectLock.lock();
        try {
            getEndpoint().getVertx().cancelTimer(timerId);
            if (reconnectTimerId == timerId) {
                reconnectTimerId = NO_TIMER;
            }
        } finally {
            reconnectLock.unlock();
        }
    }

    protected void handleResult(Object result) {
        Exchange exchange = createExchange(false);
        Message message = exchange.getMessage();
        message.setBody(result);
        processExchange(exchange);
    }

    protected void processExchange(Exchange exchange) {
        Vertx vertx = getEndpoint().getVertx();
        // ordered: Vert.x runs the blocking tasks of the WebSocket's context one after the other, so the messages reach
        // the route in the order they are received
        boolean ordered = !getEndpoint().getConfiguration().isParallelProcessing();
        if (getEndpoint().isSynchronous()) {
            // synchronous path: run on worker, block until done
            vertx.executeBlocking(() -> {
                createUoW(exchange);
                getProcessor().process(exchange);
                return null;
            }, ordered).onComplete(result -> {
                try {
                    if (result.failed()) {
                        Throwable cause = result.cause();
                        getExceptionHandler().handleException(cause);
                    }
                } finally {
                    doneUoW(exchange);
                    releaseExchange(exchange, false);
                }
            });
        } else {
            // async path: Promise + runOnContext
            Context context = vertx.getOrCreateContext();
            Promise<Void> done = Promise.promise();
            try {
                vertx.executeBlocking(() -> {
                    createUoW(exchange);
                    getAsyncProcessor().process(exchange, doneSync -> context.runOnContext(v -> done.tryComplete()));
                    return null;
                }, ordered).onFailure(done::tryFail);
            } catch (Exception e) {
                done.tryFail(e);
            }
            done.future().onComplete(result -> {
                try {
                    if (result.failed()) {
                        Throwable cause = result.cause();
                        getExceptionHandler().handleException(cause);
                    }
                } finally {
                    doneUoW(exchange);
                    releaseExchange(exchange, false);
                }
            });
        }
    }
}
