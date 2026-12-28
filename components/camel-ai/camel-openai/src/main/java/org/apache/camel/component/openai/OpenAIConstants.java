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
package org.apache.camel.component.openai;

import org.apache.camel.Exchange;
import org.apache.camel.spi.Metadata;

/**
 * Constants for OpenAI component headers and properties.
 */
public final class OpenAIConstants {

    // Webhook consumer headers
    /**
     * The type of the webhook event, such as response.completed or batch.completed
     */
    @Metadata(label = "consumer", description = "The type of the webhook event, such as response.completed or batch.completed",
              javaType = "String")
    public static final String WEBHOOK_EVENT_TYPE = "CamelOpenAIWebhookEventType";
    /**
     * The id of the webhook event
     */
    @Metadata(label = "consumer", description = "The id of the webhook event", javaType = "String")
    public static final String WEBHOOK_EVENT_ID = "CamelOpenAIWebhookEventId";
    /**
     * The id of the object the event is about, such as the response id of response.completed, which the
     * responses-retrieve operation takes
     */
    @Metadata(label = "consumer",
              description = "The id of the object the event is about, such as the response id of response.completed, "
                            + "which the responses-retrieve operation takes",
              javaType = "String")
    public static final String WEBHOOK_OBJECT_ID = "CamelOpenAIWebhookObjectId";
    /**
     * When the event was created, in seconds since the epoch
     */
    @Metadata(label = "consumer", description = "When the event was created, in seconds since the epoch", javaType = "Long")
    public static final String WEBHOOK_CREATED_AT = "CamelOpenAIWebhookCreatedAt";

