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
import java.net.http.WebSocket;
import java.time.Duration;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;
import java.util.concurrent.CompletionStage;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * The {@link GatewayTransport} on the WebSocket client of the JDK. Neither the URI nor the content of a message is
 * logged.
 */
public final class JdkWebSocketTransport implements GatewayTransport {

    private static final Logger LOG = LoggerFactory.getLogger(JdkWebSocketTransport.class);
    private static final Duration CONNECT_TIMEOUT = Duration.ofSeconds(20);
    private static final Duration CLOSE_TIMEOUT = Duration.ofSeconds(5);
    // the JDK uses this code when the connection ends without a close frame
    private static final int NO_CLOSE_FRAME = 1006;

    private final HttpClient http;
    private final Duration closeTimeout;

    public JdkWebSocketTransport(HttpClient http) {
        this(http, CLOSE_TIMEOUT);
    }

    JdkWebSocketTransport(HttpClient http, Duration closeTimeout) {
        this.http = http;
        this.closeTimeout = closeTimeout;
    }

    @Override
    public CompletableFuture<Void> connect(URI uri, Listener listener) {
        CompletableFuture<Void> connected = new CompletableFuture<>();
        try {
            http.newWebSocketBuilder()
                    .connectTimeout(CONNECT_TIMEOUT)
                    .buildAsync(uri, new Receiver(listener))
                    .whenComplete((socket, failure) -> {
                        if (failure == null) {
                            connected.complete(null);
                        } else {
                            connected.completeExceptionally(withoutUri(failure));
                        }
                    });
        } catch (IllegalArgumentException e) {
            connected.completeExceptionally(withoutUri(e));
        }
        return connected;
    }

    // the message of the JDK for an invalid URI repeats it, with its query
    private static Throwable withoutUri(Throwable failure) {
        Throwable cause = failure instanceof CompletionException && failure.getCause() != null ? failure.getCause() : failure;
        return cause instanceof IllegalArgumentException ? new IllegalArgumentException("Invalid gateway URL") : cause;
    }

    // the JDK calls these methods one at a time, and onOpen first
    private final class Receiver implements WebSocket.Listener {

        private final Listener listener;
        private JdkConnection connection;
        private StringBuilder parts = new StringBuilder();

        private Receiver(Listener listener) {
            this.listener = listener;
        }

        @Override
        public void onOpen(WebSocket socket) {
            connection = new JdkConnection(socket, listener);
            connection.opened();
            socket.request(1);
        }

        @Override
        public CompletionStage<?> onText(WebSocket socket, CharSequence data, boolean last) {
            parts.append(data);
            if (last) {
                String message = parts.toString();
                // a new one, so that the memory of a large message is freed
                parts = new StringBuilder();
                connection.received(message);
            }
            socket.request(1);
            return null;
        }

        @Override
        public CompletionStage<?> onClose(WebSocket socket, int code, String reason) {
            connection.ended(code == NO_CLOSE_FRAME ? -1 : code, reason);
            // the answer of the JDK cannot go out while a send is stalled, and the socket would stay open
            CompletableFuture.delayedExecutor(closeTimeout.toMillis(), TimeUnit.MILLISECONDS).execute(socket::abort);
            return null;
        }

        @Override
        public void onError(WebSocket socket, Throwable error) {
            // without the message, which could hold the URI
            connection.ended(-1, error.getClass().getSimpleName());
        }
    }

    private final class JdkConnection implements Connection {

        private final WebSocket socket;
        private final Listener listener;
        // held while the listener runs, so that it gets one event at a time
        private final Object delivery = new Object();
        // completed when the listener must not hear anything more
        private final CompletableFuture<Void> finished = new CompletableFuture<>();
        // several queued sends can fail at once
        private final AtomicBoolean sendFailed = new AtomicBoolean();
        // the next two fields are guarded by this
        private CompletableFuture<?> lastSend = CompletableFuture.completedFuture(null);
        private boolean closed;

        private JdkConnection(WebSocket socket, Listener listener) {
            this.socket = socket;
            this.listener = listener;
        }

        @Override
        public void sendText(String message) {
            CompletableFuture<?> send;
            synchronized (this) {
                if (closed) {
                    return;
                }
                // the JDK rejects a send while another one is pending
                send = lastSend.thenCompose(previous -> socket.sendText(message, true));
                lastSend = send;
            }
            abortOnFailure(send);
        }

        @Override
        public void close(int code, String reason) {
            CompletableFuture<?> send;
            synchronized (this) {
                if (closed) {
                    return;
                }
                closed = true;
                send = lastSend.thenCompose(previous -> socket.sendClose(code, reason));
            }
            finished.copy().orTimeout(closeTimeout.toMillis(), TimeUnit.MILLISECONDS).whenCompleteAsync((done, timedOut) -> {
                if (timedOut != null) {
                    socket.abort();
                    ended(-1, "");
                }
            });
            abortOnFailure(send);
        }

        @Override
        public void abort() {
            synchronized (this) {
                closed = true;
            }
            // also after a close, so that nothing is left waiting for it; the caller knows that the connection is gone,
            // so the listener is not told
            finished.complete(null);
            socket.abort();
        }

        // on another thread, so that a listener that sends is never called back from inside its own call
        private void abortOnFailure(CompletableFuture<?> send) {
            send.whenCompleteAsync((sent, failure) -> {
                if (failure != null && !finished.isDone() && sendFailed.compareAndSet(false, true)) {
                    socket.abort();
                    ended(-1, "Sending a message failed");
                }
            });
        }

        private void opened() {
            deliver(() -> listener.onOpen(this));
        }

        private void received(String message) {
            deliver(() -> listener.onText(message));
        }

        private void ended(int code, String reason) {
            synchronized (this) {
                closed = true;
            }
            synchronized (delivery) {
                if (finished.complete(null)) {
                    call(() -> listener.onClosed(code, reason));
                }
            }
        }

        private void deliver(Runnable event) {
            synchronized (delivery) {
                if (!finished.isDone()) {
                    call(event);
                }
            }
        }

        private void call(Runnable event) {
            try {
                event.run();
            } catch (RuntimeException e) {
                // the connection must go on; without the message, which could hold content
                LOG.warn("The listener of the WebSocket failed with {}", e.getClass().getName());
            }
        }
    }
}
