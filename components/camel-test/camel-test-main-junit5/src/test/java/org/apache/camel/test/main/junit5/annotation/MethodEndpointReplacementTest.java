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
package org.apache.camel.test.main.junit5.annotation;

import org.apache.camel.BeanInject;
import org.apache.camel.CamelContext;
import org.apache.camel.EndpointInject;
import org.apache.camel.ProducerTemplate;
import org.apache.camel.builder.RouteBuilder;
import org.apache.camel.component.mock.MockEndpoint;
import org.apache.camel.component.stub.StubEndpoint;
import org.apache.camel.main.MainConfigurationProperties;
import org.apache.camel.test.main.junit5.CamelMainTest;
import org.apache.camel.test.main.junit5.CamelTest;
import org.apache.camel.test.main.junit5.Configure;

import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;

@CamelMainTest(properties = "camel.main.routesIncludePattern=method-routes/base.xml")
class MethodEndpointReplacementTest {

    @BeanInject
    CamelContext context;

    @EndpointInject
    ProducerTemplate template;

    @Configure
    void configure(MainConfigurationProperties configuration) {
        configuration.addRoutesBuilder(new RouteBuilder() {
            @Override
            public void configure() {
                from("direct:dynamic").toD("${body}");
            }
        });
    }

    @CamelTest(mockEndpoints = "unavailable:*", stubEndpoints = "unavailable:*",
               properties = "destination=unavailable:out")
    void shouldReplaceDynamicEndpointsAndPreferMocks() throws Exception {
        MockEndpoint mock = context.getEndpoint("mock:unavailable:out", MockEndpoint.class);
        mock.expectedBodiesReceived("unavailable:out?invalid=true");
        template.sendBody("direct:dynamic", "unavailable:out?invalid=true");
        mock.assertIsSatisfied();
        assertSame(mock, context.getEndpoint("{{destination}}?invalid=true"));
        assertNull(context.getComponent("unavailable", false));
    }

    @CamelTest(stubEndpoints = "unavailable:.*")
    void shouldStubAnUnavailableConsumerAndProducer() throws Exception {
        StubEndpoint stub = assertInstanceOf(StubEndpoint.class, context.getEndpoint("unavailable:queue?invalid=true"));
        assertSame(stub, context.getEndpoint("stub:unavailable:queue"));
        context.addRoutes(new RouteBuilder() {
            @Override
            public void configure() {
                from("unavailable:queue?invalid=true").to("mock:received");
            }
        });
        MockEndpoint mock = context.getEndpoint("mock:received", MockEndpoint.class);
        mock.expectedBodiesReceived("test");
        template.sendBody("unavailable:queue?invalid=true", "test");
        mock.assertIsSatisfied();
        assertNull(context.getComponent("unavailable", false));
    }
}
