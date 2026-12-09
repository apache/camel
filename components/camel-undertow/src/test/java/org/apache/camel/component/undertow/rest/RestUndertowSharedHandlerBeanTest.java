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
package org.apache.camel.component.undertow.rest;

import java.util.concurrent.atomic.AtomicInteger;

import io.undertow.server.HttpHandler;
import io.undertow.server.HttpServerExchange;
import org.apache.camel.BindToRegistry;
import org.apache.camel.Exchange;
import org.apache.camel.builder.RouteBuilder;
import org.apache.camel.component.undertow.BaseUndertowTest;
import org.apache.camel.component.undertow.CamelUndertowHttpHandler;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

/**
 * A handler bean set for all the rest-dsl consumers with endpointProperty, and used by a plain consumer as well: each
 * operation runs its own route, and the plain consumer keeps its own route and security checks, although the rest-dsl
 * consumers started after it.
 */
public class RestUndertowSharedHandlerBeanTest extends BaseUndertowTest {

    @BindToRegistry("sharedHandler")
    private final CountingHandler sharedHandler = new CountingHandler();

    @Test
    public void eachOperationRunsItsOwnRoute() {
        assertEquals("Hello", template.requestBody("undertow:http://localhost:{{port}}/api/hello", null, String.class));
        assertEquals("Bye", template.requestBody("undertow:http://localhost:{{port}}/api/bye", null, String.class));
        assertEquals("Hello", template.requestBody("undertow:http://localhost:{{port}}/api/hello", null, String.class));
    }

    @Test
    public void plainConsumerKeepsItsOwnChain() {
        int before = sharedHandler.count.get();
        // allowedRoles without a security provider rejects every request
        Exchange out = template.request("undertow:http://localhost:{{port2}}/guarded?throwExceptionOnFailure=false", null);
        assertEquals(403, out.getMessage().getHeader(Exchange.HTTP_RESPONSE_CODE, Integer.class));
        assertEquals(before + 1, sharedHandler.count.get());
    }

    @Override
    protected RouteBuilder createRouteBuilder() {
        return new RouteBuilder() {
            @Override
            public void configure() {
                restConfiguration().component("undertow").host("localhost").port(getPort())
                        .endpointProperty("handlers", "#sharedHandler");

                rest("/api")
                        .get("/hello").to("direct:hello")
                        .get("/bye").to("direct:bye");

                // started before the rest-dsl consumers
                from("undertow:http://localhost:{{port2}}/guarded?allowedRoles=admin&handlers=#sharedHandler")
                        .routeId("guarded").startupOrder(1).setBody(constant("guarded"));

                from("direct:hello").setBody(constant("Hello"));
                from("direct:bye").setBody(constant("Bye"));
            }
        };
    }

    private static final class CountingHandler implements CamelUndertowHttpHandler {

        private final AtomicInteger count = new AtomicInteger();
        private HttpHandler next;

        @Override
        public void handleRequest(HttpServerExchange exchange) throws Exception {
            count.incrementAndGet();
            next.handleRequest(exchange);
        }

        @Override
        public void setNext(HttpHandler nextHandler) {
            this.next = nextHandler;
        }
    }
}
