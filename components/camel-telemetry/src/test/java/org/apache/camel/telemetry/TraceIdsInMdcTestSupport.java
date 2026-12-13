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
import org.apache.camel.Processor;
import org.apache.camel.RoutesBuilder;
import org.apache.camel.builder.RouteBuilder;
import org.apache.camel.component.mock.MockEndpoint;
import org.apache.camel.mdc.MDCService;
import org.apache.camel.spi.CamelLogger;
import org.apache.camel.spi.LogListener;
import org.apache.camel.telemetry.mock.MockSpanAdapter;
import org.apache.camel.telemetry.mock.MockTrace;
import org.apache.camel.telemetry.mock.MockTracer;
import org.apache.camel.test.junit6.ExchangeTestSupport;
import org.junit.jupiter.api.Test;
import org.slf4j.MDC;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;

/**
 * The trace ids in the MDC of the steps after the message lost its headers, in both orders in which camel-mdc and the
 * tracer can wrap the steps (camel-main registers the tracer first, Camel Spring Boot camel-mdc first), with and
 * without processor spans. The MDC must name a span that is current, never one that has ended or one of another trace.
 */
public abstract class TraceIdsInMdcTestSupport extends ExchangeTestSupport {

    private final Map<String, Seen> seen = new ConcurrentHashMap<>();
    private MockTracer mockTracer;

    /**
     * Whether camel-mdc registers its intercept strategy before the tracer, and so wraps the steps outside it.
     */
    protected abstract boolean mdcFirst();

    protected abstract boolean traceProcessors();

    @Override
    protected CamelContext createCamelContext() throws Exception {
        CamelContext context = super.createCamelContext();
        MDCService mdcService = new MDCService();
        mdcService.setCustomExchangeHeaders("CAMEL_TRACE_ID,CAMEL_SPAN_ID");
        CamelContextAware.trySetCamelContext(mdcService, context);
        mockTracer = new MockTracer();
        mockTracer.setTraceHeadersInclusion(true);
        mockTracer.setTraceProcessors(traceProcessors());
        // no route span for this consumer: each top-level EIP span then starts its own trace
        mockTracer.setExcludePatterns("timer://excluded*");
        CamelContextAware.trySetCamelContext(mockTracer, context);
        if (mdcFirst()) {
            mdcService.init(context);
            mockTracer.init(context);
        } else {
            mockTracer.init(context);
            mdcService.init(context);
        }
        // after the log listener of camel-mdc, so it sees the MDC that camel-mdc set for the log EIP
        context.getCamelContextExtension().addLogListener(new SeeOnLog());
        return context;
    }

    @Test
    void idsInOnExceptionWithUseOriginalMessage() throws Exception {
        MockEndpoint mock = getMockEndpoint("mock:dead");
        mock.expectedMessageCount(1);
        MockEndpoint.assertIsSatisfied(context);

        assertIdsOfCurrentSpan(seen.get("onException"));
    }

    @Test
    void idsAfterRemoveHeaders() throws Exception {
        MockEndpoint mock = getMockEndpoint("mock:removed");
        mock.expectedMessageCount(1);
        MockEndpoint.assertIsSatisfied(context);

        assertIdsOfCurrentSpan(seen.get("removeHeaders"));
        // the log EIP has its own span, and camel-mdc sets the MDC again while it logs: its own span, in either order
        Seen log = seen.get("log");
        assertNotNull(log, "the log EIP did not log");
        assertEquals(log.activeSpan.getTag("traceid"), log.traceIdInMdc);
        assertEquals(log.activeSpan.getTag("spanid"), log.spanIdInMdc);
    }

