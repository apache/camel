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

package org.apache.camel.component.langchain4j.agent.api;

import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.Objects;
import java.util.concurrent.Executor;
import java.util.function.BiPredicate;
import java.util.function.Consumer;
import java.util.function.Function;
import java.util.stream.Collectors;

import dev.langchain4j.agent.tool.ToolExecutionRequest;
import dev.langchain4j.agent.tool.ToolSpecification;
import dev.langchain4j.data.message.ToolExecutionResultMessage;
import dev.langchain4j.mcp.client.McpClient;
import dev.langchain4j.memory.chat.ChatMemoryProvider;
import dev.langchain4j.model.chat.ChatModel;
import dev.langchain4j.model.moderation.ModerationModel;
import dev.langchain4j.rag.RetrievalAugmentor;
import dev.langchain4j.service.AiServices;
import dev.langchain4j.service.tool.ToolArgumentsErrorHandler;
import dev.langchain4j.service.tool.ToolExecutionErrorHandler;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Configuration class for AI agents in the Apache Camel LangChain4j integration.
 *
 * <p>
 * This class encapsulates all the configuration parameters needed to create and configure AI agents, including chat
 * models, memory providers, RAG components, and security guardrails. It provides a fluent builder-style API for easy
 * configuration setup.
 * </p>
 *
 * <p>
 * Supported configuration options include:
 * </p>
 * <ul>
 * <li><strong>Chat Model:</strong> The underlying LLM for processing conversations</li>
 * <li><strong>Memory Provider:</strong> For maintaining conversation history in stateful agents</li>
 * <li><strong>Retrieval Augmentor:</strong> For RAG (Retrieval-Augmented Generation) capabilities</li>
 * <li><strong>Input Guardrails:</strong> Security filters applied to incoming messages</li>
 * <li><strong>Output Guardrails:</strong> Security filters applied to agent responses</li>
 * <li><strong>Moderation Model:</strong> Pre-moderation of user message text before the chat model is invoked</li>
 * <li><strong>Custom Tools:</strong> Custom LangChain4j tools with @Tool annotations</li>
 * <li><strong>MCP Clients:</strong> Model Context Protocol clients for external tool integration</li>
 * <li><strong>MCP Tool Filters:</strong> Filters for controlling which MCP tools are available</li>
 * </ul>
 *
 * @since 4.9.0
 */
public class AgentConfiguration {
    private static final Logger LOG = LoggerFactory.getLogger(AgentConfiguration.class);

    private ChatModel chatModel;
    private ModerationModel moderationModel;
    private ChatMemoryProvider chatMemoryProvider;
    private RetrievalAugmentor retrievalAugmentor;
    private List<Class<?>> inputGuardrailClasses;
    private List<Class<?>> outputGuardrailClasses;
    private List<Object> customTools; // Custom LangChain4j tools
    private List<McpClient> mcpClients; // MCP clients for external tool integration
    private BiPredicate<McpClient, ToolSpecification> mcpToolProviderFilter; // Filter for MCP tools
    private int maxToolCallingRoundTrips; // Max number of tool-calling round trips (0 = not set)
    private Function<ToolExecutionRequest, ToolExecutionResultMessage> hallucinatedToolNameStrategy;
    private ToolExecutionErrorHandler toolExecutionErrorHandler;
    private ToolArgumentsErrorHandler toolArgumentsErrorHandler;
    private Boolean compensateOnToolErrors;
    private Boolean executeToolsConcurrently;
    private Executor executeToolsExecutor;
    private Consumer<AiServices<?>> aiServicesCustomizer;
    private boolean toolSearchEnabled;

    /**
     * Gets the configured chat model.
     *
     * @return the chat model instance, or {@code null} if not configured
     */
    public ChatModel getChatModel() {
        return chatModel;
    }

    /**
     * Sets the chat model for this agent configuration.
     *
     * @param  chatModel the LangChain4j chat model to use for AI interactions
     * @return           this configuration instance for method chaining
     */
    public AgentConfiguration withChatModel(ChatModel chatModel) {
        this.chatModel = chatModel;
        return this;
    }

