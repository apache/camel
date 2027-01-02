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
package org.apache.camel.language.simple.differential;

import java.io.BufferedWriter;
import java.io.IOException;
import java.lang.reflect.Array;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Iterator;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.TreeMap;
import java.util.concurrent.Callable;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.function.Supplier;
import java.util.regex.Pattern;

import org.apache.camel.Exchange;
import org.apache.camel.Expression;
import org.apache.camel.Predicate;
import org.apache.camel.language.simple.types.SimpleIllegalSyntaxException;
import org.apache.camel.spi.SimpleFunctionRegistry;
import org.apache.camel.support.PluginHelper;

/**
 * Compares two implementations of the Simple language, input by input: parsing, initialization, evaluation result,
 * errors and the side effects on the exchange.
 */
public class SimpleDifferential {

    enum Mode {
        EXPRESSION,
        PREDICATE
    }

    enum Stage {
        PARSE,
        INIT,
        EVALUATE
    }

    /**
     * What happened for one input. A null failure means success.
     */
    record Outcome(Stage stage, boolean timeout, String failure, String message, String rootCause, Integer index,
            String resultClass, String value, String text, String exchange) {

        boolean failed() {
            return timeout || failure != null;
        }
    }

    record Difference(String input, Mode mode, String exchange, String category, Outcome reference, Outcome candidate) {
    }

    record Result(List<Difference> differences, int inputs, long comparisons, long unstable, long timeouts,
            long skippedAfterTimeout, List<String> excluded, Set<String> unstableInputs, Set<String> timeoutInputs) {

        String summary() {
            Map<String, Long> categories = new TreeMap<>();
            differences.forEach(d -> categories.merge(d.category(), 1L, Long::sum));
            return "inputs: " + inputs + "\ncomparisons: " + comparisons + "\nunstable: " + unstable + "\ntimeouts: "
                   + timeouts + "\nskipped after timeout: " + skippedAfterTimeout + "\nexcluded: " + excluded.size()
                   + "\ndifferences: " + differences.size() + "\nby category: " + categories + "\n";
        }
    }

    /**
     * Inputs that are not run at all, as evaluating them harms the run. The key is a part of the input, the value says
     * why.
     */
    private static final Map<String, String> EXCLUSIONS = Map.of(
            "camelContext.stop(", "stops the CamelContext of the subject, so every later input would be affected");

    private static final long TIMEOUT_SECONDS = 5;
    private static final int RECHECKS = 20;
    private static final int ITERATOR_CAP = 1000;
    private static final int REPORT_VALUE_LENGTH = 1000;

    private static final Pattern IDENTITY_HASH = Pattern.compile("(?<=[\\w$\\];])@[0-9a-f]{4,8}\\b");
    private static final Pattern GENERATED_ID = Pattern.compile("[0-9A-F]{15}-[0-9A-F]{16}");
    private static final Pattern LAMBDA_ADDRESS = Pattern.compile("\\b0x[0-9a-f]{8,16}\\b");

    private final Subject reference;
    private final Subject candidate;
    private ExecutorService worker = newWorker();
    private long timeouts;
    private long comparisons;
    private long unstable;
    private long skipped;
    private final Set<String> unstableInputs = new LinkedHashSet<>();
    private final Set<String> timeoutInputs = new LinkedHashSet<>();

    public SimpleDifferential(Subject reference, Subject candidate) {
        this.reference = reference;
        this.candidate = candidate;
    }

    public Result run(List<String> inputs, Path report) throws IOException {
        timeouts = comparisons = unstable = skipped = 0;
        unstableInputs.clear();
        timeoutInputs.clear();
        List<Difference> differences = new ArrayList<>();
        List<String> excluded = new ArrayList<>();
        try {
            for (String input : inputs) {
                if (EXCLUSIONS.keySet().stream().anyMatch(input::contains)) {
                    excluded.add(input);
                    continue;
                }
                for (Mode mode : Mode.values()) {
                    long timeoutsBefore = timeouts;
                    compare(input, mode, differences);
                    if (timeouts > timeoutsBefore) {
                        timeoutInputs.add(input);
                    }
                }
                if (!reference.context().getStatus().isStarted() || !candidate.context().getStatus().isStarted()) {
                    throw new IllegalStateException("A CamelContext was stopped by: " + SimpleCorpusCollector.toJson(input));
                }
            }
        } finally {
            worker.shutdownNow();
            worker = newWorker();
        }
        Result result = new Result(
                differences, inputs.size(), comparisons, unstable, timeouts, skipped, excluded,
                new LinkedHashSet<>(unstableInputs), new LinkedHashSet<>(timeoutInputs));
        write(result, report);
        return result;
    }

