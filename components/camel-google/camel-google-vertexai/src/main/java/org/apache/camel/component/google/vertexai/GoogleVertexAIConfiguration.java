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
package org.apache.camel.component.google.vertexai;

import com.google.cloud.aiplatform.v1.PredictionServiceClient;
import com.google.genai.Client;
import org.apache.camel.RuntimeCamelException;
import org.apache.camel.component.google.common.GoogleCommonConfiguration;
import org.apache.camel.spi.Metadata;
import org.apache.camel.spi.UriParam;
import org.apache.camel.spi.UriParams;
import org.apache.camel.spi.UriPath;

@UriParams
public class GoogleVertexAIConfiguration implements Cloneable, GoogleCommonConfiguration {

    @UriPath(label = "common",
             description = "The ID of the Google Cloud project to call Vertex AI in. It is the project of the GenAI"
                           + " client of the generate operations, and of the endpoint name of rawPredict and"
                           + " streamRawPredict.")
    @Metadata(required = true)
    private String projectId;

    @UriPath(label = "common",
             description = "The Google Cloud location of the Vertex AI endpoint, a region such as us-central1, or"
                           + " global. For rawPredict and streamRawPredict, global is replaced by us-east5, as the"
                           + " Prediction Service client needs a regional endpoint.")
    @Metadata(required = true)
    private String location;

    @UriPath(label = "common",
             description = "The ID of the model to call, such as gemini-2.5-flash for the generate operations, or the"
                           + " ID of the partner model with its version, as the Vertex AI Model Garden lists it, for"
                           + " rawPredict and streamRawPredict.")
    @Metadata(required = true)
    private String modelId;

    @UriParam(label = "common",
              description = "The location of the JSON key file of the service account that the Vertex AI clients use"
                            + " as credentials. It is loaded as a resource: the classpath:, file:, http: or https:"
                            + " prefix says where from, and a value without a prefix is looked up on the classpath"
                            + " first and then in the file system. When not set, the Application Default Credentials"
                            + " are used, for example from the GOOGLE_APPLICATION_CREDENTIALS environment variable."
                            + " Not used for a client set with the client or predictionServiceClient option.")
    private String serviceAccountKey;

    @UriParam(label = "producer",
              enums = "generateText,generateChat,generateChatStreaming,generateImage,generateEmbeddings,generateCode,generateMultimodal,rawPredict,streamRawPredict",
              description = "The operation to perform, generateText when not set. The CamelGoogleVertexAIOperation"
                            + " header overrides it. generateChat and generateCode send the same request as"
                            + " generateText. rawPredict and streamRawPredict call a partner model, such as Claude, or"
                            + " a custom model through the Prediction Service; the other operations use the Google"
                            + " GenAI client.")
    private GoogleVertexAIOperations operation;

    // ==================== Partner Model / rawPredict Configuration ====================

    @UriParam(label = "producer",
              description = "The publisher of the partner model, such as anthropic, meta or mistralai, for rawPredict"
                            + " and streamRawPredict, which fail without it. The request goes to the endpoint"
                            + " projects/{projectId}/locations/{location}/publishers/{publisher}/models/{modelId}. A"
                            + " plain text prompt is turned into a request in the format of the API of anthropic, meta"
                            + " or mistralai, and into a request with instances and parameters for any other"
                            + " publisher.")
    private String publisher;

    @UriParam(label = "producer",
              description = "The Anthropic API version, for rawPredict and streamRawPredict with publisher anthropic:"
                            + " it is added as anthropic_version to a request that has none. The"
                            + " CamelGoogleVertexAIAnthropicVersion header overrides it.",
              defaultValue = "vertex-2023-10-16")
    private String anthropicVersion = "vertex-2023-10-16";

    @UriParam(label = "producer",
              description = "The temperature, which controls the degree of randomness in token selection: lower"
                            + " values give less open-ended responses, higher values more diverse or creative ones."
                            + " The range depends on the model, such as 0.0 to 2.0 for Gemini and 0.0 to 1.0 for"
                            + " Claude. It is set in the GenerateContentConfig of generateText, generateChat,"
                            + " generateChatStreaming, generateCode and generateMultimodal, where the"
                            + " CamelGoogleVertexAITemperature header overrides it, and in the request that rawPredict"
                            + " and streamRawPredict build from a plain text prompt.",
              defaultValue = "0.7")
    private Float temperature = 0.7f;

