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
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

import org.apache.camel.CamelContext;
import org.apache.camel.CamelContextAware;
import org.apache.camel.Exchange;
import org.apache.camel.NamedNode;
import org.apache.camel.Processor;
import org.apache.camel.RoutesBuilder;
import org.apache.camel.builder.RouteBuilder;
import org.apache.camel.component.mock.MockEndpoint;
import org.apache.camel.model.ModelCamelContext;
import org.apache.camel.telemetry.mock.MockSpanAdapter;
import org.apache.camel.telemetry.mock.MockTracer;
import org.apache.camel.test.junit6.ExchangeTestSupport;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * The trace and span id headers are what camel-mdc copies into the MDC. When the message loses them
 * (useOriginalMessage, removeHeaders), the steps up to the next endpoint must still see the ids of the span that is
 * active on the exchange, otherwise their log lines (often the one of the failure) have no trace id.
 */
public class TraceHeadersRestoreTest extends ExchangeTestSupport {

    private final Map<String, Captured> captured = new ConcurrentHashMap<>();
    // the routes in which a step began with no CAMEL_TRACE_ID on the message, so the ids came from the restore
    private final Set<String> missingBeforeStep = ConcurrentHashMap.newKeySet();
    private MockTracer mockTracer;

    @Override
    protected CamelContext createCamelContext() throws Exception {
        CamelContext context = super.createCamelContext();
        mockTracer = new MockTracer() {
            @Override
            protected void restoreTraceHeaders(Exchange exchange) {
                if (exchange.getMessage().getHeader("CAMEL_TRACE_ID") == null && exchange.getFromRouteId() != null) {
                    missingBeforeStep.add(exchange.getFromRouteId());
                }
                super.restoreTraceHeaders(exchange);
            }
        };
        mockTracer.setTraceHeadersInclusion(true);
        mockTracer.setDisableCoreProcessors(true);
        CamelContextAware.trySetCamelContext(mockTracer, context);
        mockTracer.init(context);
        return context;
    }

    @Test
    void headersAreRestoredInOnExceptionWithUseOriginalMessage() throws Exception {
        MockEndpoint mock = getMockEndpoint("mock:dead");
        mock.expectedMessageCount(1);
        mock.assertIsSatisfied(context);

        // the premise of the scenario: the message that useOriginalMessage put back did not have the ids
        assertTrue(missingBeforeStep.contains("onException"));
        assertHeadersMatchActiveSpan(captured.get("onException"));
    }

    @Test
    void headersAreRestoredAfterRemoveHeaders() throws Exception {
        MockEndpoint mock = getMockEndpoint("mock:removed");
        mock.expectedMessageCount(1);
        mock.assertIsSatisfied(context);

        assertTrue(missingBeforeStep.contains("removeHeaders"));
        Captured c = captured.get("removeHeaders");
        assertHeadersMatchActiveSpan(c);
        // only the two ids: a propagation header that the route removed is not put back before an endpoint is called
        assertFalse(c.hasTraceparent);
    }

    @Test
    void headersAreRestoredByTheBlockingProcess() throws Exception {
        // the blocking process(Exchange) of the processor that traces the step, which routing does not call
        NamedNode node = ((ModelCamelContext) context).getRouteDefinition("removeHeaders").getOutputs().get(1);
        Processor traced = new TraceProcessorsInterceptStrategy(mockTracer).wrapProcessorInInterceptors(context, node,
                capture("blocking"), null);
        Exchange exchange = createExchangeWithBody("my-body");
        MockSpanAdapter span = MockSpanAdapter.buildSpan("enclosing");
        span.setTag("traceid", "blocking-trace");
        span.setTag("spanid", "blocking-span");
        mockTracer.getSpanStorageManager().push(exchange, span);

        traced.process(exchange);

        Captured c = captured.get("blocking");
        assertNotNull(c, "the processor did not run");
        assertEquals("blocking-trace", c.traceId);
        assertEquals("blocking-span", c.spanId);
    }

    @Test
    void presentHeaderIsNotOverwritten() throws Exception {
        MockEndpoint mock = getMockEndpoint("mock:custom");
        mock.expectedMessageCount(1);
        mock.assertIsSatisfied(context);

        Captured c = captured.get("custom");
        assertNotNull(c);
        // a CAMEL_TRACE_ID set on the message is kept: the tracer restores the ids only when it is missing
        assertEquals("my-trace-id", c.traceId);
        assertFalse(missingBeforeStep.contains("custom"));
    }

    private static void assertHeadersMatchActiveSpan(Captured c) {
        assertNotNull(c, "the processor did not run");
        assertNotNull(c.activeSpan, "no active span on the exchange");
        // the route span: traceProcessors is off and core processors are disabled, so no processor span is open when
        // process() runs, and the restored ids are those of the route span
        assertEquals(Op.EVENT_RECEIVED.toString(), c.activeSpan.getTag(TagConstants.OP));
        assertEquals(c.activeSpan.getTag("traceid"), c.traceId);
        assertEquals(c.activeSpan.getTag("spanid"), c.spanId);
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

                from("timer:custom?repeatCount=1&delay=-1").routeId("custom")
                        .setHeader("CAMEL_TRACE_ID", constant("my-trace-id"))
                        .process(capture("custom"))
                        .to("mock:custom");
            }
        };
    }

    private static final class Captured {
        // the header names instead of the constants on purpose, they are documented for camel-mdc
        private final String traceId;
        private final String spanId;
        private final boolean hasTraceparent;
        private final MockSpanAdapter activeSpan;

        private Captured(Exchange exchange, MockTracer tracer) {
            this.traceId = exchange.getMessage().getHeader("CAMEL_TRACE_ID", String.class);
            this.spanId = exchange.getMessage().getHeader("CAMEL_SPAN_ID", String.class);
            this.hasTraceparent = exchange.getMessage().getHeaders().containsKey("traceparent");
            this.activeSpan = (MockSpanAdapter) tracer.getSpanStorageManager().peek(exchange);
        }
    }
}
