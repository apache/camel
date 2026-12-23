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
package org.apache.camel.component.bean;

import org.apache.camel.BeanScope;
import org.apache.camel.ContextTestSupport;
import org.apache.camel.builder.RouteBuilder;
import org.apache.camel.spi.Registry;
import org.junit.jupiter.api.Test;

/**
 * Two beans of the same class in the registry must each keep their own instance in request scope.
 */
public class RequestScopedBeanSameClassTest extends ContextTestSupport {

    @Override
    protected void bindToRegistry(Registry registry) {
        registry.bind("a", new MyRequestBean());
        registry.bind("b", new MyRequestBean());
    }

    @Test
    public void testBeanComponent() throws Exception {
        // a and b each start counting from 1, and the second call of a uses the same instance as the first
        getMockEndpoint("mock:a").expectedBodiesReceived("Hello1");
        getMockEndpoint("mock:b").expectedBodiesReceived("Hello11");
        getMockEndpoint("mock:c").expectedBodiesReceived("Hello112");

        template.sendBody("direct:component", "Hello");

        assertMockEndpointsSatisfied();
    }

    @Test
    public void testBeanEIP() throws Exception {
        getMockEndpoint("mock:a").expectedBodiesReceived("Hello1");
        getMockEndpoint("mock:b").expectedBodiesReceived("Hello11");
        getMockEndpoint("mock:c").expectedBodiesReceived("Hello112");

        template.sendBody("direct:eip", "Hello");

        assertMockEndpointsSatisfied();
    }

    @Override
    protected RouteBuilder createRouteBuilder() {
        return new RouteBuilder() {
            @Override
            public void configure() {
                from("direct:component")
                        .to("bean:a?scope=Request")
                        .to("mock:a")
                        .to("bean:b?scope=Request")
                        .to("mock:b")
                        .to("bean:a?scope=Request&method=doSomething")
                        .to("mock:c");

                from("direct:eip")
                        .bean("a", BeanScope.Request)
                        .to("mock:a")
                        .bean("b", BeanScope.Request)
                        .to("mock:b")
                        .bean("a", "doSomething", BeanScope.Request)
                        .to("mock:c");
            }
        };
    }
}
