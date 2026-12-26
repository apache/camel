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
import java.util.List;

import org.apache.camel.util.json.JsonObject;

/** One entry in a Citrus catalog aggregate (action, container, endpoint, function, or matcher). */
public class CitrusCatalogItemModel {

    private String kind;
    private String version;
    private String name;
    private String group;
    private String module;
    private String title;
    private String description;
    private JsonObject propertiesSchema;
    private final List<CitrusCatalogOptionModel> options = new ArrayList<>();
    private final List<CitrusCatalogVariableModel> testVariables = new ArrayList<>();
    private boolean testVariablesDefined;

    public String getKind() {
        return kind;
    }

    public void setKind(String kind) {
        this.kind = kind;
    }

    public String getVersion() {
        return version;
    }

    public void setVersion(String version) {
        this.version = version;
    }

    public String getName() {
        return name;
    }

    public void setName(String name) {
        this.name = name;
    }

    public String getGroup() {
        return group;
    }

    public void setGroup(String group) {
        this.group = group;
    }

    public String getModule() {
        return module;
    }

    public void setModule(String module) {
        this.module = module;
    }

    public String getTitle() {
        return title;
    }

    public void setTitle(String title) {
        this.title = title;
    }

    public String getDescription() {
        return description;
    }

    public void setDescription(String description) {
        this.description = description;
    }

    /** The original JSON Schema for the entry's properties, retained for validators and editor integrations. */
    public JsonObject getPropertiesSchema() {
        return propertiesSchema;
    }

    public void setPropertiesSchema(JsonObject propertiesSchema) {
        this.propertiesSchema = propertiesSchema;
    }

    /** A convenient, typed view of the top-level properties in {@link #getPropertiesSchema()}. */
    public List<CitrusCatalogOptionModel> getOptions() {
        return options;
    }

    public List<CitrusCatalogVariableModel> getTestVariables() {
        return testVariables;
    }

    /** Whether the catalog entry explicitly declares the testVariables field. */
    public boolean isTestVariablesDefined() {
        return testVariablesDefined;
    }

    public void setTestVariablesDefined(boolean testVariablesDefined) {
        this.testVariablesDefined = testVariablesDefined;
    }

    /**
     * A short YAML shape for an action. Values are deliberately type placeholders, not guessed executable values. The
     * catalog name can be group-qualified; the sample restores the nested YAML form.
     */
    public String getYamlSample() {
        if (name == null || name.isBlank()) {
            return "";
        }
        String[] parts = name.split(":");
        StringBuilder yaml = new StringBuilder();
        for (int i = 0; i < parts.length; i++) {
            yaml.append(" ".repeat(i == 0 ? 0 : i * 2));
            if (i == 0) {
                yaml.append("- ");
            }
            yaml.append(parts[i]).append(':').append('\n');
        }
        appendSampleOptions(yaml, selectSampleOptions(options), parts.length * 2, false, 0);
        return yaml.toString();
    }

    private static final int MAX_SAMPLE_LINES = 40;
    private static final int MAX_SAMPLE_DEPTH = 6;
    private static final List<String> HTTP_METHODS = List.of(
            "POST", "GET", "PUT", "PATCH", "DELETE", "HEAD", "OPTIONS", "TRACE");

    /** Select required options first and a small number of useful non-advanced options. */
    private static List<CitrusCatalogOptionModel> selectSampleOptions(List<CitrusCatalogOptionModel> source) {
        List<CitrusCatalogOptionModel> selected = new ArrayList<>();
        for (CitrusCatalogOptionModel option : source) {
            if (option.isRequired()) {
                selected.add(option);
            }
        }

        // The HTTP request schema represents its method as a choice of keys. A sample must
        // show one method, not several mutually exclusive alternatives in the same action.
        boolean hasHttpMethod = source.stream().anyMatch(option -> HTTP_METHODS.contains(option.getName()));
        if (hasHttpMethod && selected.stream().noneMatch(option -> HTTP_METHODS.contains(option.getName()))) {
            for (String method : HTTP_METHODS) {
                CitrusCatalogOptionModel preferred = source.stream()
                        .filter(option -> method.equals(option.getName())).findFirst().orElse(null);
                if (preferred != null) {
                    selected.add(preferred);
                    break;
                }
            }
        }

        for (CitrusCatalogOptionModel option : source) {
            if (selected.size() >= 6) {
                break;
            }
            if (!option.isRequired() && !option.isAdvanced()
                    && !(hasHttpMethod && HTTP_METHODS.contains(option.getName()))) {
                selected.add(option);
            }
        }
        if (selected.isEmpty()) {
            for (CitrusCatalogOptionModel option : source) {
                if (selected.size() >= 4) {
                    break;
                }
                selected.add(option);
            }
        }
        return selected;
    }

    /** Writes an option and its nested object/array-item options with YAML indentation. */
    private static void appendSampleOptions(
            StringBuilder yaml, List<CitrusCatalogOptionModel> selected, int indent, boolean listItem, int depth) {
        if (depth > MAX_SAMPLE_DEPTH || countLines(yaml) >= MAX_SAMPLE_LINES) {
            return;
        }
        boolean firstListProperty = true;
        for (CitrusCatalogOptionModel option : selected) {
            if (countLines(yaml) >= MAX_SAMPLE_LINES) {
                return;
            }
            yaml.append(" ".repeat(indent));
            if (listItem && firstListProperty) {
                yaml.append("- ");
            } else if (listItem) {
                // Continuation properties of the same array item align under its first key.
                yaml.append("  ");
            }
            yaml.append(option.getName()).append(':');
            int keyIndent = indent + (listItem ? 2 : 0);

            List<CitrusCatalogOptionModel> nested = option.getOptions();
            if (nested == null || nested.isEmpty() || depth == MAX_SAMPLE_DEPTH) {
                String type = option.getType() == null || option.getType().isBlank() ? "value" : option.getType();
                yaml.append(" <").append(type).append('>');
                appendDescription(yaml, option.getDescription());
                yaml.append('\n');
            } else {
                appendDescription(yaml, option.getDescription());
                yaml.append('\n');
                boolean array = "array".equalsIgnoreCase(option.getType());
                appendSampleOptions(yaml, selectSampleOptions(nested), keyIndent + 2, array, depth + 1);
            }
            firstListProperty = false;
        }
    }

    private static void appendDescription(StringBuilder yaml, String description) {
        if (description != null && !description.isBlank()) {
            yaml.append(" # ").append(description.replaceAll("\\s+", " ").strip());
        }
    }

    private static int countLines(StringBuilder value) {
        int count = 0;
        for (int i = 0; i < value.length(); i++) {
            if (value.charAt(i) == '\n') {
                count++;
            }
        }
        return count;
    }
}
