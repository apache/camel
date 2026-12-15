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

import org.apache.camel.CamelContext;
import org.apache.camel.CamelContextAware;
import org.apache.camel.Exchange;
import org.apache.camel.ExchangePropertyKey;
import org.apache.camel.RoutesBuilder;
import org.apache.camel.builder.RouteBuilder;
import org.apache.camel.component.mock.MockEndpoint;
import org.apache.camel.telemetry.mock.MockTracer;
import org.apache.camel.test.junit6.ExchangeTestSupport;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Without traceHeadersInclusion the tracer must not add the trace and span id headers, and must not keep the ids on the
 * exchange either: camel-mdc would otherwise log ids that the user did not ask for.
 */
public class TraceHeadersNotIncludedTest extends ExchangeTestSupport {

    private MockTracer mockTracer;

    @Override
    protected CamelContext createCamelContext() throws Exception {
        CamelContext context = super.createCamelContext();
        mockTracer = new MockTracer();
        mockTracer.setDisableCoreProcessors(true);
        CamelContextAware.trySetCamelContext(mockTracer, context);
        mockTracer.init(context);
        return context;
    }

    @Test
    void headersAreNotAddedAfterRemoveHeaders() throws Exception {
        MockEndpoint mock = getMockEndpoint("mock:result");
        mock.expectedMessageCount(1);
        mock.assertIsSatisfied(context);

        Exchange received = mock.getExchanges().get(0);
        Map<String, Object> headers = received.getMessage().getHeaders();
        // positive control: tracing ran (the endpoint span injected its propagation header), so the ids are missing
        // because of the option and not because nothing was traced
        assertFalse(mockTracer.traces().isEmpty());
        assertTrue(headers.containsKey("traceparent"));
        assertFalse(headers.containsKey("CAMEL_TRACE_ID"));
        assertFalse(headers.containsKey("CAMEL_SPAN_ID"));
        // the route span is still open when mock:result receives the exchange, so the ids would be kept here
        assertNull(received.getProperty(ExchangePropertyKey.TELEMETRY_TRACE_ID));
        assertNull(received.getProperty(ExchangePropertyKey.TELEMETRY_SPAN_ID));
    }

    @Override
    protected RoutesBuilder createRouteBuilder() {
        return new RouteBuilder() {
            @Override
            public void configure() {
                from("timer:start?repeatCount=1&delay=-1")
                        .removeHeaders("*")
                        .log("after removeHeaders")
                        .to("mock:result");
            }
        };
    }
}
