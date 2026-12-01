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
import java.util.List;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import org.apache.camel.util.json.JsonArray;
import org.apache.camel.util.json.JsonObject;

/**
 * Renders a pattern-level recipe as Markdown.
 * <p>
 * This class deliberately has no CLI, TUI, MCP or catalog-loading dependencies. The same renderer can therefore be used
 * by each presentation layer, while recipe retrieval remains the responsibility of the Camel Catalog.
 */
public final class RecipeMarkdownRenderer {

    private static final Pattern BACKTICK_RUN = Pattern.compile("`+");

    private RecipeMarkdownRenderer() {
    }

    /**
     * Renders one catalog recipe. The field names follow the versioned {@code patterns/recipes.json} resource. Missing
     * optional sections are omitted; an absent scalar value is shown as an em dash in the options table.
     *
     * @param  recipe                   recipe JSON object
     * @return                          Markdown representation
     * @throws IllegalArgumentException when the recipe is null or has no name
     */
    public static String render(JsonObject recipe) {
        if (recipe == null) {
            throw new IllegalArgumentException("Recipe must not be null");
        }

        String name = string(recipe.get("name"));
        if (name == null || name.isBlank()) {
            throw new IllegalArgumentException("Recipe name must not be blank");
        }

        StringBuilder markdown = new StringBuilder(2048);
        markdown.append("# ").append(heading(name)).append("\n\n");

        String id = string(recipe.get("id"));
        if (id != null && !id.isBlank()) {
            markdown.append("Recipe ID: `").append(codeSpan(id)).append("`\n\n");
        }

        appendTextSection(markdown, "Problem", recipe.get("problem"));
        appendNameLists(markdown, recipe);
        appendOptions(markdown, recipe.get("recommendedOptions"));
        appendStringList(markdown, "Pitfalls", recipe.get("pitfalls"));
        appendStringList(markdown, "Adaptation guidance", recipe.get("adaptationGuidance"));
        appendRoute(markdown, "Route", recipe.get("exampleRoute"));
        appendVariants(markdown, recipe.get("transportVariants"));
        appendStringList(markdown, "Requirements", recipe.get("componentRequirements"));
        appendExamples(markdown, recipe.get("examples"));
        appendReferenceDocs(markdown, recipe.get("referenceDocs"));
        appendTextSection(markdown, "Example availability", recipe.get("exampleAvailability"));
        markdown.append("## Next steps\n\n")
                .append("- Check the options and endpoint syntax with `camel_catalog_doc` for the components and EIPs above.\n")
                .append("- Validate the completed route with `camel_validate_source` before writing or running it.\n");

        return markdown.toString().stripTrailing() + "\n";
    }

    /**
     * Renders the compact index used when a model asks for recipes without choosing an ID. Route YAML is intentionally
     * excluded so the index stays small enough for local-model prompt budgets.
     *
     * @param  recipes recipe objects in catalog order
     * @return         Markdown index with ID, name, problem and next-step guidance
     */
    public static String renderIndex(Iterable<?> recipes) {
        StringBuilder markdown = new StringBuilder(1024);
        markdown.append("# Pattern recipes\n\n")
                .append("| ID | Name | Problem |\n")
                .append("| --- | --- | --- |\n");

        boolean hasRecipes = false;
        if (recipes != null) {
            for (Object item : recipes) {
                if (!(item instanceof JsonObject recipe)) {
                    continue;
                }
                String id = string(recipe.get("id"));
                String name = string(recipe.get("name"));
                String problem = string(recipe.get("problem"));
                if (id == null || name == null) {
                    continue;
                }
                hasRecipes = true;
                markdown.append("| `").append(tableCell(id)).append("` | ")
                        .append(tableCell(name)).append(" | ")
                        .append(tableCell(problem)).append(" |\n");
            }
        }
        if (hasRecipes) {
            markdown.append("\nChoose the recipe ID whose problem best matches, then request the full recipe with "
                            + "`recipe:<id>` to see its Markdown route, options and pitfalls.\n");
        }
        return markdown.toString().stripTrailing() + "\n";
    }

    private static void appendNameLists(StringBuilder markdown, JsonObject recipe) {
        List<String> components = strings(recipe.get("components"));
        List<String> eips = strings(recipe.get("eips"));
        if (components.isEmpty() && eips.isEmpty()) {
            return;
        }
        markdown.append("## Components and EIPs\n\n");
        if (!components.isEmpty()) {
            markdown.append("**Components:** ").append(codeList(components)).append("\n\n");
        }
        if (!eips.isEmpty()) {
            markdown.append("**EIPs:** ").append(codeList(eips)).append("\n\n");
        }
    }

    private static void appendOptions(StringBuilder markdown, Object value) {
        List<?> options = list(value);
        if (options.isEmpty()) {
            return;
        }
        markdown.append("## Recommended options\n\n")
                .append("| Option | Value | Why |\n")
                .append("| --- | --- | --- |\n");
        for (Object item : options) {
            if (!(item instanceof JsonObject option)) {
                continue;
            }
            String target = string(option.get("target"));
            String name = string(option.get("name"));
            String optionName = name != null ? name : "—";
            if (target != null && !target.isBlank()) {
                optionName = target + "." + optionName;
            }
            markdown.append("| ").append(tableCell(optionName))
                    .append(" | ").append(tableCell(scalar(option.get("value"))))
                    .append(" | ").append(tableCell(string(option.get("reason"))))
                    .append(" |\n");
        }
        markdown.append('\n');
    }

    private static void appendStringList(StringBuilder markdown, String title, Object value) {
        List<String> items = strings(value);
        if (items.isEmpty()) {
            return;
        }
        markdown.append("## ").append(title).append("\n\n");
        for (String item : items) {
            markdown.append("- ").append(inline(item)).append('\n');
        }
        markdown.append('\n');
    }

