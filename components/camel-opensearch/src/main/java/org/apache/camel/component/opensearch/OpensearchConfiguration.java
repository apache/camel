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
package org.apache.camel.component.opensearch;

import java.util.List;

import javax.net.ssl.HostnameVerifier;

import com.fasterxml.jackson.databind.node.ObjectNode;
import org.apache.camel.spi.Metadata;
import org.apache.camel.spi.UriParam;
import org.apache.camel.spi.UriParams;
import org.apache.camel.spi.UriPath;
import org.apache.camel.support.jsse.SSLContextParameters;
import org.apache.hc.core5.http.HttpHost;

@UriParams
public class OpensearchConfiguration {

    private List<HttpHost> hostAddressesList;
    private String user;
    private String password;
    private String apiKey;

    @UriPath(description = "The name of the OpenSearch cluster. The producer uses it only in its log messages: the"
                           + " hostAddresses option, the client option of the component or the openSearchClient option sets the"
                           + " nodes to connect to.")
    @Metadata(required = true)
    private String clusterName;
    @UriParam(description = "The operation that the producer performs. The CamelOpensearchOperation header replaces this"
                            + " option. A request of the OpenSearch Java client in the body, such as an IndexRequest or a"
                            + " SearchRequest, sets the operation by its type and replaces both.")
    private OpensearchOperation operation;
    @UriParam(description = "The maximum number of hits that Search returns when the body is JSON text or a Map. It replaces"
                            + " the size of the body, and the CamelOpensearchSize header replaces this option.")
    private Integer size;
    @UriParam(description = "The offset of the first hit that Search returns when the body is JSON text or a Map. It replaces"
                            + " the from of the body, and the CamelOpensearchFrom header replaces this option.")
    private Integer from;
    @UriParam(description = "The name of the index that the operation acts on. Bulk uses it as the default index of its"
                            + " operations, and DeleteIndex deletes this index instead of the one named by the body. The"
                            + " CamelOpensearchIndexName header replaces this option, and a request of the OpenSearch Java"
                            + " client in the body keeps its own index.")
    private String indexName;
    @UriParam(defaultValue = "" + OpensearchConstants.DEFAULT_FOR_WAIT_ACTIVE_SHARDS,
              description = "The number of active shard copies that Index and Update wait for before they write. The default"
                            + " of 1 waits only for the primary shard. The CamelOpensearchWaitForActiveShards header replaces"
                            + " this option.")
    private int waitForActiveShards = OpensearchConstants.DEFAULT_FOR_WAIT_ACTIVE_SHARDS;
    @UriParam(description = "The comma-separated list of the nodes to connect to, each as host:port or [host]:port for IPv6,"
                            + " for example os1:9200,os2:9200. The port is 9200 if not set, and the scheme is https when"
                            + " enableSSL is set. Required unless the client option of the component or the openSearchClient"
                            + " option is set.")
    private String hostAddresses;
    @UriParam(defaultValue = "" + OpensearchConstants.DEFAULT_SOCKET_TIMEOUT,
              description = "The socket timeout in milliseconds: the longest time that the client waits for data from a node"
                            + " before the request fails. Not used when the client option of the component or the openSearchClient"
                            + " option is set.")
    private int socketTimeout = OpensearchConstants.DEFAULT_SOCKET_TIMEOUT;
    @Metadata(deprecationNote = "This option has no effect and is ignored by the current client.")
    @Deprecated
    @UriParam(defaultValue = "" + OpensearchConstants.MAX_RETRY_TIMEOUT,
              description = "Deprecated: this option has no effect. It was used by the old low-level REST client and is"
                            + " ignored by the current client.")
    private int maxRetryTimeout = OpensearchConstants.MAX_RETRY_TIMEOUT;
    @UriParam(defaultValue = "" + OpensearchConstants.DEFAULT_CONNECTION_TIMEOUT,
              description = "The connect timeout in milliseconds: the longest time that the client waits to establish the"
                            + " connection to a node. Not used when the client option of the component or the openSearchClient"
                            + " option is set.")
    private int connectionTimeout = OpensearchConstants.DEFAULT_CONNECTION_TIMEOUT;
    @UriParam(description = "Whether the producer creates the client for each exchange and closes it when the exchange is"
                            + " done, instead of keeping one client from its start to its stop. Not used when the client"
                            + " option of the component or the openSearchClient option is set.")
    private boolean disconnect;
    @UriParam(label = "security",
              description = "Whether to connect to the nodes of hostAddresses with HTTPS instead of HTTP. The default"
                            + " SSLContext of the JVM is used unless sslContextParameters or certificatePath is set.")
    private boolean enableSSL;
    @UriParam(label = "security",
              description = "The CA certificate, in X.509 format, that the client trusts for the HTTPS connections to the"
                            + " OpenSearch cluster. It is loaded from the classpath by default, or with the prefix classpath:,"
                            + " file: or http:. It needs enableSSL, and sslContextParameters takes precedence.")
    @Metadata(supportFileReference = true)
    private String certificatePath;
    @UriParam(label = "security",
              description = "To configure security using SSLContextParameters, which sets the protocols, cipher suites, named"
                            + " groups and signature schemes of the HTTPS connection. It takes precedence over certificatePath,"
                            + " and it needs enableSSL.")
    private SSLContextParameters sslContextParameters;
    @UriParam(description = "Whether Search reads all the hits with the scroll API. The body is then an"
                            + " OpensearchScrollRequestIterator of the hits, which sends the scroll requests while it is read"
                            + " and is to be closed after use. The CamelOpensearchUseScroll header replaces this option.")
    private boolean useScroll;
    @UriParam(defaultValue = "" + OpensearchConstants.DEFAULT_SCROLL_KEEP_ALIVE_MS,
              description = "The time in milliseconds that OpenSearch keeps the search context of a scroll alive between two"
                            + " scroll requests, when useScroll is set. The CamelOpensearchScrollKeepAliveMs header replaces"
                            + " this option.")
    private int scrollKeepAliveMs = OpensearchConstants.DEFAULT_SCROLL_KEEP_ALIVE_MS;
    @UriParam(label = "advanced",
              description = "Whether to start the Sniffer of the OpenSearch REST client, which reads the nodes of the"
                            + " cluster from its Nodes Info API at an interval and updates the nodes that the client uses. The"
                            + " nodes it finds get the scheme of the configured hosts: https when enableSSL is set. Not"
                            + " used when the client option of the component or the openSearchClient option is set.")
    private boolean enableSniffer;
    @UriParam(label = "advanced", defaultValue = "" + OpensearchConstants.DEFAULT_SNIFFER_INTERVAL,
              description = "The interval in milliseconds between two reads of the nodes of the cluster, when enableSniffer"
                            + " is set. It must be greater than 0.")
    private int snifferInterval = OpensearchConstants.DEFAULT_SNIFFER_INTERVAL;
    @UriParam(label = "advanced", defaultValue = "" + OpensearchConstants.DEFAULT_AFTER_FAILURE_DELAY,
              description = "The delay in milliseconds before the Sniffer reads the nodes of the cluster after a failed"
                            + " request, when enableSniffer is set. The sniffer schedules a read after the delay, in addition"
                            + " to its regular interval.")
    private int sniffAfterFailureDelay = OpensearchConstants.DEFAULT_AFTER_FAILURE_DELAY;
    @UriParam(label = "advanced", defaultValue = "ObjectNode",
              description = "The class to use when deserializing the documents. The CamelOpensearchDocumentClass header"
                            + " replaces this option when allowDocumentClassFromHeader is enabled.")
    private Class<?> documentClass = ObjectNode.class;
    @UriParam(label = "advanced", defaultValue = "false", security = "insecure:serialization",
              description = "Whether the CamelOpensearchDocumentClass header, when set, is used instead of the"
                            + " documentClass option as the class to use when deserializing the documents. The header is"
                            + " ignored by default. Enable it only when the routes control the value of the header.")
    private boolean allowDocumentClassFromHeader;
    @UriParam(label = "advanced",
              description = "The HostnameVerifier to use for the HTTPS connections, when enableSSL is set. By default none is"
                            + " set, and the HTTP client checks the host name itself.")
    private HostnameVerifier hostnameVerifier;

