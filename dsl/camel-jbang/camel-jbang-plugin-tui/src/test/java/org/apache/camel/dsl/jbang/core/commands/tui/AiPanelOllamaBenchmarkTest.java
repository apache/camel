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

import java.io.InputStream;
import java.io.InputStreamReader;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import org.apache.camel.dsl.jbang.core.commands.LlmClient;
import org.apache.camel.util.json.DeserializationException;
import org.apache.camel.util.json.JsonArray;
import org.apache.camel.util.json.JsonObject;
import org.apache.camel.util.json.Jsoner;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

/**
 * Exercises the AI panel's real tool schemas against local Ollama. It runs each tool mode twice: once with the
 * pattern-recipe capability enabled and once with a control adapter that removes recipe discovery/details while
 * preserving named EIP samples. It also loads every pattern recipe from the packaged catalog resource, creates one
 * problem prompt per selected recipe, records the selected recipe ID, extracts generated YAML and validates the route
 * through the same {@code camel_validate_source} registry tool used by the TUI.
 *
 * <p>
 * It is opt-in. Set {@code CAMEL_TUI_OLLAMA_BENCH} to an installed model, for example:
 *
 * <pre>
 * CAMEL_TUI_OLLAMA_BENCH=qwen3.6:35b-a3b ./mvnw -pl dsl/camel-jbang/camel-jbang-plugin-tui -Dtest=AiPanelOllamaBenchmarkTest test
 * </pre>
 *
 * {@code OLLAMA_HOST} overrides the server URL (default {@code http://localhost:11434}). The sampling defaults and
 * maximum tool rounds can be overridden with {@code -Dcamel.tui.ollama.benchmark.*}; recipe indexes default to all
 * catalog recipes, and {@code expectedRecipeCount} can guard against accidentally benchmarking an incomplete catalog.
 * Only Ollama HTTP 500 responses containing {@code prediction aborted, token repeat limit reached} are retried once
 * with fallback sampling options. Results, including tool arguments, selection paths, generated route and validation
 * details, are written to {@code target/ollama-recipe-benchmark-<model>-<timestamp>.json}.
 */
class AiPanelOllamaBenchmarkTest {

    private static final String OLLAMA_BENCHMARK_PROPERTY_PREFIX = "camel.tui.ollama.benchmark.";
    private static final String MAX_TOOL_ROUNDS_PROPERTY = OLLAMA_BENCHMARK_PROPERTY_PREFIX + "maxToolRounds";
    private static final int MAX_TOOL_ROUNDS = positiveIntegerProperty(MAX_TOOL_ROUNDS_PROPERTY, 12);
    private static final String TOOL_MODES_PROPERTY = OLLAMA_BENCHMARK_PROPERTY_PREFIX + "toolModes";
    private static final String RECIPE_CONDITIONS_PROPERTY = OLLAMA_BENCHMARK_PROPERTY_PREFIX + "recipeConditions";
    private static final String CASE_INDEXES_PROPERTY = OLLAMA_BENCHMARK_PROPERTY_PREFIX + "caseIndexes";
    private static final String RECIPE_INDEXES_PROPERTY = OLLAMA_BENCHMARK_PROPERTY_PREFIX + "recipeIndexes";
    private static final String EXPECTED_RECIPE_COUNT_PROPERTY
            = OLLAMA_BENCHMARK_PROPERTY_PREFIX + "expectedRecipeCount";
    private static final String REQUIRE_BASELINE_ROUTE_PROPERTY
            = OLLAMA_BENCHMARK_PROPERTY_PREFIX + "requireBaselineRoute";
    private static final String SAMPLE_TOOL = "camel_catalog_sample";
    private static final String RECIPES_RESOURCE = "org/apache/camel/catalog/patterns/recipes.json";
    private static final String EXPECTED_RECIPE = "file-polling-with-idempotent-repository";
    private static final String TOKEN_REPEAT_LIMIT_ERROR = "prediction aborted, token repeat limit reached";
    private static final String TEMPERATURE_PROPERTY = OLLAMA_BENCHMARK_PROPERTY_PREFIX + "temperature";
    private static final String NUM_CTX_PROPERTY = OLLAMA_BENCHMARK_PROPERTY_PREFIX + "numCtx";
    private static final String RETRY_TEMPERATURE_PROPERTY = OLLAMA_BENCHMARK_PROPERTY_PREFIX + "retry.temperature";
    private static final String REPEAT_PENALTY_PROPERTY = OLLAMA_BENCHMARK_PROPERTY_PREFIX + "retry.repeatPenalty";
    private static final String REPEAT_LAST_N_PROPERTY = OLLAMA_BENCHMARK_PROPERTY_PREFIX + "retry.repeatLastN";
    private static final double DEFAULT_TEMPERATURE = 0.3;
    private static final int DEFAULT_NUM_CTX = 32768;
    private static final double DEFAULT_RETRY_TEMPERATURE = 0.65;
    private static final double DEFAULT_REPEAT_PENALTY = 1.15;
    private static final int DEFAULT_REPEAT_LAST_N = 256;
    private static final Pattern YAML_FENCE = Pattern.compile("(?is)```(?:yaml|yml)\\s*\\R(.*?)```");
    private static final String[] QUESTIONS = {
            "[Monitoring timer-log (PID 74824)]\nwhat model is this",
            "[Monitoring timer-log (PID 74824)]\nwhat routes are running?",
            "[Monitoring kafka-demo (PID 80011)]\nany errors?",
            "I need a Camel route that polls an inbox for JSON invoices, ignores files already processed, validates the amount, and moves failed files aside. Recommend the best integration pattern for this problem. Give me a complete YAML route in one fenced yaml block and validate that exact route. Do not write files or start an integration.",
            "Show me the YAML DSL sample and explain where it belongs for the idempotentConsumer EIP." };

    private static final String[] LABELS = {
            "1st (cold prefix)", "2nd (warm prefix)", "3rd (switched integr.)", "problem-level recipe", "named EIP sample" };
    private static final String[] EXPECTED_SELECTION = { null, null, null, "problem-recipe", "named-eip" };

    record OllamaReply(JsonObject body, boolean repeatLimitRetried) {
    }

    record RecipeCase(String id, String name, String problem) {
    }

