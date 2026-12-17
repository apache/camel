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

import java.io.BufferedWriter;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.util.ArrayList;
import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

import org.apache.camel.util.json.JsonArray;
import org.apache.camel.util.json.JsonObject;
import org.apache.camel.util.json.Jsoner;
import org.citrusframework.CitrusInstanceManager;
import org.citrusframework.CitrusInstanceProcessor;
import org.citrusframework.TestAction;
import org.citrusframework.TestCase;
import org.citrusframework.TestResult;
import org.citrusframework.exceptions.TestCaseFailedException;
import org.citrusframework.report.TestActionListener;
import org.citrusframework.report.TestListener;
import org.citrusframework.report.TestReporter;
import org.citrusframework.report.TestResults;

/**
 * The result of a {@code camel test run}, collected while Citrus runs the tests (CAMEL-27522): the result of each test,
 * and for a failed test the action that failed, its error and the first cause of that error. It is the one-line first
 * failure at the end of the output, and the answer of {@code --json}, so neither a person nor a model has to read the
 * log of the run (thousands of lines for a Kafka test) to find why a test failed.
 * <p>
 * It listens to Citrus as the Citrus Run command does for its exit status: a reporter, a test listener and an action
 * listener that {@link CitrusInstanceManager} adds to the Citrus instance.
 * <p>
 * It knows where each action is in its test, as the flow report of Citrus writes it:
 * {@code actions.5.http:receive-response} is the sixth action of the test, {@code finally.0.camel:cli:stop} the first
 * of its finally actions (CAMEL-28437). With {@link #progressTo(Path)} it writes the progress of the run as JSON lines,
 * one per event, while the tests run (CAMEL-28438).
 */
final class TestRunReport implements TestReporter, TestActionListener, TestListener {

    /** The longest error or cause in the report: a validation error can print a whole message. */
    static final int MAX_TEXT = 500;

    private final Set<TestResult> results = Collections.newSetFromMap(Collections.synchronizedMap(new IdentityHashMap<>()));
    private final List<TestResult> ordered = Collections.synchronizedList(new ArrayList<>());
    private final Map<String, FailedAction> failedActions = new ConcurrentHashMap<>();
    private final Map<String, Place> places = new ConcurrentHashMap<>();
    // the integrations a test started, and the end of their log when an action of the test failed (CAMEL-28439)
    private final TestIntegrations integrations;
    private final Map<String, JsonArray> integrationLogs = new ConcurrentHashMap<>();
    private final CitrusInstanceProcessor processor = instance -> {
        instance.addTestReporter(this);
        instance.addTestListener(this);
        instance.addTestActionListener(this);
    };
    private Path progressFile;
    private BufferedWriter progress;

    /**
     * The first action of a test that failed, its error, and where it is in the test: the path of the action, or of the
     * action it is in (such as a sequential), as the flow report of Citrus writes it; null when it is not known.
     */
    record FailedAction(String action, String path, Throwable error) {
    }

    /**
     * Where a test is: whether in its finally actions, how deep in containers, and the action of the test (not in a
     * container) that runs, with its path.
     */
    private static final class Place {
        int depth;
        boolean inFinally;
        int actions;
        int finalActions;
        TestAction current;
        String currentName;
        String currentPath;
    }

    TestRunReport() {
        this(new TestIntegrations());
    }

    TestRunReport(TestIntegrations integrations) {
        this.integrations = integrations;
    }

    /**
     * Listens to the Citrus instance of the run: the one that Citrus creates for it, and one that is there already (a
     * run before in the same JVM, such as in camel shell).
     */
    void register() {
        CitrusInstanceManager.addInstanceProcessor(processor);
        CitrusInstanceManager.get().ifPresent(processor::process);
        integrations.start();
    }

    /** Stops listening to new Citrus instances, after the run, and closes the progress file. */
    void unregister() {
        CitrusInstanceManager.removeInstanceProcessor(processor);
        integrations.stop();
        synchronized (this) {
            if (progress != null) {
                try {
                    progress.close();
                } catch (IOException e) {
                    // ignore
                }
                progress = null;
            }
        }
    }

