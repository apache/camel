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
package org.apache.camel.opentelemetry2;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.net.InetSocketAddress;
import java.net.Socket;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.concurrent.TimeUnit;

import io.opentelemetry.sdk.trace.data.SpanData;
import io.opentelemetry.sdk.trace.data.StatusData;
import org.apache.camel.CamelContext;
import org.apache.camel.CamelExecutionException;
import org.apache.camel.Exchange;
import org.apache.camel.RoutesBuilder;
import org.apache.camel.builder.RouteBuilder;
import org.apache.camel.impl.DefaultCamelContext;
import org.apache.camel.telemetry.Op;
import org.apache.camel.test.AvailablePortFinder;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.RegisterExtension;

import static org.awaitility.Awaitility.await;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;

/**
 * The attributes of the exported HTTP spans, of a call from one route to another over HTTP, with the default names and
 * with those of the stable semantic conventions.
 */
public class StableHttpSemanticConventionsTest extends OpenTelemetryTracerTestSupport {

    // bound but not listening: connections are refused, and no other process can take the port
    private static final Socket NOT_LISTENING = bind();
    @RegisterExtension
    static AvailablePortFinder.Port port = AvailablePortFinder.find();

    private final String address = "http://localhost:" + port.getPort() + "/orders";
    private OpenTelemetryTracer tracer;

