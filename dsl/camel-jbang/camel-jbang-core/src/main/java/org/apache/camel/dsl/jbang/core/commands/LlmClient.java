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
package org.apache.camel.dsl.jbang.core.commands;

import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.lang.management.ManagementFactory;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.net.http.HttpTimeoutException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.stream.Collectors;
import java.util.stream.Stream;

import com.sun.management.OperatingSystemMXBean;
import org.apache.camel.dsl.jbang.core.common.CommandLineHelper;
import org.apache.camel.dsl.jbang.run.common.Printer;
import org.apache.camel.util.json.JsonArray;
import org.apache.camel.util.json.JsonObject;
import org.apache.camel.util.json.Jsoner;

/**
 * Shared LLM HTTP client supporting Ollama, OpenAI-compatible, Anthropic (including Vertex AI), Google Gemini, and IBM
 * watsonx.ai APIs.
 */
public class LlmClient {

    private static final String DEFAULT_OLLAMA_URL = "http://localhost:11434";
    private static final String OLLAMA_ROOT_RESPONSE = "Ollama is running";
    private static final String DEFAULT_ANTHROPIC_URL = "https://api.anthropic.com";
    // the anthropic-version header, and on Vertex AI the anthropic_version of the body
    private static final String ANTHROPIC_VERSION = "2026-10-21";
    private static final String DEFAULT_ANTHROPIC_MODEL = "claude-sonnet-5-5";
    /**
     * The smallest {@code max_tokens} of a request to Anthropic. The current Claude models think before they answer,
     * and the thinking counts toward {@code max_tokens}, so the 4096 the commands ask for would cut long answers off.
     * 16,000 is about the most for a request that does not stream.
     */
    private static final int ANTHROPIC_MIN_MAX_TOKENS = 16_000;
    // OpenAI's fast, low-cost model, the replacement it names for gpt-4o-mini (shut down on Jan 14 2027). Its Chat
    // Completions call tools only with reasoning_effort none, see turnThinkingOff.
    private static final String DEFAULT_OPENAI_MODEL = "gpt-6-luna";
    /**
     * The model name the CLI commands once passed for "no model chosen", and still read that way: Ollama replaces it
     * with the installed model best at tool calling, and the other providers use their own default. The model is too
     * small for Camel, so it is never chosen on purpose.
     */
    private static final String PLACEHOLDER_MODEL = "llama3.2";
    /**
     * The model asked of Ollama when no installed model can be used: the one recommended for Camel, so that the error
     * of Ollama names the model to pull.
     */
    private static final String FALLBACK_OLLAMA_MODEL = "qwen3.6:35b-a3b";
    /**
     * The installed Ollama model used when none is chosen, by family in this order: the ones measured on Camel tasks
     * first, then others that call tools well.
     */
    private static final List<String> PREFERRED_OLLAMA_MODELS = List.of(
            "qwen3.6", "qwen3.8", "qwen3.5", "qwen3", "nemotron-3-nano", "mistral-nemo", "qwen2.5", "granite4.1",
            "llama3.1", "llama3.3", "mistral");
    /**
     * Keep the model (and its prompt cache) loaded between turns of a conversation. Ollama's default of five minutes is
     * shorter than a slow local answer plus the time the user spends reading it, after which the next request pays for
     * a full model reload and re-processes the whole prompt.
     */
    private static final String OLLAMA_KEEP_ALIVE = "30m";
    /**
     * Smallest context window requested from Ollama. The tool-calling system prompt and the tool schemas alone are
     * several thousand tokens, and Ollama's memory-based default is 4k on machines with less than 24 GiB, which would
     * silently truncate the prompt. See {@link #ollamaContextWindow()} for the whole policy;
     * {@code OLLAMA_CONTEXT_LENGTH} in the environment overrides it.
     */
    public static final int OLLAMA_MIN_CONTEXT = 32_768;
    /**
     * Largest context window requested on the client's own initiative. Every token of history is prefill time again
     * after a cache loss (idle unload, another client with a different window, a restart), and 64k at a few hundred
     * tokens per second is already well over a minute.
     */
    public static final int OLLAMA_MAX_CONTEXT = 65_536;
    private static final String DEFAULT_WATSONX_URL = "https://us-south.ml.cloud.ibm.com";
    private static final String DEFAULT_WATSONX_MODEL = "ibm/granite-4-1-8b-instruct";
    private static final String DEFAULT_AZURE_API_VERSION = "2024-10-21";
    /** Last-resort Azure deployment segment when URL normalization runs before model detection completes. */
    private static final String DEFAULT_AZURE_DEPLOYMENT_FALLBACK = "gpt-4o";
    private static final String DEFAULT_GEMINI_URL = "https://generativelanguage.googleapis.com/v1beta";
    // the alias Google moves to each new Flash model, with two weeks' notice, so the default does not go out of
    // service as gemini-2.0-flash did
    private static final String DEFAULT_GEMINI_MODEL = "gemini-flash-latest";
    private static final int CONNECT_TIMEOUT_SECONDS = 10;
    private static final int HEALTH_CHECK_TIMEOUT_SECONDS = 5;

    // Pre-4.6 Claude models require a @date suffix on Vertex AI
    private static final Map<String, String> VERTEX_MODEL_MAP = Map.of(
            "claude-opus-4-5", "claude-opus-4-5@20251101",
            "claude-haiku-4-5", "claude-haiku-4-5@20251001");

    public enum ApiType {
        ollama,
        openai,
        anthropic,
        gemini,
        watsonx
    }

    enum OpenAiAuthMode {
        bearer,
        api_key
    }

    // -- Unified abstractions for tool-calling across API formats --

    public record ToolDef(String name, String description, JsonObject parameters) {
    }

    public record ToolCall(String id, String name, JsonObject arguments, String thoughtSignature) {

        public ToolCall(String id, String name, JsonObject arguments) {
            this(id, name, arguments, null);
        }
    }

    public record ToolResult(String toolCallId, String content) {
    }

    /**
     * A message of the conversation. {@code contentBlocks} is an answer of Anthropic as it came, thinking blocks
     * included, which the API wants back unchanged in a tool loop (see {@link #assistant(ChatResponse)}); null for the
     * other messages.
     */
    public record Message(String role, String content, List<ToolCall> toolCalls, List<ToolResult> toolResults,
            JsonArray contentBlocks) {

        public Message(String role, String content, List<ToolCall> toolCalls, List<ToolResult> toolResults) {
            this(role, content, toolCalls, toolResults, null);
        }

        public static Message user(String text) {
            return new Message("user", text, null, null);
        }

        public static Message assistantWithToolCalls(String text, List<ToolCall> calls) {
            return new Message("assistant", text, calls, null);
        }

        /**
         * The answer of the model for the history: its text and tool calls, and with Anthropic its content blocks as
         * they came, as Anthropic wants the thinking blocks of a tool loop back unchanged.
         */
        public static Message assistant(ChatResponse response) {
            return new Message("assistant", response.text(), response.toolCalls(), null, response.contentBlocks());
        }

        public static Message toolResults(List<ToolResult> results) {
            return new Message("tool", null, null, results);
        }
    }

    /**
     * Token usage of one request, plus whatever the provider reveals about its prompt cache and timing: hosted APIs
     * report how many input tokens were served from cache ({@code cachedTokens}: OpenAI {@code cached_tokens},
     * Anthropic {@code cache_read_input_tokens}, Gemini {@code cachedContentTokenCount}). Ollama reports the prompt
     * tokens served from its KV cache ({@code prompt_eval_cached_count}) and how long each phase took: prompt
     * processing ({@code prefillMillis}), generation ({@code generationMillis}), loading the model into memory
     * ({@code loadMillis}, near zero for a warm model), and the whole request wall time ({@code totalMillis}, Ollama's
     * {@code total_duration}). Zero means not reported.
     */
    public record TokenUsage(int inputTokens, int outputTokens, int totalTokens,
            int cachedTokens, long prefillMillis, long generationMillis, long loadMillis, long totalMillis) {
        public static final TokenUsage EMPTY = new TokenUsage(0, 0, 0);

        public TokenUsage(int inputTokens, int outputTokens, int totalTokens) {
            this(inputTokens, outputTokens, totalTokens, 0, 0, 0, 0, 0);
        }

        public TokenUsage(int inputTokens, int outputTokens, int totalTokens,
                          int cachedTokens, long prefillMillis, long generationMillis) {
            this(inputTokens, outputTokens, totalTokens, cachedTokens, prefillMillis, generationMillis, 0, 0);
        }

        public TokenUsage add(TokenUsage other) {
            return new TokenUsage(
                    inputTokens + other.inputTokens,
                    outputTokens + other.outputTokens,
                    totalTokens + other.totalTokens,
                    cachedTokens + other.cachedTokens,
                    prefillMillis + other.prefillMillis,
                    generationMillis + other.generationMillis,
                    loadMillis + other.loadMillis,
                    totalMillis + other.totalMillis);
        }

        /** Whether the provider reported a prompt-cache figure or a timing split. */
        public boolean hasCacheSignal() {
            return cachedTokens > 0 || prefillMillis > 0 || generationMillis > 0;
        }
    }

    /**
     * The answer of a chat request. {@code contentBlocks} is the content of an Anthropic answer as it came, thinking
     * blocks included; null for the other providers.
     */
    public record ChatResponse(String text, List<ToolCall> toolCalls, String stopReason, boolean streamed,
            TokenUsage usage, JsonArray contentBlocks) {

        public ChatResponse(String text, List<ToolCall> toolCalls, String stopReason, boolean streamed,
                            TokenUsage usage) {
            this(text, toolCalls, stopReason, streamed, usage, null);
        }
    }

    public static String formatTokens(int tokens) {
        // context windows are powers of two and known by their binary names: 32k, 64k, 256k
        if (tokens >= 1024 && tokens % 1024 == 0 && tokens < 1_048_576) {
            return (tokens / 1024) + "k";
        }
        if (tokens >= 1000) {
            double k = tokens / 1000.0;
            if (k == (int) k) {
                return (int) k + "k";
            }
            return String.format(java.util.Locale.ROOT, "%.1fk", k);
        }
        return String.valueOf(tokens);
    }

    // -- Configuration --

    ApiType apiType;
    String url;
    String apiKey;
    String model;
    private boolean explicitModel;
    int timeout;
    double temperature;
    boolean stream;
    int maxTokens;
    boolean verbose;
    Printer printer = new Printer() {
        @Override
        public void println() {
        }

        @Override
        public void println(String line) {
        }

        @Override
        public void print(String output) {
        }

        @Override
        public void printf(String format, Object... args) {
        }
    };

    private final HttpClient httpClient = HttpClient.newBuilder()
            .connectTimeout(Duration.ofSeconds(CONNECT_TIMEOUT_SECONDS))
            .build();

    // Vertex AI specific
    private String vertexRegion;
    private String vertexProjectId;

    /** Azure OpenAI uses {@code api-key} instead of {@code Authorization: Bearer}. */
    private OpenAiAuthMode openAiAuthMode = OpenAiAuthMode.bearer;
    private String azureApiVersion = DEFAULT_AZURE_API_VERSION;

    // a probe the server answered with 401 or 403 during the last detectEndpoint(): it is there, but wants a key
    private KeyRejection keyRejection;

    /**
     * A probe of the endpoint that the server answered with 401 or 403: the server is reachable, but the API key is
     * missing or rejected.
     *
     * @param url     the URL of the probe
     * @param status  the HTTP status
     * @param withKey whether the probe sent an API key
     */
    record KeyRejection(String url, int status, boolean withKey) {

        String message() {
            if (withKey) {
                return "The LLM at " + url + " answers, but rejects the API key (HTTP " + status
                       + "). Check the key given with --api-key or in the environment.";
            }
            return "The LLM at " + url + " answers, but needs an API key (HTTP " + status
                   + "). Give it with --api-key or in the environment.";
        }
    }

    public String model() {
        return model;
    }

    public ApiType apiType() {
        return apiType;
    }

    /**
     * Resolved LLM endpoint URL after {@link #detectEndpoint()}, or the configured URL when set explicitly.
     */
    public String endpointUrl() {
        return url;
    }

    /**
     * Whether the model runs on this machine: the Ollama provider, or any provider whose endpoint host is a loopback
     * address (LM Studio, llama.cpp server, vLLM and similar OpenAI-compatible servers). Local models process prompts
     * far slower than hosted ones, so callers use this to trim what they send per request.
     */
    public boolean isLocalEndpoint() {
        return apiType == ApiType.ollama || isLocalUrl(url);
    }

    /** Whether the host of the URL is a loopback address, as the server of a model on this machine has. */
    public static boolean isLocalUrl(String url) {
        if (url == null) {
            return false;
        }
        try {
            String host = URI.create(url).getHost();
            return host != null && (host.equalsIgnoreCase("localhost") || host.equals("127.0.0.1")
                    || host.equals("::1") || host.equals("[::1]") || host.equals("0.0.0.0"));
        } catch (IllegalArgumentException e) {
            return false;
        }
    }

    /**
     * Whether a request carries the temperature: only for a model on this machine, where the tests of the AI tools ran
     * with it. A hosted model gets its own default sampling: the reasoning models of OpenAI refuse any other value, and
     * Anthropic refuses the field.
     */
    boolean sendsTemperature() {
        return isLocalEndpoint();
    }

    // -- Builder --

    public static LlmClient create() {
        return new LlmClient();
    }

    public LlmClient withApiType(ApiType apiType) {
        this.apiType = apiType;
        return this;
    }

    public LlmClient withUrl(String url) {
        this.url = url;
        return this;
    }

    public LlmClient withApiKey(String apiKey) {
        this.apiKey = apiKey;
        return this;
    }

    public LlmClient withModel(String model) {
        this.model = model;
        return this;
    }

