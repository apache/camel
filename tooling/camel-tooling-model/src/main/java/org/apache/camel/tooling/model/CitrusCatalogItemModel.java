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
}