    /**
     * Gets the configured moderation model.
     *
     * @return the moderation model instance, or {@code null} if not configured
     * @since  4.23
     */
    public ModerationModel getModerationModel() {
        return moderationModel;
    }

    /**
     * Sets the LangChain4j moderation model for content policy checks on agent user messages. When configured, flagged
     * user input raises {@code ModerationException} before the chat model is invoked, so tools and memory are not
     * updated for rejected input.
     *
     * @param  moderationModel the moderation model (for example OpenAI or Mistral moderation APIs)
     * @return                 this configuration instance for method chaining
     * @since                  4.23
     */
    public AgentConfiguration withModerationModel(ModerationModel moderationModel) {
        this.moderationModel = moderationModel;
        return this;
    }

    /**
     * Gets the configured chat memory provider.
     *
     * @return the chat memory provider instance, or {@code null} if not configured
     */
    public ChatMemoryProvider getChatMemoryProvider() {
        return chatMemoryProvider;
    }

    /**
     * Sets the chat memory provider for stateful agent conversations.
     *
     * @param  chatMemoryProvider the memory provider for maintaining conversation history
     * @return                    this configuration instance for method chaining
     */
    public AgentConfiguration withChatMemoryProvider(ChatMemoryProvider chatMemoryProvider) {
        this.chatMemoryProvider = chatMemoryProvider;
        return this;
    }

    /**
     * Gets the configured retrieval augmentor for RAG (Retrieval-Augmented Generation) support.
     *
     * @return the retrieval augmentor instance, or {@code null} if not configured
     */
    public RetrievalAugmentor getRetrievalAugmentor() {
        return retrievalAugmentor;
    }

    /**
     * Sets the retrieval augmentor for enabling RAG (Retrieval-Augmented Generation) capabilities.
     *
     * @param  retrievalAugmentor the retrieval augmentor to enhance responses with external knowledge
     * @return                    this configuration instance for method chaining
     */
    public AgentConfiguration withRetrievalAugmentor(RetrievalAugmentor retrievalAugmentor) {
        this.retrievalAugmentor = retrievalAugmentor;
        return this;
    }

    /**
     * Gets the configured input guardrail classes for security filtering.
     *
     * @return the list of input guardrail classes, or {@code null} if not configured
     */
    public List<Class<?>> getInputGuardrailClasses() {
        return inputGuardrailClasses;
    }

    /**
     * Sets input guardrail classes from a comma-separated string of class names.
     *
     * @param  inputGuardrailClasses comma-separated list of fully qualified class names
     * @return                       this configuration instance for method chaining
     * @see                          #parseGuardrailClasses(String)
     */
    public AgentConfiguration withInputGuardrailClassesList(String inputGuardrailClasses) {
        return withInputGuardrailClasses(parseGuardrailClasses(inputGuardrailClasses));
    }

    /**
     * Sets input guardrail classes from an array of class names.
     *
     * @param  inputGuardrailClasses array of fully qualified class names
     * @return                       this configuration instance for method chaining
     * @see                          #parseGuardrailClasses(String[])
     */
    public AgentConfiguration withInputGuardrailClassesArray(String[] inputGuardrailClasses) {
        return withInputGuardrailClasses(parseGuardrailClasses(inputGuardrailClasses));
    }

    /**
     * Sets input guardrail classes for security filtering of incoming messages.
     *
     * @param  inputGuardrailClasses list of guardrail classes to apply to user inputs
     * @return                       this configuration instance for method chaining
     */
    public AgentConfiguration withInputGuardrailClasses(List<Class<?>> inputGuardrailClasses) {
        this.inputGuardrailClasses = inputGuardrailClasses;
        return this;
    }

    /**
     * Gets the configured output guardrail classes for security filtering.
     *
     * @return the list of output guardrail classes, or {@code null} if not configured
     */
    public List<Class<?>> getOutputGuardrailClasses() {
        return outputGuardrailClasses;
    }

