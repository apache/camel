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

import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

import dev.tamboui.text.Line;
import dev.tamboui.text.Span;
import org.apache.camel.dsl.jbang.core.commands.ai.ExpressionEvaluator;
import org.apache.camel.dsl.jbang.core.commands.ai.ToolContext;
import org.apache.camel.util.json.JsonObject;
import org.apache.camel.util.json.Jsoner;

/**
 * Runs the script of the Transform tab on its sample, off the render thread: as the user types (after a short pause, so
 * not on every key) or at once (F5, another language). Only the answer to the latest script and sample is kept: an
 * answer that arrives after the user changed them again is dropped, and the evaluations run one at a time.
 */
final class TransformRun {

    /** The languages the script can be in, in the order Ctrl+Left/Right goes through them. */
    static final List<String> LANGUAGES = List.of("simple", "jsonpath", "jq", "xpath", "groovy");

    /** How long the user has to stop typing before the script runs. */
    static final long PAUSE_MS = 350;

    /** The script to run, in its language, on the sample. */
    record Request(String language, String script, String sample) {
    }

    /** Evaluates a request: the answer of camel_eval_expression. */
    @FunctionalInterface
    interface Evaluator {
        JsonObject evaluate(Request request);
    }

    private final MonitorContext ctx;
    private final Evaluator evaluator;
    private final ToolContext toolContext = new ToolContext();
    private final AtomicInteger generation = new AtomicInteger();
    private final Object oneAtATime = new Object();

    private volatile int answered = -1;
    private volatile JsonObject answer;
    private volatile long elapsed;

    TransformRun(MonitorContext ctx, Evaluator evaluator) {
        this.ctx = ctx;
        this.evaluator = evaluator != null ? evaluator : this::evaluateInCamel;
        // what the user selected is the integration; nothing selected means a local scratch context
        toolContext.setAutoSelectSingleProcess(false);
    }

    /** Runs the request once the user stopped typing for a moment, unless something newer came first. */
    void runSoon(Request request) {
        int gen = generation.incrementAndGet();
        CompletableFuture.delayedExecutor(PAUSE_MS, TimeUnit.MILLISECONDS, ctx.backgroundExecutor)
                .execute(() -> run(gen, request));
    }

    /** Runs the request now. */
    void runNow(Request request) {
        int gen = generation.incrementAndGet();
        ctx.backgroundExecutor.execute(() -> run(gen, request));
    }

