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
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.concurrent.TimeUnit;

import org.apache.camel.dsl.jbang.core.commands.AskTools;
import org.apache.camel.dsl.jbang.core.commands.LlmClient;
import org.apache.camel.test.infra.ollama.commons.OllamaProperties;
import org.apache.camel.test.infra.ollama.services.OllamaService;
import org.apache.camel.test.infra.ollama.services.OllamaServiceConfiguration;
import org.apache.camel.test.infra.ollama.services.OllamaServiceFactory;
import org.apache.camel.util.json.JsonArray;
import org.apache.camel.util.json.JsonObject;
import org.apache.camel.util.json.Jsoner;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;

import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

/**
 * Opt-in local-model evaluation of the shared {@code camel_catalog_sample} and {@code camel_validate_source} tools. It
 * uses the actual {@code camel ask} system prompt, core tool schemas and {@link AskTools#executeTool} executor. Skipped
 * before Ollama is created unless {@code CAMEL_TUI_OLLAMA_BENCH} names the model to use.
 *
 * <pre>
 * CAMEL_TUI_OLLAMA_BENCH=granite4:3b mvn test -Dtest=AskOllamaRecipeBenchmarkTest
 * </pre>
 *
 * Camel Test Infra reuses Ollama already running on the host, or starts the existing Ollama Testcontainers service and
 * pulls the requested model. {@code OLLAMA_HOST} overrides the host URL used for local-server detection (default
 * {@code http://localhost:11434}). {@code CAMEL_TUI_RECIPE_EVAL_RUNS=3} repeats each scenario; the minimum pass rate
 * defaults to 0.66 and can be changed with {@code CAMEL_TUI_RECIPE_EVAL_MIN_PASS_RATE}.
 */
class AskOllamaRecipeBenchmarkTest {
    // CAMEL_ASK_OLLAMA_RECIPE_TOOL_FLOW_EVAL

    private static final int MAX_TOOL_TURNS = 10;
    private static final String SAMPLE_TOOL = "camel_catalog_sample";
    private static final String VALIDATE_TOOL = "camel_validate_source";
    private static final String EXPECTED_RECIPE = "file-polling-with-idempotent-repository";
    private static final Set<String> EVALUATION_TOOLS = Set.of(
            "camel_catalog_sample", "camel_catalog_doc", "camel_catalog_find", "camel_validate_source");

    private record Scenario(String label, String question, String expectedRecipe, String expectedEip) {
    }

    private static final List<Scenario> SCENARIOS = List.of(
            new Scenario(
                    "problem-level recipe",
                    "I need a Camel YAML route that polls an inbox for JSON invoice files, prevents processing "
                                            + "the same file twice, validates the invoice amount, moves successful files to an "
                                            + "archive and failed files aside. First call camel_catalog_sample without a name "
                                            + "to inspect the problem-level recipe index. Choose the file-polling recipe "
                                            + "file-polling-with-idempotent-repository and then call camel_catalog_sample with "
                                            + "name=recipe:file-polling-with-idempotent-repository to retrieve its complete route, "
                                            + "options and pitfalls. Use camel_catalog_doc for any option details you need. "
                                            + "Build a complete standalone YAML route. Before finishing, call camel_validate_source "
                                            + "with file=invoices.camel.yaml and content containing the complete YAML source. "
                                            + "Fix any validation errors and validate the revised content. Do not write files; "
                                            + "validate the content directly.",
                    EXPECTED_RECIPE, null),
            new Scenario(
                    "named EIP sample",
                    "Show a complete standalone Camel YAML route that uses the idempotentConsumer EIP. "
                                        + "Call camel_catalog_sample with name=idempotentConsumer and kind=eip; do not request "
                                        + "the problem-level recipe index. Use the returned sample and placement guidance to "
                                        + "build the route. Before finishing, call camel_validate_source with "
                                        + "file=idempotent-consumer.camel.yaml and content containing the complete YAML source. "
                                        + "Fix any validation errors and validate the revised content. Do not write files; "
                                        + "validate the content directly.",
                    null, "idempotentConsumer"));

    private record Turn(JsonObject body, double wallSeconds) {
    }

    private record Outcome(boolean passed, String failure, List<String> toolPath, int validationCalls,
            boolean routeValid, int routeCharacters, Metrics metrics) {
    }

