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
import java.util.Base64;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.TimeUnit;
import java.util.stream.Stream;

import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import org.apache.camel.CamelContext;
import org.apache.camel.Exchange;
import org.apache.camel.impl.DefaultCamelContext;
import org.apache.camel.spi.OAuthTokenValidationResult;
import org.apache.camel.support.DefaultExchange;
import org.apache.camel.support.OAuthHelper;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;

import static org.awaitility.Awaitility.await;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * The token exchange grant (RFC 8693) of camel-oauth client profiles, against a local token endpoint.
 */
class OAuthTokenExchangeTest {

    private static final String PROFILE = "on-behalf-of-user";
    private static final String ALICE_TOKEN = "alice-caller-token";
    private static final String BOB_TOKEN = "bob-caller-token";
    private static final String TOKEN_EXCHANGE_GRANT = "urn:ietf:params:oauth:grant-type:token-exchange";

    private final List<Map<String, String>> requests = new CopyOnWriteArrayList<>();
    private volatile String response = "{\"access_token\":\"exchanged-%d\",\"token_type\":\"Bearer\",\"expires_in\":300}";
    private volatile int responseCode = 200;
    private HttpServer server;
    private String endpoint;
    private CamelContext context;

    @BeforeEach
    void start() throws Exception {
        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        // a unique path keeps the static token cache of one test away from the others
        String path = "/token/" + UUID.randomUUID();
        server.createContext(path, this::handleTokenRequest);
        server.start();
        endpoint = "http://127.0.0.1:" + server.getAddress().getPort() + path;

        context = new DefaultCamelContext();
        profile(PROFILE, Map.of(
                "grant-type", "token-exchange",
                "audience", "conference-api"));
        context.start();
    }

    @AfterEach
    void stop() {
        if (context != null) {
            context.stop();
        }
        if (server != null) {
            server.stop(0);
        }
    }

    @Test
    void requestExchangesTheCallerTokenWithTheProfileParameters() throws Exception {
        profile("all-parameters", Map.of(
                "grant-type", "token-exchange",
                "audience", "conference-api",
                "resource", "https://api.example.com/sessions",
                "scope", "sessions:read",
                "requested-token-type", "urn:ietf:params:oauth:token-type:jwt",
                "subject-token-type", "urn:ietf:params:oauth:token-type:jwt"));

        assertEquals("exchanged-1", OAuthHelper.resolveOAuthToken(callerExchange(ALICE_TOKEN), "all-parameters"));

        assertEquals(1, requests.size());
        Map<String, String> request = requests.get(0);
        assertEquals(TOKEN_EXCHANGE_GRANT, request.get("grant_type"));
        assertEquals(ALICE_TOKEN, request.get("subject_token"));
        assertEquals("urn:ietf:params:oauth:token-type:jwt", request.get("subject_token_type"));
        assertEquals("conference-api", request.get("audience"));
        assertEquals("https://api.example.com/sessions", request.get("resource"));
        assertEquals("sessions:read", request.get("scope"));
        assertEquals("urn:ietf:params:oauth:token-type:jwt", request.get("requested_token_type"));
        assertEquals("mcp-server:mcp-server-secret", request.get("client"));
    }

    @Test
    void requestOmitsTheParametersTheProfileDoesNotSet() throws Exception {
        OAuthHelper.resolveOAuthToken(callerExchange(ALICE_TOKEN), PROFILE);

        Map<String, String> request = requests.get(0);
        assertEquals("urn:ietf:params:oauth:token-type:access_token", request.get("subject_token_type"));
        assertEquals("conference-api", request.get("audience"));
        assertFalse(request.containsKey("resource"));
        assertFalse(request.containsKey("scope"));
        assertFalse(request.containsKey("requested_token_type"));
    }

