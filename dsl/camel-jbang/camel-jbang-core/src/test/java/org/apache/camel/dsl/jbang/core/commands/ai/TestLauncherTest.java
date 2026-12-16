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
package org.apache.camel.dsl.jbang.core.commands.ai;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.List;
import java.util.function.Supplier;
import java.util.stream.Collectors;
import java.util.stream.IntStream;

import org.apache.camel.dsl.jbang.core.common.CommandLineHelper;
import org.apache.camel.util.json.JsonArray;
import org.apache.camel.util.json.JsonObject;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.DisabledOnOs;
import org.junit.jupiter.api.condition.OS;
import org.junit.jupiter.api.io.TempDir;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;

/**
 * CAMEL-28261: camel_test_run runs a Citrus test with camel test run --json, and stops the app that runs from the
 * project for a test that starts the integration itself. The camel command is a shell script here.
 */
@DisabledOnOs(value = OS.WINDOWS, disabledReason = "the camel command is a shell script")
class TestLauncherTest {

    // an integration that runs from the project: it writes its pid file and status file, as the CLI connector does,
    // and runs until its pid file is removed, as camel stop does
    private static final String APP = "d=DIR; touch \"$d/$$\";"
                                      + " echo '{\"context\":{\"name\":\"orders\",\"phase\":5,\"state\":\"Started\"},"
                                      + "\"runtime\":{\"directory\":\"PROJECT\"}}' > \"$d/$$-status.json\";"
                                      + " while [ -f \"$d/$$\" ]; do sleep 0.1; done; rm -f \"$d/$$-status.json\"";

    private static final String TEST = "name: orders-test\nactions:\n  - echo:\n      message: hello\n";

    private static final String TEST_WITH_RUN = """
            name: orders-test
            actions:
              - camel:
                  jbang:
                    run:
                      integration:
                        name: "orders"
                        file: "../orders.camel.yaml"
            """;

    @TempDir
    Path home;
    @TempDir
    Path project;
    @TempDir
    Path scripts;

    private Path previousHome;
    private Supplier<List<String>> previousCommand;
    private Path camelDir;

    @BeforeEach
    void useHome() throws IOException {
        previousHome = CommandLineHelper.getHomeDir();
        CommandLineHelper.useHomeDir(home.toString());
        camelDir = CommandLineHelper.getCamelDir();
        Files.createDirectories(camelDir);
        previousCommand = IntegrationLauncher.camelCommand;
        Files.createDirectories(project.resolve("test"));
        Files.writeString(project.resolve("orders.camel.yaml"), "- from:\n    uri: timer:tick\n    steps: []\n");
    }

    @AfterEach
    void restore() throws IOException {
        IntegrationLauncher.camelCommand = previousCommand;
        // stop what is left, as camel stop does
        try (var files = Files.list(camelDir)) {
            for (Path f : files.filter(f -> f.getFileName().toString().matches("\\d+")).toList()) {
                Files.deleteIfExists(f);
            }
        }
        CommandLineHelper.useHomeDir(previousHome.toString());
    }

    @Test
    void answersWithTheResultOfTheTest() throws Exception {
        Files.writeString(project.resolve("test/orders.citrus.it.yaml"), TEST);
        camel("echo 'Downloading dependencies'; echo '{\"status\":\"passed\",\"exitCode\":0,\"tests\":1}'");

        JsonObject result = TestLauncher.run(project, "test/orders.citrus.it.yaml", Duration.ofSeconds(30));

        assertThat(result.getString("status")).isEqualTo("passed");
        assertThat(result.getInteger("tests")).isEqualTo(1);
        assertThat(result.getString("file")).isEqualTo("test/orders.citrus.it.yaml");
        assertThat(result.getString("command")).endsWith(" test run test/orders.citrus.it.yaml --json");
        assertThat(result).doesNotContainKeys("app", "stopped", "integrations", "output");
    }

