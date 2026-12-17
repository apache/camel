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

import java.io.IOException;
import java.io.RandomAccessFile;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.Callable;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.Executor;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.BiConsumer;
import java.util.function.Consumer;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import org.apache.camel.dsl.jbang.core.commands.ai.TestLauncher;
import org.apache.camel.util.json.JsonArray;
import org.apache.camel.util.json.JsonObject;

/**
 * The Citrus tests run from the run options form (CAMEL-26849), for the Tests screen: each run with its outcome, the
 * action that failed, and its log. A test runs with {@code camel test run <file> --json} in the folder of the example
 * or project ({@link TestLauncher}, as the camel_test_run tool of the MCP server runs it), and starts the integration
 * itself: the integration shows up as any other, and is selected once it is up.
 * <p>
 * The tests run one at a time, in the order asked for: two tests of a folder would start the same integration, on the
 * same port, and write the same log.
 */
class CitrusTestRuns {

    /** How long a test may run: the first run of a test with a container pulls its image. */
    static final Duration TIMEOUT = Duration.ofMinutes(15);
    /** The last lines of the log of a test that are kept and shown. */
    static final int LOG_LINES = 300;
    /** The log of a test run with --json, in the folder it runs in (the work directory of Citrus). */
    static final String RUN_LOG = ".citrus-jbang/test-run.log";

    private static final Pattern ANSI = Pattern.compile("\u001B\\[[0-9;]*m");
    private static final Pattern RUN = Pattern.compile("(?m)^([ \\t]*)run:[ \\t]*$");
    private static final Pattern NAME = Pattern.compile("[ \\t]*name:[ \\t]*[\"']?([^\"'#\\s]+)[\"']?[ \\t]*(?:#.*)?");
    // how often the log of a running test is read again
    private static final long LIVE_LOG_MILLIS = 1000;

    /** Runs a test file in a folder, and answers the result: TestLauncher.run. */
    @FunctionalInterface
    interface Launcher {
        JsonObject run(Path directory, String file, Duration timeout);
    }

    private final List<Run> runs = new CopyOnWriteArrayList<>();
    private final AtomicInteger ids = new AtomicInteger();
    private final Launcher launcher;
    private final Executor executor;
    private volatile BiConsumer<String, Boolean> notifier = (msg, error) -> {
    };
    private volatile Consumer<String> autoSelect = name -> {
    };

    CitrusTestRuns() {
        this(TestLauncher::run, Executors.newSingleThreadExecutor(r -> {
            Thread t = new Thread(r, "CamelTuiCitrusTest");
            t.setDaemon(true);
            return t;
        }));
    }

    CitrusTestRuns(Launcher launcher, Executor executor) {
        this.launcher = launcher;
        this.executor = executor;
    }

    /** Where to say that a test started or ended: the notification of the TUI. */
    void setNotifier(BiConsumer<String, Boolean> notifier) {
        this.notifier = notifier;
    }

    /** What to select once it is up: the name of the integration that a test starts. */
    void setAutoSelect(Consumer<String> autoSelect) {
        this.autoSelect = autoSelect;
    }

    /** The runs, the first asked for first. */
    List<Run> runs() {
        return List.copyOf(runs);
    }

    boolean isEmpty() {
        return runs.isEmpty();
    }

    /** Whether a test runs or waits for its turn. */
    boolean isBusy() {
        return runs.stream().anyMatch(r -> !r.isEnded());
    }

    /** Forgets the runs that have ended. */
    void clearEnded() {
        runs.removeIf(Run::isEnded);
    }

    /**
     * Runs tests, one after the other.
     *
     * @param source the example or folder the tests are of, as the screen shows it
     * @param files  the test files, relative to the folder, such as {@code test/orders.citrus.it.yaml}
     * @param folder the folder to run them in: a bundled example is extracted first, a GitHub example downloaded
     */
    List<Run> run(String source, List<String> files, Callable<Path> folder) {
        List<Run> added = new ArrayList<>();
        for (String file : files) {
            Run run = new Run(ids.incrementAndGet(), source, file, folder);
            runs.add(run);
            added.add(run);
        }
        for (Run run : added) {
            executor.execute(() -> execute(run));
        }
        return added;
    }