    /**
     * The model the user named: Ollama uses it as named, also when it is the {@code llama3.2} the CLI commands pass as
     * a placeholder, which is otherwise upgraded to an installed model with better tool calling (CAMEL-25676).
     */
    public LlmClient withExplicitModel(String model) {
        this.model = model;
        this.explicitModel = model != null && !model.isBlank();
        return this;
    }

    public LlmClient withTimeout(int timeout) {
        this.timeout = timeout;
        return this;
    }

    public LlmClient withTemperature(double temperature) {
        this.temperature = temperature;
        return this;
    }

    public LlmClient withStream(boolean stream) {
        this.stream = stream;
        return this;
    }

    public LlmClient withMaxTokens(int maxTokens) {
        this.maxTokens = maxTokens;
        return this;
    }

    public LlmClient withVerbose(boolean verbose) {
        this.verbose = verbose;
        return this;
    }

    public LlmClient withPrinter(Printer printer) {
        this.printer = printer;
        return this;
    }

    // -- Auto-detection --

    public boolean detectEndpoint() {
        keyRejection = null;
        boolean found;
        if (url != null && !url.isBlank()) {
            // the endpoint the user named, and only that one: never another provider, which may be a hosted one the
            // user did not choose to send the prompts to
            found = tryExplicitUrl();
        } else if (apiType != null) {
            found = switch (apiType) {
                case anthropic -> tryAnthropicOrVertex();
                case openai -> tryAzureOpenAi() || tryOpenAi();
                case gemini -> tryGemini(true);
                case ollama -> tryInfraOllama() || tryDefaultOllama();
                case watsonx -> tryWatsonx();
            };
        } else {
            // auto-detect priority: anthropic → vertex → azure openai → gemini → openai → watsonx → ollama
            found = tryAnthropicApiKey()
                    || tryVertexAi()
                    || tryAzureOpenAi()
                    || tryGemini(false)
                    || tryOpenAi()
                    || tryWatsonx()
                    || tryInfraOllama()
                    || tryDefaultOllama();
        }
        if (found) {
            if (apiType == ApiType.openai && url != null && isAzureOpenAiEndpoint(url)) {
                openAiAuthMode = OpenAiAuthMode.api_key;
            }
            applyDefaultModel();
        }
        return found;
    }

    /**
     * Why {@link #detectEndpoint()} found no endpoint when a server answered, but refused the request with 401 or 403:
     * the API key is missing or rejected. Null when no server refused the key, as when nothing answers.
     */
    public String keyRejectedMessage() {
        return keyRejection != null ? keyRejection.message() : null;
    }

    /**
     * Ensures a model is set once an endpoint is detected. A provider switch (or a session with no persisted model)
     * reaches detection with a null model; without a per-provider default the request would be sent with a null model
     * and rejected. Anthropic detection already assigns its default inline (also replacing the generic {@code llama3.2}
     * placeholder that the CLI commands pass); this fills the same gap for the OpenAI and Ollama providers, and
     * upgrades Ollama to an installed model with better tool-calling support when only the placeholder is in effect.
     */
    private void applyDefaultModel() {
        switch (apiType) {
            case anthropic -> {
                if (model == null || model.isBlank()) {
                    model = DEFAULT_ANTHROPIC_MODEL;
                }
            }
            case openai -> {
                if (openAiAuthMode == OpenAiAuthMode.api_key
                        || (url != null && isAzureOpenAiEndpoint(url))) {
                    resolveAzureOpenAiModel();
                } else if (model == null || model.isBlank() || PLACEHOLDER_MODEL.equals(model)) {
                    model = isOpenAiCompatibleServer() ? resolveOpenAiCompatibleModel() : DEFAULT_OPENAI_MODEL;
                }
            }
            case gemini -> {
                if (model == null || model.isBlank() || PLACEHOLDER_MODEL.equals(model)) {
                    model = DEFAULT_GEMINI_MODEL;
                }
            }
            case ollama -> {
                if (model == null || model.isBlank()) {
                    model = resolveDefaultOllamaModel();
                } else if (PLACEHOLDER_MODEL.equals(model) && !explicitModel) {
                    resolveOllamaModel();
                }
            }
            case watsonx -> {
                if (model == null || model.isBlank() || isGenericPlaceholderModel(model)) {
                    model = DEFAULT_WATSONX_MODEL;
                }
            }
        }
    }

    String resolveApiKey() {
        if (apiKey != null && !apiKey.isBlank()) {
            return apiKey;
        }
        if (apiType == ApiType.anthropic) {
            String key = System.getenv("ANTHROPIC_API_KEY");
            if (key != null && !key.isBlank()) {
                apiKey = key;
                return key;
            }
            // Vertex AI uses gcloud token, not API key
            return null;
        }
        if (apiType == ApiType.gemini) {
            String key = resolveGeminiApiKeyFromEnv();
            if (key != null) {
                apiKey = key;
                return key;
            }
            return null;
        }
        if (apiType == ApiType.watsonx) {
            String key = System.getenv("WATSONX_APIKEY");
            if (key != null && !key.isBlank()) {
                apiKey = key;
                return key;
            }
            return null;
        }
        if (apiType == ApiType.openai && openAiAuthMode == OpenAiAuthMode.api_key) {
            String key = System.getenv("AZURE_OPENAI_API_KEY");
            if (key != null && !key.isBlank()) {
                apiKey = key;
                return key;
            }
        }
        return Stream.of("OPENAI_API_KEY", "LLM_API_KEY")
                .map(System::getenv)
                .filter(k -> k != null && !k.isBlank())
                .findFirst()
                .map(k -> {
                    apiKey = k;
                    if (openAiAuthMode != OpenAiAuthMode.api_key) {
                        openAiAuthMode = OpenAiAuthMode.bearer;
                    }
                    return k;
                })
                .orElse(null);
    }

    // -- Simple generate (for explain) --

    /**
     * The result of a {@link #generate} call: the full text of the response, and whether the response was truly
     * streamed. When {@code streamed} is {@code true}, the text was printed token-by-token as it arrived (Ollama,
     * Anthropic when stream is on) and the caller MUST NOT print it again. When {@code streamed} is {@code false}, the
     * text was returned from the provider as a complete response and the caller is responsible for printing it.
     */
    record GenerateResponse(String text, boolean streamed) {
    }

    GenerateResponse generate(String systemPrompt, String userPrompt) {
        return switch (apiType) {
            case ollama -> {
                String text = generateOllama(systemPrompt, userPrompt);
                yield new GenerateResponse(text, stream);
            }
            case openai, watsonx -> new GenerateResponse(generateOpenAi(systemPrompt, userPrompt), false);
            case anthropic -> {
                String text = generateAnthropic(systemPrompt, userPrompt);
                yield new GenerateResponse(text, stream);
            }
            case gemini -> new GenerateResponse(generateGemini(systemPrompt, userPrompt), false);
        };
    }

    // -- Chat with tools (for ask) --

    public ChatResponse chatWithTools(String systemPrompt, List<Message> messages, List<ToolDef> tools) {
        return switch (apiType) {
            case ollama -> chatOllamaFormat(systemPrompt, messages, tools);
            case openai, watsonx -> chatOpenAiFormat(systemPrompt, messages, tools);
            case anthropic -> chatAnthropicFormat(systemPrompt, messages, tools);
            case gemini -> chatGeminiFormat(systemPrompt, messages, tools);
        };
    }

    // -- Model listing --

    /**
     * Lists model identifiers available from the configured provider: Ollama's {@code /api/tags}, or the
     * OpenAI-compatible/Anthropic {@code /v1/models}. Vertex AI has no equivalent listing endpoint (models come from
     * the Vertex AI model garden, not the Anthropic API surface), so it always returns an empty list. Best-effort: any
     * failure (unreachable endpoint, non-200 response, unexpected JSON shape) yields an empty list rather than
     * throwing, since this only feeds the informational {@code /model} listing in the AI panel.
     */
    public List<String> listModels() {
        if (apiType == null || url == null || url.isBlank()) {
            return List.of();
        }
        return switch (apiType) {
            case ollama -> listOllamaModels();
            case openai -> listOpenAiModels();
            case anthropic -> isVertexAi() ? List.of() : listAnthropicModels();
            case gemini -> listGeminiModels();
            case watsonx -> listWatsonxModels();
        };
    }

    private List<String> listOllamaModels() {
        JsonObject response = sendGetRequest(url + "/api/tags", Map.of());
        return extractStringList(response, "models", "name");
    }

    private List<String> listOpenAiModels() {
        Map<String, String> headers = buildOpenAiAuthHeaders(resolveApiKey());
        JsonObject response = sendGetRequest(normalizeOpenAiModelsUrl(url), headers);
        return extractStringList(response, "data", "id");
    }

    Map<String, String> buildOpenAiAuthHeaders(String key) {
        Map<String, String> headers = new HashMap<>();
        if (key == null || key.isBlank()) {
            return headers;
        }
        if (openAiAuthMode == OpenAiAuthMode.api_key) {
            headers.put("api-key", key);
        } else {
            headers.put("Authorization", "Bearer " + key);
        }
        return headers;
    }

    private List<String> listAnthropicModels() {
        String base = url.endsWith("/") ? url.substring(0, url.length() - 1) : url;
        JsonObject response = sendGetRequest(base + "/v1/models", buildAnthropicHeaders());
        return extractStringList(response, "data", "id");
    }

    private List<String> listGeminiModels() {
        String key = resolveGeminiApiKey();
        if (key == null || key.isBlank()) {
            return List.of();
        }
        String base = normalizeGeminiBaseUrl(url);
        JsonObject response = sendGetRequest(base + "/models", buildGeminiHeaders(key));
        return extractGeminiModelIds(response);
    }

    static List<String> extractGeminiModelIds(JsonObject response) {
        if (response == null || !(response.get("models") instanceof JsonArray models)) {
            return List.of();
        }
        List<String> ids = new ArrayList<>();
        for (Object obj : models) {
            if (!(obj instanceof JsonObject model)) {
                continue;
            }
            JsonArray methods = (JsonArray) model.get("supportedGenerationMethods");
            if (methods != null) {
                boolean supportsGenerate = false;
                for (Object method : methods) {
                    if ("generateContent".equals(String.valueOf(method))) {
                        supportsGenerate = true;
                        break;
                    }
                }
                if (!supportsGenerate) {
                    continue;
                }
            }
            String name = model.getString("name");
            if (name != null && !name.isBlank()) {
                ids.add(normalizeGeminiModelId(name));
            }
        }
        return ids;
    }

    private List<String> listWatsonxModels() {
        Map<String, String> headers = buildOpenAiAuthHeaders(resolveApiKey());
        JsonObject response = sendGetRequest(normalizeWatsonxModelsUrl(url), headers);
        return extractStringList(response, "data", "id");
    }

    private static List<String> extractStringList(JsonObject response, String arrayField, String nameField) {
        if (response == null) {
            return List.of();
        }
        if (!(response.get(arrayField) instanceof JsonArray items)) {
            return List.of();
        }
        List<String> names = new ArrayList<>();
        for (Object obj : items) {
            if (obj instanceof JsonObject item) {
                String name = item.getString(nameField);
                if (name != null) {
                    names.add(name);
                }
            }
        }
        return names;
    }

    String normalizeOpenAiModelsUrl(String endpoint) {
        String u = stripTrailingSlash(endpoint);
        if (isAzureOpenAiEndpoint(u)) {
            return appendAzureApiVersionQuery(azureResourceBase(u) + "/openai/models");
        }
        // A configured full chat endpoint (.../v1/chat/completions) shares the same /v1 base as the models
        // endpoint, so strip the chat suffix rather than appending /v1/models onto it.
        if (u.endsWith("/v1/chat/completions")) {
            u = u.substring(0, u.length() - "/chat/completions".length());
        }
        if (!u.endsWith("/v1/models")) {
            u = u.endsWith("/v1") ? u : u + "/v1";
            u = u + "/models";
        }
        return u;
    }

    private JsonObject sendGetRequest(String requestUrl, Map<String, String> headers) {
        try {
            HttpRequest.Builder builder = HttpRequest.newBuilder()
                    .uri(URI.create(requestUrl))
                    .timeout(Duration.ofSeconds(HEALTH_CHECK_TIMEOUT_SECONDS))
                    .GET();
            for (Map.Entry<String, String> h : headers.entrySet()) {
                builder.header(h.getKey(), h.getValue());
            }
            HttpResponse<String> response = httpClient.send(builder.build(), HttpResponse.BodyHandlers.ofString());
            if (response.statusCode() == 200) {
                return (JsonObject) Jsoner.deserialize(response.body());
            }
            return null;
        } catch (Exception e) {
            return null;
        }
    }

    // ---- Ollama generate ----

    private String generateOllama(String systemPrompt, String userPrompt) {
        JsonObject request = new JsonObject();
        request.put("model", model);
        request.put("prompt", userPrompt);
        request.put("system", systemPrompt);
        request.put("think", false);
        request.put("stream", stream);
        request.put("keep_alive", OLLAMA_KEEP_ALIVE);
        request.put("options", ollamaOptions());

        if (stream) {
            return sendStreamingRequest(url + "/api/generate", request, null, "response");
        }
        JsonObject response = sendRequest(url + "/api/generate", request, null);
        return response != null ? response.getString("response") : null;
    }

    // ---- OpenAI-compatible generate ----

    private String generateOpenAi(String systemPrompt, String userPrompt) {
        JsonArray messages = new JsonArray();
        messages.add(createOpenAiMessage("system", systemPrompt));
        messages.add(createOpenAiMessage("user", userPrompt));

        JsonObject request = new JsonObject();
        request.put("model", model);
        request.put("messages", messages);
        if (sendsTemperature()) {
            request.put("temperature", temperature);
        }
        turnThinkingOff(request);

        String resolvedKey = resolveApiKey();
        String apiUrl = normalizeOpenAiUrl(url);

        JsonObject response = sendRequest(apiUrl, request, resolvedKey);
        return extractOpenAiContent(response);
    }