    /**
     * Sets output guardrail classes from a comma-separated string of class names.
     *
     * @param  outputGuardrailClasses comma-separated list of fully qualified class names
     * @return                        this configuration instance for method chaining
     * @see                           #parseGuardrailClasses(String)
     */
    public AgentConfiguration withOutputGuardrailClassesList(String outputGuardrailClasses) {
        return withOutputGuardrailClasses(parseGuardrailClasses(outputGuardrailClasses));
    }

    /**
     * Sets output guardrail classes from an array of class names.
     *
     * @param  outputGuardrailClasses array of fully qualified class names
     * @return                        this configuration instance for method chaining
     * @see                           #parseGuardrailClasses(String[])
     */
    public AgentConfiguration withOutputGuardrailClassesArray(String[] outputGuardrailClasses) {
        return withOutputGuardrailClasses(parseGuardrailClasses(outputGuardrailClasses));
    }

    /**
     * Sets output guardrail classes for security filtering of agent responses.
     *
     * @param  outputGuardrailClasses list of guardrail classes to apply to agent outputs
     * @return                        this configuration instance for method chaining
     */
    public AgentConfiguration withOutputGuardrailClasses(List<Class<?>> outputGuardrailClasses) {
        this.outputGuardrailClasses = outputGuardrailClasses;
        return this;
    }

    /**
     * Parses comma-separated guardrail class names into a list of loaded classes.
     *
     * <p>
     * This utility method takes a string containing comma-separated fully qualified class names and attempts to load
     * each class using reflection. Classes that cannot be loaded are logged as warnings and excluded from the result.
     * </p>
     *
     * <p>
     * Example usage:
     * </p>
     *
     * <pre>{@code
     * List<Class<?>> classes = AgentConfiguration.parseGuardrailClasses(
     *         "com.example.InputFilter,com.example.OutputValidator");
     * }</pre>
     *
     * @param  guardrailClassNames comma-separated class names, may be {@code null} or empty
     * @return                     a list of successfully loaded classes; empty list if input is {@code null}, empty, or
     *                             if no classes could be loaded
     */
    public static List<Class<?>> parseGuardrailClasses(String guardrailClassNames) {
        if (guardrailClassNames == null || guardrailClassNames.trim().isEmpty()) {
            return Collections.emptyList();
        }

        return parseGuardrailClasses(guardrailClassNames.split(","));
    }

    /**
     * Parses an array of guardrail class names into a list of loaded classes.
     *
     * <p>
     * This utility method takes an array of fully qualified class names and attempts to load each class using
     * reflection. Classes that cannot be loaded are logged as warnings and excluded from the result.
     * </p>
     *
     * <p>
     * Example usage:
     * </p>
     *
     * <pre>{@code
     * String[] classNames = { "java.lang.String", "java.util.List" };
     * List<Class<?>> classes = AgentConfiguration.parseGuardrailClasses(classNames);
     * }</pre>
     *
     * @param  guardrailClassNames array of fully qualified class names, may be {@code null}
     * @return                     a list of successfully loaded classes; empty list if input is {@code null} or if no
     *                             classes could be loaded
     */
    public static List<Class<?>> parseGuardrailClasses(String[] guardrailClassNames) {
        if (guardrailClassNames == null) {
            return Collections.emptyList();
        }

        return Arrays.stream(guardrailClassNames)
                .map(String::trim)
                .filter(name -> !name.isEmpty())
                .map(AgentConfiguration::loadGuardrailClass)
                .filter(clazz -> clazz != null)
                .collect(Collectors.toList());
    }

    /**
     * Gets the configured custom tools.
     *
     * @return the custom tools list, or {@code null} if not configured
     */
    public List<Object> getCustomTools() {
        return customTools;
    }

    /**
     * Sets the custom tools for this agent configuration.
     *
     * @param  customTools the list of tool instances with @Tool methods
     * @return             this configuration instance for method chaining
     */
    public AgentConfiguration withCustomTools(List<Object> customTools) {
        this.customTools = customTools;
        return this;
    }

    /**
     * Gets the configured MCP clients for external tool integration.
     *
     * @return the list of MCP clients, or {@code null} if not configured
     */
    public List<McpClient> getMcpClients() {
        return mcpClients;
    }

