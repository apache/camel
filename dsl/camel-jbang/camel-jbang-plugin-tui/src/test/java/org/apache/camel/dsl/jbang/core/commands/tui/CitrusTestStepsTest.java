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

import dev.tamboui.text.CharWidth;
import dev.tamboui.text.Line;
import dev.tamboui.text.Span;
import org.apache.camel.dsl.jbang.core.commands.tui.CitrusTestSteps.State;
import org.apache.camel.dsl.jbang.core.commands.tui.CitrusTestSteps.Step;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * The steps of a Citrus test ({@link CitrusTestSteps}): planned from the test file or an earlier flow report, then read
 * from the test log as they end, and shown as one line.
 */
class CitrusTestStepsTest {

    private static final String TEST = """
            name: rest-api-test
            actions:
              - camel:
                  cli:
                    run:
                      integration:
                        name: "rest-api"
                        file: "../rest-api.camel.yaml"
              - camel:
                  cli:
                    verify:
                      integration: "rest-api"
                      logMessage: "(rest-api) started"
              - http:
                  client: "http://localhost:8080"
                  sendRequest:
                    GET:
                      path: "/api/hello"
              - http:
                  client: "http://localhost:8080"
                  receiveResponse:
                    response:
                      status: "200"
              - echo:
                  message: "done"
            """;

    private static final String PREFIX = "2026-12-16 21:42:23.041  INFO 10126 --- [           main] "
                                         + "rusframework.report.LoggingReporter : ";

    @TempDir
    Path dir;
    private Path test;
    private Path log;

    @BeforeEach
    void setUp() throws Exception {
        Files.createDirectories(dir.resolve("test"));
        test = dir.resolve("test/rest-api.citrus.it.yaml");
        Files.writeString(test, TEST);
        Files.createDirectories(dir.resolve(".citrus-jbang"));
        log = dir.resolve(CitrusTestRuns.RUN_LOG);
    }

    private static String log(String... lines) {
        StringBuilder sb = new StringBuilder();
        sb.append("2026-12-16 21:42:18.531  INFO 10126 --- [main] g.cli.maven.MavenDependencyResolver : Resolving\n");
        sb.append(PREFIX).append("➤ TEST START: rest-api-test (org.citrusframework.base)\n");
        for (String line : lines) {
            sb.append(PREFIX).append(line).append('\n');
        }
        return sb.toString();
    }

    private CitrusTestSteps tracker() {
        CitrusTestSteps steps = new CitrusTestSteps();
        steps.plan(test, 0);
        return steps;
    }

    @Test
    void theStepsOfATestFileAreNamedAsCitrusNamesItsActions() {
        assertThat(CitrusTestSteps.planned(test)).containsExactly(
                "camel:cli:run", "camel:cli:verify", "http:send-request", "http:receive-response", "echo");
    }

    @Test
    void aRunningTestHasTheStepsThatRanTheOneThatRunsAndThoseToCome() throws Exception {
        Files.writeString(log, log("✔ camel:cli:run", "✔ camel:cli:verify"));
        CitrusTestSteps steps = tracker();
        steps.read(log);

        assertThat(steps.steps(false, false)).containsExactly(
                new Step("camel:cli:run", State.PASSED),
                new Step("camel:cli:verify", State.PASSED),
                new Step("http:send-request", State.RUNNING),
                new Step("http:receive-response", State.PENDING),
                new Step("echo", State.PENDING));

        // the log grows: only what is new is read
        Files.writeString(log, log("✔ camel:cli:run", "✔ camel:cli:verify", "✔ http:send-request"));
        steps.read(log);
        assertThat(steps.steps(false, false).get(2)).isEqualTo(new Step("http:send-request", State.PASSED));
        assertThat(steps.steps(false, false).get(3)).isEqualTo(new Step("http:receive-response", State.RUNNING));
    }

    @Test
    void afterTheStepThatFailedTheOthersAreSkippedAndTheFinallyActionsRun() throws Exception {
        Files.writeString(log, log("✔ camel:cli:run", "✔ camel:cli:verify", "✘ http:send-request",
                "✔ camel:cli:stop", "", "✘ TEST FAILED: rest-api-test", "✘ CITRUS TEST RESULTS",
                "  ✘ FAILED  (5227ms) rest-api-test", "  FAILED:   1 (100.0%)"));
        CitrusTestSteps steps = tracker();
        steps.read(log);

        assertThat(steps.steps(true, false)).containsExactly(
                new Step("camel:cli:run", State.PASSED),
                new Step("camel:cli:verify", State.PASSED),
                new Step("http:send-request", State.FAILED),
                new Step("http:receive-response", State.SKIPPED),
                new Step("echo", State.SKIPPED),
                new Step("camel:cli:stop", State.PASSED));
    }