    public Integer getFrom() {
        return from;
    }

    /**
     * The offset of the first hit that Search returns when the body is JSON text or a Map. It replaces the from of the
     * body, and the CamelOpensearchFrom header replaces this option.
     */
    public void setFrom(Integer from) {
        this.from = from;
    }

    public Integer getSize() {
        return size;
    }

    /**
     * The maximum number of hits that Search returns when the body is JSON text or a Map. It replaces the size of the
     * body, and the CamelOpensearchSize header replaces this option.
     */
    public void setSize(Integer size) {
        this.size = size;
    }

    public String getClusterName() {
        return clusterName;
    }

    /**
     * The name of the OpenSearch cluster. The producer uses it only in its log messages: the hostAddresses option, the
     * client option of the component or the openSearchClient option sets the nodes to connect to.
     */
    public void setClusterName(String clusterName) {
        this.clusterName = clusterName;
    }

    public OpensearchOperation getOperation() {
        return operation;
    }

    /**
     * The operation that the producer performs. The CamelOpensearchOperation header replaces this option. A request of
     * the OpenSearch Java client in the body, such as an IndexRequest or a SearchRequest, sets the operation by its
     * type and replaces both.
     */
    public void setOperation(OpensearchOperation operation) {
        this.operation = operation;
    }

