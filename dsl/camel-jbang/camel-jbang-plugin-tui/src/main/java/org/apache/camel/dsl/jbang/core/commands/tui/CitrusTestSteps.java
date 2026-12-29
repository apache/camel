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
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import dev.tamboui.style.Style;
import dev.tamboui.text.CharWidth;
import dev.tamboui.text.Line;
import dev.tamboui.text.Span;
import org.apache.camel.util.json.JsonArray;
import org.apache.camel.util.json.JsonObject;
import org.apache.camel.util.json.Jsoner;
import org.snakeyaml.engine.v2.api.Load;
import org.snakeyaml.engine.v2.api.LoadSettings;

/**
 * The steps of a Citrus test, for the bar on top of the Tests tab: {@code ✔ a ━▶ ✔ b ━▶ ✘ c ┄▶ d}.
 * <p>
 * The steps that ran are the actions that the test log reports as they end, passed (✔) or failed (✘), in the order they
 * ran, the finally actions of the test included (such as the {@code camel:cli:stop} Citrus adds itself). The names of
 * the steps still to come are those of an earlier run of the test (its flow report), or else read from the test file,
 * until the log has the real name.
 */
final class CitrusTestSteps {

    enum State {
        PASSED,
        FAILED,
        RUNNING,
        PENDING,
        SKIPPED
    }

    record Step(String name, State state) {
    }

    // an action that ended, as the LoggingReporter of Citrus logs it: ✔ http:send-request (✘ when it failed)
    private static final Pattern DONE
            = Pattern.compile("LoggingReporter\\s*:\\s*([✔✘])\\s+([a-z][\\w-]*(?::[\\w-]+)*)\\s*$");
    private static final Pattern START = Pattern.compile("LoggingReporter\\s*:.*TEST START");
    private static final Pattern ANSI = Pattern.compile("\u001B\\[[0-9;]*m");
    private static final Pattern WORD = Pattern.compile("(?<=[a-z0-9])(?=[A-Z])");
    // the log is read up to this much a time
    private static final int MAX_READ = 4 * 1024 * 1024;

    private List<String> planned = List.of();
    private final List<String> doneNames = new ArrayList<>();
    private final List<Boolean> doneOk = new ArrayList<>();
    private long offset;
    // the log of this run, not the one an earlier run of the test left in the folder
    private long notBefore;

    /** The steps the test has, before it runs: of the test file, or of its flow report when it ran before. */
    synchronized void plan(Path test, long startedAt) {
        this.notBefore = startedAt;
        this.planned = planned(test);
    }

    /** Reads what the test log has more since the last time: the actions that ended. */
    synchronized void read(Path log) {
        if (log == null || !Files.isRegularFile(log)) {
            return;
        }
        try (RandomAccessFile raf = new RandomAccessFile(log.toFile(), "r")) {
            if (Files.getLastModifiedTime(log).toMillis() < notBefore) {
                return;
            }
            long length = raf.length();
            if (length < offset) {
                // a new log: the test runs again
                reset();
            }
            if (length == offset) {
                return;
            }
            byte[] bytes = new byte[(int) Math.min(length - offset, MAX_READ)];
            raf.seek(offset);
            raf.readFully(bytes);
            // up to the last whole line: the rest is read the next time
            int end = bytes.length - 1;
            while (end >= 0 && bytes[end] != '\n') {
                end--;
            }
            if (end < 0) {
                return;
            }
            offset += end + 1;
            for (String line : new String(bytes, 0, end + 1, StandardCharsets.UTF_8).split("\\R")) {
                parse(ANSI.matcher(line).replaceAll(""));
            }
        } catch (IOException | RuntimeException e) {
            // the next read tries again
        }
    }

    private void parse(String line) {
        if (START.matcher(line).find()) {
            reset();
            return;
        }
        Matcher m = DONE.matcher(line);
        if (m.find()) {
            doneOk.add("✔".equals(m.group(1)));
            doneNames.add(m.group(2));
        }
    }

    private void reset() {
        offset = 0;
        doneNames.clear();
        doneOk.clear();
    }

