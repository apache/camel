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

import org.apache.camel.util.json.JsonArray;
import org.apache.camel.util.json.JsonObject;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class RecipeMarkdownRendererTest {

    @Test
    void rendersTheRecipeSectionsAndTypedOptionValues() {
        JsonObject recipe = recipe();

        String markdown = RecipeMarkdownRenderer.render(recipe);

        assertThat(markdown).startsWith("# Idempotent Consumer")
                .contains("Recipe ID: `idempotent-consumer`")
                .contains("## Problem", "Prevent duplicate orders")
                .contains("**Components:** `kafka`, `log`")
                .contains("**EIPs:** `idempotentConsumer`")
                .contains("| Option | Value | Why |")
                .contains("| idempotentConsumer.skipDuplicate | true | Skip duplicates |")
                .contains("## Pitfalls", "- Use a stable business key")
                .contains("## Route", "```yaml", "uri: kafka:orders", "```")
                .contains("## Requirements", "camel-kafka")
                .contains("## Examples",
                        "[route/enrich-and-dedupe](https://github.com/apache/camel-jbang-examples/tree/main/route/enrich-and-dedupe)")
                .contains("## Related catalog documentation", "`idempotentConsumer`");
    }

    @Test
    void rendersAdaptationGuidanceBeforeTheBaseRoute() {
        JsonObject recipe = recipe();
        JsonArray guidance = new JsonArray();
        guidance.add("Preserve both `move: done` and `moveFailed: failed`.");
        guidance.add("Do not add `noop: true` or `delete: true` when files must be moved.");
        recipe.put("adaptationGuidance", guidance);

        String markdown = RecipeMarkdownRenderer.render(recipe);

        assertThat(markdown).contains(
                "## Adaptation guidance",
                "- Preserve both `move: done` and `moveFailed: failed`.",
                "- Do not add `noop: true` or `delete: true` when files must be moved.");
        assertThat(markdown.indexOf("## Adaptation guidance"))
                .isLessThan(markdown.indexOf("## Route"));
    }

    @Test
    void rendersTransportVariantsAsSeparateSections() {
        JsonObject recipe = recipe();
        JsonArray variants = new JsonArray();
        JsonObject variant = new JsonObject();
        variant.put("id", "jms");
        variant.put("component", "jms");
        variant.put("description", "JMS queue consumer variant.");
        JsonObject route = new JsonObject();
        route.put("dsl", "yaml");
        route.put("source", "- route:\n    id: deduplicate-jms\n    from:\n      uri: jms:queue:orders\n");
        variant.put("exampleRoute", route);
        variants.add(variant);
        recipe.put("transportVariants", variants);

        String markdown = RecipeMarkdownRenderer.render(recipe);

        assertThat(markdown).contains("## Transport variants", "### jms", "JMS queue consumer variant.")
                .contains("uri: jms:queue:orders");
    }

    @Test
    void rendersACompactIndexWithoutRouteBodies() {
        JsonArray recipes = new JsonArray();
        recipes.add(recipe());
        JsonObject second = new JsonObject();
        second.put("id", "rate-limit");
        second.put("name", "Rate Limiting");
        second.put("problem", "Protect a downstream service.");
        second.put("exampleRoute", route("- route:\n    id: should-not-appear\n"));
        recipes.add(second);

        String markdown = RecipeMarkdownRenderer.renderIndex(recipes);

        assertThat(markdown).contains("| ID | Name | Problem |", "`idempotent-consumer`", "Idempotent Consumer",
                "Protect a downstream service.", "Choose the recipe whose problem best matches", "complete route",
                "options and pitfalls")
                .doesNotContain("should-not-appear", "```yaml");
    }

    @Test
    void escapesTablePipesAndUsesLongerCodeFencesWhenNeeded() {
        JsonObject recipe = recipe();
        JsonArray options = new JsonArray();
        JsonObject option = new JsonObject();
        option.put("target", "choice");
        option.put("name", "when");
        option.put("value", "a|b");
        option.put("reason", "Choose a | b");
        options.add(option);
        recipe.put("recommendedOptions", options);
        recipe.put("exampleRoute", route("- route:\n    steps:\n      - log:\n          message: ```literal```\n"));

        String markdown = RecipeMarkdownRenderer.render(recipe);

        assertThat(markdown).contains("| choice.when | a\\|b | Choose a \\| b |", "````yaml", "```literal```", "````");
    }

    @Test
    void rejectsRecipesWithoutAName() {
        assertThatThrownBy(() -> RecipeMarkdownRenderer.render(new JsonObject()))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("Recipe name must not be blank");
    }

    private static JsonObject recipe() {
        JsonObject recipe = new JsonObject();
        recipe.put("id", "idempotent-consumer");
        recipe.put("name", "Idempotent Consumer");
        recipe.put("problem", "Prevent duplicate orders from being processed.");

        JsonArray components = new JsonArray();
        components.add("kafka");
        components.add("log");
        recipe.put("components", components);

        JsonArray eips = new JsonArray();
        eips.add("idempotentConsumer");
        recipe.put("eips", eips);

        JsonArray options = new JsonArray();
        JsonObject option = new JsonObject();
        option.put("target", "idempotentConsumer");
        option.put("name", "skipDuplicate");
        option.put("value", true);
        option.put("reason", "Skip duplicates");
        options.add(option);
        recipe.put("recommendedOptions", options);

        JsonArray pitfalls = new JsonArray();
        pitfalls.add("Use a stable business key");
        recipe.put("pitfalls", pitfalls);

        recipe.put("exampleRoute", route("- route:\n    id: deduplicate-orders\n    from:\n      uri: kafka:orders\n"));

        JsonArray requirements = new JsonArray();
        requirements.add("Add org.apache.camel:camel-kafka");
        recipe.put("componentRequirements", requirements);

        JsonArray examples = new JsonArray();
        JsonObject example = new JsonObject();
        example.put("repository", "apache/camel-jbang-examples");
        example.put("path", "route/enrich-and-dedupe");
        example.put("url", "https://github.com/apache/camel-jbang-examples/tree/main/route/enrich-and-dedupe");
        example.put("coverage", "direct");
        examples.add(example);
        recipe.put("examples", examples);

        JsonArray docs = new JsonArray();
        docs.add("idempotentConsumer");
        recipe.put("referenceDocs", docs);
        return recipe;
    }

    private static JsonObject route(String source) {
        JsonObject route = new JsonObject();
        route.put("dsl", "yaml");
        route.put("source", source);
        return route;
    }
}
