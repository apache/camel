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

/**
 * The shape of CAMEL-29112 without a {@code @BeforeAll} method: the outer class only groups the nested class, so no
 * test instance of it is prepared before the nested class runs and nothing allows the CamelContext of the nested class
 * with its own Spring configuration to be started.
 */
@Isolated("The no-start flag is thread-local and the skip property is global state")
@CamelSpringBootTest
@ContextConfiguration(classes = CamelSpringBootTestConfiguration.class)
public class CamelSpringBootTestNestedOverrideNoBeforeAllTest {

    @Nested
    @NestedTestConfiguration(NestedTestConfiguration.EnclosingConfiguration.OVERRIDE)
    @ExtendWith(SpringExtension.class)
    @ContextConfiguration(classes = NestedConfiguration.class)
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

    @Configuration
    static class NestedConfiguration extends CamelSpringBootTestConfiguration {
    }
}
