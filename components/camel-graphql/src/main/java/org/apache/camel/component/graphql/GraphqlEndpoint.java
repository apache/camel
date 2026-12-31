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
package org.apache.camel.component.graphql;

import java.io.IOException;
import java.io.InputStream;
import java.net.URI;
import java.net.URISyntaxException;
import java.util.Map;

import org.apache.camel.Category;
import org.apache.camel.Component;
import org.apache.camel.Consumer;
import org.apache.camel.Processor;
import org.apache.camel.Producer;
import org.apache.camel.RuntimeCamelException;
import org.apache.camel.component.http.HttpClientConfigurer;
import org.apache.camel.http.base.HttpHeaderFilterStrategy;
import org.apache.camel.spi.BodyType;
import org.apache.camel.spi.BodyType.Carrier;
import org.apache.camel.spi.BodyTypes;
import org.apache.camel.spi.EndpointServiceLocation;
import org.apache.camel.spi.HeaderFilterStrategy;
import org.apache.camel.spi.Metadata;
import org.apache.camel.spi.UriEndpoint;
import org.apache.camel.spi.UriParam;
import org.apache.camel.spi.UriPath;
import org.apache.camel.support.DefaultEndpoint;
import org.apache.camel.support.ResourceHelper;
import org.apache.camel.util.IOHelper;
import org.apache.camel.util.json.JsonObject;
import org.apache.hc.client5.http.auth.AuthScope;
import org.apache.hc.client5.http.auth.CredentialsStore;
import org.apache.hc.client5.http.auth.UsernamePasswordCredentials;
import org.apache.hc.client5.http.classic.HttpClient;
import org.apache.hc.client5.http.impl.DefaultSchemePortResolver;
import org.apache.hc.client5.http.impl.auth.BasicCredentialsProvider;
import org.apache.hc.client5.http.impl.classic.HttpClientBuilder;
import org.apache.hc.core5.http.Header;
import org.apache.hc.core5.http.HttpHeaders;
import org.apache.hc.core5.http.HttpHost;
import org.apache.hc.core5.http.HttpRequest;
import org.apache.hc.core5.http.message.BasicHeader;
import org.apache.hc.core5.net.URIAuthority;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Send GraphQL queries and mutations and receive subscription events.
 */
@UriEndpoint(firstVersion = "3.0.0", scheme = "graphql", title = "GraphQL", syntax = "graphql:httpUri",
             category = { Category.API }, lenientProperties = true,
             headersClass = GraphqlConstants.class)
@BodyTypes(consumerOut = @BodyType(value = Carrier.TEXT,
                                   description = "The GraphQL result of each subscription event as JSON text, including any data and errors."),
           producerIn = @BodyType(value = { Carrier.TEXT, Carrier.BYTES, Carrier.STREAM, Carrier.FILE },
                                  dependsOn = { "query", "queryFile", "queryHeader" },
                                  description = "The query, when none of query, queryFile and queryHeader is set: text, or"
                                                + " bytes, a stream or a file of it; another body, such as a Map, fails. With"
                                                + " one of them the body is not sent, except that a Map body, such as an"
                                                + " org.apache.camel.util.json.JsonObject, is the variables when neither"
                                                + " variables nor variablesHeader is set"),
           producerOut = @BodyType(value = { Carrier.TEXT, Carrier.NULL },
                                   description = "The response as text, the JSON with the data and errors of GraphQL: unmarshal"
                                                 + " it to read them. Errors in the response do not fail the exchange; a status"
                                                 + " outside 2xx does, unless throwExceptionOnFailure=false, which keeps the"
                                                 + " response as text. null for a response without a body"))
public class GraphqlEndpoint extends DefaultEndpoint implements EndpointServiceLocation {

    private static final Logger LOG = LoggerFactory.getLogger(GraphqlEndpoint.class);