    public String getIndexName() {
        return indexName;
    }

    /**
     * The name of the index that the operation acts on. Bulk uses it as the default index of its operations, and
     * DeleteIndex deletes this index instead of the one named by the body. The CamelOpensearchIndexName header replaces
     * this option, and a request of the OpenSearch Java client in the body keeps its own index.
     */
    public void setIndexName(String indexName) {
        this.indexName = indexName;
    }

    public String getHostAddresses() {
        return hostAddresses;
    }

    /**
     * The comma-separated list of the nodes to connect to, each as host:port or [host]:port for IPv6, for example
     * os1:9200,os2:9200. The port is 9200 if not set, and the scheme is https when enableSSL is set. Required unless
     * the client option of the component or the openSearchClient option is set.
     */
    public void setHostAddresses(String hostAddresses) {
        this.hostAddresses = hostAddresses;
    }

    public int getWaitForActiveShards() {
        return waitForActiveShards;
    }

    /**
     * The number of active shard copies that Index and Update wait for before they write. The default of 1 waits only
     * for the primary shard. The CamelOpensearchWaitForActiveShards header replaces this option.
     */
    public void setWaitForActiveShards(int waitForActiveShards) {
        this.waitForActiveShards = waitForActiveShards;
    }

    public List<HttpHost> getHostAddressesList() {
        return hostAddressesList;
    }

    public void setHostAddressesList(List<HttpHost> hostAddressesList) {
        this.hostAddressesList = hostAddressesList;
    }

    public int getSocketTimeout() {
        return socketTimeout;
    }

    /**
     * The socket timeout in milliseconds: the longest time that the client waits for data from a node before the
     * request fails. Not used when the client option of the component or the openSearchClient option is set.
     */
    public void setSocketTimeout(int socketTimeout) {
        this.socketTimeout = socketTimeout;
    }

    public int getConnectionTimeout() {
        return connectionTimeout;
    }

    /**
     * The connect timeout in milliseconds: the longest time that the client waits to establish the connection to a
     * node. Not used when the client option of the component or the openSearchClient option is set.
     */
    public void setConnectionTimeout(int connectionTimeout) {
        this.connectionTimeout = connectionTimeout;
    }

    public String getUser() {
        return user;
    }

    public void setUser(String user) {
        this.user = user;
    }

    public String getPassword() {
        return password;
    }

    public void setPassword(String password) {
        this.password = password;
    }

    public String getApiKey() {
        return apiKey;
    }

    public void setApiKey(String apiKey) {
        this.apiKey = apiKey;
    }

    public boolean isEnableSSL() {
        return enableSSL;
    }

    /**
     * Whether to connect to the nodes of hostAddresses with HTTPS instead of HTTP. The default SSLContext of the JVM is
     * used unless sslContextParameters or certificatePath is set.
     */
    public void setEnableSSL(boolean enableSSL) {
        this.enableSSL = enableSSL;
    }

    public String getCertificatePath() {
        return certificatePath;
    }

    /**
     * The CA certificate, in X.509 format, that the client trusts for the HTTPS connections to the OpenSearch cluster.
     * It is loaded from the classpath by default, or with the prefix classpath:, file: or http:. It needs enableSSL,
     * and sslContextParameters takes precedence.
     */
    public void setCertificatePath(String certificatePath) {
        this.certificatePath = certificatePath;
    }

    @Deprecated
    public int getMaxRetryTimeout() {
        return maxRetryTimeout;
    }

