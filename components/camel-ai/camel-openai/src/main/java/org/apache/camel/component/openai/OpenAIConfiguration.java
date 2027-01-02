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

import java.util.Map;

import com.openai.core.ClientOptions;
import org.apache.camel.component.ai.tool.AiToolSearch;
import org.apache.camel.component.ai.tool.AiToolSearchStrategy;
import org.apache.camel.spi.Metadata;
import org.apache.camel.spi.UriParam;
import org.apache.camel.spi.UriParams;
import org.apache.camel.support.jsse.SSLContextParameters;

/**
 * Configuration for OpenAI component.
 */
@UriParams
public class OpenAIConfiguration implements Cloneable {

    @UriParam(label = "consumer", security = "secret")
    @Metadata(description = "The webhook signing secret of the OpenAI dashboard (it starts with whsec_), used to verify "
                            + "the signature of the events. Required by the webhook operation.",
              security = "secret")
    private String webhookSecret;

    @UriParam(label = "consumer", defaultValue = "/openai/webhook")
    @Metadata(description = "The HTTP path the webhook operation listens on.")
    private String webhookPath = "/openai/webhook";

    @UriParam(label = "consumer")
    @Metadata(description = "The component, or the bean, that serves the HTTP endpoint of the webhook operation. It "
                            + "must implement RestConsumerFactory, for example platform-http, which is used when it is "
                            + "on the classpath. Also read from the rest configuration when not set.")
    private String httpServerComponent;

    @UriParam(label = "consumer", defaultValue = "1048576")
    @Metadata(description = "The largest webhook request body that is read, in bytes. A bigger request is answered "
                            + "with 413 and is not verified.")
    private int webhookMaxPayloadSize = 1048576;

    @UriParam(security = "secret")
    @Metadata(description = "The API key, sent as a bearer token in the Authorization header. When not set, the "
                            + "OPENAI_API_KEY environment variable and then the openai.api.key system property are used. "
                            + "Ignored when oauthProfile is set. Optional for a server that checks no key, such as a "
                            + "local Ollama, vLLM or LM Studio (with baseUrl): without any key, the requests are sent "
                            + "without an Authorization header.",
              security = "secret")
    private String apiKey;

    @UriParam(label = "security")
    @Metadata(description = "OAuth profile name for obtaining an access token via the OAuth 2.0 Client Credentials grant. "
                            + "When set, the token is acquired from the configured identity provider and used instead of apiKey. "
                            + "Requires camel-oauth on the classpath. The profile properties are resolved from "
                            + "camel.oauth.myProfile.client-id, camel.oauth.myProfile.client-secret, "
                            + "and camel.oauth.myProfile.token-endpoint, where myProfile is the profile name.")
    private String oauthProfile;

    @UriParam
    @Metadata(description = "The base URL of the API, the path included, such as http://127.0.0.1:11434/v1 for Ollama "
                            + "or the URL of another OpenAI-compatible server. The OPENAI_BASE_URL environment variable "
                            + "is not read.",
              defaultValue = ClientOptions.PRODUCTION_URL)
    private String baseUrl = ClientOptions.PRODUCTION_URL;

    @UriParam(defaultValue = "0")
    @Metadata(description = "Timeout in milliseconds for a whole HTTP call of the OpenAI SDK client, from sending the "
                            + "request to reading the end of the response (of a streamed answer too). Each retry is a new "
                            + "call. When 0 or negative, the SDK default (10 minutes) is used. Also the read and write "
                            + "timeout when readTimeout and writeTimeout are not set.")
    private long requestTimeout;

    @UriParam(defaultValue = "0")
    @Metadata(description = "Timeout in milliseconds for establishing the TCP connection to the API. "
                            + "A connect timeout means the endpoint was unreachable, so the request never ran and is "
                            + "safe to retry. When 0 or negative, the SDK default (1 minute) is used.")
    private long connectTimeout;

    @UriParam(defaultValue = "0")
    @Metadata(description = "Timeout in milliseconds for reading the response. A read timeout means the model was slow "
                            + "mid-generation, so the request may have been processed. "
                            + "When 0 or negative, requestTimeout applies.")
    private long readTimeout;

    @UriParam(defaultValue = "0")
    @Metadata(description = "Timeout in milliseconds for writing the request body, which matters for large payloads "
                            + "such as audio and image uploads. When 0 or negative, requestTimeout applies.")
    private long writeTimeout;

    @UriParam(defaultValue = "2")
    @Metadata(description = "Maximum number of times the OpenAI SDK client retries a failed request, with exponential "
                            + "backoff: on a connection error and on HTTP 408, 409, 429 and 5xx, waiting as long as a "
                            + "Retry-After header asks. 0 disables the retries.")
    private int maxRetries = 2;

    @UriParam(prefix = "additionalHeader.", multiValue = true)
    @Metadata(description = "Additional HTTP headers to send with every API call, such as "
                            + "additionalHeader.OpenAI-Organization=my-org, or additionalHeader.api-key=secret for a "
                            + "server that takes its key in another header. Values may contain secrets.",
              security = "secret")
    private Map<String, Object> additionalHeader;

    @UriParam
    @Metadata(description = "The model of the chat-completion and responses operations and of the requests that the "
                            + "batch operation builds for them, such as gpt-6-luna or a model name of an OpenAI-compatible "
                            + "server. Required by these operations; the other operations have model options of their "
                            + "own, and decisions takes the model from its body.")
    private String model;

    @UriParam
    @Metadata(description = "The sampling temperature, between 0 and 2: higher values such as 0.8 make the answer more "
                            + "random, lower values such as 0.2 more focused. OpenAI recommends changing temperature or "
                            + "topP, not both. The reasoning models of OpenAI, such as gpt-6-luna, refuse a value "
                            + "other than their default. When not set, it is not sent and the model default applies. Used by "
                            + "chat-completion, responses and batch.")
    private Double temperature;

    @UriParam
    @Metadata(description = "Nucleus sampling, between 0 and 1: the model only considers the tokens that make up this "
                            + "top probability mass, so 0.1 means the top 10%. OpenAI recommends changing temperature or "
                            + "topP, not both. When not set, it is not sent and the model default applies. Used by "
                            + "chat-completion, responses and batch.")
    private Double topP;

    @UriParam
    @Metadata(description = "Upper bound for the number of tokens the model generates for an answer, the reasoning "
                            + "tokens included: sent as max_completion_tokens by chat-completion and as max_output_tokens "
                            + "by responses (and in the batch requests for them). When not set, the limit of the model "
                            + "applies. For chat-completion, a server that reads only max_tokens, such as Ollama before "
                            + "0.40.23, ignores it: also set additionalBodyProperty.max_tokens to the same value.")
    private Integer maxTokens;

    @UriParam(defaultValue = "false")
    @Metadata(description = "Stream the answer of chat-completion: the message body is an Iterator of "
                            + "ChatCompletionChunk, for example for a streaming split, and the stream is closed when the "
                            + "exchange completes. A streamed answer sets no response headers, does not update the "
                            + "conversation memory and is not stripped of think blocks. When tools run in the tool loop, "
                            + "the request is not streamed. The responses and batch operations reject it.")
    private boolean streaming = false;

    @UriParam
    @Metadata(description = "Fully qualified name of a Java class from which the OpenAI SDK builds a strict JSON schema "
                            + "that the answer must follow (structured outputs). The message body is the JSON text of "
                            + "the answer, not an instance of the class. Takes precedence over jsonSchema. Used by "
                            + "chat-completion, responses and batch.")
    private String outputClass;

    @UriParam
    @Metadata(description = "A JSON schema (a JSON object) that the answer must follow (structured outputs), sent as the "
                            + "json_schema response format named camel_schema by chat-completion, responses and batch. "
                            + "Inline JSON, or for chat-completion and responses also a resource such as "
                            + "resource:classpath:schema.json. Camel does not validate the answer against it. Ignored "
                            + "when outputClass is set.",
              supportFileReference = true, largeInput = true,
              inputLanguage = "json")
    private String jsonSchema;

    @UriParam(defaultValue = "false")
    @Metadata(defaultValue = "false",
              description = "Whether the model must follow jsonSchema exactly (strict structured outputs): sets strict to"
                            + " true in the JSON schema response format of chat-completion, the Responses API and batch."
                            + " OpenAI then only accepts a schema that meets its rules, every property of each object listed"
                            + " in required and additionalProperties false on every object, and rejects any other with HTTP"
                            + " 400. Without it, OpenAI takes the schema as a hint, and the answer can miss required fields"
                            + " or have others. Other OpenAI-compatible servers may ignore it.")
    private boolean jsonSchemaStrict;

    @UriParam
    @Metadata(description = "The id of a stored response that the request continues, sent as previous_response_id, so "
                            + "that the server keeps the conversation state (responses only). Cannot be combined with "
                            + "conversationId. With conversationMemory, the id of the last response of the exchange is "
                            + "used when this is not set.")
    private String previousResponseId;

    @UriParam
    @Metadata(description = "Id of a conversation created with the OpenAI Conversations API to run the request in. "
                            + "The conversation keeps its items across exchanges. Cannot be combined with "
                            + "previousResponseId (Responses API only)")
    private String conversationId;

    @UriParam(defaultValue = "false")
    @Metadata(description = "Run the model response in the background (Responses API only). The exchange completes as "
                            + "soon as the response is queued, with an empty body and the CamelOpenAIResponseStatus "
                            + "header, and the response is stored so that it can be retrieved later. Cannot be "
                            + "combined with automatic tool execution")
    private boolean background;

    @UriParam
    @Metadata(description = "Comma-separated hosted tools that OpenAI runs itself for the responses operation: "
                            + "web_search, file_search (which needs fileSearchVectorStoreIds) and code_interpreter (in a "
                            + "container that OpenAI creates).")
    private String builtinTools;

    @UriParam(security = "secret")
    @Metadata(description = "JSON array of hosted MCP tool definitions passed to the Responses API as OpenAI mcp tools. "
                            + "Every field of the API is sent, such as server_label, server_url, require_approval, "
                            + "allowed_tools, headers and authorization. Marked secret because it can carry credentials.",
              inputLanguage = "json", largeInput = true, security = "secret")
    private String hostedMcpTools;

