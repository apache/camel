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
package org.apache.camel.component.langchain4j.agent;

import java.io.IOException;
import java.io.InputStream;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.BiPredicate;
import java.util.function.Consumer;
import java.util.stream.Collectors;

import dev.langchain4j.agent.tool.ToolExecutionRequest;
import dev.langchain4j.agent.tool.ToolSpecification;
import dev.langchain4j.guardrail.config.OutputGuardrailsConfig;
import dev.langchain4j.mcp.McpToolProvider;
import dev.langchain4j.mcp.client.McpClient;
import dev.langchain4j.model.chat.request.ResponseFormat;
import dev.langchain4j.model.chat.request.ResponseFormatType;
import dev.langchain4j.model.chat.request.json.JsonRawSchema;
import dev.langchain4j.model.chat.request.json.JsonSchema;
import dev.langchain4j.service.AiServices;
import dev.langchain4j.service.ModerationException;
import dev.langchain4j.service.Result;
import dev.langchain4j.service.output.JsonSchemas;
import dev.langchain4j.service.tool.ToolExecutor;
import dev.langchain4j.service.tool.ToolProvider;
import dev.langchain4j.service.tool.ToolProviderRequest;
import dev.langchain4j.service.tool.ToolProviderResult;
import org.apache.camel.CamelContext;
import org.apache.camel.Exchange;
import org.apache.camel.Message;
import org.apache.camel.RuntimeCamelException;
import org.apache.camel.component.ai.observability.GenAiErrorSupport;
import org.apache.camel.component.ai.observability.GenAiMessages;
import org.apache.camel.component.ai.observability.GenAiModelResolver;
import org.apache.camel.component.ai.observability.GenAiObservability;
import org.apache.camel.component.ai.observability.GenAiObservabilityLevel;
import org.apache.camel.component.ai.observability.GenAiObservation;
import org.apache.camel.component.ai.observability.GenAiObservationContext;
import org.apache.camel.component.ai.observability.GenAiOperationName;
import org.apache.camel.component.ai.observability.GenAiUsage;
import org.apache.camel.component.ai.tool.AiToolExecutor;
import org.apache.camel.component.ai.tool.AiToolRegistry;
import org.apache.camel.component.ai.tool.AiToolResult;
import org.apache.camel.component.ai.tool.AiToolSearch;
import org.apache.camel.component.ai.tool.AiToolSearchStrategy;
import org.apache.camel.component.ai.tool.AiToolSpec;
import org.apache.camel.component.langchain4j.agent.api.AbstractAgent;
import org.apache.camel.component.langchain4j.agent.api.Agent;
import org.apache.camel.component.langchain4j.agent.api.AgentConfiguration;
import org.apache.camel.component.langchain4j.agent.api.AgentFactory;
import org.apache.camel.component.langchain4j.agent.api.AgentInvocationListeners;
import org.apache.camel.component.langchain4j.agent.api.AgentWithMemory;
import org.apache.camel.component.langchain4j.agent.api.AgentWithoutMemory;
import org.apache.camel.component.langchain4j.agent.api.AiAgentBody;
import org.apache.camel.component.langchain4j.agent.api.CompositeToolProvider;
import org.apache.camel.component.langchain4j.agent.api.Headers;
import org.apache.camel.component.langchain4j.core.LangChain4jTracing;
import org.apache.camel.spi.ThreadPoolProfile;
import org.apache.camel.support.DefaultProducer;
import org.apache.camel.support.ResourceHelper;
import org.apache.camel.util.ObjectHelper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import tools.jackson.core.type.TypeReference;
import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.json.JsonMapper;

public class LangChain4jAgentProducer extends DefaultProducer {
    private static final Logger LOG = LoggerFactory.getLogger(LangChain4jAgentProducer.class);

    private final LangChain4jAgentEndpoint endpoint;
    private final ObjectMapper objectMapper = JsonMapper.builderWithJackson2Defaults().build();
    private AgentFactory agentFactory;
    private Agent agent;
    private List<McpClient> materializedMcpClients;
    private ExecutorService managedToolExecutionExecutor;
    private List<String> guardrailTags;
    // the guardrail adapters, split by type once all routes are started (or at the first call, for a route added later)
    private volatile RouteGuardrailsSupport.Attachment guardrailAttachment;
    // true until the context has started all routes: until then the split of the guardrail tags is not fixed
    private volatile boolean beforeFullStart;
    // fixes the split of the guardrail tags once the context has started all routes
    private final Runnable guardrailFullStart = this::onContextFullyStarted;

    public LangChain4jAgentProducer(LangChain4jAgentEndpoint endpoint) {
        super(endpoint);
        this.endpoint = endpoint;
    }

