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
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CopyOnWriteArrayList;

import org.apache.camel.util.json.JsonObject;
import org.apache.camel.util.json.Jsoner;

/**
 * A transport whose server side is played by the test. The methods act on the latest connection; an older one is
 * reached with {@link #connection(int)}. The events are delivered on the calling thread.
 */
public final class FakeTransport implements GatewayTransport {

    private final List<FakeConnection> connections = new CopyOnWriteArrayList<>();

    @Override
    public CompletableFuture<Void> connect(URI uri, Listener listener) {
        FakeConnection connection = new FakeConnection(uri, listener);
        connections.add(connection);
        return connection.connected;
    }

    /**
     * Reports the connection as open. As with the JDK, this comes before {@link #completeConnect()}.
     */
    public void open() {
        latest().open();
    }

    /**
     * Completes the future of the connect call.
     */
    public void completeConnect() {
        latest().connected.complete(null);
    }

    public void failConnect(Throwable failure) {
        latest().failConnect(failure);
    }

    public void receive(String json) {
        latest().receive(json);
    }

    public void serverClose(int code) {
        latest().serverClose(code);
    }

    /**
     * The URI of each connect call.
     */
    public List<URI> connects() {
        return connections.stream().map(connection -> connection.uri).toList();
    }

    /**
     * The frames that were sent on the latest connection.
     */
    public List<JsonObject> sent() {
        return latest().sent();
    }

    /**
     * The last frame that was sent on the latest connection, or null.
     */
    public JsonObject lastSent() {
        List<JsonObject> sent = sent();
        return sent.isEmpty() ? null : sent.get(sent.size() - 1);
    }

    public boolean aborted() {
        return latest().aborted();
    }

    /**
     * The code that the client closed the latest connection with, or null.
     */
    public Integer closedWith() {
        return latest().closedWith();
    }

    public FakeConnection connection(int index) {
        return connections.get(index);
    }

    private FakeConnection latest() {
        if (connections.isEmpty()) {
            throw new AssertionError("Nothing has connected yet");
        }
        return connections.get(connections.size() - 1);
    }

    /**
     * One connect call and what happened on its connection.
     */
    public static final class FakeConnection implements Connection {

        private final URI uri;
        private final Listener listener;
        private final CompletableFuture<Void> connected = new CompletableFuture<>();
        private final List<JsonObject> sent = new CopyOnWriteArrayList<>();
        private volatile RuntimeException sendFailure;
        private volatile boolean aborted;
        private volatile Integer closedWith;

        private FakeConnection(URI uri, Listener listener) {
            this.uri = uri;
            this.listener = listener;
        }

        public void open() {
            listener.onOpen(this);
        }

        public void failConnect(Throwable failure) {
            connected.completeExceptionally(failure);
        }

        public void receive(String json) {
            listener.onText(json);
        }

        public void serverClose(int code) {
            listener.onClosed(code, "");
        }

        /**
         * Makes each later send fail.
         */
        public void failSends(RuntimeException failure) {
            sendFailure = failure;
        }

        public List<JsonObject> sent() {
            return List.copyOf(sent);
        }

        public boolean aborted() {
            return aborted;
        }

        public Integer closedWith() {
            return closedWith;
        }

        @Override
        public void sendText(String message) {
            if (sendFailure != null) {
                throw sendFailure;
            }
            sent.add(Jsoner.deserialize(message, (JsonObject) null));
        }

        @Override
        public void close(int code, String reason) {
            closedWith = code;
        }

        @Override
        public void abort() {
            aborted = true;
        }
    }
}