    @UriParam
    @Metadata(description = "Comma-separated ids of the vector stores that the file_search hosted tool searches. "
                            + "Required when builtinTools includes file_search.")
    private String fileSearchVectorStoreIds;

    @UriParam(defaultValue = "false")
    @Metadata(description = "Enable conversation memory per Exchange. The chat-completion operation keeps the message "
                            + "history in the conversationHistoryProperty exchange property. The responses operation "
                            + "keeps the conversation on the server, stores the last response id in that property and "
                            + "sends it as previous_response_id, which requires a server that stores responses")
    private boolean conversationMemory = false;

    @UriParam(defaultValue = "CamelOpenAIConversationHistory")
    @Metadata(description = "The name of the exchange property that holds the conversation memory: the List of "
                            + "ChatCompletionMessageParam of chat-completion, which tool-execution also reads and "
                            + "updates, or the id of the last response of responses.")
    private String conversationHistoryProperty = "CamelOpenAIConversationHistory";

    @UriParam(defaultValue = "0")
    @Metadata(description = "When conversationMemory is enabled, retain at most this many messages in the exchange "
                            + "conversation history. System and developer messages are prepended separately and are not "
                            + "stored in history. Assistant tool-call blocks are kept intact and may retain slightly "
                            + "more than this limit to preserve tool result pairing. When 0, no message limit is applied.")
    private int maxHistoryMessages;

    @UriParam(defaultValue = "0")
    @Metadata(description = "When conversationMemory is enabled, trim conversation history using a token estimate "
                            + "(character count / 4, including image payload size for multi-modal user messages). "
                            + "Oldest segments are dropped first until the estimated tokens are within this limit. "
                            + "Assistant tool-call blocks are removed as a unit with their tool results. The most recent "
                            + "segment is always retained, even when it alone exceeds this limit. When 0, "
                            + "no token limit is applied.")
    private int maxHistoryTokens;

    @UriParam
    @Metadata(description = "The text of the user message of chat-completion and responses. When set, it replaces a "
                            + "text body, which is then not sent. With an image or PDF body (chat-completion also audio), "
                            + "it is the text sent along with the file, and then required.",
              largeInput = true)
    private String userMessage;

    @UriParam
    @Metadata(description = "The system message, sent before the conversation by chat-completion and as the "
                            + "instructions by responses (and in the batch requests for them). With conversationMemory, "
                            + "a chat-completion endpoint with this option clears the stored history at every call, so "
                            + "every call starts a new conversation.",
              largeInput = true)
    private String systemMessage;

    @UriParam
    @Metadata(description = "The developer message, instructions that the model follows over the user message: sent "
                            + "after the system message and before the conversation by chat-completion, and as the first "
                            + "input item by responses (and in the batch requests for them).",
              largeInput = true)
    private String developerMessage;

    @UriParam(defaultValue = "false")
    @Metadata(description = "Keep the full SDK response object in an exchange property (not a header), except for a "
                            + "streamed answer: CamelOpenAIResponse for chat-completion, which tool-execution needs, "
                            + "CamelOpenAIResponsesResponse for responses, responses-retrieve and responses-cancel, "
                            + "CamelOpenAIBatchResponse for batch, batch-retrieve and batch-cancel, "
                            + "CamelOpenAIModerationResponse for moderation, CamelOpenAIImageResponse for "
                            + "image-generation and image-edit, CamelOpenAIEmbeddingsResponse for embeddings "
                            + "(CamelOpenAIEmbeddingsResponses, the List of the responses, when maxEmbeddingInputsPerRequest "
                            + "splits the texts in several requests), "
                            + "CamelOpenAIAudioTranscriptionResponse for audio-transcription and "
                            + "CamelOpenAIAudioTranslationResponse for audio-translation.")
    private boolean storeFullResponse = false;

    @UriParam(defaultValue = "false")
    @Metadata(description = "Remove the think block (from the opening to the closing think tag) at the start of the "
                            + "answer of chat-completion, which reasoning models such as Qwen3 and DeepSeek-R1 write on "
                            + "some servers, and put its text in the CamelOpenAIThinkingContent header. A streamed "
                            + "answer is not changed.")
    private boolean stripThinking = false;

    @UriParam(enums = "/v1/responses,/v1/chat/completions,/v1/embeddings,/v1/completions,/v1/moderations,"
                      + "/v1/images/generations,/v1/images/edits,/v1/videos")
    @Metadata(description = "The endpoint every request in a batch calls. Required by the batch operation, which "
                            + "validates it against the endpoints the Batch API supports.")
    private String batchEndpoint;

    @UriParam(prefix = "batchMetadata.", multiValue = true)
    @Metadata(description = "Metadata (key-value pairs) to attach to a batch, used to find it again later "
                            + "(e.g. batchMetadata.job=nightly-enrichment)")
    private Map<String, Object> batchMetadata;

    @UriParam(defaultValue = "output", enums = "output,error")
    @Metadata(description = "Which result file the batch-results operation downloads: the output file holding the "
                            + "results of the successful requests, or the error file holding the failed ones.")
    private String batchResultsFile = "output";

    @UriParam(prefix = "additionalBodyProperty.", multiValue = true)
    @Metadata(description = "Extra top-level fields of the JSON request body of chat-completion and responses (and of "
                            + "the batch requests built for them), such as fields that only an OpenAI-compatible server "
                            + "knows (e.g. additionalBodyProperty.top_k=20). A value that parses as JSON, such as a "
                            + "number, true or an object, is sent as that JSON, any other as a string.")
    private Map<String, Object> additionalBodyProperty;

    @UriParam(prefix = "additionalResponseHeader.", multiValue = true)
    @Metadata(description = "Copy fields of the answer message that the OpenAI API does not define, such as those an "
                            + "OpenAI-compatible server adds, to headers: the key is the field name in the message of "
                            + "the first choice, the value the header name (e.g. "
                            + "additionalResponseHeader.reasoning_content=MyReasoningHeader). A string field is copied as "
                            + "it is, any other as its JSON. Only used by chat-completion, and not for a streamed answer.")
    private Map<String, Object> additionalResponseHeader;

    @UriParam(prefix = "mcpServer.", multiValue = true)
    @Metadata(description = "MCP (Model Context Protocol) server configurations. "
                            + "Define servers using prefix notation, where myServer stands for the name of the server: "
                            + "mcpServer.myServer.transportType=stdio|sse|streamableHttp (sse is deprecated), "
                            + "mcpServer.myServer.command=npx (stdio), "
                            + "mcpServer.myServer.args=arg1,arg2 (stdio, comma-separated), "
                            + "mcpServer.myServer.url=http://localhost:8080/mcp (sse/streamableHttp, the URL of the endpoint "
                            + "of the server, path included, such as http://localhost:8080/sse for sse), "
                            + "mcpServer.myServer.oauthProfile=myProfile (OAuth profile for HTTP auth, requires camel-oauth), "
                            + "mcpServer.myServer.toolNames=tool1,tool2 (optional comma-separated include list to restrict "
                            + "which tools are registered from this server)")
    private Map<String, Object> mcpServer;

    @UriParam(defaultValue = "50")
    @Metadata(description = "Maximum number of rounds of tool calls in the tool loop of chat-completion and responses. "
                            + "When the model still asks for tools after that many rounds, the exchange fails with an "
                            + "IllegalStateException.")
    private int maxToolIterations = 50;

    @UriParam(defaultValue = "0")
    @Metadata(description = "Maximum cumulative prompt plus completion tokens allowed across the tool loop. "
                            + "When 0 or negative, no token budget is enforced. Enforcement runs after each API call "
                            + "that requests further tool execution, so actual spend may exceed the configured budget "
                            + "by up to one call (typically the largest, as the prompt grows each iteration). "
                            + "A final text response is returned even when cumulative usage exceeds the budget; "
                            + "otherwise the exchange fails with an IllegalStateException.")
    private long maxAgenticTokens;

    @UriParam(defaultValue = "true")
    @Metadata(description = "When true, run the tool calls the model asks for, both MCP tools (mcpServer.*) and route "
                            + "tools (tags), and send the results back to the model until it answers. When false, the tool "
                            + "calls are returned as the message body for the route to handle.")
    private boolean autoToolExecution = true;

    @UriParam
    @Metadata(description = "Comma-separated tags for discovering route-based tools registered via the ai-tool component. "
                            + "When set, matching tools from the shared AiToolRegistry are exposed to the model alongside MCP tools, "
                            + "and run in the same tool loop (see autoToolExecution). No MCP server is needed for route tools.")
    private String tags;

    @UriParam
    @Metadata(description = "Comma-separated list of MCP protocol versions to advertise when connecting to MCP servers "
                            + "using Streamable HTTP transport. When not set, the SDK default is used. "
                            + "Example: 2024-11-05,2025-03-26,2025-06-18")
    private String mcpProtocolVersions;

    @UriParam(defaultValue = "20")
    @Metadata(description = "Timeout in seconds for MCP tool call requests. Applies to all MCP operations including "
                            + "tool execution and initialization.")
    private int mcpTimeout = 20;

    @UriParam(defaultValue = "true")
    @Metadata(description = "Automatically reconnect to MCP servers when a tool call fails due to a transport error, "
                            + "and retry the call once.")
    private boolean mcpReconnect = true;

    @UriParam(defaultValue = "true")
    @Metadata(description = "Refresh the advertised tool list when an MCP server notifies that its tools changed. "
                            + "Set to false to keep the tool list fixed to what was listed when the endpoint started, "
                            + "for deployments that require a deterministic set of tools.")
    private boolean mcpToolRefresh = true;

    @UriParam(enums = "failExchange,repromptModel", defaultValue = "failExchange")
    @Metadata(description = "Strategy for handling exceptions thrown during MCP tool execution. "
                            + "'failExchange' (default) propagates the exception to the Camel exchange so that standard Camel "
                            + "error handling (onException, dead-letter channel) can process it. This is the safer default "
                            + "because 'repromptModel' sends raw exception messages (which may contain connection strings, "
                            + "hostnames, or internal paths) to a third-party LLM provider. "
                            + "'repromptModel' catches the error and sends it back to the model as a tool result "
                            + "so the model can attempt to recover.")
    private ToolExecutionErrorStrategy toolExecutionErrorStrategy = ToolExecutionErrorStrategy.FAIL_EXCHANGE;

