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

import java.util.List;
import java.util.Map;

import org.apache.camel.component.ai.tool.AiToolSearch;
import org.apache.camel.component.ai.tool.AiToolSearchStrategy;
import org.apache.camel.spi.Metadata;
import org.apache.camel.spi.UriParam;
import org.apache.camel.spi.UriParams;
import org.springframework.ai.chat.client.ChatClient;
import org.springframework.ai.chat.client.advisor.api.Advisor;
import org.springframework.ai.chat.memory.ChatMemory;
import org.springframework.ai.chat.model.ChatModel;
import org.springframework.ai.converter.StructuredOutputConverter;
import org.springframework.ai.embedding.EmbeddingModel;
import org.springframework.ai.session.SessionService;
import org.springframework.ai.tool.ToolCallback;
import org.springframework.ai.vectorstore.VectorStore;

@UriParams
public class SpringAiChatConfiguration implements Cloneable {

    @UriParam(description = "The Spring AI ChatClient that sends the requests, used as it is. The systemMessage, advisors, "
                            + "vectorStore, safeguardSensitiveWords, structuredOutputValidation and toolSearch options only "
                            + "apply when the component builds the ChatClient from chatModel, so they are not used with this "
                            + "option.")
    @Metadata(autowired = true)
    private ChatClient chatClient;

    @UriParam(description = "The Spring AI ChatModel that the component builds the ChatClient from, when chatClient is not "
                            + "set. With chatClient, it only names the model and its provider for GenAI observability.")
    @Metadata(autowired = true)
    private ChatModel chatModel;

    @UriParam(label = "advanced",
              description = "Spring AI ChatMemory for keeping the conversation history across requests. The component adds a "
                            + "MessageChatMemoryAdvisor to each request that has the CamelSpringAiChatConversationId header, "
                            + "which selects the conversation; the ChatMemory decides how many messages it keeps. Not used "
                            + "when sessionService is set or when the advisors option has a memory advisor.")
    @Metadata(autowired = true,
              deprecationNote = "Spring AI 2.1 deprecates ChatMemory for removal in Spring AI 3.0. Use sessionService.")
    @Deprecated
    private ChatMemory chatMemory;

    @UriParam(label = "advanced",
              description = "Spring AI SessionService for keeping the conversation history across requests, in a session."
                            + " The CamelSpringAiChatConversationId header selects the session, which is created on"
                            + " first use. Without the header, no memory is used. When it is set, sessionService is"
                            + " used instead of chatMemory and chatMemoryVectorStore.")
    @Metadata(autowired = true)
    private SessionService sessionService;

    @UriParam(label = "advanced", defaultValue = "20",
              description = "The number of the newest messages of the session that sessionService sends to the model,"
                            + " extended back to the start of their turn, so that a tool call is never sent without its"
                            + " result. The session keeps every message. 0 sends the whole session.")
    private int sessionMessageWindow = 20;

    @UriParam(label = "advanced",
              description = "Spring AI VectorStore for keeping the conversation history, with semantic search. The component "
                            + "adds a VectorStoreChatMemoryAdvisor to each request that has the "
                            + "CamelSpringAiChatConversationId header: it stores the user and assistant messages of the "
                            + "conversation in the vector store and adds the topK of them most similar to the user message to "
                            + "the system message. Not used when sessionService or chatMemory is set, or when the advisors "
                            + "option has a memory advisor.")
    private VectorStore chatMemoryVectorStore;

    @UriParam(defaultValue = "CHAT_SINGLE_MESSAGE",
              description = "The chat operation. CHAT_SINGLE_MESSAGE sends the body as the user message (text, a Spring AI "
                            + "Message or media). CHAT_SINGLE_MESSAGE_WITH_PROMPT renders the Spring AI PromptTemplate of the "
                            + "CamelSpringAiChatPromptTemplate header with the variables of the Map in the body, and sends all "
                            + "its messages. CHAT_MULTIPLE_MESSAGES sends the List of Spring AI Messages in the body (a String "
                            + "is a UserMessage), such as a conversation history.")
    @Metadata(required = true)
    private SpringAiChatOperations chatOperation = SpringAiChatOperations.CHAT_SINGLE_MESSAGE;

    @UriParam(label = "rag",
              description = "Spring AI VectorStore for retrieval augmented generation (RAG). The component adds a "
                            + "QuestionAnswerAdvisor, which searches the vector store with the text of the user message (topK, "
                            + "similarityThreshold) and adds the documents it finds to the user message. Only applies when the "
                            + "component builds the ChatClient from chatModel.")
    @Metadata(autowired = true)
    private VectorStore vectorStore;