    @Test
    void eachCallerGetsTheTokenExchangedForItsOwnToken() throws Exception {
        assertEquals("exchanged-1", OAuthHelper.resolveOAuthToken(callerExchange(ALICE_TOKEN), PROFILE));
        assertEquals("exchanged-2", OAuthHelper.resolveOAuthToken(callerExchange(BOB_TOKEN), PROFILE));
        assertEquals("exchanged-1", OAuthHelper.resolveOAuthToken(callerExchange(ALICE_TOKEN), PROFILE));
        assertEquals("exchanged-2", OAuthHelper.resolveOAuthToken(callerExchange(BOB_TOKEN), PROFILE));

        assertTokenExchanges(2);
        assertEquals(ALICE_TOKEN, requests.get(0).get("subject_token"));
        assertEquals(BOB_TOKEN, requests.get(1).get("subject_token"));
    }

    @ParameterizedTest
    @MethodSource("profileChanges")
    void profilesThatRequestDifferentTokensDoNotShareThem(String property, String value) throws Exception {
        Map<String, String> other = new HashMap<>(Map.of("grant-type", "token-exchange", "audience", "conference-api"));
        other.put(property, "token-endpoint".equals(property) ? endpoint + value : value);
        profile("other", other);

        assertEquals("exchanged-1", OAuthHelper.resolveOAuthToken(callerExchange(ALICE_TOKEN), PROFILE));
        assertEquals("exchanged-2", OAuthHelper.resolveOAuthToken(callerExchange(ALICE_TOKEN), "other"));
        assertEquals("exchanged-1", OAuthHelper.resolveOAuthToken(callerExchange(ALICE_TOKEN), PROFILE));
        assertTokenExchanges(2);
    }

    static Stream<Arguments> profileChanges() {
        return Stream.of(
                Arguments.of("audience", "billing-api"),
                Arguments.of("resource", "https://api.example.com/billing"),
                Arguments.of("scope", "sessions:write"),
                Arguments.of("requested-token-type", "urn:ietf:params:oauth:token-type:id_token"),
                Arguments.of("subject-token-type", "urn:ietf:params:oauth:token-type:jwt"),
                Arguments.of("client-id", "other-client"),
                Arguments.of("client-secret", "other-secret"),
                Arguments.of("token-endpoint", "/other"));
    }

    @Test
    void tokenCloseToItsExpiryIsExchangedAgain() throws Exception {
        // expires within the default expiration margin of 5 seconds
        response = "{\"access_token\":\"exchanged-%d\",\"expires_in\":5}";

        assertEquals("exchanged-1", OAuthHelper.resolveOAuthToken(callerExchange(ALICE_TOKEN), PROFILE));
        assertEquals("exchanged-2", OAuthHelper.resolveOAuthToken(callerExchange(ALICE_TOKEN), PROFILE));
        assertTokenExchanges(2);
    }

    @Test
    void expiredTokenIsExchangedAgain() throws Exception {
        profile("short-lived", Map.of("grant-type", "token-exchange", "cached-tokens-expiration-margin-seconds", "0"));
        response = "{\"access_token\":\"exchanged-%d\",\"expires_in\":1}";

        assertEquals("exchanged-1", OAuthHelper.resolveOAuthToken(callerExchange(ALICE_TOKEN), "short-lived"));

        await().atMost(10, TimeUnit.SECONDS).until(
                () -> !"exchanged-1".equals(OAuthHelper.resolveOAuthToken(callerExchange(ALICE_TOKEN), "short-lived")));
        assertTokenExchanges(requests.size());
    }

    @Test
    void tokenWithoutExpiryIsNotCached() throws Exception {
        response = "{\"access_token\":\"exchanged-%d\"}";

        assertEquals("exchanged-1", OAuthHelper.resolveOAuthToken(callerExchange(ALICE_TOKEN), PROFILE));
        assertEquals("exchanged-2", OAuthHelper.resolveOAuthToken(callerExchange(ALICE_TOKEN), PROFILE));
        assertTokenExchanges(2);
    }

    @Test
    void disabledCacheExchangesTheTokenForEachRequest() throws Exception {
        profile("uncached", Map.of("grant-type", "token-exchange", "cache-tokens", "false"));

        assertEquals("exchanged-1", OAuthHelper.resolveOAuthToken(callerExchange(ALICE_TOKEN), "uncached"));
        assertEquals("exchanged-2", OAuthHelper.resolveOAuthToken(callerExchange(ALICE_TOKEN), "uncached"));
        assertTokenExchanges(2);
    }

