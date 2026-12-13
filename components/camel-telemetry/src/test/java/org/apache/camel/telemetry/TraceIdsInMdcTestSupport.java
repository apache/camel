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
import org.apache.camel.Processor;
import org.apache.camel.RoutesBuilder;
import org.apache.camel.builder.RouteBuilder;
import org.apache.camel.component.mock.MockEndpoint;
import org.apache.camel.mdc.MDCService;
import org.apache.camel.telemetry.mock.MockSpanAdapter;
import org.apache.camel.telemetry.mock.MockTracer;
import org.apache.camel.test.junit6.ExchangeTestSupport;
import org.junit.jupiter.api.Test;
import org.slf4j.MDC;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;

/**
 * The trace ids are in the MDC of the first step after the message lost its headers, whatever the order in which
 * camel-mdc and the tracer wrap the steps: camel-main registers the tracer first, Camel Spring Boot camel-mdc first.
 */
public abstract class TraceIdsInMdcTestSupport extends ExchangeTestSupport {

    private final Map<String, Seen> seen = new ConcurrentHashMap<>();
    private MockTracer mockTracer;

    /**
     * Whether camel-mdc registers its intercept strategy before the tracer, and so wraps the steps outside it.
     */
    protected abstract boolean mdcFirst();

    @Override
    protected CamelContext createCamelContext() throws Exception {
        CamelContext context = super.createCamelContext();
        MDCService mdcService = new MDCService();
        mdcService.setCustomExchangeHeaders("CAMEL_TRACE_ID,CAMEL_SPAN_ID");
        CamelContextAware.trySetCamelContext(mdcService, context);
        mockTracer = new MockTracer();
        mockTracer.setTraceHeadersInclusion(true);
        mockTracer.setDisableCoreProcessors(true);
        CamelContextAware.trySetCamelContext(mockTracer, context);
        if (mdcFirst()) {
            mdcService.init(context);
            mockTracer.init(context);
        } else {
            mockTracer.init(context);
            mdcService.init(context);
        }
        return context;
    }

    @Test
    void idsAreInTheMdcInOnExceptionWithUseOriginalMessage() throws Exception {
        MockEndpoint mock = getMockEndpoint("mock:dead");
        mock.expectedMessageCount(1);
        mock.assertIsSatisfied(context);

        assertIdsOfRouteSpanInMdc(seen.get("onException"));
    }

    @Test
    void idsAreInTheMdcAfterRemoveHeaders() throws Exception {
        MockEndpoint mock = getMockEndpoint("mock:removed");
        mock.expectedMessageCount(1);
        mock.assertIsSatisfied(context);

        assertIdsOfRouteSpanInMdc(seen.get("removeHeaders"));
    }

    private static void assertIdsOfRouteSpanInMdc(Seen s) {
        assertNotNull(s, "the processor did not run");
        // the premise: the message has no ids, so the MDC got them from the exchange
        assertNull(s.traceIdHeader);
        assertNotNull(s.activeSpan, "no active span on the exchange");
        assertEquals(Op.EVENT_RECEIVED.toString(), s.activeSpan.getTag(TagConstants.OP));
        assertEquals(s.activeSpan.getTag("traceid"), s.traceIdInMdc);
        assertEquals(s.activeSpan.getTag("spanid"), s.spanIdInMdc);
    }

    private Processor see(String key) {
        return exchange -> seen.put(key, new Seen(
                exchange.getMessage().getHeader("CAMEL_TRACE_ID", String.class),
                MDC.get("CAMEL_TRACE_ID"), MDC.get("CAMEL_SPAN_ID"),
                (MockSpanAdapter) mockTracer.getSpanStorageManager().peek(exchange)));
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
                        .to("mock:removed");
            }
        };
    }

    private record Seen(String traceIdHeader, String traceIdInMdc, String spanIdInMdc, MockSpanAdapter activeSpan) {
    }
}
