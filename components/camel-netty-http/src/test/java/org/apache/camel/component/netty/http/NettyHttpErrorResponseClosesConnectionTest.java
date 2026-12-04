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
package org.apache.camel.component.netty.http;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpRequest.BodyPublishers;
import java.net.http.HttpResponse;
import java.net.http.HttpResponse.BodyHandlers;
import java.time.Duration;

import org.apache.camel.builder.RouteBuilder;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;

/**
 * The server closes the channel after it has sent an error response itself, so the response must tell the client that
 * the connection is closed. Otherwise a keep-alive client, such as the Camel producer, keeps the channel in a pool and
 * the next request randomly fails on the closed channel.
 */
class NettyHttpErrorResponseClosesConnectionTest extends BaseNettyTestSupport {

    private HttpResponse<String> send(String method, String path) throws Exception {
        HttpRequest request = HttpRequest.newBuilder(URI.create("http://localhost:" + getPort() + path))
                .method(method, BodyPublishers.noBody())
                .timeout(Duration.ofSeconds(30))
                .build();
        try (HttpClient client = HttpClient.newHttpClient()) {
            return client.send(request, BodyHandlers.ofString());
        }
    }

    private void assertClosesConnection(int expectedStatus, HttpResponse<String> response) {
        assertEquals(expectedStatus, response.statusCode());
        assertEquals("close", response.headers().firstValue("Connection").orElse(null));
    }

    @Test
    void testNotFound() throws Exception {
        assertClosesConnection(404, send("GET", "/nowhere"));
    }

    @Test
    void testMethodNotAllowedWhenNoConsumerMatchesTheMethod() throws Exception {
        assertClosesConnection(405, send("POST", "/getonly"));
    }

    @Test
    void testMethodNotAllowedForTrace() throws Exception {
        assertClosesConnection(405, send("TRACE", "/any"));
    }

    @Test
    void testOptions() throws Exception {
        HttpResponse<String> response = send("OPTIONS", "/any");
        assertNotNull(response.headers().firstValue("Allow").orElse(null));
        assertClosesConnection(200, response);
    }

    @Test
    void testServiceUnavailableWhenConsumerIsSuspended() throws Exception {
        NettyHttpConsumer consumer = (NettyHttpConsumer) context.getRoute("any").getConsumer();
        consumer.suspend();

        assertClosesConnection(503, send("GET", "/any"));
    }

    @Override
    protected RouteBuilder createRouteBuilder() {
        return new RouteBuilder() {
            @Override
            public void configure() {
                from("netty-http:http://0.0.0.0:{{port}}/any").routeId("any")
                        .transform().constant("Any OK");

                from("netty-http:http://0.0.0.0:{{port}}/getonly?httpMethodRestrict=GET")
                        .transform().constant("Get OK");
            }
        };
    }
}