    @UriParam(label = "rag", defaultValue = "5",
              description = "The number of documents that the QuestionAnswerAdvisor of vectorStore retrieves, and the number "
                            + "of past messages that the VectorStoreChatMemoryAdvisor of chatMemoryVectorStore retrieves. It "
                            + "must be 0 or more, and more than 0 with chatMemoryVectorStore.")
    private int topK = 5;

    @UriParam(label = "rag", defaultValue = "0.7",
              description = "The minimum similarity score, from 0 to 1, of the documents that the QuestionAnswerAdvisor of "
                            + "vectorStore retrieves. 0 accepts every document.")
    private double similarityThreshold = 0.7;

    @UriParam(label = "advanced",
              description = "The sampling temperature of the model: a higher value gives more random answers, a lower one "
                            + "more focused answers. The range depends on the model. Not set, the default of the model "
                            + "applies. The CamelSpringAiChatTemperature header overrides it.")
    private Double temperature;

    @UriParam(label = "advanced",
              description = "The maximum number of tokens that the model generates in its answer. Not set, the default of "
                            + "the model applies. The CamelSpringAiChatMaxTokens header overrides it.")
    private Integer maxTokens;

    @UriParam(label = "advanced",
              description = "The probability mass, from 0 to 1, of nucleus sampling (top-p): the model picks the next token "
                            + "only from the most likely tokens whose probabilities add up to this value. Not set, the default "
                            + "of the model applies. The CamelSpringAiChatTopP header overrides it.")
    private Double topP;

    @UriParam(label = "advanced",
              description = "The number of most likely tokens that the model picks the next token from (top-k sampling). Not "
                            + "every model supports it. Not set, the default of the model applies. The CamelSpringAiChatTopK "
                            + "header overrides it. Not to be confused with topK, which is for retrieval.")
    private Integer topKSampling;

    @UriParam(description = "The text of the user message that goes with a media body (byte[], File, Path, InputStream or "
                            + "WrappedFile). A media body without this text or the CamelSpringAiChatUserMessage header, which "
                            + "overrides it, fails. Not used with a text body.")
    private String userMessage;

    @UriParam(description = "The system message of every request, set as the default system text of the ChatClient that the "
                            + "component builds from chatModel, so it is not used with chatClient. The "
                            + "CamelSpringAiChatSystemMessage header replaces it for one request.")
    private String systemMessage;

    @UriParam(label = "advanced",
              description = "A Spring AI StructuredOutputConverter, such as BeanOutputConverter, MapOutputConverter or "
                            + "ListOutputConverter, that converts the answer of the model. Its format instructions are added "
                            + "to the user message, and the body is the converted object. It takes precedence over "
                            + "outputFormat; entityClass takes precedence over it.")
    @Metadata(autowired = true)
    private StructuredOutputConverter<?> structuredOutputConverter;

    @UriParam(label = "advanced",
              description = "Converts the answer of the model to structured output: BEAN to an object of outputClass "
                            + "(BeanOutputConverter), MAP to a Map (MapOutputConverter, from JSON) and LIST to a List of "
                            + "String (ListOutputConverter, from comma-separated values). The body is the converted object and "
                            + "the CamelSpringAiChatResponse header the text of the answer. Not case-sensitive. The "
                            + "CamelSpringAiChatOutputFormat header overrides it; structuredOutputConverter and entityClass "
                            + "take precedence.")
    private String outputFormat;

    @UriParam(label = "advanced",
              description = "The Java class that outputFormat BEAN converts the answer to; required for BEAN. "
                            + "structuredOutputValidation validates the answer against the JSON Schema of this class. The "
                            + "CamelSpringAiChatOutputClass header overrides it for the conversion.")
    private Class<?> outputClass;

    @UriParam(description = "Comma-separated tags of the ai-tool routes to offer to the model as tools: every request has "
                            + "the tools of the routes with one of these tags.")
    private String tags;

    @UriParam(label = "security",
              description = "Comma-separated words that block a request. The component adds a Spring AI SafeGuardAdvisor, "
                            + "which looks for each word in the text of all messages of the prompt (not case-sensitive, also "
                            + "inside other words) and, on a match, answers with safeguardFailureResponse without calling the "
                            + "model. It does not check the answer of the model. Only applies when the component builds the "
                            + "ChatClient from chatModel.")
    private String safeguardSensitiveWords;

