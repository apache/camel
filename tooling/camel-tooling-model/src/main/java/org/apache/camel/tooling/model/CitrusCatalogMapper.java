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
package org.apache.camel.tooling.model;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Function;

import org.apache.camel.util.json.JsonArray;
import org.apache.camel.util.json.JsonObject;

/**
 * Reads the JSON index and aggregate files from {@code citrus-catalog-schema} into a reusable tooling model.
 * <p>
 * Resource lookup is supplied by the caller: the tooling module does not depend on Citrus, Maven resolution, a
 * classloader layout, or an editor/MCP implementation. Callers pass the aggregate file name from the index to the
 * function and return its UTF-8 JSON content.
 */
public final class CitrusCatalogMapper {

    private static final int MAX_OPTION_DEPTH = 8;
    private static final String[] COMPOSITIONS = { "allOf", "anyOf", "oneOf" };

    private CitrusCatalogMapper() {
    }

    /**
     * Parses a Citrus catalog index and each catalog aggregate named by it.
     *
     * @param  version       Citrus version used by the caller
     * @param  indexJson     content of the versioned Citrus catalog {@code index.json}
     * @param  catalogReader reads an aggregate JSON file by the {@code file} entry in the index
     * @return               the catalog model
     */
    public static CitrusCatalogModel generateCitrusCatalogModel(
            String version, String indexJson, Function<String, String> catalogReader) {
        if (indexJson == null || indexJson.isBlank()) {
            throw new IllegalArgumentException("Citrus catalog index JSON must not be empty");
        }
        if (catalogReader == null) {
            throw new IllegalArgumentException("Citrus catalog reader must not be null");
        }

        JsonObject index = JsonMapper.deserialize(indexJson);
        JsonObject catalogs = object(index.get("catalogs"));
        if (catalogs == null || catalogs.isEmpty()) {
            throw new IllegalArgumentException("Citrus catalog index has no catalogs");
        }

        CitrusCatalogModel model = new CitrusCatalogModel();
        model.setVersion(version != null && !version.isBlank() ? version : string(index.get("version")));

        for (Map.Entry<String, Object> catalog : catalogs.entrySet()) {
            if (!model.hasCatalog(catalog.getKey())) {
                continue;
            }
            Map<String, CitrusCatalogItemModel> destination = model.getCatalog(catalog.getKey());
            JsonObject descriptor = object(catalog.getValue());
            String file = descriptor != null ? string(descriptor.get("file")) : null;
            if (file == null || file.isBlank()) {
                throw new IllegalArgumentException("Citrus catalog index entry '" + catalog.getKey() + "' has no file");
            }
            String json = catalogReader.apply(file);
            if (json == null || json.isBlank()) {
                throw new IllegalArgumentException("Citrus catalog aggregate is empty: " + file);
            }
            JsonObject aggregate = JsonMapper.deserialize(json);
            for (Map.Entry<String, Object> entry : aggregate.entrySet()) {
                JsonObject definition = object(entry.getValue());
                if (definition != null) {
                    CitrusCatalogItemModel item = readItem(catalog.getKey(), entry.getKey(), definition, model.getVersion());
                    destination.put(item.getName(), item);
                }
            }
        }
        return model;
    }

    private static CitrusCatalogItemModel readItem(
            String catalogType, String catalogName, JsonObject source, String catalogVersion) {
        CitrusCatalogItemModel item = new CitrusCatalogItemModel();
        item.setKind(string(source.get("kind")));
        item.setVersion(orElse(string(source.get("version")), catalogVersion));
        item.setGroup(string(source.get("group")));
        item.setName(qualifiedCatalogName(catalogType, item.getGroup(),
                orElse(string(source.get("name")), catalogName)));
        item.setModule(string(source.get("module")));
        item.setTitle(string(source.get("title")));
        item.setDescription(string(source.get("description")));
        JsonObject schema = object(source.get("propertiesSchema"));
        item.setPropertiesSchema(schema);
        if (schema != null) {
            item.getOptions().addAll(readOptions(schema, 0));
        }
        Object variables = source.get("testVariables");
        if (variables instanceof JsonArray array) {
            item.setTestVariablesDefined(true);
            for (Object value : array) {
                JsonObject variable = object(value);
                if (variable != null) {
                    CitrusCatalogVariableModel model = new CitrusCatalogVariableModel();
                    model.setName(string(variable.get("name")));
                    model.setDescription(string(variable.get("description")));
                    item.getTestVariables().add(model);
                }
            }
        }
        return item;
    }

    /**
     * Citrus stores group-qualified action, container and endpoint names as {@code group-name}; the YAML DSL uses
     * {@code group:name}. Normalize only those catalog kinds and only when the declared group is a true prefix.
     */
    private static String qualifiedCatalogName(String catalogType, String group, String name) {
        if (("actions".equalsIgnoreCase(catalogType) || "containers".equalsIgnoreCase(catalogType)
                || "endpoints".equalsIgnoreCase(catalogType))
                && group != null && !group.isBlank() && name.startsWith(group + "-")) {
            return group + ":" + name.substring(group.length() + 1);
        }
        return name;
    }

