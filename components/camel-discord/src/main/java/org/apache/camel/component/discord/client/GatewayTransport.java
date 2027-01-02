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
import java.util.concurrent.CompletableFuture;

/**
 * Opens WebSocket connections to the Discord gateway. The callbacks can arrive on any thread.
 */
public interface GatewayTransport {

    /**
     * Opens a connection. The listener can be called before the returned future completes.
     *
     * @return a future that fails when the handshake fails
     */
    CompletableFuture<Void> connect(URI uri, Listener listener);

    /**
     * Receives the events of one connection, in order and one at a time.
     */
    interface Listener {

        /**
         * The connection is open. Always called before the first {@link #onText(String)}.
         */
        void onOpen(Connection connection);

        /**
         * A complete message arrived.
         */
        void onText(String message);

        /**
         * The connection is closed. Called at most once.
         *
         * @param code the close code, or -1 when there was no close frame
         */
        void onClosed(int code, String reason);
    }

    /**
     * An open connection. No method throws. After a {@link #close(int, String)} or an {@link #abort()},
     * {@link #sendText(String)} and {@link #close(int, String)} do nothing. {@link #abort()} always ends the
     * connection, and can be repeated.
     */
    interface Connection {

        /**
         * Queues a message. Messages are sent in order and never overlap.
         */
        void sendText(String message);

        /**
         * Sends a close frame. For Discord, the codes 1000 and 1001 also end the session.
         */
        void close(int code, String reason);

        /**
         * Drops the connection without a close frame.
         */
        void abort();
    }
}
