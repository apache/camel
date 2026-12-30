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
package org.apache.camel.component.graphql.server;

import java.net.InetSocketAddress;
import java.nio.ByteBuffer;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;

import org.apache.camel.util.json.JsonObject;
import org.apache.camel.util.json.Jsoner;
import org.eclipse.jetty.server.Server;
import org.eclipse.jetty.server.ServerConnector;
import org.eclipse.jetty.websocket.api.Callback;
import org.eclipse.jetty.websocket.api.Session;
import org.eclipse.jetty.websocket.server.WebSocketUpgradeHandler;

import static org.junit.jupiter.api.Assertions.assertNotNull;

/**
 * A loopback GraphQL peer. Tests control the event stream and can delay the acknowledgement.
 */
public class GraphqlSubscriptionServer implements Session.Listener.AutoDemanding, AutoCloseable {

    private final Server server = new Server(new InetSocketAddress("127.0.0.1", 0));
    private final BlockingQueue<JsonObject> messages = new LinkedBlockingQueue<>();
    private volatile CompletableFuture<Integer> closed;
    private final CompletableFuture<Byte> pong = new CompletableFuture<>();
    private volatile Session session;
    private boolean autoAcknowledge = true;

    public void disableAutoAcknowledge() {
        autoAcknowledge = false;
    }

    public String start() throws Exception {
        server.setHandler(WebSocketUpgradeHandler.from(server, container -> container.addMapping("/graphql",
                (request, response, callback) -> {
                    if (!request.hasSubProtocol("graphql-transport-ws")) {
                        return null;
                    }
                    response.setAcceptedSubProtocol("graphql-transport-ws");
                    return this;
                })));
        server.start();
        return "graphql://ws://127.0.0.1:" + ((ServerConnector) server.getConnectors()[0]).getLocalPort() + "/graphql";
    }

    @Override
    public void onWebSocketOpen(Session session) {
        closed = new CompletableFuture<>();
        this.session = session;
    }

    @Override
    public void onWebSocketPong(ByteBuffer payload) {
        pong.complete(payload.get());
    }

    public byte ping(byte value) throws Exception {
        Callback.Completable.with(callback -> session.sendPing(ByteBuffer.wrap(new byte[] { value }), callback))
                .get(5, TimeUnit.SECONDS);
        return pong.get(5, TimeUnit.SECONDS);
    }

    @Override
    public void onWebSocketText(String text) {
        JsonObject message = Jsoner.deserialize(text, new JsonObject());
        messages.add(message);
        if (autoAcknowledge && "connection_init".equals(message.get("type"))) {
            session.sendText("{\"type\":\"connection_ack\"}", Callback.NOOP);
        }
    }

    @Override
    public void onWebSocketClose(int statusCode, String reason, Callback callback) {
        closed.complete(statusCode);
        callback.succeed();
    }

    public String authorization() {
        return session.getUpgradeRequest().getHeader("Authorization");
    }

    public JsonObject receive() throws InterruptedException {
        JsonObject message = messages.poll(10, TimeUnit.SECONDS);
        assertNotNull(message, "Timed out waiting for a GraphQL client message");
        return message;
    }

    public void send(String text) throws Exception {
        Callback.Completable.with(callback -> session.sendText(text, callback)).get(10, TimeUnit.SECONDS);
    }

    public void sendFragments(String first, String last) throws Exception {
        Callback.Completable.with(callback -> session.sendPartialText(first, false, callback))
                .compose(callback -> session.sendPartialText(last, true, callback)).get(10, TimeUnit.SECONDS);
    }

    public int closeCode() throws Exception {
        return closed.get(10, TimeUnit.SECONDS);
    }

    public void closeConnection(int code, String reason) {
        session.close(code, reason, Callback.NOOP);
    }

    @Override
    public void close() throws Exception {
        server.stop();
    }
}
