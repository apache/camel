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
package org.apache.camel.test.oauth;

import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import jakarta.ws.rs.core.Response;

import org.apache.camel.CamelContext;
import org.apache.camel.Exchange;
import org.apache.camel.builder.RouteBuilder;
import org.apache.camel.component.platform.http.vertx.VertxPlatformHttpServer;
import org.apache.camel.component.platform.http.vertx.VertxPlatformHttpServerConfiguration;
import org.apache.camel.impl.DefaultCamelContext;
import org.apache.camel.spi.OAuthTokenValidationResult;
import org.apache.camel.test.AvailablePortFinder;
import org.apache.camel.test.infra.keycloak.services.KeycloakService;
import org.apache.camel.test.infra.keycloak.services.KeycloakServiceFactory;
import org.awaitility.Awaitility;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.DisabledOnOs;
import org.junit.jupiter.api.extension.RegisterExtension;
import org.keycloak.admin.client.Keycloak;
import org.keycloak.admin.client.resource.ClientResource;
import org.keycloak.admin.client.resource.RealmResource;
import org.keycloak.representations.idm.ClientRepresentation;
import org.keycloak.representations.idm.CredentialRepresentation;
import org.keycloak.representations.idm.ProtocolMapperRepresentation;
import org.keycloak.representations.idm.RealmRepresentation;
import org.keycloak.representations.idm.UserRepresentation;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Token exchange (RFC 8693) on behalf of the user against a real Keycloak, the Keycloak of Camel Test Infra: a
 * platform-http route validates the token of the user with a profile that has {@code retain-token=true}, and calls an
 * API with the {@code oauthProfile} option of camel-http and a {@code token-exchange} profile. The API, itself a
 * platform-http route with its own profile, sees the user as {@code sub}, itself as {@code aud} and the exchanging
 * client as {@code azp}.
 * <p>
 * Run with {@code mvn -pl components/camel-oauth -Dit.test=OAuthTokenExchangeKeycloakIT verify}.
 */
// the Keycloak image of Camel Test Infra for ppc64le is 26.0, older than the standard token exchange of Keycloak 26.2
@DisabledOnOs(architectures = { "s390x", "ppc64le" })
class OAuthTokenExchangeKeycloakIT {

    @RegisterExtension
    static KeycloakService keycloakService = KeycloakServiceFactory.createSingletonService();

    @RegisterExtension
    static AvailablePortFinder.Port port = AvailablePortFinder.find();

    private static final String REALM = "token-exchange-" + UUID.randomUUID().toString().substring(0, 8);
    // the public client the users sign in with, whose tokens name the MCP server as audience
    private static final String CHAT_APP = "chat-app";
    // the client that exchanges the token of the user to call the conference API
    private static final String MCP_SERVER = "mcp-server";
    // a client that the user token names as audience too, but without the token exchange permission
    private static final String NO_EXCHANGE = "no-exchange";
    private static final String CONFERENCE_API = "conference-api";
    private static final String PASSWORD = "token-exchange-test-password";
    private static final Pattern ACCESS_TOKEN = Pattern.compile("\"access_token\"\\s*:\\s*\"([^\"]+)\"");
    private static final HttpClient HTTP = HttpClient.newHttpClient();

    private static final AtomicInteger API_CALLS = new AtomicInteger();
    private static final Map<String, Exception> FAILURES = new ConcurrentHashMap<>();
    private static final AtomicReference<Map<String, Object>> CALLER_HEADERS = new AtomicReference<>();

    private static Keycloak adminClient;
    private static RealmResource realm;
    private static String issuer;
    private static final Map<String, String> USER_IDS = new HashMap<>();
    private static CamelContext context;

