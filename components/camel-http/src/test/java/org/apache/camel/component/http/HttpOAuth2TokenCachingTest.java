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

import java.util.HashMap;
import java.util.Map;

import org.apache.camel.Exchange;
import org.apache.camel.builder.RouteBuilder;
import org.apache.camel.component.http.handler.HeaderValidationHandler;
import org.apache.camel.component.http.handler.OAuth2TokenRequestHandler;
import org.apache.hc.client5.http.HttpHostConnectException;
import org.apache.hc.core5.http.HttpStatus;
import org.apache.hc.core5.http.NoHttpResponseException;
import org.apache.hc.core5.http.impl.bootstrap.HttpServer;
import org.apache.hc.core5.http.impl.bootstrap.ServerBootstrap;
import org.apache.hc.core5.io.CloseMode;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

public class HttpOAuth2TokenCachingTest extends BaseHttpTest {

    private static final String FAKE_TOKEN = "xxx.yyy.zzz";
    private static final String clientId = "test-client";
    private static final String clientSecret = "test-secret";
    private static final OAuth2TokenRequestHandler handler = new OAuth2TokenRequestHandler(FAKE_TOKEN, clientId, clientSecret);

    @Override
    public void setupResources() throws Exception {
    }

    @Test
    public void tokenIsCached() throws Exception {
        try (var localServer = createLocalServer(); var localOAuth2Server = createLocalOAuth2Server();
             var shutdown = closeImmediately(localServer, localOAuth2Server)) {
            String tokenEndpoint = "http://localhost:" + localOAuth2Server.getLocalPort() + "/token";
            String requestUrl = "http://localhost:" + localServer.getLocalPort() + "/post?httpMethod=POST&oauth2ClientId="
                                + clientId + "&oauth2ClientSecret=" + clientSecret + "&oauth2TokenEndpoint=" + tokenEndpoint +
                                "&oauth2CacheTokens=" + true;

            template.request(requestUrl,
                    exchange1 -> {
                    });
            localOAuth2Server.close(CloseMode.IMMEDIATE);
            Exchange exchange
                    = template.request(requestUrl,
                            exchange1 -> {
                            });
            assertExchange(exchange);
        }
    }

    /**
     * The cache is a static map shared by every configurer instance and every CamelContext in the JVM, so its key has
     * to name every field that shapes the token request. When the scope was left out, a route asking for a narrow scope
     * was served whatever token another route had cached for the same target and credentials.
     * <p>
     * Uses the same trick as the tests around it: close the token endpoint, then make the second request. A cache hit
     * succeeds; a miss has to mint a token and cannot.
     */
    @Test
    public void aDifferentScopeDoesNotReuseACachedToken() throws Exception {
        try (var localServer = createLocalServer(); var localOAuth2Server = createLocalOAuth2Server();
             var shutdown = closeImmediately(localServer, localOAuth2Server)) {
            String tokenEndpoint = "http://localhost:" + localOAuth2Server.getLocalPort() + "/token";
            String base = "http://localhost:" + localServer.getLocalPort() + "/post?httpMethod=POST&oauth2ClientId="
                          + clientId + "&oauth2ClientSecret=" + clientSecret + "&oauth2TokenEndpoint=" + tokenEndpoint
                          + "&oauth2CacheTokens=true&oauth2Scope=";

            // caches a token for the narrow scope
            template.request(base + "read", exchange -> {
            });
            localOAuth2Server.close(CloseMode.IMMEDIATE);

            // same target and credentials, different scope: the narrow-scope token must not be handed out
            Exchange exchange = template.request(base + "read+write", exchange1 -> {
            });
            assertExceptionExchange(exchange);
        }
    }

