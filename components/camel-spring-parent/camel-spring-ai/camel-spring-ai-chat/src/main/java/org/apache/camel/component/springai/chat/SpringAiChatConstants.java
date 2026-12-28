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
package org.apache.camel.component.springai.chat;

import org.apache.camel.Exchange;
import org.apache.camel.spi.Metadata;

/**
 * Constants for Spring AI Chat component headers.
 */
public final class SpringAiChatConstants {

    /**
     * The answer of the model as text. With outputFormat or structuredOutputConverter, the body is the converted object
     * and this header the text; with entityClass, it is not set.
     */
    @Metadata(description = "The answer of the model as text. With outputFormat or structuredOutputConverter, the body "
                            + "is the converted object and this header the text; with entityClass, it is not set.",
              javaType = "String")
    public static final String CHAT_RESPONSE = "CamelSpringAiChatResponse";

    /**
     * The number of input tokens used
     */
    @Metadata(description = "The number of input tokens used", javaType = "Integer")
    public static final String INPUT_TOKEN_COUNT = "CamelSpringAiInputTokenCount";

    /**
     * The number of output tokens used
     */
    @Metadata(description = "The number of output tokens used", javaType = "Integer")
    public static final String OUTPUT_TOKEN_COUNT = "CamelSpringAiOutputTokenCount";

    /**
     * The total number of tokens used
     */
    @Metadata(description = "The total number of tokens used", javaType = "Integer")
    public static final String TOTAL_TOKEN_COUNT = "CamelSpringAiTotalTokenCount";

    /**
     * The Spring AI PromptTemplate of CHAT_SINGLE_MESSAGE_WITH_PROMPT, with {name} placeholders that the Map in the
     * body fills in. Required for that operation.
     */
    @Metadata(description = "The Spring AI PromptTemplate of CHAT_SINGLE_MESSAGE_WITH_PROMPT, with {name} placeholders "
                            + "that the Map in the body fills in. Required for that operation.",
              javaType = "String")
    public static final String PROMPT_TEMPLATE = "CamelSpringAiChatPromptTemplate";

    /**
     * Documents to add to the user message as context (RAG), with ragTemplate. Only for CHAT_SINGLE_MESSAGE with a text
     * body.
     */
    @Metadata(description = "Documents to add to the user message as context (RAG), with ragTemplate. Only for "
                            + "CHAT_SINGLE_MESSAGE with a text body.",
              javaType = "java.util.List<org.springframework.ai.document.Document>")
    public static final String AUGMENTED_DATA = "CamelSpringAiChatAugmentedData";

    /**
     * The system message of this request. It replaces the systemMessage option.
     */
    @Metadata(description = "The system message of this request. It replaces the systemMessage option.", javaType = "String")
    public static final String SYSTEM_MESSAGE = "CamelSpringAiChatSystemMessage";

    /**
     * The sampling temperature of the model for this request. It overrides the temperature option.
     */
    @Metadata(description = "The sampling temperature of the model for this request. It overrides the temperature "
                            + "option.",
              javaType = "Double")
    public static final String TEMPERATURE = "CamelSpringAiChatTemperature";

    /**
     * The maximum number of tokens that the model generates in its answer to this request. It overrides the maxTokens
     * option.
     */
    @Metadata(description = "The maximum number of tokens that the model generates in its answer to this request. It "
                            + "overrides the maxTokens option.",
              javaType = "Integer")
    public static final String MAX_TOKENS = "CamelSpringAiChatMaxTokens";

    /**
     * The probability mass, from 0 to 1, of nucleus sampling (top-p) for this request. It overrides the topP option.
     */
    @Metadata(description = "The probability mass, from 0 to 1, of nucleus sampling (top-p) for this request. It "
                            + "overrides the topP option.",
              javaType = "Double")
    public static final String TOP_P = "CamelSpringAiChatTopP";