    // Input Headers
    /**
     * The text of the user message of chat-completion and responses, in place of the userMessage option: it replaces a
     * text body, and is the text sent along with an image, PDF or audio body
     */
    @Metadata(description = "The text of the user message of chat-completion and responses, in place of the "
                            + "userMessage option: it replaces a text body, and is the text sent along with an image, "
                            + "PDF or audio body",
              javaType = "String")
    public static final String USER_MESSAGE = "CamelOpenAIUserMessage";
    /**
     * The system message of chat-completion (the instructions of responses), in place of the systemMessage option.
     * Unlike the option, it does not clear the conversation memory
     */
    @Metadata(description = "The system message of chat-completion (the instructions of responses), in place of the "
                            + "systemMessage option. Unlike the option, it does not clear the conversation memory",
              javaType = "String")
    public static final String SYSTEM_MESSAGE = "CamelOpenAISystemMessage";
    /**
     * The developer message of chat-completion and responses, in place of the developerMessage option
     */
    @Metadata(description = "The developer message of chat-completion and responses, in place of the developerMessage "
                            + "option",
              javaType = "String")
    public static final String DEVELOPER_MESSAGE = "CamelOpenAIDeveloperMessage";
    /**
     * The model of chat-completion, responses and the requests that batch builds, in place of the model option
     */
    @Metadata(description = "The model of chat-completion, responses and the requests that batch builds, in place of "
                            + "the model option",
              javaType = "String")
    public static final String MODEL = "CamelOpenAIModel";
    /**
     * The sampling temperature, between 0 and 2, in place of the temperature option
     */
    @Metadata(description = "The sampling temperature, between 0 and 2, in place of the temperature option",
              javaType = "Double")
    public static final String TEMPERATURE = "CamelOpenAITemperature";
    /**
     * The nucleus sampling probability mass, between 0 and 1, in place of the topP option
     */
    @Metadata(description = "The nucleus sampling probability mass, between 0 and 1, in place of the topP option",
              javaType = "Double")
    public static final String TOP_P = "CamelOpenAITopP";
    /**
     * The upper bound for the number of tokens of the answer, in place of the maxTokens option
     */
    @Metadata(description = "The upper bound for the number of tokens of the answer, in place of the maxTokens option",
              javaType = "Integer")
    public static final String MAX_TOKENS = "CamelOpenAIMaxTokens";
    /**
     * The id of the stored response that a responses request continues, in place of the previousResponseId option. Also
     * set on the answer of responses when it continued another response
     */
    @Metadata(description = "The id of the stored response that a responses request continues, in place of the "
                            + "previousResponseId option. Also set on the answer of responses when it continued another "
                            + "response",
              javaType = "String")
    public static final String PREVIOUS_RESPONSE_ID = "CamelOpenAIPreviousResponseId";
    /**
     * The id of a conversation created with the Conversations API to run the responses request in, in place of the
     * conversationId option. chat-completion only records it in its observations
     */
    @Metadata(description = "The id of a conversation created with the Conversations API to run the responses request "
                            + "in, in place of the conversationId option. chat-completion only records it in its "
                            + "observations",
              javaType = "String")
    public static final String CONVERSATION_ID = "CamelOpenAIConversationId";
    /**
     * An id under which the tools that tool search found are kept across exchanges, so that a later exchange with the
     * same id offers them without searching again. Only used with toolSearch and conversationMemory
     */
    @Metadata(description = "An id under which the tools that tool search found are kept across exchanges, so that a "
                            + "later exchange with the same id offers them without searching again. Only used with "
                            + "toolSearch and conversationMemory",
              javaType = "String")
    public static final String TOOL_SEARCH_SESSION_ID = "CamelOpenAIToolSearchSessionId";
    /**
     * Whether to stream the answer of chat-completion, in place of the streaming option. responses and batch fail when
     * it is true
     */
    @Metadata(description = "Whether to stream the answer of chat-completion, in place of the streaming option. "
                            + "responses and batch fail when it is true",
              javaType = "Boolean")
    public static final String STREAMING = "CamelOpenAIStreaming";
    /**
     * The fully qualified name of the Java class whose JSON schema the answer must follow, in place of the outputClass
     * option
     */
    @Metadata(description = "The fully qualified name of the Java class whose JSON schema the answer must follow, in "
                            + "place of the outputClass option",
              javaType = "String")
    public static final String OUTPUT_CLASS = "CamelOpenAIOutputClass";
    /**
     * The JSON schema that the answer must follow, as inline JSON, in place of the jsonSchema option
     */
    @Metadata(description = "The JSON schema that the answer must follow, as inline JSON, in place of the jsonSchema "
                            + "option",
              javaType = "String")
    public static final String JSON_SCHEMA = "CamelOpenAIJsonSchema";
    /**
     * Whether the model must follow the JSON schema exactly (strict structured outputs), in place of the
     * jsonSchemaStrict option
     */
    @Metadata(description = "Whether the model must follow the JSON schema exactly (strict structured outputs), in place of"
                            + " the jsonSchemaStrict option",
              javaType = "Boolean")
    public static final String JSON_SCHEMA_STRICT = "CamelOpenAIJsonSchemaStrict";
    /**
     * Whether to remove the think block at the start of the answer of chat-completion, in place of the stripThinking
     * option
     */
    @Metadata(description = "Whether to remove the think block at the start of the answer of chat-completion, in "
                            + "place of the stripThinking option",
              javaType = "Boolean")
    public static final String STRIP_THINKING = "CamelOpenAIStripThinking";
    /**
     * The MIME type of the message body when sending a file or binary content (File, WrappedFile, byte[] or
     * InputStream) to the model. Takes precedence over component content-type headers and automatic MIME type detection
     */
    @Metadata(description = "The MIME type of the message body when sending a file or binary content (File, WrappedFile, "
                            + "byte[] or InputStream) to the model. Takes precedence over component content-type headers "
                            + "and automatic MIME type detection",
              javaType = "String")
    public static final String MEDIA_TYPE = "CamelOpenAIMediaType";
    /**
     * The content type of a binary body (byte[], InputStream or a remote file) sent to the model, read when the
     * CamelOpenAIMediaType header and the content type headers of the cloud storage components (such as
     * CamelAwsS3ContentType) are not set. Image generation and image edit set it to the type of a binary image result,
     * and audio speech to the type of the audio
     */
    @Metadata(description = "The content type of a binary body (byte[], InputStream or a remote file) sent to the model,"
                            + " read when the CamelOpenAIMediaType header and the content type headers of the cloud"
                            + " storage components (such as CamelAwsS3ContentType) are not set. Image generation and image"
                            + " edit set it to the type of a binary image result, and audio speech to the type of the"
                            + " audio",
              javaType = "String")
    public static final String CONTENT_TYPE = Exchange.CONTENT_TYPE;
    /**
     * The content type of a file or binary body sent to the model, as the file components set it. Read when the
     * CamelOpenAIMediaType header is not set, before the file name extension
     */
    @Metadata(description = "The content type of a file or binary body sent to the model, as the file components set it."
                            + " Read when the CamelOpenAIMediaType header is not set, before the file name extension",
              javaType = "String")
    public static final String FILE_CONTENT_TYPE = Exchange.FILE_CONTENT_TYPE;
    /**
     * The name of the file of a binary body, as the file components set it. Its extension gives the MIME type when no
     * content type header is set, and it is the file name of an uploaded PDF or audio file when the CamelFileNameOnly
     * header is not set
     */
    @Metadata(description = "The name of the file of a binary body, as the file components set it. Its extension gives the"
                            + " MIME type when no content type header is set, and it is the file name of an uploaded PDF"
                            + " or audio file when the CamelFileNameOnly header is not set",
              javaType = "String")
    public static final String FILE_NAME = Exchange.FILE_NAME;
    /**
     * The name of the file of a binary body without its path, as the file components set it. It is the file name of an
     * uploaded PDF, audio file or image, and takes precedence over the CamelFileName header
     */
    @Metadata(description = "The name of the file of a binary body without its path, as the file components set it. It is"
                            + " the file name of an uploaded PDF, audio file or image, and takes precedence over the"
                            + " CamelFileName header",
              javaType = "String")
    public static final String FILE_NAME_ONLY = Exchange.FILE_NAME_ONLY;

