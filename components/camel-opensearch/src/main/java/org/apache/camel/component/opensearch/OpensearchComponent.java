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

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Map;

import org.apache.camel.CamelContext;
import org.apache.camel.Endpoint;
import org.apache.camel.SSLContextParametersAware;
import org.apache.camel.spi.Metadata;
import org.apache.camel.spi.annotations.Component;
import org.apache.camel.support.DefaultComponent;
import org.apache.camel.support.jsse.SSLContextParameters;
import org.apache.camel.util.ObjectHelper;
import org.apache.hc.core5.http.HttpHost;
import org.opensearch.client.RestClient;
import org.opensearch.client.opensearch.OpenSearchClient;

/**
 * Represents the component that manages {@link OpensearchEndpoint}.
 */
@Component("opensearch")
public class OpensearchComponent extends DefaultComponent implements SSLContextParametersAware {

    @Metadata(label = "advanced", autowired = true,
              description = "To use an existing org.opensearch.client.RestClient, shared by all the endpoints of the"
                            + " component, instead of a client that each producer creates. The hostAddresses, timeout,"
                            + " authentication, SSL, sniffer and disconnect options are then not used, and the producers do not"
                            + " close the client. The openSearchClient option takes precedence over it.")
    private RestClient client;
    @Metadata(label = "advanced", autowired = true,
              description = "To use an existing org.opensearch.client.opensearch.OpenSearchClient, shared by all the"
                            + " endpoints of the component that do not set their own, instead of a client that each producer"
                            + " creates. It takes precedence over the client option. The hostAddresses, timeout, authentication,"
                            + " SSL, sniffer and disconnect options are then not used, and the producers do not close the"
                            + " client.")
    private OpenSearchClient openSearchClient;
    @Metadata(description = "The comma-separated list of the nodes to connect to, each as host:port or [host]:port for IPv6,"
                            + " for example os1:9200,os2:9200. The port is 9200 if not set, and the scheme is https when"
                            + " enableSSL is set. Required unless the client or openSearchClient option is set.")
    private String hostAddresses;
    @Metadata(defaultValue = "" + OpensearchConstants.DEFAULT_SOCKET_TIMEOUT,
              description = "The socket timeout in milliseconds: the longest time that the client waits for data from a node"
                            + " before the request fails. Not used when the client or openSearchClient option is set.")
    private int socketTimeout = OpensearchConstants.DEFAULT_SOCKET_TIMEOUT;
    @Metadata(deprecationNote = "This option has no effect and is ignored by the current client.",
              defaultValue = "" + OpensearchConstants.MAX_RETRY_TIMEOUT,
              description = "Deprecated: this option has no effect. It was used by the old low-level REST client and is"
                            + " ignored by the current client.")
    private int maxRetryTimeout = OpensearchConstants.MAX_RETRY_TIMEOUT;
    @Metadata(defaultValue = "" + OpensearchConstants.DEFAULT_CONNECTION_TIMEOUT,
              description = "The connect timeout in milliseconds: the longest time that the client waits to establish the"
                            + " connection to a node. Not used when the client or openSearchClient option is set.")
    private int connectionTimeout = OpensearchConstants.DEFAULT_CONNECTION_TIMEOUT;
    @Metadata(label = "security", security = "secret",
              description = "The user name for HTTP basic authentication to the nodes, used only together with password. It"
                            + " cannot be combined with apiKey. Not used when the client or openSearchClient option is set.")
    private String user;
    @Metadata(label = "security", security = "secret",
              description = "The password for HTTP basic authentication to the nodes, used only together with user. Not used"
                            + " when the client or openSearchClient option is set.")
    private String password;
    @Metadata(label = "security", security = "secret",
              description = "API key to authenticate with, sent in the Authorization header instead of a user and password:"
                            + " the token OpenSearch returns when the key is created (it starts with os_), as is. API keys need"
                            + " OpenSearch 3.7 or newer. The key is only sent to the configured hosts and the nodes found by the"
                            + " sniffer. Not used when the client or openSearchClient option is set.")
    private String apiKey;
    @Metadata(label = "security",
              description = "Whether to connect to the nodes of hostAddresses with HTTPS instead of HTTP. The default"
                            + " SSLContext of the JVM is used unless sslContextParameters, or the certificatePath option of the"
                            + " endpoint, is set.")
    private boolean enableSSL;
    @Metadata(label = "security",
              description = "To configure security using SSLContextParameters, which sets the protocols, cipher suites, named"
                            + " groups and signature schemes of the HTTPS connection. It takes precedence over the"
                            + " certificatePath option of the endpoint, and it needs enableSSL.")
    private SSLContextParameters sslContextParameters;
    @Metadata(label = "security", defaultValue = "false",
              description = "Whether to use the global SSLContextParameters of the CamelContext for an endpoint that has no"
                            + " sslContextParameters.")
    private boolean useGlobalSslContextParameters;
    @Metadata(label = "advanced",
              description = "Whether to start the Sniffer of the OpenSearch REST client, which reads the nodes of the"
                            + " cluster from its Nodes Info API at an interval and updates the nodes that the client uses. The"
                            + " nodes it finds get the scheme of the configured hosts: https when enableSSL is set. Not"
                            + " used when the client or openSearchClient option is set.")
    private boolean enableSniffer;
    @Metadata(label = "advanced", defaultValue = "" + OpensearchConstants.DEFAULT_SNIFFER_INTERVAL,
              description = "The interval in milliseconds between two reads of the nodes of the cluster, when enableSniffer"
                            + " is set. It must be greater than 0.")
    private int snifferInterval = OpensearchConstants.DEFAULT_SNIFFER_INTERVAL;
    @Metadata(label = "advanced", defaultValue = "" + OpensearchConstants.DEFAULT_AFTER_FAILURE_DELAY,
              description = "The delay in milliseconds before the Sniffer reads the nodes of the cluster after a failed"
                            + " request, when enableSniffer is set. The sniffer schedules a read after the delay, in addition"
                            + " to its regular interval.")
    private int sniffAfterFailureDelay = OpensearchConstants.DEFAULT_AFTER_FAILURE_DELAY;

