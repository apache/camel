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

import java.util.Properties;

import org.apache.camel.CamelContext;
import org.apache.camel.builder.RouteBuilder;
import org.apache.camel.component.mock.MockEndpoint;
import org.apache.camel.spring.SpringCamelContext;
import org.apache.camel.test.spring.junit6.CamelSpringBootTest;
import org.apache.camel.test.spring.junit6.UseOverridePropertiesWithPropertiesComponent;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.parallel.Isolated;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.ApplicationContext;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.ContextConfiguration;

/**
 * Verifies that {@link UseOverridePropertiesWithPropertiesComponent} overrides properties on the
 * {@code PropertiesComponent} of a {@link CamelSpringBootTest} context (CAMEL-28931).
 */
@Isolated("The no-start flags are global state")
@CamelSpringBootTest
@ContextConfiguration(classes = CamelSpringBootOverridePropertiesTest.Config.class)
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_EACH_TEST_METHOD)
public class CamelSpringBootOverridePropertiesTest {

    @Autowired
    private CamelContext camelContext;

    @UseOverridePropertiesWithPropertiesComponent
    public static Properties override() {
        Properties answer = new Properties();
        answer.put("cool.end", "mock:override");
        return answer;
    }

    @Test
    void testOverrideAppliesToCamelSpringBootTest() throws Exception {
        MockEndpoint mockDefault = camelContext.getEndpoint("mock:default", MockEndpoint.class);
        MockEndpoint mockOverride = camelContext.getEndpoint("mock:override", MockEndpoint.class);
        mockDefault.expectedMessageCount(0);
        mockOverride.expectedBodiesReceived("Hello");

        camelContext.createProducerTemplate().sendBody("direct:start", "Hello");

        MockEndpoint.assertIsSatisfied(camelContext);
    }

    @Configuration
    static class Config {

        @Bean
        SpringCamelContext camelContext(ApplicationContext applicationContext) throws Exception {
            SpringCamelContext camelContext = new SpringCamelContext(applicationContext);
            Properties initial = new Properties();
            initial.put("cool.end", "mock:default");
            camelContext.getPropertiesComponent().setInitialProperties(initial);
            RouteBuilder.addRoutes(camelContext, rb -> rb.from("direct:start").to("{{cool.end}}"));
            return camelContext;
        }
    }
}
