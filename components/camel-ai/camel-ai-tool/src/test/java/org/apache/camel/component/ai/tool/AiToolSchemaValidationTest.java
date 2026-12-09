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

                from("ai-tool:invalidOutput?tags=" + TAG
                     + "&outputSchema=classpath:output-schemas/weather-result.json")
                        .setBody(constant("{\"temperature\":\"warm\",\"unit\":\"kelvin\"}"));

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
        arguments = new java.util.HashMap<>(arguments);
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
        Map<String, Object> arguments = new java.util.HashMap<>(validArguments());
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
    void rejectsStructuredOutputWithGenericToolErrorAndLogsDetailsOnCause() {
        AiToolResult result = execute("invalidOutput", Map.of(), new DefaultExchange(context));

        assertThat(result).isInstanceOf(AiToolResult.ExecutionError.class);
        AiToolResult.ExecutionError error = (AiToolResult.ExecutionError) result;
        assertThat(error.message()).isEqualTo("Tool result does not conform to the declared output schema");
        assertThat(error.cause().getMessage())
                .isEqualTo("Tool result does not conform to the declared output schema");
    }

    @Test
    void explicitOptOutRetainsPreviousPermissiveBehavior() {
        Map<String, Object> arguments = new java.util.HashMap<>(validArguments());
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

    private AiToolResult execute(String name, Map<String, Object> arguments, Exchange exchange) {
        AiToolSpec spec = AiToolRegistry.getOrCreate(context).getToolsByTag(TAG).stream()
                .filter(candidate -> name.equals(candidate.getName()))
                .findFirst()
                .orElseThrow(() -> new AssertionError("Tool not found: " + name));
        return AiToolExecutor.execute(spec, arguments, exchange);
    }

    private static Map<String, Object> validArguments() {
        return new java.util.HashMap<>(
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
