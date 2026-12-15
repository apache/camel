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

import java.util.List;

import org.apache.camel.ContextTestSupport;
import org.apache.camel.builder.RouteBuilder;
import org.apache.camel.console.DevConsole;
import org.apache.camel.support.PluginHelper;
import org.apache.camel.util.json.JsonObject;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;

/**
 * ContextTestSupport only enables JMX when useJmx() is overridden, so these tests run without a management agent, as
 * with JMX disabled or without camel-management.
 */
public class ProducerDevConsoleTest extends ContextTestSupport {

    @Override
    protected RouteBuilder createRouteBuilder() {
        return new RouteBuilder() {
            @Override
            public void configure() {
                from("direct:start").routeId("myRoute").to("mock:result");
            }
        };
    }

    @Test
    public void testProducerConsoleResolves() {
        DevConsole con = PluginHelper.getDevConsoleResolver(context).resolveDevConsole("producer");
        Assertions.assertNotNull(con);
        Assertions.assertEquals("camel", con.getGroup());
        Assertions.assertEquals("producer", con.getId());
    }

    @Test
    public void testNoManagementAgentReturnsNoProducers() {
        // the producers come from JMX: without a management agent there are none (it used to throw NPE)
        Assertions.assertNull(context.getManagementStrategy().getManagementAgent());
        DevConsole con = PluginHelper.getDevConsoleResolver(context).resolveDevConsole("producer");

        String out = (String) con.call(DevConsole.MediaType.TEXT);
        Assertions.assertEquals("", out);

        JsonObject json = (JsonObject) con.call(DevConsole.MediaType.JSON);
        List<?> producers = json.getCollection("producers");
        Assertions.assertNotNull(producers);
        Assertions.assertTrue(producers.isEmpty());
    }
}
