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

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;
import java.util.function.Supplier;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

import org.apache.camel.dsl.jbang.core.common.CommandLineHelper;
import org.apache.camel.dsl.jbang.core.common.RuntimeHelper;
import org.apache.camel.dsl.jbang.run.common.PreviousRun;
import org.apache.camel.util.json.JsonArray;
import org.apache.camel.util.json.JsonObject;

/**
 * The integrations that a test starts (the camel: cli: run: action), and the end of their log when the test fails
 * (CAMEL-28439). Citrus stops them in the finally actions of the test, so the log is taken when an action fails, while
 * they still run; one that ended already has its log kept as its previous run.
 * <p>
 * An integration runs as a child process of this JVM, through JBang or the launcher. The children that were there
 * before the run (integrations started from camel shell) are not those of a test. The children are looked up while a
 * test runs, as an integration that fails to start lives only a second or two.
 */
final class TestIntegrations {

    /** The last lines of a log that are kept, as camel_test_run of the MCP server does. */
    static final int TAIL_LINES = 20;

    /** The longest tail of a log: a stack trace has long lines. */
    static final int MAX_TAIL = 3000;

    private final Supplier<Set<Long>> children;
    private final Set<Long> before;
    /** How often the children are looked up while a test runs. */
    static final long POLL_MILLIS = 250;

    // a frame of a stack trace (at ...), and the frames it leaves out (... 47 more)
    private static final Pattern STACK_FRAME = Pattern.compile("\\s+(at \\S.*|\\.\\.\\. \\d+ more)");

    private final Map<String, Set<Long>> started = new ConcurrentHashMap<>();
    private final Set<String> running = ConcurrentHashMap.newKeySet();
    private ScheduledExecutorService poller;

    TestIntegrations() {
        this(TestIntegrations::descendants);
    }

    TestIntegrations(Supplier<Set<Long>> children) {
        this.children = children;
        this.before = children.get();
    }

    /** Looks up the children while tests run, until {@link #stop()}. */
    synchronized void start() {
        if (poller == null) {
            poller = Executors.newSingleThreadScheduledExecutor(r -> {
                Thread t = new Thread(r, "CamelTestIntegrations");
                t.setDaemon(true);
                return t;
            });
            poller.scheduleWithFixedDelay(this::sampleRunning, POLL_MILLIS, POLL_MILLIS, TimeUnit.MILLISECONDS);
        }
    }

    synchronized void stop() {
        if (poller != null) {
            poller.shutdownNow();
            poller = null;
        }
    }

    void testStarted(String test) {
        running.add(test);
    }

    void testEnded(String test) {
        running.remove(test);
    }

    private void sampleRunning() {
        if (!running.isEmpty()) {
            Set<Long> now = startedNow();
            for (String test : running) {
                add(test, now);
            }
        }
    }

    /** Notes the integrations that run now as started by the test. */
    void sample(String test) {
        add(test, startedNow());
    }

    private Set<Long> startedNow() {
        Set<Long> now = new LinkedHashSet<>(children.get());
        now.removeAll(before);
        return now;
    }

    private void add(String test, Set<Long> pids) {
        if (!pids.isEmpty()) {
            started.computeIfAbsent(test, k -> ConcurrentHashMap.newKeySet()).addAll(pids);
        }
    }

    /**
     * The integrations that the test started, each with its name, pid, log and the end of the log; empty when there is
     * none, or no log of one.
     */
    JsonArray logs(String test) {
        sample(test);
        JsonArray answer = new JsonArray();
        for (long pid : started.getOrDefault(test, Set.of())) {
            Path log = CommandLineHelper.getCamelDir().resolve(pid + ".log");
            if (Files.isRegularFile(log)) {
                answer.add(entry(nameOf(pid), pid, log));
            } else {
                // it ended: its log is kept as its previous run
                for (PreviousRun.Info info : PreviousRun.find(Long.toString(pid))) {
                    if (info.log() != null) {
                        answer.add(entry(info.name(), pid, info.log()));
                    }
                }
            }
        }
        return answer;
    }

    /**
     * The logs as they are after the run: the log of an integration that ran (~/.camel/pid.log) is removed when it
     * ends, and kept as the log of its previous run (~/.camel/name-previous.log), which they then name.
     */
    static JsonArray kept(JsonArray logs) {
        for (Object o : logs) {
            JsonObject jo = (JsonObject) o;
            String log = jo.getString("log");
            if (log != null && !Files.exists(Path.of(log))) {
                Long pid = jo.getLong("pid");
                Path previous = pid == null
                        ? null
                        : PreviousRun.find(Long.toString(pid)).stream().map(PreviousRun.Info::log)
                                .filter(p -> p != null && Files.exists(p)).findFirst().orElse(null);
                if (previous != null) {
                    jo.put("log", previous.toString());
                } else {
                    jo.remove("log");
                }
            }
        }
        return logs;
    }

    private static JsonObject entry(String name, long pid, Path log) {
        JsonObject jo = new JsonObject();
        if (name != null) {
            jo.put("name", name);
        }
        jo.put("pid", pid);
        jo.put("log", log.toString());
        jo.put("tail", tail(log));
        return jo;
    }

    private static String nameOf(long pid) {
        try {
            return RuntimeHelper.discoverProcesses().stream()
                    .filter(p -> p.pid() == pid).map(RuntimeHelper.ProcessInfo::name).findFirst().orElse(null);
        } catch (RuntimeException e) {
            return null;
        }
    }

    /**
     * The last lines of a log, at most {@link #TAIL_LINES} and {@link #MAX_TAIL} characters, without the frames of a
     * stack trace: the error and its causes say why, and the frames of one stack trace would fill the tail.
     */
    static String tail(Path log) {
        try {
            // leniently: a log is not always UTF-8
            List<String> lines = new String(Files.readAllBytes(log), StandardCharsets.UTF_8).lines()
                    .filter(l -> !STACK_FRAME.matcher(l).matches()).toList();
            String text = String.join("\n", lines.subList(Math.max(0, lines.size() - TAIL_LINES), lines.size()));
            return text.length() > MAX_TAIL ? "..." + text.substring(text.length() - MAX_TAIL) : text;
        } catch (IOException | RuntimeException e) {
            return "";
        }
    }

    private static Set<Long> descendants() {
        try {
            return ProcessHandle.current().descendants().map(ProcessHandle::pid)
                    .collect(Collectors.toCollection(LinkedHashSet::new));
        } catch (RuntimeException e) {
            return Set.of();
        }
    }
}
