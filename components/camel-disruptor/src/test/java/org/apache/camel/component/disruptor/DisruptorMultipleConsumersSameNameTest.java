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
package org.apache.camel.component.disruptor;

import org.apache.camel.FailedToStartRouteException;
import org.apache.camel.ServiceStatus;
import org.apache.camel.builder.RouteBuilder;
import org.apache.camel.component.mock.MockEndpoint;
import org.apache.camel.test.junit6.CamelTestSupport;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * The endpoints of the same name share one ring buffer, so a consumer on another endpoint of the name only starts when
 * multipleConsumers is true on both endpoints.
 */
public class DisruptorMultipleConsumersSameNameTest extends CamelTestSupport {

    @Test
    void testSecondConsumerOnOtherUriFailsToStart() throws Exception {
        FailedToStartRouteException e = assertThrows(FailedToStartRouteException.class,
                () -> context.addRoutes(new RouteBuilder() {
                    @Override
                    public void configure() {
                        from("disruptor:foo?concurrentConsumers=2").routeId("foo2").to("mock:foo2");
                    }
                }));
        assertTrue(e.getMessage().contains(
                "Disruptor foo already has a consumer (endpoint disruptor://foo); set multipleConsumers=true on all the"
                                           + " endpoints of this name to let several consumers receive every exchange"),
                e.getMessage());

        // the first consumer still gets every exchange, alone
        getMockEndpoint("mock:foo").expectedBodiesReceived("Hello World");
        getMockEndpoint("mock:foo2").expectedMessageCount(0);
        template.sendBody("disruptor:foo", "Hello World");
        MockEndpoint.assertIsSatisfied(context);
    }

    @Test
    void testSecondConsumerFailsWhenOnlyItSetsMultipleConsumers() {
        FailedToStartRouteException e = assertThrows(FailedToStartRouteException.class,
                () -> context.addRoutes(new RouteBuilder() {
                    @Override
                    public void configure() {
                        from("disruptor:foo?multipleConsumers=true").routeId("foo2").to("mock:foo2");
                    }
                }));
        assertTrue(e.getMessage().contains("Disruptor foo already has a consumer"), e.getMessage());
    }

    @Test
    void testMultipleConsumersOnAllEndpoints() throws Exception {
        context.addRoutes(new RouteBuilder() {
            @Override
            public void configure() {
                from("disruptor:bar?multipleConsumers=true").routeId("bar1").to("mock:bar1");
                from("disruptor:bar?multipleConsumers=true&concurrentConsumers=2").routeId("bar2").to("mock:bar2");
            }
        });

        getMockEndpoint("mock:bar1").expectedBodiesReceived("Hello World");
        getMockEndpoint("mock:bar2").expectedBodiesReceived("Hello World");
        template.sendBody("disruptor:bar", "Hello World");
        MockEndpoint.assertIsSatisfied(context);
    }

    @Test
    void testRestartRoute() throws Exception {
        context.getRouteController().stopRoute("foo");
        context.getRouteController().startRoute("foo");
        assertEquals(ServiceStatus.Started, context.getRouteController().getRouteStatus("foo"));

        getMockEndpoint("mock:foo").expectedBodiesReceived("Hello World");
        template.sendBody("disruptor:foo", "Hello World");
        MockEndpoint.assertIsSatisfied(context);
    }

    @Test
    void testConsumerOnOtherUriAfterStoppingTheFirst() throws Exception {
        context.getRouteController().stopRoute("foo");

        // the stopped consumer no longer counts, so a replacement on another uri of the name starts
        context.addRoutes(new RouteBuilder() {
            @Override
            public void configure() {
                from("disruptor:foo?concurrentConsumers=2").routeId("foo2").to("mock:foo2");
            }
        });

        getMockEndpoint("mock:foo").expectedMessageCount(0);
        getMockEndpoint("mock:foo2").expectedBodiesReceived("Hello World");
        template.sendBody("disruptor:foo", "Hello World");
        MockEndpoint.assertIsSatisfied(context);

        // and the first one cannot start again next to it
        FailedToStartRouteException e = assertThrows(FailedToStartRouteException.class,
                () -> context.getRouteController().startRoute("foo"));
        assertTrue(
                e.getMessage()
                        .contains("Disruptor foo already has a consumer (endpoint disruptor://foo?concurrentConsumers=2)"),
                e.getMessage());
    }

    @Test
    void testSuspendedConsumerCounts() throws Exception {
        context.getRouteController().suspendRoute("foo");

        // the suspended consumer is resumed later, so a consumer on another uri of the name cannot start meanwhile
        FailedToStartRouteException e = assertThrows(FailedToStartRouteException.class,
                () -> context.addRoutes(new RouteBuilder() {
                    @Override
                    public void configure() {
                        from("disruptor:foo?concurrentConsumers=2").routeId("foo2").to("mock:foo2");
                    }
                }));
        assertTrue(e.getMessage().contains("Disruptor foo already has a consumer"), e.getMessage());

        context.getRouteController().resumeRoute("foo");
        getMockEndpoint("mock:foo").expectedBodiesReceived("Hello World");
        template.sendBody("disruptor:foo", "Hello World");
        MockEndpoint.assertIsSatisfied(context);
    }

    @Override
    protected RouteBuilder createRouteBuilder() {
        return new RouteBuilder() {
            @Override
            public void configure() {
                from("disruptor:foo").routeId("foo").to("mock:foo");
            }
        };
    }
}
