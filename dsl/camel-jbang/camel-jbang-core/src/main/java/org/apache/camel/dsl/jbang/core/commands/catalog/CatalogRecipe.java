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
package org.apache.camel.dsl.jbang.core.commands.catalog;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Locale;

import org.aesh.command.CommandDefinition;
import org.aesh.command.option.Arguments;
import org.aesh.command.option.Option;
import org.apache.camel.dsl.jbang.core.commands.ai.PatternRecipes;
import org.apache.camel.dsl.jbang.core.commands.ai.ToolExecutionException;
import org.apache.camel.dsl.jbang.core.common.CliException;
import org.apache.camel.dsl.jbang.core.common.CliExitCode;
import org.apache.camel.util.json.JsonObject;

/** Lists, searches and renders the curated integration-pattern recipes in Camel Catalog. */
@CommandDefinition(name = "recipe", description = "Search and display curated Camel integration-pattern recipes",
                   generateHelp = true, sortOptions = true,
                   footer = {
                           "Examples:",
                           "  camel catalog recipe",
                           "  camel catalog recipe kafka",
                           "  camel catalog recipe --id=idempotent-consumer",
                           "  camel catalog recipe --id=idempotent-consumer --output=recipe.md",
                           "  camel catalog recipe --id=idempotent-consumer --json",
                           "  camel catalog recipe --camel-version=4.17.0" })
public class CatalogRecipe extends CatalogBaseCommand {

    @Arguments(paramLabel = "query", required = false,
               description = "Text to search in recipe names, components, EIPs and descriptions")
    public List<String> query;

    @Option(name = "id", description = "Display one recipe by its exact recipe ID")
    String id;

    @Option(name = "limit", description = "Maximum search results (1-20); an unfiltered index lists all recipes",
            defaultValue = "20")
    int limit = PatternRecipes.MAX_LIMIT;

    @Option(name = "format", description = "Output format: markdown or json; --json is also supported",
            defaultValue = "markdown")
    String format = "markdown";

    @Option(name = "output", shortName = 'o', description = "Write Markdown output to a .md file")
    String output;

    @Override
    List<Row> collectRows() {
        return List.of();
    }

    @Override
    public Integer doCall() throws Exception {
        if (id != null && query != null && !query.isEmpty()) {
            throw CliException.usage("Pass either --id or a search query, not both");
        }
        if (limit < 1 || limit > PatternRecipes.MAX_LIMIT) {
            throw CliException.usage(
                    "--limit must be between 1 and " + PatternRecipes.MAX_LIMIT + ", was: " + limit);
        }

        String outputFormat = jsonOutput ? "json" : format.trim().toLowerCase(Locale.ROOT);
        if (!"markdown".equals(outputFormat) && !"json".equals(outputFormat)) {
            throw CliException.usage("--format must be markdown or json, was: " + format);
        }
        if (output != null && !"markdown".equals(outputFormat)) {
            throw CliException.usage("--output can only be used with Markdown output");
        }
        if (output != null && !output.toLowerCase(Locale.ROOT).endsWith(".md")) {
            throw CliException.usage("--output must name a Markdown .md file");
        }

        String search = query == null || query.isEmpty() ? null : String.join(" ", query).trim();

        // Use the shared catalog loader so --camel-version, --runtime and Maven repository options work
        // in the same way as the other camel catalog commands.
        catalog = loadCatalog();

        final JsonObject result;
        try {
            result = PatternRecipes.find(catalog, id, search, limit, outputFormat);
        } catch (ToolExecutionException e) {
            throw new CliException(CliExitCode.FAILURE, e.getMessage(), e);
        }

        if (result.get("error") instanceof String error) {
            printer().printErr(error);
            return CliExitCode.NOT_FOUND;
        }
        if (result.get("count") instanceof Number count && count.intValue() == 0) {
            Object message = result.get("message");
            printer().printErr(message != null ? String.valueOf(message) : "No matching pattern recipes");
            return CliExitCode.NOT_FOUND;
        }

        if ("json".equals(outputFormat)) {
            printer().println(result.toJson());
        } else if (result.get("markdown") instanceof String markdown) {
            if (output != null) {
                try {
                    Path target = Path.of(output).toAbsolutePath().normalize();
                    Files.writeString(target, markdown, StandardCharsets.UTF_8);
                    printer().println("Wrote " + target);
                } catch (IOException e) {
                    throw new CliException(CliExitCode.FAILURE, "Cannot write recipe Markdown to " + output, e);
                }
            } else {
                printer().println(markdown);
            }
        }
        return CliExitCode.OK;
    }
}