    @Override
    protected void doInit() throws Exception {
        super.doInit();

        boolean hasStructuredOutput = endpoint.getConfiguration().getOutputClass() != null
                || ObjectHelper.isNotEmpty(endpoint.getConfiguration().getJsonSchema());
        if (hasStructuredOutput) {
            if (endpoint.getConfiguration().getAgentConfiguration() == null) {
                throw new IllegalArgumentException(
                        "outputClass and jsonSchema require agentConfiguration to be set "
                                                   + "(inline agent creation mode). They cannot be used with a user-provided agent bean or agentFactory.");
            }
            if (endpoint.getConfiguration().getAgent() != null) {
                throw new IllegalArgumentException(
                        "outputClass and jsonSchema cannot be combined with a user-provided agent bean. "
                                                   + "They only work in inline agent creation mode (agentConfiguration without agent or agentFactory).");
            }
            if (endpoint.getConfiguration().getAgentFactory() != null) {
                throw new IllegalArgumentException(
                        "outputClass and jsonSchema cannot be combined with agentFactory. "
                                                   + "They only work in inline agent creation mode (agentConfiguration without agent or agentFactory).");
            }
            if (ObjectHelper.isNotEmpty(endpoint.getConfiguration().getJsonSchema())
                    && endpoint.getConfiguration().getOutputClass() != null) {
                throw new IllegalArgumentException(
                        "jsonSchema and outputClass are mutually exclusive. Please specify only one.");
            }
        }

        if (hasToolCallingEndpointOptions(endpoint.getConfiguration())) {
            if (endpoint.getConfiguration().getAgentConfiguration() == null) {
                throw new IllegalArgumentException(
                        "maxToolCallingRoundTrips, compensateOnToolErrors, executeToolsConcurrently, and toolSearch require "
                                                   + "agentConfiguration to be set (inline agent creation mode). "
                                                   + "They cannot be used with a user-provided agent bean or agentFactory.");
            }
            if (endpoint.getConfiguration().getAgent() != null) {
                throw new IllegalArgumentException(
                        "Tool-calling endpoint options cannot be combined with a user-provided agent bean. "
                                                   + "They only work in inline agent creation mode (agentConfiguration without agent or agentFactory).");
            }
            if (endpoint.getConfiguration().getAgentFactory() != null) {
                throw new IllegalArgumentException(
                        "Tool-calling endpoint options cannot be combined with agentFactory. "
                                                   + "They only work in inline agent creation mode (agentConfiguration without agent or agentFactory).");
            }
        }

        // set but blank (for example a placeholder that resolves to empty) fails in parseTags: never silently unguarded
        if (endpoint.getConfiguration().getGuardrailTags() != null) {
            if (endpoint.getConfiguration().getAgentConfiguration() == null
                    || endpoint.getConfiguration().getAgent() != null
                    || endpoint.getConfiguration().getAgentFactory() != null) {
                // also set on the component: fail closed rather than run an agent without the guardrails
                throw new IllegalArgumentException(
                        "guardrailTags of langchain4j-agent:" + endpoint.getAgentId()
                                                   + " needs an agent that Camel creates inline (agentConfiguration or"
                                                   + " provider), but the endpoint uses an agent, an agentFactory or an"
                                                   + " Agent bean from the registry: remove that agent option or bean, or"
                                                   + " put the guardrails into that agent");
            }
            if (getEndpoint().getCamelContext().getClassResolver()
                    .resolveClass(RouteGuardrailsSupport.REGISTRY_CLASS)
                == null) {
                throw new IllegalArgumentException(
                        "guardrailTags requires camel-ai-guardrail on the classpath: add the"
                                                   + " org.apache.camel:camel-ai-guardrail dependency");
            }
            guardrailTags = RouteGuardrailsSupport.parseTags(endpoint.getConfiguration().getGuardrailTags(),
                    endpoint.getAgentId());
        }

        if (endpoint.getConfiguration().getGuardrailMaxRetries() != null
                && (endpoint.getConfiguration().getAgentConfiguration() == null
                        || endpoint.getConfiguration().getAgent() != null
                        || endpoint.getConfiguration().getAgentFactory() != null)) {
            throw new IllegalArgumentException(
                    "guardrailMaxRetries of langchain4j-agent:" + endpoint.getAgentId()
                                               + " needs an agent that Camel creates inline (agentConfiguration or"
                                               + " provider): set the max retries in that agent instead");
        }

        if (endpoint.getConfiguration().getAgent() != null) {
            agent = endpoint.getConfiguration().getAgent();
        } else if (endpoint.getConfiguration().getAgentConfiguration() != null) {
            AgentConfiguration agentConfiguration = endpoint.getConfiguration().getAgentConfiguration().duplicate();
            applyEndpointToolCallingOptions(agentConfiguration, endpoint.getConfiguration());
            if (guardrailTags != null) {
                RouteGuardrailsSupport.attach(agentConfiguration, this::guardrailAttachment);
            }
            applyGuardrailMaxRetries(agentConfiguration, endpoint.getConfiguration().getGuardrailMaxRetries());
            rejectReservedToolName(endpoint.getConfiguration());
            resolveExecuteToolsConcurrentlyExecutor(agentConfiguration);
            agent = agentConfiguration.getChatMemoryProvider() != null
                    ? new AgentWithMemory(agentConfiguration)
                    : new AgentWithoutMemory(agentConfiguration);
            resolveAndApplyStructuredOutput();
        } else {
            agent = endpoint.getCamelContext().getRegistry().lookupByNameAndType(endpoint.getAgentId(), Agent.class);
        }
    }