    /**
     * Writes the progress of the run to a file as JSON lines, one per event: a test started, passed, failed or was
     * skipped, and an action of a test (not one in a container) started, passed, failed or was skipped. A tool that
     * shows a run while it runs (the steps of a test in the TUI) reads it instead of the log.
     */
    synchronized void progressTo(Path file) throws IOException {
        progress = Files.newBufferedWriter(file, StandardCharsets.UTF_8, StandardOpenOption.CREATE,
                StandardOpenOption.TRUNCATE_EXISTING, StandardOpenOption.WRITE);
        progressFile = file;
    }

    private void event(String event, TestCase testCase, String action, String path, Throwable error) {
        if (progress == null) {
            return;
        }
        JsonObject jo = new JsonObject();
        jo.put("event", event);
        jo.put("test", testCase != null ? testCase.getName() : null);
        if (action != null) {
            jo.put("action", action);
        }
        if (path != null) {
            jo.put("path", path);
        }
        if (error != null) {
            jo.put("error", describe(error));
        }
        jo.put("time", System.currentTimeMillis());
        synchronized (this) {
            if (progress != null) {
                try {
                    progress.write(Jsoner.serialize(jo));
                    progress.newLine();
                    // read while the test runs
                    progress.flush();
                } catch (IOException e) {
                    // the progress is an aid: the run goes on without it
                }
            }
        }
    }

    private Place placeOf(TestCase testCase) {
        return places.computeIfAbsent(testCase.getName(), k -> new Place());
    }

    @Override
    public void onTestStart(TestCase testCase) {
        if (testCase != null && testCase.getName() != null) {
            places.put(testCase.getName(), new Place());
            integrations.testStarted(testCase.getName());
        }
        event("test-started", testCase, null, null, null);
    }

    @Override
    public void onTestSuccess(TestCase testCase) {
        ended(testCase);
        event("test-passed", testCase, null, null, null);
    }

    @Override
    public void onTestFailure(TestCase testCase, Throwable cause) {
        ended(testCase);
        event("test-failed", testCase, null, null, cause);
    }

    @Override
    public void onTestSkipped(TestCase testCase) {
        ended(testCase);
        event("test-skipped", testCase, null, null, null);
    }

    private void ended(TestCase testCase) {
        if (testCase != null && testCase.getName() != null) {
            integrations.testEnded(testCase.getName());
        }
    }

    @Override
    public void onFinalActionsStart(TestCase testCase) {
        if (testCase != null && testCase.getName() != null) {
            placeOf(testCase).inFinally = true;
        }
    }

    @Override
    public void onFinalActionsEnd(TestCase testCase) {
        if (testCase != null && testCase.getName() != null) {
            placeOf(testCase).inFinally = false;
        }
    }

    @Override
    public void generateReport(TestResults testResults) {
        // the same results may be reported again, such as for each engine of the run
        for (TestResult result : testResults.asList()) {
            if (results.add(result)) {
                ordered.add(result);
            }
        }
    }

    @Override
    public void onTestActionStart(TestCase testCase, TestAction testAction) {
        if (testCase == null || testCase.getName() == null) {
            return;
        }
        Place place = placeOf(testCase);
        String path = null;
        String name = actionName(testAction);
        synchronized (place) {
            if (place.depth++ == 0) {
                // an action of the test, not one in a container
                if (place.inFinally) {
                    path = "finally." + place.finalActions++ + "." + name;
                } else {
                    int index = indexOf(testCase, testAction);
                    path = "actions." + (index >= 0 ? index : place.actions) + "." + name;
                    place.actions = (index >= 0 ? index : place.actions) + 1;
                }
                place.current = testAction;
                place.currentName = name;
                place.currentPath = path;
            }
        }
        if (path != null) {
            event("action-started", testCase, name, path, null);
        }
        integrations.sample(testCase.getName());
    }

    @Override
    public void onTestActionFinish(TestCase testCase, TestAction testAction) {
        String path = end(testCase, testAction);
        if (path != null) {
            event("action-passed", testCase, actionName(testAction), path, null);
        }
    }