    @Test
    void aPassedTestHasTheStepsAsTheyRan() throws Exception {
        Files.writeString(log, log("✔ camel:cli:run", "✔ camel:cli:verify", "✔ http:send-request",
                "✔ http:receive-response", "✔ echo", "✔ camel:cli:stop", "✔ TEST SUCCESS: rest-api-test",
                "  ✔ SUCCESS (8262ms) rest-api-test"));
        CitrusTestSteps steps = tracker();
        steps.read(log);

        assertThat(steps.steps(true, true)).extracting(Step::name).containsExactly(
                "camel:cli:run", "camel:cli:verify", "http:send-request", "http:receive-response", "echo",
                "camel:cli:stop");
        assertThat(steps.steps(true, true)).extracting(Step::state).containsOnly(State.PASSED);
    }

    @Test
    void aTestThatTimedOutFailedAtTheStepItWasAt() throws Exception {
        Files.writeString(log, log("✔ camel:cli:run"));
        CitrusTestSteps steps = tracker();
        steps.read(log);

        assertThat(steps.steps(true, false)).extracting(Step::state).containsExactly(
                State.PASSED, State.FAILED, State.SKIPPED, State.SKIPPED, State.SKIPPED);
    }

    @Test
    void theLogThatAnEarlierRunLeftIsNotRead() throws Exception {
        Files.writeString(log, log("✘ camel:cli:run"));
        Files.setLastModifiedTime(log, FileTime.fromMillis(System.currentTimeMillis() - 60_000));
        CitrusTestSteps steps = new CitrusTestSteps();
        steps.plan(test, System.currentTimeMillis());
        steps.read(log);

        assertThat(steps.steps(false, false).get(0)).isEqualTo(new Step("camel:cli:run", State.RUNNING));
    }

    @Test
    void theFlowReportOfAnEarlierRunNamesTheSteps() throws Exception {
        Path reports = Files.createDirectories(dir.resolve(".citrus-jbang/citrus-reports"));
        Path report = reports.resolve("rest-api-test-flow.json");
        Files.writeString(report, """
                {"name": "rest-api-test", "actions": [
                  {"name": "camel:cli:run"}, {"name": "camel:cli:verify"}, {"name": "http:send-request"},
                  {"name": "http:receive-response"}, {"name": "echo"}, {"name": "sleep"}],
                 "finally": [{"name": "camel:cli:stop"}]}
                """);
        Files.setLastModifiedTime(test, FileTime.fromMillis(System.currentTimeMillis() - 60_000));
        assertThat(CitrusTestSteps.planned(test)).endsWith("echo", "sleep");

        // the test was changed since: its file names the steps again
        Files.setLastModifiedTime(test, FileTime.fromMillis(System.currentTimeMillis() + 60_000));
        assertThat(CitrusTestSteps.planned(test)).endsWith("http:receive-response", "echo");
    }

    @Test
    void theLineHasArrowsIntoTheStepsAndDropsTheFirstOnesWhenItDoesNotFit() {
        List<Step> steps = List.of(
                new Step("camel:cli:run", State.PASSED),
                new Step("camel:cli:verify", State.PASSED),
                new Step("http:send-request", State.PASSED),
                new Step("http:receive-response", State.FAILED),
                new Step("echo", State.SKIPPED),
                new Step("camel:cli:stop", State.PASSED));

        String wide = text(CitrusTestSteps.line(steps, 200));
        assertThat(wide).startsWith(" ✔ camel:cli:run ━▶ ✔ camel:cli:verify")
                .contains("━▶ ✘ http:receive-response ┄▶ ○ echo");

        Line narrow = CitrusTestSteps.line(steps, 60);
        String text = text(narrow);
        // the first steps fell out; the red arrow into the step that failed stays
        assertThat(text).startsWith(" … ━▶ ✘ http:receive-response").doesNotContain("camel:cli:run");
        assertThat(CharWidth.of(text)).isLessThanOrEqualTo(60);
        assertThat(arrowInto(narrow, "✘").style()).isEqualTo(Theme.error());
        assertThat(arrowInto(narrow, "✔").style()).isEqualTo(Theme.success());
    }

    @Test
    void theStepThatRunsStaysInSightWhenManyAreToCome() {
        List<Step> steps = new ArrayList<>();
        steps.add(new Step("camel:cli:run", State.PASSED));
        steps.add(new Step("camel:cli:verify", State.RUNNING));
        for (int i = 0; i < 20; i++) {
            steps.add(new Step("http:send-request", State.PENDING));
        }
        String text = text(CitrusTestSteps.line(steps, 80));
        assertThat(text).startsWith(" ✔ camel:cli:run ━▶ ● camel:cli:verify ┄▶ ○ http:send-request").endsWith(" …");
        assertThat(CharWidth.of(text)).isLessThanOrEqualTo(80);
    }

    /** The arrow in front of the last step with the icon. */
    private static Span arrowInto(Line line, String icon) {
        List<Span> spans = line.spans();
        Span arrow = null;
        for (int i = 1; i < spans.size(); i++) {
            if (spans.get(i).content().startsWith(icon)) {
                arrow = spans.get(i - 1);
            }
        }
        return arrow;
    }

    private static String text(Line line) {
        StringBuilder sb = new StringBuilder();
        for (Span span : line.spans()) {
            sb.append(span.content());
        }
        return sb.toString();
    }
}
