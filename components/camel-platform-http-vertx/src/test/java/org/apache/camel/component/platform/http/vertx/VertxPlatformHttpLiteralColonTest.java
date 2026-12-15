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
import java.util.List;

import io.vertx.ext.web.Route;
import org.apache.camel.CamelContext;
import org.apache.camel.builder.RouteBuilder;
import org.apache.camel.test.AvailablePortFinder;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.RegisterExtension;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * A colon in a path that is not part of a {param} is literal, as in the custom methods of Google style APIs
 * (/tasks/{id}:cancel), and is not read as a Vert.x :param.
 */
public class VertxPlatformHttpLiteralColonTest {

    @RegisterExtension
    AvailablePortFinder.Port port = AvailablePortFinder.find();

    private CamelContext context;

    @BeforeEach
    void start() throws Exception {
        context = VertxPlatformHttpEngineTest.createCamelContext(port.getPort());
        context.addRoutes(new RouteBuilder() {
            @Override
            public void configure() {
                from("platform-http:/message:send?httpMethodRestrict=POST").setBody(constant("send"));
                from("platform-http:/message:stream?httpMethodRestrict=POST").setBody(constant("stream"));
                from("platform-http:/tasks/{id}?httpMethodRestrict=GET").setBody(simple("get ${header.id}"));
                from("platform-http:/tasks/{id}:cancel?httpMethodRestrict=POST").setBody(simple("cancel ${header.id}"));
                from("platform-http:/tasks/{id}:subscribe?httpMethodRestrict=POST")
                        .setBody(simple("subscribe ${header.id}"));
                from("platform-http:/files:list?matchOnUriPrefix=true").setBody(constant("files"));
                from("platform-http:/vx/:bar").setBody(simple("vx ${header.bar}"));
                from("platform-http:/mixed/:id:archive").setBody(simple("archive ${header.id}"));
                from("platform-http:/typed/:n::integer").setBody(simple("typed ${header.n}"));
                from("platform-http:/camel-typed/{n}::integer").setBody(simple("camel-typed ${header.n}"));
            }
        });
        context.start();
    }

    @AfterEach
    void stop() {
        context.stop();
    }

    @Test
    void eachColonPathReachesItsOwnRoute() throws Exception {
        assertResponse("POST", "/message:send", 200, "send");
        assertResponse("POST", "/message:stream", 200, "stream");
        assertResponse("GET", "/tasks/t1", 200, "get t1");
        assertResponse("POST", "/tasks/t1:cancel", 200, "cancel t1");
        assertResponse("POST", "/tasks/t1:subscribe", 200, "subscribe t1");
    }

    @Test
    void colonIsNotAParameter() throws Exception {
        assertResponse("POST", "/messageXYZ", 404, null);
        assertResponse("POST", "/message:other", 404, null);
        // only the route of /tasks/{id} matches these
        assertResponse("GET", "/tasks/t1cancel", 200, "get t1cancel");
        assertResponse("GET", "/tasks/t1:other", 200, "get t1:other");
        assertResponse("POST", "/tasks/t1:other", 405, null);
    }

    @Test
    void trailingSlashAndPrefixMatchAsForOtherPaths() throws Exception {
        assertResponse("POST", "/tasks/t1:cancel/", 200, "cancel t1");
        assertResponse("GET", "/files:list", 200, "files");
        assertResponse("GET", "/files:list/a/b", 200, "files");
    }

    @Test
    void parameterValueIsDecoded() throws Exception {
        assertResponse("POST", "/tasks/a%3Ab:cancel", 200, "cancel a:b");
    }

    @Test
    void percentEncodedColonIsNotALiteralColon() throws Exception {
        assertResponse("POST", "/message%3Asend", 404, null);
        // the route of /tasks/{id} matches, for a task id t1:cancel
        assertResponse("POST", "/tasks/t1%3Acancel", 405, null);
    }

    @Test
    void vertxParameterAtSegmentStartIsAParameter() throws Exception {
        assertResponse("GET", "/vx/abc", 200, "vx abc");
        assertResponse("GET", "/mixed/a1:archive", 200, "archive a1");
        assertResponse("GET", "/mixed/a1archive", 404, null);
        assertResponse("GET", "/typed/4", 200, "typed 4");
        assertResponse("GET", "/typed/x", 404, null);
        assertResponse("GET", "/camel-typed/4", 200, "camel-typed 4");
        assertResponse("GET", "/camel-typed/x", 404, null);
    }

    @Test
    void typedParameterWithLiteralColonFails() {
        assertStartFails("/typed/:n::integer:double", ":n::integer");
        assertStartFails("/typed/{n}::integer:double", "{n}::integer");
    }

    @Test
    void parameterNameUsedTwiceWithLiteralColonFails() {
        assertStartFails("/twice/{id}/{id}:cancel", "id cannot be used more than once");
    }

    private void assertStartFails(String path, String messagePart) {
        Exception e = assertThrows(Exception.class, () -> context.addRoutes(new RouteBuilder() {
            @Override
            public void configure() {
                from("platform-http:" + path).setBody(constant("failed"));
            }
        }), path);
        Throwable cause = e;
        while (cause.getCause() != null) {
            cause = cause.getCause();
        }
        assertInstanceOf(IllegalArgumentException.class, cause, path);
        assertTrue(cause.getMessage().contains(messagePart), cause.getMessage());
    }

    @Test
    void routeNamesAreReadablePaths() {
        List<String> names = VertxPlatformHttpRouter
                .lookup(context, VertxPlatformHttpRouter.getRouterNameFromPort(port.getPort()))
                .getRoutes().stream().map(Route::getName).toList();
        assertTrue(names.contains("/message:send"), names.toString());
        assertTrue(names.contains("/tasks/:id:cancel"), names.toString());
        assertTrue(names.contains("/files:list"), names.toString());
        assertTrue(names.contains("/mixed/:id:archive"), names.toString());
    }

    private void assertResponse(String method, String path, int status, String body) throws Exception {
        try (HttpClient client = HttpClient.newBuilder().version(HttpClient.Version.HTTP_1_1).build()) {
            HttpRequest request = HttpRequest.newBuilder(URI.create("http://localhost:" + port.getPort() + path))
                    .method(method, HttpRequest.BodyPublishers.noBody())
                    .build();
            HttpResponse<String> response = client.send(request, HttpResponse.BodyHandlers.ofString());
            assertEquals(status, response.statusCode(), method + " " + path);
            if (body != null) {
                assertEquals(body, response.body(), method + " " + path);
            }
        }
    }
}