    public OpensearchComponent() {
        this(null);
    }

    public OpensearchComponent(CamelContext context) {
        super(context);
    }

    @Override
    @SuppressWarnings("deprecation") // copies the deprecated maxRetryTimeout option while it still exists
    protected Endpoint createEndpoint(String uri, String remaining, Map<String, Object> parameters) throws Exception {
        OpensearchConfiguration config = new OpensearchConfiguration();
        config.setHostAddresses(this.getHostAddresses());
        config.setSocketTimeout(this.getSocketTimeout());
        config.setMaxRetryTimeout(this.getMaxRetryTimeout());
        config.setConnectionTimeout(this.getConnectionTimeout());
        config.setUser(this.getUser());
        config.setEnableSSL(this.isEnableSSL());
        config.setPassword(this.getPassword());
        config.setApiKey(this.getApiKey());
        config.setEnableSniffer(this.isEnableSniffer());
        config.setSnifferInterval(this.getSnifferInterval());
        config.setSniffAfterFailureDelay(this.getSniffAfterFailureDelay());
        config.setClusterName(remaining);
        config.setSslContextParameters(this.getSslContextParameters());

        // a user without a password is not used for basic authentication, so it does not clash with an apiKey
        if (ObjectHelper.isNotEmpty(config.getApiKey()) && ObjectHelper.isNotEmpty(config.getUser())
                && ObjectHelper.isNotEmpty(config.getPassword())) {
            throw new IllegalArgumentException(
                    "Both apiKey and user and password are configured on the opensearch component: use either apiKey, or user and password");
        }

        Endpoint endpoint = new OpensearchEndpoint(uri, this, config, client, openSearchClient);
        setProperties(endpoint, parameters);
        if (config.getSslContextParameters() == null) {
            config.setSslContextParameters(retrieveGlobalSslContextParameters());
        }
        config.setHostAddressesList(parseHostAddresses(config.getHostAddresses(), config));

        return endpoint;
    }

    private List<HttpHost> parseHostAddresses(String ipsString, OpensearchConfiguration config) {
        if (ipsString == null || ipsString.isEmpty()) {
            return null;
        }
        List<String> addressesStr = Arrays.asList(ipsString.split(","));
        List<HttpHost> addressesTrAd = new ArrayList<>(addressesStr.size());
        for (String address : addressesStr) {
            String hostname;
            int port;

            address = address.trim();
            // Handle IPv6 addresses in [host]:port format
            if (address.startsWith("[")) {
                int closeBracket = address.indexOf(']');
                if (closeBracket == -1) {
                    throw new IllegalArgumentException("Invalid IPv6 address format (missing closing bracket): " + address);
                }
                hostname = address.substring(1, closeBracket);
                if (hostname.contains("/")) {
                    throw new IllegalArgumentException("Invalid host address (contains scheme): " + address);
                }
                // Check if there's a port after the closing bracket
                if (closeBracket + 1 < address.length()) {
                    if (address.charAt(closeBracket + 1) != ':') {
                        throw new IllegalArgumentException("Invalid IPv6 address format (expected ':' after ]): " + address);
                    }
                    port = Integer.parseInt(address.substring(closeBracket + 2));
                } else {
                    port = OpensearchConstants.DEFAULT_PORT;
                }
            } else {
                // IPv4 or hostname in host:port format
                int lastColon = address.lastIndexOf(':');
                if (lastColon > 0) {
                    hostname = address.substring(0, lastColon);
                    port = Integer.parseInt(address.substring(lastColon + 1));
                } else {
                    hostname = address;
                    port = OpensearchConstants.DEFAULT_PORT;
                }
                if (hostname.contains("/")) {
                    throw new IllegalArgumentException("Invalid host address (contains scheme): " + address);
                }
            }

            addressesTrAd.add(new HttpHost(config.isEnableSSL() ? "HTTPS" : "HTTP", hostname, port));
        }
        return addressesTrAd;
    }

