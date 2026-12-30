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
package org.apache.camel.component.undertow;

import org.apache.camel.Exchange;
import org.apache.camel.builder.RouteBuilder;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

/**
 * The undertow producer transmits the request query raw: a percent-encoded reserved character in a query-parameter
 * value, such as {@code %26} or {@code %3D}, is kept as it is instead of being written as the {@code &} or {@code =}
 * separator, so one value stays one value. This matches camel-http, camel-netty-http and camel-vertx-http. The echo
 * route returns {@code CamelHttpQuery}, which the consumer sets to the query string exactly as it arrived.
 */
class UndertowProducerRawQueryTest extends BaseUndertowTest {

    @Test
    void keepsEncodedAmpersandAndEquals() {
        // the value is a&b=c, percent-encoded as a%26b%3Dc; it must arrive as a single value, not as two more
        // parameters split on the decoded & and =
        String out = template.requestBodyAndHeader("undertow:http://localhost:{{port}}/echo",
                null, Exchange.HTTP_QUERY, "q=a%26b%3Dc", String.class);
        assertEquals("q=a%26b%3Dc", out);
    }

    @Test
    void keepsEncodedSlash() {
        // %2F stays %2F rather than becoming a path/segment separator in the query value
        String out = template.requestBodyAndHeader("undertow:http://localhost:{{port}}/echo",
                null, Exchange.HTTP_QUERY, "q=a%2Fb", String.class);
        assertEquals("q=a%2Fb", out);
    }

    @Test
    void keepsEncodedCrlf() {
        // an encoded CR/LF stays encoded, so it is a value on the wire and cannot start a further request or header
        // line (the producer does not decode it into an actual CR/LF)
        String out = template.requestBodyAndHeader("undertow:http://localhost:{{port}}/echo",
                null, Exchange.HTTP_QUERY, "q=x%0D%0Ay", String.class);
        assertEquals("q=x%0D%0Ay", out);
    }

    @Override
    protected RouteBuilder createRouteBuilder() {
        return new RouteBuilder() {
            @Override
            public void configure() {
                from("undertow:http://localhost:{{port}}/echo")
                        .setBody(simple("${header.CamelHttpQuery}"));
            }
        };
    }
}
