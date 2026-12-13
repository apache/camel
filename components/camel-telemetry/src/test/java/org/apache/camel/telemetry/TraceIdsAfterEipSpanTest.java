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
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;

/**
 * An EIP such as filter has its own span by default, while process() has none. A step after the EIP block must not see
 * the ids of the EIP span, which has ended: the log line would point to a closed span, or, when the route has no span,
 * to another trace.
 */
public class TraceIdsAfterEipSpanTest extends ExchangeTestSupport {

    private final Map<String, Captured> captured = new ConcurrentHashMap<>();
    private MockTracer mockTracer;

    @Override
    protected CamelContext createCamelContext() throws Exception {
        CamelContext context = super.createCamelContext();
        mockTracer = new MockTracer();
        mockTracer.setTraceHeadersInclusion(true);
        // no route span for this consumer: each top-level EIP span then starts its own trace
        mockTracer.setExcludePatterns("timer://excluded*");
        CamelContextAware.trySetCamelContext(mockTracer, context);
        mockTracer.init(context);
        return context;
    }

    @Test
    void idsAfterAFilterBlockAreThoseOfTheRouteSpan() throws Exception {
        MockEndpoint mock = getMockEndpoint("mock:filter");
        mock.expectedMessageCount(1);
        MockEndpoint.assertIsSatisfied(context);

        Captured inFilter = captured.get("inFilter");
        Captured after = captured.get("afterFilter");
        assertNotNull(inFilter, "the processor in the filter did not run");
        assertNotNull(after, "the processor after the filter did not run");
        // the premise: inside the block, the filter span is the current span and the ids are its own
        assertEquals(Op.EVENT_PROCESS.toString(), inFilter.activeSpan.getTag(TagConstants.OP));
        assertEquals(inFilter.activeSpan.getTag("spanid"), inFilter.spanIdProperty);
        // after the block, the filter span has ended and the route span is current again
        assertNull(after.traceIdHeader);
        assertEquals(Op.EVENT_RECEIVED.toString(), after.activeSpan.getTag(TagConstants.OP));
        assertEquals(after.activeSpan.getTag("traceid"), after.traceIdProperty);
        assertEquals(after.activeSpan.getTag("spanid"), after.spanIdProperty);
    }

    @Test
    void idsAfterAFilterBlockWithoutRouteSpanAreGone() throws Exception {
        MockEndpoint mock = getMockEndpoint("mock:excluded");
        mock.expectedMessageCount(1);
        MockEndpoint.assertIsSatisfied(context);

        Captured inFilter = captured.get("excludedInFilter");
        Captured after = captured.get("excludedAfterFilter");
        assertNotNull(inFilter, "the processor in the filter did not run");
        assertNotNull(after, "the processor after the filter did not run");
        // the premise: the filter span is the root of its own trace, and no span is current after the block
        assertNull(inFilter.activeSpan.getTag("parentSpan"));
        assertEquals(inFilter.activeSpan.getTag("traceid"), inFilter.traceIdProperty);
        assertNull(after.activeSpan);
        // so there are no ids to log, rather than those of the filter's trace
        assertNull(after.traceIdProperty);
        assertNull(after.spanIdProperty);
    }

    @Test
    void idsAfterAnEipThatCompletesOnAnotherThreadAreThoseOfTheRouteSpan() throws Exception {
        MockEndpoint mock = getMockEndpoint("mock:async");
        mock.expectedMessageCount(1);
        MockEndpoint.assertIsSatisfied(context);

        Captured after = captured.get("afterAsyncDelay");
        assertNotNull(after, "the processor after the delay did not run");
        // the delay span ends on the thread that completes it, and the route continues there: the pull on that thread
        // must restore the ids of the route span
        assertEquals(Op.EVENT_RECEIVED.toString(), after.activeSpan.getTag(TagConstants.OP));
        assertEquals(after.activeSpan.getTag("traceid"), after.traceIdProperty);
        assertEquals(after.activeSpan.getTag("spanid"), after.spanIdProperty);
    }

    private Processor capture(String key) {
        return exchange -> captured.put(key, new Captured(exchange, mockTracer));
    }

    @Override
    protected RoutesBuilder createRouteBuilder() {
        return new RouteBuilder() {
            @Override
            public void configure() {
                from("timer:filter?repeatCount=1&delay=-1").routeId("filter")
                        .filter(constant(true))
                            .removeHeaders("*")
                            .process(capture("inFilter"))
                        .end()
                        .process(capture("afterFilter"))
                        .to("mock:filter");

                from("timer:async?repeatCount=1&delay=-1").routeId("async")
                        .delay(1).asyncDelayed()
                        .process(capture("afterAsyncDelay"))
                        .to("mock:async");

                from("timer:excluded?repeatCount=1&delay=-1").routeId("excluded")
                        .filter(constant(true))
                            .process(capture("excludedInFilter"))
                        .end()
                        .process(capture("excludedAfterFilter"))
                        .to("mock:excluded");
            }
        };
    }

    private static final class Captured {
        private final String traceIdHeader;
        private final String traceIdProperty;
        private final String spanIdProperty;
        private final MockSpanAdapter activeSpan;

        private Captured(Exchange exchange, MockTracer tracer) {
            this.traceIdHeader = exchange.getMessage().getHeader("CAMEL_TRACE_ID", String.class);
            this.traceIdProperty = exchange.getProperty(ExchangePropertyKey.TELEMETRY_TRACE_ID, String.class);
            this.spanIdProperty = exchange.getProperty(ExchangePropertyKey.TELEMETRY_SPAN_ID, String.class);
            this.activeSpan = (MockSpanAdapter) tracer.getSpanStorageManager().peek(exchange);
        }
    }
}
