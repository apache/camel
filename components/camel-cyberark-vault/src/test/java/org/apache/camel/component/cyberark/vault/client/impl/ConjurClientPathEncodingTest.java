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
package org.apache.camel.component.cyberark.vault.client.impl;

import java.io.IOException;
import java.io.OutputStream;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;

import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import org.apache.camel.component.cyberark.vault.client.ConjurClient;
import org.apache.camel.component.cyberark.vault.client.ConjurClientFactory;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

/**
 * The secret ID and the login are each sent as one path segment: a space is %20 (Conjur reads a + in the path as a
 * plain +), and a / or a + is encoded so the value stays one segment.
 */
class ConjurClientPathEncodingTest {

    private final List<String> rawPaths = new CopyOnWriteArrayList<>();

    private HttpServer server;
    private String url;

    @BeforeEach
    void startConjur() throws IOException {
        server = HttpServer.create(new InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0);
        server.createContext("/secrets/", exchange -> reply(exchange, 200, "secret-value"));
        server.createContext("/authn/", exchange -> reply(exchange, 200, "access-token"));
        server.start();
        url = "http://localhost:" + server.getAddress().getPort();
    }

    @AfterEach
    void stopConjur() {
        server.stop(0);
    }

    private void reply(HttpExchange exchange, int status, String text) throws IOException {
        rawPaths.add(exchange.getRequestMethod() + " " + exchange.getRequestURI().getRawPath());
        exchange.getRequestBody().readAllBytes();
        byte[] body = text.getBytes(StandardCharsets.UTF_8);
        exchange.sendResponseHeaders(status, body.length);
        try (OutputStream out = exchange.getResponseBody()) {
            out.write(body);
        }
    }

    @Test
    void retrieveSecretWithSpace() throws Exception {
        try (ConjurClient client = ConjurClientFactory.createWithToken(url, "myaccount", "my-token")) {
            assertEquals("secret-value", client.retrieveSecret("my secret"));
        }
        assertEquals(List.of("GET /secrets/myaccount/variable/my%20secret"), rawPaths);
    }

    @Test
    void retrieveSecretWithSlashAndPlus() throws Exception {
        try (ConjurClient client = ConjurClientFactory.createWithToken(url, "myaccount", "my-token")) {
            assertEquals("secret-value", client.retrieveSecret("db/a+b"));
        }
        assertEquals(List.of("GET /secrets/myaccount/variable/db%2Fa%2Bb"), rawPaths);
    }

    @Test
    void createSecretWithSpace() throws Exception {
        try (ConjurClient client = ConjurClientFactory.createWithToken(url, "myaccount", "my-token")) {
            client.createSecret("my secret", "value");
        }
        assertEquals(List.of("POST /secrets/myaccount/variable/my%20secret"), rawPaths);
    }

    @Test
    void loginWithSpace() throws Exception {
        try (ConjurClient client = ConjurClientFactory.createWithApiKey(url, "myaccount", "host/my app", "my-key")) {
            assertEquals("secret-value", client.retrieveSecret("db/password"));
        }
        assertEquals(List.of(
                "POST /authn/myaccount/host%2Fmy%20app/authenticate",
                "GET /secrets/myaccount/variable/db%2Fpassword"), rawPaths);
    }
}