    @BeforeAll
    static void startKeycloakAndRoutes() throws Exception {
        awaitKeycloakReady();
        adminClient = keycloakService.getKeycloakAdminClient();
        RealmRepresentation realmRepresentation = new RealmRepresentation();
        realmRepresentation.setRealm(REALM);
        realmRepresentation.setEnabled(true);
        adminClient.realms().create(realmRepresentation);
        realm = adminClient.realm(REALM);

        createClient(CONFERENCE_API, false, false);
        String mcpServerSecret = createClient(MCP_SERVER, false, true, CONFERENCE_API);
        String noExchangeSecret = createClient(NO_EXCHANGE, false, false, CONFERENCE_API);
        createClient(CHAT_APP, true, false, MCP_SERVER, NO_EXCHANGE);
        createUser("alice");
        createUser("bob");

        issuer = keycloakService.getKeycloakServerUrl() + "/realms/" + REALM;
        String tokenEndpoint = issuer + "/protocol/openid-connect/token";

        context = new DefaultCamelContext();
        // the validation profile of the MCP server, which keeps the token of the user
        validationProfile("users", MCP_SERVER);
        property("users.retain-token", "true");
        validationProfile("users-not-retained", MCP_SERVER);
        // the client profiles that act on behalf of the user
        clientProfile("on-behalf-of-user", MCP_SERVER, mcpServerSecret, tokenEndpoint);
        clientProfile("not-allowed", NO_EXCHANGE, noExchangeSecret, tokenEndpoint);
        // the validation profile of the conference API
        validationProfile("conference-api", CONFERENCE_API);

        VertxPlatformHttpServerConfiguration configuration = new VertxPlatformHttpServerConfiguration();
        configuration.setBindHost("127.0.0.1");
        configuration.setBindPort(port.getPort());
        context.addService(new VertxPlatformHttpServer(configuration));
        String api = "http://127.0.0.1:" + port.getPort() + "/conference/my-sessions";
        context.addRoutes(new RouteBuilder() {
            @Override
            public void configure() {
                onException(Exception.class).handled(true)
                        .process(exchange -> FAILURES.put(exchange.getFromRouteId(),
                                exchange.getProperty(Exchange.EXCEPTION_CAUGHT, Exception.class)))
                        .removeHeaders("*")
                        .setHeader(Exchange.HTTP_RESPONSE_CODE, constant(502))
                        .setBody(constant("Bad Gateway"));

                from("platform-http:/my-sessions?oauthProfile=users").routeId("my-sessions")
                        .process(exchange -> CALLER_HEADERS.set(new HashMap<>(exchange.getMessage().getHeaders())))
                        .removeHeaders("*")
                        .to(api + "?oauthProfile=on-behalf-of-user");
                from("platform-http:/not-allowed?oauthProfile=users").routeId("not-allowed")
                        .removeHeaders("*")
                        .to(api + "?oauthProfile=not-allowed");
                from("platform-http:/not-retained?oauthProfile=users-not-retained").routeId("not-retained")
                        .removeHeaders("*")
                        .to(api + "?oauthProfile=on-behalf-of-user");
                from("platform-http:/anonymous").routeId("anonymous")
                        .removeHeaders("*")
                        .to(api + "?oauthProfile=on-behalf-of-user");

                from("platform-http:/conference/my-sessions?oauthProfile=conference-api").routeId("conference-api")
                        .process(exchange -> {
                            API_CALLS.incrementAndGet();
                            OAuthTokenValidationResult caller = exchange.getProperty(
                                    "CamelOAuthTokenValidationResult", OAuthTokenValidationResult.class);
                            exchange.getMessage().setBody("sub=" + caller.getSubject()
                                                          + ";aud=" + caller.getAudience()
                                                          + ";azp=" + caller.getClaim("azp")
                                                          + ";user=" + caller.getClaim("preferred_username"));
                        });
            }
        });
        context.start();
    }

    @AfterAll
    static void stopRoutesAndRemoveRealm() {
        if (context != null) {
            context.stop();
        }
        if (adminClient != null) {
            try {
                adminClient.realm(REALM).remove();
            } catch (Exception e) {
                // the container is stopped by Camel Test Infra
            } finally {
                adminClient.close();
            }
        }
    }

