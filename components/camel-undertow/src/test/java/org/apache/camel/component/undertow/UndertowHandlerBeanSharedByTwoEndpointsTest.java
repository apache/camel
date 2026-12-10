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

import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.BiConsumer;

import io.undertow.server.HttpHandler;
import io.undertow.server.HttpServerExchange;
import io.undertow.util.StatusCodes;
import org.apache.camel.CamelContext;
import org.apache.camel.Exchange;
import org.apache.camel.builder.RouteBuilder;
import org.apache.camel.component.undertow.spi.UndertowSecurityProvider;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

/**
 * Several endpoints name the same handler beans: each request continues with the handlers, the options and the route of
 * the endpoint it was sent to, whatever the order in which the routes started.
 */
public class UndertowHandlerBeanSharedByTwoEndpointsTest extends BaseUndertowTest {

    private final CountingHandler sharedHandler = new CountingHandler();
    private final CountingHandler otherHandler = new CountingHandler();

    @Override
    protected CamelContext createCamelContext() throws Exception {
        CamelContext context = super.createCamelContext();
        context.getRegistry().bind("tokenProvider", new TokenSecurityProvider());
        context.getRegistry().bind("sharedHandler", sharedHandler);
        context.getRegistry().bind("otherHandler", otherHandler);
        return context;
    }

    @Test
    public void eachEndpointContinuesWithItsOwnChain() {
        assertResponse("/open", null, 200, "open");
        // allowedRoles without a security provider rejects every request
        assertResponse("/guarded", null, 403, null);
        assertResponse("/secure", null, 401, null);
        assertResponse("/secure", "Bearer valid-token", 200, "secure");

        assertEquals(4, sharedHandler.count.get());
        assertEquals(1, otherHandler.count.get());
    }

    @Test
    public void restartedRouteKeepsTheChainOfEachEndpoint() throws Exception {
        // the guarded route is now the last one started
        context.getRouteController().stopRoute("guarded");
        context.getRouteController().startRoute("guarded");

        assertResponse("/open", null, 200, "open");
        assertResponse("/secure", "Bearer valid-token", 200, "secure");
        assertResponse("/guarded", null, 403, null);

        // and now the open route
        context.getRouteController().stopRoute("open");
        context.getRouteController().startRoute("open");

        assertResponse("/guarded", null, 403, null);
        assertResponse("/secure", null, 401, null);
        assertResponse("/open", null, 200, "open");
    }

    private void assertResponse(String path, String authorization, int expectedCode, String expectedBody) {
        Exchange out = template.request("undertow:http://localhost:{{port}}" + path + "?throwExceptionOnFailure=false",
                exchange -> {
                    if (authorization != null) {
                        exchange.getMessage().setHeader("Authorization", authorization);
                    }
                });
        assertEquals(expectedCode, out.getMessage().getHeader(Exchange.HTTP_RESPONSE_CODE, Integer.class), path);
        if (expectedBody != null) {
            assertEquals(expectedBody, out.getMessage().getBody(String.class), path);
        }
    }

    @Override
    protected RouteBuilder createRouteBuilder() {
        return new RouteBuilder() {
            @Override
            public void configure() {
                from("undertow:http://localhost:{{port}}/guarded?allowedRoles=admin&handlers=#sharedHandler")
                        .routeId("guarded").setBody(constant("guarded"));
                from("undertow:http://localhost:{{port}}/secure?securityProvider=#tokenProvider&handlers=#sharedHandler")
                        .routeId("secure").setBody(constant("secure"));
                from("undertow:http://localhost:{{port}}/open?handlers=#otherHandler,#sharedHandler")
                        .routeId("open").setBody(constant("open"));
            }
        };
    }

    /**
     * Accepts only the requests with the Authorization header "Bearer valid-token".
     */
    private static final class TokenSecurityProvider implements UndertowSecurityProvider {

        @Override
        public void addHeader(BiConsumer<String, Object> consumer, HttpServerExchange httpExchange) {
            // no headers to add
        }

        @Override
        public int authenticate(HttpServerExchange httpExchange, List<String> allowedRoles) {
            String authorization = httpExchange.getRequestHeaders().getFirst("Authorization");
            return "Bearer valid-token".equals(authorization) ? StatusCodes.OK : StatusCodes.UNAUTHORIZED;
        }

        @Override
        public boolean acceptConfiguration(Object configuration, String endpointUri) {
            return true;
        }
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
