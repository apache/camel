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
package org.apache.camel.dsl.jbang.core.commands.tui;

import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.FileTime;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.Executor;

import dev.tamboui.buffer.Buffer;
import dev.tamboui.layout.Rect;
import dev.tamboui.style.Style;
import dev.tamboui.terminal.Frame;
import dev.tamboui.text.Line;
import dev.tamboui.text.Span;
import org.apache.camel.util.json.JsonArray;
import org.apache.camel.util.json.JsonObject;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * The Citrus tests run from the run options form ({@link CitrusTestRuns}) and the Tests screen ({@link TestsTab}), with
 * a launcher that answers as camel test run --json does, so no test runs for real.
 */
class CitrusTestRunsTest {

    private static final String TEST = """
            name: orders-test
            actions:
              - camel:
                  cli:
                    run:
                      integration:
                        file: "../orders.camel.yaml"
                        name: "orders"
                        systemProperties:
                          file: "../application.properties"
              - http:
                  client: "http://localhost:8080"
            """;

    private final List<String> notes = new ArrayList<>();
    private final List<String> selected = new ArrayList<>();

    private CitrusTestRuns runs(CitrusTestRuns.Launcher launcher, Executor executor) {
        CitrusTestRuns runs = new CitrusTestRuns(launcher, executor);
        runs.setNotifier((msg, error) -> notes.add((error ? "error: " : "") + msg));
        runs.setAutoSelect(selected::add);
        return runs;
    }

    private static JsonObject passed(String name) {
        JsonObject test = new JsonObject();
        test.put("name", name);
        test.put("status", "passed");
        JsonObject result = new JsonObject();
        result.put("status", "passed");
        result.put("results", new JsonArray(List.of(test)));
        return result;
    }

    private static JsonObject failed(String name, Path log) {
        JsonObject test = new JsonObject();
        test.put("name", name);
        test.put("status", "failed");
        test.put("action", "http:receive-response");
        test.put("error", "Values not equal for header element 'status', expected '200' but was '500'");
        test.put("cause", "Connection refused");
        // camel test run has the log of the integrations in the result of the failed test (CAMEL-28439)
        test.put("integrations", integrations());
        JsonObject result = new JsonObject();
        result.put("status", "failed");
        result.put("results", new JsonArray(List.of(test)));
        result.put("log", log.toString());
        return result;
    }

    private static JsonArray integrations() {
        JsonObject integration = new JsonObject();
        integration.put("name", "orders");
        integration.put("pid", 4711L);
        integration.put("tail", "ERROR Failed delivery for exchange\nCaused by: boom");
        return new JsonArray(List.of(integration));
    }

    @Test
    void aTestRunsInItsFolderAndSelectsTheIntegrationItStarts(@TempDir Path dir) throws Exception {
        Files.createDirectories(dir.resolve("test"));
        Files.writeString(dir.resolve("test/orders.citrus.it.yaml"), TEST);
        List<String> launched = new ArrayList<>();
        CitrusTestRuns runs = runs((folder, file, timeout) -> {
            launched.add(folder + "|" + file + "|" + timeout);
            return passed("orders-test");
        }, Runnable::run);

        List<CitrusTestRuns.Run> added = runs.run("orders", List.of("test/orders.citrus.it.yaml"), () -> dir);

        assertThat(launched).containsExactly(dir + "|test/orders.citrus.it.yaml|" + CitrusTestRuns.TIMEOUT);
        CitrusTestRuns.Run run = added.get(0);
        assertThat(run.status()).isEqualTo("passed");
        assertThat(run.isPassed()).isTrue();
        assertThat(run.label()).isEqualTo("orders-test");
        assertThat(run.integration).isEqualTo("orders");
        assertThat(run.failure()).isNull();
        assertThat(selected).containsExactly("orders");
        assertThat(notes).containsExactly("Testing: orders.citrus.it.yaml (starts orders)", "Test passed: orders-test");
        assertThat(runs.isBusy()).isFalse();
    }