    @Override
    public void process(Exchange exchange) throws Exception {
        Object messagePayload = exchange.getIn().getBody();
        ObjectHelper.notNull(messagePayload, "body");

        // tags for Camel Routes as Tools
        String tags = endpoint.getConfiguration().getTags();

        Agent agent = agentFactory != null ? agentFactory.createAgent(exchange) : this.agent;
        if (agent == null && agentFactory == null) {
            // Support an agent configured on the endpoint after the route started, and give a clear error
            // instead of an opaque NullPointerException when nothing resolves to an agent.
            agent = endpoint.getConfiguration().getAgent();
            if (agent == null) {
                throw new IllegalArgumentException(
                        "No agent could be resolved for endpoint " + endpoint.getEndpointUri()
                                                   + ". Configure 'agent', 'agentConfiguration' or 'agentFactory', or bind a bean named '"
                                                   + endpoint.getAgentId() + "' of type " + Agent.class.getName()
                                                   + " in the registry.");
            }
        }

        AiAgentBody<?> aiAgentBody = exchange.getMessage().getMandatoryBody(AiAgentBody.class);

        ToolProvider toolProvider = createComposedToolProvider(tags, exchange, agent instanceof AgentWithMemory);
        Object chatModel = resolveChatModel(agent);
        // only an agent built on AbstractAgent lets Camel observe its model calls one by one; any other agent is
        // recorded as one model call, as at level basic
        if (agent instanceof AbstractAgent<?>
                && GenAiObservability.isLevel(exchange.getContext(), GenAiObservabilityLevel.DETAILED)) {
            processObservedRun(exchange, agent, aiAgentBody, toolProvider, chatModel);
            return;
        }
        GenAiObservationContext observationContext = GenAiObservationContext.builder()
                .operationName(GenAiOperationName.GENERATE_CONTENT)
                .system(GenAiModelResolver.resolveSystem(exchange.getContext().getClassResolver(), chatModel))
                .requestModel(GenAiModelResolver.resolveModelName(exchange.getContext().getClassResolver(), chatModel))
                .componentScheme("langchain4j-agent")
                .tracedByFramework(LangChain4jTracing.isTracedByFramework(chatModel))
                .build();
        GenAiObservation observation = GenAiObservability.start(exchange, observationContext);
        try {
            Result<String> result = chat(exchange, agent, aiAgentBody, toolProvider);
            exchange.getMessage().setBody(result.content());
            populateResultHeaders(result, exchange, observationContext.requestModel());
            observation.recordSuccess(GenAiUsage.of(
                    result.tokenUsage() != null ? result.tokenUsage().inputTokenCount() : null,
                    result.tokenUsage() != null ? result.tokenUsage().outputTokenCount() : null,
                    result.finishReason(),
                    null));
        } catch (RuntimeException e) {
            applyModerationHeaders(exchange, e);
            GenAiErrorSupport.apply(exchange, e);
            observation.recordError(e);
            throw e;
        } finally {
            observation.close();
        }
    }

    // the route guardrails of the call continue the trace of the exchange
    private Result<String> chat(Exchange exchange, Agent agent, AiAgentBody<?> aiAgentBody, ToolProvider toolProvider) {
        return guardrailTags != null
                ? RouteGuardrailsSupport.withCaller(exchange, () -> agent.chat(aiAgentBody, toolProvider))
                : agent.chat(aiAgentBody, toolProvider);
    }

    /**
     * Runs the agent as an {@code invoke_agent} span, with one {@code chat} generation per model call and one
     * {@code execute_tool} span per Camel route tool (observability level {@code detailed} and above).
     */
    private void processObservedRun(
            Exchange exchange, Agent agent, AiAgentBody<?> aiAgentBody, ToolProvider toolProvider, Object chatModel) {
        String system = GenAiModelResolver.resolveSystem(exchange.getContext().getClassResolver(), chatModel);
        String requestModel = GenAiModelResolver.resolveModelName(exchange.getContext().getClassResolver(), chatModel);
        GenAiObservation agentRun = GenAiObservability.start(exchange, GenAiObservationContext.builder()
                .operationName(GenAiOperationName.INVOKE_AGENT)
                .agentName(endpoint.getAgentId())
                .system(system)
                .requestModel(requestModel)
                .conversationId(aiAgentBody.getMemoryId())
                .componentScheme("langchain4j-agent")
                .build());
        GenAiAgentRunObserver observer
                = new GenAiAgentRunObserver(exchange, agentRun, system, requestModel, aiAgentBody.getMemoryId());
        // the model calls are left to the framework when it traces them (quarkus-langchain4j, langchain4j-observation)
        boolean modelCallsTracedByFramework = GenAiObservability.deferToFramework(exchange.getContext())
                && LangChain4jTracing.isTracedByFramework(chatModel);
        agentRun.recordSystemInstructions(aiAgentBody::getSystemMessage);
        agentRun.recordInputMessages(() -> new GenAiMessages().text(GenAiMessages.USER, aiAgentBody.getUserMessage()));
        try {
            Result<String> result = AgentInvocationListeners.invoke(
                    modelCallsTracedByFramework ? List.of() : observer.listeners(),
                    () -> chat(exchange, agent, aiAgentBody, toolProvider));
            exchange.getMessage().setBody(result.content());
            populateResultHeaders(result, exchange, requestModel);
            // the model calls carry the token usage; repeating it on the run would count it twice
            agentRun.recordSuccess(
                    GenAiUsage.of((Long) null, null, GenAiAgentRunObserver.finishReason(result.finishReason()), null));
            agentRun.recordOutputMessages(() -> new GenAiMessages().text(GenAiMessages.ASSISTANT, result.content()));
        } catch (RuntimeException e) {
            applyModerationHeaders(exchange, e);
            GenAiErrorSupport.apply(exchange, e);
            observer.finish(e);
            agentRun.recordError(e);
            throw e;
        } finally {
            observer.finish(null);
            agentRun.close();
        }
    }

    private void applyModerationHeaders(Exchange exchange, RuntimeException error) {
        Throwable current = error;
        while (current != null) {
            if (current instanceof ModerationException moderationException) {
                if (moderationException.moderation() != null && moderationException.moderation().flagged()) {
                    exchange.getMessage().setHeader(Headers.MODERATION_FLAGGED, Boolean.TRUE);
                }
                return;
            }
            current = current.getCause();
        }
    }

    private Object resolveChatModel(Agent agent) {
        if (endpoint.getConfiguration().getAgentConfiguration() != null) {
            return endpoint.getConfiguration().getAgentConfiguration().getChatModel();
        }
        if (agent instanceof AbstractAgent<?> abstractAgent) {
            return abstractAgent.getChatModel();
        }
        return null;
    }

