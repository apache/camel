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
package org.apache.camel.component.slack;

import java.io.IOException;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;

import com.slack.api.model.Message;
import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import org.apache.camel.Consumer;
import org.apache.camel.RuntimeCamelException;
import org.apache.camel.builder.RouteBuilder;
import org.apache.camel.component.mock.MockEndpoint;
import org.apache.camel.test.junit6.CamelTestSupport;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * The consumer looks up the conversation of the endpoint with conversations.list. A direct message (IM) has no name, so
 * it is found by the user ID of the other member or by its conversation ID.
 */
class SlackConsumerConversationTest extends CamelTestSupport {

    private HttpServer server;
    private final List<String> historyChannels = new CopyOnWriteArrayList<>();
    private final Map<String, String> listTypes = new ConcurrentHashMap<>();

    @Override
    protected void setupResources() throws Exception {
        server = HttpServer.create(new InetSocketAddress("localhost", 0), 0);
        server.createContext("/api/conversations.list", this::conversationsList);
        server.createContext("/api/conversations.history", this::conversationsHistory);
        server.start();
    }

    @AfterEach
    void stopServer() {
        context.stop();
        if (server != null) {
            server.stop(0);
        }
    }

    @Override
    public boolean isUseRouteBuilder() {
        return false;
    }

    @Test
    void readsDirectMessageByUserId() throws Exception {
        consumeFrom("U0USER2", "IM");

        assertEquals(List.of("D0IM2"), historyChannels.stream().distinct().toList());
        assertEquals("im", listTypes.get("types"));
    }

    @Test
    void readsDirectMessageByConversationId() throws Exception {
        consumeFrom("D0IM1", "IM");

        assertEquals(List.of("D0IM1"), historyChannels.stream().distinct().toList());
    }

    @Test
    void readsChannelByNameWhenTheListHasConversationsWithoutName() throws Exception {
        consumeFrom("general", "PUBLIC_CHANNEL");

        assertEquals(List.of("C0GENERAL"), historyChannels.stream().distinct().toList());
    }

    @Test
    void failsToStartWhenTheDirectMessageIsNotFound() throws Exception {
        context.start();
        SlackEndpoint endpoint = context.getEndpoint(
                "slack://U0UNKNOWN?token=RAW(xoxp-test)&conversationType=IM&serverUrl=http://localhost:"
                                                     + server.getAddress().getPort(),
                SlackEndpoint.class);
        Consumer consumer = endpoint.createConsumer(exchange -> {
        });

        RuntimeCamelException e = assertThrows(RuntimeCamelException.class, consumer::start);
        assertEquals("Channel U0UNKNOWN not found", e.getMessage());
        consumer.stop();
    }

    private void consumeFrom(String channel, String conversationType) throws Exception {
        context.addRoutes(new RouteBuilder() {
            @Override
            public void configure() {
                fromF("slack://%s?token=RAW(xoxp-test)&serverUrl=http://localhost:%d&conversationType=%s&delay=100",
                        channel, server.getAddress().getPort(), conversationType)
                        .to("mock:result");
            }
        });
        context.start();

        MockEndpoint mock = getMockEndpoint("mock:result");
        mock.expectedMinimumMessageCount(1);
        mock.assertIsSatisfied();
        Message message = mock.getReceivedExchanges().get(0).getMessage().getBody(Message.class);
        assertTrue(message.getText().startsWith("hello"), message.getText());
    }

    /**
     * A list as Slack gives it for a token that sees channels and direct messages: the direct messages have no name.
     */
    private void conversationsList(HttpExchange http) throws IOException {
        String body = new String(http.getRequestBody().readAllBytes(), StandardCharsets.UTF_8);
        for (String pair : body.split("&")) {
            int idx = pair.indexOf('=');
            if (idx > 0) {
                listTypes.put(URLDecoder.decode(pair.substring(0, idx), StandardCharsets.UTF_8),
                        URLDecoder.decode(pair.substring(idx + 1), StandardCharsets.UTF_8));
            }
        }
        respond(http, "{\"ok\":true,\"channels\":["
                      + "{\"id\":\"D0IM1\",\"is_im\":true,\"user\":\"U0USER1\"},"
                      + "{\"id\":\"D0IM2\",\"is_im\":true,\"user\":\"U0USER2\"},"
                      + "{\"id\":\"C0GENERAL\",\"name\":\"general\"}],"
                      + "\"response_metadata\":{\"next_cursor\":\"\"}}");
    }

    private void conversationsHistory(HttpExchange http) throws IOException {
        String body = new String(http.getRequestBody().readAllBytes(), StandardCharsets.UTF_8);
        String channel = null;
        for (String pair : body.split("&")) {
            if (pair.startsWith("channel=")) {
                channel = URLDecoder.decode(pair.substring(8), StandardCharsets.UTF_8);
            }
        }
        historyChannels.add(channel);
        respond(http, "{\"ok\":true,\"messages\":[{\"type\":\"message\",\"text\":\"hello " + channel
                      + "\",\"ts\":\"1700000000.000100\"}],\"has_more\":false}");
    }

    private static void respond(HttpExchange http, String json) throws IOException {
        byte[] bytes = json.getBytes(StandardCharsets.UTF_8);
        http.getResponseHeaders().add("Content-Type", "application/json; charset=utf-8");
        http.sendResponseHeaders(200, bytes.length);
        try (OutputStream os = http.getResponseBody()) {
            os.write(bytes);
        }
    }
}