    /**
     * The number of most likely tokens that the model picks the next token from (top-k sampling) for this request. It
     * overrides the topKSampling option.
     */
    @Metadata(description = "The number of most likely tokens that the model picks the next token from (top-k sampling) "
                            + "for this request. It overrides the topKSampling option.",
              javaType = "Integer")
    public static final String TOP_K = "CamelSpringAiChatTopK";

    /**
     * The text of the user message that goes with a media body. It overrides the userMessage option.
     */
    @Metadata(description = "The text of the user message that goes with a media body. It overrides the userMessage "
                            + "option.",
              javaType = "String")
    public static final String USER_MESSAGE = "CamelSpringAiChatUserMessage";

    /**
     * Not used: the component reads the media from the message body.
     */
    @Metadata(description = "Not used: the component reads the media from the message body.", javaType = "byte[]")
    public static final String MEDIA_DATA = "CamelSpringAiChatMediaData";

    /**
     * The media type (MIME type) of a media body, such as image/png or audio/wav. Without it, a byte[] body is
     * image/png, and a file gets the media type of the CamelFileContentType header or of its file name extension.
     */
    @Metadata(description = "The media type (MIME type) of a media body, such as image/png or audio/wav. Without it, a "
                            + "byte[] body is image/png, and a file gets the media type of the CamelFileContentType "
                            + "header or of its file name extension.",
              javaType = "String")
    public static final String MEDIA_TYPE = "CamelSpringAiChatMediaType";

    /**
     * The output format for this request: BEAN, MAP or LIST, or a Spring AI StructuredOutputConverter. A converter
     * takes precedence over the structuredOutputConverter option, and a format name over the outputFormat option.
     */
    @Metadata(description = "The output format for this request: BEAN, MAP or LIST, or a Spring AI "
                            + "StructuredOutputConverter. A converter takes precedence over the structuredOutputConverter "
                            + "option, and a format name over the outputFormat option.",
              javaType = "String")
    public static final String OUTPUT_FORMAT = "CamelSpringAiChatOutputFormat";

    /**
     * The Java class that the BEAN output format converts the answer to. It overrides the outputClass option.
     */
    @Metadata(description = "The Java class that the BEAN output format converts the answer to. It overrides the "
                            + "outputClass option.",
              javaType = "Class<?>")
    public static final String OUTPUT_CLASS = "CamelSpringAiChatOutputClass";

    /**
     * The answer of the model converted by outputFormat or structuredOutputConverter, which is also the body.
     */
    @Metadata(description = "The answer of the model converted by outputFormat or structuredOutputConverter, which is "
                            + "also the body.",
              javaType = "Object")
    public static final String STRUCTURED_OUTPUT = "CamelSpringAiChatStructuredOutput";

    /**
     * Comma-separated words that block this request, in addition to the words of the safeguardSensitiveWords option: a
     * SafeGuardAdvisor for this request answers with the failure response, without calling the model, when the prompt
     * contains one of them. The header cannot remove the words of the option.
     */
    @Metadata(description = "Comma-separated words that block this request, in addition to the words of the "
                            + "safeguardSensitiveWords option: a SafeGuardAdvisor for this request answers with the "
                            + "failure response, without calling the model, when the prompt contains one of them. The "
                            + "header cannot remove the words of the option.",
              javaType = "String")
    public static final String SAFEGUARD_SENSITIVE_WORDS = "CamelSpringAiChatSafeguardSensitiveWords";

    /**
     * The answer of the SafeGuardAdvisor of this request when the prompt contains a sensitive word. It overrides the
     * safeguardFailureResponse option.
     */
    @Metadata(description = "The answer of the SafeGuardAdvisor of this request when the prompt contains a sensitive "
                            + "word. It overrides the safeguardFailureResponse option.",
              javaType = "String")
    public static final String SAFEGUARD_FAILURE_RESPONSE = "CamelSpringAiChatSafeguardFailureResponse";

