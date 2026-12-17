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
package org.apache.camel.dsl.jbang.core.commands.test;

import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.List;

import org.apache.camel.dsl.jbang.core.commands.CamelJBangMain;
import org.apache.camel.dsl.jbang.core.common.CommandLineHelper;
import org.apache.camel.dsl.jbang.core.common.CommandTree;
import org.apache.camel.dsl.jbang.run.common.Printer;
import org.apache.camel.dsl.jbang.run.common.StringPrinter;
import org.apache.camel.dsl.jbang.run.common.VersionHelper;
import org.apache.camel.util.json.JsonArray;
import org.apache.camel.util.json.JsonObject;
import org.apache.camel.util.json.Jsoner;
import org.citrusframework.TestAction;
import org.citrusframework.TestResult;
import org.citrusframework.base.DefaultTestCase;
import org.citrusframework.context.TestContext;
import org.citrusframework.exceptions.CitrusRuntimeException;
import org.citrusframework.exceptions.TestCaseFailedException;
import org.citrusframework.report.TestResults;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * The one-line first failure at the end of camel test run, and its --json output (CAMEL-27522).
 */
class TestRunJsonTest {

    private static final String WORK_DIR_PROPERTY = "citrus.jbang.work.dir";

    private static final String FAILING_TEST = """
            name: failing.citrus.it
            actions:
              - echo:
                  message: "before the failure"
              - fail:
                  message: "The order ORD-1 was not accepted"
            """;

    @TempDir
    Path dir;

    private StringPrinter printer;
    private Path home;
    private int exitCode;

    @BeforeEach
    void setup() {
        VersionHelper.setCamelVersion(System.getProperty("camel.version", ""));
        printer = new StringPrinter();
        home = CommandLineHelper.getHomeDir();
        CommandLineHelper.useHomeDir(dir.resolve("home").toString());
        // the working directory of Citrus (.citrus-jbang), where the log of a run with --json goes: one of this test
        System.setProperty(WORK_DIR_PROPERTY, dir.resolve("work").toString());
    }

    @AfterEach
    void restore() {
        System.clearProperty(WORK_DIR_PROPERTY);
        CommandLineHelper.useHomeDir(home.toString());
    }

    @Test
    void printsThePassedTestAsJson() throws Exception {
        Path test = Path.of(getClass().getResource("/my-sample.citrus.it.yaml").toURI());

        createCamelJBangMain().execute("test", "run", test.toString(), "--json");

        JsonObject answer = json();
        assertEquals("passed", answer.getString("status"));
        assertEquals(0, exitCode);
        assertEquals(1, answer.getInteger("tests"));
        assertEquals(1, answer.getInteger("passes"));
        assertEquals(0, answer.getInteger("failures"));
        assertNull(answer.get("firstFailure"));
        JsonObject result = (JsonObject) ((JsonArray) answer.get("results")).get(0);
        assertEquals("my-sample.citrus.it", result.getString("name"));
        assertEquals("passed", result.getString("status"));
        // the output of the run is in the log file, not on the console
        Path log = Path.of(answer.getString("log"));
        assertTrue(log.startsWith(dir.resolve("work")), log.toString());
        assertTrue(Files.readString(log).contains("Citrus rocks!"), Files.readString(log));
        // without the banner of Citrus and the Maven resolution of its modules (CAMEL-28440)
        String text = Files.readString(log);
        assertFalse(text.contains("C I T R U S"), text);
        assertFalse(text.contains("Resolving Maven dependency"), text);
        assertNull(System.getProperty(TestRun.PRINT_BANNER));
    }

    @Test
    void printsTheFailedActionAsJson() throws Exception {
        Path test = Files.writeString(dir.resolve("failing.citrus.it.yaml"), FAILING_TEST);

        createCamelJBangMain().execute("test", "run", test.toString(), "--json");

        JsonObject answer = json();
        assertEquals("failed", answer.getString("status"));
        assertEquals(1, exitCode);
        assertEquals(1, answer.getInteger("failures"));
        JsonObject result = (JsonObject) ((JsonArray) answer.get("results")).get(0);
        assertEquals("failing.citrus.it", result.getString("name"));
        assertEquals("failed", result.getString("status"));
        assertEquals("fail", result.getString("action"));
        // where it is in the test, as the flow report of Citrus has it (CAMEL-28437)
        assertEquals("actions.1.fail", result.getString("path"));
        assertTrue(result.getString("error").contains("The order ORD-1 was not accepted"), result.toJson());
        String first = answer.getString("firstFailure");
        assertTrue(first.startsWith("First failure: failing.citrus.it: fail failed at actions.1: "), first);
        assertTrue(first.contains("The order ORD-1 was not accepted"), first);
    }

