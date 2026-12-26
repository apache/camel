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

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;

/**
 * The Citrus catalog for one Citrus version.
 * <p>
 * The maps use the names from the catalog JSON as keys. In particular, action names may be qualified with group names,
 * such as {@code http:sendRequest} or {@code camel:cli:verify}.
 */
public class CitrusCatalogModel {

    private String version;
    private final Map<String, CitrusCatalogItemModel> actions = new LinkedHashMap<>();
    private final Map<String, CitrusCatalogItemModel> containers = new LinkedHashMap<>();
    private final Map<String, CitrusCatalogItemModel> endpoints = new LinkedHashMap<>();
    private final Map<String, CitrusCatalogItemModel> functions = new LinkedHashMap<>();
    private final Map<String, CitrusCatalogItemModel> validationMatchers = new LinkedHashMap<>();
    private final Map<String, CitrusCatalogItemModel> validators = new LinkedHashMap<>();
    private final Map<String, CitrusCatalogItemModel> infraServices = new LinkedHashMap<>();

    public String getVersion() {
        return version;
    }

    public void setVersion(String version) {
        this.version = version;
    }

    public Map<String, CitrusCatalogItemModel> getActions() {
        return actions;
    }

    public Map<String, CitrusCatalogItemModel> getContainers() {
        return containers;
    }

    public Map<String, CitrusCatalogItemModel> getEndpoints() {
        return endpoints;
    }

    public Map<String, CitrusCatalogItemModel> getFunctions() {
        return functions;
    }

    public Map<String, CitrusCatalogItemModel> getValidationMatchers() {
        return validationMatchers;
    }

    public Map<String, CitrusCatalogItemModel> getValidators() {
        return validators;
    }

    public Map<String, CitrusCatalogItemModel> getInfraServices() {
        return infraServices;
    }

    public boolean isEmpty() {
        return actions.isEmpty() && containers.isEmpty() && endpoints.isEmpty() && functions.isEmpty()
                && validationMatchers.isEmpty() && validators.isEmpty() && infraServices.isEmpty();
    }

    /** Whether the index category is represented by this model. */
    public boolean hasCatalog(String category) {
        if (category == null) {
            return false;
        }
        String key = category.replace("-", "").replace("_", "").toLowerCase(Locale.ROOT);
        return switch (key) {
            case "action", "actions", "testaction", "testactions", "container", "containers", "endpoint", "endpoints",
                    "function", "functions", "validationmatcher", "validationmatchers", "matcher", "matchers",
                    "validator", "validators", "infraservice", "infraservices" ->
                true;
            default -> false;
        };
    }

    /**
     * Gets a catalog map by its index key. Both the JSON spelling and common plural spellings are accepted. An unknown
     * category returns an immutable empty map.
     */
    public Map<String, CitrusCatalogItemModel> getCatalog(String category) {
        if (category == null) {
            return Collections.emptyMap();
        }
        String key = category.replace("-", "").replace("_", "").toLowerCase(Locale.ROOT);
        return switch (key) {
            case "action", "actions", "testaction", "testactions" -> actions;
            case "container", "containers" -> containers;
            case "endpoint", "endpoints" -> endpoints;
            case "function", "functions" -> functions;
            case "validationmatcher", "validationmatchers", "matcher", "matchers" -> validationMatchers;
            case "validator", "validators" -> validators;
            case "infraservice", "infraservices" -> infraServices;
            default -> Collections.emptyMap();
        };
    }
}