    // ---- Gemini generate ----

    private String generateGemini(String systemPrompt, String userPrompt) {
        JsonObject request = buildGeminiGenerateRequest(systemPrompt, userPrompt, null);
        String apiUrl = geminiGenerateContentUrl();
        JsonObject response = sendGeminiRequest(apiUrl, request);
        return extractGeminiTextFromResponse(response);
    }

    private ChatResponse chatGeminiFormat(String systemPrompt, List<Message> messages, List<ToolDef> tools) {
        JsonObject request = buildGeminiGenerateRequest(systemPrompt, null, tools);
        request.put("contents", buildGeminiContents(messages));
        String apiUrl = geminiGenerateContentUrl();
        JsonObject response = sendGeminiRequest(apiUrl, request);
        return parseGeminiChatResponse(response);
    }

    private JsonObject buildGeminiGenerateRequest(String systemPrompt, String userPrompt, List<ToolDef> tools) {
        JsonObject request = new JsonObject();
        if (systemPrompt != null && !systemPrompt.isBlank()) {
            JsonObject systemInstruction = new JsonObject();
            JsonArray parts = new JsonArray();
            JsonObject text = new JsonObject();
            text.put("text", systemPrompt);
            parts.add(text);
            systemInstruction.put("parts", parts);
            request.put("systemInstruction", systemInstruction);
        }
        if (userPrompt != null) {
            JsonArray contents = new JsonArray();
            JsonObject user = new JsonObject();
            user.put("role", "user");
            JsonArray parts = new JsonArray();
            JsonObject text = new JsonObject();
            text.put("text", userPrompt);
            parts.add(text);
            user.put("parts", parts);
            contents.add(user);
            request.put("contents", contents);
        }
        JsonObject generationConfig = new JsonObject();
        if (sendsTemperature()) {
            generationConfig.put("temperature", temperature);
        }
        if (maxTokens > 0) {
            generationConfig.put("maxOutputTokens", maxTokens);
        }
        if (!generationConfig.isEmpty()) {
            request.put("generationConfig", generationConfig);
        }
        JsonArray declarations = buildGeminiFunctionDeclarations(tools);
        if (declarations != null) {
            JsonObject toolsObj = new JsonObject();
            toolsObj.put("functionDeclarations", declarations);
            JsonArray toolsArray = new JsonArray();
            toolsArray.add(toolsObj);
            request.put("tools", toolsArray);
        }
        return request;
    }

    JsonObject buildGeminiGenerateRequestForTest(String systemPrompt, List<Message> messages, List<ToolDef> tools) {
        JsonObject request = buildGeminiGenerateRequest(systemPrompt, null, tools);
        request.put("contents", buildGeminiContents(messages));
        return request;
    }

    private JsonArray buildGeminiContents(List<Message> messages) {
        JsonArray contents = new JsonArray();
        for (Message msg : messages) {
            if (msg.toolCalls() != null && !msg.toolCalls().isEmpty()) {
                JsonObject modelMsg = new JsonObject();
                modelMsg.put("role", "model");
                JsonArray parts = new JsonArray();
                if (msg.content() != null && !msg.content().isBlank()) {
                    JsonObject text = new JsonObject();
                    text.put("text", msg.content());
                    parts.add(text);
                }
                for (ToolCall tc : msg.toolCalls()) {
                    JsonObject functionCall = new JsonObject();
                    functionCall.put("name", tc.name());
                    functionCall.put("args", tc.arguments());
                    if (tc.id() != null && !tc.id().isBlank() && !tc.id().equals(tc.name())) {
                        functionCall.put("id", tc.id());
                    }
                    if (tc.thoughtSignature() != null && !tc.thoughtSignature().isBlank()) {
                        functionCall.put("thoughtSignature", tc.thoughtSignature());
                    }
                    JsonObject part = new JsonObject();
                    part.put("functionCall", functionCall);
                    parts.add(part);
                }
                modelMsg.put("parts", parts);
                contents.add(modelMsg);
            } else if (msg.toolResults() != null && !msg.toolResults().isEmpty()) {
                JsonObject userMsg = new JsonObject();
                userMsg.put("role", "user");
                JsonArray parts = new JsonArray();
                for (ToolResult tr : msg.toolResults()) {
                    JsonObject responseBody = new JsonObject();
                    responseBody.put("content", tr.content());
                    JsonObject functionResponse = new JsonObject();
                    functionResponse.put("name", toolResultFunctionName(tr.toolCallId()));
                    functionResponse.put("response", responseBody);
                    JsonObject part = new JsonObject();
                    part.put("functionResponse", functionResponse);
                    parts.add(part);
                }
                userMsg.put("parts", parts);
                contents.add(userMsg);
            } else {
                JsonObject turn = new JsonObject();
                turn.put("role", "user".equals(msg.role()) ? "user" : "model");
                JsonArray parts = new JsonArray();
                JsonObject text = new JsonObject();
                text.put("text", msg.content());
                parts.add(text);
                turn.put("parts", parts);
                contents.add(turn);
            }
        }
        return contents;
    }

    private static String toolResultFunctionName(String toolCallId) {
        if (toolCallId == null || toolCallId.isBlank()) {
            return "tool";
        }
        return toolCallId;
    }

    private JsonArray buildGeminiFunctionDeclarations(List<ToolDef> tools) {
        if (tools == null || tools.isEmpty()) {
            return null;
        }
        JsonArray declarations = new JsonArray();
        for (ToolDef tool : tools) {
            JsonObject decl = new JsonObject();
            decl.put("name", tool.name());
            decl.put("description", tool.description());
            decl.put("parameters", tool.parameters());
            declarations.add(decl);
        }
        return declarations;
    }

    ChatResponse parseGeminiChatResponse(JsonObject response) {
        if (response == null) {
            return new ChatResponse(null, List.of(), "error", false, TokenUsage.EMPTY);
        }
        TokenUsage usage = extractGeminiUsage(response);
        JsonArray candidates = (JsonArray) response.get("candidates");
        if (candidates == null || candidates.isEmpty()) {
            return new ChatResponse(null, List.of(), "error", false, usage);
        }
        JsonObject candidate = (JsonObject) candidates.get(0);
        String finishReason = candidate.getString("finishReason");
        JsonObject content = (JsonObject) candidate.get("content");
        if (content == null) {
            return new ChatResponse(null, List.of(), finishReason, false, usage);
        }
        JsonArray parts = (JsonArray) content.get("parts");
        if (parts == null) {
            return new ChatResponse(null, List.of(), finishReason, false, usage);
        }
        StringBuilder text = new StringBuilder();
        List<ToolCall> toolCalls = new ArrayList<>();
        for (Object obj : parts) {
            if (!(obj instanceof JsonObject part)) {
                continue;
            }
            if (part.get("text") != null) {
                text.append(part.getString("text"));
            }
            JsonObject functionCall = (JsonObject) part.get("functionCall");
            if (functionCall != null) {
                String name = functionCall.getString("name");
                String callId = functionCall.getString("id");
                if (callId == null || callId.isBlank()) {
                    callId = name;
                }
                JsonObject args = functionCall.get("args") instanceof JsonObject jo ? jo : new JsonObject();
                String thoughtSignature = functionCall.getString("thoughtSignature");
                toolCalls.add(new ToolCall(callId, name, args, thoughtSignature));
            }
        }
        String stopReason = !toolCalls.isEmpty() ? "tool_calls" : finishReason;
        String contentText = !text.isEmpty() ? text.toString() : null;
        return new ChatResponse(contentText, toolCalls, stopReason, false, usage);
    }

    String extractGeminiTextFromResponse(JsonObject response) {
        if (response == null) {
            return null;
        }
        JsonArray candidates = (JsonArray) response.get("candidates");
        if (candidates == null || candidates.isEmpty()) {
            return null;
        }
        JsonObject candidate = (JsonObject) candidates.get(0);
        JsonObject content = (JsonObject) candidate.get("content");
        if (content == null) {
            return null;
        }
        JsonArray parts = (JsonArray) content.get("parts");
        if (parts == null) {
            return null;
        }
        StringBuilder sb = new StringBuilder();
        for (Object obj : parts) {
            if (obj instanceof JsonObject part && part.get("text") != null) {
                sb.append(part.getString("text"));
            }
        }
        return !sb.isEmpty() ? sb.toString() : null;
    }

    private TokenUsage extractGeminiUsage(JsonObject response) {
        JsonObject usageMetadata = (JsonObject) response.get("usageMetadata");
        if (usageMetadata == null) {
            return TokenUsage.EMPTY;
        }
        int input = getIntValue(usageMetadata, "promptTokenCount");
        int output = getIntValue(usageMetadata, "candidatesTokenCount");
        int total = getIntValue(usageMetadata, "totalTokenCount");
        if (total == 0) {
            total = input + output;
        }
        return new TokenUsage(input, output, total, getIntValue(usageMetadata, "cachedContentTokenCount"), 0, 0);
    }

    private JsonObject sendGeminiRequest(String requestUrl, JsonObject body) {
        return sendRequestWithHeaders(requestUrl, body, buildGeminiHeaders(resolveGeminiApiKey()));
    }

    String geminiGenerateContentUrl() {
        String base = normalizeGeminiBaseUrl(url);
        String modelId = normalizeGeminiModelId(model);
        return base + "/models/" + modelId + ":generateContent";
    }

    static String normalizeGeminiModelId(String modelId) {
        if (modelId == null) {
            return DEFAULT_GEMINI_MODEL;
        }
        if (modelId.startsWith("models/")) {
            return modelId.substring("models/".length());
        }
        return modelId;
    }

    static String normalizeGeminiBaseUrl(String endpoint) {
        if (endpoint == null || endpoint.isBlank()) {
            return DEFAULT_GEMINI_URL;
        }
        String u = endpoint.endsWith("/") ? endpoint.substring(0, endpoint.length() - 1) : endpoint;
        if (u.endsWith(":generateContent") || u.endsWith("%3AgenerateContent")) {
            int modelsIdx = u.indexOf("/models/");
            if (modelsIdx > 0) {
                return u.substring(0, modelsIdx);
            }
        }
        return u;
    }

    static Map<String, String> buildGeminiHeaders(String key) {
        Map<String, String> headers = new HashMap<>();
        headers.put("Content-Type", "application/json");
        if (key != null && !key.isBlank()) {
            headers.put("x-goog-api-key", key);
        }
        return headers;
    }

    static boolean isGeminiEndpoint(String endpoint) {
        return endpoint != null && endpoint.contains("generativelanguage.googleapis.com");
    }

    private String resolveGeminiApiKey() {
        if (apiKey != null && !apiKey.isBlank()) {
            return apiKey;
        }
        String key = resolveGeminiApiKeyFromEnv();
        if (key != null) {
            apiKey = key;
        }
        return key;
    }

    static String resolveGeminiApiKeyFromEnv() {
        return Stream.of("GEMINI_API_KEY", "GOOGLE_API_KEY")
                .map(System::getenv)
                .filter(k -> k != null && !k.isBlank())
                .findFirst()
                .orElse(null);
    }

    static String resolveGeminiApiKeyFromEnvForAutoDetect() {
        String key = System.getenv("GEMINI_API_KEY");
        return key != null && !key.isBlank() ? key : null;
    }

    // ---- Anthropic generate ----

    private String generateAnthropic(String systemPrompt, String userPrompt) {
        JsonArray messages = new JsonArray();
        JsonObject userMsg = new JsonObject();
        userMsg.put("role", "user");
        JsonArray content = new JsonArray();
        JsonObject textBlock = new JsonObject();
        textBlock.put("type", "text");
        textBlock.put("text", userPrompt);
        content.add(textBlock);
        userMsg.put("content", content);
        messages.add(userMsg);

        JsonObject request = buildAnthropicRequest(systemPrompt, messages, null);

        String apiUrl = resolveAnthropicUrl();
        Map<String, String> headers = buildAnthropicHeaders();

        if (stream) {
            return sendAnthropicStreamingRequest(apiUrl, request, headers);
        }
        JsonObject response = sendRequestWithHeaders(apiUrl, request, headers);
        return extractAnthropicTextContent(response);
    }

    // ---- OpenAI/Ollama chat with tools ----

    private ChatResponse chatOpenAiFormat(String systemPrompt, List<Message> messages, List<ToolDef> tools) {
        JsonArray jsonMessages = buildChatMessages(systemPrompt, messages, false);
        JsonArray jsonTools = buildOpenAiStyleTools(tools);

        JsonObject request = new JsonObject();
        request.put("model", model);
        request.put("messages", jsonMessages);
        if (sendsTemperature()) {
            request.put("temperature", temperature);
        }
        if (jsonTools != null) {
            request.put("tools", jsonTools);
        }
        turnThinkingOff(request);

        String apiUrl = normalizeOpenAiUrl(url);
        String resolvedKey = resolveApiKey();

        JsonObject response = sendRequest(apiUrl, request, resolvedKey);
        return parseOpenAiChatResponse(response);
    }

    // ---- Thinking off with an OpenAI-compatible server ----

    // the fields for thinking a server refused, left out from then on
    private volatile boolean reasoningEffortRefused;
    private volatile boolean templateKwargsRefused;

