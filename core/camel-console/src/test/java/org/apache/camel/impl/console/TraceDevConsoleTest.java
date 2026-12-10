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
package org.apache.camel.impl.console;

import java.util.Map;

import org.apache.camel.CamelContext;
import org.apache.camel.ContextTestSupport;
import org.apache.camel.builder.RouteBuilder;
import org.apache.camel.console.DevConsole;
import org.apache.camel.spi.BacklogTracer;
import org.apache.camel.support.PluginHelper;
import org.apache.camel.util.json.JsonObject;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;

public class TraceDevConsoleTest extends ContextTestSupport {

    @Override
    protected CamelContext createCamelContext() throws Exception {
        CamelContext context = super.createCamelContext();
        // install the backlog tracer, disabled, so the console can enable it at runtime
        context.setBacklogTracingStandby(true);
        return context;
    }

    @Override
    protected RouteBuilder createRouteBuilder() {
        return new RouteBuilder() {
            @Override
            public void configure() {
                // the backlog tracer is installed with the first route
                from("direct:start").to("mock:result");
            }
        };
    }

    @Test
    public void testTraceConsoleText() {
        DevConsole con = PluginHelper.getDevConsoleResolver(context).resolveDevConsole("trace");
        Assertions.assertNotNull(con);
        Assertions.assertEquals("camel", con.getGroup());
        Assertions.assertEquals("trace", con.getId());

        String out = (String) con.call(DevConsole.MediaType.TEXT);
        Assertions.assertNotNull(out);
    }

    @Test
    public void testTraceConsoleJson() {
        DevConsole con = PluginHelper.getDevConsoleResolver(context).resolveDevConsole("trace");
        Assertions.assertNotNull(con);

        JsonObject out = (JsonObject) con.call(DevConsole.MediaType.JSON);
        Assertions.assertNotNull(out);

        // full status fields are only present when a backlog tracer is installed on the CamelContext
        if (out.containsKey("enabled")) {
            Assertions.assertNotNull(out.getBoolean("standby"));
            Assertions.assertNotNull(out.getLong("counter"));
        }
    }

    @Test
    public void testTraceConsoleEnabledIsCaseInsensitive() {
        DevConsole con = PluginHelper.getDevConsoleResolver(context).resolveDevConsole("trace");
        BacklogTracer tracer = context.getCamelContextExtension().getContextPlugin(BacklogTracer.class);
        Assertions.assertNotNull(tracer);
        Assertions.assertFalse(tracer.isEnabled());

        // the option is matched as dump is, ignoring case
        JsonObject out = (JsonObject) con.call(DevConsole.MediaType.JSON, Map.of(TraceDevConsole.ENABLED, "TRUE"));
        Assertions.assertTrue(out.getBoolean("enabled"));
        Assertions.assertTrue(tracer.isEnabled());

        String text = (String) con.call(DevConsole.MediaType.TEXT, Map.of(TraceDevConsole.ENABLED, "False"));
        Assertions.assertTrue(text.contains("Enabled: false"), text);
        Assertions.assertFalse(tracer.isEnabled());
    }
}