    @UriParam(label = "producer",
              description = "The top-P value of nucleus sampling: tokens are selected from the most to the least"
                            + " probable until the sum of their probabilities equals this value. Lower values give"
                            + " less random responses. It is set in the GenerateContentConfig of generateText,"
                            + " generateChat, generateChatStreaming, generateCode and generateMultimodal, where the"
                            + " CamelGoogleVertexAITopP header overrides it, and in the request that rawPredict and"
                            + " streamRawPredict build from a plain text prompt for publisher anthropic or meta. Not"
                            + " set by default, so the model uses its own default (the newer Claude models do not"
                            + " accept both temperature and top-P).")
    private Float topP;

    @UriParam(label = "producer",
              description = "The top-K value: for each token selection step, the K tokens with the highest"
                            + " probabilities are sampled, then filtered by top-P, and the final token is selected"
                            + " with temperature sampling. Lower values give less random responses. It is set in the"
                            + " GenerateContentConfig of generateText, generateChat, generateChatStreaming,"
                            + " generateCode and generateMultimodal, where the CamelGoogleVertexAITopK header"
                            + " overrides it, and in the request that rawPredict and streamRawPredict build from a"
                            + " plain text prompt for publisher anthropic or meta.",
              defaultValue = "40")
    private Integer topK = 40;

    @UriParam(label = "producer",
              description = "The maximum number of tokens that can be generated in the response. It is set in the"
                            + " GenerateContentConfig of generateText, generateChat, generateChatStreaming,"
                            + " generateCode and generateMultimodal, where the CamelGoogleVertexAIMaxOutputTokens"
                            + " header overrides it, and in the request that rawPredict and streamRawPredict build"
                            + " from a plain text prompt.",
              defaultValue = "1024")
    private Integer maxOutputTokens = 1024;

    @UriParam(label = "producer",
              description = "The number of response variations (candidates) the model generates, for generateText,"
                            + " generateChat, generateChatStreaming, generateCode and generateMultimodal. The"
                            + " CamelGoogleVertexAIcandidateCount header overrides it. The body has the text of the"
                            + " first candidate only, while the CamelGoogleVertexAICandidatesTokenCount header counts"
                            + " the tokens of all of them.",
              defaultValue = "1")
    private Integer candidateCount = 1;

    @UriParam(label = "producer",
              description = "How generateChatStreaming returns the streamed response: complete gives the text of all"
                            + " the chunks joined, chunks gives a List with the text of each chunk. The"
                            + " CamelGoogleVertexAIStreamOutputMode header overrides it. streamRawPredict always joins"
                            + " the chunks.",
              defaultValue = "complete", enums = "complete,chunks")
    private String streamOutputMode = "complete";

    @UriParam(label = "producer",
              description = "Whether to ask the model for a JSON response: the response MIME type of the"
                            + " GenerateContentConfig is set to application/json, for generateText, generateChat,"
                            + " generateChatStreaming, generateCode and generateMultimodal. The prompt should ask for"
                            + " JSON as well, otherwise the behavior of the model is undefined. Not used by"
                            + " generateImage, generateEmbeddings, rawPredict and streamRawPredict.",
              defaultValue = "false")
    private boolean jsonMode;

    @UriParam(label = "advanced",
              description = "The Google GenAI Client for the generate operations, used in place of the one the"
                            + " endpoint creates from projectId, location and serviceAccountKey. The endpoint does not"
                            + " close a client set here.")
    @Metadata(autowired = true)
    private Client client;

    @UriParam(label = "advanced",
              description = "The PredictionServiceClient of the Vertex AI SDK (google-cloud-aiplatform) for"
                            + " rawPredict and streamRawPredict, used in place of the one the endpoint creates from"
                            + " location and serviceAccountKey. The endpoint does not close a client set here.")
    @Metadata(autowired = true)
    private PredictionServiceClient predictionServiceClient;

