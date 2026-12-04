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
package org.apache.camel.opentelemetry2;

import java.util.Map;

import org.apache.camel.console.DevConsole;
import org.apache.camel.support.PluginHelper;
import org.apache.camel.test.junit6.CamelTestSupport;
import org.apache.camel.util.json.JsonObject;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;

class OpenTelemetryDevConsoleTest extends CamelTestSupport {

    @Test
    void testOpenTelemetryConsoleNoExporter() {
        DevConsole con = PluginHelper.getDevConsoleResolver(context).resolveDevConsole("opentelemetry");
        assertNotNull(con);
        assertEquals("camel", con.getGroup());
        assertEquals("opentelemetry", con.getId());

        String text = (String) con.call(DevConsole.MediaType.TEXT);
        assertNotNull(text);

        JsonObject out = (JsonObject) con.call(DevConsole.MediaType.JSON);
        assertNotNull(out);
        assertFalse(out.getBoolean("enabled"));
    }

    /**
     * CAMEL-27987: dump=false must NOT trigger span dumping. The console must return span count/capacity, not spans.
     */
    @Test
    void testDumpFalseDoesNotDumpSpans() {
        // Register a DevSpanExporter in the registry (simulates dev profile)
        DevSpanExporter exporter = new DevSpanExporter();
        context.getRegistry().bind("DevSpanExporter", exporter);

        DevConsole con = PluginHelper.getDevConsoleResolver(context).resolveDevConsole("opentelemetry");
        assertNotNull(con);

        // TEXT: dump=false must NOT output span lines; it should output the count/capacity summary
        String text = (String) con.call(DevConsole.MediaType.TEXT, Map.of(OpenTelemetryDevConsole.DUMP, "false"));
        assertNotNull(text);
        assertFalse(text.contains("TraceId:"),
                "dump=false must not dump spans, but got: " + text);
        // Should show the summary instead
        assertFalse(text.isBlank(), "Summary must not be blank");

        // JSON: dump=false must NOT return a spans array; it must return spanCount + capacity
        JsonObject out = (JsonObject) con.call(DevConsole.MediaType.JSON, Map.of(OpenTelemetryDevConsole.DUMP, "false"));
        assertNotNull(out);
        assertNull(out.get("spans"), "dump=false must not include spans in JSON response");
        assertNotNull(out.get("spanCount"), "dump=false must include spanCount in JSON response");
        assertNotNull(out.get("capacity"), "dump=false must include capacity in JSON response");
    }

    /**
     * CAMEL-27987: dump=true must trigger span dumping.
     */
    @Test
    void testDumpTrueDumpsSpans() {
        DevSpanExporter exporter = new DevSpanExporter();
        context.getRegistry().bind("DevSpanExporter", exporter);

        DevConsole con = PluginHelper.getDevConsoleResolver(context).resolveDevConsole("opentelemetry");
        assertNotNull(con);

        // JSON: dump=true must return spans array (empty since no spans were exported)
        JsonObject out = (JsonObject) con.call(DevConsole.MediaType.JSON, Map.of(OpenTelemetryDevConsole.DUMP, "true"));
        assertNotNull(out);
        assertNull(out.get("spanCount"), "dump=true must not include spanCount");
        assertNull(out.get("capacity"), "dump=true must not include capacity");
        // spans key must be present (empty list when no spans)
        assertNotNull(out.get("spans"), "dump=true must include spans in JSON response");
    }

    /**
     * CAMEL-27987: negative limit must not cause IllegalArgumentException in subList.
     */
    @Test
    void testNegativeLimitDoesNotThrow() {
        DevSpanExporter exporter = new DevSpanExporter();
        context.getRegistry().bind("DevSpanExporter", exporter);

        DevConsole con = PluginHelper.getDevConsoleResolver(context).resolveDevConsole("opentelemetry");
        assertNotNull(con);

        // Must not throw IllegalArgumentException
        JsonObject out = (JsonObject) con.call(DevConsole.MediaType.JSON,
                Map.of(OpenTelemetryDevConsole.DUMP, "true", OpenTelemetryDevConsole.LIMIT, "-1"));
        assertNotNull(out);
    }
}
