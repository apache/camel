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
package org.apache.camel.component.google.vertexai;

import org.apache.camel.Exchange;
import org.apache.camel.spi.Metadata;

/**
 * Constants used in Camel Google Vertex AI component
 */
public final class GoogleVertexAIConstants {

    /**
     * The operation to perform, in place of the operation option
     */
    @Metadata(label = "producer", description = "The operation to perform, in place of the operation option",
              javaType = "org.apache.camel.component.google.vertexai.GoogleVertexAIOperations")
    public static final String OPERATION = "CamelGoogleVertexAIOperation";

    /**
     * Set on the response by generateImage, generateEmbeddings, rawPredict and streamRawPredict: the ID of the model
     * that was called. The producer does not read it: the model is the modelId of the endpoint
     */
    @Metadata(label = "producer",
              description = "Set on the response by generateImage, generateEmbeddings, rawPredict and"
                            + " streamRawPredict: the ID of the model that was called. The producer does not read it:"
                            + " the model is the modelId of the endpoint",
              javaType = "String")
    public static final String MODEL_ID = "CamelGoogleVertexAIModelId";

    /**
     * Not used: the producer does not read or set this header, the project is the projectId of the endpoint
     */
    @Metadata(label = "producer",
              description = "Not used: the producer does not read or set this header, the project is the projectId"
                            + " of the endpoint",
              javaType = "String")
    public static final String PROJECT_ID = "CamelGoogleVertexAIProjectId";

    /**
     * Not used: the producer does not read or set this header, the location is the location of the endpoint
     */
    @Metadata(label = "producer",
              description = "Not used: the producer does not read or set this header, the location is the location"
                            + " of the endpoint",
              javaType = "String")
    public static final String LOCATION = "CamelGoogleVertexAILocation";

    /**
     * The temperature, in place of the temperature option, for generateText, generateChat, generateChatStreaming,
     * generateCode and generateMultimodal
     */
    @Metadata(label = "producer",
              description = "The temperature, in place of the temperature option, for generateText, generateChat,"
                            + " generateChatStreaming, generateCode and generateMultimodal",
              javaType = "Float")
    public static final String TEMPERATURE = "CamelGoogleVertexAITemperature";

    /**
     * The top-P value, in place of the topP option, for generateText, generateChat, generateChatStreaming, generateCode
     * and generateMultimodal
     */
    @Metadata(label = "producer",
              description = "The top-P value, in place of the topP option, for generateText, generateChat,"
                            + " generateChatStreaming, generateCode and generateMultimodal",
              javaType = "Float")
    public static final String TOP_P = "CamelGoogleVertexAITopP";

    /**
     * The top-K value, in place of the topK option, for generateText, generateChat, generateChatStreaming, generateCode
     * and generateMultimodal
     */
    @Metadata(label = "producer",
              description = "The top-K value, in place of the topK option, for generateText, generateChat,"
                            + " generateChatStreaming, generateCode and generateMultimodal",
              javaType = "Integer")
    public static final String TOP_K = "CamelGoogleVertexAITopK";

    /**
     * The maximum number of output tokens, in place of the maxOutputTokens option, for generateText, generateChat,
     * generateChatStreaming, generateCode and generateMultimodal
     */
    @Metadata(label = "producer",
              description = "The maximum number of output tokens, in place of the maxOutputTokens option, for"
                            + " generateText, generateChat, generateChatStreaming, generateCode and"
                            + " generateMultimodal",
              javaType = "Integer")
    public static final String MAX_OUTPUT_TOKENS = "CamelGoogleVertexAIMaxOutputTokens";

    /**
     * The number of candidates to generate, in place of the candidateCount option, for generateText, generateChat,
     * generateChatStreaming, generateCode and generateMultimodal
     */
    @Metadata(label = "producer",
              description = "The number of candidates to generate, in place of the candidateCount option, for"
                            + " generateText, generateChat, generateChatStreaming, generateCode and"
                            + " generateMultimodal",
              javaType = "Integer")
    public static final String CANDIDATE_COUNT = "CamelGoogleVertexAIcandidateCount";

