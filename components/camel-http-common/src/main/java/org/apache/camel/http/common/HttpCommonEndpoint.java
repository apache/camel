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
package org.apache.camel.http.common;

import java.net.URI;

import org.apache.camel.http.base.HttpHeaderFilterStrategy;
import org.apache.camel.http.base.cookie.CookieHandler;
import org.apache.camel.spi.EndpointServiceLocation;
import org.apache.camel.spi.HeaderFilterStrategy;
import org.apache.camel.spi.HeaderFilterStrategyAware;
import org.apache.camel.spi.Metadata;
import org.apache.camel.spi.UriParam;
import org.apache.camel.spi.UriPath;
import org.apache.camel.support.DefaultEndpoint;

public abstract class HttpCommonEndpoint extends DefaultEndpoint
        implements HeaderFilterStrategyAware, EndpointServiceLocation {

    // Note: all options must be documented with description in annotations so
    // extended components can access the documentation

    HttpCommonComponent component;

    @UriPath(label = "common",
             description = "The URL of the HTTP endpoint: the URL to call for a producer, or the URL (host, port and path) to"
                           + " listen on for a consumer.")
    @Metadata(required = true)
    URI httpUri;
    @UriParam(label = "common,advanced",
              description = "To use a custom HeaderFilterStrategy to filter the headers that are mapped between the Camel"
                            + " message and the HTTP request and response.")
    HeaderFilterStrategy headerFilterStrategy = new HttpHeaderFilterStrategy();
    @UriParam(label = "common,advanced",
              description = "To use a custom HttpBinding that reads the HTTP servlet request into the Camel message and writes"
                            + " the Camel message to the HTTP servlet response. The options muteException, logException,"
                            + " transferException, eagerCheckContentAvailable and mapHttpMessage* of the endpoint only"
                            + " configure the binding that Camel creates, not a custom one.")
    HttpBinding httpBinding;
    @UriParam(label = "producer", defaultValue = "true",
              description = "Whether to throw an HttpOperationFailedException when the response has a status code outside"
                            + " okStatusCodeRange. Set it to false to get every response as the message, whatever its"
                            + " status code.")
    boolean throwExceptionOnFailure = true;
    @UriParam(label = "producer",
              description = "If true, the producer ignores the CamelHttpUri header and calls the URL of the endpoint, as a"
                            + " proxy or bridge route needs (the CamelHttpPath and CamelHttpQuery headers still apply)."
                            + " It also sends the request body as is, even with a gzip Content-Encoding, does not send"
                            + " headers that repeat the query parameters, and keeps no cookies. Set throwExceptionOnFailure"
                            + " to false as well to pass every response back to the caller. On a consumer it keeps a gzip"
                            + " request body compressed.")
    boolean bridgeEndpoint;
    @UriParam(label = "producer,advanced",
              description = "If true, the producer sets the Host header of the HTTP request to the value of the Host message"
                            + " header (when there is one). In a reverse proxy, the downstream server then sees the host"
                            + " that the client called, so it can build correct URLs for the proxied service.")
    boolean preserveHostHeader;
    @UriParam(label = "consumer",
              description = "Whether the consumer also serves the requests to paths below its own path (its path used as a"
                            + " URI prefix), when no consumer matches the request path exactly.")
    boolean matchOnUriPrefix;
    @UriParam(defaultValue = "true",
              description = "If false, the consumer writes the response with a Content-Length header, which buffers the"
                            + " whole body first, instead of streaming it with chunked transfer encoding. The"
                            + " CamelHttpChunked message header overrides this option.")
    boolean chunked = true;
    @UriParam(label = "common",
              description = "Whether to turn off the caching of the raw HTTP stream. By default the consumer (camel-servlet,"
                            + " camel-jetty) copies the request body into a stream cache, so it can be read more than"
                            + " once, and the producer (camel-http) does the same with the response body. When true, the"
                            + " message body is the raw input stream, which can only be read once: use it to stream a"
                            + " large payload directly to a file or another store, or in a proxy route that does not read"
                            + " the body. The stream caching of the route (enabled by default) still copies the raw stream"
                            + " into a stream cache at the next step, unless the route has streamCache=false. The producer"
                            + " then closes the response stream when the exchange completes.")
    boolean disableStreamCache;
    @UriParam(label = "common",
              description = "If enabled and an exchange fails on the consumer, the consumer sends the exception back in the"
                            + " response as a Java serialized object, with Content-Type application/x-java-serialized-object,"
                            + " instead of its stack trace as text. It has no effect while muteException is enabled (the"
                            + " default). The exception must be serializable. It also makes the consumer deserialize a"
                            + " request body of that content type. This is turned off by default: if you enable it, be"
                            + " aware that Java deserializes the data that the client sends, which can be a security risk.",
              security = "insecure:serialization")
    boolean transferException;
    @UriParam(label = "consumer", defaultValue = "true",
              description = "Whether to keep the exception out of the response when an exchange fails on the consumer: the"
                            + " response is the 500 status code with an empty body. When false, the response body is the"
                            + " stack trace of the exception as text (or the serialized exception with transferException).")
    boolean muteException = true;
    @UriParam(label = "consumer",
              description = "Whether to log the exception, with its stack trace at ERROR level, when an exchange fails on the"
                            + " consumer and muteException keeps it out of the response.")
    boolean logException;
    @UriParam(label = "producer", defaultValue = "false",
              description = "Whether to add the Connection: close header to the HTTP request, so the connection is closed"
                            + " after the response instead of being kept for reuse.")
    boolean connectionClose;
    @UriParam(label = "consumer,advanced",
              description = "Whether the consumer accepts HTTP TRACE requests and routes them. When false, a TRACE request"
                            + " gets the 405 Method Not Allowed response.")
    boolean traceEnabled;
    @UriParam(label = "consumer,advanced",
              description = "Whether the consumer routes HTTP OPTIONS requests. When false, the consumer answers an OPTIONS"
                            + " request itself, with status 200 and an Allow header that lists the HTTP methods it accepts.")
    boolean optionsEnabled;
    @UriParam(label = "consumer",
              description = "Comma-separated list of the HTTP methods that the consumer accepts, such as GET,POST. Each"
                            + " method is trimmed and compared ignoring case. A request with another method gets the 405"
                            + " Method Not Allowed response. Use all, or leave the option unset, to accept all methods."
                            + " A blank value fails the consumer at startup.")
    String httpMethodRestrict;
    @UriParam(label = "consumer",
              description = "The buffer size, in bytes, of the HTTP servlet response (ServletResponse.setBufferSize), which"
                            + " is also the size of the buffer used to copy the response body. When not set, the default"
                            + " of the servlet container is used.")
    Integer responseBufferSize;
    @UriParam(label = "producer,advanced",
              description = "If true, the producer does not read the response body: the message body is null (also in the"
                            + " HttpOperationFailedException), and only the status code and headers of the response are"
                            + " mapped.")
    boolean ignoreResponseBody;
    @UriParam(label = "producer,advanced", defaultValue = "true",
              description = "If true, the headers of the request message are copied to the response message, apart from"
                            + " HTTP protocol headers such as Content-Encoding and Location, and without overriding the"
                            + " headers of the HTTP response. If false, the response message only has the headers of the"
                            + " HTTP response.")
    boolean copyHeaders = true;
    @UriParam(label = "consumer,advanced",
              description = "Whether to check that the request input stream has data available when the request has no"
                            + " Content-Length header; the message body is null when no data is available right away."
                            + " Turn it on for HTTP clients that do not stream the body. A request with Content-Length 0"
                            + " always has a null body.")
    boolean eagerCheckContentAvailable;
    @UriParam(label = "consumer,advanced", defaultValue = "true",
              description = "If this option is true then the HTTP request body is mapped to the IN message body."
                            + " If this option is false then the request body is not read and the message body is null,"
                            + " and no attachments, Java serialized objects or form fields are mapped.")
    boolean mapHttpMessageBody = true;
    @UriParam(label = "consumer,advanced", defaultValue = "true",
              description = "Whether to map the HTTP request headers and the request parameters (such as the query"
                            + " parameters) to Camel message headers, filtered by the headerFilterStrategy. When false,"
                            + " only the CamelHttp* headers (method, URI, URL, path and query) and Content-Type are set.")
    boolean mapHttpMessageHeaders = true;
    @UriParam(label = "consumer,advanced", defaultValue = "true",
              description = "Whether to map the fields of a POST request with an application/x-www-form-urlencoded body to"
                            + " Camel message headers. It only applies when mapHttpMessageBody and mapHttpMessageHeaders"
                            + " are true too.")
    boolean mapHttpMessageFormUrlEncodedBody = true;
    @UriParam(label = "producer,advanced", defaultValue = "200-299",
              description = "The status codes which are considered a success response. The values are inclusive. Multiple ranges can be"
                            + " defined, separated by comma, e.g. 200-204,209,301-304. Each range must be a single number or from-to with the dash included.")
    private String okStatusCodeRange = "200-299";
    @UriParam(label = "consumer", defaultValue = "false",
              description = "Whether the consumer uses the Servlet asynchronous support: the request is put in"
                            + " asynchronous mode (AsyncContext), the route runs on another thread of the container, and"
                            + " the response is written when the exchange completes. Only camel-jetty uses this option;"
                            + " camel-servlet takes it from the async init parameter of the CamelHttpTransportServlet.")
    private boolean async;
    @UriParam(label = "producer,advanced",
              description = "A CookieHandler, such as InstanceCookieHandler or ExchangeCookieHandler, that stores the cookies"
                            + " of the responses and sends them with the next requests, to keep an HTTP session.")
    private CookieHandler cookieHandler;
    @UriParam(label = "producer",
              description = "The HTTP method to use. When set, the CamelHttpMethod header cannot override it. When not set,"
                            + " the CamelHttpMethod header is used, otherwise GET when the URL has a query string or the"
                            + " body is empty, and POST when there is a body.")
    private HttpMethods httpMethod;

    @UriParam(label = "producer,security", enums = "Basic,Bearer,NTLM",
              description = "The authentication method: Basic, Bearer or NTLM (NTLM is deprecated). Bearer sends"
                            + " authBearerToken, NTLM uses authUsername, authPassword and authDomain, and otherwise"
                            + " authUsername and authPassword are used as username and password credentials. Unless authenticationPreemptive"
                            + " is enabled, the credentials are only sent when the server asks for them with a 401"
                            + " response.")
    private String authMethod;
    @UriParam(label = "producer,security", security = "secret",
              description = "The username for Basic or NTLM authentication. It is used only together with authPassword.")
    private String authUsername;
    @UriParam(label = "producer,security", security = "secret",
              description = "The bearer token for Bearer authentication; it is used only when authMethod is Bearer.")
    private String authBearerToken;
    @UriParam(label = "producer,security", security = "secret",
              description = "The password for Basic or NTLM authentication.")
    private String authPassword;
    @UriParam(label = "producer,security", security = "secret",
              description = "The OAuth2 client ID. The producer gets an access token from oauth2TokenEndpoint with the"
                            + " client credentials grant, and sends it as a bearer token, only when oauth2ClientId,"
                            + " oauth2ClientSecret and oauth2TokenEndpoint are all set.")
    private String oauth2ClientId;
    @UriParam(label = "producer,security", security = "secret", description = "The OAuth2 client secret.")
    private String oauth2ClientSecret;
    @UriParam(label = "producer,security",
              description = "The OAuth2 resource indicator (RFC 8707), sent as the resource parameter of the token request.")
    private String oauth2ResourceIndicator;
    @UriParam(label = "producer,security",
              description = "The URL of the OAuth2 token endpoint, which the producer calls with the client credentials grant"
                            + " to get an access token.")
    private String oauth2TokenEndpoint;
    @UriParam(label = "producer,security",
              description = "The OAuth2 scope, sent as the scope parameter of the token request.")
    private String oauth2Scope;
    @UriParam(label = "producer,security",
              description = "Whether to cache the OAuth2 access tokens and reuse them until they expire. When false, the"
                            + " producer gets a new token for every request.")
    private boolean oauth2CacheTokens;
    @UriParam(label = "producer,security", defaultValue = "3600",
              description = "How long, in seconds, a cached OAuth2 token stays valid when the token response has no"
                            + " expires_in field. With 0 or less such a token is not cached.")
    private long oauth2CachedTokensDefaultExpirySeconds = 3600L;
    @UriParam(label = "producer,security", defaultValue = "5",
              description = "How many seconds before its expiry a cached OAuth2 token is no longer used and a new one is"
                            + " requested, to allow for the time a request takes to reach the server. Raise it when the"
                            + " token endpoint answers slowly or the tokens expire quickly: with a margin too small, the"
                            + " server can reject a token that expired on the way with a 4xx response.")
    private long oauth2CachedTokensExpirationMarginSeconds = 5;
    @UriParam(label = "producer,security",
              description = "Whether to send the OAuth2 client ID and client secret in the body of the token request"
                            + " (client_secret_post) instead of in an HTTP Basic Authorization header"
                            + " (client_secret_basic).")
    private boolean oauth2BodyAuthentication;
    @Deprecated
    @UriParam(label = "producer,security",
              description = "The domain for NTLM authentication. Setting it also selects NTLM.")
    private String authDomain;
    @Deprecated
    @UriParam(label = "producer,security",
              description = "The host that the credentials are offered to, on any port. When not set, they are only offered"
                            + " to the scheme, host and port of the endpoint URL. With NTLM it is also the workstation"
                            + " name.")
    private String authHost;
    @UriParam(label = "producer,proxy",
              description = "The host of the HTTP proxy server. The proxy is used only when proxyPort is set too.")
    private String proxyHost;
    @UriParam(label = "producer,proxy", description = "The port of the HTTP proxy server.")
    private int proxyPort;
    @UriParam(label = "producer,proxy", enums = "http,https", defaultValue = "http",
              description = "Proxy server connection protocol scheme. Defaults to http regardless of the target endpoint scheme,"
                            + " because most corporate HTTP proxies expect a plain HTTP connection on their listener port.")
    private String proxyAuthScheme;
    @UriParam(label = "producer,proxy", enums = "Basic,Bearer,NTLM",
              description = "The proxy authentication method: Basic, Bearer or NTLM (NTLM is deprecated). This option is"
                            + " not used: the proxy credentials are username and password credentials, or NTLM credentials"
                            + " when proxyAuthDomain is set.")
    private String proxyAuthMethod;
    @UriParam(label = "producer,proxy", security = "secret",
              description = "The username for authentication with the proxy server. It is used only together with"
                            + " proxyAuthPassword.")
    private String proxyAuthUsername;
    @UriParam(label = "producer,proxy", security = "secret",
              description = "The password for authentication with the proxy server.")
    private String proxyAuthPassword;
    @Deprecated
    @UriParam(label = "producer,proxy",
              description = "Deprecated: use proxyHost. The host of the proxy server; it takes precedence over proxyHost.")
    private String proxyAuthHost;
    @Deprecated
    @UriParam(label = "producer,proxy",
              description = "Deprecated: use proxyPort. The port of the proxy server; it takes precedence over proxyPort.")
    private int proxyAuthPort;
    @Deprecated
    @UriParam(label = "producer,proxy",
              description = "The domain for NTLM authentication with the proxy server. Setting it selects NTLM credentials.")
    private String proxyAuthDomain;
    @Deprecated
    @UriParam(label = "producer,proxy",
              description = "The workstation name for NTLM authentication with the proxy server.")
    private String proxyAuthNtHost;
    @UriParam(label = "producer,proxy",
              description = "Comma-separated list of hosts that are called directly, not through the proxy. Supports the *"
                            + " wildcard, e.g. localhost,*.example.com,192.168.*. The matching is case-insensitive.")
    private String nonProxyHosts;

    protected HttpCommonEndpoint() {
    }

    protected HttpCommonEndpoint(String endPointURI, HttpCommonComponent component, URI httpURI) {
        super(endPointURI, component);
        this.component = component;
        this.httpUri = httpURI;
    }

    @Override
    public String getServiceUrl() {
        if (httpUri != null) {
            return httpUri.toString();
        }
        return null;
    }

    @Override
    public String getServiceProtocol() {
        if (httpUri != null) {
            return httpUri.getScheme();
        }
        return null;
    }

    public void connect(HttpConsumer consumer) throws Exception {
        component.connect(consumer);
    }

    public void disconnect(HttpConsumer consumer) throws Exception {
        component.disconnect(consumer);
    }

    public boolean canConnect(HttpConsumer consumer) throws Exception {
        return component.canConnect(consumer);
    }

    @Override
    public HttpCommonComponent getComponent() {
        return (HttpCommonComponent) super.getComponent();
    }

    @Override
    public boolean isLenientProperties() {
        // true to allow dynamic URI options to be configured and passed to external
        // system for eg. the HttpProducer
        return true;
    }

    // Properties
    // -------------------------------------------------------------------------

    /**
     * @deprecated use {@link #getHttpBinding()}
     */
    @Deprecated
    public HttpBinding getBinding() {
        return httpBinding;
    }

    public HttpBinding getHttpBinding() {
        if (httpBinding == null) {
            // create a new binding and use the options from this endpoint
            httpBinding = new DefaultHttpBinding();
            httpBinding.setHeaderFilterStrategy(getHeaderFilterStrategy());
            httpBinding.setTransferException(isTransferException());
            httpBinding.setMuteException(isMuteException());
            if (getComponent() != null) {
                httpBinding.setAllowJavaSerializedObject(getComponent().isAllowJavaSerializedObject());
                httpBinding.setDeserializationFilter(getComponent().getDeserializationFilter());
            }
            httpBinding.setEagerCheckContentAvailable(isEagerCheckContentAvailable());
            httpBinding.setMapHttpMessageBody(isMapHttpMessageBody());
            httpBinding.setMapHttpMessageHeaders(isMapHttpMessageHeaders());
            httpBinding.setMapHttpMessageFormUrlEncodedBody(isMapHttpMessageFormUrlEncodedBody());
        }
        return httpBinding;
    }

    /**
     * To use a custom HttpBinding that reads the HTTP servlet request into the Camel message and writes the Camel
     * message to the HTTP servlet response. The options muteException, logException, transferException,
     * eagerCheckContentAvailable and mapHttpMessage* of the endpoint only configure the binding that Camel creates, not
     * a custom one.
     */
    public void setHttpBinding(HttpBinding httpBinding) {
        this.httpBinding = httpBinding;
    }

    public String getPath() {
        // if the path is empty, we just return the default path here
        return httpUri.getPath().isEmpty() ? "/" : httpUri.getPath();
    }

    public int getPort() {
        if (httpUri.getPort() == -1) {
            if ("https".equals(getProtocol())) {
                return 443;
            } else {
                return 80;
            }
        }
        return httpUri.getPort();
    }

    public String getProtocol() {
        return httpUri.getScheme();
    }

    public URI getHttpUri() {
        return httpUri;
    }

    /**
     * The URL of the HTTP endpoint: the URL to call for a producer, or the URL (host, port and path) to listen on for a
     * consumer.
     */
    public void setHttpUri(URI httpUri) {
        this.httpUri = httpUri;
    }

    @Override
    public HeaderFilterStrategy getHeaderFilterStrategy() {
        return headerFilterStrategy;
    }

    /**
     * To use a custom HeaderFilterStrategy to filter the headers that are mapped between the Camel message and the HTTP
     * request and response.
     */
    @Override
    public void setHeaderFilterStrategy(HeaderFilterStrategy headerFilterStrategy) {
        this.headerFilterStrategy = headerFilterStrategy;
    }

    public boolean isThrowExceptionOnFailure() {
        return throwExceptionOnFailure;
    }

    /**
     * Whether to throw an HttpOperationFailedException when the response has a status code outside okStatusCodeRange.
     * Set it to false to get every response as the message, whatever its status code.
     */
    public void setThrowExceptionOnFailure(boolean throwExceptionOnFailure) {
        this.throwExceptionOnFailure = throwExceptionOnFailure;
    }

    public boolean isBridgeEndpoint() {
        return bridgeEndpoint;
    }

    /**
     * If true, the producer ignores the CamelHttpUri header and calls the URL of the endpoint, as a proxy or bridge
     * route needs (the CamelHttpPath and CamelHttpQuery headers still apply). It also sends the request body as is,
     * even with a gzip Content-Encoding, does not send headers that repeat the query parameters, and keeps no cookies.
     * Set throwExceptionOnFailure to false as well to pass every response back to the caller. On a consumer it keeps a
     * gzip request body compressed.
     */
    public void setBridgeEndpoint(boolean bridge) {
        this.bridgeEndpoint = bridge;
    }

    public boolean isPreserveHostHeader() {
        return preserveHostHeader;
    }

    /**
     * If true, the producer sets the Host header of the HTTP request to the value of the Host message header (when
     * there is one). In a reverse proxy, the downstream server then sees the host that the client called, so it can
     * build correct URLs for the proxied service.
     */
    public void setPreserveHostHeader(boolean preserveHostHeader) {
        this.preserveHostHeader = preserveHostHeader;
    }

    public boolean isMatchOnUriPrefix() {
        return matchOnUriPrefix;
    }

    /**
     * Whether the consumer also serves the requests to paths below its own path (its path used as a URI prefix), when
     * no consumer matches the request path exactly.
     */
    public void setMatchOnUriPrefix(boolean match) {
        this.matchOnUriPrefix = match;
    }

    public boolean isDisableStreamCache() {
        return this.disableStreamCache;
    }

    /**
     * Whether to turn off the caching of the raw HTTP stream. By default the consumer (camel-servlet, camel-jetty)
     * copies the request body into a stream cache, so it can be read more than once, and the producer (camel-http) does
     * the same with the response body. When true, the message body is the raw input stream, which can only be read
     * once: use it to stream a large payload directly to a file or another store, or in a proxy route that does not
     * read the body. The stream caching of the route (enabled by default) still copies the raw stream into a stream
     * cache at the next step, unless the route has streamCache=false. The producer then closes the response stream when
     * the exchange completes.
     */
    public void setDisableStreamCache(boolean disable) {
        this.disableStreamCache = disable;
    }

    public boolean isChunked() {
        return this.chunked;
    }

    /**
     * If false, the consumer writes the response with a Content-Length header, which buffers the whole body first,
     * instead of streaming it with chunked transfer encoding. The CamelHttpChunked message header overrides this
     * option.
     */
    public void setChunked(boolean chunked) {
        this.chunked = chunked;
    }

    public boolean isTransferException() {
        return transferException;
    }

    public boolean isMuteException() {
        return muteException;
    }

    public boolean isLogException() {
        return logException;
    }

    public boolean isConnectionClose() {
        return connectionClose;
    }

    /**
     * Whether to add the Connection: close header to the HTTP request, so the connection is closed after the response
     * instead of being kept for reuse.
     */
    public void setConnectionClose(boolean connectionClose) {
        this.connectionClose = connectionClose;
    }

    /**
     * If enabled and an exchange fails on the consumer, the consumer sends the exception back in the response as a Java
     * serialized object, with Content-Type application/x-java-serialized-object, instead of its stack trace as text. It
     * has no effect while muteException is enabled (the default). The exception must be serializable. It also makes the
     * consumer deserialize a request body of that content type. This is turned off by default: if you enable it, be
     * aware that Java deserializes the data that the client sends, which can be a security risk.
     */
    public void setTransferException(boolean transferException) {
        this.transferException = transferException;
    }

    /**
     * Whether to keep the exception out of the response when an exchange fails on the consumer: the response is the 500
     * status code with an empty body. When false, the response body is the stack trace of the exception as text (or the
     * serialized exception with transferException).
     */
    public void setMuteException(boolean muteException) {
        this.muteException = muteException;
    }

    /**
     * Whether to log the exception, with its stack trace at ERROR level, when an exchange fails on the consumer and
     * muteException keeps it out of the response.
     */
    public void setLogException(boolean logException) {
        this.logException = logException;
    }

    public boolean isTraceEnabled() {
        return this.traceEnabled;
    }

    /**
     * Whether the consumer accepts HTTP TRACE requests and routes them. When false, a TRACE request gets the 405 Method
     * Not Allowed response.
     */
    public void setTraceEnabled(boolean traceEnabled) {
        this.traceEnabled = traceEnabled;
    }

    public boolean isOptionsEnabled() {
        return optionsEnabled;
    }

    /**
     * Whether the consumer routes HTTP OPTIONS requests. When false, the consumer answers an OPTIONS request itself,
     * with status 200 and an Allow header that lists the HTTP methods it accepts.
     */
    public void setOptionsEnabled(boolean optionsEnabled) {
        this.optionsEnabled = optionsEnabled;
    }

    public String getHttpMethodRestrict() {
        return httpMethodRestrict;
    }

    /**
     * Comma-separated list of the HTTP methods that the consumer accepts, such as GET,POST. Each method is trimmed and
     * compared ignoring case. A request with another method gets the 405 Method Not Allowed response. Use all, or leave
     * the option unset, to accept all methods. A blank value fails the consumer at startup.
     */
    public void setHttpMethodRestrict(String httpMethodRestrict) {
        this.httpMethodRestrict = httpMethodRestrict;
    }

    public Integer getResponseBufferSize() {
        return responseBufferSize;
    }

    /**
     * The buffer size, in bytes, of the HTTP servlet response (ServletResponse.setBufferSize), which is also the size
     * of the buffer used to copy the response body. When not set, the default of the servlet container is used.
     */
    public void setResponseBufferSize(Integer responseBufferSize) {
        this.responseBufferSize = responseBufferSize;
    }

    public boolean isIgnoreResponseBody() {
        return ignoreResponseBody;
    }

    /**
     * If true, the producer does not read the response body: the message body is null (also in the
     * HttpOperationFailedException), and only the status code and headers of the response are mapped.
     */
    public void setIgnoreResponseBody(boolean ignoreResponseBody) {
        this.ignoreResponseBody = ignoreResponseBody;
    }

    public boolean isCopyHeaders() {
        return copyHeaders;
    }

    /**
     * If true, the headers of the request message are copied to the response message, apart from HTTP protocol headers
     * such as Content-Encoding and Location, and without overriding the headers of the HTTP response. If false, the
     * response message only has the headers of the HTTP response.
     */
    public void setCopyHeaders(boolean copyHeaders) {
        this.copyHeaders = copyHeaders;
    }

    public boolean isEagerCheckContentAvailable() {
        return eagerCheckContentAvailable;
    }

    /**
     * Whether to check that the request input stream has data available when the request has no Content-Length header;
     * the message body is null when no data is available right away. Turn it on for HTTP clients that do not stream the
     * body. A request with Content-Length 0 always has a null body.
     */
    public void setEagerCheckContentAvailable(boolean eagerCheckContentAvailable) {
        this.eagerCheckContentAvailable = eagerCheckContentAvailable;
    }

    public String getOkStatusCodeRange() {
        return okStatusCodeRange;
    }

    /**
     * The status codes which are considered a success response. The values are inclusive. Multiple ranges can be
     * defined, separated by comma, e.g. 200-204,209,301-304. Each range must be a single number or from-to with the
     * dash included.
     */
    public void setOkStatusCodeRange(String okStatusCodeRange) {
        this.okStatusCodeRange = okStatusCodeRange;
    }

    public boolean isMapHttpMessageBody() {
        return mapHttpMessageBody;
    }

    /**
     * If this option is true then the HTTP request body is mapped to the IN message body. If this option is false then
     * the request body is not read and the message body is null, and no attachments, Java serialized objects or form
     * fields are mapped.
     */
    public void setMapHttpMessageBody(boolean mapHttpMessageBody) {
        this.mapHttpMessageBody = mapHttpMessageBody;
    }

    public boolean isMapHttpMessageHeaders() {
        return mapHttpMessageHeaders;
    }

    /**
     * Whether to map the HTTP request headers and the request parameters (such as the query parameters) to Camel
     * message headers, filtered by the headerFilterStrategy. When false, only the CamelHttp* headers (method, URI, URL,
     * path and query) and Content-Type are set.
     */
    public void setMapHttpMessageHeaders(boolean mapHttpMessageHeaders) {
        this.mapHttpMessageHeaders = mapHttpMessageHeaders;
    }

    public boolean isMapHttpMessageFormUrlEncodedBody() {
        return mapHttpMessageFormUrlEncodedBody;
    }

    /**
     * Whether to map the fields of a POST request with an application/x-www-form-urlencoded body to Camel message
     * headers. It only applies when mapHttpMessageBody and mapHttpMessageHeaders are true too.
     */
    public void setMapHttpMessageFormUrlEncodedBody(boolean mapHttpMessageFormUrlEncodedBody) {
        this.mapHttpMessageFormUrlEncodedBody = mapHttpMessageFormUrlEncodedBody;
    }

    public boolean isAsync() {
        return async;
    }

    /**
     * Whether the consumer uses the Servlet asynchronous support: the request is put in asynchronous mode
     * (AsyncContext), the route runs on another thread of the container, and the response is written when the exchange
     * completes. Only camel-jetty uses this option; camel-servlet takes it from the async init parameter of the
     * CamelHttpTransportServlet.
     */
    public void setAsync(boolean async) {
        this.async = async;
    }

    public CookieHandler getCookieHandler() {
        return cookieHandler;
    }

    /**
     * A CookieHandler, such as InstanceCookieHandler or ExchangeCookieHandler, that stores the cookies of the responses
     * and sends them with the next requests, to keep an HTTP session.
     */
    public void setCookieHandler(CookieHandler cookieHandler) {
        this.cookieHandler = cookieHandler;
    }

    public HttpMethods getHttpMethod() {
        return httpMethod;
    }

    /**
     * The HTTP method to use. When set, the CamelHttpMethod header cannot override it. When not set, the
     * CamelHttpMethod header is used, otherwise GET when the URL has a query string or the body is empty, and POST when
     * there is a body.
     */
    public void setHttpMethod(HttpMethods httpMethod) {
        this.httpMethod = httpMethod;
    }

    public String getAuthMethod() {
        return authMethod;
    }

    /**
     * The authentication method: Basic, Bearer or NTLM (NTLM is deprecated). Bearer sends authBearerToken, NTLM uses
     * authUsername, authPassword and authDomain, and otherwise authUsername and authPassword are used as username and
     * password credentials. Unless authenticationPreemptive is enabled, the credentials are only sent when the server
     * asks for them with a 401 response.
     */
    public void setAuthMethod(String authMethod) {
        this.authMethod = authMethod;
    }

    public String getAuthUsername() {
        return authUsername;
    }

    /**
     * The username for Basic or NTLM authentication. It is used only together with authPassword.
     */
    public void setAuthUsername(String authUsername) {
        this.authUsername = authUsername;
    }

    public String getAuthPassword() {
        return authPassword;
    }

    /**
     * The password for Basic or NTLM authentication.
     */
    public void setAuthPassword(String authPassword) {
        this.authPassword = authPassword;
    }

    public String getAuthBearerToken() {
        return authBearerToken;
    }

    /**
     * The bearer token for Bearer authentication; it is used only when authMethod is Bearer.
     */
    public void setAuthBearerToken(String authBearerToken) {
        this.authBearerToken = authBearerToken;
    }

    public String getAuthDomain() {
        return authDomain;
    }

    /**
     * The domain for NTLM authentication. Setting it also selects NTLM.
     */
    public void setAuthDomain(String authDomain) {
        this.authDomain = authDomain;
    }

    public String getAuthHost() {
        return authHost;
    }

    /**
     * The host that the credentials are offered to, on any port. When not set, they are only offered to the scheme,
     * host and port of the endpoint URL. With NTLM it is also the workstation name.
     */
    public void setAuthHost(String authHost) {
        this.authHost = authHost;
    }

    public String getProxyAuthScheme() {
        return proxyAuthScheme;
    }

    /**
     * Proxy server connection protocol scheme. Defaults to http regardless of the target endpoint scheme, because most
     * corporate HTTP proxies expect a plain HTTP connection on their listener port.
     */
    public void setProxyAuthScheme(String proxyAuthScheme) {
        this.proxyAuthScheme = proxyAuthScheme;
    }

    public String getProxyAuthMethod() {
        return proxyAuthMethod;
    }

    /**
     * The proxy authentication method: Basic, Bearer or NTLM (NTLM is deprecated). This option is not used: the proxy
     * credentials are username and password credentials, or NTLM credentials when proxyAuthDomain is set.
     */
    public void setProxyAuthMethod(String proxyAuthMethod) {
        this.proxyAuthMethod = proxyAuthMethod;
    }

    public String getProxyAuthUsername() {
        return proxyAuthUsername;
    }

    /**
     * The username for authentication with the proxy server. It is used only together with proxyAuthPassword.
     */
    public void setProxyAuthUsername(String proxyAuthUsername) {
        this.proxyAuthUsername = proxyAuthUsername;
    }

    public String getProxyAuthPassword() {
        return proxyAuthPassword;
    }

    /**
     * The password for authentication with the proxy server.
     */
    public void setProxyAuthPassword(String proxyAuthPassword) {
        this.proxyAuthPassword = proxyAuthPassword;
    }

    public String getProxyAuthDomain() {
        return proxyAuthDomain;
    }

    /**
     * The domain for NTLM authentication with the proxy server. Setting it selects NTLM credentials.
     */
    public void setProxyAuthDomain(String proxyAuthDomain) {
        this.proxyAuthDomain = proxyAuthDomain;
    }

    public String getProxyAuthHost() {
        return proxyAuthHost;
    }

    /**
     * Deprecated: use proxyHost. The host of the proxy server; it takes precedence over proxyHost.
     */
    public void setProxyAuthHost(String proxyAuthHost) {
        this.proxyAuthHost = proxyAuthHost;
    }

    public int getProxyAuthPort() {
        return proxyAuthPort;
    }

    /**
     * Deprecated: use proxyPort. The port of the proxy server; it takes precedence over proxyPort.
     */
    public void setProxyAuthPort(int proxyAuthPort) {
        this.proxyAuthPort = proxyAuthPort;
    }

    public String getProxyHost() {
        return proxyHost;
    }

    /**
     * The host of the HTTP proxy server. The proxy is used only when proxyPort is set too.
     */
    public void setProxyHost(String proxyHost) {
        this.proxyHost = proxyHost;
    }

    public int getProxyPort() {
        return proxyPort;
    }

    /**
     * The port of the HTTP proxy server.
     */
    public void setProxyPort(int proxyPort) {
        this.proxyPort = proxyPort;
    }

    public String getProxyAuthNtHost() {
        return proxyAuthNtHost;
    }

    public String getNonProxyHosts() {
        return nonProxyHosts;
    }

    /**
     * Comma-separated list of hosts that are called directly, not through the proxy. Supports the * wildcard, e.g.
     * localhost,*.example.com,192.168.*. The matching is case-insensitive.
     */
    public void setNonProxyHosts(String nonProxyHosts) {
        this.nonProxyHosts = nonProxyHosts;
    }

    /**
     * The workstation name for NTLM authentication with the proxy server.
     */
    public void setProxyAuthNtHost(String proxyAuthNtHost) {
        this.proxyAuthNtHost = proxyAuthNtHost;
    }

    public String getOauth2ClientId() {
        return this.oauth2ClientId;
    }

    /**
     * The OAuth2 client ID. The producer gets an access token from oauth2TokenEndpoint with the client credentials
     * grant, and sends it as a bearer token, only when oauth2ClientId, oauth2ClientSecret and oauth2TokenEndpoint are
     * all set.
     */
    public void setOauth2ClientId(String oauth2ClientId) {
        this.oauth2ClientId = oauth2ClientId;
    }

    public String getOauth2ClientSecret() {
        return this.oauth2ClientSecret;
    }

    /**
     * The OAuth2 client secret.
     */
    public void setOauth2ClientSecret(String oauth2ClientSecret) {
        this.oauth2ClientSecret = oauth2ClientSecret;
    }

    public String getOauth2TokenEndpoint() {
        return this.oauth2TokenEndpoint;
    }

    /**
     * The URL of the OAuth2 token endpoint, which the producer calls with the client credentials grant to get an access
     * token.
     */
    public void setOauth2TokenEndpoint(String oauth2TokenEndpoint) {
        this.oauth2TokenEndpoint = oauth2TokenEndpoint;
    }

    public String getOauth2Scope() {
        return oauth2Scope;
    }

    /**
     * The OAuth2 resource indicator (RFC 8707), sent as the resource parameter of the token request.
     */
    public void setOauth2ResourceIndicator(String oauth2ResourceIndicator) {
        this.oauth2ResourceIndicator = oauth2ResourceIndicator;
    }

    public String getOauth2ResourceIndicator() {
        return this.oauth2ResourceIndicator;
    }

    /**
     * The OAuth2 scope, sent as the scope parameter of the token request.
     */
    public void setOauth2Scope(String oauth2Scope) {
        this.oauth2Scope = oauth2Scope;
    }

    public boolean isOauth2CacheTokens() {
        return oauth2CacheTokens;
    }

    /**
     * Whether to cache the OAuth2 access tokens and reuse them until they expire. When false, the producer gets a new
     * token for every request.
     */
    public void setOauth2CacheTokens(boolean oauth2CacheTokens) {
        this.oauth2CacheTokens = oauth2CacheTokens;
    }

    public long getOauth2CachedTokensDefaultExpirySeconds() {
        return oauth2CachedTokensDefaultExpirySeconds;
    }

    /**
     * How long, in seconds, a cached OAuth2 token stays valid when the token response has no expires_in field. With 0
     * or less such a token is not cached.
     */
    public void setOauth2CachedTokensDefaultExpirySeconds(long oauth2CachedTokensDefaultExpirySeconds) {
        this.oauth2CachedTokensDefaultExpirySeconds = oauth2CachedTokensDefaultExpirySeconds;
    }

    public long getOauth2CachedTokensExpirationMarginSeconds() {
        return oauth2CachedTokensExpirationMarginSeconds;
    }

    /**
     * How many seconds before its expiry a cached OAuth2 token is no longer used and a new one is requested, to allow
     * for the time a request takes to reach the server. Raise it when the token endpoint answers slowly or the tokens
     * expire quickly: with a margin too small, the server can reject a token that expired on the way with a 4xx
     * response.
     */
    public void setOauth2CachedTokensExpirationMarginSeconds(long cachedTokensExpirationMarginSeconds) {
        this.oauth2CachedTokensExpirationMarginSeconds = cachedTokensExpirationMarginSeconds;
    }

    public boolean isOauth2BodyAuthentication() {
        return oauth2BodyAuthentication;
    }

    /**
     * Whether to send the OAuth2 client ID and client secret in the body of the token request (client_secret_post)
     * instead of in an HTTP Basic Authorization header (client_secret_basic).
     */
    public void setOauth2BodyAuthentication(boolean oauth2BodyAuthentication) {
        this.oauth2BodyAuthentication = oauth2BodyAuthentication;
    }
}
