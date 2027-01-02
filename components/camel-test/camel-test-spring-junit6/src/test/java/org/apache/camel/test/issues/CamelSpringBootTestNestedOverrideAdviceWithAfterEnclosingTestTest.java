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
import org.apache.camel.test.spring.junit6.CamelSpringBootTest;
import org.apache.camel.test.spring.junit6.UseAdviceWith;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.ClassOrderer;
import org.junit.jupiter.api.MethodOrderer;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Order;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestClassOrder;
import org.junit.jupiter.api.TestMethodOrder;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.api.parallel.Isolated;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.NestedTestConfiguration;
import org.springframework.test.context.junit.jupiter.SpringExtension;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * {@code @UseAdviceWith} on a nested class with its own Spring configuration, without {@code @CamelSpringBootTest},
 * must also be respected when the start is no longer prevented when the nested class begins, such as when a test method
 * of the enclosing class ran first and allowed it again. The nested Spring context must not be loaded before the
 * {@code @BeforeAll} methods of the nested class either, so that they can still prepare what loading it needs
 * (CAMEL-29112).
 */
@Isolated("The no-start flag is thread-local and the skip property is global state")
@CamelSpringBootTest
@ContextConfiguration(classes = CamelSpringBootTestConfiguration.class)
@TestClassOrder(ClassOrderer.OrderAnnotation.class)
@TestMethodOrder(MethodOrderer.OrderAnnotation.class)
@DirtiesContext
public class CamelSpringBootTestNestedOverrideAdviceWithAfterEnclosingTestTest {

    private static boolean enclosingTestRan;
    private static boolean preparedInBeforeAll;
    private static boolean preparedWhenContextLoaded;

    @Autowired
    private CamelContext camelContext;

    @Test
    @Order(1)
    public void testEnclosing() {
        assertEquals(ServiceStatus.Started, camelContext.getStatus());
        enclosingTestRan = true;
    }

    @Nested
    @Order(2)
    @NestedTestConfiguration(NestedTestConfiguration.EnclosingConfiguration.OVERRIDE)
    @ExtendWith(SpringExtension.class)
    @ContextConfiguration(classes = NestedConfiguration.class)
    @UseAdviceWith
    @DirtiesContext
    class OverrideConfiguration {

        @Autowired
        private CamelContext camelContext;

        @BeforeAll
        public static void prepare() {
            assertTrue(enclosingTestRan, "The test method of the enclosing class must run first");
            preparedInBeforeAll = true;
        }

        @Test
        public void testAdviseAndStart() throws Exception {
            assertTrue(preparedWhenContextLoaded,
                    "The nested Spring context must not be loaded before the @BeforeAll methods");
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

    @Configuration
    static class NestedConfiguration extends CamelSpringBootTestConfiguration {

        @Bean
        Object nestedMarker() {
            preparedWhenContextLoaded = preparedInBeforeAll;
            return new Object();
        }
    }
}
