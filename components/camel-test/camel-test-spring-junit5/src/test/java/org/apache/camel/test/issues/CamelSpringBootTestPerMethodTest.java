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
import org.junit.jupiter.api.RepeatedTest;
import org.junit.jupiter.api.parallel.Isolated;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.ContextConfiguration;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;

/**
 * With the default lifecycle a Spring context that is loaded before the test instance is prepared must not start the
 * CamelContext, as the Camel annotations would be applied too late.
 */
@Isolated("The no-start flags are global state")
@CamelSpringBootTest
@ContextConfiguration(classes = CamelSpringBootTestConfiguration.class)
@MockEndpoints("log:*")
@DirtiesContext
public class CamelSpringBootTestPerMethodTest {

    @Autowired
    private CamelContext camelContext;

    @BeforeAll
    public static void notStartedBeforePrepared(@Autowired CamelContext context) {
        assertFalse(context.isStarted());
    }

    @RepeatedTest(2)
    public void testContextStartedAndEndpointsMocked() throws Exception {
        assertEquals(ServiceStatus.Started, camelContext.getStatus());

        MockEndpoint.resetMocks(camelContext);
        MockEndpoint mock = camelContext.getEndpoint("mock:log:out", MockEndpoint.class);
        mock.expectedBodiesReceived("Hello");

        camelContext.createProducerTemplate().sendBody("direct:start", "Hello");

        MockEndpoint.assertIsSatisfied(camelContext);
    }
}
