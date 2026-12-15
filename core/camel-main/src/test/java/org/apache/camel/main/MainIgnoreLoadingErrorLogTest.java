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
package org.apache.camel.main;

import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;

import org.apache.camel.RuntimeCamelException;
import org.apache.camel.builder.RouteBuilder;
import org.apache.camel.support.ResourceHelper;
import org.apache.logging.log4j.Level;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.core.LogEvent;
import org.apache.logging.log4j.core.LoggerContext;
import org.apache.logging.log4j.core.appender.AbstractAppender;
import org.apache.logging.log4j.core.config.Configuration;
import org.apache.logging.log4j.core.config.LoggerConfig;
import org.apache.logging.log4j.core.config.Property;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.parallel.Isolated;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;

/**
 * An ignored loading error is logged with the resource of the routes and the message of the root cause (CAMEL-28304).
 */
@Isolated
class MainIgnoreLoadingErrorLogTest {

    private static final String LOGGER = RoutesConfigurer.class.getName();

    private final List<String> warnings = new CopyOnWriteArrayList<>();
    private AbstractAppender appender;

    @BeforeEach
    void addAppender() {
        appender = new AbstractAppender("MainIgnoreLoadingErrorLogTest", null, null, true, Property.EMPTY_ARRAY) {
            @Override
            public void append(LogEvent event) {
                if (event.getLevel() == Level.WARN) {
                    warnings.add(event.getMessage().getFormattedMessage());
                }
            }
        };
        appender.start();
        LoggerContext ctx = (LoggerContext) LogManager.getContext(false);
        Configuration config = ctx.getConfiguration();
        LoggerConfig loggerConfig = new LoggerConfig(LOGGER, Level.WARN, true);
        loggerConfig.addAppender(appender, Level.WARN, null);
        config.addLogger(LOGGER, loggerConfig);
        ctx.updateLoggers();
    }

    @AfterEach
    void removeAppender() {
        LoggerContext ctx = (LoggerContext) LogManager.getContext(false);
        ctx.getConfiguration().removeLogger(LOGGER);
        ctx.updateLoggers();
        appender.stop();
    }

    @Test
    void testIgnoredErrorHasTheResourceAndTheRootCause() {
        BadRoute bad = new BadRoute();
        bad.setResource(ResourceHelper.fromString("file:bad.camel.yaml", ""));

        Main main = new Main();
        main.configure().withRoutesCollectorIgnoreLoadingError(true);
        main.configure().addRoutesBuilder(bad);
        main.configure().addRoutesBuilder(new GoodRoute());
        main.start();
        try {
            assertNotNull(main.getCamelContext().getRoute("good"), "The other routes should start");
            assertEquals(1, warnings.size(), warnings.toString());
            assertEquals("Ignore loading error: file:bad.camel.yaml due to: Error pre-parsing resource: file:bad.camel.yaml"
                         + " Caused by: expected <block end> at line 7, column 8. This exception is ignored.",
                    warnings.get(0));
        } finally {
            main.stop();
        }
    }

    static class BadRoute extends RouteBuilder {
        @Override
        public void configure() {
            throw new RuntimeCamelException(
                    "Error pre-parsing resource: file:bad.camel.yaml",
                    new IllegalArgumentException("expected <block end> at line 7, column 8"));
        }
    }

    static class GoodRoute extends RouteBuilder {
        @Override
        public void configure() {
            from("direct:good").routeId("good").to("mock:result");
        }
    }
}
