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

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

import org.apache.camel.util.json.JsonArray;
import org.apache.camel.util.json.JsonObject;
import org.citrusframework.CitrusInstanceManager;
import org.citrusframework.CitrusInstanceProcessor;
import org.citrusframework.TestAction;
import org.citrusframework.TestCase;
import org.citrusframework.TestResult;
import org.citrusframework.exceptions.TestCaseFailedException;
import org.citrusframework.report.TestActionListener;
import org.citrusframework.report.TestReporter;
import org.citrusframework.report.TestResults;

/**
 * The result of a {@code camel test run}, collected while Citrus runs the tests (CAMEL-27522): the result of each test,
 * and for a failed test the action that failed, its error and the first cause of that error. It is the one-line first
 * failure at the end of the output, and the answer of {@code --json}, so neither a person nor a model has to read the
 * log of the run (thousands of lines for a Kafka test) to find why a test failed.
 * <p>
 * It listens to Citrus as the Citrus Run command does for its exit status: a reporter and an action listener that
 * {@link CitrusInstanceManager} adds to the Citrus instance.
 */
final class TestRunReport implements TestReporter, TestActionListener {

    /** The longest error or cause in the report: a validation error can print a whole message. */
    static final int MAX_TEXT = 500;

    private final Set<TestResult> results = Collections.newSetFromMap(Collections.synchronizedMap(new IdentityHashMap<>()));
    private final List<TestResult> ordered = Collections.synchronizedList(new ArrayList<>());
    private final Map<String, FailedAction> failedActions = new ConcurrentHashMap<>();
    private final CitrusInstanceProcessor processor = instance -> {
        instance.addTestReporter(this);
        instance.addTestActionListener(this);
    };

    /** The first action of a test that failed, and its error. */
    record FailedAction(String action, Throwable error) {
    }

    /**
     * Listens to the Citrus instance of the run: the one that Citrus creates for it, and one that is there already (a
     * run before in the same JVM, such as in camel shell).
     */
    void register() {
        CitrusInstanceManager.addInstanceProcessor(processor);
        CitrusInstanceManager.get().ifPresent(processor::process);
    }

    /** Stops listening to new Citrus instances, after the run. */
    void unregister() {
        CitrusInstanceManager.removeInstanceProcessor(processor);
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
        // not needed
    }

    @Override
    public void onTestActionFinish(TestCase testCase, TestAction testAction) {
        // not needed
    }

    @Override
    public void onTestActionFailed(TestCase testCase, TestAction testAction, Throwable cause) {
        // the first one: an action inside a container (repeat, sequential) fails before the container does
        if (testCase != null && testCase.getName() != null) {
            failedActions.putIfAbsent(testCase.getName(), new FailedAction(actionName(testAction), cause));
        }
    }

    @Override
    public void onTestActionSkipped(TestCase testCase, TestAction testAction) {
        // not needed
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
                }
                String e = error(result);
                if (e != null) {
                    jo.put("error", e);
                }
                String cause = cause(result);
                if (cause != null) {
                    jo.put("cause", cause);
                }
            }
            arr.add(jo);
        }
        answer.put("results", arr);
        if (log != null) {
            answer.put("log", log.toString());
        }
        return answer;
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
