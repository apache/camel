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
import org.apache.camel.component.mock.MockEndpoint;
import org.apache.camel.test.spring.junit6.CamelSpringBootTest;
import org.apache.camel.test.spring.junit6.MockEndpoints;
import org.junit.jupiter.api.RepeatedTest;
import org.junit.jupiter.api.TestInstance;
import org.junit.jupiter.api.parallel.Isolated;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.annotation.Configuration;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.ContextConfiguration;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotSame;

/**
 * Verifies that {@code @CamelSpringBootTest} keeps {@code @MockEndpoints} when {@code @DirtiesContext} discards the
 * Spring context before each test method (CAMEL-28929).
 */
@Isolated("The no-start flags are global state")
@CamelSpringBootTest
@ContextConfiguration(classes = CamelSpringBootTestDirtiesContextBeforeEachTest.Config.class)
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
@MockEndpoints("log:*")
@DirtiesContext(classMode = DirtiesContext.ClassMode.BEFORE_EACH_TEST_METHOD)
public class CamelSpringBootTestDirtiesContextBeforeEachTest {

    @Autowired
    private CamelContext camelContext;

    private CamelContext previous;

    @RepeatedTest(2)
    public void testReloadedContextStartedAndEndpointsMocked() throws Exception {
        assertNotSame(previous, camelContext);
        previous = camelContext;

        assertEquals(ServiceStatus.Started, camelContext.getStatus());

        MockEndpoint mock = camelContext.getEndpoint("mock:log:out", MockEndpoint.class);
        mock.expectedBodiesReceived("Hello");

        camelContext.createProducerTemplate().sendBody("direct:start", "Hello");

        MockEndpoint.assertIsSatisfied(camelContext);
    }

    @Configuration
    static class Config extends CamelSpringBootTestConfiguration {
    }
}