    private void populateResultHeaders(Result<String> result, Exchange exchange, String requestModel) {
        Message message = exchange.getMessage();

        if (requestModel != null) {
            message.setHeader(Headers.REQUEST_MODEL, requestModel);
        }

        if (result.finishReason() != null) {
            message.setHeader(Headers.FINISH_REASON, result.finishReason());
        }

        if (result.tokenUsage() != null) {
            message.setHeader(Headers.INPUT_TOKEN_COUNT, result.tokenUsage().inputTokenCount());
            message.setHeader(Headers.OUTPUT_TOKEN_COUNT, result.tokenUsage().outputTokenCount());
            message.setHeader(Headers.TOTAL_TOKEN_COUNT, result.tokenUsage().totalTokenCount());
        }

        if (result.sources() != null && !result.sources().isEmpty()) {
            message.setHeader(Headers.SOURCES, result.sources());
        }

        if (result.toolExecutions() != null && !result.toolExecutions().isEmpty()) {
            message.setHeader(Headers.TOOL_EXECUTIONS, result.toolExecutions());
        }
    }

    /**
     * When concurrent tool execution is enabled without an explicit executor, register a Camel-managed thread pool so
     * tool parallelism uses the framework lifecycle and naming conventions.
     */
    private void resolveExecuteToolsConcurrentlyExecutor(AgentConfiguration agentConfiguration) {
        if (!Boolean.TRUE.equals(agentConfiguration.getExecuteToolsConcurrently())) {
            return;
        }
        if (agentConfiguration.getExecuteToolsExecutor() != null) {
            return;
        }
        ThreadPoolProfile profile = endpoint.getCamelContext().getExecutorServiceManager().getDefaultThreadPoolProfile();
        managedToolExecutionExecutor = endpoint.getCamelContext().getExecutorServiceManager()
                .newThreadPool(this, "LangChain4jAgentToolExecution", profile);
        agentConfiguration.withExecuteToolsConcurrently(managedToolExecutionExecutor);
        LOG.debug("Registered Camel-managed executor for concurrent LangChain4j tool execution");
    }

    private static boolean hasToolCallingEndpointOptions(LangChain4jAgentConfiguration configuration) {
        return configuration.getMaxToolCallingRoundTrips() > 0
                || configuration.getCompensateOnToolErrors() != null
                || configuration.getExecuteToolsConcurrently() != null
                || configuration.isToolSearch();
    }

    private static void applyEndpointToolCallingOptions(
            AgentConfiguration agentConfiguration, LangChain4jAgentConfiguration endpointConfiguration) {
        if (endpointConfiguration.getMaxToolCallingRoundTrips() > 0) {
            agentConfiguration.withMaxToolCallingRoundTrips(endpointConfiguration.getMaxToolCallingRoundTrips());
        }
        if (endpointConfiguration.getCompensateOnToolErrors() != null) {
            agentConfiguration.withCompensateOnToolErrors(endpointConfiguration.getCompensateOnToolErrors());
        }
        if (endpointConfiguration.getExecuteToolsConcurrently() != null) {
            agentConfiguration.withExecuteToolsConcurrentlyEnabled(endpointConfiguration.getExecuteToolsConcurrently());
        }
        if (endpointConfiguration.isToolSearch()) {
            if (endpointConfiguration.getToolSearchMaxResults() < 1) {
                throw new IllegalArgumentException("toolSearchMaxResults must be at least 1");
            }
            if (endpointConfiguration.getToolSearchStrategy() == null) {
                throw new IllegalArgumentException("toolSearchStrategy is required when toolSearch=true");
            }
            if (endpointConfiguration.getToolSearchStrategy() == AiToolSearchStrategy.VECTOR
                    && endpointConfiguration.getToolSearchEmbeddingModel() == null) {
                throw new IllegalArgumentException(
                        "toolSearchStrategy=VECTOR requires toolSearchEmbeddingModel and does not fall back to keyword search");
            }
            CamelToolSearchStrategy strategy = new CamelToolSearchStrategy(
                    endpointConfiguration.getToolSearchStrategy(),
                    endpointConfiguration.getToolSearchMaxResults(),
                    endpointConfiguration.getToolSearchEmbeddingModel());
            Consumer<AiServices<?>> customizer = agentConfiguration.getAiServicesCustomizer();
            agentConfiguration.withToolSearchEnabled(true);
            agentConfiguration.withAiServicesCustomizer(builder -> {
                if (customizer != null) {
                    customizer.accept(builder);
                }
                // The endpoint strategy wins over a strategy set by the customizer.
                builder.toolSearchStrategy(strategy);
            });
        } else {
            // Keep the API configuration independent of LangChain4j's experimental strategy type.
            agentConfiguration.withToolSearchEnabled(false);
        }
    }

    /**
     * Sets the max retries of the output guardrails, after the aiServicesCustomizer so the option wins. The config is
     * not built with {@code OutputGuardrailsConfig.builder()}: on Quarkus that builder returns a config where
     * {@code quarkus.langchain4j.guardrails.max-retries} wins over the given value.
     */
    static void applyGuardrailMaxRetries(AgentConfiguration agentConfiguration, Integer maxRetries) {
        if (maxRetries == null) {
            return;
        }
        int value = maxRetries;
        OutputGuardrailsConfig config = () -> value;
        Consumer<AiServices<?>> customizer = agentConfiguration.getAiServicesCustomizer();
        agentConfiguration.withAiServicesCustomizer(builder -> {
            if (customizer != null) {
                customizer.accept(builder);
            }
            builder.outputGuardrailsConfig(config);
        });
    }

    private void rejectReservedToolName(LangChain4jAgentConfiguration configuration) {
        if (!configuration.isToolSearch() || configuration.getTags() == null || configuration.getTags().isBlank()) {
            return;
        }
        for (AiToolSpec spec : discoverAiToolsByName(configuration.getTags()).values()) {
            if (AiToolSearch.TOOL_NAME.equals(spec.getName())) {
                throw new IllegalArgumentException(
                        "Tool name '" + AiToolSearch.TOOL_NAME + "' is reserved while toolSearch=true");
            }
        }
    }