    @Override
    public void onTestActionFailed(TestCase testCase, TestAction testAction, Throwable cause) {
        if (testCase == null || testCase.getName() == null) {
            return;
        }
        // where it is: the action itself, or the action of the test that it is in (when in a container)
        Place place = placeOf(testCase);
        String where;
        synchronized (place) {
            where = place.depth > 0 ? place.currentPath : null;
        }
        // the first one: an action inside a container (repeat, sequential) fails before the container does
        if (failedActions.putIfAbsent(testCase.getName(), new FailedAction(actionName(testAction), where, cause)) == null) {
            // the log of the integrations it started, before the finally actions of the test stop them
            JsonArray logs = integrations.logs(testCase.getName());
            if (!logs.isEmpty()) {
                integrationLogs.put(testCase.getName(), logs);
            }
        }
        String path = end(testCase, testAction);
        if (path != null) {
            event("action-failed", testCase, actionName(testAction), path, cause);
        }
    }

    @Override
    public void onTestActionSkipped(TestCase testCase, TestAction testAction) {
        if (testCase == null || testCase.getName() == null) {
            return;
        }
        int index = indexOf(testCase, testAction);
        if (index >= 0) {
            String name = actionName(testAction);
            event("action-skipped", testCase, name, "actions." + index + "." + name, null);
        }
    }

    /**
     * An action ended: the path of the action when it is an action of the test (not one in a container), else null.
     */
    private String end(TestCase testCase, TestAction testAction) {
        if (testCase == null || testCase.getName() == null) {
            return null;
        }
        Place place = placeOf(testCase);
        synchronized (place) {
            if (place.depth > 0) {
                place.depth--;
            }
            return place.depth == 0 && place.current == testAction ? place.currentPath : null;
        }
    }

    private static int indexOf(TestCase testCase, TestAction testAction) {
        try {
            return testCase.getActionIndex(testAction);
        } catch (RuntimeException e) {
            return -1;
        }
    }

    List<TestResult> results() {
        synchronized (ordered) {
            return new ArrayList<>(ordered);
        }
    }

    /**
     * One line about the first failed test: the test, the action that failed with its error, and the first cause of
     * that error; or null when no test failed.
     */
    String firstFailureLine() {
        List<TestResult> failed = results().stream().filter(TestResult::isFailed).toList();
        if (failed.isEmpty()) {
            return null;
        }
        TestResult first = failed.get(0);
        StringBuilder sb = new StringBuilder("First failure: ").append(first.getTestName());
        FailedAction action = failedActions.get(first.getTestName());
        if (action != null) {
            sb.append(": ").append(action.action()).append(" failed");
            String at = at(action);
            if (at != null) {
                sb.append(" at ").append(at);
            }
        }
        String error = error(first);
        if (error != null) {
            sb.append(": ").append(error);
        }
        String cause = cause(first);
        if (cause != null) {
            sb.append(" (caused by ").append(cause).append(")");
        }
        if (failed.size() > 1) {
            sb.append(" (and ").append(failed.size() - 1).append(" more failed)");
        }
        return sb.toString();
    }

