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

import java.io.InputStream;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import dev.langchain4j.data.message.AiMessage;
import dev.langchain4j.data.message.ChatMessage;
import dev.langchain4j.data.message.UserMessage;
import dev.langchain4j.model.chat.ChatModel;
import dev.langchain4j.model.chat.request.ChatRequest;
import dev.langchain4j.model.chat.request.ResponseFormat;
import dev.langchain4j.model.chat.request.ResponseFormatType;
import dev.langchain4j.model.chat.request.json.JsonSchema;
import dev.langchain4j.model.chat.response.ChatResponse;
import dev.langchain4j.model.input.Prompt;
import dev.langchain4j.model.input.PromptTemplate;
import dev.langchain4j.model.output.TokenUsage;
import dev.langchain4j.rag.content.Content;
import dev.langchain4j.rag.content.injector.ContentInjector;
import dev.langchain4j.rag.content.injector.DefaultContentInjector;
import org.apache.camel.Exchange;
import org.apache.camel.InvalidPayloadException;
import org.apache.camel.Message;
import org.apache.camel.NoSuchHeaderException;
import org.apache.camel.component.ai.observability.GenAiErrorSupport;
import org.apache.camel.component.ai.observability.GenAiModelResolver;
import org.apache.camel.component.ai.observability.GenAiObservability;
import org.apache.camel.component.ai.observability.GenAiObservation;
import org.apache.camel.component.ai.observability.GenAiObservationContext;
import org.apache.camel.component.ai.observability.GenAiOperationName;
import org.apache.camel.component.ai.observability.GenAiUsage;
import org.apache.camel.component.langchain4j.core.LangChain4jJsonSchemas;
import org.apache.camel.component.langchain4j.core.LangChain4jTracing;
import org.apache.camel.support.DefaultProducer;
import org.apache.camel.support.ResourceHelper;
import org.apache.camel.util.ObjectHelper;

import static org.apache.camel.component.langchain4j.chat.LangChain4jChatHeaders.AUGMENTED_DATA;

public class LangChain4jChatProducer extends DefaultProducer {

    private final LangChain4jChatEndpoint endpoint;

    private ChatModel chatModel;

    private ResponseFormat responseFormat;

    public LangChain4jChatProducer(LangChain4jChatEndpoint endpoint) {
        super(endpoint);
        this.endpoint = endpoint;
    }

    @Override
    public void process(Exchange exchange) throws Exception {

        var operation = this.endpoint.getConfiguration().getChatOperation();

        if (LangChain4jChatOperations.CHAT_SINGLE_MESSAGE.equals(operation)) {
            processSingleMessage(exchange);
        } else if (LangChain4jChatOperations.CHAT_SINGLE_MESSAGE_WITH_PROMPT.equals(operation)) {
            processSingleMessageWithPrompt(exchange);
        } else if (LangChain4jChatOperations.CHAT_MULTIPLE_MESSAGES.equals(operation)) {
            processMultipleMessages(exchange);
        }
    }

    @SuppressWarnings("unchecked")
    private void processSingleMessageWithPrompt(Exchange exchange) throws NoSuchHeaderException, InvalidPayloadException {
        final String promptTemplate = exchange.getIn().getHeader(LangChain4jChatHeaders.PROMPT_TEMPLATE, String.class);
        if (promptTemplate == null) {
            throw new NoSuchHeaderException(
                    "The prompt template is a required header: " + LangChain4jChatHeaders.PROMPT_TEMPLATE, exchange,
                    LangChain4jChatHeaders.PROMPT_TEMPLATE);
        }

        Map<String, Object> variables = (Map<String, Object>) exchange.getIn().getMandatoryBody(Map.class);

        var response = sendWithPromptTemplate(promptTemplate, variables, exchange);

        populateResponse(response, exchange);
    }

    private void processSingleMessage(Exchange exchange) throws InvalidPayloadException {
        final var body = exchange.getIn().getMandatoryBody();

        ChatMessage userMessage;
        if (body instanceof ChatMessage cm) {
            userMessage = cm;
        } else {
            String text = exchange.getIn().getMandatoryBody(String.class);
            userMessage = new UserMessage(text);
        }

        populateResponse(sendChatMessage(userMessage, exchange), exchange);
    }

    @SuppressWarnings("unchecked")
    private void processMultipleMessages(Exchange exchange) throws InvalidPayloadException {
        List<ChatMessage> messages = exchange.getIn().getMandatoryBody(List.class);
        populateResponse(sendListChatMessage(messages, exchange), exchange);
    }

