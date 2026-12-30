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

import java.util.Map;

import javax.management.MBeanServer;
import javax.management.ObjectName;
import javax.management.openmbean.TabularData;

import org.apache.camel.CamelContext;
import org.apache.camel.Endpoint;
import org.apache.camel.Expression;
import org.apache.camel.ManagementStatisticsLevel;
import org.apache.camel.NoSuchEndpointException;
import org.apache.camel.ServiceStatus;
import org.apache.camel.builder.EndpointConsumerBuilder;
import org.apache.camel.builder.RouteBuilder;
import org.apache.camel.component.mock.MockEndpoint;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.DisabledOnOs;
import org.junit.jupiter.api.condition.OS;

import static org.apache.camel.management.DefaultManagementObjectNameStrategy.TYPE_PROCESSOR;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;

@DisabledOnOs(OS.AIX)
public class ManagedPollEnricherTest extends ManagementTestSupport {

    @Override
    protected CamelContext createCamelContext() throws Exception {
        CamelContext context = super.createCamelContext();
        context.getManagementStrategy().getManagementAgent().setStatisticsLevel(ManagementStatisticsLevel.Extended);
        return context;
    }

    @Test
    public void testManagePollEnricher() throws Exception {
        MockEndpoint foo = getMockEndpoint("mock:foo");
        foo.expectedBodiesReceived("Hello World");

        template.sendBody("seda:foo", "Hello World");
        template.sendBodyAndHeader("direct:start", "Hello", "whereto", "foo");

        assertMockEndpointsSatisfied();

        // get the stats for the route
        MBeanServer mbeanServer = getMBeanServer();

        // get the object name for the delayer
        ObjectName on = getCamelObjectName(TYPE_PROCESSOR, "mysend");

        // should be on route1
        String routeId = (String) mbeanServer.getAttribute(on, "RouteId");
        assertEquals("route1", routeId);

        String camelId = (String) mbeanServer.getAttribute(on, "CamelId");
        assertEquals(context.getManagementName(), camelId);

        String state = (String) mbeanServer.getAttribute(on, "State");
        assertEquals(ServiceStatus.Started.name(), state);

        Long timout = (Long) mbeanServer.getAttribute(on, "Timeout");
        assertEquals(1000, timout.longValue());

        String lan = (String) mbeanServer.getAttribute(on, "ExpressionLanguage");
        assertEquals("simple", lan);

        String uri = (String) mbeanServer.getAttribute(on, "Expression");
        assertEquals("seda:${header.whereto}", uri);

        String destination = (String) mbeanServer.getAttribute(on, "Destination");
        assertEquals("seda:${header.whereto}", destination);

        TabularData data = (TabularData) mbeanServer.invoke(on, "extendedInformation", null, null);
        assertNotNull(data);
        assertEquals(1, data.size());
    }

    @Test
    public void testManagePollEnricherWithEndpointConsumerBuilder() throws Exception {
        MockEndpoint bar = getMockEndpoint("mock:bar");
        bar.expectedBodiesReceived("Hello Builder");

        template.sendBody("seda:bar", "Hello Builder");
        template.sendBody("direct:builder", "Hello");

        assertMockEndpointsSatisfied();

        MBeanServer mbeanServer = getMBeanServer();
        ObjectName on = getCamelObjectName(TYPE_PROCESSOR, "mybuilder");

        assertEquals("route2", mbeanServer.getAttribute(on, "RouteId"));
        assertEquals(ServiceStatus.Started.name(), mbeanServer.getAttribute(on, "State"));
        assertEquals(1000L, ((Long) mbeanServer.getAttribute(on, "Timeout")).longValue());
        assertEquals("simple", mbeanServer.getAttribute(on, "ExpressionLanguage"));
        assertEquals("seda:bar", mbeanServer.getAttribute(on, "Expression"));
        assertEquals("seda:bar", mbeanServer.getAttribute(on, "Destination"));
    }

    private static EndpointConsumerBuilder stubBuilder(String rawUri) {
        return new EndpointConsumerBuilder() {
            @Override
            public String getRawUri() {
                return rawUri;
            }

            @Override
            public void doSetProperty(String name, Object value) {
            }

            @Override
            public void doSetMultiValueProperty(String name, String key, Object value) {
            }

            @Override
            public void doSetMultiValueProperties(String name, String prefix, Map<String, Object> values) {
            }

            @Override
            public Expression expr(CamelContext camelContext) {
                return camelContext.resolveLanguage("simple").createExpression(rawUri);
            }

            @Override
            public Endpoint resolve(CamelContext context) throws NoSuchEndpointException {
                return context.getEndpoint(rawUri);
            }

            @Override
            public <T extends Endpoint> T resolve(CamelContext context, Class<T> endpointType) throws NoSuchEndpointException {
                return context.getEndpoint(rawUri, endpointType);
            }
        };
    }

    @Override
    protected RouteBuilder createRouteBuilder() {
        return new RouteBuilder() {
            @Override
            public void configure() {
                from("direct:start")
                        .pollEnrich().simple("seda:${header.whereto}").timeout(1000).id("mysend")
                        .to("mock:foo");

                from("direct:builder")
                        .pollEnrich(stubBuilder("seda:bar"), 1000).id("mybuilder")
                        .to("mock:bar");
            }
        };
    }

}