    @UriParam(label = "security",
              description = "The answer that the SafeGuardAdvisor gives when the prompt contains one of "
                            + "safeguardSensitiveWords. Not set, Spring AI's default answer applies: I'm unable to respond to "
                            + "that due to sensitive content. Could we rephrase or discuss something else?")
    private String safeguardFailureResponse;

    @UriParam(label = "security,advanced",
              description = "The order of the SafeGuardAdvisor among the advisors: an advisor with a lower order runs first. "
                            + "Not set, Spring AI's default 0 applies.")
    private Integer safeguardOrder;

    @UriParam(label = "advanced",
              description = "Spring AI Advisors to add to the ChatClient that the component builds from chatModel, after its "
                            + "own advisors (SimpleLoggerAdvisor, SafeGuardAdvisor, QuestionAnswerAdvisor and "
                            + "StructuredOutputValidationAdvisor); Spring AI runs them by their order. Not used with "
                            + "chatClient. When the list has a memory advisor, such as the session advisors, the component "
                            + "adds no memory advisor of its own (sessionService, chatMemory or chatMemoryVectorStore).")
    @Metadata(autowired = false)
    private List<Advisor> advisors;

    @UriParam(label = "advanced",
              description = "The Java class to convert the answer of the model to, with ChatClient responseEntity: the model "
                            + "is asked for JSON of this class (BeanOutputConverter), and the body is the object. It takes "
                            + "precedence over outputFormat and structuredOutputConverter. When outputClass is not set, "
                            + "structuredOutputValidation validates against the JSON Schema of this class. The "
                            + "CamelSpringAiChatEntityClass header overrides it.")
    private Class<?> entityClass;

    @UriParam(label = "advanced",
              description = "Metadata (Spring AI Message metadata) to set on the user message that CHAT_SINGLE_MESSAGE "
                            + "builds from a text or media body. The CamelSpringAiChatUserMetadata header replaces it.")
    private Map<String, Object> userMetadata;

    @UriParam(label = "advanced",
              description = "Metadata (Spring AI Message metadata) to set on the system message of the systemMessage "
                            + "option and of the CamelSpringAiChatSystemMessage header. The CamelSpringAiChatSystemMetadata "
                            + "header replaces it for the system message of the CamelSpringAiChatSystemMessage header.")
    private Map<String, Object> systemMetadata;

    @UriParam(label = "rag", defaultValue = "Context:\\n\\{context}\\n\\nQuestion: \\{question}",
              description = "The template that adds the documents of the CamelSpringAiChatAugmentedData header to the user "
                            + "message: {context} stands for the texts of the documents, separated by a blank line, and "
                            + "{question} for the text of the user message. Only for CHAT_SINGLE_MESSAGE with a text body. "
                            + "vectorStore does not use it.")
    private String ragTemplate = "Context:\n{context}\n\nQuestion: {question}";

    @UriParam(label = "advanced", defaultValue = "1048576",
              description = "The maximum size in bytes of a File, Path, WrappedFile or InputStream body that is sent as "
                            + "media; a larger one fails the exchange. 0 or less means no limit. A byte[] body is not checked. "
                            + "The CamelSpringAiChatMaxFileSize header overrides it.")
    private long maxFileSize = 1024 * 1024; // 1MB default

    @UriParam(description = "Comma-separated tool names for selecting tools by name. Names are resolved against a "
                            + "ToolCallbackResolver bound in the registry (Spring Boot applications get Spring AI's "
                            + "auto-configured one), then against the tools discovered via tags and configured via "
                            + "toolCallbacks, and finally against a ToolCallback bound in the registry under that name. "
                            + "An unresolvable name fails the exchange.")
    private String toolNames;

    @UriParam(label = "advanced",
              description = "Spring AI ToolCallbacks to offer to the model as tools, next to the ai-tool routes of tags; a"
                            + " route tool with the same name takes precedence. For the @Tool methods of a bean, use"
                            + " List.of(MethodToolCallbackProvider.builder().toolObjects(bean).build().getToolCallbacks()).")
    @Metadata(autowired = true)
    private List<ToolCallback> toolCallbacks;

    @UriParam(label = "advanced",
              description = "Values for the Spring AI ToolContext that a tool receives when the model calls it, such as a "
                            + "@Tool method with a ToolContext parameter. The entries of the CamelSpringAiChatToolContext "
                            + "header are added to them and take precedence.")
    private Map<String, Object> toolContext;

