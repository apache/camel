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
import java.net.URI;
import java.net.URLDecoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.util.Date;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.atomic.AtomicReference;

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
import org.apache.camel.CamelContext;
import org.apache.camel.Exchange;
import org.apache.camel.builder.RouteBuilder;
import org.apache.camel.component.platform.http.vertx.VertxPlatformHttpServer;
import org.apache.camel.component.platform.http.vertx.VertxPlatformHttpServerConfiguration;
import org.apache.camel.impl.DefaultCamelContext;
import org.apache.camel.spi.OAuthTokenValidationResult;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * A platform-http consumer that validates the caller with an OAuth profile: with {@code retain-token=true} the route
 * reads the token of the caller from the validation result, and from no message header; with a token exchange profile
 * on the {@code oauthProfile} option of camel-http, the API it calls receives a token exchanged for that caller. The
 * identity provider is a local token endpoint, so the whole path runs without a container.
 */
class OAuthRetainTokenPlatformHttpTest {

    private static final String ISSUER = "https://idp.example.com";
    private static final String AUDIENCE = "mcp-server";

    private final HttpClient client = HttpClient.newHttpClient();
    private final AtomicReference<OAuthTokenValidationResult> validation = new AtomicReference<>();
    private final AtomicReference<Map<String, Object>> headers = new AtomicReference<>();
    private final List<String> subjectTokens = new CopyOnWriteArrayList<>();
    private final List<String> apiAuthorizations = new CopyOnWriteArrayList<>();
    private final List<String> apiCookies = new CopyOnWriteArrayList<>();
    private HttpServer tokenEndpoint;
    private VertxPlatformHttpServer server;
    private RSAKey rsaKey;
    private CamelContext context;

    @BeforeEach
    void start() throws Exception {
        rsaKey = new RSAKeyGenerator(2048).keyID("retain-token-key").generate();
        // a unique JWKS endpoint keeps the key of this test away from the other tests of the JVM
        String jwksEndpoint = "https://" + UUID.randomUUID() + ".example.com/jwks";
        JwksCache.instance().put(jwksEndpoint, new JWKSet(rsaKey.toPublicJWK()));

        // the token exchange endpoint answers with a token named after the number of the request
        tokenEndpoint = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        String tokenPath = "/token/" + UUID.randomUUID();
        tokenEndpoint.createContext(tokenPath, this::exchangeToken);
        tokenEndpoint.start();

        context = new DefaultCamelContext();
        for (String profile : new String[] { "kept", "dropped" }) {
            property(profile + ".jwks-endpoint", jwksEndpoint);
            property(profile + ".expected-issuer", ISSUER);
            property(profile + ".expected-audience", AUDIENCE);
        }
        property("kept.retain-token", "true");
        property("on-behalf-of-user.grant-type", "token-exchange");
        property("on-behalf-of-user.client-id", "mcp-server");
        property("on-behalf-of-user.client-secret", "mcp-server-secret");
        property("on-behalf-of-user.token-endpoint",
                "http://127.0.0.1:" + tokenEndpoint.getAddress().getPort() + tokenPath);
        property("on-behalf-of-user.allow-insecure-http", "true");
        property("on-behalf-of-user.audience", "conference-api");

        VertxPlatformHttpServerConfiguration configuration = new VertxPlatformHttpServerConfiguration();
        configuration.setBindHost("127.0.0.1");
        configuration.setBindPort(0);
        server = new VertxPlatformHttpServer(configuration);
        context.addService(server);
        // the routes call the server, so they are added once its port is bound
        context.start();
        String api = "http://127.0.0.1:" + server.getPort() + "/api?oauthProfile=on-behalf-of-user";
        context.addRoutes(new RouteBuilder() {
            @Override
            public void configure() {
                from("platform-http:/kept?oauthProfile=kept").process(this::capture);
                from("platform-http:/dropped?oauthProfile=dropped").process(this::capture);
                from("platform-http:/call-api?oauthProfile=kept").removeHeaders("*").to(api);
                from("platform-http:/call-api-not-retained?oauthProfile=dropped").removeHeaders("*").to(api);
                from("platform-http:/api").process(exchange -> {
                    String authorization = exchange.getMessage().getHeader("Authorization", String.class);
                    apiAuthorizations.add(authorization);
                    apiCookies.add(exchange.getMessage().getHeader("Cookie", "none", String.class));
                    exchange.getMessage().setHeader("Set-Cookie",
                            "SESSION=session-of-" + authorization.substring("Bearer ".length()) + "; Path=/");
                    exchange.getMessage().setBody("api");
                });
            }

            private void capture(Exchange exchange) {
                validation.set(
                        exchange.getProperty(OAuthTokenValidationResult.EXCHANGE_PROPERTY, OAuthTokenValidationResult.class));
                headers.set(new HashMap<>(exchange.getMessage().getHeaders()));
                exchange.getMessage().setBody("ok");
            }
        });
    }