    @Test
    void nonObjectResponseIsNotRepeatedInTheError() {
        response = "\"issued-token-%d\"";

        Exception e = assertThrows(OAuthException.class,
                () -> OAuthHelper.resolveOAuthToken(callerExchange(ALICE_TOKEN), PROFILE));

        assertTrue(e.getMessage().contains("non-object JSON response"), e.getMessage());
        assertFalse(e.getMessage().contains("issued-token-1"));
    }

    @Test
    void exchangeWithoutValidatedCallerFailsWithoutTokenRequest() {
        Exchange exchange = new DefaultExchange(context);

        Exception e = assertThrows(OAuthException.class, () -> OAuthHelper.resolveOAuthToken(exchange, PROFILE));

        assertTrue(e.getMessage().contains("no validated caller"), e.getMessage());
        assertTrue(requests.isEmpty());
    }

    @Test
    void exchangeWithRejectedCallerFailsWithoutTokenRequest() {
        Exchange exchange = new DefaultExchange(context);
        exchange.setProperty("CamelOAuthTokenValidationResult", OAuthTokenValidationResult.invalid("expired"));

        Exception e = assertThrows(OAuthException.class, () -> OAuthHelper.resolveOAuthToken(exchange, PROFILE));

        assertTrue(e.getMessage().contains("no validated caller"), e.getMessage());
        assertTrue(requests.isEmpty());
    }

    @Test
    void exchangeWithCallerTokenNotRetainedFailsWithoutTokenRequest() {
        Exchange exchange = new DefaultExchange(context);
        exchange.setProperty("CamelOAuthTokenValidationResult", validatedCaller());

        Exception e = assertThrows(OAuthException.class, () -> OAuthHelper.resolveOAuthToken(exchange, PROFILE));

        assertTrue(e.getMessage().contains("retain-token=true"), e.getMessage());
        assertTrue(requests.isEmpty());
    }

    @Test
    void tokenExchangeProfileCannotBeResolvedWithoutAnExchange() {
        Exception e = assertThrows(IllegalArgumentException.class, () -> OAuthHelper.resolveOAuthToken(context, PROFILE));

        assertTrue(e.getMessage().contains("cannot be resolved without the exchange"), e.getMessage());
        assertTrue(requests.isEmpty());
    }

    @Test
    void defaultTokenExchangeProfileCannotBeResolvedWithoutAnExchange() {
        context.getPropertiesComponent().addInitialProperty("camel.oauth.grant-type", "token-exchange");
        context.getPropertiesComponent().addInitialProperty("camel.oauth.client-id", "mcp-server");
        context.getPropertiesComponent().addInitialProperty("camel.oauth.client-secret", "mcp-server-secret");
        context.getPropertiesComponent().addInitialProperty("camel.oauth.token-endpoint", endpoint);

        Exception e = assertThrows(IllegalArgumentException.class,
                () -> new DefaultOAuthClientAuthenticationFactory().resolveToken(context));

        assertTrue(e.getMessage().contains("cannot be resolved without the exchange"), e.getMessage());
        assertTrue(requests.isEmpty());
    }

    @Test
    void unsupportedOrBlankGrantTypeIsRefused() {
        profile("typo", Map.of("grant-type", "token_exchange"));
        profile("blank", Map.of("grant-type", " "));

        Exception typo = assertThrows(IllegalArgumentException.class,
                () -> OAuthHelper.resolveOAuthToken(callerExchange(ALICE_TOKEN), "typo"));
        assertThrows(IllegalArgumentException.class,
                () -> OAuthHelper.resolveOAuthToken(callerExchange(ALICE_TOKEN), "blank"));
        assertThrows(IllegalArgumentException.class, () -> OAuthHelper.resolveOAuthToken(context, "typo"));

        assertTrue(typo.getMessage().contains("grant-type=token_exchange"), typo.getMessage());
        assertTrue(requests.isEmpty());
    }

