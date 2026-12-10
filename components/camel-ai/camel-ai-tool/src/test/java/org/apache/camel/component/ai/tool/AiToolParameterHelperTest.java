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

import java.util.LinkedHashMap;
import java.util.Map;

import org.apache.camel.impl.DefaultCamelContext;
import org.apache.camel.util.json.DeserializationException;
import org.apache.camel.util.json.JsonArray;
import org.apache.camel.util.json.JsonObject;
import org.apache.camel.util.json.Jsoner;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

public class AiToolParameterHelperTest {

    private final DefaultCamelContext camelContext = new DefaultCamelContext();

    @Test
    public void testSplitTags() {
        assertThat(AiToolParameterHelper.splitTags("a,b,c"))
                .as("Splitting comma-separated tags")
                .containsExactly("a", "b", "c");
        assertThat(AiToolParameterHelper.splitTags("single"))
                .as("Single tag without comma")
                .containsExactly("single");
        assertThat(AiToolParameterHelper.splitTags(" a , b , c "))
                .as("Whitespace-padded tags should be trimmed")
                .containsExactly("a", "b", "c");
    }

    @Test
    public void testSplitTagsNullAndEmpty() {
        assertThat(AiToolParameterHelper.splitTags(null))
                .as("Null input should return empty array")
                .isEmpty();
        assertThat(AiToolParameterHelper.splitTags(""))
                .as("Empty string should return empty array")
                .isEmpty();
        assertThat(AiToolParameterHelper.splitTags("   "))
                .as("Blank string should return empty array")
                .isEmpty();
    }

    @Test
    public void testParseSimpleType() {
        Map<String, String> params = Map.of("city", "string");

        Map<String, AiToolParameterHelper.ParameterDef> defs = AiToolParameterHelper.parseParameterMetadata(params);

        assertThat(defs)
                .as("Should parse one parameter")
                .hasSize(1);
        assertThat(defs.get("city"))
                .as("City parameter")
                .satisfies(city -> {
                    assertThat(city.getType()).as("Type").isEqualTo("string");
                    assertThat(city.getDescription()).as("Description").isNull();
                    assertThat(city.isRequired()).as("Required").isFalse();
                });
    }

    @Test
    public void testParseWithDescription() {
        Map<String, String> params = new LinkedHashMap<>();
        params.put("city", "string");
        params.put("city.description", "The city name");

        Map<String, AiToolParameterHelper.ParameterDef> defs = AiToolParameterHelper.parseParameterMetadata(params);

        assertThat(defs)
                .as("Should parse one parameter with description")
                .hasSize(1);
        assertThat(defs.get("city"))
                .as("City parameter")
                .satisfies(city -> {
                    assertThat(city.getType()).as("Type").isEqualTo("string");
                    assertThat(city.getDescription()).as("Description").isEqualTo("The city name");
                });
    }

    @Test
    public void testParseWithRequired() {
        Map<String, String> params = new LinkedHashMap<>();
        params.put("city", "string");
        params.put("city.required", "true");

        Map<String, AiToolParameterHelper.ParameterDef> defs = AiToolParameterHelper.parseParameterMetadata(params);

        assertThat(defs.get("city").isRequired())
                .as("City parameter should be required")
                .isTrue();
    }

    @Test
    public void testParseWithEnum() {
        Map<String, String> params = new LinkedHashMap<>();
        params.put("unit", "string");
        params.put("unit.enum", "celsius,fahrenheit");

        Map<String, AiToolParameterHelper.ParameterDef> defs = AiToolParameterHelper.parseParameterMetadata(params);

        assertThat(defs.get("unit").getEnumValues())
                .as("Unit enum values")
                .isNotNull()
                .containsExactly("celsius", "fahrenheit");
    }

    @Test
    public void testParseMultipleParameters() {
        Map<String, String> params = new LinkedHashMap<>();
        params.put("city", "string");
        params.put("city.description", "The city name");
        params.put("city.required", "true");
        params.put("unit", "string");
        params.put("unit.enum", "celsius,fahrenheit");
        params.put("days", "integer");

        Map<String, AiToolParameterHelper.ParameterDef> defs = AiToolParameterHelper.parseParameterMetadata(params);

        assertThat(defs)
                .as("Should parse all three parameters")
                .hasSize(3)
                .containsKey("city")
                .containsKey("unit")
                .containsKey("days");
        assertThat(defs.get("city").getType()).as("City type").isEqualTo("string");
        assertThat(defs.get("days").getType()).as("Days type").isEqualTo("integer");
    }

