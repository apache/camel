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
package org.apache.camel.dsl.jbang.assist;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import org.apache.camel.tooling.model.BaseOptionModel;
import org.apache.camel.tooling.model.MainModel;
import org.apache.camel.util.json.JsonArray;
import org.apache.camel.util.json.JsonObject;

/**
 * The Spring Boot configuration metadata of a project (META-INF/spring-configuration-metadata.json): its properties by
 * name and the values hinted for them. A running application answers with it over the CLI connector, else it is read
 * from the JARs of the project.
 *
 * @param properties the properties by name
 * @param hints      the values hinted for a property, by its name
 */
public record SpringBootMetadata(Map<String, JsonObject> properties, Map<String, List<String>> hints) {

    /**
     * The properties of the Spring Boot configuration metadata a running application answers with (the
     * spring-boot-configuration action of the CLI connector), by name; empty when there are none.
     */
    public static Map<String, JsonObject> parseProperties(JsonObject response) {
        if (response == null) {
            return Map.of();
        }
        Object propsObj = response.get("properties");
        if (!(propsObj instanceof JsonArray arr)) {
            return Map.of();
        }
        Map<String, JsonObject> result = new HashMap<>();
        for (int i = 0; i < arr.size(); i++) {
            Object item = arr.get(i);
            if (item instanceof JsonObject prop) {
                String name = prop.getString("name");
                if (name != null && !name.isEmpty()) {
                    result.put(name, prop);
                }
            }
        }
        return result;
    }

    /** The doc of a Spring Boot property: its description, type and default value, and whether it is deprecated. */
    public static String formatDoc(JsonObject prop) {
        StringBuilder sb = new StringBuilder();
        String description = prop.getString("description");
        if (description != null && !description.isEmpty()) {
            sb.append(OptionDocs.truncateText(description, 80));
        }

        List<String> meta = new ArrayList<>();
        String type = prop.getString("type");
        if (type != null) {
            int lastDot = type.lastIndexOf('.');
            if (lastDot >= 0) {
                type = type.substring(lastDot + 1);
            }
            meta.add(type);
        }
        Object defaultValue = prop.get("defaultValue");
        if (defaultValue != null) {
            meta.add("default: " + defaultValue);
        }
        if (!meta.isEmpty()) {
            if (!sb.isEmpty()) {
                sb.append(" ");
            }
            sb.append("(").append(String.join(", ", meta)).append(")");
        }

        if (Boolean.TRUE.equals(prop.get("deprecated"))) {
            sb.append(" [deprecated]");
        }

        return !sb.isEmpty() ? sb.toString() : null;
    }

    /** A Spring Boot property as an option model, as the Camel main options are. */
    public static BaseOptionModel toOptionModel(JsonObject prop) {
        MainModel.MainOptionModel model = new MainModel.MainOptionModel();
        model.setName(prop.getString("name"));
        model.setDescription(prop.getString("description"));

        String type = prop.getString("type");
        if (type != null) {
            int lastDot = type.lastIndexOf('.');
            if (lastDot >= 0) {
                type = type.substring(lastDot + 1);
            }
            model.setType(type);
        }

        Object defaultValue = prop.get("defaultValue");
        if (defaultValue != null) {
            model.setDefaultValue(defaultValue.toString());
        }

        if (Boolean.TRUE.equals(prop.get("deprecated"))) {
            model.setDeprecated(true);
        }

        return model;
    }
}
