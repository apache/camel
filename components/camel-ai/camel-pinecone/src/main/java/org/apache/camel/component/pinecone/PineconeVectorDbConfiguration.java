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
package org.apache.camel.component.pinecone;

import io.pinecone.clients.Pinecone;
import org.apache.camel.RuntimeCamelException;
import org.apache.camel.spi.Configurer;
import org.apache.camel.spi.Metadata;
import org.apache.camel.spi.UriParam;
import org.apache.camel.spi.UriParams;

@Configurer
@UriParams
public class PineconeVectorDbConfiguration implements Cloneable {

    private static final String NOT_WITH_CLIENT
            = " Not used when a Pinecone client is set with PineconeVectorDbConfiguration.setClient().";

    @Metadata
    @UriParam(label = "producer",
              description = "The action to perform. The CamelPineconeAction header, when set, wins over this option.")
    private PineconeVectorDbAction action;

    @Metadata(label = "security", security = "secret")
    @UriParam(description = "The API key of the Pinecone project. The client sends it in the Api-Key header of the control"
                            + " plane (REST) requests and in the api-key metadata of the data plane (gRPC) requests. Required:"
                            + " without it, the producer fails to start."
                            + NOT_WITH_CLIENT)
    private String token;

    @Metadata(label = "advanced", autowired = true)
    private Pinecone client;

    @UriParam(label = "producer",
              description = "The name of the index that the action works on, the index that CREATE_SERVERLESS_INDEX and"
                            + " CREATE_POD_INDEX create, or the source index of CREATE_COLLECTION. DELETE_COLLECTION does not"
                            + " use it. The CamelPineconeIndexName header, when set, wins over this option.")
    private String indexName;

    @UriParam(label = "producer",
              description = "The similarity metric of the index that CREATE_SERVERLESS_INDEX and CREATE_POD_INDEX create:"
                            + " cosine, euclidean or dotproduct, in lower case. CREATE_SERVERLESS_INDEX requires it,"
                            + " CREATE_POD_INDEX uses cosine if not set. The CamelPineconeCollectionSimilarityMetric header,"
                            + " when set, wins over this option.")
    private String collectionSimilarityMetric;

    @UriParam(label = "producer", defaultValue = "1536",
              description = "The number of dimensions of the vectors in the index that CREATE_SERVERLESS_INDEX and"
                            + " CREATE_POD_INDEX create, which must match the embedding model, and be at least 1. The"
                            + " CamelPineconeCollectionDimension header, when set, wins over this option.")
    private Integer collectionDimension;

    @UriParam(label = "producer", enums = "aws,azure,gcp",
              description = "The cloud provider that hosts the serverless index that CREATE_SERVERLESS_INDEX creates, which"
                            + " requires it. CREATE_POD_INDEX does not use it. The CamelPineconeCollectionCloud header, when"
                            + " set, wins over this option.")
    private String cloud;

    @UriParam(label = "producer",
              description = "The region of the cloud provider that hosts the serverless index that CREATE_SERVERLESS_INDEX"
                            + " creates, such as us-east-1, which it requires. CREATE_POD_INDEX does not use it. The"
                            + " CamelPineconeCollectionCloudRegion header, when set, wins over this option.")
    private String cloudRegion;

    @UriParam(label = "producer",
              description = "The host name or IP address of an HTTP proxy that the control plane (REST) and data plane"
                            + " (gRPC) requests go through. Only used together with proxyPort."
                            + NOT_WITH_CLIENT)
    private String proxyHost;

    @UriParam(label = "producer",
              description = "The port of the HTTP proxy that the control plane (REST) and data plane (gRPC) requests go"
                            + " through. Only used together with proxyHost."
                            + NOT_WITH_CLIENT)
    private Integer proxyPort;

    @UriParam(defaultValue = "true", label = "security", security = "insecure:ssl", insecureValue = "false",
              description = "Whether the data plane (gRPC) connection to the index uses TLS. Default true, matching the"
                            + " Pinecone client, which enables TLS by default. Set it to false only for a local server that"
                            + " does not use TLS, such as Pinecone Local. The control plane (REST) uses the scheme of the host"
                            + " option instead."
                            + NOT_WITH_CLIENT)
    private boolean tls = true;

    @UriParam(label = "producer",
              description = "The base URL of the Pinecone control plane (REST), such as http://localhost:5080 for Pinecone"
                            + " Local. If not set, https://api.pinecone.io is used. The data plane (gRPC) connects to the"
                            + " host that Pinecone returns for the index, not to this one."
                            + NOT_WITH_CLIENT)
    private String host;

    public String getIndexName() {
        return indexName;
    }

    /**
     * The name of the index that the action works on, the index that CREATE_SERVERLESS_INDEX and CREATE_POD_INDEX
     * create, or the source index of CREATE_COLLECTION. DELETE_COLLECTION does not use it. The CamelPineconeIndexName
     * header, when set, wins over this option.
     */
    public void setIndexName(String indexName) {
        this.indexName = indexName;
    }

