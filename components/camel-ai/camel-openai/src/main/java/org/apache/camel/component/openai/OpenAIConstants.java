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
    @Metadata(label = "consumer", description = "The type of the webhook event, such as response.completed or batch.completed",
              javaType = "String")
    public static final String WEBHOOK_EVENT_TYPE = "CamelOpenAIWebhookEventType";
    @Metadata(label = "consumer", description = "The id of the webhook event", javaType = "String")
    public static final String WEBHOOK_EVENT_ID = "CamelOpenAIWebhookEventId";
    @Metadata(label = "consumer",
              description = "The id of the object the event is about, such as the response id of response.completed, "
                            + "which the responses-retrieve operation takes",
              javaType = "String")
    public static final String WEBHOOK_OBJECT_ID = "CamelOpenAIWebhookObjectId";
    @Metadata(label = "consumer", description = "When the event was created, in seconds since the epoch", javaType = "Long")
    public static final String WEBHOOK_CREATED_AT = "CamelOpenAIWebhookCreatedAt";

    // Input Headers
    @Metadata(description = "The text of the user message of chat-completion and responses, in place of the "
                            + "userMessage option: it replaces a text body, and is the text sent along with an image, "
                            + "PDF or audio body",
              javaType = "String")
    public static final String USER_MESSAGE = "CamelOpenAIUserMessage";
    @Metadata(description = "The system message of chat-completion (the instructions of responses), in place of the "
                            + "systemMessage option. Unlike the option, it does not clear the conversation memory",
              javaType = "String")
    public static final String SYSTEM_MESSAGE = "CamelOpenAISystemMessage";
    @Metadata(description = "The developer message of chat-completion and responses, in place of the developerMessage "
                            + "option",
              javaType = "String")
    public static final String DEVELOPER_MESSAGE = "CamelOpenAIDeveloperMessage";
    @Metadata(description = "The model of chat-completion, responses and the requests that batch builds, in place of "
                            + "the model option",
              javaType = "String")
    public static final String MODEL = "CamelOpenAIModel";
    @Metadata(description = "The sampling temperature, between 0 and 2, in place of the temperature option",
              javaType = "Double")
    public static final String TEMPERATURE = "CamelOpenAITemperature";
    @Metadata(description = "The nucleus sampling probability mass, between 0 and 1, in place of the topP option",
              javaType = "Double")
    public static final String TOP_P = "CamelOpenAITopP";
    @Metadata(description = "The upper bound for the number of tokens of the answer, in place of the maxTokens option",
              javaType = "Integer")
    public static final String MAX_TOKENS = "CamelOpenAIMaxTokens";
    @Metadata(description = "The id of the stored response that a responses request continues, in place of the "
                            + "previousResponseId option. Also set on the answer of responses when it continued another "
                            + "response",
              javaType = "String")
    public static final String PREVIOUS_RESPONSE_ID = "CamelOpenAIPreviousResponseId";
    @Metadata(description = "The id of a conversation created with the Conversations API to run the responses request "
                            + "in, in place of the conversationId option. chat-completion only records it in its "
                            + "observations",
              javaType = "String")
    public static final String CONVERSATION_ID = "CamelOpenAIConversationId";
    @Metadata(description = "An id under which the tools that tool search found are kept across exchanges, so that a "
                            + "later exchange with the same id offers them without searching again. Only used with "
                            + "toolSearch and conversationMemory",
              javaType = "String")
    public static final String TOOL_SEARCH_SESSION_ID = "CamelOpenAIToolSearchSessionId";
    @Metadata(description = "Whether to stream the answer of chat-completion, in place of the streaming option. "
                            + "responses and batch fail when it is true",
              javaType = "Boolean")
    public static final String STREAMING = "CamelOpenAIStreaming";
    @Metadata(description = "The fully qualified name of the Java class whose JSON schema the answer must follow, in "
                            + "place of the outputClass option",
              javaType = "String")
    public static final String OUTPUT_CLASS = "CamelOpenAIOutputClass";
    @Metadata(description = "The JSON schema that the answer must follow, as inline JSON, in place of the jsonSchema "
                            + "option",
              javaType = "String")
    public static final String JSON_SCHEMA = "CamelOpenAIJsonSchema";
    @Metadata(description = "Whether the model must follow the JSON schema exactly (strict structured outputs), in place of"
                            + " the jsonSchemaStrict option",
              javaType = "Boolean")
    public static final String JSON_SCHEMA_STRICT = "CamelOpenAIJsonSchemaStrict";
    @Metadata(description = "Whether to remove the think block at the start of the answer of chat-completion, in "
                            + "place of the stripThinking option",
              javaType = "Boolean")
    public static final String STRIP_THINKING = "CamelOpenAIStripThinking";
    @Metadata(description = "The MIME type of the message body when sending a file or binary content (File, WrappedFile, "
                            + "byte[] or InputStream) to the model. Takes precedence over component content-type headers "
                            + "and automatic MIME type detection",
              javaType = "String")
    public static final String MEDIA_TYPE = "CamelOpenAIMediaType";
    @Metadata(description = "The content type of a binary body (byte[], InputStream or a remote file) sent to the model,"
                            + " read when the CamelOpenAIMediaType header and the content type headers of the cloud"
                            + " storage components (such as CamelAwsS3ContentType) are not set. Image generation and image"
                            + " edit set it to the type of a binary image result, and audio speech to the type of the"
                            + " audio",
              javaType = "String")
    public static final String CONTENT_TYPE = Exchange.CONTENT_TYPE;
    @Metadata(description = "The content type of a file or binary body sent to the model, as the file components set it."
                            + " Read when the CamelOpenAIMediaType header is not set, before the file name extension",
              javaType = "String")
    public static final String FILE_CONTENT_TYPE = Exchange.FILE_CONTENT_TYPE;
    @Metadata(description = "The name of the file of a binary body, as the file components set it. Its extension gives the"
                            + " MIME type when no content type header is set, and it is the file name of an uploaded PDF"
                            + " or audio file when the CamelFileNameOnly header is not set",
              javaType = "String")
    public static final String FILE_NAME = Exchange.FILE_NAME;
    @Metadata(description = "The name of the file of a binary body without its path, as the file components set it. It is"
                            + " the file name of an uploaded PDF, audio file or image, and takes precedence over the"
                            + " CamelFileName header",
              javaType = "String")
    public static final String FILE_NAME_ONLY = Exchange.FILE_NAME_ONLY;

    // Output Headers
    @Metadata(description = "The text of the think block that stripThinking removed from the start of the answer",
              javaType = "String")
    public static final String THINKING_CONTENT = "CamelOpenAIThinkingContent";
    @Metadata(description = "The reasoning_content field of the answer message of chat-completion, which some "
                            + "OpenAI-compatible servers return for reasoning models such as Qwen3 and DeepSeek-R1",
              javaType = "String")
    public static final String REASONING_CONTENT = "CamelOpenAIReasoningContent";
    @Metadata(description = "The model that produced the answer of chat-completion or responses, as the API reports "
                            + "it",
              javaType = "String")
    public static final String RESPONSE_MODEL = "CamelOpenAIResponseModel";
    @Metadata(description = "The unique identifier for the completion response. The responses-retrieve and "
                            + "responses-cancel operations read the id of the response to act on from this header",
              javaType = "String")
    public static final String RESPONSE_ID = "CamelOpenAIResponseId";
    @Metadata(description = "Why the model stopped, such as stop, length, tool_calls or content_filter for "
                            + "chat-completion. For responses, stop when the response completed, otherwise its status",
              javaType = "String")
    public static final String FINISH_REASON = "CamelOpenAIFinishReason";
    @Metadata(description = "The number of tokens used in the prompt for the latest API call", javaType = "Long")
    public static final String PROMPT_TOKENS = "CamelOpenAIPromptTokens";
    @Metadata(description = "The number of tokens used in the completion for the latest API call", javaType = "Long")
    public static final String COMPLETION_TOKENS = "CamelOpenAICompletionTokens";
    @Metadata(description = "The total number of tokens used (prompt + completion) for the latest API call",
              javaType = "Long")
    public static final String TOTAL_TOKENS = "CamelOpenAITotalTokens";
    @Metadata(description = "The annotations attached to the output text of a Responses API answer, such as the "
                            + "url_citation and file_citation citations of web_search and file_search. Each entry is a "
                            + "map of the API fields",
              javaType = "java.util.List<java.util.Map<String, Object>>")
    public static final String RESPONSE_ANNOTATIONS = "CamelOpenAIResponseAnnotations";
    @Metadata(description = "The status of a Responses API response: completed, failed, in_progress, cancelled, queued "
                            + "or incomplete",
              javaType = "String")
    public static final String RESPONSE_STATUS = "CamelOpenAIResponseStatus";

    // MCP Tool Call Headers
    @Metadata(description = "The number of rounds of tool calls in the tool loop of chat-completion and responses. "
                            + "tool-execution sets it to the number of tool calls it ran",
              javaType = "Integer")
    public static final String TOOL_ITERATIONS = "CamelOpenAIToolIterations";
    @Metadata(description = "The names of the tools, MCP and route tools, called in the tool loop, in call order",
              javaType = "java.util.List<String>")
    public static final String MCP_TOOL_CALLS = "CamelOpenAIMcpToolCalls";
    @Metadata(description = "Whether the response came directly from a tool with returnDirect=true, "
                            + "rather than from the LLM",
              javaType = "Boolean")
    public static final String MCP_RETURN_DIRECT = "CamelOpenAIMcpReturnDirect";
    @Metadata(description = "Cumulative prompt tokens consumed across all agentic loop iterations", javaType = "Long")
    public static final String AGENTIC_PROMPT_TOKENS = "CamelOpenAIAgenticPromptTokens";
    @Metadata(description = "Cumulative completion tokens consumed across all agentic loop iterations", javaType = "Long")
    public static final String AGENTIC_COMPLETION_TOKENS = "CamelOpenAIAgenticCompletionTokens";
    @Metadata(description = "Cumulative total tokens consumed across all agentic loop iterations", javaType = "Long")
    public static final String AGENTIC_TOTAL_TOKENS = "CamelOpenAIAgenticTotalTokens";

    // Output Exchange Properties (documented in openai-mcp.adoc; omitted from catalog headers)
    @Metadata(skip = true)
    public static final String AGENTIC_TRACE = "CamelOpenAIAgenticTrace";
    @Metadata(description = "The complete ChatCompletion of chat-completion, kept as an exchange property (not a "
                            + "header) when storeFullResponse is enabled. tool-execution reads the tool calls from it",
              javaType = "com.openai.models.chat.completions.ChatCompletion")
    public static final String RESPONSE = "CamelOpenAIResponse";
    @Metadata(description = "The complete Response of the Responses API, kept as an exchange property (not a header) "
                            + "when storeFullResponse is enabled",
              javaType = "com.openai.models.responses.Response")
    public static final String RESPONSES_RESPONSE = "CamelOpenAIResponsesResponse";
    @Metadata(description = "The complete moderation response, kept as an exchange property (not a header) when "
                            + "storeFullResponse is enabled",
              javaType = "com.openai.models.moderations.ModerationCreateResponse")
    public static final String MODERATION_RESPONSE = "CamelOpenAIModerationResponse";
    @Metadata(description = "The complete image generation or edit response, kept as an exchange property (not a "
                            + "header) when storeFullResponse is enabled",
              javaType = "com.openai.models.images.ImagesResponse")
    public static final String IMAGE_RESPONSE = "CamelOpenAIImageResponse";
    @Metadata(description = "The complete embeddings response, kept as an exchange property (not a header) when "
                            + "storeFullResponse is enabled",
              javaType = "com.openai.models.embeddings.CreateEmbeddingResponse")
    public static final String EMBEDDINGS_RESPONSE = "CamelOpenAIEmbeddingsResponse";
    @Metadata(description = "The complete audio transcription response, kept as an exchange property (not a header) "
                            + "when storeFullResponse is enabled",
              javaType = "com.openai.models.audio.transcriptions.TranscriptionCreateResponse")
    public static final String AUDIO_TRANSCRIPTION_RESPONSE = "CamelOpenAIAudioTranscriptionResponse";
    @Metadata(description = "The complete audio translation response, kept as an exchange property (not a header) "
                            + "when storeFullResponse is enabled",
              javaType = "com.openai.models.audio.translations.TranslationCreateResponse")
    public static final String AUDIO_TRANSLATION_RESPONSE = "CamelOpenAIAudioTranslationResponse";

    // Batch Input Headers
    @Metadata(description = "The id of the batch to act on. Set by the batch operation, and read by "
                            + "batch-retrieve, batch-cancel and batch-results",
              javaType = "String")
    public static final String BATCH_ID = "CamelOpenAIBatchId";
    @Metadata(description = "The endpoint every request in the batch calls, such as /v1/chat/completions. Overrides "
                            + "the batchEndpoint option",
              javaType = "String")
    public static final String BATCH_ENDPOINT = "CamelOpenAIBatchEndpoint";
    @Metadata(description = "Metadata to attach to the batch. Overrides the batchMetadata option",
              javaType = "java.util.Map<String, String>")
    public static final String BATCH_METADATA = "CamelOpenAIBatchMetadata";
    @Metadata(description = "The custom_id of the request that OpenAIBatchAggregationStrategy builds from this "
                            + "message. Defaults to the message id",
              javaType = "String")
    public static final String BATCH_CUSTOM_ID = "CamelOpenAIBatchCustomId";
    @Metadata(description = "Which result file the batch-results operation downloads: 'output' or 'error'. "
                            + "Overrides the batchResultsFile option",
              javaType = "String")
    public static final String BATCH_RESULTS_FILE = "CamelOpenAIBatchResultsFile";

    // Batch Output Headers
    @Metadata(description = "The status of the batch: validating, failed, in_progress, finalizing, completed, "
                            + "expired, cancelling or cancelled",
              javaType = "String")
    public static final String BATCH_STATUS = "CamelOpenAIBatchStatus";
    @Metadata(description = "The id of the uploaded input file of the batch", javaType = "String")
    public static final String BATCH_INPUT_FILE_ID = "CamelOpenAIBatchInputFileId";
    @Metadata(description = "The id of the file holding the results of the successful requests", javaType = "String")
    public static final String BATCH_OUTPUT_FILE_ID = "CamelOpenAIBatchOutputFileId";
    @Metadata(description = "The id of the file holding the results of the failed requests", javaType = "String")
    public static final String BATCH_ERROR_FILE_ID = "CamelOpenAIBatchErrorFileId";
    @Metadata(description = "Total number of requests in the batch", javaType = "Long")
    public static final String BATCH_REQUEST_COUNT_TOTAL = "CamelOpenAIBatchRequestCountTotal";
    @Metadata(description = "Number of requests in the batch that completed successfully", javaType = "Long")
    public static final String BATCH_REQUEST_COUNT_COMPLETED = "CamelOpenAIBatchRequestCountCompleted";
    @Metadata(description = "Number of requests in the batch that failed", javaType = "Long")
    public static final String BATCH_REQUEST_COUNT_FAILED = "CamelOpenAIBatchRequestCountFailed";
    @Metadata(description = "The errors that made the batch fail validation, each a map of the code, message, param "
                            + "and line fields of the API",
              javaType = "java.util.List<java.util.Map<String, Object>>")
    public static final String BATCH_ERRORS = "CamelOpenAIBatchErrors";

    @Metadata(description = "The complete Batch object, kept as an exchange property (not a header) when "
                            + "storeFullResponse is enabled",
              javaType = "com.openai.models.batches.Batch")
    public static final String BATCH_RESPONSE = "CamelOpenAIBatchResponse";

    // Embeddings Input Headers
    @Metadata(description = "The model of embeddings, in place of the embeddingModel option",
              javaType = "String")
    public static final String EMBEDDING_MODEL = "CamelOpenAIEmbeddingModel";
    @Metadata(description = "The number of dimensions of the returned vectors, in place of the dimensions option",
              javaType = "Integer")
    public static final String EMBEDDING_DIMENSIONS = "CamelOpenAIEmbeddingDimensions";

    // Embeddings Output Headers
    @Metadata(description = "The embedding model that produced the vectors, as the API reports it",
              javaType = "String")
    public static final String EMBEDDING_RESPONSE_MODEL = "CamelOpenAIEmbeddingResponseModel";
    @Metadata(description = "The number of vectors returned",
              javaType = "Integer")
    public static final String EMBEDDING_COUNT = "CamelOpenAIEmbeddingCount";
    @Metadata(description = "The number of dimensions of the returned vectors",
              javaType = "Integer")
    public static final String EMBEDDING_VECTOR_SIZE = "CamelOpenAIEmbeddingVectorSize";

    // Similarity Helper Headers
    @Metadata(description = "A vector (a List of Float) to compare with the vector of the first input: their cosine "
                            + "similarity is then set in the CamelOpenAISimilarityScore header",
              javaType = "List<Float>")
    public static final String REFERENCE_EMBEDDING = "CamelOpenAIReferenceEmbedding";
    @Metadata(description = "The cosine similarity between the CamelOpenAIReferenceEmbedding vector and the vector of "
                            + "the first input, from -1.0 to 1.0, where higher is more similar",
              javaType = "Double")
    public static final String SIMILARITY_SCORE = "CamelOpenAISimilarityScore";
    @Metadata(description = "The input of embeddings: the text, or the List of texts for a List body",
              javaType = "String or List<String>")
    public static final String ORIGINAL_TEXT = "CamelOpenAIOriginalText";

    // Moderation Input Headers
    @Metadata(description = "The model of moderation, in place of the moderationModel option",
              javaType = "String")
    public static final String MODERATION_MODEL = "CamelOpenAIModerationModel";
    @Metadata(description = "Text to moderate together with an image body, such as the caption the image was posted "
                            + "with. The text and the image are scored as one input and share a single verdict. "
                            + "Ignored when the body is not an image",
              javaType = "String")
    public static final String MODERATION_TEXT = "CamelOpenAIModerationText";

    // Moderation Output Headers
    @Metadata(description = "Whether the moderation API flagged the input as violating the usage policies. "
                            + "For a batch of inputs this is true when at least one input was flagged",
              javaType = "Boolean")
    public static final String MODERATION_FLAGGED = "CamelOpenAIModerationFlagged";
    @Metadata(description = "One verdict per moderated input, in the order of the inputs. Each entry holds the keys "
                            + "'input', 'flagged', 'categories', 'categoryScores' and, when the provider reports it, "
                            + "'categoryAppliedInputTypes', so a batch can be split and routed per item",
              javaType = "java.util.List<java.util.Map<String, Object>>")
    public static final String MODERATION_RESULTS = "CamelOpenAIModerationResults";
    @Metadata(description = "The moderation categories and whether each one was violated, for a single input. "
                            + "Not set for a list body, where 'CamelOpenAIModerationResults' carries the verdicts",
              javaType = "java.util.Map<String, Boolean>")
    public static final String MODERATION_CATEGORIES = "CamelOpenAIModerationCategories";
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
    @Metadata(description = "The moderation model used in the response", javaType = "String")
    public static final String MODERATION_RESPONSE_MODEL = "CamelOpenAIModerationResponseModel";

    // Audio Transcription Input Headers
    @Metadata(description = "The model of audio-transcription and audio-translation, in place of the audioModel "
                            + "option",
              javaType = "String")
    public static final String AUDIO_MODEL = "CamelOpenAIAudioModel";
    @Metadata(description = "The language of the input audio in ISO-639-1 format, in place of the audioLanguage "
                            + "option",
              javaType = "String")
    public static final String AUDIO_LANGUAGE = "CamelOpenAIAudioLanguage";
    @Metadata(description = "The format in which the API returns the transcript (json, text, srt, verbose_json, vtt "
                            + "or diarized_json), in place of the audioResponseFormat option",
              javaType = "String")
    public static final String AUDIO_RESPONSE_FORMAT = "CamelOpenAIAudioResponseFormat";
    @Metadata(description = "The sampling temperature of audio-transcription and audio-translation, between 0 and 1, "
                            + "in place of the audioTemperature option",
              javaType = "Double")
    public static final String AUDIO_TEMPERATURE = "CamelOpenAIAudioTemperature";
    @Metadata(description = "A text to guide the style of the transcript or to continue a previous audio segment, in "
                            + "place of the audioPrompt option",
              javaType = "String")
    public static final String AUDIO_PROMPT = "CamelOpenAIAudioPrompt";
    @Metadata(description = "Comma-separated timestamp granularities (word, segment, or both) for verbose_json, in "
                            + "place of the audioTimestampGranularities option",
              javaType = "String")
    public static final String AUDIO_TIMESTAMP_GRANULARITIES = "CamelOpenAIAudioTimestampGranularities";
    @Metadata(description = "How the audio is cut into chunks (auto or vad), in place of the audioChunkingStrategy "
                            + "option",
              javaType = "String")
    public static final String AUDIO_CHUNKING_STRATEGY = "CamelOpenAIAudioChunkingStrategy";
    @Metadata(description = "Comma-separated names of up to 4 known speakers for diarized transcription, in place of "
                            + "the audioKnownSpeakerNames option",
              javaType = "String")
    public static final String AUDIO_KNOWN_SPEAKER_NAMES = "CamelOpenAIAudioKnownSpeakerNames";
    @Metadata(description = "Comma-separated audio samples of the known speakers for diarized transcription, in place "
                            + "of the audioKnownSpeakerReferences option",
              javaType = "String")
    public static final String AUDIO_KNOWN_SPEAKER_REFERENCES = "CamelOpenAIAudioKnownSpeakerReferences";
    @Metadata(description = "Comma-separated words or phrases that guide the transcription, in place of the "
                            + "audioKeywords option",
              javaType = "String")
    public static final String AUDIO_KEYWORDS = "CamelOpenAIAudioKeywords";
    @Metadata(description = "Comma-separated possible languages of the input audio in ISO-639-1 format, in place of "
                            + "the audioLanguages option",
              javaType = "String")
    public static final String AUDIO_LANGUAGES = "CamelOpenAIAudioLanguages";
    @Metadata(description = "Comma-separated additional information to ask for, such as logprobs, in place of the "
                            + "audioInclude option",
              javaType = "String")
    public static final String AUDIO_INCLUDE = "CamelOpenAIAudioInclude";

    // Audio Transcription/Translation Output Headers
    @Metadata(description = "The duration of the audio in seconds, for the verbose_json and diarized_json formats",
              javaType = "Double")
    public static final String AUDIO_DURATION = "CamelOpenAIAudioDuration";
    @Metadata(description = "Speaker-labelled segments from diarized_json transcription", javaType = "java.util.List")
    public static final String AUDIO_DIARIZED_SEGMENTS = "CamelOpenAIAudioDiarizedSegments";
    @Metadata(description = "The language of the audio, for the verbose_json format",
              javaType = "String")
    public static final String AUDIO_DETECTED_LANGUAGE = "CamelOpenAIAudioDetectedLanguage";

    // Audio Speech (Text-to-Speech) Input Headers
    @Metadata(description = "The model of audio-speech, in place of the speechModel option",
              javaType = "String")
    public static final String SPEECH_MODEL = "CamelOpenAISpeechModel";
    @Metadata(description = "The voice of the generated audio, in place of the speechVoice option",
              javaType = "String")
    public static final String SPEECH_VOICE = "CamelOpenAISpeechVoice";
    @Metadata(description = "The audio format of the generated speech (mp3, opus, aac, flac, wav or pcm), in place of "
                            + "the speechResponseFormat option",
              javaType = "String")
    public static final String SPEECH_RESPONSE_FORMAT = "CamelOpenAISpeechResponseFormat";
    @Metadata(description = "The speed of the generated audio, from 0.25 to 4.0, in place of the speechSpeed option",
              javaType = "Double")
    public static final String SPEECH_SPEED = "CamelOpenAISpeechSpeed";
    @Metadata(description = "Instructions to control the voice of the generated audio (not supported by tts-1 and "
                            + "tts-1-hd), in place of the speechInstructions option",
              javaType = "String")
    public static final String SPEECH_INSTRUCTIONS = "CamelOpenAISpeechInstructions";

    // Image Generation/Edit Input Headers
    @Metadata(description = "The model of image-generation and image-edit, such as gpt-image-1, in place of the "
                            + "imageModel option",
              javaType = "String")
    public static final String IMAGE_MODEL = "CamelOpenAIImageModel";
    @Metadata(description = "The prompt describing the image to generate, or the edit to apply, in place of the "
                            + "imagePrompt option and, for image-generation, of the message body",
              javaType = "String")
    public static final String IMAGE_PROMPT = "CamelOpenAIImagePrompt";
    @Metadata(description = "The size of the generated image (e.g. 1024x1024, 1536x1024 or auto), in place of the "
                            + "imageSize option",
              javaType = "String")
    public static final String IMAGE_SIZE = "CamelOpenAIImageSize";
    @Metadata(description = "The quality of the generated image (auto, high, medium or low for the GPT image models), "
                            + "in place of the imageQuality option",
              javaType = "String")
    public static final String IMAGE_QUALITY = "CamelOpenAIImageQuality";
    @Metadata(description = "The response format of the generated image (url or b64_json), in place of the "
                            + "imageResponseFormat option. Rejected by the GPT image models, which always return base64",
              javaType = "String")
    public static final String IMAGE_RESPONSE_FORMAT = "CamelOpenAIImageResponseFormat";
    @Metadata(description = "The number of images to generate, between 1 and 10, in place of the imageCount option",
              javaType = "Integer")
    public static final String IMAGE_COUNT = "CamelOpenAIImageCount";
    @Metadata(description = "The background of the generated image (transparent, opaque or auto), in place of the "
                            + "imageBackground option. Only supported by the GPT image models",
              javaType = "String")
    public static final String IMAGE_BACKGROUND = "CamelOpenAIImageBackground";
    @Metadata(description = "The output format of the generated image (png, jpeg or webp), in place of the "
                            + "imageOutputFormat option. Only supported by the GPT image models",
              javaType = "String")
    public static final String IMAGE_OUTPUT_FORMAT = "CamelOpenAIImageOutputFormat";
    @Metadata(description = "The compression level from 0 to 100 for the webp and jpeg output formats, in place of "
                            + "the imageOutputCompression option. Only supported by the GPT image models",
              javaType = "Integer")
    public static final String IMAGE_OUTPUT_COMPRESSION = "CamelOpenAIImageOutputCompression";
    @Metadata(description = "The style of the generated image (vivid or natural), in place of the imageStyle option. "
                            + "A dall-e-3 option",
              javaType = "String")
    public static final String IMAGE_STYLE = "CamelOpenAIImageStyle";
    @Metadata(description = "The content moderation level of image generation (low or auto), in place of the "
                            + "imageModeration option. Only supported by the GPT image models",
              javaType = "String")
    public static final String IMAGE_MODERATION = "CamelOpenAIImageModeration";
    @Metadata(description = "How closely the edit must match the style and features of the input image (high or low), "
                            + "in place of the imageInputFidelity option. Only supported by image-edit on gpt-image-1 "
                            + "and gpt-image-1.5",
              javaType = "String")
    public static final String IMAGE_INPUT_FIDELITY = "CamelOpenAIImageInputFidelity";
    @Metadata(description = "An optional PNG mask for the image-edit operation, where the fully transparent areas "
                            + "indicate where the image should be edited",
              javaType = "byte[], java.io.File, java.nio.file.Path or java.io.InputStream")
    public static final String IMAGE_MASK = "CamelOpenAIImageMask";

    // Image Generation/Edit Output Headers
    @Metadata(description = "The number of images returned in the response", javaType = "Integer")
    public static final String IMAGE_RESULT_COUNT = "CamelOpenAIImageResultCount";
    @Metadata(description = "The prompt as revised by the model, when a single image is returned (dall-e-3)",
              javaType = "String")
    public static final String IMAGE_REVISED_PROMPT = "CamelOpenAIImageRevisedPrompt";
    @Metadata(description = "The prompts as revised by the model, one entry per returned image (dall-e-3)",
              javaType = "java.util.List<String>")
    public static final String IMAGE_REVISED_PROMPTS = "CamelOpenAIImageRevisedPrompts";
    @Metadata(description = "The number of input tokens billed for the image request. "
                            + "Only reported by GPT image models",
              javaType = "Long")
    public static final String IMAGE_INPUT_TOKENS = "CamelOpenAIImageInputTokens";
    @Metadata(description = "The number of output tokens billed for the image request. "
                            + "Only reported by GPT image models",
              javaType = "Long")
    public static final String IMAGE_OUTPUT_TOKENS = "CamelOpenAIImageOutputTokens";
    @Metadata(description = "The total number of tokens billed for the image request. "
                            + "Only reported by GPT image models",
              javaType = "Long")
    public static final String IMAGE_TOTAL_TOKENS = "CamelOpenAIImageTotalTokens";

    private OpenAIConstants() {
        // Utility class
    }
}