    @UriPath(description = "The URL of the GraphQL server. Use http or https for queries and mutations and ws or wss for "
                           + "subscriptions over the graphql-transport-ws WebSocket subprotocol. "
                           + "Endpoint parameters that are not options of this component are added to the query string of this "
                           + "URL.")
    @Metadata(required = true)
    private URI httpUri;
    @UriParam(label = "producer",
              description = "The HTTP proxy to send the requests through, as hostname:port, such as proxy:3128. Without a port, "
                            + "port 80 is used. An IPv6 address is written in brackets, such as [::1]:3128. The connection to the "
                            + "proxy is plain HTTP, and an https request is tunneled through it with CONNECT. Proxy "
                            + "authentication cannot be configured with this option.")
    private String proxyHost;
    @UriParam(label = "security", security = "secret",
              description = "The access token sent in the Authorization header, prefixed by jwtAuthorizationType. The consumer "
                            + "sends it in the WebSocket handshake. The producer sends it to the scheme, host and port of httpUri "
                            + "unless the request already has an Authorization header.")
    private String accessToken;
    @UriParam(label = "consumer", defaultValue = "10000",
              description = "How long to wait in milliseconds for connection_ack after sending connection_init. Must be positive.")
    private long connectionInitWaitTimeout = 10000;
    @UriParam(label = "consumer,advanced", defaultValue = "10000",
              description = "Timeout in milliseconds for opening the WebSocket, sending a message or closing the connection. "
                            + "Must be positive. Camel's graceful shutdown timeout governs delivery of accepted events.")
    private long webSocketTimeout = 10000;
    @UriParam(label = "consumer,advanced", defaultValue = "16",
              description = "Maximum number of subscription events waiting for the current exchange to finish. Must be positive. "
                            + "If the queue overflows, the consumer reports an error, closes the connection and drains accepted events.")
    private int queueSize = 16;
    @UriParam(label = "consumer,advanced", defaultValue = "1048576",
              description = "Maximum incoming WebSocket text message length in UTF-16 code units, across all fragments. "
                            + "Must be positive. A larger message ends the subscription.")
    private int maxMessageSize = 1048576;
    @UriParam(label = "producer,security", security = "secret",
              description = "The username for HTTP authentication with the server, used together with password. Apache HttpClient "
                            + "sends the credentials only after the server answers with a 401 challenge (such as Basic or Digest), "
                            + "and only to the scheme, host and port of httpUri.")
    private String username;
    @UriParam(label = "producer,security", security = "secret",
              description = "The password for HTTP authentication with the server, used together with username. Apache HttpClient "
                            + "sends the credentials only after the server answers with a 401 challenge (such as Basic or Digest), "
                            + "and only to the scheme, host and port of httpUri.")
    private String password;
    @UriParam(label = "security", defaultValue = "Bearer",
              description = "The authorization scheme written before the accessToken in the Authorization header. The token does "
                            + "not need to be a JWT.")
    private String jwtAuthorizationType;
    @UriParam(description = "The GraphQL document with the query, mutation or subscription to execute. It takes precedence "
                            + "over queryFile, queryHeader and the message body. A consumer requires query or queryFile.")
    private String query;
    @UriParam(description = "The resource with the GraphQL document to send, read once when the endpoint starts; the endpoint "
                            + "fails to start when the resource does not exist. A name without a "
                            + "prefix is loaded from the classpath; use the file: prefix for the file system, or another resource "
                            + "prefix such as http:. Not used when query is set; it takes precedence over queryHeader and the "
                            + "message body.")
    private String queryFile;
    @UriParam(description = "The name of the operation in the GraphQL document to execute, sent as the operationName field of the "
                            + "JSON body. GraphQL requires it when the document defines more than one operation.")
    private String operationName;
    @UriParam(description = "The variables of the operation, as a JsonObject (such as a reference to a bean in the registry), "
                            + "sent as the variables field of the JSON body. It takes precedence over variablesHeader and a Map "
                            + "body. Without variables, an empty JSON object is sent.")
    private JsonObject variables;
    @UriParam(label = "producer",
              description = "The name of a header with the variables of the operation, as a Map such as a JsonObject. Used when "
                            + "variables is not set, and it takes precedence over a Map body. The header is not sent as an HTTP "
                            + "header.")
    private String variablesHeader;
    @UriParam(label = "producer",
              description = "The name of a header with the GraphQL document to send, as text. Used when query and queryFile are "
                            + "not set, instead of the message body. The header is not sent as an HTTP header.")
    private String queryHeader;
    @UriParam(label = "producer,advanced",
              description = "A custom Apache HttpClient 5 (classic) to send the requests with, instead of one that the http "
                            + "component creates. The proxyHost, accessToken, username and password options, and the client "
                            + "settings of the http component, are not applied to it: configure them on the client itself.")
    private HttpClient httpClient;
    @UriParam(label = "producer", defaultValue = "true",
              description = "Whether to fail the exchange with an HttpOperationFailedException when the HTTP status code of"
                            + " the response is not 2xx. Set it to false to get the response body whatever the status code,"
                            + " with the code in the CamelHttpResponseCode header. GraphQL errors in a 2xx response do not"
                            + " fail the exchange.")
    private boolean throwExceptionOnFailure = true;
    @UriParam(label = "producer,advanced",
              description = "The HeaderFilterStrategy that decides which headers of the message are sent as HTTP request"
                            + " headers, and which HTTP response headers are set on the message. The default"
                            + " HttpHeaderFilterStrategy filters out the Camel headers and HTTP headers such as Content-Length"
                            + " and Host.")
    private HeaderFilterStrategy headerFilterStrategy;

