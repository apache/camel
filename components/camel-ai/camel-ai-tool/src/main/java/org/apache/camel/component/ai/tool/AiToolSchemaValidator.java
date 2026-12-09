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
package org.apache.camel.component.ai.tool;

import java.util.List;
import java.util.Locale;
import java.util.stream.Collectors;

import com.networknt.schema.Error;
import com.networknt.schema.Schema;
import com.networknt.schema.SchemaLocation;
import com.networknt.schema.SchemaRegistry;
import com.networknt.schema.SchemaRegistryConfig;
import com.networknt.schema.SpecificationVersion;
import com.networknt.schema.path.PathType;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.json.JsonMapper;

/**
 * Compiled JSON Schema validators for one registered AI tool. Schema instances are created during consumer preparation
 * and are safe to reuse for concurrent tool calls.
 */
final class AiToolSchemaValidator {

    private static final ObjectMapper MAPPER = JsonMapper.builder().build();

    private static final String INPUT_SCHEMA_LOCATION = "urn:camel:ai-tool:input-schema";
    private static final String OUTPUT_SCHEMA_LOCATION = "urn:camel:ai-tool:output-schema";

    private final Schema inputSchema;
    private final Schema outputSchema;

    private AiToolSchemaValidator(String inputSchema, String outputSchema) {
        this.inputSchema = compile(inputSchema, "input", INPUT_SCHEMA_LOCATION);
        this.outputSchema = compile(outputSchema, "output", OUTPUT_SCHEMA_LOCATION);
    }

    static AiToolSchemaValidator create(String inputSchema, String outputSchema) {
        if (isBlank(inputSchema) && isBlank(outputSchema)) {
            return null;
        }
        return new AiToolSchemaValidator(inputSchema, outputSchema);
    }

    String validateInput(Object arguments) {
        return validate(inputSchema, arguments);
    }

    String validateOutput(Object result) {
        return validate(outputSchema, result);
    }

    private static Schema compile(String schemaText, String kind, String schemaLocation) {
        if (isBlank(schemaText)) {
            return null;
        }

        try {
            JsonNode schemaNode = MAPPER.readTree(schemaText);
            if (schemaNode == null || !schemaNode.isObject()) {
                throw new IllegalArgumentException("the schema root must be a JSON object");
            }

            JsonNode declaredDialect = schemaNode.get("$schema");
            SpecificationVersion version = SpecificationVersion.DRAFT_2020_12;
            if (declaredDialect != null) {
                if (!declaredDialect.isString()) {
                    throw new IllegalArgumentException("$schema must be a string containing a supported dialect URI");
                }
                version = resolveDialectVersion(declaredDialect.asString());
            }

            SchemaRegistryConfig config = SchemaRegistryConfig.builder()
                    .locale(Locale.ENGLISH)
                    .formatAssertionsEnabled(true)
                    .pathType(PathType.JSON_PATH)
                    .build();
            SchemaRegistry registry = SchemaRegistry.withDefaultDialect(version,
                    builder -> builder.schemaRegistryConfig(config));

            // Validate the schema document itself against the meta-schema for its declared/default dialect.
            Schema metaSchema = registry.getSchema(SchemaLocation.of(version.getDialectId()));
            List<Error> metaErrors = metaSchema.validate(schemaNode);
            if (!metaErrors.isEmpty()) {
                throw new IllegalArgumentException(
                        "schema is not valid for " + version.getDialectId() + ": "
                                                   + formatErrors(metaErrors));
            }

            // Give each schema a base IRI so relative/local references can be resolved consistently.
            Schema compiled = registry.getSchema(SchemaLocation.of(schemaLocation), schemaNode);
            // NetworkNT can defer reference loading until first validation; force it now so bad references fail route startup.
            compiled.initializeValidators();
            return compiled;
        } catch (Exception e) {
            if (e instanceof IllegalArgumentException iae
                    && iae.getMessage() != null && iae.getMessage().startsWith("Invalid ai-tool ")) {
                throw iae;
            }
            throw new IllegalArgumentException("Invalid ai-tool " + kind + " JSON Schema: " + e.getMessage(), e);
        }
    }

    private static SpecificationVersion resolveDialectVersion(String dialectId) {
        SpecificationVersion version = SpecificationVersion.fromDialectId(dialectId).orElse(null);
        if (version != null) {
            return version;
        }

        // An empty URI fragment is equivalent to omitting the fragment.
        String alternateDialectId = dialectId.endsWith("#")
                ? dialectId.substring(0, dialectId.length() - 1)
                : dialectId + "#";

        return SpecificationVersion.fromDialectId(alternateDialectId)
                .orElseThrow(() -> new IllegalArgumentException(
                        "unsupported JSON Schema dialect in $schema: " + dialectId));
    }

    private static String validate(Schema schema, Object value) {
        if (schema == null) {
            return null;
        }
        final JsonNode instance;
        try {
            instance = MAPPER.valueToTree(value);
        } catch (RuntimeException e) {
            return "$: could not convert value to JSON: " + e.getMessage();
        }
        List<Error> errors = schema.validate(instance);
        return errors.isEmpty() ? null : formatErrors(errors);
    }

    private static String formatErrors(List<Error> errors) {
        return errors.stream()
                .map(error -> {
                    String location = error.getInstanceLocation() != null
                            ? error.getInstanceLocation().toString()
                            : "$";
                    if (location == null || location.isBlank()) {
                        location = "$";
                    }
                    return location + ": " + error.getMessage();
                })
                .collect(Collectors.joining("; "));
    }

    private static boolean isBlank(String value) {
        return value == null || value.isBlank();
    }
}
