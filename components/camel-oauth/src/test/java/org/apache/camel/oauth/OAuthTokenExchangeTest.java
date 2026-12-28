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
import java.time.Duration;
import java.util.ArrayList;
import java.util.Base64;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.stream.Stream;

import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import org.apache.camel.CamelContext;
import org.apache.camel.Exchange;
import org.apache.camel.impl.DefaultCamelContext;
import org.apache.camel.spi.OAuthClientAuthenticationFactory;
import org.apache.camel.spi.OAuthClientConfig;
import org.apache.camel.spi.OAuthTokenValidationResult;
import org.apache.camel.support.DefaultExchange;
import org.apache.camel.support.OAuthHelper;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import org.junit.jupiter.params.provider.ValueSource;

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
    private static final String CAROL_TOKEN = "carol-caller-token";
    private static final String TOKEN_EXCHANGE_GRANT = "urn:ietf:params:oauth:grant-type:token-exchange";

    private final List<Map<String, String>> requests = new CopyOnWriteArrayList<>();
    private volatile String response = "{\"access_token\":\"exchanged-%d\",\"token_type\":\"Bearer\",\"expires_in\":300}";
    private volatile int responseCode = 200;
    // when set, the token endpoint answers only once it is released
    private volatile CountDownLatch release;
    private ExecutorService serverThreads;
    private HttpServer server;
    private String endpoint;
    private CamelContext context;

    @BeforeEach
    void start() throws Exception {
        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        // concurrent token requests are served concurrently, so that each of them is counted
        serverThreads = Executors.newCachedThreadPool();
        server.setExecutor(serverThreads);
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
        if (release != null) {
            release.countDown();
        }
        if (context != null) {
            context.stop();
        }
        if (server != null) {
            server.stop(0);
        }
        if (serverThreads != null) {
            serverThreads.shutdownNow();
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

    @Test
    void invalidatedTokenIsExchangedAgainForItsCallerOnly() throws Exception {
        assertEquals("exchanged-1", OAuthHelper.resolveOAuthToken(callerExchange(ALICE_TOKEN), PROFILE));
        assertEquals("exchanged-2", OAuthHelper.resolveOAuthToken(callerExchange(BOB_TOKEN), PROFILE));

        OAuthHelper.invalidateOAuthToken(context, "exchanged-1");

        assertEquals("exchanged-3", OAuthHelper.resolveOAuthToken(callerExchange(ALICE_TOKEN), PROFILE));
        assertEquals("exchanged-2", OAuthHelper.resolveOAuthToken(callerExchange(BOB_TOKEN), PROFILE));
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
    void callersWithTheSameTokenWaitForOneTokenRequest() throws Exception {
        int callers = 8;
        release = new CountDownLatch(1);
        CountDownLatch go = new CountDownLatch(1);
        ExecutorService executor = Executors.newFixedThreadPool(callers);
        try {
            List<Future<String>> tokens = new ArrayList<>();
            for (int i = 0; i < callers; i++) {
                tokens.add(executor.submit(() -> {
                    go.await(30, TimeUnit.SECONDS);
                    return OAuthHelper.resolveOAuthToken(callerExchange(ALICE_TOKEN), PROFILE);
                }));
            }

            go.countDown();
            await().atMost(Duration.ofSeconds(10)).untilAsserted(() -> assertEquals(1, requests.size()));
            await().during(Duration.ofMillis(250)).atMost(Duration.ofSeconds(5))
                    .untilAsserted(() -> assertEquals(1, requests.size()));
            release.countDown();

            for (Future<String> token : tokens) {
                assertEquals("exchanged-1", token.get(10, TimeUnit.SECONDS));
            }
            assertTokenExchanges(1);
        } finally {
            executor.shutdownNow();
        }
    }

    @Test
    void cacheKeepsAtMostItsMaximumOfTokens() {
        IssuedTokenCache<OAuthTokenExchangeResolver.TokenCacheKey> cache = new IssuedTokenCache<>(2);
        OAuthTokenExchangeResolver resolver = new OAuthTokenExchangeResolver(cache);
        OAuthClientConfig config = new OAuthClientConfig()
                .setTokenEndpoint(endpoint).setClientId("mcp-server").setClientSecret("mcp-server-secret");
        OAuthTokenExchangeResolver.Parameters parameters = new OAuthTokenExchangeResolver.Parameters(
                OAuthTokenExchangeResolver.ACCESS_TOKEN_TYPE, "conference-api", null, null);

        assertEquals("exchanged-1", resolver.resolveToken(config, parameters, ALICE_TOKEN, 0));
        assertEquals("exchanged-2", resolver.resolveToken(config, parameters, BOB_TOKEN, 0));
        assertEquals("exchanged-3", resolver.resolveToken(config, parameters, CAROL_TOKEN, 0));
        assertEquals(2, cache.size());

        // the earliest cached token was dropped, the latest is still served
        assertEquals("exchanged-4", resolver.resolveToken(config, parameters, ALICE_TOKEN, 0));
        assertEquals("exchanged-3", resolver.resolveToken(config, parameters, CAROL_TOKEN, 0));
        assertEquals(2, cache.size());
        assertTokenExchanges(4);
    }

    @Test
    void tokenCloseToItsExpiryIsExchangedAgain() throws Exception {
        // expires within the default expiration margin of 5 seconds
        response = "{\"access_token\":\"exchanged-%d\",\"token_type\":\"Bearer\",\"expires_in\":5}";

        assertEquals("exchanged-1", OAuthHelper.resolveOAuthToken(callerExchange(ALICE_TOKEN), PROFILE));
        assertEquals("exchanged-2", OAuthHelper.resolveOAuthToken(callerExchange(ALICE_TOKEN), PROFILE));
        assertTokenExchanges(2);
    }

    @Test
    void expiredTokenIsExchangedAgain() throws Exception {
        profile("short-lived", Map.of("grant-type", "token-exchange", "cached-tokens-expiration-margin-seconds", "0"));
        response = "{\"access_token\":\"exchanged-%d\",\"token_type\":\"Bearer\",\"expires_in\":1}";

        assertEquals("exchanged-1", OAuthHelper.resolveOAuthToken(callerExchange(ALICE_TOKEN), "short-lived"));

        await().atMost(10, TimeUnit.SECONDS).until(
                () -> !"exchanged-1".equals(OAuthHelper.resolveOAuthToken(callerExchange(ALICE_TOKEN), "short-lived")));
        assertTrue(requests.size() >= 2, "token requests: " + requests.size());
        assertOnlyTokenExchanges();
    }

    @Test
    void expiredCallerTokenIsNotServedFromTheCache() throws Exception {
        long expiredSecondsAgo = System.currentTimeMillis() / 1000L - 60;

        assertEquals("exchanged-1", OAuthHelper.resolveOAuthToken(callerExchange(ALICE_TOKEN), PROFILE));
        // the same caller token on an exchange that outlived it: the identity provider decides
        assertEquals("exchanged-2",
                OAuthHelper.resolveOAuthToken(callerExchange(ALICE_TOKEN, expiredSecondsAgo), PROFILE));
        // and what it issued then is not cached
        assertEquals("exchanged-1", OAuthHelper.resolveOAuthToken(callerExchange(ALICE_TOKEN), PROFILE));
        assertTokenExchanges(2);
    }

    @Test
    void tokenWithoutExpiryIsNotCached() throws Exception {
        response = "{\"access_token\":\"exchanged-%d\",\"token_type\":\"Bearer\"}";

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
    void bearerTokenTypeIsCaseInsensitive() throws Exception {
        response = "{\"access_token\":\"exchanged-%d\",\"token_type\":\"bearer\",\"expires_in\":300}";

        assertEquals("exchanged-1", OAuthHelper.resolveOAuthToken(callerExchange(ALICE_TOKEN), PROFILE));
    }

    @ParameterizedTest
    @ValueSource(strings = { "DPoP", "mac" })
    void tokenThatIsNotABearerTokenIsRefused(String tokenType) {
        response = "{\"access_token\":\"issued-%d\",\"token_type\":\"" + tokenType + "\",\"expires_in\":300}";

        Exception e = assertThrows(OAuthException.class,
                () -> OAuthHelper.resolveOAuthToken(callerExchange(ALICE_TOKEN), PROFILE));

        assertTrue(e.getMessage().contains("token_type " + tokenType + ", which cannot be sent as a bearer token"),
                e.getMessage());
        assertFalse(e.getMessage().contains("issued-1"));
    }

    @ParameterizedTest
    @ValueSource(strings = { "N_A", "n_a" })
    void tokenThatIsNotAnAccessTokenIsRefused(String tokenType) {
        response = "{\"access_token\":\"issued-%d\",\"token_type\":\"" + tokenType + "\","
                   + "\"issued_token_type\":\"urn:ietf:params:oauth:token-type:id_token\",\"expires_in\":300}";

        Exception e = assertThrows(OAuthException.class,
                () -> OAuthHelper.resolveOAuthToken(callerExchange(ALICE_TOKEN), PROFILE));

        assertTrue(e.getMessage().contains("token_type " + tokenType
                                           + " (issued_token_type urn:ietf:params:oauth:token-type:id_token): the issued token is not usable as an access token"),
                e.getMessage());
        assertFalse(e.getMessage().contains("issued-1"));
    }

    @Test
    void responseWithoutTokenTypeIsRefused() {
        response = "{\"access_token\":\"issued-%d\",\"expires_in\":300}";

        Exception e = assertThrows(OAuthException.class,
                () -> OAuthHelper.resolveOAuthToken(callerExchange(ALICE_TOKEN), PROFILE));

        assertTrue(e.getMessage().contains("has no token_type"), e.getMessage());
    }

    @Test
    void malformedResponseNamesTheEndpointButNotTheValue() {
        response = "{\"access_token\":null,\"token_type\":\"Bearer\",\"expires_in\":300}";
        Exception noToken = assertThrows(OAuthException.class,
                () -> OAuthHelper.resolveOAuthToken(callerExchange(ALICE_TOKEN), PROFILE));

        response = "{\"access_token\":\"exchanged-%d\",\"token_type\":\"Bearer\",\"expires_in\":\"soon\"}";
        Exception badExpiry = assertThrows(OAuthException.class,
                () -> OAuthHelper.resolveOAuthToken(callerExchange(ALICE_TOKEN), PROFILE));

        assertTrue(noToken.getMessage().contains(endpoint + " has an invalid access_token"), noToken.getMessage());
        assertTrue(badExpiry.getMessage().contains(endpoint + " has an invalid expires_in"), badExpiry.getMessage());
        assertFalse(badExpiry.getMessage().contains("soon"));
    }

    @Test
    void oversizedResponseIsRefused() {
        response = "{\"access_token\":\"" + "x".repeat(70_000) + "\",\"token_type\":\"Bearer\"}";

        Exception e = assertThrows(OAuthException.class,
                () -> OAuthHelper.resolveOAuthToken(callerExchange(ALICE_TOKEN), PROFILE));

        assertTrue(e.getMessage().contains("exceeds 65536 bytes"), e.getMessage());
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
        exchange.setProperty(OAuthTokenValidationResult.EXCHANGE_PROPERTY, OAuthTokenValidationResult.invalid("expired"));

        Exception e = assertThrows(OAuthException.class, () -> OAuthHelper.resolveOAuthToken(exchange, PROFILE));

        assertTrue(e.getMessage().contains("no validated caller"), e.getMessage());
        assertTrue(requests.isEmpty());
    }

    @Test
    void exchangeWithCallerTokenNotRetainedFailsWithoutTokenRequest() {
        Exchange exchange = new DefaultExchange(context);
        exchange.setProperty(OAuthTokenValidationResult.EXCHANGE_PROPERTY, validatedCaller(0));

        Exception e = assertThrows(OAuthException.class, () -> OAuthHelper.resolveOAuthToken(exchange, PROFILE));

        assertTrue(e.getMessage().contains("retain-token=true"), e.getMessage());
        assertTrue(requests.isEmpty());
    }

    @Test
    void exchangeWithBlankCallerTokenFailsWithoutTokenRequest() {
        Exception e = assertThrows(OAuthException.class,
                () -> OAuthHelper.resolveOAuthToken(callerExchange(" "), PROFILE));

        assertTrue(e.getMessage().contains("empty token"), e.getMessage());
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
        assertTrue(typo.getMessage().contains(TOKEN_EXCHANGE_GRANT), typo.getMessage());
        assertTrue(requests.isEmpty());
    }

    @Test
    void unresolvedGrantTypeIsRefusedWithoutTokenRequest() {
        profile("typo", Map.of("grant-type", "{{deployment.grant-type}}", "audience", "conference-api"));

        Exception withExchange = assertThrows(IllegalArgumentException.class,
                () -> OAuthHelper.resolveOAuthToken(callerExchange(ALICE_TOKEN), "typo"));
        Exception withContext = assertThrows(IllegalArgumentException.class,
                () -> OAuthHelper.resolveOAuthToken(context, "typo"));

        assertTrue(withExchange.getMessage().contains("camel.oauth.typo.grant-type"), withExchange.getMessage());
        assertTrue(withContext.getMessage().contains("camel.oauth.typo.grant-type"), withContext.getMessage());
        assertTrue(requests.isEmpty());
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "client-secret", "scope", "audience", "resource", "subject-token-type", "requested-token-type",
            "allow-insecure-http", "cache-tokens", "cached-tokens-expiration-margin-seconds" })
    void unresolvedPropertyIsRefusedWithoutTokenRequest(String property) {
        profile("unresolved", Map.of("grant-type", "token-exchange", property, "literal-part-{{not.set}}"));

        assertUnresolved("unresolved", property);
    }

    @Test
    void unresolvedScopeOfAClientCredentialsProfileIsRefusedWithoutTokenRequest() {
        profile("service", Map.of("scope", "{{not.set}}"));

        assertUnresolved("service", "scope");
    }

    @Test
    void optionalAndDefaultPlaceholdersAreResolved() throws Exception {
        profile("placeholders", Map.of("grant-type", "{{not.set:token-exchange}}", "audience", "{{?not.set}}"));

        assertEquals("exchanged-1", OAuthHelper.resolveOAuthToken(callerExchange(ALICE_TOKEN), "placeholders"));

        assertTokenExchanges(1);
        assertFalse(requests.get(0).containsKey("audience"));
    }

    @Test
    void escapedBracesInASecretAreText() throws Exception {
        profile("open", Map.of("grant-type", "token-exchange", "client-secret", "a\\{{b"));
        profile("closed", Map.of("grant-type", "token-exchange", "client-secret", "a\\{{b\\}}c"));

        assertEquals("exchanged-1", OAuthHelper.resolveOAuthToken(callerExchange(ALICE_TOKEN), "open"));
        assertEquals("exchanged-2", OAuthHelper.resolveOAuthToken(callerExchange(ALICE_TOKEN), "closed"));

        assertEquals("mcp-server:a{{b", URLDecoder.decode(requests.get(0).get("client"), StandardCharsets.UTF_8));
        assertEquals("mcp-server:a{{b}}c", URLDecoder.decode(requests.get(1).get("client"), StandardCharsets.UTF_8));
    }

    @ParameterizedTest
    @ValueSource(strings = { "client_credentials", TOKEN_EXCHANGE_GRANT })
    void grantTypeAcceptsTheRfcName(String grantType) throws Exception {
        profile("rfc-name", Map.of("grant-type", grantType));

        assertEquals("exchanged-1", OAuthHelper.resolveOAuthToken(callerExchange(ALICE_TOKEN), "rfc-name"));

        assertEquals(1, requests.size());
        assertEquals(grantType, requests.get(0).get("grant_type"));
    }

    @Test
    void onlyATokenExchangeProfileActsOnBehalfOfTheCaller() throws Exception {
        profile("service", Map.of());
        profile("typo", Map.of("grant-type", "token_exchange"));

        assertTrue(OAuthHelper.isOnBehalfOfCaller(context, PROFILE));
        assertFalse(OAuthHelper.isOnBehalfOfCaller(context, "service"));
        assertThrows(IllegalArgumentException.class, () -> OAuthHelper.isOnBehalfOfCaller(context, "typo"));
    }

    @Test
    void clientCredentialsProfileIsResolvedForAnExchange() throws Exception {
        profile("service", Map.of());

        assertEquals("exchanged-1", OAuthHelper.resolveOAuthToken(callerExchange(ALICE_TOKEN), "service"));

        assertEquals("client_credentials", requests.get(0).get("grant_type"));
        assertNull(requests.get(0).get("subject_token"));
    }

    @Test
    void factoryWithoutTheExchangeMethodsResolvesTheProfileWithoutTheExchange() throws Exception {
        OAuthClientAuthenticationFactory factory = new OAuthClientAuthenticationFactory() {
            @Override
            public String resolveToken(OAuthClientConfig config) {
                throw new UnsupportedOperationException();
            }

            @Override
            public String resolveToken(CamelContext camelContext, String profileName) {
                return "token-of-" + profileName + "-in-" + camelContext.getName();
            }

            @Override
            public String resolveToken(CamelContext camelContext) {
                throw new UnsupportedOperationException();
            }
        };

        assertEquals("token-of-service-in-" + context.getName(),
                factory.resolveToken(callerExchange(ALICE_TOKEN), "service"));
        assertFalse(factory.isOnBehalfOfCaller(context, "service"));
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
        response = "{\"access_token\":\"exchanged-%d\",\"token_type\":\"Bearer\",\"expires_in\":300}";
        assertEquals("exchanged-2", OAuthHelper.resolveOAuthToken(callerExchange(ALICE_TOKEN), PROFILE));
    }

    @Test
    void callerTokenRepeatedInTheErrorResponseIsMasked() {
        responseCode = 400;
        response = "{\"error\":\"invalid_grant\","
                   + "\"error_description\":\"subject_token " + ALICE_TOKEN + " is not active\"}";

        Exception e = assertThrows(OAuthException.class,
                () -> OAuthHelper.resolveOAuthToken(callerExchange(ALICE_TOKEN), PROFILE));

        assertTrue(e.getMessage().contains("HTTP 400: invalid_grant (subject_token xxxxxx is not active)"), e.getMessage());
        assertFalse(e.getMessage().contains(ALICE_TOKEN));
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
        assertOnlyTokenExchanges();
    }

    private void assertOnlyTokenExchanges() {
        for (Map<String, String> request : requests) {
            assertEquals(TOKEN_EXCHANGE_GRANT, request.get("grant_type"));
        }
    }

    private void assertUnresolved(String profile, String property) {
        Exception e = assertThrows(IllegalArgumentException.class,
                () -> OAuthHelper.resolveOAuthToken(callerExchange(ALICE_TOKEN), profile));

        assertTrue(e.getMessage().contains("camel.oauth." + profile + "." + property + " has a property placeholder"),
                e.getMessage());
        // the parser message that quotes the value is not attached
        assertNull(e.getCause());
        assertTrue(requests.isEmpty());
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
        return callerExchange(token, 0);
    }

    private Exchange callerExchange(String token, long expiresAt) {
        Exchange exchange = new DefaultExchange(context);
        exchange.setProperty(OAuthTokenValidationResult.EXCHANGE_PROPERTY, validatedCaller(expiresAt).withBearerToken(token));
        return exchange;
    }

    private static OAuthTokenValidationResult validatedCaller(long expiresAt) {
        return OAuthTokenValidationResult.valid("user", "https://idp.example.com", List.of("mcp-server"), List.of(),
                Map.of(), expiresAt);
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
        int number = requests.size();
        CountDownLatch answerWhenReleased = release;
        if (answerWhenReleased != null) {
            try {
                answerWhenReleased.await(30, TimeUnit.SECONDS);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
        }
        byte[] answer = response.formatted(number).getBytes(StandardCharsets.UTF_8);
        exchange.getResponseHeaders().set("Content-Type", "application/json");
        exchange.sendResponseHeaders(responseCode, answer.length);
        try (var outputStream = exchange.getResponseBody()) {
            outputStream.write(answer);
        }
    }
}