    record Sample(
            String label, String expectedRecipeId, long promptTokens, double promptEvalSeconds, double loadSeconds,
            long genTokens, double genSeconds, double wallSeconds, int repeatLimitRetries,
            List<String> toolCalls, List<String> samplePath, boolean selectionMatched,
            boolean expectedRecipeFound, boolean recipeLookupFirst,
            String routeValidation, String validationDetail, String generatedRoute, String answer,
            List<JsonObject> validationAttempts, boolean finalYamlPresent) {

        @Override
        public String toString() {
            String path = samplePath.isEmpty() ? "none" : String.join(" -> ", samplePath);
            String validation = routeValidation != null ? routeValidation : "not-requested";
            return String.format(Locale.ROOT,
                    "  %-24s prompt=%5d tok prompt_eval=%5.1fs (%5.0f tok/s) load=%4.1fs gen=%3d tok in %4.1fs wall=%5.1fs retries=%d selection=[%s] matched=%s recipeFound=%s recipeFirst=%s route=%s tools=%d validations=%d finalYaml=%s",
                    label, promptTokens, promptEvalSeconds, promptTokens / Math.max(promptEvalSeconds, 0.001),
                    loadSeconds, genTokens, genSeconds, wallSeconds, repeatLimitRetries, path, selectionMatched,
                    expectedRecipeFound, recipeLookupFirst, validation, toolCalls.size(), validationAttempts.size(),
                    finalYamlPresent);
        }

        JsonObject toJson() {
            JsonObject json = new JsonObject();
            json.put("label", label);
            if (expectedRecipeId != null) {
                json.put("expectedRecipeId", expectedRecipeId);
            }
            json.put("promptTokens", promptTokens);
            json.put("promptEvalSeconds", promptEvalSeconds);
            json.put("loadSeconds", loadSeconds);
            json.put("generationTokens", genTokens);
            json.put("generationSeconds", genSeconds);
            json.put("wallSeconds", wallSeconds);
            json.put("repeatLimitRetries", repeatLimitRetries);
            json.put("toolCalls", new JsonArray(toolCalls));
            json.put("sampleSelectionPath", new JsonArray(samplePath));
            json.put("selectionMatched", selectionMatched);
            json.put("expectedRecipeFound", expectedRecipeFound);
            json.put("recipeLookupFirst", recipeLookupFirst);
            if (routeValidation != null) {
                json.put("routeValidation", routeValidation);
                json.put("validationDetail", validationDetail);
                json.put("generatedRoute", generatedRoute);
            }
            json.put("validationAttempts", new JsonArray(validationAttempts));
            json.put("finalYamlPresent", finalYamlPresent);
            json.put("answer", answer);
            return json;
        }
    }

    @Test
    void onlyRetriesTheSpecificOllamaTokenRepeatLimitError() {
        assertTrue(isTokenRepeatLimitFailure(500, "{\"error\":\"prediction aborted, token repeat limit reached\"}"));
        assertFalse(isTokenRepeatLimitFailure(500, "{\"error\":\"model not found\"}"));
        assertFalse(isTokenRepeatLimitFailure(400, "{\"error\":\"prediction aborted, token repeat limit reached\"}"));
        assertFalse(isTokenRepeatLimitFailure(500, null));
    }

    @Test
    void acceptsExpectedRecipeFoundThroughNamedSampleHint() {
        List<String> path = List.of(
                "named-eip-sample:dedup",
                "recipe-detail:idempotent-consumer",
                "named-eip-sample:retry dead-letter",
                "named-eip-sample:retry",
                "recipe-detail:" + EXPECTED_RECIPE);
        assertTrue(matchesExpectedSelection("problem-recipe", path));
        assertTrue(containsRecipeDetail(EXPECTED_RECIPE, path));
        assertFalse(isRecipeLookupFirst(path));
    }

    @Test
    void matchesAnyCatalogRecipeByExactId() {
        assertTrue(matchesExpectedSelection(
                "recipe:transactional-outbox", List.of("recipe-index", "recipe-detail:transactional-outbox")));
        assertFalse(matchesExpectedSelection(
                "recipe:transactional-outbox", List.of("recipe-detail:saga-coordination-with-compensation")));
    }

    @Test
    void treatsBaselineSelectionAsInconclusiveWhenOllamaFailsBeforeNamedSample() {
        Sample sample = new Sample(
                "recipes-disabled/test", null, 0, 0, 0, 0, 0, 0, 0,
                List.of(), List.of("recipe-index-unavailable",
                        "recipe-detail-unavailable:error-handling-dead-letter-redelivery"),
                false, false, false, "ollama-error", "token repeat limit reached",
                null, "", List.of(), false);

        assertTrue(isInconclusiveBaselineSelection("problem-baseline", sample));
        assertFalse(isInconclusiveBaselineSelection("problem-recipe", sample));
    }

    @Test
    void doesNotTreatCompletedBaselineSelectionAsInconclusive() {
        Sample sample = new Sample(
                "recipes-disabled/test", null, 0, 0, 0, 0, 0, 0, 0,
                List.of(), List.of("recipe-index-unavailable", "named-eip-sample:errorHandler"),
                false, false, false, "ollama-error", "token repeat limit reached",
                null, "", List.of(), false);

        assertFalse(isInconclusiveBaselineSelection("problem-baseline", sample));
    }

    @Test
    void loadsAllRecipesFromTheCatalogResource() throws Exception {
        List<RecipeCase> recipes = loadRecipes();
        assertFalse(recipes.isEmpty(), "The pattern recipe catalog must contain at least one recipe");
        assertTrue(recipes.stream().map(RecipeCase::id).distinct().count() == recipes.size(),
                "Pattern recipe IDs must be unique");
    }

    @Test
    void recordsWhetherTheFirstSampleSelectionIsARecipeLookup() {
        assertTrue(isRecipeLookupFirst(List.of("recipe-index", "recipe-detail:" + EXPECTED_RECIPE)));
        assertTrue(isRecipeLookupFirst(List.of("recipe-detail:" + EXPECTED_RECIPE)));
        assertFalse(isRecipeLookupFirst(List.of("named-eip-sample:dedup", "recipe-detail:" + EXPECTED_RECIPE)));
        assertFalse(isRecipeLookupFirst(List.of("recipe-index-unavailable")));
    }

