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

import org.apache.camel.builder.RouteBuilder;
import org.apache.camel.component.netty.http.RawHttpClient.Response;
import org.junit.jupiter.api.Test;

import static org.apache.camel.component.netty.http.RawHttpClient.get;
import static org.apache.camel.component.netty.http.RawHttpClient.send;
import static org.assertj.core.api.Assertions.assertThat;

/**
 * A response header value with a line break must not reach the client as an extra header (response splitting): the
 * response of the consumer is built with validating header factories.
 */
class NettyHttpResponseHeaderInjectionTest extends BaseNettyTestSupport {

    @Test
    void headerValueWithLineBreakIsNotSplitIntoAnotherHeader() throws Exception {
        Response response = send(getPort(), get("/injected"));

        assertThat(response.headers()).doesNotContainKey("injected");
        assertThat(response.body()).doesNotContain("Injected");
    }

    @Test
    void validHeaderIsSent() throws Exception {
        Response response = send(getPort(), get("/valid"));

        assertThat(response.status()).isEqualTo("HTTP/1.1 200 OK");
        assertThat(response.headers()).containsEntry("x-fine", "yes");
        assertThat(response.body()).isEqualTo("body");
    }

    @Override
    protected RouteBuilder createRouteBuilder() {
        return new RouteBuilder() {
            @Override
            public void configure() {
                from("netty-http:http://localhost:{{port}}/injected")
                        .setHeader("X-Evil", constant("a\r\nInjected: yes"))
                        .setBody(constant("body"));
                from("netty-http:http://localhost:{{port}}/valid")
                        .setHeader("X-Fine", constant("yes"))
                        .setBody(constant("body"));
            }
        };
    }
}
