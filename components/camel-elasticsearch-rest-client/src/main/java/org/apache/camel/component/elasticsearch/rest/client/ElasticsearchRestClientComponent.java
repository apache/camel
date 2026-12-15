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
package org.apache.camel.component.elasticsearch.rest.client;

import java.util.Map;

import org.apache.camel.Endpoint;
import org.apache.camel.SSLContextParametersAware;
import org.apache.camel.spi.Metadata;
import org.apache.camel.spi.annotations.Component;
import org.apache.camel.support.DefaultComponent;
import org.apache.camel.support.jsse.SSLContextParameters;
import org.elasticsearch.client.RestClient;

@Component("elasticsearch-rest-client")
public class ElasticsearchRestClientComponent extends DefaultComponent implements SSLContextParametersAware {

    @Metadata(label = "advanced", autowired = true,
              description = "The org.elasticsearch.client.RestClient to use, instead of a client that the producer creates."
                            + " When set, hostAddressesList and the timeout, security and sniffer options are not used, and"
                            + " the producer does not close the client when it stops.")
    RestClient restClient;
    @Metadata(description = "The comma-separated list of the nodes to connect to, each as [scheme://]host[:port], for"
                            + " example http://es1:9200,http://es2:9200. The scheme is http if not set, and the port is the"
                            + " default port of the scheme (80 for http, 443 for https) if not set. Required unless the"
                            + " restClient option is set.")
    String hostAddressesList;
    @Metadata(defaultValue = "" + ElasticSearchRestClientConstant.SOCKET_CONNECTION_TIMEOUT,
              description = "The connect timeout in milliseconds: the longest time that the client waits to establish the"
                            + " connection to a node. Zero means no timeout. Not used when the restClient option is set.")
    private int connectionTimeout = ElasticSearchRestClientConstant.SOCKET_CONNECTION_TIMEOUT;
    @Metadata(defaultValue = "" + ElasticSearchRestClientConstant.SOCKET_CONNECTION_TIMEOUT,
              description = "The socket timeout in milliseconds: the longest time that the client waits for data from a"
                            + " node before the request fails. Zero means no timeout. Not used when the restClient option is"
                            + " set.")
    private int socketTimeout = ElasticSearchRestClientConstant.SOCKET_CONNECTION_TIMEOUT;
    @Metadata(label = "security", security = "secret",
              description = "The user name for basic authentication. Used only when password is also set.")
    private String user;
    @Metadata(label = "security", security = "secret",
              description = "The password for basic authentication. Used only when user is also set.")
    private String password;
    @Metadata(label = "security", supportFileReference = true,
              description = "The CA certificate, in X.509 format, that the client trusts for HTTPS instead of the default"
                            + " trust store of the JVM. It is loaded from the classpath by default, or with the prefix"
                            + " classpath:, file: or http:. sslContextParameters takes precedence.")
    private String certificatePath;
    @Metadata(label = "security",
              description = "To configure security using SSLContextParameters, which sets the protocols, cipher suites,"
                            + " named groups and signature schemes of the HTTPS connection. It takes precedence over"
                            + " certificatePath.")
    private SSLContextParameters sslContextParameters;
    @Metadata(label = "security", defaultValue = "false",
              description = "Enable usage of global SSL context parameters.")
    private boolean useGlobalSslContextParameters;
    @Metadata(label = "advanced",
              description = "Whether to start the Sniffer of the Elasticsearch REST client, which reads the nodes of the"
                            + " cluster from its Nodes Info API at start and then at the snifferInterval, reads the nodes"
                            + " again when a request fails, and once more sniffAfterFailureDelay milliseconds later, and"
                            + " updates the nodes that the client sends requests to. The nodes it finds get the scheme of"
                            + " the hosts of hostAddressesList, which must then all use http or all use https. Not used"
                            + " when the restClient option is set.")
    private boolean enableSniffer;
    @Metadata(label = "advanced", defaultValue = "" + ElasticSearchRestClientConstant.SNIFFER_INTERVAL_AND_FAILURE_DELAY,
              description = "The interval in milliseconds between two reads of the nodes of the cluster, when"
                            + " enableSniffer is set. Must be greater than 0.")
    private int snifferInterval = ElasticSearchRestClientConstant.SNIFFER_INTERVAL_AND_FAILURE_DELAY;
    @Metadata(label = "advanced", defaultValue = "" + ElasticSearchRestClientConstant.SNIFFER_INTERVAL_AND_FAILURE_DELAY,
              description = "The delay in milliseconds of the read of the nodes that the Sniffer schedules after a failed"
                            + " request, when enableSniffer is set. Must be greater than 0.")
    private int sniffAfterFailureDelay = ElasticSearchRestClientConstant.SNIFFER_INTERVAL_AND_FAILURE_DELAY;

