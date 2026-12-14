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
package org.apache.camel.mdc;

import java.util.HashMap;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

import org.apache.camel.CamelContext;
import org.apache.camel.CamelContextAware;
import org.apache.camel.Exchange;
import org.apache.camel.Processor;
import org.apache.camel.RoutesBuilder;
import org.apache.camel.builder.RouteBuilder;
import org.apache.camel.test.junit6.ExchangeTestSupport;
import org.junit.jupiter.api.Test;
import org.slf4j.MDC;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

/**
 * The tracer keeps the ids of its current span on the exchange. When CAMEL_TRACE_ID and CAMEL_SPAN_ID are selected
 * headers and the message has lost them, the MDC gets the kept ids, so the log lines of those steps can still be
 * followed to the trace. The exchange properties are set by hand here, as camel-telemetry does.
 */
public class MDCTraceIdsTest extends ExchangeTestSupport {

    // the trace ids in the MDC, as seen by the steps of the routes
    protected final Map<String, Map<String, String>> seen = new ConcurrentHashMap<>();

    @Override
    protected CamelContext createCamelContext() throws Exception {
        MDCService mdcSvc = new MDCService();
        mdcSvc.setCustomExchangeHeaders(customHeaders());
        CamelContext context = super.createCamelContext();
        CamelContextAware.trySetCamelContext(mdcSvc, context);
        mdcSvc.init(context);
        return context;
    }

    protected String customHeaders() {
        return "CAMEL_TRACE_ID,CAMEL_SPAN_ID";
    }

    @Test
    void keptIdsAreUsedWhenTheHeadersAreMissing() {
        template.sendBody("direct:kept", "Hello");

        assertEquals("kept-trace", seen.get("kept").get("CAMEL_TRACE_ID"));
        assertEquals("kept-span", seen.get("kept").get("CAMEL_SPAN_ID"));
    }

    @Test
    void headerWinsAndBothIdsComeFromIt() {
        template.sendBody("direct:header", "Hello");

        // the message has the header: the kept ids are not mixed in, not even for the span id
        assertEquals("header-trace", seen.get("header").get("CAMEL_TRACE_ID"));
        assertEquals("header-span", seen.get("header").get("CAMEL_SPAN_ID"));
    }

    @Test
    void traceIdHeaderSetInsideABlockDoesNotKeepTheSpanIdOfTheEnclosingStep() {
        template.sendBody("direct:block", "Hello");

        // the filter step took both ids from the kept ids. Inside it the route sets only CAMEL_TRACE_ID: the span id
        // of the filter step must not be paired with it, as it is not from the same place
        assertEquals("kept-span", seen.get("block").get("CAMEL_SPAN_ID"));
        assertEquals("header-trace", seen.get("inBlock").get("CAMEL_TRACE_ID"));
        assertNull(seen.get("inBlock").get("CAMEL_SPAN_ID"));
    }

    private Processor see(String name) {
        return e -> {
            Map<String, String> ids = new HashMap<>();
            ids.put("CAMEL_TRACE_ID", MDC.get("CAMEL_TRACE_ID"));
            ids.put("CAMEL_SPAN_ID", MDC.get("CAMEL_SPAN_ID"));
            seen.put(name, ids);
        };
    }

    private static Processor keepIds() {
        return e -> {
            e.setProperty(Exchange.TELEMETRY_TRACE_ID, "kept-trace");
            e.setProperty(Exchange.TELEMETRY_SPAN_ID, "kept-span");
        };
    }

    @Override
    protected RoutesBuilder createRouteBuilder() {
        return new RouteBuilder() {
            @Override
            public void configure() {
                from("direct:kept")
                        .process(keepIds())
                        .process(see("kept"));

                from("direct:header")
                        .process(keepIds())
                        .setHeader("CAMEL_TRACE_ID", constant("header-trace"))
                        .setHeader("CAMEL_SPAN_ID", constant("header-span"))
                        .process(see("header"));

                from("direct:block")
                        .process(keepIds())
                        .filter(constant(true))
                            .process(see("block"))
                            .setHeader("CAMEL_TRACE_ID", constant("header-trace"))
                            .process(see("inBlock"))
                        .end();
            }
        };
    }

}