    // Output Headers
    /**
     * The text of the think block that stripThinking removed from the start of the answer
     */
    @Metadata(description = "The text of the think block that stripThinking removed from the start of the answer",
              javaType = "String")
    public static final String THINKING_CONTENT = "CamelOpenAIThinkingContent";
    /**
     * The reasoning_content field of the answer message of chat-completion, which some OpenAI-compatible servers return
     * for reasoning models such as Qwen3 and DeepSeek-R1
     */
    @Metadata(description = "The reasoning_content field of the answer message of chat-completion, which some "
                            + "OpenAI-compatible servers return for reasoning models such as Qwen3 and DeepSeek-R1",
              javaType = "String")
    public static final String REASONING_CONTENT = "CamelOpenAIReasoningContent";
    /**
     * The model that produced the answer of chat-completion or responses, as the API reports it
     */
    @Metadata(description = "The model that produced the answer of chat-completion or responses, as the API reports "
                            + "it",
              javaType = "String")
    public static final String RESPONSE_MODEL = "CamelOpenAIResponseModel";
    /**
     * The unique identifier for the completion response. The responses-retrieve and responses-cancel operations read
     * the id of the response to act on from this header
     */
    @Metadata(description = "The unique identifier for the completion response. The responses-retrieve and "
                            + "responses-cancel operations read the id of the response to act on from this header",
              javaType = "String")
    public static final String RESPONSE_ID = "CamelOpenAIResponseId";
    /**
     * Why the model stopped, such as stop, length, tool_calls or content_filter for chat-completion. For responses,
     * stop when the response completed, otherwise its status
     */
    @Metadata(description = "Why the model stopped, such as stop, length, tool_calls or content_filter for "
                            + "chat-completion. For responses, stop when the response completed, otherwise its status",
              javaType = "String")
    public static final String FINISH_REASON = "CamelOpenAIFinishReason";
    /**
     * The number of tokens used in the prompt for the latest API call, or the total of all the requests of an
     * embeddings call that maxEmbeddingInputsPerRequest splits
     */
    @Metadata(description = "The number of tokens used in the prompt for the latest API call, or the total of all the"
                            + " requests of an embeddings call that maxEmbeddingInputsPerRequest splits",
              javaType = "Long")
    public static final String PROMPT_TOKENS = "CamelOpenAIPromptTokens";
    /**
     * The number of tokens used in the completion for the latest API call
     */
    @Metadata(description = "The number of tokens used in the completion for the latest API call", javaType = "Long")
    public static final String COMPLETION_TOKENS = "CamelOpenAICompletionTokens";
    /**
     * The total number of tokens used (prompt + completion) for the latest API call, or the total of all the requests
     * of an embeddings call that maxEmbeddingInputsPerRequest splits
     */
    @Metadata(description = "The total number of tokens used (prompt + completion) for the latest API call, or the"
                            + " total of all the requests of an embeddings call that maxEmbeddingInputsPerRequest splits",
              javaType = "Long")
    public static final String TOTAL_TOKENS = "CamelOpenAITotalTokens";
    /**
     * The annotations attached to the output text of a Responses API answer, such as the url_citation and file_citation
     * citations of web_search and file_search. Each entry is a map of the API fields
     */
    @Metadata(description = "The annotations attached to the output text of a Responses API answer, such as the "
                            + "url_citation and file_citation citations of web_search and file_search. Each entry is a "
                            + "map of the API fields",
              javaType = "java.util.List<java.util.Map<String, Object>>")
    public static final String RESPONSE_ANNOTATIONS = "CamelOpenAIResponseAnnotations";
    /**
     * The status of a Responses API response: completed, failed, in_progress, cancelled, queued or incomplete
     */
    @Metadata(description = "The status of a Responses API response: completed, failed, in_progress, cancelled, queued "
                            + "or incomplete",
              javaType = "String")
    public static final String RESPONSE_STATUS = "CamelOpenAIResponseStatus";

    // MCP Tool Call Headers
    /**
     * The number of rounds of tool calls in the tool loop of chat-completion and responses. tool-execution sets it to
     * the number of tool calls it ran
     */
    @Metadata(description = "The number of rounds of tool calls in the tool loop of chat-completion and responses. "
                            + "tool-execution sets it to the number of tool calls it ran",
              javaType = "Integer")
    public static final String TOOL_ITERATIONS = "CamelOpenAIToolIterations";
    /**
     * The names of the tools, MCP and route tools, called in the tool loop, in call order
     */
    @Metadata(description = "The names of the tools, MCP and route tools, called in the tool loop, in call order",
              javaType = "java.util.List<String>")
    public static final String MCP_TOOL_CALLS = "CamelOpenAIMcpToolCalls";
    /**
     * Whether the response came directly from a tool with returnDirect=true, rather than from the LLM
     */
    @Metadata(description = "Whether the response came directly from a tool with returnDirect=true, "
                            + "rather than from the LLM",
              javaType = "Boolean")
    public static final String MCP_RETURN_DIRECT = "CamelOpenAIMcpReturnDirect";
    /**
     * Cumulative prompt tokens consumed across all agentic loop iterations
     */
    @Metadata(description = "Cumulative prompt tokens consumed across all agentic loop iterations", javaType = "Long")
    public static final String AGENTIC_PROMPT_TOKENS = "CamelOpenAIAgenticPromptTokens";
    /**
     * Cumulative completion tokens consumed across all agentic loop iterations
     */
    @Metadata(description = "Cumulative completion tokens consumed across all agentic loop iterations", javaType = "Long")
    public static final String AGENTIC_COMPLETION_TOKENS = "CamelOpenAIAgenticCompletionTokens";
    /**
     * Cumulative total tokens consumed across all agentic loop iterations
     */
    @Metadata(description = "Cumulative total tokens consumed across all agentic loop iterations", javaType = "Long")
    public static final String AGENTIC_TOTAL_TOKENS = "CamelOpenAIAgenticTotalTokens";