    /**
     * Deprecated: this option has no effect. It was used by the old low-level REST client and is ignored by the current
     * client.
     */
    @Deprecated
    public void setMaxRetryTimeout(int maxRetryTimeout) {
        this.maxRetryTimeout = maxRetryTimeout;
    }

    public boolean isDisconnect() {
        return disconnect;
    }

    /**
     * Whether the producer creates the client for each exchange and closes it when the exchange is done, instead of
     * keeping one client from its start to its stop. Not used when the client option of the component or the
     * openSearchClient option is set.
     */
    public void setDisconnect(boolean disconnect) {
        this.disconnect = disconnect;
    }

    public boolean isEnableSniffer() {
        return enableSniffer;
    }

    /**
     * Whether to start the Sniffer of the OpenSearch REST client, which reads the nodes of the cluster from its Nodes
     * Info API at an interval and updates the nodes that the client uses. The nodes it finds get the scheme of the
     * configured hosts: https when enableSSL is set. Not used when the client option of the component or the
     * openSearchClient option is set.
     */
    public void setEnableSniffer(boolean enableSniffer) {
        this.enableSniffer = enableSniffer;
    }

    public int getSnifferInterval() {
        return snifferInterval;
    }

    /**
     * The interval in milliseconds between two reads of the nodes of the cluster, when enableSniffer is set. It must be
     * greater than 0.
     */
    public void setSnifferInterval(int snifferInterval) {
        this.snifferInterval = snifferInterval;
    }

    public int getSniffAfterFailureDelay() {
        return sniffAfterFailureDelay;
    }

    /**
     * The delay in milliseconds before the Sniffer reads the nodes of the cluster after a failed request, when
     * enableSniffer is set. The sniffer schedules a read after the delay, in addition to its regular interval.
     */
    public void setSniffAfterFailureDelay(int sniffAfterFailureDelay) {
        this.sniffAfterFailureDelay = sniffAfterFailureDelay;
    }

    public boolean isUseScroll() {
        return useScroll;
    }

    /**
     * Whether Search reads all the hits with the scroll API. The body is then an OpensearchScrollRequestIterator of the
     * hits, which sends the scroll requests while it is read and is to be closed after use. The
     * CamelOpensearchUseScroll header replaces this option.
     */
    public void setUseScroll(boolean useScroll) {
        this.useScroll = useScroll;
    }

    public int getScrollKeepAliveMs() {
        return scrollKeepAliveMs;
    }

    /**
     * The time in milliseconds that OpenSearch keeps the search context of a scroll alive between two scroll requests,
     * when useScroll is set. The CamelOpensearchScrollKeepAliveMs header replaces this option.
     */
    public void setScrollKeepAliveMs(int scrollKeepAliveMs) {
        this.scrollKeepAliveMs = scrollKeepAliveMs;
    }

    public Class<?> getDocumentClass() {
        return documentClass;
    }

    /**
     * The class to use when deserializing the documents. The CamelOpensearchDocumentClass header replaces this option
     * when allowDocumentClassFromHeader is enabled.
     */
    public void setDocumentClass(Class<?> documentClass) {
        this.documentClass = documentClass;
    }

    public boolean isAllowDocumentClassFromHeader() {
        return allowDocumentClassFromHeader;
    }

    /**
     * Whether the CamelOpensearchDocumentClass header, when set, is used instead of the documentClass option as the
     * class to use when deserializing the documents. The header is ignored by default. Enable it only when the routes
     * control the value of the header.
     */
    public void setAllowDocumentClassFromHeader(boolean allowDocumentClassFromHeader) {
        this.allowDocumentClassFromHeader = allowDocumentClassFromHeader;
    }

    public HostnameVerifier getHostnameVerifier() {
        return hostnameVerifier;
    }

    /**
     * The HostnameVerifier to use for the HTTPS connections, when enableSSL is set. By default none is set, and the
     * HTTP client checks the host name itself.
     */
    public void setHostnameVerifier(HostnameVerifier hostnameVerifier) {
        this.hostnameVerifier = hostnameVerifier;
    }

    public SSLContextParameters getSslContextParameters() {
        return sslContextParameters;
    }

    /**
     * To configure security using SSLContextParameters, which sets the protocols, cipher suites, named groups and
     * signature schemes of the HTTPS connection. It takes precedence over certificatePath, and it needs enableSSL.
     */
    public void setSslContextParameters(SSLContextParameters sslContextParameters) {
        this.sslContextParameters = sslContextParameters;
    }
}
