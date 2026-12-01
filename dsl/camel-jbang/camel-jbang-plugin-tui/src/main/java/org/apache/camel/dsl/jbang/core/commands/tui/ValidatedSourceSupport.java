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
package org.apache.camel.dsl.jbang.core.commands.tui;

import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;

import org.apache.camel.util.json.JsonObject;

/** Retains source accepted by the shared Camel source validator for the final TUI answer. */
final class ValidatedSourceSupport {
    private final Map<String, String> sources = new LinkedHashMap<>();

    void capture(String toolName, JsonObject arguments, String result) {
        if (!TuiToolRegistry.VALIDATE_TOOL.equals(toolName) || !validationSucceeded(result) || arguments == null) {
            return;
        }
        String content = arguments.getString("content");
        if (content != null && !content.isBlank()) {
            String file = arguments.getString("file");
            if (file == null || file.isBlank()) {
                file = "routes.camel.yaml";
            }
            sources.put(file, content);
        }
    }

    String append(String answer) {
        return withValidatedSources(answer, sources);
    }

    static boolean validationSucceeded(String result) {
        return result != null && java.util.regex.Pattern.compile("\"valid\"\\s*:\\s*true(?=\\s*[,}])")
                .matcher(result).find();
    }

    static String withValidatedSources(String answer, Map<String, String> validatedSources) {
        if (validatedSources == null || validatedSources.isEmpty()) {
            return answer;
        }
        StringBuilder result = new StringBuilder(answer == null ? "" : answer.stripTrailing());
        for (Map.Entry<String, String> entry : validatedSources.entrySet()) {
            String file = entry.getKey() == null || entry.getKey().isBlank()
                    ? "routes.camel.yaml" : entry.getKey();
            String source = entry.getValue();
            if (source == null || source.isBlank() || result.indexOf(source.strip()) >= 0) {
                continue;
            }
            if (result.length() > 0) {
                result.append("\n\n");
            }
            result.append("Validated source (`").append(file).append("`):\n```")
                    .append(sourceLanguage(file)).append("\n")
                    .append(source.stripTrailing()).append("\n```");
        }
        return result.toString();
    }

    private static String sourceLanguage(String file) {
        String lower = file == null ? "" : file.toLowerCase(Locale.ROOT);
        if (lower.endsWith(".yaml") || lower.endsWith(".yml"))
            return "yaml";
        if (lower.endsWith(".properties"))
            return "properties";
        if (lower.endsWith(".java"))
            return "java";
        if (lower.endsWith(".xml"))
            return "xml";
        if (lower.endsWith(".json"))
            return "json";
        if (lower.endsWith(".sql"))
            return "sql";
        return "";
    }
}
