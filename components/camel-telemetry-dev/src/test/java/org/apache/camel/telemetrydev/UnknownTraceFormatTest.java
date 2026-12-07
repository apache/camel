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
package org.apache.camel.telemetrydev;

import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.concurrent.TimeUnit;

import org.apache.camel.CamelContext;
import org.apache.camel.CamelContextAware;
import org.apache.camel.RoutesBuilder;
import org.apache.camel.builder.RouteBuilder;
import org.junit.jupiter.api.Test;

import static org.awaitility.Awaitility.await;
import static org.junit.jupiter.api.Assertions.assertFalse;

/**
 * Regression test for CAMEL-27988: an unknown traceFormat must not cause a NullPointerException when a trace completes.
 * The fix is to fall back to DevTraceFormatDefault in the switch default branch.
 */
class UnknownTraceFormatTest extends TelemetryDevTracerTestSupport {

    @Override
    protected CamelContext createCamelContext() throws Exception {
        TelemetryDevTracer tst = new TelemetryDevTracer();
        // "bogus" is not a known format; prior to the fix this left stf null,
        // causing an NPE in close() when stf.format(trace) was called.
        tst.setTraceFormat("bogus");
        tst.setDisableCoreProcessors(true);
        CamelContext context = super.createCamelContext();
        CamelContextAware.trySetCamelContext(tst, context);
        tst.init(context);
        return context;
    }

    @Test
    void testUnknownTraceFormatFallsBackToDefault() {
        // Before the fix, the NPE in close() was caught by the tracer infrastructure and logged,
        // so assertDoesNotThrow would pass even without the fix. Instead, verify that the trace
        // is actually written to the log file (which only happens if stf is non-null).
        template.sendBody("direct:start", "Hello!");
        Path traces = Paths.get("target/telemetry-traces.log");
        await().atMost(10, TimeUnit.SECONDS)
                .untilAsserted(() -> assertFalse(Files.readAllLines(traces).isEmpty()));
    }

    @Override
    protected RoutesBuilder createRouteBuilder() {
        return new RouteBuilder() {
            @Override
            public void configure() {
                from("direct:start")
                        .routeId("start")
                        .log("A message")
                        .to("log:info");
            }
        };
    }
}