    public String getProjectId() {
        return projectId;
    }

    /**
     * The ID of the Google Cloud project to call Vertex AI in. It is the project of the GenAI client of the generate
     * operations, and of the endpoint name of rawPredict and streamRawPredict.
     */
    public void setProjectId(String projectId) {
        this.projectId = projectId;
    }

    public String getLocation() {
        return location;
    }

    /**
     * The Google Cloud location of the Vertex AI endpoint, a region such as us-central1, or global. For rawPredict and
     * streamRawPredict, global is replaced by us-east5, as the Prediction Service client needs a regional endpoint.
     */
    public void setLocation(String location) {
        this.location = location;
    }

    public String getModelId() {
        return modelId;
    }

    /**
     * The ID of the model to call, such as gemini-2.5-flash for the generate operations, or the ID of the partner model
     * with its version, as the Vertex AI Model Garden lists it, for rawPredict and streamRawPredict.
     */
    public void setModelId(String modelId) {
        this.modelId = modelId;
    }

    @Override
    public String getServiceAccountKey() {
        return serviceAccountKey;
    }

    /**
     * The location of the JSON key file of the service account that the Vertex AI clients use as credentials. It is
     * loaded as a resource: the classpath:, file:, http: or https: prefix says where from, and a value without a prefix
     * is looked up on the classpath first and then in the file system. When not set, the Application Default
     * Credentials are used, for example from the GOOGLE_APPLICATION_CREDENTIALS environment variable. Not used for a
     * client set with the client or predictionServiceClient option.
     */
    public void setServiceAccountKey(String serviceAccountKey) {
        this.serviceAccountKey = serviceAccountKey;
    }

    public GoogleVertexAIOperations getOperation() {
        return operation;
    }

    /**
     * The operation to perform, generateText when not set. The CamelGoogleVertexAIOperation header overrides it.
     * generateChat and generateCode send the same request as generateText. rawPredict and streamRawPredict call a
     * partner model, such as Claude, or a custom model through the Prediction Service; the other operations use the
     * Google GenAI client.
     */
    public void setOperation(GoogleVertexAIOperations operation) {
        this.operation = operation;
    }

    public Float getTemperature() {
        return temperature;
    }

    /**
     * The temperature, which controls the degree of randomness in token selection: lower values give less open-ended
     * responses, higher values more diverse or creative ones. The range depends on the model, such as 0.0 to 2.0 for
     * Gemini and 0.0 to 1.0 for Claude. It is set in the GenerateContentConfig of generateText, generateChat,
     * generateChatStreaming, generateCode and generateMultimodal, where the CamelGoogleVertexAITemperature header
     * overrides it, and in the request that rawPredict and streamRawPredict build from a plain text prompt.
     */
    public void setTemperature(Float temperature) {
        this.temperature = temperature;
    }

    public Float getTopP() {
        return topP;
    }

    /**
     * The top-P value of nucleus sampling: tokens are selected from the most to the least probable until the sum of
     * their probabilities equals this value. Lower values give less random responses. It is set in the
     * GenerateContentConfig of generateText, generateChat, generateChatStreaming, generateCode and generateMultimodal,
     * where the CamelGoogleVertexAITopP header overrides it, and in the request that rawPredict and streamRawPredict
     * build from a plain text prompt for publisher anthropic or meta. Not set by default, so the model uses its own
     * default (the newer Claude models do not accept both temperature and top-P).
     */
    public void setTopP(Float topP) {
        this.topP = topP;
    }

    public Integer getTopK() {
        return topK;
    }

    /**
     * The top-K value: for each token selection step, the K tokens with the highest probabilities are sampled, then
     * filtered by top-P, and the final token is selected with temperature sampling. Lower values give less random
     * responses. It is set in the GenerateContentConfig of generateText, generateChat, generateChatStreaming,
     * generateCode and generateMultimodal, where the CamelGoogleVertexAITopK header overrides it, and in the request
     * that rawPredict and streamRawPredict build from a plain text prompt for publisher anthropic or meta.
     */
    public void setTopK(Integer topK) {
        this.topK = topK;
    }

