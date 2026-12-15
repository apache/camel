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
package org.apache.camel.component.langchain4j.chat;

import java.time.Duration;
import java.util.Map;

import dev.langchain4j.model.chat.ChatModel;
import dev.langchain4j.model.chat.request.ResponseFormat;
import org.apache.camel.RuntimeCamelException;
import org.apache.camel.component.langchain4j.core.LangChain4jModelFactory;
import org.apache.camel.spi.Configurer;
import org.apache.camel.spi.Metadata;
import org.apache.camel.spi.UriParam;
import org.apache.camel.spi.UriParams;

@Configurer
@UriParams
public class LangChain4jChatConfiguration implements Cloneable {

    @UriParam(description = "What the producer sends to the chat model. CHAT_SINGLE_MESSAGE sends the body as one"
                            + " message: a ChatMessage as it is, any other body as the text of a UserMessage."
                            + " CHAT_SINGLE_MESSAGE_WITH_PROMPT fills the PromptTemplate in the"
                            + " CamelLangChain4jChatPromptTemplate header with the variables of the Map body, and sends"
                            + " the result as a UserMessage. CHAT_MULTIPLE_MESSAGES sends the List of ChatMessage in the"
                            + " body in one request, such as a SystemMessage and the conversation so far.")
    @Metadata(required = true, defaultValue = "CHAT_SINGLE_MESSAGE")
    private LangChain4jChatOperations chatOperation = LangChain4jChatOperations.CHAT_SINGLE_MESSAGE;

    @UriParam(label = "advanced",
              description = "The LangChain4j ChatModel that answers the messages, such as an OpenAiChatModel or"
                            + " OllamaChatModel bean. Autowired when the registry has exactly one ChatModel. When it is"
                            + " not set, the model is created from provider or customProvider; with neither, the"
                            + " producer fails to start.")
    @Metadata(autowired = true)
    private ChatModel chatModel;

    @UriParam(label = "producer",
              description = "The LangChain4j response format to request from the model. Supply a"
                            + " ResponseFormat bean, for example one containing a JSON Schema, by"
                            + " referencing it from the endpoint (responseFormat=#myResponseFormat).")
    private ResponseFormat responseFormat;

    @UriParam(label = "producer")
    @Metadata(description = "A JSON schema (a JSON object) that the answer must follow (structured output), sent as a JSON"
                            + " response format. Inline JSON, or a resource such as resource:classpath:schema.json. Camel"
                            + " does not validate the answer against it. Cannot be combined with responseFormat.",
              supportFileReference = true, largeInput = true, inputLanguage = "json")
    private String jsonSchema;

