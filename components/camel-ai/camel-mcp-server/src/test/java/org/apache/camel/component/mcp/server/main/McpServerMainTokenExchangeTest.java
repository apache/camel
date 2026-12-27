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
package org.apache.camel.component.mcp.server.main;

import java.io.IOException;
import java.net.InetSocketAddress;
import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.text.ParseException;
import java.time.Duration;
import java.time.Instant;
import java.util.Date;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CopyOnWriteArrayList;

import com.nimbusds.jose.JWSAlgorithm;
import com.nimbusds.jose.JWSHeader;
import com.nimbusds.jose.crypto.RSASSASigner;
import com.nimbusds.jose.jwk.JWKSet;
import com.nimbusds.jose.jwk.RSAKey;
import com.nimbusds.jose.jwk.gen.RSAKeyGenerator;
import com.nimbusds.jwt.JWTClaimsSet;
import com.nimbusds.jwt.SignedJWT;
import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import io.modelcontextprotocol.client.McpClient;
import io.modelcontextprotocol.client.McpSyncClient;
import io.modelcontextprotocol.client.transport.HttpClientStreamableHttpTransport;
import io.modelcontextprotocol.spec.McpSchema;
import org.apache.camel.builder.RouteBuilder;
import org.apache.camel.main.Main;
import org.apache.camel.test.AvailablePortFinder;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * A tool route that calls an API on behalf of the user of the MCP client: camel-oauth validates the token of the user
 * and exchanges it (RFC 8693) for the {@code oauthProfile} of camel-http. The identity provider and the API are a local
 * HTTP server, so the whole path runs without a container.
 */
class McpServerMainTokenExchangeTest {

    private static final String ISSUER = "https://idp.example.com";

    private final List<Map<String, String>> tokenRequests = new CopyOnWriteArrayList<>();
    private final List<String> apiAuthorizations = new CopyOnWriteArrayList<>();
    private final List<String> apiCookies = new CopyOnWriteArrayList<>();
    private RSAKey rsaKey;
    private HttpServer server;
    private String serverUrl;
    private String jwksPath;
    private AvailablePortFinder.Port mcpPort;
    private Main main;

    @BeforeEach
    void startIdentityProviderAndApi() throws Exception {
        rsaKey = new RSAKeyGenerator(2048).keyID("token-exchange-key").generate();
        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        // a unique JWKS endpoint keeps the cached key of this test away from the other tests of the JVM
        jwksPath = "/jwks/" + UUID.randomUUID();
        server.createContext(jwksPath, exchange -> answer(exchange, new JWKSet(rsaKey.toPublicJWK()).toString()));
        server.createContext("/token", this::exchangeToken);
        server.createContext("/api", exchange -> {
            String authorization = exchange.getRequestHeaders().getFirst("Authorization");
            String cookie = exchange.getRequestHeaders().getFirst("Cookie");
            apiAuthorizations.add(authorization);
            apiCookies.add(cookie != null ? cookie : "none");
            exchange.getResponseHeaders().set("Set-Cookie", "SESSION=" + apiCookies.size() + "; Path=/");
            answer(exchange, "sessions for " + authorization);
        });
        server.start();
        serverUrl = "http://127.0.0.1:" + server.getAddress().getPort();
    }

    @AfterEach
    void stop() {
        if (main != null) {
            main.stop();
        }
        if (mcpPort != null) {
            mcpPort.release();
        }
        if (server != null) {
            server.stop(0);
        }
    }

    @Test
    void toolCallsTheApiOnBehalfOfEachUser() throws Exception {
        startMcpServer(true);
        String alice = createJwt("alice");
        String bob = createJwt("bob");

        McpSchema.CallToolResult aliceResult = callTool(alice);
        McpSchema.CallToolResult bobResult = callTool(bob);

        assertThat(aliceResult.isError()).isNotEqualTo(Boolean.TRUE);
        assertThat(aliceResult.content().toString()).contains("sessions for Bearer exchanged-for-alice");
        assertThat(bobResult.isError()).isNotEqualTo(Boolean.TRUE);
        assertThat(bobResult.content().toString()).contains("sessions for Bearer exchanged-for-bob");
        assertThat(tokenRequests).extracting(request -> request.get("subject_token")).containsExactly(alice, bob);
        assertThat(tokenRequests).allSatisfy(request -> assertThat(request)
                .containsEntry("grant_type", "urn:ietf:params:oauth:grant-type:token-exchange")
                .containsEntry("audience", "conference-api"));
        assertThat(apiAuthorizations).containsExactly("Bearer exchanged-for-alice", "Bearer exchanged-for-bob");
        assertThat(apiCookies).containsExactly("none", "none");
    }