    @Test
    void apiIsCalledOnBehalfOfTheUser() throws Exception {
        String token = userToken("alice");

        HttpResponse<String> response = get("/my-sessions", token);

        assertEquals(200, response.statusCode(), response.body() + " " + FAILURES);
        assertEquals("sub=" + USER_IDS.get("alice") + ";aud=[" + CONFERENCE_API + "];azp=" + MCP_SERVER + ";user=alice",
                response.body());
        assertNotNull(CALLER_HEADERS.get());
        assertFalse(CALLER_HEADERS.get().values().stream().anyMatch(value -> String.valueOf(value).contains(token)),
                "no message header carries the token of the user: " + CALLER_HEADERS.get().keySet());
    }

    @Test
    void eachUserIsCalledWithTheirOwnIdentity() throws Exception {
        String alice = userToken("alice");
        String bob = userToken("bob");

        assertTrue(get("/my-sessions", alice).body().startsWith("sub=" + USER_IDS.get("alice") + ";"));
        assertTrue(get("/my-sessions", bob).body().startsWith("sub=" + USER_IDS.get("bob") + ";"));
        assertTrue(get("/my-sessions", alice).body().startsWith("sub=" + USER_IDS.get("alice") + ";"));
        assertTrue(get("/my-sessions", bob).body().endsWith(";user=bob"));
    }

    @Test
    void clientWithoutTheTokenExchangePermissionIsRefused() throws Exception {
        String token = userToken("alice");
        int apiCalls = API_CALLS.get();

        HttpResponse<String> response = get("/not-allowed", token);

        assertEquals(502, response.statusCode());
        assertEquals(apiCalls, API_CALLS.get());
        String failure = failure("not-allowed");
        assertTrue(failure.contains("returned HTTP 400: invalid_request (Standard token exchange is not enabled"), failure);
        assertFalse(failure.contains(token));
    }

    @Test
    void callerTokenNotRetainedIsRefusedBeforeTheTokenRequest() throws Exception {
        int apiCalls = API_CALLS.get();

        HttpResponse<String> response = get("/not-retained", userToken("alice"));

        assertEquals(502, response.statusCode());
        assertEquals(apiCalls, API_CALLS.get());
        assertTrue(failure("not-retained").contains("Set retain-token=true"), failure("not-retained"));
    }

    @Test
    void callWithoutValidatedCallerIsRefusedBeforeTheTokenRequest() throws Exception {
        int apiCalls = API_CALLS.get();

        HttpResponse<String> response = get("/anonymous", userToken("alice"));

        assertEquals(502, response.statusCode());
        assertEquals(apiCalls, API_CALLS.get());
        assertTrue(failure("anonymous").contains("the exchange has no validated caller"), failure("anonymous"));
    }

    private static String failure(String routeId) {
        Exception failure = FAILURES.get(routeId);
        assertNotNull(failure, "route " + routeId + " did not fail");
        StringBuilder messages = new StringBuilder();
        for (Throwable cause = failure; cause != null; cause = cause.getCause()) {
            messages.append(cause.getMessage()).append('\n');
        }
        return messages.toString();
    }