    @Test
    void disabledRecipeAdapterBlocksRecipeAccessButKeepsNamedSamples() throws Exception {
        TuiToolRegistry registry = new TuiToolRegistry(null);
        List<String> recipeIds = List.of(EXPECTED_RECIPE);

        JsonObject index = object(Jsoner.deserialize(
                executeBenchmarkTool(registry, SAMPLE_TOOL, Map.of(), false, recipeIds)));
        assertTrue(index.getString("error").contains("disabled"));

        JsonObject prefixedDetail = object(Jsoner.deserialize(
                executeBenchmarkTool(registry, SAMPLE_TOOL,
                        Map.of("name", "recipe:" + EXPECTED_RECIPE), false, recipeIds)));
        assertTrue(prefixedDetail.getString("error").contains("disabled"));

        JsonObject exactDetail = object(Jsoner.deserialize(
                executeBenchmarkTool(registry, SAMPLE_TOOL,
                        Map.of("name", EXPECTED_RECIPE), false, recipeIds)));
        assertTrue(exactDetail.getString("error").contains("disabled"));

        JsonObject namedSample = object(Jsoner.deserialize(
                executeBenchmarkTool(registry, SAMPLE_TOOL,
                        Map.of("name", "idempotentConsumer", "kind", "eip", "limit", 1),
                        false, recipeIds)));
        assertTrue(namedSample.get("samples") instanceof JsonArray);
        assertFalse(namedSample.containsKey("recipeAvailable"));
        assertFalse(namedSample.containsKey("recipeHint"));
    }

    @Test
    void blockedRecipeLookupsDoNotCountAsAvailableRecipeSelections() {
        List<String> path = List.of(
                "recipe-index-unavailable",
                "recipe-detail-unavailable:" + EXPECTED_RECIPE,
                "named-eip-sample:file");

        assertTrue(matchesExpectedSelection("problem-baseline", path));
        assertFalse(isRecipeLookupFirst(path));
        assertFalse(containsRecipeDetail(EXPECTED_RECIPE, path));

        assertFalse(matchesExpectedSelection("problem-baseline",
                List.of("recipe-index-unavailable",
                        "recipe-detail-unavailable:" + EXPECTED_RECIPE)));
    }

    @Test
    void benchmarkRealPromptAgainstLocalOllama() throws Exception {
        String model = System.getenv("CAMEL_TUI_OLLAMA_BENCH");
        assumeTrue(model != null && !model.isBlank(), "set CAMEL_TUI_OLLAMA_BENCH=<model> to run the benchmark");
        String host = System.getenv("OLLAMA_HOST");
        String url = host != null && !host.isBlank() ? host : "http://localhost:11434";
        if (!url.startsWith("http")) {
            url = "http://" + url;
        }
        while (url.endsWith("/")) {
            url = url.substring(0, url.length() - 1);
        }
        HttpClient http = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(10)).build();

        JsonArray reportModes = new JsonArray();
        List<String> failures = new ArrayList<>();
        List<String> modes = selectedToolModes();
        List<Boolean> recipeConditions = selectedRecipeConditions();
        List<Integer> caseIndexes = selectedCaseIndexes();
        List<RecipeCase> recipes = loadRecipes();
        int expectedRecipeCount = nonNegativeIntegerProperty(EXPECTED_RECIPE_COUNT_PROPERTY, 0);
        if (expectedRecipeCount > 0 && recipes.size() != expectedRecipeCount) {
            throw new IllegalStateException(
                    "Expected " + expectedRecipeCount + " pattern recipes but found "
                                            + recipes.size() + " in " + RECIPES_RESOURCE
                                            + ". Update the catalog resource before running the full benchmark.");
        }
        List<String> recipeIds = recipes.stream().map(RecipeCase::id).toList();
        List<Integer> recipeIndexes = selectedRecipeIndexes(recipes.size());
        boolean requireBaselineRoute = booleanProperty(REQUIRE_BASELINE_ROUTE_PROPERTY, false);
        System.out.println("AI panel benchmark against " + url + " with " + model);
        System.out.println("Loaded " + recipes.size() + " pattern recipes from " + RECIPES_RESOURCE);
        System.out.println("Selected modes=" + modes + ", recipeConditions=" + recipeConditions
                           + ", caseIndexes=" + caseIndexes + ", recipeIndexes=" + recipeIndexes
                           + ", maxToolRounds=" + MAX_TOOL_ROUNDS);
        for (String mode : modes) {
            for (boolean recipesEnabled : recipeConditions) {
                AiPanel panel = new AiPanel();
                panel.setToolRegistryForTesting(new TuiToolRegistry(null));
                panel.setToolModeForTesting(mode);
                String system = panel.systemPromptForTesting();
                JsonArray tools = wireTools(panel.toolDefinitionsForTesting());
                if (!recipesEnabled) {
                    disableRecipeCapability(tools);
                    system += "\nCONTROL CONDITION: pattern recipes are unavailable in this run. Do not request "
                              + "the recipe index or a recipe ID. For a problem, identify the relevant building block "
                              + "with camel_catalog_find and request a named camel_catalog_sample. Validate the complete "
                              + "route before answering.";
                }
                String condition = recipesEnabled ? "recipes-enabled" : "recipes-disabled";
                System.out.println("== " + mode + " / " + condition + ": " + tools.size() + " tools ==");

                JsonObject modeReport = new JsonObject();
                modeReport.put("toolMode", mode);
                modeReport.put("recipesEnabled", recipesEnabled);
                JsonArray cases = new JsonArray();
                for (int i = 0; i < QUESTIONS.length; i++) {
                    if (!caseIndexes.contains(i)) {
                        continue;
                    }
                    String expected = "problem-recipe".equals(EXPECTED_SELECTION[i])
                            ? (recipesEnabled ? "problem-recipe" : "problem-baseline")
                            : EXPECTED_SELECTION[i];
                    String label = condition + "/" + LABELS[i];
                    Sample sample = chat(http, url, model, system, tools, QUESTIONS[i], label, expected,
                            recipesEnabled, recipeIds);
                    System.out.println(sample);
                    cases.add(sample.toJson());
                    if (expected != null && !sample.selectionMatched()) {
                        if (isInconclusiveBaselineSelection(expected, sample)) {
                            System.out.println("[INCONCLUSIVE CONTROL METRIC] " + mode + "/" + label
                                               + ": Ollama failed before selecting a named EIP sample; "
                                               + "baseline selection was not evaluated");
                        } else {
                            failures.add(mode + "/" + label + ": expected " + expected
                                         + " but observed " + sample.samplePath());
                        }
                    }
                    if (("problem-recipe".equals(expected) || "problem-baseline".equals(expected))
                            && !"valid".equals(sample.routeValidation())) {
                        String detail = mode + "/" + label + ": generated route validation was "
                                        + sample.routeValidation() + " (" + sample.validationDetail() + ")";
                        if ("problem-baseline".equals(expected) && !requireBaselineRoute) {
                            System.out.println("[CONTROL METRIC] " + detail);
                        } else {
                            failures.add(detail);
                        }
                    }
                }

                for (int recipeIndex : recipeIndexes) {
                    RecipeCase recipe = recipes.get(recipeIndex);
                    String expected = recipesEnabled ? "recipe:" + recipe.id() : "problem-baseline";
                    String label = condition + "/recipe-" + recipe.id();
                    String question = recipeQuestion(recipe);
                    // Recipe cases only need catalog lookup and final YAML validation.
                    // Keeping unrelated tool schemas out of this request reduces Ollama prompt pressure.
                    Sample sample = chat(http, url, model, system, recipeTools(tools), question, label, expected,
                            recipesEnabled, recipeIds);
                    System.out.println(sample);
                    cases.add(sample.toJson());
                    if (!sample.selectionMatched()) {
                        if (isInconclusiveBaselineSelection(expected, sample)) {
                            System.out.println("[INCONCLUSIVE CONTROL METRIC] " + mode + "/" + label
                                               + ": Ollama failed before selecting a named EIP sample; "
                                               + "baseline selection was not evaluated");
                        } else {
                            failures.add(mode + "/" + label + ": expected " + expected
                                         + " but observed " + sample.samplePath());
                        }
                    }
                    if (!"valid".equals(sample.routeValidation())) {
                        String detail = mode + "/" + label + ": generated route validation was "
                                        + sample.routeValidation() + " (" + sample.validationDetail() + ")";
                        if (!recipesEnabled && !requireBaselineRoute) {
                            System.out.println("[CONTROL METRIC] " + detail);
                        } else {
                            failures.add(detail);
                        }
                    }
                }
                modeReport.put("cases", cases);
                modeReport.put("recipeCaseCount", recipeIndexes.size());
                reportModes.add(modeReport);
            }
        }