    @UriParam(label = "advanced", defaultValue = "false",
              description = "Whether to validate the answer of the model against the JSON Schema of outputClass, or else "
                            + "entityClass, with a Spring AI StructuredOutputValidationAdvisor. While the answer is not valid, "
                            + "the advisor sends the request again with the validation errors added to the user message, up to "
                            + "structuredOutputValidationMaxAttempts times; after the last attempt, the last answer is used as "
                            + "it is. Needs the outputClass or entityClass option, and only applies when the component builds "
                            + "the ChatClient from chatModel.")
    private boolean structuredOutputValidation;

    @UriParam(label = "advanced", defaultValue = "3",
              description = "The number of times that the StructuredOutputValidationAdvisor of structuredOutputValidation "
                            + "sends the request again, after the first one, when the answer is not valid. 0 means no retry; a "
                            + "negative value fails.")
    private int structuredOutputValidationMaxAttempts = 3;

    @UriParam(prefix = "mcpServer.", multiValue = true, label = "advanced",
              description = "MCP server configurations. Define servers using prefix notation, where myServer stands for "
                            + "the name of the server: "
                            + "mcpServer.myServer.transportType=streamableHttp|stdio|sse (sse is deprecated), "
                            + "mcpServer.myServer.command=npx (stdio), "
                            + "mcpServer.myServer.args=arg1,arg2 (stdio, comma-separated), "
                            + "mcpServer.myServer.url=http://localhost:8080/mcp (streamableHttp/sse, the URL of the endpoint "
                            + "of the server, path included, such as http://localhost:8080/sse for sse), "
                            + "mcpServer.myServer.oauthProfile=myProfile (OAuth profile for HTTP auth, requires camel-oauth), "
                            + "mcpServer.myServer.protocolVersion=2025-06-18 (streamableHttp, the newest MCP protocol version "
                            + "to use, for an older server that refuses the version of the client). "
                            + "Avoid using MCP with this component and with camel-openai in the same application: the MCP"
                            + " SDK version of this component comes from Spring AI, and that of camel-openai from Camel,"
                            + " which can conflict.")
    private Map<String, Object> mcpServer;

    @UriParam(label = "advanced", defaultValue = "20",
              description = "Timeout in seconds for MCP operations including tool execution and initialization")
    private int mcpTimeout = 20;

    @UriParam(defaultValue = "false")
    @Metadata(label = "producer",
              description = "When true, route tools marked searchable and remote MCP tools are omitted from the initial "
                            + "model request and exposed through one synthetic search tool. Directly visible route tools "
                            + "and toolCallbacks stay in the request. Search is a visibility policy, not authorization. "
                            + "Enabling it does not skip MCP tools/list. Camel must build the ChatClient from chatModel.")
    private boolean toolSearch;

    @UriParam(defaultValue = "5")
    @Metadata(label = "producer",
              description = "Maximum number of tools returned by one tool search. Route and MCP tools are ranked together.")
    private int toolSearchMaxResults = AiToolSearch.DEFAULT_MAX_RESULTS;

    @UriParam(enums = "KEYWORD,VECTOR", defaultValue = "KEYWORD")
    @Metadata(label = "producer",
              description = "How tool search ranks route and MCP tools. 'KEYWORD' matches the tool name and description. "
                            + "'VECTOR' uses cosine similarity and requires toolSearchEmbeddingModel. Vector search "
                            + "does not fall back to keyword search.")
    private AiToolSearchStrategy toolSearchStrategy = AiToolSearchStrategy.KEYWORD;

    @UriParam
    @Metadata(label = "producer", autowired = true,
              description = "Spring AI embedding model used when toolSearchStrategy=VECTOR. Required for vector search.")
    private EmbeddingModel toolSearchEmbeddingModel;

    public ChatClient getChatClient() {
        return chatClient;
    }

    /**
     * The Spring AI ChatClient that sends the requests, used as it is. The systemMessage, advisors, vectorStore,
     * safeguardSensitiveWords, structuredOutputValidation and toolSearch options only apply when the component builds
     * the ChatClient from chatModel, so they are not used with this option.
     */
    public void setChatClient(ChatClient chatClient) {
        this.chatClient = chatClient;
    }

    public ChatModel getChatModel() {
        return chatModel;
    }

    /**
     * The Spring AI ChatModel that the component builds the ChatClient from, when chatClient is not set. With
     * chatClient, it only names the model and its provider for GenAI observability.
     */
    public void setChatModel(ChatModel chatModel) {
        this.chatModel = chatModel;
    }

    @Deprecated
    public ChatMemory getChatMemory() {
        return chatMemory;
    }