    /**
     * Sets the MCP clients for external tool integration.
     *
     * @param  mcpClients the list of MCP clients to connect to external tools
     * @return            this configuration instance for method chaining
     */
    public AgentConfiguration withMcpClients(List<McpClient> mcpClients) {
        this.mcpClients = mcpClients;
        return this;
    }

    /**
     * Sets a single MCP client for external tool integration.
     *
     * @param  mcpClient the MCP client to connect to external tools
     * @return           this configuration instance for method chaining
     */
    public AgentConfiguration withMcpClient(McpClient mcpClient) {
        this.mcpClients = Arrays.asList(mcpClient);
        return this;
    }

    /**
     * Gets the configured MCP tool provider filter.
     *
     * @return the MCP tool provider filter, or {@code null} if not configured
     */
    public BiPredicate<McpClient, ToolSpecification> getMcpToolProviderFilter() {
        return mcpToolProviderFilter;
    }

    /**
     * Sets the MCP tool provider filter for controlling which MCP tools are available.
     *
     * @param  mcpToolProviderFilter the filter predicate that determines which MCP tools to include
     * @return                       this configuration instance for method chaining
     */
    public AgentConfiguration withMcpToolProviderFilter(BiPredicate<McpClient, ToolSpecification> mcpToolProviderFilter) {
        this.mcpToolProviderFilter = mcpToolProviderFilter;
        return this;
    }

    /**
     * Gets the maximum number of tool-calling round trips allowed.
     *
     * @return the maximum round trips, or 0 if not configured
     */
    public int getMaxToolCallingRoundTrips() {
        return maxToolCallingRoundTrips;
    }

    /**
     * Sets the maximum number of tool-calling round trips the LLM can make per request. This limits how many times the
     * model can invoke tools before a final response must be produced.
     *
     * @param  maxToolCallingRoundTrips the maximum number of round trips (must be positive)
     * @return                          this configuration instance for method chaining
     */
    public AgentConfiguration withMaxToolCallingRoundTrips(int maxToolCallingRoundTrips) {
        this.maxToolCallingRoundTrips = maxToolCallingRoundTrips;
        return this;
    }

    /**
     * Gets the strategy for handling hallucinated (non-existent) tool names.
     *
     * @return the hallucinated tool name strategy, or {@code null} if not configured
     */
    public Function<ToolExecutionRequest, ToolExecutionResultMessage> getHallucinatedToolNameStrategy() {
        return hallucinatedToolNameStrategy;
    }

    /**
     * Sets the strategy for handling cases where the LLM hallucinates a tool name that does not exist. The function
     * receives the invalid tool execution request and returns a result message to send back to the LLM.
     *
     * @param  hallucinatedToolNameStrategy the strategy function for handling hallucinated tool names
     * @return                              this configuration instance for method chaining
     */
    public AgentConfiguration withHallucinatedToolNameStrategy(
            Function<ToolExecutionRequest, ToolExecutionResultMessage> hallucinatedToolNameStrategy) {
        this.hallucinatedToolNameStrategy = hallucinatedToolNameStrategy;
        return this;
    }

    /**
     * Gets the error handler for tool execution failures.
     *
     * @return the tool execution error handler, or {@code null} if not configured
     */
    public ToolExecutionErrorHandler getToolExecutionErrorHandler() {
        return toolExecutionErrorHandler;
    }

    /**
     * Sets the error handler invoked when a tool execution throws an exception.
     *
     * @param  toolExecutionErrorHandler the handler for tool execution errors
     * @return                           this configuration instance for method chaining
     */
    public AgentConfiguration withToolExecutionErrorHandler(ToolExecutionErrorHandler toolExecutionErrorHandler) {
        this.toolExecutionErrorHandler = toolExecutionErrorHandler;
        return this;
    }

    /**
     * Gets the error handler for tool argument parsing failures.
     *
     * @return the tool arguments error handler, or {@code null} if not configured
     */
    public ToolArgumentsErrorHandler getToolArgumentsErrorHandler() {
        return toolArgumentsErrorHandler;
    }