    /**
     * The steps: those that ran, the one that runs and those to come; after a failure the actions left are skipped, and
     * the finally actions follow. A test that ended without passing and without a failed action (it timed out, or the
     * step could not run) failed at the step it was at.
     */
    synchronized List<Step> steps(boolean ended, boolean passed) {
        List<Step> steps = new ArrayList<>();
        int failedAt = doneOk.indexOf(Boolean.FALSE);
        int actions = failedAt >= 0 ? failedAt + 1 : doneNames.size();
        for (int i = 0; i < actions; i++) {
            steps.add(new Step(doneNames.get(i), doneOk.get(i) ? State.PASSED : State.FAILED));
        }
        if (failedAt >= 0) {
            for (int i = actions; i < planned.size(); i++) {
                steps.add(new Step(planned.get(i), State.SKIPPED));
            }
            for (int i = actions; i < doneNames.size(); i++) {
                steps.add(new Step(doneNames.get(i), doneOk.get(i) ? State.PASSED : State.FAILED));
            }
        } else if (!(ended && passed)) {
            for (int i = actions; i < planned.size(); i++) {
                State state = i > actions ? (ended ? State.SKIPPED : State.PENDING)
                        : ended ? State.FAILED : State.RUNNING;
                steps.add(new Step(planned.get(i), state));
            }
        }
        return steps;
    }

    /** The steps as JSON, for the AI tools: name and state of each. */
    JsonArray toJson(boolean ended, boolean passed) {
        JsonArray arr = new JsonArray();
        for (Step s : steps(ended, passed)) {
            JsonObject jo = new JsonObject();
            jo.put("name", s.name());
            jo.put("state", s.state().name().toLowerCase());
            arr.add(jo);
        }
        return arr;
    }

    /**
     * The names of the actions of a test: of its flow report when it ran before and was not changed since, else read
     * from the test file.
     */
    static List<String> planned(Path test) {
        try {
            String yaml = Files.readString(test);
            Object doc = new Load(LoadSettings.builder().build()).loadFromString(yaml);
            if (!(doc instanceof Map<?, ?> map)) {
                return List.of();
            }
            List<String> report = fromFlowReport(test, map.get("name"));
            return report != null ? report : fromYaml(map.get("actions"));
        } catch (IOException | RuntimeException e) {
            return List.of();
        }
    }

    private static List<String> fromFlowReport(Path test, Object name) throws IOException {
        if (name == null || test.getParent() == null) {
            return null;
        }
        // Citrus writes the report in its work directory: the folder the test runs in
        Path folder = test.toAbsolutePath().getParent();
        for (Path dir = folder; dir != null; dir = dir.getParent()) {
            Path report = dir.resolve(".citrus-jbang/citrus-reports/" + name + "-flow.json");
            if (Files.isRegularFile(report)) {
                if (Files.getLastModifiedTime(report).compareTo(Files.getLastModifiedTime(test)) < 0) {
                    return null;
                }
                JsonObject jo = Jsoner.deserialize(Files.readString(report), (JsonObject) null);
                if (jo != null && jo.getCollection("actions") != null) {
                    List<String> names = new ArrayList<>();
                    for (Object a : jo.getCollection("actions")) {
                        if (a instanceof JsonObject action && action.getString("name") != null) {
                            names.add(action.getString("name"));
                        }
                    }
                    return names;
                }
                return null;
            }
            if (!dir.equals(folder)) {
                return null;
            }
        }
        return null;
    }

    /** The names of the actions of a YAML test, as Citrus names them: camel:cli:run, http:send-request. */
    static List<String> fromYaml(Object actions) {
        List<String> names = new ArrayList<>();
        if (actions instanceof List<?> list) {
            for (Object action : list) {
                if (action instanceof Map<?, ?> map && !map.isEmpty()) {
                    Map.Entry<?, ?> first = map.entrySet().iterator().next();
                    names.add(actionName(String.valueOf(first.getKey()), first.getValue()));
                }
            }
        }
        return names;
    }

