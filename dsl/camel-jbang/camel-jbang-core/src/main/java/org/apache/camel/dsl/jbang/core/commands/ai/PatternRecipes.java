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

import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.Map;

import org.apache.camel.catalog.CamelCatalog;
import org.apache.camel.util.json.JsonArray;
import org.apache.camel.util.json.JsonObject;
import org.apache.camel.util.json.Jsoner;

/**
 * Looks up the curated integration-pattern recipes packaged by Camel Catalog and presents them to authoring clients.
 * The recipe schema stays in the catalog; this class only selects records and delegates Markdown formatting to
 * {@link RecipeMarkdownRenderer}.
 */
public final class PatternRecipes {

    public static final int MAX_LIMIT = 20;

    private PatternRecipes() {
    }

    /**
     * Finds catalog recipes and returns a structured response. Markdown is the default presentation because the tool is
     * used by conversational authoring clients; {@code format=json} returns the complete recipe objects instead.
     *
     * @param  catalog Camel catalog for the selected Camel version
     * @param  id      exact recipe ID, or null
     * @param  query   text to search in the recipe record, or null
     * @param  limit   maximum search results (1 to 20); an unfiltered index includes all recipes
     * @param  format  {@code markdown} or {@code json}; null defaults to Markdown
     * @return         result metadata, selected recipes and, for Markdown mode, rendered Markdown
     */
    public static JsonObject find(CamelCatalog catalog, String id, String query, int limit, String format) {
        if (catalog == null) {
            throw new ToolExecutionException("Camel Catalog is not available");
        }
        String selectedId = blankToNull(id);
        String searchText = blankToNull(query);
        if (selectedId != null && searchText != null) {
            throw new ToolExecutionException("Pass either id or query, not both");
        }
        if (limit < 1 || limit > MAX_LIMIT) {
            throw new ToolExecutionException("limit must be between 1 and " + MAX_LIMIT);
        }
        int resultLimit = selectedId == null && searchText == null
                ? Integer.MAX_VALUE : Math.min(limit, MAX_LIMIT);
        String mode = format == null || format.isBlank() ? "markdown" : format.trim().toLowerCase(Locale.ROOT);
        if (!"markdown".equals(mode) && !"json".equals(mode)) {
            throw new ToolExecutionException("format must be markdown or json");
        }

        String json = catalog.patternRecipesJSon();
        if (json == null || json.isBlank()) {
            throw new ToolExecutionException(
                    "Pattern recipes are available from Camel 4.25 onward; the selected Camel Catalog does not contain patterns/recipes.json");
        }

        final JsonObject document;
        try {
            Object parsed = Jsoner.deserialize(json);
            if (!(parsed instanceof JsonObject object)) {
                throw new ToolExecutionException("The pattern recipes resource must be a JSON object");
            }
            document = object;
        } catch (ToolExecutionException e) {
            throw e;
        } catch (Exception e) {
            throw new ToolExecutionException("Cannot read the pattern recipes catalog: " + e.getMessage(), e);
        }

        Object rawRecipes = document.get("recipes");
        if (!(rawRecipes instanceof Collection<?> recipes)) {
            throw new ToolExecutionException("The pattern recipes catalog has no recipes array");
        }

        List<Match> matches = new ArrayList<>();
        int position = 0;
        for (Object value : recipes) {
            if (value instanceof JsonObject recipe) {
                if (selectedId != null) {
                    String recipeId = string(recipe.get("id"));
                    if (recipeId != null && recipeId.equalsIgnoreCase(selectedId)) {
                        matches.add(new Match(recipe, Integer.MAX_VALUE, position));
                    }
                } else {
                    int score = score(recipe, searchText);
                    if (score > 0) {
                        matches.add(new Match(recipe, score, position));
                    }
                }
            }
            position++;
        }
        if (selectedId == null && searchText != null) {
            matches.sort(Comparator.comparingInt(Match::score).reversed().thenComparingInt(Match::position));
            // A match against the recipe ID or name is more specific than a phrase found in the
            // prose, examples or pitfalls of several recipes. Keep ties at the best identity
            // score, but do not let weaker full-text matches turn an exact-name search into an index.
            if (!matches.isEmpty() && matches.get(0).score() > 600) {
                int bestScore = matches.get(0).score();
                matches.removeIf(match -> match.score() < bestScore);
            }
        }
        if (matches.size() > resultLimit) {
            matches = new ArrayList<>(matches.subList(0, resultLimit));
        }

        JsonObject result = new JsonObject();
        result.put("schemaVersion", document.get("schemaVersion"));
        result.put("format", mode);
        result.put("count", matches.size());
        if (selectedId != null) {
            result.put("id", selectedId);
        }
        if (searchText != null) {
            result.put("query", searchText);
        }

        JsonArray selected = new JsonArray();
        for (Match match : matches) {
            JsonObject recipe = match.recipe();
            if ("json".equals(mode)) {
                selected.add(recipe);
            } else {
                JsonObject summary = new JsonObject();
                summary.put("id", recipe.get("id"));
                summary.put("name", recipe.get("name"));
                summary.put("problem", recipe.get("problem"));
                selected.add(summary);
            }
        }
        result.put("recipes", selected);

        if (matches.isEmpty()) {
            if (selectedId != null) {
                result.put("error", "No pattern recipe has ID '" + selectedId + "'");
                JsonArray ids = new JsonArray();
                for (Object value : recipes) {
                    if (value instanceof JsonObject recipe && recipe.get("id") != null) {
                        ids.add(recipe.get("id"));
                    }
                }
                result.put("availableIds", ids);
            } else if (searchText != null) {
                result.put("message", "No pattern recipes matched '" + searchText + "'");
            } else {
                result.put("message", "The pattern recipes catalog is empty");
            }
            if ("markdown".equals(mode)) {
                result.put("markdown", RecipeMarkdownRenderer.renderIndex(List.of()));
            }
            return result;
        }

        if ("markdown".equals(mode)) {
            if (selectedId != null || (searchText != null && matches.size() == 1)) {
                result.put("markdown", RecipeMarkdownRenderer.render(matches.get(0).recipe()));
            } else {
                List<JsonObject> index = new ArrayList<>();
                for (Match match : matches) {
                    index.add(match.recipe());
                }
                result.put("markdown", RecipeMarkdownRenderer.renderIndex(index));
                result.put("hint", "Pass id=<recipe-id> to render a complete recipe and its YAML route");
            }
        }
        return result;
    }

