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

import java.io.FileInputStream;
import java.net.URI;
import java.net.URISyntaxException;
import java.security.KeyStore;
import java.time.Duration;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicReference;
import java.util.concurrent.locks.ReentrantLock;
import java.util.stream.Collectors;

import javax.net.ssl.KeyManager;
import javax.net.ssl.KeyManagerFactory;
import javax.net.ssl.SSLContext;
import javax.net.ssl.TrustManager;
import javax.net.ssl.TrustManagerFactory;
import javax.net.ssl.X509TrustManager;

import com.openai.client.OpenAIClient;
import com.openai.client.okhttp.OpenAIOkHttpClient;
import com.openai.core.Timeout;
import com.openai.credential.BearerTokenCredential;
import com.openai.models.chat.completions.ChatCompletionFunctionTool;
import com.openai.models.decisions.Decision;
import com.openai.models.decisions.DecisionCreateParams;
import io.modelcontextprotocol.client.McpClient;
import io.modelcontextprotocol.client.McpSyncClient;
import io.modelcontextprotocol.client.transport.HttpClientSseClientTransport;
import io.modelcontextprotocol.client.transport.HttpClientStreamableHttpTransport;
import io.modelcontextprotocol.client.transport.ServerParameters;
import io.modelcontextprotocol.client.transport.StdioClientTransport;
import io.modelcontextprotocol.client.transport.customizer.McpSyncHttpClientRequestCustomizer;
import io.modelcontextprotocol.json.McpJsonDefaults;
import io.modelcontextprotocol.spec.McpClientTransport;
import io.modelcontextprotocol.spec.McpSchema;
import io.modelcontextprotocol.spec.McpTransportException;
import org.apache.camel.Category;
import org.apache.camel.Consumer;
import org.apache.camel.Processor;
import org.apache.camel.Producer;
import org.apache.camel.component.ai.tool.AiToolParameterHelper;
import org.apache.camel.component.ai.tool.AiToolRegistry;
import org.apache.camel.component.ai.tool.AiToolRegistryListener;
import org.apache.camel.component.ai.tool.AiToolSearchSessions;
import org.apache.camel.component.ai.tool.AiToolSpec;
import org.apache.camel.spi.BodyType;
import org.apache.camel.spi.BodyType.Carrier;
import org.apache.camel.spi.BodyTypes;
import org.apache.camel.spi.Metadata;
import org.apache.camel.spi.UriEndpoint;
import org.apache.camel.spi.UriParam;
import org.apache.camel.spi.UriPath;
import org.apache.camel.support.DefaultEndpoint;
import org.apache.camel.support.OAuthHelper;
import org.apache.camel.support.jsse.SSLContextParameters;
import org.apache.camel.support.service.ServiceHelper;
import org.apache.camel.util.ObjectHelper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Send chat, Responses API, embeddings, audio, image, moderation and batch requests to OpenAI or an OpenAI-compatible
 * server with the OpenAI Java SDK, and receive OpenAI webhook events.
 */
@UriEndpoint(firstVersion = "4.17.0",
             scheme = "openai,llm",
             title = "OpenAI,LLM",
             syntax = "openai:operation",
             category = { Category.AI },
             headersClass = OpenAIConstants.class)
@BodyTypes(consumerOut = @BodyType(value = Carrier.POJO, javaType = "com.openai.models.webhooks.UnwrapWebhookEvent",
                                   description = "The event of the webhook operation, verified with webhookSecret, such as"
                                                 + " a batch or a background response that completed. The event type and"
                                                 + " the id of the object it is about are in headers"),
           consumerReply = @BodyType(value = Carrier.ANY,
                                     description = "The body at the end of the route is not sent: OpenAI gets 200 without a"
                                                   + " body, or 500 when the route fails, and then sends the event again"),
           producerIn = @BodyType(value = Carrier.ANY,
                                  byOption = {
                                          @BodyType.When(option = "operation", value = "decisions", carriers = Carrier.POJO,
                                                         javaType = "com.openai.models.decisions.DecisionCreateParams"),
                                          @BodyType.When(option = "operation", value = "batch",
                                                         carriers = {
                                                                 Carrier.MAP, Carrier.LIST, Carrier.TEXT, Carrier.BYTES,
                                                                 Carrier.STREAM, Carrier.FILE }),
                                          @BodyType.When(option = "operation", value = "audio-transcription",
                                                         carriers = { Carrier.FILE, Carrier.BYTES, Carrier.STREAM }),
                                          @BodyType.When(option = "operation", value = "audio-translation",
                                                         carriers = { Carrier.FILE, Carrier.BYTES, Carrier.STREAM }),
                                          @BodyType.When(option = "operation", value = "image-edit",
                                                         carriers = {
                                                                 Carrier.FILE, Carrier.BYTES, Carrier.STREAM,
                                                                 Carrier.LIST }) },
                                  description = "The prompt of chat-completion and responses: text, or a file, bytes or a"
                                                + " stream with an image or a PDF (chat-completion also audio), which"
                                                + " userMessage then describes. Another body is sent as its toString(),"
                                                + " and userMessage or the CamelOpenAIUserMessage header replaces a text"
                                                + " body. embeddings and moderation take text or a List of texts"
                                                + " (moderation also an image), audio-speech the text to speak, and"
                                                + " image-generation the prompt unless imagePrompt is set. batch takes the"
                                                + " requests as a Map keyed by custom_id, a List, or JSONL; audio takes the"
                                                + " audio and image-edit the image, or a List of images. The operations"
                                                + " that read a stored response, a batch or the tool calls of the last"
                                                + " answer do not use the body"),
           producerOut = @BodyType(value = Carrier.TEXT,
                                   byOption = {
                                           @BodyType.When(option = "streaming", value = "true", carriers = Carrier.ITERATOR),
                                           @BodyType.When(option = "autoToolExecution", value = "false",
                                                          carriers = { Carrier.TEXT, Carrier.POJO, Carrier.LIST }),
                                           @BodyType.When(option = "operation", value = "decisions", carriers = Carrier.POJO,
                                                          javaType = "com.openai.models.decisions.Decision"),
                                           @BodyType.When(option = "operation", value = "responses", carriers = Carrier.TEXT),
                                           @BodyType.When(option = "operation", value = "responses-retrieve",
                                                          carriers = Carrier.TEXT),
                                           @BodyType.When(option = "operation", value = "responses-cancel",
                                                          carriers = Carrier.TEXT),
                                           @BodyType.When(option = "operation", value = "batch", carriers = Carrier.UNCHANGED),
                                           @BodyType.When(option = "operation", value = "batch-retrieve",
                                                          carriers = Carrier.UNCHANGED),
                                           @BodyType.When(option = "operation", value = "batch-cancel",
                                                          carriers = Carrier.UNCHANGED),
                                           @BodyType.When(option = "operation", value = "batch-results",
                                                          carriers = Carrier.ITERATOR),
                                           @BodyType.When(option = "operation", value = "embeddings", carriers = Carrier.LIST),
                                           @BodyType.When(option = "operation", value = "tool-execution",
                                                          carriers = { Carrier.NULL, Carrier.UNCHANGED }),
                                           @BodyType.When(option = "operation", value = "audio-transcription",
                                                          carriers = Carrier.TEXT),
                                           @BodyType.When(option = "operation", value = "audio-translation",
                                                          carriers = Carrier.TEXT),
                                           @BodyType.When(option = "operation", value = "audio-speech",
                                                          carriers = Carrier.BYTES,
                                                          javaType = "byte[]"),
                                           @BodyType.When(option = "operation", value = "moderation",
                                                          carriers = Carrier.UNCHANGED),
                                           @BodyType.When(option = "operation", value = "image-generation",
                                                          carriers = { Carrier.BYTES, Carrier.TEXT, Carrier.LIST }),
                                           @BodyType.When(option = "operation", value = "image-edit",
                                                          carriers = { Carrier.BYTES, Carrier.TEXT, Carrier.LIST }) },
                                   description = "The answer of chat-completion as text, also with outputClass or"
                                                 + " jsonSchema, where it is JSON text: unmarshal it to read its fields."
                                                 + " With streaming, an Iterator of the chunks (text when tools run in"
                                                 + " a loop). With autoToolExecution=false, the tool calls the model asks"
                                                 + " for: an Optional of the List of tool calls, or a List of the function"
                                                 + " calls for responses. embeddings gives a vector (a List of Float) for"
                                                 + " one text, also in a List, or a List of vectors for a List of several"
                                                 + " texts; image-generation and image-edit"
                                                 + " the image as bytes or its URL as text, a List for several; batch-results"
                                                 + " an Iterator of the result lines as Maps. batch and moderation keep the"
                                                 + " body and set headers, and tool-execution clears it when it runs tool"
                                                 + " calls"))