    /** Runs the test of a run again, as a new run, in the same folder (or a new copy of the example). */
    Run rerun(Run previous) {
        Callable<Path> folder = previous.dir != null && Files.isDirectory(previous.dir)
                ? () -> previous.dir : previous.folder;
        return run(previous.source, List.of(previous.file), folder).get(0);
    }

    private void execute(Run run) {
        run.startedAt = System.currentTimeMillis();
        run.running = true;
        JsonObject result;
        try {
            run.dir = run.folder.call();
            Path test = run.dir.resolve(run.file);
            run.integration = integrationName(test);
            run.stepTracker.plan(test, run.startedAt);
            notifier.accept("Testing: " + run.label() + (run.integration != null
                    ? " (starts " + run.integration + ")" : ""), false);
            if (run.integration != null) {
                autoSelect.accept(run.integration);
            }
            result = launcher.run(run.dir, run.file, TIMEOUT);
        } catch (Exception e) {
            result = new JsonObject();
            result.put("status", "error");
            result.put("error", "Cannot run the test: " + e.getMessage());
        }
        if (run.dir != null) {
            run.log = tail(logOf(run, result), LOG_LINES);
            run.stepTracker.read(logOf(run, result));
        }
        run.result = result;
        run.endedAt = System.currentTimeMillis();
        run.running = false;
        if (run.isPassed()) {
            notifier.accept("Test passed: " + run.label(), false);
        } else {
            String why = run.failure();
            notifier.accept("Test " + run.status() + ": " + run.label() + (why != null ? " - " + why : ""), true);
        }
    }

    private static Path logOf(Run run, JsonObject result) {
        String log = result.getString("log");
        return log != null ? Path.of(log) : run.dir.resolve(RUN_LOG);
    }

    /**
     * The name of the integration that a YAML test starts: the {@code name} of the integration of its
     * {@code camel: cli: run:} action. Null when it starts none, or names none.
     */
    static String integrationName(Path test) {
        try {
            return integrationName(Files.readString(test));
        } catch (IOException | RuntimeException e) {
            return null;
        }
    }

    static String integrationName(String test) {
        Matcher m = RUN.matcher(test);
        while (m.find()) {
            int indent = m.group(1).length();
            for (String line : test.substring(m.end()).split("\\R")) {
                if (line.isBlank()) {
                    continue;
                }
                if (line.length() - line.stripLeading().length() <= indent) {
                    break;
                }
                Matcher n = NAME.matcher(line);
                if (n.matches()) {
                    return n.group(1);
                }
            }
        }
        return null;
    }

    /** The last lines of a file, without colours; empty when it cannot be read. */
    static List<String> tail(Path file, int max) {
        return tail(file, max, 0);
    }

    /** The last lines of a file written since the given time: not the log an earlier run of the test left. */
    static List<String> tail(Path file, int max, long notBefore) {
        if (file == null || !Files.isRegularFile(file)) {
            return List.of();
        }
        try {
            if (notBefore > 0 && Files.getLastModifiedTime(file).toMillis() < notBefore) {
                return List.of();
            }
        } catch (IOException e) {
            return List.of();
        }
        try (RandomAccessFile raf = new RandomAccessFile(file.toFile(), "r")) {
            // the end of the file is enough: a line is not longer than this on average
            long length = raf.length();
            long from = Math.max(0, length - (long) max * 400);
            byte[] bytes = new byte[(int) (length - from)];
            raf.seek(from);
            raf.readFully(bytes);
            List<String> lines = new ArrayList<>();
            for (String line : new String(bytes, StandardCharsets.UTF_8).split("\\R")) {
                lines.add(ANSI.matcher(line).replaceAll(""));
            }
            if (from > 0 && !lines.isEmpty()) {
                // the first line is cut
                lines.remove(0);
            }
            return List.copyOf(lines.subList(Math.max(0, lines.size() - max), lines.size()));
        } catch (IOException | RuntimeException e) {
            return List.of();
        }
    }

