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
package org.apache.camel.micrometer.observability;

import java.util.List;
import java.util.concurrent.TimeUnit;

import io.opentelemetry.api.common.AttributeKey;
import io.opentelemetry.api.common.Attributes;
import io.opentelemetry.sdk.trace.data.SpanData;
import org.apache.camel.Exchange;
import org.apache.camel.RoutesBuilder;
import org.apache.camel.builder.RouteBuilder;
import org.apache.camel.telemetry.Op;
import org.apache.camel.test.AvailablePortFinder;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.RegisterExtension;

import static org.awaitility.Awaitility.await;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

/**
 * The attributes of the exported HTTP spans with the names of the stable semantic conventions.
 */
public class StableHttpSemanticConventionsTest extends MicrometerObservabilityTracerPropagationTestSupport {

    @RegisterExtension
    static AvailablePortFinder.Port port = AvailablePortFinder.find();

    private final String address = "http://localhost:" + port.getPort() + "/orders";

    @Test
    void stableNames() {
        tst.setStableSemanticConventions("http");
        template.sendBody("direct:call", null);

        Attributes client = span(Op.EVENT_SENT).getAttributes();
        assertEquals("GET", client.get(AttributeKey.stringKey("http.request.method")));
        assertEquals(202L, client.get(AttributeKey.longKey("http.response.status_code")));
        assertEquals(address + "?q=1", client.get(AttributeKey.stringKey("url.full")));
        assertEquals("localhost", client.get(AttributeKey.stringKey("server.address")));
        assertEquals(port.getPort(), client.get(AttributeKey.longKey("server.port")));
        assertNull(client.get(AttributeKey.stringKey("url.scheme")));

        SpanData span = span(Op.EVENT_RECEIVED);
        Attributes server = span.getAttributes();
        assertEquals("GET", server.get(AttributeKey.stringKey("http.request.method")));
        assertEquals(202L, server.get(AttributeKey.longKey("http.response.status_code")));
        assertEquals("http", server.get(AttributeKey.stringKey("url.scheme")));
        assertEquals("/orders", server.get(AttributeKey.stringKey("url.path")));
        assertEquals("q=1", server.get(AttributeKey.stringKey("url.query")));
        assertEquals("localhost", server.get(AttributeKey.stringKey("server.address")));
        assertEquals(port.getPort(), server.get(AttributeKey.longKey("server.port")));
        assertNull(server.get(AttributeKey.stringKey("http.method")));
        assertNull(server.get(AttributeKey.stringKey("http.status_code")));
        assertNull(server.get(AttributeKey.stringKey("http.url")));
    }

    @Test
    void defaultNames() {
        template.sendBody("direct:call", null);

        Attributes client = span(Op.EVENT_SENT).getAttributes();
        assertEquals("GET", client.get(AttributeKey.stringKey("http.method")));
        assertEquals("202", client.get(AttributeKey.stringKey("http.status_code")));
        assertEquals(address + "?q=1", client.get(AttributeKey.stringKey("http.url")));
        assertEquals("http", client.get(AttributeKey.stringKey("url.scheme")));
        assertEquals(address + "?q=1", client.get(AttributeKey.stringKey("server.address")));
        assertNull(client.get(AttributeKey.longKey("server.port")));
        assertNull(client.get(AttributeKey.stringKey("url.full")));
        assertNull(client.get(AttributeKey.stringKey("http.request.method")));
        assertNull(client.get(AttributeKey.longKey("http.response.status_code")));
    }

    @Test
    void errorOfAResponseWithoutAnException() {
        tst.setStableSemanticConventions("http");
        template.sendBody("direct:unavailable", null);

        for (Op op : List.of(Op.EVENT_SENT, Op.EVENT_RECEIVED)) {
            Attributes attributes = span(op).getAttributes();
            assertEquals("503", attributes.get(AttributeKey.stringKey("error.type")));
            assertEquals(true, attributes.get(AttributeKey.booleanKey("error")));
        }
    }

    @Test
    void noErrorWithoutAnExceptionByDefault() {
        template.sendBody("direct:unavailable", null);

        for (Op op : List.of(Op.EVENT_SENT, Op.EVENT_RECEIVED)) {
            Attributes attributes = span(op).getAttributes();
            assertNull(attributes.get(AttributeKey.stringKey("error.type")));
            assertNull(attributes.get(AttributeKey.booleanKey("error")));
        }
    }

    // the only HTTP span of this operation; the server span ends after the response has been sent
    private SpanData span(Op op) {
        return await().atMost(10, TimeUnit.SECONDS)
                .until(() -> otelExtension.getSpans().stream()
                        .filter(s -> "GET".equals(s.getName())
                                && op.name().equals(s.getAttributes().get(AttributeKey.stringKey("op"))))
                        .findFirst().orElse(null), s -> s != null);
    }

    @Override
    protected RoutesBuilder createRouteBuilder() {
        return new RouteBuilder() {
            @Override
            public void configure() {
                from("direct:call").to("undertow:" + address + "?q=1");

                from("undertow:" + address)
                        .setHeader(Exchange.HTTP_RESPONSE_CODE, constant(202))
                        .setBody(constant("ok"));

                from("direct:unavailable").to("undertow:" + address + "/unavailable?throwExceptionOnFailure=false");

                from("undertow:" + address + "/unavailable")
                        .setHeader(Exchange.HTTP_RESPONSE_CODE, constant(503));
            }
        };
    }

}