    private static void appendRoute(StringBuilder markdown, String title, Object value) {
        if (!(value instanceof JsonObject route)) {
            return;
        }
        String source = string(route.get("source"));
        if (source == null || source.isBlank()) {
            return;
        }
        markdown.append("## ").append(title).append("\n\n");
        appendCodeBlock(markdown, string(route.get("dsl")), source);
    }

    private static void appendVariants(StringBuilder markdown, Object value) {
        List<?> variants = list(value);
        if (variants.isEmpty()) {
            return;
        }
        markdown.append("## Transport variants\n\n");
        for (Object item : variants) {
            if (!(item instanceof JsonObject variant)) {
                continue;
            }
            String id = string(variant.get("id"));
            String component = string(variant.get("component"));
            String title = id != null ? id : component != null ? component : "Variant";
            markdown.append("### ").append(heading(title));
            if (component != null && !component.equalsIgnoreCase(title)) {
                markdown.append(" (`").append(codeSpan(component)).append("`)");
            }
            markdown.append("\n\n");
            appendParagraph(markdown, variant.get("description"));
            Object route = variant.get("exampleRoute");
            if (route instanceof JsonObject routeObject) {
                String source = string(routeObject.get("source"));
                if (source != null && !source.isBlank()) {
                    appendCodeBlock(markdown, string(routeObject.get("dsl")), source);
                }
            }
        }
    }

    private static void appendReferenceDocs(StringBuilder markdown, Object value) {
        List<String> docs = strings(value);
        if (docs.isEmpty()) {
            return;
        }
        markdown.append("## Related catalog documentation\n\n");
        for (String doc : docs) {
            markdown.append("- `").append(codeSpan(doc)).append("` — `camel_catalog_doc name=")
                    .append(codeSpan(doc)).append("`\n");
        }
        markdown.append('\n');
    }

    private static void appendExamples(StringBuilder markdown, Object value) {
        List<?> examples = list(value);
        if (examples.isEmpty()) {
            return;
        }
        markdown.append("## Examples\n\n");
        for (Object item : examples) {
            if (!(item instanceof JsonObject example)) {
                continue;
            }
            String path = string(example.get("path"));
            String url = string(example.get("url"));
            String repository = string(example.get("repository"));
            String label = path != null ? path : repository != null ? repository : "Example";
            if (url != null && !url.isBlank()) {
                markdown.append("- [").append(linkText(label)).append("](").append(url).append(')');
            } else {
                markdown.append("- ").append(inline(label));
            }
            String coverage = string(example.get("coverage"));
            if (coverage != null && !coverage.isBlank()) {
                markdown.append(" (`").append(codeSpan(coverage)).append("`)");
            }
            String note = string(example.get("note"));
            if (note != null && !note.isBlank()) {
                markdown.append(" — ").append(inline(note));
            }
            markdown.append('\n');
        }
        markdown.append('\n');
    }

    private static void appendTextSection(StringBuilder markdown, String title, Object value) {
        String text = string(value);
        if (text == null || text.isBlank()) {
            return;
        }
        markdown.append("## ").append(title).append("\n\n");
        appendParagraph(markdown, text);
    }

    private static void appendParagraph(StringBuilder markdown, Object value) {
        String text = string(value);
        if (text != null && !text.isBlank()) {
            markdown.append(text.strip()).append("\n\n");
        }
    }

    private static void appendCodeBlock(StringBuilder markdown, String dsl, String source) {
        String language = dsl == null || dsl.isBlank() ? "yaml" : dsl.toLowerCase(Locale.ROOT);
        if (!language.matches("[a-z0-9_-]+")) {
            language = "text";
        }
        String fence = codeFence(source);
        markdown.append(fence).append(language).append('\n')
                .append(source);
        if (!source.endsWith("\n")) {
            markdown.append('\n');
        }
        markdown.append(fence).append("\n\n");
    }

    private static String codeFence(String source) {
        int longest = 0;
        Matcher matcher = BACKTICK_RUN.matcher(source);
        while (matcher.find()) {
            longest = Math.max(longest, matcher.group().length());
        }
        return "`".repeat(Math.max(3, longest + 1));
    }

    private static String codeList(List<String> values) {
        List<String> escaped = new ArrayList<>(values.size());
        for (String value : values) {
            escaped.add("`" + codeSpan(value) + "`");
        }
        return String.join(", ", escaped);
    }

    private static String codeSpan(String value) {
        return value.replace("`", "\\`");
    }

    private static String heading(String value) {
        return value.replace("\r", " ").replace("\n", " ");
    }

    private static String inline(String value) {
        return value.replace("\r\n", " ").replace('\r', ' ').replace('\n', ' ').strip();
    }

    private static String linkText(String value) {
        return inline(value).replace("[", "\\[").replace("]", "\\]");
    }

    private static String tableCell(String value) {
        if (value == null || value.isBlank()) {
            return "—";
        }
        return inline(value).replace("|", "\\|");
    }

    private static String scalar(Object value) {
        return value == null ? "—" : String.valueOf(value);
    }

    private static String string(Object value) {
        return value instanceof String text ? text : value != null ? String.valueOf(value) : null;
    }

    private static List<?> list(Object value) {
        if (value instanceof JsonArray array) {
            return array;
        }
        if (value instanceof List<?> values) {
            return values;
        }
        return List.of();
    }

    private static List<String> strings(Object value) {
        List<String> answer = new ArrayList<>();
        for (Object item : list(value)) {
            String text = string(item);
            if (text != null && !text.isBlank()) {
                answer.add(text);
            }
        }
        return answer;
    }
}