    @Test
    void aRunThatPrintsNoResultIsAnError() throws Exception {
        Files.writeString(project.resolve("test/orders.citrus.it.yaml"), TEST);
        camel("echo 'ERROR: Unknown command: test'; exit 2");

        JsonObject result = TestLauncher.run(project, "test/orders.citrus.it.yaml", Duration.ofSeconds(30));

        assertThat(result.getString("status")).isEqualTo("error");
        assertThat(result.getInteger("exitCode")).isEqualTo(2);
        assertThat(result.getString("output")).contains("ERROR: Unknown command: test");
    }

    @Test
    void aTestFileThatDoesNotExistIsAnError() {
        camel("echo '{\"status\":\"passed\"}'");

        JsonObject result = TestLauncher.run(project, "test/nope.citrus.it.yaml", Duration.ofSeconds(30));

        assertThat(result.getString("status")).isEqualTo("error");
        assertThat(result.getString("error")).startsWith("No such test file: test/nope.citrus.it.yaml in ");
    }

    @Test
    void aTestThatRunsLongerThanItsTimeoutIsStoppedWithWhatItStarted() throws Exception {
        Files.writeString(project.resolve("test/orders.citrus.it.yaml"), TEST);
        Path child = project.resolve("child");
        camel("sleep 60 & echo $! > '" + child + "'; wait");

        JsonObject result = TestLauncher.run(project, "test/orders.citrus.it.yaml", Duration.ofSeconds(2));

        assertThat(result.getString("status")).isEqualTo("timeout");
        assertThat(result.getString("error")).isEqualTo("The test did not end within 2 seconds, and was stopped");
        long pid = Long.parseLong(Files.readString(child).strip());
        await().atMost(Duration.ofSeconds(20)).until(() -> ProcessHandle.of(pid).map(p -> !p.isAlive()).orElse(true));
    }

    @Test
    void theAppIsStoppedForATestThatStartsTheIntegrationAndStartedAgainAfterIt() throws Exception {
        Files.writeString(project.resolve("test/orders.citrus.it.yaml"), TEST_WITH_RUN);
        IntegrationLauncher.camelCommand = () -> List.of("sh", "-c", app(), "sh");
        JsonObject started = IntegrationLauncher.run(project, List.of("orders.camel.yaml"), "orders", true, List.of());
        assertThat(started.getString("status")).isEqualTo("started");
        long pid = started.getLong("pid");
        // the test passes only when the app is not running
        camel("if [ -f '" + camelDir.resolve(Long.toString(pid)) + "' ]; then echo '{\"status\":\"failed\"}';"
              + " else echo '{\"status\":\"passed\"}'; fi");

        JsonObject result = TestLauncher.run(project, "test/orders.citrus.it.yaml", Duration.ofSeconds(30));

        assertThat(result.getString("status")).isEqualTo("passed");
        assertThat(result.getString("app"))
                .startsWith("orders (pid " + pid + "), which ran from the directory, was stopped for the test, as the"
                            + " test starts the integration itself. Restarted orders as pid ");
        assertThat(ProcessHandle.of(pid).map(ProcessHandle::isAlive).orElse(false)).isFalse();
        String app = result.getString("app");
        long restarted = Long.parseLong(app.substring(app.lastIndexOf(' ') + 1, app.length() - 1));
        assertThat(ProcessHandle.of(restarted).map(ProcessHandle::isAlive).orElse(false)).isTrue();
    }

    @Test
    void theAppKeepsRunningForATestThatDoesNotStartTheIntegration() throws Exception {
        Files.writeString(project.resolve("test/orders.citrus.it.yaml"), TEST);
        IntegrationLauncher.camelCommand = () -> List.of("sh", "-c", app(), "sh");
        long pid = IntegrationLauncher.run(project, List.of("orders.camel.yaml"), "orders", true, List.of()).getLong("pid");
        camel("echo '{\"status\":\"passed\"}'");

        JsonObject result = TestLauncher.run(project, "test/orders.citrus.it.yaml", Duration.ofSeconds(30));

        assertThat(result.getString("status")).isEqualTo("passed");
        assertThat(result).doesNotContainKey("app");
        assertThat(ProcessHandle.of(pid).map(ProcessHandle::isAlive).orElse(false)).isTrue();
    }