    @UriParam(label = "model", enums = LangChain4jModelFactory.Provider.NAMES,
              description = "The LangChain4j provider of the chat model, to create the model from the options here"
                            + " (modelName, baseUrl, apiKey, temperature, timeout, and provider-specific model.*"
                            + " properties) instead of a ChatModel bean. The LangChain4j module of the provider"
                            + " (dev.langchain4j:langchain4j-ollama, ...) must be on the classpath; the Camel CLI"
                            + " downloads it. Endpoints with the same model options share one model. Ignored when"
                            + " chatModel is set, also when it is autowired. For a provider not listed, set"
                            + " customProvider instead.")
    private String provider;
    @UriParam(label = "model,advanced",
              description = "The fully qualified class name of the LangChain4j chat model class of a provider that is"
                            + " not listed in provider (dev.langchain4j.model.jlama.JlamaChatModel), created from the"
                            + " options here through its static builder() as a listed provider is. Set either provider"
                            + " or customProvider; setting both fails.")
    private String customProvider;
    @UriParam(label = "model",
              description = "The name of the model at the provider (qwen2.5, gpt-4o-mini, ...), when the model is"
                            + " created from the provider. It is set under the name that the builder of the provider"
                            + " uses for it, such as modelId on Hugging Face.")
    private String modelName;
    @UriParam(label = "model",
              description = "The URL of the provider's API (http://localhost:11434 for a local Ollama), when the model"
                            + " is created from the provider. Ollama has no default and needs it; OpenAI uses"
                            + " https://api.openai.com/v1 when it is not set.")
    private String baseUrl;
    @UriParam(label = "model,security", secret = true,
              description = "The API key or access token of the provider, when the model is created from the provider"
                            + " (set as accessToken on Hugging Face and gitHubToken on GitHub Models). Setting it for a"
                            + " provider that has none, such as Ollama, fails.")
    private String apiKey;
    @UriParam(label = "model",
              description = "The sampling temperature of the model, when the model is created from the provider:"
                            + " lower values give more focused and repeatable answers, higher values more varied ones."
                            + " The accepted range depends on the provider (0.0 to 2.0 on OpenAI). The provider's"
                            + " default when not set.")
    private Double temperature;
    @UriParam(label = "model",
              description = "The timeout of the HTTP requests to the provider (30s, 2m), when the model is created"
                            + " from the provider. OpenAI and Ollama use it as both the connect and the read timeout;"
                            + " when it is not set, they wait 15 seconds to connect and 60 seconds for the answer.")
    private Duration timeout;
    @UriParam(label = "model,advanced", prefix = "model.", multiValue = true,
              description = "Provider-specific properties of the model, set on the model's builder as they are"
                            + " (model.numPredict=512 for Ollama, model.maxTokens=1024 for OpenAI), when the model is"
                            + " created from the provider. A property that the builder does not have fails when the"
                            + " endpoint is created.")
    private Map<String, Object> modelProperties;

    public LangChain4jChatConfiguration() {
    }

    public LangChain4jChatOperations getChatOperation() {
        return chatOperation;
    }

    /**
     * What the producer sends to the chat model. CHAT_SINGLE_MESSAGE sends the body as one message: a ChatMessage as it
     * is, any other body as the text of a UserMessage. CHAT_SINGLE_MESSAGE_WITH_PROMPT fills the PromptTemplate in the
     * CamelLangChain4jChatPromptTemplate header with the variables of the Map body, and sends the result as a
     * UserMessage. CHAT_MULTIPLE_MESSAGES sends the List of ChatMessage in the body in one request, such as a
     * SystemMessage and the conversation so far.
     */
    public void setChatOperation(LangChain4jChatOperations chatOperation) {
        this.chatOperation = chatOperation;
    }

    public ChatModel getChatModel() {
        return chatModel;
    }

    /**
     * The LangChain4j ChatModel that answers the messages, such as an OpenAiChatModel or OllamaChatModel bean.
     * Autowired when the registry has exactly one ChatModel. When it is not set, the model is created from provider or
     * customProvider; with neither, the producer fails to start.
     */
    public void setChatModel(ChatModel chatModel) {
        this.chatModel = chatModel;
    }

    public ResponseFormat getResponseFormat() {
        return responseFormat;
    }

    /**
     * The LangChain4j response format to request from the model. Supply a ResponseFormat bean, for example one
     * containing a JSON Schema, by referencing it from the endpoint (responseFormat=#myResponseFormat).
     */
    public void setResponseFormat(ResponseFormat responseFormat) {
        this.responseFormat = responseFormat;
    }

    public String getJsonSchema() {
        return jsonSchema;
    }

    /**
     * A JSON schema (a JSON object) that the answer must follow (structured output), sent as a JSON response format.
     * Inline JSON, or a resource such as resource:classpath:schema.json. Camel does not validate the answer against it.
     * Cannot be combined with responseFormat.
     */
    public void setJsonSchema(String jsonSchema) {
        this.jsonSchema = jsonSchema;
    }

    public String getProvider() {
        return provider;
    }