    @Test
    void noIdsOfAnotherTraceAfterAnEipBlockWithoutRouteSpan() throws Exception {
        MockEndpoint mock = getMockEndpoint("mock:excluded");
        mock.expectedMessageCount(1);
        MockEndpoint.assertIsSatisfied(context);

        Seen inFilter = seen.get("excludedInFilter");
        Seen after = seen.get("excludedAfterFilter");
        assertNotNull(inFilter, "the processor in the filter did not run");
        assertNotNull(after, "the processor after the filter did not run");
        // the filter span has ended: the MDC never has the ids of its trace after the block
        String filterTrace = (String) inFilter.activeSpan.getTag("traceid");
        assertNotNull(filterTrace);
        if (traceProcessors() && !mdcFirst()) {
            // the step's own span, which starts a trace of its own, is pushed before camel-mdc sets the MDC
            assertIdsOfSpan(after, after.activeSpan);
        } else {
            // no span is current when camel-mdc sets the MDC
            assertNull(after.traceIdInMdc);
            assertNull(after.spanIdInMdc);
        }
    }

    // the ids in the MDC of a process() step are those of the span that is current when camel-mdc sets the MDC: the
    // step's own span when it has one and the tracer wraps outside camel-mdc, otherwise the enclosing span
    private void assertIdsOfCurrentSpan(Seen s) {
        assertNotNull(s, "the processor did not run");
        // the premise: the message has no ids, so the MDC got them from the exchange
        assertNull(s.traceIdHeader);
        assertNotNull(s.activeSpan, "no active span on the exchange");
        MockSpanAdapter expected = traceProcessors() && mdcFirst()
                ? spanById((String) s.activeSpan.getTag("parentSpan"))
                : s.activeSpan;
        assertIdsOfSpan(s, expected);
    }

    private static void assertIdsOfSpan(Seen s, MockSpanAdapter span) {
        assertEquals(span.getTag("traceid"), s.traceIdInMdc);
        assertEquals(span.getTag("spanid"), s.spanIdInMdc);
    }

    private MockSpanAdapter spanById(String spanId) {
        assertNotNull(spanId, "the span has no parent");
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

    private Processor see(String key) {
        return exchange -> seen.put(key, new Seen(exchange, mockTracer));
    }

    private final class SeeOnLog implements LogListener {
        @Override
        public String onLog(Exchange exchange, CamelLogger camelLogger, String message) {
            if ("log-step".equals(message)) {
                seen.put("log", new Seen(exchange, mockTracer));
            }
            return message;
        }
    }

    @Override
    protected RoutesBuilder createRouteBuilder() {
        return new RouteBuilder() {
            @Override
            public void configure() {
                // the first process() of the onException block: the step that logged without trace id
                from("timer:onException?repeatCount=1&delay=-1").routeId("onException")
                        .onException(IllegalStateException.class).handled(true).useOriginalMessage()
                            .process(see("onException"))
                            .to("mock:dead")
                        .end()
                        .process(exchange -> {
                            throw new IllegalStateException("forced");
                        });

                from("timer:removeHeaders?repeatCount=1&delay=-1").routeId("removeHeaders")
                        .removeHeaders("*")
                        .process(see("removeHeaders"))
                        .log("log-step")
                        .to("mock:removed");

                from("timer:excluded?repeatCount=1&delay=-1").routeId("excluded")
                        .filter(constant(true))
                            .process(see("excludedInFilter"))
                        .end()
                        .process(see("excludedAfterFilter"))
                        .to("mock:excluded");
            }
        };
    }

    private static final class Seen {
        private final String traceIdHeader;
        private final String traceIdInMdc;
        private final String spanIdInMdc;
        private final MockSpanAdapter activeSpan;

        private Seen(Exchange exchange, MockTracer tracer) {
            this.traceIdHeader = exchange.getMessage().getHeader("CAMEL_TRACE_ID", String.class);
            this.traceIdInMdc = MDC.get("CAMEL_TRACE_ID");
            this.spanIdInMdc = MDC.get("CAMEL_SPAN_ID");
            this.activeSpan = (MockSpanAdapter) tracer.getSpanStorageManager().peek(exchange);
        }
    }
}
