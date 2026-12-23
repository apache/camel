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
package org.apache.camel.component.telegram.service;

import java.net.InetSocketAddress;
import java.net.URLDecoder;
import java.net.http.HttpClient;
import java.nio.charset.StandardCharsets;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CopyOnWriteArrayList;

import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Tests the query of the setWebhook call of the Bot API.
 */
class TelegramServiceRestBotAPIAdapterWebhookTest {

    private final List<String> rawQueries = new CopyOnWriteArrayList<>();
    private HttpServer server;
    private TelegramServiceRestBotAPIAdapter adapter;

    @BeforeEach
    void startServer() throws Exception {
        server = HttpServer.create(new InetSocketAddress("localhost", 0), 0);
        server.createContext("/", exchange -> {
            rawQueries.add(exchange.getRequestURI().getRawQuery());
            byte[] body = "{\"ok\":true,\"result\":true}".getBytes(StandardCharsets.UTF_8);
            exchange.sendResponseHeaders(200, body.length);
            exchange.getResponseBody().write(body);
            exchange.close();
        });
        server.start();
        adapter = new TelegramServiceRestBotAPIAdapter(
                HttpClient.newHttpClient(), "http://localhost:" + server.getAddress().getPort(), "mock-token", 1024);
    }

    @AfterEach
    void stopServer() {
        server.stop(0);
    }

    @Test
    void webhookUrlWithQueryIsSentAsOneParameter() {
        String url = "https://my-domain.com/my-test?tenant=a&region=eu";

        assertTrue(adapter.setWebhook(url, "my-secret-token"));

        Map<String, String> params = parameters();
        assertEquals(Map.of("url", url, "secret_token", "my-secret-token"), params);
    }

    @Test
    void webhookUrlWithoutSecretToken() {
        String url = "https://my-domain.com/my-test?tenant=a&region=eu";

        assertTrue(adapter.setWebhook(url));

        assertEquals(Map.of("url", url), parameters());
    }

    private Map<String, String> parameters() {
        assertEquals(1, rawQueries.size());
        Map<String, String> params = new LinkedHashMap<>();
        for (String pair : rawQueries.get(0).split("&")) {
            String[] kv = pair.split("=", 2);
            params.put(URLDecoder.decode(kv[0], StandardCharsets.UTF_8), URLDecoder.decode(kv[1], StandardCharsets.UTF_8));
        }
        return params;
    }
}
