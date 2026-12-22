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
package org.apache.camel.component.ai.tool;

import java.util.List;
import java.util.Map;
import java.util.concurrent.CopyOnWriteArrayList;

import org.apache.logging.log4j.Level;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.core.LogEvent;
import org.apache.logging.log4j.core.Logger;
import org.apache.logging.log4j.core.appender.AbstractAppender;
import org.apache.logging.log4j.core.config.Property;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * A parameter type that is not known becomes a string, and is logged at WARN, as an unknown parameter property is.
 */
class AiToolParameterTypeWarnTest {

    private final List<String> warnings = new CopyOnWriteArrayList<>();
    private Logger logger;
    private AbstractAppender appender;

    @BeforeEach
    void attachAppender() {
        appender = new AbstractAppender("AiToolParameterTypeWarnTest", null, null, true, Property.EMPTY_ARRAY) {
            @Override
            public void append(LogEvent event) {
                if (event.getLevel() == Level.WARN) {
                    warnings.add(event.getMessage().getFormattedMessage());
                }
            }
        };
        appender.start();
        logger = (Logger) LogManager.getLogger(AiToolParameterHelper.class);
        logger.addAppender(appender);
    }

    @AfterEach
    void detachAppender() {
        logger.removeAppender(appender);
        appender.stop();
    }

    @Test
    void unknownTypeIsLoggedAndBecomesString() {
        Map<String, AiToolParameterHelper.ParameterDef> defs
                = AiToolParameterHelper.parseParameterMetadata(Map.of("count", "intger", "tags", "array"));

        assertThat(AiToolParameterHelper.buildJsonSchemaFromDefs(defs))
                .contains("\"count\":{\"type\":\"string\"}")
                .contains("\"tags\":{\"type\":\"string\"}");
        assertThat(warnings).hasSize(2)
                .anySatisfy(message -> assertThat(message).contains("'intger'").contains("'count'"))
                .anySatisfy(message -> assertThat(message).contains("'array'").contains("'tags'"));
    }

    @Test
    void knownTypesAreNotLogged() {
        AiToolParameterHelper.parseParameterMetadata(Map.of(
                "a", "string", "b", "Integer", "c", "int", "d", "long", "e", "number", "f", "double", "g", "float",
                "h", "boolean", "i", "bool", "j", ""));

        assertThat(warnings).isEmpty();
    }
}