    @Test
    public void testBuildJsonSchemaBasic() throws DeserializationException {
        Map<String, String> params = new LinkedHashMap<>();
        params.put("city", "string");
        params.put("city.description", "The city name");
        params.put("city.required", "true");

        String schema = AiToolParameterHelper.buildJsonSchema(params);
        JsonObject root = (JsonObject) Jsoner.deserialize(schema);

        assertThat(root.getString("type"))
                .as("Schema type")
                .isEqualTo("object");
        JsonObject properties = root.getMap("properties");
        JsonObject city = (JsonObject) properties.get("city");
        assertThat(city)
                .as("City property should exist")
                .isNotNull();
        assertThat(city.getString("type"))
                .as("City property type")
                .isEqualTo("string");
        assertThat(city.getString("description"))
                .as("City property description")
                .isEqualTo("The city name");
        JsonArray required = root.getCollection("required");
        assertThat(required)
                .as("Required array should contain city")
                .contains("city");
        assertThat(root.getBoolean("additionalProperties"))
                .as("additionalProperties should be false")
                .isFalse();
    }

    @Test
    public void testBuildJsonSchemaWithEnum() throws DeserializationException {
        Map<String, String> params = new LinkedHashMap<>();
        params.put("unit", "string");
        params.put("unit.enum", "celsius,fahrenheit");

        String schema = AiToolParameterHelper.buildJsonSchema(params);
        JsonObject root = (JsonObject) Jsoner.deserialize(schema);

        JsonObject unitProp = (JsonObject) root.getMap("properties").get("unit");
        JsonArray enumValues = (JsonArray) unitProp.get("enum");
        assertThat(enumValues)
                .as("Unit enum should be present")
                .isNotNull()
                .hasSize(2);
        assertThat(enumValues.get(0))
                .as("First enum value")
                .isEqualTo("celsius");
        assertThat(enumValues.get(1))
                .as("Second enum value")
                .isEqualTo("fahrenheit");
    }

    @Test
    public void testBuildJsonSchemaWithIntegerEnum() {
        Map<String, String> params = new LinkedHashMap<>();
        params.put("level", "integer");
        params.put("level.enum", "1, 2, 3");

        String schema = AiToolParameterHelper.buildJsonSchema(params);

        assertThat(schema)
                .as("Integer enum values should be JSON numbers")
                .contains("\"enum\":[1,2,3]");
    }

    @Test
    public void testBuildJsonSchemaWithEnumDeclaredBeforeType() {
        Map<String, String> params = new LinkedHashMap<>();
        params.put("level.enum", "1,2,3");
        params.put("level", "long");

        String schema = AiToolParameterHelper.buildJsonSchema(params);

        assertThat(schema)
                .as("Enum values should follow the type whatever the option order")
                .contains("\"enum\":[1,2,3]");
    }

    @Test
    public void testBuildJsonSchemaWithNumberEnum() {
        Map<String, String> params = new LinkedHashMap<>();
        params.put("ratio", "number");
        params.put("ratio.enum", "0.5,1,2.25");

        String schema = AiToolParameterHelper.buildJsonSchema(params);

        assertThat(schema)
                .as("Number enum values should be JSON numbers")
                .contains("\"enum\":[0.5,1,2.25]");
    }

    @Test
    public void testBuildJsonSchemaWithBooleanEnum() {
        Map<String, String> params = new LinkedHashMap<>();
        params.put("active", "boolean");
        params.put("active.enum", "true,FALSE");

        String schema = AiToolParameterHelper.buildJsonSchema(params);

        assertThat(schema)
                .as("Boolean enum values should be JSON booleans")
                .contains("\"enum\":[true,false]");
    }

    @Test
    public void testBuildJsonSchemaWithNumericLookingStringEnum() {
        Map<String, String> params = new LinkedHashMap<>();
        params.put("code", "string");
        params.put("code.enum", "1,2,true");

        String schema = AiToolParameterHelper.buildJsonSchema(params);

        assertThat(schema)
                .as("String enum values should stay JSON strings")
                .contains("\"enum\":[\"1\",\"2\",\"true\"]");
    }

