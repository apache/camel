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

import java.util.HashMap;
import java.util.List;
import java.util.Map;

import org.apache.camel.Exchange;
import org.apache.camel.builder.RouteBuilder;
import org.apache.camel.impl.DefaultCamelContext;
import org.apache.camel.support.DefaultExchange;
import org.apache.camel.test.junit6.CamelTestSupport;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class AiToolSchemaValidationTest extends CamelTestSupport {

    private static final String TAG = "schema-validation";

    @Override
    protected RouteBuilder createRouteBuilder() {
        return new RouteBuilder() {
            @Override
            public void configure() {
                from("ai-tool:validatedInput?tags=" + TAG
                     + "&argSchema=classpath:arg-schemas/validation-input.json")
                        .process(exchange -> {
                            exchange.setProperty("toolRouteInvoked", true);
                            exchange.getMessage().setBody("input route invoked");
                        });

                from("ai-tool:flatInput?tags=" + TAG
                     + "&parameter.count=integer"
                     + "&parameter.mode=string"
                     + "&parameter.mode.enum=fast,slow")
                        .setBody(constant("flat route invoked"));

                from("ai-tool:numericEnum?tags=" + TAG
                     + "&parameter.level=integer"
                     + "&parameter.level.enum=1,2,3")
                        .setBody(constant("numeric enum route invoked"));

                from("ai-tool:customFormatInput?tags=" + TAG
                     + "&argSchema=classpath:arg-schemas/custom-format-input.json")
                        .setBody(constant("custom format accepted"));

                from("ai-tool:draft7Input?tags=" + TAG
                     + "&argSchema=classpath:arg-schemas/draft-07-input.json")
                        .setBody(constant("draft-07 accepted"));

                from("ai-tool:invalidOutput?tags=" + TAG
                     + "&outputSchema=classpath:output-schemas/weather-result.json")
                        .setBody(constant("{\"temperature\":\"warm\",\"unit\":\"kelvin\"}"));

                from("ai-tool:validOutput?tags=" + TAG
                     + "&outputSchema=classpath:output-schemas/weather-result.json")
                        .setBody(constant("{\"temperature\":21,\"unit\":\"celsius\"}"));

                from("ai-tool:looseInput?tags=" + TAG
                     + "&argSchema=classpath:arg-schemas/validation-input.json"
                     + "&schemaValidationEnabled=false")
                        .setBody(constant("legacy route invoked"));
            }
        };
    }

    @Test
    void rejectsNestedTypeMismatchBeforeInvokingRoute() {
        Exchange exchange = new DefaultExchange(context);
        Map<String, Object> arguments = validArguments();
        arguments.put("address", Map.of("zip", 90210));

        AiToolResult result = execute("validatedInput", arguments, exchange);

        assertThat(result).isInstanceOf(AiToolResult.ArgumentError.class);
        String message = ((AiToolResult.ArgumentError) result).message();
        assertThat(message).contains("$.address.zip").contains("string");
        assertThat(exchange.getProperty("toolRouteInvoked")).isNull();
    }

    @Test
    void validatesFormatEnumAndNestedArrayValues() {
        Exchange exchange = new DefaultExchange(context);
        Map<String, Object> arguments = validArguments();
        arguments.put("contact", Map.of("email", "not-an-email"));
        arguments.put("status", "pending");
        arguments.put("items", List.of(Map.of("quantity", "many")));

        AiToolResult result = execute("validatedInput", arguments, exchange);

        assertThat(result).isInstanceOf(AiToolResult.ArgumentError.class);
        String message = ((AiToolResult.ArgumentError) result).message();
        assertThat(message).contains("$.contact.email").contains("$.status").contains("$.items[0].quantity");
        assertThat(exchange.getProperty("toolRouteInvoked")).isNull();
    }

    @Test
    void validatesGeneratedParameterSchema() {
        AiToolResult result = execute("flatInput", Map.of("count", "many", "mode", "fast"),
                new DefaultExchange(context));

        assertThat(result).isInstanceOf(AiToolResult.ArgumentError.class);
        assertThat(((AiToolResult.ArgumentError) result).message()).contains("$.count").contains("integer");
    }

    @Test
    void acceptsValidArgumentsAndInvokesRouteIncludingEmailFormat() {
        Exchange exchange = new DefaultExchange(context);

        AiToolResult result = execute("validatedInput", validArguments(), exchange);

        assertThat(result).isInstanceOf(AiToolResult.Success.class);
        assertThat(exchange.getProperty("toolRouteInvoked")).isEqualTo(true);
        assertThat(((AiToolResult.Success) result).value()).isEqualTo("input route invoked");
    }

    @Test
    void acceptsValidStructuredOutput() {
        AiToolResult result = execute("validOutput", Map.of(), new DefaultExchange(context));

        assertThat(result).isInstanceOf(AiToolResult.Success.class);
        assertThat(((AiToolResult.Success) result).value())
                .contains("\"temperature\":21")
                .contains("\"unit\":\"celsius\"");
    }

    @Test
    void validatesNumericEnumsUsingTheDeclaredIntegerType() {
        AiToolResult valid = execute("numericEnum", Map.of("level", 2), new DefaultExchange(context));
        assertThat(valid).isInstanceOf(AiToolResult.Success.class);

        AiToolResult invalid = execute("numericEnum", Map.of("level", 4), new DefaultExchange(context));
        assertThat(invalid).isInstanceOf(AiToolResult.ArgumentError.class);
        assertThat(((AiToolResult.ArgumentError) invalid).message()).contains("$.level").contains("enumeration");
    }

    @Test
    void leavesUnknownCustomFormatAsAnAnnotation() {
        AiToolResult result = execute("customFormatInput", Map.of("amount", "not-a-currency"),
                new DefaultExchange(context));

        assertThat(result).isInstanceOf(AiToolResult.Success.class);
    }

    @Test
    void honorsDraft7DeclaredByTheSchema() {
        AiToolResult valid = execute(
                "draft7Input", Map.of("codes", List.of("CAMEL")), new DefaultExchange(context));
        assertThat(valid).isInstanceOf(AiToolResult.Success.class);

        AiToolResult invalid = execute(
                "draft7Input", Map.of("codes", List.of("CAMEL", "TOO_MANY")), new DefaultExchange(context));
        assertThat(invalid).isInstanceOf(AiToolResult.ArgumentError.class);
    }

    @Test
    void acceptsDraft2020DialectUriWithEmptyFragment() {
        AiToolSchemaValidator validator = AiToolSchemaValidator.create("""
                {
                  "$schema": "https://json-schema.org/draft/2020-12/schema#",
                  "type": "object",
                  "properties": {
                    "value": { "type": "string" }
                  }
                }
                """, null);

        assertThat(validator).isNotNull();
        assertThat(validator.validateInput(Map.of("value", "CAMEL"))).isNull();
    }

    @Test
    void rejectsStructuredOutputWithGenericToolErrorWithoutExposingValidationDetails() {
        AiToolResult result = execute("invalidOutput", Map.of(), new DefaultExchange(context));

        assertThat(result).isInstanceOf(AiToolResult.ExecutionError.class);
        AiToolResult.ExecutionError error = (AiToolResult.ExecutionError) result;
        assertThat(error.message()).isEqualTo("Tool result does not conform to the declared output schema");
        assertThat(error.cause().getMessage())
                .isEqualTo("Tool result does not conform to the declared output schema");
    }

    @Test
    void explicitOptOutRetainsPreviousPermissiveBehavior() {
        Map<String, Object> arguments = validArguments();
        arguments.put("address", Map.of("zip", 90210));
        arguments.put("contact", Map.of("email", "not-an-email"));
        arguments.put("status", "pending");

        AiToolResult result = execute("looseInput", arguments, new DefaultExchange(context));

        assertThat(result).isInstanceOf(AiToolResult.Success.class);
        assertThat(((AiToolResult.Success) result).value()).isEqualTo("legacy route invoked");
    }

    @Test
    void invalidInputSchemaPreventsRouteStartup() throws Exception {
        assertRouteStartupFails(
                "ai-tool:brokenInput?tags=startup&argSchema=classpath:arg-schemas/invalid-input-schema.json",
                "Invalid ai-tool input JSON Schema");
    }

    @Test
    void invalidOutputSchemaPreventsRouteStartup() throws Exception {
        assertRouteStartupFails(
                "ai-tool:brokenOutput?tags=startup&outputSchema=classpath:output-schemas/invalid-output-schema.json",
                "Invalid ai-tool output JSON Schema");
    }

    @Test
    void unsupportedSchemaDialectPreventsRouteStartup() throws Exception {
        assertRouteStartupFails(
                "ai-tool:unsupportedDialect?tags=startup&argSchema=classpath:arg-schemas/unsupported-dialect-input.json",
                "unsupported JSON Schema dialect");
    }

    @Test
    void invalidTypedEnumPreventsRouteStartup() throws Exception {
        assertRouteStartupFails(
                "ai-tool:invalidNumericEnum?tags=startup&parameter.level=integer&parameter.level.enum=one,two",
                "Invalid enum value 'one' for parameter 'level' of type 'integer'");
    }

    private AiToolResult execute(String name, Map<String, Object> arguments, Exchange exchange) {
        AiToolSpec spec = AiToolRegistry.getOrCreate(context).getToolsByTag(TAG).stream()
                .filter(candidate -> name.equals(candidate.getName()))
                .findFirst()
                .orElseThrow(() -> new AssertionError("Tool not found: " + name));
        return AiToolExecutor.execute(spec, arguments, exchange);
    }

    private static Map<String, Object> validArguments() {
        return new HashMap<>(
                Map.of(
                        "address", Map.of("zip", "90210"),
                        "contact", Map.of("email", "valid@example.com"),
                        "status", "active",
                        "items", List.of(Map.of("quantity", 2))));
    }

    private static void assertRouteStartupFails(String endpointUri, String expectedMessage) throws Exception {
        DefaultCamelContext brokenContext = new DefaultCamelContext();
        try {
            brokenContext.addRoutes(new RouteBuilder() {
                @Override
                public void configure() {
                    from(endpointUri).setBody(constant("must not start"));
                }
            });
            assertThatThrownBy(brokenContext::start)
                    .hasStackTraceContaining(expectedMessage);
        } finally {
            try {
                brokenContext.stop();
            } catch (Exception ignored) {
                // Preserve the startup assertion; shutdown after a failed startup is best effort.
            }
        }
    }
}