    @Test
    void aFailedTestSaysWhichActionFailedAndKeepsItsLog(@TempDir Path dir) throws Exception {
        Files.createDirectories(dir.resolve(".citrus-jbang"));
        Path log = dir.resolve(CitrusTestRuns.RUN_LOG);
        Files.writeString(log, "\u001B[32mINFO\u001B[0m Starting\nERROR action http:receive-response failed\n");
        CitrusTestRuns runs = runs((folder, file, timeout) -> failed("orders-test", log), Runnable::run);

        CitrusTestRuns.Run run = runs.run("orders", List.of("test/orders.citrus.it.yaml"), () -> dir).get(0);

        assertThat(run.status()).isEqualTo("failed");
        assertThat(run.failedAction()).isEqualTo("http:receive-response");
        assertThat(run.failure()).startsWith("http:receive-response: Values not equal");
        // without colours, and kept when the folder is gone
        assertThat(run.logTail()).containsExactly("INFO Starting", "ERROR action http:receive-response failed");
        Files.delete(log);
        assertThat(run.logTail()).hasSize(2);
        assertThat(notes).last().asString()
                .startsWith("error: Test failed: orders-test - http:receive-response: Values not equal");

        String detail = text(TestsTab.detailLines(run));
        assertThat(detail).contains(
                "failed", "orders-test",
                "Failed action: http:receive-response",
                "Cause: Connection refused",
                "The end of the log of orders (pid 4711):",
                "Caused by: boom",
                "The end of the log of the test (.citrus-jbang/test-run.log):",
                "ERROR action http:receive-response failed");
    }

    @Test
    void aRunWithoutTheResultOfATestShowsTheLogOfTheIntegrationToo(@TempDir Path dir) {
        // a test that timed out: the log of the integration is in the result of the run
        JsonObject result = new JsonObject();
        result.put("status", "timeout");
        result.put("error", "The test did not end in 300 seconds");
        result.put("integrations", integrations());
        CitrusTestRuns runs = runs((folder, file, timeout) -> result, Runnable::run);

        CitrusTestRuns.Run run = runs.run("orders", List.of("test/orders.citrus.it.yaml"), () -> dir).get(0);

        assertThat(text(TestsTab.detailLines(run))).contains(
                "Error: The test did not end in 300 seconds",
                "The end of the log of orders (pid 4711):",
                "Caused by: boom");
    }

    @Test
    void theTestsRunOneAfterTheOtherAndWaitTheirTurn(@TempDir Path dir) {
        List<Runnable> queue = new ArrayList<>();
        CitrusTestRuns runs = runs((folder, file, timeout) -> passed(file), queue::add);

        List<CitrusTestRuns.Run> added = runs.run("orders", List.of("test/a.citrus.it.yaml", "test/b.citrus.it.yaml"),
                () -> dir);

        assertThat(added).extracting(CitrusTestRuns.Run::status).containsExactly("queued", "queued");
        assertThat(runs.isBusy()).isTrue();
        queue.get(0).run();
        assertThat(added).extracting(CitrusTestRuns.Run::status).containsExactly("passed", "queued");
        queue.get(1).run();
        assertThat(runs.isBusy()).isFalse();

        // run again: a new run of the same test, in the same folder
        CitrusTestRuns.Run again = runs.rerun(added.get(0));
        assertThat(again.id).isEqualTo(3);
        assertThat(again.file).isEqualTo("test/a.citrus.it.yaml");
        queue.get(2).run();
        assertThat(again.dir).isEqualTo(dir);

        runs.clearEnded();
        assertThat(runs.isEmpty()).isTrue();
    }

    @Test
    void aFolderThatCannotBeMadeIsAnError() {
        CitrusTestRuns runs = runs((folder, file, timeout) -> passed(file), Runnable::run);

        CitrusTestRuns.Run run = runs.run("orders", List.of("test/orders.citrus.it.yaml"), () -> {
            throw new IllegalStateException("No such example");
        }).get(0);

        assertThat(run.status()).isEqualTo("error");
        assertThat(run.failure()).isEqualTo("Cannot run the test: No such example");
        assertThat(run.label()).isEqualTo("orders.citrus.it.yaml");
    }

    @Test
    void theNameOfTheIntegrationThatATestStarts() {
        assertThat(CitrusTestRuns.integrationName(TEST)).isEqualTo("orders");
        assertThat(CitrusTestRuns.integrationName("""
                actions:
                  - camel:
                      jbang:
                        run:
                          integration:
                            name: refunds # the app
                """)).isEqualTo("refunds");
        // a test that starts no integration, or names none
        assertThat(CitrusTestRuns.integrationName("actions:\n  - http:\n      client: x\nname: other\n")).isNull();
        assertThat(CitrusTestRuns.integrationName("""
                actions:
                  - camel:
                      cli:
                        run:
                          integration:
                            file: orders.camel.yaml
                  - echo:
                      message: hi
                name: orders-test
                """)).isNull();
    }

