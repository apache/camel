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

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;

import org.apache.camel.CamelContext;
import org.apache.camel.builder.RouteBuilder;
import org.apache.camel.test.AvailablePortFinder;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.RegisterExtension;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

public class VertxPlatformHttpMethodRestrictTest {

    @RegisterExtension
    AvailablePortFinder.Port port = AvailablePortFinder.find();

    @Test
    void methodNamesAreComparedAsWholeNames() throws Exception {
        final CamelContext context = VertxPlatformHttpEngineTest.createCamelContext(c -> c.setBindPort(port.getPort()));
        try {
            context.addRoutes(new RouteBuilder() {
                @Override
                public void configure() {
                    from("platform-http:/list?httpMethodRestrict=get, POST").setBody(constant("list"));
                    from("platform-http:/all?httpMethodRestrict=all").setBody(constant("all"));
                }
            });
            context.start();

            assertEquals(200, send("GET", "/list"));
            assertEquals(200, send("POST", "/list"));
            assertEquals(405, send("PUT", "/list"));
            assertEquals(405, send("OST", "/list"));

            assertEquals(200, send("DELETE", "/all"));
            assertEquals(200, send("PATCH", "/all"));
        } finally {
            context.stop();
        }
    }

    @Test
    void blankValueFailsToStart() throws Exception {
        final CamelContext context = VertxPlatformHttpEngineTest.createCamelContext(c -> c.setBindPort(port.getPort()));
        try {
            context.addRoutes(new RouteBuilder() {
                @Override
                public void configure() {
                    from("platform-http:/blank?httpMethodRestrict=,").setBody(constant("blank"));
                }
            });
            Exception e = assertThrows(Exception.class, context::start);
            Throwable cause = e;
            while (cause.getCause() != null) {
                cause = cause.getCause();
            }
            assertInstanceOf(IllegalArgumentException.class, cause);
            assertTrue(cause.getMessage().contains("all"), cause.getMessage());
        } finally {
            context.stop();
        }
    }

    private int send(String method, String path) throws Exception {
        // HttpClient is not AutoCloseable on Java 17
        HttpClient client = HttpClient.newBuilder().version(HttpClient.Version.HTTP_1_1).build();
        HttpRequest request = HttpRequest.newBuilder(URI.create("http://localhost:" + port.getPort() + path))
                .method(method, HttpRequest.BodyPublishers.ofString("Hello"))
                .build();
        return client.send(request, HttpResponse.BodyHandlers.discarding()).statusCode();
    }
}