    public GraphqlEndpoint(String uri, Component component) {
        super(uri, component);
    }

    @Override
    public String getServiceUrl() {
        if (httpUri != null) {
            return httpUri.toString();
        }
        return null;
    }

    @Override
    public Map<String, String> getServiceMetadata() {
        if (username != null) {
            return Map.of("username", username);
        }
        return null;
    }

    @Override
    protected void doStart() throws Exception {
        super.doStart();
        // read the query file now, so a missing resource fails the startup and not every exchange
        loadQueryFile();
        if (headerFilterStrategy == null) {
            headerFilterStrategy = new HttpHeaderFilterStrategy();
        }
    }

    @Override
    public String getServiceProtocol() {
        return isWebSocket() ? httpUri.getScheme() : "rest";
    }

    boolean isWebSocket() {
        return httpUri != null && ("ws".equalsIgnoreCase(httpUri.getScheme()) || "wss".equalsIgnoreCase(httpUri.getScheme()));
    }

    @Override
    public Producer createProducer() throws Exception {
        return new GraphqlProducer(this);
    }

    @Override
    public Consumer createConsumer(Processor processor) throws Exception {
        GraphqlConsumer consumer = new GraphqlConsumer(this, processor);
        configureConsumer(consumer);
        return consumer;
    }

    static JsonObject createRequest(String query, String operationName, JsonObject variables) {
        JsonObject request = new JsonObject();
        request.put("query", query);
        request.put("operationName", operationName);
        request.put("variables", variables != null ? variables : new JsonObject());
        return request;
    }

    /**
     * Parses the proxyHost option, as hostname:port, where the port is optional (the default port of the scheme, 80 for
     * http) and an IPv6 address is in brackets.
     */
    static HttpHost parseProxyHost(String proxyHost) {
        HttpHost proxy;
        try {
            proxy = HttpHost.create(proxyHost);
        } catch (URISyntaxException | IllegalArgumentException e) {
            throw new IllegalArgumentException(
                    "Invalid proxyHost: " + proxyHost + ", expected hostname:port such as proxy:3128, or [::1]:3128 for IPv6",
                    e);
        }
        if (proxy.getPort() < 0) {
            int port = DefaultSchemePortResolver.INSTANCE.resolve(proxy);
            if (port < 0) {
                throw new IllegalArgumentException(
                        "Invalid proxyHost: " + proxyHost + ", the port is required for the scheme " + proxy.getSchemeName());
            }
            proxy = new HttpHost(proxy.getSchemeName(), proxy.getHostName(), port);
        }
        return proxy;
    }

