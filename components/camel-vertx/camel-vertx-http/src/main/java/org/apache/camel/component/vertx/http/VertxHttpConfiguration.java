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
package org.apache.camel.component.vertx.http;

import java.net.URI;

import io.vertx.core.http.HttpMethod;
import io.vertx.core.http.PoolOptions;
import io.vertx.core.net.ClientOptionsBase;
import io.vertx.core.net.ProxyType;
import io.vertx.core.tracing.TracingPolicy;
import io.vertx.ext.web.client.WebClientOptions;
import io.vertx.ext.web.client.spi.CookieStore;
import org.apache.camel.spi.HeaderFilterStrategy;
import org.apache.camel.spi.Metadata;
import org.apache.camel.spi.UriParam;
import org.apache.camel.spi.UriParams;
import org.apache.camel.spi.UriPath;
import org.apache.camel.support.jsse.SSLContextParameters;

@UriParams
public class VertxHttpConfiguration {

    @UriPath(name = "httpUri",
             description = "The URI of the HTTP server to call, such as https://example.com/api. Endpoint parameters"
                           + " that are not options of this component are sent as query parameters.")
    @Metadata(required = true)
    private URI httpUri;
    @UriParam(label = "producer",
              description = "The HTTP method to use. When set, the CamelHttpMethod header cannot override it. When not"
                            + " set, the CamelHttpMethod header is used, otherwise GET when the URI has a query or the"
                            + " body is null, and POST when there is a body.",
              enums = "OPTIONS,GET,HEAD,POST,PUT,DELETE,TRACE,CONNECT,PATCH,PROPFIND,PROPPATCH,MKCOL,COPY,MOVE,LOCK,UNLOCK,MKCALENDAR,VERSION_CONTROL,REPORT,CHECKIN,CHECKOUT,UNCHECKOUT,MKWORKSPACE,UPDATE,LABEL,MERGE,BASELINE_CONTROL,MKACTIVITY,ORDERPATCH,ACL,SEARCH,QUERY")
    private HttpMethod httpMethod;
    @UriParam(label = "producer", defaultValue = "-1",
              description = "The timeout in milliseconds of each request: how long to wait for a connection from the"
                            + " client, and how long the request may receive no data. The request then fails with a"
                            + " java.util.concurrent.TimeoutException. Zero or a negative value disables the timeout.")
    private long timeout = -1;
    @UriParam(label = "producer", defaultValue = "60000",
              description = "The time in milliseconds to wait until a connection is established. Zero means no"
                            + " timeout. Not applied when webClientOptions is set.")
    private int connectTimeout = ClientOptionsBase.DEFAULT_CONNECT_TIMEOUT;
    @UriParam(label = "producer", defaultValue = "VertxHttpHeaderFilterStrategy",
              description = "To use a custom org.apache.camel.spi.HeaderFilterStrategy to filter the message headers"
                            + " sent as HTTP request headers, and the HTTP response headers set on the message.")
    private HeaderFilterStrategy headerFilterStrategy = new VertxHttpHeaderFilterStrategy();
    @UriParam(label = "producer",
              description = "A custom VertxHttpBinding that controls how the Camel message is turned into the Vert.x"
                            + " HTTP request, and the HTTP response into the Camel message. When not set, the binding"
                            + " of the component is used.")
    private VertxHttpBinding vertxHttpBinding;
    @UriParam(label = "producer", defaultValue = "true",
              description = "Whether to throw a HttpOperationFailedException when the response status code is not in"
                            + " okStatusCodeRange. Set it to false to get the response of the server whatever the"
                            + " status code.")
    private boolean throwExceptionOnFailure = true;
    @UriParam(label = "producer", defaultValue = "false", security = "insecure:serialization",
              description = "Whether to deserialize a failed response (a status code not in okStatusCodeRange) with the"
                            + " content type application/x-java-serialized-object, and throw the exception it holds"
                            + " instead of HttpOperationFailedException. The server must send the exception serialized."
                            + " Applies only when throwExceptionOnFailure is true. Off by default. Be aware that this"
                            + " deserializes the data of the response into a Java object, which can be a security risk.")
    private boolean transferException;
    @UriParam(label = "advanced,security",
              description = "Sets an ObjectInputFilter pattern (jdk.serialFilter syntax) applied when deserializing Java"
                            + " objects from HTTP responses with Content-Type application/x-java-serialized-object. This"
                            + " is used when transferException is enabled (or when allowJavaSerializedObject is enabled"
                            + " on the component) and the remote side returns a serialized payload. When not set, the"
                            + " filter configured via the JVM system property jdk.serialFilter is used when present;"
                            + " otherwise a conservative default filter denying java.net. and otherwise allowing java.,"
                            + " javax. and org.apache.camel. packages is applied.")
    private String deserializationFilter;
    @UriParam(label = "producer", defaultValue = "200-299",
              description = "The status codes which are considered a success response. The values are inclusive."
                            + " Multiple ranges can be defined, separated by comma, e.g. 200-204,209,301-304. Each range"
                            + " must be a single number or from-to with the dash included.")
    private String okStatusCodeRange = "200-299";
    @UriParam(label = "producer", defaultValue = "false",
              description = "Whether to use a Vert.x WebClientSession, which keeps the cookies of the responses and"
                            + " sends them with the next requests. The cookies are kept in the cookieStore.")
    private boolean sessionManagement;
    @UriParam(label = "producer",
              description = "A custom CookieStore that holds the cookies when sessionManagement is enabled. When not"
                            + " set, an in-memory CookieStore is used.")
    private CookieStore cookieStore;
    @UriParam(label = "producer", defaultValue = "false",
              description = "Whether to send an Accept-Encoding header and decompress compressed responses, such as"
                            + " gzip. Not applied when webClientOptions is set.")
    private boolean useCompression;
    @UriParam(label = "producer", defaultValue = "true",
              description = "Whether to set the response body as a byte[]. When false, the body is the"
                            + " io.vertx.core.buffer.Buffer of Vert.x.")
    private boolean responsePayloadAsByteArray = true;
    @UriParam(label = "security", description = "The user name to use for basic authentication.")
    private String basicAuthUsername;
    @UriParam(label = "security", security = "secret", description = "The password to use for basic authentication.")
    private String basicAuthPassword;
    @UriParam(label = "security", security = "secret",
              description = "The bearer token to use for bearer token authentication.")
    private String bearerToken;
    @UriParam(label = "security",
              description = "To configure security using SSLContextParameters. Used for https:// addresses only: an"
                            + " http:// address is called without TLS.")
    private SSLContextParameters sslContextParameters;
    @UriParam(label = "proxy",
              description = "The host name of the proxy server. The proxy options are not applied when"
                            + " webClientOptions is set.")
    private String proxyHost;
    @UriParam(label = "proxy",
              description = "The port of the proxy server. Vert.x uses 3128 when a proxy is configured without a port.")
    private Integer proxyPort;
    @UriParam(label = "proxy", enums = "HTTP,SOCKS4,SOCKS5",
              description = "The type of the proxy server. Vert.x uses HTTP when not set.")
    private ProxyType proxyType;
    @UriParam(label = "proxy", description = "The proxy server username if authentication is required.")
    private String proxyUsername;
    @UriParam(label = "proxy", security = "secret",
              description = "The proxy server password if authentication is required.")
    private String proxyPassword;
    @UriParam(label = "producer",
              description = "Custom options of the Vert.x WebClient. When set, the connectTimeout, useCompression,"
                            + " tracingPolicy and proxy options are not applied: set them on these options instead. When"
                            + " not set, the options of the component are used.")
    private WebClientOptions webClientOptions;
    @UriParam(label = "producer,advanced", defaultValue = "5",
              description = "The maximum number of HTTP/1.x connections per host in the connection pool of the endpoint."
                            + " More requests wait for a free connection. Applied also when webClientOptions is set.")
    private int maxPoolSize = PoolOptions.DEFAULT_MAX_POOL_SIZE;
    @UriParam(label = "producer,advanced", defaultValue = "-1",
              description = "The maximum number of requests that wait for a free connection of the pool, -1 for no limit."
                            + " Applied also when webClientOptions is set.")
    private int maxWaitQueueSize = PoolOptions.DEFAULT_MAX_WAIT_QUEUE_SIZE;
    @UriParam(label = "producer,advanced", defaultValue = "0", javaType = "java.time.Duration",
              description = "The maximum lifetime of a connection in the pool, in milliseconds; 0 disables the maximum lifetime."
                            + " Applied also when webClientOptions is set.")
    private long maxPoolLifetime = PoolOptions.DEFAULT_MAXIMUM_LIFETIME;
    @UriParam(label = "producer",
              description = "Whether to send a file body (a java.io.File, a java.nio.file.Path or the file of a file based"
                            + " component) as a multipart/form-data upload with one part, named by multipartUploadName."
                            + " Other bodies are sent as they are. To send several parts, set the body to an"
                            + " io.vertx.ext.web.multipart.MultipartForm.")
    private boolean multipartUpload;
    @UriParam(label = "producer", defaultValue = "data",
              description = "The name of the form field of the multipart upload, when multipartUpload is enabled. It is"
                            + " also the file name when the name of the file is not known.")
    private String multipartUploadName = "data";
    @UriParam(label = "producer",
              description = "Whether to ignore the CamelHttpUri header and use the endpoint URI for the HTTP request. You"
                            + " may also set throwExceptionOnFailure to false to return the error response of the server"
                            + " back to the client.")
    private boolean bridgeEndpoint;
    @UriParam(label = "producer",
              description = "The tracing policy used by the HTTP client when integrating with observability frameworks"
                            + " such as OpenTelemetry. If not specified the HTTP client applies a default tracing policy"
                            + " of PROPAGATE. Not applied when webClientOptions is set.")
    private TracingPolicy tracingPolicy;