    protected Endpoint createEndpoint(String uri, String remaining, Map<String, Object> parameters) throws Exception {
        if (remaining == null || remaining.isBlank()) {
            throw new IllegalArgumentException("Cluster Name must be specified.");
        }

        ElasticsearchRestClientEndpoint endpoint = new ElasticsearchRestClientEndpoint(uri, this);
        endpoint.setClusterName(remaining);
        endpoint.setRestClient(restClient);
        endpoint.setHostAddressesList(hostAddressesList);
        endpoint.setConnectionTimeout(connectionTimeout);
        endpoint.setSocketTimeout(socketTimeout);
        endpoint.setUser(user);
        endpoint.setPassword(password);
        endpoint.setCertificatePath(certificatePath);
        endpoint.setSslContextParameters(sslContextParameters);
        endpoint.setEnableSniffer(enableSniffer);
        endpoint.setSnifferInterval(snifferInterval);
        endpoint.setSniffAfterFailureDelay(sniffAfterFailureDelay);
        setProperties(endpoint, parameters);
        if (endpoint.getSslContextParameters() == null) {
            endpoint.setSslContextParameters(retrieveGlobalSslContextParameters());
        }
        return endpoint;
    }

    public RestClient getRestClient() {
        return restClient;
    }

    /**
     * The org.elasticsearch.client.RestClient to use, instead of a client that the producer creates. When set,
     * hostAddressesList and the timeout, security and sniffer options are not used, and the producer does not close the
     * client when it stops.
     */
    public void setRestClient(RestClient restClient) {
        this.restClient = restClient;
    }

    public String getHostAddressesList() {
        return hostAddressesList;
    }

    /**
     * The comma-separated list of the nodes to connect to, each as [scheme://]host[:port], for example
     * http://es1:9200,http://es2:9200. The scheme is http if not set, and the port is the default port of the scheme
     * (80 for http, 443 for https) if not set. Required unless the restClient option is set.
     */
    public void setHostAddressesList(String hostAddressesList) {
        this.hostAddressesList = hostAddressesList;
    }

    public int getConnectionTimeout() {
        return connectionTimeout;
    }

    /**
     * The connect timeout in milliseconds: the longest time that the client waits to establish the connection to a
     * node. Zero means no timeout. Not used when the restClient option is set.
     */
    public void setConnectionTimeout(int connectionTimeout) {
        this.connectionTimeout = connectionTimeout;
    }

    public int getSocketTimeout() {
        return socketTimeout;
    }

    /**
     * The socket timeout in milliseconds: the longest time that the client waits for data from a node before the
     * request fails. Zero means no timeout. Not used when the restClient option is set.
     */
    public void setSocketTimeout(int socketTimeout) {
        this.socketTimeout = socketTimeout;
    }

    public String getUser() {
        return user;
    }

    /**
     * The user name for basic authentication. Used only when password is also set.
     */
    public void setUser(String user) {
        this.user = user;
    }

    public String getPassword() {
        return password;
    }

    /**
     * The password for basic authentication. Used only when user is also set.
     */
    public void setPassword(String password) {
        this.password = password;
    }

    public String getCertificatePath() {
        return certificatePath;
    }

    /**
     * The CA certificate, in X.509 format, that the client trusts for HTTPS instead of the default trust store of the
     * JVM. It is loaded from the classpath by default, or with the prefix classpath:, file: or http:.
     * sslContextParameters takes precedence.
     */
    public void setCertificatePath(String certificatePath) {
        this.certificatePath = certificatePath;
    }

    public boolean isEnableSniffer() {
        return enableSniffer;
    }

    /**
     * Whether to start the Sniffer of the Elasticsearch REST client, which reads the nodes of the cluster from its
     * Nodes Info API at start and then at the snifferInterval, reads the nodes again when a request fails, and once
     * more sniffAfterFailureDelay milliseconds later, and updates the nodes that the client sends requests to. The
     * nodes it finds get the scheme of the hosts of hostAddressesList, which must then all use http or all use https.
     * Not used when the restClient option is set.
     */
    public void setEnableSniffer(boolean enableSniffer) {
        this.enableSniffer = enableSniffer;
    }

    public int getSnifferInterval() {
        return snifferInterval;
    }

    /**
     * The interval in milliseconds between two reads of the nodes of the cluster, when enableSniffer is set. Must be
     * greater than 0.
     */
    public void setSnifferInterval(int snifferInterval) {
        this.snifferInterval = snifferInterval;
    }

    public int getSniffAfterFailureDelay() {
        return sniffAfterFailureDelay;
    }

    /**
     * The delay in milliseconds of the read of the nodes that the Sniffer schedules after a failed request, when
     * enableSniffer is set. Must be greater than 0.
     */
    public void setSniffAfterFailureDelay(int sniffAfterFailureDelay) {
        this.sniffAfterFailureDelay = sniffAfterFailureDelay;
    }

    public SSLContextParameters getSslContextParameters() {
        return sslContextParameters;
    }

    /**
     * To configure security using SSLContextParameters, which sets the protocols, cipher suites, named groups and
     * signature schemes of the HTTPS connection. It takes precedence over certificatePath.
     */
    public void setSslContextParameters(SSLContextParameters sslContextParameters) {
        this.sslContextParameters = sslContextParameters;
    }

    @Override
    public boolean isUseGlobalSslContextParameters() {
        return useGlobalSslContextParameters;
    }

    /**
     * Enable usage of global SSL context parameters.
     */
    @Override
    public void setUseGlobalSslContextParameters(boolean useGlobalSslContextParameters) {
        this.useGlobalSslContextParameters = useGlobalSslContextParameters;
    }
}