    @Test
    public void theSameScopeStillReusesTheCachedToken() throws Exception {
        try (var localServer = createLocalServer(); var localOAuth2Server = createLocalOAuth2Server();
             var shutdown = closeImmediately(localServer, localOAuth2Server)) {
            String tokenEndpoint = "http://localhost:" + localOAuth2Server.getLocalPort() + "/token";
            String requestUrl = "http://localhost:" + localServer.getLocalPort() + "/post?httpMethod=POST&oauth2ClientId="
                                + clientId + "&oauth2ClientSecret=" + clientSecret + "&oauth2TokenEndpoint=" + tokenEndpoint
                                + "&oauth2CacheTokens=true&oauth2Scope=read";

            template.request(requestUrl, exchange -> {
            });
            localOAuth2Server.close(CloseMode.IMMEDIATE);

            Exchange exchange = template.request(requestUrl, exchange1 -> {
            });
            assertExchange(exchange);
        }
    }

    /**
     * By default (oauth2CachedTokensKey=HOST_ONLY) a cached token is shared by every request to the same scheme, host
     * and port, whatever the path and query (CAMEL-22080).
     */
    @Test
    public void aDifferentQueryReusesTheCachedTokenByDefault() throws Exception {
        assertDifferentQuery("", true);
    }

    @Test
    public void aDifferentPathReusesTheCachedTokenByDefault() throws Exception {
        assertDifferentPath("", true);
    }

    @Test
    public void aDifferentHttpPathHeaderReusesTheCachedTokenByDefault() throws Exception {
        assertDifferentHttpPathHeader("", true);
    }

    /**
     * With oauth2CachedTokensKey=FULL_URI (the behaviour before 4.23) a cached token is only reused for the same
     * request URI, so a request with a different query or path requests a new token.
     */
    @Test
    public void aDifferentQueryRequestsANewTokenWithFullUri() throws Exception {
        assertDifferentQuery("&oauth2CachedTokensKey=FULL_URI", false);
    }

    @Test
    public void aDifferentPathRequestsANewTokenWithFullUri() throws Exception {
        assertDifferentPath("&oauth2CachedTokensKey=FULL_URI", false);
    }

    @Test
    public void aDifferentHttpPathHeaderRequestsANewTokenWithFullUri() throws Exception {
        assertDifferentHttpPathHeader("&oauth2CachedTokensKey=FULL_URI", false);
    }

    /**
     * The token request does not depend on the request URI, so with oauth2CachedTokensKey=HOST_ONLY a token is shared
     * by every request to the same scheme, host and port, whatever the path and query (CAMEL-22080).
     */
    @Test
    public void aDifferentQueryReusesTheCachedTokenWithHostOnly() throws Exception {
        assertDifferentQuery("&oauth2CachedTokensKey=HOST_ONLY", true);
    }

    @Test
    public void aDifferentPathReusesTheCachedTokenWithHostOnly() throws Exception {
        assertDifferentPath("&oauth2CachedTokensKey=HOST_ONLY", true);
    }

    @Test
    public void aDifferentHttpPathHeaderReusesTheCachedTokenWithHostOnly() throws Exception {
        assertDifferentHttpPathHeader("&oauth2CachedTokensKey=HOST_ONLY", true);
    }

    private void assertDifferentQuery(String keyOption, boolean reused) throws Exception {
        try (var localServer = createLocalServer(); var localOAuth2Server = createLocalOAuth2Server();
             var shutdown = closeImmediately(localServer, localOAuth2Server)) {
            String tokenEndpoint = "http://localhost:" + localOAuth2Server.getLocalPort() + "/token";
            String options = "&httpMethod=POST&oauth2ClientId=" + clientId + "&oauth2ClientSecret=" + clientSecret
                             + "&oauth2TokenEndpoint=" + tokenEndpoint + "&oauth2CacheTokens=true" + keyOption;
            String base = "http://localhost:" + localServer.getLocalPort() + "/post?eventId=";

            assertExchange(template.request(base + "1" + options, exchange -> {
            }));
            localOAuth2Server.close(CloseMode.IMMEDIATE);

            Exchange exchange = template.request(base + "2" + options, exchange1 -> {
            });
            assertTokenReused(exchange, reused);
        }
    }