    private static Socket bind() {
        try {
            Socket answer = new Socket();
            answer.bind(new InetSocketAddress("127.0.0.1", 0));
            return answer;
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    @AfterAll
    static void unbind() throws IOException {
        NOT_LISTENING.close();
    }

    @Override
    protected CamelContext createCamelContext() throws Exception {
        CamelContext context = super.createCamelContext();
        tracer = addTracer(context);
        return context;
    }

    private OpenTelemetryTracer addTracer(CamelContext context) {
        OpenTelemetryTracer answer = new OpenTelemetryTracer();
        answer.setTracer(otelExtension.getOpenTelemetry().getTracer("httpTest"));
        answer.setContextPropagators(otelExtension.getOpenTelemetry().getPropagators());
        answer.setDisableCoreProcessors(true);
        answer.setCamelContext(context);
        answer.init(context);
        return answer;
    }

    @Test
    void defaultNames() {
        template.sendBodyAndHeader("direct:call", null, "status", 202);

        Map<String, Object> client = new TreeMap<>();
        client.put("camel.route.id", "call");
        client.put("camel.uri", address + "?password=xxxxxx&q=1");
        client.put("component", "camel-undertow");
        client.put("http.method", "GET");
        client.put("http.status_code", "202");
        client.put("http.url", address + "?password=xxxxxx&q=1");
        client.put("op", "EVENT_SENT");
        client.put("server.address", address + "?password=xxxxxx&q=1");
        client.put("server.protocol", "http");
        client.put("url.path", "localhost:" + port.getPort() + "/orders");
        client.put("url.query", "password=xxxxxx&q=1");
        client.put("url.scheme", "http");
        assertEquals(client, attributes(Op.EVENT_SENT, "GET"));

        Map<String, Object> server = new TreeMap<>();
        server.put("camel.route.id", "orders");
        server.put("camel.uri", address);
        server.put("component", "camel-undertow");
        server.put("http.method", "GET");
        server.put("http.status_code", "202");
        server.put("http.url", address);
        server.put("op", "EVENT_RECEIVED");
        server.put("server.address", address);
        server.put("server.protocol", "http");
        server.put("url.path", "localhost:" + port.getPort() + "/orders");
        server.put("url.scheme", "http");
        assertEquals(server, attributes(Op.EVENT_RECEIVED, "GET"));
    }

    @Test
    void stableNames() {
        tracer.setStableSemanticConventions("http");
        template.sendBodyAndHeader("direct:call", null, "status", 202);

        Map<String, Object> client = new TreeMap<>();
        client.put("camel.route.id", "call");
        client.put("camel.uri", address + "?password=xxxxxx&q=1");
        client.put("component", "camel-undertow");
        client.put("http.request.method", "GET");
        client.put("http.response.status_code", 202L);
        client.put("op", "EVENT_SENT");
        client.put("server.address", "localhost");
        client.put("server.port", (long) port.getPort());
        client.put("server.protocol", "http");
        client.put("url.full", address + "?password=xxxxxx&q=1");
        assertEquals(client, attributes(Op.EVENT_SENT, "GET"));

        Map<String, Object> server = new TreeMap<>();
        server.put("camel.route.id", "orders");
        server.put("camel.uri", address);
        server.put("component", "camel-undertow");
        server.put("http.request.method", "GET");
        server.put("http.response.status_code", 202L);
        server.put("op", "EVENT_RECEIVED");
        server.put("server.address", "localhost");
        server.put("server.port", (long) port.getPort());
        server.put("server.protocol", "http");
        server.put("url.path", "/orders");
        server.put("url.query", "password=xxxxxx&q=1");
        server.put("url.scheme", "http");
        assertEquals(server, attributes(Op.EVENT_RECEIVED, "GET"));
    }

    @Test
    void statusOfAFailedCall() {
        tracer.setStableSemanticConventions("http");
        assertThrows(CamelExecutionException.class, () -> template.sendBodyAndHeader("direct:call", null, "status", 404));

        Map<String, Object> client = attributes(Op.EVENT_SENT, "GET");
        assertEquals(404L, client.get("http.response.status_code"));
        assertEquals("404", client.get("error.type"));
        assertEquals(404L, attributes(Op.EVENT_RECEIVED, "GET").get("http.response.status_code"));
    }

    @Test
    void errorTypeOfAResponseWithoutAnException() {
        tracer.setStableSemanticConventions("http");
        template.sendBodyAndHeader("direct:noException", null, "status", 404);

        assertEquals("404", attributes(Op.EVENT_SENT, "GET").get("error.type"));
        // an error of the client
        assertNull(attributes(Op.EVENT_RECEIVED, "GET").get("error.type"));
        assertEquals(StatusData.error(), span(Op.EVENT_SENT, "GET").getStatus());
        assertEquals(StatusData.unset(), span(Op.EVENT_RECEIVED, "GET").getStatus());
    }

    @Test
    void errorTypeOfAServerErrorWithoutAnException() {
        tracer.setStableSemanticConventions("http");
        template.sendBodyAndHeader("direct:noException", null, "status", 503);

        assertEquals("503", attributes(Op.EVENT_SENT, "GET").get("error.type"));
        assertEquals("503", attributes(Op.EVENT_RECEIVED, "GET").get("error.type"));
        assertEquals(StatusData.error(), span(Op.EVENT_SENT, "GET").getStatus());
        assertEquals(StatusData.error(), span(Op.EVENT_RECEIVED, "GET").getStatus());
    }

    @Test
    void noErrorOfASuccessfulResponse() {
        tracer.setStableSemanticConventions("http");
        template.sendBodyAndHeader("direct:noException", null, "status", 202);

        for (Op op : List.of(Op.EVENT_SENT, Op.EVENT_RECEIVED)) {
            assertNull(attributes(op, "GET").get("error"));
            assertEquals(StatusData.unset(), span(op, "GET").getStatus());
        }
    }

    @Test
    void noErrorTypeWithoutAnExceptionByDefault() {
        template.sendBodyAndHeader("direct:noException", null, "status", 503);

        for (Op op : List.of(Op.EVENT_SENT, Op.EVENT_RECEIVED)) {
            assertNull(attributes(op, "GET").get("error.type"));
            assertNull(attributes(op, "GET").get("error"));
            assertEquals(StatusData.unset(), span(op, "GET").getStatus());
        }
    }

    @Test
    void urlIsTheOneThatUndertowCalls() {
        tracer.setStableSemanticConventions("http");
        // undertow does not use these headers
        template.sendBodyAndHeaders("direct:call", null, Map.of(
                Exchange.HTTP_URI, "http://localhost:1/other", Exchange.HTTP_RAW_QUERY, "raw=1"));

        assertEquals("/orders", attributes(Op.EVENT_RECEIVED, "GET").get("url.path"));
        assertEquals("password=xxxxxx&q=1", attributes(Op.EVENT_RECEIVED, "GET").get("url.query"));
        assertEquals(address + "?password=xxxxxx&q=1", attributes(Op.EVENT_SENT, "GET").get("url.full"));
    }

    @Test
    void statusThatTheRouteDoesNotSet() {
        tracer.setStableSemanticConventions("http");
        template.sendBody("direct:call", null);

        assertEquals(200L, attributes(Op.EVENT_SENT, "GET").get("http.response.status_code"));
        assertEquals(200L, attributes(Op.EVENT_RECEIVED, "GET").get("http.response.status_code"));
    }

    @Test
    void namesAreTheSameUntilTheSpanEnds() {
        tracer.setStableSemanticConventions("http");
        template.sendBodyAndHeader("direct:call", null, "changeNames", true);

        Map<String, Object> client = attributes(Op.EVENT_SENT, "GET");
        assertEquals("GET", client.get("http.request.method"));
        assertEquals(200L, client.get("http.response.status_code"));
        assertNull(client.get("http.status_code"));
    }

    @Test
    void noStatusWhenThereIsNoResponse() {
        tracer.setStableSemanticConventions("http");
        // the status code of an earlier response is still on the message
        assertThrows(CamelExecutionException.class,
                () -> template.sendBodyAndHeader("direct:refused", null, Exchange.HTTP_RESPONSE_CODE, 200));

        Map<String, Object> client = attributes(Op.EVENT_SENT, "GET");
        assertNull(client.get("http.response.status_code"));
        assertEquals("java.net.ConnectException", client.get("error.type"));
        assertEquals("127.0.0.1", client.get("server.address"));
        assertEquals((long) NOT_LISTENING.getLocalPort(), client.get("server.port"));
    }

    @Test
    void eachTracerHasItsOwnNames() throws Exception {
        tracer.setStableSemanticConventions("http");
        try (CamelContext other = new DefaultCamelContext()) {
            addTracer(other);
            other.start();
            // from the context with the default names to the one with the stable names
            other.createProducerTemplate().sendBodyAndHeader("undertow:" + address, null, "status", 200);

            Map<String, Object> client = attributes(Op.EVENT_SENT, "GET");
            assertEquals("GET", client.get("http.method"));
            assertEquals("200", client.get("http.status_code"));
            Map<String, Object> server = attributes(Op.EVENT_RECEIVED, "GET");
            assertEquals("GET", server.get("http.request.method"));
            assertEquals(200L, server.get("http.response.status_code"));
        }
    }

    /**
     * The attributes of the only span with this operation and name, without the id of the exchange.
     */
    private Map<String, Object> attributes(Op op, String name) {
        Map<String, Object> answer = asMap(span(op, name));
        answer.remove("exchangeId");
        return answer;
    }

    private SpanData span(Op op, String name) {
        // the server span ends after the response has been sent
        return await().atMost(10, TimeUnit.SECONDS)
                .until(() -> otelExtension.getSpans().stream()
                        .filter(s -> name.equals(s.getName()) && op.name().equals(asMap(s).get("op")))
                        .findFirst().orElse(null), s -> s != null);
    }

    private static Map<String, Object> asMap(SpanData span) {
        Map<String, Object> answer = new TreeMap<>();
        span.getAttributes().forEach((key, value) -> answer.put(key.getKey(), value));
        return answer;
    }

    @Override
    protected RoutesBuilder createRouteBuilder() {
        return new RouteBuilder() {
            @Override
            public void configure() {
                from("direct:call").routeId("call")
                        .to("undertow:" + address + "?q=1&password=secret");

                from("direct:noException").routeId("noException")
                        .to("undertow:" + address + "?throwExceptionOnFailure=false");

                from("undertow:" + address).routeId("orders")
                        .process(e -> {
                            if (e.getMessage().getHeader("changeNames") != null) {
                                tracer.setStableSemanticConventions(null);
                            }
                        })
                        .setHeader(Exchange.HTTP_RESPONSE_CODE, header("status"))
                        .setBody(constant("ok"));

                from("direct:refused").routeId("refused")
                        .to("undertow:http://127.0.0.1:" + NOT_LISTENING.getLocalPort());
            }
        };
    }

}
