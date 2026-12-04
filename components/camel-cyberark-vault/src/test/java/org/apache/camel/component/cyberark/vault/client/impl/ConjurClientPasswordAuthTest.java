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
import java.util.Base64;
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
 * Password authentication must use GET /authn/{account}/login with HTTP Basic auth (step 1) to obtain the user API key,
 * then POST /authn/{account}/{login}/authenticate with that API key (step 2) to obtain an access token. Sending the
 * password directly to the authenticate endpoint is wrong: that endpoint only accepts an API key.
 */
class ConjurClientPasswordAuthTest {

    private static final String ACCOUNT = "myaccount";
    private static final String USERNAME = "admin";
    private static final String PASSWORD = "my-p@ssw0rd";
    private static final String API_KEY_FROM_LOGIN = "api-key-from-login";
    private static final String ACCESS_TOKEN = "access-token";

    private final List<String> loginRequests = new CopyOnWriteArrayList<>();
    private final List<String> authenticateRequests = new CopyOnWriteArrayList<>();

    private HttpServer server;
    private String url;

    @BeforeEach
    void startConjur() throws IOException {
        server = HttpServer.create(new InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0);

        // Step 1: GET /authn/{account}/login — expects Basic auth, returns the API key
        server.createContext("/authn/" + ACCOUNT + "/login", exchange -> {
            loginRequests.add(exchange.getRequestMethod() + " " + exchange.getRequestHeaders().getFirst("Authorization"));
            exchange.getRequestBody().readAllBytes();
            respond(exchange, 200, API_KEY_FROM_LOGIN);
        });

        // Step 2: POST /authn/{account}/{login}/authenticate — expects API key in body, returns access token
        server.createContext("/authn/" + ACCOUNT + "/" + USERNAME + "/authenticate", exchange -> {
            String body = new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8);
            authenticateRequests.add(exchange.getRequestMethod() + " body=" + body);
            respond(exchange, 200, ACCESS_TOKEN);
        });

        // Secret endpoint: expects access token in Authorization header
        server.createContext("/secrets/", exchange -> {
            exchange.getRequestBody().readAllBytes();
            respond(exchange, 200, "secret-value");
        });

        server.start();
        url = "http://localhost:" + server.getAddress().getPort();
    }

    @AfterEach
    void stopConjur() {
        server.stop(0);
    }

    @Test
    void passwordAuthUsesLoginEndpointForStep1AndAuthenticateForStep2() throws Exception {
        try (ConjurClient client = ConjurClientFactory.createWithCredentials(url, ACCOUNT, USERNAME, PASSWORD)) {
            assertEquals("secret-value", client.retrieveSecret("db/password"));
        }

        // Step 1: must be a GET to /authn/{account}/login with Basic auth header (username:password)
        assertEquals(1, loginRequests.size(), "login endpoint must be called exactly once");
        String expectedBasic = "Basic "
                               + Base64.getEncoder()
                                       .encodeToString((USERNAME + ":" + PASSWORD).getBytes(StandardCharsets.UTF_8));
        assertEquals("GET " + expectedBasic, loginRequests.get(0));

        // Step 2: must be a POST to /authn/{account}/{login}/authenticate with the API key (not the password)
        assertEquals(1, authenticateRequests.size(), "authenticate endpoint must be called exactly once");
        assertEquals("POST body=" + API_KEY_FROM_LOGIN, authenticateRequests.get(0));
    }

    @Test
    void passwordAuthNeverSendsPasswordToAuthenticateEndpoint() throws Exception {
        try (ConjurClient client = ConjurClientFactory.createWithCredentials(url, ACCOUNT, USERNAME, PASSWORD)) {
            client.retrieveSecret("db/password");
        }

        // The password must never appear in the authenticate endpoint's request body
        for (String req : authenticateRequests) {
            assertEquals("POST body=" + API_KEY_FROM_LOGIN, req,
                    "authenticate endpoint must receive the API key, not the password");
        }
    }

    private static void respond(HttpExchange exchange, int status, String body) throws IOException {
        byte[] bytes = body.getBytes(StandardCharsets.UTF_8);
        exchange.sendResponseHeaders(status, bytes.length == 0 ? -1 : bytes.length);
        try (OutputStream out = exchange.getResponseBody()) {
            out.write(bytes);
        }
    }
}
