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
import org.apache.camel.test.spring.junit5.CamelSpringBootTest;
import org.apache.camel.test.spring.junit5.MockEndpoints;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.parallel.Isolated;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.TestExecutionListeners;
import org.springframework.test.context.support.DependencyInjectionTestExecutionListener;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;

/**
 * A subclass of a {@code @CamelSpringBootTest} base class that declares its own {@code @TestExecutionListeners} still
 * runs the Camel listener, as Spring merges the listeners of the class hierarchy, so a Spring context loaded by a
 * static {@code @BeforeAll} method must not start the CamelContext before the Camel annotations are applied
 * (CAMEL-29112).
 */
@Isolated("The no-start flag is thread-local and the skip property is global state")
@TestExecutionListeners(DependencyInjectionTestExecutionListener.class)
@DirtiesContext
public class CamelSpringBootTestSubclassListenersTest extends CamelSpringBootTestSubclassListenersBase {

    @Autowired
    private CamelContext camelContext;

    @BeforeAll
    public static void notStartedBeforePrepared(@Autowired CamelContext context) {
        assertFalse(context.isStarted(),
                "CamelContext must not be started before the Camel annotations are applied");
    }

    @Test
    public void testContextStartedAndEndpointsMocked() throws Exception {
        assertEquals(ServiceStatus.Started, camelContext.getStatus());

        MockEndpoint.resetMocks(camelContext);
        MockEndpoint mock = camelContext.getEndpoint("mock:log:out", MockEndpoint.class);
        mock.expectedBodiesReceived("Hello");

        camelContext.createProducerTemplate().sendBody("direct:start", "Hello");

        MockEndpoint.assertIsSatisfied(camelContext);
    }
}

@CamelSpringBootTest
@ContextConfiguration(classes = CamelSpringBootTestConfiguration.class)
@MockEndpoints("log:*")
abstract class CamelSpringBootTestSubclassListenersBase {
}