    /**
     * Spring AI ChatMemory for keeping the conversation history across requests. The component adds a
     * MessageChatMemoryAdvisor to each request that has the CamelSpringAiChatConversationId header, which selects the
     * conversation; the ChatMemory decides how many messages it keeps. Not used when sessionService is set or when the
     * advisors option has a memory advisor.
     *
     * @deprecated Spring AI 2.1 deprecates {@link ChatMemory} for removal in Spring AI 3.0. Use
     *             {@link #setSessionService(SessionService)}.
     */
    @Deprecated
    public void setChatMemory(ChatMemory chatMemory) {
        this.chatMemory = chatMemory;
    }

    public SessionService getSessionService() {
        return sessionService;
    }

    /**
     * Spring AI SessionService for keeping the conversation history across requests, in a session. The
     * CamelSpringAiChatConversationId header selects the session, which is created on first use. Without the header, no
     * memory is used. When it is set, sessionService is used instead of chatMemory and chatMemoryVectorStore.
     */
    public void setSessionService(SessionService sessionService) {
        this.sessionService = sessionService;
    }

    public int getSessionMessageWindow() {
        return sessionMessageWindow;
    }

    /**
     * The number of the newest messages of the session that sessionService sends to the model, extended back to the
     * start of their turn, so that a tool call is never sent without its result. The session keeps every message. 0
     * sends the whole session.
     */
    public void setSessionMessageWindow(int sessionMessageWindow) {
        this.sessionMessageWindow = sessionMessageWindow;
    }

    public VectorStore getChatMemoryVectorStore() {
        return chatMemoryVectorStore;
    }

    /**
     * Spring AI VectorStore for keeping the conversation history, with semantic search. The component adds a
     * VectorStoreChatMemoryAdvisor to each request that has the CamelSpringAiChatConversationId header: it stores the
     * user and assistant messages of the conversation in the vector store and adds the topK of them most similar to the
     * user message to the system message. Not used when sessionService or chatMemory is set, or when the advisors
     * option has a memory advisor.
     */
    public void setChatMemoryVectorStore(VectorStore chatMemoryVectorStore) {
        this.chatMemoryVectorStore = chatMemoryVectorStore;
    }

    public SpringAiChatOperations getChatOperation() {
        return chatOperation;
    }

    /**
     * The chat operation. CHAT_SINGLE_MESSAGE sends the body as the user message (text, a Spring AI Message or media).
     * CHAT_SINGLE_MESSAGE_WITH_PROMPT renders the Spring AI PromptTemplate of the CamelSpringAiChatPromptTemplate
     * header with the variables of the Map in the body, and sends all its messages. CHAT_MULTIPLE_MESSAGES sends the
     * List of Spring AI Messages in the body (a String is a UserMessage), such as a conversation history.
     */
    public void setChatOperation(SpringAiChatOperations chatOperation) {
        this.chatOperation = chatOperation;
    }

    public VectorStore getVectorStore() {
        return vectorStore;
    }

    /**
     * Spring AI VectorStore for retrieval augmented generation (RAG). The component adds a QuestionAnswerAdvisor, which
     * searches the vector store with the text of the user message (topK, similarityThreshold) and adds the documents it
     * finds to the user message. Only applies when the component builds the ChatClient from chatModel.
     */
    public void setVectorStore(VectorStore vectorStore) {
        this.vectorStore = vectorStore;
    }

    public int getTopK() {
        return topK;
    }

    /**
     * The number of documents that the QuestionAnswerAdvisor of vectorStore retrieves, and the number of past messages
     * that the VectorStoreChatMemoryAdvisor of chatMemoryVectorStore retrieves. It must be 0 or more, and more than 0
     * with chatMemoryVectorStore.
     */
    public void setTopK(int topK) {
        this.topK = topK;
    }

    public double getSimilarityThreshold() {
        return similarityThreshold;
    }

    /**
     * The minimum similarity score, from 0 to 1, of the documents that the QuestionAnswerAdvisor of vectorStore
     * retrieves. 0 accepts every document.
     */
    public void setSimilarityThreshold(double similarityThreshold) {
        this.similarityThreshold = similarityThreshold;
    }

    public Double getTemperature() {
        return temperature;
    }

    /**
     * The sampling temperature of the model: a higher value gives more random answers, a lower one more focused
     * answers. The range depends on the model. Not set, the default of the model applies. The
     * CamelSpringAiChatTemperature header overrides it.
     */
    public void setTemperature(Double temperature) {
        this.temperature = temperature;
    }

    public Integer getMaxTokens() {
        return maxTokens;
    }

