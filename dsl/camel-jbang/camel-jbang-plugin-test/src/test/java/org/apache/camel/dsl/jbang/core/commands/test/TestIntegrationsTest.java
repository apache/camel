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
import java.util.Set;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;
import java.util.stream.Collectors;
import java.util.stream.IntStream;

import org.apache.camel.dsl.jbang.core.common.CommandLineHelper;
import org.apache.camel.util.json.JsonArray;
import org.apache.camel.util.json.JsonObject;
import org.citrusframework.TestAction;
import org.citrusframework.TestResult;
import org.citrusframework.base.DefaultTestCase;
import org.citrusframework.context.TestContext;
import org.citrusframework.exceptions.CitrusRuntimeException;
import org.citrusframework.report.TestResults;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import static org.awaitility.Awaitility.await;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * The end of the log of the integrations that a failed test started, taken before Citrus stops them (CAMEL-28439).
 */
class TestIntegrationsTest {

    @TempDir
    Path dir;

    private Path home;
    // the child processes of the JVM, as the test sets them
    private final AtomicReference<Set<Long>> children = new AtomicReference<>(Set.of(11L));

    @BeforeEach
    void setup() {
        home = CommandLineHelper.getHomeDir();
        CommandLineHelper.useHomeDir(dir.toString());
    }

    @AfterEach
    void restore() {
        CommandLineHelper.useHomeDir(home.toString());
    }

    @Test
    void takesTheEndOfTheLogOfAnIntegrationTheTestStarted() throws Exception {
        TestIntegrations integrations = new TestIntegrations(children::get);
        children.set(Set.of(11L, 4242L));
        Path log = writeLog(4242, 30);

        integrations.sample("orders-test");
        JsonArray logs = integrations.logs("orders-test");

        assertEquals(1, logs.size());
        JsonObject jo = (JsonObject) logs.get(0);
        assertEquals(4242L, jo.getLong("pid"));
        assertEquals(log.toString(), jo.getString("log"));
        String tail = jo.getString("tail");
        assertTrue(tail.startsWith("line 11\n") && tail.endsWith("line 30"), tail);
        assertEquals(TestIntegrations.TAIL_LINES, tail.lines().count());
    }

    @Test
    void theTailLeavesOutTheFramesOfAStackTrace() throws Exception {
        Path camelDir = CommandLineHelper.getCamelDir();
        Files.createDirectories(camelDir);
        StringBuilder sb = new StringBuilder("ERROR Failed to start route hello\n");
        sb.append("org.apache.camel.FailedToCreateRouteException: Failed to create route hello\n");
        for (int i = 0; i < 40; i++) {
            sb.append("\tat org.apache.camel.reifier.Frame").append(i).append("(Frame.java:1)\n");
        }
        sb.append("Caused by: org.apache.camel.NoSuchEndpointException: No component found with scheme: nosuch\n");
        sb.append("\tat org.apache.camel.Frame(Frame.java:1)\n");
        sb.append("\t... 47 more\n");
        Path log = Files.writeString(camelDir.resolve("4747.log"), sb.toString());

        assertEquals("ERROR Failed to start route hello\n"
                     + "org.apache.camel.FailedToCreateRouteException: Failed to create route hello\n"
                     + "Caused by: org.apache.camel.NoSuchEndpointException: No component found with scheme: nosuch",
                TestIntegrations.tail(log));
    }

    @Test
    void aChildThatWasThereBeforeIsNotOfTheTest() throws Exception {
        // such as an integration started from camel shell
        writeLog(11, 5);
        TestIntegrations integrations = new TestIntegrations(children::get);

        integrations.sample("orders-test");

        assertTrue(integrations.logs("orders-test").isEmpty());
    }

