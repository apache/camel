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
import org.apache.camel.test.spring.junit6.CamelSpringBootTest;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.ClassOrderer;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Order;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestClassOrder;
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
 * The Spring context of the second nested class is the cached one that the static {@code @BeforeAll} method of the
 * enclosing class loaded while the start of its CamelContext was still prevented, and a sibling nested class with
 * another configuration runs before it and allows the start again (CAMEL-29112). That the start is allowed when the
 * second nested class begins does not mean it was allowed when its Spring context was loaded, so its CamelContext must
 * still be started, as the cached context is not refreshed again.
 */
@Isolated("The no-start flag is thread-local and the skip property is global state")
@CamelSpringBootTest
@ContextConfiguration(classes = CamelSpringBootTestConfiguration.class)
@TestClassOrder(ClassOrderer.OrderAnnotation.class)
public class CamelSpringBootTestNestedOverrideCachedContextSiblingTest {

    @BeforeAll
    public static void loadContextBeforeNestedClasses(@Autowired CamelContext context) {
        assertFalse(context.isStarted(), "CamelContext must not be started before the Camel annotations are applied");
    }

    @Nested
    @Order(1)
    @NestedTestConfiguration(NestedTestConfiguration.EnclosingConfiguration.OVERRIDE)
    @ExtendWith(SpringExtension.class)
    @ContextConfiguration(classes = NestedConfiguration.class)
    @DirtiesContext
    class SiblingConfiguration {

        @Autowired
        private CamelContext camelContext;

        @Test
        public void testContextStarted() {
            assertEquals(ServiceStatus.Started, camelContext.getStatus());
        }
    }

    @Nested
    @Order(2)
    @NestedTestConfiguration(NestedTestConfiguration.EnclosingConfiguration.OVERRIDE)
    @ExtendWith(SpringExtension.class)
    @ContextConfiguration(classes = CamelSpringBootTestConfiguration.class)
    @DirtiesContext
    class CachedConfiguration {

        @Autowired
        private CamelContext camelContext;

        @Test
        public void testContextStarted() throws Exception {
            assertEquals(ServiceStatus.Started, camelContext.getStatus());

            camelContext.createProducerTemplate().sendBody("direct:start", "Hello");
        }
    }

    @Configuration
    static class NestedConfiguration extends CamelSpringBootTestConfiguration {
    }
}