    @Override
    protected void doStart() throws Exception {
        super.doStart();
        LangChain4jChatConfiguration configuration = endpoint.getConfiguration();
        this.chatModel = configuration.getChatModel();
        ObjectHelper.notNull(chatModel, "chatModel");

        if (ObjectHelper.isNotEmpty(configuration.getJsonSchema())) {
            if (configuration.getResponseFormat() != null) {
                throw new IllegalArgumentException("Set either responseFormat or jsonSchema, not both");
            }
            String schemaText = loadSchema(configuration.getJsonSchema());
            this.responseFormat = ResponseFormat.builder()
                    .type(ResponseFormatType.JSON)
                    .jsonSchema(JsonSchema.builder()
                            .name("camel_schema")
                            .rootElement(LangChain4jJsonSchemas.parseObjectSchema(schemaText))
                            .build())
                    .build();
        } else {
            this.responseFormat = configuration.getResponseFormat();
        }
    }

    private String loadSchema(String schema) throws Exception {
        String resolved = endpoint.getCamelContext().resolvePropertyPlaceholders(schema);
        if (ResourceHelper.hasScheme(resolved)) {
            try (InputStream inputStream = ResourceHelper.resolveMandatoryResourceAsInputStream(
                    endpoint.getCamelContext(), resolved)) {
                return endpoint.getCamelContext().getTypeConverter().mandatoryConvertTo(String.class, inputStream);
            }
        }
        return resolved;
    }

    private void populateResponse(String response, Exchange exchange) {
        exchange.getMessage().setBody(response);
    }

    private void populateTokenUsageHeaders(ChatResponse chatResponse, Exchange exchange, String requestModel) {
        Message message = exchange.getMessage();

        if (requestModel != null) {
            message.setHeader(LangChain4jChatHeaders.REQUEST_MODEL, requestModel);
        }

        if (chatResponse.finishReason() != null) {
            message.setHeader(LangChain4jChatHeaders.FINISH_REASON, chatResponse.finishReason());
        }

        // a count of an earlier call on the same message must not pass for the usage of this one
        message.removeHeader(LangChain4jChatHeaders.INPUT_TOKEN_COUNT);
        message.removeHeader(LangChain4jChatHeaders.OUTPUT_TOKEN_COUNT);
        message.removeHeader(LangChain4jChatHeaders.TOTAL_TOKEN_COUNT);
        TokenUsage tokenUsage = chatResponse.tokenUsage();
        if (tokenUsage != null) {
            if (tokenUsage.inputTokenCount() != null) {
                message.setHeader(LangChain4jChatHeaders.INPUT_TOKEN_COUNT, tokenUsage.inputTokenCount());
            }
            if (tokenUsage.outputTokenCount() != null) {
                message.setHeader(LangChain4jChatHeaders.OUTPUT_TOKEN_COUNT, tokenUsage.outputTokenCount());
            }
            if (tokenUsage.totalTokenCount() != null) {
                message.setHeader(LangChain4jChatHeaders.TOTAL_TOKEN_COUNT, tokenUsage.totalTokenCount());
            }
        }

        String responseModel = GenAiModelResolver.resolveResponseModelName(
                exchange.getContext().getClassResolver(), chatResponse, requestModel);
        if (responseModel != null) {
            message.setHeader(LangChain4jChatHeaders.RESPONSE_MODEL, responseModel);
        }
    }

    /**
     * Send a ChatMessage
     *
     * @param  chatMessage
     * @return
     */
    private String sendChatMessage(ChatMessage chatMessage, Exchange exchange) {
        var augmentedChatMessage = addAugmentedData(chatMessage, exchange);
        GenAiObservationContext observationContext = buildObservationContext();
        GenAiObservation observation = GenAiObservability.start(exchange, observationContext);
        try {
            ChatResponse chatResponse = chat(augmentedChatMessage);
            populateTokenUsageHeaders(chatResponse, exchange, observationContext.requestModel());
            observation.recordSuccess(GenAiUsage.of(
                    chatResponse.tokenUsage() != null ? chatResponse.tokenUsage().inputTokenCount() : null,
                    chatResponse.tokenUsage() != null ? chatResponse.tokenUsage().outputTokenCount() : null,
                    chatResponse.finishReason(),
                    GenAiModelResolver.resolveResponseModelName(
                            exchange.getContext().getClassResolver(), chatResponse, observationContext.requestModel())));
            return extractAiResponse(chatResponse.aiMessage());
        } catch (RuntimeException e) {
            GenAiErrorSupport.apply(exchange, e);
            observation.recordError(e);
            throw e;
        } finally {
            observation.close();
        }
    }