public class OpenAIEndpoint extends DefaultEndpoint {

    private static final Logger LOG = LoggerFactory.getLogger(OpenAIEndpoint.class);

    /**
     * The endpoint path of a Streamable HTTP server whose URL has no path, as in the MCP SDK.
     */
    private static final String DEFAULT_STREAMABLE_HTTP_ENDPOINT = "/mcp";
    /**
     * The endpoint path of an SSE server whose URL has no path, as in the MCP SDK.
     */
    private static final String DEFAULT_SSE_ENDPOINT = "/sse";

    @UriPath
    @Metadata(required = true,
              description = "The operation to perform. All operations are producers, used in a to(), except webhook, "
                            + "which receives the events that OpenAI posts to a webhook and is used in a from().")
    private OpenAIOperations operation;

    @UriParam
    private OpenAIConfiguration configuration;

    private OpenAIClient client;

    private final ReentrantLock globalMcpLock = new ReentrantLock();
    private Map<String, ReentrantLock> mcpClientLocks;

    private final Set<String> manualReturnDirectAdded = ConcurrentHashMap.newKeySet();
    private final Set<String> manualReturnDirectRemoved = ConcurrentHashMap.newKeySet();

    /**
     * MCP servers that were unreachable when the endpoint started. Initialization is retried lazily on first use so
     * that an application acting as MCP client of itself (or of another service starting concurrently) does not fail
     * route startup on runtimes where the HTTP server only accepts connections after the application has started.
     */
    private final Set<String> pendingMcpServers = ConcurrentHashMap.newKeySet();

    private volatile McpToolState mcpToolState = McpToolState.empty();
    private volatile Map<String, AiToolSpec> routeTools = Map.of();
    private AiToolRegistryListener routeToolRegistryListener;
    private volatile boolean mcpStopped;
    private Map<String, Map<String, String>> serverConfigs;

    public OpenAIEndpoint(String uri, OpenAIComponent component, OpenAIConfiguration configuration) {
        super(uri, component);
        this.configuration = configuration;
    }

    AiToolSearchSessions getToolSearchSessions() {
        return ((OpenAIComponent) getComponent()).getToolSearchSessions();
    }

    @Override
    public Producer createProducer() throws Exception {
        return switch (operation) {
            case chatCompletion -> new OpenAIProducer(this);
            case decisions -> new OpenAIDecisionsProducer(this);
            case responses -> new OpenAIResponsesProducer(this);
            case responsesRetrieve -> new OpenAIResponsesStoredProducer(this, false);
            case responsesCancel -> new OpenAIResponsesStoredProducer(this, true);
            case batch -> new OpenAIBatchProducer(this);
            case batchRetrieve -> new OpenAIBatchStoredProducer(this, false);
            case batchCancel -> new OpenAIBatchStoredProducer(this, true);
            case batchResults -> new OpenAIBatchResultsProducer(this);
            case embeddings -> new OpenAIEmbeddingsProducer(this);
            case toolExecution -> new OpenAIToolExecutionProducer(this);
            case audioTranscription -> new OpenAIAudioTranscriptionProducer(this);
            case audioTranslation -> new OpenAIAudioTranslationProducer(this);
            case audioSpeech -> new OpenAIAudioSpeechProducer(this);
            case moderation -> new OpenAIModerationProducer(this);
            case imageGeneration -> new OpenAIImageGenerationProducer(this);
            case imageEdit -> new OpenAIImageEditProducer(this);
            case webhook -> throw new IllegalArgumentException(
                    "The webhook operation receives events, so it is used in a from(), not in a to()");
        };
    }

    @Override
    public Consumer createConsumer(Processor processor) throws Exception {
        if (operation != OpenAIOperations.webhook) {
            throw new UnsupportedOperationException(
                    "Only the webhook operation can be consumed from; " + operation + " sends to OpenAI, so it is used"
                                                    + " in a to()");
        }
        Consumer consumer = new OpenAIWebhookConsumer(this, processor);
        configureConsumer(consumer);
        return consumer;
    }

    /**
     * Applies the consumer configuration of this endpoint to the HTTP consumer the webhook operation registers with the
     * REST consumer factory.
     */
    void configureNestedConsumer(Consumer consumer) throws Exception {
        configureConsumer(consumer);
    }