    @UriParam(enums = "failExchange,repromptModel", defaultValue = "failExchange")
    @Metadata(description = "Strategy for handling tool names hallucinated by the model (tool not found in any MCP server). "
                            + "'failExchange' (default) throws an IllegalStateException, failing the exchange immediately. "
                            + "'repromptModel' sends a corrective tool result listing the available tools so the model "
                            + "can self-correct and retry. The maxToolIterations option bounds retries.")
    private HallucinatedToolNameStrategy hallucinatedToolNameStrategy = HallucinatedToolNameStrategy.FAIL_EXCHANGE;

    @UriParam(defaultValue = "false")
    @Metadata(description = "Execute the tool calls returned by the model in a single response concurrently instead of "
                            + "sequentially. Tool calls in the same batch are independent by design, so this reduces the "
                            + "latency of a batch to that of its slowest tool. Results are always fed back to the model in "
                            + "the original tool call order. Note that with toolExecutionErrorStrategy=failExchange the "
                            + "sibling tool calls already dispatched complete before the exchange fails.")
    private boolean parallelToolExecution;

    @UriParam(defaultValue = "0")
    @Metadata(description = "Timeout in milliseconds for a batch of parallel tool calls, so that one slow tool cannot "
                            + "block the whole batch. The timeout applies to the batch as a whole, not per tool call. "
                            + "A tool call that exceeds it is cancelled and handled according to toolExecutionErrorStrategy. "
                            + "The default of 0 disables the batch timeout and relies on mcpTimeout, which already bounds "
                            + "each individual MCP request. Only used when parallelToolExecution=true.")
    private long parallelToolTimeout;

    @UriParam(defaultValue = "false")
    @Metadata(description = "When true, route tools marked searchable and remote MCP tools are omitted from the initial "
                            + "model request and exposed through one synthetic search tool. Directly visible tools stay "
                            + "in the request. Search is a visibility policy, not authorization. Enabling it does not "
                            + "skip MCP tools/list; it only reduces the definitions sent to the model. When false, every "
                            + "eligible tool is sent as before and the searchable flag has no effect.")
    private boolean toolSearch;

    @UriParam(defaultValue = "5")
    @Metadata(description = "Maximum number of tools returned by one tool search. Route and MCP tools are ranked "
                            + "together against this limit.")
    private int toolSearchMaxResults = AiToolSearch.DEFAULT_MAX_RESULTS;

    @UriParam(enums = "KEYWORD,VECTOR", defaultValue = "KEYWORD")
    @Metadata(description = "How tool search ranks route and MCP tools. 'KEYWORD' matches the tool name and description. "
                            + "'VECTOR' uses cosine similarity and requires toolSearchEmbeddingModel. Vector search "
                            + "does not fall back to keyword search.")
    private AiToolSearchStrategy toolSearchStrategy = AiToolSearchStrategy.KEYWORD;

    @UriParam
    @Metadata(description = "Embedding model used when toolSearchStrategy=VECTOR, for example text-embedding-3-small. "
                            + "Required for vector search. It is not read from the embeddings operation model option.")
    private String toolSearchEmbeddingModel;

    // ========== EMBEDDINGS CONFIGURATION ==========

    @UriParam
    @Metadata(description = "The model of the embeddings operation and of the /v1/embeddings requests that the batch "
                            + "operation builds, such as text-embedding-3-small. Required by the embeddings operation.")
    private String embeddingModel;

    @UriParam
    @Metadata(description = "The number of dimensions of the returned vectors, for the models that can shorten them "
                            + "(text-embedding-3 and later). When not set, the vectors have the full size of the model.")
    private Integer dimensions;

    @UriParam(enums = "float,base64", defaultValue = "base64")
    @Metadata(description = "The format in which the API returns the vectors: base64 (a smaller response) or float. The "
                            + "SDK decodes both, so each vector is a List of Float either way. Use float for an "
                            + "OpenAI-compatible server that does not support base64.")
    private String encodingFormat = "base64";

    @UriParam
    @Metadata(description = "The most texts that the embeddings operation sends in one request. A List body with more"
                            + " texts is sent in several requests of at most that many texts, one after the other, and"
                            + " the result is that of one request: one vector per text, in the order of the texts, and"
                            + " the totals of the tokens. It counts texts, not tokens: OpenAI also limits the tokens of a"
                            + " request, so choose a number of texts that stays under that limit. When a request fails,"
                            + " the exchange fails and the message is not changed. When not set, a List is sent in one"
                            + " request.")
    private Integer maxEmbeddingInputsPerRequest;

    // ========== AUDIO TRANSCRIPTION CONFIGURATION ==========

    @UriParam
    @Metadata(description = "The model of the audio-transcription and audio-translation operations, such as "
                            + "gpt-transcribe. OpenAI stops whisper-1, the gpt-4o-transcribe models and the translation endpoint on "
                            + "February 26, 2027, so audio-translation then needs another server (baseUrl). Required by these "
                            + "operations.")
    private String audioModel;

    @UriParam
    @Metadata(description = "The language of the input audio in ISO-639-1 format (e.g. en), which improves accuracy "
                            + "and latency (audio-transcription only).")
    private String audioLanguage;

    @UriParam
    @Metadata(description = "A text to guide the style of the transcription or translation, or to continue a previous "
                            + "audio segment: in the language of the audio for audio-transcription, in English for "
                            + "audio-translation. Not supported by gpt-4o-transcribe-diarize.")
    private String audioPrompt;

    @UriParam(enums = "json,text,srt,verbose_json,vtt,diarized_json", defaultValue = "json")
    @Metadata(description = "The format in which the API returns the transcript. The message body is its text (for srt "
                            + "and vtt the subtitles); verbose_json also sets the duration and detected language headers, "
                            + "diarized_json the speaker segments. gpt-4o-transcribe and gpt-4o-mini-transcribe only "
                            + "support json, and audio-translation does not support diarized_json.")
    private String audioResponseFormat = "json";

    @UriParam
    @Metadata(description = "The sampling temperature of audio-transcription and audio-translation, between 0 and 1. "
                            + "With 0, the model raises the temperature itself, using log probabilities, until certain "
                            + "thresholds are hit. When not set, it is not sent and the API default applies.")
    private Double audioTemperature;

    @UriParam
    @Metadata(description = "Comma-separated timestamp granularities of audio-transcription: word, segment, or both. "
                            + "Requires audioResponseFormat=verbose_json, and the timestamps are only in the full "
                            + "response (storeFullResponse). Word timestamps add latency. Not available for "
                            + "gpt-4o-transcribe-diarize.")
    private String audioTimestampGranularities;

    @UriParam(enums = "auto,vad")
    @Metadata(description = "How audio-transcription cuts the audio into chunks: auto (normalize the loudness, then "
                            + "voice activity detection) or vad (server voice activity detection with its default "
                            + "settings). When not set, the audio is transcribed as one block. Required by "
                            + "gpt-4o-transcribe-diarize for audio longer than 30 seconds.")
    private String audioChunkingStrategy;

    @UriParam
    @Metadata(description = "Comma-separated names of up to 4 known speakers (such as customer,agent) for diarized "
                            + "transcription, in the order of the samples of audioKnownSpeakerReferences.")
    private String audioKnownSpeakerNames;

    @UriParam
    @Metadata(description = "Comma-separated audio samples of the known speakers for diarized transcription, 2 to 10 "
                            + "seconds each, in the order of audioKnownSpeakerNames. Each sample is a data URL (such "
                            + "as data:audio/wav;base64,...), so the list is split only at a comma followed by data:.")
    private String audioKnownSpeakerReferences;

    @UriParam
    @Metadata(description = "Comma-separated words or phrases that guide the transcription, such as names and terms. "
                            + "Supported by gpt-transcribe.")
    private String audioKeywords;

    @UriParam
    @Metadata(description = "Comma-separated possible languages of the input audio, in ISO-639-1 format. Supported by "
                            + "gpt-transcribe.")
    private String audioLanguages;

    @UriParam
    @Metadata(description = "Comma-separated additional information that audio-transcription asks for: logprobs, the "
                            + "log probabilities of the tokens, which are only in the full response (storeFullResponse). "
                            + "logprobs only works with the json format on gpt-4o-transcribe, gpt-4o-mini-transcribe and "
                            + "gpt-4o-mini-transcribe-2025-12-15.")
    private String audioInclude;

    // ========== MODERATION CONFIGURATION ==========

    @UriParam(defaultValue = "omni-moderation-latest")
    @Metadata(description = "The model of the moderation operation and of the /v1/moderations requests that the batch "
                            + "operation builds. The omni-moderation models also moderate images.")
    private String moderationModel = "omni-moderation-latest";

    // ========== AUDIO SPEECH (TEXT-TO-SPEECH) CONFIGURATION ==========

    @UriParam
    @Metadata(description = "The model of the audio-speech operation, as the server names it. OpenAI stops all its models "
                            + "for this operation (gpt-4o-mini-tts, tts-1 and tts-1-hd) on January 6, 2027, so it then needs "
                            + "another server (baseUrl). Required by the operation.")
    private String speechModel;

    @UriParam(defaultValue = "alloy")
    @Metadata(description = "The voice of the generated audio: alloy, ash, ballad, coral, echo, fable, onyx, nova, "
                            + "sage, shimmer, verse, marin or cedar.")
    private String speechVoice = "alloy";

    @UriParam(enums = "mp3,opus,aac,flac,wav,pcm", defaultValue = "mp3")
    @Metadata(description = "The audio format of the generated speech. The message body is the audio as a byte[], and "
                            + "the Content-Type header is set to its media type.")
    private String speechResponseFormat = "mp3";

    @UriParam
    @Metadata(description = "The speed of the generated audio, from 0.25 to 4.0. When not set, it is not sent and the "
                            + "API uses 1.0, the normal speed.")
    private Double speechSpeed;

