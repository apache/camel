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
package org.apache.camel.component.platform.http.vertx;

import java.io.ByteArrayInputStream;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpRequest.BodyPublisher;
import java.net.http.HttpRequest.BodyPublishers;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;

import org.apache.camel.CamelContext;
import org.apache.camel.builder.RouteBuilder;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.params.provider.ValueSource;

import static org.junit.jupiter.api.Assertions.assertEquals;

/**
 * The QUERY method (RFC 10008): a safe and idempotent request with a body.
 */
public class VertxPlatformHttpQueryMethodTest {

    private static final String JSON = "application/json";
    private static final String FORM = "application/x-www-form-urlencoded";
    private static final String QUERY = "{\"name\":\"camel\"}";

    private CamelContext context;
    private int port;

    @BeforeEach
    void setUp() throws Exception {
        context = VertxPlatformHttpEngineTest.createCamelContext();
    }

    @AfterEach
    void tearDown() {
        context.stop();
    }

    @ParameterizedTest
    @ValueSource(strings = { "/any", "/all", "/query", "/list", "/nine", "/streaming" })
    void jsonBodyIsTheMessageBody(String path) throws Exception {
        start();
        String expected = "QUERY " + JSON + " " + QUERY;
        assertResponse(200, expected, send("QUERY", path, JSON, BodyPublishers.ofString(QUERY)));
        assertResponse(200, expected, send("QUERY", path, JSON, chunked(QUERY)));
    }

    /**
     * Vert.x decodes the form of a POST, PUT, PATCH or DELETE only, and fails any other request with a form.
     */
    @ParameterizedTest
    @EnumSource(value = HttpClient.Version.class, names = { "HTTP_1_1", "HTTP_2" })
    void formBodyIsNotSupported(HttpClient.Version version) throws Exception {
        start();
        String multipart = "--b\r\nContent-Disposition: form-data; name=\"name\"\r\n\r\ncamel\r\n--b--\r\n";
        for (String path : new String[] { "/any", "/query", "/streaming" }) {
            assertEquals(500, send(version, "QUERY", path, FORM, BodyPublishers.ofString("name=camel")).statusCode(), path);
            assertEquals(500, send(version, "QUERY", path, "multipart/form-data; boundary=b",
                    BodyPublishers.ofString(multipart)).statusCode(), path);
        }
    }

    @Test
    void consumesIsCheckedForAQuery() throws Exception {
        start();
        assertEquals(200, send("QUERY", "/json", JSON, BodyPublishers.ofString(QUERY)).statusCode());
        assertEquals(415, send("QUERY", "/json", "text/plain", BodyPublishers.ofString(QUERY)).statusCode());
        for (String path : new String[] { "/json", "/json-streaming" }) {
            assertEquals(415, send("QUERY", path, FORM, BodyPublishers.ofString("name=camel")).statusCode(), path);
        }
        // RFC 10008: a request without a Content-Type must fail
        assertEquals(415, send("QUERY", "/json", null, BodyPublishers.ofString(QUERY)).statusCode());
    }

    @Test
    void routeCanSetAcceptQuery() throws Exception {
        start();
        HttpResponse<String> response = send("QUERY", "/orders", JSON, BodyPublishers.ofString(QUERY));
        assertResponse(200, "[]", response);
        assertEquals(JSON, response.headers().firstValue("Accept-Query").orElse(null));
    }

    @Test
    void restrictedRoutesDoNotAcceptOtherMethods() throws Exception {
        start();
        for (String path : new String[] { "/get", "/get-post" }) {
            assertEquals(405, send("QUERY", path, JSON, BodyPublishers.ofString(QUERY)).statusCode(), path);
            assertEquals(405, send("QUERY", path, FORM, BodyPublishers.ofString("name=camel")).statusCode(), path);
        }
        for (String method : new String[] { "GET", "POST", "PUT", "OPTIONS" }) {
            assertEquals(405, send(method, "/query", JSON, BodyPublishers.ofString(QUERY)).statusCode(), method);
        }
    }