    /**
     * The name of an action: its key, then the key below that holds the operation (send-request of http, cli and run of
     * camel). A guess for the steps to come; the log has the real name once the step ran.
     */
    static String actionName(String key, Object value) {
        StringBuilder name = new StringBuilder(kebab(key));
        int depth = "camel".equals(key) ? 2 : 1;
        Object current = value;
        for (int i = 0; i < depth && current instanceof Map<?, ?> map; i++) {
            String next = null;
            for (Map.Entry<?, ?> e : map.entrySet()) {
                String k = String.valueOf(e.getKey());
                if (e.getValue() instanceof Map && !k.isEmpty() && Character.isLowerCase(k.charAt(0))) {
                    next = k;
                    current = e.getValue();
                    break;
                }
            }
            if (next == null) {
                break;
            }
            name.append(':').append(kebab(next));
        }
        return name.toString();
    }

    private static String kebab(String s) {
        return WORD.matcher(s).replaceAll("-").toLowerCase();
    }

    /**
     * The steps as one line of the given width: a green arrow into a step that passed, a red one into the step that
     * failed, dotted into the steps to come. When they do not fit, the first steps fall out on the left (…), so the
     * step that runs or failed stays in sight.
     */
    static Line line(List<Step> steps, int width) {
        if (steps.isEmpty()) {
            return Line.from(Span.styled(" No steps yet", Theme.muted()));
        }
        List<List<Span>> segments = new ArrayList<>();
        int focus = steps.size() - 1;
        for (int i = 0; i < steps.size(); i++) {
            Step step = steps.get(i);
            if (focus == steps.size() - 1 && step.state() != State.PASSED && i < focus) {
                focus = i;
            }
            List<Span> spans = new ArrayList<>();
            Style style = style(step.state());
            if (i > 0) {
                boolean ran = step.state() == State.PASSED || step.state() == State.FAILED
                        || step.state() == State.RUNNING;
                spans.add(Span.styled(ran ? " ━▶ " : " ┄▶ ", style));
            }
            spans.add(Span.styled(icon(step.state()) + " ", style));
            spans.add(Span.styled(step.name(), step.state() == State.RUNNING ? style.bold() : style));
            segments.add(spans);
        }
        return fit(segments, focus, width);
    }

    /**
     * Steps as one line of the given width: each with the arrow into it, but the first. When they do not fit, the step
     * in focus stays in sight, and the first steps fall out on the left (…).
     */
    static Line fit(List<List<Span>> segments, int focus, int width) {
        List<Integer> widths = segments.stream()
                .map(spans -> spans.stream().mapToInt(s -> CharWidth.of(s.content())).sum()).toList();
        int count = segments.size();
        String more = " …";
        int moreWidth = CharWidth.of(more);
        int avail = Math.max(1, width - 1);
        // the step in focus and the next one, then as many steps before them as fit (the first fall out), and the
        // room left for more steps to come
        int from = 0;
        int to = Math.min(count, focus + 2);
        while (from < focus && fits(widths, from, to, moreWidth) > avail) {
            from++;
        }
        while (to > focus + 1 && fits(widths, from, to, moreWidth) > avail) {
            to--;
        }
        while (to < count && fits(widths, from, to + 1, moreWidth) <= avail) {
            to++;
        }
        List<Span> line = new ArrayList<>();
        line.add(Span.raw(" "));
        if (from > 0) {
            // the arrow into the first step shown stays: it says how that step went
            line.add(Span.styled("…", Theme.muted()));
        }
        for (int i = from; i < to; i++) {
            line.addAll(segments.get(i));
        }
        if (to < count) {
            line.add(Span.styled(more, Theme.muted()));
        }
        return Line.from(line);
    }

    private static int fits(List<Integer> widths, int from, int to, int moreWidth) {
        // the first step shown has no arrow into it
        int w = from > 0 ? moreWidth : 0;
        for (int i = from; i < to; i++) {
            w += widths.get(i);
        }
        return w + (to < widths.size() ? moreWidth : 0);
    }

    private static String icon(State state) {
        return switch (state) {
            case PASSED -> "✔";
            case FAILED -> "✘";
            case RUNNING -> "●";
            case PENDING, SKIPPED -> "○";
        };
    }

    private static Style style(State state) {
        return switch (state) {
            case PASSED -> Theme.success();
            case FAILED -> Theme.error();
            case RUNNING -> Style.EMPTY.fg(Theme.accent());
            case PENDING, SKIPPED -> Theme.muted();
        };
    }
}