    /**
     * Sets the error handler invoked when tool arguments cannot be parsed or validated.
     *
     * @param  toolArgumentsErrorHandler the handler for tool argument errors
     * @return                           this configuration instance for method chaining
     */
    public AgentConfiguration withToolArgumentsErrorHandler(ToolArgumentsErrorHandler toolArgumentsErrorHandler) {
        this.toolArgumentsErrorHandler = toolArgumentsErrorHandler;
        return this;
    }

    /**
     * Gets whether tool error compensation is enabled.
     *
     * @return {@code true} if enabled, {@code false} if disabled, or {@code null} if not configured
     */
    public Boolean getCompensateOnToolErrors() {
        return compensateOnToolErrors;
    }

    /**
     * Sets whether the agent should attempt to compensate when tool execution errors occur. When enabled, LangChain4j
     * can invoke a corresponding compensating method annotated with {@code @CompensateFor}, using
     * {@code CompensationReason.TOOL_EXECUTION_FAILED} as the compensation reason.
     *
     * <p>
     * This is different from {@code withToolExecutionErrorHandler()}, which handles tool execution errors and can
     * convert them into tool result messages for the LLM.
     *
     * @param  compensateOnToolErrors {@code true} to enable compensation, {@code false} to disable
     * @return                        this configuration instance for method chaining
     */
    public AgentConfiguration withCompensateOnToolErrors(Boolean compensateOnToolErrors) {
        this.compensateOnToolErrors = compensateOnToolErrors;
        return this;
    }

    /**
     * Gets whether concurrent tool execution is enabled for this agent.
     *
     * @return {@code true} if enabled, {@code false} if explicitly disabled, or {@code null} if not configured
     */
    public Boolean getExecuteToolsConcurrently() {
        return executeToolsConcurrently;
    }

    /**
     * Gets the executor used for concurrent tool execution, if configured.
     *
     * @return the executor, or {@code null} if not configured
     */
    public Executor getExecuteToolsExecutor() {
        return executeToolsExecutor;
    }

    /**
     * Enables parallel execution of all tool calls within a single LLM round trip via LangChain4j's
     * {@code executeToolsConcurrently()} mode. Requires Camel route tools to run on isolated exchange copies (see
     * {@code LangChain4jAgentProducer}).
     * <p>
     * When no explicit executor is supplied, the langchain4j-agent component resolves a managed thread pool from the
     * Camel {@code ExecutorServiceManager} at startup.
     *
     * @return this configuration instance for method chaining
     */
    public AgentConfiguration withExecuteToolsConcurrently() {
        this.executeToolsConcurrently = true;
        return this;
    }

    /**
     * Enables parallel tool execution using the given executor.
     *
     * @param  executeToolsExecutor the executor for concurrent tool invocations (must not be {@code null}; use
     *                              {@link #withExecuteToolsConcurrently()} for the managed executor)
     * @return                      this configuration instance for method chaining
     * @throws NullPointerException if {@code executeToolsExecutor} is {@code null}
     */
    public AgentConfiguration withExecuteToolsConcurrently(Executor executeToolsExecutor) {
        this.executeToolsConcurrently = true;
        this.executeToolsExecutor = Objects.requireNonNull(executeToolsExecutor, "executeToolsExecutor");
        return this;
    }

    /**
     * Sets whether concurrent tool execution is enabled.
     *
     * @param  executeToolsConcurrently {@code true} to enable, {@code false} to disable, or {@code null} to leave unset
     * @return                          this configuration instance for method chaining
     * @since                           4.23
     */
    public AgentConfiguration withExecuteToolsConcurrentlyEnabled(Boolean executeToolsConcurrently) {
        this.executeToolsConcurrently = executeToolsConcurrently;
        if (!Boolean.TRUE.equals(executeToolsConcurrently)) {
            this.executeToolsExecutor = null;
        }
        return this;
    }

