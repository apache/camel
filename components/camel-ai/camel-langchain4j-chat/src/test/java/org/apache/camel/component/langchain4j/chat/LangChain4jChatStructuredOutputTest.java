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
package org.apache.camel.component.langchain4j.chat;

import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import dev.langchain4j.data.message.AiMessage;
import dev.langchain4j.data.message.ChatMessage;
import dev.langchain4j.data.message.SystemMessage;
import dev.langchain4j.data.message.UserMessage;
import dev.langchain4j.model.chat.ChatModel;
import dev.langchain4j.model.chat.request.ChatRequest;
import dev.langchain4j.model.chat.request.ChatRequestParameters;
import dev.langchain4j.model.chat.request.DefaultChatRequestParameters;
import dev.langchain4j.model.chat.request.ResponseFormat;
import dev.langchain4j.model.chat.request.ResponseFormatType;
import dev.langchain4j.model.chat.request.json.JsonObjectSchema;
import dev.langchain4j.model.chat.request.json.JsonSchema;
import dev.langchain4j.model.chat.response.ChatResponse;
import org.apache.camel.Producer;
import org.apache.camel.builder.RouteBuilder;
import org.apache.camel.spi.Registry;
import org.apache.camel.test.junit6.CamelTestSupport;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class LangChain4jChatStructuredOutputTest extends CamelTestSupport {

    private static final String ENDPOINT
            = "langchain4j-chat:test?chatModel=#chatModel&responseFormat=#responseFormat";

    private static final String PERSON_SCHEMA = """
            {
              "$schema": "https://json-schema.org/draft/2020-12/schema",
              "type": "object",
              "properties": {
                "name": {"type": "string"},
                "age": {"type": "integer"}
              },
              "required": ["name", "age"]
            }
            """;

    private static final String ENCODED_PERSON_SCHEMA
            = URLEncoder.encode(PERSON_SCHEMA, StandardCharsets.UTF_8).replace("+", "%20");

    private final RecordingChatModel chatModel = new RecordingChatModel();
    private final ResponseFormat responseFormat = ResponseFormat.builder()
            .type(ResponseFormatType.JSON)
            .jsonSchema(JsonSchema.builder()
                    .name("Person")
                    .rootElement(JsonObjectSchema.builder()
                            .addStringProperty("name")
                            .addIntegerProperty("age")
                            .required("name", "age")
                            .build())
                    .build())
            .build();

    @Override
    protected void bindToRegistry(Registry registry) {
        registry.bind("chatModel", chatModel);
        registry.bind("responseFormat", responseFormat);
    }

    @Override
    protected RouteBuilder createRouteBuilder() {
        return new RouteBuilder() {
            @Override
            public void configure() {
                from("direct:single").to(ENDPOINT);
                from("direct:prompt").to(ENDPOINT + "&chatOperation=CHAT_SINGLE_MESSAGE_WITH_PROMPT");
                from("direct:multiple").to(ENDPOINT + "&chatOperation=CHAT_MULTIPLE_MESSAGES");
                from("direct:plain").to("langchain4j-chat:plain?chatModel=#chatModel");
                from("direct:inline-schema")
                        .to("langchain4j-chat:inline?chatModel=#chatModel&jsonSchema=" + ENCODED_PERSON_SCHEMA);
                from("direct:resource-schema").to(
                        "langchain4j-chat:resource?chatModel=#chatModel&jsonSchema=resource:classpath:person-schema.json");
            }
        };
    }

    @Test
    void responseFormatIsAppliedToEveryChatOperation() {
        String expectedResponse = "{\"name\":\"Camel\",\"age\":4}";

        assertThat(template.requestBody("direct:single", "Describe Camel", String.class))
                .isEqualTo(expectedResponse);

        template.requestBodyAndHeader(
                "direct:prompt",
                Map.of("name", "Camel"),
                LangChain4jChatHeaders.PROMPT_TEMPLATE,
                "Return a person named {{name}} as JSON.",
                String.class);

        List<ChatMessage> conversation = new ArrayList<>();
        conversation.add(new SystemMessage("Answer using the supplied JSON Schema."));
        conversation.add(new UserMessage("Describe Camel."));
        template.requestBody("direct:multiple", conversation, String.class);

        assertThat(chatModel.requests).hasSize(3)
                .allSatisfy(request -> {
                    assertThat(request.responseFormat()).isEqualTo(responseFormat);
                    // The format must be merged with, not replace, the model's defaults.
                    assertThat(request.temperature()).isEqualTo(0.2);
                });
        assertThat(chatModel.requests.get(0).messages()).hasSize(1);
        assertThat(chatModel.requests.get(1).messages()).hasSize(1);
        assertThat(chatModel.requests.get(2).messages()).hasSize(2);
    }

    @Test
    void responseFormatIsAppliedToInlineJsonSchema() {
        template.requestBody("direct:inline-schema", "Describe a person", String.class);

        assertThat(chatModel.requests).hasSize(1);
        assertPersonSchema(chatModel.requests.get(0));
    }

    @Test
    void responseFormatIsAppliedToClasspathJsonSchema() {
        template.requestBody("direct:resource-schema", "Describe a person", String.class);

        assertThat(chatModel.requests).hasSize(1);
        assertPersonSchema(chatModel.requests.get(0));
    }

    @Test
    void invalidJsonSchemaFailsWhenProducerStarts() throws Exception {
        assertProducerStartFails(
                "langchain4j-chat:invalid?chatModel=#chatModel&jsonSchema=not-json",
                "JSON Schema is not valid JSON");
    }

    @Test
    void nonObjectJsonSchemaRootFailsWhenProducerStarts() throws Exception {
        assertProducerStartFails(
                "langchain4j-chat:invalid-root?chatModel=#chatModel&jsonSchema=%5B%5D",
                "JSON Schema must be a JSON object, but was: JsonArray");
    }

    @Test
    void missingJsonSchemaResourceFailsWhenProducerStarts() throws Exception {
        assertProducerStartFails(
                "langchain4j-chat:missing-resource?chatModel=#chatModel&jsonSchema=resource:classpath:missing-person-schema.json",
                "resource:classpath:missing-person-schema.json");
    }

    @Test
    void responseFormatAndJsonSchemaCannotBothBeConfigured() throws Exception {
        assertProducerStartFails(
                "langchain4j-chat:both?chatModel=#chatModel&responseFormat=#responseFormat&jsonSchema=" + ENCODED_PERSON_SCHEMA,
                "Set either responseFormat or jsonSchema, not both");
    }

    @Test
    void noStructuredOutputOptionsKeepTheDefaultRequestUnchanged() {
        template.requestBody("direct:plain", "Hello", String.class);

        assertThat(chatModel.requests).singleElement()
                .satisfies(request -> assertThat(request.responseFormat()).isNull());
    }

    private static void assertPersonSchema(ChatRequest request) {
        assertThat(request.responseFormat()).isNotNull();
        assertThat(request.responseFormat().type()).isEqualTo(ResponseFormatType.JSON);
        assertThat(request.responseFormat().jsonSchema().name()).isEqualTo("camel_schema");
        assertThat(request.responseFormat().jsonSchema().rootElement()).isInstanceOf(JsonObjectSchema.class);
        JsonObjectSchema root = (JsonObjectSchema) request.responseFormat().jsonSchema().rootElement();
        assertThat(root.properties()).containsKeys("name", "age");
        assertThat(root.required()).containsExactly("name", "age");
    }

    private void assertProducerStartFails(String endpointUri, String expectedMessage) throws Exception {
        Producer producer = context.getEndpoint(endpointUri).createProducer();
        assertThatThrownBy(producer::start).hasStackTraceContaining(expectedMessage);
    }

    private static final class RecordingChatModel implements ChatModel {
        private final List<ChatRequest> requests = new ArrayList<>();

        @Override
        public ChatRequestParameters defaultRequestParameters() {
            return DefaultChatRequestParameters.builder().temperature(0.2).build();
        }

        @Override
        public ChatResponse doChat(ChatRequest request) {
            requests.add(request);
            return ChatResponse.builder()
                    .aiMessage(AiMessage.from("{\"name\":\"Camel\",\"age\":4}"))
                    .build();
        }
    }
}