    public RestClient getClient() {
        return client;
    }

    /**
     * To use an existing org.opensearch.client.RestClient, shared by all the endpoints of the component, instead of a
     * client that each producer creates. The hostAddresses, timeout, authentication, SSL, sniffer and disconnect
     * options are then not used, and the producers do not close the client. The openSearchClient option takes
     * precedence over it.
     */
    public void setClient(RestClient client) {
        this.client = client;
    }

    public OpenSearchClient getOpenSearchClient() {
        return openSearchClient;
    }

    /**
     * To use an existing org.opensearch.client.opensearch.OpenSearchClient, shared by all the endpoints of the
     * component that do not set their own, instead of a client that each producer creates. It takes precedence over the
     * client option. The hostAddresses, timeout, authentication, SSL, sniffer and disconnect options are then not used,
     * and the producers do not close the client.
     */
    public void setOpenSearchClient(OpenSearchClient openSearchClient) {
        this.openSearchClient = openSearchClient;
    }

    public String getHostAddresses() {
        return hostAddresses;
    }

    /**
     * The comma-separated list of the nodes to connect to, each as host:port or [host]:port for IPv6, for example
     * os1:9200,os2:9200. The port is 9200 if not set, and the scheme is https when enableSSL is set. Required unless
     * the client or openSearchClient option is set.
     */
    public void setHostAddresses(String hostAddresses) {
        this.hostAddresses = hostAddresses;
    }

    public int getSocketTimeout() {
        return socketTimeout;
    }

    /**
     * The socket timeout in milliseconds: the longest time that the client waits for data from a node before the
     * request fails. Not used when the client or openSearchClient option is set.
     */
    public void setSocketTimeout(int socketTimeout) {
        this.socketTimeout = socketTimeout;
    }

    public int getConnectionTimeout() {
        return connectionTimeout;
    }

    /**
     * The connect timeout in milliseconds: the longest time that the client waits to establish the connection to a
     * node. Not used when the client or openSearchClient option is set.
     */
    public void setConnectionTimeout(int connectionTimeout) {
        this.connectionTimeout = connectionTimeout;
    }

    public String getUser() {
        return user;
    }

    /**
     * The user name for HTTP basic authentication to the nodes, used only together with password. It cannot be combined
     * with apiKey. Not used when the client or openSearchClient option is set.
     */
    public void setUser(String user) {
        this.user = user;
    }

    public String getPassword() {
        return password;
    }

    /**
     * The password for HTTP basic authentication to the nodes, used only together with user. Not used when the client
     * or openSearchClient option is set.
     */
    public void setPassword(String password) {
        this.password = password;
    }

    public String getApiKey() {
        return apiKey;
    }

    /**
     * API key to authenticate with, sent in the Authorization header instead of a user and password: the token
     * OpenSearch returns when the key is created (it starts with os_), as is. API keys need OpenSearch 3.7 or newer.
     * The key is only sent to the configured hosts and the nodes found by the sniffer. Not used when the client or
     * openSearchClient option is set.
     */
    public void setApiKey(String apiKey) {
        this.apiKey = apiKey;
    }

    public boolean isEnableSSL() {
        return enableSSL;
    }

    /**
     * Whether to connect to the nodes of hostAddresses with HTTPS instead of HTTP. The default SSLContext of the JVM is
     * used unless sslContextParameters, or the certificatePath option of the endpoint, is set.
     */
    public void setEnableSSL(boolean enableSSL) {
        this.enableSSL = enableSSL;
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

    public boolean isEnableSniffer() {
        return enableSniffer;
    }

    /**
     * Whether to start the Sniffer of the OpenSearch REST client, which reads the nodes of the cluster from its Nodes
     * Info API at an interval and updates the nodes that the client uses. The nodes it finds get the scheme of the
     * configured hosts: https when enableSSL is set. Not used when the client or openSearchClient option is set.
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

    public SSLContextParameters getSslContextParameters() {
        return sslContextParameters;
    }

    /**
     * To configure security using SSLContextParameters, which sets the protocols, cipher suites, named groups and
     * signature schemes of the HTTPS connection. It takes precedence over the certificatePath option of the endpoint,
     * and it needs enableSSL.
     */
    public void setSslContextParameters(SSLContextParameters sslContextParameters) {
        this.sslContextParameters = sslContextParameters;
    }

    @Override
    public boolean isUseGlobalSslContextParameters() {
        return useGlobalSslContextParameters;
    }

    /**
     * Whether to use the global SSLContextParameters of the CamelContext for an endpoint that has no
     * sslContextParameters.
     */
    @Override
    public void setUseGlobalSslContextParameters(boolean useGlobalSslContextParameters) {
        this.useGlobalSslContextParameters = useGlobalSslContextParameters;
    }

}
