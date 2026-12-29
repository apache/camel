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
package org.apache.camel.dsl.yaml;

import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;

import org.apache.camel.dsl.yaml.support.YamlTestSupport;
import org.apache.logging.log4j.Level;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.core.LogEvent;
import org.apache.logging.log4j.core.Logger;
import org.apache.logging.log4j.core.appender.AbstractAppender;
import org.apache.logging.log4j.core.config.Property;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.parallel.Isolated;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * CAMEL-29000: a YAML file without a list of routes is warned about once, and an API specification is not.
 */
@Isolated
class UnsupportedTopLevelWarnTest extends YamlTestSupport {

    private final List<String> warnings = new CopyOnWriteArrayList<>();
    private AbstractAppender appender;

    @BeforeEach
    void setupLogging() {
        appender = new AbstractAppender("unsupported-top-level", null, null, false, Property.EMPTY_ARRAY) {
            @Override
            public void append(LogEvent event) {
                if (event.getLevel() == Level.WARN) {
                    warnings.add(event.getMessage().getFormattedMessage());
                }
            }
        };
        appender.start();
        ((Logger) LogManager.getLogger(YamlRoutesBuilderLoader.class)).addAppender(appender);
    }

    @AfterEach
    void cleanupLogging() {
        ((Logger) LogManager.getLogger(YamlRoutesBuilderLoader.class)).removeAppender(appender);
        appender.stop();
    }

    @ParameterizedTest
    @ValueSource(strings = { "openapi: 3.0.3", "swagger: '2.0'", "asyncapi: 3.0.0" })
    void anApiSpecificationIsNotWarnedAbout(String version) throws Exception {
        loadRoutesNoValidate(version + """

                info:
                  title: orders
                  version: "1"
                """);
        assertThat(warnings).isEmpty();
        assertThat(context.getRoutes()).isEmpty();
    }

    @Test
    void anotherFileIsWarnedAboutOnce() throws Exception {
        loadRoutesNoValidate("""
                foo: bar
                """);
        assertThat(warnings).singleElement().asString().contains("Unsupported top-level YAML node");
    }
}
