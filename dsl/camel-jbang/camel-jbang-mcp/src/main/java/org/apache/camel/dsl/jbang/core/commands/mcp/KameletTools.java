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
package org.apache.camel.dsl.jbang.core.commands.mcp;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

import jakarta.enterprise.context.ApplicationScoped;
import jakarta.inject.Inject;

import io.quarkiverse.mcp.server.Tool;
import io.quarkiverse.mcp.server.ToolArg;
import io.quarkiverse.mcp.server.ToolCallException;
import io.quarkiverse.mcp.server.ToolGuardrails;
import org.apache.camel.dsl.jbang.core.commands.ai.CatalogDocs;
import org.apache.camel.dsl.jbang.core.commands.ai.KameletDefinitions;
import org.apache.camel.dsl.jbang.run.catalog.KameletCatalogHelper;
import org.apache.camel.dsl.jbang.run.catalog.KameletModel;
import org.apache.camel.dsl.jbang.run.catalog.KameletOptionModel;
import org.apache.camel.dsl.jbang.run.common.VersionHelper;
import org.apache.camel.util.json.JsonArray;
import org.apache.camel.util.json.JsonObject;

/**
 * MCP Tools for querying the Kamelet Catalog using Quarkus MCP Server.
 */
@McpSecured
@ApplicationScoped
public class KameletTools {

    @Inject
    CatalogService catalogService;

    /**
     * Cache of loaded Kamelet catalogs keyed by version string. Avoids recreating a new downloader and class-loader on
     * every request (CAMEL-25640).
     */
    private final ConcurrentHashMap<String, Map<String, Object>> kameletCache = new ConcurrentHashMap<>();

    /**
     * Loads the Kamelet catalog for {@code version}, returning a cached instance when available.
     */
    private Map<String, Object> loadKamelets(String version) throws Exception {
        Map<String, Object> cached = kameletCache.get(version);
        if (cached != null) {
            return cached;
        }
        Map<String, Object> loaded = KameletCatalogHelper.loadKamelets(version, null);
        Map<String, Object> existing = kameletCache.putIfAbsent(version, loaded);
        return existing != null ? existing : loaded;
    }

    /**
     * The Kamelets of {@code version} for a list: from the index in the camel-kamelets JAR when it has one, otherwise
     * from the cached catalog.
     */
    private List<KameletModel> loadKameletSummaries(String version) throws Exception {
        List<KameletModel> answer = KameletCatalogHelper.loadIndex(version);
        if (answer == null) {
            answer = new ArrayList<>();
            for (Object o : loadKamelets(version).values()) {
                answer.add(KameletCatalogHelper.createModel(o, false));
            }
        }
        return answer;
    }

    /**
     * Tool to list available Kamelets.
     */
    @ToolGuardrails(input = McpArgumentGuardrail.class, output = McpArgumentGuardrail.class)
    @Tool(annotations = @Tool.Annotations(readOnlyHint = true, destructiveHint = false, openWorldHint = false),
          description = "List available Camel Kamelets from the Kamelet Catalog. " +
                        "Returns kamelet name, type (source, sink, action), support level, and description. " +
                        "Use filter to search by name or description, type to filter by category.")
    public KameletListResult camel_catalog_kamelets(
            @ToolArg(description = "Filter kamelets by name or description (case-insensitive substring match)",
                     required = false) String filter,
            @ToolArg(description = "Filter by type: source, sink, or action", required = false) String type,
            @ToolArg(description = "Maximum number of results to return (default: 50)", required = false) Integer limit,
            @ToolArg(description = "Apache Camel Kamelets version. If not specified, uses the default version.",
                     required = false) String kameletsVersion) {

        int maxResults = limit != null && limit > 0 ? limit : 50;

        try {
            String version = kameletsVersion != null && !kameletsVersion.isBlank()
                    ? kameletsVersion : VersionHelper.extractKameletsVersion();

            // Build the full filtered list first, then sort, then limit — never limit before sorting
            List<KameletInfo> all = new ArrayList<>();
            for (KameletModel km : loadKameletSummaries(version)) {

                // filter by type
                if (type != null && !type.isBlank()
                        && !type.equalsIgnoreCase(km.type)) {
                    continue;
                }

                // filter by name or description
                if (filter != null && !filter.isBlank()) {
                    String lowerFilter = filter.toLowerCase(Locale.ROOT);
                    boolean matches = (km.name != null && km.name.toLowerCase(Locale.ROOT).contains(lowerFilter))
                            || (km.description != null && km.description.toLowerCase(Locale.ROOT).contains(lowerFilter));
                    if (!matches) {
                        continue;
                    }
                }

                all.add(new KameletInfo(km.name, km.type, km.supportLevel, km.description));
            }

            // sort the complete filtered set by name, then apply limit
            all.sort((a, b) -> a.name().compareToIgnoreCase(b.name()));

            int total = all.size();
            List<KameletInfo> result = all.size() > maxResults ? all.subList(0, maxResults) : all;

            return new KameletListResult(result.size(), total, version, result);
        } catch (Throwable e) {
            throw new ToolCallException(
                    "Failed to list kamelets (" + e.getClass().getName() + "): " + e.getMessage(), null);
        }
    }

