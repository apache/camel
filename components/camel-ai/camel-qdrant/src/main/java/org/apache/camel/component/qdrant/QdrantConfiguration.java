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
package org.apache.camel.component.qdrant;

import java.time.Duration;

import io.qdrant.client.QdrantClient;
import io.qdrant.client.grpc.Common;
import org.apache.camel.RuntimeCamelException;
import org.apache.camel.spi.Configurer;
import org.apache.camel.spi.Metadata;
import org.apache.camel.spi.UriParam;
import org.apache.camel.spi.UriParams;

@Configurer
@UriParams
public class QdrantConfiguration implements Cloneable {

    @UriParam(description = "The action to perform. The CamelQdrantAction header, when set, wins over this option.")
    private QdrantAction action;
    @Metadata(defaultValue = "localhost")
    @UriParam(description = "The host name or IP address of the Qdrant server."
                            + " Not used when the client option is set.")
    private String host = "localhost";
    @Metadata(defaultValue = "6334")
    @UriParam(description = "The gRPC port of the Qdrant server (the REST port 6333 does not work)."
                            + " Not used when the client option is set.")
    private int port = 6334;
    @Metadata(defaultValue = "false", label = "security")
    @UriParam(description = "Whether to connect to the Qdrant server with TLS. The client trusts the certificate authorities"
                            + " of the JVM. If false, the connection is plaintext, and the API key is sent in clear text."
                            + " Not used when the client option is set.")
    private boolean tls;
    @UriParam(label = "security", security = "secret",
              description = "The API key that the client sends in the api-key metadata of each gRPC request to authenticate"
                            + " with Qdrant. If not set, the client sends no credentials."
                            + " Not used when the client option is set.")
    private String apiKey;
    @UriParam(description = "The deadline of each gRPC request, such as 5s or PT5S (a plain number is milliseconds). A request"
                            + " that takes longer fails with DEADLINE_EXCEEDED. If not set, the requests have no deadline."
                            + " When the client option is set, it applies only to SIMILARITY_SEARCH.")
    private Duration timeout;
    @Metadata(autowired = true)
    @UriParam(label = "advanced",
              description = "The Qdrant client to use, for example a QdrantClient that the application creates and"
                            + " configures. When set, the connection options (host, port, tls and apiKey) are not used,"
                            + " the timeout option applies only to SIMILARITY_SEARCH, and Camel does not close the client"
                            + " when the endpoint stops.")
    private QdrantClient client;
    @UriParam(defaultValue = "3",
              description = "The maximum number of points that SIMILARITY_SEARCH returns (the limit of the query)."
                            + " The CamelQdrantMaxResults header, when set, wins over this option.")
    private int maxResults = 3;
    @UriParam(label = "advanced",
              description = "The Filter that the points must match in SIMILARITY_SEARCH, such as conditions on payload fields."
                            + " The other actions do not use it. If the registry has a single Filter bean, it is used"
                            + " automatically (autowired).")
    @Metadata(autowired = true)
    private Common.Filter filter;

    public QdrantAction getAction() {
        return action;
    }

    /**
     * The action to perform. The CamelQdrantAction header, when set, wins over this option.
     */
    public void setAction(QdrantAction action) {
        this.action = action;
    }

    public String getHost() {
        return host;
    }

    /**
     * The host name or IP address of the Qdrant server. Not used when the client option is set.
     */
    public void setHost(String host) {
        this.host = host;
    }

    public int getPort() {
        return port;
    }

    /**
     * The gRPC port of the Qdrant server (the REST port 6333 does not work). Not used when the client option is set.
     */
    public void setPort(int port) {
        this.port = port;
    }

    public boolean isTls() {
        return tls;
    }

    /**
     * Whether to connect to the Qdrant server with TLS. The client trusts the certificate authorities of the JVM. If
     * false, the connection is plaintext, and the API key is sent in clear text. Not used when the client option is
     * set.
     */
    public void setTls(boolean tls) {
        this.tls = tls;
    }

    public String getApiKey() {
        return apiKey;
    }

    /**
     * The API key that the client sends in the api-key metadata of each gRPC request to authenticate with Qdrant. If
     * not set, the client sends no credentials. Not used when the client option is set.
     */
    public void setApiKey(String apiKey) {
        this.apiKey = apiKey;
    }

    public Duration getTimeout() {
        return timeout;
    }

    /**
     * The deadline of each gRPC request, such as 5s or PT5S (a plain number is milliseconds). A request that takes
     * longer fails with DEADLINE_EXCEEDED. If not set, the requests have no deadline. When the client option is set, it
     * applies only to SIMILARITY_SEARCH.
     */
    public void setTimeout(Duration timeout) {
        this.timeout = timeout;
    }

    public QdrantClient getClient() {
        return client;
    }

    /**
     * The Qdrant client to use, for example a QdrantClient that the application creates and configures. When set, the
     * connection options (host, port, tls and apiKey) are not used, the timeout option applies only to
     * SIMILARITY_SEARCH, and Camel does not close the client when the endpoint stops.
     */
    public void setClient(QdrantClient client) {
        this.client = client;
    }

    public int getMaxResults() {
        return maxResults;
    }

    /**
     * The maximum number of points that SIMILARITY_SEARCH returns (the limit of the query). The CamelQdrantMaxResults
     * header, when set, wins over this option.
     */
    public void setMaxResults(int maxResults) {
        this.maxResults = maxResults;
    }

    public Common.Filter getFilter() {
        return filter;
    }

    /**
     * The Filter that the points must match in SIMILARITY_SEARCH, such as conditions on payload fields. The other
     * actions do not use it. If the registry has a single Filter bean, it is used automatically (autowired).
     */
    public void setFilter(Common.Filter filter) {
        this.filter = filter;
    }

    // ************************
    //
    // Clone
    //
    // ************************

    public QdrantConfiguration copy() {
        try {
            return (QdrantConfiguration) super.clone();
        } catch (CloneNotSupportedException e) {
            throw new RuntimeCamelException(e);
        }
    }
}
