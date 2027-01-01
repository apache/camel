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

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import org.apache.camel.ContextTestSupport;
import org.apache.camel.builder.RouteBuilder;
import org.apache.camel.console.DevConsole;
import org.apache.camel.support.PluginHelper;
import org.apache.camel.util.json.JsonArray;
import org.apache.camel.util.json.JsonObject;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * CAMEL-29051: an external system has the description of the EIP that sends to it.
 */
class RouteTopologyDevConsoleExternalTest extends ContextTestSupport {

    @Override
    protected boolean useJmx() {
        // for the counts
        return true;
    }

    @Override
    protected RouteBuilder createRouteBuilder() {
        return new RouteBuilder() {
            @Override
            public void configure() {
                from("direct:pay").routeId("pay")
                        .to("stub:payment").description("Payment provider")
                        .to("stub:plain");

                from("direct:order").routeId("order")
                        .enrich("stub:crm")
                        .toD("stub:stock-${header.id}")
                        .pollEnrich("stub:rates", 0);
            }
        };
    }

    @Test
    void testDescription() {
        DevConsole console = PluginHelper.getDevConsoleResolver(context).resolveDevConsole("route-topology");
        JsonObject json = (JsonObject) console.call(DevConsole.MediaType.JSON, Map.of("external", "true"));

        JsonArray external = (JsonArray) json.get("externalEndpoints");
        assertEquals(5, external.size());
        assertEquals("Payment provider", external.getJsonObject(0).getString("description"));
        assertFalse(external.getJsonObject(1).containsKey("description"), "only present when it has one");

        String text = (String) console.call(DevConsole.MediaType.TEXT, Map.of("external", "true"));
        assertTrue(text.contains("[out] stub:payment (stub) route=pay - Payment provider"), text);
        assertTrue(text.lines().anyMatch(l -> l.endsWith("[out] stub:plain (stub) route=pay")), text);
        assertTrue(text.lines().anyMatch(l -> l.endsWith("[out, poll] stub:rates (stub) route=order")), text);
    }

    @Test
    void testCountsOfEnrichAndDynamicAddress() {
        template.sendBodyAndHeader("direct:order", "Hello World", "id", "1");
        template.sendBodyAndHeader("direct:order", "Bye World", "id", "2");

        DevConsole console = PluginHelper.getDevConsoleResolver(context).resolveDevConsole("route-topology");
        JsonObject json = (JsonObject) console.call(DevConsole.MediaType.JSON, Map.of("external", "true", "metric", "true"));

        JsonArray external = (JsonArray) json.get("externalEndpoints");
        List<String> order = new ArrayList<>();
        for (int i = 0; i < external.size(); i++) {
            JsonObject jo = external.getJsonObject(i);
            if ("order".equals(jo.getString("routeId"))) {
                order.add(jo.getString("uri") + " " + jo.getLong("exchangesTotal") + (jo.containsKey("poll") ? " poll" : ""));
            }
        }
        assertEquals(List.of("stub:crm 2", "stub:stock-${header.id} 2", "stub:rates 2 poll"), order);
    }
}