    private static int score(JsonObject recipe, String query) {
        if (query == null) {
            return 1;
        }
        String normalized = query.toLowerCase(Locale.ROOT).trim();
        String id = string(recipe.get("id"));
        String name = string(recipe.get("name"));
        if (id != null && id.equalsIgnoreCase(normalized)) {
            return 1000;
        }
        if (name != null && name.equalsIgnoreCase(normalized)) {
            return 900;
        }
        if (name != null && name.toLowerCase(Locale.ROOT).contains(normalized)) {
            return 800;
        }
        if (id != null && id.toLowerCase(Locale.ROOT).contains(normalized)) {
            return 700;
        }
        StringBuilder values = new StringBuilder();
        appendStringValues(recipe, values);
        String searchable = values.toString().toLowerCase(Locale.ROOT);
        if (searchable.contains(normalized)) {
            return 600;
        }
        String[] words = normalized.split("\\s+");
        int found = 0;
        for (String word : words) {
            if (!word.isBlank() && searchable.contains(word)) {
                found++;
            }
        }
        return found == words.length ? 300 + found : 0;
    }

    /** Appends string values recursively; JSON object keys are deliberately not searchable. */
    private static void appendStringValues(Object value, StringBuilder target) {
        if (value instanceof String text) {
            target.append(' ').append(text);
        } else if (value instanceof Map<?, ?> map) {
            map.values().forEach(item -> appendStringValues(item, target));
        } else if (value instanceof Collection<?> collection) {
            collection.forEach(item -> appendStringValues(item, target));
        }
    }

    /** Recipe IDs whose explicitly designated primary EIP is the named Camel EIP. */
    public static List<String> idsForEip(CamelCatalog catalog, String eip) {
        if (catalog == null || eip == null || eip.isBlank()) {
            return List.of();
        }
        String json = catalog.patternRecipesJSon();
        if (json == null || json.isBlank()) {
            return List.of();
        }
        try {
            Object parsed = Jsoner.deserialize(json);
            if (!(parsed instanceof JsonObject document) || !(document.get("recipes") instanceof Collection<?> recipes)) {
                return List.of();
            }
            List<String> ids = new ArrayList<>();
            for (Object item : recipes) {
                if (item instanceof JsonObject recipe
                        && eip.equalsIgnoreCase(string(recipe.get("primaryEip")))) {
                    String id = string(recipe.get("id"));
                    if (id != null) {
                        ids.add(id);
                    }
                }
            }
            return List.copyOf(ids);
        } catch (Exception e) {
            throw new ToolExecutionException("Cannot read the pattern recipes catalog: " + e.getMessage(), e);
        }
    }

    private static String blankToNull(String value) {
        return value == null || value.isBlank() ? null : value.trim();
    }

    private static String string(Object value) {
        return value == null ? null : String.valueOf(value);
    }

    private record Match(JsonObject recipe, int score, int position) {
    }
}
