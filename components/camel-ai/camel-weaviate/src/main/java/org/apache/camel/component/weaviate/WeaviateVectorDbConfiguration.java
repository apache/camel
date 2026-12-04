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
package org.apache.camel.component.weaviate;

import io.weaviate.client6.v1.api.WeaviateClient;
import org.apache.camel.RuntimeCamelException;
import org.apache.camel.spi.Configurer;
import org.apache.camel.spi.Metadata;
import org.apache.camel.spi.UriParam;
import org.apache.camel.spi.UriParams;

@Configurer
@UriParams
public class WeaviateVectorDbConfiguration implements Cloneable {

    @Metadata(label = "producer",
              description = "The action to perform. The CamelWeaviateAction header, when set, wins over this option.")
    @UriParam
    private WeaviateVectorDbAction action;

    @Metadata(label = "producer",
              description = "The scheme of the connection to Weaviate: http, or https to use TLS for both the HTTP (REST)"
                            + " and the gRPC connection. With https, the ports stay 8080 and 50051 unless set in the host"
                            + " and grpcPort options.")
    @UriParam(defaultValue = "http")
    private String scheme = "http";

    @Metadata(label = "producer",
              description = "The host name or IP address of the Weaviate server, with an optional port for the HTTP (REST)"
                            + " connection, such as localhost:8080, without a scheme. The port is 8080 if not given.")
    @UriParam
    private String host;

    @Metadata(label = "producer",
              description = "The host name or IP address of the gRPC endpoint of Weaviate, without a port. If not set, the"
                            + " host of the host option is used.")
    @UriParam
    private String grpcHost;

    @Metadata(label = "producer",
              description = "The port of the gRPC endpoint of Weaviate.", defaultValue = "50051")
    @UriParam(defaultValue = "50051")
    private Integer grpcPort = 50051;

    @Metadata(label = "producer",
              description = "The API key to authenticate with Weaviate. The client sends it as a bearer token on the HTTP"
                            + " (REST) and gRPC connections. If not set, the client does not authenticate.",
              security = "secret")
    @UriParam
    private String apiKey;

    @Metadata(autowired = true)
    private WeaviateClient client;

    /**
     * Get the action to perform.
     */
    public WeaviateVectorDbAction getAction() {
        return action;
    }

    /**
     * Set the action to perform.
     */
    public void setAction(WeaviateVectorDbAction action) {
        this.action = action;
    }

    /**
     * Get the gRPC host for Weaviate server connection.
     */
    public String getGrpcHost() {
        return grpcHost;
    }

    /**
     * Set the gRPC host for Weaviate server connection.
     */
    public void setGrpcHost(String grpcHost) {
        this.grpcHost = grpcHost;
    }

    /**
     * Get the gRPC port for Weaviate server connection.
     */
    public Integer getGrpcPort() {
        return grpcPort;
    }

    /**
     * Set the gRPC port for Weaviate server connection.
     */
    public void setGrpcPort(Integer grpcPort) {
        this.grpcPort = grpcPort;
    }

    /*
     * Get the api key used to authenticate to weaviate server.
     */
    public String getApiKey() {
        return apiKey;
    }

    /**
     * Set the api key used to authenticate to weaviate server.
     */
    public void setApiKey(String apiKey) {
        this.apiKey = apiKey;
    }

    /**
     * Get the scheme (http/https/etc) used in connecting to weaviate.
     *
     * @return scheme
     */
    public String getScheme() {
        return scheme;
    }

    /*
     * Set the scheme (http/https/etc) used in connecting to weaviate.
     */
    public void setScheme(String scheme) {
        this.scheme = scheme;
    }

    /**
     * Get the weaviate server host.
     *
     * @return host
     */
    public String getHost() {
        return host;
    }

    /*
     * Set the weaviate server host.
     */
    public void setHost(String host) {
        this.host = host;
    }

    /**
     * Get the io.weaviate.client6.v1.api.WeaviateClient.
     */
    public WeaviateClient getClient() {
        return client;
    }

    /**
     * Set the io.weaviate.client6.v1.api.WeaviateClient used.
     *
     * @param client
     */
    public void setClient(WeaviateClient client) {
        this.client = client;
    }

    // ************************
    //
    // Clone
    //
    // ************************
    public WeaviateVectorDbConfiguration copy() {
        try {
            return (WeaviateVectorDbConfiguration) super.clone();
        } catch (CloneNotSupportedException e) {
            throw new RuntimeCamelException(e);
        }
    }
}