    @UriParam
    @Metadata(description = "Optional instructions to control the voice of the generated audio. "
                            + "Does not work with tts-1 or tts-1-hd.")
    private String speechInstructions;

    // ========== IMAGE GENERATION/EDIT CONFIGURATION ==========

    @UriParam
    @Metadata(description = "The model to use for image generation or editing (e.g., gpt-image-2.6-flare, "
                            + "gpt-image-2.6-sunburst). Required for the image-generation "
                            + "and image-edit operations, because the model determines which of the other image "
                            + "options are accepted. The DALL-E models and the earlier GPT image models are shut down or "
                            + "deprecated by OpenAI, but remain valid values for OpenAI-compatible providers.")
    private String imageModel;

    @UriParam
    @Metadata(description = "The prompt describing the image to generate, or the edit to apply. For image-generation "
                            + "the message body is used when this is not set; for image-edit the body carries the "
                            + "input image, so the prompt must come from this option or from the "
                            + "CamelOpenAIImagePrompt header.",
              largeInput = true)
    private String imagePrompt;

    @UriParam
    @Metadata(description = "The size of the generated image (e.g., 1024x1024, 1536x1024, 1024x1536, auto). "
                            + "The accepted values depend on the model.")
    private String imageSize;

    @UriParam(enums = "auto,high,medium,low,hd,standard")
    @Metadata(description = "The quality of the generated image. GPT image models accept auto, high, medium and "
                            + "low; hd and standard are DALL-E values kept for OpenAI-compatible providers.")
    private String imageQuality;

    @UriParam(enums = "url,b64_json")
    @Metadata(description = "The response format of the generated image. The OpenAI images endpoint rejects this "
                            + "option: the GPT image models always return base64, and the DALL-E models that used to "
                            + "accept it are no longer offered. It is only sent when explicitly set, and is kept for "
                            + "OpenAI-compatible providers that still implement the older images API.")
    private String imageResponseFormat;

    @UriParam
    @Metadata(description = "The number of images to generate, between 1 and 10. dall-e-3 only supports 1.")
    private Integer imageCount;

    @UriParam(enums = "transparent,opaque,auto")
    @Metadata(description = "The background of the generated image. Only supported by the GPT image models, and a "
                            + "transparent background requires the png or webp output format.")
    private String imageBackground;

    @UriParam(enums = "png,jpeg,webp")
    @Metadata(description = "The output format of the generated image. Only supported by the GPT image models, "
                            + "which default to png.")
    private String imageOutputFormat;

    @UriParam
    @Metadata(description = "The compression level from 0 to 100 for the webp and jpeg output formats. "
                            + "Only supported by the GPT image models.")
    private Integer imageOutputCompression;

    @UriParam(enums = "vivid,natural")
    @Metadata(description = "The style of the generated image. A dall-e-3 option, so only useful with "
                            + "OpenAI-compatible providers.")
    private String imageStyle;

    @UriParam(enums = "low,auto")
    @Metadata(description = "The content moderation level applied to image generation. Only supported by the "
                            + "GPT image models.")
    private String imageModeration;

    @UriParam(enums = "high,low")
    @Metadata(description = "How closely the edit must match the style and features of the input image. "
                            + "Only used by the image-edit operation. A legacy option that OpenAI says to omit for "
                            + "gpt-image-2 and later models, so only useful with OpenAI-compatible providers.")
    private String imageInputFidelity;

    // ========== SSL CONFIGURATION ==========

    @UriParam(label = "security")
    @Metadata(description = "SSLContextParameters to use for configuring SSL/TLS. When set, all the other ssl options "
                            + "are ignored. When not set, the global SSL context parameters are used if the component has "
                            + "useGlobalSslContextParameters enabled.")
    private SSLContextParameters sslContextParameters;

    @UriParam(label = "security")
    @Metadata(description = "The path of the trust store file on the file system, used to validate the certificate of "
                            + "the server. When neither a trust store nor a key store is set, the default trust store of "
                            + "the JVM is used.")
    private String sslTruststoreLocation;

    @UriParam(label = "security", security = "secret")
    @Metadata(description = "The password for the trust store file. If a password is not set, the configured trust store can still "
                            + "be used, but integrity checking is disabled")
    private String sslTruststorePassword;

    @UriParam(label = "security", defaultValue = "JKS")
    @Metadata(description = "The file format of the trust store file")
    private String sslTruststoreType = "JKS";

    @UriParam(label = "security")
    @Metadata(description = "The path of the key store file on the file system, with the client certificate and key for "
                            + "two-way TLS (mutual TLS) authentication with the server.")
    private String sslKeystoreLocation;

    @UriParam(label = "security", security = "secret")
    @Metadata(description = "The store password for the key store file")
    private String sslKeystorePassword;

    @UriParam(label = "security", defaultValue = "JKS")
    @Metadata(description = "The file format of the key store file")
    private String sslKeystoreType = "JKS";

    @UriParam(label = "security", security = "secret")
    @Metadata(description = "The password of the private key in the key store file. When not set, the key store "
                            + "password is used.")
    private String sslKeyPassword;

    @UriParam(label = "security", defaultValue = "TLSv1.3")
    @Metadata(description = "The protocol of the SSLContext created from the trust store and key store options, such as "
                            + "TLSv1.3 or TLSv1.2.")
    private String sslProtocol = "TLSv1.3";

    @UriParam(label = "security", defaultValue = "SunX509")
    @Metadata(description = "The algorithm used by the key manager factory for SSL connections")
    private String sslKeymanagerAlgorithm = "SunX509";

    @UriParam(label = "security", defaultValue = "PKIX")
    @Metadata(description = "The algorithm used by the trust manager factory for SSL connections")
    private String sslTrustmanagerAlgorithm = "PKIX";

    @UriParam(label = "security", defaultValue = "https", security = "insecure:ssl", insecureValue = "none")
    @Metadata(description = "Whether to verify that the hostname of the server matches its certificate: an empty value "
                            + "or none disables the check, any other value, such as https, keeps it. Only applies when sslTruststoreLocation or "
                            + "sslKeystoreLocation is set; otherwise the hostname is always verified.")
    private String sslEndpointAlgorithm = "https";

    public String getWebhookSecret() {
        return webhookSecret;
    }

    /**
     * The webhook signing secret of the OpenAI dashboard (it starts with whsec_), used to verify the signature of the
     * events. Required by the webhook operation.
     */
    public void setWebhookSecret(String webhookSecret) {
        this.webhookSecret = webhookSecret;
    }

    public String getWebhookPath() {
        return webhookPath;
    }

    /**
     * The HTTP path the webhook operation listens on.
     */
    public void setWebhookPath(String webhookPath) {
        this.webhookPath = webhookPath;
    }

    public String getHttpServerComponent() {
        return httpServerComponent;
    }

    /**
     * The component, or the bean, that serves the HTTP endpoint of the webhook operation. It must implement
     * RestConsumerFactory, for example platform-http, which is used when it is on the classpath. Also read from the
     * rest configuration when not set.
     */
    public void setHttpServerComponent(String httpServerComponent) {
        this.httpServerComponent = httpServerComponent;
    }

    public int getWebhookMaxPayloadSize() {
        return webhookMaxPayloadSize;
    }

    /**
     * The largest webhook request body that is read, in bytes. A bigger request is answered with 413 and is not
     * verified.
     */
    public void setWebhookMaxPayloadSize(int webhookMaxPayloadSize) {
        this.webhookMaxPayloadSize = webhookMaxPayloadSize;
    }

    public String getApiKey() {
        return apiKey;
    }

    /**
     * The API key, sent as a bearer token in the Authorization header. When not set, the OPENAI_API_KEY environment
     * variable and then the openai.api.key system property are used. Ignored when oauthProfile is set. Optional for a
     * server that checks no key, such as a local Ollama, vLLM or LM Studio (with baseUrl): without any key, the
     * requests are sent without an Authorization header.
     */
    public void setApiKey(String apiKey) {
        this.apiKey = apiKey;
    }

    public String getOauthProfile() {
        return oauthProfile;
    }

    /**
     * OAuth profile name for obtaining an access token via the OAuth 2.0 Client Credentials grant. When set, the token
     * is acquired from the configured identity provider and used instead of apiKey. Requires camel-oauth on the
     * classpath. The profile properties are resolved from camel.oauth.myProfile.client-id,
     * camel.oauth.myProfile.client-secret, and camel.oauth.myProfile.token-endpoint, where myProfile is the profile
     * name.
     */
    public void setOauthProfile(String oauthProfile) {
        this.oauthProfile = oauthProfile;
    }

    public String getBaseUrl() {
        return baseUrl;
    }

    /**
     * The base URL of the API, the path included, such as http://127.0.0.1:11434/v1 for Ollama or the URL of another
     * OpenAI-compatible server. The OPENAI_BASE_URL environment variable is not read.
     */
    public void setBaseUrl(String baseUrl) {
        this.baseUrl = baseUrl;
    }

    public long getRequestTimeout() {
        return requestTimeout;
    }

    /**
     * Timeout in milliseconds for a whole HTTP call of the OpenAI SDK client, from sending the request to reading the
     * end of the response (of a streamed answer too). Each retry is a new call. When 0 or negative, the SDK default (10
     * minutes) is used. Also the read and write timeout when readTimeout and writeTimeout are not set.
     */
    public void setRequestTimeout(long requestTimeout) {
        this.requestTimeout = requestTimeout;
    }

    public long getConnectTimeout() {
        return connectTimeout;
    }

    /**
     * Timeout in milliseconds for establishing the TCP connection to the API. A connect timeout means the endpoint was
     * unreachable, so the request never ran and is safe to retry. When 0 or negative, the SDK default (1 minute) is
     * used.
     */
    public void setConnectTimeout(long connectTimeout) {
        this.connectTimeout = connectTimeout;
    }

    public long getReadTimeout() {
        return readTimeout;
    }

