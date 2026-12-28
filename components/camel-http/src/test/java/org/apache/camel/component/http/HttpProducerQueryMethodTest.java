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

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;

import org.apache.camel.Exchange;
import org.apache.camel.http.base.HttpOperationFailedException;
import org.apache.hc.core5.http.ClassicHttpRequest;
import org.apache.hc.core5.http.ClassicHttpResponse;
import org.apache.hc.core5.http.HttpEntity;
import org.apache.hc.core5.http.HttpHeaders;
import org.apache.hc.core5.http.ParseException;
import org.apache.hc.core5.http.impl.bootstrap.HttpServer;
import org.apache.hc.core5.http.impl.bootstrap.ServerBootstrap;
import org.apache.hc.core5.http.io.entity.EntityUtils;
import org.apache.hc.core5.http.io.entity.StringEntity;
import org.apache.hc.core5.http.protocol.HttpContext;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;

/**
 * The QUERY method (RFC 10008): a safe and idempotent request with a body.
 */
public class HttpProducerQueryMethodTest extends BaseHttpTest {

    private static final String BODY = "{\"name\":\"camel\"}";

    /** The requests that the server got: the method, the path with the query, and the Content-Type and body if any. */
    private final List<String> requests = new CopyOnWriteArrayList<>();
    private HttpServer localServer;
    private String baseUrl;

    @Override
    public void setupResources() throws Exception {
        localServer = ServerBootstrap.bootstrap()
                .setCanonicalHostName("localhost")
                .register("/orders", (request, response, context) -> response.setEntity(new StringEntity(record(request))))
                .register("/redirect/*", (request, response, context) -> {
                    record(request);
                    response.setCode(Integer.parseInt(request.getPath().substring("/redirect/".length())));
                    response.setHeader(HttpHeaders.LOCATION, "/orders");
                })
                // fails the first request, and answers the next ones
                .register("/unavailable", (request, response, context) -> {
                    response.setEntity(new StringEntity(record(request)));
                    if (requests.size() == 1) {
                        response.setCode(503);
                        response.setHeader(HttpHeaders.RETRY_AFTER, "0");
                    }
                })
                .register("/disconnect", this::disconnectFirst)
                .create();
        localServer.start();
        baseUrl = "http://localhost:" + localServer.getLocalPort();
    }

    @Override
    public void cleanupResources() {
        if (localServer != null) {
            localServer.stop();
        }
    }

    private void disconnectFirst(
            ClassicHttpRequest request, ClassicHttpResponse response,
            HttpContext context)
            throws IOException {
        response.setEntity(new StringEntity(record(request)));
        if (requests.size() == 1) {
            // closes the connection without a response
            throw new IOException("Disconnect");
        }
    }

    private String record(ClassicHttpRequest request) throws IOException {
        try {
            HttpEntity entity = request.getEntity();
            String body = entity != null ? EntityUtils.toString(entity) : "";
            String answer = request.getMethod() + " " + request.getRequestUri()
                            + (body.isEmpty() ? "" : " " + entity.getContentType() + " " + body);
            requests.add(answer);
            return answer;
        } catch (ParseException e) {
            throw new IOException(e);
        }
    }

    @Test
    public void testHttpMethodOption() {
        assertReply("QUERY /orders application/json " + BODY, send("/orders?httpMethod=QUERY", BODY, null));
        // the header does not override the option
        assertReply("QUERY /orders application/json " + BODY, send("/orders?httpMethod=QUERY", BODY, "POST"));
        assertReply("POST /orders application/json " + BODY, send("/orders?httpMethod=POST", BODY, "QUERY"));
        // a query string does not change the method, and the body is sent too
        assertReply("QUERY /orders?limit=1 application/json " + BODY,
                send("/orders?httpMethod=QUERY&limit=1", BODY, null));
        assertReply("QUERY /orders", send("/orders?httpMethod=QUERY", null, null));
    }

