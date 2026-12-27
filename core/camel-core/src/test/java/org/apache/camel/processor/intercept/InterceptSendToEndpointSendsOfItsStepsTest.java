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
package org.apache.camel.processor.intercept;

import java.util.concurrent.TimeUnit;

import org.apache.camel.ContextTestSupport;
import org.apache.camel.builder.RouteBuilder;
import org.apache.camel.component.mock.MockEndpoint;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;

/**
 * The steps of interceptSendToEndpoint send to endpoints that match its own pattern: those sends are not intercepted
 * again by the same interceptor (CAMEL-28922), or it would loop until the JVM runs out of memory.
 */
@Timeout(value = 30, unit = TimeUnit.SECONDS)
public class InterceptSendToEndpointSendsOfItsStepsTest extends ContextTestSupport {

    @Override
    public boolean isUseRouteBuilder() {
        return false;
    }

    @Test
    public void testOneRoute() throws Exception {
        context.addRoutes(new RouteBuilder() {
            @Override
            public void configure() {
                interceptSendToEndpoint("*").to("mock:intercepted");

                from("direct:start").to("log:foo").to("mock:result");
            }
        });
        context.start();

        getMockEndpoint("mock:result").expectedMessageCount(1);
        MockEndpoint intercepted = getMockEndpoint("mock:intercepted");
        intercepted.expectedPropertyValuesReceivedInAnyOrder("CamelInterceptedEndpoint",
                "direct://start", "log://foo", "mock://result");

        template.sendBody("direct:start", "Hello World");

        assertMockEndpointsSatisfied();
    }

    @Test
    public void testTwoRoutes() throws Exception {
        context.addRoutes(new RouteBuilder() {
            @Override
            public void configure() {
                interceptSendToEndpoint("*").to("mock:intercepted");

                from("direct:start").to("log:foo").to("direct:b");
                from("direct:b").to("mock:result");
            }
        });
        context.start();

        getMockEndpoint("mock:result").expectedMessageCount(1);
        MockEndpoint intercepted = getMockEndpoint("mock:intercepted");
        intercepted.expectedPropertyValuesReceivedInAnyOrder("CamelInterceptedEndpoint",
                "direct://start", "log://foo", "direct://b", "mock://result");

        template.sendBody("direct:start", "Hello World");

        assertMockEndpointsSatisfied();
    }

    @Test
    public void testAfterUri() throws Exception {
        context.addRoutes(new RouteBuilder() {
            @Override
            public void configure() {
                interceptSendToEndpoint("*").afterUri("mock:after").to("mock:intercepted");

                from("direct:start").to("mock:result");
            }
        });
        context.start();

        getMockEndpoint("mock:result").expectedMessageCount(1);
        // once before and once after each of the two intercepted sends, and not for its own sends
        getMockEndpoint("mock:intercepted").expectedMessageCount(2);
        getMockEndpoint("mock:after").expectedMessageCount(2);

        template.sendBody("direct:start", "Hello World");

        assertMockEndpointsSatisfied();
    }

    @Test
    public void testOnException() throws Exception {
        context.addRoutes(new RouteBuilder() {
            @Override
            public void configure() {
                interceptSendToEndpoint("*").to("mock:intercepted");

                onException(IllegalArgumentException.class).handled(true).to("mock:error");

                from("direct:start").to("mock:result").throwException(new IllegalArgumentException("Forced"));
            }
        });
        context.start();

        getMockEndpoint("mock:result").expectedMessageCount(1);
        getMockEndpoint("mock:error").expectedMessageCount(1);
        MockEndpoint intercepted = getMockEndpoint("mock:intercepted");
        // the send from onException is intercepted too (CAMEL-28649)
        intercepted.expectedPropertyValuesReceivedInAnyOrder("CamelInterceptedEndpoint",
                "direct://start", "mock://result", "mock://error");

        template.sendBody("direct:start", "Hello World");

        assertMockEndpointsSatisfied();
    }
}