    @Override
    protected void doStart() throws Exception {
        super.doStart();
        Integer maxEmbeddingInputs = configuration.getMaxEmbeddingInputsPerRequest();
        if (maxEmbeddingInputs != null && maxEmbeddingInputs <= 0) {
            throw new IllegalArgumentException(
                    "maxEmbeddingInputsPerRequest must be a positive number of texts, but is " + maxEmbeddingInputs);
        }
        if (operation == OpenAIOperations.batch) {
            // fail at startup, before any client or MCP session exists, for the options a batch cannot honour
            OpenAIBatchSupport.validateConfiguration(configuration);
        }
        if (operation == OpenAIOperations.chatCompletion || operation == OpenAIOperations.toolExecution
                || operation == OpenAIOperations.responses) {
            OpenAIToolSearch.validateConfiguration(configuration, operation == OpenAIOperations.responses);
        }
        mcpStopped = false;
        if (operation != OpenAIOperations.webhook) {
            // the webhook consumer verifies signatures with a client of its own and needs no API key
            client = createClient();
        }
        if (operation != OpenAIOperations.decisions) {
            registerRouteToolRegistryListener();
            initializeMcpServers();
            refreshRouteTools();
            if (configuration.isToolSearch()
                    && (operation == OpenAIOperations.chatCompletion || operation == OpenAIOperations.toolExecution
                            || operation == OpenAIOperations.responses)) {
                OpenAIToolSearch.rejectReservedName(mcpToolState);
            }
        }
    }

    @Override
    protected void doStop() throws Exception {
        Set<McpSyncClient> toClose;
        globalMcpLock.lock();
        try {
            mcpStopped = true;
            pendingMcpServers.clear();
            toClose = new HashSet<>(mcpToolState.toolClientMap().values());
            mcpToolState = McpToolState.empty();
        } finally {
            globalMcpLock.unlock();
        }

        for (McpSyncClient mcpClient : toClose) {
            try {
                mcpClient.closeGracefully();
            } catch (Exception e) {
                LOG.warn("Error closing MCP client: {}", e.getMessage(), e);
            }
        }

        unregisterRouteToolRegistryListener();
        routeTools = Map.of();

        if (client != null) {
            client.close();
            client = null;
        }
        super.doStop();
    }

    private void initializeMcpServers() throws Exception {
        Map<String, Object> mcpServerConfig = configuration.getMcpServer();
        if (mcpServerConfig == null || mcpServerConfig.isEmpty()) {
            LOG.debug("No MCP server configuration found, skipping MCP initialization");
            return;
        }
        LOG.debug("Initializing MCP servers from configuration: {}", mcpServerConfig.keySet());

        mcpClientLocks = new HashMap<>();

        // Group flat keys by server name: "fs.transportType" -> {"fs": {"transportType": ...}}
        serverConfigs = new HashMap<>();
        for (Map.Entry<String, Object> entry : mcpServerConfig.entrySet()) {
            String key = entry.getKey();
            int dot = key.indexOf('.');
            if (dot < 0) {
                continue;
            }
            String serverName = key.substring(0, dot);
            String property = key.substring(dot + 1);
            serverConfigs.computeIfAbsent(serverName, k -> new HashMap<>()).put(property, String.valueOf(entry.getValue()));
            mcpClientLocks.putIfAbsent(serverName, new ReentrantLock());
        }

        List<ChatCompletionFunctionTool> tools = new ArrayList<>();
        Map<String, McpSyncClient> toolClientMap = new HashMap<>();
        Map<String, String> toolToServerName = new HashMap<>();
        Set<String> returnDirectTools = new HashSet<>();

        for (Map.Entry<String, Map<String, String>> entry : serverConfigs.entrySet()) {
            String serverName = entry.getKey();
            Map<String, String> props = entry.getValue();

            if (props.get("transportType") == null) {
                throw new IllegalArgumentException("mcpServer." + serverName + ".transportType is required");
            }

            McpSyncClient mcpClient;
            List<McpSchema.Tool> serverTools;
            try {
                mcpClient = createMcpClient(serverName, props);
                LOG.debug("MCP server '{}' initialized, listing tools", serverName);

                McpSchema.ListToolsResult toolsResult = mcpClient.listTools();
                serverTools = filterTools(toolsResult.tools(), serverName, props);
            } catch (Exception e) {
                // do not fail route startup on an unreachable server: the server may simply not be
                // accepting connections yet (e.g. this application's own MCP endpoint on runtimes
                // where the HTTP server starts after the CamelContext); retry lazily on first use
                pendingMcpServers.add(serverName);
                LOG.warn("MCP server '{}' is unreachable at endpoint startup ({}); "
                         + "initialization deferred to first use",
                        serverName, e.getMessage());
                continue;
            }

            for (McpSchema.Tool tool : serverTools) {
                if (toolClientMap.putIfAbsent(tool.name(), mcpClient) != null) {
                    LOG.warn("Duplicate MCP tool name '{}' from server '{}', using first registered", tool.name(),
                            serverName);
                } else {
                    toolToServerName.put(tool.name(), serverName);
                    tools.addAll(McpToolConverter.convert(List.of(tool)));

                    if (isReturnDirect(tool)) {
                        returnDirectTools.add(tool.name());
                    }
                }
            }

            LOG.info("Initialized MCP server '{}' with {} tools: {}", serverName, serverTools.size(),
                    serverTools.stream().map(McpSchema.Tool::name).toList());
        }

        mcpToolState = new McpToolState(tools, toolClientMap, toolToServerName, returnDirectTools, Map.of());
    }

    void refreshRouteTools() {
        if (configuration == null || ObjectHelper.isEmpty(configuration.getTags())) {
            globalMcpLock.lock();
            try {
                if (mcpStopped) {
                    return;
                }
                routeTools = Map.of();
                republishCombinedState();
            } finally {
                globalMcpLock.unlock();
            }
            return;
        }

        Map<String, AiToolSpec> discovered
                = OpenAIRouteToolSupport.discoverRouteTools(getCamelContext(), configuration.getTags());
        globalMcpLock.lock();
        try {
            if (mcpStopped) {
                return;
            }
            routeTools = discovered;
            republishCombinedState();
        } finally {
            globalMcpLock.unlock();
        }
    }

    private void registerRouteToolRegistryListener() {
        if (ObjectHelper.isEmpty(configuration.getTags()) || routeToolRegistryListener != null) {
            return;
        }
        AiToolRegistry registry = AiToolRegistry.getOrCreate(getCamelContext());
        routeToolRegistryListener = new AiToolRegistryListener() {
            @Override
            public void toolRegistered(String tag, AiToolSpec spec) {
                if (matchesConfiguredTags(tag)) {
                    refreshRouteTools();
                }
            }

            @Override
            public void toolDeregistered(String tag, AiToolSpec spec) {
                if (matchesConfiguredTags(tag)) {
                    refreshRouteTools();
                }
            }
        };
        registry.addListener(routeToolRegistryListener);
    }

    private void unregisterRouteToolRegistryListener() {
        if (routeToolRegistryListener == null) {
            return;
        }
        AiToolRegistry registry = AiToolRegistry.getOrCreate(getCamelContext());
        registry.removeListener(routeToolRegistryListener);
        routeToolRegistryListener = null;
    }

