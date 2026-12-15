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
package org.apache.camel.util;

import org.apache.camel.builder.RouteBuilder;
import org.apache.camel.builder.RouteConfigurationBuilder;
import org.apache.camel.model.InterceptSendToEndpointDefinition;
import org.apache.camel.model.Model;
import org.apache.camel.model.OnExceptionDefinition;
import org.apache.camel.model.RouteConfigurationDefinition;
import org.apache.camel.support.PluginHelper;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * CAMEL-28098: after a route configuration is updated (removed and added again, as a route reload does), the running
 * routes still hold the definitions of the old route configuration, which must not be dumped as top-level definitions.
 */
public class DumpModelAsYamlRouteConfigurationUpdateTest extends DumpModelAsYamlTestSupport {

    @Override
    public boolean isUseRouteBuilder() {
        return false;
    }

    @Test
    public void testFluentRouteConfigurationUpdate() throws Exception {
        fluentConfiguration("mock:a").addRouteConfigurationsToCamelContext(context);
        context.addRoutes(route("myConfig"));

        String before = dumpRoute();
        assertFalse(before.contains("onException"), before);

        fluentConfiguration("mock:b").updateRouteConfigurationsToCamelContext(context);

        String after = dumpRoute();
        assertFalse(after.contains("onException"), after);
        assertFalse(after.contains("mock:a"), after);
        assertEquals(before, after);
    }

    @Test
    public void testListRouteConfigurationUpdate() throws Exception {
        // the YAML and XML DSLs set the definitions of a route configuration as lists
        Model model = context.getCamelContextExtension().getContextPlugin(Model.class);
        model.addRouteConfiguration(listConfiguration("mock:a"));
        context.addRoutes(route("listConfig"));

        String before = dumpRoute();
        assertFalse(before.contains("onException"), before);
        assertFalse(before.contains("interceptSendToEndpoint"), before);

        RouteConfigurationDefinition updated = listConfiguration("mock:b");
        model.removeRouteConfiguration(updated);
        model.addRouteConfiguration(updated);

        String after = dumpRoute();
        assertFalse(after.contains("onException"), after);
        assertFalse(after.contains("interceptSendToEndpoint"), after);
        assertFalse(after.contains("mock:a"), after);
        assertEquals(before, after);
    }

    @Test
    public void testTopLevelOnExceptionKeptAfterRouteConfigurationUpdate() throws Exception {
        fluentConfiguration("mock:a").addRouteConfigurationsToCamelContext(context);
        context.addRoutes(new RouteBuilder() {
            @Override
            public void configure() {
                onException(IllegalArgumentException.class).handled(true).to("mock:top");

                from("direct:start").routeId("myRoute").routeConfigurationId("myConfig").to("mock:result");
            }
        });
        fluentConfiguration("mock:b").updateRouteConfigurationsToCamelContext(context);

        String out = dumpRoute();
        // only the top-level onException of the routes is dumped as top-level, once
        assertEquals(1, out.split("onException", -1).length - 1, out);
        assertTrue(out.contains("mock:top"), out);
        assertFalse(out.contains("mock:a"), out);
    }

    private String dumpRoute() throws Exception {
        String out = PluginHelper.getModelToYAMLDumper(context).dumpModelAsYaml(context,
                context.getRouteDefinition("myRoute"));
        log.info(out);
        return out;
    }

    private static RouteBuilder route(String routeConfigurationId) {
        return new RouteBuilder() {
            @Override
            public void configure() {
                from("direct:start").routeId("myRoute").routeConfigurationId(routeConfigurationId).to("mock:result");
            }
        };
    }

    private static RouteConfigurationBuilder fluentConfiguration(String uri) {
        return new RouteConfigurationBuilder() {
            @Override
            public void configuration() {
                routeConfiguration("myConfig").onException(Exception.class).handled(true).to(uri);
            }
        };
    }

    private static RouteConfigurationDefinition listConfiguration(String uri) {
        RouteConfigurationDefinition config = new RouteConfigurationDefinition();
        config.setId("listConfig");
        OnExceptionDefinition onException = new OnExceptionDefinition(Exception.class);
        onException.to(uri);
        config.getOnExceptions().add(onException);
        InterceptSendToEndpointDefinition interceptSendTo = new InterceptSendToEndpointDefinition("mock:result");
        interceptSendTo.to(uri);
        config.getInterceptSendTos().add(interceptSendTo);
        return config;
    }
}