    /**
     * The maximum number of tokens that the model generates in its answer. Not set, the default of the model applies.
     * The CamelSpringAiChatMaxTokens header overrides it.
     */
    public void setMaxTokens(Integer maxTokens) {
        this.maxTokens = maxTokens;
    }

    public Double getTopP() {
        return topP;
    }

    /**
     * The probability mass, from 0 to 1, of nucleus sampling (top-p): the model picks the next token only from the most
     * likely tokens whose probabilities add up to this value. Not set, the default of the model applies. The
     * CamelSpringAiChatTopP header overrides it.
     */
    public void setTopP(Double topP) {
        this.topP = topP;
    }

    public Integer getTopKSampling() {
        return topKSampling;
    }

    /**
     * The number of most likely tokens that the model picks the next token from (top-k sampling). Not every model
     * supports it. Not set, the default of the model applies. The CamelSpringAiChatTopK header overrides it. Not to be
     * confused with topK, which is for retrieval.
     */
    public void setTopKSampling(Integer topKSampling) {
        this.topKSampling = topKSampling;
    }

    public String getUserMessage() {
        return userMessage;
    }

    /**
     * The text of the user message that goes with a media body (byte[], File, Path, InputStream or WrappedFile). A
     * media body without this text or the CamelSpringAiChatUserMessage header, which overrides it, fails. Not used with
     * a text body.
     */
    public void setUserMessage(String userMessage) {
        this.userMessage = userMessage;
    }

    public String getSystemMessage() {
        return systemMessage;
    }

    /**
     * The system message of every request, set as the default system text of the ChatClient that the component builds
     * from chatModel, so it is not used with chatClient. The CamelSpringAiChatSystemMessage header replaces it for one
     * request.
     */
    public void setSystemMessage(String systemMessage) {
        this.systemMessage = systemMessage;
    }

    public StructuredOutputConverter<?> getStructuredOutputConverter() {
        return structuredOutputConverter;
    }

    /**
     * A Spring AI StructuredOutputConverter, such as BeanOutputConverter, MapOutputConverter or ListOutputConverter,
     * that converts the answer of the model. Its format instructions are added to the user message, and the body is the
     * converted object. It takes precedence over outputFormat; entityClass takes precedence over it.
     */
    public void setStructuredOutputConverter(StructuredOutputConverter<?> structuredOutputConverter) {
        this.structuredOutputConverter = structuredOutputConverter;
    }

    public String getOutputFormat() {
        return outputFormat;
    }

    /**
     * Converts the answer of the model to structured output: BEAN to an object of outputClass (BeanOutputConverter),
     * MAP to a Map (MapOutputConverter, from JSON) and LIST to a List of String (ListOutputConverter, from
     * comma-separated values). The body is the converted object and the CamelSpringAiChatResponse header the text of
     * the answer. Not case-sensitive. The CamelSpringAiChatOutputFormat header overrides it; structuredOutputConverter
     * and entityClass take precedence.
     */
    public void setOutputFormat(String outputFormat) {
        this.outputFormat = outputFormat;
    }

    public Class<?> getOutputClass() {
        return outputClass;
    }

    /**
     * The Java class that outputFormat BEAN converts the answer to; required for BEAN. structuredOutputValidation
     * validates the answer against the JSON Schema of this class. The CamelSpringAiChatOutputClass header overrides it
     * for the conversion.
     */
    public void setOutputClass(Class<?> outputClass) {
        this.outputClass = outputClass;
    }

    public String getTags() {
        return tags;
    }

    /**
     * Comma-separated tags of the ai-tool routes to offer to the model as tools: every request has the tools of the
     * routes with one of these tags.
     */
    public void setTags(String tags) {
        this.tags = tags;
    }

    public String getSafeguardSensitiveWords() {
        return safeguardSensitiveWords;
    }

    /**
     * Comma-separated words that block a request. The component adds a Spring AI SafeGuardAdvisor, which looks for each
     * word in the text of all messages of the prompt (not case-sensitive, also inside other words) and, on a match,
     * answers with safeguardFailureResponse without calling the model. It does not check the answer of the model. Only
     * applies when the component builds the ChatClient from chatModel.
     */
    public void setSafeguardSensitiveWords(String safeguardSensitiveWords) {
        this.safeguardSensitiveWords = safeguardSensitiveWords;
    }

    public String getSafeguardFailureResponse() {
        return safeguardFailureResponse;
    }

