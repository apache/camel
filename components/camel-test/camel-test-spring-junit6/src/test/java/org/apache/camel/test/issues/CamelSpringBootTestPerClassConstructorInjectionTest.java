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
import org.apache.camel.builder.RouteBuilder;
import org.apache.camel.component.mock.MockEndpoint;
import org.apache.camel.impl.DefaultCamelContext;
import org.apache.camel.test.spring.junit6.CamelSpringBootTest;
import org.apache.camel.test.spring.junit6.ExcludeRoutes;
import org.apache.camel.test.spring.junit6.MockEndpoints;
import org.junit.jupiter.api.RepeatedTest;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestInstance;
import org.junit.jupiter.api.parallel.Isolated;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.ContextConfiguration;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;

/**
 * With PER_CLASS the Spring context is loaded to resolve the constructor parameters, before the beforeTestClass
 * callback, and the Camel annotations must still be applied before the CamelContext is started (CAMEL-28930).
 */
@Isolated("The no-start flags are global state")
@CamelSpringBootTest
@ContextConfiguration(classes = CamelSpringBootTestPerClassConstructorInjectionTest.Config.class)
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
@MockEndpoints("log:*")
@ExcludeRoutes(CamelSpringBootTestPerClassConstructorInjectionTest.ExcludedRoute.class)
@DirtiesContext
public class CamelSpringBootTestPerClassConstructorInjectionTest {

    private final CamelContext camelContext;
    private final String excludeRoutes;

    @Autowired
    public CamelSpringBootTestPerClassConstructorInjectionTest(CamelContext camelContext,
                                                               @Qualifier("excludeRoutes") String excludeRoutes) {
        assertFalse(camelContext.isStarted());
        this.camelContext = camelContext;
        this.excludeRoutes = excludeRoutes;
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

    @Test
    public void testExcludeRoutesKnownWhileSpringContextIsLoaded() {
        // the routes are collected while the Spring context is loaded, so it is too late to exclude them afterwards
        assertEquals(ExcludedRoute.class.getName(), excludeRoutes);
    }

    static class ExcludedRoute extends RouteBuilder {
        @Override
        public void configure() {
            from("direct:excluded").to("log:excluded");
        }
    }

    @Configuration
    static class Config extends CamelSpringBootTestConfiguration {
        @Bean
        String excludeRoutes() {
            return String.valueOf(DefaultCamelContext.getExcludeRoutes());
        }
    }
}