    // Output Exchange Properties (documented in openai-mcp.adoc; omitted from catalog headers)
    @Metadata(skip = true)
    public static final String AGENTIC_TRACE = "CamelOpenAIAgenticTrace";
    /**
     * The complete ChatCompletion of chat-completion, kept as an exchange property (not a header) when
     * storeFullResponse is enabled. tool-execution reads the tool calls from it
     */
    @Metadata(description = "The complete ChatCompletion of chat-completion, kept as an exchange property (not a "
                            + "header) when storeFullResponse is enabled. tool-execution reads the tool calls from it",
              javaType = "com.openai.models.chat.completions.ChatCompletion")
    public static final String RESPONSE = "CamelOpenAIResponse";
    /**
     * The complete Response of the Responses API, kept as an exchange property (not a header) when storeFullResponse is
     * enabled
     */
    @Metadata(description = "The complete Response of the Responses API, kept as an exchange property (not a header) "
                            + "when storeFullResponse is enabled",
              javaType = "com.openai.models.responses.Response")
    public static final String RESPONSES_RESPONSE = "CamelOpenAIResponsesResponse";
    /**
     * The complete moderation response, kept as an exchange property (not a header) when storeFullResponse is enabled
     */
    @Metadata(description = "The complete moderation response, kept as an exchange property (not a header) when "
                            + "storeFullResponse is enabled",
              javaType = "com.openai.models.moderations.ModerationCreateResponse")
    public static final String MODERATION_RESPONSE = "CamelOpenAIModerationResponse";
    /**
     * The complete image generation or edit response, kept as an exchange property (not a header) when
     * storeFullResponse is enabled
     */
    @Metadata(description = "The complete image generation or edit response, kept as an exchange property (not a "
                            + "header) when storeFullResponse is enabled",
              javaType = "com.openai.models.images.ImagesResponse")
    public static final String IMAGE_RESPONSE = "CamelOpenAIImageResponse";
    /**
     * The complete embeddings response, kept as an exchange property (not a header) when storeFullResponse is enabled
     * and the texts were sent in one request. With storeFullResponse, an embeddings call of several requests removes it
     */
    @Metadata(description = "The complete embeddings response, kept as an exchange property (not a header) when "
                            + "storeFullResponse is enabled and the texts were sent in one request. With "
                            + "storeFullResponse, an embeddings call of several requests removes it",
              javaType = "com.openai.models.embeddings.CreateEmbeddingResponse")
    public static final String EMBEDDINGS_RESPONSE = "CamelOpenAIEmbeddingsResponse";
    /**
     * The complete embeddings responses, in the order of the requests, kept as an exchange property (not a header) when
     * storeFullResponse is enabled and maxEmbeddingInputsPerRequest split the texts in several requests. With
     * storeFullResponse, an embeddings call of one request removes it
     */
    @Metadata(description = "The complete embeddings responses, in the order of the requests, kept as an exchange "
                            + "property (not a header) when storeFullResponse is enabled and maxEmbeddingInputsPerRequest "
                            + "split the texts in several requests. With storeFullResponse, an embeddings call of one "
                            + "request removes it",
              javaType = "java.util.List<com.openai.models.embeddings.CreateEmbeddingResponse>")
    public static final String EMBEDDINGS_RESPONSES = "CamelOpenAIEmbeddingsResponses";
    /**
     * The complete audio transcription response, kept as an exchange property (not a header) when storeFullResponse is
     * enabled
     */
    @Metadata(description = "The complete audio transcription response, kept as an exchange property (not a header) "
                            + "when storeFullResponse is enabled",
              javaType = "com.openai.models.audio.transcriptions.TranscriptionCreateResponse")
    public static final String AUDIO_TRANSCRIPTION_RESPONSE = "CamelOpenAIAudioTranscriptionResponse";
    /**
     * The complete audio translation response, kept as an exchange property (not a header) when storeFullResponse is
     * enabled
     */
    @Metadata(description = "The complete audio translation response, kept as an exchange property (not a header) "
                            + "when storeFullResponse is enabled",
              javaType = "com.openai.models.audio.translations.TranslationCreateResponse")
    public static final String AUDIO_TRANSLATION_RESPONSE = "CamelOpenAIAudioTranslationResponse";

    // Batch Input Headers
    /**
     * The id of the batch to act on. Set by the batch operation, and read by batch-retrieve, batch-cancel and
     * batch-results
     */
    @Metadata(description = "The id of the batch to act on. Set by the batch operation, and read by "
                            + "batch-retrieve, batch-cancel and batch-results",
              javaType = "String")
    public static final String BATCH_ID = "CamelOpenAIBatchId";
    /**
     * The endpoint every request in the batch calls, such as /v1/chat/completions. Overrides the batchEndpoint option
     */
    @Metadata(description = "The endpoint every request in the batch calls, such as /v1/chat/completions. Overrides "
                            + "the batchEndpoint option",
              javaType = "String")
    public static final String BATCH_ENDPOINT = "CamelOpenAIBatchEndpoint";
    /**
     * Metadata to attach to the batch. Overrides the batchMetadata option
     */
    @Metadata(description = "Metadata to attach to the batch. Overrides the batchMetadata option",
              javaType = "java.util.Map<String, String>")
    public static final String BATCH_METADATA = "CamelOpenAIBatchMetadata";
    /**
     * The custom_id of the request that OpenAIBatchAggregationStrategy builds from this message. Defaults to the
     * message id
     */
    @Metadata(description = "The custom_id of the request that OpenAIBatchAggregationStrategy builds from this "
                            + "message. Defaults to the message id",
              javaType = "String")
    public static final String BATCH_CUSTOM_ID = "CamelOpenAIBatchCustomId";
    /**
     * Which result file the batch-results operation downloads: 'output' or 'error'. Overrides the batchResultsFile
     * option
     */
    @Metadata(description = "Which result file the batch-results operation downloads: 'output' or 'error'. "
                            + "Overrides the batchResultsFile option",
              javaType = "String")
    public static final String BATCH_RESULTS_FILE = "CamelOpenAIBatchResultsFile";