    @ParameterizedTest
    @EnumSource(value = HttpClient.Version.class, names = { "HTTP_1_1", "HTTP_2" })
    void httpVersions(HttpClient.Version version) throws Exception {
        start();
        assertResponse(200, "QUERY " + JSON + " " + QUERY,
                send(version, "QUERY", "/query", JSON, BodyPublishers.ofString(QUERY)));
    }

    @Test
    void corsDefaultsOfTheRestConfigurationDoNotAllowQuery() throws Exception {
        context.addRoutes(new RouteBuilder() {
            @Override
            public void configure() {
                restConfiguration().component("platform-http").enableCORS(true);
                rest("/rest").get().to("direct:rest");
                from("direct:rest").setBody(constant("rest"));
            }
        });
        start();
        for (String method : new String[] { "GET", "OPTIONS" }) {
            HttpResponse<String> response = send(method, "/rest", null, BodyPublishers.noBody());
            // an OPTIONS request without a Content-Length, which the client of JDK 27 sends, is answered with a 204
            assertEquals(2, response.statusCode() / 100);
            assertEquals("GET, HEAD, POST, PUT, DELETE, TRACE, OPTIONS, CONNECT, PATCH",
                    response.headers().firstValue("Access-Control-Allow-Methods").orElse(null));
        }
        assertEquals(405, send("QUERY", "/rest", JSON, BodyPublishers.ofString(QUERY)).statusCode());
    }

    private void start() throws Exception {
        context.addRoutes(new RouteBuilder() {
            @Override
            public void configure() {
                for (String uri : new String[] {
                        "/any", "/all?httpMethodRestrict=all", "/query?httpMethodRestrict=query",
                        "/list?httpMethodRestrict=GET, QUERY", "/get?httpMethodRestrict=GET",
                        "/get-post?httpMethodRestrict=GET,POST",
                        "/nine?httpMethodRestrict=GET,HEAD,POST,PUT,DELETE,TRACE,OPTIONS,CONNECT,PATCH",
                        "/streaming?useStreaming=true", "/json?consumes=application/json",
                        "/json-streaming?consumes=application/json&useStreaming=true" }) {
                    from("platform-http:" + uri)
                            .setBody(simple("${header.CamelHttpMethod} ${header.Content-Type} ${body}"));
                }
                from("platform-http:/orders?httpMethodRestrict=QUERY&consumes=application/json")
                        .setBody(constant("[]"))
                        .setHeader("Accept-Query", constant(JSON));
            }
        });
        context.start();
        port = context.hasService(VertxPlatformHttpServer.class).getPort();
    }

    private static BodyPublisher chunked(String body) {
        return BodyPublishers.ofInputStream(() -> new ByteArrayInputStream(body.getBytes(StandardCharsets.UTF_8)));
    }

    private static void assertResponse(int status, String body, HttpResponse<String> response) {
        assertEquals(status, response.statusCode());
        assertEquals(body, response.body());
    }

    private HttpResponse<String> send(String method, String path, String contentType, BodyPublisher body) throws Exception {
        return send(HttpClient.Version.HTTP_1_1, method, path, contentType, body);
    }

    private HttpResponse<String> send(
            HttpClient.Version version, String method, String path, String contentType, BodyPublisher body)
            throws Exception {
        HttpRequest.Builder request = HttpRequest.newBuilder(URI.create("http://localhost:" + port + path))
                .timeout(Duration.ofSeconds(10))
                .method(method, body);
        if (contentType != null) {
            request.header("Content-Type", contentType);
        }
        try (HttpClient client = HttpClient.newBuilder().version(version).build()) {
            if (version == HttpClient.Version.HTTP_2) {
                // the first request is the upgrade from HTTP/1.1
                client.send(HttpRequest.newBuilder(URI.create("http://localhost:" + port + "/upgrade")).build(),
                        HttpResponse.BodyHandlers.discarding());
            }
            HttpResponse<String> response = client.send(request.build(), HttpResponse.BodyHandlers.ofString());
            assertEquals(version, response.version());
            return response;
        }
    }
}