    private static HttpResponse<String> get(String path, String token) throws Exception {
        HttpRequest request = HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + port.getPort() + path))
                .header("Authorization", "Bearer " + token)
                .timeout(Duration.ofSeconds(30))
                .GET().build();
        return HTTP.send(request, HttpResponse.BodyHandlers.ofString());
    }

    private static String userToken(String username) throws Exception {
        String form = "grant_type=password&client_id=" + CHAT_APP + "&username=" + username
                      + "&password=" + URLEncoder.encode(PASSWORD, StandardCharsets.UTF_8);
        HttpRequest request = HttpRequest.newBuilder(URI.create(issuer + "/protocol/openid-connect/token"))
                .header("Content-Type", "application/x-www-form-urlencoded")
                .timeout(Duration.ofSeconds(30))
                .POST(HttpRequest.BodyPublishers.ofString(form))
                .build();
        HttpResponse<String> response = HTTP.send(request, HttpResponse.BodyHandlers.ofString());
        assertEquals(200, response.statusCode(), response.body());
        Matcher matcher = ACCESS_TOKEN.matcher(response.body());
        assertTrue(matcher.find(), response.body());
        return matcher.group(1);
    }

    private static void validationProfile(String name, String audience) {
        property(name + ".base-uri", issuer);
        property(name + ".expected-audience", audience);
        // Camel Test Infra serves Keycloak over plain HTTP: test-only opt-in
        property(name + ".allow-insecure-http", "true");
    }

    private static void clientProfile(String name, String clientId, String secret, String tokenEndpoint) {
        property(name + ".grant-type", "token-exchange");
        property(name + ".client-id", clientId);
        property(name + ".client-secret", secret);
        property(name + ".token-endpoint", tokenEndpoint);
        property(name + ".audience", CONFERENCE_API);
        property(name + ".allow-insecure-http", "true");
    }

    private static void property(String key, String value) {
        context.getPropertiesComponent().addInitialProperty("camel.oauth." + key, value);
    }

    /**
     * Creates a client and returns its secret, or null for a public client.
     */
    private static String createClient(String clientId, boolean publicClient, boolean tokenExchange, String... audiences) {
        ClientRepresentation client = new ClientRepresentation();
        client.setClientId(clientId);
        client.setEnabled(true);
        client.setPublicClient(publicClient);
        client.setDirectAccessGrantsEnabled(publicClient);
        client.setStandardFlowEnabled(false);
        client.setServiceAccountsEnabled(false);
        if (tokenExchange) {
            client.setAttributes(Map.of("standard.token.exchange.enabled", "true"));
        }
        String id;
        try (Response response = realm.clients().create(client)) {
            assertEquals(201, response.getStatus(), "create client " + clientId);
            id = idFromLocation(response);
        }
        ClientResource resource = realm.clients().get(id);
        for (String audience : audiences) {
            ProtocolMapperRepresentation mapper = new ProtocolMapperRepresentation();
            mapper.setName("audience-" + audience);
            mapper.setProtocol("openid-connect");
            mapper.setProtocolMapper("oidc-audience-mapper");
            mapper.setConfig(Map.of(
                    "included.client.audience", audience,
                    "access.token.claim", "true",
                    "id.token.claim", "false"));
            try (Response response = resource.getProtocolMappers().createMapper(mapper)) {
                assertEquals(201, response.getStatus(), "create audience mapper " + audience + " of " + clientId);
            }
        }
        return publicClient ? null : resource.getSecret().getValue();
    }

    private static void createUser(String username) {
        UserRepresentation user = new UserRepresentation();
        user.setUsername(username);
        user.setFirstName(username);
        user.setLastName("Tester");
        user.setEmail(username + "@example.test");
        user.setEmailVerified(true);
        user.setEnabled(true);
        user.setRequiredActions(List.of());
        try (Response response = realm.users().create(user)) {
            assertEquals(201, response.getStatus(), "create user " + username);
            USER_IDS.put(username, idFromLocation(response));
        }
        CredentialRepresentation password = new CredentialRepresentation();
        password.setType(CredentialRepresentation.PASSWORD);
        password.setValue(PASSWORD);
        password.setTemporary(false);
        realm.users().get(USER_IDS.get(username)).resetPassword(password);
    }

    private static String idFromLocation(Response response) {
        String location = response.getHeaderString("Location");
        return location.substring(location.lastIndexOf('/') + 1);
    }

    private static void awaitKeycloakReady() {
        Awaitility.await()
                .atMost(Duration.ofMinutes(2))
                .pollInterval(Duration.ofSeconds(1))
                .ignoreExceptions()
                .until(() -> HTTP.send(HttpRequest.newBuilder(URI.create(
                        keycloakService.getKeycloakServerUrl() + "/realms/master/.well-known/openid-configuration"))
                        .timeout(Duration.ofSeconds(10)).GET().build(), HttpResponse.BodyHandlers.discarding())
                        .statusCode() == 200);
    }
}