    private void assertDifferentPath(String keyOption, boolean reused) throws Exception {
        try (var localServer = createLocalServer(); var localOAuth2Server = createLocalOAuth2Server();
             var shutdown = closeImmediately(localServer, localOAuth2Server)) {
            String tokenEndpoint = "http://localhost:" + localOAuth2Server.getLocalPort() + "/token";
            String options = "?httpMethod=POST&oauth2ClientId=" + clientId + "&oauth2ClientSecret=" + clientSecret
                             + "&oauth2TokenEndpoint=" + tokenEndpoint + "&oauth2CacheTokens=true" + keyOption;
            String base = "http://localhost:" + localServer.getLocalPort();

            assertExchange(template.request(base + "/post" + options, exchange -> {
            }));
            localOAuth2Server.close(CloseMode.IMMEDIATE);

            Exchange exchange = template.request(base + "/other" + options, exchange1 -> {
            });
            assertTokenReused(exchange, reused);
        }
    }

    private void assertDifferentHttpPathHeader(String keyOption, boolean reused) throws Exception {
        try (var localServer = createLocalServer(); var localOAuth2Server = createLocalOAuth2Server();
             var shutdown = closeImmediately(localServer, localOAuth2Server)) {
            String tokenEndpoint = "http://localhost:" + localOAuth2Server.getLocalPort() + "/token";

            context.addRoutes(new RouteBuilder() {
                @Override
                public void configure() {
                    from("direct:path")
                            .to("http://localhost:" + localServer.getLocalPort() + "?httpMethod=POST&oauth2ClientId="
                                + clientId + "&oauth2ClientSecret=" + clientSecret + "&oauth2TokenEndpoint="
                                + tokenEndpoint + "&oauth2CacheTokens=true" + keyOption);
                }
            });

            assertExchange(template.send("direct:path", e -> e.getIn().setHeader(Exchange.HTTP_PATH, "/post")));
            localOAuth2Server.close(CloseMode.IMMEDIATE);
            Exchange exchange = template.send("direct:path", e -> e.getIn().setHeader(Exchange.HTTP_PATH, "/other"));

            assertTokenReused(exchange, reused);
        }
    }

    /**
     * The token endpoint is closed before the second request: a reused token succeeds, a new token request fails.
     */
    private void assertTokenReused(Exchange exchange, boolean reused) {
        if (reused) {
            assertExchange(exchange);
        } else {
            assertExceptionExchange(exchange);
        }
    }

    @Test
    public void tokenIsNotCachedWhenCacheTokensIsFalse() throws Exception {
        try (var localServer = createLocalServer(); var localOAuth2Server = createLocalOAuth2Server();
             var shutdown = closeImmediately(localServer, localOAuth2Server)) {
            String tokenEndpoint = "http://localhost:" + localOAuth2Server.getLocalPort() + "/token";
            String requestUrl = "http://localhost:" + localServer.getLocalPort() + "/post?httpMethod=POST&oauth2ClientId="
                                + clientId + "&oauth2ClientSecret=" + clientSecret + "&oauth2TokenEndpoint=" + tokenEndpoint +
                                "&oauth2CacheTokens=" + false;

            template.request(requestUrl,
                    exchange1 -> {
                    });
            localOAuth2Server.close(CloseMode.IMMEDIATE);
            Exchange exchange
                    = template.request(requestUrl,
                            exchange1 -> {
                            });
            assertExceptionExchange(exchange);
        }
    }

    @Test
    public void toDTokenIsCached() throws Exception {
        try (var localServer = createLocalServer(); var localOAuth2Server = createLocalOAuth2Server();
             var shutdown = closeImmediately(localServer, localOAuth2Server)) {
            String tokenEndpoint = "http://localhost:" + localOAuth2Server.getLocalPort() + "/token";

            context.addRoutes(new RouteBuilder() {
                @Override
                public void configure() {
                    from("direct:start")
                            .setVariable("cid", constant(clientId))
                            .setVariable("cs", constant(clientSecret))
                            .toD("http://localhost:" + localServer.getLocalPort()
                                 + "/post?httpMethod=POST&oauth2ClientId=${variable.cid}"
                                 + "&oauth2ClientSecret=${variable:cs}&oauth2TokenEndpoint=" + tokenEndpoint
                                 + "&oauth2CacheTokens=" + true);
                }
            });

            template.send("direct:start", e -> {
            });
            localOAuth2Server.close(CloseMode.IMMEDIATE);
            Exchange exchange = template.send("direct:start", e -> {
            });

            assertExchange(exchange);
        }
    }