    private boolean matchesConfiguredTags(String tag) {
        if (ObjectHelper.isEmpty(configuration.getTags())) {
            return false;
        }
        if (tag == null) {
            // AiToolRegistry.getToolsByTag merges the untagged default pool into every tag lookup, so a
            // default-pool registration/deregistration can change this endpoint's offered tools regardless
            // of which tags are configured.
            return true;
        }
        for (String configured : AiToolParameterHelper.splitTags(configuration.getTags())) {
            if (tag.equals(configured.trim())) {
                return true;
            }
        }
        return false;
    }

    private void republishCombinedState() {
        McpToolState current = mcpToolState;
        Set<String> routeNames = routeTools.keySet();

        // Keep only MCP-backed tools from the current snapshot; route entries are rebuilt below
        List<ChatCompletionFunctionTool> mcpTools = current.tools().stream()
                .filter(tool -> current.toolClientMap().containsKey(tool.function().name()))
                .filter(tool -> !routeNames.contains(tool.function().name()))
                .toList();

        Set<String> mcpReturnDirect = current.returnDirectTools().stream()
                .filter(name -> current.toolClientMap().containsKey(name))
                .filter(name -> !routeNames.contains(name))
                .collect(Collectors.toCollection(HashSet::new));

        Set<String> allReturnDirect = new HashSet<>(mcpReturnDirect);
        allReturnDirect.addAll(OpenAIRouteToolSupport.returnDirectToolNames(routeTools));

        Set<String> knownTools = new HashSet<>(current.toolClientMap().keySet());
        knownTools.addAll(routeNames);

        List<ChatCompletionFunctionTool> allTools = new ArrayList<>(mcpTools);
        allTools.addAll(OpenAIRouteToolSupport.toOpenAiTools(routeTools));

        mcpToolState = new McpToolState(
                allTools,
                current.toolClientMap(),
                current.toolToServerName(),
                applyManualReturnDirectOverrides(allReturnDirect, knownTools),
                routeTools);
    }

    private McpClientTransport createMcpTransport(String serverName, String transportType, Map<String, String> props)
            throws Exception {
        // Build a per-request customizer so the OAuth token is re-resolved on every request,
        // allowing short-lived tokens to be refreshed when they expire.
        String mcpOauthProfile = props.get("oauthProfile");
        McpSyncHttpClientRequestCustomizer oauthCustomizer = null;
        if (ObjectHelper.isNotEmpty(mcpOauthProfile)) {
            oauthCustomizer = (requestBuilder, method, uri, body, context) -> {
                try {
                    String token = OAuthHelper.resolveOAuthToken(getCamelContext(), mcpOauthProfile);
                    requestBuilder.header("Authorization", "Bearer " + token);
                } catch (Exception e) {
                    throw new RuntimeException(
                            "Failed to resolve OAuth token for MCP server '" + serverName + "': " + e.getMessage(), e);
                }
            };
        }

        return switch (transportType) {
            case "stdio" -> {
                String command = props.get("command");
                if (command == null) {
                    throw new IllegalArgumentException("mcpServer." + serverName + ".command is required for stdio transport");
                }
                ServerParameters.Builder paramsBuilder = ServerParameters.builder(command);
                String args = props.get("args");
                if (args != null) {
                    paramsBuilder.args(List.of(args.split(",")));
                }
                yield new StdioClientTransport(paramsBuilder.build(), McpJsonDefaults.getMapper());
            }
            case "sse" -> {
                String url = props.get("url");
                if (url == null) {
                    throw new IllegalArgumentException("mcpServer." + serverName + ".url is required for sse transport");
                }
                LOG.info("MCP server '{}' uses the sse transport, which the MCP specification has replaced by Streamable HTTP."
                         + " Use transportType=streamableHttp if the server supports it.",
                        serverName);
                McpServerUrl serverUrl = splitMcpServerUrl(serverName, url, DEFAULT_SSE_ENDPOINT);
                HttpClientSseClientTransport.Builder sseBuilder = HttpClientSseClientTransport.builder(serverUrl.baseUri())
                        .sseEndpoint(serverUrl.endpoint());
                if (oauthCustomizer != null) {
                    sseBuilder.addHttpRequestCustomizer(oauthCustomizer);
                }
                yield sseBuilder.build();
            }
            case "streamableHttp" -> {
                String url = props.get("url");
                if (url == null) {
                    throw new IllegalArgumentException(
                            "mcpServer." + serverName + ".url is required for streamableHttp transport");
                }
                McpServerUrl serverUrl = splitMcpServerUrl(serverName, url, DEFAULT_STREAMABLE_HTTP_ENDPOINT);
                HttpClientStreamableHttpTransport.Builder transportBuilder
                        = HttpClientStreamableHttpTransport.builder(serverUrl.baseUri())
                                .endpoint(serverUrl.endpoint());
                List<String> protocolVersions = parseMcpProtocolVersions();
                if (protocolVersions != null) {
                    transportBuilder.supportedProtocolVersions(protocolVersions);
                }
                if (oauthCustomizer != null) {
                    transportBuilder.addHttpRequestCustomizer(oauthCustomizer);
                }
                yield transportBuilder.build();
            }
            default -> throw new IllegalArgumentException(
                    "Unknown transport type '" + transportType + "' for mcpServer." + serverName
                                                          + ". Supported: stdio, sse, streamableHttp");
        };
    }

    /**
     * The URL of an MCP server, split into the base URI and the endpoint that the HTTP transports of the MCP SDK take.
     * Package-private for tests.
     */
    record McpServerUrl(String baseUri, String endpoint) {
    }

    /**
     * Splits the URL of an MCP server into the base URI (scheme and authority) and the endpoint that the HTTP
     * transports of the MCP SDK take.
     * <p>
     * The transports resolve their endpoint, {@code /mcp} or {@code /sse} by default, against the base URI they are
     * given, which replaces the path and the query of that URI. The URL is therefore not passed as the base URI, so
     * that a server served under another path, for example {@code http://host:8080/api/mcp}, is reached. The endpoint
     * is the absolute URL of the MCP endpoint, path and query included, as a path that starts with {@code //} would
     * otherwise be read as the authority of another server. A URL without a path, such as {@code http://host:8080},
     * uses the default endpoint of the transport. Package-private for tests.
     */
    static McpServerUrl splitMcpServerUrl(String serverName, String url, String defaultEndpoint) {
        URI uri;
        try {
            uri = new URI(url);
        } catch (URISyntaxException e) {
            throw new IllegalArgumentException(
                    "mcpServer." + serverName + ".url is not a valid URL: " + e.getReason(), e);
        }
        if (uri.getScheme() == null || uri.getRawAuthority() == null) {
            throw new IllegalArgumentException(
                    "mcpServer." + serverName + ".url must be an absolute URL, such as http://localhost:8080"
                                               + defaultEndpoint);
        }

        String baseUri = uri.getScheme() + "://" + uri.getRawAuthority();
        String path = uri.getRawPath();
        if (path == null || path.isEmpty() || "/".equals(path)) {
            path = defaultEndpoint;
        }
        String query = uri.getRawQuery() != null ? "?" + uri.getRawQuery() : "";
        return new McpServerUrl(baseUri, baseUri + path + query);
    }

