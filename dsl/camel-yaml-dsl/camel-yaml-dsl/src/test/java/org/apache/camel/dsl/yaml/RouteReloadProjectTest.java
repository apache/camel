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

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.TimeUnit;

import org.apache.camel.ServiceStatus;
import org.apache.camel.builder.RouteBuilder;
import org.apache.camel.dsl.yaml.support.YamlTestSupport;
import org.apache.camel.support.ResourceHelper;
import org.apache.camel.support.RouteWatcherReloadStrategy;
import org.apache.logging.log4j.Level;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.core.LogEvent;
import org.apache.logging.log4j.core.LoggerContext;
import org.apache.logging.log4j.core.appender.AbstractAppender;
import org.apache.logging.log4j.core.config.Property;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.awaitility.Awaitility.await;

/**
 * CAMEL-29107: route reload in a Maven or Gradle project, which loads the routes at startup from the output folder of
 * the build, and the changed file from the source folder.
 */
class RouteReloadProjectTest extends YamlTestSupport {

    /** Subclass to expose protected lifecycle methods for testing without a live file watcher. */
    static class TestableStrategy extends RouteWatcherReloadStrategy {
        TestableStrategy(String dir) {
            super(dir);
        }

        @Override
        public void doStart() throws Exception {
            super.doStart();
        }

        @Override
        public void doStop() throws Exception {
            super.doStop();
        }
    }

    @TempDir
    Path project;

    private final List<String> warnings = new CopyOnWriteArrayList<>();
    private AbstractAppender appender;
    private TestableStrategy strategy;
    private Path sources;

    @Override
    public void doCleanup() throws Exception {
        if (strategy != null) {
            strategy.doStop();
        }
        if (appender != null) {
            LoggerContext logging = (LoggerContext) LogManager.getContext(false);
            logging.getConfiguration().getRootLogger().removeAppender(appender.getName());
            logging.updateLoggers();
            appender.stop();
        }
    }

    @ParameterizedTest
    @ValueSource(strings = { "target/classes", "build/resources/main", "out/production/resources" })
    void theChangedFileReplacesTheOneOfTheOutputFolder(String output) throws Exception {
        start("src/main/resources", output);

        // more than one reload: also the next one must find the files that the first one loaded
        for (int i = 0; i < 3; i++) {
            write(sources, "a", "changed" + i);
            reload("a");

            assertThat(strategy.getLastError()).isNull();
            assertThat(call("a")).isEqualTo("changed" + i);
            assertThat(call("b")).isEqualTo("first");
            assertThat(context.getRoutes()).hasSize(2);
        }
        assertThat(warnings).isEmpty();
    }

    @ParameterizedTest
    @ValueSource(strings = { "target/test-classes", "build/resources/test", "out/test/resources" })
    void theChangedFileOfATestReplacesTheOneOfTheOutputFolder(String output) throws Exception {
        start("src/test/resources", output);

        write(sources, "a", "changed");
        reload("a");

        assertThat(call("a")).isEqualTo("changed");
        assertThat(context.getRoutes()).hasSize(2);
    }

    @Test
    void aMistakeGoesBackToTheContentOfTheOutputFolder() throws Exception {
        start("src/main/resources", "build/resources/main");

        Files.writeString(sources.resolve("a.yaml"), """
                - route:
                    id: a
                    from:
                      uri: direct:a
                      steps:
                        - noSuchEip: {}
                """);
        assertThatThrownBy(() -> reload("a")).isNotNull();

        assertThat(call("a")).isEqualTo("first");
        assertThat(call("b")).isEqualTo("first");
    }

    @Test
    void theRoutesWithoutAFileAreNamedInAWarning() throws Exception {
        addJavaRoutes();
        start("src/main/resources", "target/classes");

        write(sources, "a", "changed");
        reload("a");

        assertThat(call("a")).isEqualTo("changed");
        assertThat(context.getRoute("java1")).isNull();
        assertThat(warnings).singleElement().asString()
                .contains("removed 2 route(s)").contains(": java1, java2.")
                .contains("camel.main.routesReloadRemoveAllRoutes=false");

        // they are gone, so there is nothing more to say
        reload("a");
        assertThat(warnings).hasSize(1);
    }

    @Test
    void theRoutesWithoutAFileAreNamedInAWarningAlsoWhenTheReloadFails() throws Exception {
        addJavaRoutes();
        start("src/main/resources", "target/classes");

        Files.writeString(sources.resolve("a.yaml"), "- noSuchThing: {}");
        assertThatThrownBy(() -> reload("a")).isNotNull();

        assertThat(call("a")).isEqualTo("first");
        assertThat(warnings).filteredOn(w -> w.contains("java1, java2")).hasSize(1);
    }

    @Test
    void theRoutesWithoutAFileAreKeptWithoutRemoveAllRoutes() throws Exception {
        addJavaRoutes();
        start("src/main/resources", "target/classes");
        strategy.setRemoveAllRoutes(false);

        write(sources, "a", "changed");
        reload("a");

        assertThat(call("a")).isEqualTo("changed");
        assertThat(context.getRouteController().getRouteStatus("java1")).isEqualTo(ServiceStatus.Started);
        assertThat(context.getRouteController().getRouteStatus("java2")).isEqualTo(ServiceStatus.Started);
        assertThat(warnings).isEmpty();
    }

    private void addJavaRoutes() throws Exception {
        context.addRoutes(new RouteBuilder() {
            @Override
            public void configure() {
                from("direct:java1").routeId("java1").to("mock:java");
                from("direct:java2").routeId("java2").to("mock:java");
            }
        });
    }

    /** Loads a.yaml and b.yaml from the output folder, and watches the source folder, which has the same files. */
    private void start(String sourceFolder, String outputFolder) throws Exception {
        sources = Files.createDirectories(project.resolve(sourceFolder).resolve("camel"));
        Path output = Files.createDirectories(project.resolve(outputFolder).resolve("camel"));
        for (Path folder : List.of(sources, output)) {
            write(folder, "a", "first");
            write(folder, "b", "first");
        }
        context.start();
        loadRoutes(ResourceHelper.resolveResource(context, "file:" + output.resolve("a.yaml")),
                ResourceHelper.resolveResource(context, "file:" + output.resolve("b.yaml")));

        // other test classes run at the same time and log too: this test only reloads on its own thread
        long testThread = Thread.currentThread().threadId();
        appender = new AbstractAppender("reload-project", null, null, true, Property.EMPTY_ARRAY) {
            @Override
            public void append(LogEvent event) {
                if (event.getThreadId() == testThread
                        && RouteWatcherReloadStrategy.class.getName().equals(event.getLoggerName())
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

        strategy = new TestableStrategy(sources.toString());
        strategy.setCamelContext(context);
        // the file watcher is not used by the test: its reload callback is driven by hand
        strategy.doStart();
    }

    private static void write(Path folder, String name, String body) throws Exception {
        Files.writeString(folder.resolve(name + ".yaml"), """
                - route:
                    id: %s
                    from:
                      uri: direct:%s
                      steps:
                        - setBody:
                            constant: "%s"
                """.formatted(name, name, body));
    }

    private void reload(String name) throws Exception {
        Path file = sources.resolve(name + ".yaml");
        strategy.getResourceReload().onReload(file.toString(),
                ResourceHelper.resolveResource(context, "file:" + file));
    }

    private String call(String name) {
        return context.createFluentProducerTemplate().to("direct:" + name).request(String.class);
    }
}
