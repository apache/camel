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

import java.util.List;
import java.util.Properties;
import java.util.concurrent.CopyOnWriteArrayList;

import org.apache.camel.CamelContext;
import org.apache.camel.builder.RouteBuilder;
import org.apache.camel.component.mock.MockEndpoint;
import org.apache.camel.spring.SpringCamelContext;
import org.apache.camel.test.spring.junit5.CamelAnnotationsHandler;
import org.apache.camel.test.spring.junit5.CamelSpringBootTest;
import org.apache.camel.test.spring.junit5.UseOverridePropertiesWithPropertiesComponent;
import org.apache.logging.log4j.Level;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.core.LogEvent;
import org.apache.logging.log4j.core.Logger;
import org.apache.logging.log4j.core.appender.AbstractAppender;
import org.apache.logging.log4j.core.config.Property;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.parallel.Isolated;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.ApplicationContext;
import org.springframework.context.ConfigurableApplicationContext;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.ContextConfiguration;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Verifies that {@link UseOverridePropertiesWithPropertiesComponent} overrides properties on the
 * {@code PropertiesComponent} of a {@link CamelSpringBootTest} context (CAMEL-28931), and only logs a WARN on an
 * already started context when the overrides differ from the ones already set.
 */
@Isolated("The no-start flags are global state")
@CamelSpringBootTest
@ContextConfiguration(classes = CamelSpringBootOverridePropertiesTest.Config.class)
@DirtiesContext
public class CamelSpringBootOverridePropertiesTest {

    private static final List<String> WARNINGS = new CopyOnWriteArrayList<>();
    private static Logger handlerLogger;
    private static AbstractAppender appender;

    @Autowired
    private CamelContext camelContext;

    @Autowired
    private ConfigurableApplicationContext applicationContext;

    @BeforeAll
    static void attachAppender() {
        WARNINGS.clear();
        appender = new AbstractAppender("CamelSpringBootOverridePropertiesTest", null, null, true, Property.EMPTY_ARRAY) {
            @Override
            public void append(LogEvent event) {
                if (event.getLevel() == Level.WARN) {
                    WARNINGS.add(event.getMessage().getFormattedMessage());
                }
            }
        };
        appender.start();
        handlerLogger = (Logger) LogManager.getLogger(CamelAnnotationsHandler.class);
        handlerLogger.addAppender(appender);
    }

    @AfterAll
    static void detachAppender() {
        if (handlerLogger != null && appender != null) {
            handlerLogger.removeAppender(appender);
            appender.stop();
        }
        assertTrue(WARNINGS.isEmpty(), () -> "Unexpected warnings for identical overrides: " + WARNINGS);
    }

    @BeforeEach
    void resetMocks() {
        MockEndpoint.resetMocks(camelContext);
    }

    @UseOverridePropertiesWithPropertiesComponent
    public static Properties override() {
        Properties answer = new Properties();
        answer.put("cool.end", "mock:override");
        return answer;
    }

    @Test
    void testOverrideAppliesToCamelSpringBootTest() throws Exception {
        assertOverrideApplied();
    }

    @Test
    void testSecondMethodReusesCachedContextWithoutWarning() throws Exception {
        assertOverrideApplied();
    }

    @Test
    void testDifferentOverridesOnStartedContextLogsWarning() throws Exception {
        List<String> localWarnings = new CopyOnWriteArrayList<>();
        AbstractAppender localAppender = new AbstractAppender(
                "CamelSpringBootOverridePropertiesDiffTest", null, null, true, Property.EMPTY_ARRAY) {
            @Override
            public void append(LogEvent event) {
                if (event.getLevel() == Level.WARN) {
                    localWarnings.add(event.getMessage().getFormattedMessage());
                }
            }
        };
        localAppender.start();
        // Temporarily detach the class-level appender so this intentional warning does not trip @AfterAll.
        handlerLogger.removeAppender(appender);
        handlerLogger.addAppender(localAppender);
        try {
            CamelAnnotationsHandler.handleUseOverridePropertiesWithPropertiesComponent(
                    applicationContext, DifferentOverrides.class);
        } finally {
            handlerLogger.removeAppender(localAppender);
            localAppender.stop();
            handlerLogger.addAppender(appender);
            camelContext.getPropertiesComponent().setOverrideProperties(override());
        }

        assertEquals(1, localWarnings.size(), () -> "Expected one warning, got: " + localWarnings);
        assertTrue(localWarnings.get(0).contains("already started"), localWarnings.get(0));
        assertTrue(localWarnings.get(0).contains("@DirtiesContext"), localWarnings.get(0));
    }

    private void assertOverrideApplied() throws Exception {
        MockEndpoint mockDefault = camelContext.getEndpoint("mock:default", MockEndpoint.class);
        MockEndpoint mockOverride = camelContext.getEndpoint("mock:override", MockEndpoint.class);
        mockDefault.expectedMessageCount(0);
        mockOverride.expectedBodiesReceived("Hello");

        camelContext.createProducerTemplate().sendBody("direct:start", "Hello");

        MockEndpoint.assertIsSatisfied(camelContext);
    }

    public static class DifferentOverrides {
        @UseOverridePropertiesWithPropertiesComponent
        public static Properties override() {
            Properties answer = new Properties();
            answer.put("cool.end", "mock:other");
            return answer;
        }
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