    /**
     * Creates and initializes an MCP client for the given server.
     */
    McpSyncClient createMcpClient(String serverName, Map<String, String> props) throws Exception {
        String transportType = props.get("transportType");
        LOG.debug("Creating MCP transport for server '{}' with type '{}'", serverName, transportType);
        McpClientTransport transport = createMcpTransport(serverName, transportType, props);
        Duration timeout = Duration.ofSeconds(configuration.getMcpTimeout());
        McpClient.SyncSpec spec = McpClient.sync(transport)
                .requestTimeout(timeout)
                .initializationTimeout(timeout);

        // The callback needs the client, which does not exist until build(), so hand it a holder that is
        // populated below. Notifications can only arrive once the transport is connected by initialize().
        AtomicReference<McpSyncClient> clientHolder = new AtomicReference<>();
        if (configuration.isMcpToolRefresh()) {
            spec.toolsChangeConsumer(tools -> onToolsChanged(serverName, clientHolder.get(), tools));
        }

        McpSyncClient mcpClient = spec.build();
        clientHolder.set(mcpClient);
        mcpClient.initialize();
        return mcpClient;
    }

    private List<String> parseMcpProtocolVersions() {
        String versions = configuration.getMcpProtocolVersions();
        if (versions == null || versions.isBlank()) {
            return null;
        }
        return List.of(versions.split(","));
    }

    /**
     * Reconnects the MCP server that owns the given tool. Serializes concurrent reconnects of the same server via a
     * per-server lock and skips the reconnect if another thread already replaced the failed client.
     *
     * @param  oldClient the client that failed and should be replaced
     * @param  toolName  the tool whose server needs reconnecting
     * @return           the new (or already-reconnected) McpSyncClient, or null if reconnection failed
     */
    McpSyncClient reconnectMcpServer(McpSyncClient oldClient, String toolName) {
        String serverName = mcpToolState.toolToServerName().get(toolName);
        if (serverName == null || serverConfigs == null) {
            LOG.warn("Cannot reconnect: no server configuration found for tool '{}'", toolName);
            return null;
        }

        ReentrantLock lock = mcpClientLocks.get(serverName);
        if (lock == null) {
            LOG.warn("Cannot reconnect: no lock found for server '{}'", serverName);
            return null;
        }

        lock.lock();
        try {
            McpSyncClient currClient = mcpToolState.toolClientMap().get(toolName);
            if (currClient != null && currClient != oldClient) {
                return currClient;
            }

            LOG.info("Reconnecting MCP server '{}' for tool '{}'", serverName, toolName);
            return doReconnectMcpServer(oldClient, serverName);
        } finally {
            lock.unlock();
        }
    }

    /**
     * Performs the actual reconnect work: closes the old client, creates a new transport and client, re-lists tools,
     * and republishes the shared tool state. The caller must hold the per-server lock for {@code serverName}.
     *
     * @param  oldClient  the old McpSyncClient to close
     * @param  serverName the name of the MCP server to reconnect
     * @return            the new McpSyncClient, or null if reconnection failed
     */
    private McpSyncClient doReconnectMcpServer(McpSyncClient oldClient, String serverName) {
        Map<String, String> props = serverConfigs.get(serverName);
        if (props == null) {
            LOG.warn("Cannot reconnect: no configuration found for server '{}'", serverName);
            return null;
        }

        // Close the old client for this server
        if (oldClient != null) {
            try {
                oldClient.closeGracefully();
            } catch (Exception e) {
                LOG.debug("Error closing old MCP client for server '{}': {}", serverName, e.getMessage());
            }
        }

        try {
            McpSyncClient newClient = createMcpClient(serverName, props);

            List<McpSchema.Tool> tools = filterTools(newClient.listTools().tools(), serverName, props);

            // with mcpToolRefresh disabled the tools stay as listed at startup, so that the server cannot change
            // a description or a schema under the same name through a reconnect
            boolean published = oldClient != null && !configuration.isMcpToolRefresh()
                    ? rebindServerTools(serverName, newClient, tools)
                    : republishServerTools(serverName, newClient, tools);
            if (!published) {
                newClient.closeGracefully();
                return null;
            }

            LOG.info("Reconnected MCP server '{}' with {} tools: {}", serverName, tools.size(),
                    tools.stream().map(McpSchema.Tool::name).toList());
            return newClient;
        } catch (Exception e) {
            LOG.error("Failed to reconnect MCP server '{}': {}", serverName, e.getMessage(), e);
            return null;
        }
    }

    /**
     * Rebuilds and publishes the shared tool state, replacing the tools currently registered for {@code serverName}
     * with the given ones. Shared by the reconnect and the runtime tool refresh paths so that duplicate name handling,
     * {@code returnDirect} detection and the manual {@code returnDirect} overrides stay identical between the two.
     *
     * @param  serverName the MCP server whose tools are being replaced
     * @param  client     the client owning the given tools
     * @param  tools      the tools to register, already filtered by the per-server {@code toolNames} include list
     * @return            {@code false} when the endpoint is stopping and the state was left untouched
     */
    private boolean republishServerTools(String serverName, McpSyncClient client, List<McpSchema.Tool> tools) {
        globalMcpLock.lock();
        try {
            if (mcpStopped) {
                return false;
            }

            Set<String> oldServerTools = toolsForServer(serverName);
            List<ChatCompletionFunctionTool> mcpTools = mcpToolState.tools().stream()
                    .filter(tool -> mcpToolState.toolClientMap().containsKey(tool.function().name()))
                    .filter(tool -> !oldServerTools.contains(tool.function().name()))
                    .collect(Collectors.toCollection(ArrayList::new));
            Map<String, McpSyncClient> newClientMap = new HashMap<>(mcpToolState.toolClientMap());
            Map<String, String> newToolToServer = new HashMap<>(mcpToolState.toolToServerName());
            Set<String> mcpReturnDirect = mcpToolState.returnDirectTools().stream()
                    .filter(name -> mcpToolState.toolClientMap().containsKey(name))
                    .filter(name -> !oldServerTools.contains(name))
                    .collect(Collectors.toCollection(HashSet::new));

            newClientMap.keySet().removeIf(oldServerTools::contains);
            newToolToServer.keySet().removeIf(oldServerTools::contains);

            for (McpSchema.Tool tool : tools) {
                if (newClientMap.containsKey(tool.name())) {
                    LOG.warn("Duplicate MCP tool name '{}' from server '{}', using first registered", tool.name(),
                            serverName);
                } else {
                    mcpTools.addAll(McpToolConverter.convert(List.of(tool)));
                    newClientMap.put(tool.name(), client);
                    newToolToServer.put(tool.name(), serverName);
                    if (isReturnDirect(tool)) {
                        mcpReturnDirect.add(tool.name());
                    }
                }
            }

            // Publish MCP-only snapshot, then merge route tools with the same shadowing rules
            mcpToolState = new McpToolState(
                    mcpTools, newClientMap, newToolToServer,
                    applyManualReturnDirectOverrides(mcpReturnDirect, knownToolsFrom(newClientMap, Map.of())),
                    mcpToolState.routeTools());
            republishCombinedState();
            return true;
        } finally {
            globalMcpLock.unlock();
        }
    }

