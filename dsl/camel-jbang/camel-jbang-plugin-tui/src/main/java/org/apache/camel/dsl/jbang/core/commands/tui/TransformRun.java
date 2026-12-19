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
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

import dev.tamboui.text.Line;
import dev.tamboui.text.Span;
import org.apache.camel.dsl.jbang.core.commands.ai.DataFormatEvaluator;
import org.apache.camel.dsl.jbang.core.commands.ai.ExpressionEvaluator;
import org.apache.camel.dsl.jbang.core.commands.ai.ToolContext;
import org.apache.camel.util.json.JsonObject;
import org.apache.camel.util.json.Jsoner;

/**
 * Runs the steps of the Transform tab on its sample, off the render thread, one after the other as a route does: the
 * output of a step is the input of the next. It runs as the user types (after a short pause, so not on every key) or at
 * once (F5, another step kind). Only the answers to the latest steps and sample are kept: answers that arrive after the
 * user changed them again are dropped, and the runs go one at a time.
 */
final class TransformRun {

    /** The languages a script step can be in. */
    static final List<String> LANGUAGES = List.of("simple", "jsonpath", "jq", "xpath", "groovy");

    static final String UNMARSHAL = "unmarshal";
    static final String MARSHAL = "marshal";

    /** What a step can be, in the order Ctrl+Up/Down goes through them: a language, or a data format to use. */
    static final List<String> KINDS = List.of("simple", "jsonpath", "jq", "xpath", "groovy", UNMARSHAL, MARSHAL);

    /** How long the user has to stop typing before the steps run. */
    static final long PAUSE_MS = 350;

    /**
     * A step of the mapping: an expression in a language, or a data format with its options to unmarshal or marshal
     * with ({@code csv useMaps=true}).
     */
    record Step(String kind, String script) {

        boolean isDataFormat() {
            return UNMARSHAL.equals(kind) || MARSHAL.equals(kind);
        }

        boolean isEmpty() {
            return script == null || script.isBlank();
        }

        /** How the breadcrumb names the step: the language, or unmarshal and the name of the data format. */
        String label() {
            if (isDataFormat()) {
                String name = isEmpty() ? "?" : script.strip().split("[\\s,{]+", 2)[0];
                return kind + " " + name;
            }
            return kind;
        }
    }

    /**
     * The steps to run, in order, on the sample; with the headers and variables of the message it came from, which the
     * expressions read as in the route (null for a sample that came from no message).
     */
    record Request(List<Step> steps, String sample, Map<String, Object> headers, Map<String, Object> variables) {

        Request(List<Step> steps, String sample) {
            this(steps, sample, null, null);
        }
    }

