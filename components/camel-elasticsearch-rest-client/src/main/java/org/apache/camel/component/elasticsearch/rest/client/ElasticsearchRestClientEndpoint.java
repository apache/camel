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

import org.apache.camel.Category;
import org.apache.camel.Consumer;
import org.apache.camel.Processor;
import org.apache.camel.Producer;
import org.apache.camel.spi.BodyType;
import org.apache.camel.spi.BodyType.Carrier;
import org.apache.camel.spi.BodyTypes;
import org.apache.camel.spi.EndpointServiceLocation;
import org.apache.camel.spi.Metadata;
import org.apache.camel.spi.UriEndpoint;
import org.apache.camel.spi.UriParam;
import org.apache.camel.spi.UriPath;
import org.apache.camel.support.DefaultEndpoint;
import org.apache.camel.support.jsse.SSLContextParameters;
import org.elasticsearch.client.RestClient;

/**
 * Index, get, delete and search documents, and create and delete indices, in Elasticsearch or OpenSearch with the
 * Elasticsearch low-level REST client.
 */
@UriEndpoint(firstVersion = "4.3.0", scheme = "elasticsearch-rest-client",
             title = "Elasticsearch Low level Rest Client",
             syntax = "elasticsearch-rest-client:clusterName", producerOnly = true,
             category = { Category.SEARCH }, headersClass = ElasticSearchRestClientConstant.class)
@BodyTypes(producerIn = @BodyType(value = {
        Carrier.TEXT, Carrier.BYTES, Carrier.STREAM, Carrier.FILE, Carrier.VALUE, Carrier.MAP, Carrier.NULL },
                                  byOption = {
                                          @BodyType.When(option = "operation", value = "INDEX_OR_UPDATE",
                                                         carriers = {
                                                                 Carrier.TEXT, Carrier.BYTES, Carrier.STREAM, Carrier.FILE }),
                                          @BodyType.When(option = "operation", value = "GET_BY_ID",
                                                         carriers = { Carrier.TEXT, Carrier.VALUE, Carrier.NULL }),
                                          @BodyType.When(option = "operation", value = "DELETE",
                                                         carriers = { Carrier.TEXT, Carrier.VALUE, Carrier.NULL }),
                                          @BodyType.When(option = "operation", value = "SEARCH",
                                                         carriers = {
                                                                 Carrier.TEXT, Carrier.BYTES, Carrier.STREAM, Carrier.FILE,
                                                                 Carrier.MAP, Carrier.NULL }),
                                          @BodyType.When(option = "operation", value = "CREATE_INDEX", carriers = Carrier.ANY),
                                          @BodyType.When(option = "operation", value = "DELETE_INDEX",
                                                         carriers = Carrier.ANY) },
                                  description = "By the operation, set by the operation option or the CamelElasticsearchOperation"
                                                + " header. INDEX_OR_UPDATE sends the body as the JSON document: text, bytes, a"
                                                + " stream or a file of it; a Map or a POJO is sent as its toString() and"
                                                + " fails, so marshal it to JSON first. GET_BY_ID and DELETE take the id of"
                                                + " the CamelElasticsearchId header, or else the body. SEARCH takes the JSON"
                                                + " query of the CamelElasticsearchSearchQuery header, or else the body: a Map"
                                                + " of field names and values to match, or the JSON query as text, bytes, a"
                                                + " stream or a file; with no body all documents match. CREATE_INDEX and"
                                                + " DELETE_INDEX do not use the body: the settings of a new index are in the"
                                                + " CamelElasticsearchIndexSettings header"),
           producerOut = @BodyType(value = { Carrier.TEXT, Carrier.VALUE },
                                   byOption = {
                                           @BodyType.When(option = "operation", value = "INDEX_OR_UPDATE",
                                                          carriers = Carrier.TEXT, javaType = "java.lang.String"),
                                           @BodyType.When(option = "operation", value = "GET_BY_ID", carriers = Carrier.TEXT,
                                                          javaType = "java.lang.String"),
                                           @BodyType.When(option = "operation", value = "SEARCH", carriers = Carrier.TEXT,
                                                          javaType = "java.lang.String"),
                                           @BodyType.When(option = "operation", value = "DELETE", carriers = Carrier.VALUE,
                                                          javaType = "java.lang.Boolean"),
                                           @BodyType.When(option = "operation", value = "CREATE_INDEX",
                                                          carriers = Carrier.VALUE, javaType = "java.lang.Boolean"),
                                           @BodyType.When(option = "operation", value = "DELETE_INDEX",
                                                          carriers = Carrier.VALUE, javaType = "java.lang.Boolean") },
                                   description = "The id of the document as text for INDEX_OR_UPDATE. GET_BY_ID gives the"
                                                 + " source of the document as JSON text, and SEARCH a JSON array of the"
                                                 + " sources of the hits as text: unmarshal them to read their fields. DELETE,"
                                                 + " CREATE_INDEX and DELETE_INDEX give true. A missing id or index, or an"
                                                 + " index that is already there, fails with the error of the server: a"
                                                 + " GET_BY_ID of a missing id fails with 404 rather than giving null"))
public class ElasticsearchRestClientEndpoint extends DefaultEndpoint implements EndpointServiceLocation {

    @UriPath(description = "The name of the Elasticsearch cluster. It only names the endpoint: the hostAddressesList option"
                           + " or the restClient option sets the nodes to connect to.")
    @Metadata(required = true)
    private String clusterName;
    @UriParam(description = "The operation that the producer performs. The CamelElasticsearchOperation header replaces this"
                            + " option. Either the option or the header is required.")
    ElasticsearchRestClientOperation operation;

