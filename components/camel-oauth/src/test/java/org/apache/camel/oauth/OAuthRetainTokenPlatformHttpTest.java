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

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.util.Date;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicReference;

import com.nimbusds.jose.JWSAlgorithm;
import com.nimbusds.jose.JWSHeader;
import com.nimbusds.jose.crypto.RSASSASigner;
import com.nimbusds.jose.jwk.JWKSet;
import com.nimbusds.jose.jwk.RSAKey;
import com.nimbusds.jose.jwk.gen.RSAKeyGenerator;
import com.nimbusds.jwt.JWTClaimsSet;
import com.nimbusds.jwt.SignedJWT;
import org.apache.camel.CamelContext;
import org.apache.camel.Exchange;
import org.apache.camel.builder.RouteBuilder;
import org.apache.camel.component.platform.http.vertx.VertxPlatformHttpServer;
import org.apache.camel.component.platform.http.vertx.VertxPlatformHttpServerConfiguration;
import org.apache.camel.impl.DefaultCamelContext;
import org.apache.camel.spi.OAuthTokenValidationResult;
import org.apache.camel.test.AvailablePortFinder;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.RegisterExtension;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;

/**
 * A platform-http consumer that validates the caller with an OAuth profile: with {@code retain-token=true} the route
 * reads the token of the caller from the validation result, and from no message header.
 */
class OAuthRetainTokenPlatformHttpTest {

    private static final String ISSUER = "https://idp.example.com";
    private static final String AUDIENCE = "mcp-server";

    @RegisterExtension
    AvailablePortFinder.Port port = AvailablePortFinder.find();

    private final HttpClient client = HttpClient.newHttpClient();
    private final AtomicReference<OAuthTokenValidationResult> validation = new AtomicReference<>();
    private final AtomicReference<Map<String, Object>> headers = new AtomicReference<>();
    private RSAKey rsaKey;
    private CamelContext context;

    @BeforeEach
    void start() throws Exception {
        rsaKey = new RSAKeyGenerator(2048).keyID("retain-token-key").generate();
        // a unique JWKS endpoint keeps the key of this test away from the other tests of the JVM
        String jwksEndpoint = "https://" + UUID.randomUUID() + ".example.com/jwks";
        JwksCache.instance().put(jwksEndpoint, new JWKSet(rsaKey.toPublicJWK()));

        context = new DefaultCamelContext();
        for (String profile : new String[] { "kept", "dropped" }) {
            context.getPropertiesComponent().addInitialProperty("camel.oauth." + profile + ".jwks-endpoint", jwksEndpoint);
            context.getPropertiesComponent().addInitialProperty("camel.oauth." + profile + ".expected-issuer", ISSUER);
            context.getPropertiesComponent().addInitialProperty("camel.oauth." + profile + ".expected-audience", AUDIENCE);
        }
        context.getPropertiesComponent().addInitialProperty("camel.oauth.kept.retain-token", "true");

        VertxPlatformHttpServerConfiguration configuration = new VertxPlatformHttpServerConfiguration();
        configuration.setBindHost("127.0.0.1");
        configuration.setBindPort(port.getPort());
        context.addService(new VertxPlatformHttpServer(configuration));
        context.addRoutes(new RouteBuilder() {
            @Override
            public void configure() {
                from("platform-http:/kept?oauthProfile=kept").process(this::capture);
                from("platform-http:/dropped?oauthProfile=dropped").process(this::capture);
            }

            private void capture(Exchange exchange) {
                validation.set(exchange.getProperty("CamelOAuthTokenValidationResult", OAuthTokenValidationResult.class));
                headers.set(new HashMap<>(exchange.getMessage().getHeaders()));
                exchange.getMessage().setBody("ok");
            }
        });
        context.start();
    }

    @AfterEach
    void stop() {
        if (context != null) {
            context.stop();
        }
    }

    @Test
    void routeReadsTheRetainedTokenFromTheValidationResultOnly() throws Exception {
        String token = createJwt();

        assertEquals(200, get("/kept", token).statusCode());

        assertNotNull(validation.get());
        assertEquals(token, validation.get().getBearerToken());
        assertFalse(headers.get().values().stream().anyMatch(value -> String.valueOf(value).contains(token)),
                "no message header carries the token: " + headers.get().keySet());
    }

    @Test
    void routeHasNoTokenWithoutRetainToken() throws Exception {
        String token = createJwt();

        assertEquals(200, get("/dropped", token).statusCode());

        assertNotNull(validation.get());
        assertNull(validation.get().getBearerToken());
        assertFalse(headers.get().values().stream().anyMatch(value -> String.valueOf(value).contains(token)));
    }

    private HttpResponse<String> get(String path, String token) throws Exception {
        HttpRequest request = HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + port.getPort() + path))
                .header("Authorization", "Bearer " + token)
                .GET().build();
        return client.send(request, HttpResponse.BodyHandlers.ofString());
    }

    private String createJwt() throws Exception {
        JWTClaimsSet claims = new JWTClaimsSet.Builder()
                .subject("alice")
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