    /**
     * Creates a composed tool provider that aggregates tools from all configured sources: Camel route tools (via tags)
     * and MCP tools (via endpoint-level mcpClients and mcpServers configuration).
     *
     * <p>
     * Supports dynamic filtering via exchange headers:
     * <ul>
     * <li>{@link Headers#EXCLUDE_TAGS} — exclude Camel tools by tag (handled in
     * {@link #createCamelToolProvider(String, Exchange, boolean)})</li>
     * <li>{@link Headers#EXCLUDE_MCP_SERVERS} — exclude MCP servers by key/name</li>
     * </ul>
     */
    private ToolProvider createComposedToolProvider(String tags, Exchange exchange, boolean hasMemory) {
        List<ToolProvider> providers = new ArrayList<>();

        // 1. Camel route tools from tags (handles EXCLUDE_TAGS header internally)
        ToolProvider camelToolProvider = createCamelToolProvider(tags, exchange, hasMemory);
        if (camelToolProvider != null) {
            providers.add(camelToolProvider);
        }

        // 2. MCP tools from endpoint configuration (pre-built clients + materialized from server definitions)
        List<McpClient> allMcpClients = new ArrayList<>();

        List<McpClient> endpointMcpClients = endpoint.getConfiguration().getMcpClients();
        if (endpointMcpClients != null) {
            allMcpClients.addAll(endpointMcpClients);
        }
        if (materializedMcpClients != null) {
            allMcpClients.addAll(materializedMcpClients);
        }

        // Apply MCP server exclusion from header
        String excludeMcpServers = exchange.getIn().getHeader(Headers.EXCLUDE_MCP_SERVERS, String.class);
        if (excludeMcpServers != null && !excludeMcpServers.trim().isEmpty()) {
            Set<String> excludeSet = new HashSet<>(Arrays.asList(ToolsTagsHelper.splitTags(excludeMcpServers)));
            allMcpClients = allMcpClients.stream()
                    .filter(client -> client.key() == null || !excludeSet.contains(client.key()))
                    .collect(Collectors.toList());
            LOG.debug("After MCP server exclusion (excluded: {}): {} clients remaining",
                    excludeMcpServers, allMcpClients.size());
        }

        if (!allMcpClients.isEmpty()) {
            LOG.debug("Adding {} MCP clients to tool provider", allMcpClients.size());
            McpToolProvider.Builder mcpBuilder = McpToolProvider.builder().mcpClients(allMcpClients);
            boolean toolSearch = endpoint.getConfiguration().isToolSearch();
            AtomicBoolean reservedSearchNameFound = new AtomicBoolean();
            BiPredicate<McpClient, ToolSpecification> mcpFilter = resolveMcpToolProviderFilter();
            if (toolSearch) {
                BiPredicate<McpClient, ToolSpecification> configuredFilter = mcpFilter;
                mcpFilter = (client, specification) -> {
                    if (AiToolSearch.TOOL_NAME.equals(specification.name())) {
                        // Record the conflict; the provider may swallow filter exceptions.
                        reservedSearchNameFound.set(true);
                        return false;
                    }
                    return configuredFilter == null || configuredFilter.test(client, specification);
                };
            }
            if (mcpFilter != null) {
                mcpBuilder.filter(mcpFilter);
            }
            ToolProvider mcpProvider = mcpBuilder.build();
            if (toolSearch) {
                providers.add(request -> {
                    ToolProviderResult result = mcpProvider.provideTools(request);
                    if (reservedSearchNameFound.get()) {
                        throw new IllegalArgumentException(
                                "Tool name '" + AiToolSearch.TOOL_NAME
                                                           + "' is reserved while toolSearch=true");
                    }
                    return result;
                });
            } else {
                providers.add(mcpProvider);
            }
        }

        if (providers.isEmpty()) {
            return null;
        } else if (providers.size() == 1) {
            return providers.get(0);
        } else {
            return new CompositeToolProvider(providers);
        }
    }

    /**
     * Resolves the MCP tool filter configured on the endpoint {@link AgentConfiguration} or, when the agent is an
     * {@link AbstractAgent}, from the agent's own configuration.
     */
    private BiPredicate<McpClient, ToolSpecification> resolveMcpToolProviderFilter() {
        AgentConfiguration endpointAgentConfiguration = endpoint.getConfiguration().getAgentConfiguration();
        if (endpointAgentConfiguration != null && endpointAgentConfiguration.getMcpToolProviderFilter() != null) {
            return endpointAgentConfiguration.getMcpToolProviderFilter();
        }

        Agent configuredAgent = endpoint.getConfiguration().getAgent();
        if (configuredAgent == null) {
            configuredAgent = agent;
        }
        if (configuredAgent instanceof AbstractAgent<?> abstractAgent) {
            return AbstractAgent.mcpToolProviderFilter(abstractAgent);
        }
        return null;
    }

    /**
     * Creates a tool provider for Camel route tools discovered by tags. If the {@link Headers#EXCLUDE_TAGS} header is
     * set on the exchange, the specified tags (comma-separated) are excluded from discovery.
     */
    private ToolProvider createCamelToolProvider(String tags, Exchange exchange, boolean hasMemory) {
        if (tags == null || tags.trim().isEmpty()) {
            return null;
        }

        // Apply tag exclusion from header
        String excludeTags = exchange.getIn().getHeader(Headers.EXCLUDE_TAGS, String.class);
        if (excludeTags != null && !excludeTags.trim().isEmpty()) {
            Set<String> excludeSet = new HashSet<>(Arrays.asList(ToolsTagsHelper.splitTags(excludeTags)));
            String[] allTags = ToolsTagsHelper.splitTags(tags);
            tags = Arrays.stream(allTags)
                    .filter(t -> !excludeSet.contains(t))
                    .collect(Collectors.joining(","));
            LOG.debug("After tag exclusion (excluded: {}): remaining tags: {}", excludeTags, tags);
            if (tags.isEmpty()) {
                LOG.debug("All Camel tool tags excluded by header");
                return null;
            }
        }

        Map<String, AiToolSpec> aiTools = discoverAiToolsByName(tags);

        if (!aiTools.isEmpty()) {
            LOG.debug("Creating AI Service with {} ai-tool tools for tags: {}", aiTools.size(), tags);
            return buildToolProvider(aiTools, exchange, hasMemory);
        } else {
            LOG.debug("No tools found for tags: {}, using simple AI Service", tags);
            return null;
        }
    }

