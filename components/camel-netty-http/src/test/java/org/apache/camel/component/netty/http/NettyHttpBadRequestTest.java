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

import java.util.concurrent.TimeUnit;

import io.netty.handler.codec.http.FullHttpRequest;
import io.netty.util.ResourceLeakDetector;
import org.apache.camel.BindToRegistry;
import org.apache.camel.CamelContext;
import org.apache.camel.Exchange;
import org.apache.camel.ExtendedCamelContext;
import org.apache.camel.Message;
import org.apache.camel.builder.RouteBuilder;
import org.apache.camel.component.netty.http.RawHttpClient.Response;
import org.apache.camel.impl.engine.PooledExchangeFactory;
import org.apache.camel.spi.PooledObjectFactory;
import org.apache.camel.test.AvailablePortFinder;
import org.awaitility.Awaitility;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.RegisterExtension;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * A request that the consumer cannot turn into a message is answered with a 400, instead of closing the connection
 * without a response. An error of the route is still a 500.
 */
class NettyHttpBadRequestTest extends BaseNettyTestSupport {

    private static final String BAD_HEADER = "GET %s HTTP/1.1\r\nHost: localhost\r\nX-Discount: 50%% off\r\n\r\n";

    // the routes of a port must use the same disableStreamCache
    @RegisterExtension
    AvailablePortFinder.Port streamPort = AvailablePortFinder.find();

    @BindToRegistry("rejectingBinding")
    private final NettyHttpBinding rejectingBinding = new RejectingBinding();

    @BindToRegistry("basicAuth")
    private final NettyHttpSecurityConfiguration basicAuth = basicAuth();

    @BeforeAll
    static void trackAllBuffers() {
        // verified by the base class
        ResourceLeakDetector.setLevel(ResourceLeakDetector.Level.PARANOID);
    }

    @Override
    protected CamelContext createCamelContext() throws Exception {
        CamelContext context = super.createCamelContext();
        ExtendedCamelContext ecc = context.getCamelContextExtension();
        ecc.setExchangeFactory(new PooledExchangeFactory());
        ecc.getExchangeFactory().setStatisticsEnabled(true);
        return context;
    }

    @Test
    void testMalformedEscapeInQuery() throws Exception {
        assertBadRequest("", RawHttpClient.get("/muted?x=%zz"));
    }

    @Test
    void testMalformedEscapeInPath() throws Exception {
        assertBadRequest("", RawHttpClient.get("/muted/%zz"));
    }

    @Test
    void testMalformedEscapeInHeader() throws Exception {
        assertBadRequest("", BAD_HEADER.formatted("/decode"));
    }

    @Test
    void testMalformedEscapeWithBody() throws Exception {
        assertBadRequest("", RawHttpClient.post("/muted?x=%zz", "Hello"));
    }

    @Test
    void testMalformedEscapeWithStreamedBody() throws Exception {
        assertBadRequest(streamPort.getPort(), "", RawHttpClient.chunkedPost("/stream?x=%zz", "Hello", "World"));
    }

    @Test
    void testMalformedEscapeWithBasicAuth() throws Exception {
        assertBadRequest("", RawHttpClient.get("/secured?x=%zz"));
    }

    @Test
    void testMessageOfTheFailureWhenNotMuted() throws Exception {
        assertBadRequest("Malformed escape pair at index 11: /unmuted?x=%zz", RawHttpClient.get("/unmuted?x=%zz"));
    }

    @Test
    void testBindingFailsAfterItRetainedTheBody() throws Exception {
        assertBadRequest("", RawHttpClient.post("/rejecting", "Hello"));
    }

    @Test
    void testExchangeIsReleasedOnce() throws Exception {
        assertBadRequest("", RawHttpClient.get("/muted?x=%zz"));

        Awaitility.await().atMost(10, TimeUnit.SECONDS).untilAsserted(() -> {
            PooledObjectFactory.Statistics stat
                    = context.getCamelContextExtension().getExchangeFactoryManager().getStatistics();
            assertEquals(1, stat.getCreatedCounter());
            assertEquals(1, stat.getReleasedCounter());
            assertEquals(0, stat.getDiscardedCounter());
        });
    }

    @Test
    void testRouteFailureIsNotABadRequest() throws Exception {
        Response response = RawHttpClient.send(getPort(), RawHttpClient.get("/failing"));
        assertEquals("HTTP/1.1 500 Internal Server Error", response.status());
    }

    private void assertBadRequest(String expectedBody, String request) throws Exception {
        assertBadRequest(getPort(), expectedBody, request);
    }

    private void assertBadRequest(int port, String expectedBody, String request) throws Exception {
        try (RawHttpClient client = new RawHttpClient(port)) {
            Response response = client.send(request);
            assertEquals("HTTP/1.1 400 Bad Request", response.status());
            assertEquals("close", response.headers().get("connection"));
            assertEquals(expectedBody, response.body());
            assertTrue(client.awaitClose(RawHttpClient.TIMEOUT));
        }
    }

    private static NettyHttpSecurityConfiguration basicAuth() {
        NettyHttpSecurityConfiguration security = new NettyHttpSecurityConfiguration();
        security.setRealm("test");
        security.setSecurityAuthenticator(new JAASSecurityAuthenticator());
        return security;
    }

    @Override
    protected RouteBuilder createRouteBuilder() {
        return new RouteBuilder() {
            @Override
            public void configure() {
                from("netty-http:http://0.0.0.0:{{port}}/muted?matchOnUriPrefix=true")
                        .transform().constant("OK");

                from("netty-http:http://0.0.0.0:{{port}}/unmuted?muteException=false")
                        .transform().constant("OK");

                from("netty-http:http://0.0.0.0:{{port}}/decode?urlDecodeHeaders=true")
                        .transform().constant("OK");

                from("netty-http:http://0.0.0.0:{{port}}/secured?securityConfiguration=#basicAuth")
                        .transform().constant("OK");

                from("netty-http:http://0.0.0.0:{{port}}/rejecting?nettyHttpBinding=#rejectingBinding")
                        .transform().constant("OK");

                from("netty-http:http://0.0.0.0:{{port}}/failing")
                        .throwException(new IllegalArgumentException("route failure"));

                from("netty-http:http://0.0.0.0:" + streamPort.getPort() + "/stream?disableStreamCache=true")
                        .transform().constant("OK");
            }
        };
    }

    private static class RejectingBinding extends DefaultNettyHttpBinding {
        @Override
        public Message toCamelMessage(FullHttpRequest request, Exchange exchange, NettyHttpConfiguration configuration)
                throws Exception {
            super.toCamelMessage(request, exchange, configuration);
            throw new IllegalArgumentException("rejected");
        }
    }
}