    public Integer getMaxOutputTokens() {
        return maxOutputTokens;
    }

    /**
     * The maximum number of tokens that can be generated in the response. It is set in the GenerateContentConfig of
     * generateText, generateChat, generateChatStreaming, generateCode and generateMultimodal, where the
     * CamelGoogleVertexAIMaxOutputTokens header overrides it, and in the request that rawPredict and streamRawPredict
     * build from a plain text prompt.
     */
    public void setMaxOutputTokens(Integer maxOutputTokens) {
        this.maxOutputTokens = maxOutputTokens;
    }

    public Integer getCandidateCount() {
        return candidateCount;
    }

    /**
     * The number of response variations (candidates) the model generates, for generateText, generateChat,
     * generateChatStreaming, generateCode and generateMultimodal. The CamelGoogleVertexAIcandidateCount header
     * overrides it. The body has the text of the first candidate only, while the
     * CamelGoogleVertexAICandidatesTokenCount header counts the tokens of all of them.
     */
    public void setCandidateCount(Integer candidateCount) {
        this.candidateCount = candidateCount;
    }

    public String getStreamOutputMode() {
        return streamOutputMode;
    }

    /**
     * How generateChatStreaming returns the streamed response: complete gives the text of all the chunks joined, chunks
     * gives a List with the text of each chunk. The CamelGoogleVertexAIStreamOutputMode header overrides it.
     * streamRawPredict always joins the chunks.
     */
    public void setStreamOutputMode(String streamOutputMode) {
        this.streamOutputMode = streamOutputMode;
    }

    public boolean isJsonMode() {
        return jsonMode;
    }

    /**
     * Whether to ask the model for a JSON response: the response MIME type of the GenerateContentConfig is set to
     * application/json, for generateText, generateChat, generateChatStreaming, generateCode and generateMultimodal. The
     * prompt should ask for JSON as well, otherwise the behavior of the model is undefined. Not used by generateImage,
     * generateEmbeddings, rawPredict and streamRawPredict.
     */
    public void setJsonMode(boolean jsonMode) {
        this.jsonMode = jsonMode;
    }

    public Client getClient() {
        return client;
    }

    /**
     * The Google GenAI Client for the generate operations, used in place of the one the endpoint creates from
     * projectId, location and serviceAccountKey. The endpoint does not close a client set here.
     */
    public void setClient(Client client) {
        this.client = client;
    }

    public PredictionServiceClient getPredictionServiceClient() {
        return predictionServiceClient;
    }

    /**
     * The PredictionServiceClient of the Vertex AI SDK (google-cloud-aiplatform) for rawPredict and streamRawPredict,
     * used in place of the one the endpoint creates from location and serviceAccountKey. The endpoint does not close a
     * client set here.
     */
    public void setPredictionServiceClient(PredictionServiceClient predictionServiceClient) {
        this.predictionServiceClient = predictionServiceClient;
    }

    public String getPublisher() {
        return publisher;
    }

    /**
     * The publisher of the partner model, such as anthropic, meta or mistralai, for rawPredict and streamRawPredict,
     * which fail without it. The request goes to the endpoint
     * projects/{projectId}/locations/{location}/publishers/{publisher}/models/{modelId}. A plain text prompt is turned
     * into a request in the format of the API of anthropic, meta or mistralai, and into a request with instances and
     * parameters for any other publisher.
     */
    public void setPublisher(String publisher) {
        this.publisher = publisher;
    }

    public String getAnthropicVersion() {
        return anthropicVersion;
    }

    /**
     * The Anthropic API version, for rawPredict and streamRawPredict with publisher anthropic: it is added as
     * anthropic_version to a request that has none. The CamelGoogleVertexAIAnthropicVersion header overrides it.
     */
    public void setAnthropicVersion(String anthropicVersion) {
        this.anthropicVersion = anthropicVersion;
    }

    public GoogleVertexAIConfiguration copy() {
        try {
            return (GoogleVertexAIConfiguration) super.clone();
        } catch (CloneNotSupportedException e) {
            throw new RuntimeCamelException(e);
        }
    }
}
