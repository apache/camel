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
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.concurrent.TimeUnit;
import java.util.regex.Pattern;

import org.apache.camel.dsl.jbang.core.common.RuntimeHelper;
import org.apache.camel.dsl.jbang.run.common.PreviousRun;
import org.apache.camel.util.json.JsonArray;
import org.apache.camel.util.json.JsonObject;
import org.apache.camel.util.json.Jsoner;

/**
 * Runs a Citrus test for an AI agent (CAMEL-28261): {@code camel test run <file> --json} in a separate process, in the
 * project directory, and answers with its result.
 * <p>
 * A test that starts the integration itself (its {@code camel: jbang: run:} action) starts it with the name and port of
 * the app the agent may run from the directory in dev mode: that app is stopped for the test, and started again after
 * it. An integration that the test left running (the test failed before its own stop) is stopped, and a test that runs
 * longer than its timeout is killed with what it started, so nothing stays behind.
 */
public final class TestLauncher {

    /** How long a test may run when the call does not say. */
    static final Duration DEFAULT_TIMEOUT = Duration.ofMinutes(5);

    /** The last lines of the log of an integration that a failed test started, which the answer has. */
    static final int LOG_TAIL_LINES = 20;

    /** The longest log tail of an integration in the answer. */
    private static final int MAX_LOG_TAIL = 3000;

    /** The longest output in the answer of a run that printed no result. */
    private static final int MAX_OUTPUT = 3000;

    /** How often the processes that the test started are looked up while it runs. */
    private static final long POLL_MILLIS = 500;

    /**
     * An action of a test that starts an integration: {@code camel: jbang: run:} (or {@code cli:}) in YAML,
     * {@code <camel><jbang><run>} in XML, {@code camel().jbang().run()} in Java or Groovy.
     */
    private static final Pattern STARTS_INTEGRATION = Pattern.compile(
            "(?m)\\b(?:jbang|cli):\\s*\\n\\s*run:"
                                                                      + "|<(?:jbang|cli)>\\s*<run\\b"
                                                                      + "|\\b(?:jbang|cli)\\(\\)\\s*\\.\\s*run\\(");

    private TestLauncher() {
    }

    /**
     * Runs the test.
     *
     * @param  directory the project directory (the working directory of the test)
     * @param  file      the test file, relative to the directory
     * @param  timeout   the longest the test may run
     * @return           the result of {@code camel test run --json}: the status (passed, failed, error, or timeout when
     *                   the test was killed), the counts, and per failed test the action, its error and cause; with the
     *                   log tail of the integrations a failed test started, and what was done with the app that ran
     *                   from the directory
     */
    public static JsonObject run(Path directory, String file, Duration timeout) {
        Path test = directory.resolve(file);
        if (!Files.isRegularFile(test)) {
            JsonObject result = new JsonObject();
            result.put("status", "error");
            result.put("file", file);
            result.put("error", "No such test file: " + file + " in " + directory);
            return result;
        }
        // the test starts the integration with the name and port of the app: two copies fight for the port
        RuntimeHelper.ProcessInfo app = startsIntegration(test) ? IntegrationLauncher.runningFrom(directory) : null;
        IntegrationLauncher.Stopped stopped = null;
        String appMessage = null;
        if (app != null) {
            try {
                stopped = IntegrationLauncher.stop(app.pid());
            } catch (ToolExecutionException e) {
                appMessage = "Could not stop " + app.name() + " (pid " + app.pid() + "), which runs from the"
                             + " directory, for the test: " + e.getMessage();
            }
        }
        JsonObject result = runTest(directory, file, timeout);
        if (stopped != null) {
            appMessage = stopped.label() + " (pid " + stopped.pid() + "), which ran from the directory, was stopped"
                         + " for the test, as the test starts the integration itself. ";
            try {
                appMessage += IntegrationLauncher.relaunch(stopped) + ".";
            } catch (ToolExecutionException e) {
                appMessage += e.getMessage();
            }
        }
        if (appMessage != null) {
            result.put("app", appMessage);
        }
        return result;
    }

    /** Whether the test starts an integration itself. */
    static boolean startsIntegration(Path test) {
        try {
            return STARTS_INTEGRATION.matcher(Files.readString(test)).find();
        } catch (IOException | RuntimeException e) {
            return false;
        }
    }