    @Test
    void writesTheProgressAsJsonLines() throws Exception {
        Path test = Files.writeString(dir.resolve("failing.citrus.it.yaml"), FAILING_TEST);

        createCamelJBangMain().execute("test", "run", test.toString(), "--json");

        // CAMEL-28438: the progress of the run, one JSON object per line
        Path progress = Path.of(json().getString("progress"));
        assertTrue(progress.startsWith(dir.resolve("work")), progress.toString());
        List<String> events = events(progress);
        assertEquals(List.of(
                "test-started",
                "action-started actions.0.echo", "action-passed actions.0.echo",
                "action-started actions.1.fail", "action-failed actions.1.fail",
                "test-failed"), events);
        JsonObject failed = Files.readAllLines(progress).stream().map(TestRunJsonTest::parse)
                .filter(e -> "action-failed".equals(e.getString("event"))).findFirst().orElseThrow();
        assertEquals("failing.citrus.it", failed.getString("test"));
        assertTrue(failed.getString("error").contains("The order ORD-1 was not accepted"), failed.toJson());
        assertNotNull(failed.getLong("time"));
    }

    @Test
    void saysWhereAFailedContainerIsAndHasTheFinallyActions() throws Exception {
        Path test = Files.writeString(dir.resolve("nested.citrus.it.yaml"), """
                name: nested.citrus.it
                actions:
                  - echo:
                      message: "first"
                  - sequential:
                      actions:
                        - echo:
                            message: "inside"
                        - fail:
                            message: "Nested failure"
                finally:
                  - echo:
                      message: "cleanup"
                """);

        createCamelJBangMain().execute("test", "run", test.toString(), "--json");

        JsonObject answer = json();
        JsonObject result = (JsonObject) ((JsonArray) answer.get("results")).get(0);
        // Citrus reports the container that failed, not the action in it; its error says which one
        assertEquals("sequential", result.getString("action"));
        assertEquals("actions.1.sequential", result.getString("path"));
        assertTrue(result.getString("error").contains("Nested failure"), result.toJson());
        String first = answer.getString("firstFailure");
        assertTrue(first.startsWith("First failure: nested.citrus.it: sequential failed at actions.1: "), first);
        // the steps of the test: its actions and its finally actions
        assertEquals(List.of(
                "test-started",
                "action-started actions.0.echo", "action-passed actions.0.echo",
                "action-started actions.1.sequential", "action-failed actions.1.sequential",
                "action-started finally.0.echo", "action-passed finally.0.echo",
                "test-failed"), events(Path.of(answer.getString("progress"))));
    }

    private static List<String> events(Path progress) throws Exception {
        return Files.readAllLines(progress).stream().map(TestRunJsonTest::parse)
                .map(e -> e.getString("path") != null
                        ? e.getString("event") + " " + e.getString("path") : e.getString("event"))
                .toList();
    }

    private static JsonObject parse(String line) {
        try {
            return (JsonObject) Jsoner.deserialize(line);
        } catch (Exception e) {
            throw new IllegalStateException(line, e);
        }
    }

    @Test
    void endsTheOutputWithTheFirstFailure() throws Exception {
        Path test = Files.writeString(dir.resolve("failing.citrus.it.yaml"), FAILING_TEST);

        createCamelJBangMain().execute("test", "run", test.toString(), "--logging=false");

        assertEquals(1, exitCode);
        String last = printer.getOutput().strip().lines().reduce((a, b) -> b).orElse("");
        assertTrue(last.startsWith("First failure: failing.citrus.it: fail failed at actions.1: "), printer.getOutput());
        assertTrue(last.contains("The order ORD-1 was not accepted"), last);
    }