    /**
     * The answer of {@code camel test run --json}.
     *
     * @param exitCode the exit code of the run
     * @param error    the error of a run that ran no test (such as a test file that does not exist), or null
     * @param log      the file with the output of the run
     * @param millis   how long the run took
     */
    JsonObject toJson(int exitCode, String error, Path log, long millis) {
        List<TestResult> list = results();
        long passes = list.stream().filter(TestResult::isSuccess).count();
        long failures = list.stream().filter(TestResult::isFailed).count();
        long skips = list.stream().filter(TestResult::isSkipped).count();
        JsonObject answer = new JsonObject();
        String status;
        if (failures > 0) {
            status = "failed";
        } else if (exitCode != 0 || list.isEmpty()) {
            // no test ran, or the run failed outside of a test
            status = "error";
        } else {
            status = "passed";
        }
        answer.put("status", status);
        answer.put("exitCode", exitCode);
        answer.put("tests", list.size());
        answer.put("passes", passes);
        answer.put("failures", failures);
        answer.put("skips", skips);
        answer.put("durationMillis", millis);
        if (error != null) {
            answer.put("error", oneLine(error));
        }
        String line = firstFailureLine();
        if (line != null) {
            answer.put("firstFailure", line);
        }
        JsonArray arr = new JsonArray();
        for (TestResult result : list) {
            JsonObject jo = new JsonObject();
            jo.put("name", result.getTestName());
            jo.put("status", result.isSuccess() ? "passed" : result.isFailed() ? "failed" : "skipped");
            if (result.getDuration() != null) {
                jo.put("durationMillis", result.getDuration().toMillis());
            }
            if (result.isFailed()) {
                FailedAction action = failedActions.get(result.getTestName());
                if (action != null) {
                    jo.put("action", action.action());
                    if (action.path() != null) {
                        // where it is in the test, as the flow report of Citrus has it (CAMEL-28437)
                        jo.put("path", action.path());
                    }
                } else {
                    // no action failed (such as a test that timed out): the action it was at
                    Place place = places.get(result.getTestName());
                    if (place != null) {
                        synchronized (place) {
                            if (place.currentPath != null) {
                                jo.put("action", place.currentName);
                                jo.put("path", place.currentPath);
                            }
                        }
                    }
                }
                String e = error(result);
                if (e != null) {
                    jo.put("error", e);
                }
                String cause = cause(result);
                if (cause != null) {
                    jo.put("cause", cause);
                }
                JsonArray logs = integrationLogs.get(result.getTestName());
                if (logs != null) {
                    jo.put("integrations", TestIntegrations.kept(logs));
                }
            }
            arr.add(jo);
        }
        answer.put("results", arr);
        if (log != null) {
            answer.put("log", log.toString());
        }
        if (progressFile != null) {
            answer.put("progress", progressFile.toString());
        }
        return answer;
    }

    /**
     * Where a failed action is, for the first failure line: actions.5 for the sixth action of the test, and the action
     * it is in when in a container (actions.2 (sequential)).
     */
    private static String at(FailedAction action) {
        String path = action.path();
        if (path == null) {
            return null;
        }
        int second = path.indexOf('.', path.indexOf('.') + 1);
        if (second < 0) {
            return path;
        }
        String place = path.substring(0, second);
        String name = path.substring(second + 1);
        return name.equals(action.action()) ? place : place + " (" + name + ")";
    }

    /** The error of a failed test: the one of the action that failed, else the one of the test. */
    private String error(TestResult result) {
        Throwable t = errorOf(result);
        if (t != null) {
            return describe(t);
        }
        return result.getErrorMessage() != null ? oneLine(result.getErrorMessage()) : null;
    }

    /**
     * The first cause of the error of a failed test, when it is another one: a verify that times out says only "Action
     * timeout after 120000 milliseconds", and its cause what it waited for.
     */
    private String cause(TestResult result) {
        Throwable t = errorOf(result);
        if (t == null) {
            return null;
        }
        Throwable root = t;
        while (root.getCause() != null && root.getCause() != root) {
            root = root.getCause();
        }
        if (root == t) {
            return null;
        }
        String cause = describe(root);
        return cause.equals(describe(t)) ? null : cause;
    }

    private Throwable errorOf(TestResult result) {
        FailedAction action = failedActions.get(result.getTestName());
        Throwable t = action != null && action.error() != null ? action.error() : result.getCause();
        // the test failed because of its action: the error of the action says why
        while (t instanceof TestCaseFailedException && t.getCause() != null) {
            t = t.getCause();
        }
        return t;
    }

    static String describe(Throwable t) {
        String message = t.getMessage();
        String name = t.getClass().getSimpleName();
        return message == null || message.isBlank() ? name : name + ": " + oneLine(message);
    }

    /** The text on one line (a validation error has several), and at most {@link #MAX_TEXT} characters. */
    static String oneLine(String text) {
        String line = text.replaceAll("\\s+", " ").trim();
        return line.length() > MAX_TEXT ? line.substring(0, MAX_TEXT - 3) + "..." : line;
    }

    private static String actionName(TestAction action) {
        if (action == null) {
            return null;
        }
        String name = action.getName();
        return name != null && !name.isBlank() ? name : action.getClass().getSimpleName();
    }
}