    @Test
    void toolCallFailsWithoutTheRetainedToken() throws Exception {
        startMcpServer(false);

        McpSchema.CallToolResult result = callTool(createJwt("alice"));

        assertThat(result.isError()).isTrue();
        assertThat(tokenRequests).isEmpty();
        assertThat(apiAuthorizations).isEmpty();
    }

    private void startMcpServer(boolean retainToken) throws Exception {
        mcpPort = AvailablePortFinder.find();
        main = new Main();
        main.configure().addRoutesBuilder(new RouteBuilder() {
            @Override
            public void configure() {
                from("ai-tool:my_sessions?tags=token-exchange&description=The conference sessions of the user")
                        .removeHeaders("*")
                        .to(serverUrl + "/api?oauthProfile=on-behalf-of-user");
            }
        });
        main.addInitialProperty("camel.server.enabled", "true");
        main.addInitialProperty("camel.server.port", String.valueOf(mcpPort.getPort()));
        main.addInitialProperty("camel.server.mcp-enabled", "true");
        main.addInitialProperty("camel.server.mcp-tags", "token-exchange");
        main.addInitialProperty("camel.server.mcp-oauth-profile", "users");
        main.addInitialProperty("camel.server.mcp-resource-uri", "https://localhost:" + mcpPort.getPort() + "/mcp");
        main.addInitialProperty("camel.oauth.users.jwks-endpoint", serverUrl + jwksPath);
        main.addInitialProperty("camel.oauth.users.expected-issuer", ISSUER);
        main.addInitialProperty("camel.oauth.users.expected-audience", "mcp-server");
        main.addInitialProperty("camel.oauth.users.allow-insecure-http", "true");
        if (retainToken) {
            main.addInitialProperty("camel.oauth.users.retain-token", "true");
        }
        main.addInitialProperty("camel.oauth.on-behalf-of-user.grant-type", "token-exchange");
        main.addInitialProperty("camel.oauth.on-behalf-of-user.token-endpoint", serverUrl + "/token");
        main.addInitialProperty("camel.oauth.on-behalf-of-user.client-id", "mcp-server");
        main.addInitialProperty("camel.oauth.on-behalf-of-user.client-secret", "mcp-server-secret");
        main.addInitialProperty("camel.oauth.on-behalf-of-user.audience", "conference-api");
        main.addInitialProperty("camel.oauth.on-behalf-of-user.allow-insecure-http", "true");
        main.start();
    }

    private McpSchema.CallToolResult callTool(String token) {
        McpSyncClient client = McpClient.sync(
                HttpClientStreamableHttpTransport.builder("http://localhost:" + mcpPort.getPort())
                        .addHttpRequestCustomizer((builder, method, uri, body, context) -> builder
                                .header("Authorization", "Bearer " + token))
                        .build())
                .requestTimeout(Duration.ofSeconds(30))
                .initializationTimeout(Duration.ofSeconds(30))
                .build();
        try {
            client.initialize();
            return client.callTool(McpSchema.CallToolRequest.builder("my_sessions").arguments(Map.of()).build());
        } finally {
            client.closeGracefully();
        }
    }

    /**
     * Answers with a token named after the subject of the exchanged token.
     */
    private void exchangeToken(HttpExchange exchange) throws IOException {
        Map<String, String> form = new HashMap<>();
        String body = new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8);
        for (String pair : body.split("&")) {
            String[] parts = pair.split("=", 2);
            form.put(parts[0], URLDecoder.decode(parts[1], StandardCharsets.UTF_8));
        }
        tokenRequests.add(form);
        answer(exchange, "{\"access_token\":\"exchanged-for-" + subject(form.get("subject_token"))
                         + "\",\"token_type\":\"Bearer\",\"expires_in\":300}");
    }

    private static String subject(String jwt) throws IOException {
        try {
            return SignedJWT.parse(jwt).getJWTClaimsSet().getSubject();
        } catch (ParseException e) {
            throw new IOException(e);
        }
    }

    private static void answer(HttpExchange exchange, String body) throws IOException {
        byte[] content = body.getBytes(StandardCharsets.UTF_8);
        exchange.sendResponseHeaders(200, content.length);
        try (var outputStream = exchange.getResponseBody()) {
            outputStream.write(content);
        }
    }

    private String createJwt(String subject) throws Exception {
        JWTClaimsSet claims = new JWTClaimsSet.Builder()
                .subject(subject)
                .issuer(ISSUER)
                .audience("mcp-server")
                .issueTime(new Date())
                .expirationTime(Date.from(Instant.now().plusSeconds(300)))
                .build();
        SignedJWT jwt = new SignedJWT(new JWSHeader.Builder(JWSAlgorithm.RS256).keyID(rsaKey.getKeyID()).build(), claims);
        jwt.sign(new RSASSASigner(rsaKey));
        return jwt.serialize();
    }
}