    @Test
    void printsATestThatCannotRunAsJson() {
        createCamelJBangMain().execute("test", "run", dir.resolve("no-such.citrus.it.yaml").toString(), "--json");

        JsonObject answer = json();
        assertEquals("error", answer.getString("status"));
        assertEquals(1, exitCode);
        assertEquals(0, answer.getInteger("tests"));
        String error = answer.getString("error");
        assertTrue(error.startsWith("Failed to resolve tests") && error.contains("no-such.citrus.it.yaml"), error);
    }

    @Test
    void namesTheActionATestThatTimedOutWasAt() {
        // the test failed (such as on the timeout of the test), but no action failed: the action it was at
        TestRunReport report = new TestRunReport();
        DefaultTestCase testCase = new DefaultTestCase();
        testCase.setName("slow-test");
        TestAction receive = new TestAction() {
            @Override
            public void execute(TestContext context) {
                // not run
            }

            @Override
            public String getName() {
                return "http:receive-response";
            }
        };
        report.onTestStart(testCase);
        report.onTestActionStart(testCase, receive);
        TestResults results = new TestResults();
        results.addResult(TestResult.failed("slow-test", "SlowTest", new CitrusRuntimeException("Test timed out")));
        report.generateReport(results);

        JsonObject result = (JsonObject) ((JsonArray) report.toJson(1, null, null, 1000).get("results")).get(0);

        assertEquals("http:receive-response", result.getString("action"));
        assertEquals("actions.0.http:receive-response", result.getString("path"));
    }

    @Test
    void reportsTheFirstCauseOfTheError() {
        // a verify that times out: the timeout says nothing of what it waited for, its cause does
        TestRunReport report = new TestRunReport();
        DefaultTestCase testCase = new DefaultTestCase();
        testCase.setName("orders-test");
        TestAction verify = new TestAction() {
            @Override
            public void execute(TestContext context) {
                // not run
            }

            @Override
            public String getName() {
                return "camel:cli:verify";
            }
        };
        CitrusRuntimeException error = new CitrusRuntimeException(
                "Action timeout after 120000 milliseconds.",
                new CitrusRuntimeException(
                        "Failed to verify Camel integration 'orders' - has not printed message"
                                           + " 'Started orders'\n\tafter 60 attempts"));
        report.onTestActionFailed(testCase, verify, error);
        TestResults results = new TestResults();
        results.addResult(TestResult.failed("orders-test", "OrdersTest", new TestCaseFailedException(error))
                .withDuration(Duration.ofSeconds(121)));
        report.generateReport(results);
        // the same results again, as a second engine of the run reports them
        report.generateReport(results);

        JsonObject answer = report.toJson(1, null, null, 121000);

        assertEquals(1, answer.getInteger("tests"));
        JsonObject result = (JsonObject) ((JsonArray) answer.get("results")).get(0);
        assertEquals("camel:cli:verify", result.getString("action"));
        assertTrue(result.getString("error").startsWith("CitrusRuntimeException: Action timeout after 120000"),
                result.toJson());
        String cause = result.getString("cause");
        assertTrue(cause.startsWith("CitrusRuntimeException: Failed to verify Camel integration"), cause);
        // on one line
        assertTrue(cause.contains("'Started orders' after 60 attempts"), cause);
        assertEquals(121000L, result.getLong("durationMillis"));
        String first = report.firstFailureLine();
        assertTrue(first.startsWith(
                "First failure: orders-test: camel:cli:verify failed: CitrusRuntimeException: Action timeout"), first);
        assertTrue(first.contains("(caused by CitrusRuntimeException: Failed to verify"), first);
    }

    private JsonObject json() {
        String output = printer.getOutput().strip();
        // only the JSON, nothing of the run
        assertTrue(output.startsWith("{") && output.endsWith("}"), output);
        JsonObject answer = Jsoner.deserialize(output, (JsonObject) null);
        assertNotNull(answer, output);
        return answer;
    }

    private CamelJBangMain createCamelJBangMain() {
        return new CamelJBangMain() {
            @Override
            public void postAddCommands(CommandTree commandLine, String[] args) {
                TestPlugin plugin = new TestPlugin();
                plugin.customize(commandLine, this);

                super.postAddCommands(commandLine, args);
            }

            @Override
            public void quit(int code) {
                exitCode = code;
            }

            @Override
            public Printer getOut() {
                return printer;
            }
        };
    }
}