    /**
     * The URI of the HTTP server to call, such as https://example.com/api. Endpoint parameters that are not options of
     * this component are sent as query parameters.
     */
    public void setHttpUri(URI httpUri) {
        this.httpUri = httpUri;
    }

    public URI getHttpUri() {
        return httpUri;
    }

    /**
     * The HTTP method to use. When set, the CamelHttpMethod header cannot override it. When not set, the
     * CamelHttpMethod header is used, otherwise GET when the URI has a query or the body is null, and POST when there
     * is a body.
     */
    public void setHttpMethod(HttpMethod httpMethod) {
        this.httpMethod = httpMethod;
    }

    /**
     * The HTTP method to use. When set, the CamelHttpMethod header cannot override it. When not set, the
     * CamelHttpMethod header is used, otherwise GET when the URI has a query or the body is null, and POST when there
     * is a body.
     */
    public void setHttpMethod(String httpMethod) {
        this.httpMethod = HttpMethod.valueOf(httpMethod);
    }

    public HttpMethod getHttpMethod() {
        return httpMethod;
    }

    /**
     * The timeout in milliseconds of each request: how long to wait for a connection from the client, and how long the
     * request may receive no data. The request then fails with a java.util.concurrent.TimeoutException. Zero or a
     * negative value disables the timeout.
     */
    public void setTimeout(long timeout) {
        this.timeout = timeout;
    }