    /**
     * Creates a shallow copy of this configuration. Used by the langchain4j-agent producer to attach a managed tool
     * executor without mutating registry-held configuration beans.
     *
     * @return a new configuration instance with the same settings
     * @since  4.23
     */
    public AgentConfiguration duplicate() {
        AgentConfiguration copy = new AgentConfiguration();
        copy.chatModel = chatModel;
        copy.moderationModel = moderationModel;
        copy.chatMemoryProvider = chatMemoryProvider;
        copy.retrievalAugmentor = retrievalAugmentor;
        copy.inputGuardrailClasses = inputGuardrailClasses;
        copy.outputGuardrailClasses = outputGuardrailClasses;
        copy.customTools = customTools;
        copy.mcpClients = mcpClients;
        copy.mcpToolProviderFilter = mcpToolProviderFilter;
        copy.maxToolCallingRoundTrips = maxToolCallingRoundTrips;
        copy.hallucinatedToolNameStrategy = hallucinatedToolNameStrategy;
        copy.toolExecutionErrorHandler = toolExecutionErrorHandler;
        copy.toolArgumentsErrorHandler = toolArgumentsErrorHandler;
        copy.compensateOnToolErrors = compensateOnToolErrors;
        copy.executeToolsConcurrently = executeToolsConcurrently;
        copy.executeToolsExecutor = executeToolsExecutor;
        copy.aiServicesCustomizer = aiServicesCustomizer;
        copy.toolSearchEnabled = toolSearchEnabled;
        return copy;
    }

    /**
     * Indicates whether Camel's endpoint configuration enables tool search for this agent.
     *
     * @return {@code true} when tool search is enabled by the endpoint
     * @since  4.24
     */
    public boolean isToolSearchEnabled() {
        return toolSearchEnabled;
    }

    /**
     * Records whether Camel's endpoint configuration enables tool search for this agent. The LangChain4j strategy
     * implementation is installed internally by the component.
     *
     * @param  toolSearchEnabled whether endpoint-configured tool search is enabled
     * @return                   this configuration instance for method chaining
     * @since                    4.24
     */
    public AgentConfiguration withToolSearchEnabled(boolean toolSearchEnabled) {
        this.toolSearchEnabled = toolSearchEnabled;
        return this;
    }

    /**
     * Gets the custom AiServices builder customizer.
     *
     * @return the customizer, or {@code null} if not configured
     */
    public Consumer<AiServices<?>> getAiServicesCustomizer() {
        return aiServicesCustomizer;
    }

    /**
     * Sets a customizer callback that is invoked on the LangChain4j {@link AiServices} builder after all standard
     * configuration has been applied but before {@code build()} is called. This provides an escape hatch for
     * configuring any AiServices builder option that is not directly exposed on this configuration class.
     *
     * <p>
     * As the customizer runs after the standard configuration, a builder option that it sets can replace the value that
     * this configuration set. In particular, the builder keeps only one {@code chatRequestTransformer}: a customizer
     * that sets one replaces the transformer that applies the response format of the structured output (see
     * {@link AbstractAgent#setResponseFormat}, used by the {@code jsonSchema} and {@code outputClass} options of the
     * langchain4j-agent component), and the model no longer gets the schema.
     * </p>
     *
     * @param  aiServicesCustomizer the customizer to apply to the AiServices builder
     * @return                      this configuration instance for method chaining
     */
    public AgentConfiguration withAiServicesCustomizer(Consumer<AiServices<?>> aiServicesCustomizer) {
        this.aiServicesCustomizer = aiServicesCustomizer;
        return this;
    }

    /**
     * Loads a guardrail class by its fully qualified name using reflection.
     *
     * <p>
     * This method attempts to load the specified class using {@link Class#forName(String)}. If the class cannot be
     * found, a warning is logged and {@code null} is returned.
     * </p>
     *
     * @param  className the fully qualified class name to load
     * @return           the loaded {@link Class} object, or {@code null} if the class could not be found
     */
    protected static Class<?> loadGuardrailClass(String className) {
        try {
            return Class.forName(className);
        } catch (ClassNotFoundException e) {
            LOG.warn("Failed to load guardrail class: {}", className, e);
            return null;
        }
    }
}
