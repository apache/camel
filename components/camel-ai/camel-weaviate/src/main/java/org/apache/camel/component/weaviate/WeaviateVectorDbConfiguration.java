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
                            + " and the gRPC connection. With https, both ports are 443 unless set in the host and"
                            + " grpcPort options."
                            + " Not used when the client option is set.")
    @UriParam(defaultValue = "http")
    private String scheme = "http";

    @Metadata(label = "producer",
              description = "The host name or IP address of the Weaviate server, with an optional port for the HTTP (REST)"
                            + " connection and an optional scheme, such as localhost:8080, [::1]:8080 or"
                            + " https://localhost:8443. A scheme in the host wins over the scheme option. Without a port,"
                            + " the port is 443 with the https scheme and 8080 otherwise."
                            + " Not used when the client option is set.")
    @UriParam
    private String host;

    @Metadata(label = "producer",
              description = "The host name or IP address of the gRPC endpoint of Weaviate, without a port. If not set, the"
                            + " host of the host option is used."
                            + " Not used when the client option is set.")
    @UriParam
    private String grpcHost;

    @Metadata(label = "producer",
              description = "The port of the gRPC endpoint of Weaviate. If not set, the port is 443 with the https scheme"
                            + " and 50051 otherwise. Not used when the client option is set.")
    @UriParam
    private Integer grpcPort;

    @Metadata(label = "producer",
              description = "The API key to authenticate with Weaviate. The client sends it as a bearer token on the HTTP"
                            + " (REST) and gRPC connections. If not set, the client does not authenticate. Not used when the"
                            + " client option is set.",
              security = "secret")
    @UriParam
    private String apiKey;

    @Metadata(label = "producer,advanced", autowired = true,
              description = "The Weaviate client to use, for example a WeaviateClient that the application creates and"
                            + " configures. When set, the connection options (scheme, host, grpcHost, grpcPort and apiKey)"
                            + " are not used, and Camel does not close the client when the endpoint stops.")
    @UriParam
    private WeaviateClient client;

    public WeaviateVectorDbAction getAction() {
        return action;
    }

    /**
     * The action to perform. The CamelWeaviateAction header, when set, wins over this option.
     */
    public void setAction(WeaviateVectorDbAction action) {
        this.action = action;
    }

    public String getGrpcHost() {
        return grpcHost;
    }

    /**
     * The host name or IP address of the gRPC endpoint of Weaviate, without a port. If not set, the host of the host
     * option is used. Not used when the client option is set.
     */
    public void setGrpcHost(String grpcHost) {
        this.grpcHost = grpcHost;
    }

    public Integer getGrpcPort() {
        return grpcPort;
    }

    /**
     * The port of the gRPC endpoint of Weaviate. If not set, the port is 443 with the https scheme and 50051 otherwise.
     * Not used when the client option is set.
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
     * The API key to authenticate with Weaviate. The client sends it as a bearer token on the HTTP (REST) and gRPC
     * connections. If not set, the client does not authenticate. Not used when the client option is set.
     */
    public void setApiKey(String apiKey) {
        this.apiKey = apiKey;
    }

    public String getScheme() {
        return scheme;
    }

    /*
     * Set the scheme (http/https/etc) used in connecting to weaviate.
     */
    /**
     * The scheme of the connection to Weaviate: http, or https to use TLS for both the HTTP (REST) and the gRPC
     * connection. With https, both ports are 443 unless set in the host and grpcPort options. Not used when the client
     * option is set.
     */
    public void setScheme(String scheme) {
        this.scheme = scheme;
    }

    public String getHost() {
        return host;
    }

    /*
     * Set the weaviate server host.
     */
    /**
     * The host name or IP address of the Weaviate server, with an optional port for the HTTP (REST) connection and an
     * optional scheme, such as localhost:8080, [::1]:8080 or https://localhost:8443. A scheme in the host wins over the
     * scheme option. Without a port, the port is 443 with the https scheme and 8080 otherwise. Not used when the client
     * option is set.
     */
    public void setHost(String host) {
        this.host = host;
    }

    public WeaviateClient getClient() {
        return client;
    }

    /**
     * The Weaviate client to use, for example a WeaviateClient that the application creates and configures. When set,
     * the connection options (scheme, host, grpcHost, grpcPort and apiKey) are not used, and Camel does not close the
     * client when the endpoint stops.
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
