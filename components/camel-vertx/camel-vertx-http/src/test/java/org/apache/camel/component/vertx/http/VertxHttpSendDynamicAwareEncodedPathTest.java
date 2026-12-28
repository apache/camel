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
package org.apache.camel.component.vertx.http;

import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.Map;

import com.sun.net.httpserver.HttpServer;
import org.apache.camel.RoutesBuilder;
import org.apache.camel.builder.RouteBuilder;
import org.apache.camel.test.junit6.CamelTestSupport;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

/**
 * Each optimised toD of this test keeps a percent-encoded character of its path, such as %2F, in the request. The
 * server of this test answers with the method and the target of the request line.
 */
class VertxHttpSendDynamicAwareEncodedPathTest extends CamelTestSupport {

    private HttpServer server;

    @Override
    public void setupResources() throws Exception {
        server = HttpServer.create(new InetSocketAddress("localhost", 0), 0);
        server.createContext("/", ex -> {
            ex.getRequestBody().readAllBytes();
            String line = ex.getRequestMethod() + " " + ex.getRequestURI();
            byte[] answer = line.getBytes(StandardCharsets.UTF_8);
            ex.sendResponseHeaders(200, answer.length);
            ex.getResponseBody().write(answer);
            ex.close();
        });
        server.start();
    }

    @Override
    public void cleanupResources() {
        if (server != null) {
            server.stop(0);
        }
    }

    @Test
    void anEncodedSlashStaysEncoded() {
        assertEquals("GET /repos/camel%2Fcore/files", request(null, "camel%2Fcore"));
    }

    @Test
    void anEncodedQuestionMarkAndAnEncodedHashStayEncoded() {
        assertEquals("GET /repos/a%3Fb%23c/files", request(null, "a%3Fb%23c"));
    }

    @Test
    void anEncodedPercentSignStaysEncoded() {
        assertEquals("GET /repos/camel%252Fcore/files", request(null, "camel%252Fcore"));
    }

    @Test
    void aSpaceIsEncoded() {
        assertEquals("GET /repos/camel%20core/files", request(null, "camel core"));
    }

    @Test
    void theMethodIsPostForABodyAndAnEncodedQuestionMark() {
        assertEquals("POST /repos/a%3Fb/files", request("data", "a%3Fb"));
    }

    @Test
    void anEncodedQuestionMarkStaysEncodedWithAQuery() {
        Map<String, Object> headers = Map.of("project", "a%3Fb", "ref", "main");
        assertEquals("GET /repos/a%3Fb/files?ref=main",
                template.requestBodyAndHeaders("direct:ref", null, headers, String.class));
    }

    private String request(Object body, String project) {
        return template.requestBodyAndHeader("direct:files", body, "project", project, String.class);
    }

    @Override
    protected RoutesBuilder createRouteBuilder() {
        return new RouteBuilder() {
            @Override
            public void configure() {
                from("direct:files")
                        .toD("vertx-http:http://localhost:" + server.getAddress().getPort()
                             + "/repos/${header.project}/files");

                from("direct:ref")
                        .toD("vertx-http:http://localhost:" + server.getAddress().getPort()
                             + "/repos/${header.project}/files?ref=${header.ref}");
            }
        };
    }
}
