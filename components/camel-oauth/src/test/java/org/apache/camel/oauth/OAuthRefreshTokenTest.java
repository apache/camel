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
package org.apache.camel.oauth;

import java.io.IOException;
import java.net.InetSocketAddress;
import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Base64;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import org.apache.camel.CamelContext;
import org.apache.camel.impl.DefaultCamelContext;
import org.apache.camel.spi.OAuthClientConfig;
import org.apache.camel.support.DefaultExchange;
import org.apache.camel.support.OAuthHelper;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * The refresh token grant of camel-oauth client profiles, against a local token endpoint.
 */
class OAuthRefreshTokenTest {

    private static final String ISSUED_TOKEN = "issued-refresh-token";

    private final List<Map<String, String>> requests = new CopyOnWriteArrayList<>();
    // when set, a refresh token can be used only once, and each response has the next one
    private volatile boolean rotate;
    private volatile String currentToken = ISSUED_TOKEN;
    private volatile String response = "\"access_token\":\"access-%d\",\"token_type\":\"Bearer\",\"expires_in\":300";
    private ExecutorService threads;
    private HttpServer server;
    private String endpoint;
    private CamelContext context;

    @BeforeEach
    void start() throws Exception {
        threads = Executors.newCachedThreadPool();
        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.setExecutor(threads);
        // a unique path keeps the static state of one test away from the others
        String path = "/token/" + UUID.randomUUID();
        server.createContext(path, this::handleTokenRequest);
        server.start();
        endpoint = "http://127.0.0.1:" + server.getAddress().getPort() + path;
        context = new DefaultCamelContext();
        context.start();
    }

    @AfterEach
    void stop() {
        context.stop();
        server.stop(0);
        threads.shutdownNow();
    }

    @ParameterizedTest
    @ValueSource(strings = { "refresh-token", "refresh_token" })
    void profileRefreshesAndCachesTheToken(String grantType) throws Exception {
        profile("workday", Map.of("grant-type", grantType, "scope", "read"));

        assertEquals("access-1", OAuthHelper.resolveOAuthToken(context, "workday"));
        assertEquals("access-1", OAuthHelper.resolveOAuthToken(new DefaultExchange(context), "workday"));

        assertEquals(List.of(Map.of(
                "grant_type", "refresh_token",
                "refresh_token", ISSUED_TOKEN,
                "scope", "read",
                "client", "my-client:my-secret")), requests);
    }

    @Test
    void explicitConfigRefreshesTheToken() throws Exception {
        OAuthClientConfig config = new OAuthClientConfig()
                .setGrantType(OAuthClientConfig.GrantType.REFRESH_TOKEN)
                .setClientId("my-client").setClientSecret("my-secret").setTokenEndpoint(endpoint);
        DefaultOAuthClientAuthenticationFactory factory = new DefaultOAuthClientAuthenticationFactory();

        assertThrows(IllegalArgumentException.class, () -> factory.resolveToken(config));
        config.setRefreshToken(ISSUED_TOKEN);
        // the token endpoint of the test is plain HTTP
        Exception e = assertThrows(IllegalArgumentException.class, () -> factory.resolveToken(config));
        assertTrue(e.getMessage().contains("OAuth tokenEndpoint must use HTTPS"), e.getMessage());
        assertTrue(requests.isEmpty());
        assertEquals("access-1", factory.resolveToken(config.setAllowInsecureHttp(true)));

        assertNull(requests.get(0).get("scope"));
    }

    @Test
    void invalidatedTokenIsRequestedAgain() throws Exception {
        profile("workday", Map.of());
        assertEquals("access-1", OAuthHelper.resolveOAuthToken(context, "workday"));

        OAuthHelper.invalidateOAuthToken(context, "access-1");
        assertEquals("access-2", OAuthHelper.resolveOAuthToken(context, "workday"));

        // another caller that was refused the previous token does not drop the new one
        OAuthHelper.invalidateOAuthToken(context, "access-1");
        assertEquals("access-2", OAuthHelper.resolveOAuthToken(context, "workday"));
    }

    @Test
    void refreshTokenThatIsNotRotatedIsUsedAgain() throws Exception {
        profile("workday", Map.of("cache-tokens", "false"));

        assertEquals("access-1", OAuthHelper.resolveOAuthToken(context, "workday"));
        assertEquals("access-2", OAuthHelper.resolveOAuthToken(context, "workday"));

        assertEquals(List.of(ISSUED_TOKEN, ISSUED_TOKEN), usedRefreshTokens());
    }

    @Test
    void rotatedRefreshTokenIsSharedByTheScopesOfTheGrant() throws Exception {
        rotate = true;
        profile("reader", Map.of("scope", "read"));
        profile("writer", Map.of("scope", "write"));

        assertEquals("access-1", OAuthHelper.resolveOAuthToken(context, "reader"));
        assertEquals("access-2", OAuthHelper.resolveOAuthToken(context, "writer"));
        assertEquals("access-1", OAuthHelper.resolveOAuthToken(context, "reader"));

        assertEquals(List.of(ISSUED_TOKEN, "rotated-1"), usedRefreshTokens());
    }

    @Test
    void concurrentRequestsNeverUseARotatedRefreshTokenTwice() throws Exception {
        rotate = true;
        profile("workday", Map.of("cache-tokens", "false"));

        List<Future<String>> tokens = new ArrayList<>();
        for (int i = 0; i < 20; i++) {
            tokens.add(threads.submit(() -> OAuthHelper.resolveOAuthToken(context, "workday")));
        }
        for (Future<String> token : tokens) {
            // the token endpoint refuses a refresh token that was used before
            assertTrue(token.get(30, TimeUnit.SECONDS).startsWith("access-"));
        }

        assertEquals(20, usedRefreshTokens().stream().distinct().count());
    }

