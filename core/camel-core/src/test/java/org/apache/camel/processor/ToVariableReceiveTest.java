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
package org.apache.camel.processor;

import java.util.concurrent.TimeUnit;

import org.apache.camel.ContextTestSupport;
import org.apache.camel.Exchange;
import org.apache.camel.builder.RouteBuilder;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertNull;

public class ToVariableReceiveTest extends ContextTestSupport {

    @Test
    public void testReceive() throws Exception {
        getMockEndpoint("mock:after").expectedBodiesReceived("World");
        getMockEndpoint("mock:after").expectedVariableReceived("bye", "Bye World");
        getMockEndpoint("mock:result").expectedBodiesReceived("Bye World");
        getMockEndpoint("mock:result").expectedVariableReceived("bye", "Bye World");
        getMockEndpoint("mock:result").message(0).header("foo").isNull();

        template.sendBody("direct:receive", "World");

        assertMockEndpointsSatisfied();
    }

    @ParameterizedTest
    @ValueSource(strings = { "direct:missingRepo", "direct:dynamicMissingRepo" })
    void testReceiveWithMissingRepository(String uri) throws Exception {
        Exchange exchange = template.asyncSend(uri, e -> e.getMessage().setBody("World")).get(10, TimeUnit.SECONDS);

        assertInstanceOf(IllegalArgumentException.class, exchange.getException());
        assertEquals("World", exchange.getMessage().getBody());
        assertNull(exchange.getMessage().getHeader("foo"));
        assertEquals(0, getMockEndpoint("mock:after").getReceivedCounter());
    }

    @Override
    protected RouteBuilder createRouteBuilder() {
        return new RouteBuilder() {
            @Override
            public void configure() {
                from("direct:receive")
                        .toV("direct:foo", null, "bye")
                        .to("mock:after")
                        .setBody(variable("bye"))
                        .to("mock:result");

                from("direct:missingRepo")
                        .toV("direct:foo", null, "missing:bye")
                        .to("mock:after");

                from("direct:dynamicMissingRepo")
                        .toD("direct:foo", null, "missing:bye")
                        .to("mock:after");

                from("direct:foo")
                        .setHeader("foo", constant("Foo was here"))
                        .transform().simple("Bye ${body}");
            }
        };
    }
}