    /**
     * Turns thinking off in a request to an OpenAI-compatible server, as {@code "think": false} does on Ollama's own
     * API. Local servers (Ollama's /v1, llama.cpp server, vLLM, LM Studio) render the model's own chat template, and
     * the Qwen 3.x templates think by default, which makes every answer many times slower. Ollama reads
     * {@code reasoning_effort}, llama.cpp reads {@code chat_template_kwargs}, and vLLM reads both. OpenAI itself and
     * Azure get {@code reasoning_effort} only: the reasoning models of OpenAI call tools on Chat Completions only with
     * {@code none}. A model that does not know the field refuses it, and gets the request again without it (see
     * {@link #sendWithFewerThinkingFields}).
     */
    void turnThinkingOff(JsonObject request) {
        if (apiType != ApiType.openai) {
            return;
        }
        if (!reasoningEffortRefused) {
            request.put("reasoning_effort", "none");
        }
        if (isLocalEndpoint() && !templateKwargsRefused) {
            request.put("chat_template_kwargs", new JsonObject(Map.of("enable_thinking", false)));
        }
    }

    /**
     * Sends a refused request again with one field for thinking less: first without {@code reasoning_effort}, as a
     * server that checks its requests may not know the value none, then also without {@code chat_template_kwargs}. The
     * field whose removal made the request succeed is left out from now on. When the request fails without both, its
     * error is reported, as for any request.
     */
    private JsonObject sendWithFewerThinkingFields(String requestUrl, JsonObject body, String authKey) {
        JsonObject request = new JsonObject(body);
        boolean withoutEffort = request.remove("reasoning_effort") != null;
        if (!withoutEffort) {
            request.remove("chat_template_kwargs");
        }
        JsonObject response = sendRequest(requestUrl, request, authKey);
        if (response != null) {
            if (withoutEffort) {
                reasoningEffortRefused = true;
            } else {
                templateKwargsRefused = true;
            }
            if (verbose) {
                printer.println("[verbose] The server refused " + (withoutEffort ? "reasoning_effort" : "chat_template_kwargs")
                                + ": it is left out from now on");
            }
        }
        return response;
    }

    private JsonObject ollamaOptions() {
        JsonObject options = new JsonObject();
        options.put("temperature", temperature);
        options.put("num_ctx", ollamaContextWindow());
        return options;
    }

    // ---- Ollama context window ----

    /** The window resolved for one model at one endpoint; replaced as a whole so readers need no lock. */
    private record ResolvedOllamaContext(String model, String url, int window) {
    }

    private volatile ResolvedOllamaContext resolvedOllamaContext;

    /**
     * The context window ({@code num_ctx}) this client asks Ollama for with the current model, resolved once per model
     * and endpoint:
     * <ol>
     * <li>{@code OLLAMA_CONTEXT_LENGTH} in the environment wins when set.</li>
     * <li>If Ollama already has the model loaded, its window is adopted (raised to {@link #OLLAMA_MIN_CONTEXT} when
     * smaller), because a request with a different {@code num_ctx} makes Ollama reload the model, which costs a cold
     * start and throws away the prompt cache of every other client.</li>
     * <li>Otherwise {@link #OLLAMA_MAX_CONTEXT} when the model's weights plus the KV cache of that window fit the
     * machine's memory, else {@link #OLLAMA_MIN_CONTEXT}. Overshooting is worse than being conservative: Ollama then
     * moves layers to the CPU and generation slows to a crawl.</li>
     * </ol>
     * Callers that manage a conversation should budget their history against {@code min(window, OLLAMA_MAX_CONTEXT)}
     * even when a larger window was adopted, so a cache loss never means minutes of prefill.
     */
    public int ollamaContextWindow() {
        Integer cached = resolvedOllamaContextWindow();
        if (cached != null) {
            return cached;
        }
        synchronized (this) {
            cached = resolvedOllamaContextWindow();
            if (cached != null) {
                return cached;
            }
            int window = resolveOllamaContextWindow(totalPhysicalMemory());
            resolvedOllamaContext = new ResolvedOllamaContext(model, url, window);
            return window;
        }
    }

    /** The window already resolved for the current model and endpoint, or null when the next request resolves it. */
    public Integer resolvedOllamaContextWindow() {
        ResolvedOllamaContext r = resolvedOllamaContext;
        return r != null && Objects.equals(r.model(), model) && Objects.equals(r.url(), url) ? r.window() : null;
    }

    /**
     * Resolves the window on a daemon thread so it is known before the first request needs it. Resolution asks Ollama
     * three questions ({@code /api/ps}, {@code /api/tags}, {@code /api/show}); against a local server that is
     * milliseconds, but done lazily it would sit between the user's question and the first request. Call it when the
     * client is connected and after a model switch; a request arriving earlier resolves synchronously as before.
     */
    public void resolveOllamaContextWindowInBackground() {
        if (apiType != ApiType.ollama || resolvedOllamaContextWindow() != null) {
            return;
        }
        Thread t = new Thread(this::ollamaContextWindow, "llm-ollama-context");
        t.setDaemon(true);
        t.start();
    }

    /** Forgets the resolved window, e.g. after the user switched model; the next request resolves it again. */
    public void resetOllamaContextWindow() {
        resolvedOllamaContext = null;
    }

    int resolveOllamaContextWindow(long totalMemoryBytes) {
        Integer env = ollamaContextLengthFromEnv();
        if (env != null) {
            return env;
        }
        if (url == null || model == null) {
            return OLLAMA_MIN_CONTEXT;
        }
        long loaded = loadedOllamaContext();
        if (loaded > 0) {
            return (int) Math.max(OLLAMA_MIN_CONTEXT, Math.min(loaded, Integer.MAX_VALUE));
        }
        return ollamaContextFits(OLLAMA_MAX_CONTEXT, totalMemoryBytes) ? OLLAMA_MAX_CONTEXT : OLLAMA_MIN_CONTEXT;
    }

    static Integer ollamaContextLengthFromEnv() {
        String env = System.getenv("OLLAMA_CONTEXT_LENGTH");
        if (env != null && !env.isBlank()) {
            try {
                int value = Integer.parseInt(env.trim());
                if (value > 0) {
                    return value;
                }
            } catch (NumberFormatException e) {
                // fall through to the policy
            }
        }
        return null;
    }

    /** Context length of the current model if Ollama already has it loaded ({@code /api/ps}), 0 otherwise. */
    long loadedOllamaContext() {
        JsonObject ps = sendGetRequest(url + "/api/ps", Map.of());
        if (ps == null) {
            return 0;
        }
        Collection<?> loaded = ps.getCollection("models");
        if (loaded == null) {
            return 0;
        }
        for (Object o : loaded) {
            if (o instanceof JsonObject m && ollamaModelMatches(model, m.getString("name"))) {
                return getLongValue(m, "context_length");
            }
        }
        return 0;
    }

    /** {@code llama3.2} matches {@code llama3.2:latest}; a name with a tag must match exactly. */
    static boolean ollamaModelMatches(String wanted, String candidate) {
        if (wanted == null || candidate == null) {
            return false;
        }
        if (wanted.equals(candidate)) {
            return true;
        }
        return !wanted.contains(":") && candidate.startsWith(wanted + ":");
    }

    /**
     * The size of the current Ollama model in billions of parameters, as {@code /api/show} reports it (3.2B, 35.1B,
     * 494.03M), or -1 when unknown: {@code camel ask} warns about a small model (CAMEL-25676).
     */
    double ollamaParameterBillions() {
        if (apiType != ApiType.ollama || model == null) {
            return -1;
        }
        JsonObject body = new JsonObject();
        body.put("model", model);
        JsonObject show = postJsonQuietly(url + "/api/show", body);
        Object details = show != null ? show.get("details") : null;
        String size = details instanceof JsonObject d ? d.getString("parameter_size") : null;
        return parseParameterSize(size);
    }

    /** 3.2B is 3.2, 494.03M is 0.494, anything else -1. */
    static double parseParameterSize(String size) {
        if (size == null || size.length() < 2) {
            return -1;
        }
        char unit = Character.toUpperCase(size.charAt(size.length() - 1));
        try {
            double value = Double.parseDouble(size.substring(0, size.length() - 1).strip());
            return switch (unit) {
                case 'B' -> value;
                case 'M' -> value / 1000;
                case 'T' -> value * 1000;
                default -> -1;
            };
        } catch (NumberFormatException e) {
            return -1;
        }
    }

    /**
     * Whether the current model's weights plus the KV cache of a {@code contextTokens} window fit in
     * {@code totalMemoryBytes}: weights from {@code /api/tags}, the KV cost per token from the architecture facts in
     * {@code /api/show}. Unknown facts count as "does not fit".
     */
    boolean ollamaContextFits(int contextTokens, long totalMemoryBytes) {
        if (totalMemoryBytes <= 0) {
            return false;
        }
        long weights = ollamaWeightBytes();
        if (weights <= 0) {
            return false;
        }
        JsonObject body = new JsonObject();
        body.put("model", model);
        JsonObject show = postJsonQuietly(url + "/api/show", body);
        long perToken = ollamaKvBytesPerToken(show);
        if (perToken <= 0) {
            return false;
        }
        return ollamaContextFits(weights, perToken, contextTokens, totalMemoryBytes);
    }

    /**
     * Four fifths of the memory less a gibibyte for compute buffers: roughly what Apple silicon lets the GPU wire and a
     * fair share of a machine that also runs the integration and the TUI. A heuristic, deliberately on the safe side.
     */
    static boolean ollamaContextFits(long weightBytes, long kvBytesPerToken, int contextTokens, long totalMemoryBytes) {
        long budget = totalMemoryBytes / 5 * 4 - (1L << 30);
        return weightBytes + kvBytesPerToken * contextTokens <= budget;
    }

    /**
     * Bytes of KV cache per context token: 16-bit keys and values for each KV head of each layer that keeps a full
     * attention cache. Hybrid models (Qwen 3.5/3.6 MoE) report {@code full_attention_interval}; only every n-th layer
     * holds a cache, the others carry a fixed-size state. Head dimensions come from {@code attention.key_length} and
     * {@code attention.value_length} when reported, else from the embedding size over the head count.
     */
    static long ollamaKvBytesPerToken(JsonObject show) {
        if (show == null || !(show.get("model_info") instanceof JsonObject info)) {
            return 0;
        }
        String arch = info.getString("general.architecture");
        if (arch == null) {
            return 0;
        }
        long layers = getLongValue(info, arch + ".block_count");
        long heads = getLongValue(info, arch + ".attention.head_count");
        long kvHeads = getLongValue(info, arch + ".attention.head_count_kv");
        long embedding = getLongValue(info, arch + ".embedding_length");
        long keyLength = getLongValue(info, arch + ".attention.key_length");
        long valueLength = getLongValue(info, arch + ".attention.value_length");
        long interval = getLongValue(info, arch + ".full_attention_interval");
        if (kvHeads <= 0) {
            kvHeads = heads;
        }
        if (keyLength <= 0) {
            keyLength = heads > 0 ? embedding / heads : 0;
        }
        if (valueLength <= 0) {
            valueLength = keyLength;
        }
        long cacheLayers = interval > 1 ? layers / interval : layers;
        if (cacheLayers <= 0 || kvHeads <= 0 || keyLength <= 0) {
            return 0;
        }
        return cacheLayers * kvHeads * (keyLength + valueLength) * 2L;
    }

    /** A short POST with the health-check timeout and no console output, for probes outside a chat request. */
    private JsonObject postJsonQuietly(String requestUrl, JsonObject body) {
        try {
            HttpRequest request = HttpRequest.newBuilder()
                    .uri(URI.create(requestUrl))
                    .timeout(Duration.ofSeconds(HEALTH_CHECK_TIMEOUT_SECONDS))
                    .header("Content-Type", "application/json")
                    .POST(HttpRequest.BodyPublishers.ofString(body.toJson()))
                    .build();
            HttpResponse<String> response = httpClient.send(request, HttpResponse.BodyHandlers.ofString());
            if (response.statusCode() == 200) {
                return (JsonObject) Jsoner.deserialize(response.body());
            }
        } catch (Exception e) {
            // the caller treats an unknown answer as "does not fit"
        }
        return null;
    }

    private long ollamaWeightBytes() {
        JsonObject tags = sendGetRequest(url + "/api/tags", Map.of());
        if (tags == null) {
            return 0;
        }
        Collection<?> models = tags.getCollection("models");
        if (models == null) {
            return 0;
        }
        for (Object o : models) {
            if (o instanceof JsonObject m && ollamaModelMatches(model, m.getString("name"))) {
                return getLongValue(m, "size");
            }
        }
        return 0;
    }

    static long totalPhysicalMemory() {
        try {
            if (ManagementFactory.getOperatingSystemMXBean() instanceof OperatingSystemMXBean os) {
                return os.getTotalMemorySize();
            }
        } catch (Throwable e) {
            // not available on this JVM
        }
        return 0;
    }

    // ---- Ollama native chat with tools ----

    private ChatResponse chatOllamaFormat(String systemPrompt, List<Message> messages, List<ToolDef> tools) {
        JsonArray jsonMessages = buildChatMessages(systemPrompt, messages, true);
        JsonArray jsonTools = buildOpenAiStyleTools(tools);

        JsonObject request = new JsonObject();
        request.put("model", model);
        request.put("messages", jsonMessages);
        request.put("think", false);
        if (jsonTools != null) {
            request.put("tools", jsonTools);
        }
        request.put("keep_alive", OLLAMA_KEEP_ALIVE);
        request.put("options", ollamaOptions());

        if (stream) {
            request.put("stream", true);
            return streamOllamaChatRequest(url + "/api/chat", request);
        }
        request.put("stream", false);
        JsonObject response = sendRequest(url + "/api/chat", request, null);
        return parseOllamaChatResponse(response);
    }

