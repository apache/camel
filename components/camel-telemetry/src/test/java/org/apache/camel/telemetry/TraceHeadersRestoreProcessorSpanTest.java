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

import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

import org.apache.camel.CamelContext;
import org.apache.camel.CamelContextAware;
import org.apache.camel.Exchange;
import org.apache.camel.Processor;
import org.apache.camel.RoutesBuilder;
import org.apache.camel.builder.RouteBuilder;
import org.apache.camel.component.mock.MockEndpoint;
import org.apache.camel.telemetry.mock.MockSpanAdapter;
import org.apache.camel.telemetry.mock.MockTrace;
import org.apache.camel.telemetry.mock.MockTracer;
import org.apache.camel.test.junit6.ExchangeTestSupport;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;

/**
 * With processor spans, the restored ids are those of the span that encloses the step, never of the step's own span:
 * that span ends with the step, and a header naming it would outlive it.
 */
public class TraceHeadersRestoreProcessorSpanTest extends ExchangeTestSupport {

    private final Map<String, Captured> captured = new ConcurrentHashMap<>();
    private MockTracer mockTracer;

    @Override
    protected CamelContext createCamelContext() throws Exception {
        CamelContext context = super.createCamelContext();
        mockTracer = new MockTracer();
        mockTracer.setTraceHeadersInclusion(true);
        mockTracer.setTraceProcessors(true);
        CamelContextAware.trySetCamelContext(mockTracer, context);
        mockTracer.init(context);
        return context;
    }

    @Test
    void restoredIdsAreThoseOfTheRouteSpan() throws Exception {
        MockEndpoint mock = getMockEndpoint("mock:top");
        mock.expectedMessageCount(1);
        mock.assertIsSatisfied(context);

        Captured c = assertEnclosingSpanRestored(captured.get("top"));
        assertEquals(Op.EVENT_RECEIVED.toString(), spanById(c.spanId).getTag(TagConstants.OP));
    }

    @Test
    void restoredIdsInsideSplitAreThoseOfTheSplitSpan() throws Exception {
        MockEndpoint mock = getMockEndpoint("mock:nested");
        mock.expectedMessageCount(1);
        mock.assertIsSatisfied(context);

        // inside an EIP that has its own span, the enclosing span is that EIP's span, not the route span
        Captured c = assertEnclosingSpanRestored(captured.get("nested"));
        assertEquals(Op.EVENT_PROCESS.toString(), spanById(c.spanId).getTag(TagConstants.OP));
    }

    private static Captured assertEnclosingSpanRestored(Captured c) {
        assertNotNull(c, "the processor did not run");
        assertNotNull(c.activeSpan, "no active span on the exchange");
        // process() is traced, so the active span is the step's own span
        assertEquals(Op.EVENT_PROCESS.toString(), c.activeSpan.getTag(TagConstants.OP));
        assertEquals(c.activeSpan.getTag("traceid"), c.traceId);
        // the restored span id is the parent of the step's span, not the step's span
        assertEquals(c.activeSpan.getTag("parentSpan"), c.spanId);
        assertNotEquals(c.activeSpan.getTag("spanid"), c.spanId);
        return c;
    }

    private MockSpanAdapter spanById(String spanId) {
        for (MockTrace trace : mockTracer.traces().values()) {
            for (Span span : trace.spans()) {
                MockSpanAdapter mock = (MockSpanAdapter) span;
                if (spanId.equals(mock.getTag("spanid"))) {
                    return mock;
                }
            }
        }
        throw new AssertionError("no span with id " + spanId);
    }

    private Processor capture(String key) {
        return exchange -> captured.put(key, new Captured(exchange, mockTracer));
    }

    @Override
    protected RoutesBuilder createRouteBuilder() {
        return new RouteBuilder() {
            @Override
            public void configure() {
                from("timer:top?repeatCount=1&delay=-1").routeId("top")
                        .removeHeaders("*")
                        .process(capture("top"))
                        .to("mock:top");

                from("timer:nested?repeatCount=1&delay=-1").routeId("nested")
                        .setBody(constant(List.of("a")))
                        .split(body())
                            .removeHeaders("*")
                            .process(capture("nested"))
                        .end()
                        .to("mock:nested");
            }
        };
    }

    private static final class Captured {
        private final String traceId;
        private final String spanId;
        private final MockSpanAdapter activeSpan;

        private Captured(Exchange exchange, MockTracer tracer) {
            this.traceId = exchange.getMessage().getHeader("CAMEL_TRACE_ID", String.class);
            this.spanId = exchange.getMessage().getHeader("CAMEL_SPAN_ID", String.class);
            this.activeSpan = (MockSpanAdapter) tracer.getSpanStorageManager().peek(exchange);
        }
    }
}
