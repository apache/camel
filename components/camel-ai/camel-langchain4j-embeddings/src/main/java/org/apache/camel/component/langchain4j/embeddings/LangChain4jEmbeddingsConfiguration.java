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
package org.apache.camel.component.langchain4j.embeddings;

import java.time.Duration;
import java.util.Map;

import dev.langchain4j.model.embedding.EmbeddingModel;
import org.apache.camel.RuntimeCamelException;
import org.apache.camel.component.langchain4j.core.LangChain4jModelFactory;
import org.apache.camel.spi.Configurer;
import org.apache.camel.spi.Metadata;
import org.apache.camel.spi.UriParam;
import org.apache.camel.spi.UriParams;

@Configurer
@UriParams
public class LangChain4jEmbeddingsConfiguration implements Cloneable {

    @UriParam(description = "The LangChain4j EmbeddingModel that computes the embeddings, such as an OpenAiEmbeddingModel"
                            + " or OllamaEmbeddingModel bean. Autowired when the registry has exactly one"
                            + " EmbeddingModel. When it is not set, the model is created from provider or"
                            + " customProvider; with neither, the producer fails to start.")
    @Metadata(autowired = true)
    private EmbeddingModel embeddingModel;

    @UriParam(label = "model", enums = LangChain4jModelFactory.Provider.NAMES,
              description = "The LangChain4j provider of the embedding model, to create the model from the options"
                            + " here (modelName, baseUrl, apiKey, timeout, and provider-specific model.* properties)"
                            + " instead of an EmbeddingModel bean. The LangChain4j module of the provider"
                            + " (dev.langchain4j:langchain4j-ollama, ...) must be on the classpath; the Camel CLI"
                            + " downloads it. anthropic has no embedding model and fails. Endpoints with the same model"
                            + " options share one model. Ignored when embeddingModel is set, also when it is"
                            + " autowired. For a provider not listed, set customProvider instead.")
    private String provider;
    @UriParam(label = "model,advanced",
              description = "The fully qualified class name of the LangChain4j embedding model class of a provider that"
                            + " is not listed in provider (dev.langchain4j.model.jlama.JlamaEmbeddingModel), created"
                            + " from the options here through its static builder() as a listed provider is. The class"
                            + " must implement EmbeddingModel. Set either provider or customProvider; setting both"
                            + " fails.")
    private String customProvider;
    @UriParam(label = "model",
              description = "The name of the embedding model at the provider (nomic-embed-text, text-embedding-3-small,"
                            + " ...), when the model is created from the provider. It is set under the name that the"
                            + " builder of the provider uses for it, such as modelId on Hugging Face. Ollama has no"
                            + " default and needs it.")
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
              description = "The sampling temperature, which embedding models do not use: the builders of the"
                            + " embedding models of OpenAI, Ollama, Azure OpenAI, Gemini and Hugging Face have no"
                            + " temperature, so setting it fails when the endpoint is created. It only works with a"
                            + " model class whose builder has a temperature.")
    private Double temperature;
    @UriParam(label = "model",
              description = "The timeout of the HTTP requests to the provider (30s, 2m), when the model is created"
                            + " from the provider. OpenAI and Ollama use it as both the connect and the read timeout;"
                            + " when it is not set, they wait 15 seconds to connect and 60 seconds for the response.")
    private Duration timeout;
    @UriParam(label = "model,advanced", prefix = "model.", multiValue = true,
              description = "Provider-specific properties of the embedding model, set on the model's builder as they"
                            + " are (model.dimensions=512 to shorten the vectors of an OpenAI text-embedding-3 model,"
                            + " model.maxRetries=5), when the model is created from the provider. A property that the"
                            + " builder does not have fails when the endpoint is created.")
    private Map<String, Object> modelProperties;

    public EmbeddingModel getEmbeddingModel() {
        return embeddingModel;
    }

    /**
     * The LangChain4j EmbeddingModel that computes the embeddings, such as an OpenAiEmbeddingModel or
     * OllamaEmbeddingModel bean. Autowired when the registry has exactly one EmbeddingModel. When it is not set, the
     * model is created from provider or customProvider; with neither, the producer fails to start.
     */
    public void setEmbeddingModel(EmbeddingModel embeddingModel) {
        this.embeddingModel = embeddingModel;
    }

    public String getProvider() {
        return provider;
    }

    /**
     * The LangChain4j provider of the embedding model, to create the model from the options here (modelName, baseUrl,
     * apiKey, timeout, and provider-specific model.* properties) instead of an EmbeddingModel bean. The LangChain4j
     * module of the provider (dev.langchain4j:langchain4j-ollama, ...) must be on the classpath; the Camel CLI
     * downloads it. anthropic has no embedding model and fails. Endpoints with the same model options share one model.
     * Ignored when embeddingModel is set, also when it is autowired. For a provider not listed, set customProvider
     * instead.
     */
    public void setProvider(String provider) {
        this.provider = provider;
    }

    public String getCustomProvider() {
        return customProvider;
    }

    /**
     * The fully qualified class name of the LangChain4j embedding model class of a provider that is not listed in
     * provider (dev.langchain4j.model.jlama.JlamaEmbeddingModel), created from the options here through its static
     * builder() as a listed provider is. The class must implement EmbeddingModel. Set either provider or
     * customProvider; setting both fails.
     */
    public void setCustomProvider(String customProvider) {
        this.customProvider = customProvider;
    }

    public String getModelName() {
        return modelName;
    }

    /**
     * The name of the embedding model at the provider (nomic-embed-text, text-embedding-3-small, ...), when the model
     * is created from the provider. It is set under the name that the builder of the provider uses for it, such as
     * modelId on Hugging Face. Ollama has no default and needs it.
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
     * The sampling temperature, which embedding models do not use: the builders of the embedding models of OpenAI,
     * Ollama, Azure OpenAI, Gemini and Hugging Face have no temperature, so setting it fails when the endpoint is
     * created. It only works with a model class whose builder has a temperature.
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
     * and 60 seconds for the response.
     */
    public void setTimeout(Duration timeout) {
        this.timeout = timeout;
    }

    public Map<String, Object> getModelProperties() {
        return modelProperties;
    }

    /**
     * Provider-specific properties of the embedding model, set on the model's builder as they are (model.dimensions=512
     * to shorten the vectors of an OpenAI text-embedding-3 model, model.maxRetries=5), when the model is created from
     * the provider. A property that the builder does not have fails when the endpoint is created.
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

    public LangChain4jEmbeddingsConfiguration copy() {
        try {
            return (LangChain4jEmbeddingsConfiguration) super.clone();
        } catch (CloneNotSupportedException e) {
            throw new RuntimeCamelException(e);
        }
    }
}