    @Test
    public void testBuildJsonSchemaRejectsEnumValueOfAnotherType() {
        Map<String, String> integer = new LinkedHashMap<>();
        integer.put("level", "integer");
        integer.put("level.enum", "1,high");
        assertThatThrownBy(() -> AiToolParameterHelper.buildJsonSchema(integer))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("Enum value 'high' of parameter 'level' is not a valid integer");

        Map<String, String> fraction = new LinkedHashMap<>();
        fraction.put("level", "integer");
        fraction.put("level.enum", "1.5");
        assertThatThrownBy(() -> AiToolParameterHelper.buildJsonSchema(fraction))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("Enum value '1.5' of parameter 'level' is not a valid integer");

        Map<String, String> number = new LinkedHashMap<>();
        number.put("ratio", "number");
        number.put("ratio.enum", "NaN");
        assertThatThrownBy(() -> AiToolParameterHelper.buildJsonSchema(number))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("Enum value 'NaN' of parameter 'ratio' is not a valid number");

        Map<String, String> bool = new LinkedHashMap<>();
        bool.put("active", "boolean");
        bool.put("active.enum", "true,yes");
        assertThatThrownBy(() -> AiToolParameterHelper.buildJsonSchema(bool))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("Enum value 'yes' of parameter 'active' is not a valid boolean");
    }

    @Test
    public void testBuildJsonSchemaTypeMapping() throws DeserializationException {
        Map<String, String> params = new LinkedHashMap<>();
        params.put("count", "integer");
        params.put("score", "number");
        params.put("active", "boolean");
        params.put("name", "string");

        String schema = AiToolParameterHelper.buildJsonSchema(params);
        JsonObject root = (JsonObject) Jsoner.deserialize(schema);
        JsonObject properties = root.getMap("properties");

        assertThat(((JsonObject) properties.get("count")).getString("type"))
                .as("Integer type mapping").isEqualTo("integer");
        assertThat(((JsonObject) properties.get("score")).getString("type"))
                .as("Number type mapping").isEqualTo("number");
        assertThat(((JsonObject) properties.get("active")).getString("type"))
                .as("Boolean type mapping").isEqualTo("boolean");
        assertThat(((JsonObject) properties.get("name")).getString("type"))
                .as("String type mapping").isEqualTo("string");
    }

    @Test
    public void testBuildJsonSchemaNoRequired() throws DeserializationException {
        Map<String, String> params = Map.of("city", "string");

        String schema = AiToolParameterHelper.buildJsonSchema(params);
        JsonObject root = (JsonObject) Jsoner.deserialize(schema);

        assertThat(root.get("required"))
                .as("Schema should not have a required array when no parameter is required")
                .isNull();
    }

    @Test
    public void testBuildJsonSchemaTypeMappingAliases() throws DeserializationException {
        Map<String, String> params = new LinkedHashMap<>();
        params.put("a", "int");
        params.put("b", "long");
        params.put("c", "double");
        params.put("d", "float");
        params.put("e", "bool");

        String schema = AiToolParameterHelper.buildJsonSchema(params);
        JsonObject root = (JsonObject) Jsoner.deserialize(schema);
        JsonObject properties = root.getMap("properties");

        assertThat(((JsonObject) properties.get("a")).getString("type"))
                .as("int alias").isEqualTo("integer");
        assertThat(((JsonObject) properties.get("b")).getString("type"))
                .as("long alias").isEqualTo("integer");
        assertThat(((JsonObject) properties.get("c")).getString("type"))
                .as("double alias").isEqualTo("number");
        assertThat(((JsonObject) properties.get("d")).getString("type"))
                .as("float alias").isEqualTo("number");
        assertThat(((JsonObject) properties.get("e")).getString("type"))
                .as("bool alias").isEqualTo("boolean");
    }

    @Test
    public void testParseDefaultType() {
        Map<String, String> params = Map.of("city.description", "The city name");

        Map<String, AiToolParameterHelper.ParameterDef> defs = AiToolParameterHelper.parseParameterMetadata(params);

        assertThat(defs.get("city").getType())
                .as("Default type should be string when only description is provided")
                .isEqualTo("string");
    }