    @UriParam(label = "advanced",
              description = "The org.elasticsearch.client.RestClient to use, instead of a client that the producer creates."
                            + " When set, hostAddressesList and the timeout, security and sniffer options are not used, and"
                            + " the producer does not close the client when it stops.")
    @Metadata(autowired = true)
    RestClient restClient;

    @UriParam(description = "The name of the index that the operation acts on. When not set, the"
                            + " CamelElasticsearchIndexName header is used. Either the option or the header is required.")
    String indexName;
    @UriParam(description = "The comma-separated list of the nodes to connect to, each as [scheme://]host[:port], for"
                            + " example http://es1:9200,http://es2:9200. The scheme is http if not set, and the port is the"
                            + " default port of the scheme (80 for http, 443 for https) if not set. Required unless the"
                            + " restClient option is set.")
    String hostAddressesList;

    @UriParam(defaultValue = "" + ElasticSearchRestClientConstant.SOCKET_CONNECTION_TIMEOUT,
              description = "The connect timeout in milliseconds: the longest time that the client waits to establish the"
                            + " connection to a node. Zero means no timeout. Not used when the restClient option is set.")
    private int connectionTimeout = ElasticSearchRestClientConstant.SOCKET_CONNECTION_TIMEOUT;
    @UriParam(defaultValue = "" + ElasticSearchRestClientConstant.SOCKET_CONNECTION_TIMEOUT,
              description = "The socket timeout in milliseconds: the longest time that the client waits for data from a"
                            + " node before the request fails. Zero means no timeout. Not used when the restClient option is"
                            + " set.")
    private int socketTimeout = ElasticSearchRestClientConstant.SOCKET_CONNECTION_TIMEOUT;

    @UriParam(label = "security", security = "secret",
              description = "The user name for basic authentication. Used only when password is also set.")
    private String user;
    @UriParam(label = "security", security = "secret",
              description = "The password for basic authentication. Used only when user is also set.")
    private String password;
    @UriParam(label = "security",
              description = "The CA certificate, in X.509 format, that the client trusts for HTTPS instead of the default"
                            + " trust store of the JVM. It is loaded from the classpath by default, or with the prefix"
                            + " classpath:, file: or http:. sslContextParameters takes precedence.")
    @Metadata(supportFileReference = true)
    private String certificatePath;
    @UriParam(label = "security",
              description = "To configure security using SSLContextParameters, which sets the protocols, cipher suites,"
                            + " named groups and signature schemes of the HTTPS connection. It takes precedence over"
                            + " certificatePath.")
    private SSLContextParameters sslContextParameters;

    @UriParam(label = "advanced",
              description = "Whether to start the Sniffer of the Elasticsearch REST client, which reads the nodes of the"
                            + " cluster from its Nodes Info API at start and then at the snifferInterval, reads the nodes"
                            + " again when a request fails, and once more sniffAfterFailureDelay milliseconds later, and"
                            + " updates the nodes that the client sends requests to. The nodes it finds get the scheme of"
                            + " the hosts of hostAddressesList, which must then all use http or all use https. Not used"
                            + " when the restClient option is set.")
    private boolean enableSniffer;
    @UriParam(label = "advanced", defaultValue = "" + ElasticSearchRestClientConstant.SNIFFER_INTERVAL_AND_FAILURE_DELAY,
              description = "The interval in milliseconds between two reads of the nodes of the cluster, when"
                            + " enableSniffer is set. Must be greater than 0.")
    private int snifferInterval = ElasticSearchRestClientConstant.SNIFFER_INTERVAL_AND_FAILURE_DELAY;
    @UriParam(label = "advanced", defaultValue = "" + ElasticSearchRestClientConstant.SNIFFER_INTERVAL_AND_FAILURE_DELAY,
              description = "The delay in milliseconds of the read of the nodes that the Sniffer schedules after a failed"
                            + " request, when enableSniffer is set. Must be greater than 0.")
    private int sniffAfterFailureDelay = ElasticSearchRestClientConstant.SNIFFER_INTERVAL_AND_FAILURE_DELAY;

    public ElasticsearchRestClientEndpoint(String uri, ElasticsearchRestClientComponent component) {
        super(uri, component);
    }

    @Override
    public void doInit() throws Exception {
        super.doInit();
    }

    public Producer createProducer() throws Exception {
        return new ElasticsearchRestClientProducer(this);
    }

    public Consumer createConsumer(Processor processor) throws Exception {
        throw new UnsupportedOperationException("Cannot consume from an ElasticsearchEndpoint: " + getEndpointUri());
    }

    @Override
    public String getServiceUrl() {
        return getHostAddressesList();
    }

    @Override
    public String getServiceProtocol() {
        return "elasticsearch";
    }

    public String getClusterName() {
        return clusterName;
    }

    /**
     * The name of the Elasticsearch cluster. It only names the endpoint: the hostAddressesList option or the restClient
     * option sets the nodes to connect to.
     */
    public void setClusterName(String clusterName) {
        this.clusterName = clusterName;
    }

    public ElasticsearchRestClientOperation getOperation() {
        return operation;
    }

    /**
     * The operation that the producer performs. The CamelElasticsearchOperation header replaces this option. Either the
     * option or the header is required.
     */
    public void setOperation(ElasticsearchRestClientOperation operation) {
        this.operation = operation;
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

    public String getIndexName() {
        return indexName;
    }

    /**
     * The name of the index that the operation acts on. When not set, the CamelElasticsearchIndexName header is used.
     * Either the option or the header is required.
     */
    public void setIndexName(String indexName) {
        this.indexName = indexName;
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
}