    /**
     * The answer that the SafeGuardAdvisor gives when the prompt contains one of safeguardSensitiveWords. Not set,
     * Spring AI's default answer applies: I'm unable to respond to that due to sensitive content. Could we rephrase or
     * discuss something else?
     */
    public void setSafeguardFailureResponse(String safeguardFailureResponse) {
        this.safeguardFailureResponse = safeguardFailureResponse;
    }

    public Integer getSafeguardOrder() {
        return safeguardOrder;
    }

    /**
     * The order of the SafeGuardAdvisor among the advisors: an advisor with a lower order runs first. Not set, Spring
     * AI's default 0 applies.
     */
    public void setSafeguardOrder(Integer safeguardOrder) {
        this.safeguardOrder = safeguardOrder;
    }

    public List<Advisor> getAdvisors() {
        return advisors;
    }

    /**
     * Spring AI Advisors to add to the ChatClient that the component builds from chatModel, after its own advisors
     * (SimpleLoggerAdvisor, SafeGuardAdvisor, QuestionAnswerAdvisor and StructuredOutputValidationAdvisor); Spring AI
     * runs them by their order. Not used with chatClient. When the list has a memory advisor, such as the session
     * advisors, the component adds no memory advisor of its own (sessionService, chatMemory or chatMemoryVectorStore).
     */
    public void setAdvisors(List<Advisor> advisors) {
        this.advisors = advisors;
    }

    public Class<?> getEntityClass() {
        return entityClass;
    }

    /**
     * The Java class to convert the answer of the model to, with ChatClient responseEntity: the model is asked for JSON
     * of this class (BeanOutputConverter), and the body is the object. It takes precedence over outputFormat and
     * structuredOutputConverter. When outputClass is not set, structuredOutputValidation validates against the JSON
     * Schema of this class. The CamelSpringAiChatEntityClass header overrides it.
     */
    public void setEntityClass(Class<?> entityClass) {
        this.entityClass = entityClass;
    }

    public Map<String, Object> getUserMetadata() {
        return userMetadata;
    }

    /**
     * Metadata (Spring AI Message metadata) to set on the user message that CHAT_SINGLE_MESSAGE builds from a text or
     * media body. The CamelSpringAiChatUserMetadata header replaces it.
     */
    public void setUserMetadata(Map<String, Object> userMetadata) {
        this.userMetadata = userMetadata;
    }

    public Map<String, Object> getSystemMetadata() {
        return systemMetadata;
    }

    /**
     * Metadata (Spring AI Message metadata) to set on the system message of the systemMessage option and of the
     * CamelSpringAiChatSystemMessage header. The CamelSpringAiChatSystemMetadata header replaces it for the system
     * message of the CamelSpringAiChatSystemMessage header.
     */
    public void setSystemMetadata(Map<String, Object> systemMetadata) {
        this.systemMetadata = systemMetadata;
    }

    public String getRagTemplate() {
        return ragTemplate;
    }

    /**
     * The template that adds the documents of the CamelSpringAiChatAugmentedData header to the user message: {context}
     * stands for the texts of the documents, separated by a blank line, and {question} for the text of the user
     * message. Only for CHAT_SINGLE_MESSAGE with a text body. vectorStore does not use it.
     */
    public void setRagTemplate(String ragTemplate) {
        this.ragTemplate = ragTemplate;
    }

    public long getMaxFileSize() {
        return maxFileSize;
    }

    /**
     * The maximum size in bytes of a File, Path, WrappedFile or InputStream body that is sent as media; a larger one
     * fails the exchange. 0 or less means no limit. A byte[] body is not checked. The CamelSpringAiChatMaxFileSize
     * header overrides it.
     */
    public void setMaxFileSize(long maxFileSize) {
        this.maxFileSize = maxFileSize;
    }

    public String getToolNames() {
        return toolNames;
    }

    /**
     * Comma-separated tool names for selecting tools by name. Names are resolved against a ToolCallbackResolver bound
     * in the registry (Spring Boot applications get Spring AI's auto-configured one), then against the tools discovered
     * via tags and configured via toolCallbacks, and finally against a ToolCallback bound in the registry under that
     * name. An unresolvable name fails the exchange.
     */
    public void setToolNames(String toolNames) {
        this.toolNames = toolNames;
    }

    public List<ToolCallback> getToolCallbacks() {
        return toolCallbacks;
    }

    /**
     * Spring AI ToolCallbacks to offer to the model as tools, next to the ai-tool routes of tags; a route tool with the
     * same name takes precedence. For the &#64;Tool methods of a bean, use
     * List.of(MethodToolCallbackProvider.builder().toolObjects(bean).build().getToolCallbacks()).
     */
    public void setToolCallbacks(List<ToolCallback> toolCallbacks) {
        this.toolCallbacks = toolCallbacks;
    }

