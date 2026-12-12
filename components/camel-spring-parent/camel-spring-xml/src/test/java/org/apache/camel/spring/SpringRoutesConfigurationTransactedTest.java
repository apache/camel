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
package org.apache.camel.spring;

import org.apache.camel.NamedNode;
import org.apache.camel.Processor;
import org.apache.camel.Route;
import org.apache.camel.model.TransactedDefinition;
import org.apache.camel.spi.Policy;
import org.junit.jupiter.api.Test;
import org.springframework.context.support.AbstractXmlApplicationContext;
import org.springframework.context.support.ClassPathXmlApplicationContext;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;

/**
 * CAMEL-27580: the transacted of a route configuration in Spring XML wraps the routes it applies to, and only those.
 */
public class SpringRoutesConfigurationTransactedTest extends SpringTestSupport {

    @Override
    protected AbstractXmlApplicationContext createApplicationContext() {
        return new ClassPathXmlApplicationContext(
                "org/apache/camel/spring/SpringRoutesConfigurationTransactedTest.xml");
    }

    @Test
    public void testTransactedFromRouteConfiguration() throws Exception {
        getMockEndpoint("mock:tx").expectedHeaderReceived("policy", "myPolicy");
        getMockEndpoint("mock:plain").expectedMessageCount(1);
        getMockEndpoint("mock:plain").message(0).header("policy").isNull();

        template.sendBody("direct:tx", "Hello World");
        template.sendBody("direct:plain", "Bye World");

        assertMockEndpointsSatisfied();

        TransactedDefinition tx = assertInstanceOf(TransactedDefinition.class,
                context.getRouteDefinition("tx").getOutputs().get(0));
        assertEquals("myPolicy", tx.getRef());
    }

    public static class TagPolicy implements Policy {

        @Override
        public void beforeWrap(Route route, NamedNode definition) {
            // noop
        }

        @Override
        public Processor wrap(Route route, Processor processor) {
            return exchange -> {
                exchange.getMessage().setHeader("policy", "myPolicy");
                processor.process(exchange);
            };
        }
    }
}