    /**
     * Timeout in milliseconds for reading the response. A read timeout means the model was slow mid-generation, so the
     * request may have been processed. When 0 or negative, requestTimeout applies.
     */
    public void setReadTimeout(long readTimeout) {
        this.readTimeout = readTimeout;
    }

    public long getWriteTimeout() {
        return writeTimeout;
    }

    /**
     * Timeout in milliseconds for writing the request body, which matters for large payloads such as audio and image
     * uploads. When 0 or negative, requestTimeout applies.
     */
    public void setWriteTimeout(long writeTimeout) {
        this.writeTimeout = writeTimeout;
    }

    public int getMaxRetries() {
        return maxRetries;
    }

    /**
     * Maximum number of times the OpenAI SDK client retries a failed request, with exponential backoff: on a connection
     * error and on HTTP 408, 409, 429 and 5xx, waiting as long as a Retry-After header asks. 0 disables the retries.
     */
    public void setMaxRetries(int maxRetries) {
        this.maxRetries = maxRetries;
    }

    public Map<String, Object> getAdditionalHeader() {
        return additionalHeader;
    }

    /**
     * Additional HTTP headers to send with every API call, such as additionalHeader.OpenAI-Organization=my-org, or
     * additionalHeader.api-key=secret for a server that takes its key in another header. Values may contain secrets.
     */
    public void setAdditionalHeader(Map<String, Object> additionalHeader) {
        this.additionalHeader = additionalHeader;
    }

    public String getModel() {
        return model;
    }

    /**
     * The model of the chat-completion and responses operations and of the requests that the batch operation builds for
     * them, such as gpt-6-luna or a model name of an OpenAI-compatible server. Required by these operations; the other
     * operations have model options of their own, and decisions takes the model from its body.
     */
    public void setModel(String model) {
        this.model = model;
    }

    public Double getTemperature() {
        return temperature;
    }

    /**
     * The sampling temperature, between 0 and 2: higher values such as 0.8 make the answer more random, lower values
     * such as 0.2 more focused. OpenAI recommends changing temperature or topP, not both. The reasoning models of
     * OpenAI, such as gpt-6-luna, refuse a value other than their default. When not set, it is not sent and the model
     * default applies. Used by chat-completion, responses and batch.
     */
    public void setTemperature(Double temperature) {
        this.temperature = temperature;
    }

    public Double getTopP() {
        return topP;
    }

    /**
     * Nucleus sampling, between 0 and 1: the model only considers the tokens that make up this top probability mass, so
     * 0.1 means the top 10%. OpenAI recommends changing temperature or topP, not both. When not set, it is not sent and
     * the model default applies. Used by chat-completion, responses and batch.
     */
    public void setTopP(Double topP) {
        this.topP = topP;
    }

    public Integer getMaxTokens() {
        return maxTokens;
    }

    /**
     * Upper bound for the number of tokens the model generates for an answer, the reasoning tokens included: sent as
     * max_completion_tokens by chat-completion and as max_output_tokens by responses (and in the batch requests for
     * them). When not set, the limit of the model applies. For chat-completion, a server that reads only max_tokens,
     * such as Ollama before 0.40.23, ignores it: also set additionalBodyProperty.max_tokens to the same value.
     */
    public void setMaxTokens(Integer maxTokens) {
        this.maxTokens = maxTokens;
    }

    public String getPreviousResponseId() {
        return previousResponseId;
    }

    /**
     * The id of a stored response that the request continues, sent as previous_response_id, so that the server keeps
     * the conversation state (responses only). Cannot be combined with conversationId. With conversationMemory, the id
     * of the last response of the exchange is used when this is not set.
     */
    public void setPreviousResponseId(String previousResponseId) {
        this.previousResponseId = previousResponseId;
    }

    public String getConversationId() {
        return conversationId;
    }

    /**
     * Id of a conversation created with the OpenAI Conversations API to run the request in. The conversation keeps its
     * items across exchanges. Cannot be combined with previousResponseId (Responses API only)
     */
    public void setConversationId(String conversationId) {
        this.conversationId = conversationId;
    }

    public boolean isBackground() {
        return background;
    }

    /**
     * Run the model response in the background (Responses API only). The exchange completes as soon as the response is
     * queued, with an empty body and the CamelOpenAIResponseStatus header, and the response is stored so that it can be
     * retrieved later. Cannot be combined with automatic tool execution
     */
    public void setBackground(boolean background) {
        this.background = background;
    }

    public String getBuiltinTools() {
        return builtinTools;
    }

    /**
     * Comma-separated hosted tools that OpenAI runs itself for the responses operation: web_search, file_search (which
     * needs fileSearchVectorStoreIds) and code_interpreter (in a container that OpenAI creates).
     */
    public void setBuiltinTools(String builtinTools) {
        this.builtinTools = builtinTools;
    }

    public String getHostedMcpTools() {
        return hostedMcpTools;
    }

    /**
     * JSON array of hosted MCP tool definitions passed to the Responses API as OpenAI mcp tools. Every field of the API
     * is sent, such as server_label, server_url, require_approval, allowed_tools, headers and authorization. Marked
     * secret because it can carry credentials.
     */
    public void setHostedMcpTools(String hostedMcpTools) {
        this.hostedMcpTools = hostedMcpTools;
    }

    public String getFileSearchVectorStoreIds() {
        return fileSearchVectorStoreIds;
    }

    /**
     * Comma-separated ids of the vector stores that the file_search hosted tool searches. Required when builtinTools
     * includes file_search.
     */
    public void setFileSearchVectorStoreIds(String fileSearchVectorStoreIds) {
        this.fileSearchVectorStoreIds = fileSearchVectorStoreIds;
    }

    public boolean isStreaming() {
        return streaming;
    }

    /**
     * Stream the answer of chat-completion: the message body is an Iterator of ChatCompletionChunk, for example for a
     * streaming split, and the stream is closed when the exchange completes. A streamed answer sets no response
     * headers, does not update the conversation memory and is not stripped of think blocks. When tools run in the tool
     * loop, the request is not streamed. The responses and batch operations reject it.
     */
    public void setStreaming(boolean streaming) {
        this.streaming = streaming;
    }

    public String getOutputClass() {
        return outputClass;
    }

    /**
     * Fully qualified name of a Java class from which the OpenAI SDK builds a strict JSON schema that the answer must
     * follow (structured outputs). The message body is the JSON text of the answer, not an instance of the class. Takes
     * precedence over jsonSchema. Used by chat-completion, responses and batch.
     */
    public void setOutputClass(String outputClass) {
        this.outputClass = outputClass;
    }

    public String getJsonSchema() {
        return jsonSchema;
    }

    /**
     * A JSON schema (a JSON object) that the answer must follow (structured outputs), sent as the json_schema response
     * format named camel_schema by chat-completion, responses and batch. Inline JSON, or for chat-completion and
     * responses also a resource such as resource:classpath:schema.json. Camel does not validate the answer against it.
     * Ignored when outputClass is set.
     */
    public void setJsonSchema(String jsonSchema) {
        this.jsonSchema = jsonSchema;
    }

    public boolean isJsonSchemaStrict() {
        return jsonSchemaStrict;
    }

    /**
     * Whether the model must follow jsonSchema exactly (strict structured outputs): sets strict to true in the JSON
     * schema response format of chat-completion, the Responses API and batch. OpenAI then only accepts a schema that
     * meets its rules, every property of each object listed in required and additionalProperties false on every object,
     * and rejects any other with HTTP 400. Without it, OpenAI takes the schema as a hint, and the answer can miss
     * required fields or have others. Other OpenAI-compatible servers may ignore it.
     */
    public void setJsonSchemaStrict(boolean jsonSchemaStrict) {
        this.jsonSchemaStrict = jsonSchemaStrict;
    }

    public boolean isConversationMemory() {
        return conversationMemory;
    }

    /**
     * Enable conversation memory per Exchange. The chat-completion operation keeps the message history in the
     * conversationHistoryProperty exchange property. The responses operation keeps the conversation on the server,
     * stores the last response id in that property and sends it as previous_response_id, which requires a server that
     * stores responses
     */
    public void setConversationMemory(boolean conversationMemory) {
        this.conversationMemory = conversationMemory;
    }

    public String getConversationHistoryProperty() {
        return conversationHistoryProperty;
    }

    /**
     * The name of the exchange property that holds the conversation memory: the List of ChatCompletionMessageParam of
     * chat-completion, which tool-execution also reads and updates, or the id of the last response of responses.
     */
    public void setConversationHistoryProperty(String conversationHistoryProperty) {
        this.conversationHistoryProperty = conversationHistoryProperty;
    }

    public int getMaxHistoryMessages() {
        return maxHistoryMessages;
    }

    /**
     * When conversationMemory is enabled, retain at most this many messages in the exchange conversation history.
     * System and developer messages are prepended separately and are not stored in history. Assistant tool-call blocks
     * are kept intact and may retain slightly more than this limit to preserve tool result pairing. When 0, no message
     * limit is applied.
     */
    public void setMaxHistoryMessages(int maxHistoryMessages) {
        this.maxHistoryMessages = maxHistoryMessages;
    }

    public int getMaxHistoryTokens() {
        return maxHistoryTokens;
    }

    /**
     * When conversationMemory is enabled, trim conversation history using a token estimate (character count / 4,
     * including image payload size for multi-modal user messages). Oldest segments are dropped first until the
     * estimated tokens are within this limit. Assistant tool-call blocks are removed as a unit with their tool results.
     * The most recent segment is always retained, even when it alone exceeds this limit. When 0, no token limit is
     * applied.
     */
    public void setMaxHistoryTokens(int maxHistoryTokens) {
        this.maxHistoryTokens = maxHistoryTokens;
    }

    public String getUserMessage() {
        return userMessage;
    }

    /**
     * The text of the user message of chat-completion and responses. When set, it replaces a text body, which is then
     * not sent. With an image or PDF body (chat-completion also audio), it is the text sent along with the file, and
     * then required.
     */
    public void setUserMessage(String userMessage) {
        this.userMessage = userMessage;
    }

    public String getSystemMessage() {
        return systemMessage;
    }

