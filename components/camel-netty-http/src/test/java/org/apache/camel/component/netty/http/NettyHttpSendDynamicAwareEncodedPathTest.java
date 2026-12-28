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

import java.util.Map;

import org.apache.camel.RoutesBuilder;
import org.apache.camel.builder.RouteBuilder;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

/**
 * Each optimised toD of this test keeps a percent-encoded character of its path, such as %2F, in the request. The
 * server route of this test answers with the uri of the request line.
 */
public class NettyHttpSendDynamicAwareEncodedPathTest extends BaseNettyTestSupport {

    @Test
    public void testAnEncodedSlashStaysEncoded() {
        assertEquals("/repos/camel%2Fcore/files", requestUri("camel%2Fcore"));
    }

    @Test
    public void testAnEncodedQuestionMarkAndAnEncodedHashStayEncoded() {
        assertEquals("/repos/a%3Fb%23c/files", requestUri("a%3Fb%23c"));
    }

    @Test
    public void testAnEncodedPercentSignStaysEncoded() {
        assertEquals("/repos/camel%252Fcore/files", requestUri("camel%252Fcore"));
    }

    @Test
    public void testASpaceIsEncoded() {
        assertEquals("/repos/camel%20core/files", requestUri("camel core"));
    }

    @Test
    public void testAnEncodedQuestionMarkStaysEncodedWithAQuery() {
        Map<String, Object> headers = Map.of("project", "a%3Fb", "ref", "main");
        assertEquals("/repos/a%3Fb/files?ref=main",
                template.requestBodyAndHeaders("direct:ref", null, headers, String.class));
    }

    private String requestUri(String project) {
        return template.requestBodyAndHeader("direct:files", null, "project", project, String.class);
    }

    @Override
    protected RoutesBuilder createRouteBuilder() {
        return new RouteBuilder() {
            @Override
            public void configure() {
                from("direct:files")
                        .toD("netty-http:http://localhost:{{port}}/repos/${header.project}/files");

                from("direct:ref")
                        .toD("netty-http:http://localhost:{{port}}/repos/${header.project}/files?ref=${header.ref}");

                from("netty-http:http://localhost:{{port}}/?matchOnUriPrefix=true")
                        .process(e -> e.getMessage()
                                .setBody(e.getMessage(NettyHttpMessage.class).getHttpRequest().uri()));
            }
        };
    }
}