    /**
     * The LangChain4j provider of the chat model, to create the model from the options here (modelName, baseUrl,
     * apiKey, temperature, timeout, and provider-specific model.* properties) instead of a ChatModel bean. The
     * LangChain4j module of the provider (dev.langchain4j:langchain4j-ollama, ...) must be on the classpath; the Camel
     * CLI downloads it. Endpoints with the same model options share one model. Ignored when chatModel is set, also when
     * it is autowired. For a provider not listed, set customProvider instead.
     */
    public void setProvider(String provider) {
        this.provider = provider;
    }

    public String getCustomProvider() {
        return customProvider;
    }

    /**
     * The fully qualified class name of the LangChain4j chat model class of a provider that is not listed in provider
     * (dev.langchain4j.model.jlama.JlamaChatModel), created from the options here through its static builder() as a
     * listed provider is. Set either provider or customProvider; setting both fails.
     */
    public void setCustomProvider(String customProvider) {
        this.customProvider = customProvider;
    }

    public String getModelName() {
        return modelName;
    }

    /**
     * The name of the model at the provider (qwen2.5, gpt-4o-mini, ...), when the model is created from the provider.
     * It is set under the name that the builder of the provider uses for it, such as modelId on Hugging Face.
     */
    public void setModelName(String modelName) {
        this.modelName = modelName;
    }

    public String getBaseUrl() {
        return baseUrl;
    }

    /**
     * The URL of the provider's API (http://localhost:11434 for a local Ollama), when the model is created from the
     * provider. Ollama has no default and needs it; OpenAI uses https://api.openai.com/v1 when it is not set.
     */
    public void setBaseUrl(String baseUrl) {
        this.baseUrl = baseUrl;
    }

    public String getApiKey() {
        return apiKey;
    }

    /**
     * The API key or access token of the provider, when the model is created from the provider (set as accessToken on
     * Hugging Face and gitHubToken on GitHub Models). Setting it for a provider that has none, such as Ollama, fails.
     */
    public void setApiKey(String apiKey) {
        this.apiKey = apiKey;
    }

    public Double getTemperature() {
        return temperature;
    }

    /**
     * The sampling temperature of the model, when the model is created from the provider: lower values give more
     * focused and repeatable answers, higher values more varied ones. The accepted range depends on the provider (0.0
     * to 2.0 on OpenAI). The provider's default when not set.
     */
    public void setTemperature(Double temperature) {
        this.temperature = temperature;
    }

    public Duration getTimeout() {
        return timeout;
    }

    /**
     * The timeout of the HTTP requests to the provider (30s, 2m), when the model is created from the provider. OpenAI
     * and Ollama use it as both the connect and the read timeout; when it is not set, they wait 15 seconds to connect
     * and 60 seconds for the answer.
     */
    public void setTimeout(Duration timeout) {
        this.timeout = timeout;
    }

    public Map<String, Object> getModelProperties() {
        return modelProperties;
    }

    /**
     * Provider-specific properties of the model, set on the model's builder as they are (model.numPredict=512 for
     * Ollama, model.maxTokens=1024 for OpenAI), when the model is created from the provider. A property that the
     * builder does not have fails when the endpoint is created.
     */
    public void setModelProperties(Map<String, Object> modelProperties) {
        this.modelProperties = modelProperties;
    }

    /**
     * The model to create from the provider, or null when no provider is set.
     */
    public LangChain4jModelFactory.ModelSpec modelSpec() {
        if (provider == null && customProvider == null) {
            return null;
        }
        return new LangChain4jModelFactory.ModelSpec(
                provider, customProvider, modelName, baseUrl, apiKey, temperature, timeout,
                modelProperties != null ? Map.copyOf(modelProperties) : null);
    }

    public LangChain4jChatConfiguration copy() {
        try {
            return (LangChain4jChatConfiguration) super.clone();
        } catch (CloneNotSupportedException e) {
            throw new RuntimeCamelException(e);
        }
    }
}
