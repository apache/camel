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

import org.apache.camel.Exchange;
import org.apache.camel.RoutesBuilder;
import org.apache.camel.builder.RouteBuilder;
import org.apache.camel.component.http.handler.BasicValidationHandler;
import org.apache.hc.core5.http.impl.bootstrap.HttpServer;
import org.apache.hc.core5.http.impl.bootstrap.ServerBootstrap;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * A query parameter that is repeated in the uri of toD is sent as repeated parameter, and not as a list.
 */
public class HttpSendDynamicAwareRepeatedQueryParameterTest extends BaseHttpTest {

    private HttpServer localServer;

    @Override
    public void setupResources() throws Exception {
        localServer = ServerBootstrap.bootstrap()
                .setCanonicalHostName("localhost")
                .setHttpProcessor(getBasicHttpProcessor())
                .setConnectionReuseStrategy(getConnectionReuseStrategy())
                .setResponseFactory(getHttpResponseFactory())
                .setSslContext(getSSLContext())
                .register("/repeated", new BasicValidationHandler("GET", "p1=foo&p1=bar&p2=baz", null, "ok"))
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
                from("direct:repeated")
                        .toD("http://localhost:" + localServer.getLocalPort()
                             + "/repeated?throwExceptionOnFailure=false&p1=foo&p1=bar&p2=${header.p2}");
            }
        };
    }

    @Test
    public void testRepeatedQueryParameter() {
        Exchange out = fluentTemplate.to("direct:repeated").withHeader("p2", "baz").send();

        // the server answers 400 if the query is not p1=foo&p1=bar&p2=baz
        assertEquals(200, out.getMessage().getHeader(Exchange.HTTP_RESPONSE_CODE));
        assertEquals("ok", out.getMessage().getBody(String.class));

        // the optimised path of toD is used: the query parameters are sent in the HTTP_QUERY header,
        // and the endpoint is created once from the static part of the uri, without p1 and p2
        assertEquals("p1=foo&p1=bar&p2=baz", out.getIn().getHeader(Exchange.HTTP_QUERY));
        @SuppressWarnings("unlikely-arg-type")
        boolean found = context.getEndpointRegistry()
                .containsKey("http://localhost:" + localServer.getLocalPort() + "?throwExceptionOnFailure=false");
        assertTrue(found, "Should find the static uri without the query parameters p1 and p2");
    }
}