    /**
     * The system message, sent before the conversation by chat-completion and as the instructions by responses (and in
     * the batch requests for them). With conversationMemory, a chat-completion endpoint with this option clears the
     * stored history at every call, so every call starts a new conversation.
     */
    public void setSystemMessage(String systemMessage) {
        this.systemMessage = systemMessage;
    }

    public String getDeveloperMessage() {
        return developerMessage;
    }

    /**
     * The developer message, instructions that the model follows over the user message: sent after the system message
     * and before the conversation by chat-completion, and as the first input item by responses (and in the batch
     * requests for them).
     */
    public void setDeveloperMessage(String developerMessage) {
        this.developerMessage = developerMessage;
    }

    public boolean isStoreFullResponse() {
        return storeFullResponse;
    }

    /**
     * Keep the full SDK response object in an exchange property (not a header), except for a streamed answer:
     * CamelOpenAIResponse for chat-completion, which tool-execution needs, CamelOpenAIResponsesResponse for responses,
     * responses-retrieve and responses-cancel, CamelOpenAIBatchResponse for batch, batch-retrieve and batch-cancel,
     * CamelOpenAIModerationResponse for moderation, CamelOpenAIImageResponse for image-generation and image-edit,
     * CamelOpenAIEmbeddingsResponse for embeddings (CamelOpenAIEmbeddingsResponses, the List of the responses, when
     * maxEmbeddingInputsPerRequest splits the texts in several requests), CamelOpenAIAudioTranscriptionResponse for
     * audio-transcription and CamelOpenAIAudioTranslationResponse for audio-translation.
     */
    public void setStoreFullResponse(boolean storeFullResponse) {
        this.storeFullResponse = storeFullResponse;
    }

    public boolean isStripThinking() {
        return stripThinking;
    }

    /**
     * Remove the think block (from the opening to the closing think tag) at the start of the answer of chat-completion,
     * which reasoning models such as Qwen3 and DeepSeek-R1 write on some servers, and put its text in the
     * CamelOpenAIThinkingContent header. A streamed answer is not changed.
     */
    public void setStripThinking(boolean stripThinking) {
        this.stripThinking = stripThinking;
    }

    public String getBatchEndpoint() {
        return batchEndpoint;
    }

    /**
     * The endpoint every request in a batch calls. Required by the batch operation, which validates it against the
     * endpoints the Batch API supports.
     */
    public void setBatchEndpoint(String batchEndpoint) {
        this.batchEndpoint = batchEndpoint;
    }

    public Map<String, Object> getBatchMetadata() {
        return batchMetadata;
    }

    /**
     * Metadata (key-value pairs) to attach to a batch, used to find it again later (e.g.
     * batchMetadata.job=nightly-enrichment)
     */
    public void setBatchMetadata(Map<String, Object> batchMetadata) {
        this.batchMetadata = batchMetadata;
    }

    public String getBatchResultsFile() {
        return batchResultsFile;
    }

    /**
     * Which result file the batch-results operation downloads: the output file holding the results of the successful
     * requests, or the error file holding the failed ones.
     */
    public void setBatchResultsFile(String batchResultsFile) {
        this.batchResultsFile = batchResultsFile;
    }

    public Map<String, Object> getAdditionalBodyProperty() {
        return additionalBodyProperty;
    }

    /**
     * Extra top-level fields of the JSON request body of chat-completion and responses (and of the batch requests built
     * for them), such as fields that only an OpenAI-compatible server knows (e.g. additionalBodyProperty.top_k=20). A
     * value that parses as JSON, such as a number, true or an object, is sent as that JSON, any other as a string.
     */
    public void setAdditionalBodyProperty(Map<String, Object> additionalBodyProperty) {
        this.additionalBodyProperty = additionalBodyProperty;
    }

    public Map<String, Object> getAdditionalResponseHeader() {
        return additionalResponseHeader;
    }

    /**
     * Copy fields of the answer message that the OpenAI API does not define, such as those an OpenAI-compatible server
     * adds, to headers: the key is the field name in the message of the first choice, the value the header name (e.g.
     * additionalResponseHeader.reasoning_content=MyReasoningHeader). A string field is copied as it is, any other as
     * its JSON. Only used by chat-completion, and not for a streamed answer.
     */
    public void setAdditionalResponseHeader(Map<String, Object> additionalResponseHeader) {
        this.additionalResponseHeader = additionalResponseHeader;
    }

    public String getEmbeddingModel() {
        return embeddingModel;
    }

    /**
     * The model of the embeddings operation and of the /v1/embeddings requests that the batch operation builds, such as
     * text-embedding-3-small. Required by the embeddings operation.
     */
    public void setEmbeddingModel(String embeddingModel) {
        this.embeddingModel = embeddingModel;
    }

    public Integer getDimensions() {
        return dimensions;
    }

    /**
     * The number of dimensions of the returned vectors, for the models that can shorten them (text-embedding-3 and
     * later). When not set, the vectors have the full size of the model.
     */
    public void setDimensions(Integer dimensions) {
        this.dimensions = dimensions;
    }

    public String getEncodingFormat() {
        return encodingFormat;
    }

    /**
     * The format in which the API returns the vectors: base64 (a smaller response) or float. The SDK decodes both, so
     * each vector is a List of Float either way. Use float for an OpenAI-compatible server that does not support
     * base64.
     */
    public void setEncodingFormat(String encodingFormat) {
        this.encodingFormat = encodingFormat;
    }

    public Integer getMaxEmbeddingInputsPerRequest() {
        return maxEmbeddingInputsPerRequest;
    }

    /**
     * The most texts that the embeddings operation sends in one request. A List body with more texts is sent in several
     * requests of at most that many texts, one after the other, and the result is that of one request: one vector per
     * text, in the order of the texts, and the totals of the tokens. It counts texts, not tokens: OpenAI also limits
     * the tokens of a request, so choose a number of texts that stays under that limit. When a request fails, the
     * exchange fails and the message is not changed. When not set, a List is sent in one request.
     */
    public void setMaxEmbeddingInputsPerRequest(Integer maxEmbeddingInputsPerRequest) {
        this.maxEmbeddingInputsPerRequest = maxEmbeddingInputsPerRequest;
    }

    public String getAudioModel() {
        return audioModel;
    }

    /**
     * The model of the audio-transcription and audio-translation operations, such as gpt-transcribe. OpenAI stops
     * whisper-1, the gpt-4o-transcribe models and the translation endpoint on February 26, 2027, so audio-translation
     * then needs another server (baseUrl). Required by these operations.
     */
    public void setAudioModel(String audioModel) {
        this.audioModel = audioModel;
    }

    public String getAudioLanguage() {
        return audioLanguage;
    }

    /**
     * The language of the input audio in ISO-639-1 format (e.g. en), which improves accuracy and latency
     * (audio-transcription only).
     */
    public void setAudioLanguage(String audioLanguage) {
        this.audioLanguage = audioLanguage;
    }

    public String getAudioPrompt() {
        return audioPrompt;
    }

    /**
     * A text to guide the style of the transcription or translation, or to continue a previous audio segment: in the
     * language of the audio for audio-transcription, in English for audio-translation. Not supported by
     * gpt-4o-transcribe-diarize.
     */
    public void setAudioPrompt(String audioPrompt) {
        this.audioPrompt = audioPrompt;
    }

    public String getAudioResponseFormat() {
        return audioResponseFormat;
    }

    /**
     * The format in which the API returns the transcript. The message body is its text (for srt and vtt the subtitles);
     * verbose_json also sets the duration and detected language headers, diarized_json the speaker segments.
     * gpt-4o-transcribe and gpt-4o-mini-transcribe only support json, and audio-translation does not support
     * diarized_json.
     */
    public void setAudioResponseFormat(String audioResponseFormat) {
        this.audioResponseFormat = audioResponseFormat;
    }

    public Double getAudioTemperature() {
        return audioTemperature;
    }

    /**
     * The sampling temperature of audio-transcription and audio-translation, between 0 and 1. With 0, the model raises
     * the temperature itself, using log probabilities, until certain thresholds are hit. When not set, it is not sent
     * and the API default applies.
     */
    public void setAudioTemperature(Double audioTemperature) {
        this.audioTemperature = audioTemperature;
    }

    public String getAudioTimestampGranularities() {
        return audioTimestampGranularities;
    }

    /**
     * Comma-separated timestamp granularities of audio-transcription: word, segment, or both. Requires
     * audioResponseFormat=verbose_json, and the timestamps are only in the full response (storeFullResponse). Word
     * timestamps add latency. Not available for gpt-4o-transcribe-diarize.
     */
    public void setAudioTimestampGranularities(String audioTimestampGranularities) {
        this.audioTimestampGranularities = audioTimestampGranularities;
    }

    public String getAudioChunkingStrategy() {
        return audioChunkingStrategy;
    }

    /**
     * How audio-transcription cuts the audio into chunks: auto (normalize the loudness, then voice activity detection)
     * or vad (server voice activity detection with its default settings). When not set, the audio is transcribed as one
     * block. Required by gpt-4o-transcribe-diarize for audio longer than 30 seconds.
     */
    public void setAudioChunkingStrategy(String audioChunkingStrategy) {
        this.audioChunkingStrategy = audioChunkingStrategy;
    }

    public String getAudioKnownSpeakerNames() {
        return audioKnownSpeakerNames;
    }

    /**
     * Comma-separated names of up to 4 known speakers (such as customer,agent) for diarized transcription, in the order
     * of the samples of audioKnownSpeakerReferences.
     */
    public void setAudioKnownSpeakerNames(String audioKnownSpeakerNames) {
        this.audioKnownSpeakerNames = audioKnownSpeakerNames;
    }

    public String getAudioKnownSpeakerReferences() {
        return audioKnownSpeakerReferences;
    }

    /**
     * Comma-separated audio samples of the known speakers for diarized transcription, 2 to 10 seconds each, in the
     * order of audioKnownSpeakerNames. Each sample is a data URL (such as data:audio/wav;base64,...), so the list is
     * split only at a comma followed by data:.
     */
    public void setAudioKnownSpeakerReferences(String audioKnownSpeakerReferences) {
        this.audioKnownSpeakerReferences = audioKnownSpeakerReferences;
    }