    private ToolProvider buildToolProvider(Map<String, AiToolSpec> aiTools, Exchange exchange, boolean hasMemory) {
        return (ToolProviderRequest toolProviderRequest) -> {
            ToolProviderResult.Builder resultBuilder = ToolProviderResult.builder();

            for (Map.Entry<String, AiToolSpec> entry : aiTools.entrySet()) {
                AiToolSpec spec = entry.getValue();
                if (endpoint.getConfiguration().isToolSearch() && AiToolSearch.TOOL_NAME.equals(spec.getName())) {
                    throw new IllegalArgumentException(
                            "Tool name '" + AiToolSearch.TOOL_NAME + "' is reserved while toolSearch=true");
                }
                ToolSpecification toolSpec = AiToolSpecToLangChain4j.toToolSpecification(
                        spec, endpoint.getConfiguration().isToolSearch());
                addToolToResult(resultBuilder, spec, toolSpec, exchange, hasMemory);
            }

            return resultBuilder.build();
        };
    }

    /**
     * Registers a single tool with the langchain4j runtime. Creates a {@link ToolExecutor} that converts the
     * langchain4j-specific {@link ToolExecutionRequest} into a framework-agnostic {@code Map<String, Object>} and
     * delegates execution to {@link AiToolExecutor}.
     *
     * <p>
     * Each tool invocation runs on an isolated exchange copy so that headers, body mutations and exceptions from the
     * tool route do not leak into the calling producer exchange. This is required because langchain4j can execute tools
     * concurrently, and because the agent's {@code Result<String>} carries the response — the original exchange must
     * stay clean.
     */
    private void addToolToResult(
            ToolProviderResult.Builder resultBuilder,
            AiToolSpec spec,
            ToolSpecification toolSpec,
            Exchange exchange, boolean hasMemory) {

        ToolExecutor toolExecutor = (toolExecutionRequest, memoryId) -> {
            Map<String, Object> arguments = parseArguments(toolExecutionRequest);
            if (arguments == null) {
                return "Invalid arguments: could not parse the provided JSON arguments";
            }
            // Isolate each tool invocation in its own exchange copy so that headers, body mutations and exceptions do
            // not leak into the calling producer exchange, while the caller's context (properties/variables) reaches
            // the tool route. Shared across the route-tool runtimes so they cannot drift (CAMEL-24832, CAMEL-23944).
            Exchange toolExchange = AiToolExecutor.createToolExchange(exchange);
            AiToolResult result = AiToolExecutor.execute(spec, arguments, toolExchange,
                    toolExecutionRequest.id(), hasMemory && memoryId != null ? memoryId.toString() : null);
            return toToolResponse(spec.getName(), result);
        };

        resultBuilder.add(toolSpec, toolExecutor);
        LOG.debug("Added dynamic tool: '{}' - {}", toolSpec.name(), toolSpec.description());
    }

    /**
     * Converts a langchain4j {@link ToolExecutionRequest} arguments into a flat map. Returns {@code null} if the JSON
     * cannot be parsed, signalling the caller to return an error to the LLM instead of executing the tool with no
     * arguments.
     */
    private Map<String, Object> parseArguments(ToolExecutionRequest request) {
        String jsonArguments = request.arguments();
        if (jsonArguments == null || jsonArguments.trim().isEmpty()) {
            return Map.of();
        }
        try {
            return objectMapper.readValue(jsonArguments, new TypeReference<Map<String, Object>>() {
            });
        } catch (Exception e) {
            LOG.warn("Failed to parse tool arguments from ToolExecutionRequest: {}", e.getMessage());
            return null;
        }
    }

    private String toToolResponse(String toolName, AiToolResult result) {
        if (result instanceof AiToolResult.Success success) {
            return success.value();
        } else if (result instanceof AiToolResult.ArgumentError error) {
            LOG.warn("Tool '{}' argument error: {}", toolName, error.message(), error.cause());
            return "Invalid arguments: " + error.message();
        } else if (result instanceof AiToolResult.AuthorizationDenied denied) {
            // A denial is expected control flow: relay the refusal to the model instead of rethrowing.
            LOG.warn("Tool '{}' call denied by authorization policy", toolName);
            return denied.message();
        } else if (result instanceof AiToolResult.ExecutionError error) {
            // Rethrow so LangChain4j's error handling machinery
            // (ToolExecutionErrorHandler, compensateOnToolErrors) can fire.
            // Use RuntimeCamelException (the Camel idiom) so downstream error
            // handlers can type-match the real cause without unwrapping (CAMEL-23944).
            throw RuntimeCamelException.wrapRuntimeCamelException(error.cause());
        }
        return "Tool execution failed";
    }

    /**
     * Discover tools registered via {@code ai-tool:} consumer endpoints in the shared {@link AiToolRegistry}.
     */
    private Map<String, AiToolSpec> discoverAiToolsByName(String tags) {
        final AiToolRegistry registry = AiToolRegistry.getOrCreate(endpoint.getCamelContext());
        final String[] tagArray = ToolsTagsHelper.splitTags(tags);

        final Map<String, AiToolSpec> toolsByName = new LinkedHashMap<>();
        for (String tag : tagArray) {
            for (AiToolSpec spec : registry.getToolsByTag(tag.trim())) {
                toolsByName.putIfAbsent(spec.getName(), spec);
            }
        }

        LOG.debug("Discovered {} AI tools for tags: {}", toolsByName.size(), tags);
        return toolsByName;
    }

