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
package org.apache.camel.test.issues;

import org.apache.camel.CamelContext;
import org.apache.camel.ServiceStatus;
import org.apache.camel.builder.AdviceWith;
import org.apache.camel.component.mock.MockEndpoint;
import org.apache.camel.test.spring.junit5.CamelSpringBootTest;
import org.apache.camel.test.spring.junit5.UseAdviceWith;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.api.parallel.Isolated;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.annotation.Configuration;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.NestedTestConfiguration;
import org.springframework.test.context.junit.jupiter.SpringExtension;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;

/**
 * {@code @UseAdviceWith} on a nested class that inherits the Spring configuration of an enclosing nested class with its
 * own configuration ({@code @NestedTestConfiguration(INHERIT)} inside an {@code OVERRIDE} class), without
 * {@code @CamelSpringBootTest}, must be respected as well (CAMEL-29112). The configuration is declared on the enclosing
 * nested class, not on the class with {@code @UseAdviceWith} or a superclass of it, and neither class runs the Camel
 * test execution listener.
 */
@Isolated("The no-start flag is thread-local and the skip property is global state")
@CamelSpringBootTest
@ContextConfiguration(classes = CamelSpringBootTestConfiguration.class)
public class CamelSpringBootTestNestedInheritedAdviceWithTest {

    @Nested
    @NestedTestConfiguration(NestedTestConfiguration.EnclosingConfiguration.OVERRIDE)
    @ExtendWith(SpringExtension.class)
    @ContextConfiguration(classes = NestedConfiguration.class)
    class OverrideConfiguration {

        @Nested
        @NestedTestConfiguration(NestedTestConfiguration.EnclosingConfiguration.INHERIT)
        @ExtendWith(SpringExtension.class)
        @UseAdviceWith
        @DirtiesContext
        class InheritedConfiguration {

            @Autowired
            private CamelContext camelContext;

            @Test
            public void testAdviseAndStart() throws Exception {
                assertFalse(camelContext.isStarted(), "CamelContext must not be started when @UseAdviceWith is set");

                AdviceWith.adviceWith(camelContext, "myRoute", a -> a.weaveAddLast().to("mock:advised"));
                camelContext.start();

                assertEquals(ServiceStatus.Started, camelContext.getStatus());

                MockEndpoint mock = camelContext.getEndpoint("mock:advised", MockEndpoint.class);
                mock.expectedBodiesReceived("Hello");

                camelContext.createProducerTemplate().sendBody("direct:start", "Hello");

                MockEndpoint.assertIsSatisfied(camelContext);
            }
        }
    }

    @Configuration
    static class NestedConfiguration extends CamelSpringBootTestConfiguration {
    }
}
