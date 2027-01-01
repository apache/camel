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
import org.apache.camel.test.spring.junit5.CamelSpringBootTest;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.api.parallel.Isolated;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.NestedTestConfiguration;
import org.springframework.test.context.junit.jupiter.SpringExtension;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;

/**
 * The Spring context of the nested class is already loaded, and cached, before the nested class runs, as the static
 * {@code @BeforeAll} method of the enclosing class loads it while the start of its CamelContext is still prevented, and
 * the nested class declares the same configuration (CAMEL-29112). Allowing the start again is then not enough, as the
 * cached context is not refreshed again, so the CamelContext must also be started. A test execution listener that loads
 * the context of the nested class before the nested class runs, such as {@code @Sql} with {@code BEFORE_TEST_CLASS},
 * has the same effect.
 */
@Isolated("The no-start flag is thread-local and the skip property is global state")
@CamelSpringBootTest
@ContextConfiguration(classes = CamelSpringBootTestConfiguration.class)
public class CamelSpringBootTestNestedOverrideCachedContextTest {

    @BeforeAll
    public static void loadContextBeforeNestedClass(@Autowired CamelContext context) {
        assertFalse(context.isStarted(), "CamelContext must not be started before the Camel annotations are applied");
    }

    @Nested
    @NestedTestConfiguration(NestedTestConfiguration.EnclosingConfiguration.OVERRIDE)
    @ExtendWith(SpringExtension.class)
    @ContextConfiguration(classes = CamelSpringBootTestConfiguration.class)
    @DirtiesContext
    class OverrideConfiguration {

        @Autowired
        private CamelContext camelContext;

        @Test
        public void testContextStarted() throws Exception {
            assertEquals(ServiceStatus.Started, camelContext.getStatus());

            camelContext.createProducerTemplate().sendBody("direct:start", "Hello");
        }
    }
}