    /**
     * Resolves and applies structured output configuration (jsonSchema or outputClass) to the agent. Only called when
     * the agent is created internally from agentConfiguration.
     */
    private void resolveAndApplyStructuredOutput() throws Exception {
        String jsonSchema = endpoint.getConfiguration().getJsonSchema();
        Class<?> outputClass = endpoint.getConfiguration().getOutputClass();

        if (ObjectHelper.isEmpty(jsonSchema) && outputClass == null) {
            return;
        }

        JsonSchema schema;
        if (outputClass != null) {
            // JsonSchemas.jsonSchemaFrom() uses rawClass.getSimpleName() as schema name; rename to camel_schema
            // for consistency with the jsonSchema branch and cross-component portability with camel-openai.
            JsonSchema derived = JsonSchemas.jsonSchemaFrom(outputClass)
                    .orElseThrow(() -> new IllegalArgumentException(
                            "Cannot derive JSON schema from outputClass: " + outputClass.getName()
                                                                    + ". outputClass must be a POJO class with public fields or getters."
                                                                    + " Simple types, enums, and collections are not supported."));
            schema = JsonSchema.builder()
                    .name("camel_schema")
                    .rootElement(derived.rootElement())
                    .build();
            LOG.debug("Configured structured output with output class: {}", outputClass.getName());
        } else {
            String resolved = endpoint.getCamelContext().resolvePropertyPlaceholders(jsonSchema);

            String content = resolveResourceContent(resolved);
            if (content != null) {
                resolved = content;
            }

            // Validates that resolved is valid JSON (whether loaded from a resource or used as inline content)
            try {
                objectMapper.readTree(resolved);
            } catch (Exception e) {
                throw new IllegalArgumentException(
                        "jsonSchema endpoint property does not contain valid JSON. Provided value: " + jsonSchema, e);
            }
            // Use a fixed name consistent with camel-openai for cross-component portability
            schema = JsonSchema.builder()
                    .name("camel_schema")
                    .rootElement(JsonRawSchema.from(resolved))
                    .build();
        }

        ResponseFormat responseFormat = ResponseFormat.builder()
                .type(ResponseFormatType.JSON)
                .jsonSchema(schema)
                .build();
        ((AbstractAgent<?>) agent).setResponseFormat(responseFormat);
    }

    /**
     * Tries to load {@code property} as a Camel resource and return its content as a String.
     * <p>
     * If {@code property} has an explicit scheme (e.g. {@code classpath:}, {@code file:}), the resource must exist — a
     * missing resource throws {@link java.io.FileNotFoundException}.
     * <p>
     * If there is no scheme, classpath resolution is attempted. Returns {@code null} on failure, signalling the caller
     * to use {@code property} as-is (inline JSON).
     */
    private String resolveResourceContent(String property) throws IOException {
        if (ResourceHelper.hasScheme(property)) {
            // Explicit scheme: mandatory load — throws FileNotFoundException if the resource does not exist
            try (InputStream is = ResourceHelper.resolveMandatoryResourceAsInputStream(endpoint.getCamelContext(), property)) {
                return endpoint.getCamelContext().getTypeConverter().convertTo(String.class, is);
            }
        }
        // No scheme: try implicit classpath resolution — fall through and treat as inline JSON content if not found
        try (InputStream is = ResourceHelper.resolveResourceAsInputStream(endpoint.getCamelContext(), property)) {
            if (is != null) {
                return endpoint.getCamelContext().getTypeConverter().convertTo(String.class, is);
            }
        } catch (Exception e) {
            // not a resolvable resource URI — fall through and treat as inline JSON content
        }
        return null;
    }

    private RouteGuardrailsSupport.Attachment guardrailAttachment() {
        if (beforeFullStart) {
            // a call while the context starts its routes: the guardrail routes may not be registered yet, so never fix
            // the split now, and check both types for every tag (fail closed)
            return RouteGuardrailsSupport.allTypes(endpoint.getCamelContext(), guardrailTags);
        }
        RouteGuardrailsSupport.Attachment answer = guardrailAttachment;
        // a tag that has a route of a type it had none of at the time of the split: fix the split again
        if (answer == null || RouteGuardrailsSupport.isStale(endpoint.getCamelContext(), answer)) {
            synchronized (this) {
                answer = guardrailAttachment;
                if (answer == null || RouteGuardrailsSupport.isStale(endpoint.getCamelContext(), answer)) {
                    answer = RouteGuardrailsSupport.resolve(
                            endpoint.getCamelContext(), guardrailTags, endpoint.getAgentId(), endpoint.getGuardrailTypes());
                    guardrailAttachment = answer;
                }
            }
        }
        return answer;
    }

    private void onContextFullyStarted() {
        if (isStarted()) {
            guardrailAttachment = RouteGuardrailsSupport.resolve(endpoint.getCamelContext(), guardrailTags,
                    endpoint.getAgentId(), endpoint.getGuardrailTypes());
            beforeFullStart = false;
        }
    }