    // ---- comparison ----

    private record Compiled(Object target, Outcome outcome) {
    }

    private void compare(String input, Mode mode, List<Difference> differences) {
        Compiled first = compile(reference, mode, input);
        Compiled other = compile(candidate, mode, input);
        if (input.contains("$init")) {
            compareFunctions(input, mode, first, other, differences);
        }
        // the second reference run tells whether the reference is stable
        Compiled second = compile(reference, mode, input);
        if (first.target() == null || other.target() == null || second.target() == null) {
            List<Outcome> seen = new ArrayList<>(List.of(first.outcome(), second.outcome()));
            judge(input, mode, "-", seen, other.outcome(), () -> compile(reference, mode, input).outcome(), differences);
            return;
        }
        SampleExchange[] samples = SampleExchange.values();
        for (int i = 0; i < samples.length; i++) {
            SampleExchange sample = samples[i];
            Outcome r1 = evaluate(reference, mode, first, sample);
            Outcome c1 = evaluate(candidate, mode, other, sample);
            if (r1.timeout() && c1.timeout()) {
                // running the other exchanges would most likely only wait as long again
                comparisons++;
                skipped += samples.length - i - 1;
                return;
            }
            Outcome r2 = evaluate(reference, mode, first, sample);
            // evaluated as often as the reference, so state that is kept in the context stays the same on both sides
            evaluate(candidate, mode, other, sample);
            List<Outcome> seen = new ArrayList<>(List.of(r1, r2));
            judge(input, mode, sample.name(), seen, c1, () -> {
                Outcome again = evaluate(reference, mode, first, sample);
                evaluate(candidate, mode, other, sample);
                return again;
            }, differences);
        }
    }

    /**
     * Compares the first outcome of the candidate with the reference. When they differ the reference is run some more
     * times, as two equal outcomes do not prove that it is stable (random with a small range, for instance).
     */
    private void judge(
            String input, Mode mode, String exchange, List<Outcome> seen, Outcome actual, Supplier<Outcome> again,
            List<Difference> differences) {
        comparisons++;
        Outcome expected = seen.get(0);
        boolean stable = expected.equals(seen.get(1));
        for (int i = 0; stable && i < RECHECKS && !expected.equals(actual); i++) {
            Outcome next = again.get();
            seen.add(next);
            stable = expected.equals(next);
        }
        String category;
        if (stable) {
            category = category(expected, actual);
        } else {
            unstable++;
            unstableInputs.add(input);
            // an unstable reference can also fail now and then, so any of the outcomes it had is accepted
            for (int i = 0; i < RECHECKS && seen.stream().noneMatch(o -> looselyEqual(o, actual)); i++) {
                seen.add(again.get());
            }
            category = seen.stream().anyMatch(o -> looselyEqual(o, actual)) ? null : "unstable: stage, class differs";
        }
        if (category != null) {
            differences.add(new Difference(input, mode, exchange, category, expected, actual));
        }
    }

    private static boolean looselyEqual(Outcome a, Outcome b) {
        return a.stage() == b.stage() && a.timeout() == b.timeout() && Objects.equals(a.failure(), b.failure())
                && Objects.equals(a.resultClass(), b.resultClass());
    }

    private static String category(Outcome a, Outcome b) {
        if (a.equals(b)) {
            return null;
        }
        if (a.failed() != b.failed()) {
            return "one fails the other not";
        }
        if (a.stage() != b.stage()) {
            return "stage differs";
        }
        if (a.failed()) {
            if (a.timeout() != b.timeout()) {
                return "timeout differs";
            }
            if (!Objects.equals(a.failure(), b.failure())) {
                return "exception class differs";
            }
            if (!Objects.equals(a.index(), b.index())) {
                return "index differs";
            }
            if (!Objects.equals(a.message(), b.message())) {
                return a.stage() == Stage.EVALUATE ? "evaluation message differs" : "parse message differs";
            }
            if (!Objects.equals(a.rootCause(), b.rootCause())) {
                return "root cause differs";
            }
        }
        if (!Objects.equals(a.resultClass(), b.resultClass())) {
            return "result class differs";
        }
        if (!Objects.equals(a.value(), b.value())) {
            return "result differs";
        }
        if (!Objects.equals(a.text(), b.text())) {
            return "toString differs";
        }
        return "side effect differs";
    }

