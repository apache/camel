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
package org.apache.camel.component.http;

import java.net.URI;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.atomic.AtomicReference;

import org.apache.hc.client5.http.classic.methods.HttpGet;
import org.apache.hc.client5.http.cookie.BasicCookieStore;
import org.apache.hc.client5.http.protocol.HttpClientContext;
import org.apache.hc.core5.http.impl.bootstrap.HttpServer;
import org.apache.hc.core5.http.impl.bootstrap.ServerBootstrap;
import org.apache.hc.core5.http.io.entity.StringEntity;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Tests for the {@code oauthProfile} producer option.
 * <p>
 * The option resolves a bearer token per HTTP request via a named camel-oauth profile and injects it as an
 * {@code Authorization: Bearer} header. A {@link StubOAuthClientAuthenticationFactory} registered via the service
 * loader stands in for camel-oauth so the test does not need a real IdP.
 */
class HttpOAuthProfileProducerTest extends BaseHttpTest {

    private static final String PROFILE = "myprofile";
    private static final String EXPECTED_HEADER_VALUE = "Bearer " + StubOAuthClientAuthenticationFactory.tokenFor(PROFILE);

    /** The Authorization header value seen by the endpoint */
    private final AtomicReference<String> authorizationSeen = new AtomicReference<>();

    /** The Cookie header values seen by the endpoint that sets a cookie, "none" for a request without one */
    private final List<String> cookiesSeen = new CopyOnWriteArrayList<>();

    private HttpServer localServer;

    @Override
    public void setupResources() throws Exception {
        localServer = ServerBootstrap.bootstrap()
                .setCanonicalHostName("localhost").setHttpProcessor(getBasicHttpProcessor())
                .setConnectionReuseStrategy(getConnectionReuseStrategy()).setResponseFactory(getHttpResponseFactory())
                .setSslContext(getSSLContext())
                .register("/protected", (request, response, context) -> {
                    authorizationSeen.set(
                            request.containsHeader("Authorization")
                                    ? request.getFirstHeader("Authorization").getValue() : null);
                    response.setCode(200);
                    response.setEntity(new StringEntity("Hello World"));
                })
                .register("/session", (request, response, context) -> {
                    cookiesSeen.add(
                            request.containsHeader("Cookie") ? request.getFirstHeader("Cookie").getValue() : "none");
                    response.setCode(200);
                    response.setHeader("Set-Cookie", "SESSION=" + cookiesSeen.size() + "; Path=/");
                    response.setEntity(new StringEntity("Hello World"));
                })
                .create();
        localServer.start();
    }

    @Override
    public void cleanupResources() throws Exception {
        closeImmediately(localServer).close();
    }

    @AfterEach
    void resetStubTokens() {
        StubOAuthClientAuthenticationFactory.resetTokens();
    }

    @Test
    void theBearerTokenIsInjectedForTheNamedProfile() {
        String uri = "http://localhost:" + localServer.getLocalPort() + "/protected?oauthProfile=" + PROFILE;

        String body = fluentTemplate.to(uri).request(String.class);

        assertThat(body).isEqualTo("Hello World");
        assertThat(authorizationSeen.get())
                .as("the Authorization header must carry the stub token for profile '" + PROFILE + "'")
                .isEqualTo(EXPECTED_HEADER_VALUE);
    }

    @Test
    void theBearerTokenIsResolvedForTheExchangeBeingSent() {
        String uri = "http://localhost:" + localServer.getLocalPort() + "/protected?oauthProfile=" + PROFILE;

        template.send(uri, exchange -> exchange.setProperty(StubOAuthClientAuthenticationFactory.CALLER_PROPERTY, "alice"));
        assertThat(authorizationSeen.get())
                .as("the token must be resolved for the exchange that carries alice as the caller")
                .isEqualTo("Bearer stub-token-on-behalf-of-alice");

        template.send(uri, exchange -> exchange.setProperty(StubOAuthClientAuthenticationFactory.CALLER_PROPERTY, "bob"));
        assertThat(authorizationSeen.get())
                .as("the next exchange carries bob and must not get the token of alice")
                .isEqualTo("Bearer stub-token-on-behalf-of-bob");
    }