    public long getTimeout() {
        return timeout;
    }

    /**
     * The time in milliseconds to wait until a connection is established. Zero means no timeout. Not applied when
     * webClientOptions is set.
     */
    public void setConnectTimeout(int connectTimeout) {
        this.connectTimeout = connectTimeout;
    }

    public int getConnectTimeout() {
        return connectTimeout;
    }

    /**
     * To use a custom org.apache.camel.spi.HeaderFilterStrategy to filter the message headers sent as HTTP request
     * headers, and the HTTP response headers set on the message.
     */
    public void setHeaderFilterStrategy(HeaderFilterStrategy headerFilterStrategy) {
        this.headerFilterStrategy = headerFilterStrategy;
    }

    public HeaderFilterStrategy getHeaderFilterStrategy() {
        return headerFilterStrategy;
    }

    /**
     * A custom VertxHttpBinding that controls how the Camel message is turned into the Vert.x HTTP request, and the
     * HTTP response into the Camel message. When not set, the binding of the component is used.
     */
    public void setVertxHttpBinding(VertxHttpBinding vertxHttpBinding) {
        this.vertxHttpBinding = vertxHttpBinding;
    }

    public VertxHttpBinding getVertxHttpBinding() {
        return vertxHttpBinding;
    }

    /**
     * Whether to throw a HttpOperationFailedException when the response status code is not in okStatusCodeRange. Set it
     * to false to get the response of the server whatever the status code.
     */
    public void setThrowExceptionOnFailure(boolean throwExceptionOnFailure) {
        this.throwExceptionOnFailure = throwExceptionOnFailure;
    }

    public boolean isThrowExceptionOnFailure() {
        return throwExceptionOnFailure;
    }

