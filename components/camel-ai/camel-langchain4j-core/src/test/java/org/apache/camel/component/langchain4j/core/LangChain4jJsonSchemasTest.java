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

import dev.langchain4j.model.chat.request.json.JsonArraySchema;
import dev.langchain4j.model.chat.request.json.JsonEnumSchema;
import dev.langchain4j.model.chat.request.json.JsonObjectSchema;
import dev.langchain4j.model.chat.request.json.JsonReferenceSchema;
import dev.langchain4j.model.chat.request.json.JsonStringSchema;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class LangChain4jJsonSchemasTest {

    @Test
    void parsesNestedObjectsArraysEnumsAndRootMetadata() {
        JsonObjectSchema schema = LangChain4jJsonSchemas.parseObjectSchema("""
                {
                  "$schema": "https://json-schema.org/draft/2020-12/schema",
                  "$id": "https://example.test/person.schema.json",
                  "type": "object",
                  "properties": {
                    "person": {
                      "type": "object",
                      "properties": {"name": {"type": "string"}},
                      "required": ["name"]
                    },
                    "tags": {"type": "array", "items": {"type": "string"}},
                    "status": {"type": "string", "enum": ["new", "active"]}
                  },
                  "required": ["person", "tags"]
                }
                """);

        assertThat(schema.required()).containsExactly("person", "tags");
        assertThat(schema.properties().get("person")).isInstanceOf(JsonObjectSchema.class);
        JsonObjectSchema person = (JsonObjectSchema) schema.properties().get("person");
        assertThat(person.properties().get("name")).isInstanceOf(JsonStringSchema.class);

        assertThat(schema.properties().get("tags")).isInstanceOf(JsonArraySchema.class);
        JsonArraySchema tags = (JsonArraySchema) schema.properties().get("tags");
        assertThat(tags.items()).isInstanceOf(JsonStringSchema.class);

        assertThat(schema.properties().get("status")).isInstanceOf(JsonEnumSchema.class);
        JsonEnumSchema status = (JsonEnumSchema) schema.properties().get("status");
        assertThat(status.enumValues()).containsExactly("new", "active");
    }

    @Test
    void retainsDefinitionsAndReferencesWhenRootMetadataIsPresent() {
        JsonObjectSchema schema = LangChain4jJsonSchemas.parseObjectSchema("""
                {
                  "$schema": "https://json-schema.org/draft/2020-12/schema",
                  "$defs": {
                    "Person": {
                      "type": "object",
                      "properties": {
                        "name": { "type": "string" }
                      },
                      "required": ["name"]
                    }
                  },
                  "type": "object",
                  "properties": {
                    "person": { "$ref": "#/$defs/Person" }
                  },
                  "required": ["person"]
                }
                """);

        assertThat(schema.definitions()).containsKey("Person");
        assertThat(schema.definitions().get("Person")).isInstanceOf(JsonObjectSchema.class);
        JsonObjectSchema person = (JsonObjectSchema) schema.definitions().get("Person");
        assertThat(person.properties().get("name")).isInstanceOf(JsonStringSchema.class);

        assertThat(schema.properties().get("person")).isInstanceOf(JsonReferenceSchema.class);
        JsonReferenceSchema personReference = (JsonReferenceSchema) schema.properties().get("person");
        assertThat(personReference.reference()).isEqualTo("Person");
    }

    @Test
    void rejectsInvalidJson() {
        assertThatThrownBy(() -> LangChain4jJsonSchemas.parseObjectSchema("not-json"))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("JSON Schema is not valid JSON");
    }

    @Test
    void rejectsNonObjectRoots() {
        assertThatThrownBy(() -> LangChain4jJsonSchemas.parseObjectSchema("[]"))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("JSON Schema must be a JSON object, but was: JsonArray");
    }

    @Test
    void rejectsObjectRootThatIsNotAnObjectSchema() {
        assertThatThrownBy(() -> LangChain4jJsonSchemas.parseObjectSchema("{\"type\":\"string\"}"))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("JSON Schema root must deserialize to JsonObjectSchema, but was: JsonStringSchema");
    }
}