    public String getAudioKeywords() {
        return audioKeywords;
    }

    /**
     * Comma-separated words or phrases that guide the transcription, such as names and terms. Supported by
     * gpt-transcribe.
     */
    public void setAudioKeywords(String audioKeywords) {
        this.audioKeywords = audioKeywords;
    }

    public String getAudioLanguages() {
        return audioLanguages;
    }

    /**
     * Comma-separated possible languages of the input audio, in ISO-639-1 format. Supported by gpt-transcribe.
     */
    public void setAudioLanguages(String audioLanguages) {
        this.audioLanguages = audioLanguages;
    }

    public String getAudioInclude() {
        return audioInclude;
    }

    /**
     * Comma-separated additional information that audio-transcription asks for: logprobs, the log probabilities of the
     * tokens, which are only in the full response (storeFullResponse). logprobs only works with the json format on
     * gpt-4o-transcribe, gpt-4o-mini-transcribe and gpt-4o-mini-transcribe-2025-12-15.
     */
    public void setAudioInclude(String audioInclude) {
        this.audioInclude = audioInclude;
    }

    public String getModerationModel() {
        return moderationModel;
    }

    /**
     * The model of the moderation operation and of the /v1/moderations requests that the batch operation builds. The
     * omni-moderation models also moderate images.
     */
    public void setModerationModel(String moderationModel) {
        this.moderationModel = moderationModel;
    }

    public String getSpeechModel() {
        return speechModel;
    }

    /**
     * The model of the audio-speech operation, as the server names it. OpenAI stops all its models for this operation
     * (gpt-4o-mini-tts, tts-1 and tts-1-hd) on January 6, 2027, so it then needs another server (baseUrl). Required by
     * the operation.
     */
    public void setSpeechModel(String speechModel) {
        this.speechModel = speechModel;
    }

    public String getSpeechVoice() {
        return speechVoice;
    }

    /**
     * The voice of the generated audio: alloy, ash, ballad, coral, echo, fable, onyx, nova, sage, shimmer, verse, marin
     * or cedar.
     */
    public void setSpeechVoice(String speechVoice) {
        this.speechVoice = speechVoice;
    }

    public String getSpeechResponseFormat() {
        return speechResponseFormat;
    }

    /**
     * The audio format of the generated speech. The message body is the audio as a byte[], and the Content-Type header
     * is set to its media type.
     */
    public void setSpeechResponseFormat(String speechResponseFormat) {
        this.speechResponseFormat = speechResponseFormat;
    }

    public Double getSpeechSpeed() {
        return speechSpeed;
    }

    /**
     * The speed of the generated audio, from 0.25 to 4.0. When not set, it is not sent and the API uses 1.0, the normal
     * speed.
     */
    public void setSpeechSpeed(Double speechSpeed) {
        this.speechSpeed = speechSpeed;
    }

    public String getSpeechInstructions() {
        return speechInstructions;
    }

    /**
     * Optional instructions to control the voice of the generated audio. Does not work with tts-1 or tts-1-hd.
     */
    public void setSpeechInstructions(String speechInstructions) {
        this.speechInstructions = speechInstructions;
    }

    public Map<String, Object> getMcpServer() {
        return mcpServer;
    }

    /**
     * MCP (Model Context Protocol) server configurations. Define servers using prefix notation, where myServer stands
     * for the name of the server: mcpServer.myServer.transportType=stdio|sse|streamableHttp (sse is deprecated),
     * mcpServer.myServer.command=npx (stdio), mcpServer.myServer.args=arg1,arg2 (stdio, comma-separated),
     * mcpServer.myServer.url=http://localhost:8080/mcp (sse/streamableHttp, the URL of the endpoint of the server, path
     * included, such as http://localhost:8080/sse for sse), mcpServer.myServer.oauthProfile=myProfile (OAuth profile
     * for HTTP auth, requires camel-oauth), mcpServer.myServer.toolNames=tool1,tool2 (optional comma-separated include
     * list to restrict which tools are registered from this server)
     */
    public void setMcpServer(Map<String, Object> mcpServer) {
        this.mcpServer = mcpServer;
    }

    public int getMaxToolIterations() {
        return maxToolIterations;
    }

    /**
     * Maximum number of rounds of tool calls in the tool loop of chat-completion and responses. When the model still
     * asks for tools after that many rounds, the exchange fails with an IllegalStateException.
     */
    public void setMaxToolIterations(int maxToolIterations) {
        this.maxToolIterations = maxToolIterations;
    }

    public long getMaxAgenticTokens() {
        return maxAgenticTokens;
    }

    /**
     * Maximum cumulative prompt plus completion tokens allowed across the tool loop. When 0 or negative, no token
     * budget is enforced. Enforcement runs after each API call that requests further tool execution, so actual spend
     * may exceed the configured budget by up to one call (typically the largest, as the prompt grows each iteration). A
     * final text response is returned even when cumulative usage exceeds the budget; otherwise the exchange fails with
     * an IllegalStateException.
     */
    public void setMaxAgenticTokens(long maxAgenticTokens) {
        this.maxAgenticTokens = maxAgenticTokens;
    }

    public boolean isAutoToolExecution() {
        return autoToolExecution;
    }

    /**
     * When true, run the tool calls the model asks for, both MCP tools (mcpServer.*) and route tools (tags), and send
     * the results back to the model until it answers. When false, the tool calls are returned as the message body for
     * the route to handle.
     */
    public void setAutoToolExecution(boolean autoToolExecution) {
        this.autoToolExecution = autoToolExecution;
    }

    public String getTags() {
        return tags;
    }

    /**
     * Comma-separated tags for discovering route-based tools registered via the ai-tool component. When set, matching
     * tools from the shared AiToolRegistry are exposed to the model alongside MCP tools, and run in the same tool loop
     * (see autoToolExecution). No MCP server is needed for route tools.
     */
    public void setTags(String tags) {
        this.tags = tags;
    }

    public String getMcpProtocolVersions() {
        return mcpProtocolVersions;
    }

    /**
     * Comma-separated list of MCP protocol versions to advertise when connecting to MCP servers using Streamable HTTP
     * transport. When not set, the SDK default is used. Example: 2024-11-05,2025-03-26,2025-06-18
     */
    public void setMcpProtocolVersions(String mcpProtocolVersions) {
        this.mcpProtocolVersions = mcpProtocolVersions;
    }

    public int getMcpTimeout() {
        return mcpTimeout;
    }

    /**
     * Timeout in seconds for MCP tool call requests. Applies to all MCP operations including tool execution and
     * initialization.
     */
    public void setMcpTimeout(int mcpTimeout) {
        this.mcpTimeout = mcpTimeout;
    }

    public boolean isMcpReconnect() {
        return mcpReconnect;
    }

    /**
     * Automatically reconnect to MCP servers when a tool call fails due to a transport error, and retry the call once.
     */
    public void setMcpReconnect(boolean mcpReconnect) {
        this.mcpReconnect = mcpReconnect;
    }

    public boolean isMcpToolRefresh() {
        return mcpToolRefresh;
    }

    /**
     * Refresh the advertised tool list when an MCP server notifies that its tools changed. Set to false to keep the
     * tool list fixed to what was listed when the endpoint started, for deployments that require a deterministic set of
     * tools.
     */
    public void setMcpToolRefresh(boolean mcpToolRefresh) {
        this.mcpToolRefresh = mcpToolRefresh;
    }

    public ToolExecutionErrorStrategy getToolExecutionErrorStrategy() {
        return toolExecutionErrorStrategy;
    }

    /**
     * Strategy for handling exceptions thrown during MCP tool execution. 'failExchange' (default) propagates the
     * exception to the Camel exchange so that standard Camel error handling (onException, dead-letter channel) can
     * process it. This is the safer default because 'repromptModel' sends raw exception messages (which may contain
     * connection strings, hostnames, or internal paths) to a third-party LLM provider. 'repromptModel' catches the
     * error and sends it back to the model as a tool result so the model can attempt to recover.
     */
    public void setToolExecutionErrorStrategy(ToolExecutionErrorStrategy toolExecutionErrorStrategy) {
        this.toolExecutionErrorStrategy = toolExecutionErrorStrategy;
    }

    public HallucinatedToolNameStrategy getHallucinatedToolNameStrategy() {
        return hallucinatedToolNameStrategy;
    }

    /**
     * Strategy for handling tool names hallucinated by the model (tool not found in any MCP server). 'failExchange'
     * (default) throws an IllegalStateException, failing the exchange immediately. 'repromptModel' sends a corrective
     * tool result listing the available tools so the model can self-correct and retry. The maxToolIterations option
     * bounds retries.
     */
    public void setHallucinatedToolNameStrategy(HallucinatedToolNameStrategy hallucinatedToolNameStrategy) {
        this.hallucinatedToolNameStrategy = hallucinatedToolNameStrategy;
    }

    public boolean isParallelToolExecution() {
        return parallelToolExecution;
    }

    /**
     * Execute the tool calls returned by the model in a single response concurrently instead of sequentially. Tool
     * calls in the same batch are independent by design, so this reduces the latency of a batch to that of its slowest
     * tool. Results are always fed back to the model in the original tool call order. Note that with
     * toolExecutionErrorStrategy=failExchange the sibling tool calls already dispatched complete before the exchange
     * fails.
     */
    public void setParallelToolExecution(boolean parallelToolExecution) {
        this.parallelToolExecution = parallelToolExecution;
    }

    public long getParallelToolTimeout() {
        return parallelToolTimeout;
    }

    /**
     * Timeout in milliseconds for a batch of parallel tool calls, so that one slow tool cannot block the whole batch.
     * The timeout applies to the batch as a whole, not per tool call. A tool call that exceeds it is cancelled and
     * handled according to toolExecutionErrorStrategy. The default of 0 disables the batch timeout and relies on
     * mcpTimeout, which already bounds each individual MCP request. Only used when parallelToolExecution=true.
     */
    public void setParallelToolTimeout(long parallelToolTimeout) {
        this.parallelToolTimeout = parallelToolTimeout;
    }