    /**
     * The order of the SafeGuardAdvisor of this request among the advisors. It overrides the safeguardOrder option.
     */
    @Metadata(description = "The order of the SafeGuardAdvisor of this request among the advisors. It overrides the "
                            + "safeguardOrder option.",
              javaType = "Integer")
    public static final String SAFEGUARD_ORDER = "CamelSpringAiChatSafeguardOrder";

    /**
     * Spring AI Advisors to add to this request, also with a chatClient.
     */
    @Metadata(description = "Spring AI Advisors to add to this request, also with a chatClient.",
              javaType = "java.util.List<org.springframework.ai.chat.client.advisor.api.Advisor>")
    public static final String ADVISORS = "CamelSpringAiChatAdvisors";

    /**
     * The Java class to convert the answer of the model to, with ChatClient responseEntity. It overrides the
     * entityClass option.
     */
    @Metadata(description = "The Java class to convert the answer of the model to, with ChatClient responseEntity. It "
                            + "overrides the entityClass option.",
              javaType = "Class<?>")
    public static final String ENTITY_CLASS = "CamelSpringAiChatEntityClass";

    /**
     * Metadata to set on the user message that CHAT_SINGLE_MESSAGE builds from the body. It replaces the userMetadata
     * option.
     */
    @Metadata(description = "Metadata to set on the user message that CHAT_SINGLE_MESSAGE builds from the body. It "
                            + "replaces the userMetadata option.",
              javaType = "java.util.Map<String, Object>")
    public static final String USER_METADATA = "CamelSpringAiChatUserMetadata";

    /**
     * Metadata to set on the system message of the CamelSpringAiChatSystemMessage header. It replaces the
     * systemMetadata option.
     */
    @Metadata(description = "Metadata to set on the system message of the CamelSpringAiChatSystemMessage header. It "
                            + "replaces the systemMetadata option.",
              javaType = "java.util.Map<String, Object>")
    public static final String SYSTEM_METADATA = "CamelSpringAiChatSystemMetadata";

    /**
     * The conversation ID. It selects the session (sessionService) or the conversation (chatMemory,
     * chatMemoryVectorStore), and is passed to every memory advisor, also to those of the advisors option or of a
     * configured chatClient. Session advisors require it.
     */
    @Metadata(description = "The conversation ID. It selects the session (sessionService) or the conversation "
                            + "(chatMemory, chatMemoryVectorStore), and is passed to every memory advisor, also to those "
                            + "of the advisors option or of a configured chatClient. Session advisors require it.",
              javaType = "String")
    public static final String CONVERSATION_ID = "CamelSpringAiChatConversationId";

    /**
     * The maximum size in bytes of a File, Path, WrappedFile or InputStream body that is sent as media; 0 or less means
     * no limit. It overrides the maxFileSize option.
     */
    @Metadata(description = "The maximum size in bytes of a File, Path, WrappedFile or InputStream body that is sent as "
                            + "media; 0 or less means no limit. It overrides the maxFileSize option.",
              javaType = "Long")
    public static final String MAX_FILE_SIZE = "CamelSpringAiChatMaxFileSize";

    /**
     * The reason why the chat response generation stopped (e.g., STOP, LENGTH, TOOL_CALLS)
     */
    @Metadata(description = "The reason why the chat response generation stopped (e.g., STOP, LENGTH, TOOL_CALLS)",
              javaType = "String")
    public static final String FINISH_REASON = "CamelSpringAiChatFinishReason";

    /**
     * The category of the finish reason, the same for every provider: COMPLETED, TRUNCATED (a token or length limit),
     * TOOL_CALL, FILTERED (a content filter, or a refusal of the SafeGuard advisor), OTHER or UNSPECIFIED
     */
    @Metadata(description = "The category of the finish reason, the same for every provider: COMPLETED, TRUNCATED (a token "
                            + "or length limit), TOOL_CALL, FILTERED (a content filter, or a refusal of the SafeGuard "
                            + "advisor), OTHER or UNSPECIFIED",
              javaType = "String", enums = "COMPLETED,TRUNCATED,TOOL_CALL,FILTERED,OTHER,UNSPECIFIED")
    public static final String FINISH_REASON_CATEGORY = "CamelSpringAiChatFinishReasonCategory";