        JsonObject report = new JsonObject();
        report.put("model", model);
        report.put("ollamaHost", url);
        report.put("timestamp", Instant.now().toString());
        report.put("maxToolRounds", MAX_TOOL_ROUNDS);
        report.put("selectedToolModes", new JsonArray(modes));
        report.put("selectedRecipeConditions", new JsonArray(
                recipeConditions.stream().map(value -> value ? "enabled" : "disabled").toList()));
        report.put("selectedCaseIndexes", new JsonArray(caseIndexes));
        report.put("catalogRecipeCount", recipes.size());
        report.put("expectedRecipeCount", expectedRecipeCount);
        report.put("catalogRecipeIds", new JsonArray(recipeIds));
        report.put("selectedRecipeIndexes", new JsonArray(recipeIndexes));
        report.put("selectedRecipeIds", new JsonArray(
                recipeIndexes.stream().map(recipes::get)
                        .map(RecipeCase::id).toList()));
        report.put("requireBaselineRoute", requireBaselineRoute);
        report.put("modes", reportModes);
        report.put("acceptanceFailures", new JsonArray(failures));
        Path target = Path.of("target");
        Files.createDirectories(target);
        String safeModel = model.replaceAll("[^A-Za-z0-9._-]", "-");
        String stamp = Instant.now().toString().replaceAll("[^0-9A-Za-z]", "-");
        Path reportFile = target.resolve("ollama-recipe-benchmark-" + safeModel + "-" + stamp + ".json");
        Files.writeString(reportFile, report.toJson(), StandardCharsets.UTF_8);
        System.out.println("Detailed benchmark report: " + reportFile.toAbsolutePath());
        assertTrue(failures.isEmpty(), "Local-model benchmark acceptance failures; see " + reportFile + ": " + failures);
    }

    private static List<RecipeCase> loadRecipes() throws Exception {
        ClassLoader classLoader = AiPanelOllamaBenchmarkTest.class.getClassLoader();
        try (InputStream input = classLoader.getResourceAsStream(RECIPES_RESOURCE)) {
            if (input == null) {
                throw new IllegalStateException(
                        "Cannot find pattern recipe resource on the test classpath: "
                                                + RECIPES_RESOURCE);
            }
            Object parsed = Jsoner.deserialize(new InputStreamReader(input, StandardCharsets.UTF_8));
            JsonObject root = object(parsed);
            JsonArray entries = root != null ? (JsonArray) root.get("recipes") : null;
            if (entries == null) {
                throw new IllegalStateException("Pattern recipe resource has no 'recipes' array: " + RECIPES_RESOURCE);
            }
            List<RecipeCase> recipes = new ArrayList<>();
            for (Object value : entries) {
                JsonObject recipe = object(value);
                if (recipe == null) {
                    throw new IllegalStateException("Invalid recipe entry in " + RECIPES_RESOURCE + ": " + value);
                }
                String id = recipe.getString("id");
                String name = recipe.getString("name");
                String problem = recipe.getString("problem");
                if (id == null || id.isBlank() || name == null || name.isBlank()
                        || problem == null || problem.isBlank()) {
                    throw new IllegalStateException(
                            "Recipe entry must have non-blank id, name and problem: "
                                                    + recipe.toJson());
                }
                if (recipes.stream().anyMatch(existing -> existing.id().equalsIgnoreCase(id))) {
                    throw new IllegalStateException("Duplicate recipe ID in " + RECIPES_RESOURCE + ": " + id);
                }
                recipes.add(new RecipeCase(id, name, problem));
            }
            if (recipes.isEmpty()) {
                throw new IllegalStateException("Pattern recipe resource contains no recipes: " + RECIPES_RESOURCE);
            }
            return List.copyOf(recipes);
        }
    }

    private static String recipeQuestion(RecipeCase recipe) {
        return "Generate a complete Apache Camel YAML integration for this requirement:\n"
               + recipe.problem()
               + "\nCATALOG WORKFLOW (do this before generating YAML): first call "
               + "camel_catalog_sample without a name to inspect the pattern-recipe index. "
               + "Then call camel_catalog_sample with name=recipe:" + recipe.id()
               + " to retrieve the full recipe as Markdown. Do not call named EIP or component samples. "
               + "Use the retrieved recipe as the primary design and preserve its important behavior, "
               + "constraints, recommended options, pitfalls, and required supporting configuration. "
               + "\n\nCOMPLETE YAML OUTPUT CONTRACT: produce the complete Camel YAML document required by "
               + "the recipe. Include all required route definitions and any supporting Camel YAML "
               + "declarations needed by that recipe, including beans, onException, error handlers, "
               + "route configurations, interceptors, or other supported top-level DSL sections when "
               + "they are genuinely required. Do not omit or strip required declarations merely to "
               + "force a route-only document. Do not add unrelated deployment or application "
               + "configuration, and do not add an outer camel:, main:, or routes: wrapper unless "
               + "the selected Camel YAML DSL explicitly requires it. "
               + "\n\nVALIDATION AND FINAL DELIVERY: call camel_validate_source with "
               + "file=recipe-benchmark.camel.yaml and content containing the exact complete YAML "
               + "document you generated. If validation returns valid=false, correct the document "
               + "and validate the corrected complete document. Only after the validator explicitly "
               + "returns valid=true, return exactly one fenced yaml block containing that same "
               + "complete validated YAML, without changing, regenerating, or summarizing its contents. "
               + "Do not claim runtime execution; source validation is not an integration run. "
               + "Do not write files or start an integration.";
    }

    private static List<String> csvProperty(String propertyName, List<String> defaults) {
        String configured = System.getProperty(propertyName);
        if (configured == null || configured.isBlank()) {
            return defaults;
        }
        List<String> values = new ArrayList<>();
        for (String part : configured.split(",")) {
            String value = part.trim();
            if (value.isEmpty()) {
                throw new IllegalArgumentException("System property " + propertyName + " contains an empty value");
            }
            if (!values.contains(value)) {
                values.add(value);
            }
        }
        if (values.isEmpty()) {
            throw new IllegalArgumentException("System property " + propertyName + " must not be empty");
        }
        return List.copyOf(values);
    }

    private static List<String> selectedToolModes() {
        List<String> values = csvProperty(TOOL_MODES_PROPERTY,
                List.of(AiPanel.TOOL_MODE_FULL, AiPanel.TOOL_MODE_CORE));
        for (String value : values) {
            if (!AiPanel.TOOL_MODE_FULL.equals(value) && !AiPanel.TOOL_MODE_CORE.equals(value)) {
                throw new IllegalArgumentException("Unsupported tool mode in " + TOOL_MODES_PROPERTY + ": " + value);
            }
        }
        return values;
    }

    private static List<Boolean> selectedRecipeConditions() {
        List<String> values = csvProperty(RECIPE_CONDITIONS_PROPERTY, List.of("enabled", "disabled"));
        List<Boolean> selected = new ArrayList<>();
        for (String value : values) {
            if ("enabled".equalsIgnoreCase(value)) {
                selected.add(true);
            } else if ("disabled".equalsIgnoreCase(value)) {
                selected.add(false);
            } else {
                throw new IllegalArgumentException(
                        "Expected enabled or disabled in "
                                                   + RECIPE_CONDITIONS_PROPERTY + ", got: " + value);
            }
        }
        return List.copyOf(selected);
    }

    private static List<Integer> selectedCaseIndexes() {
        String configured = System.getProperty(CASE_INDEXES_PROPERTY);
        if (configured != null && "none".equalsIgnoreCase(configured.trim())) {
            return List.of();
        }
        List<String> values = csvProperty(CASE_INDEXES_PROPERTY, List.of("0", "1", "2", "3", "4"));
        List<Integer> selected = new ArrayList<>();
        for (String value : values) {
            try {
                int index = Integer.parseInt(value);
                if (index < 0 || index >= QUESTIONS.length) {
                    throw new IllegalArgumentException(
                            "Case index must be between 0 and "
                                                       + (QUESTIONS.length - 1) + ": " + index);
                }
                if (!selected.contains(index)) {
                    selected.add(index);
                }
            } catch (NumberFormatException e) {
                throw new IllegalArgumentException("Invalid case index in " + CASE_INDEXES_PROPERTY + ": " + value, e);
            }
        }
        return List.copyOf(selected);
    }

    /** Selects recipe indexes from the catalog; defaults to every recipe. */
    private static List<Integer> selectedRecipeIndexes(int recipeCount) {
        String configured = System.getProperty(RECIPE_INDEXES_PROPERTY);
        if (configured == null || configured.isBlank() || "all".equalsIgnoreCase(configured.trim())) {
            List<Integer> all = new ArrayList<>();
            for (int i = 0; i < recipeCount; i++) {
                all.add(i);
            }
            return List.copyOf(all);
        }
        if ("none".equalsIgnoreCase(configured.trim())) {
            return List.of();
        }
        List<String> values = csvProperty(RECIPE_INDEXES_PROPERTY, List.of());
        List<Integer> selected = new ArrayList<>();
        for (String value : values) {
            try {
                int index = Integer.parseInt(value);
                if (index < 0 || index >= recipeCount) {
                    throw new IllegalArgumentException(
                            "Recipe index must be between 0 and "
                                                       + (recipeCount - 1) + ": " + index);
                }
                if (!selected.contains(index)) {
                    selected.add(index);
                }
            } catch (NumberFormatException e) {
                throw new IllegalArgumentException(
                        "Invalid recipe index in " + RECIPE_INDEXES_PROPERTY + ": " + value, e);
            }
        }
        return List.copyOf(selected);
    }

    private static boolean booleanProperty(String propertyName, boolean defaultValue) {
        String configured = System.getProperty(propertyName);
        if (configured == null || configured.isBlank()) {
            return defaultValue;
        }
        if ("true".equalsIgnoreCase(configured.trim())) {
            return true;
        }
        if ("false".equalsIgnoreCase(configured.trim())) {
            return false;
        }
        throw new IllegalArgumentException("System property " + propertyName + " must be true or false: " + configured);
    }

    /**
     * Keeps only the catalog and validation schemas for per-recipe benchmark cases. The benchmark executes tools
     * through the full registry; this only narrows the model-visible tool list to what this case needs.
     */
    private static JsonArray recipeTools(JsonArray tools) {
        JsonArray selected = new JsonArray();
        for (Object value : tools) {
            JsonObject tool = object(value);
            JsonObject function = tool != null ? object(tool.get("function")) : null;
            String name = function != null ? function.getString("name") : null;
            if (SAMPLE_TOOL.equals(name) || TuiToolRegistry.VALIDATE_TOOL.equals(name)) {
                selected.add(value);
            }
        }
        if (selected.isEmpty()) {
            throw new IllegalStateException("Recipe benchmark requires camel_catalog_sample");
        }
        return selected;
    }

    private static JsonArray wireTools(List<LlmClient.ToolDef> defs) throws Exception {
        JsonArray tools = new JsonArray();
        for (LlmClient.ToolDef def : defs) {
            JsonObject function = new JsonObject();
            function.put("name", def.name());
            function.put("description", def.description());
            function.put("parameters", Jsoner.deserialize(def.parameters().toJson()));
            JsonObject tool = new JsonObject();
            tool.put("type", "function");
            tool.put("function", function);
            tools.add(tool);
        }
        return tools;
    }

    /** Removes recipe guidance from the model-visible schema for the no-recipes control run. */
    private static void disableRecipeCapability(JsonArray tools) {
        for (Object value : tools) {
            JsonObject tool = object(value);
            JsonObject function = tool != null ? object(tool.get("function")) : null;
            if (function == null || !SAMPLE_TOOL.equals(function.getString("name"))) {
                continue;
            }
            function.put("description", "A validated YAML sample for one named Camel building block "
                                        + "(EIP, component, data format or language), including where it goes in a route. "
                                        + "This control condition has no problem-level recipe catalog.");
            JsonObject parameters = object(function.get("parameters"));
            JsonObject properties = parameters != null ? object(parameters.get("properties")) : null;
            JsonObject name = properties != null ? object(properties.get("name")) : null;
            if (name != null) {
                name.put("description", "Name of the EIP, component, data format or language to sample.");
            }
        }
    }

    /**
     * Emulates the pre-recipe sample tool in the benchmark control condition: named samples remain available, while
     * recipe index/details and recipe hints are withheld from the model.
     */
    private static String executeBenchmarkTool(
            TuiToolRegistry registry, String toolName, Map<String, Object> args, boolean recipesEnabled,
            List<String> recipeIds)
            throws Exception {
        if (recipesEnabled || !SAMPLE_TOOL.equals(toolName)) {
            return registry.execute(toolName, args);
        }

        String requestedName = args.get("name") instanceof String value ? value.trim() : "";
        if (requestedName.isEmpty()) {
            JsonObject error = new JsonObject();
            error.put("error", "The recipe catalog is disabled in this control run. "
                               + "Request a named EIP, component, data format or language sample.");
            return error.toJson();
        }
        if (requestedName.toLowerCase(Locale.ROOT).startsWith("recipe:")
                || recipeIds.stream().anyMatch(id -> id.equalsIgnoreCase(requestedName))) {
            JsonObject error = new JsonObject();
            error.put("error", "Problem-level recipes are disabled in this control run. "
                               + "Request a named building-block sample instead.");
            return error.toJson();
        }

        String result = registry.execute(toolName, args);
        Object parsed = Jsoner.deserialize(result);
        if (parsed instanceof JsonObject sample) {
            sample.remove("recipeAvailable");
            sample.remove("recipeHint");
            return sample.toJson();
        }
        return result;
    }

    private static Sample chat(
            HttpClient http, String url, String model, String system, JsonArray tools,
            String question, String label, String expectedSelection, boolean recipesEnabled, List<String> recipeIds)
            throws Exception {
        JsonArray messages = new JsonArray();
        messages.add(message("system", system));
        messages.add(message("user", question));
        TuiToolRegistry registry = new TuiToolRegistry(null);
        List<String> toolCalls = new ArrayList<>();
        List<JsonObject> validationAttempts = new ArrayList<>();
        List<String> samplePath = new ArrayList<>();
        String answer = "";
        long promptTokens = 0;
        long genTokens = 0;
        double promptEvalSeconds = 0;
        double loadSeconds = 0;
        double genSeconds = 0;
        int repeatLimitRetries = 0;
        String ollamaError = null;
        long started = System.nanoTime();

        for (int round = 0; round < MAX_TOOL_ROUNDS; round++) {
            OllamaReply reply;
            try {
                reply = send(http, url, model, messages, tools);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                throw e;
            } catch (Exception e) {
                ollamaError = e.getMessage() != null ? e.getMessage() : e.getClass().getSimpleName();
                System.out.println("[OLLAMA ERROR] " + label + " round " + (round + 1) + ": " + ollamaError);
                break;
            }
            JsonObject body = reply.body();
            if (reply.repeatLimitRetried()) {
                repeatLimitRetries++;
            }
            promptTokens += number(body, "prompt_eval_count");
            genTokens += number(body, "eval_count");
            promptEvalSeconds += number(body, "prompt_eval_duration") / 1e9;
            loadSeconds += number(body, "load_duration") / 1e9;
            genSeconds += number(body, "eval_duration") / 1e9;
            JsonObject responseMessage = object(body.get("message"));
            if (responseMessage == null) {
                throw new IllegalStateException("Ollama response has no message: " + body.toJson());
            }
            JsonArray calls = responseMessage.get("tool_calls") instanceof JsonArray array ? array : null;
            if (calls == null || calls.isEmpty()) {
                Object content = responseMessage.get("content");
                answer = content != null ? String.valueOf(content) : "";
                break;
            }

            // Keep Ollama's assistant tool_calls message in the conversation before the tool replies.
            messages.add(responseMessage);
            for (Object callValue : calls) {
                JsonObject call = object(callValue);
                JsonObject function = call != null ? object(call.get("function")) : null;
                String toolName = function != null && function.get("name") != null
                        ? String.valueOf(function.get("name")) : "";
                Map<String, Object> args = arguments(function != null ? function.get("arguments") : null);
                toolCalls.add(toolName + " " + Jsoner.serialize(args));
                if (SAMPLE_TOOL.equals(toolName)) {
                    String requestedName = args.get("name") != null ? String.valueOf(args.get("name")).trim() : "";
                    if (requestedName.isEmpty()) {
                        samplePath.add(recipesEnabled ? "recipe-index" : "recipe-index-unavailable");
                    } else if (requestedName.toLowerCase(Locale.ROOT).startsWith("recipe:")
                            || recipeIds.stream().anyMatch(id -> id.equalsIgnoreCase(requestedName))) {
                        String id = requestedName.toLowerCase(Locale.ROOT).startsWith("recipe:")
                                ? requestedName.substring("recipe:".length()) : requestedName;
                        samplePath.add(recipesEnabled
                                ? "recipe-detail:" + id
                                : "recipe-detail-unavailable:" + id);
                    } else {
                        samplePath.add("named-eip-sample:" + requestedName);
                    }
                }

                String toolResult;
                try {
                    toolResult = executeBenchmarkTool(registry, toolName, args, recipesEnabled, recipeIds);
                } catch (Exception e) {
                    JsonObject error = new JsonObject();
                    error.put("error", e.getMessage() != null ? e.getMessage() : e.getClass().getSimpleName());
                    toolResult = error.toJson();
                }
                if (TuiToolRegistry.VALIDATE_TOOL.equals(toolName)) {
                    JsonObject attempt = new JsonObject();
                    attempt.put("arguments", Jsoner.serialize(args));
                    attempt.put("response", toolResult);
                    Object inlineContent = args.get("content");
                    if (inlineContent == null) {
                        inlineContent = args.get("source");
                    }
                    boolean contentSubmitted = inlineContent instanceof String text && !text.isBlank();
                    attempt.put("contentSubmitted", contentSubmitted);
                    try {
                        JsonObject validationResult = object(Jsoner.deserialize(toolResult));
                        if (validationResult != null && validationResult.get("valid") instanceof Boolean valid) {
                            attempt.put("status", valid ? "valid" : "invalid");
                            attempt.put("valid", valid);
                        } else {
                            attempt.put("status", "unknown");
                        }
                    } catch (Exception e) {
                        attempt.put("status", "error");
                        attempt.put("parseError", e.getMessage());
                    }
                    validationAttempts.add(attempt);
                }
                JsonObject toolMessage = new JsonObject();
                toolMessage.put("role", "tool");
                toolMessage.put("content", toolResult);
                toolMessage.put("tool_name", toolName);
                messages.add(toolMessage);
            }
        }
        double wallSeconds = (System.nanoTime() - started) / 1e9;
        String expectedRecipeId = expectedRecipeId(expectedSelection);
        boolean expectedRecipeFound = expectedRecipeId != null && containsRecipeDetail(expectedRecipeId, samplePath);
        boolean recipeLookupFirst = isRecipeLookupFirst(samplePath);
        boolean selectionMatched = matchesExpectedSelection(expectedSelection, samplePath);
        String route = null;
        String routeValidation = null;
        String validationDetail = null;
        if (ollamaError != null) {
            routeValidation = "ollama-error";
            validationDetail = ollamaError;
        } else if (isRouteGenerationCase(expectedSelection)) {
            route = extractYaml(answer);
            if (route == null || route.isBlank()) {
                JsonObject lastInlineValidation = null;
                for (JsonObject attempt : validationAttempts) {
                    if (Boolean.TRUE.equals(attempt.get("contentSubmitted"))) {
                        lastInlineValidation = attempt;
                    }
                }
                if (lastInlineValidation == null) {
                    routeValidation = "not-generated";
                    validationDetail = "The model did not return a fenced yaml/yml block or submit inline YAML "
                                       + "to camel_validate_source";
                } else if (Boolean.TRUE.equals(lastInlineValidation.get("valid"))) {
                    routeValidation = "answer-format-missing";
                    validationDetail = "The latest inline YAML submitted to camel_validate_source returned valid=true, "
                                       + "but the final answer did not contain a fenced yaml/yml block";
                } else if (Boolean.FALSE.equals(lastInlineValidation.get("valid"))) {
                    routeValidation = "candidate-invalid";
                    validationDetail = "The latest inline YAML submitted to camel_validate_source returned valid=false: "
                                       + lastInlineValidation.get("response");
                } else {
                    routeValidation = "validation-unconfirmed";
                    validationDetail = "Inline YAML was submitted to camel_validate_source, but its response did not "
                                       + "confirm valid=true: " + lastInlineValidation.get("response");
                }
            } else {
                try {
                    String result = registry.execute(TuiToolRegistry.VALIDATE_TOOL,
                            Map.of("file", "recipe-benchmark.camel.yaml", "content", route));
                    JsonObject validation = object(Jsoner.deserialize(result));
                    boolean valid = validation != null && Boolean.TRUE.equals(validation.get("valid"));
                    routeValidation = valid ? "valid" : "invalid";
                    Object errors = validation != null ? validation.get("errors") : null;
                    validationDetail = errors != null ? String.valueOf(errors)
                            : validation != null ? validation.toJson() : result;
                    toolCalls.add(TuiToolRegistry.VALIDATE_TOOL + " {file=recipe-benchmark.camel.yaml}");
                } catch (Exception e) {
                    routeValidation = "invalid";
                    validationDetail = e.getMessage();
                }
            }
        }
        return new Sample(
                label, expectedRecipeId, promptTokens, promptEvalSeconds, loadSeconds,
                genTokens, genSeconds, wallSeconds, repeatLimitRetries, List.copyOf(toolCalls), List.copyOf(samplePath),
                selectionMatched, expectedRecipeFound, recipeLookupFirst,
                routeValidation, validationDetail, route, answer, List.copyOf(validationAttempts),
                route != null && !route.isBlank());
    }

    private static OllamaReply send(
            HttpClient http, String url, String model, JsonArray messages, JsonArray tools)
            throws Exception {
        JsonObject request = new JsonObject();
        request.put("model", model);
        request.put("messages", messages);
        request.put("tools", tools);
        request.put("stream", false);
        request.put("think", false);
        request.put("keep_alive", "30m");
        request.put("options", samplingOptions(false));
        HttpResponse<String> response = sendChatRequest(http, url, request);
        boolean retried = false;
        if (isTokenRepeatLimitFailure(response.statusCode(), response.body())) {
            JsonObject retryOptions = samplingOptions(true);
            System.out.println("Ollama token-repeat limit reached; retrying this request once with options "
                               + retryOptions.toJson());
            request.put("options", retryOptions);
            response = sendChatRequest(http, url, request);
            retried = true;
        }
        if (response.statusCode() < 200 || response.statusCode() >= 300) {
            String retry = retried ? " after one token-repeat fallback retry" : "";
            throw new IllegalStateException(
                    "Ollama returned HTTP " + response.statusCode() + retry + ": "
                                            + response.body());
        }
        Object parsed = Jsoner.deserialize(response.body());
        JsonObject body = object(parsed);
        if (body == null) {
            throw new IllegalStateException("Ollama response is not a JSON object: " + response.body());
        }
        return new OllamaReply(body, retried);
    }

    private static HttpResponse<String> sendChatRequest(HttpClient http, String url, JsonObject request)
            throws Exception {
        return http.send(
                HttpRequest.newBuilder(URI.create(url + "/api/chat"))
                        .timeout(Duration.ofMinutes(15))
                        .header("Content-Type", "application/json")
                        .POST(HttpRequest.BodyPublishers.ofString(request.toJson(), StandardCharsets.UTF_8))
                        .build(),
                HttpResponse.BodyHandlers.ofString());
    }

    private static JsonObject samplingOptions(boolean retry) {
        JsonObject options = new JsonObject();
        options.put("temperature", doubleProperty(
                retry ? RETRY_TEMPERATURE_PROPERTY : TEMPERATURE_PROPERTY,
                retry ? DEFAULT_RETRY_TEMPERATURE : DEFAULT_TEMPERATURE));
        options.put("num_ctx", integerProperty(NUM_CTX_PROPERTY, DEFAULT_NUM_CTX));
        if (retry) {
            options.put("repeat_penalty", doubleProperty(REPEAT_PENALTY_PROPERTY, DEFAULT_REPEAT_PENALTY));
            options.put("repeat_last_n", integerProperty(REPEAT_LAST_N_PROPERTY, DEFAULT_REPEAT_LAST_N));
        }
        return options;
    }

    private static double doubleProperty(String name, double defaultValue) {
        String value = System.getProperty(name);
        if (value == null || value.isBlank()) {
            return defaultValue;
        }
        try {
            return Double.parseDouble(value);
        } catch (NumberFormatException e) {
            throw new IllegalArgumentException("System property " + name + " must be a number: " + value, e);
        }
    }

    private static int integerProperty(String name, int defaultValue) {
        String value = System.getProperty(name);
        if (value == null || value.isBlank()) {
            return defaultValue;
        }
        try {
            return Integer.parseInt(value);
        } catch (NumberFormatException e) {
            throw new IllegalArgumentException("System property " + name + " must be an integer: " + value, e);
        }
    }

    private static int nonNegativeIntegerProperty(String name, int defaultValue) {
        int value = integerProperty(name, defaultValue);
        if (value < 0) {
            throw new IllegalArgumentException("System property " + name + " must not be negative: " + value);
        }
        return value;
    }

    private static int positiveIntegerProperty(String name, int defaultValue) {
        int value = integerProperty(name, defaultValue);
        if (value < 1) {
            throw new IllegalArgumentException("System property " + name + " must be at least 1: " + value);
        }
        return value;
    }

    private static boolean isTokenRepeatLimitFailure(int statusCode, String responseBody) {
        return statusCode == 500 && responseBody != null && responseBody.contains(TOKEN_REPEAT_LIMIT_ERROR);
    }

    private static boolean containsRecipeDetail(String recipeId, List<String> path) {
        String expectedDetail = "recipe-detail:" + recipeId;
        return path.stream().anyMatch(value -> value.equalsIgnoreCase(expectedDetail));
    }

    /** Whether a recorded selection actually exposed recipe capability. */
    private static boolean isAvailableRecipeSelection(String selection) {
        return "recipe-index".equalsIgnoreCase(selection)
                || selection.regionMatches(true, 0, "recipe-detail:", 0, "recipe-detail:".length());
    }

    /** True when the first camel_catalog_sample selection is a recipe index or recipe detail. */
    private static boolean isRecipeLookupFirst(List<String> path) {
        if (path.isEmpty()) {
            return false;
        }
        return isAvailableRecipeSelection(path.get(0));
    }

    private static String expectedRecipeId(String expectedSelection) {
        if ("problem-recipe".equals(expectedSelection)) {
            return EXPECTED_RECIPE;
        }
        if (expectedSelection != null && expectedSelection.startsWith("recipe:")) {
            return expectedSelection.substring("recipe:".length());
        }
        return null;
    }

    private static boolean isRouteGenerationCase(String expectedSelection) {
        return "problem-recipe".equals(expectedSelection) || "problem-baseline".equals(expectedSelection)
                || (expectedSelection != null && expectedSelection.startsWith("recipe:"));
    }

    private static boolean isInconclusiveBaselineSelection(String expected, Sample sample) {
        return "problem-baseline".equals(expected)
                && "ollama-error".equals(sample.routeValidation())
                && sample.samplePath().stream().noneMatch(p -> p.startsWith("named-eip-sample:"));
    }

    private static boolean matchesExpectedSelection(String expected, List<String> path) {
        if (expected == null) {
            return true;
        }
        if ("problem-recipe".equals(expected)) {
            // The expected recipe may be reached directly or through a named-sample recipeHint.
            return containsRecipeDetail(EXPECTED_RECIPE, path);
        }
        if (expected.startsWith("recipe:")) {
            return containsRecipeDetail(expected.substring("recipe:".length()), path);
        }
        if ("problem-baseline".equals(expected)) {
            return path.stream().anyMatch(p -> p.startsWith("named-eip-sample:"))
                    && path.stream().noneMatch(
                            AiPanelOllamaBenchmarkTest::isAvailableRecipeSelection);
        }
        if ("named-eip".equals(expected)) {
            return path.stream().anyMatch(p -> p.equalsIgnoreCase("named-eip-sample:idempotentConsumer"))
                    && path.stream().noneMatch(p -> p.startsWith("recipe-"));
        }
        return false;
    }

    private static String extractYaml(String answer) {
        if (answer == null || answer.isBlank()) {
            return null;
        }
        Matcher matcher = YAML_FENCE.matcher(answer);
        if (matcher.find()) {
            return matcher.group(1).strip() + "\n";
        }
        return null;
    }

    private static Map<String, Object> arguments(Object value) throws DeserializationException {
        Object parsed = value;
        if (value instanceof String text) {
            try {
                parsed = Jsoner.deserialize(text);
            } catch (RuntimeException ignored) {
                return Map.of();
            }
        }
        if (parsed instanceof Map<?, ?> map) {
            Map<String, Object> answer = new LinkedHashMap<>();
            for (Map.Entry<?, ?> entry : map.entrySet()) {
                if (entry.getKey() != null) {
                    answer.put(String.valueOf(entry.getKey()), entry.getValue());
                }
            }
            return answer;
        }
        return Map.of();
    }

    private static JsonObject object(Object value) {
        if (value instanceof JsonObject json) {
            return json;
        }
        if (value instanceof Map<?, ?> map) {
            JsonObject json = new JsonObject();
            for (Map.Entry<?, ?> entry : map.entrySet()) {
                if (entry.getKey() != null) {
                    json.put(String.valueOf(entry.getKey()), entry.getValue());
                }
            }
            return json;
        }
        return null;
    }

    private static JsonObject message(String role, String content) {
        JsonObject message = new JsonObject();
        message.put("role", role);
        message.put("content", content);
        return message;
    }

    private static long number(JsonObject body, String key) {
        return body.get(key) instanceof Number n ? n.longValue() : 0L;
    }
}
