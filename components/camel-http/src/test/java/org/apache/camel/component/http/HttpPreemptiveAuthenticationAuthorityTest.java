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

import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;

import org.apache.camel.Exchange;
import org.apache.hc.core5.http.Header;
import org.apache.hc.core5.http.HttpHeaders;
import org.apache.hc.core5.http.HttpStatus;
import org.apache.hc.core5.http.impl.bootstrap.HttpServer;
import org.apache.hc.core5.http.impl.bootstrap.ServerBootstrap;
import org.apache.hc.core5.http.io.HttpRequestHandler;
import org.apache.hc.core5.http.io.entity.StringEntity;
import org.apache.hc.core5.io.CloseMode;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

/**
 * With {@code authenticationPreemptive=true} the credentials of the endpoint are sent with the first request only to
 * the scheme, host and port of the endpoint URI (or to {@code authHost} when set), the same scope as when the server
 * asks for them. A request that the {@code CamelHttpUri} header sends to another host or port goes without credentials.
 */
public class HttpPreemptiveAuthenticationAuthorityTest extends BaseHttpTest {

    private static final String BASIC_U_P = "Basic dTpw";
    private static final String TOKEN = "abc";

    private final List<String> seenByServer = new CopyOnWriteArrayList<>();
    private final List<String> seenByOtherServer = new CopyOnWriteArrayList<>();
    private final List<String> seenByOtherPortServer = new CopyOnWriteArrayList<>();

    private HttpServer localServer;
    private HttpServer otherServer;
    private HttpServer otherPortServer;

    @Override
    public void setupResources() throws Exception {
        // the endpoints address this server as localhost
        localServer = ServerBootstrap.bootstrap()
                .setCanonicalHostName("localhost")
                .register("/secure", recordAuthorization(seenByServer))
                .create();
        localServer.start();

        // the header addresses this server as 127.0.0.1 (another host)
        otherServer = ServerBootstrap.bootstrap()
                .setCanonicalHostName("127.0.0.1")
                .register("/secure", recordAuthorization(seenByOtherServer))
                .create();
        otherServer.start();

        // the header addresses this server as localhost (the same host on another port)
        otherPortServer = ServerBootstrap.bootstrap()
                .setCanonicalHostName("localhost")
                .register("/secure", recordAuthorization(seenByOtherPortServer))
                .create();
        otherPortServer.start();
    }

    @Override
    public void cleanupResources() throws Exception {
        // close without waiting for the open (keep-alive) connections
        for (HttpServer server : new HttpServer[] { localServer, otherServer, otherPortServer }) {
            if (server != null) {
                server.close(CloseMode.IMMEDIATE);
            }
        }
    }

    private static HttpRequestHandler recordAuthorization(List<String> seen) {
        return (request, response, context) -> {
            Header auth = request.getFirstHeader(HttpHeaders.AUTHORIZATION);
            seen.add(auth == null ? "<none>" : auth.getValue());
            if (auth != null) {
                response.setCode(HttpStatus.SC_OK);
                response.setEntity(new StringEntity("ok"));
            } else {
                response.setCode(HttpStatus.SC_UNAUTHORIZED);
                response.setHeader(HttpHeaders.WWW_AUTHENTICATE, "Basic realm=\"camel\"");
            }
        };
    }

    private String endpoint(String options) {
        return "http://localhost:" + localServer.getLocalPort() + "/secure?throwExceptionOnFailure=false"
               + "&authenticationPreemptive=true&" + options;
    }

    private Exchange requestWithHttpUri(String endpointUri, String httpUri) {
        return template.request(endpointUri, exchange -> exchange.getMessage().setHeader(Exchange.HTTP_URI, httpUri));
    }

    @Test
    public void preemptiveBasicCredentialsAreSentToTheEndpointHost() {
        Exchange out = template.request(endpoint("authUsername=u&authPassword=p"), exchange -> {
        });

        assertNull(out.getException());
        assertEquals(200, out.getMessage().getHeader(Exchange.HTTP_RESPONSE_CODE));
        assertEquals(List.of(BASIC_U_P), seenByServer);
    }

    @Test
    public void preemptiveBasicCredentialsAreNotSentToAnotherHostFromHttpUriHeader() {
        Exchange out = requestWithHttpUri(endpoint("authUsername=u&authPassword=p"),
                "http://127.0.0.1:" + otherServer.getLocalPort() + "/secure");

        assertNull(out.getException());
        assertEquals(401, out.getMessage().getHeader(Exchange.HTTP_RESPONSE_CODE));
        assertEquals(List.of("<none>"), seenByOtherServer);
        assertEquals(List.of(), seenByServer);
    }

    @Test
    public void preemptiveBearerTokenIsNotSentToAnotherHostFromHttpUriHeader() {
        Exchange out = requestWithHttpUri(endpoint("authMethod=Bearer&authBearerToken=" + TOKEN),
                "http://127.0.0.1:" + otherServer.getLocalPort() + "/secure");

        assertNull(out.getException());
        assertEquals(401, out.getMessage().getHeader(Exchange.HTTP_RESPONSE_CODE));
        assertEquals(List.of("<none>"), seenByOtherServer);
    }

    @Test
    public void preemptiveCredentialsAreNotSentToAnotherPortOfTheSameHost() {
        Exchange out = requestWithHttpUri(endpoint("authUsername=u&authPassword=p"),
                "http://localhost:" + otherPortServer.getLocalPort() + "/secure");

        assertNull(out.getException());
        assertEquals(401, out.getMessage().getHeader(Exchange.HTTP_RESPONSE_CODE));
        assertEquals(List.of("<none>"), seenByOtherPortServer);
    }

    @Test
    public void preemptiveCredentialsFollowAuthHostWhenSet() {
        Exchange out = requestWithHttpUri(endpoint("authUsername=u&authPassword=p&authHost=127.0.0.1"),
                "http://127.0.0.1:" + otherServer.getLocalPort() + "/secure");

        assertNull(out.getException());
        assertEquals(200, out.getMessage().getHeader(Exchange.HTTP_RESPONSE_CODE));
        assertEquals(List.of(BASIC_U_P), seenByOtherServer);
    }

    @Test
    public void preemptiveCredentialsWorkForEndpointConfiguredWithSetters() {
        HttpEndpoint endpoint = context.getEndpoint(endpoint("authMethod=Basic"), HttpEndpoint.class);
        endpoint.setAuthUsername("u");
        endpoint.setAuthPassword("p");

        Exchange out = template.request(endpoint, exchange -> {
        });

        assertNull(out.getException());
        assertEquals(200, out.getMessage().getHeader(Exchange.HTTP_RESPONSE_CODE));
        assertEquals(List.of(BASIC_U_P), seenByServer);
    }
}