    @Test
    void testValidateParameterSourceExclusive() {
        assertThatThrownBy(() -> AiToolParameterHelper.validateParameterSourceExclusive(
                Map.of("city", "string"), "{\"type\":\"object\"}"))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("mutually exclusive");
    }

    @Test
    void testExtractTopLevelPropertyNamesFromRawSchema() throws DeserializationException {
        String schema = """
                {
                  "type": "object",
                  "properties": {
                    "customer": { "type": "object" },
                    "items": { "type": "array" }
                  }
                }
                """;

        assertThat(AiToolParameterHelper.extractTopLevelPropertyNames(schema))
                .containsExactlyInAnyOrder("customer", "items");
    }

    @Test
    void testExtractRequiredPropertyNamesFromRawSchema() throws DeserializationException {
        String schema = """
                {
                  "type": "object",
                  "properties": {
                    "customer": { "type": "object" },
                    "items": { "type": "array" }
                  },
                  "required": ["customer"]
                }
                """;

        assertThat(AiToolParameterHelper.extractRequiredPropertyNames(schema))
                .containsExactly("customer");
    }

    @Test
    void testResolveArgSchemaAddsAdditionalPropertiesFalseWhenNotSet() throws Exception {
        String resolved = AiToolParameterHelper.resolveArgSchema(camelContext,
                "{\"type\":\"object\",\"properties\":{\"city\":{\"type\":\"string\"}},\"required\":[\"city\"]}");

        JsonObject root = (JsonObject) Jsoner.deserialize(resolved);
        assertThat(root.get("additionalProperties"))
                .as("additionalProperties: false is added like for parameter.*")
                .isEqualTo(false);
        assertThat((JsonObject) root.get("properties")).containsOnlyKeys("city");
        assertThat((JsonArray) root.get("required")).containsExactly("city");
    }

    @Test
    void testResolveArgSchemaAddsAdditionalPropertiesFalseWithoutRootType() throws Exception {
        String resolved = AiToolParameterHelper.resolveArgSchema(camelContext,
                "{\"properties\":{\"city\":{\"type\":\"string\"}}}");

        JsonObject root = (JsonObject) Jsoner.deserialize(resolved);
        assertThat(root.get("additionalProperties")).isEqualTo(false);
    }

    @Test
    void testResolveArgSchemaKeepsAdditionalPropertiesTrue() throws Exception {
        String resolved = AiToolParameterHelper.resolveArgSchema(camelContext,
                "{\"type\":\"object\",\"properties\":{\"city\":{\"type\":\"string\"}},\"additionalProperties\":true}");

        JsonObject root = (JsonObject) Jsoner.deserialize(resolved);
        assertThat(root.get("additionalProperties"))
                .as("a schema that sets additionalProperties is kept as written")
                .isEqualTo(true);
    }

    @Test
    void testResolveArgSchemaKeepsSchemaValuedAdditionalProperties() throws Exception {
        String resolved = AiToolParameterHelper.resolveArgSchema(camelContext,
                "{\"type\":\"object\",\"properties\":{\"city\":{\"type\":\"string\"}},"
                                                                               + "\"additionalProperties\":{\"type\":\"string\"}}");

        JsonObject root = (JsonObject) Jsoner.deserialize(resolved);
        assertThat((JsonObject) root.get("additionalProperties")).containsEntry("type", "string");
    }

    @Test
    void testResolveArgSchemaDoesNotChangeNestedObjects() throws Exception {
        String resolved = AiToolParameterHelper.resolveArgSchema(camelContext,
                "{\"type\":\"object\",\"properties\":{\"customer\":{\"type\":\"object\","
                                                                               + "\"properties\":{\"id\":{\"type\":\"string\"}}}}}");

        JsonObject root = (JsonObject) Jsoner.deserialize(resolved);
        JsonObject customer = (JsonObject) ((JsonObject) root.get("properties")).get("customer");
        assertThat(customer).doesNotContainKey("additionalProperties");
        assertThat(root.get("additionalProperties")).isEqualTo(false);
    }

    @Test
    void testResolveArgSchemaRejectsJsonNull() {
        assertThatThrownBy(() -> AiToolParameterHelper.resolveArgSchema(camelContext, "null"))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("null");
    }

    @Test
    void testResolveArgSchemaRejectsInvalidJson() {
        assertThatThrownBy(() -> AiToolParameterHelper.resolveArgSchema(camelContext, "{not-json"))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("valid JSON");
    }