    private ChatResponse streamOllamaChatRequest(String requestUrl, JsonObject body) {
        StringBuilder fullText = new StringBuilder();
        try {
            String jsonBody = body.toJson();
            if (verbose) {
                printer.println("[verbose] POST (streaming) " + requestUrl);
                printer.println("[verbose] Request: " + truncateVerbose(jsonBody));
            }
            HttpRequest.Builder builder = HttpRequest.newBuilder()
                    .uri(URI.create(requestUrl))
                    .timeout(Duration.ofSeconds(timeout))
                    .header("Content-Type", "application/json")
                    .POST(HttpRequest.BodyPublishers.ofString(jsonBody));

            HttpResponse<Stream<String>> response = httpClient.send(
                    builder.build(), HttpResponse.BodyHandlers.ofLines());

            if (response.statusCode() != 200) {
                String errorBody = response.body().collect(Collectors.joining("\n"));
                handleErrorStatus(response.statusCode(), errorBody);
                return new ChatResponse(null, List.of(), "error", false, TokenUsage.EMPTY);
            }

            List<ToolCall> toolCalls = new ArrayList<>();
            String[] doneReasonHolder = { null };
            int[] tokenHolder = { 0, 0, 0 };
            long[] durationHolder = { 0, 0, 0, 0 };

            response.body().forEach(line -> {
                if (line.isBlank()) {
                    return;
                }
                if (verbose) {
                    printer.println("[verbose] Chunk: " + truncateVerbose(line));
                }
                try {
                    JsonObject chunk = (JsonObject) Jsoner.deserialize(line);
                    JsonObject message = (JsonObject) chunk.get("message");
                    if (message == null) {
                        return;
                    }

                    String content = message.getString("content");
                    if (content != null && !content.isEmpty()) {
                        printer.print(content);
                        fullText.append(content);
                    }

                    JsonArray rawToolCalls = (JsonArray) message.get("tool_calls");
                    if (rawToolCalls != null) {
                        int idx = toolCalls.size();
                        for (Object obj : rawToolCalls) {
                            JsonObject tc = (JsonObject) obj;
                            JsonObject function = (JsonObject) tc.get("function");
                            String id = tc.containsKey("id") ? tc.getString("id") : "call_" + idx;
                            String name = function.getString("name");
                            JsonObject args;
                            Object argsObj = function.get("arguments");
                            if (argsObj instanceof JsonObject jo) {
                                args = jo;
                            } else if (argsObj instanceof String s) {
                                try {
                                    args = (JsonObject) Jsoner.deserialize(s);
                                } catch (Exception e) {
                                    args = new JsonObject();
                                }
                            } else {
                                args = new JsonObject();
                            }
                            toolCalls.add(new ToolCall(id, name, args));
                            idx++;
                        }
                    }

                    if (Boolean.TRUE.equals(chunk.get("done"))) {
                        doneReasonHolder[0] = chunk.getString("done_reason");
                        tokenHolder[0] = getIntValue(chunk, "prompt_eval_count");
                        tokenHolder[1] = getIntValue(chunk, "eval_count");
                        tokenHolder[2] = getIntValue(chunk, "prompt_eval_cached_count");
                        durationHolder[0] = getLongValue(chunk, "prompt_eval_duration") / 1_000_000;
                        durationHolder[1] = getLongValue(chunk, "eval_duration") / 1_000_000;
                        durationHolder[2] = getLongValue(chunk, "load_duration") / 1_000_000;
                        durationHolder[3] = getLongValue(chunk, "total_duration") / 1_000_000;
                    }
                } catch (Exception e) {
                    // skip malformed chunks
                }
            });

            if (fullText.length() > 0) {
                printer.println();
            }

            String text = fullText.length() > 0 ? fullText.toString() : null;
            String stopReason
                    = !toolCalls.isEmpty() ? "tool_calls" : (doneReasonHolder[0] != null ? doneReasonHolder[0] : "stop");

            TokenUsage usage = new TokenUsage(
                    tokenHolder[0], tokenHolder[1], tokenHolder[0] + tokenHolder[1], tokenHolder[2],
                    durationHolder[0], durationHolder[1], durationHolder[2], durationHolder[3]);
            if (verbose) {
                printer.println("[verbose] Streamed Ollama: text=" + (text != null ? truncateVerbose(text) : "null")
                                + ", toolCalls=" + toolCalls.size() + ", doneReason=" + doneReasonHolder[0]
                                + ", tokens=" + usage.totalTokens());
            }
            return new ChatResponse(text, toolCalls, stopReason, true, usage);
        } catch (HttpTimeoutException e) {
            streamFailed(fullText, "Request timed out after " + timeout + " seconds.");
            return new ChatResponse(null, List.of(), "error", false, TokenUsage.EMPTY);
        } catch (Exception e) {
            streamFailed(fullText, "Calling the LLM failed: " + failure(e));
            return new ChatResponse(null, List.of(), "error", false, TokenUsage.EMPTY);
        }
    }

    /**
     * A streamed answer that failed: the end of the line of the answer printed so far, and the error on stderr, so the
     * output has only the answer.
     */
    private void streamFailed(CharSequence printed, String error) {
        if (!printed.isEmpty()) {
            printer.println();
        }
        printer.printErr(error);
    }

    /**
     * The message of a failure, from its cause when it has none (a refused connection has no message of its own).
     */
    static String failure(Exception e) {
        for (Throwable t = e; t != null; t = t.getCause()) {
            if (t.getMessage() != null && !t.getMessage().isBlank()) {
                return t.getMessage();
            }
        }
        return e.getClass().getSimpleName();
    }

    // ---- Shared message/tool builders ----

    private JsonArray buildChatMessages(String systemPrompt, List<Message> messages, boolean ollamaNative) {
        JsonArray jsonMessages = new JsonArray();
        jsonMessages.add(createOpenAiMessage("system", systemPrompt));

        for (Message msg : messages) {
            if (msg.toolCalls() != null && !msg.toolCalls().isEmpty()) {
                JsonObject assistantMsg = new JsonObject();
                assistantMsg.put("role", "assistant");
                if (msg.content() != null) {
                    assistantMsg.put("content", msg.content());
                }
                JsonArray toolCalls = new JsonArray();
                for (ToolCall tc : msg.toolCalls()) {
                    JsonObject call = new JsonObject();
                    if (!ollamaNative) {
                        call.put("id", tc.id());
                        call.put("type", "function");
                    }
                    JsonObject function = new JsonObject();
                    function.put("name", tc.name());
                    function.put("arguments", ollamaNative ? tc.arguments() : tc.arguments().toJson());
                    call.put("function", function);
                    toolCalls.add(call);
                }
                assistantMsg.put("tool_calls", toolCalls);
                jsonMessages.add(assistantMsg);
            } else if (msg.toolResults() != null && !msg.toolResults().isEmpty()) {
                for (ToolResult tr : msg.toolResults()) {
                    JsonObject toolMsg = new JsonObject();
                    toolMsg.put("role", "tool");
                    if (!ollamaNative) {
                        toolMsg.put("tool_call_id", tr.toolCallId());
                    }
                    toolMsg.put("content", tr.content());
                    jsonMessages.add(toolMsg);
                }
            } else {
                jsonMessages.add(createOpenAiMessage(msg.role(), msg.content()));
            }
        }
        return jsonMessages;
    }

    private JsonArray buildOpenAiStyleTools(List<ToolDef> tools) {
        if (tools == null || tools.isEmpty()) {
            return null;
        }
        JsonArray jsonTools = new JsonArray();
        for (ToolDef tool : tools) {
            JsonObject toolObj = new JsonObject();
            toolObj.put("type", "function");
            JsonObject function = new JsonObject();
            function.put("name", tool.name());
            function.put("description", tool.description());
            function.put("parameters", tool.parameters());
            toolObj.put("function", function);
            jsonTools.add(toolObj);
        }
        return jsonTools;
    }

    // ---- Anthropic chat with tools ----

    private ChatResponse chatAnthropicFormat(String systemPrompt, List<Message> messages, List<ToolDef> tools) {
        JsonArray jsonMessages = new JsonArray();

        int question = lastQuestion(messages);
        for (int i = 0; i < messages.size(); i++) {
            Message msg = messages.get(i);
            JsonArray blocks = msg.contentBlocks() != null ? anthropicBlocks(msg.contentBlocks(), i > question) : null;
            if (blocks != null) {
                // an answer of the model as it came
                JsonObject assistantMsg = new JsonObject();
                assistantMsg.put("role", "assistant");
                assistantMsg.put("content", blocks);
                jsonMessages.add(assistantMsg);
            } else if (msg.toolCalls() != null && !msg.toolCalls().isEmpty()) {
                // assistant message with tool_use blocks
                JsonObject assistantMsg = new JsonObject();
                assistantMsg.put("role", "assistant");
                JsonArray content = new JsonArray();
                if (msg.content() != null) {
                    JsonObject textBlock = new JsonObject();
                    textBlock.put("type", "text");
                    textBlock.put("text", msg.content());
                    content.add(textBlock);
                }
                for (ToolCall tc : msg.toolCalls()) {
                    JsonObject toolUse = new JsonObject();
                    toolUse.put("type", "tool_use");
                    toolUse.put("id", tc.id());
                    toolUse.put("name", tc.name());
                    toolUse.put("input", tc.arguments());
                    content.add(toolUse);
                }
                assistantMsg.put("content", content);
                jsonMessages.add(assistantMsg);
            } else if (msg.toolResults() != null && !msg.toolResults().isEmpty()) {
                // tool results as user message with tool_result blocks
                JsonObject userMsg = new JsonObject();
                userMsg.put("role", "user");
                JsonArray content = new JsonArray();
                for (ToolResult tr : msg.toolResults()) {
                    JsonObject toolResult = new JsonObject();
                    toolResult.put("type", "tool_result");
                    toolResult.put("tool_use_id", tr.toolCallId());
                    toolResult.put("content", tr.content());
                    content.add(toolResult);
                }
                userMsg.put("content", content);
                jsonMessages.add(userMsg);
            } else {
                JsonObject m = new JsonObject();
                m.put("role", msg.role());
                JsonArray content = new JsonArray();
                JsonObject textBlock = new JsonObject();
                textBlock.put("type", "text");
                textBlock.put("text", msg.content());
                content.add(textBlock);
                m.put("content", content);
                jsonMessages.add(m);
            }
        }

        JsonArray jsonTools = null;
        if (tools != null && !tools.isEmpty()) {
            jsonTools = new JsonArray();
            for (ToolDef tool : tools) {
                JsonObject toolObj = new JsonObject();
                toolObj.put("name", tool.name());
                toolObj.put("description", tool.description());
                toolObj.put("input_schema", tool.parameters());
                jsonTools.add(toolObj);
            }
        }

        JsonObject request = buildAnthropicRequest(systemPrompt, jsonMessages, jsonTools);
        String apiUrl = resolveAnthropicUrl();
        Map<String, String> headers = buildAnthropicHeaders();

        JsonObject response = sendRequestWithHeaders(apiUrl, request, headers);
        return parseAnthropicChatResponse(response);
    }

    // ---- Anthropic helpers ----

    /**
     * The index of the last message the user wrote: the question, or a request after an answer such as a correction.
     * Tool results are not one.
     */
    private static int lastQuestion(List<Message> messages) {
        for (int i = messages.size() - 1; i >= 0; i--) {
            Message m = messages.get(i);
            if ("user".equals(m.role()) && (m.toolResults() == null || m.toolResults().isEmpty())) {
                return i;
            }
        }
        return -1;
    }

    /**
     * The content blocks of an earlier answer for the next request, or null when none are left. The answers since the
     * last question go back as they came: in a tool loop the API wants the thinking blocks back unchanged. The answers
     * before it go back without their thinking blocks. The callers change that part of the history (the AI panel
     * compacts old tool results and drops old turns, a retry removes a turn), and the current models refuse a thinking
     * block when the history before it changed. Thinking blocks may be left out from the start of the history, so the
     * later ones stay valid.
     */
    private static JsonArray anthropicBlocks(JsonArray blocks, boolean sinceLastQuestion) {
        JsonArray kept = new JsonArray();
        for (Object block : blocks) {
            if (sinceLastQuestion || !isThinkingBlock(block)) {
                kept.add(block);
            }
        }
        return kept.isEmpty() ? null : kept;
    }

    private static boolean isThinkingBlock(Object block) {
        return block instanceof JsonObject b
                && ("thinking".equals(b.getString("type")) || "redacted_thinking".equals(b.getString("type")));
    }

    private JsonObject buildAnthropicRequest(String systemPrompt, JsonArray messages, JsonArray tools) {
        JsonObject request = new JsonObject();
        if (isVertexAi()) {
            // Vertex AI: model is in the URL, version goes in body
            request.put("anthropic_version", ANTHROPIC_VERSION);
        } else {
            // Direct Anthropic API: model goes in body
            request.put("model", model);
        }
        request.put("max_tokens", Math.max(maxTokens, ANTHROPIC_MIN_MAX_TOKENS));
        // no temperature: the current models refuse any value but the default, and API version 2026-10-21 refuses the
        // field on every model
        boolean toolLoop = tools != null && !tools.isEmpty();
        if (systemPrompt != null) {
            request.put("system", toolLoop ? cachedText(systemPrompt) : systemPrompt);
        }
        request.put("messages", messages);
        if (toolLoop) {
            request.put("tools", tools);
            // each step of a tool loop sends the tools, the system prompt and the history again. The breakpoint after
            // the system prompt keeps those two in the cache when the history before the question changes (the AI
            // panel compacts it); the automatic one moves to the end of each request for the history. A single
            // question, as an explanation is, would only pay for writing the cache.
            request.put("cache_control", ephemeral());
        }
        return request;
    }

    private static JsonObject ephemeral() {
        JsonObject cacheControl = new JsonObject();
        cacheControl.put("type", "ephemeral");
        return cacheControl;
    }