    /**
     * How generateChatStreaming returns the response, complete or chunks, in place of the streamOutputMode option
     */
    @Metadata(label = "producer",
              description = "How generateChatStreaming returns the response, complete or chunks, in place of the"
                            + " streamOutputMode option",
              javaType = "String")
    public static final String STREAM_OUTPUT_MODE = "CamelGoogleVertexAIStreamOutputMode";

    /**
     * The prompt, in place of the body, for generateText, generateChat, generateChatStreaming, generateCode and
     * generateImage, and the text part next to the media for generateMultimodal
     */
    @Metadata(label = "producer",
              description = "The prompt, in place of the body, for generateText, generateChat,"
                            + " generateChatStreaming, generateCode and generateImage, and the text part next to the"
                            + " media for generateMultimodal",
              javaType = "String")
    public static final String PROMPT = "CamelGoogleVertexAIPrompt";

    /**
     * The chat messages for chat generation
     *
     * @deprecated not used: the producer does not read this header, and generateChat sends the prompt only, without a
     *             conversation history.
     */
    @Deprecated(since = "4.24")
    @Metadata(label = "producer", description = "The chat messages for chat generation",
              javaType = "java.util.List<com.google.cloud.aiplatform.v1.Content>",
              deprecationNote = "Not used: the producer does not read this header, and generateChat sends the prompt"
                                + " only, without a conversation history")
    public static final String CHAT_MESSAGES = "CamelGoogleVertexAIChatMessages";

    /**
     * The system instruction for the model, for generateText, generateChat, generateChatStreaming, generateCode and
     * generateMultimodal
     */
    @Metadata(label = "producer",
              description = "The system instruction for the model, for generateText, generateChat, generateChatStreaming,"
                            + " generateCode and generateMultimodal",
              javaType = "String")
    public static final String SYSTEM_INSTRUCTION = "CamelGoogleVertexAISystemInstruction";

    /**
     * The safety settings for content filtering, for generateText, generateChat, generateChatStreaming, generateCode
     * and generateMultimodal
     */
    @Metadata(label = "producer",
              description = "The safety settings for content filtering, for generateText, generateChat,"
                            + " generateChatStreaming, generateCode and generateMultimodal",
              javaType = "java.util.List<com.google.genai.types.SafetySetting>")
    public static final String SAFETY_SETTINGS = "CamelGoogleVertexAISafetySettings";

    /**
     * Why the model stopped generating tokens in the first candidate, such as STOP or MAX_TOKENS, for generateText,
     * generateChat, generateChatStreaming, generateCode and generateMultimodal (of the last chunk for
     * generateChatStreaming)
     */
    @Metadata(description = "Why the model stopped generating tokens in the first candidate, such as STOP or"
                            + " MAX_TOKENS, for generateText, generateChat, generateChatStreaming, generateCode and"
                            + " generateMultimodal (of the last chunk for generateChatStreaming)",
              javaType = "String")
    public static final String FINISH_REASON = "CamelGoogleVertexAIFinishReason";

    /**
     * The number of tokens in the prompt
     */
    @Metadata(description = "The number of tokens in the prompt", javaType = "Integer")
    public static final String PROMPT_TOKEN_COUNT = "CamelGoogleVertexAIPromptTokenCount";

    /**
     * The number of tokens in all the generated candidates
     */
    @Metadata(description = "The number of tokens in all the generated candidates", javaType = "Integer")
    public static final String CANDIDATES_TOKEN_COUNT = "CamelGoogleVertexAICandidatesTokenCount";

    /**
     * The total number of tokens of the request: of the prompt, of the candidates, and of the tool use prompts and the
     * thoughts of the model
     */
    @Metadata(description = "The total number of tokens of the request: of the prompt, of the candidates, and of the"
                            + " tool use prompts and the thoughts of the model",
              javaType = "Integer")
    public static final String TOTAL_TOKEN_COUNT = "CamelGoogleVertexAITotalTokenCount";

