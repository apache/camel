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

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;

import org.apache.camel.FailedToStartRouteException;
import org.apache.camel.builder.RouteBuilder;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

public class ServletHttpMethodRestrictTest extends ServletCamelRouterTestSupport {

    @Test
    public void testMethodNameThatIsPartOfAllowedMethodIsNotAllowed() throws Exception {
        assertEquals(405, send("OST", "/list"));
        assertEquals(405, send("ET", "/list"));
    }

    @Test
    public void testAllowedMethodsWithSpaces() throws Exception {
        assertEquals(200, send("GET", "/list"));
        assertEquals(200, send("POST", "/list"));
        assertEquals(405, send("PUT", "/list"));
    }

    @Test
    public void testAllowedMethodInLowerCase() throws Exception {
        assertEquals(200, send("POST", "/lower"));
        assertEquals(405, send("GET", "/lower"));
    }

    @Test
    public void testAllAllowsAllMethods() throws Exception {
        assertEquals(200, send("DELETE", "/all"));
        assertEquals(200, send("PATCH", "/all"));
    }

    @Test
    public void testBlankValueFailsToStart() {
        Exception e = assertThrows(Exception.class, () -> context.addRoutes(new RouteBuilder() {
            @Override
            public void configure() {
                from("servlet:/blank?httpMethodRestrict=,").setBody(constant("Bye"));
            }
        }));
        assertInstanceOf(FailedToStartRouteException.class, e);
        Throwable cause = e;
        while (cause.getCause() != null) {
            cause = cause.getCause();
        }
        assertInstanceOf(IllegalArgumentException.class, cause);
        assertTrue(cause.getMessage().contains("all"), cause.getMessage());
    }

    private int send(String method, String path) throws Exception {
        try (HttpClient client = HttpClient.newBuilder().version(HttpClient.Version.HTTP_1_1).build()) {
            HttpRequest request = HttpRequest.newBuilder(URI.create(contextUrl + "/services" + path))
                    .method(method, HttpRequest.BodyPublishers.ofString("Hello"))
                    .build();
            return client.send(request, HttpResponse.BodyHandlers.discarding()).statusCode();
        }
    }

    @Override
    protected RouteBuilder createRouteBuilder() {
        return new RouteBuilder() {
            @Override
            public void configure() {
                from("servlet:/list?httpMethodRestrict=GET, POST").setBody(constant("list"));
                from("servlet:/lower?httpMethodRestrict=post").setBody(constant("lower"));
                from("servlet:/all?httpMethodRestrict=all").setBody(constant("all"));
            }
        };
    }
}