    private static final class Metrics {
        long promptTokens;
        long cachedPromptTokens;
        long generatedTokens;
        double promptSeconds;
        double generationSeconds;
        double loadSeconds;
        double wallSeconds;
        int requests;

        void add(JsonObject body, double wall) {
            requests++;
            promptTokens += number(body, "prompt_eval_count");
            cachedPromptTokens += number(body, "prompt_eval_cached_count");
            generatedTokens += number(body, "eval_count");
            promptSeconds += number(body, "prompt_eval_duration") / 1_000_000_000.0;
            generationSeconds += number(body, "eval_duration") / 1_000_000_000.0;
            loadSeconds += number(body, "load_duration") / 1_000_000_000.0;
            wallSeconds += wall;
        }

        String summary() {
            return String.format(Locale.ROOT,
                    "%d req  prompt=%d tok (%d cached, %.1fs / %.0f tok/s)  gen=%d tok (%.1fs / %.0f tok/s)  load=%.1fs  wall=%.1fs",
                    requests, promptTokens, cachedPromptTokens, promptSeconds,
                    promptTokens / Math.max(promptSeconds, 0.001), generatedTokens, generationSeconds,
                    generatedTokens / Math.max(generationSeconds, 0.001), loadSeconds, wallSeconds);
        }
    }