    @Test
    void testResolveArgSchemaRejectsNonObjectRootType() {
        assertThatThrownBy(() -> AiToolParameterHelper.resolveArgSchema(camelContext, "{\"type\":\"string\"}"))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("root type must be 'object'");
    }

    @Test
    void testResolveArgSchemaRejectsMissingProperties() {
        assertThatThrownBy(() -> AiToolParameterHelper.resolveArgSchema(camelContext, "{\"type\":\"object\"}"))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("properties map");
    }

    @Test
    void testResolveArgSchemaRejectsEmptyProperties() {
        assertThatThrownBy(() -> AiToolParameterHelper.resolveArgSchema(camelContext,
                "{\"type\":\"object\",\"properties\":{}}"))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("at least one top-level property");
    }

    @Test
    void testResolveArgSchemaRejectsInvalidRequiredArray() {
        assertThatThrownBy(() -> AiToolParameterHelper.resolveArgSchema(camelContext,
                "{\"type\":\"object\",\"properties\":{\"city\":{\"type\":\"string\"}},\"required\":\"city\"}"))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("required must be a JSON array");
    }

    @Test
    void testResolveArgSchemaRejectsUnknownRequiredName() {
        assertThatThrownBy(() -> AiToolParameterHelper.resolveArgSchema(camelContext,
                "{\"type\":\"object\",\"properties\":{\"city\":{\"type\":\"string\"}},\"required\":[\"country\"]}"))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("not declared in properties");
    }

    @Test
    void testExtractTopLevelPropertyNamesRejectsInvalidProperties() {
        assertThatThrownBy(() -> AiToolParameterHelper.extractTopLevelPropertyNames(
                "{\"type\":\"object\",\"properties\":[]}"))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("properties must be a JSON object");
    }

    @Test
    void testValidateOutputSourceExclusive() {
        assertThatThrownBy(() -> AiToolParameterHelper.validateOutputSourceExclusive(
                Map.of("temperature", "number"), "{\"type\":\"object\"}"))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("mutually exclusive");
    }

    @Test
    void testResolveOutputSchemaFromInlineJson() {
        String schema = AiToolParameterHelper.resolveOutputSchema(camelContext, """
                {
                  "type": "object",
                  "properties": {
                    "temperature": { "type": "number" }
                  }
                }
                """);

        assertThat(schema).contains("\"temperature\"");
    }

    @Test
    void testResolveOutputSchemaAllowsNonObjectRootType() {
        String schema = AiToolParameterHelper.resolveOutputSchema(camelContext, "{\"type\":\"string\"}");

        assertThat(schema).contains("\"type\":\"string\"");
    }

    @Test
    void testResolveOutputSchemaFromClasspath() {
        String schema = AiToolParameterHelper.resolveOutputSchema(camelContext,
                "classpath:output-schemas/weather-result.json");

        assertThat(schema).contains("\"temperature\"").contains("\"unit\"");
    }

    @Test
    void testParseStructuredOutputFromJsonString() {
        Object structured = AiToolParameterHelper.parseStructuredOutput("""
                {"temperature":21.5,"unit":"celsius"}
                """);

        assertThat(structured).isInstanceOf(JsonObject.class);
        assertThat(((JsonObject) structured).get("temperature").toString()).isEqualTo("21.5");
        assertThat(((JsonObject) structured).getString("unit")).isEqualTo("celsius");
    }

    @Test
    void testParseStructuredOutputFromMap() {
        Map<String, Object> body = Map.of("temperature", 21.5, "unit", "celsius");

        Object structured = AiToolParameterHelper.parseStructuredOutput(body);

        assertThat(structured).isSameAs(body);
    }

    @Test
    void testParseStructuredOutputRejectsInvalidJsonString() {
        assertThatThrownBy(() -> AiToolParameterHelper.parseStructuredOutput("{not-json"))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("valid JSON");
    }

    @Test
    void testStructuredContentToTextUsesOriginalJsonString() {
        String json = "{\"temperature\":21.5,\"unit\":\"celsius\"}";
        JsonObject structured = (JsonObject) AiToolParameterHelper.parseStructuredOutput(json);

        assertThat(AiToolParameterHelper.structuredContentToText(structured, json)).isEqualTo(json);
    }
}