    @Test
    void theEndpointKeepsNoCookiesWhenTheProfileActsOnBehalfOfTheCaller() {
        String profile = "on-behalf-of-caller";
        StubOAuthClientAuthenticationFactory.setOnBehalfOfCaller(profile);
        BasicCookieStore cookieStore = new BasicCookieStore();
        HttpClientContext httpContext = HttpClientContext.create();
        httpContext.setCookieStore(cookieStore);
        context.getRegistry().bind("sharedCookieStore", cookieStore);
        context.getRegistry().bind("sharedHttpContext", httpContext);
        String uri = "http://localhost:" + localServer.getLocalPort() + "/session?oauthProfile=" + profile;

        // an explicit cookie store, of the endpoint or of its HttpContext, would be shared between the callers too
        for (String option : List.of("", "&cookieStore=#sharedCookieStore", "&httpContext=#sharedHttpContext")) {
            fluentTemplate.to(uri + option).request(String.class);
            fluentTemplate.to(uri + option).request(String.class);
        }

        assertThat(cookiesSeen).hasSize(6).containsOnly("none");
        assertThat(cookieStore.getCookies()).isEmpty();
    }

    @Test
    void theEndpointKeepsItsCookiesWithAProfileOfTheClientItself() {
        String uri = "http://localhost:" + localServer.getLocalPort() + "/session?oauthProfile=" + PROFILE;

        fluentTemplate.to(uri).request(String.class);
        fluentTemplate.to(uri).request(String.class);

        assertThat(cookiesSeen).containsExactly("none", "SESSION=1");
    }

    @Test
    void thePollingConsumerResolvesTheTokenWithoutAnExchange() {
        String uri = "http://localhost:" + localServer.getLocalPort() + "/protected?oauthProfile=" + PROFILE;

        String body = consumer.receiveBody(uri, 5000, String.class);

        assertThat(body).isEqualTo("Hello World");
        assertThat(authorizationSeen.get())
                .as("the polling consumer has no exchange of a caller, so the profile is resolved without one")
                .isEqualTo(EXPECTED_HEADER_VALUE);
    }

    @Test
    void theBearerTokenIsNotAttachedToADifferentAuthority() throws Exception {
        // Unit-level guard: isTargetAuthority returns false when host or port differs
        URI endpointUri = new URI("http://localhost:8080/api");

        // Same authority: matches
        assertThat(OAuth2ClientConfigurer.isTargetAuthority(
                new HttpGet("http://localhost:8080/api/data"),
                endpointUri))
                .as("same host and port must be recognised as same authority")
                .isTrue();

        // Different host
        assertThat(OAuth2ClientConfigurer.isTargetAuthority(
                new HttpGet("http://127.0.0.1:8080/api/data"),
                endpointUri))
                .as("different host must not be recognised as same authority")
                .isFalse();

        // Different port
        assertThat(OAuth2ClientConfigurer.isTargetAuthority(
                new HttpGet("http://localhost:9090/api/data"),
                endpointUri))
                .as("different port must not be recognised as same authority")
                .isFalse();
    }

    @Test
    void theBearerTokenIsResolvedPerHttpRequestNotCachedAtStartup() {
        // Use a profile name unique to this test so that the setToken() call below does not
        // race with other test classes that use "myprofile" (TOKEN_OVERRIDES is a shared static map).
        String rotationProfile = "myprofile-rotation";
        String uri = "http://localhost:" + localServer.getLocalPort() + "/protected?oauthProfile=" + rotationProfile;

        // First request with the default stub token
        fluentTemplate.to(uri).request(String.class);
        assertThat(authorizationSeen.get())
                .as("first request must carry the initial stub token")
                .isEqualTo("Bearer stub-token-for-" + rotationProfile);

        // Rotate the stub token to simulate a token refresh
        StubOAuthClientAuthenticationFactory.setToken(rotationProfile, "rotated-token");
        authorizationSeen.set(null);

        // Second request must carry the rotated token, proving resolution is per-HTTP-request
        fluentTemplate.to(uri).request(String.class);
        assertThat(authorizationSeen.get())
                .as("second request must carry the rotated token, not the initial one")
                .isEqualTo("Bearer rotated-token");
    }
}