    private static JsonArray cachedText(String text) {
        JsonObject block = new JsonObject();
        block.put("type", "text");
        block.put("text", text);
        block.put("cache_control", ephemeral());
        JsonArray blocks = new JsonArray();
        blocks.add(block);
        return blocks;
    }

    private String resolveAnthropicUrl() {
        if (isVertexAi()) {
            String vertexModel = resolveVertexModel(model);
            // The "global" location uses the global host with no region prefix;
            // regional locations (e.g. us-east5) prefix the host with the region.
            String host
                    = "global".equals(vertexRegion) ? "aiplatform.googleapis.com" : vertexRegion + "-aiplatform.googleapis.com";
            return String.format(
                    "https://%s/v1/projects/%s/locations/%s/publishers/anthropic/models/%s:rawPredict",
                    host, vertexProjectId, vertexRegion, vertexModel);
        }
        String base = url != null ? url : DEFAULT_ANTHROPIC_URL;
        if (base.endsWith("/")) {
            base = base.substring(0, base.length() - 1);
        }
        return base + "/v1/messages";
    }

    private Map<String, String> buildAnthropicHeaders() {
        Map<String, String> headers = new HashMap<>();
        headers.put("Content-Type", "application/json");
        if (isVertexAi()) {
            String token = getGcloudAccessToken();
            if (token != null) {
                headers.put("Authorization", "Bearer " + token);
            }
        } else {
            String key = resolveApiKey();
            if (key != null) {
                headers.put("x-api-key", key);
            }
            headers.put("anthropic-version", ANTHROPIC_VERSION);
        }
        return headers;
    }

    private boolean isVertexAi() {
        return vertexRegion != null && vertexProjectId != null;
    }

    static String resolveVertexModel(String model) {
        if (model == null || model.contains("@")) {
            return model;
        }
        return VERTEX_MODEL_MAP.getOrDefault(model, model);
    }

    private String getGcloudAccessToken() {
        try {
            ProcessBuilder pb = new ProcessBuilder("gcloud", "auth", "print-access-token");
            pb.redirectErrorStream(true);
            Process p = pb.start();
            try (BufferedReader reader = new BufferedReader(new InputStreamReader(p.getInputStream()))) {
                String token = reader.readLine();
                int exit = p.waitFor();
                if (exit == 0 && token != null && !token.isBlank()) {
                    return token.strip();
                }
            }
        } catch (Exception e) {
            // gcloud not available
        }
        return null;
    }

    // ---- Response parsing ----

    private ChatResponse parseOpenAiChatResponse(JsonObject response) {
        if (response == null) {
            if (verbose) {
                printer.println("[verbose] parseOpenAiChatResponse: response is null");
            }
            return new ChatResponse(null, List.of(), "error", false, TokenUsage.EMPTY);
        }
        TokenUsage usage = extractOpenAiUsage(response);
        JsonArray choices = (JsonArray) response.get("choices");
        if (choices == null || choices.isEmpty()) {
            if (verbose) {
                printer.println("[verbose] parseOpenAiChatResponse: no choices in response. Keys: " + response.keySet());
            }
            return new ChatResponse(null, List.of(), "error", false, usage);
        }
        JsonObject firstChoice = (JsonObject) choices.get(0);
        String finishReason = firstChoice.getString("finish_reason");
        JsonObject message = (JsonObject) firstChoice.get("message");
        if (message == null) {
            return new ChatResponse(null, List.of(), finishReason, false, usage);
        }

        String content = message.getString("content");
        if (content == null || content.isBlank()) {
            String reasoning = message.getString("reasoning_content");
            if (reasoning == null || reasoning.isBlank()) {
                reasoning = message.getString("reasoning");
            }
            if (reasoning != null && !reasoning.isBlank()) {
                content = reasoning;
            }
        }
        JsonArray rawToolCalls = (JsonArray) message.get("tool_calls");
        List<ToolCall> toolCalls = new ArrayList<>();
        if (rawToolCalls != null) {
            for (Object obj : rawToolCalls) {
                JsonObject tc = (JsonObject) obj;
                JsonObject function = (JsonObject) tc.get("function");
                String id = tc.getString("id");
                String name = function.getString("name");
                // the arguments are JSON text, or an object with some OpenAI-compatible servers (as with Ollama)
                JsonObject args;
                Object argsObj = function.get("arguments");
                if (argsObj instanceof JsonObject jo) {
                    args = jo;
                } else if (argsObj instanceof String s) {
                    try {
                        args = (JsonObject) Jsoner.deserialize(s);
                    } catch (Exception e) {
                        args = new JsonObject();
                    }
                } else {
                    args = new JsonObject();
                }
                toolCalls.add(new ToolCall(id, name, args));
            }
        }
        if (verbose) {
            printer.println("[verbose] Parsed: text=" + (content != null ? truncateVerbose(content) : "null")
                            + ", toolCalls=" + toolCalls.size() + ", finishReason=" + finishReason);
        }
        return new ChatResponse(content, toolCalls, finishReason, false, usage);
    }

    private ChatResponse parseOllamaChatResponse(JsonObject response) {
        if (response == null) {
            if (verbose) {
                printer.println("[verbose] parseOllamaChatResponse: response is null");
            }
            return new ChatResponse(null, List.of(), "error", false, TokenUsage.EMPTY);
        }
        JsonObject message = (JsonObject) response.get("message");
        if (message == null) {
            if (verbose) {
                printer.println("[verbose] parseOllamaChatResponse: no message in response. Keys: " + response.keySet());
            }
            return new ChatResponse(null, List.of(), "error", false, TokenUsage.EMPTY);
        }

        String content = message.getString("content");
        String doneReason = response.getString("done_reason");

        JsonArray rawToolCalls = (JsonArray) message.get("tool_calls");
        List<ToolCall> toolCalls = new ArrayList<>();
        if (rawToolCalls != null) {
            int idx = 0;
            for (Object obj : rawToolCalls) {
                JsonObject tc = (JsonObject) obj;
                JsonObject function = (JsonObject) tc.get("function");
                String id = tc.containsKey("id") ? tc.getString("id") : "call_" + idx;
                String name = function.getString("name");
                JsonObject args;
                Object argsObj = function.get("arguments");
                if (argsObj instanceof JsonObject jo) {
                    args = jo;
                } else if (argsObj instanceof String s) {
                    try {
                        args = (JsonObject) Jsoner.deserialize(s);
                    } catch (Exception e) {
                        args = new JsonObject();
                    }
                } else {
                    args = new JsonObject();
                }
                toolCalls.add(new ToolCall(id, name, args));
                idx++;
            }
        }

        String stopReason = !toolCalls.isEmpty() ? "tool_calls" : (doneReason != null ? doneReason : "stop");

        int inputTokens = getIntValue(response, "prompt_eval_count");
        int outputTokens = getIntValue(response, "eval_count");
        TokenUsage usage = new TokenUsage(
                inputTokens, outputTokens, inputTokens + outputTokens,
                getIntValue(response, "prompt_eval_cached_count"),
                getLongValue(response, "prompt_eval_duration") / 1_000_000,
                getLongValue(response, "eval_duration") / 1_000_000,
                getLongValue(response, "load_duration") / 1_000_000,
                getLongValue(response, "total_duration") / 1_000_000);

        if (verbose) {
            printer.println("[verbose] Parsed Ollama: text=" + (content != null ? truncateVerbose(content) : "null")
                            + ", toolCalls=" + toolCalls.size() + ", doneReason=" + doneReason
                            + ", tokens=" + usage.totalTokens());
        }
        return new ChatResponse(content, toolCalls, stopReason, false, usage);
    }

    private ChatResponse parseAnthropicChatResponse(JsonObject response) {
        if (response == null) {
            return new ChatResponse(null, List.of(), "error", false, TokenUsage.EMPTY);
        }
        String stopReason = response.getString("stop_reason");
        TokenUsage usage = extractAnthropicUsage(response);
        JsonArray contentBlocks = (JsonArray) response.get("content");
        if (contentBlocks == null) {
            contentBlocks = new JsonArray();
        }

        // by the type of each block: an answer can begin with thinking blocks, which have no text for the user
        StringBuilder text = new StringBuilder();
        List<ToolCall> toolCalls = new ArrayList<>();
        for (Object obj : contentBlocks) {
            JsonObject block = (JsonObject) obj;
            String type = block.getString("type");
            if ("text".equals(type)) {
                text.append(block.getString("text"));
            } else if ("tool_use".equals(type)) {
                String id = block.getString("id");
                String name = block.getString("name");
                JsonObject input = (JsonObject) block.get("input");
                toolCalls.add(new ToolCall(id, name, input != null ? input : new JsonObject()));
            }
        }
        String textContent = text.length() > 0 ? text.toString() : null;
        if (textContent == null && toolCalls.isEmpty() && "refusal".equals(stopReason)) {
            // the safety classifiers of the current models can decline, with no content
            textContent = "The model declined to answer (stop reason: refusal).";
        }
        return new ChatResponse(textContent, toolCalls, stopReason, false, usage, contentBlocks);
    }

    // ---- Token usage extraction ----

    private TokenUsage extractOpenAiUsage(JsonObject response) {
        JsonObject usage = (JsonObject) response.get("usage");
        if (usage == null) {
            return TokenUsage.EMPTY;
        }
        int prompt = getIntValue(usage, "prompt_tokens");
        int completion = getIntValue(usage, "completion_tokens");
        int total = getIntValue(usage, "total_tokens");
        int cached = usage.get("prompt_tokens_details") instanceof JsonObject details
                ? getIntValue(details, "cached_tokens") : 0;
        if (total == 0) {
            total = prompt + completion;
        }
        return new TokenUsage(prompt, completion, total, cached, 0, 0);
    }

    private TokenUsage extractAnthropicUsage(JsonObject response) {
        JsonObject usage = (JsonObject) response.get("usage");
        if (usage == null) {
            return TokenUsage.EMPTY;
        }
        // input_tokens is only the part of the prompt that was neither read from the cache nor written to it; the
        // prompt is the sum, as the other providers count it
        int cached = getIntValue(usage, "cache_read_input_tokens");
        int input = getIntValue(usage, "input_tokens") + getIntValue(usage, "cache_creation_input_tokens") + cached;
        int output = getIntValue(usage, "output_tokens");
        return new TokenUsage(input, output, input + output, cached, 0, 0);
    }

    private static int getIntValue(JsonObject obj, String key) {
        Object val = obj.get(key);
        if (val instanceof Number n) {
            return n.intValue();
        }
        return 0;
    }

    private static long getLongValue(JsonObject obj, String key) {
        Object val = obj.get(key);
        if (val instanceof Number n) {
            return n.longValue();
        }
        return 0;
    }

    private String extractOpenAiContent(JsonObject response) {
        if (response == null) {
            return null;
        }
        JsonArray choices = (JsonArray) response.get("choices");
        if (choices == null || choices.isEmpty()) {
            return null;
        }
        JsonObject firstChoice = (JsonObject) choices.get(0);
        JsonObject message = (JsonObject) firstChoice.get("message");
        return message != null ? message.getString("content") : null;
    }

    private String extractAnthropicTextContent(JsonObject response) {
        if (response == null) {
            return null;
        }
        JsonArray contentBlocks = (JsonArray) response.get("content");
        if (contentBlocks == null) {
            return null;
        }
        StringBuilder sb = new StringBuilder();
        for (Object obj : contentBlocks) {
            JsonObject block = (JsonObject) obj;
            if ("text".equals(block.getString("type"))) {
                sb.append(block.getString("text"));
            }
        }
        return sb.length() > 0 ? sb.toString() : null;
    }

    // ---- HTTP transport ----

    private JsonObject sendRequest(String requestUrl, JsonObject body, String authKey) {
        try {
            String jsonBody = body.toJson();
            if (verbose) {
                printer.println("[verbose] POST " + requestUrl);
                printer.println("[verbose] Request: " + truncateVerbose(jsonBody));
            }
            HttpRequest.Builder builder = HttpRequest.newBuilder()
                    .uri(URI.create(requestUrl))
                    .timeout(Duration.ofSeconds(timeout))
                    .header("Content-Type", "application/json")
                    .POST(HttpRequest.BodyPublishers.ofString(jsonBody));

            if (authKey != null && !authKey.isBlank()) {
                applyOpenAiAuthorization(builder, authKey);
            }

            HttpResponse<String> response = httpClient.send(builder.build(), HttpResponse.BodyHandlers.ofString());

            if (verbose) {
                printer.println("[verbose] Response status: " + response.statusCode());
                printer.println("[verbose] Response: " + truncateVerbose(response.body()));
            }

            if (response.statusCode() == 200) {
                return (JsonObject) Jsoner.deserialize(response.body());
            }
            if ((response.statusCode() == 400 || response.statusCode() == 422)
                    && (body.containsKey("reasoning_effort") || body.containsKey("chat_template_kwargs"))) {
                return sendWithFewerThinkingFields(requestUrl, body, authKey);
            }

            handleErrorStatus(response.statusCode(), response.body());
            return null;
        } catch (HttpTimeoutException e) {
            printer.printErr("Request timed out after " + timeout + " seconds.");
            return null;
        } catch (Exception e) {
            printer.printErr("Calling the LLM failed: " + failure(e));
            return null;
        }
    }