    @Test
    void clientCredentialsProfileIsResolvedForAnExchange() throws Exception {
        profile("service", Map.of());

        assertEquals("exchanged-1", OAuthHelper.resolveOAuthToken(callerExchange(ALICE_TOKEN), "service"));

        assertEquals("client_credentials", requests.get(0).get("grant_type"));
        assertNull(requests.get(0).get("subject_token"));
    }

    @Test
    void errorResponseNamesTheOAuthErrorButNotTheCallerToken() throws Exception {
        responseCode = 400;
        response = "{\"error\":\"invalid_request\","
                   + "\"error_description\":\"Standard token exchange is not enabled for the requested client\"}";

        Exception e = assertThrows(OAuthException.class,
                () -> OAuthHelper.resolveOAuthToken(callerExchange(ALICE_TOKEN), PROFILE));

        assertTrue(e.getMessage().contains("HTTP 400: invalid_request (Standard token exchange is not enabled"),
                e.getMessage());
        assertFalse(e.getMessage().contains(ALICE_TOKEN));

        // a refused exchange is not cached
        responseCode = 200;
        response = "{\"access_token\":\"exchanged-%d\",\"expires_in\":300}";
        assertEquals("exchanged-2", OAuthHelper.resolveOAuthToken(callerExchange(ALICE_TOKEN), PROFILE));
    }

    @Test
    void plainHttpTokenEndpointNeedsAnOptIn() {
        Map.of("grant-type", "token-exchange",
                "client-id", "mcp-server",
                "client-secret", "mcp-server-secret",
                "token-endpoint", endpoint)
                .forEach((key, value) -> context.getPropertiesComponent()
                        .addInitialProperty("camel.oauth.plain-http." + key, value));

        Exception e = assertThrows(IllegalArgumentException.class,
                () -> OAuthHelper.resolveOAuthToken(callerExchange(ALICE_TOKEN), "plain-http"));

        assertTrue(e.getMessage().contains("must use HTTPS"), e.getMessage());
        assertTrue(requests.isEmpty());
    }

    private void assertTokenExchanges(int count) {
        assertEquals(count, requests.size());
        for (Map<String, String> request : requests) {
            assertEquals(TOKEN_EXCHANGE_GRANT, request.get("grant_type"));
        }
    }

    private void profile(String name, Map<String, String> properties) {
        Map<String, String> all = new HashMap<>(
                Map.of(
                        "client-id", "mcp-server",
                        "client-secret", "mcp-server-secret",
                        "token-endpoint", endpoint,
                        // the local token endpoint of the test is plain HTTP
                        "allow-insecure-http", "true"));
        all.putAll(properties);
        all.forEach((key, value) -> context.getPropertiesComponent()
                .addInitialProperty("camel.oauth." + name + "." + key, value));
    }

    private Exchange callerExchange(String token) {
        Exchange exchange = new DefaultExchange(context);
        exchange.setProperty("CamelOAuthTokenValidationResult", validatedCaller().withBearerToken(token));
        return exchange;
    }

    private static OAuthTokenValidationResult validatedCaller() {
        return OAuthTokenValidationResult.valid("user", "https://idp.example.com", List.of("mcp-server"), List.of(),
                Map.of(), 0);
    }

    private void handleTokenRequest(HttpExchange exchange) throws IOException {
        Map<String, String> form = new HashMap<>();
        String body = new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8);
        for (String pair : body.split("&")) {
            String[] parts = pair.split("=", 2);
            form.put(URLDecoder.decode(parts[0], StandardCharsets.UTF_8),
                    parts.length == 2 ? URLDecoder.decode(parts[1], StandardCharsets.UTF_8) : "");
        }
        String authorization = exchange.getRequestHeaders().getFirst("Authorization");
        form.put("client", new String(
                Base64.getDecoder().decode(authorization.substring("Basic ".length())), StandardCharsets.UTF_8));
        requests.add(form);
        byte[] answer = response.formatted(requests.size()).getBytes(StandardCharsets.UTF_8);
        exchange.getResponseHeaders().set("Content-Type", "application/json");
        exchange.sendResponseHeaders(responseCode, answer.length);
        try (var outputStream = exchange.getResponseBody()) {
            outputStream.write(answer);
        }
    }
}