    private static List<CitrusCatalogOptionModel> readOptions(JsonObject schema, int depth) {
        List<CitrusCatalogOptionModel> answer = new ArrayList<>();
        if (schema == null || depth >= MAX_OPTION_DEPTH) {
            return answer;
        }

        Map<String, JsonObject> properties = properties(schema, 0);
        Set<String> required = required(schema, 0);
        for (Map.Entry<String, JsonObject> property : properties.entrySet()) {
            JsonObject source = property.getValue();
            CitrusCatalogOptionModel option = new CitrusCatalogOptionModel();
            option.setName(property.getKey());
            option.setTitle(string(value(source, "title", 0)));
            option.setDescription(string(value(source, "description", 0)));
            option.setType(type(source));
            option.setRequired(required.contains(property.getKey()));
            option.setAdvanced(advanced(source));
            option.setDefaultValue(value(source, "default", 0));
            option.setSchema(source);
            option.setEnums(strings(value(source, "enum", 0)));
            JsonObject nested = propertiesSchema(source);
            if (nested != null) {
                option.getOptions().addAll(readOptions(nested, depth + 1));
            }
            answer.add(option);
        }
        return answer;
    }

    private static JsonObject propertiesSchema(JsonObject schema) {
        if (!properties(schema, 0).isEmpty()) {
            return schema;
        }
        JsonObject items = object(schema.get("items"));
        return items != null && !properties(items, 0).isEmpty() ? items : null;
    }

    private static Map<String, JsonObject> properties(JsonObject schema, int depth) {
        Map<String, JsonObject> answer = new LinkedHashMap<>();
        collectProperties(schema, depth, answer);
        return answer;
    }

    private static void collectProperties(JsonObject schema, int depth, Map<String, JsonObject> answer) {
        if (schema == null || depth > MAX_OPTION_DEPTH) {
            return;
        }
        JsonObject direct = object(schema.get("properties"));
        if (direct != null) {
            for (Map.Entry<String, Object> property : direct.entrySet()) {
                JsonObject value = object(property.getValue());
                JsonObject previous = answer.get(property.getKey());
                if (value != null && (previous == null || previous.isEmpty() && !value.isEmpty())) {
                    answer.put(property.getKey(), value);
                }
            }
        }
        for (String composition : COMPOSITIONS) {
            Object branches = schema.get(composition);
            if (branches instanceof JsonArray array) {
                for (Object branch : array) {
                    collectProperties(object(branch), depth + 1, answer);
                }
            }
        }
    }

    private static Set<String> required(JsonObject schema, int depth) {
        Set<String> answer = new LinkedHashSet<>();
        collectRequired(schema, depth, answer);
        return answer;
    }

    private static void collectRequired(JsonObject schema, int depth, Set<String> answer) {
        if (schema == null || depth > MAX_OPTION_DEPTH) {
            return;
        }
        Object required = schema.get("required");
        if (required instanceof JsonArray array) {
            for (Object name : array) {
                if (name != null) {
                    answer.add(name.toString());
                }
            }
        }
        Object branches = schema.get("allOf");
        if (branches instanceof JsonArray array) {
            for (Object branch : array) {
                collectRequired(object(branch), depth + 1, answer);
            }
        }
    }

    private static boolean advanced(JsonObject schema) {
        Object comment = value(schema, "$comment", 0);
        return comment != null && comment.toString().contains("group:advanced");
    }

    private static String type(JsonObject schema) {
        Object type = value(schema, "type", 0);
        if (type instanceof JsonArray types) {
            return String.join(" | ", strings(types));
        }
        if (type != null) {
            return type.toString();
        }
        if (!properties(schema, 0).isEmpty()) {
            return "object";
        }
        if (schema.get("items") != null) {
            return "array";
        }
        return "value";
    }

    /** Reads a schema attribute from the node or an inlined composition branch. */
    private static Object value(JsonObject schema, String name, int depth) {
        if (schema == null || depth > MAX_OPTION_DEPTH) {
            return null;
        }
        Object direct = schema.get(name);
        if (direct != null) {
            return direct;
        }
        for (String composition : COMPOSITIONS) {
            Object branches = schema.get(composition);
            if (branches instanceof JsonArray array) {
                for (Object branch : array) {
                    Object found = value(object(branch), name, depth + 1);
                    if (found != null) {
                        return found;
                    }
                }
            }
        }
        return null;
    }

    private static List<String> strings(Object value) {
        List<String> answer = new ArrayList<>();
        if (value instanceof JsonArray array) {
            for (Object item : array) {
                if (item != null) {
                    answer.add(item.toString());
                }
            }
        }
        return answer;
    }

    private static JsonObject object(Object value) {
        return value instanceof JsonObject json ? json : null;
    }

    private static String string(Object value) {
        return value != null ? value.toString() : null;
    }

    private static String orElse(String value, String fallback) {
        return value != null && !value.isBlank() ? value : fallback;
    }
}
