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
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestInstance;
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
 * With {@code PER_CLASS} and {@code @UseAdviceWith}, a nested class with its own Spring configuration, without
 * {@code @CamelSpringBootTest}, can advise the routes and start its CamelContext once in its {@code @BeforeAll} method,
 * as a top-level class can (CAMEL-29112). Its Spring context is already loaded, while the start was still prevented,
 * before the {@code @BeforeAll} methods run, so the start must be allowed again by then instead of the {@code start()}
 * call being silently ignored.
 */
@Isolated("The no-start flag is thread-local and the skip property is global state")
@CamelSpringBootTest
@ContextConfiguration(classes = CamelSpringBootTestConfiguration.class)
public class CamelSpringBootTestNestedOverrideAdviceWithPerClassBeforeAllTest {

    @Nested
    @TestInstance(TestInstance.Lifecycle.PER_CLASS)
    @NestedTestConfiguration(NestedTestConfiguration.EnclosingConfiguration.OVERRIDE)
    @ExtendWith(SpringExtension.class)
    @ContextConfiguration(classes = NestedConfiguration.class)
    @UseAdviceWith
    @DirtiesContext
    class OverrideConfiguration {

        @Autowired
        private CamelContext camelContext;

        @BeforeAll
        public void adviseAndStartInBeforeAll() throws Exception {
            assertFalse(camelContext.isStarted(), "CamelContext must not be started when @UseAdviceWith is set");

            AdviceWith.adviceWith(camelContext, "myRoute", a -> a.weaveAddLast().to("mock:advised"));
            camelContext.start();

            assertEquals(ServiceStatus.Started, camelContext.getStatus(),
                    "CamelContext must be started by the start() call in the nested @BeforeAll method");
        }

        @Test
        public void testAdvisedRoute() throws Exception {
            MockEndpoint mock = camelContext.getEndpoint("mock:advised", MockEndpoint.class);
            mock.expectedBodiesReceived("Hello");

            camelContext.createProducerTemplate().sendBody("direct:start", "Hello");

            MockEndpoint.assertIsSatisfied(camelContext);
        }
    }

    @Configuration
    static class NestedConfiguration extends CamelSpringBootTestConfiguration {
    }
}