    @Test
    void theTailOfALog(@TempDir Path dir) throws Exception {
        Path log = dir.resolve("big.log");
        StringBuilder sb = new StringBuilder();
        for (int i = 1; i <= 5000; i++) {
            sb.append("line ").append(i).append('\n');
        }
        Files.writeString(log, sb);

        List<String> tail = CitrusTestRuns.tail(log, 3);
        assertThat(tail).containsExactly("line 4998", "line 4999", "line 5000");
        assertThat(CitrusTestRuns.tail(dir.resolve("none.log"), 3)).isEmpty();
        // the log of an earlier run, older than the run: not shown
        Files.setLastModifiedTime(log, FileTime.fromMillis(System.currentTimeMillis() - 60_000));
        assertThat(CitrusTestRuns.tail(log, 3, System.currentTimeMillis())).isEmpty();
        assertThat(CitrusTestRuns.tail(log, 3, System.currentTimeMillis() - 120_000)).hasSize(3);
    }

    @Test
    void theTestsScreen(@TempDir Path dir) {
        List<Runnable> queue = new ArrayList<>();
        CitrusTestRuns runs = runs((folder, file, timeout) -> file.startsWith("test/a")
                ? passed("a-test") : failed("b-test", dir.resolve("none.log")), queue::add);
        runs.run("orders", List.of("test/a.citrus.it.yaml", "test/b.citrus.it.yaml"), () -> dir);
        queue.get(0).run();
        queue.get(1).run();
        runs.run("orders", List.of("test/c.citrus.it.yaml"), () -> dir);
        TestsTab tab = new TestsTab(null, runs);

        Rect area = new Rect(0, 0, 140, 30);
        Buffer buffer = Buffer.empty(area);
        Theme.resetForTesting();
        tab.render(Frame.forTesting(buffer), area);
        String screen = HealthTabRenderTest.bufferToString(buffer);

        assertThat(screen).contains("Citrus tests [1/2 passed, 1 to go]", "a-test", "b-test", "c.citrus.it.yaml",
                "passed", "failed", "queued", "http:receive-response");

        JsonObject data = tab.getTableDataAsJson();
        JsonArray rows = data.getCollection("rows");
        assertThat(rows).hasSize(3);
        JsonObject b = (JsonObject) rows.get(1);
        assertThat(b.getString("status")).isEqualTo("failed");
        assertThat(b.getString("failure")).startsWith("http:receive-response: ");
        assertThat(b.getString("cause")).isEqualTo("Connection refused");
    }

    @Test
    void theDetailFollowsTheEndOfTheLogOfAPassedTestAndShowsAFailedOneFromTheTop(@TempDir Path dir) throws Exception {
        Files.createDirectories(dir.resolve(".citrus-jbang"));
        Path log = dir.resolve(CitrusTestRuns.RUN_LOG);
        StringBuilder sb = new StringBuilder();
        for (int i = 1; i <= 100; i++) {
            sb.append(String.format("log line %03d%n", i));
        }
        Files.writeString(log, sb);
        CitrusTestRuns runs = runs((folder, file, timeout) -> file.startsWith("test/a")
                ? passed("a-test") : failed("b-test", log), Runnable::run);
        runs.run("orders", List.of("test/a.citrus.it.yaml", "test/b.citrus.it.yaml"), () -> dir);
        TestsTab tab = new TestsTab(null, runs);
        Theme.resetForTesting();
        Rect area = new Rect(0, 0, 140, 30);

        // the first run passed: the end of its log, with the outcome of the test
        tab.navigateUp();
        String screen = render(tab, area);
        assertThat(screen).contains("log line 100").doesNotContain("log line 001");

        // the second failed: its error first
        tab.navigateDown();
        screen = render(tab, area);
        assertThat(screen).contains("http:receive-response").doesNotContain("log line 100");
    }

    @Test
    void aFailedLineOfTheLogIsAnErrorButNotTheSummaryOfNoFailures() {
        Theme.resetForTesting();
        assertThat(TestsTab.logStyle("INFO LoggingReporter :   FAILED:   0 (0.0%)")).isEqualTo(Style.EMPTY);
        assertThat(TestsTab.logStyle("INFO LoggingReporter :   FAILED:   1 (100.0%)")).isEqualTo(Theme.error());
        assertThat(TestsTab.logStyle("INFO LoggingReporter : ✘ TEST FAILED: orders-test")).isEqualTo(Theme.error());
        assertThat(TestsTab.logStyle("INFO LoggingReporter : ✔ TEST SUCCESS: orders-test")).isEqualTo(Style.EMPTY);
    }

    private static String render(TestsTab tab, Rect area) {
        Buffer buffer = Buffer.empty(area);
        tab.render(Frame.forTesting(buffer), area);
        return HealthTabRenderTest.bufferToString(buffer);
    }

    private static String text(List<Line> lines) {
        StringBuilder sb = new StringBuilder();
        for (Line line : lines) {
            for (Span span : line.spans()) {
                sb.append(span.content());
            }
            sb.append('\n');
        }
        return sb.toString();
    }
}
