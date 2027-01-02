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
package org.apache.camel.dsl.java.joor;

import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.TimeUnit;
import java.util.function.Consumer;

import org.apache.camel.CamelContext;
import org.apache.camel.impl.DefaultCamelContext;
import org.apache.camel.support.PluginHelper;
import org.apache.camel.support.ResourceHelper;
import org.apache.camel.support.compile.BindToRegistryCompilePostProcessor;
import org.apache.logging.log4j.Level;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.core.LogEvent;
import org.apache.logging.log4j.core.LoggerContext;
import org.apache.logging.log4j.core.appender.AbstractAppender;
import org.apache.logging.log4j.core.config.Property;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;

/**
 * CAMEL-29089: a class with {@link org.apache.camel.BindToRegistry} that Camel cannot create is named in a WARN, with
 * the {@link BindToRegistryCompilePostProcessor} that the Camel CLI uses, and also without it.
 */
class JavaBeanNotCreatedTest {

    private final List<String> warnings = new CopyOnWriteArrayList<>();
    private AbstractAppender appender;

    @BeforeEach
    void startCapture() {
        // other test classes run at the same time and log too: this test only loads classes on its own thread
        long testThread = Thread.currentThread().threadId();
        appender = new AbstractAppender("bean-not-created", null, null, true, Property.EMPTY_ARRAY) {
            @Override
            public void append(LogEvent event) {
                if (event.getThreadId() == testThread
                        && BindToRegistryCompilePostProcessor.class.getName().equals(event.getLoggerName())
                        && event.getLevel() == Level.WARN) {
                    warnings.add(event.getMessage().getFormattedMessage());
                }
            }
        };
        appender.start();
        LoggerContext logging = (LoggerContext) LogManager.getContext(false);
        // another test class can still be starting log4j, which then drops the appender
        await().atMost(30, TimeUnit.SECONDS).until(logging::isStarted);
        logging.getConfiguration().getRootLogger().addAppender(appender, Level.ALL, null);
        logging.updateLoggers();
    }

    @AfterEach
    void stopCapture() {
        LoggerContext logging = (LoggerContext) LogManager.getContext(false);
        logging.getConfiguration().getRootLogger().removeAppender(appender.getName());
        logging.updateLoggers();
        appender.stop();
    }

    @ParameterizedTest
    @CsvSource(delimiter = '|', textBlock = """
            true  | class NotCreated { public NotCreated(String name) { } } | it has no public constructor without parameters
            false | class NotCreated { public NotCreated(String name) { } } | it has no public constructor without parameters
            true  | class NotCreated { private NotCreated() { } }           | it has no public constructor without parameters
            true  | abstract class NotCreated { }                           | it is abstract
            false | interface NotCreated { }                                | it is an interface
            """)
    void aClassThatCannotBeCreatedIsNamedInAWarning(boolean compilePostProcessor, String declaration, String reason)
            throws Exception {
        load(compilePostProcessor, "NotCreated", "@BindToRegistry(\"shop\") public " + declaration, context -> {
            assertThat(context.getRegistry().lookupByName("shop")).isNull();
            assertThat(warnings).singleElement().asString()
                    .startsWith("The class NotCreated has @BindToRegistry, but is not in the registry")
                    .contains("as " + reason + ".");
        });
    }

    @ParameterizedTest
    @ValueSource(booleans = { true, false })
    void otherClassesAreNotNamed(boolean compilePostProcessor) throws Exception {
        load(compilePostProcessor, "Created", "@BindToRegistry(\"shop\") public class Created { }", context -> {
            assertThat(context.getRegistry().lookupByName("shop")).isNotNull();
            assertThat(warnings).isEmpty();
        });
        load(compilePostProcessor, "Plain", "public class Plain { public Plain(String name) { } }",
                context -> assertThat(warnings).isEmpty());
    }

    private static void load(boolean compilePostProcessor, String name, String source, Consumer<CamelContext> test)
            throws Exception {
        try (CamelContext context = new DefaultCamelContext()) {
            if (compilePostProcessor) {
                context.getRegistry().bind("myPostProcessor", new BindToRegistryCompilePostProcessor());
            }
            PluginHelper.getRoutesLoader(context).loadRoutes(
                    ResourceHelper.fromString(name + ".java", "import org.apache.camel.BindToRegistry;\n" + source));
            test.accept(context);
        }
    }
}