    // Batch Output Headers
    /**
     * The status of the batch: validating, failed, in_progress, finalizing, completed, expired, cancelling or cancelled
     */
    @Metadata(description = "The status of the batch: validating, failed, in_progress, finalizing, completed, "
                            + "expired, cancelling or cancelled",
              javaType = "String")
    public static final String BATCH_STATUS = "CamelOpenAIBatchStatus";
    /**
     * The id of the uploaded input file of the batch
     */
    @Metadata(description = "The id of the uploaded input file of the batch", javaType = "String")
    public static final String BATCH_INPUT_FILE_ID = "CamelOpenAIBatchInputFileId";
    /**
     * The id of the file holding the results of the successful requests
     */
    @Metadata(description = "The id of the file holding the results of the successful requests", javaType = "String")
    public static final String BATCH_OUTPUT_FILE_ID = "CamelOpenAIBatchOutputFileId";
    /**
     * The id of the file holding the results of the failed requests
     */
    @Metadata(description = "The id of the file holding the results of the failed requests", javaType = "String")
    public static final String BATCH_ERROR_FILE_ID = "CamelOpenAIBatchErrorFileId";
    /**
     * Total number of requests in the batch
     */
    @Metadata(description = "Total number of requests in the batch", javaType = "Long")
    public static final String BATCH_REQUEST_COUNT_TOTAL = "CamelOpenAIBatchRequestCountTotal";
    /**
     * Number of requests in the batch that completed successfully
     */
    @Metadata(description = "Number of requests in the batch that completed successfully", javaType = "Long")
    public static final String BATCH_REQUEST_COUNT_COMPLETED = "CamelOpenAIBatchRequestCountCompleted";
    /**
     * Number of requests in the batch that failed
     */
    @Metadata(description = "Number of requests in the batch that failed", javaType = "Long")
    public static final String BATCH_REQUEST_COUNT_FAILED = "CamelOpenAIBatchRequestCountFailed";
    /**
     * The errors that made the batch fail validation, each a map of the code, message, param and line fields of the API
     */
    @Metadata(description = "The errors that made the batch fail validation, each a map of the code, message, param "
                            + "and line fields of the API",
              javaType = "java.util.List<java.util.Map<String, Object>>")
    public static final String BATCH_ERRORS = "CamelOpenAIBatchErrors";

    /**
     * The complete Batch object, kept as an exchange property (not a header) when storeFullResponse is enabled
     */
    @Metadata(description = "The complete Batch object, kept as an exchange property (not a header) when "
                            + "storeFullResponse is enabled",
              javaType = "com.openai.models.batches.Batch")
    public static final String BATCH_RESPONSE = "CamelOpenAIBatchResponse";

    // Embeddings Input Headers
    /**
     * The model of embeddings, in place of the embeddingModel option
     */
    @Metadata(description = "The model of embeddings, in place of the embeddingModel option",
              javaType = "String")
    public static final String EMBEDDING_MODEL = "CamelOpenAIEmbeddingModel";
    /**
     * The number of dimensions of the returned vectors, in place of the dimensions option
     */
    @Metadata(description = "The number of dimensions of the returned vectors, in place of the dimensions option",
              javaType = "Integer")
    public static final String EMBEDDING_DIMENSIONS = "CamelOpenAIEmbeddingDimensions";

    // Embeddings Output Headers
    /**
     * The embedding model that produced the vectors, as the API reports it
     */
    @Metadata(description = "The embedding model that produced the vectors, as the API reports it",
              javaType = "String")
    public static final String EMBEDDING_RESPONSE_MODEL = "CamelOpenAIEmbeddingResponseModel";
    /**
     * The number of vectors returned
     */
    @Metadata(description = "The number of vectors returned",
              javaType = "Integer")
    public static final String EMBEDDING_COUNT = "CamelOpenAIEmbeddingCount";
    /**
     * The number of dimensions of the returned vectors
     */
    @Metadata(description = "The number of dimensions of the returned vectors",
              javaType = "Integer")
    public static final String EMBEDDING_VECTOR_SIZE = "CamelOpenAIEmbeddingVectorSize";

    // Similarity Helper Headers
    /**
     * A vector (a List of Float) to compare with the vector of the first input: their cosine similarity is then set in
     * the CamelOpenAISimilarityScore header
     */
    @Metadata(description = "A vector (a List of Float) to compare with the vector of the first input: their cosine "
                            + "similarity is then set in the CamelOpenAISimilarityScore header",
              javaType = "List<Float>")
    public static final String REFERENCE_EMBEDDING = "CamelOpenAIReferenceEmbedding";
    /**
     * The cosine similarity between the CamelOpenAIReferenceEmbedding vector and the vector of the first input, from
     * -1.0 to 1.0, where higher is more similar
     */
    @Metadata(description = "The cosine similarity between the CamelOpenAIReferenceEmbedding vector and the vector of "
                            + "the first input, from -1.0 to 1.0, where higher is more similar",
              javaType = "Double")
    public static final String SIMILARITY_SCORE = "CamelOpenAISimilarityScore";
    /**
     * The input of embeddings: the text, also for a List body of one text, or the List of the texts for a List body of
     * several
     */
    @Metadata(description = "The input of embeddings: the text, also for a List body of one text, or the List of the "
                            + "texts for a List body of several",
              javaType = "String or List<String>")
    public static final String ORIGINAL_TEXT = "CamelOpenAIOriginalText";

    // Moderation Input Headers
    /**
     * The model of moderation, in place of the moderationModel option
     */
    @Metadata(description = "The model of moderation, in place of the moderationModel option",
              javaType = "String")
    public static final String MODERATION_MODEL = "CamelOpenAIModerationModel";
    /**
     * Text to moderate together with an image body, such as the caption the image was posted with. The text and the
     * image are scored as one input and share a single verdict. Ignored when the body is not an image
     */
    @Metadata(description = "Text to moderate together with an image body, such as the caption the image was posted "
                            + "with. The text and the image are scored as one input and share a single verdict. "
                            + "Ignored when the body is not an image",
              javaType = "String")
    public static final String MODERATION_TEXT = "CamelOpenAIModerationText";