    /**
     * The reasoning of the model for its reply (thinking, thoughts or reasoning content), when the model returns it as
     * text
     */
    @Metadata(description = "The reasoning of the model for its reply (thinking, thoughts or reasoning content), when the "
                            + "model returns it as text",
              javaType = "String")
    public static final String REASONING = "CamelSpringAiChatReasoning";

    /**
     * The name of the AI model used to generate the response
     */
    @Metadata(description = "The name of the AI model used to generate the response", javaType = "String")
    public static final String MODEL_NAME = "CamelSpringAiChatModelName";

    /**
     * The unique ID of the chat response
     */
    @Metadata(description = "The unique ID of the chat response", javaType = "String")
    public static final String RESPONSE_ID = "CamelSpringAiChatResponseId";

    /**
     * The metadata of the answer as a Map, with the keys that are available: id, model, finishReason,
     * finishReasonCategory, reasoning, usage, rateLimit and promptMetadata.
     */
    @Metadata(description = "The metadata of the answer as a Map, with the keys that are available: id, model, "
                            + "finishReason, finishReasonCategory, reasoning, usage, rateLimit and promptMetadata.",
              javaType = "java.util.Map<String, Object>")
    public static final String RESPONSE_METADATA = "CamelSpringAiChatResponseMetadata";

    /**
     * Comma-separated names of the tools to offer to the model in this request. It overrides the toolNames option.
     */
    @Metadata(description = "Comma-separated names of the tools to offer to the model in this request. It overrides the "
                            + "toolNames option.",
              javaType = "String")
    public static final String TOOL_NAMES = "CamelSpringAiChatToolNames";

    /**
     * Values for the Spring AI ToolContext that the tools receive in this request. They are added to the toolContext
     * option and take precedence.
     */
    @Metadata(description = "Values for the Spring AI ToolContext that the tools receive in this request. They are "
                            + "added to the toolContext option and take precedence.",
              javaType = "java.util.Map<String, Object>")
    public static final String TOOL_CONTEXT = "CamelSpringAiChatToolContext";

    /**
     * The media type of a File, Path, InputStream or WrappedFile body that CHAT_SINGLE_MESSAGE sends as media, when the
     * CamelSpringAiChatMediaType header is not set, as camel-file and the other file components set it.
     */
    @Metadata(label = "producer",
              description = "The media type of a File, Path, InputStream or WrappedFile body that CHAT_SINGLE_MESSAGE "
                            + "sends as media, when the CamelSpringAiChatMediaType header is not set, as camel-file and "
                            + "the other file components set it.",
              javaType = "String")
    public static final String FILE_CONTENT_TYPE = Exchange.FILE_CONTENT_TYPE;

    /**
     * The media type of an InputStream body that CHAT_SINGLE_MESSAGE sends as media, when neither the
     * CamelSpringAiChatMediaType nor the CamelFileContentType header is set.
     */
    @Metadata(label = "producer",
              description = "The media type of an InputStream body that CHAT_SINGLE_MESSAGE sends as media, when neither "
                            + "the CamelSpringAiChatMediaType nor the CamelFileContentType header is set.",
              javaType = "String")
    public static final String CONTENT_TYPE = Exchange.CONTENT_TYPE;

    /**
     * The file name of an InputStream body: when no media type header is set, CHAT_SINGLE_MESSAGE takes the media type
     * from its extension, and sends the stream as media when it is an image, audio, video or document.
     */
    @Metadata(label = "producer",
              description = "The file name of an InputStream body: when no media type header is set, CHAT_SINGLE_MESSAGE "
                            + "takes the media type from its extension, and sends the stream as media when it is an "
                            + "image, audio, video or document.",
              javaType = "String")
    public static final String FILE_NAME = Exchange.FILE_NAME;

    private SpringAiChatConstants() {
    }
}