    HttpClientConfigurer createHttpClientConfigurer() {
        return new AuthClientConfigurer();
    }

    private class AuthClientConfigurer implements HttpClientConfigurer {
        @Override
        public void configureHttpClient(HttpClientBuilder httpClientBuilder) {
            if (proxyHost != null) {
                httpClientBuilder.setProxy(parseProxyHost(proxyHost));
            }
            boolean basicAuth = username != null && password != null;
            if (accessToken == null && !basicAuth) {
                return;
            }
            // the credentials belong to the authority of httpUri, as camel-http does for its own (CAMEL-24452)
            String scheme = httpUri.getScheme();
            URIAuthority authority = httpUriAuthority();
            if (scheme == null || authority == null) {
                LOG.warn("Cannot read the scheme, host and port of httpUri on {}: the access token and the basic "
                         + "credentials are not sent",
                        GraphqlEndpoint.this);
                return;
            }
            String host = authority.getHostName();
            int port = effectivePort(scheme, authority.getPort());
            if (accessToken != null) {
                String authType = "Bearer";
                if (jwtAuthorizationType != null) {
                    authType = jwtAuthorizationType;
                }
                Header authorization = new BasicHeader(HttpHeaders.AUTHORIZATION, authType + " " + accessToken);
                // added per request rather than as a default header, which would go with every request the client
                // executes
                httpClientBuilder.addRequestInterceptorLast((request, entity, context) -> {
                    if (!request.containsHeader(HttpHeaders.AUTHORIZATION) && isAuthority(request, scheme, host, port)) {
                        request.addHeader(authorization);
                    }
                });
            }
            if (basicAuth) {
                CredentialsStore credentialsProvider = new BasicCredentialsProvider();
                credentialsProvider.setCredentials(
                        new AuthScope(scheme, host, port, null, null),
                        new UsernamePasswordCredentials(username, password.toCharArray()));
                httpClientBuilder.setDefaultCredentialsProvider(credentialsProvider);
            }
        }
    }

    private static boolean isAuthority(HttpRequest request, String scheme, String host, int port) {
        URIAuthority target = request.getAuthority();
        return target != null
                && scheme.equalsIgnoreCase(request.getScheme())
                && host.equalsIgnoreCase(target.getHostName())
                && port == effectivePort(scheme, target.getPort());
    }

    /**
     * The authority of httpUri as HttpClient reads it, which also accepts a host name that java.net.URI does not parse,
     * such as one with an underscore.
     */
    private URIAuthority httpUriAuthority() {
        if (httpUri.getHost() != null) {
            return new URIAuthority(httpUri.getHost(), httpUri.getPort());
        }
        if (httpUri.getRawAuthority() == null) {
            return null;
        }
        try {
            return URIAuthority.create(httpUri.getRawAuthority());
        } catch (URISyntaxException e) {
            return null;
        }
    }

    private static int effectivePort(String scheme, int port) {
        if (port >= 0) {
            return port;
        }
        if ("https".equalsIgnoreCase(scheme)) {
            return 443;
        }
        if ("http".equalsIgnoreCase(scheme)) {
            return 80;
        }
        return -1;
    }

    public URI getHttpUri() {
        return httpUri;
    }

    /**
     * The URL of the GraphQL server. Use http or https for queries and mutations and ws or wss for subscriptions over
     * the graphql-transport-ws WebSocket subprotocol. Endpoint parameters that are not options of this component are
     * added to the query string of this URL.
     */
    public void setHttpUri(URI httpUri) {
        this.httpUri = httpUri;
    }

    public String getProxyHost() {
        return proxyHost;
    }

