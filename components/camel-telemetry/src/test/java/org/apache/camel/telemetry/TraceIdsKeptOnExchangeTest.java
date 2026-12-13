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
package org.apache.camel.telemetry;

import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

import org.apache.camel.CamelContext;
import org.apache.camel.CamelContextAware;
import org.apache.camel.Exchange;
import org.apache.camel.ExchangePropertyKey;
import org.apache.camel.Processor;
import org.apache.camel.RoutesBuilder;
import org.apache.camel.builder.RouteBuilder;
import org.apache.camel.component.mock.MockEndpoint;
import org.apache.camel.telemetry.mock.MockSpanAdapter;
import org.apache.camel.telemetry.mock.MockTracer;
import org.apache.camel.test.junit6.ExchangeTestSupport;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;

/**
 * camel-mdc copies the CAMEL_TRACE_ID and CAMEL_SPAN_ID headers into the MDC. When the message loses them
 * (useOriginalMessage, removeHeaders), the steps up to the next endpoint would log without trace id. The tracer keeps
 * the ids of the current span on the exchange instead, and leaves the message as the route made it: writing the headers
 * back would change the original message and outlive the span they name.
 */
public class TraceIdsKeptOnExchangeTest extends ExchangeTestSupport {

    private final Map<String, Captured> captured = new ConcurrentHashMap<>();
    private MockTracer mockTracer;

    @Override
    protected CamelContext createCamelContext() throws Exception {
        CamelContext context = super.createCamelContext();
        mockTracer = new MockTracer();
        mockTracer.setTraceHeadersInclusion(true);
        mockTracer.setDisableCoreProcessors(true);
        CamelContextAware.trySetCamelContext(mockTracer, context);
        mockTracer.init(context);
        return context;
    }

    @Test
    void idsAreKeptInOnExceptionWithUseOriginalMessage() throws Exception {
        MockEndpoint mock = getMockEndpoint("mock:dead");
        mock.expectedMessageCount(1);
        MockEndpoint.assertIsSatisfied(context);

        Captured c = captured.get("onException");
        // the premise: the message that useOriginalMessage put back has no ids, and the tracer does not change it
        assertNotNull(c, "the processor did not run");
        assertNull(c.traceIdHeader);
        assertNull(c.spanIdHeader);
        assertIdsOfRouteSpan(c);
    }

    @Test
    void idsAreKeptAfterRemoveHeaders() throws Exception {
        MockEndpoint mock = getMockEndpoint("mock:removed");
        mock.expectedMessageCount(1);
        MockEndpoint.assertIsSatisfied(context);

        Captured c = captured.get("removeHeaders");
        assertNotNull(c, "the processor did not run");
        // the headers that the route removed stay removed
        assertNull(c.traceIdHeader);
        assertFalse(c.hasTraceparent);
        assertIdsOfRouteSpan(c);
    }

    @Test
    void idsFollowTheCurrentSpanAfterAnEndpoint() throws Exception {
        MockEndpoint mock = getMockEndpoint("mock:after");
        mock.expectedMessageCount(1);
        MockEndpoint.assertIsSatisfied(context);

        Captured c = captured.get("afterEndpoint");
        assertNotNull(c, "the processor did not run");
        // the span of mock:before has ended: the kept ids are those of the route span again, while the header still
        // names the endpoint span (it is written when a span begins, and nothing removes it)
        assertIdsOfRouteSpan(c);
        assertNotEquals(c.spanIdHeader, c.spanIdProperty);
    }

    @Test
    void headerSetByTheRouteIsNotChanged() throws Exception {
        MockEndpoint mock = getMockEndpoint("mock:custom");
        mock.expectedMessageCount(1);
        MockEndpoint.assertIsSatisfied(context);

        Captured c = captured.get("custom");
        assertNotNull(c, "the processor did not run");
        assertEquals("my-trace-id", c.traceIdHeader);
        assertIdsOfRouteSpan(c);
    }

    private static void assertIdsOfRouteSpan(Captured c) {
        assertNotNull(c.activeSpan, "no active span on the exchange");
        // traceProcessors is off and core processors are disabled, so the route span is the current span when
        // process() runs
        assertEquals(Op.EVENT_RECEIVED.toString(), c.activeSpan.getTag(TagConstants.OP));
        assertEquals(c.activeSpan.getTag("traceid"), c.traceIdProperty);
        assertEquals(c.activeSpan.getTag("spanid"), c.spanIdProperty);
    }

    private Processor capture(String key) {
        return exchange -> captured.put(key, new Captured(exchange, mockTracer));
    }

    @Override
    protected RoutesBuilder createRouteBuilder() {
        return new RouteBuilder() {
            @Override
            public void configure() {
                // an exchange created by a consumer: the unit of work saves the original message before the route span
                // writes the headers, so useOriginalMessage puts back a message without them
                from("timer:onException?repeatCount=1&delay=-1").routeId("onException")
                        .onException(IllegalStateException.class).handled(true).useOriginalMessage()
                            .process(capture("onException"))
                            .to("mock:dead")
                        .end()
                        .process(exchange -> {
                            throw new IllegalStateException("forced");
                        });

                from("timer:removeHeaders?repeatCount=1&delay=-1").routeId("removeHeaders")
                        .removeHeaders("*")
                        .process(capture("removeHeaders"))
                        .to("mock:removed");

                from("timer:afterEndpoint?repeatCount=1&delay=-1").routeId("afterEndpoint")
                        .to("mock:before")
                        .process(capture("afterEndpoint"))
                        .to("mock:after");

                from("timer:custom?repeatCount=1&delay=-1").routeId("custom")
                        .setHeader("CAMEL_TRACE_ID", constant("my-trace-id"))
                        .process(capture("custom"))
                        .to("mock:custom");
            }
        };
    }

    private static final class Captured {
        // the header names instead of the constants on purpose, they are documented for camel-mdc
        private final String traceIdHeader;
        private final String spanIdHeader;
        private final boolean hasTraceparent;
        private final String traceIdProperty;
        private final String spanIdProperty;
        private final MockSpanAdapter activeSpan;

        private Captured(Exchange exchange, MockTracer tracer) {
            this.traceIdHeader = exchange.getMessage().getHeader("CAMEL_TRACE_ID", String.class);
            this.spanIdHeader = exchange.getMessage().getHeader("CAMEL_SPAN_ID", String.class);
            this.hasTraceparent = exchange.getMessage().getHeaders().containsKey("traceparent");
            this.traceIdProperty = exchange.getProperty(ExchangePropertyKey.TELEMETRY_TRACE_ID, String.class);
            this.spanIdProperty = exchange.getProperty(ExchangePropertyKey.TELEMETRY_SPAN_ID, String.class);
            this.activeSpan = (MockSpanAdapter) tracer.getSpanStorageManager().peek(exchange);
        }
    }
}