    /**
     * An init block registers custom functions in the CamelContext when it is parsed, which the exchange does not show,
     * so the two registries are compared as well.
     */
    private void compareFunctions(
            String input, Mode mode, Compiled first, Compiled other, List<Difference> differences) {
        String expected = functions(reference);
        String actual = functions(candidate);
        if (!expected.equals(actual)) {
            differences.add(new Difference(
                    input, mode, "-", "registered functions differ: " + difference(expected, actual), first.outcome(),
                    other.outcome()));
        }
    }

    private static String functions(Subject subject) {
        SimpleFunctionRegistry registry = PluginHelper.getSimpleFunctionRegistry(subject.context());
        Map<String, String> answer = new TreeMap<>();
        for (String name : registry.getCustomFunctionNames()) {
            answer.put(name, normalize(String.valueOf(registry.getFunction(name))));
        }
        return answer.toString();
    }

    private static String difference(String expected, String actual) {
        int at = 0;
        while (at < expected.length() && at < actual.length() && expected.charAt(at) == actual.charAt(at)) {
            at++;
        }
        int from = Math.max(0, at - 40);
        return expected.substring(from, Math.min(expected.length(), at + 40)) + " | "
               + actual.substring(from, Math.min(actual.length(), at + 40));
    }

    // ---- running a subject ----

    private Compiled compile(Subject subject, Mode mode, String input) {
        Stage[] stage = { Stage.PARSE };
        Object[] target = new Object[1];
        Outcome outcome = call(() -> {
            try {
                if (mode == Mode.EXPRESSION) {
                    Expression expression = subject.createExpression(input);
                    stage[0] = Stage.INIT;
                    expression.init(subject.context());
                    target[0] = expression;
                } else {
                    Predicate predicate = subject.createPredicate(input);
                    stage[0] = Stage.INIT;
                    predicate.init(subject.context());
                    target[0] = predicate;
                }
                return success(Stage.INIT, null, null, stable(target[0]), null);
            } catch (Throwable e) {
                return failure(stage[0], e, null);
            }
        });
        if (outcome.timeout()) {
            outcome = timedOut(stage[0]);
        }
        return new Compiled(outcome.failed() ? null : target[0], outcome);
    }

    private Outcome evaluate(Subject subject, Mode mode, Compiled compiled, SampleExchange sample) {
        return call(() -> {
            Exchange exchange = sample.create(subject.context());
            try {
                Object answer = mode == Mode.EXPRESSION
                        ? ((Expression) compiled.target()).evaluate(exchange, Object.class)
                        : (Object) ((Predicate) compiled.target()).matches(exchange);
                String resultClass = answer == null ? "null" : answer.getClass().getName();
                return success(Stage.EVALUATE, normalize(resultClass), normalize(stable(answer)), compiled.outcome().text(),
                        state(exchange));
            } catch (Throwable e) {
                return failure(Stage.EVALUATE, e, exchange);
            }
        });
    }

    private Outcome call(Callable<Outcome> task) {
        Future<Outcome> future = worker.submit(task);
        try {
            return future.get(TIMEOUT_SECONDS, TimeUnit.SECONDS);
        } catch (TimeoutException e) {
            future.cancel(true);
            worker.shutdownNow();
            worker = newWorker();
            timeouts++;
            return timedOut(Stage.EVALUATE);
        } catch (ExecutionException e) {
            return failure(Stage.EVALUATE, e.getCause(), null);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException(e);
        }
    }

    private static ExecutorService newWorker() {
        return Executors.newSingleThreadExecutor(r -> {
            Thread thread = new Thread(r, "simple-differential");
            thread.setDaemon(true);
            return thread;
        });
    }

    private static Outcome success(Stage stage, String resultClass, String value, String text, String exchange) {
        return new Outcome(stage, false, null, null, null, null, resultClass, value, normalize(text), exchange);
    }

    private static Outcome timedOut(Stage stage) {
        return new Outcome(stage, true, null, null, null, null, null, null, null, null);
    }