    /**
     * The HTTP proxy to send the requests through, as hostname:port, such as proxy:3128. Without a port, port 80 is
     * used. An IPv6 address is written in brackets, such as [::1]:3128. The connection to the proxy is plain HTTP, and
     * an https request is tunneled through it with CONNECT. Proxy authentication cannot be configured with this option.
     */
    public void setProxyHost(String proxyHost) {
        this.proxyHost = proxyHost;
    }

    public String getAccessToken() {
        return accessToken;
    }

    /**
     * The access token sent in the Authorization header, prefixed by jwtAuthorizationType. The consumer sends it in the
     * WebSocket handshake. The producer sends it to the scheme, host and port of httpUri unless the request already has
     * an Authorization header.
     */
    public void setAccessToken(String accessToken) {
        this.accessToken = accessToken;
    }

    public long getConnectionInitWaitTimeout() {
        return connectionInitWaitTimeout;
    }

    /**
     * How long to wait in milliseconds for connection_ack after sending connection_init. Must be positive.
     */
    public void setConnectionInitWaitTimeout(long connectionInitWaitTimeout) {
        if (connectionInitWaitTimeout <= 0) {
            throw new IllegalArgumentException("connectionInitWaitTimeout must be positive");
        }
        this.connectionInitWaitTimeout = connectionInitWaitTimeout;
    }

    public long getWebSocketTimeout() {
        return webSocketTimeout;
    }

    /**
     * Timeout in milliseconds for opening the WebSocket, sending a message or closing the connection. Must be positive.
     * Camel's graceful shutdown timeout governs delivery of accepted events.
     */
    public void setWebSocketTimeout(long webSocketTimeout) {
        if (webSocketTimeout <= 0) {
            throw new IllegalArgumentException("webSocketTimeout must be positive");
        }
        this.webSocketTimeout = webSocketTimeout;
    }

    public int getQueueSize() {
        return queueSize;
    }

    /**
     * Maximum number of subscription events waiting for the current exchange to finish. Must be positive. If the queue
     * overflows, the consumer reports an error, closes the connection and drains accepted events.
     */
    public void setQueueSize(int queueSize) {
        if (queueSize <= 0) {
            throw new IllegalArgumentException("queueSize must be positive");
        }
        this.queueSize = queueSize;
    }

    public int getMaxMessageSize() {
        return maxMessageSize;
    }

    /**
     * Maximum incoming WebSocket text message length in UTF-16 code units, across all fragments. Must be positive. A
     * larger message ends the subscription.
     */
    public void setMaxMessageSize(int maxMessageSize) {
        if (maxMessageSize <= 0) {
            throw new IllegalArgumentException("maxMessageSize must be positive");
        }
        this.maxMessageSize = maxMessageSize;
    }

    public String getUsername() {
        return username;
    }

    /**
     * The username for HTTP authentication with the server, used together with password. Apache HttpClient sends the
     * credentials only after the server answers with a 401 challenge (such as Basic or Digest), and only to the scheme,
     * host and port of httpUri.
     */
    public void setUsername(String username) {
        this.username = username;
    }

    public String getPassword() {
        return password;
    }

    /**
     * The password for HTTP authentication with the server, used together with username. Apache HttpClient sends the
     * credentials only after the server answers with a 401 challenge (such as Basic or Digest), and only to the scheme,
     * host and port of httpUri.
     */
    public void setPassword(String password) {
        this.password = password;
    }

    public String getQuery() {
        if (query == null && queryFile != null) {
            loadQueryFile();
        }
        return query;
    }

    private synchronized void loadQueryFile() {
        if (query == null && queryFile != null) {
            InputStream is = null;
            try {
                is = ResourceHelper.resolveMandatoryResourceAsInputStream(getCamelContext(), queryFile);
                query = IOHelper.loadText(is);
            } catch (IOException e) {
                throw new RuntimeCamelException("Failed to read query file: " + queryFile, e);
            } finally {
                IOHelper.close(is);
            }
        }
    }