    @Test
    void rotatedRefreshTokenIsKeptWhenTheAccessTokenIsRefused() throws Exception {
        rotate = true;
        profile("workday", Map.of());
        String valid = response;
        response = "\"access_token\":\"access-%d\",\"token_type\":\"DPoP\"";

        OAuthException e = assertThrows(OAuthException.class, () -> OAuthHelper.resolveOAuthToken(context, "workday"));
        assertTrue(e.getMessage().contains("DPoP"), e.getMessage());

        response = valid;
        assertEquals("access-2", OAuthHelper.resolveOAuthToken(context, "workday"));
        assertEquals(List.of(ISSUED_TOKEN, "rotated-1"), usedRefreshTokens());
    }

    @Test
    void differentRefreshTokensDoNotShareAnAccessToken() throws Exception {
        profile("first", Map.of());
        profile("second", Map.of("refresh-token", "other-refresh-token"));

        assertEquals("access-1", OAuthHelper.resolveOAuthToken(context, "first"));
        assertEquals("access-2", OAuthHelper.resolveOAuthToken(context, "second"));
    }

    @Test
    void responseWithoutExpiryUsesTheDefaultExpiry() throws Exception {
        response = "\"access_token\":\"access-%d\",\"token_type\":\"Bearer\"";
        profile("cached", Map.of());
        profile("expired", Map.of("refresh-token", "other-refresh-token", "cached-tokens-default-expiry-seconds", "0"));

        assertEquals("access-1", OAuthHelper.resolveOAuthToken(context, "cached"));
        assertEquals("access-1", OAuthHelper.resolveOAuthToken(context, "cached"));
        assertEquals("access-2", OAuthHelper.resolveOAuthToken(context, "expired"));
        assertEquals("access-3", OAuthHelper.resolveOAuthToken(context, "expired"));
    }

    @Test
    void refusedRefreshTokenIsMaskedInTheError() {
        rotate = true;
        currentToken = "another-token";
        profile("workday", Map.of());

        OAuthException e = assertThrows(OAuthException.class, () -> OAuthHelper.resolveOAuthToken(context, "workday"));

        assertTrue(e.getMessage().contains("invalid_grant (unknown token xxxxxx)"), e.getMessage());
        assertFalse(e.getMessage().contains(ISSUED_TOKEN), e.getMessage());
    }

    @Test
    void invalidProfileIsRefusedWithoutTokenRequest() {
        profile("blank", Map.of("refresh-token", " "));
        profile("plain-http", Map.of("allow-insecure-http", "false"));
        // sets no refresh token
        context.getPropertiesComponent().addInitialProperty("camel.oauth.missing.grant-type", "refresh-token");
        context.getPropertiesComponent().addInitialProperty("camel.oauth.missing.client-id", "my-client");
        context.getPropertiesComponent().addInitialProperty("camel.oauth.missing.client-secret", "my-secret");
        context.getPropertiesComponent().addInitialProperty("camel.oauth.missing.token-endpoint", endpoint);

        assertRefused("blank", "refreshToken is required");
        assertRefused("missing", "camel.oauth.missing.refresh-token");
        assertRefused("plain-http", "OAuth tokenEndpoint must use HTTPS");
        assertTrue(requests.isEmpty());
    }

    private void assertRefused(String profile, String message) {
        Exception e = assertThrows(IllegalArgumentException.class, () -> OAuthHelper.resolveOAuthToken(context, profile));
        assertTrue(e.getMessage().contains(message), e.getMessage());
    }

    private List<String> usedRefreshTokens() {
        return requests.stream().map(request -> request.get("refresh_token")).toList();
    }

    private void profile(String name, Map<String, String> properties) {
        Map<String, String> all = new HashMap<>(
                Map.of(
                        "grant-type", "refresh-token",
                        "client-id", "my-client",
                        "client-secret", "my-secret",
                        "refresh-token", ISSUED_TOKEN,
                        "token-endpoint", endpoint,
                        // the local token endpoint of the test is plain HTTP
                        "allow-insecure-http", "true"));
        all.putAll(properties);
        all.forEach((key, value) -> context.getPropertiesComponent()
                .addInitialProperty("camel.oauth." + name + "." + key, value));
    }

    private void handleTokenRequest(HttpExchange exchange) throws IOException {
        Map<String, String> form = new HashMap<>();
        for (String pair : new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8).split("&")) {
            String[] parts = pair.split("=", 2);
            form.put(parts[0], URLDecoder.decode(parts[1], StandardCharsets.UTF_8));
        }
        String authorization = exchange.getRequestHeaders().getFirst("Authorization");
        form.put("client", new String(
                Base64.getDecoder().decode(authorization.substring("Basic ".length())), StandardCharsets.UTF_8));

        int status = 200;
        String answer;
        synchronized (requests) {
            requests.add(form);
            String token = form.get("refresh_token");
            if (!rotate) {
                answer = "{" + response.formatted(requests.size()) + "}";
            } else if (token.equals(currentToken)) {
                currentToken = "rotated-" + requests.size();
                answer = "{" + response.formatted(requests.size()) + ",\"refresh_token\":\"" + currentToken + "\"}";
            } else {
                status = 400;
                answer = "{\"error\":\"invalid_grant\",\"error_description\":\"unknown token " + token + "\"}";
            }
        }
        byte[] body = answer.getBytes(StandardCharsets.UTF_8);
        exchange.getResponseHeaders().set("Content-Type", "application/json");
        exchange.sendResponseHeaders(status, body.length);
        try (var outputStream = exchange.getResponseBody()) {
            outputStream.write(body);
        }
    }
}
