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

import org.apache.camel.ContextTestSupport;
import org.apache.camel.builder.RouteBuilder;
import org.apache.camel.console.DevConsole;
import org.apache.camel.spi.ModelToStructureDumper;
import org.apache.camel.support.PluginHelper;
import org.apache.camel.util.json.JsonArray;
import org.apache.camel.util.json.JsonObject;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;

/**
 * The route structure has the error handler of each route: where its failures go and how often they are retried
 * (CAMEL-28482).
 */
public class RouteStructureErrorHandlerDevConsoleTest extends ContextTestSupport {

    @Override
    protected RouteBuilder[] createRouteBuilders() {
        return new RouteBuilder[] { new RouteBuilder() {
            @Override
            public void configure() {
                errorHandler(deadLetterChannel("file:work/failed").maximumRedeliveries(5).redeliveryDelay(500));
                from("direct:orders").routeId("orders").to("mock:orders");
            }
        }, new RouteBuilder() {
            @Override
            public void configure() {
                from("direct:payment").routeId("payment").errorHandler(noErrorHandler()).to("mock:payment");
                from("direct:plain").routeId("plain").to("mock:plain");
            }
        } };
    }

    @Test
    public void testTheErrorHandlerOfEachRoute() {
        ModelToStructureDumper dumper = PluginHelper.getModelToStructureDumper(context);

        Map<String, String> orders = dumper.dumpErrorHandler(context, "orders");
        Assertions.assertEquals("deadLetterChannel", orders.get("type"));
        Assertions.assertEquals("file:work/failed", orders.get("deadLetterUri"));
        Assertions.assertEquals("5", orders.get("maximumRedeliveries"));
        Assertions.assertEquals("500", orders.get("redeliveryDelay"));
        Assertions.assertEquals("dead letter channel to file:work/failed, 5 redeliveries 500 ms apart",
                ModelToStructureDumper.errorHandlerText(orders));

        Assertions.assertEquals("no error handler: a failure goes back to the caller",
                ModelToStructureDumper.errorHandlerText(dumper.dumpErrorHandler(context, "payment")));
        Assertions.assertEquals("default error handler, no redelivery",
                ModelToStructureDumper.errorHandlerText(dumper.dumpErrorHandler(context, "plain")));
        Assertions.assertNull(dumper.dumpErrorHandler(context, "unknown"));
    }

    @Test
    public void testTheConsoleHasTheErrorHandler() {
        DevConsole con = PluginHelper.getDevConsoleResolver(context).resolveDevConsole("route-structure");

        JsonObject out = (JsonObject) con.call(DevConsole.MediaType.JSON, Map.of("filter", "orders"));
        JsonArray routes = out.getCollection("routes");
        JsonObject errorHandler = ((JsonObject) routes.get(0)).getMap("errorHandler");
        Assertions.assertEquals("deadLetterChannel", errorHandler.getString("type"));
        Assertions.assertEquals("5", errorHandler.getString("maximumRedeliveries"));

        String text = (String) con.call(DevConsole.MediaType.TEXT, Map.of("filter", "orders"));
        Assertions.assertTrue(
                text.contains("Error handler: dead letter channel to file:work/failed, 5 redeliveries 500 ms apart"),
                text);
        // a route that sets no error handler gets no line in the text, but its JSON says it is the default one
        text = (String) con.call(DevConsole.MediaType.TEXT, Map.of("filter", "plain"));
        Assertions.assertFalse(text.contains("Error handler"), text);
        out = (JsonObject) con.call(DevConsole.MediaType.JSON, Map.of("filter", "plain"));
        routes = out.getCollection("routes");
        errorHandler = ((JsonObject) routes.get(0)).getMap("errorHandler");
        Assertions.assertEquals("defaultErrorHandler", errorHandler.getString("type"));
    }
}