    @Test
    void findsAnIntegrationThatLivedBetweenTheActions() throws Exception {
        // an integration that fails to start lives a second or two, while the camel: cli: run: action waits for it
        TestIntegrations integrations = new TestIntegrations(children::get);
        writeLog(4343, 3);
        integrations.testStarted("orders-test");
        integrations.start();
        try {
            children.set(Set.of(11L, 4343L));
            await().atMost(10, TimeUnit.SECONDS)
                    .until(() -> {
                        // looked up by the poller only: the child is gone again for logs()
                        Set<Long> seen = children.get();
                        children.set(Set.of(11L));
                        boolean found = !integrations.logs("orders-test").isEmpty();
                        children.set(seen);
                        return found;
                    });
        } finally {
            integrations.stop();
        }
    }

    @Test
    void theFailedTestHasTheLogOfItsIntegration() throws Exception {
        TestIntegrations integrations = new TestIntegrations(children::get);
        TestRunReport report = new TestRunReport(integrations);
        DefaultTestCase testCase = new DefaultTestCase();
        testCase.setName("orders-test");
        TestAction receive = action("http:receive-response");
        writeLog(4444, 3);

        report.onTestStart(testCase);
        children.set(Set.of(11L, 4444L));
        report.onTestActionStart(testCase, receive);
        report.onTestActionFailed(testCase, receive, new CitrusRuntimeException("Status 500"));
        // the finally actions of the test stop it
        children.set(Set.of(11L));
        TestResults results = new TestResults();
        results.addResult(TestResult.failed("orders-test", "OrdersTest", new CitrusRuntimeException("Status 500")));
        report.generateReport(results);

        JsonObject result = (JsonObject) ((JsonArray) report.toJson(1, null, null, 1000).get("results")).get(0);
        JsonArray logs = (JsonArray) result.get("integrations");
        assertEquals(1, logs.size());
        JsonObject jo = (JsonObject) logs.get(0);
        assertEquals(4444L, jo.getLong("pid"));
        assertEquals("line 1\nline 2\nline 3", jo.getString("tail"));
    }

    @Test
    void namesTheLogThatIsKeptWhenTheIntegrationEnded() throws Exception {
        TestIntegrations integrations = new TestIntegrations(children::get);
        children.set(Set.of(11L, 4646L));
        Path log = writeLog(4646, 3);
        JsonArray logs = integrations.logs("orders-test");

        // it ended: its log is gone, and no previous run was kept for it
        Files.delete(log);
        JsonObject jo = (JsonObject) TestIntegrations.kept(logs).get(0);

        assertNull(jo.get("log"));
        assertEquals("line 1\nline 2\nline 3", jo.getString("tail"));
    }

    @Test
    void aPassedTestHasNoLogs() throws Exception {
        TestIntegrations integrations = new TestIntegrations(children::get);
        TestRunReport report = new TestRunReport(integrations);
        DefaultTestCase testCase = new DefaultTestCase();
        testCase.setName("orders-test");
        writeLog(4545, 3);

        report.onTestStart(testCase);
        children.set(Set.of(11L, 4545L));
        report.onTestActionStart(testCase, action("http:receive-response"));
        TestResults results = new TestResults();
        results.addResult(TestResult.success("orders-test", "OrdersTest"));
        report.generateReport(results);

        JsonObject result = (JsonObject) ((JsonArray) report.toJson(0, null, null, 1000).get("results")).get(0);
        assertNull(result.get("integrations"));
        assertFalse(report.toJson(0, null, null, 1000).containsKey("integrations"));
    }

    private Path writeLog(long pid, int lines) throws Exception {
        Path camelDir = CommandLineHelper.getCamelDir();
        Files.createDirectories(camelDir);
        return Files.writeString(camelDir.resolve(pid + ".log"),
                IntStream.rangeClosed(1, lines).mapToObj(i -> "line " + i).collect(Collectors.joining("\n")) + "\n");
    }

    private static TestAction action(String name) {
        return new TestAction() {
            @Override
            public void execute(TestContext context) {
                // not run
            }

            @Override
            public String getName() {
                return name;
            }
        };
    }
}
