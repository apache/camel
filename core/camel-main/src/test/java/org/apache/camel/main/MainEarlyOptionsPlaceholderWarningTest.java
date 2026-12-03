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

/**
 * The options read before the CamelContext is built cannot resolve a property placeholder: the value is ignored with a
 * WARN that tells what happens instead.
 */
@Isolated
class MainEarlyOptionsPlaceholderWarningTest {

    private static final String LOGGER = BaseMainSupport.class.getName();

    private final List<String> warnings = new CopyOnWriteArrayList<>();
    private AbstractAppender appender;

    @BeforeEach
    void addAppender() {
        appender = new AbstractAppender("MainEarlyOptionsPlaceholderWarningTest", null, null, true, Property.EMPTY_ARRAY) {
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

    private List<String> placeholderWarnings() {
        return warnings.stream().filter(w -> w.contains("before property placeholders can be resolved")).toList();
    }

    @Test
    void testSourceFlagWithPlaceholderNamesTheEarlyOptions() {
        Main main = new Main();
        main.addInitialProperty("camel.main.autoConfigurationSystemPropertiesEnabled", "{{sysEnabled}}");
        main.addInitialProperty("sysEnabled", "false");
        main.start();
        try {
            List<String> list = placeholderWarnings();
            assertEquals(List.of("The option camel.main.autoConfigurationSystemPropertiesEnabled={{sysEnabled}} is ignored,"
                                 + " as it must be known before the CamelContext is built, which is before property"
                                 + " placeholders can be resolved, so camel.main.virtualThreadsEnabled and"
                                 + " camel.main.typeConverterStatisticsEnabled are still read from the JVM system properties."
                                 + " Use true or false instead."),
                    list);
        } finally {
            main.stop();
        }
    }

    @Test
    void testSourceFlagWithPlaceholderKeepsTheProgrammaticValue() {
        Main main = new Main();
        main.configure().setAutoConfigurationEnvironmentVariablesEnabled(false);
        main.addInitialProperty("camel.main.autoConfigurationEnvironmentVariablesEnabled", "{{envEnabled}}");
        main.addInitialProperty("envEnabled", "true");
        main.start();
        try {
            List<String> list = placeholderWarnings();
            assertEquals(List.of("The option camel.main.autoConfigurationEnvironmentVariablesEnabled={{envEnabled}} is ignored,"
                                 + " as it must be known before the CamelContext is built, which is before property"
                                 + " placeholders can be resolved, so camel.main.virtualThreadsEnabled and"
                                 + " camel.main.typeConverterStatisticsEnabled are not read from the OS environment variables."
                                 + " Use true or false instead."),
                    list);
        } finally {
            main.stop();
        }
    }

    @Test
    void testEarlyOptionWithPlaceholder() {
        Main main = new Main();
        main.addInitialProperty("camel.main.typeConverterStatisticsEnabled", "{{statsEnabled}}");
        main.addInitialProperty("statsEnabled", "true");
        main.start();
        try {
            List<String> list = placeholderWarnings();
            assertEquals(List.of("The option camel.main.typeConverterStatisticsEnabled={{statsEnabled}} is ignored,"
                                 + " as it must be known before the CamelContext is built, which is before property"
                                 + " placeholders can be resolved. Use true or false instead."),
                    list);
        } finally {
            main.stop();
        }
    }

    @Test
    void testEarlyOptionWithPlaceholderSaysTheStatisticsStayDisabled() {
        Main main = new Main();
        main.addInitialProperty("camel.main.typeConverterStatisticsEnabled", "{{statsEnabled}}");
        main.addInitialProperty("statsEnabled", "true");
        main.start();
        try {
            List<String> list = warnings.stream().filter(w -> w.contains("is set after the CamelContext is built")).toList();
            assertEquals(List.of("The option camel.main.typeConverterStatisticsEnabled=true is set after the CamelContext"
                                 + " is built and has no effect, the type converter statistics stay disabled. Use"
                                 + " camel.main.typeConverterStatisticsEnabled with true or false in the properties, the OS"
                                 + " environment variables or the JVM system properties, or set it in Java code before"
                                 + " Camel Main starts."),
                    list);
        } finally {
            main.stop();
        }
    }
}
