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
import java.util.concurrent.ExecutorService;

import org.apache.camel.AsyncCallback;
import org.apache.camel.CamelContext;
import org.apache.camel.CamelContextAware;
import org.apache.camel.Exchange;
import org.apache.camel.ExchangePropertyKey;
import org.apache.camel.Processor;
import org.apache.camel.RoutesBuilder;
import org.apache.camel.builder.RouteBuilder;
import org.apache.camel.component.mock.MockEndpoint;
import org.apache.camel.support.AsyncProcessorSupport;
import org.apache.camel.telemetry.mock.MockSpanAdapter;
import org.apache.camel.telemetry.mock.MockTrace;
import org.apache.camel.telemetry.mock.MockTracer;
import org.apache.camel.test.junit6.ExchangeTestSupport;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * The ids kept on the exchange always name the span that is current, so a log line never points to a span that has
 * ended, or to another trace. With processor spans, inside process() that is the step's own span.
 */
public class TraceIdsFollowCurrentSpanTest extends ExchangeTestSupport {

    private final Map<String, Captured> captured = new ConcurrentHashMap<>();
    private MockTracer mockTracer;
    private ExecutorService asyncStepExecutor;

    @Override
    protected CamelContext createCamelContext() throws Exception {
        CamelContext context = super.createCamelContext();
        mockTracer = new MockTracer();
        mockTracer.setTraceHeadersInclusion(true);
        mockTracer.setTraceProcessors(true);
        CamelContextAware.trySetCamelContext(mockTracer, context);
        mockTracer.init(context);
        // owned by the context: shut down when the context stops
        asyncStepExecutor = context.getExecutorServiceManager().newSingleThreadExecutor(this, "async-step");
        return context;
    }

    @Test
    void idsAreThoseOfTheStepSpan() throws Exception {
        MockEndpoint mock = getMockEndpoint("mock:top");
        mock.expectedMessageCount(1);
        MockEndpoint.assertIsSatisfied(context);

        Captured c = assertIdsOfStepSpan(captured.get("top"));
        assertEquals(Op.EVENT_RECEIVED.toString(), parentOf(c).getTag(TagConstants.OP));
    }

    @Test
    void idsInsideSplitAreInTheSplitSpan() throws Exception {
        MockEndpoint mock = getMockEndpoint("mock:nested");
        mock.expectedMessageCount(1);
        MockEndpoint.assertIsSatisfied(context);

        Captured c = assertIdsOfStepSpan(captured.get("nested"));
        // the step's span is a child of the split span, not of the route span
        assertEquals(Op.EVENT_PROCESS.toString(), parentOf(c).getTag(TagConstants.OP));
    }

    @Test
    void idsInsideMulticastAreThoseOfTheStepInTheBranch() throws Exception {
        MockEndpoint mock = getMockEndpoint("mock:multicast");
        mock.expectedMessageCount(1);
        MockEndpoint.assertIsSatisfied(context);

        // the copy of the exchange carries the span stack and the kept ids together; the step runs in the route of the
        // branch, so its span is a child of that route's span
        Captured c = assertIdsOfStepSpan(captured.get("multicast"));
        assertEquals(Op.EVENT_RECEIVED.toString(), parentOf(c).getTag(TagConstants.OP));
    }

    @Test
    void idsInsideWireTapAreThoseOfTheTappedStep() throws Exception {
        MockEndpoint mock = getMockEndpoint("mock:tapped");
        mock.expectedMessageCount(1);
        MockEndpoint.assertIsSatisfied(context);

        // the tapped exchange runs on its own thread, possibly after the spans of the original route have ended
        assertIdsOfStepSpan(captured.get("tapped"));
    }

    @Test
    void idsAfterAsyncStepAreThoseOfTheNextStep() throws Exception {
        MockEndpoint mock = getMockEndpoint("mock:async");
        mock.expectedMessageCount(1);
        MockEndpoint.assertIsSatisfied(context);

        // the async step completes on its own thread, and callback.done runs the next step there: the ids must have
        // followed the span stack on that path too
        Captured c = assertIdsOfStepSpan(captured.get("async"));
        assertTrue(c.threadName.contains("async-step"), "the next step did not run on the async step's thread");
        assertEquals(Op.EVENT_RECEIVED.toString(), parentOf(c).getTag(TagConstants.OP));
    }

    private static Captured assertIdsOfStepSpan(Captured c) {
        assertNotNull(c, "the processor did not run");
        assertNotNull(c.activeSpan, "no active span on the exchange");
        // process() is traced, so the current span is the step's own span
        assertEquals(Op.EVENT_PROCESS.toString(), c.activeSpan.getTag(TagConstants.OP));
        assertEquals(c.activeSpan.getTag("traceid"), c.traceIdProperty);
        assertEquals(c.activeSpan.getTag("spanid"), c.spanIdProperty);
        return c;
    }

    private MockSpanAdapter parentOf(Captured c) {
        String parentId = (String) c.activeSpan.getTag("parentSpan");
        assertNotNull(parentId, "the step's span has no parent");
        for (MockTrace trace : mockTracer.traces().values()) {
            for (Span span : trace.spans()) {
                MockSpanAdapter mock = (MockSpanAdapter) span;
                if (parentId.equals(mock.getTag("spanid"))) {
                    return mock;
                }
            }
        }
        throw new AssertionError("no span with id " + parentId);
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

                from("timer:multicast?repeatCount=1&delay=-1").routeId("multicast")
                        .multicast().parallelProcessing()
                            .to("direct:branch")
                        .end()
                        .to("mock:multicast");

                from("direct:branch").routeId("branch")
                        .removeHeaders("*")
                        .process(capture("multicast"));

                from("timer:wireTap?repeatCount=1&delay=-1").routeId("wireTap")
                        .wireTap("direct:tapped")
                        .removeHeaders("*");

                from("direct:tapped").routeId("tapped")
                        .removeHeaders("*")
                        .process(capture("tapped"))
                        .to("mock:tapped");

                from("timer:async?repeatCount=1&delay=-1").routeId("async")
                        .process(new RemoveHeadersOnAnotherThread())
                        .process(capture("async"))
                        .to("mock:async");
            }
        };
    }

    /**
     * Removes the headers and completes on another thread, as an asynchronous processor (such as a non-blocking client)
     * does.
     */
    private final class RemoveHeadersOnAnotherThread extends AsyncProcessorSupport {
        @Override
        public boolean process(Exchange exchange, AsyncCallback callback) {
            asyncStepExecutor.execute(() -> {
                exchange.getMessage().removeHeaders("*");
                callback.done(false);
            });
            return false;
        }
    }

    private static final class Captured {
        private final String threadName;
        private final String traceIdProperty;
        private final String spanIdProperty;
        private final MockSpanAdapter activeSpan;

        private Captured(Exchange exchange, MockTracer tracer) {
            this.threadName = Thread.currentThread().getName();
            this.traceIdProperty = exchange.getProperty(ExchangePropertyKey.TELEMETRY_TRACE_ID, String.class);
            this.spanIdProperty = exchange.getProperty(ExchangePropertyKey.TELEMETRY_SPAN_ID, String.class);
            this.activeSpan = (MockSpanAdapter) tracer.getSpanStorageManager().peek(exchange);
        }
    }
}