    /**
     * Moves the tools registered for {@code serverName} to a reconnected client, keeping their definitions and
     * {@code returnDirect} flags. Used on reconnect when {@code mcpToolRefresh} is disabled.
     *
     * @param  serverName the MCP server that was reconnected
     * @param  client     the new client of the server
     * @param  tools      the tools listed by the new client, already filtered by the {@code toolNames} include list
     * @return            {@code false} when the endpoint is stopping and the state was left untouched
     */
    private boolean rebindServerTools(String serverName, McpSyncClient client, List<McpSchema.Tool> tools) {
        globalMcpLock.lock();
        try {
            if (mcpStopped) {
                return false;
            }

            Set<String> serverTools = toolsForServer(serverName);
            Map<String, McpSyncClient> newClientMap = new HashMap<>(mcpToolState.toolClientMap());
            serverTools.forEach(name -> newClientMap.put(name, client));

            if (!sameDefinitions(serverName, serverTools, tools)) {
                LOG.warn("MCP server '{}' lists different tools after reconnect than at startup; "
                         + "keeping the tools listed at startup as mcpToolRefresh is disabled",
                        serverName);
            }

            mcpToolState = new McpToolState(
                    mcpToolState.tools(), newClientMap, mcpToolState.toolToServerName(),
                    mcpToolState.returnDirectTools(), mcpToolState.routeTools());
            return true;
        } finally {
            globalMcpLock.unlock();
        }
    }

    private boolean sameDefinitions(String serverName, Set<String> serverTools, List<McpSchema.Tool> tools) {
        Map<String, ChatCompletionFunctionTool> listed = new HashMap<>();
        for (McpSchema.Tool tool : tools) {
            String owner = mcpToolState.toolToServerName().get(tool.name());
            // a name owned by another server was skipped as a duplicate at startup
            if (owner == null || owner.equals(serverName)) {
                listed.put(tool.name(), McpToolConverter.convert(List.of(tool)).get(0));
            }
        }
        if (!listed.keySet().equals(serverTools)) {
            return false;
        }
        // a tool shadowed by a route tool is published with the route definition, so it is not compared
        return mcpToolState.tools().stream()
                .filter(t -> serverTools.contains(t.function().name()))
                .filter(t -> !mcpToolState.routeTools().containsKey(t.function().name()))
                .allMatch(t -> t.equals(listed.get(t.function().name())));
    }

    /**
     * Handles a {@code tools/list_changed} notification from an MCP server. The SDK has already re-listed the tools and
     * passes them here, but without the per-server {@code toolNames} filter, which is re-applied before publishing.
     *
     * @param serverName the server that reported the change
     * @param client     the client that received the notification
     * @param tools      the unfiltered tool list as re-listed by the SDK
     */
    void onToolsChanged(String serverName, McpSyncClient client, List<McpSchema.Tool> tools) {
        if (!configuration.isMcpToolRefresh()) {
            return;
        }

        if (client == null) {
            // Notifications only flow after initialize(), which runs once the holder is populated
            LOG.debug("Ignoring tools list change from MCP server '{}' received before the client was ready", serverName);
            return;
        }

        Map<String, String> props = serverConfigs != null ? serverConfigs.get(serverName) : null;
        if (props == null) {
            LOG.warn("Cannot refresh tools: no configuration found for MCP server '{}'", serverName);
            return;
        }

        globalMcpLock.lock();
        try {
            McpSyncClient current = currentClientForServer(serverName);
            if (current != null && current != client) {
                // A reconnect already replaced this client, so its view of the tools is stale
                LOG.debug("Ignoring tools list change from a superseded client of MCP server '{}'", serverName);
                return;
            }

            List<McpSchema.Tool> filtered = filterTools(tools, serverName, props);
            if (republishServerTools(serverName, client, filtered)) {
                LOG.info("Refreshed MCP server '{}' with {} tools: {}", serverName, filtered.size(),
                        filtered.stream().map(McpSchema.Tool::name).toList());
            }
        } finally {
            globalMcpLock.unlock();
        }
    }

    private McpSyncClient currentClientForServer(String serverName) {
        return toolsForServer(serverName).stream()
                .map(toolName -> mcpToolState.toolClientMap().get(toolName))
                .filter(Objects::nonNull)
                .findFirst()
                .orElse(null);
    }

    /**
     * Re-applies the {@code returnDirect} flags set programmatically through {@link #addReturnDirectTool(String)} and
     * {@link #removeReturnDirectTool(String)}, so that a reconnect or a tool refresh does not discard them. Overrides
     * for tools that no longer exist are not reinstated, so that a tool which vanished server-side leaves no stale
     * entry behind.
     *
     * @param returnDirectTools the flags rebuilt from the tool annotations, modified in place
     * @param knownTools        the names of the tools registered in the new state
     */
    private Set<String> applyManualReturnDirectOverrides(Set<String> returnDirectTools, Set<String> knownTools) {
        manualReturnDirectAdded.stream().filter(knownTools::contains).forEach(returnDirectTools::add);
        returnDirectTools.removeAll(manualReturnDirectRemoved);
        return returnDirectTools;
    }

    /**
     * Filters the tools listed from an MCP server according to the per-server {@code toolNames} include list. When no
     * {@code toolNames} property is configured, all tools are returned unchanged.
     *
     * @param  allTools   the full list of tools from the server
     * @param  serverName the logical server name (for logging)
     * @param  props      the per-server configuration properties
     * @return            the filtered tool list (or the original list if no filter is configured)
     */
    private List<McpSchema.Tool> filterTools(List<McpSchema.Tool> allTools, String serverName, Map<String, String> props) {
        String toolNamesCsv = props.get("toolNames");
        if (toolNamesCsv == null || toolNamesCsv.isBlank()) {
            return allTools;
        }

        Set<String> allowed = new HashSet<>();
        for (String name : toolNamesCsv.split(",")) {
            String trimmed = name.trim();
            if (!trimmed.isEmpty()) {
                allowed.add(trimmed);
            }
        }

        List<McpSchema.Tool> filtered = allTools.stream()
                .filter(t -> allowed.contains(t.name()))
                .toList();

        Set<String> found = filtered.stream().map(McpSchema.Tool::name).collect(Collectors.toSet());
        Set<String> missing = new HashSet<>(allowed);
        missing.removeAll(found);
        if (!missing.isEmpty()) {
            LOG.warn("MCP server '{}' does not provide the following toolNames: {}", serverName, missing);
        }

        LOG.info("MCP server '{}': filtered {} tools to {} via toolNames include list",
                serverName, allTools.size(), filtered.size());
        return filtered;
    }