    /**
     * Augment the message for RAG if the header is specified
     *
     * @param chatMessage
     * @param exchange
     */
    private ChatMessage addAugmentedData(ChatMessage chatMessage, Exchange exchange) {
        // check if there's any augmented data
        List<Content> augmentedData = exchange.getIn().getHeader(AUGMENTED_DATA, List.class);

        // DefaultContentInjector can only inject into the single text of a UserMessage
        if (augmentedData != null && !augmentedData.isEmpty()
                && chatMessage instanceof UserMessage userMessage && userMessage.hasSingleText()) {
            ContentInjector contentInjector = new DefaultContentInjector();
            // inject with new List of Contents
            return contentInjector.inject(augmentedData, chatMessage);
        } else {
            return chatMessage;
        }
    }

    /**
     * Send a ChatMessage
     *
     * @param  chatMessages
     * @return
     */
    private String sendListChatMessage(List<ChatMessage> chatMessages, Exchange exchange) {
        LangChain4jChatEndpoint langChain4jChatEndpoint = (LangChain4jChatEndpoint) getEndpoint();

        AiMessage response;

        // Check if the last message is a UserMessage and if there's a need to augment the message for RAG
        int size = chatMessages.size();
        if (size != 0) {
            int lastIndex = size - 1;
            ChatMessage lastUserMessage = chatMessages.get(lastIndex);
            ChatMessage augmentedMessage = addAugmentedData(lastUserMessage, exchange);
            if (augmentedMessage != lastUserMessage) {
                // copy, as the body can be immutable or a conversation history the caller reuses
                chatMessages = new ArrayList<>(chatMessages);
                chatMessages.set(lastIndex, augmentedMessage);
            }

        }

        GenAiObservationContext observationContext = buildObservationContext();
        GenAiObservation observation = GenAiObservability.start(exchange, observationContext);
        try {
            ChatResponse chatResponse = chat(chatMessages);
            populateTokenUsageHeaders(chatResponse, exchange, observationContext.requestModel());
            observation.recordSuccess(GenAiUsage.of(
                    chatResponse.tokenUsage() != null ? chatResponse.tokenUsage().inputTokenCount() : null,
                    chatResponse.tokenUsage() != null ? chatResponse.tokenUsage().outputTokenCount() : null,
                    chatResponse.finishReason(),
                    GenAiModelResolver.resolveResponseModelName(
                            exchange.getContext().getClassResolver(), chatResponse, observationContext.requestModel())));
            response = chatResponse.aiMessage();
            return extractAiResponse(response);
        } catch (RuntimeException e) {
            GenAiErrorSupport.apply(exchange, e);
            observation.recordError(e);
            throw e;
        } finally {
            observation.close();
        }
    }

    private ChatResponse chat(ChatMessage chatMessage) {
        if (responseFormat == null) {
            return chatModel.chat(chatMessage);
        }

        return chatModel.chat(ChatRequest.builder()
                .messages(chatMessage)
                .responseFormat(responseFormat)
                .build());
    }

    private ChatResponse chat(List<ChatMessage> chatMessages) {
        if (responseFormat == null) {
            return chatModel.chat(chatMessages);
        }

        return chatModel.chat(ChatRequest.builder()
                .messages(chatMessages)
                .responseFormat(responseFormat)
                .build());
    }

    private GenAiObservationContext buildObservationContext() {
        String requestModel
                = GenAiModelResolver.resolveModelName(getEndpoint().getCamelContext().getClassResolver(), chatModel);
        return GenAiObservationContext.builder()
                .operationName(GenAiOperationName.CHAT)
                .system(GenAiModelResolver.resolveSystem(getEndpoint().getCamelContext().getClassResolver(), chatModel))
                .requestModel(requestModel)
                .componentScheme("langchain4j-chat")
                .tracedByFramework(LangChain4jTracing.isTracedByFramework(chatModel))
                .build();
    }

    private String extractAiResponse(AiMessage response) {
        return response == null ? null : response.text();
    }

    public String sendWithPromptTemplate(String promptTemplate, Map<String, Object> variables, Exchange exchange) {
        PromptTemplate template = PromptTemplate.from(promptTemplate);
        Prompt prompt = template.apply(variables);
        return this.sendChatMessage(new UserMessage(prompt.text()), exchange);
    }

}
