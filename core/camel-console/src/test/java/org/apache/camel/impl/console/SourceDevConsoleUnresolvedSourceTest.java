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

import org.apache.camel.CamelContext;
import org.apache.camel.ContextTestSupport;
import org.apache.camel.builder.RouteBuilder;
import org.apache.camel.console.DevConsole;
import org.apache.camel.support.PluginHelper;
import org.apache.camel.util.json.JsonArray;
import org.apache.camel.util.json.JsonObject;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;

/**
 * The source console lists the routes from JMX. The source location of a Java DSL route is known, but it is not a file
 * the console can read, so there is no code to show.
 */
public class SourceDevConsoleUnresolvedSourceTest extends ContextTestSupport {

    @Override
    protected boolean useJmx() {
        return true;
    }

    @Override
    protected CamelContext createCamelContext() throws Exception {
        CamelContext context = super.createCamelContext();
        context.setSourceLocationEnabled(true);
        return context;
    }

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
    public void testCodeIsLeftOutWhenTheSourceCannotBeRead() {
        DevConsole con = PluginHelper.getDevConsoleResolver(context).resolveDevConsole("source");
        JsonObject out = (JsonObject) con.call(DevConsole.MediaType.JSON);

        JsonArray routes = out.getCollection("routes");
        Assertions.assertEquals(1, routes.size(), out.toJson());
        JsonObject route = (JsonObject) routes.get(0);
        Assertions.assertEquals("myRoute", route.getString("routeId"));
        Assertions.assertNotNull(route.getString("source"), "the route should have a source location: " + out.toJson());
        // the field is left out, as it is when there is no source location, instead of being an empty list
        Assertions.assertFalse(route.containsKey("code"), out.toJson());
    }
}