    /**
     * A message of the integration to try the steps on: the body as the sample, and its headers and variables.
     *
     * @param from     where the message comes from, as the breadcrumb says it: a step of the History, or an error
     * @param bodyType the Java class of the body in the route, or null when not known
     * @param place    the step of the route the message was at, which Ctrl+S writes the steps before; or null
     */
    record Sample(String body, Map<String, Object> headers, Map<String, Object> variables, String from,
            String bodyType, TransformRoute.Place place) {

        Sample(String body, Map<String, Object> headers, Map<String, Object> variables, String from) {
            this(body, headers, variables, from, null, null);
        }

        Sample(String body, Map<String, Object> headers, Map<String, Object> variables, String from,
               String bodyType) {
            this(body, headers, variables, from, bodyType, null);
        }

        /** The same message, at the place in the route (with the folder of the integration known). */
        Sample withPlace(TransformRoute.Place at) {
            return new Sample(body, headers, variables, from, bodyType, at);
        }

        /** The message at a step of the message history. */
        static Sample of(HistoryEntry step) {
            return new Sample(
                    body(step.body, step.bodyJson), step.headers, step.exchangeVariables,
                    label("history", step.routeId, step.nodeId), step.bodyType,
                    new TransformRoute.Place(step.location, step.routeId, step.nodeId, step.first || step.last, null));
        }

        /** The message at a step of a trace. */
        static Sample of(TraceEntry step) {
            return new Sample(
                    body(step.body, step.bodyJson), step.headers, step.exchangeVariables,
                    label("trace", step.routeId, step.nodeId), step.bodyType,
                    new TransformRoute.Place(step.location, step.routeId, step.nodeId, step.first || step.last, null));
        }

        /** The message that failed. */
        static Sample of(ErrorInfo error) {
            return new Sample(
                    body(error.body, error.bodyJson), error.headers, error.variables,
                    label("error", error.routeId, error.nodeId), error.bodyType,
                    new TransformRoute.Place(error.location, error.routeId, error.nodeId, false, null));
        }

        /**
         * What to know about the body when it was data in the route (a Map or a List, after unmarshal) and its text is
         * not JSON: the message keeps the text of such a body, its toString ({sku=MUG}), and a script that reads it as
         * data fails on that text; null otherwise.
         */
        String dataAsText() {
            return dataAsText(bodyType, body);
        }

        /** As {@link #dataAsText()}, for the text of the sample as it is now (the user may have edited it). */
        static String dataAsText(String bodyType, String body) {
            String type = bodyType != null ? bodyType : "";
            // Errors keeps the short name of the class (ArrayList), History the full one (java.util.ArrayList)
            String name = type.substring(type.lastIndexOf('.') + 1);
            boolean data = name.endsWith("[]") || name.endsWith("Map") || name.endsWith("List") || name.endsWith("Set")
                    || name.endsWith("Collection");
            if (!data || body == null || body.isBlank() || isJson(body)) {
                return null;
            }
            return "the body was data in the route (" + type + "), and the message keeps its text (its toString), not"
                   + " JSON: edit it into JSON, or try the step on the message before the unmarshal";
        }

        static boolean isJson(String text) {
            try {
                Jsoner.deserialize(text.strip());
                return true;
            } catch (Exception e) {
                return false;
            }
        }

        /** A body that was data is tried as its JSON, where the message has it, rather than as its toString. */
        private static String body(String text, String json) {
            return json != null ? json : text;
        }

        /** Where a message comes from: history orders/log1, or only the kind when the step is not known. */
        private static String label(String kind, String routeId, String nodeId) {
            String where = routeId != null && nodeId != null ? routeId + "/" + nodeId
                    : routeId != null ? routeId : nodeId;
            return where != null ? kind + " " + where : kind;
        }

        /** The headers and variables as one line, such as 2 headers, 1 variable; empty for none. */
        String extras() {
            List<String> parts = new ArrayList<>();
            if (headers != null && !headers.isEmpty()) {
                parts.add(headers.size() + (headers.size() == 1 ? " header" : " headers"));
            }
            if (variables != null && !variables.isEmpty()) {
                parts.add(variables.size() + (variables.size() == 1 ? " variable" : " variables"));
            }
            return String.join(", ", parts);
        }
    }

    /**
     * Runs one step on its input: the answer of camel_eval_expression, or of camel_eval_dataformat. The headers and
     * variables are those of the message the sample came from, or null.
     */
    @FunctionalInterface
    interface Evaluator {
        JsonObject evaluate(Step step, String input, Map<String, Object> headers, Map<String, Object> variables);
    }

    private final MonitorContext ctx;
    private final Evaluator evaluator;
    private final ToolContext toolContext = new ToolContext();
    private final AtomicInteger generation = new AtomicInteger();
    private final Object oneAtATime = new Object();

    private volatile int answered = -1;
    private volatile List<JsonObject> answers = List.of();
    private volatile List<String> inputs = List.of();
    private volatile long elapsed;

    TransformRun(MonitorContext ctx, Evaluator evaluator) {
        this.ctx = ctx;
        this.evaluator = evaluator != null ? evaluator : this::evaluateInCamel;
        // what the user selected is the integration; nothing selected means a local scratch context
        toolContext.setAutoSelectSingleProcess(false);
    }

