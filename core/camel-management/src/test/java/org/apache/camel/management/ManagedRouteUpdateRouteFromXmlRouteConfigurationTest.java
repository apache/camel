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
package org.apache.camel.management;

import javax.management.MBeanServer;
import javax.management.ObjectName;

import org.apache.camel.CamelContext;
import org.apache.camel.RoutesBuilder;
import org.apache.camel.builder.RouteBuilder;
import org.apache.camel.builder.RouteConfigurationBuilder;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.DisabledOnOs;
import org.junit.jupiter.api.condition.OS;

import static org.apache.camel.management.ManagedRouteUpdateRouteFromXmlTest.getRouteObjectName;
import static org.junit.jupiter.api.Assertions.assertEquals;

/**
 * The route updated from XML gets the route configurations, as the route it replaces had (CAMEL-28097).
 */
@DisabledOnOs(OS.AIX)
public class ManagedRouteUpdateRouteFromXmlRouteConfigurationTest extends ManagementTestSupport {

    @Override
    protected CamelContext createCamelContext() throws Exception {
        CamelContext context = super.createCamelContext();

        // enable updating route
        context.getManagementStrategy().getManagementAgent().setUpdateRouteEnabled(true);

        return context;
    }

    @Test
    public void testUpdateRouteFromXmlKeepsGlobalOnException() throws Exception {
        MBeanServer mbeanServer = getMBeanServer();
        ObjectName on = getRouteObjectName(mbeanServer);

        getMockEndpoint("mock:global").expectedBodiesReceived("Hello World");
        template.sendBody("direct:start", "Hello World");
        assertMockEndpointsSatisfied();

        String xml = "<route id=\"myRoute\" xmlns=\"http://camel.apache.org/schema/spring\">"
                     + "  <from uri=\"direct:start\"/>"
                     + "  <to uri=\"mock:changed\"/>"
                     + "  <throwException exceptionType=\"java.lang.IllegalArgumentException\" message=\"Changed\"/>"
                     + "</route>";
        mbeanServer.invoke(on, "updateRouteFromXml", new Object[] { xml }, new String[] { "java.lang.String" });
        assertEquals(1, context.getRoutes().size());

        resetMocks();
        getMockEndpoint("mock:changed").expectedBodiesReceived("Bye World");
        getMockEndpoint("mock:global").expectedBodiesReceived("Bye World");
        getMockEndpoint("mock:named").expectedMessageCount(0);

        template.sendBody("direct:start", "Bye World");

        assertMockEndpointsSatisfied();
    }

    @Test
    public void testUpdateRouteFromXmlNamedConfiguration() throws Exception {
        MBeanServer mbeanServer = getMBeanServer();
        ObjectName on = getRouteObjectName(mbeanServer);

        String xml = "<route id=\"myRoute\" routeConfigurationId=\"named\" xmlns=\"http://camel.apache.org/schema/spring\">"
                     + "  <from uri=\"direct:start\"/>"
                     + "  <throwException exceptionType=\"java.lang.IllegalArgumentException\" message=\"Changed\"/>"
                     + "</route>";
        mbeanServer.invoke(on, "updateRouteFromXml", new Object[] { xml }, new String[] { "java.lang.String" });
        assertEquals(1, context.getRoutes().size());

        getMockEndpoint("mock:named").expectedBodiesReceived("Bye World");
        getMockEndpoint("mock:global").expectedMessageCount(0);

        template.sendBody("direct:start", "Bye World");

        assertMockEndpointsSatisfied();
    }

    @Override
    protected RoutesBuilder[] createRouteBuilders() {
        return new RoutesBuilder[] {
                new RouteConfigurationBuilder() {
                    @Override
                    public void configuration() {
                        // global route configuration (no id)
                        routeConfiguration().onException(Exception.class).handled(true).to("mock:global");
                        routeConfiguration("named").onException(Exception.class).handled(true).to("mock:named");
                    }
                },
                new RouteBuilder() {
                    @Override
                    public void configure() {
                        from("direct:start").routeId("myRoute")
                                .throwException(new IllegalArgumentException("Forced"));
                    }
                }
        };
    }

}