    // Moderation Output Headers
    /**
     * Whether the moderation API flagged the input as violating the usage policies. For a batch of inputs this is true
     * when at least one input was flagged
     */
    @Metadata(description = "Whether the moderation API flagged the input as violating the usage policies. "
                            + "For a batch of inputs this is true when at least one input was flagged",
              javaType = "Boolean")
    public static final String MODERATION_FLAGGED = "CamelOpenAIModerationFlagged";
    /**
     * One verdict per moderated input, in the order of the inputs. Each entry holds the keys 'input', 'flagged',
     * 'categories', 'categoryScores' and, when the provider reports it, 'categoryAppliedInputTypes', so a batch can be
     * split and routed per item
     */
    @Metadata(description = "One verdict per moderated input, in the order of the inputs. Each entry holds the keys "
                            + "'input', 'flagged', 'categories', 'categoryScores' and, when the provider reports it, "
                            + "'categoryAppliedInputTypes', so a batch can be split and routed per item",
              javaType = "java.util.List<java.util.Map<String, Object>>")
    public static final String MODERATION_RESULTS = "CamelOpenAIModerationResults";
    /**
     * The moderation categories and whether each one was violated, for a single input. Not set for a list body, where
     * 'CamelOpenAIModerationResults' carries the verdicts
     */
    @Metadata(description = "The moderation categories and whether each one was violated, for a single input. "
                            + "Not set for a list body, where 'CamelOpenAIModerationResults' carries the verdicts",
              javaType = "java.util.Map<String, Boolean>")
    public static final String MODERATION_CATEGORIES = "CamelOpenAIModerationCategories";
    /**
     * The moderation confidence score per category, for a single input. Not set for a list body, where
     * 'CamelOpenAIModerationResults' carries the verdicts
     */
    @Metadata(description = "The moderation confidence score per category, for a single input. Not set for a list "
                            + "body, where 'CamelOpenAIModerationResults' carries the verdicts",
              javaType = "java.util.Map<String, Double>")
    public static final String MODERATION_CATEGORY_SCORES = "CamelOpenAIModerationCategoryScores";

    // Keys of a single entry of the CamelOpenAIModerationResults header
    public static final String MODERATION_RESULT_INPUT = "input";
    public static final String MODERATION_RESULT_FLAGGED = "flagged";
    public static final String MODERATION_RESULT_CATEGORIES = "categories";
    public static final String MODERATION_RESULT_CATEGORY_SCORES = "categoryScores";
    public static final String MODERATION_RESULT_CATEGORY_APPLIED_INPUT_TYPES = "categoryAppliedInputTypes";
    /**
     * The moderation model used in the response
     */
    @Metadata(description = "The moderation model used in the response", javaType = "String")
    public static final String MODERATION_RESPONSE_MODEL = "CamelOpenAIModerationResponseModel";

    // Audio Transcription Input Headers
    /**
     * The model of audio-transcription and audio-translation, in place of the audioModel option
     */
    @Metadata(description = "The model of audio-transcription and audio-translation, in place of the audioModel "
                            + "option",
              javaType = "String")
    public static final String AUDIO_MODEL = "CamelOpenAIAudioModel";
    /**
     * The language of the input audio in ISO-639-1 format, in place of the audioLanguage option
     */
    @Metadata(description = "The language of the input audio in ISO-639-1 format, in place of the audioLanguage "
                            + "option",
              javaType = "String")
    public static final String AUDIO_LANGUAGE = "CamelOpenAIAudioLanguage";
    /**
     * The format in which the API returns the transcript (json, text, srt, verbose_json, vtt or diarized_json), in
     * place of the audioResponseFormat option
     */
    @Metadata(description = "The format in which the API returns the transcript (json, text, srt, verbose_json, vtt "
                            + "or diarized_json), in place of the audioResponseFormat option",
              javaType = "String")
    public static final String AUDIO_RESPONSE_FORMAT = "CamelOpenAIAudioResponseFormat";
    /**
     * The sampling temperature of audio-transcription and audio-translation, between 0 and 1, in place of the
     * audioTemperature option
     */
    @Metadata(description = "The sampling temperature of audio-transcription and audio-translation, between 0 and 1, "
                            + "in place of the audioTemperature option",
              javaType = "Double")
    public static final String AUDIO_TEMPERATURE = "CamelOpenAIAudioTemperature";
    /**
     * A text to guide the style of the transcript or to continue a previous audio segment, in place of the audioPrompt
     * option
     */
    @Metadata(description = "A text to guide the style of the transcript or to continue a previous audio segment, in "
                            + "place of the audioPrompt option",
              javaType = "String")
    public static final String AUDIO_PROMPT = "CamelOpenAIAudioPrompt";
    /**
     * Comma-separated timestamp granularities (word, segment, or both) for verbose_json, in place of the
     * audioTimestampGranularities option
     */
    @Metadata(description = "Comma-separated timestamp granularities (word, segment, or both) for verbose_json, in "
                            + "place of the audioTimestampGranularities option",
              javaType = "String")
    public static final String AUDIO_TIMESTAMP_GRANULARITIES = "CamelOpenAIAudioTimestampGranularities";
    /**
     * How the audio is cut into chunks (auto or vad), in place of the audioChunkingStrategy option
     */
    @Metadata(description = "How the audio is cut into chunks (auto or vad), in place of the audioChunkingStrategy "
                            + "option",
              javaType = "String")
    public static final String AUDIO_CHUNKING_STRATEGY = "CamelOpenAIAudioChunkingStrategy";
    /**
     * Comma-separated names of up to 4 known speakers for diarized transcription, in place of the
     * audioKnownSpeakerNames option
     */
    @Metadata(description = "Comma-separated names of up to 4 known speakers for diarized transcription, in place of "
                            + "the audioKnownSpeakerNames option",
              javaType = "String")
    public static final String AUDIO_KNOWN_SPEAKER_NAMES = "CamelOpenAIAudioKnownSpeakerNames";
    /**
     * Comma-separated audio samples of the known speakers for diarized transcription, in place of the
     * audioKnownSpeakerReferences option
     */
    @Metadata(description = "Comma-separated audio samples of the known speakers for diarized transcription, in place "
                            + "of the audioKnownSpeakerReferences option",
              javaType = "String")
    public static final String AUDIO_KNOWN_SPEAKER_REFERENCES = "CamelOpenAIAudioKnownSpeakerReferences";
    /**
     * Comma-separated words or phrases that guide the transcription, in place of the audioKeywords option
     */
    @Metadata(description = "Comma-separated words or phrases that guide the transcription, in place of the "
                            + "audioKeywords option",
              javaType = "String")
    public static final String AUDIO_KEYWORDS = "CamelOpenAIAudioKeywords";
    /**
     * Comma-separated possible languages of the input audio in ISO-639-1 format, in place of the audioLanguages option
     */
    @Metadata(description = "Comma-separated possible languages of the input audio in ISO-639-1 format, in place of "
                            + "the audioLanguages option",
              javaType = "String")
    public static final String AUDIO_LANGUAGES = "CamelOpenAIAudioLanguages";
    /**
     * Comma-separated additional information to ask for, such as logprobs, in place of the audioInclude option
     */
    @Metadata(description = "Comma-separated additional information to ask for, such as logprobs, in place of the "
                            + "audioInclude option",
              javaType = "String")
    public static final String AUDIO_INCLUDE = "CamelOpenAIAudioInclude";

