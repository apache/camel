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

import java.util.Map;

import org.apache.camel.RoutesBuilder;
import org.apache.camel.builder.RouteBuilder;
import org.apache.hc.core5.http.impl.bootstrap.HttpServer;
import org.apache.hc.core5.http.impl.bootstrap.ServerBootstrap;
import org.apache.hc.core5.http.io.entity.StringEntity;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

/**
 * Each optimised toD of this test keeps a percent-encoded character of its path, such as %2F, in the request. The
 * server of this test answers with the request target, as it got it.
 */
public class HttpSendDynamicAwareEncodedPathTest extends BaseHttpTest {

    private HttpServer localServer;

    @Override
    public void setupResources() throws Exception {
        localServer = ServerBootstrap.bootstrap()
                .setCanonicalHostName("localhost").setHttpProcessor(getBasicHttpProcessor())
                .setConnectionReuseStrategy(getConnectionReuseStrategy()).setResponseFactory(getHttpResponseFactory())
                .setSslContext(getSSLContext())
                .register("/*", (request, response, context) -> response.setEntity(new StringEntity(request.getRequestUri())))
                .create();
        localServer.start();
    }

    @Override
    public void cleanupResources() {
        if (localServer != null) {
            localServer.stop();
        }
    }

    @Override
    protected RoutesBuilder createRouteBuilder() {
        return new RouteBuilder() {
            @Override
            public void configure() {
                from("direct:files")
                        .toD("http:localhost:" + localServer.getLocalPort() + "/repos/${header.project}/files");

                from("direct:ref")
                        .toD("http:localhost:" + localServer.getLocalPort()
                             + "/repos/${header.project}/files?ref=${header.ref}");
            }
        };
    }

    @Test
    public void testAnEncodedSlashStaysEncoded() {
        assertEquals("/repos/camel%2Fcore/files", requestPath("camel%2Fcore"));
    }

    @Test
    public void testAnEncodedQuestionMarkAndAnEncodedHashStayEncoded() {
        assertEquals("/repos/a%3Fb%23c/files", requestPath("a%3Fb%23c"));
    }

    @Test
    public void testAnEncodedPercentSignStaysEncoded() {
        assertEquals("/repos/camel%252Fcore/files", requestPath("camel%252Fcore"));
    }

    @Test
    public void testASpaceIsEncoded() {
        assertEquals("/repos/camel%20core/files", requestPath("camel core"));
    }

    @Test
    public void testAnEncodedQuestionMarkStaysEncodedWithAQuery() {
        Map<String, Object> headers = Map.of("project", "a%3Fb", "ref", "main");
        assertEquals("/repos/a%3Fb/files?ref=main",
                template.requestBodyAndHeaders("direct:ref", null, headers, String.class));
    }

    private String requestPath(String project) {
        return template.requestBodyAndHeader("direct:files", null, "project", project, String.class);
    }
}