    /**
     * Whether to deserialize a failed response (a status code not in okStatusCodeRange) with the content type
     * application/x-java-serialized-object, and throw the exception it holds instead of HttpOperationFailedException.
     * The server must send the exception serialized. Applies only when throwExceptionOnFailure is true. Off by default.
     * Be aware that this deserializes the data of the response into a Java object, which can be a security risk.
     */
    public void setTransferException(boolean transferException) {
        this.transferException = transferException;
    }

    public boolean isTransferException() {
        return transferException;
    }

    public String getDeserializationFilter() {
        return deserializationFilter;
    }

    /**
     * Sets an ObjectInputFilter pattern (jdk.serialFilter syntax) applied when deserializing Java objects from HTTP
     * responses with Content-Type application/x-java-serialized-object. This is used when transferException is enabled
     * (or when allowJavaSerializedObject is enabled on the component) and the remote side returns a serialized payload.
     * When not set, the filter configured via the JVM system property jdk.serialFilter is used when present; otherwise
     * a conservative default filter denying java.net. and otherwise allowing java., javax. and org.apache.camel.
     * packages is applied.
     */
    public void setDeserializationFilter(String deserializationFilter) {
        this.deserializationFilter = deserializationFilter;
    }

    /**
     * The status codes which are considered a success response. The values are inclusive. Multiple ranges can be
     * defined, separated by comma, e.g. 200-204,209,301-304. Each range must be a single number or from-to with the
     * dash included.
     */
    public void setOkStatusCodeRange(String okStatusCodeRange) {
        this.okStatusCodeRange = okStatusCodeRange;
    }

    public String getOkStatusCodeRange() {
        return okStatusCodeRange;
    }

    /**
     * Whether to use a Vert.x WebClientSession, which keeps the cookies of the responses and sends them with the next
     * requests. The cookies are kept in the cookieStore.
     */
    public void setSessionManagement(boolean sessionManagement) {
        this.sessionManagement = sessionManagement;
    }

    public boolean isSessionManagement() {
        return sessionManagement;
    }

    /**
     * A custom CookieStore that holds the cookies when sessionManagement is enabled. When not set, an in-memory
     * CookieStore is used.
     */
    public void setCookieStore(CookieStore cookieStore) {
        this.cookieStore = cookieStore;
    }

    public CookieStore getCookieStore() {
        return cookieStore;
    }

    /**
     * Whether to send an Accept-Encoding header and decompress compressed responses, such as gzip. Not applied when
     * webClientOptions is set.
     */
    public void setUseCompression(boolean useCompression) {
        this.useCompression = useCompression;
    }

    public boolean isUseCompression() {
        return useCompression;
    }

    public boolean isResponsePayloadAsByteArray() {
        return responsePayloadAsByteArray;
    }

    /**
     * Whether to set the response body as a byte[]. When false, the body is the io.vertx.core.buffer.Buffer of Vert.x.
     */
    public void setResponsePayloadAsByteArray(boolean responsePayloadAsByteArray) {
        this.responsePayloadAsByteArray = responsePayloadAsByteArray;
    }

    /**
     * The user name to use for basic authentication.
     */
    public void setBasicAuthUsername(String basicAuthUsername) {
        this.basicAuthUsername = basicAuthUsername;
    }

    public String getBasicAuthUsername() {
        return basicAuthUsername;
    }

    /**
     * The password to use for basic authentication.
     */
    public void setBasicAuthPassword(String basicAuthPassword) {
        this.basicAuthPassword = basicAuthPassword;
    }

    public String getBasicAuthPassword() {
        return basicAuthPassword;
    }

    /**
     * The bearer token to use for bearer token authentication.
     */
    public void setBearerToken(String bearerToken) {
        this.bearerToken = bearerToken;
    }

    public String getBearerToken() {
        return bearerToken;
    }

    /**
     * The host name of the proxy server. The proxy options are not applied when webClientOptions is set.
     */
    public void setProxyHost(String proxyHost) {
        this.proxyHost = proxyHost;
    }

    public String getProxyHost() {
        return proxyHost;
    }

    /**
     * The port of the proxy server. Vert.x uses 3128 when a proxy is configured without a port.
     */
    public void setProxyPort(Integer proxyPort) {
        this.proxyPort = proxyPort;
    }

