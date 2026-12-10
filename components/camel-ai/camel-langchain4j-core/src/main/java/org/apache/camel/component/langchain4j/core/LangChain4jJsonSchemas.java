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
package org.apache.camel.component.langchain4j.core;

import java.util.Map;

import dev.langchain4j.internal.JsonSchemaElementJsonUtils;
import dev.langchain4j.model.chat.request.json.JsonObjectSchema;
import dev.langchain4j.model.chat.request.json.JsonRawSchema;
import dev.langchain4j.model.chat.request.json.JsonSchemaElement;
import org.apache.camel.util.json.DeserializationException;
import org.apache.camel.util.json.JsonObject;
import org.apache.camel.util.json.Jsoner;

/**
 * Converts JSON Schema text into the typed schema elements used by LangChain4j model providers.
 */
public final class LangChain4jJsonSchemas {

    private LangChain4jJsonSchemas() {
    }

    /**
     * Parses a JSON object schema. Known JSON Schema elements are converted to their typed LangChain4j representations
     * so provider integrations that map schema elements (for example Gemini) can handle them. The standard root
     * metadata keywords are removed and retried when they prevent conversion of the root into a
     * {@link JsonObjectSchema}.
     *
     * @param  text                     JSON Schema object as text
     * @return                          the parsed object schema
     * @throws IllegalArgumentException when the text is not valid JSON or its root cannot be represented as an object
     *                                  schema
     */
    public static JsonObjectSchema parseObjectSchema(String text) {
        final Object parsed;
        try {
            parsed = Jsoner.deserialize(text);
        } catch (DeserializationException e) {
            throw new IllegalArgumentException("JSON Schema is not valid JSON", e);
        }

        if (!(parsed instanceof JsonObject root)) {
            String actualType = parsed == null ? "null" : parsed.getClass().getSimpleName();
            throw new IllegalArgumentException("JSON Schema must be a JSON object, but was: " + actualType);
        }

        JsonSchemaElement element = JsonSchemaElementJsonUtils.fromMap(root);
        if (element instanceof JsonObjectSchema objectSchema) {
            return objectSchema;
        }

        JsonObject stripped = stripSchemaMetadata(root);
        if (!stripped.equals(root)) {
            element = JsonSchemaElementJsonUtils.fromMap(stripped);
            if (element instanceof JsonObjectSchema objectSchema) {
                return objectSchema;
            }
        }

        if (element instanceof JsonRawSchema) {
            throw new IllegalArgumentException(
                    "JSON Schema root could not be converted to JsonObjectSchema. Remove unsupported root keywords "
                                               + "such as $schema or schema-valued additionalProperties, or simplify the root schema.");
        }

        String actualType = element == null ? "null" : element.getClass().getSimpleName();
        throw new IllegalArgumentException(
                "JSON Schema root must deserialize to JsonObjectSchema, but was: " + actualType);
    }

    private static JsonObject stripSchemaMetadata(JsonObject root) {
        JsonObject copy = new JsonObject();
        for (Map.Entry<String, Object> entry : root.entrySet()) {
            String key = entry.getKey();
            // Keep schema definitions intact; only remove metadata/annotation keywords.
            if ("$schema".equals(key) || "$id".equals(key) || "title".equals(key) || "$comment".equals(key)) {
                continue;
            }
            copy.put(key, entry.getValue());
        }
        return copy;
    }
}