    /** A test run: queued, running, or ended with the result of camel test run --json. */
    static final class Run {
        final int id;
        final String source;
        final String file;
        private final Callable<Path> folder;
        volatile Path dir;
        volatile String integration;
        volatile boolean running;
        volatile long startedAt;
        volatile long endedAt;
        volatile JsonObject result;
        volatile List<String> log = List.of();
        // the steps of the test: planned when it starts, then read from its log as they end
        final CitrusTestSteps stepTracker = new CitrusTestSteps();
        // the log of a running test, read again now and then
        private volatile List<String> liveLog = List.of();
        private volatile long liveLogAt;

        Run(int id, String source, String file, Callable<Path> folder) {
            this.id = id;
            this.source = source;
            this.file = file;
            this.folder = folder;
        }

        boolean isEnded() {
            return result != null;
        }

        boolean isPassed() {
            return "passed".equals(status());
        }

        /** queued, running, or as camel test run said: passed, failed, error, timeout. */
        String status() {
            JsonObject r = result;
            if (r != null) {
                return r.getStringOrDefault("status", "error");
            }
            return running ? "running" : "queued";
        }

        /** The test file without its folder. */
        String fileName() {
            return file.substring(file.lastIndexOf('/') + 1);
        }

        /** The name of the test, once it ran; the file until then. */
        String label() {
            JsonObject t = firstResult(false);
            String name = t != null ? t.getString("name") : null;
            return name != null ? name : fileName();
        }

        /** How long it ran, or runs. */
        long durationMillis() {
            if (startedAt == 0) {
                return 0;
            }
            return (endedAt > 0 ? endedAt : System.currentTimeMillis()) - startedAt;
        }

        /** The result of the test that failed, or the first one. */
        JsonObject firstResult(boolean failed) {
            JsonObject r = result;
            JsonArray results = r != null ? r.getCollection("results") : null;
            if (results == null || results.isEmpty()) {
                return null;
            }
            for (Object o : results) {
                if (o instanceof JsonObject jo && (!failed || "failed".equals(jo.getString("status")))) {
                    return jo;
                }
            }
            return failed ? null : (JsonObject) results.get(0);
        }

        /** The action that failed, or null. */
        String failedAction() {
            JsonObject t = firstResult(true);
            return t != null ? t.getString("action") : null;
        }

        /** Why it did not pass in one line: the failed action and its error, or the error of the run. */
        String failure() {
            JsonObject r = result;
            if (r == null || isPassed()) {
                return null;
            }
            JsonObject t = firstResult(true);
            if (t != null) {
                String action = t.getString("action");
                String error = t.getString("error");
                return (action != null ? action + ": " : "") + (error != null ? error : "failed");
            }
            return r.getString("error");
        }

        /** The last lines of the log: of the run once it ended, read again every second while it runs. */
        List<String> logTail() {
            if (isEnded() || dir == null) {
                return log;
            }
            long now = System.currentTimeMillis();
            if (now - liveLogAt >= LIVE_LOG_MILLIS) {
                liveLogAt = now;
                liveLog = tail(dir.resolve(RUN_LOG), LOG_LINES, startedAt);
                stepTracker.read(dir.resolve(RUN_LOG));
            }
            return liveLog;
        }

        /** The steps of the test: those that ran, the one that runs, and those to come. */
        List<CitrusTestSteps.Step> steps() {
            logTail();
            return stepTracker.steps(isEnded(), isPassed());
        }
    }
}