    private static Outcome failure(Stage stage, Throwable e, Exchange exchange) {
        Throwable root = e;
        for (int i = 0; i < 100 && root.getCause() != null && root.getCause() != root; i++) {
            root = root.getCause();
        }
        Integer index = null;
        if (e instanceof SimpleIllegalSyntaxException syntax) {
            index = syntax.getIndex();
        } else if (root instanceof SimpleIllegalSyntaxException syntax) {
            index = syntax.getIndex();
        }
        String rootCause = root == e ? null : root.getClass().getName() + ": " + normalize(message(root));
        return new Outcome(
                stage, false, e.getClass().getName(), normalize(message(e)), rootCause, index, null, null, null,
                exchange == null ? null : state(exchange));
    }

    private static String message(Throwable e) {
        // the message of a stack overflow is not a promise
        return e instanceof StackOverflowError ? null : e.getMessage();
    }

    // ---- stable text ----

    private static String state(Exchange exchange) {
        try {
            Exception failure = exchange.getException();
            return normalize("headers=" + sorted(exchange.getMessage().getHeaders())
                             + " variables=" + sorted(exchange.getVariables())
                             + " properties=" + sorted(exchange.getAllProperties())
                             + " body=" + stable(exchange.getMessage().getBody())
                             + " exception=" + (failure == null
                                     ? null : failure.getClass().getName() + ": "
                                              + failure.getMessage()));
        } catch (Throwable e) {
            return "state cannot be read: " + e.getClass().getName();
        }
    }

    private static Map<String, String> sorted(Map<String, Object> map) {
        Map<String, String> answer = new TreeMap<>();
        if (map != null) {
            map.forEach((k, v) -> answer.put(k, (v == null ? "null" : v.getClass().getName()) + " " + stable(v)));
        }
        return answer;
    }

    private static String stable(Object value) {
        if (value == null) {
            return "null";
        }
        if (value instanceof Object[] array) {
            return Arrays.deepToString(array);
        }
        if (value.getClass().isArray()) {
            List<Object> items = new ArrayList<>();
            for (int i = 0; i < Array.getLength(value); i++) {
                items.add(Array.get(value, i));
            }
            return items.toString();
        }
        if (value instanceof Iterator<?> iterator) {
            List<String> items = new ArrayList<>();
            while (items.size() < ITERATOR_CAP && iterator.hasNext()) {
                items.add(stable(iterator.next()));
            }
            return "iterator " + items;
        }
        return String.valueOf(value);
    }

    private static String normalize(String text) {
        if (text == null) {
            return null;
        }
        String answer = text;
        if (answer.indexOf('@') >= 0) {
            answer = IDENTITY_HASH.matcher(answer).replaceAll("@#");
        }
        if (answer.indexOf('-') >= 0) {
            answer = GENERATED_ID.matcher(answer).replaceAll("<id>");
        }
        if (answer.contains("0x")) {
            answer = LAMBDA_ADDRESS.matcher(answer).replaceAll("0x#");
        }
        return answer;
    }

    // ---- report ----

    private static void write(Result result, Path report) throws IOException {
        Files.createDirectories(report.getParent());
        try (BufferedWriter writer = Files.newBufferedWriter(report, StandardCharsets.UTF_8)) {
            writer.write(result.summary());
            for (String input : result.excluded()) {
                writer.write("excluded: " + SimpleCorpusCollector.toJson(input) + "\n");
            }
            for (String input : result.timeoutInputs()) {
                writer.write("timeout: " + SimpleCorpusCollector.toJson(input) + "\n");
            }
            for (String input : result.unstableInputs()) {
                writer.write("unstable: " + SimpleCorpusCollector.toJson(input) + "\n");
            }
            List<Difference> grouped = new ArrayList<>(result.differences());
            grouped.sort((a, b) -> a.category().compareTo(b.category()));
            for (Difference d : grouped) {
                writer.write("\n[" + d.category() + "] " + d.mode() + " " + d.exchange() + " "
                             + SimpleCorpusCollector.toJson(d.input()) + "\n");
                writer.write("  reference: " + shorten(d.reference()) + "\n");
                writer.write("  candidate: " + shorten(d.candidate()) + "\n");
            }
        }
    }

    private static String shorten(Outcome outcome) {
        String text = outcome.toString().replace("\n", "\\n");
        return text.length() <= REPORT_VALUE_LENGTH ? text : text.substring(0, REPORT_VALUE_LENGTH) + "...";
    }
}
