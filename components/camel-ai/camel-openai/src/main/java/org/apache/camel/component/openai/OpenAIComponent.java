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
import org.apache.camel.Endpoint;
import org.apache.camel.SSLContextParametersAware;
import org.apache.camel.component.ai.tool.AiToolSearchSessions;
import org.apache.camel.spi.Metadata;
import org.apache.camel.spi.annotations.Component;
import org.apache.camel.support.DefaultComponent;

/**
 * LLM component for chat completion, embeddings, audio, and images using OpenAI-compatible APIs.
 * <p>
 * The {@code llm} scheme is registered alongside {@code openai}; both use the same component implementation.
 */
@Component("openai,llm")
public class OpenAIComponent extends DefaultComponent implements SSLContextParametersAware {

    private final AiToolSearchSessions toolSearchSessions = new AiToolSearchSessions();

    AiToolSearchSessions getToolSearchSessions() {
        return toolSearchSessions;
    }

    @Override
    protected void doStop() throws Exception {
        try {
            toolSearchSessions.clear();
        } finally {
            super.doStop();
        }
    }

    @Metadata(description = "The API key that the endpoints of this component use unless they set the apiKey option. "
                            + "When neither is set, the OPENAI_API_KEY environment variable and then the openai.api.key "
                            + "system property are used.",
              security = "secret")
    private String apiKey;

    @Metadata(description = "The base URL of the API that the endpoints of this component use unless they set the "
                            + "baseUrl option.",
              defaultValue = ClientOptions.PRODUCTION_URL)
    private String baseUrl = ClientOptions.PRODUCTION_URL;

    @Metadata(description = "The model that the chat-completion, responses and batch endpoints of this component use "
                            + "unless they set the model option.")
    private String model;

    @Metadata(description = "The model that the embeddings endpoints of this component use unless they set the "
                            + "embeddingModel option.")
    private String embeddingModel;

    @Metadata(description = "The model that the audio-transcription and audio-translation endpoints of this component "
                            + "use unless they set the audioModel option.")
    private String audioModel;

    @Metadata(label = "security", defaultValue = "false",
              description = "Enable usage of global SSL context parameters")
    private boolean useGlobalSslContextParameters;

    @Override
    protected Endpoint createEndpoint(String uri, String remaining, Map<String, Object> parameters) throws Exception {
        OpenAIConfiguration configuration = new OpenAIConfiguration();

        if (apiKey != null) {
            configuration.setApiKey(apiKey);
        }
        if (baseUrl != null) {
            configuration.setBaseUrl(baseUrl);
        }
        if (model != null) {
            configuration.setModel(model);
        }
        if (embeddingModel != null) {
            configuration.setEmbeddingModel(embeddingModel);
        }
        if (audioModel != null) {
            configuration.setAudioModel(audioModel);
        }

        OpenAIEndpoint endpoint = new OpenAIEndpoint(uri, this, configuration);
        // set the operation from the URI path (e.g., chat-completion)
        endpoint.setOperation(OpenAIOperations.fromValue(remaining));
        setProperties(endpoint, parameters);

        if (configuration.getSslContextParameters() == null) {
            configuration.setSslContextParameters(retrieveGlobalSslContextParameters());
        }

        return endpoint;
    }

    public String getApiKey() {
        return apiKey;
    }

    /**
     * The API key that the endpoints of this component use unless they set the apiKey option. When neither is set, the
     * OPENAI_API_KEY environment variable and then the openai.api.key system property are used.
     */
    public void setApiKey(String apiKey) {
        this.apiKey = apiKey;
    }

    public String getBaseUrl() {
        return baseUrl;
    }

    /**
     * The base URL of the API that the endpoints of this component use unless they set the baseUrl option.
     */
    public void setBaseUrl(String baseUrl) {
        this.baseUrl = baseUrl;
    }

    public String getModel() {
        return model;
    }

    /**
     * The model that the chat-completion, responses and batch endpoints of this component use unless they set the model
     * option.
     */
    public void setModel(String model) {
        this.model = model;
    }

    public String getEmbeddingModel() {
        return embeddingModel;
    }

    /**
     * The model that the embeddings endpoints of this component use unless they set the embeddingModel option.
     */
    public void setEmbeddingModel(String embeddingModel) {
        this.embeddingModel = embeddingModel;
    }

    public String getAudioModel() {
        return audioModel;
    }

    /**
     * The model that the audio-transcription and audio-translation endpoints of this component use unless they set the
     * audioModel option.
     */
    public void setAudioModel(String audioModel) {
        this.audioModel = audioModel;
    }

    @Override
    public boolean isUseGlobalSslContextParameters() {
        return useGlobalSslContextParameters;
    }

    /**
     * Enable usage of global SSL context parameters
     */
    @Override
    public void setUseGlobalSslContextParameters(boolean useGlobalSslContextParameters) {
        this.useGlobalSslContextParameters = useGlobalSslContextParameters;
    }
}