    private Set<String> toolsForServer(String serverName) {
        return mcpToolState.toolToServerName().entrySet().stream()
                .filter(e -> serverName.equals(e.getValue()))
                .map(Map.Entry::getKey)
                .collect(Collectors.toSet());
    }

    private static Set<String> knownToolsFrom(Map<String, McpSyncClient> toolClientMap, Map<String, AiToolSpec> routeTools) {
        Set<String> knownTools = new HashSet<>(toolClientMap.keySet());
        knownTools.addAll(routeTools.keySet());
        return knownTools;
    }

    private static boolean isReturnDirect(McpSchema.Tool tool) {
        return tool.annotations() != null && Boolean.TRUE.equals(tool.annotations().returnDirect());
    }

    McpSchema.CallToolResult callTool(McpSyncClient mcpClient, String toolName, Map<String, Object> argsMap) {
        McpSchema.CallToolRequest request = new McpSchema.CallToolRequest(toolName, argsMap, null);
        try {
            return mcpClient.callTool(request);
        } catch (McpTransportException e) {
            if (!configuration.isMcpReconnect()) {
                throw e;
            }
            LOG.info("Transport error calling tool '{}', attempting reconnect: {}", toolName, e.getMessage());
            McpSyncClient newClient = reconnectMcpServer(mcpClient, toolName);
            if (newClient == null) {
                throw e;
            }
            return newClient.callTool(request);
        }
    }

    /**
     * The key of a client without a key: the SDK needs a credential to build the client, and the Authorization header
     * it would go into is removed, so it is never sent (and never logged).
     */
    private static final String NO_API_KEY = "camel-openai-no-api-key";

    protected OpenAIClient createClient() throws Exception {
        OpenAIOkHttpClient.Builder builder = OpenAIOkHttpClient.builder();

        if (ObjectHelper.isNotEmpty(configuration.getOauthProfile())) {
            // Use a Supplier-based credential so the token is re-resolved on every request,
            // allowing short-lived OAuth tokens to be refreshed when they expire.
            String profile = configuration.getOauthProfile();
            builder.credential(BearerTokenCredential.create(
                    () -> {
                        try {
                            return OAuthHelper.resolveOAuthToken(getCamelContext(), profile);
                        } catch (Exception e) {
                            throw new RuntimeException("Failed to resolve OAuth token for profile: " + profile, e);
                        }
                    }));
        } else {
            String apiKey = resolveApiKey();
            if (ObjectHelper.isNotEmpty(apiKey)) {
                builder.apiKey(apiKey);
            } else {
                // no key, such as for a local server (Ollama, vLLM, LM Studio): the SDK needs a credential, so a
                // placeholder is given, and its Authorization header is removed, so the requests are sent without one
                builder.apiKey(NO_API_KEY);
                builder.removeHeaders("Authorization");
            }
        }

        builder.baseUrl(ObjectHelper.notNullOrEmpty(configuration.getBaseUrl(), "baseUrl"));

        configureHttpClient(builder);
        configureSsl(builder);

        return builder.build();
    }

    private void configureHttpClient(OpenAIOkHttpClient.Builder builder) {
        Timeout timeout = buildTimeout();
        if (timeout != null) {
            builder.timeout(timeout);
        }
        builder.maxRetries(configuration.getMaxRetries());
        Map<String, Object> additionalHeaders = configuration.getAdditionalHeader();
        if (additionalHeaders != null) {
            additionalHeaders.forEach((name, value) -> {
                if (value != null) {
                    builder.putHeader(name, value.toString());
                }
            });
        }
    }

    /**
     * Builds the SDK timeout from the configured phases, or null when none is set so the SDK defaults apply. Setting
     * only requestTimeout produces the same result as the single-duration builder method it replaces.
     */
    private Timeout buildTimeout() {
        long request = configuration.getRequestTimeout();
        long connect = configuration.getConnectTimeout();
        long read = configuration.getReadTimeout();
        long write = configuration.getWriteTimeout();
        if (request <= 0 && connect <= 0 && read <= 0 && write <= 0) {
            return null;
        }

        Timeout.Builder timeout = Timeout.builder();
        if (request > 0) {
            timeout.request(Duration.ofMillis(request));
        }
        if (connect > 0) {
            timeout.connect(Duration.ofMillis(connect));
        }
        if (read > 0) {
            timeout.read(Duration.ofMillis(read));
        }
        if (write > 0) {
            timeout.write(Duration.ofMillis(write));
        }
        return timeout.build();
    }

    private void configureSsl(OpenAIOkHttpClient.Builder builder) throws Exception {
        // SSLContextParameters takes precedence over individual SSL properties
        if (configuration.getSslContextParameters() != null) {
            configureSslFromContextParameters(builder, configuration.getSslContextParameters());
            return;
        }

        configureSslFromProperties(builder);
    }

    private void configureSslFromContextParameters(
            OpenAIOkHttpClient.Builder builder,
            SSLContextParameters sslContextParameters)
            throws Exception {
        SSLContext sslContext = sslContextParameters.createSSLContext(getCamelContext());

        // OpenAIOkHttpClient requires both sslSocketFactory and trustManager to be set together
        TrustManagerFactory tmf = TrustManagerFactory.getInstance(TrustManagerFactory.getDefaultAlgorithm());
        tmf.init((KeyStore) null);
        X509TrustManager x509TrustManager = (X509TrustManager) tmf.getTrustManagers()[0];

        // If SSLContextParameters has trust managers configured, try to extract them
        if (sslContextParameters.getTrustManagers() != null) {
            TrustManager[] trustManagers = sslContextParameters.getTrustManagers().createTrustManagers();
            if (trustManagers != null && trustManagers.length > 0 && trustManagers[0] instanceof X509TrustManager) {
                x509TrustManager = (X509TrustManager) trustManagers[0];
            }
        }

        builder.sslSocketFactory(sslContext.getSocketFactory());
        builder.trustManager(x509TrustManager);
    }

