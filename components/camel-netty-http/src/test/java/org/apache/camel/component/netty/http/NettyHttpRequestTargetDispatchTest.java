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

import java.io.IOException;

import org.apache.camel.builder.RouteBuilder;
import org.apache.camel.component.netty.http.RawHttpClient.Response;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

/**
 * The route of a request is selected by the path of its request target: for an origin-form target ({@code /path}) the
 * target itself, also when a segment of the path is a host and the port of the server, and for an absolute-form target
 * ({@code http://host:port/path}) the path of its URI. The requests are written on a plain socket, so the request
 * target reaches the server as written.
 */
class NettyHttpRequestTargetDispatchTest extends BaseNettyTestSupport {

    @Test
    void originFormTargetSelectsTheRouteOfItsPath() throws IOException {
        assertResponse("/status", "200", "status");
    }

    @Test
    void segmentWithHostAndPortIsPartOfThePath() throws IOException {
        assertResponse("/servers/localhost:" + getPort(), "200", "servers /localhost:" + getPort());
    }

    @Test
    void absoluteFormTargetSelectsTheRouteOfThePathOfItsUri() throws IOException {
        assertResponse("http://localhost:" + getPort() + "/status", "200", "status");
    }

    @Test
    void absoluteFormTargetWithUpperCaseSchemeSelectsTheRouteOfThePathOfItsUri() throws IOException {
        assertResponse("HTTP://localhost:" + getPort() + "/servers/x", "200", "servers /x");
    }

    @Test
    void absoluteFormTargetThatIsNotAValidUriIsNotFound() throws IOException {
        assertResponse("http://localhost:" + getPort() + "/servers/{x}", "404", "");
    }

    private void assertResponse(String requestTarget, String status, String body) throws IOException {
        Response response = RawHttpClient.send(getPort(), RawHttpClient.get(requestTarget));
        // the status line is HTTP/1.1 <code> <reason>, or CLOSED or NO-RESPONSE without a response
        String[] statusLine = response.status().split(" ");
        assertEquals(status, statusLine.length > 1 ? statusLine[1] : response.status(),
                () -> "status of " + requestTarget);
        assertEquals(body, response.body(), () -> "body of " + requestTarget);
    }

    @Override
    protected RouteBuilder createRouteBuilder() {
        return new RouteBuilder() {
            @Override
            public void configure() {
                from("netty-http:http://0.0.0.0:{{port}}/servers?matchOnUriPrefix=true")
                        .transform().simple("servers ${header.CamelHttpPath}");

                from("netty-http:http://0.0.0.0:{{port}}/status")
                        .transform().constant("status");
            }
        };
    }
}