    /**
     * The safety ratings of the first candidate of the response, or of the prompt when it was blocked
     */
    @Metadata(description = "The safety ratings of the first candidate of the response, or of the prompt when it was"
                            + " blocked",
              javaType = "java.util.List<com.google.genai.types.SafetyRating>")
    public static final String SAFETY_RATINGS = "CamelGoogleVertexAISafetyRatings";

    /**
     * Whether the prompt was blocked by the safety filters: the response then has no text, and the body is null. A
     * response that a safety filter stops fails the exchange
     */
    @Metadata(description = "Whether the prompt was blocked by the safety filters: the response then has no text, and the"
                            + " body is null. A response that a safety filter stops fails the exchange",
              javaType = "Boolean")
    public static final String CONTENT_BLOCKED = "CamelGoogleVertexAIContentBlocked";

    // ==================== Streaming Operation Constants ====================

    /**
     * The number of streamed chunks: the chunks with text for generateChatStreaming, all the chunks for
     * streamRawPredict
     */
    @Metadata(label = "producer generateChatStreaming streamRawPredict",
              description = "The number of streamed chunks: the chunks with text for generateChatStreaming, all the"
                            + " chunks for streamRawPredict",
              javaType = "Integer")
    public static final String CHUNK_COUNT = "CamelGoogleVertexAIChunkCount";

    // ==================== Image Generation Operation Constants ====================

    /**
     * The number of images to generate
     */
    @Metadata(label = "producer generateImage",
              description = "The number of images to generate", javaType = "Integer")
    public static final String IMAGE_NUMBER_OF_IMAGES = "CamelGoogleVertexAIImageNumberOfImages";

    /**
     * The aspect ratio for generated images (e.g., 1:1, 16:9, 9:16, 3:4, 4:3)
     */
    @Metadata(label = "producer generateImage",
              description = "The aspect ratio for generated images (e.g., 1:1, 16:9, 9:16, 3:4, 4:3)", javaType = "String")
    public static final String IMAGE_ASPECT_RATIO = "CamelGoogleVertexAIImageAspectRatio";

    /**
     * The generated images from an image generation operation
     */
    @Metadata(label = "producer generateImage",
              description = "The generated images from an image generation operation",
              javaType = "java.util.List<com.google.genai.types.Image>")
    public static final String GENERATED_IMAGES = "CamelGoogleVertexAIGeneratedImages";

    // ==================== Embeddings Operation Constants ====================

    /**
     * The task type for embeddings (e.g., RETRIEVAL_QUERY, RETRIEVAL_DOCUMENT, SEMANTIC_SIMILARITY, CLASSIFICATION,
     * CLUSTERING, QUESTION_ANSWERING, FACT_VERIFICATION)
     */
    @Metadata(label = "producer generateEmbeddings",
              description = "The task type for embeddings (e.g., RETRIEVAL_QUERY, RETRIEVAL_DOCUMENT, SEMANTIC_SIMILARITY, CLASSIFICATION, CLUSTERING, QUESTION_ANSWERING, FACT_VERIFICATION)",
              javaType = "String")
    public static final String EMBEDDING_TASK_TYPE = "CamelGoogleVertexAIEmbeddingTaskType";

    /**
     * The reduced dimension of the output embeddings: the values beyond it are truncated from the end. Not supported by
     * older embedding models
     */
    @Metadata(label = "producer generateEmbeddings",
              description = "The reduced dimension of the output embeddings: the values beyond it are truncated from"
                            + " the end. Not supported by older embedding models",
              javaType = "Integer")
    public static final String EMBEDDING_OUTPUT_DIMENSIONALITY = "CamelGoogleVertexAIEmbeddingOutputDimensionality";

    // ==================== Multimodal Operation Constants ====================