    @Test
    public void toDTokenIsNotCachedWhenCacheTokensIsFalse() throws Exception {
        try (var localServer = createLocalServer(); var localOAuth2Server = createLocalOAuth2Server();
             var shutdown = closeImmediately(localServer, localOAuth2Server)) {
            String tokenEndpoint = "http://localhost:" + localOAuth2Server.getLocalPort() + "/token";

            context.addRoutes(new RouteBuilder() {
                @Override
                public void configure() {
                    from("direct:start")
                            .setVariable("cid", constant(clientId))
                            .setVariable("cs", constant(clientSecret))
                            .toD("http://localhost:" + localServer.getLocalPort()
                                 + "/post?httpMethod=POST&oauth2ClientId=${variable.cid}"
                                 + "&oauth2ClientSecret=${variable:cs}&oauth2TokenEndpoint=" + tokenEndpoint
                                 + "&oauth2CacheTokens=" + false);
                }
            });

            template.send("direct:start", e -> {
            });
            localOAuth2Server.close(CloseMode.IMMEDIATE);
            Exchange exchange = template.send("direct:start", e -> {
            });

            assertExceptionExchange(exchange);
        }
    }

    protected void assertExceptionExchange(Exchange exchange) {
        assertNotNull(exchange);
        assertNotNull(exchange.getException());
        Exception exception = exchange.getException();
        // When the token endpoint server is closed, the HTTP client may report either
        // HttpHostConnectException (connection refused, port already released) or
        // NoHttpResponseException (server closed the connection mid-flight during shutdown).
        // Both indicate that the token endpoint is unreachable, so accept either.
        assertTrue(
                exception instanceof HttpHostConnectException || exception instanceof NoHttpResponseException,
                "Expected a connection-failure exception but got: " + exception.getClass().getName());
    }

    @Override
    protected void assertHeaders(Map<String, Object> headers) {
        assertEquals(HttpStatus.SC_OK, headers.get(Exchange.HTTP_RESPONSE_CODE));
    }

    @Override
    protected String getExpectedContent() {
        return "";
    }

    private HttpServer createLocalServer() throws Exception {
        Map<String, String> expectedHeaders = new HashMap<>();
        expectedHeaders.put("Authorization", "Bearer " + FAKE_TOKEN);

        var localServer = ServerBootstrap.bootstrap()
                .setCanonicalHostName("localhost").setHttpProcessor(getBasicHttpProcessor())
                .setConnectionReuseStrategy(getConnectionReuseStrategy()).setResponseFactory(getHttpResponseFactory())
                .setSslContext(getSSLContext())
                .register("/post",
                        new HeaderValidationHandler(
                                "POST",
                                null,
                                null,
                                null,
                                expectedHeaders))
                .register("/other",
                        new HeaderValidationHandler(
                                "POST",
                                null,
                                null,
                                null,
                                expectedHeaders))
                .create();

        localServer.start();
        return localServer;
    }

    private HttpServer createLocalOAuth2Server() throws Exception {
        var localOAuth2Server = ServerBootstrap.bootstrap()
                .setCanonicalHostName("localhost").setHttpProcessor(getBasicHttpProcessor())
                .setConnectionReuseStrategy(getConnectionReuseStrategy()).setResponseFactory(getHttpResponseFactory())
                .setSslContext(getSSLContext())
                .register("/token", handler)
                .create();

        localOAuth2Server.start();
        return localOAuth2Server;
    }
}