    public boolean isToolSearch() {
        return toolSearch;
    }

    /**
     * When true, route tools marked searchable and remote MCP tools are omitted from the initial model request and
     * exposed through one synthetic search tool. Directly visible tools stay in the request. Search is a visibility
     * policy, not authorization. Enabling it does not skip MCP tools/list; it only reduces the definitions sent to the
     * model. When false, every eligible tool is sent as before and the searchable flag has no effect.
     */
    public void setToolSearch(boolean toolSearch) {
        this.toolSearch = toolSearch;
    }

    public int getToolSearchMaxResults() {
        return toolSearchMaxResults;
    }

    /**
     * Maximum number of tools returned by one tool search. Route and MCP tools are ranked together against this limit.
     */
    public void setToolSearchMaxResults(int toolSearchMaxResults) {
        this.toolSearchMaxResults = toolSearchMaxResults;
    }

    public AiToolSearchStrategy getToolSearchStrategy() {
        return toolSearchStrategy;
    }

    /**
     * How tool search ranks route and MCP tools. 'KEYWORD' matches the tool name and description. 'VECTOR' uses cosine
     * similarity and requires toolSearchEmbeddingModel. Vector search does not fall back to keyword search.
     */
    public void setToolSearchStrategy(AiToolSearchStrategy toolSearchStrategy) {
        this.toolSearchStrategy = toolSearchStrategy;
    }

    public String getToolSearchEmbeddingModel() {
        return toolSearchEmbeddingModel;
    }

    /**
     * Embedding model used when toolSearchStrategy=VECTOR, for example text-embedding-3-small. Required for vector
     * search. It is not read from the embeddings operation model option.
     */
    public void setToolSearchEmbeddingModel(String toolSearchEmbeddingModel) {
        this.toolSearchEmbeddingModel = toolSearchEmbeddingModel;
    }

    public SSLContextParameters getSslContextParameters() {
        return sslContextParameters;
    }

    /**
     * SSLContextParameters to use for configuring SSL/TLS. When set, all the other ssl options are ignored. When not
     * set, the global SSL context parameters are used if the component has useGlobalSslContextParameters enabled.
     */
    public void setSslContextParameters(SSLContextParameters sslContextParameters) {
        this.sslContextParameters = sslContextParameters;
    }

    public String getSslTruststoreLocation() {
        return sslTruststoreLocation;
    }

    /**
     * The path of the trust store file on the file system, used to validate the certificate of the server. When neither
     * a trust store nor a key store is set, the default trust store of the JVM is used.
     */
    public void setSslTruststoreLocation(String sslTruststoreLocation) {
        this.sslTruststoreLocation = sslTruststoreLocation;
    }

    public String getSslTruststorePassword() {
        return sslTruststorePassword;
    }

    /**
     * The password for the trust store file. If a password is not set, the configured trust store can still be used,
     * but integrity checking is disabled
     */
    public void setSslTruststorePassword(String sslTruststorePassword) {
        this.sslTruststorePassword = sslTruststorePassword;
    }

    public String getSslTruststoreType() {
        return sslTruststoreType;
    }

    /**
     * The file format of the trust store file
     */
    public void setSslTruststoreType(String sslTruststoreType) {
        this.sslTruststoreType = sslTruststoreType;
    }

    public String getSslKeystoreLocation() {
        return sslKeystoreLocation;
    }

    /**
     * The path of the key store file on the file system, with the client certificate and key for two-way TLS (mutual
     * TLS) authentication with the server.
     */
    public void setSslKeystoreLocation(String sslKeystoreLocation) {
        this.sslKeystoreLocation = sslKeystoreLocation;
    }

    public String getSslKeystorePassword() {
        return sslKeystorePassword;
    }

    /**
     * The store password for the key store file
     */
    public void setSslKeystorePassword(String sslKeystorePassword) {
        this.sslKeystorePassword = sslKeystorePassword;
    }

    public String getSslKeystoreType() {
        return sslKeystoreType;
    }

    /**
     * The file format of the key store file
     */
    public void setSslKeystoreType(String sslKeystoreType) {
        this.sslKeystoreType = sslKeystoreType;
    }

    public String getSslKeyPassword() {
        return sslKeyPassword;
    }

    /**
     * The password of the private key in the key store file. When not set, the key store password is used.
     */
    public void setSslKeyPassword(String sslKeyPassword) {
        this.sslKeyPassword = sslKeyPassword;
    }

    public String getSslProtocol() {
        return sslProtocol;
    }

    /**
     * The protocol of the SSLContext created from the trust store and key store options, such as TLSv1.3 or TLSv1.2.
     */
    public void setSslProtocol(String sslProtocol) {
        this.sslProtocol = sslProtocol;
    }

    public String getSslKeymanagerAlgorithm() {
        return sslKeymanagerAlgorithm;
    }

    /**
     * The algorithm used by the key manager factory for SSL connections
     */
    public void setSslKeymanagerAlgorithm(String sslKeymanagerAlgorithm) {
        this.sslKeymanagerAlgorithm = sslKeymanagerAlgorithm;
    }

    public String getSslTrustmanagerAlgorithm() {
        return sslTrustmanagerAlgorithm;
    }

    /**
     * The algorithm used by the trust manager factory for SSL connections
     */
    public void setSslTrustmanagerAlgorithm(String sslTrustmanagerAlgorithm) {
        this.sslTrustmanagerAlgorithm = sslTrustmanagerAlgorithm;
    }

    public String getSslEndpointAlgorithm() {
        return sslEndpointAlgorithm;
    }

    /**
     * Whether to verify that the hostname of the server matches its certificate: an empty value or none disables the
     * check, any other value, such as https, keeps it. Only applies when sslTruststoreLocation or sslKeystoreLocation
     * is set; otherwise the hostname is always verified.
     */
    public void setSslEndpointAlgorithm(String sslEndpointAlgorithm) {
        this.sslEndpointAlgorithm = sslEndpointAlgorithm;
    }

    public String getImageModel() {
        return imageModel;
    }

    /**
     * The model to use for image generation or editing (e.g., gpt-image-2.6-flare, gpt-image-2.6-sunburst). Required
     * for the image-generation and image-edit operations, because the model determines which of the other image options
     * are accepted. The DALL-E models and the earlier GPT image models are shut down or deprecated by OpenAI, but
     * remain valid values for OpenAI-compatible providers.
     */
    public void setImageModel(String imageModel) {
        this.imageModel = imageModel;
    }

    public String getImagePrompt() {
        return imagePrompt;
    }

    /**
     * The prompt describing the image to generate, or the edit to apply. For image-generation the message body is used
     * when this is not set; for image-edit the body carries the input image, so the prompt must come from this option
     * or from the CamelOpenAIImagePrompt header.
     */
    public void setImagePrompt(String imagePrompt) {
        this.imagePrompt = imagePrompt;
    }

    public String getImageSize() {
        return imageSize;
    }

    /**
     * The size of the generated image (e.g., 1024x1024, 1536x1024, 1024x1536, auto). The accepted values depend on the
     * model.
     */
    public void setImageSize(String imageSize) {
        this.imageSize = imageSize;
    }

    public String getImageQuality() {
        return imageQuality;
    }

    /**
     * The quality of the generated image. GPT image models accept auto, high, medium and low; hd and standard are
     * DALL-E values kept for OpenAI-compatible providers.
     */
    public void setImageQuality(String imageQuality) {
        this.imageQuality = imageQuality;
    }

    public String getImageResponseFormat() {
        return imageResponseFormat;
    }

    /**
     * The response format of the generated image. The OpenAI images endpoint rejects this option: the GPT image models
     * always return base64, and the DALL-E models that used to accept it are no longer offered. It is only sent when
     * explicitly set, and is kept for OpenAI-compatible providers that still implement the older images API.
     */
    public void setImageResponseFormat(String imageResponseFormat) {
        this.imageResponseFormat = imageResponseFormat;
    }

    public Integer getImageCount() {
        return imageCount;
    }

    /**
     * The number of images to generate, between 1 and 10. dall-e-3 only supports 1.
     */
    public void setImageCount(Integer imageCount) {
        this.imageCount = imageCount;
    }

    public String getImageBackground() {
        return imageBackground;
    }

    /**
     * The background of the generated image. Only supported by the GPT image models, and a transparent background
     * requires the png or webp output format.
     */
    public void setImageBackground(String imageBackground) {
        this.imageBackground = imageBackground;
    }

    public String getImageOutputFormat() {
        return imageOutputFormat;
    }

    /**
     * The output format of the generated image. Only supported by the GPT image models, which default to png.
     */
    public void setImageOutputFormat(String imageOutputFormat) {
        this.imageOutputFormat = imageOutputFormat;
    }

    public Integer getImageOutputCompression() {
        return imageOutputCompression;
    }

    /**
     * The compression level from 0 to 100 for the webp and jpeg output formats. Only supported by the GPT image models.
     */
    public void setImageOutputCompression(Integer imageOutputCompression) {
        this.imageOutputCompression = imageOutputCompression;
    }

    public String getImageStyle() {
        return imageStyle;
    }

    /**
     * The style of the generated image. A dall-e-3 option, so only useful with OpenAI-compatible providers.
     */
    public void setImageStyle(String imageStyle) {
        this.imageStyle = imageStyle;
    }

    public String getImageModeration() {
        return imageModeration;
    }

    /**
     * The content moderation level applied to image generation. Only supported by the GPT image models.
     */
    public void setImageModeration(String imageModeration) {
        this.imageModeration = imageModeration;
    }

    public String getImageInputFidelity() {
        return imageInputFidelity;
    }

    /**
     * How closely the edit must match the style and features of the input image. Only used by the image-edit operation.
     * A legacy option that OpenAI says to omit for gpt-image-2 and later models, so only useful with OpenAI-compatible
     * providers.
     */
    public void setImageInputFidelity(String imageInputFidelity) {
        this.imageInputFidelity = imageInputFidelity;
    }

    public OpenAIConfiguration copy() {
        try {
            return (OpenAIConfiguration) clone();
        } catch (CloneNotSupportedException e) {
            throw new RuntimeException(e);
        }
    }
}