    @AfterEach
    void stop() {
        if (context != null) {
            context.stop();
        }
        if (tokenEndpoint != null) {
            tokenEndpoint.stop(0);
        }
    }

    @Test
    void routeReadsTheRetainedTokenFromTheValidationResultOnly() throws Exception {
        String token = createJwt();

        assertEquals(200, get("/kept", token).statusCode());

        assertNotNull(validation.get());
        assertEquals(token, validation.get().bearerToken());
        assertFalse(headers.get().values().stream().anyMatch(value -> String.valueOf(value).contains(token)),
                "no message header carries the token: " + headers.get().keySet());
    }

    @Test
    void routeHasNoTokenWithoutRetainToken() throws Exception {
        String token = createJwt();

        assertEquals(200, get("/dropped", token).statusCode());

        assertNotNull(validation.get());
        assertNull(validation.get().bearerToken());
        assertFalse(headers.get().values().stream().anyMatch(value -> String.valueOf(value).contains(token)));
    }

    @Test
    void apiIsCalledWithTheTokenExchangedForTheCaller() throws Exception {
        String token = createJwt();

        HttpResponse<String> response = get("/call-api", token);

        assertEquals(200, response.statusCode(), response.body());
        assertEquals("api", response.body());
        assertEquals(List.of(token), subjectTokens);
        assertEquals(List.of("Bearer exchanged-1"), apiAuthorizations);
    }

    @Test
    void secondCallerDoesNotSendTheCookieOfTheFirst() throws Exception {
        assertEquals(200, get("/call-api", createJwt("alice")).statusCode());
        assertEquals(200, get("/call-api", createJwt("bob")).statusCode());

        assertEquals(List.of("Bearer exchanged-1", "Bearer exchanged-2"), apiAuthorizations);
        assertEquals(List.of("none", "none"), apiCookies);
    }

    @Test
    void callerTokenNotRetainedIsRefusedWithoutTokenRequest() throws Exception {
        HttpResponse<String> response = get("/call-api-not-retained", createJwt());

        assertEquals(500, response.statusCode());
        assertTrue(subjectTokens.isEmpty());
        assertTrue(apiAuthorizations.isEmpty());
    }

    private void property(String key, String value) {
        context.getPropertiesComponent().addInitialProperty("camel.oauth." + key, value);
    }

    private void exchangeToken(HttpExchange exchange) throws IOException {
        String body = new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8);
        for (String pair : body.split("&")) {
            String[] parts = pair.split("=", 2);
            if ("subject_token".equals(parts[0])) {
                subjectTokens.add(URLDecoder.decode(parts[1], StandardCharsets.UTF_8));
            }
        }
        byte[] answer = ("{\"access_token\":\"exchanged-" + subjectTokens.size()
                         + "\",\"token_type\":\"Bearer\",\"expires_in\":300}")
                .getBytes(StandardCharsets.UTF_8);
        exchange.getResponseHeaders().set("Content-Type", "application/json");
        exchange.sendResponseHeaders(200, answer.length);
        try (var outputStream = exchange.getResponseBody()) {
            outputStream.write(answer);
        }
    }

    private HttpResponse<String> get(String path, String token) throws Exception {
        HttpRequest request = HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + server.getPort() + path))
                .header("Authorization", "Bearer " + token)
                .GET().build();
        return client.send(request, HttpResponse.BodyHandlers.ofString());
    }

    private String createJwt() throws Exception {
        return createJwt("alice");
    }

    private String createJwt(String subject) throws Exception {
        JWTClaimsSet claims = new JWTClaimsSet.Builder()
                .subject(subject)
                .issuer(ISSUER)
                .audience(AUDIENCE)
                .expirationTime(new Date(System.currentTimeMillis() + 300_000L))
                .issueTime(new Date())
                .build();
        SignedJWT jwt = new SignedJWT(new JWSHeader.Builder(JWSAlgorithm.RS256).keyID(rsaKey.getKeyID()).build(), claims);
        jwt.sign(new RSASSASigner(rsaKey));
        return jwt.serialize();
    }
}