    /**
     * Tool to get detailed documentation for a specific Kamelet.
     */
    @ToolGuardrails(input = McpArgumentGuardrail.class, output = McpArgumentGuardrail.class)
    @Tool(annotations = @Tool.Annotations(readOnlyHint = true, destructiveHint = false, openWorldHint = false),
          description = "Get detailed documentation for a specific Camel Kamelet including all properties/options, "
                        + "dependencies, and usage information.")
    public KameletDetailResult camel_catalog_kamelet_doc(
            @ToolArg(description = "Kamelet name (e.g., aws-s3-source, kafka-sink, log-action)") String kamelet,
            @ToolArg(description = "Apache Camel Kamelets version. If not specified, uses the default version.",
                     required = false) String kameletsVersion) {

        if (kamelet == null || kamelet.isBlank()) {
            throw new ToolCallException("Kamelet name is required", null);
        }

        try {
            String version = kameletsVersion != null && !kameletsVersion.isBlank()
                    ? kameletsVersion : VersionHelper.extractKameletsVersion();

            Map<String, Object> kamelets = loadKamelets(version);
            Object k = kamelets != null ? kamelets.get(kamelet) : null;
            if (k == null) {
                // which release was looked at: a Kamelet of a newer one is found with the version the project runs
                // with, its camel.jbang.kameletsVersion (CAMEL-27762)
                throw new ToolCallException(
                        "Kamelet not found: " + kamelet + " in the Kamelet catalog " + version
                                            + "; for a project that runs another Kamelets release"
                                            + " (camel.jbang.kameletsVersion in application.properties), pass that"
                                            + " version as kameletsVersion",
                        null);
            }
            KameletModel km = KameletCatalogHelper.createModel(k, true);

            List<KameletOptionInfo> options = new ArrayList<>();
            if (km.properties != null) {
                for (KameletOptionModel om : km.properties.values()) {
                    options.add(new KameletOptionInfo(
                            om.name,
                            om.description,
                            om.type,
                            om.required,
                            om.defaultValue,
                            om.example,
                            om.enumValues));
                }
            }

            // the body each data type takes or gives, as its data type transformer in the catalog says (CAMEL-25928)
            List<KameletDataTypeInfo> dataTypes = new ArrayList<>();
            if (km.dataTypes != null && !km.dataTypes.isEmpty()) {
                JsonObject doc = CatalogDocs.kameletDoc(KameletDefinitions.of(km, "the Kamelet catalog " + version),
                        catalogService != null ? catalogService.getDefaultCatalog() : null);
                if (doc.get("dataTypes") instanceof JsonArray array) {
                    for (Object o : array) {
                        JsonObject dt = (JsonObject) o;
                        dataTypes.add(new KameletDataTypeInfo(
                                dt.getString("direction"), dt.getString("name"), dt.getString("format"),
                                dt.getBooleanOrDefault("default", false), dt.getString("mediaType"),
                                dt.getString("description"), dt.getString("body")));
                    }
                }
            }

            return new KameletDetailResult(
                    km.name,
                    km.type,
                    km.supportLevel,
                    km.description,
                    options,
                    km.dependencies,
                    dataTypes.isEmpty() ? null : dataTypes);
        } catch (ToolCallException e) {
            throw e;
        } catch (Throwable e) {
            throw new ToolCallException(
                    "Failed to load kamelet '" + kamelet + "' (" + e.getClass().getName() + "): " + e.getMessage(), null);
        }
    }

    // Result record classes for Jackson serialization

    /** Includes {@code total} (all matching kamelets) alongside {@code count} (the returned subset). */
    public record KameletListResult(int count, int total, String kameletsVersion, List<KameletInfo> kamelets) {
    }

    public record KameletInfo(String name, String type, String supportLevel, String description) {
    }

    public record KameletDetailResult(String name, String type, String supportLevel, String description,
            List<KameletOptionInfo> options, List<String> dependencies, List<KameletDataTypeInfo> dataTypes) {
    }

    /**
     * A data type of the Kamelet: in, out or error, its data type transformer (format), whether Camel uses it by
     * default, and the body it takes (in) or gives (out).
     */
    public record KameletDataTypeInfo(String direction, String name, String format, boolean defaultType,
            String mediaType, String description, String body) {
    }

    public record KameletOptionInfo(String name, String description, String type, boolean required,
            String defaultValue, String example, List<String> enumValues) {
    }
}
