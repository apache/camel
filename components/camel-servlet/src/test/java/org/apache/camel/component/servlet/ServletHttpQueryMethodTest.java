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
package org.apache.camel.component.servlet;

import java.io.ByteArrayInputStream;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpRequest.BodyPublisher;
import java.net.http.HttpRequest.BodyPublishers;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;

import io.undertow.servlet.Servlets;
import io.undertow.servlet.api.DeploymentInfo;
import org.apache.camel.builder.RouteBuilder;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import static org.junit.jupiter.api.Assertions.assertEquals;

/**
 * The QUERY method (RFC 10008): a safe and idempotent request with a body.
 */
public class ServletHttpQueryMethodTest extends ServletCamelRouterTestSupport {

    private static final String QUERY = "{\"name\":\"camel\"}";
    // the registry of the servlets is shared by all tests of the JVM
    private static final String SERVLET_NAME = "ServletHttpQueryMethodTest";

    @ParameterizedTest
    @ValueSource(strings = { "/any", "/query", "/list", "/stream" })
    public void testBodyIsTheMessageBody(String path) throws Exception {
        String json = "QUERY application/json " + QUERY;
        assertResponse(200, json, send("QUERY", path, "application/json", BodyPublishers.ofString(QUERY)));
        assertResponse(200, json, send("QUERY", path, "application/json", chunked(QUERY)));

        // only the fields of the form of a POST are mapped to headers
        String form = "QUERY application/x-www-form-urlencoded name=camel&tag=a%20b";
        assertResponse(200, form, send("QUERY", path, "application/x-www-form-urlencoded",
                BodyPublishers.ofString("name=camel&tag=a%20b")));
        assertResponse(200, form, send("QUERY", path, "application/x-www-form-urlencoded", chunked("name=camel&tag=a%20b")));
    }

    @Test
    public void testMethodNotAllowed() throws Exception {
        assertEquals(405, send("QUERY", "/get", "application/json", BodyPublishers.ofString(QUERY)).statusCode());
        assertEquals(405, send("GET", "/query", null, BodyPublishers.noBody()).statusCode());
        assertEquals(405, send("POST", "/query", "application/json", BodyPublishers.ofString(QUERY)).statusCode());
        assertEquals(404, send("QUERY", "/unknown", "application/json", BodyPublishers.ofString(QUERY)).statusCode());
    }

    @Test
    public void testAllowOfOptionsDoesNotListQuery() throws Exception {
        assertAllow("GET,HEAD,POST,PUT,DELETE,TRACE,OPTIONS,CONNECT,PATCH", "/any");
        assertAllow("GET,OPTIONS", "/get");
        assertAllow("OPTIONS", "/query-options");
    }

    private void assertAllow(String expected, String path) throws Exception {
        HttpResponse<String> response = send("OPTIONS", path, null, BodyPublishers.noBody());
        assertEquals(200, response.statusCode());
        assertEquals(expected, response.headers().firstValue("Allow").orElse(null));
    }

    private static BodyPublisher chunked(String body) {
        return BodyPublishers.ofInputStream(() -> new ByteArrayInputStream(body.getBytes(StandardCharsets.UTF_8)));
    }

    private static void assertResponse(int status, String body, HttpResponse<String> response) {
        assertEquals(status, response.statusCode());
        assertEquals(body, response.body());
    }

    private HttpResponse<String> send(String method, String path, String contentType, BodyPublisher body) throws Exception {
        HttpRequest.Builder request = HttpRequest.newBuilder(URI.create(contextUrl + "/services" + path)).method(method, body);
        if (contentType != null) {
            request.header("Content-Type", contentType);
        }
        try (HttpClient client = HttpClient.newBuilder().version(HttpClient.Version.HTTP_1_1).build()) {
            return client.send(request.build(), HttpResponse.BodyHandlers.ofString());
        }
    }

    @Override
    protected DeploymentInfo getDeploymentInfo() {
        return Servlets.deployment()
                .setClassLoader(getClass().getClassLoader())
                .setContextPath(CONTEXT)
                .setDeploymentName(getClass().getName())
                .addServlet(Servlets.servlet(SERVLET_NAME, CamelHttpTransportServlet.class).addMapping("/services/*"));
    }

    @Override
    protected RouteBuilder createRouteBuilder() {
        return new RouteBuilder() {
            @Override
            public void configure() {
                getContext().getComponent("servlet", ServletComponent.class).setServletName(SERVLET_NAME);
                for (String uri : new String[] {
                        "/any", "/query?httpMethodRestrict=QUERY", "/list?httpMethodRestrict=GET, query",
                        "/stream?httpMethodRestrict=QUERY&disableStreamCache=true", "/get?httpMethodRestrict=GET,OPTIONS",
                        "/query-options?httpMethodRestrict=QUERY,OPTIONS" }) {
                    from("servlet:" + uri)
                            .setBody(simple("${header.CamelHttpMethod} ${header.Content-Type} ${body}${header.name}"));
                }
            }
        };
    }
}
