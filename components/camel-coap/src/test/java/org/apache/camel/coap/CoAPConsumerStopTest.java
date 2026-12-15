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
package org.apache.camel.coap;

import java.util.concurrent.atomic.AtomicInteger;

import org.apache.camel.Consumer;
import org.apache.camel.RoutesBuilder;
import org.apache.camel.builder.RouteBuilder;
import org.apache.camel.support.service.ServiceHelper;
import org.eclipse.californium.core.CoapClient;
import org.eclipse.californium.core.CoapResponse;
import org.eclipse.californium.core.coap.CoAP.ResponseCode;
import org.eclipse.californium.core.coap.MediaTypeRegistry;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;

/**
 * A stopped consumer must no longer get the requests of its path, whether its route was stopped, suspended or removed,
 * or the consumer itself was stopped (by a route policy or JMX), and it gets them again when it is started. The
 * consumers of the other methods of the same path keep theirs. The processed count is checked before the response code,
 * so that a request that reaches the route fails on the count.
 */
class CoAPConsumerStopTest extends CoAPTestSupport {

    private final AtomicInteger processed = new AtomicInteger();

    @Test
    void testStoppedRouteDoesNotProcessRequests() throws Exception {
        assertEquals("Hello", get().getResponseText());
        assertEquals(1, processed.get());

        context.getRouteController().stopRoute("coap");

        CoapResponse response = get();
        assertEquals(1, processed.get(), "the stopped route must not process the request");
        assertEquals(ResponseCode.NOT_FOUND, response.getCode());

        context.getRouteController().startRoute("coap");
        assertEquals("Hello", get().getResponseText());
        assertEquals(2, processed.get());
    }

    @Test
    void testSuspendedRouteDoesNotProcessRequests() throws Exception {
        assertEquals("Hello", get().getResponseText());

        // the consumer is not suspendable, so the route is stopped and started again
        context.getRouteController().suspendRoute("coap");

        CoapResponse response = get();
        assertEquals(1, processed.get(), "the suspended route must not process the request");
        assertEquals(ResponseCode.NOT_FOUND, response.getCode());

        context.getRouteController().resumeRoute("coap");
        assertEquals("Hello", get().getResponseText());
        assertEquals(2, processed.get());
    }

    @Test
    void testRemovedRouteCanBeAddedAgain() throws Exception {
        assertEquals("Hello", get().getResponseText());

        context.getRouteController().stopRoute("coap");
        context.removeRoute("coap");

        CoapResponse response = get();
        assertEquals(1, processed.get(), "the removed route must not process the request");
        assertEquals(ResponseCode.NOT_FOUND, response.getCode());

        // the new consumer registers on the resource that the removed one left in the tree
        context.addRoutes(new RouteBuilder() {
            @Override
            public void configure() {
                stoppableRoute(this);
            }
        });
        assertEquals("Hello", get().getResponseText());
        assertEquals(2, processed.get());
    }

    @Test
    void testStoppedConsumerDoesNotProcessRequests() throws Exception {
        assertEquals("Hello", get().getResponseText());

        Consumer consumer = context.getRoute("coap").getConsumer();
        ServiceHelper.stopService(consumer);

        CoapResponse response = get();
        assertEquals(1, processed.get(), "the stopped consumer must not process the request");
        assertEquals(ResponseCode.NOT_FOUND, response.getCode());

        ServiceHelper.startService(consumer);
        assertEquals("Hello", get().getResponseText());
        assertEquals(2, processed.get());
    }

    @Test
    void testStoppedRouteOfOneMethodLeavesTheOtherMethod() throws Exception {
        assertEquals("Got", get("/shared").getResponseText());

        context.getRouteController().stopRoute("coap-get");

        assertEquals(ResponseCode.METHOD_NOT_ALLOWED, get("/shared").getCode());
        assertEquals("Posted", post("/shared").getResponseText());

        context.getRouteController().startRoute("coap-get");
        assertEquals("Got", get("/shared").getResponseText());
    }

    private CoapResponse get() throws Exception {
        return get("/stoppable");
    }

    private CoapResponse get(String path) throws Exception {
        CoapClient client = createClient(path);
        try {
            client.setTimeout(10000L);
            CoapResponse response = client.get();
            assertNotNull(response, "no response from the server");
            return response;
        } finally {
            client.shutdown();
        }
    }

    private CoapResponse post(String path) throws Exception {
        CoapClient client = createClient(path);
        try {
            client.setTimeout(10000L);
            CoapResponse response = client.post("data", MediaTypeRegistry.TEXT_PLAIN);
            assertNotNull(response, "no response from the server");
            return response;
        } finally {
            client.shutdown();
        }
    }

    private void stoppableRoute(RouteBuilder builder) {
        builder.fromF("coap://localhost:%d/stoppable", PORT.getPort()).routeId("coap")
                .process(e -> processed.incrementAndGet())
                .setBody(builder.constant("Hello"));
    }

    @Override
    protected RoutesBuilder createRouteBuilder() {
        return new RouteBuilder() {
            @Override
            public void configure() {
                stoppableRoute(this);
                fromF("coap://localhost:%d/shared?coapMethodRestrict=GET", PORT.getPort()).routeId("coap-get")
                        .setBody(constant("Got"));
                fromF("coap://localhost:%d/shared?coapMethodRestrict=POST", PORT.getPort()).routeId("coap-post")
                        .setBody(constant("Posted"));
            }
        };
    }
}
