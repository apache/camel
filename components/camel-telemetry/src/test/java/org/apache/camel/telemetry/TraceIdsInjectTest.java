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

import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicInteger;

import org.apache.camel.CamelContext;
import org.apache.camel.CamelContextAware;
import org.apache.camel.Exchange;
import org.apache.camel.ExchangePropertyKey;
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
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;

/**
 * Reading the ids of a span runs the propagators of the tracer (inject), so the tracer reads them once per span and
 * keeps them on the span stack. A failure to read them must not fail the route, nor keep a span from being closed.
 */
public class TraceIdsInjectTest extends ExchangeTestSupport {

    private final Map<Span, AtomicInteger> injects = Collections.synchronizedMap(new IdentityHashMap<>());
    private final Map<String, String> keptTraceIds = new ConcurrentHashMap<>();
    private volatile boolean failInject;
    private MockTracer mockTracer;

    @Override
    protected CamelContext createCamelContext() throws Exception {
        CamelContext context = super.createCamelContext();
        mockTracer = new MockTracer() {
            @Override
            protected void initTracer() {
                super.initTracer();
                setSpanLifecycleManager(new CountingLifecycleManager(getSpanLifecycleManager()));
            }
        };
        mockTracer.setTraceHeadersInclusion(true);
        CamelContextAware.trySetCamelContext(mockTracer, context);
        mockTracer.init(context);
        return context;
    }

    @Test
    void idsAreReadOncePerSpan() throws Exception {
        MockEndpoint mock = getMockEndpoint("mock:result");
        mock.expectedMessageCount(1);

        template.sendBody("direct:start", "Hello");

        MockEndpoint.assertIsSatisfied(context);
        MockTrace trace = singleTrace();
        for (Span span : trace.spans()) {
            MockSpanAdapter s = (MockSpanAdapter) span;
            int count = injects.getOrDefault(span, new AtomicInteger()).get();
            if (Op.EVENT_PROCESS.toString().equals(s.getTag(TagConstants.OP))) {
                // the filter span: its ids only, read when it was pushed
                assertEquals(1, count, "injects for " + s);
            } else {
                // a route or endpoint span: its ids, and once more for its headers. The pulls of the spans above it
                // do not read its ids again
                assertEquals(2, count, "injects for " + s);
            }
        }
        assertNotNull(keptTraceIds.get("afterFilter"));
    }

    @Test
    void failingInjectDoesNotFailTheRouteNorKeepSpansOpen() throws Exception {
        failInject = true;
        MockEndpoint mock = getMockEndpoint("mock:result");
        mock.expectedMessageCount(1);

        Exchange out = template.send("direct:start", e -> e.getMessage().setBody("Hello"));

        MockEndpoint.assertIsSatisfied(context);
        assertNull(out.getException());
        // no ids could be read, so none are kept
        assertFalse(keptTraceIds.containsKey("afterFilter"));
        for (Span span : singleTrace().spans()) {
            assertEquals("true", ((MockSpanAdapter) span).getTag("isDone"), "span not closed: " + span);
        }
    }

    private MockTrace singleTrace() {
        Map<String, MockTrace> traces = mockTracer.traces();
        assertEquals(1, traces.size());
        return traces.values().iterator().next();
    }

    private Processor keepTraceId(String key) {
        return exchange -> {
            String traceId = exchange.getProperty(ExchangePropertyKey.TELEMETRY_TRACE_ID, String.class);
            if (traceId != null) {
                keptTraceIds.put(key, traceId);
            }
        };
    }

    @Override
    protected RoutesBuilder createRouteBuilder() {
        return new RouteBuilder() {
            @Override
            public void configure() {
                from("direct:start").routeId("start")
                        .filter(constant(true))
                            .process(keepTraceId("inFilter"))
                        .end()
                        .process(keepTraceId("afterFilter"))
                        .to("mock:result");
            }
        };
    }

    private final class CountingLifecycleManager implements SpanLifecycleManager {
        private final SpanLifecycleManager delegate;

        private CountingLifecycleManager(SpanLifecycleManager delegate) {
            this.delegate = delegate;
        }

        @Override
        public Span create(String spanName, String spanKind, Span parent, SpanContextPropagationExtractor extractor) {
            return delegate.create(spanName, spanKind, parent, extractor);
        }

        @Override
        public void activate(Span span) {
            delegate.activate(span);
        }

        @Override
        public void deactivate(Span span) {
            delegate.deactivate(span);
        }

        @Override
        public void close(Span span) {
            delegate.close(span);
        }

        @Override
        public void inject(Span span, SpanContextPropagationInjector injector, boolean includeTracing) {
            injects.computeIfAbsent(span, s -> new AtomicInteger()).incrementAndGet();
            if (failInject) {
                throw new IllegalStateException("forced inject failure");
            }
            delegate.inject(span, injector, includeTracing);
        }
    }
}