    private JsonObject sendRequestWithHeaders(String requestUrl, JsonObject body, Map<String, String> headers) {
        try {
            String jsonBody = body.toJson();
            if (verbose) {
                printer.println("[verbose] POST " + requestUrl);
                printer.println("[verbose] Request: " + truncateVerbose(jsonBody));
            }
            HttpRequest.Builder builder = HttpRequest.newBuilder()
                    .uri(URI.create(requestUrl))
                    .timeout(Duration.ofSeconds(timeout))
                    .POST(HttpRequest.BodyPublishers.ofString(jsonBody));

            for (Map.Entry<String, String> h : headers.entrySet()) {
                builder.header(h.getKey(), h.getValue());
            }

            HttpResponse<String> response = httpClient.send(builder.build(), HttpResponse.BodyHandlers.ofString());

            if (verbose) {
                printer.println("[verbose] Response status: " + response.statusCode());
                printer.println("[verbose] Response: " + truncateVerbose(response.body()));
            }

            if (response.statusCode() == 200) {
                return (JsonObject) Jsoner.deserialize(response.body());
            }

            handleErrorStatus(response.statusCode(), response.body());
            return null;
        } catch (HttpTimeoutException e) {
            printer.printErr("Request timed out after " + timeout + " seconds.");
            return null;
        } catch (Exception e) {
            printer.printErr("Calling the LLM failed: " + failure(e));
            return null;
        }
    }

    String sendStreamingRequest(String requestUrl, JsonObject body, String authKey, String textField) {
        StringBuilder fullResponse = new StringBuilder();
        try {
            HttpRequest.Builder builder = HttpRequest.newBuilder()
                    .uri(URI.create(requestUrl))
                    .timeout(Duration.ofSeconds(timeout))
                    .header("Content-Type", "application/json")
                    .POST(HttpRequest.BodyPublishers.ofString(body.toJson()));

            if (authKey != null && !authKey.isBlank()) {
                applyOpenAiAuthorization(builder, authKey);
            }

            HttpResponse<Stream<String>> response = httpClient.send(
                    builder.build(), HttpResponse.BodyHandlers.ofLines());

            if (response.statusCode() != 200) {
                String errorBody = response.body().collect(Collectors.joining("\n"));
                handleErrorStatus(response.statusCode(), errorBody);
                return null;
            }

            response.body().forEach(line -> {
                if (line.isBlank()) {
                    return;
                }
                try {
                    JsonObject chunk = (JsonObject) Jsoner.deserialize(line);
                    String text = chunk.getString(textField);
                    if (text != null) {
                        printer.print(text);
                        fullResponse.append(text);
                    }
                } catch (Exception e) {
                    // skip malformed chunks
                }
            });
            printer.println();
            return fullResponse.toString();
        } catch (HttpTimeoutException e) {
            streamFailed(fullResponse, "Request timed out after " + timeout + " seconds.");
            return null;
        } catch (Exception e) {
            streamFailed(fullResponse, "Calling the LLM failed: " + failure(e));
            return null;
        }
    }

    private String sendAnthropicStreamingRequest(String requestUrl, JsonObject body, Map<String, String> headers) {
        body.put("stream", true);
        StringBuilder fullResponse = new StringBuilder();
        try {
            HttpRequest.Builder builder = HttpRequest.newBuilder()
                    .uri(URI.create(requestUrl))
                    .timeout(Duration.ofSeconds(timeout))
                    .POST(HttpRequest.BodyPublishers.ofString(body.toJson()));

            for (Map.Entry<String, String> h : headers.entrySet()) {
                builder.header(h.getKey(), h.getValue());
            }

            HttpResponse<Stream<String>> response = httpClient.send(
                    builder.build(), HttpResponse.BodyHandlers.ofLines());

            if (response.statusCode() != 200) {
                String errorBody = response.body().collect(Collectors.joining("\n"));
                handleErrorStatus(response.statusCode(), errorBody);
                return null;
            }

            response.body().forEach(line -> {
                if (line.isBlank() || !line.startsWith("data: ")) {
                    return;
                }
                String data = line.substring(6);
                if ("[DONE]".equals(data)) {
                    return;
                }
                try {
                    JsonObject event = (JsonObject) Jsoner.deserialize(data);
                    String type = event.getString("type");
                    if ("content_block_delta".equals(type)) {
                        JsonObject delta = (JsonObject) event.get("delta");
                        if (delta != null && "text_delta".equals(delta.getString("type"))) {
                            String text = delta.getString("text");
                            if (text != null) {
                                printer.print(text);
                                fullResponse.append(text);
                            }
                        }
                    }
                } catch (Exception e) {
                    // skip malformed events
                }
            });
            printer.println();
            return fullResponse.toString();
        } catch (HttpTimeoutException e) {
            streamFailed(fullResponse, "Request timed out after " + timeout + " seconds.");
            return null;
        } catch (Exception e) {
            streamFailed(fullResponse, "Calling the LLM failed: " + failure(e));
            return null;
        }
    }

    // ---- Endpoint detection helpers ----

    // Order matters: /api/tags is checked before /v1/models, matching the original priority.
    private static final List<Map.Entry<String, ApiType>> EXPLICIT_URL_HEALTH_CHECK_SUFFIXES = List.of(
            Map.entry("/api/tags", ApiType.ollama),
            Map.entry("/v1beta/models", ApiType.gemini),
            Map.entry("/v1/models", ApiType.openai));

    private boolean tryExplicitUrl() {
        if (url == null || url.isBlank()) {
            return false;
        }
        if (apiType != null) {
            return isEndpointReachable(url);
        }
        for (Map.Entry<String, ApiType> check : EXPLICIT_URL_HEALTH_CHECK_SUFFIXES) {
            if (check.getValue() == ApiType.gemini) {
                if (tryDetectGeminiAtExplicitUrl(url)) {
                    apiType = ApiType.gemini;
                    return true;
                }
                continue;
            }
            // For OpenAI-compatible endpoints, normalizeOpenAiModelsUrl() strips a trailing /v1 before
            // appending /v1/models, preventing a double-prefix when the user supplies a URL ending in /v1.
            // It also passes the API key so that servers requiring auth don't return 401 (treated as unreachable).
            if (check.getValue() == ApiType.openai) {
                if (tryHealthCheck(normalizeOpenAiModelsUrl(url), buildOpenAiAuthHeaders(resolveApiKey()))) {
                    apiType = ApiType.openai;
                    return true;
                }
                continue;
            }
            if (tryHealthCheck(url + check.getKey())) {
                apiType = check.getValue();
                return true;
            }
        }
        if (isOllamaRoot(url)) {
            apiType = ApiType.ollama;
            return true;
        }
        return false;
    }

    private boolean tryDetectGeminiAtExplicitUrl(String endpoint) {
        if (isGeminiEndpoint(endpoint)) {
            return isEndpointReachable(endpoint);
        }
        String key = apiKey;
        if (key == null || key.isBlank()) {
            key = resolveGeminiApiKeyFromEnv();
        }
        if (key == null || key.isBlank()) {
            return false;
        }
        apiKey = key;
        String base = normalizeGeminiBaseUrl(endpoint);
        return tryHealthCheck(base + "/models", buildGeminiHeaders(key));
    }

    private boolean isOllamaRoot(String endpoint) {
        try {
            HttpRequest request = HttpRequest.newBuilder()
                    .uri(URI.create(endpoint))
                    .timeout(Duration.ofSeconds(HEALTH_CHECK_TIMEOUT_SECONDS))
                    .GET()
                    .build();
            HttpResponse<String> response = httpClient.send(request, HttpResponse.BodyHandlers.ofString());
            return response.statusCode() == 200 && OLLAMA_ROOT_RESPONSE.equals(response.body().trim());
        } catch (Exception e) {
            return false;
        }
    }

    private boolean tryAnthropicApiKey() {
        String key = System.getenv("ANTHROPIC_API_KEY");
        if (key != null && !key.isBlank()) {
            apiType = ApiType.anthropic;
            apiKey = key;
            url = DEFAULT_ANTHROPIC_URL;
            if (model == null || PLACEHOLDER_MODEL.equals(model)) {
                model = DEFAULT_ANTHROPIC_MODEL;
            }
            return true;
        }
        return false;
    }

    private boolean tryVertexAi() {
        String region = System.getenv("CLOUD_ML_REGION");
        String project = System.getenv("ANTHROPIC_VERTEX_PROJECT_ID");
        if (region != null && !region.isBlank() && project != null && !project.isBlank()) {
            apiType = ApiType.anthropic;
            vertexRegion = region;
            vertexProjectId = project;
            if (model == null || PLACEHOLDER_MODEL.equals(model)) {
                model = DEFAULT_ANTHROPIC_MODEL;
            }
            return true;
        }
        return false;
    }

    private boolean tryAnthropicOrVertex() {
        if (url != null && !url.isBlank()) {
            return isEndpointReachable(url);
        }
        return tryAnthropicApiKey() || tryVertexAi();
    }

    private boolean tryOpenAi() {
        String key = System.getenv("OPENAI_API_KEY");
        if (key == null || key.isBlank()) {
            key = System.getenv("LLM_API_KEY");
        }
        if (key != null && !key.isBlank()) {
            apiType = ApiType.openai;
            apiKey = key;
            openAiAuthMode = OpenAiAuthMode.bearer;
            if (url == null || url.isBlank()) {
                // LLM_BASE_URL / OPENAI_BASE_URL let users point at any OpenAI-compatible
                // server (LM Studio, vLLM, LocalAI, Jan, …) without a CLI flag
                String baseUrl = System.getenv("OPENAI_BASE_URL");
                if (baseUrl == null || baseUrl.isBlank()) {
                    // Only consult LLM_BASE_URL when the key came from LLM_API_KEY to avoid
                    // redirecting a real OPENAI_API_KEY to an unintended server
                    if (System.getenv("OPENAI_API_KEY") == null || System.getenv("OPENAI_API_KEY").isBlank()) {
                        baseUrl = System.getenv("LLM_BASE_URL");
                    }
                }
                url = (baseUrl != null && !baseUrl.isBlank()) ? stripTrailingSlash(baseUrl) : "https://api.openai.com";
            }
            return true;
        }
        return false;
    }

    private boolean tryAzureOpenAi() {
        String key = System.getenv("AZURE_OPENAI_API_KEY");
        String endpoint = System.getenv("AZURE_OPENAI_ENDPOINT");
        if (key == null || key.isBlank() || endpoint == null || endpoint.isBlank()) {
            return false;
        }
        apiType = ApiType.openai;
        apiKey = key;
        openAiAuthMode = OpenAiAuthMode.api_key;
        url = stripTrailingSlash(endpoint);
        String version = System.getenv("AZURE_OPENAI_API_VERSION");
        if (version != null && !version.isBlank()) {
            azureApiVersion = version;
        }
        String deployment = System.getenv("AZURE_OPENAI_DEPLOYMENT_NAME");
        if (deployment != null && !deployment.isBlank()
                && (model == null || model.isBlank() || isGenericPlaceholderModel(model))) {
            model = deployment;
        }
        return true;
    }

    private boolean tryGemini(boolean includeGoogleApiKeyEnv) {
        String key = apiKey;
        if (key == null || key.isBlank()) {
            key = includeGoogleApiKeyEnv ? resolveGeminiApiKeyFromEnv() : resolveGeminiApiKeyFromEnvForAutoDetect();
        }
        if (key == null || key.isBlank()) {
            return false;
        }
        apiType = ApiType.gemini;
        apiKey = key;
        if (url == null || url.isBlank()) {
            url = DEFAULT_GEMINI_URL;
        }
        return true;
    }

    private boolean isGenericPlaceholderModel(String configuredModel) {
        return PLACEHOLDER_MODEL.equals(configuredModel) || DEFAULT_OPENAI_MODEL.equals(configuredModel);
    }

    /**
     * Azure chat URLs use deployment names, not OpenAI model ids. Replace CLI placeholders with env, then the first
     * listed deployment when reachable.
     */
    private void resolveAzureOpenAiModel() {
        if (model != null && !model.isBlank() && !isGenericPlaceholderModel(model)) {
            return;
        }
        String deployment = System.getenv("AZURE_OPENAI_DEPLOYMENT_NAME");
        if (deployment != null && !deployment.isBlank()) {
            model = deployment;
            return;
        }
        List<String> deployments = listModels();
        if (!deployments.isEmpty()) {
            model = deployments.get(0);
        }
    }

    private boolean tryInfraOllama() {
        try {
            Map<Long, Path> pids = findOllamaPids();
            for (Path pidFile : pids.values()) {
                String baseUrl = readBaseUrlFromPidFile(pidFile);
                if (baseUrl != null && isEndpointReachable(baseUrl)) {
                    apiType = ApiType.ollama;
                    url = baseUrl;
                    return true;
                }
            }
        } catch (Exception e) {
            // ignore
        }
        return false;
    }

    private boolean tryDefaultOllama() {
        if (isEndpointReachable(DEFAULT_OLLAMA_URL)) {
            apiType = ApiType.ollama;
            url = DEFAULT_OLLAMA_URL;
            return true;
        }
        return false;
    }

    private boolean tryWatsonx() {
        String key = System.getenv("WATSONX_APIKEY");
        if (key == null || key.isBlank()) {
            return false;
        }
        apiType = ApiType.watsonx;
        apiKey = key;
        String endpoint = System.getenv("WATSONX_URL");
        url = (endpoint != null && !endpoint.isBlank()) ? stripTrailingSlash(endpoint) : DEFAULT_WATSONX_URL;
        if (model == null || isGenericPlaceholderModel(model)) {
            model = DEFAULT_WATSONX_MODEL;
        }
        return true;
    }

    /**
     * Picks the Ollama model when none was configured (for example after a provider switch): the installed model best
     * at tool calling (see {@link #bestOllamaModel}). When the installed models cannot be listed or none can be used,
     * the model recommended for Camel is asked for, so the model is never left null and the error of Ollama says what
     * to pull.
     */
    private String resolveDefaultOllamaModel() {
        String best = bestOllamaModel(listOllamaModels());
        return best != null ? best : FALLBACK_OLLAMA_MODEL;
    }

