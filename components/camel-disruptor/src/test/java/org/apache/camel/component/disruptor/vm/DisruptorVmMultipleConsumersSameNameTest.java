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
package org.apache.camel.component.disruptor.vm;

import org.apache.camel.FailedToStartRouteException;
import org.apache.camel.builder.RouteBuilder;
import org.apache.camel.component.mock.MockEndpoint;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * With disruptor-vm, the endpoints of a name share one ring buffer between the CamelContexts, so a consumer of another
 * CamelContext only starts when multipleConsumers is true on both endpoints.
 */
public class DisruptorVmMultipleConsumersSameNameTest extends AbstractVmTestSupport {

    @Test
    void testConsumerInOtherContextFailsToStart() {
        FailedToStartRouteException e = assertThrows(FailedToStartRouteException.class,
                () -> context2.addRoutes(new RouteBuilder() {
                    @Override
                    public void configure() {
                        from("disruptor-vm:sameNameSingle").routeId("single2").to("mock:single2");
                    }
                }));
        assertTrue(e.getMessage().contains("Disruptor sameNameSingle already has a consumer (endpoint"
                                           + " disruptor-vm://sameNameSingle of CamelContext " + context.getName() + ")"),
                e.getMessage());
    }

    @Test
    void testMultipleConsumersInBothContexts() throws Exception {
        MockEndpoint multi2 = context2.getEndpoint("mock:multi2", MockEndpoint.class);
        context2.addRoutes(new RouteBuilder() {
            @Override
            public void configure() {
                from("disruptor-vm:sameNameMulti?multipleConsumers=true").routeId("multi2").to("mock:multi2");
            }
        });

        getMockEndpoint("mock:multi1").expectedBodiesReceived("Hello World");
        multi2.expectedBodiesReceived("Hello World");

        template.sendBody("disruptor-vm:sameNameMulti", "Hello World");

        MockEndpoint.assertIsSatisfied(context);
        multi2.assertIsSatisfied();
    }

    @Override
    protected RouteBuilder createRouteBuilder() {
        return new RouteBuilder() {
            @Override
            public void configure() {
                from("disruptor-vm:sameNameSingle").routeId("single1").to("mock:single1");
                from("disruptor-vm:sameNameMulti?multipleConsumers=true").routeId("multi1").to("mock:multi1");
            }
        };
    }
}