    /**
     * The media bytes, such as an image, to send inline for generateMultimodal. The CamelGoogleVertexAIMediaMimeType
     * header must give its MIME type
     */
    @Metadata(label = "producer generateMultimodal",
              description = "The media bytes, such as an image, to send inline for generateMultimodal. The"
                            + " CamelGoogleVertexAIMediaMimeType header must give its MIME type",
              javaType = "byte[]")
    public static final String MEDIA_DATA = "CamelGoogleVertexAIMediaData";

    /**
     * The MIME type of the media of the CamelGoogleVertexAIMediaData or CamelGoogleVertexAIMediaGcsUri header, or of
     * the body, such as image/png, image/jpeg, video/mp4 or audio/mp3. Without it, a file body gets the MIME type of
     * its file name, and a Cloud Storage URI is sent as application/octet-stream
     */
    @Metadata(label = "producer generateMultimodal",
              description = "The MIME type of the media of the CamelGoogleVertexAIMediaData or"
                            + " CamelGoogleVertexAIMediaGcsUri header, or of the body, such as image/png, image/jpeg,"
                            + " video/mp4 or audio/mp3. Without it, a file body gets the MIME type of its file name, and"
                            + " a Cloud Storage URI is sent as application/octet-stream",
              javaType = "String")
    public static final String MEDIA_MIME_TYPE = "CamelGoogleVertexAIMediaMimeType";

    /**
     * The Cloud Storage URI of the media for generateMultimodal, such as gs://bucket/image.png
     */
    @Metadata(label = "producer generateMultimodal",
              description = "The Cloud Storage URI of the media for generateMultimodal, such as gs://bucket/image.png",
              javaType = "String")
    public static final String MEDIA_GCS_URI = "CamelGoogleVertexAIMediaGcsUri";

    /**
     * The name of the file of a file body, such as the body of a file or FTP consumer: when
     * CamelGoogleVertexAIMediaMimeType is not set, generateMultimodal takes the MIME type of the media from the
     * extension of this name
     */
    @Metadata(label = "producer generateMultimodal",
              description = "The name of the file of a file body, such as the body of a file or FTP consumer: when"
                            + " CamelGoogleVertexAIMediaMimeType is not set, generateMultimodal takes the MIME type of"
                            + " the media from the extension of this name",
              javaType = "String")
    public static final String FILE_NAME = Exchange.FILE_NAME;

    // ==================== rawPredict Operation Constants ====================

    /**
     * Set on the response by rawPredict and streamRawPredict: the publisher of the partner model. The producer does not
     * read it: the publisher is the publisher option
     */
    @Metadata(label = "producer",
              description = "Set on the response by rawPredict and streamRawPredict: the publisher of the partner"
                            + " model. The producer does not read it: the publisher is the publisher option",
              javaType = "String")
    public static final String PUBLISHER = "CamelGoogleVertexAIPublisher";

    /**
     * The raw response for publisher anthropic, whose body is the text of Claude: the JSON of rawPredict, or the
     * server-sent events of streamRawPredict
     */
    @Metadata(description = "The raw response for publisher anthropic, whose body is the text of Claude: the JSON of"
                            + " rawPredict, or the server-sent events of streamRawPredict",
              javaType = "String")
    public static final String RAW_RESPONSE = "CamelGoogleVertexAIRawResponse";

    /**
     * Anthropic API version for Claude models, for rawPredict and streamRawPredict with publisher anthropic: added to a
     * request that has no anthropic_version, in place of the anthropicVersion option
     */
    @Metadata(label = "producer",
              description = "Anthropic API version for Claude models, for rawPredict and streamRawPredict with publisher"
                            + " anthropic: added to a request that has no anthropic_version, in place of the"
                            + " anthropicVersion option",
              javaType = "String")
    public static final String ANTHROPIC_VERSION = "CamelGoogleVertexAIAnthropicVersion";

    /**
     * Prevent instantiation.
     */
    private GoogleVertexAIConstants() {
    }
}