    private static JsonObject runTest(Path directory, String file, Duration timeout) {
        List<String> cmd = new ArrayList<>(IntegrationLauncher.camelCommand.get());
        cmd.addAll(List.of("test", "run", file, "--json"));
        Path output = null;
        Set<Long> started = new LinkedHashSet<>();
        long start = System.currentTimeMillis();
        try {
            output = Files.createTempFile("camel-test-run-", ".out");
            ProcessBuilder pb = new ProcessBuilder(cmd)
                    .directory(directory.toFile())
                    .redirectErrorStream(true)
                    .redirectOutput(output.toFile());
            Process process = pb.start();
            // the test reads nothing from the console
            process.getOutputStream().close();
            long deadline = start + timeout.toMillis();
            boolean ended = false;
            while (!ended && System.currentTimeMillis() < deadline) {
                // an integration that the test starts runs as its child only until the test ends
                process.descendants().forEach(d -> started.add(d.pid()));
                ended = process.waitFor(POLL_MILLIS, TimeUnit.MILLISECONDS);
            }
            JsonObject result;
            if (!ended) {
                process.descendants().forEach(d -> started.add(d.pid()));
                process.descendants().forEach(ProcessHandle::destroy);
                process.destroy();
                if (!process.waitFor(15, TimeUnit.SECONDS)) {
                    process.descendants().forEach(ProcessHandle::destroyForcibly);
                    process.destroyForcibly();
                }
                result = new JsonObject();
                result.put("status", "timeout");
                result.put("error", "The test did not end within " + timeout.toSeconds() + " seconds, and was stopped");
                result.put("durationMillis", System.currentTimeMillis() - start);
            } else {
                result = parse(readText(output));
                if (result == null) {
                    result = new JsonObject();
                    result.put("status", "error");
                    result.put("exitCode", process.exitValue());
                    result.put("error", "camel test run printed no result, see the output");
                    result.put("output", tail(readText(output), MAX_OUTPUT));
                }
            }
            result.put("file", file);
            result.put("command", String.join(" ", cmd));
            List<String> left = stopLeftovers(started);
            if (!left.isEmpty()) {
                result.put("stopped", new JsonArray(left));
            }
            // camel test run puts the log of the integrations in the result of a failed test (CAMEL-28439), taken
            // before the test stopped them; not when it printed no result, such as for a test that timed out
            if (!"passed".equals(result.getString("status")) && !hasIntegrationLogs(result)) {
                JsonArray logs = integrationLogs(started);
                if (!logs.isEmpty()) {
                    result.put("integrations", logs);
                }
            }
            return result;
        } catch (IOException e) {
            JsonObject result = new JsonObject();
            result.put("status", "error");
            result.put("file", file);
            result.put("command", String.join(" ", cmd));
            result.put("error", "Cannot run camel test run: " + e.getMessage());
            return result;
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new ToolExecutionException("The test run was interrupted");
        } finally {
            if (output != null) {
                try {
                    Files.deleteIfExists(output);
                } catch (IOException e) {
                    // a temporary file
                }
            }
        }
    }

    /** Whether a test of the result has the log of the integrations it started. */
    static boolean hasIntegrationLogs(JsonObject result) {
        if (result.get("results") instanceof JsonArray results) {
            for (Object o : results) {
                if (o instanceof JsonObject jo && jo.get("integrations") != null) {
                    return true;
                }
            }
        }
        return false;
    }

    /** The result that camel test run --json printed: the last line that is a JSON object, or null. */
    static JsonObject parse(String output) {
        String[] lines = output.split("\\R");
        for (int i = lines.length - 1; i >= 0; i--) {
            String line = lines[i].strip();
            if (line.startsWith("{") && line.endsWith("}")) {
                try {
                    return (JsonObject) Jsoner.deserialize(line);
                } catch (Exception e) {
                    // not the result
                }
            }
        }
        return null;
    }

    /**
     * Stops the integrations that the test started and left running, such as one of a test that failed before its own
     * stop: they keep the port of the app. Returns them.
     */
    private static List<String> stopLeftovers(Set<Long> started) {
        List<String> stopped = new ArrayList<>();
        for (RuntimeHelper.ProcessInfo p : RuntimeHelper.discoverProcesses()) {
            if (!started.contains(p.pid())) {
                continue;
            }
            RuntimeHelper.stopApplication(p.pid());
            ProcessHandle.of(p.pid()).ifPresent(ph -> {
                try {
                    ph.onExit().get(10, TimeUnit.SECONDS);
                } catch (Exception e) {
                    ph.destroyForcibly();
                }
            });
            stopped.add(p.name() + " (pid " + p.pid() + ")");
        }
        return stopped;
    }

    /** The last lines of the log of each integration that the test started, from its previous run. */
    private static JsonArray integrationLogs(Set<Long> started) {
        JsonArray answer = new JsonArray();
        for (long pid : started) {
            for (PreviousRun.Info info : PreviousRun.find(Long.toString(pid))) {
                JsonObject jo = new JsonObject();
                jo.put("name", info.name());
                jo.put("pid", info.pid());
                if (info.log() != null) {
                    jo.put("log", info.log().toString());
                    jo.put("tail", logTail(info.log()));
                }
                answer.add(jo);
            }
        }
        return answer;
    }

    /** The last lines of a log, at most {@link #LOG_TAIL_LINES}. */
    static String logTail(Path log) {
        try {
            List<String> lines = Files.readAllLines(log, StandardCharsets.UTF_8);
            List<String> last = lines.subList(Math.max(0, lines.size() - LOG_TAIL_LINES), lines.size());
            return tail(String.join("\n", last), MAX_LOG_TAIL);
        } catch (IOException | RuntimeException e) {
            return "";
        }
    }

    private static String tail(String text, int max) {
        return text.length() > max ? "..." + text.substring(text.length() - max) : text;
    }

    /** The output, decoded leniently: console output is not always UTF-8. */
    private static String readText(Path output) throws IOException {
        return new String(Files.readAllBytes(output), StandardCharsets.UTF_8);
    }
}
