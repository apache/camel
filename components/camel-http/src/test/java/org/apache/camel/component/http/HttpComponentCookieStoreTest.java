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

import java.nio.charset.StandardCharsets;

import org.apache.camel.http.base.cookie.InstanceCookieHandler;
import org.apache.hc.client5.http.cookie.BasicCookieStore;
import org.apache.hc.client5.http.cookie.CookieStore;
import org.apache.hc.client5.http.impl.classic.HttpClients;
import org.apache.hc.core5.http.Header;
import org.apache.hc.core5.http.HttpHeaders;
import org.apache.hc.core5.http.HttpStatus;
import org.apache.hc.core5.http.impl.bootstrap.HttpServer;
import org.apache.hc.core5.http.impl.bootstrap.ServerBootstrap;
import org.apache.hc.core5.http.io.HttpRequestHandler;
import org.apache.hc.core5.http.io.entity.StringEntity;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotSame;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * The cookieStore of the component is used by the endpoints that have no cookieStore of their own.
 */
public class HttpComponentCookieStoreTest extends BaseHttpTest {

    private HttpServer localServer;

    private String baseUrl;

    @Override
    public void setupResources() throws Exception {
        // echo the cookie the client sent, and set one when it sent none
        HttpRequestHandler handler = (request, response, context) -> {
            Header cookie = request.getFirstHeader(HttpHeaders.COOKIE);
            if (cookie == null) {
                response.addHeader(HttpHeaders.SET_COOKIE, "session=abc; Path=/");
            }
            String body = cookie != null ? cookie.getValue() : "none";
            response.setEntity(new StringEntity(body, StandardCharsets.US_ASCII));
            response.setCode(HttpStatus.SC_OK);
        };
        localServer = ServerBootstrap.bootstrap()
                .setCanonicalHostName("localhost").setHttpProcessor(getBasicHttpProcessor())
                .setConnectionReuseStrategy(getConnectionReuseStrategy()).setResponseFactory(getHttpResponseFactory())
                .setSslContext(getSSLContext())
                .register("/cookie", handler)
                .register("/cookie2", handler)
                .create();
        localServer.start();

        baseUrl = "http://localhost:" + localServer.getLocalPort();
    }

    @Override
    public void cleanupResources() throws Exception {
        if (localServer != null) {
            localServer.stop();
        }
    }

    private CookieStore setComponentCookieStore() {
        CookieStore store = new BasicCookieStore();
        context.getComponent("http", HttpComponent.class).setCookieStore(store);
        return store;
    }

    @Test
    public void testComponentCookieStoreIsSharedByTheEndpoints() {
        CookieStore store = setComponentCookieStore();

        assertEquals("none", template.requestBody(baseUrl + "/cookie", null, String.class));
        assertEquals(1, store.getCookies().size(), "The component cookieStore should keep the cookie of the response");
        assertEquals("session", store.getCookies().get(0).getName());

        // the endpoint of another path sends the cookie from the same store
        assertEquals("session=abc", template.requestBody(baseUrl + "/cookie2", null, String.class));
        assertSame(store, context.getEndpoint(baseUrl + "/cookie", HttpEndpoint.class).getCookieStore());
        assertSame(store, context.getEndpoint(baseUrl + "/cookie2", HttpEndpoint.class).getCookieStore());
    }

    @Test
    public void testEndpointCookieStoreTakesPrecedence() {
        CookieStore store = setComponentCookieStore();
        CookieStore endpointStore = new BasicCookieStore();
        context.getRegistry().bind("endpointStore", endpointStore);

        String uri = baseUrl + "/cookie?cookieStore=#endpointStore";
        assertEquals("none", template.requestBody(uri, null, String.class));
        assertSame(endpointStore, context.getEndpoint(uri, HttpEndpoint.class).getCookieStore());
        assertEquals(1, endpointStore.getCookies().size());
        assertTrue(store.getCookies().isEmpty(), "The component cookieStore should not be used");
    }

    @Test
    public void testBridgeEndpointDoesNotUseComponentCookieStore() {
        CookieStore store = setComponentCookieStore();

        String uri = baseUrl + "/cookie?bridgeEndpoint=true";
        assertEquals("none", template.requestBody(uri, null, String.class));
        assertEquals("none", template.requestBody(uri, null, String.class));
        assertTrue(store.getCookies().isEmpty(), "A bridge endpoint should keep no cookies");
    }

    @Test
    public void testCookieHandlerEndpointDoesNotUseComponentCookieStore() {
        CookieStore store = setComponentCookieStore();
        context.getRegistry().bind("cookieHandler", new InstanceCookieHandler());

        String uri = baseUrl + "/cookie?cookieHandler=#cookieHandler";
        assertEquals("none", template.requestBody(uri, null, String.class));
        // the cookie handler keeps the cookie instead
        assertEquals("session=abc", template.requestBody(uri, null, String.class));
        assertTrue(store.getCookies().isEmpty(), "An endpoint with a cookieHandler should not use the component store");
    }

    @Test
    public void testCustomHttpClientWithoutCookieStore() {
        context.getRegistry().bind("customHttpClient", HttpClients.createDefault());

        HttpEndpoint endpoint = context.getEndpoint(baseUrl + "/cookie?httpClient=#customHttpClient", HttpEndpoint.class);
        endpoint.setCookieStore(null);

        assertEquals("none", template.requestBody(endpoint, null, String.class));
    }

    @Test
    public void testEndpointsWithoutComponentCookieStoreKeepSeparateStores() {
        assertEquals("none", template.requestBody(baseUrl + "/cookie", null, String.class));
        assertEquals("session=abc", template.requestBody(baseUrl + "/cookie", null, String.class));
        // the endpoint of another path has its own store, without the cookie of the first one
        assertEquals("none", template.requestBody(baseUrl + "/cookie2", null, String.class));

        CookieStore first = context.getEndpoint(baseUrl + "/cookie", HttpEndpoint.class).getCookieStore();
        CookieStore second = context.getEndpoint(baseUrl + "/cookie2", HttpEndpoint.class).getCookieStore();
        assertNotSame(first, second);
        assertEquals(1, first.getCookies().size());
        assertEquals(1, second.getCookies().size());
    }
}