    public Map<String, Object> getToolContext() {
        return toolContext;
    }

    /**
     * Values for the Spring AI ToolContext that a tool receives when the model calls it, such as a &#64;Tool method
     * with a ToolContext parameter. The entries of the CamelSpringAiChatToolContext header are added to them and take
     * precedence.
     */
    public void setToolContext(Map<String, Object> toolContext) {
        this.toolContext = toolContext;
    }

    public Map<String, Object> getMcpServer() {
        return mcpServer;
    }

    /**
     * MCP server configurations. Define servers using prefix notation, where myServer stands for the name of the
     * server: mcpServer.myServer.transportType=streamableHttp|stdio|sse (sse is deprecated),
     * mcpServer.myServer.command=npx (stdio), mcpServer.myServer.args=arg1,arg2 (stdio, comma-separated),
     * mcpServer.myServer.url=http://localhost:8080/mcp (streamableHttp/sse, the URL of the endpoint of the server, path
     * included, such as http://localhost:8080/sse for sse), mcpServer.myServer.oauthProfile=myProfile (OAuth profile
     * for HTTP auth, requires camel-oauth), mcpServer.myServer.protocolVersion=2025-06-18 (streamableHttp, the newest
     * MCP protocol version to use, for an older server that refuses the version of the client). Avoid using MCP with
     * this component and with camel-openai in the same application: the MCP SDK version of this component comes from
     * Spring AI, and that of camel-openai from Camel, which can conflict.
     */
    public void setMcpServer(Map<String, Object> mcpServer) {
        this.mcpServer = mcpServer;
    }

    public int getMcpTimeout() {
        return mcpTimeout;
    }

    /**
     * Timeout in seconds for MCP operations including tool execution and initialization
     */
    public void setMcpTimeout(int mcpTimeout) {
        this.mcpTimeout = mcpTimeout;
    }

    public boolean isStructuredOutputValidation() {
        return structuredOutputValidation;
    }

    /**
     * Whether to validate the answer of the model against the JSON Schema of outputClass, or else entityClass, with a
     * Spring AI StructuredOutputValidationAdvisor. While the answer is not valid, the advisor sends the request again
     * with the validation errors added to the user message, up to structuredOutputValidationMaxAttempts times; after
     * the last attempt, the last answer is used as it is. Needs the outputClass or entityClass option, and only applies
     * when the component builds the ChatClient from chatModel.
     */
    public void setStructuredOutputValidation(boolean structuredOutputValidation) {
        this.structuredOutputValidation = structuredOutputValidation;
    }

    public int getStructuredOutputValidationMaxAttempts() {
        return structuredOutputValidationMaxAttempts;
    }

    /**
     * The number of times that the StructuredOutputValidationAdvisor of structuredOutputValidation sends the request
     * again, after the first one, when the answer is not valid. 0 means no retry; a negative value fails.
     */
    public void setStructuredOutputValidationMaxAttempts(int structuredOutputValidationMaxAttempts) {
        this.structuredOutputValidationMaxAttempts = structuredOutputValidationMaxAttempts;
    }

    public boolean isToolSearch() {
        return toolSearch;
    }

    /**
     * When true, route tools marked searchable and remote MCP tools are omitted from the initial model request and
     * exposed through one synthetic search tool. Directly visible route tools and toolCallbacks stay in the request.
     * Search is a visibility policy, not authorization. Enabling it does not skip MCP tools/list. Camel must build the
     * ChatClient from chatModel.
     */
    public void setToolSearch(boolean toolSearch) {
        this.toolSearch = toolSearch;
    }

    public int getToolSearchMaxResults() {
        return toolSearchMaxResults;
    }

    /**
     * Maximum number of tools returned by one tool search. Route and MCP tools are ranked together.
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

    public EmbeddingModel getToolSearchEmbeddingModel() {
        return toolSearchEmbeddingModel;
    }

    /**
     * Spring AI embedding model used when toolSearchStrategy=VECTOR. Required for vector search.
     */
    public void setToolSearchEmbeddingModel(EmbeddingModel toolSearchEmbeddingModel) {
        this.toolSearchEmbeddingModel = toolSearchEmbeddingModel;
    }

    public SpringAiChatConfiguration copy() {
        try {
            return (SpringAiChatConfiguration) clone();
        } catch (CloneNotSupportedException e) {
            throw new RuntimeException(e);
        }
    }
}