    // Audio Transcription/Translation Output Headers
    /**
     * The duration of the audio in seconds, for the verbose_json and diarized_json formats
     */
    @Metadata(description = "The duration of the audio in seconds, for the verbose_json and diarized_json formats",
              javaType = "Double")
    public static final String AUDIO_DURATION = "CamelOpenAIAudioDuration";
    /**
     * Speaker-labelled segments from diarized_json transcription
     */
    @Metadata(description = "Speaker-labelled segments from diarized_json transcription", javaType = "java.util.List")
    public static final String AUDIO_DIARIZED_SEGMENTS = "CamelOpenAIAudioDiarizedSegments";
    /**
     * The language of the audio, for the verbose_json format
     */
    @Metadata(description = "The language of the audio, for the verbose_json format",
              javaType = "String")
    public static final String AUDIO_DETECTED_LANGUAGE = "CamelOpenAIAudioDetectedLanguage";

    // Audio Speech (Text-to-Speech) Input Headers
    /**
     * The model of audio-speech, in place of the speechModel option
     */
    @Metadata(description = "The model of audio-speech, in place of the speechModel option",
              javaType = "String")
    public static final String SPEECH_MODEL = "CamelOpenAISpeechModel";
    /**
     * The voice of the generated audio, in place of the speechVoice option
     */
    @Metadata(description = "The voice of the generated audio, in place of the speechVoice option",
              javaType = "String")
    public static final String SPEECH_VOICE = "CamelOpenAISpeechVoice";
    /**
     * The audio format of the generated speech (mp3, opus, aac, flac, wav or pcm), in place of the speechResponseFormat
     * option
     */
    @Metadata(description = "The audio format of the generated speech (mp3, opus, aac, flac, wav or pcm), in place of "
                            + "the speechResponseFormat option",
              javaType = "String")
    public static final String SPEECH_RESPONSE_FORMAT = "CamelOpenAISpeechResponseFormat";
    /**
     * The speed of the generated audio, from 0.25 to 4.0, in place of the speechSpeed option
     */
    @Metadata(description = "The speed of the generated audio, from 0.25 to 4.0, in place of the speechSpeed option",
              javaType = "Double")
    public static final String SPEECH_SPEED = "CamelOpenAISpeechSpeed";
    /**
     * Instructions to control the voice of the generated audio (not supported by tts-1 and tts-1-hd), in place of the
     * speechInstructions option
     */
    @Metadata(description = "Instructions to control the voice of the generated audio (not supported by tts-1 and "
                            + "tts-1-hd), in place of the speechInstructions option",
              javaType = "String")
    public static final String SPEECH_INSTRUCTIONS = "CamelOpenAISpeechInstructions";