    @Test
    @Timeout(value = 30, unit = TimeUnit.MINUTES)
    void evaluatesProblemRecipeAndNamedEipWithLocalOllama() throws Exception {
        String model = System.getenv("CAMEL_TUI_OLLAMA_BENCH");
        assumeTrue(model != null && !model.isBlank(), "set CAMEL_TUI_OLLAMA_BENCH=<model> to run the benchmark");

        String previousHostUrl = System.getProperty(OllamaProperties.OLLAMA_HOST_URL);
        String requestedHost = System.getenv("OLLAMA_HOST");
        if (requestedHost != null && !requestedHost.isBlank()) {
            System.setProperty(OllamaProperties.OLLAMA_HOST_URL, withScheme(requestedHost));
        }
        try {
            OllamaServiceConfiguration configuration = new OllamaServiceConfiguration() {
                @Override
                public String modelName() {
                    return model;
                }

                @Override
                public String embeddingModelName() {
                    return null;
                }

                @Override
                public String apiKey() {
                    return null;
                }
            };
            try (OllamaService ollama = OllamaServiceFactory.createServiceWithConfiguration(configuration)) {
                ollama.initialize();
                String url = stripTrailingSlash(ollama.baseUrl());
                HttpClient http = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(10)).build();
                AskTools askTools = new AskTools(-1);
                String system = AskTools.buildSystemPrompt(-1, null, true, List.of())
                                + "\nThis evaluation is about catalog recipe discovery and route validation, not a running "
                                + "integration. Do not inspect or select a process. Use only camel_catalog_sample, "
                                + "camel_catalog_doc, camel_catalog_find and camel_validate_source. Do not invoke file-writing, "
                                + "process, runtime or CLI tools even though their schemas are present. Do not write files. "
                                + "Pass the complete source in the content argument to camel_validate_source and always provide its "
                                + "required file argument. Use the filename supplied by the scenario, or routes.camel.yaml for "
                                + "a standalone YAML route. For Java, XML, XSL or properties, use a filename with the appropriate "
                                + "extension. For a multi-step problem, request the "
                                + "recipe index, then retrieve the recipe by its exact ID; the catalog accepts either the "
                                + "bare ID or recipe:<id>. For an EIP sample, request the named EIP with kind=eip. Use the "
                                + "catalog sample as the starting point. Inspect every validation response: when valid=false, "
                                + "correct the reported issues in the complete source and validate the changed source again. "
                                + "Do not claim source is valid unless camel_validate_source returns valid=true.\n";
                // This benchmark measures recipe discovery and route validation, not selection among unrelated runtime tools.
                // Restrict the model's schemas to the exact catalog and validation tools exercised by these scenarios.
                List<LlmClient.ToolDef> definitions = askTools.buildToolDefinitions(true).stream()
                        .filter(definition -> EVALUATION_TOOLS.contains(definition.name())).toList();
                assertTrue(definitions.size() == EVALUATION_TOOLS.size(),
                        "All evaluation tool schemas must be present exactly once");
                assertTrue(definitions.stream().anyMatch(definition -> SAMPLE_TOOL.equals(definition.name())),
                        "camel_catalog_sample must be in the local core tool definitions");
                assertTrue(definitions.stream().anyMatch(definition -> VALIDATE_TOOL.equals(definition.name())),
                        "camel_validate_source must be in the local core tool definitions");
                JsonArray tools = wireTools(definitions);

                System.out.println("Camel Ask recipe evaluation against " + url + " with " + ollama.modelName());
                System.out.println("Using " + tools.size()
                                   + " focused catalog/validation schemas from AskTools core definitions");
                runEvaluations(http, url, model, system, tools, askTools);
            }
        } finally {
            if (previousHostUrl == null) {
                System.clearProperty(OllamaProperties.OLLAMA_HOST_URL);
            } else {
                System.setProperty(OllamaProperties.OLLAMA_HOST_URL, previousHostUrl);
            }
        }
    }

    private static void runEvaluations(
            HttpClient http, String url, String model, String system, JsonArray tools, AskTools askTools)
            throws Exception {
        int runs = positiveIntEnv("CAMEL_TUI_RECIPE_EVAL_RUNS", 1);
        double minimumPassRate = decimalEnv("CAMEL_TUI_RECIPE_EVAL_MIN_PASS_RATE", 0.66);
        assertTrue(minimumPassRate > 0 && minimumPassRate <= 1,
                "CAMEL_TUI_RECIPE_EVAL_MIN_PASS_RATE must be > 0 and <= 1");

        System.out.println("Recipe tool-flow evaluation: " + runs + " run(s) per scenario");
        List<String> failures = new ArrayList<>();
        for (Scenario scenario : SCENARIOS) {
            int passed = 0;
            for (int run = 1; run <= runs; run++) {
                Outcome outcome = evaluate(http, url, model, system, tools, askTools, scenario);
                if (outcome.passed()) {
                    passed++;
                }
                String routeStatus = outcome.routeValid() ? "valid" : "not-valid";
                System.out.printf(Locale.ROOT, "  %-22s run %d/%d  %s  validations=%d route=%s chars=%d  %s%n",
                        scenario.label(), run, runs, outcome.passed() ? "PASS" : "FAIL",
                        outcome.validationCalls(), routeStatus,
                        outcome.routeCharacters(), outcome.failure() == null
                                ? outcome.metrics().summary()
                                : outcome.failure() + " | " + outcome.metrics().summary());
                System.out.println("    tools: " + outcome.toolPath());
            }
            int required = (int) Math.ceil(runs * minimumPassRate);
            if (passed < required) {
                failures.add(scenario.label() + " passed " + passed + "/" + runs + ", requires " + required
                             + " (minimum pass rate " + minimumPassRate + ")");
            }
            System.out.printf(Locale.ROOT, "  => %s: %d/%d passed (%.0f%%)%n",
                    scenario.label(), passed, runs, 100.0 * passed / runs);
        }
        assertTrue(failures.isEmpty(), String.join("; ", failures));
    }

    private static Outcome evaluate(
            HttpClient http, String url, String model, String system, JsonArray tools, AskTools askTools,
            Scenario scenario)
            throws Exception {
        JsonArray history = new JsonArray();
        history.add(message("system", system));
        history.add(message("user", scenario.question()));
        Metrics metrics = new Metrics();
        List<String> toolPath = new ArrayList<>();
        boolean sawRecipeIndex = false;
        boolean selectedExpectedRecipeAfterIndex = false;
        boolean selectedExpectedRecipeReturned = false;
        boolean sawExpectedEipSample = false;
        boolean expectedEipSampleReturned = false;
        int validationCalls = 0;
        boolean routeValid = false;
        int routeCharacters = 0;
        boolean finalAnswerReceived = false;

        for (int turnNumber = 0; turnNumber < MAX_TOOL_TURNS; turnNumber++) {
            Turn turn = request(http, url, model, history, tools);
            metrics.add(turn.body(), turn.wallSeconds());
            Object rawMessage = turn.body().get("message");
            if (!(rawMessage instanceof JsonObject assistant)) {
                throw new IOException("Ollama response has no message object: " + turn.body());
            }
            history.add(assistant);
            Object rawCalls = assistant.get("tool_calls");
            if (!(rawCalls instanceof JsonArray calls) || calls.isEmpty()) {
                finalAnswerReceived = assistant.get("content") instanceof String content && !content.isBlank();
                break;
            }

            for (Object rawCall : calls) {
                if (!(rawCall instanceof JsonObject call) || !(call.get("function") instanceof JsonObject function)) {
                    throw new IOException("Malformed Ollama tool call: " + rawCall);
                }
                String toolName = function.getString("name");
                JsonObject arguments = parseArguments(function.get("arguments"));
                toolPath.add(toolSummary(toolName, arguments));

                if (SAMPLE_TOOL.equals(toolName)) {
                    String name = arguments.getString("name");
                    String kind = arguments.getString("kind");
                    if (scenario.expectedRecipe() != null) {
                        if (name == null || name.isBlank()) {
                            // Count the index as selected only after its tool result is received below.
                        } else if (sawRecipeIndex && scenario.expectedRecipe().equals(recipeId(name))) {
                            selectedExpectedRecipeAfterIndex = true;
                        }
                    } else if (scenario.expectedEip() != null && name != null
                            && normalizeName(scenario.expectedEip()).equals(normalizeName(name))
                            && "eip".equalsIgnoreCase(kind)) {
                        sawExpectedEipSample = true;
                    }
                }

                String toolResult;
                if (EVALUATION_TOOLS.contains(toolName)) {
                    toolResult = askTools.executeTool(toolName, arguments);
                    if (SAMPLE_TOOL.equals(toolName)) {
                        printToolDiagnostic("camel_catalog_sample result", toolResult);
                    }
                    if (SAMPLE_TOOL.equals(toolName)) {
                        String sampleName = arguments.getString("name");
                        if (scenario.expectedRecipe() != null
                                && scenario.expectedRecipe().equals(recipeId(sampleName))) {
                            selectedExpectedRecipeReturned = hasRecipeRoute(toolResult)
                                    && toolResult.contains("Recipe ID: `" + scenario.expectedRecipe() + "`");
                        } else if (scenario.expectedEip() != null && sampleName != null
                                && normalizeName(scenario.expectedEip()).equals(normalizeName(sampleName))
                                && "eip".equalsIgnoreCase(arguments.getString("kind"))) {
                            expectedEipSampleReturned = hasNamedSamples(toolResult);
                        } else if (scenario.expectedRecipe() != null && (sampleName == null || sampleName.isBlank())) {
                            sawRecipeIndex = isRecipeIndex(toolResult);
                        }
                    }
                    // Score catalog selection from the actual tool result. Never replace model-authored
                    // validation input with a catalog fixture: camel_validate_source must validate the
                    // exact content supplied by the model.
                    if (SAMPLE_TOOL.equals(toolName)) {
                        if (scenario.expectedRecipe() != null && sawRecipeIndex
                                && isExpectedRecipeResult(toolResult, scenario.expectedRecipe())) {
                            selectedExpectedRecipeAfterIndex = true;
                            selectedExpectedRecipeReturned = hasRecipeRoute(toolResult);
                        } else if (scenario.expectedEip() != null && hasNamedSamples(toolResult)) {
                            expectedEipSampleReturned = true;
                        }
                    }
                } else {
                    JsonObject error = new JsonObject();
                    error.put("error", "This evaluation only runs catalog and validation tools. Do not write files; "
                                       + "call camel_validate_source with the complete route in its content argument.");
                    toolResult = error.toJson();
                }

                if (VALIDATE_TOOL.equals(toolName)) {
                    validationCalls++;
                    Object content = arguments.get("content");
                    if (content instanceof String source && !source.isBlank()) {
                        routeCharacters = source.length();
                        System.out.println("    submitted route (" + source.length() + " chars):\n" + source);
                        String validationDiagnostic = toolResult != null ? toolResult : "null";
                        if (validationDiagnostic.length() > 12000) {
                            validationDiagnostic = validationDiagnostic.substring(0, 12000) + "\n... [truncated]";
                        }
                        System.out.println("    camel_validate_source response:\n" + validationDiagnostic);
                        try {
                            Object parsed = Jsoner.deserialize(toolResult);
                            routeValid = parsed instanceof JsonObject validation
                                    && Boolean.TRUE.equals(validation.get("valid"));
                        } catch (Exception ignored) {
                            routeValid = false;
                        }
                    } else {
                        routeValid = false;
                    }
                }

                JsonObject toolMessage = message("tool", toolResult);
                toolMessage.put("tool_name", toolName);
                if (call.get("id") != null) {
                    toolMessage.put("tool_call_id", call.get("id"));
                }
                history.add(toolMessage);
            }
        }

        String failure = null;
        if (scenario.expectedRecipe() != null && !sawRecipeIndex) {
            failure = "did not request and receive the problem-level recipe index first";
        } else if (scenario.expectedRecipe() != null && !selectedExpectedRecipeAfterIndex) {
            failure = "did not retrieve name=recipe:" + scenario.expectedRecipe() + " after the index";
        } else if (scenario.expectedRecipe() != null && !selectedExpectedRecipeReturned) {
            failure = "the selected recipe tool call did not return a complete route";
        } else if (scenario.expectedEip() != null && !sawExpectedEipSample) {
            failure = "did not request camel_catalog_sample name=" + scenario.expectedEip() + " kind=eip";
        } else if (scenario.expectedEip() != null && !expectedEipSampleReturned) {
            failure = "the named EIP tool call did not return a YAML sample";
        } else if (validationCalls == 0) {
            failure = "did not call camel_validate_source with complete route content";
        } else if (!routeValid) {
            failure = "the last camel_validate_source call did not validate successfully";
        } else if (!finalAnswerReceived) {
            failure = "did not return a final assistant answer after the tool loop";
        }
        return new Outcome(
                failure == null, failure, List.copyOf(toolPath), validationCalls,
                routeValid, routeCharacters, metrics);
    }

    private static boolean isExpectedRecipeResult(String result, String recipeId) {
        return result != null && recipeId != null
                && result.contains("Recipe ID: `" + recipeId + "`")
                && hasRecipeRoute(result);
    }

    /** Extracts the first complete YAML fence from the recipe Markdown returned by camel_catalog_sample. */
    private static String extractRecipeYaml(String result) {
        if (result == null) {
            return null;
        }
        int fence = result.indexOf("```yaml");
        if (fence < 0) {
            return null;
        }
        int start = fence + "```yaml".length();
        while (start < result.length() && (result.charAt(start) == '\r' || result.charAt(start) == '\n')) {
            start++;
        }
        int end = result.indexOf("```", start);
        if (end < 0) {
            return null;
        }
        String yaml = result.substring(start, end).strip();
        return yaml.isEmpty() ? null : yaml + "\n";
    }

    /** Extracts the first YAML sample from the structured named-EIP result. */
    private static String extractNamedSampleYaml(String result) {
        try {
            Object parsed = Jsoner.deserialize(result);
            if (parsed instanceof JsonObject answer && answer.get("samples") instanceof JsonArray samples) {
                for (Object sample : samples) {
                    if (sample instanceof JsonObject item && item.get("yaml") instanceof String yaml
                            && !yaml.isBlank()) {
                        return yaml.strip() + "\n";
                    }
                }
            }
        } catch (Exception ignored) {
            // A malformed/non-JSON catalog result is not a sample.
        }
        return null;
    }

    private static String recipeId(String name) {
        if (name == null || name.isBlank()) {
            return null;
        }
        String value = name.trim();
        return value.startsWith("recipe:") ? value.substring("recipe:".length()) : value;
    }

    private static boolean isRecipeIndex(String result) {
        return result != null && result.contains("# Pattern recipes") && !result.contains("No pattern recipes");
    }

    private static boolean hasRecipeRoute(String result) {
        return result != null && result.contains("```yaml");
    }

    private static boolean hasNamedSamples(String result) {
        try {
            Object parsed = Jsoner.deserialize(result);
            if (parsed instanceof JsonObject answer && answer.get("error") == null
                    && answer.get("samples") instanceof JsonArray samples) {
                return samples.stream().anyMatch(sample -> sample instanceof JsonObject yaml
                        && yaml.get("yaml") instanceof String content && !content.isBlank());
            }
        } catch (Exception ignored) {
            // A named sample currently returns structured JSON; anything else is not a verified sample.
        }
        return false;
    }

    private static void printToolDiagnostic(String label, String value) {
        String diagnostic = value != null ? value : "null";
        if (diagnostic.length() > 12000) {
            diagnostic = diagnostic.substring(0, 12000) + "\n... [truncated]";
        }
        System.out.println("    " + label + ":\n" + diagnostic);
    }

    private static JsonArray wireTools(List<LlmClient.ToolDef> definitions) {
        JsonArray tools = new JsonArray();
        for (LlmClient.ToolDef definition : definitions) {
            JsonObject function = new JsonObject();
            function.put("name", definition.name());
            function.put("description", definition.description());
            function.put("parameters", definition.parameters());
            JsonObject tool = new JsonObject();
            tool.put("type", "function");
            tool.put("function", function);
            tools.add(tool);
        }
        return tools;
    }

    private static Turn request(HttpClient http, String url, String model, JsonArray messages, JsonArray tools)
            throws Exception {
        JsonObject options = new JsonObject();
        options.put("temperature", 0.3);
        options.put("num_ctx", 32768);
        JsonObject request = new JsonObject();
        request.put("model", model);
        request.put("messages", messages);
        request.put("tools", tools);
        request.put("stream", false);
        request.put("think", false);
        request.put("keep_alive", "30m");
        request.put("options", options);

        long start = System.nanoTime();
        HttpResponse<String> response = http.send(
                HttpRequest.newBuilder(URI.create(url + "/api/chat"))
                        .timeout(Duration.ofMinutes(15))
                        .header("Content-Type", "application/json")
                        .POST(HttpRequest.BodyPublishers.ofString(request.toJson(), StandardCharsets.UTF_8))
                        .build(),
                HttpResponse.BodyHandlers.ofString());
        double wall = (System.nanoTime() - start) / 1e9;
        if (response.statusCode() < 200 || response.statusCode() >= 300) {
            throw new IOException("Ollama HTTP " + response.statusCode() + ": " + response.body());
        }
        Object parsed = Jsoner.deserialize(response.body());
        if (!(parsed instanceof JsonObject body)) {
            throw new IOException("Ollama returned a non-object response: " + response.body());
        }
        return new Turn(body, wall);
    }

    private static JsonObject parseArguments(Object value) throws Exception {
        if (value instanceof JsonObject object) {
            return object;
        }
        if (value instanceof String text) {
            Object parsed = Jsoner.deserialize(text);
            if (parsed instanceof JsonObject object) {
                return object;
            }
        }
        throw new IllegalArgumentException("Tool arguments are not a JSON object: " + value);
    }

    private static JsonObject message(String role, String content) {
        JsonObject message = new JsonObject();
        message.put("role", role);
        message.put("content", content);
        return message;
    }

    private static String toolSummary(String name, JsonObject args) {
        if (SAMPLE_TOOL.equals(name)) {
            return name + " name=" + args.getString("name") + " kind=" + args.getString("kind");
        }
        if (VALIDATE_TOOL.equals(name)) {
            Object content = args.get("content");
            int chars = content instanceof String source ? source.length() : 0;
            return name + " file=" + args.getString("file") + " contentChars=" + chars;
        }
        return name + (args.isEmpty() ? "" : " " + args);
    }

    private static String normalizeName(String name) {
        return name.toLowerCase(Locale.ROOT).replaceAll("[^a-z0-9]", "");
    }

    private static String withScheme(String host) {
        return host.contains("://") ? host : "http://" + host;
    }

    private static String stripTrailingSlash(String value) {
        String result = value;
        while (result.endsWith("/")) {
            result = result.substring(0, result.length() - 1);
        }
        return result;
    }

    private static int positiveIntEnv(String name, int defaultValue) {
        String value = System.getenv(name);
        if (value == null || value.isBlank()) {
            return defaultValue;
        }
        int parsed = Integer.parseInt(value.trim());
        if (parsed < 1 || parsed > 10) {
            throw new IllegalArgumentException(name + " must be between 1 and 10, was: " + value);
        }
        return parsed;
    }

    private static double decimalEnv(String name, double defaultValue) {
        String value = System.getenv(name);
        return value == null || value.isBlank() ? defaultValue : Double.parseDouble(value.trim());
    }

    private static long number(JsonObject body, String key) {
        return body.get(key) instanceof Number number ? number.longValue() : 0L;
    }
}