    /** Runs the steps once the user stopped typing for a moment, unless something newer came first. */
    void runSoon(Request request) {
        int gen = generation.incrementAndGet();
        CompletableFuture.delayedExecutor(PAUSE_MS, TimeUnit.MILLISECONDS, ctx.backgroundExecutor)
                .execute(() -> run(gen, request));
    }

    /** Runs the steps now. */
    void runNow(Request request) {
        int gen = generation.incrementAndGet();
        ctx.backgroundExecutor.execute(() -> run(gen, request));
    }

    private void run(int gen, Request request) {
        if (gen != generation.get()) {
            return;
        }
        synchronized (oneAtATime) {
            if (gen != generation.get()) {
                // the user changed a step or the sample while the run before went
                return;
            }
            long start = System.nanoTime();
            List<JsonObject> done = new ArrayList<>();
            List<String> in = new ArrayList<>();
            String input = request.sample() == null || request.sample().isEmpty() ? null : request.sample();
            boolean failed = false;
            for (Step step : request.steps()) {
                if (failed || gen != generation.get()) {
                    // the steps after a failed one have no input; a newer run takes over
                    done.add(null);
                    in.add(null);
                    continue;
                }
                in.add(input);
                if (step.isEmpty()) {
                    // a step without a script passes the message on, as a step not written yet
                    done.add(null);
                    continue;
                }
                JsonObject answer = evaluate(step, input, request);
                done.add(answer);
                if ("ok".equals(answer.getString("status"))) {
                    input = outputText(answer);
                } else {
                    failed = true;
                }
            }
            long took = TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - start);
            onRenderThread(() -> {
                if (gen == generation.get()) {
                    answers = Collections.unmodifiableList(done);
                    inputs = Collections.unmodifiableList(in);
                    elapsed = took;
                    answered = gen;
                }
            });
        }
    }

    private JsonObject evaluate(Step step, String input, Request request) {
        try {
            return evaluator.evaluate(step, input, request.headers(), request.variables());
        } catch (Exception e) {
            JsonObject failed = new JsonObject();
            failed.put("status", "error");
            failed.put("error", e.getMessage() != null ? e.getMessage() : e.getClass().getName());
            return failed;
        }
    }

    private void onRenderThread(Runnable task) {
        if (ctx.runner != null) {
            ctx.runner.runOnRenderThread(task);
        } else {
            task.run();
        }
    }

    /** The answer of camel_eval_expression or camel_eval_dataformat: in the selected integration, else locally. */
    private JsonObject evaluateInCamel(
            Step step, String input, Map<String, Object> headers, Map<String, Object> variables) {
        Long pid = pidOf(ctx.selectedPid);
        if (pid != null) {
            toolContext.selectProcess(pid);
        } else {
            toolContext.clearProcess();
        }
        IntegrationInfo info = pid != null ? ctx.findSelectedIntegration() : null;
        toolContext.setCamelVersion(info != null ? info.camelVersion : null);
        if (step.isDataFormat()) {
            DataFormatSpec spec = DataFormatSpec.parse(step.script());
            return DataFormatEvaluator.evaluate(toolContext, new DataFormatEvaluator.Request(
                    spec.name(), MARSHAL.equals(step.kind()), input != null ? input : "", spec.options()));
        }
        return ExpressionEvaluator.evaluate(toolContext,
                new ExpressionEvaluator.Request(step.kind(), step.script(), input, headers, variables, null, null));
    }

    /**
     * A data format as the script of a step has it: its name, then its options as name=value (apart by spaces, commas
     * or lines) or as a JSON object, as in {@code csv useMaps=true} or {@code csv {"useMaps": true}}.
     */
    record DataFormatSpec(String name, Map<String, Object> options) {

        static DataFormatSpec parse(String script) {
            String text = script == null ? "" : script.strip();
            String[] parts = text.split("[\\s,]+", 2);
            String name = parts[0];
            int brace = name.indexOf('{');
            String rest = parts.length > 1 ? parts[1].strip() : "";
            if (brace > 0) {
                // csv{"useMaps": true}
                rest = name.substring(brace) + (rest.isEmpty() ? "" : " " + rest);
                name = name.substring(0, brace);
            }
            Map<String, Object> options = new LinkedHashMap<>();
            if (rest.startsWith("{")) {
                options.putAll(ExpressionEvaluator.parseValues("options", rest));
            } else if (!rest.isEmpty()) {
                for (String option : rest.split("[\\s,]+")) {
                    int eq = option.indexOf('=');
                    if (eq <= 0) {
                        throw new IllegalArgumentException(
                                "the option " + option + " has no value: write it as name=value, as in "
                                                           + name + " " + option + "=true");
                    }
                    options.put(option.substring(0, eq), option.substring(eq + 1));
                }
            }
            return new DataFormatSpec(name, options);
        }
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

    /** The answer of each step of the latest run: null for a step without a script, or after a failed step. */
    List<JsonObject> answers() {
        return answers;
    }

    /** The answer of a step of the latest run, or null. */
    JsonObject answer(int step) {
        List<JsonObject> list = answers;
        return step >= 0 && step < list.size() ? list.get(step) : null;
    }

    /** The input of a step in the latest run, as text: the sample for the first, the output of the one before. */
    String input(int step) {
        List<String> list = inputs;
        return step >= 0 && step < list.size() ? list.get(step) : null;
    }

    /** How long the latest run took, in milliseconds. */
    long elapsed() {
        return elapsed;
    }

    /** Whether the latest steps and sample are being run, or wait for the user to stop typing. */
    boolean isRunning() {
        return answered != generation.get();
    }

    /**
     * What a step gives the next one, as text: the output of a data format, or the result of an expression, which is
     * JSON for a Map or List (CAMEL-28607).
     */
    static String outputText(JsonObject answer) {
        Object value = answer.containsKey("output") ? answer.get("output") : answer.get("result");
        if (value == null) {
            return null;
        }
        if (value instanceof Map<?, ?> || value instanceof Collection<?>) {
            return Jsoner.serialize(value);
        }
        return value.toString();
    }

    /** What the script pane shows while it is empty: an example of the kind of step. */
    static String placeholder(String kind) {
        return switch (kind) {
            case "jsonpath" -> "e.g. $.orders[*].id";
            case "jq" -> "e.g. .orders | map(.id)";
            case "xpath" -> "e.g. /orders/order/@id";
            case "groovy" -> "e.g. body.orders.collect { it.id }";
            case UNMARSHAL -> "a data format and its options, e.g. csv useMaps=true";
            case MARSHAL -> "a data format and its options, e.g. jacksonXml prettyPrint=true";
            default -> "e.g. ${body} or ${jq(.orders[0].id)}";
        };
    }

    /**
     * What the After pane shows of an answer: the output, then its Java class and shape, the notes, and where it ran;
     * or the error.
     *
     * @param answer      the answer of camel_eval_expression or camel_eval_dataformat, or null
     * @param emptyScript whether the script of the step is empty
     */
    static List<Line> afterLines(JsonObject answer, boolean emptyScript) {
        List<Line> lines = new ArrayList<>();
        if (answer == null) {
            lines.add(Line.from(Span.styled(
                    emptyScript ? "Write the script of this step: its output shows here as you type" : "",
                    Theme.muted())));
            return lines;
        }
        if ("ok".equals(answer.getString("status"))) {
            boolean dataFormat = answer.containsKey("output");
            for (String line : output(dataFormat ? answer.get("output") : answer.get("result")).split("\n", -1)) {
                lines.add(Line.from(line));
            }
            lines.add(Line.from(""));
            String type = answer.getString(dataFormat ? "outputClass" : "resultClass");
            if (type != null) {
                String shape = answer.getString(dataFormat ? "outputShape" : "resultShape");
                // the short name, as History and Errors show it: InputStreamCache, not its package
                lines.add(Line.from(Span.styled(
                        "→ " + TuiHelper.shortTypeName(type) + (shape != null ? " · " + shape : ""), Theme.muted())));
            } else if (!dataFormat && answer.get("result") == null) {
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