    public String getCollectionSimilarityMetric() {
        return collectionSimilarityMetric;
    }

    /**
     * The similarity metric of the index that CREATE_SERVERLESS_INDEX and CREATE_POD_INDEX create: cosine, euclidean or
     * dotproduct, in lower case. CREATE_SERVERLESS_INDEX requires it, CREATE_POD_INDEX uses cosine if not set. The
     * CamelPineconeCollectionSimilarityMetric header, when set, wins over this option.
     */
    public void setCollectionSimilarityMetric(String collectionSimilarityMetric) {
        this.collectionSimilarityMetric = collectionSimilarityMetric;
    }

    public Integer getCollectionDimension() {
        return collectionDimension;
    }

    /**
     * The number of dimensions of the vectors in the index that CREATE_SERVERLESS_INDEX and CREATE_POD_INDEX create,
     * which must match the embedding model, and be at least 1. The CamelPineconeCollectionDimension header, when set,
     * wins over this option.
     */
    public void setCollectionDimension(Integer collectionDimension) {
        this.collectionDimension = collectionDimension;
    }

    public String getCloud() {
        return cloud;
    }

    /**
     * The cloud provider that hosts the serverless index that CREATE_SERVERLESS_INDEX creates, which requires it.
     * CREATE_POD_INDEX does not use it. The CamelPineconeCollectionCloud header, when set, wins over this option.
     */
    public void setCloud(String cloud) {
        this.cloud = cloud;
    }

    public String getCloudRegion() {
        return cloudRegion;
    }

    /**
     * The region of the cloud provider that hosts the serverless index that CREATE_SERVERLESS_INDEX creates, such as
     * us-east-1, which it requires. CREATE_POD_INDEX does not use it. The CamelPineconeCollectionCloudRegion header,
     * when set, wins over this option.
     */
    public void setCloudRegion(String cloudRegion) {
        this.cloudRegion = cloudRegion;
    }

    public String getProxyHost() {
        return proxyHost;
    }

    /**
     * The host name or IP address of an HTTP proxy that the control plane (REST) and data plane (gRPC) requests go
     * through. Only used together with proxyPort. Not used when a Pinecone client is set with
     * PineconeVectorDbConfiguration.setClient().
     */
    public void setProxyHost(String proxyHost) {
        this.proxyHost = proxyHost;
    }

    public Integer getProxyPort() {
        return proxyPort;
    }

    /**
     * The port of the HTTP proxy that the control plane (REST) and data plane (gRPC) requests go through. Only used
     * together with proxyHost. Not used when a Pinecone client is set with PineconeVectorDbConfiguration.setClient().
     */
    public void setProxyPort(Integer proxyPort) {
        this.proxyPort = proxyPort;
    }

    public boolean isTls() {
        return tls;
    }

    /**
     * Whether the data plane (gRPC) connection to the index uses TLS. Default true, matching the Pinecone client, which
     * enables TLS by default. Set it to false only for a local server that does not use TLS, such as Pinecone Local.
     * The control plane (REST) uses the scheme of the host option instead. Not used when a Pinecone client is set with
     * PineconeVectorDbConfiguration.setClient().
     */
    public void setTls(boolean tls) {
        this.tls = tls;
    }

    public String getHost() {
        return host;
    }

    /**
     * The base URL of the Pinecone control plane (REST), such as http://localhost:5080 for Pinecone Local. If not set,
     * https://api.pinecone.io is used. The data plane (gRPC) connects to the host that Pinecone returns for the index,
     * not to this one. Not used when a Pinecone client is set with PineconeVectorDbConfiguration.setClient().
     */
    public void setHost(String host) {
        this.host = host;
    }

    public PineconeVectorDbAction getAction() {
        return action;
    }

    /**
     * The action to perform. The CamelPineconeAction header, when set, wins over this option.
     */
    public void setAction(PineconeVectorDbAction action) {
        this.action = action;
    }

    public String getToken() {
        return token;
    }

    /**
     * The API key of the Pinecone project. The client sends it in the Api-Key header of the control plane (REST)
     * requests and in the api-key metadata of the data plane (gRPC) requests. Required: without it, the producer fails
     * to start. Not used when a Pinecone client is set with PineconeVectorDbConfiguration.setClient().
     */
    public void setToken(String token) {
        this.token = token;
    }

    public Pinecone getClient() {
        return client;
    }

    /**
     * Reference to a `io.pinecone.clients.Pinecone`.
     */
    public void setClient(Pinecone client) {
        this.client = client;
    }

    // ************************
    //
    // Clone
    //
    // ************************

    public PineconeVectorDbConfiguration copy() {
        try {
            return (PineconeVectorDbConfiguration) super.clone();
        } catch (CloneNotSupportedException e) {
            throw new RuntimeCamelException(e);
        }
    }
}
