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

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;

import org.apache.camel.builder.RouteBuilder;
import org.apache.camel.component.mock.MockEndpoint;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

/**
 * Producers that send at the same time on a new endpoint share one WebSocket connection: each of them used to create a
 * client and connect, and the connect of one replaced the client and the WebSocket of another, which made its send fail
 * with a failed handshake.
 */
class VertxWebsocketConcurrentProducerTest extends VertxWebSocketTestSupport {

    private static final int SENDERS = 5;

    @Test
    void concurrentFirstSendsShareOneConnection() throws Exception {
        MockEndpoint mock = getMockEndpoint("mock:result");
        mock.expectedMessageCount(SENDERS);

        CyclicBarrier barrier = new CyclicBarrier(SENDERS);
        ExecutorService senders = Executors.newFixedThreadPool(SENDERS);
        try {
            List<CompletableFuture<Void>> sends = new ArrayList<>();
            for (int i = 0; i < SENDERS; i++) {
                String body = "message-" + i;
                sends.add(CompletableFuture.runAsync(() -> {
                    try {
                        barrier.await(10, TimeUnit.SECONDS);
                    } catch (Exception e) {
                        throw new IllegalStateException(e);
                    }
                    template.sendBody("direct:send", body);
                }, senders));
            }
            for (CompletableFuture<Void> send : sends) {
                send.get(20, TimeUnit.SECONDS);
            }
        } finally {
            senders.shutdownNow();
        }

        mock.assertIsSatisfied(context);

        VertxWebsocketComponent component = context.getComponent("vertx-websocket", VertxWebsocketComponent.class);
        int peers = component.getVertxHostRegistry().values().stream()
                .mapToInt(host -> host.getConnectedPeers().size())
                .sum();
        assertEquals(1, peers, "the producers share one connection");
    }

    @Override
    protected RouteBuilder createRouteBuilder() {
        return new RouteBuilder() {
            @Override
            public void configure() {
                fromF("vertx-websocket:localhost:%d/test", port.getPort())
                        .to("mock:result");

                from("direct:send")
                        .toF("vertx-websocket:localhost:%d/test", port.getPort());
            }
        };
    }
}