    public Integer getProxyPort() {
        return proxyPort;
    }

    /**
     * The proxy server username if authentication is required.
     */
    public void setProxyUsername(String proxyUsername) {
        this.proxyUsername = proxyUsername;
    }

    public String getProxyUsername() {
        return proxyUsername;
    }

    /**
     * The proxy server password if authentication is required.
     */
    public void setProxyPassword(String proxyPassword) {
        this.proxyPassword = proxyPassword;
    }

    public String getProxyPassword() {
        return proxyPassword;
    }

    /**
     * The type of the proxy server. Vert.x uses HTTP when not set.
     */
    public void setProxyType(ProxyType proxyType) {
        this.proxyType = proxyType;
    }

    public ProxyType getProxyType() {
        return proxyType;
    }

    /**
     * Custom options of the Vert.x WebClient. When set, the connectTimeout, useCompression, tracingPolicy and proxy
     * options are not applied: set them on these options instead. When not set, the options of the component are used.
     */
    public void setWebClientOptions(WebClientOptions webClientOptions) {
        this.webClientOptions = webClientOptions;
    }

    public WebClientOptions getWebClientOptions() {
        return webClientOptions;
    }

    /**
     * The maximum number of HTTP/1.x connections per host in the connection pool of the endpoint. More requests wait
     * for a free connection. Applied also when webClientOptions is set.
     */
    public void setMaxPoolSize(int maxPoolSize) {
        this.maxPoolSize = maxPoolSize;
    }

    public int getMaxPoolSize() {
        return maxPoolSize;
    }

    /**
     * The maximum number of requests that wait for a free connection of the pool, -1 for no limit. Applied also when
     * webClientOptions is set.
     */
    public void setMaxWaitQueueSize(int maxWaitQueueSize) {
        this.maxWaitQueueSize = maxWaitQueueSize;
    }

    public int getMaxWaitQueueSize() {
        return maxWaitQueueSize;
    }

    /**
     * The maximum lifetime of a connection in the pool, in milliseconds; 0 disables the maximum lifetime. Applied also
     * when webClientOptions is set.
     */
    public void setMaxPoolLifetime(long maxPoolLifetime) {
        this.maxPoolLifetime = maxPoolLifetime;
    }

    public long getMaxPoolLifetime() {
        return maxPoolLifetime;
    }

    public SSLContextParameters getSslContextParameters() {
        return sslContextParameters;
    }

    /**
     * To configure security using SSLContextParameters. Used for https:// addresses only: an http:// address is called
     * without TLS.
     */
    public void setSslContextParameters(SSLContextParameters sslContextParameters) {
        this.sslContextParameters = sslContextParameters;
    }

    public boolean isMultipartUpload() {
        return multipartUpload;
    }

    /**
     * Whether to send a file body (a java.io.File, a java.nio.file.Path or the file of a file based component) as a
     * multipart/form-data upload with one part, named by multipartUploadName. Other bodies are sent as they are. To
     * send several parts, set the body to an io.vertx.ext.web.multipart.MultipartForm.
     */
    public void setMultipartUpload(boolean multipartUpload) {
        this.multipartUpload = multipartUpload;
    }

    public String getMultipartUploadName() {
        return multipartUploadName;
    }

    /**
     * The name of the form field of the multipart upload, when multipartUpload is enabled. It is also the file name
     * when the name of the file is not known.
     */
    public void setMultipartUploadName(String multipartUploadName) {
        this.multipartUploadName = multipartUploadName;
    }

    public boolean isBridgeEndpoint() {
        return bridgeEndpoint;
    }

    /**
     * Whether to ignore the CamelHttpUri header and use the endpoint URI for the HTTP request. You may also set
     * throwExceptionOnFailure to false to return the error response of the server back to the client.
     */
    public void setBridgeEndpoint(boolean bridgeEndpoint) {
        this.bridgeEndpoint = bridgeEndpoint;
    }

    public TracingPolicy getTracingPolicy() {
        return tracingPolicy;
    }

    /**
     * The tracing policy used by the HTTP client when integrating with observability frameworks such as OpenTelemetry.
     * If not specified the HTTP client applies a default tracing policy of PROPAGATE. Not applied when webClientOptions
     * is set.
     */
    public void setTracingPolicy(TracingPolicy tracingPolicy) {
        this.tracingPolicy = tracingPolicy;
    }
}