    private void run(int gen, Request request) {
        if (gen != generation.get()) {
            return;
        }
        if (request.script() == null || request.script().isBlank()) {
            onRenderThread(() -> {
                if (gen == generation.get()) {
                    answer = null;
                    answered = gen;
                }
            });
            return;
        }
        synchronized (oneAtATime) {
            if (gen != generation.get()) {
                // the user changed the script or sample while the one before ran
                return;
            }
            long start = System.nanoTime();
            JsonObject result;
            try {
                result = evaluator.evaluate(request);
            } catch (Exception e) {
                result = new JsonObject();
                result.put("status", "error");
                result.put("error", e.getMessage() != null ? e.getMessage() : e.getClass().getName());
            }
            long took = TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - start);
            JsonObject done = result;
            onRenderThread(() -> {
                if (gen == generation.get()) {
                    answer = done;
                    elapsed = took;
                    answered = gen;
                }
            });
        }
    }

    private void onRenderThread(Runnable task) {
        if (ctx.runner != null) {
            ctx.runner.runOnRenderThread(task);
        } else {
            task.run();
        }
    }

    /** The answer of camel_eval_expression: in the selected integration, else in a local scratch context. */
    private JsonObject evaluateInCamel(Request request) {
        Long pid = pidOf(ctx.selectedPid);
        if (pid != null) {
            toolContext.selectProcess(pid);
        } else {
            toolContext.clearProcess();
        }
        IntegrationInfo info = pid != null ? ctx.findSelectedIntegration() : null;
        toolContext.setCamelVersion(info != null ? info.camelVersion : null);
        String sample = request.sample() == null || request.sample().isEmpty() ? null : request.sample();
        return ExpressionEvaluator.evaluate(toolContext,
                new ExpressionEvaluator.Request(request.language(), request.script(), sample));
    }

    /** The pid of a running integration, or null: none selected, or a project that is not running. */
    static Long pidOf(String selectedPid) {
        if (selectedPid == null) {
            return null;
        }
        try {
            return Long.parseLong(selectedPid);
        } catch (NumberFormatException e) {
            return null;
        }
    }

    /** The answer to the latest script and sample; null before the first, or for an empty script. */
    JsonObject answer() {
        return answer;
    }

    /** How long the latest answer took, in milliseconds. */
    long elapsed() {
        return elapsed;
    }

    /** Whether the latest script and sample are being run, or wait for the user to stop typing. */
    boolean isRunning() {
        return answered != generation.get();
    }

    /** What the script pane shows while it is empty: an example in the language. */
    static String placeholder(String language) {
        return switch (language) {
            case "jsonpath" -> "e.g. $.orders[*].id";
            case "jq" -> "e.g. .orders | map(.id)";
            case "xpath" -> "e.g. /orders/order/@id";
            case "groovy" -> "e.g. body.orders.collect { it.id }";
            default -> "e.g. ${body} or ${jq(.orders[0].id)}";
        };
    }

    /**
     * What the After pane shows of an answer: the output, then its Java class and shape, the notes, and where it ran;
     * or the error.
     *
     * @param answer      the answer of camel_eval_expression, or null
     * @param emptyScript whether the script is empty
     */
    static List<Line> afterLines(JsonObject answer, boolean emptyScript) {
        List<Line> lines = new ArrayList<>();
        if (answer == null) {
            lines.add(Line.from(Span.styled(
                    emptyScript ? "Write a script: its output on the sample shows here as you type" : "",
                    Theme.muted())));
            return lines;
        }
        if ("ok".equals(answer.getString("status"))) {
            for (String line : output(answer.get("result")).split("\n", -1)) {
                lines.add(Line.from(line));
            }
            lines.add(Line.from(""));
            String type = answer.getString("resultClass");
            if (type != null) {
                String shape = answer.getString("resultShape");
                lines.add(Line.from(Span.styled("→ " + type + (shape != null ? " · " + shape : ""), Theme.muted())));
            } else if (answer.get("result") == null) {
                lines.add(Line.from(Span.styled("→ null", Theme.muted())));
            }
        } else {
            String error = answer.getString("syntaxError") != null
                    ? answer.getString("syntaxError") : answer.getString("error");
            for (String line : String.valueOf(error).split("\n", -1)) {
                lines.add(Line.from(Span.styled(line, Theme.error())));
            }
            if (answer.getString("hint") != null) {
                lines.add(Line.from(""));
                lines.add(Line.from(Span.styled("hint: " + answer.getString("hint"), Theme.muted())));
            }
        }
        String note = answer.getString("note");
        if (note != null) {
            lines.add(Line.from(""));
            lines.add(Line.from(Span.styled("note: " + note, Theme.muted())));
        }
        String where = answer.getString("evaluatedIn");
        if (where != null) {
            lines.add(Line.from(Span.styled("ran in " + where, Theme.muted())));
        }
        return lines;
    }

    /** The output as text: JSON pretty printed, so a Map or List, or a JSON body, reads as the structure it is. */
    static String output(Object result) {
        if (result == null) {
            return "null";
        }
        if (result instanceof Map<?, ?> || result instanceof Collection<?>) {
            return Jsoner.prettyPrint(Jsoner.serialize(result), 2).stripTrailing();
        }
        String text = result.toString();
        String trimmed = text.strip();
        if (trimmed.startsWith("{") && trimmed.endsWith("}") || trimmed.startsWith("[") && trimmed.endsWith("]")) {
            try {
                return Jsoner.prettyPrint(Jsoner.serialize(Jsoner.deserialize(trimmed)), 2).stripTrailing();
            } catch (Exception e) {
                // not JSON after all: as it is
            }
        }
        return text;
    }
}