    private void configureSslFromProperties(OpenAIOkHttpClient.Builder builder) throws Exception {
        boolean hasTrustStore = ObjectHelper.isNotEmpty(configuration.getSslTruststoreLocation());
        boolean hasKeyStore = ObjectHelper.isNotEmpty(configuration.getSslKeystoreLocation());

        if (!hasTrustStore && !hasKeyStore) {
            return;
        }

        TrustManager[] trustManagers = null;
        if (hasTrustStore) {
            KeyStore trustStore = KeyStore.getInstance(configuration.getSslTruststoreType());
            char[] trustStorePassword = configuration.getSslTruststorePassword() != null
                    ? configuration.getSslTruststorePassword().toCharArray() : null;
            try (FileInputStream fis = new FileInputStream(configuration.getSslTruststoreLocation())) {
                trustStore.load(fis, trustStorePassword);
            }
            TrustManagerFactory tmf = TrustManagerFactory.getInstance(configuration.getSslTrustmanagerAlgorithm());
            tmf.init(trustStore);
            trustManagers = tmf.getTrustManagers();
        }

        KeyManager[] keyManagers = null;
        if (hasKeyStore) {
            KeyStore keyStore = KeyStore.getInstance(configuration.getSslKeystoreType());
            char[] keyStorePassword = configuration.getSslKeystorePassword() != null
                    ? configuration.getSslKeystorePassword().toCharArray() : null;
            try (FileInputStream fis = new FileInputStream(configuration.getSslKeystoreLocation())) {
                keyStore.load(fis, keyStorePassword);
            }
            KeyManagerFactory kmf = KeyManagerFactory.getInstance(configuration.getSslKeymanagerAlgorithm());
            char[] keyPassword = configuration.getSslKeyPassword() != null
                    ? configuration.getSslKeyPassword().toCharArray() : keyStorePassword;
            kmf.init(keyStore, keyPassword);
            keyManagers = kmf.getKeyManagers();
        }

        SSLContext sslContext = SSLContext.getInstance(configuration.getSslProtocol());
        sslContext.init(keyManagers, trustManagers, null);

        // OpenAIOkHttpClient requires both sslSocketFactory and trustManager to be set together
        X509TrustManager x509TrustManager;
        if (trustManagers != null) {
            x509TrustManager = (X509TrustManager) trustManagers[0];
        } else {
            // When only keystore is configured, use the default trust manager
            TrustManagerFactory defaultTmf = TrustManagerFactory.getInstance(
                    TrustManagerFactory.getDefaultAlgorithm());
            defaultTmf.init((KeyStore) null);
            x509TrustManager = (X509TrustManager) defaultTmf.getTrustManagers()[0];
        }

        builder.sslSocketFactory(sslContext.getSocketFactory());
        builder.trustManager(x509TrustManager);

        // Configure hostname verification
        String endpointAlgorithm = configuration.getSslEndpointAlgorithm();
        if (ObjectHelper.isEmpty(endpointAlgorithm) || "none".equalsIgnoreCase(endpointAlgorithm)) {
            builder.hostnameVerifier((hostname, session) -> true);
        }
    }

    protected String resolveApiKey() throws Exception {
        // Priority: configuration property (apiKey) > environment variable > system property
        // OAuth profile is handled separately in createClient() via BearerTokenCredential.create(Supplier)
        // so that tokens are re-resolved on every request rather than once at startup.
        if (ObjectHelper.isNotEmpty(configuration.getApiKey())) {
            return configuration.getApiKey();
        }

        String envApiKey = System.getenv("OPENAI_API_KEY");
        if (ObjectHelper.isNotEmpty(envApiKey)) {
            return envApiKey;
        }

        return System.getProperty("openai.api.key");
    }

    public OpenAIOperations getOperation() {
        return operation;
    }

    /**
     * The operation to perform. All operations are producers, used in a to(), except webhook, which receives the events
     * that OpenAI posts to a webhook and is used in a from().
     */
    public void setOperation(OpenAIOperations operation) {
        this.operation = operation;
    }

    public OpenAIConfiguration getConfiguration() {
        return configuration;
    }

    /** Executes a Decisions request using this endpoint's managed client and configuration. */
    public Decision decide(DecisionCreateParams request) throws Exception {
        if (operation != OpenAIOperations.decisions) {
            throw new IllegalStateException("Decisions requires an openai:decisions endpoint");
        }
        OpenAIDecisionsSupport.validateRequest(request);
        if (Thread.currentThread().isInterrupted()) {
            throw new InterruptedException("OpenAI decision interrupted");
        }
        if (getCamelContext().isStopping() || getCamelContext().isStopped()) {
            throw new OpenAIDecisionServiceException("OpenAI Decisions requires a running CamelContext");
        }
        try {
            ServiceHelper.startService(this);
        } catch (Exception e) {
            throw new OpenAIDecisionServiceException("Unable to start the OpenAI Decisions client", e);
        }
        return OpenAIDecisionsSupport.execute(client, request);
    }

    public OpenAIClient getClient() {
        return client;
    }

    public void addReturnDirectTool(String toolName) {
        globalMcpLock.lock();
        try {
            // Remembered so a reconnect or a tool refresh, which rebuild the flags from the tool annotations,
            // does not silently discard the override
            manualReturnDirectAdded.add(toolName);
            manualReturnDirectRemoved.remove(toolName);

            Set<String> newReturnDirect = new HashSet<>(mcpToolState.returnDirectTools());
            newReturnDirect.add(toolName);
            mcpToolState = new McpToolState(
                    mcpToolState.tools(), mcpToolState.toolClientMap(),
                    mcpToolState.toolToServerName(), newReturnDirect, mcpToolState.routeTools());
        } finally {
            globalMcpLock.unlock();
        }
    }

    public void removeReturnDirectTool(String toolName) {
        globalMcpLock.lock();
        try {
            manualReturnDirectRemoved.add(toolName);
            manualReturnDirectAdded.remove(toolName);

            Set<String> newReturnDirect = new HashSet<>(mcpToolState.returnDirectTools());
            newReturnDirect.remove(toolName);
            mcpToolState = new McpToolState(
                    mcpToolState.tools(), mcpToolState.toolClientMap(),
                    mcpToolState.toolToServerName(), newReturnDirect, mcpToolState.routeTools());
        } finally {
            globalMcpLock.unlock();
        }
    }

    McpToolState getMcpToolState() {
        if (!pendingMcpServers.isEmpty()) {
            initializePendingMcpServers();
        }
        return mcpToolState;
    }

    /**
     * Retries the initialization of MCP servers that were unreachable when the endpoint started. Runs at most one
     * initialization attempt per server at a time via the per-server locks; a thread that finds a server being
     * initialized by another thread simply skips it and serves the current tool state.
     */
    private void initializePendingMcpServers() {
        for (String serverName : pendingMcpServers) {
            ReentrantLock lock = mcpClientLocks.get(serverName);
            if (lock == null || !lock.tryLock()) {
                continue;
            }
            try {
                if (mcpStopped || !pendingMcpServers.contains(serverName)) {
                    continue;
                }
                if (doReconnectMcpServer(null, serverName) != null) {
                    pendingMcpServers.remove(serverName);
                }
            } finally {
                lock.unlock();
            }
        }
    }

    // Package-private setters for testing

    void setMcpToolState(McpToolState state) {
        this.mcpToolState = state;
    }

    void setServerConfigs(Map<String, Map<String, String>> configs) {
        this.serverConfigs = configs;
    }

    void setMcpClientLocks(Map<String, ReentrantLock> locks) {
        this.mcpClientLocks = locks;
    }
}