    @Test
    void anIntegrationThatTheTestLeftRunningIsStopped() throws Exception {
        Files.writeString(project.resolve("test/orders.citrus.it.yaml"), TEST);
        Path script = Files.writeString(scripts.resolve("app.sh"), app());
        Path left = scripts.resolve("left");
        // the test starts the integration, and fails before its own stop
        camel("sh '" + script + "' & echo $! > '" + left + "'; sleep 2; echo '{\"status\":\"failed\"}'; exit 1");

        JsonObject result = TestLauncher.run(project, "test/orders.citrus.it.yaml", Duration.ofSeconds(30));

        assertThat(result.getString("status")).isEqualTo("failed");
        long pid = Long.parseLong(Files.readString(left).strip());
        assertThat((JsonArray) result.get("stopped")).singleElement().asString().endsWith("(pid " + pid + ")");
        await().atMost(Duration.ofSeconds(20)).until(() -> ProcessHandle.of(pid).map(p -> !p.isAlive()).orElse(true));
    }

    @Test
    void aTestStartsTheIntegrationWithARunAction() throws Exception {
        assertThat(TestLauncher.startsIntegration(Files.writeString(project.resolve("a.yaml"), TEST_WITH_RUN))).isTrue();
        assertThat(TestLauncher.startsIntegration(Files.writeString(project.resolve("b.yaml"),
                "actions:\n  - camel:\n      cli:\n        run:\n          integration:\n            name: x\n"))).isTrue();
        assertThat(TestLauncher.startsIntegration(Files.writeString(project.resolve("c.xml"),
                "<test><actions><camel><jbang>\n  <run><integration name=\"x\"/></run></jbang></camel></actions></test>")))
                .isTrue();
        assertThat(TestLauncher.startsIntegration(Files.writeString(project.resolve("D.java"),
                "t.run(camel().jbang().run().integration(\"x.camel.yaml\"));"))).isTrue();
        // a test that sends to the running app, and verifies its log
        assertThat(TestLauncher.startsIntegration(Files.writeString(project.resolve("e.yaml"),
                "actions:\n  - camel:\n      jbang:\n        verify:\n          integration: orders\n"))).isFalse();
        assertThat(TestLauncher.startsIntegration(project.resolve("nope.yaml"))).isFalse();
    }

    @Test
    void theResultIsTheLastJsonLineOfTheOutput() {
        assertThat(TestLauncher.parse("{\"status\":\"x\"}\nnoise\n{\"status\":\"passed\"}\n").getString("status"))
                .isEqualTo("passed");
        assertThat(TestLauncher.parse("{ broken }\n")).isNull();
        assertThat(TestLauncher.parse("")).isNull();
    }

    @Test
    void theLogTailIsTheLastLinesOfTheLog() throws Exception {
        String lines = IntStream.rangeClosed(1, 50).mapToObj(i -> "line " + i).collect(Collectors.joining("\n"));
        Path log = Files.writeString(project.resolve("orders.log"), lines + "\n");

        String tail = TestLauncher.logTail(log);

        assertThat(tail.lines()).hasSize(TestLauncher.LOG_TAIL_LINES).first().isEqualTo("line 31");
        assertThat(tail).endsWith("line 50");
        assertThat(TestLauncher.logTail(project.resolve("nope.log"))).isEmpty();
    }

    private String app() {
        return APP.replace("DIR", "'" + camelDir + "'").replace("PROJECT", project.toString());
    }

    // the arguments are those of the script ($1, $2, ...): test run <file> --json
    private void camel(String script) {
        IntegrationLauncher.camelCommand = () -> List.of("sh", "-c", script, "sh");
    }
}