    @Override
    protected void doStart() throws Exception {
        super.doStart();

        agentFactory = endpoint.getConfiguration().getAgentFactory();
        if (agentFactory != null) {
            agentFactory.setCamelContext(this.endpoint.getCamelContext());
        }

        if (guardrailTags != null) {
            CamelContext camelContext = endpoint.getCamelContext();
            // the startup check: while the context starts, all its guardrail routes are registered. The supervising
            // route controller checks each start, and retries a failed one. A route added to a running context is
            // not checked otherwise, as its guardrail routes may be added after it: its calls fail closed until the
            // tag has a route
            if (!camelContext.isStarted() || camelContext.getRouteController().isSupervising()) {
                RouteGuardrailsSupport.validate(camelContext, guardrailTags, endpoint.getAgentId());
            }
            // the guardrail routes may start after this route: split the tags by type once all routes are started. A
            // route added to a running context splits them at its first call.
            beforeFullStart = !camelContext.isStarted();
            if (beforeFullStart) {
                RouteGuardrailsSupport.onFullStart(endpoint.getCamelContext(), guardrailFullStart);
            }
        }

        // Materialize MCP clients from inline mcpServer.<name>.<property> configuration
        Map<String, Object> mcpServerMap = endpoint.getConfiguration().getMcpServer();
        if (mcpServerMap != null && !mcpServerMap.isEmpty()) {
            List<LangChain4jMcpServerDefinition> serverDefs = parseMcpServerDefinitions(mcpServerMap);
            if (!serverDefs.isEmpty()) {
                materializedMcpClients = new ArrayList<>();
                for (LangChain4jMcpServerDefinition def : serverDefs) {
                    LOG.debug("Building MCP client '{}' (transport: {})", def.getServerName(), def.getTransportType());
                    materializedMcpClients.add(def.buildClient(endpoint.getCamelContext()));
                }
                LOG.debug("Materialized {} MCP clients from server definitions", materializedMcpClients.size());
            }
        }
    }

    /**
     * Parses the flat mcpServer map (from URI parameters like mcpServer.weather.url=...) into grouped
     * {@link LangChain4jMcpServerDefinition} instances.
     *
     * <p>
     * The map keys are in the form {@code <serverName>.<property>}. For example:
     * </p>
     * <ul>
     * <li>{@code weather.transportType=http}</li>
     * <li>{@code weather.url=http://localhost:8080}</li>
     * <li>{@code filesystem.command=npx,-y,@modelcontextprotocol/server-filesystem}</li>
     * </ul>
     */
    private List<LangChain4jMcpServerDefinition> parseMcpServerDefinitions(Map<String, Object> mcpServerMap) {
        // Group entries by server name (the first dot-separated segment)
        Map<String, Map<String, String>> serverGroups = new LinkedHashMap<>();
        for (Map.Entry<String, Object> entry : mcpServerMap.entrySet()) {
            String key = entry.getKey();
            int dotIndex = key.indexOf('.');
            if (dotIndex > 0 && dotIndex < key.length() - 1) {
                String serverName = key.substring(0, dotIndex);
                String property = key.substring(dotIndex + 1);
                serverGroups.computeIfAbsent(serverName, k -> new LinkedHashMap<>())
                        .put(property, String.valueOf(entry.getValue()));
            } else {
                LOG.warn("Ignoring invalid mcpServer property key: '{}'. Expected format: <serverName>.<property>", key);
            }
        }

        List<LangChain4jMcpServerDefinition> definitions = new ArrayList<>();
        for (Map.Entry<String, Map<String, String>> group : serverGroups.entrySet()) {
            String serverName = group.getKey();
            Map<String, String> props = group.getValue();

            LangChain4jMcpServerDefinition def = new LangChain4jMcpServerDefinition();
            def.setServerName(serverName);

            if (props.containsKey("transportType")) {
                def.setTransportType(props.get("transportType"));
            }
            if (props.containsKey("url")) {
                def.setUrl(props.get("url"));
            }
            if (props.containsKey("command")) {
                def.setCommand(Arrays.asList(props.get("command").split(",")));
            }
            if (props.containsKey("timeout")) {
                def.setTimeout(Duration.ofSeconds(Long.parseLong(props.get("timeout"))));
            }
            if (props.containsKey("logRequests")) {
                def.setLogRequests(Boolean.parseBoolean(props.get("logRequests")));
            }
            if (props.containsKey("logResponses")) {
                def.setLogResponses(Boolean.parseBoolean(props.get("logResponses")));
            }
            if (props.containsKey("oauthProfile")) {
                def.setOauthProfile(props.get("oauthProfile"));
            }
            if (props.containsKey("protocolVersion")) {
                def.setProtocolVersion(props.get("protocolVersion"));
            }

            // Collect environment variables (environment.<key>=<value>)
            Map<String, String> environment = new LinkedHashMap<>();
            for (Map.Entry<String, String> prop : props.entrySet()) {
                if (prop.getKey().startsWith("environment.")) {
                    String envKey = prop.getKey().substring("environment.".length());
                    environment.put(envKey, prop.getValue());
                }
            }
            if (!environment.isEmpty()) {
                def.setEnvironment(environment);
            }

            definitions.add(def);
            LOG.debug("Parsed MCP server definition '{}' (transport: {})", serverName, def.getTransportType());
        }

        return definitions;
    }

    @Override
    protected void doStop() throws Exception {
        // Close only MCP clients that were materialized from server definitions.
        // Pre-built McpClient beans (from mcpClients parameter) are managed by the registry/container.
        if (materializedMcpClients != null) {
            for (McpClient client : materializedMcpClients) {
                try {
                    client.close();
                } catch (Exception e) {
                    LOG.warn("Error closing MCP client: {}", e.getMessage(), e);
                }
            }
            materializedMcpClients = null;
        }
        if (managedToolExecutionExecutor != null) {
            endpoint.getCamelContext().getExecutorServiceManager().shutdownGraceful(managedToolExecutionExecutor);
            managedToolExecutionExecutor = null;
        }
        if (guardrailTags != null) {
            // split the guardrail tags by type again at the next start or call: the types of the endpoint are kept
            guardrailAttachment = null;
            RouteGuardrailsSupport.removeOnFullStart(endpoint.getCamelContext(), guardrailFullStart);
        }
        super.doStop();
    }
}