    /**
     * The authorization scheme written before the accessToken in the Authorization header. The token does not need to
     * be a JWT.
     */
    public void setJwtAuthorizationType(String jwtAuthorizationType) {
        this.jwtAuthorizationType = jwtAuthorizationType;
    }

    public String getJwtAuthorizationType() {
        return this.jwtAuthorizationType;
    }

    /**
     * The GraphQL document with the query, mutation or subscription to execute. It takes precedence over queryFile,
     * queryHeader and the message body. A consumer requires query or queryFile.
     */
    public void setQuery(String query) {
        this.query = query;
    }

    public String getQueryFile() {
        return queryFile;
    }

    /**
     * The resource with the GraphQL document to send, read once when the endpoint starts; the endpoint fails to start
     * when the resource does not exist. A name without a prefix is loaded from the classpath; use the file: prefix for
     * the file system, or another resource prefix such as http:. Not used when query is set; it takes precedence over
     * queryHeader and the message body.
     */
    public void setQueryFile(String queryFile) {
        this.queryFile = queryFile;
    }

    public String getOperationName() {
        return operationName;
    }

    /**
     * The name of the operation in the GraphQL document to execute, sent as the operationName field of the JSON body.
     * GraphQL requires it when the document defines more than one operation.
     */
    public void setOperationName(String operationName) {
        this.operationName = operationName;
    }

    public JsonObject getVariables() {
        return variables;
    }

    /**
     * The variables of the operation, as a JsonObject (such as a reference to a bean in the registry), sent as the
     * variables field of the JSON body. It takes precedence over variablesHeader and a Map body. Without variables, an
     * empty JSON object is sent.
     */
    public void setVariables(JsonObject variables) {
        this.variables = variables;
    }

    public String getVariablesHeader() {
        return variablesHeader;
    }

    /**
     * The name of a header with the variables of the operation, as a Map such as a JsonObject. Used when variables is
     * not set, and it takes precedence over a Map body. The header is not sent as an HTTP header.
     */
    public void setVariablesHeader(String variablesHeader) {
        this.variablesHeader = variablesHeader;
    }

    public String getQueryHeader() {
        return queryHeader;
    }

    /**
     * The name of a header with the GraphQL document to send, as text. Used when query and queryFile are not set,
     * instead of the message body. The header is not sent as an HTTP header.
     */
    public void setQueryHeader(String queryHeader) {
        this.queryHeader = queryHeader;
    }

    public HttpClient getHttpClient() {
        return httpClient;
    }

    /**
     * A custom Apache HttpClient 5 (classic) to send the requests with, instead of one that the http component creates.
     * The proxyHost, accessToken, username and password options, and the client settings of the http component, are not
     * applied to it: configure them on the client itself.
     */
    public void setHttpClient(HttpClient httpClient) {
        this.httpClient = httpClient;
    }

    public boolean isThrowExceptionOnFailure() {
        return throwExceptionOnFailure;
    }

    /**
     * Whether to fail the exchange with an HttpOperationFailedException when the HTTP status code of the response is
     * not 2xx. Set it to false to get the response body whatever the status code, with the code in the
     * CamelHttpResponseCode header. GraphQL errors in a 2xx response do not fail the exchange.
     */
    public void setThrowExceptionOnFailure(boolean throwExceptionOnFailure) {
        this.throwExceptionOnFailure = throwExceptionOnFailure;
    }

    public HeaderFilterStrategy getHeaderFilterStrategy() {
        return headerFilterStrategy;
    }

    /**
     * The HeaderFilterStrategy that decides which headers of the message are sent as HTTP request headers, and which
     * HTTP response headers are set on the message. The default HttpHeaderFilterStrategy filters out the Camel headers
     * and HTTP headers such as Content-Length and Host.
     */
    public void setHeaderFilterStrategy(HeaderFilterStrategy headerFilterStrategy) {
        this.headerFilterStrategy = headerFilterStrategy;
    }

    @Override
    public boolean isLenientProperties() {
        return true;
    }
}