    /**
     * The installed model to use when none was chosen: the first of {@link #PREFERRED_OLLAMA_MODELS} by family, else
     * the first installed model that is not an embedding model; null when there is none. Never the placeholder llama3.2
     * while a model of a preferred family is installed: it is too small to call the tools of Camel reliably.
     */
    static String bestOllamaModel(List<String> installed) {
        if (installed == null || installed.isEmpty()) {
            return null;
        }
        for (String family : PREFERRED_OLLAMA_MODELS) {
            for (String name : installed) {
                if (name.equals(family) || name.startsWith(family + ":")) {
                    return name;
                }
            }
        }
        return installed.stream()
                .filter(name -> !name.toLowerCase(Locale.ROOT).contains("embed"))
                .findFirst()
                .orElse(null);
    }

    /**
     * Whether the OpenAI-style endpoint is something other than OpenAI itself (LM Studio, vLLM, llama.cpp server,
     * LocalAI and friends reached through {@code LLM_BASE_URL} / {@code OPENAI_BASE_URL}). Those servers only know the
     * models they host, so OpenAI's default model name is rejected there.
     */
    private boolean isOpenAiCompatibleServer() {
        return url != null && !url.contains("api.openai.com");
    }

    /**
     * Picks the first model an OpenAI-compatible server reports on {@code /v1/models}, since a hard-coded OpenAI model
     * name would be rejected with "model not found". Falls back to the OpenAI default when the list is empty or the
     * endpoint does not implement it.
     */
    private String resolveOpenAiCompatibleModel() {
        try {
            List<String> available = listOpenAiModels();
            if (!available.isEmpty()) {
                printer.println("Auto-selected model: " + available.get(0) + " (first model reported by " + url + ")");
                return available.get(0);
            }
        } catch (Exception e) {
            // best-effort, keep default
        }
        return DEFAULT_OPENAI_MODEL;
    }

    private void resolveOllamaModel() {
        String best = bestOllamaModel(listOllamaModels());
        if (best != null) {
            model = best;
            printer.println("Auto-selected model: " + model + " (better tool-calling support)");
        }
    }

    boolean isEndpointReachable(String endpoint) {
        if (isAzureOpenAiEndpoint(endpoint)) {
            String base = azureResourceBase(stripTrailingSlash(endpoint));
            String healthUrl = appendAzureApiVersionQuery(base + "/openai/models");
            return tryHealthCheck(healthUrl, buildOpenAiAuthHeaders(resolveApiKey()), true);
        }
        if (isGeminiEndpoint(endpoint)) {
            String key = resolveGeminiApiKey();
            if (key == null || key.isBlank()) {
                return false;
            }
            String base = normalizeGeminiBaseUrl(endpoint);
            return tryHealthCheck(base + "/models", buildGeminiHeaders(key));
        }
        // normalizeOpenAiModelsUrl strips any trailing /v1, /v1/, or /v1/chat/completions suffix before
        // appending /v1/models, preventing a double-prefix (/v1/v1/models) when the caller supplies a URL
        // that already ends with /v1 or /v1/.
        // The API key is forwarded only on the /v1/models probe (OpenAI-compatible) to avoid leaking credentials
        // onto the Ollama /api/tags or root probes.
        // The Bearer header is sent only when the api type is null (auto-detect) or explicitly openai; for
        // anthropic or ollama the probe goes unauthenticated because those APIs use different auth schemes.
        // The Ollama /api/tags probe uses the original endpoint (minus trailing slash): stripping /v1
        // for the OpenAI probe must not widen the Ollama probe scope (e.g. --api-type=ollama
        // --url http://host:11434/v1 must probe /v1/api/tags, not /api/tags, so it correctly fails
        // rather than incorrectly detecting an Ollama server and then failing on /v1/api/generate later).
        // For the same reason the /v1/models probe is skipped for --api-type=ollama: Ollama answers
        // /v1/models itself (its OpenAI-compatible API), but the ollama api type calls <url>/api/generate.
        String base = stripTrailingSlash(endpoint);
        String openAiModelsUrl = normalizeOpenAiModelsUrl(endpoint);
        Map<String, String> openAiHeaders = (apiType == null || apiType == ApiType.openai)
                ? buildOpenAiAuthHeaders(resolveApiKey())
                : Map.of();
        return tryHealthCheck(base + "/api/tags", Map.of(), false)
                || apiType != ApiType.ollama && tryHealthCheck(openAiModelsUrl, openAiHeaders, false)
                || tryHealthCheck(endpoint, Map.of(), false);
    }

    private boolean tryHealthCheck(String healthUrl) {
        return tryHealthCheck(healthUrl, Map.of(), false);
    }

    private boolean tryHealthCheck(String healthUrl, Map<String, String> headers) {
        return tryHealthCheck(healthUrl, headers, false);
    }

    private boolean tryHealthCheck(String healthUrl, Map<String, String> headers, boolean azureEndpoint) {
        try {
            HttpRequest.Builder builder = HttpRequest.newBuilder()
                    .uri(URI.create(healthUrl))
                    .timeout(Duration.ofSeconds(HEALTH_CHECK_TIMEOUT_SECONDS))
                    .GET();
            headers.forEach(builder::header);
            HttpResponse<String> response = httpClient.send(builder.build(), HttpResponse.BodyHandlers.ofString());
            int status = response.statusCode();
            if (status == 200) {
                return true;
            }
            // Azure returns 401 without a valid key; treat as reachable when probing explicit URLs with a key configured
            if (azureEndpoint && status == 401 && !headers.isEmpty()) {
                return true;
            }
            if (status == 401 || status == 403) {
                noteKeyRejection(new KeyRejection(healthUrl, status, !headers.isEmpty()));
            }
            return false;
        } catch (Exception e) {
            return false;
        }
    }

    /**
     * Keeps the first refusal, unless a later probe that sent a key is refused: an Ollama or root probe goes without
     * the key, so its 401 says less than the refusal of the key itself.
     */
    private void noteKeyRejection(KeyRejection rejection) {
        if (keyRejection == null || rejection.withKey() && !keyRejection.withKey()) {
            keyRejection = rejection;
        }
    }

    private Map<Long, Path> findOllamaPids() throws Exception {
        Map<Long, Path> pids = new HashMap<>();
        Path camelDir = CommandLineHelper.getCamelDir();
        if (!Files.exists(camelDir)) {
            return pids;
        }
        try (Stream<Path> fileStream = Files.list(camelDir)) {
            fileStream
                    .filter(p -> {
                        String name = p.getFileName().toString();
                        return name.startsWith("infra-ollama-") && name.endsWith(".json");
                    })
                    .forEach(p -> {
                        String name = p.getFileName().toString();
                        String pidStr = name.substring(name.lastIndexOf("-") + 1, name.lastIndexOf('.'));
                        try {
                            pids.put(Long.valueOf(pidStr), p);
                        } catch (NumberFormatException e) {
                            // ignore
                        }
                    });
        }
        return pids;
    }

    private String readBaseUrlFromPidFile(Path pidFile) throws Exception {
        String json = Files.readString(pidFile);
        JsonObject jo = (JsonObject) Jsoner.deserialize(json);
        return jo.getString("baseUrl");
    }

    // ---- URL helpers ----

    static boolean isAzureOpenAiEndpoint(String endpoint) {
        if (endpoint == null || endpoint.isBlank()) {
            return false;
        }
        return endpoint.contains(".openai.azure.com") || endpoint.contains("/openai/deployments/");
    }

    static String stripTrailingSlash(String endpoint) {
        if (endpoint == null || endpoint.isEmpty()) {
            return endpoint;
        }
        return endpoint.endsWith("/") ? endpoint.substring(0, endpoint.length() - 1) : endpoint;
    }

    String azureResourceBase(String endpoint) {
        String u = stripTrailingSlash(endpoint);
        int openAiPath = u.indexOf("/openai");
        if (openAiPath > 0) {
            return u.substring(0, openAiPath);
        }
        return u;
    }

    String resolveAzureApiVersion() {
        String fromEnv = System.getenv("AZURE_OPENAI_API_VERSION");
        if (fromEnv != null && !fromEnv.isBlank()) {
            return fromEnv;
        }
        return azureApiVersion != null ? azureApiVersion : DEFAULT_AZURE_API_VERSION;
    }

    String appendAzureApiVersionQuery(String url) {
        if (url.contains("api-version=")) {
            return url;
        }
        return url + (url.contains("?") ? "&" : "?") + "api-version=" + resolveAzureApiVersion();
    }

    /**
     * Deployment name embedded in Azure chat URLs. Prefer the configured model (usually set by
     * {@link #resolveAzureOpenAiModel()}), then {@code AZURE_OPENAI_DEPLOYMENT_NAME}, then a generic fallback.
     */
    String resolveAzureDeploymentNameForChatUrl() {
        return resolveAzureDeploymentNameForChatUrl(model, System.getenv("AZURE_OPENAI_DEPLOYMENT_NAME"));
    }

    static String resolveAzureDeploymentNameForChatUrl(String configuredModel, String deploymentFromEnv) {
        if (configuredModel != null && !configuredModel.isBlank()) {
            return configuredModel;
        }
        if (deploymentFromEnv != null && !deploymentFromEnv.isBlank()) {
            return deploymentFromEnv;
        }
        return DEFAULT_AZURE_DEPLOYMENT_FALLBACK;
    }

    String normalizeAzureOpenAiChatUrl(String endpoint) {
        String u = stripTrailingSlash(endpoint);
        if (u.contains("/openai/deployments/") && u.contains("/chat/completions")) {
            return appendAzureApiVersionQuery(u);
        }
        String deployment = resolveAzureDeploymentNameForChatUrl();
        String base = azureResourceBase(u);
        return appendAzureApiVersionQuery(
                base + "/openai/deployments/" + deployment + "/chat/completions");
    }

    void applyOpenAiAuthorization(HttpRequest.Builder builder, String authKey) {
        if (authKey == null || authKey.isBlank()) {
            return;
        }
        if (apiType == ApiType.openai && openAiAuthMode == OpenAiAuthMode.api_key) {
            builder.header("api-key", authKey);
        } else {
            builder.header("Authorization", "Bearer " + authKey);
        }
    }

    String normalizeOpenAiUrl(String endpoint) {
        String u = stripTrailingSlash(endpoint);
        if (isAzureOpenAiEndpoint(u)) {
            return normalizeAzureOpenAiChatUrl(u);
        }
        if (apiType == ApiType.watsonx) {
            return normalizeWatsonxChatUrl(u);
        }
        if (!u.endsWith("/v1/chat/completions")) {
            u = u.endsWith("/v1") ? u : u + "/v1";
            u = u + "/chat/completions";
        }
        return u;
    }

    // ---- watsonx URL helpers ----

    static final String WATSONX_GATEWAY_CHAT_PATH = "/ml/gateway/v1/chat/completions";
    static final String WATSONX_GATEWAY_MODELS_PATH = "/ml/gateway/v1/models";

    String normalizeWatsonxChatUrl(String endpoint) {
        String u = stripTrailingSlash(endpoint);
        if (u.endsWith(WATSONX_GATEWAY_CHAT_PATH)) {
            return u;
        }
        // Strip any partial gateway path so we can rebuild from the base
        int gatewayIdx = u.indexOf("/ml/gateway");
        if (gatewayIdx > 0) {
            u = u.substring(0, gatewayIdx);
        }
        return u + WATSONX_GATEWAY_CHAT_PATH;
    }

    String normalizeWatsonxModelsUrl(String endpoint) {
        String u = stripTrailingSlash(endpoint);
        if (u.endsWith(WATSONX_GATEWAY_MODELS_PATH)) {
            return u;
        }
        int gatewayIdx = u.indexOf("/ml/gateway");
        if (gatewayIdx > 0) {
            u = u.substring(0, gatewayIdx);
        }
        return u + WATSONX_GATEWAY_MODELS_PATH;
    }

    // ---- Error handling ----

    private void handleErrorStatus(int statusCode, String body) {
        printer.printErr("LLM returned status: " + statusCode);
        switch (statusCode) {
            case 401 -> printer.printDiagnostic("Authentication failed. Check your API key.");
            case 404 -> {
                if (isVertexAi()) {
                    printer.printDiagnostic("Model not found. Check that the model identifier is valid for Vertex AI.");
                } else {
                    printer.printDiagnostic("Endpoint not found.");
                }
            }
            case 429 -> printer.printDiagnostic("Rate limit exceeded.");
            default -> {
            }
        }
        if (body != null && !body.isBlank()) {
            String errorMessage = extractErrorMessage(body);
            if (errorMessage != null) {
                printer.printDiagnostic(errorMessage);
            }
        }
    }

    static String extractErrorMessage(String body) {
        String trimmed = body.strip();
        if (trimmed.startsWith("{")) {
            try {
                JsonObject json = (JsonObject) Jsoner.deserialize(trimmed);
                Object error = json.get("error");
                if (error instanceof JsonObject) {
                    String message = ((JsonObject) error).getString("message");
                    if (message != null && !message.isBlank()) {
                        return message;
                    }
                } else if (error instanceof String && !((String) error).isBlank()) {
                    return (String) error;
                }
                return trimmed;
            } catch (Exception e) {
                return trimmed;
            }
        }
        // Non-JSON response (e.g., HTML error page) — don't dump it
        return null;
    }

    // ---- OpenAI message helpers ----

    static JsonObject createOpenAiMessage(String role, String content) {
        JsonObject msg = new JsonObject();
        msg.put("role", role);
        msg.put("content", content);
        return msg;
    }

    private static String truncateVerbose(String s) {
        if (s == null) {
            return "null";
        }
        return s.length() > 500 ? s.substring(0, 500) + "... (" + s.length() + " chars)" : s;
    }
}