    @Test
    public void testHttpMethodHeader() {
        for (Object method : new Object[] {
                "QUERY", HttpMethods.QUERY, org.apache.camel.http.common.HttpMethods.QUERY }) {
            assertReply("QUERY /orders application/json " + BODY, send("/orders", BODY, method));
        }
        assertReply("QUERY /orders?limit=1 application/json " + BODY, send("/orders?limit=1", BODY, "QUERY"));
        // the header is ignored
        assertReply("POST /orders application/json " + BODY, send("/orders?skipControlHeaders=true", BODY, "QUERY"));
    }

    @Test
    public void testQueryIsNotTheDefault() {
        assertReply("POST /orders application/json " + BODY, send("/orders", BODY, null));
        assertReply("GET /orders", send("/orders", null, null));
        assertReply("GET /orders?limit=1", send("/orders?limit=1", BODY, null));
    }

    @Test
    public void testBodyTypes() {
        String expected = "QUERY /orders application/json " + BODY;
        byte[] bytes = BODY.getBytes(StandardCharsets.UTF_8);
        assertReply(expected, send("/orders?httpMethod=QUERY", bytes, null));
        assertReply(expected, send("/orders?httpMethod=QUERY", new ByteArrayInputStream(bytes), null));
    }

    @ParameterizedTest
    @ValueSource(ints = { 301, 302, 307, 308 })
    public void testRedirectRepeatsTheQuery(int code) {
        Exchange out = send("/redirect/" + code + "?httpMethod=QUERY&followRedirects=true", BODY, null);
        assertReply("QUERY /orders application/json " + BODY, out);
        assertEquals(2, requests.size());
    }

    @Test
    public void testRedirectSeeOtherIsAGet() {
        assertReply("GET /orders", send("/redirect/303?httpMethod=QUERY&followRedirects=true", BODY, null));
        assertEquals(2, requests.size());
    }

    @Test
    public void testRedirectIsNotFollowedByDefault() {
        assertFailure(307, send("/redirect/307?httpMethod=QUERY", BODY, null));
    }

    @Test
    public void testRetry() {
        assertReply("QUERY /unavailable application/json " + BODY, send("/unavailable?httpMethod=QUERY", BODY, null));
        assertEquals(2, requests.size());
        requests.clear();
        // a QUERY is idempotent, a POST is not
        assertReply("QUERY /disconnect application/json " + BODY, send("/disconnect?httpMethod=QUERY", BODY, null));
        assertEquals(2, requests.size());
        requests.clear();
        assertNotNull(send("/disconnect?httpMethod=POST", BODY, null).getException());
        assertEquals(1, requests.size());
    }

    @Test
    public void testStreamIsSentOnce() {
        assertFailure(307, send("/redirect/307?httpMethod=QUERY&followRedirects=true", stream(), null));
        assertFailure(503, send("/unavailable?httpMethod=QUERY", stream(), null));
        Exchange out = send("/disconnect?httpMethod=QUERY", stream(), null);
        assertNotNull(out.getException());
        assertEquals(List.of("QUERY /disconnect application/json " + BODY), requests);
    }

    private static ByteArrayInputStream stream() {
        return new ByteArrayInputStream(BODY.getBytes(StandardCharsets.UTF_8));
    }

    private Exchange send(String path, Object body, Object method) {
        return template.request(baseUrl + path, exchange -> {
            exchange.getIn().setBody(body);
            if (body != null) {
                exchange.getIn().setHeader(Exchange.CONTENT_TYPE, "application/json");
            }
            exchange.getIn().setHeader(Exchange.HTTP_METHOD, method);
        });
    }

    private static void assertReply(String expected, Exchange out) {
        assertNull(out.getException());
        assertEquals(expected, out.getMessage().getBody(String.class));
    }

    /**
     * The status is the result, after a single request.
     */
    private void assertFailure(int status, Exchange out) {
        assertEquals(status, out.getException(HttpOperationFailedException.class).getStatusCode());
        assertEquals(1, requests.size());
        requests.clear();
    }
}