    // Image Generation/Edit Input Headers
    /**
     * The model of image-generation and image-edit, such as gpt-image-2.6-flare, in place of the imageModel option
     */
    @Metadata(description = "The model of image-generation and image-edit, such as gpt-image-2.6-flare, in place of "
                            + "the imageModel option",
              javaType = "String")
    public static final String IMAGE_MODEL = "CamelOpenAIImageModel";
    /**
     * The prompt describing the image to generate, or the edit to apply, in place of the imagePrompt option and, for
     * image-generation, of the message body
     */
    @Metadata(description = "The prompt describing the image to generate, or the edit to apply, in place of the "
                            + "imagePrompt option and, for image-generation, of the message body",
              javaType = "String")
    public static final String IMAGE_PROMPT = "CamelOpenAIImagePrompt";
    /**
     * The size of the generated image (e.g. 1024x1024, 1536x1024 or auto), in place of the imageSize option
     */
    @Metadata(description = "The size of the generated image (e.g. 1024x1024, 1536x1024 or auto), in place of the "
                            + "imageSize option",
              javaType = "String")
    public static final String IMAGE_SIZE = "CamelOpenAIImageSize";
    /**
     * The quality of the generated image (auto, high, medium or low for the GPT image models), in place of the
     * imageQuality option
     */
    @Metadata(description = "The quality of the generated image (auto, high, medium or low for the GPT image models), "
                            + "in place of the imageQuality option",
              javaType = "String")
    public static final String IMAGE_QUALITY = "CamelOpenAIImageQuality";
    /**
     * The response format of the generated image (url or b64_json), in place of the imageResponseFormat option.
     * Rejected by the GPT image models, which always return base64
     */
    @Metadata(description = "The response format of the generated image (url or b64_json), in place of the "
                            + "imageResponseFormat option. Rejected by the GPT image models, which always return base64",
              javaType = "String")
    public static final String IMAGE_RESPONSE_FORMAT = "CamelOpenAIImageResponseFormat";
    /**
     * The number of images to generate, between 1 and 10, in place of the imageCount option
     */
    @Metadata(description = "The number of images to generate, between 1 and 10, in place of the imageCount option",
              javaType = "Integer")
    public static final String IMAGE_COUNT = "CamelOpenAIImageCount";
    /**
     * The background of the generated image (transparent, opaque or auto), in place of the imageBackground option. Only
     * supported by the GPT image models
     */
    @Metadata(description = "The background of the generated image (transparent, opaque or auto), in place of the "
                            + "imageBackground option. Only supported by the GPT image models",
              javaType = "String")
    public static final String IMAGE_BACKGROUND = "CamelOpenAIImageBackground";
    /**
     * The output format of the generated image (png, jpeg or webp), in place of the imageOutputFormat option. Only
     * supported by the GPT image models
     */
    @Metadata(description = "The output format of the generated image (png, jpeg or webp), in place of the "
                            + "imageOutputFormat option. Only supported by the GPT image models",
              javaType = "String")
    public static final String IMAGE_OUTPUT_FORMAT = "CamelOpenAIImageOutputFormat";
    /**
     * The compression level from 0 to 100 for the webp and jpeg output formats, in place of the imageOutputCompression
     * option. Only supported by the GPT image models
     */
    @Metadata(description = "The compression level from 0 to 100 for the webp and jpeg output formats, in place of "
                            + "the imageOutputCompression option. Only supported by the GPT image models",
              javaType = "Integer")
    public static final String IMAGE_OUTPUT_COMPRESSION = "CamelOpenAIImageOutputCompression";
    /**
     * The style of the generated image (vivid or natural), in place of the imageStyle option. A dall-e-3 option
     */
    @Metadata(description = "The style of the generated image (vivid or natural), in place of the imageStyle option. "
                            + "A dall-e-3 option",
              javaType = "String")
    public static final String IMAGE_STYLE = "CamelOpenAIImageStyle";
    /**
     * The content moderation level of image generation (low or auto), in place of the imageModeration option. Only
     * supported by the GPT image models
     */
    @Metadata(description = "The content moderation level of image generation (low or auto), in place of the "
                            + "imageModeration option. Only supported by the GPT image models",
              javaType = "String")
    public static final String IMAGE_MODERATION = "CamelOpenAIImageModeration";
    /**
     * How closely the edit must match the style and features of the input image (high or low), in place of the
     * imageInputFidelity option. A legacy option that OpenAI says to omit for gpt-image-2 and later models
     */
    @Metadata(description = "How closely the edit must match the style and features of the input image (high or low), "
                            + "in place of the imageInputFidelity option. A legacy option that OpenAI says to omit for "
                            + "gpt-image-2 and later models",
              javaType = "String")
    public static final String IMAGE_INPUT_FIDELITY = "CamelOpenAIImageInputFidelity";
    /**
     * An optional PNG mask for the image-edit operation, where the fully transparent areas indicate where the image
     * should be edited
     */
    @Metadata(description = "An optional PNG mask for the image-edit operation, where the fully transparent areas "
                            + "indicate where the image should be edited",
              javaType = "byte[], java.io.File, java.nio.file.Path or java.io.InputStream")
    public static final String IMAGE_MASK = "CamelOpenAIImageMask";

    // Image Generation/Edit Output Headers
    /**
     * The number of images returned in the response
     */
    @Metadata(description = "The number of images returned in the response", javaType = "Integer")
    public static final String IMAGE_RESULT_COUNT = "CamelOpenAIImageResultCount";
    /**
     * The prompt as revised by the model, when a single image is returned (dall-e-3)
     */
    @Metadata(description = "The prompt as revised by the model, when a single image is returned (dall-e-3)",
              javaType = "String")
    public static final String IMAGE_REVISED_PROMPT = "CamelOpenAIImageRevisedPrompt";
    /**
     * The prompts as revised by the model, one entry per returned image (dall-e-3)
     */
    @Metadata(description = "The prompts as revised by the model, one entry per returned image (dall-e-3)",
              javaType = "java.util.List<String>")
    public static final String IMAGE_REVISED_PROMPTS = "CamelOpenAIImageRevisedPrompts";
    /**
     * The number of input tokens billed for the image request. Only reported by GPT image models
     */
    @Metadata(description = "The number of input tokens billed for the image request. "
                            + "Only reported by GPT image models",
              javaType = "Long")
    public static final String IMAGE_INPUT_TOKENS = "CamelOpenAIImageInputTokens";
    /**
     * The number of output tokens billed for the image request. Only reported by GPT image models
     */
    @Metadata(description = "The number of output tokens billed for the image request. "
                            + "Only reported by GPT image models",
              javaType = "Long")
    public static final String IMAGE_OUTPUT_TOKENS = "CamelOpenAIImageOutputTokens";
    /**
     * The total number of tokens billed for the image request. Only reported by GPT image models
     */
    @Metadata(description = "The total number of tokens billed for the image request. "
                            + "Only reported by GPT image models",
              javaType = "Long")
    public static final String IMAGE_TOTAL_TOKENS = "CamelOpenAIImageTotalTokens";

    private OpenAIConstants() {
        // Utility class
    }
}
