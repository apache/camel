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
package org.apache.camel.component.platform.http;

import java.util.Arrays;
import java.util.Collections;
import java.util.Set;
import java.util.TreeSet;

import org.apache.camel.AsyncEndpoint;
import org.apache.camel.Category;
import org.apache.camel.Component;
import org.apache.camel.Exchange;
import org.apache.camel.Processor;
import org.apache.camel.Producer;
import org.apache.camel.component.platform.http.cookie.CookieConfiguration;
import org.apache.camel.component.platform.http.spi.OAuthPlatformHttpSecurityHandler;
import org.apache.camel.component.platform.http.spi.PlatformHttpConsumer;
import org.apache.camel.component.platform.http.spi.PlatformHttpEngine;
import org.apache.camel.component.platform.http.spi.PlatformHttpSecurityHandler;
import org.apache.camel.http.base.HttpHeaderFilterStrategy;
import org.apache.camel.http.base.OAuthHttpSecuritySupport;
import org.apache.camel.spi.BodyType;
import org.apache.camel.spi.BodyType.Carrier;
import org.apache.camel.spi.BodyTypes;
import org.apache.camel.spi.EndpointServiceLocation;
import org.apache.camel.spi.HeaderFilterStrategy;
import org.apache.camel.spi.HeaderFilterStrategyAware;
import org.apache.camel.spi.Metadata;
import org.apache.camel.spi.UriEndpoint;
import org.apache.camel.spi.UriParam;
import org.apache.camel.spi.UriPath;
import org.apache.camel.support.DefaultEndpoint;
import org.apache.camel.support.http.HttpMethodRestrictHelper;
import org.apache.camel.util.MimeTypeHelper;
import org.apache.camel.util.ObjectHelper;

/**
 * Expose HTTP endpoints using the HTTP server available in the current platform.
 */
@UriEndpoint(firstVersion = "3.0.0", scheme = "platform-http", title = "Platform HTTP", syntax = "platform-http:path",
             category = { Category.HTTP }, consumerOnly = true, headersClass = PlatformHttpConstants.class)
@Metadata(annotations = { "protocol=http" })
@BodyTypes(consumerOut = @BodyType(value = { Carrier.STREAM, Carrier.BYTES, Carrier.NULL, Carrier.MAP, Carrier.FILE },
                                   byOption = @BodyType.When(option = "useBodyHandler", value = "false",
                                                             carriers = Carrier.POJO),
                                   description = "The request body: the stream cache with the Vert.x engine, a byte array"
                                                 + " with Spring Boot; null for a request without a body, such as a GET; a"
                                                 + " Map of the fields of a form (populateBodyWithForm); a File for an"
                                                 + " upload"),
           consumerReply = @BodyType(value = { Carrier.NULL, Carrier.TEXT, Carrier.BYTES, Carrier.STREAM },
                                     description = "The response body: text, bytes, a stream or no body. A Map or a List"
                                                   + " fails: marshal it first"))
public class PlatformHttpEndpoint extends DefaultEndpoint
        implements AsyncEndpoint, HeaderFilterStrategyAware, EndpointServiceLocation {

    private static final String PROXY_PATH = "proxy";

    /**
     * Request headers that must not be echoed back on the response. Compared without regard to case: exchange headers
     * keep the casing of the inbound request, and HTTP/2 requires field names to be lower case, so an exact-case lookup
     * against these canonical spellings never matches an HTTP/2 request.
     */
    private static final Set<String> COMMON_HTTP_REQUEST_HEADERS = caseInsensitiveSet(
            "A-IM",
            "Accept",
            "Accept-Charset",
            "Accept-Encoding",
            "Accept-Language",
            "Accept-Datetime",
            "Access-Control-Request-Method",
            "Access-Control-Request-Headers",
            "Authorization",
            "Cookie",
            "Expect",
            "Forwarded",
            "From",
            "Host",
            "HTTP2-Settings",
            "If-Match",
            "If-Modified-Since",
            "If-None-Match",
            "If-Range",
            "If-Unmodified-Since",
            "Max-Forwards",
            "Origin",
            "Prefer",
            "Proxy-Authorization",
            "Range",
            "Referer",
            "TE",
            "User-Agent");

    private static Set<String> caseInsensitiveSet(String... names) {
        Set<String> set = new TreeSet<>(String.CASE_INSENSITIVE_ORDER);
        set.addAll(Arrays.asList(names));
        return Collections.unmodifiableSet(set);
    }

    @UriPath(description = "The path under which this endpoint serves the HTTP requests, such as /orders/{id}, where a"
                           + " {name} segment is a path parameter whose value becomes a message header. The path proxy"
                           + " makes this endpoint a forward proxy that serves the requests for any host, and sets the"
                           + " CamelHttpHost header from the Host header of the request (currently only supported by"
                           + " camel-platform-http-vertx).")
    @Metadata(required = true)
    private final String path;
    @UriParam(label = "consumer", defaultValue = "false",
              description = "Whether this endpoint also serves the requests whose path starts with the path of this"
                            + " endpoint, such as /foo/bar for the path /foo. With camel-platform-http-vertx the HTTP"
                            + " server matches the endpoints in the order they started, so a prefix endpoint started"
                            + " before an endpoint with a longer path also receives the requests of that path.")
    private boolean matchOnUriPrefix;
    @UriParam(label = "consumer", defaultValue = "false",
              description = "Whether to remove the path of this endpoint from the start of the CamelHttpPath header, so"
                            + " the route sees the request path relative to this endpoint (/ for an exact match). For"
                            + " example, with platform-http:/reverse-proxy?matchOnUriPrefix=true a request to"
                            + " /reverse-proxy/get has the CamelHttpPath /get, and an http producer with"
                            + " bridgeEndpoint=true forwards it to http://backend/get. The CamelHttpUri and CamelHttpUrl"
                            + " headers keep the full request path. (currently only supported by"
                            + " camel-platform-http-vertx)")
    private boolean stripUriPrefix;
    @UriParam(label = "consumer", description = "A comma separated list of the HTTP methods that this endpoint serves,"
                                                + " such as GET,POST. Each method is trimmed and compared ignoring case."
                                                + " Use all, or leave the option unset, to serve all methods. A blank"
                                                + " value fails the consumer at startup.")
    private String httpMethodRestrict;
    @UriParam(label = "consumer",
              description = "A comma separated list of the content types that this endpoint accepts in the Content-Type"
                            + " header of the request, such as application/json. With serverRequestValidation enabled on"
                            + " the component (the default), the HTTP server answers a request with another content type"
                            + " with HTTP status 415 (Unsupported Media Type) before the route is called. When not set, or"
                            + " set to <code>&#42;/&#42;</code>, any content type is accepted. With camel-platform-http-vertx"
                            + " it also decides whether a form body (application/x-www-form-urlencoded or"
                            + " multipart/form-data) is decoded into form fields, whether or not serverRequestValidation is"
                            + " enabled: only when consumes is not set, or contains a form content type or a wildcard (such as"
                            + " <code>application/&#42;</code>). Otherwise the body is not decoded, so the limits of the form"
                            + " decoder do not apply.")
    private String consumes;
    @UriParam(label = "consumer",
              description = "A comma separated list of the content types that this endpoint produces, such as"
                            + " application/json. With serverRequestValidation enabled on the component (the default), the"
                            + " HTTP server answers a request whose Accept header accepts none of them with HTTP status 406"
                            + " (Not Acceptable) before the route is called. It does not set the Content-Type of the"
                            + " response.")
    private String produces;
    @UriParam(label = "consumer", defaultValue = "true",
              description = "Whether to leave the stack trace out of the response when the exchange failed with an"
                            + " exception: when true the error response has an empty body, when false its body is the stack"
                            + " trace of the exception as text/plain.")
    private boolean muteException = true;
    @UriParam(label = "consumer,advanced",
              description = "A comma separated list of the file extensions (compared without regard to case) of the"
                            + " multipart/form-data file uploads that become attachments of the message (and the message"
                            + " body for a single upload); an upload with another extension is left out. The extension is"
                            + " the part of the file name after its first dot, such as tar.gz. When not set, or set to *, all"
                            + " uploads are accepted.")
    private String fileNameExtWhitelist;
    @UriParam(label = "advanced",
              description = "The PlatformHttpEngine (the HTTP server implementation) that serves the requests of this"
                            + " endpoint, instead of the engine of the component.")
    private PlatformHttpEngine platformHttpEngine;
    @UriParam(label = "advanced",
              description = "To use a custom HeaderFilterStrategy to filter headers to and from Camel message.")
    private HeaderFilterStrategy headerFilterStrategy = new HttpHeaderFilterStrategy();
    @UriParam(label = "advanced,consumer",
              description = "Whether to read the request body as a stream, so a large body is not held in memory as one"
                            + " buffer: the body is copied into a stream cache as it arrives (spooled to disk when stream"
                            + " caching spooling is enabled), and the message body is an InputStream. A"
                            + " multipart/form-data request then fails, unless consumes accepts no form content type: a form"
                            + " body is then streamed as it is, not decoded. A response body that is an InputStream is"
                            + " streamed whether or not this is set. (currently only supported by"
                            + " camel-platform-http-vertx)")
    private boolean useStreaming;
    @UriParam(label = "advanced,consumer",
              description = "The attributes of the cookies that the route adds with the cookie handler (useCookieHandler)"
                            + " (currently only supported by camel-platform-http-vertx)")
    private CookieConfiguration cookieConfiguration = new CookieConfiguration();
    @UriParam(label = "advanced,consumer",
              description = "Whether to set a CookieHandler as the exchange property CamelCookieHandler, with which the"
                            + " route reads the cookies of the request, adds cookies to the response (with the attributes"
                            + " of the cookie options) and expires cookies. (currently only supported by"
                            + " camel-platform-http-vertx)")
    private boolean useCookieHandler;
    @UriParam(label = "advanced,consumer", defaultValue = "false",
              description = "Whether to copy the common HTTP request headers (such as Accept, Authorization, Cookie, Host"
                            + " and User-Agent) to the HTTP response when they are still message headers at the end of the"
                            + " route. When false, these headers are left out of the response; the other message headers"
                            + " are copied as the header filter strategy allows.")
    private boolean returnHttpRequestHeaders;
    @UriParam(label = "advanced,consumer", defaultValue = "false",
              description = "Whether a failure of the HTTP server while it writes the response (such as the client closing"
                            + " the connection) is set as the exception of the exchange, so that onCompletion and the unit of"
                            + " work see the exchange as failed and can access the exception. When false, the exchange"
                            + " completes without the exception.")
    private boolean handleWriteResponseError;
    @UriParam(label = "advanced,consumer", defaultValue = "true",
              description = "Whether to set the message body to a Map of the form fields of an"
                            + " application/x-www-form-urlencoded or multipart/form-data request. The form fields become"
                            + " message headers whether or not this is set. Has no effect when useBodyHandler is false, or"
                            + " with camel-platform-http-vertx when consumes accepts no form content type, as the form is"
                            + " then not decoded.")
    private boolean populateBodyWithForm = true;

    @UriParam(label = "advanced,consumer", defaultValue = "true",
              description = "Whether the HTTP server reads the request body before the route is called, keeping it in"
                            + " memory and parsing form fields and file uploads. When false, the body is not read: with"
                            + " camel-platform-http-vertx the message body is the paused Vert.x HttpServerRequest, which the"
                            + " route reads itself, and the form fields and file uploads are not parsed.")
    private boolean useBodyHandler = true;
    @UriParam(label = "advanced,consumer",
              description = "The time in milliseconds after which a request that has no response yet is answered with HTTP"
                            + " status 503 (Service Unavailable). The route is not stopped, and its reply is discarded. 0"
                            + " (the default) means no timeout. (currently only supported by camel-platform-http-vertx)")
    private long requestTimeout;
    @UriParam(label = "advanced,consumer", defaultValue = "false",
              description = "Whether the consumer routes each request synchronously. When true, the route runs on a thread of the"
                            + " Vert.x worker pool, which waits until the route is complete, so the size of the worker pool limits"
                            + " how many requests are routed at the same time. When false, the route starts on a worker thread"
                            + " with the asynchronous routing engine, and the worker thread is free as soon as the route continues"
                            + " on another thread (such as an asynchronous producer), so the worker pool no longer limits the"
                            + " requests in flight. Keep it false for a route that calls an asynchronous producer using the same"
                            + " Vert.x as the HTTP server (such as vertx-http in Camel Quarkus): with true, such requests can"
                            + " occupy every worker thread while their producers need a worker thread to complete, and then no"
                            + " request completes. (currently only supported by camel-platform-http-vertx)")
    private boolean synchronous;
    @UriParam(label = "consumer,security", displayName = "OAuth Profile",
              description = "OAuth profile name for validating incoming Authorization: Bearer tokens. "
                            + "When set, the request is authenticated before the route is processed: a request without a"
                            + " valid token is answered with HTTP status 401 (400 for a malformed Authorization header) and"
                            + " the route is not called. For an authenticated request the Authorization header is removed,"
                            + " and the validation result is the exchange property CamelOAuthTokenValidationResult. "
                            + "This requires an OAuthTokenValidationFactory; camel-oauth provides the default implementation.")
    private String oauthProfile;
    @UriParam(label = "consumer,advanced", defaultValue = "platform", enums = "platform,camel",
              description = "Who answers requests that match no registered operation when using rest-dsl contract-first"
                            + " (such as the rest-openapi component): the HTTP layer (platform) or Camel via the route"
                            + " (camel). When set to camel, a catch-all is registered so unmatched requests are routed to"
                            + " Camel. Currently supported by camel-platform-http-vertx (Camel Main, Quarkus) and the"
                            + " Spring Boot platform-http-starter.")
    private String unmatchedRequestHandling = "platform";

    public PlatformHttpEndpoint(String uri, String remaining, Component component) {
        super(uri, component);
        path = remaining;
    }

    @Override
    public PlatformHttpComponent getComponent() {
        return (PlatformHttpComponent) super.getComponent();
    }

    @Override
    public String getServiceUrl() {
        String server = "http://0.0.0.0";
        int port = getOrCreateEngine().getServerPort();
        if (port > 0) {
            server += ":" + port;
        }
        return server;
    }

    @Override
    public String getServiceProtocol() {
        return "http";
    }

    @Override
    public Producer createProducer() throws Exception {
        throw new UnsupportedOperationException("Producer is not supported");
    }

    @Override
    public DefaultPlatformHttpConsumer createConsumer(Processor processor) throws Exception {
        HttpMethodRestrictHelper.validate(httpMethodRestrict);
        PlatformHttpSecurityHandler securityHandler = createSecurityHandler();
        DefaultPlatformHttpConsumer consumer = new DefaultPlatformHttpConsumer(this, processor, securityHandler);
        configureConsumer(consumer);
        return consumer;
    }

    protected PlatformHttpConsumer createPlatformHttpConsumer(Processor processor) throws Exception {
        return createPlatformHttpConsumer(processor, null);
    }

    protected PlatformHttpConsumer createPlatformHttpConsumer(
            Processor processor, PlatformHttpSecurityHandler securityHandler)
            throws Exception {
        PlatformHttpConsumer consumer = securityHandler != null
                ? getOrCreateEngine().createConsumer(this, processor, securityHandler)
                : getOrCreateEngine().createConsumer(this, processor);
        configureConsumer(consumer);
        return consumer;
    }

    protected PlatformHttpSecurityHandler createSecurityHandler() throws Exception {
        if (ObjectHelper.isNotEmpty(oauthProfile)) {
            return new OAuthPlatformHttpSecurityHandler(
                    OAuthHttpSecuritySupport.create(getCamelContext(), oauthProfile));
        }
        return null;
    }

    @Override
    public HeaderFilterStrategy getHeaderFilterStrategy() {
        if (!returnHttpRequestHeaders) {
            return enhanceHeaderFilterStrategyToSkipHttpRequestHeaders(headerFilterStrategy);
        }
        return headerFilterStrategy;
    }

    private HeaderFilterStrategy enhanceHeaderFilterStrategyToSkipHttpRequestHeaders(
            HeaderFilterStrategy headerFilterStrategy) {
        return new HeaderFilterStrategy() {
            @Override
            public boolean applyFilterToCamelHeaders(String headerName, Object headerValue, Exchange exchange) {
                if (COMMON_HTTP_REQUEST_HEADERS.contains(headerName)) {
                    return true;
                }
                return headerFilterStrategy.applyFilterToCamelHeaders(headerName, headerValue, exchange);
            }

            @Override
            public boolean applyFilterToExternalHeaders(String headerName, Object headerValue, Exchange exchange) {
                return headerFilterStrategy.applyFilterToExternalHeaders(headerName, headerValue, exchange);
            }
        };
    }

    /**
     * To use a custom HeaderFilterStrategy to filter headers to and from Camel message.
     */
    @Override
    public void setHeaderFilterStrategy(HeaderFilterStrategy headerFilterStrategy) {
        this.headerFilterStrategy = headerFilterStrategy;
    }

    public String getPath() {
        return isHttpProxy() ? "/" : path;
    }

    public PlatformHttpEngine getPlatformHttpEngine() {
        return platformHttpEngine;
    }

    /**
     * The PlatformHttpEngine (the HTTP server implementation) that serves the requests of this endpoint, instead of the
     * engine of the component.
     */
    public void setPlatformHttpEngine(PlatformHttpEngine platformHttpEngine) {
        this.platformHttpEngine = platformHttpEngine;
    }

    public boolean isMatchOnUriPrefix() {
        return matchOnUriPrefix;
    }

    /**
     * Whether this endpoint also serves the requests whose path starts with the path of this endpoint, such as /foo/bar
     * for the path /foo. With camel-platform-http-vertx the HTTP server matches the endpoints in the order they
     * started, so a prefix endpoint started before an endpoint with a longer path also receives the requests of that
     * path.
     */
    public void setMatchOnUriPrefix(boolean matchOnUriPrefix) {
        this.matchOnUriPrefix = matchOnUriPrefix;
    }

    public boolean isStripUriPrefix() {
        return stripUriPrefix;
    }

    /**
     * Whether to remove the path of this endpoint from the start of the CamelHttpPath header, so the route sees the
     * request path relative to this endpoint (/ for an exact match). For example, with
     * platform-http:/reverse-proxy?matchOnUriPrefix=true a request to /reverse-proxy/get has the CamelHttpPath /get,
     * and an http producer with bridgeEndpoint=true forwards it to http://backend/get. The CamelHttpUri and
     * CamelHttpUrl headers keep the full request path. (currently only supported by camel-platform-http-vertx)
     */
    public void setStripUriPrefix(boolean stripUriPrefix) {
        this.stripUriPrefix = stripUriPrefix;
    }

    public String getHttpMethodRestrict() {
        return httpMethodRestrict;
    }

    /**
     * A comma separated list of the HTTP methods that this endpoint serves, such as GET,POST. Each method is trimmed
     * and compared ignoring case. Use all, or leave the option unset, to serve all methods. A blank value fails the
     * consumer at startup.
     */
    public void setHttpMethodRestrict(String httpMethodRestrict) {
        this.httpMethodRestrict = httpMethodRestrict;
    }

    public String getFileNameExtWhitelist() {
        return fileNameExtWhitelist;
    }

    /**
     * A comma separated list of the file extensions (compared without regard to case) of the multipart/form-data file
     * uploads that become attachments of the message (and the message body for a single upload); an upload with another
     * extension is left out. The extension is the part of the file name after its first dot, such as tar.gz. When not
     * set, or set to *, all uploads are accepted.
     */
    public void setFileNameExtWhitelist(String fileNameExtWhitelist) {
        this.fileNameExtWhitelist = fileNameExtWhitelist;
    }

    public String getConsumes() {
        return consumes;
    }

    /**
     * A comma separated list of the content types that this endpoint accepts in the Content-Type header of the request,
     * such as application/json. With serverRequestValidation enabled on the component (the default), the HTTP server
     * answers a request with another content type with HTTP status 415 (Unsupported Media Type) before the route is
     * called. When not set, or set to &lt;code&gt;&#42;/&#42;&lt;/code&gt;, any content type is accepted. With
     * camel-platform-http-vertx it also decides whether a form body (application/x-www-form-urlencoded or
     * multipart/form-data) is decoded into form fields, whether or not serverRequestValidation is enabled: only when
     * consumes is not set, or contains a form content type or a wildcard (such as
     * &lt;code&gt;application/&#42;&lt;/code&gt;). Otherwise the body is not decoded, so the limits of the form decoder
     * do not apply.
     */
    public void setConsumes(String consumes) {
        this.consumes = MimeTypeHelper.sanitizeMimeType(consumes);
    }

    public String getProduces() {
        return produces;
    }

    /**
     * A comma separated list of the content types that this endpoint produces, such as application/json. With
     * serverRequestValidation enabled on the component (the default), the HTTP server answers a request whose Accept
     * header accepts none of them with HTTP status 406 (Not Acceptable) before the route is called. It does not set the
     * Content-Type of the response.
     */
    public void setProduces(String produces) {
        this.produces = MimeTypeHelper.sanitizeMimeType(produces);
    }

    public boolean isMuteException() {
        return muteException;
    }

    /**
     * Whether to leave the stack trace out of the response when the exchange failed with an exception: when true the
     * error response has an empty body, when false its body is the stack trace of the exception as text/plain.
     */
    public void setMuteException(boolean muteException) {
        this.muteException = muteException;
    }

    public boolean isUseStreaming() {
        return useStreaming;
    }

    /**
     * Whether to read the request body as a stream, so a large body is not held in memory as one buffer: the body is
     * copied into a stream cache as it arrives (spooled to disk when stream caching spooling is enabled), and the
     * message body is an InputStream. A multipart/form-data request then fails, unless consumes accepts no form content
     * type: a form body is then streamed as it is, not decoded. A response body that is an InputStream is streamed
     * whether or not this is set. (currently only supported by camel-platform-http-vertx)
     */
    public void setUseStreaming(boolean useStreaming) {
        this.useStreaming = useStreaming;
    }

    public CookieConfiguration getCookieConfiguration() {
        return cookieConfiguration;
    }

    /**
     * The attributes of the cookies that the route adds with the cookie handler (useCookieHandler) (currently only
     * supported by camel-platform-http-vertx)
     */
    public void setCookieConfiguration(CookieConfiguration cookieConfiguration) {
        this.cookieConfiguration = cookieConfiguration;
    }

    public boolean isUseCookieHandler() {
        return useCookieHandler;
    }

    /**
     * Whether to set a CookieHandler as the exchange property CamelCookieHandler, with which the route reads the
     * cookies of the request, adds cookies to the response (with the attributes of the cookie options) and expires
     * cookies. (currently only supported by camel-platform-http-vertx)
     */
    public void setUseCookieHandler(boolean useCookieHandler) {
        this.useCookieHandler = useCookieHandler;
    }

    PlatformHttpEngine getOrCreateEngine() {
        return platformHttpEngine != null
                ? platformHttpEngine
                : getComponent().getOrCreateEngine();
    }

    /**
     * Whether this endpoint is the documented {@code platform-http:proxy} endpoint.
     * <p>
     * Compared for equality rather than as a prefix. Proxy mode makes {@link #getPath()} return {@code "/"}, turning
     * the endpoint into a catch-all, and the consumer then takes the forward target from the request's own {@code Host}
     * header - so a path that merely begins with "proxy", such as {@code proxyStats}, would become a forwarding proxy
     * its author never asked for.
     */
    public boolean isHttpProxy() {
        return PROXY_PATH.equals(this.path);
    }

    public boolean isReturnHttpRequestHeaders() {
        return returnHttpRequestHeaders;
    }

    /**
     * Whether to copy the common HTTP request headers (such as Accept, Authorization, Cookie, Host and User-Agent) to
     * the HTTP response when they are still message headers at the end of the route. When false, these headers are left
     * out of the response; the other message headers are copied as the header filter strategy allows.
     */
    public void setReturnHttpRequestHeaders(boolean returnHttpRequestHeaders) {
        this.returnHttpRequestHeaders = returnHttpRequestHeaders;
    }

    public boolean isHandleWriteResponseError() {
        return handleWriteResponseError;
    }

    /**
     * Whether a failure of the HTTP server while it writes the response (such as the client closing the connection) is
     * set as the exception of the exchange, so that onCompletion and the unit of work see the exchange as failed and
     * can access the exception. When false, the exchange completes without the exception.
     */
    public void setHandleWriteResponseError(boolean handleWriteResponseError) {
        this.handleWriteResponseError = handleWriteResponseError;
    }

    public boolean isPopulateBodyWithForm() {
        return populateBodyWithForm;
    }

    /**
     * Whether to set the message body to a Map of the form fields of an application/x-www-form-urlencoded or
     * multipart/form-data request. The form fields become message headers whether or not this is set. Has no effect
     * when useBodyHandler is false, or with camel-platform-http-vertx when consumes accepts no form content type, as
     * the form is then not decoded.
     */
    public void setPopulateBodyWithForm(boolean populateBodyWithForm) {
        this.populateBodyWithForm = populateBodyWithForm;
    }

    public boolean isUseBodyHandler() {
        return useBodyHandler;
    }

    /**
     * Whether the HTTP server reads the request body before the route is called, keeping it in memory and parsing form
     * fields and file uploads. When false, the body is not read: with camel-platform-http-vertx the message body is the
     * paused Vert.x HttpServerRequest, which the route reads itself, and the form fields and file uploads are not
     * parsed.
     */
    public void setUseBodyHandler(final boolean useBodyHandler) {
        this.useBodyHandler = useBodyHandler;
    }

    public long getRequestTimeout() {
        return requestTimeout;
    }

    /**
     * The time in milliseconds after which a request that has no response yet is answered with HTTP status 503 (Service
     * Unavailable). The route is not stopped, and its reply is discarded. 0 (the default) means no timeout. (currently
     * only supported by camel-platform-http-vertx)
     */
    public void setRequestTimeout(long requestTimeout) {
        this.requestTimeout = requestTimeout;
    }

    public boolean isSynchronous() {
        return synchronous;
    }

    /**
     * Whether the consumer routes each request synchronously. When true, the route runs on a thread of the Vert.x
     * worker pool, which waits until the route is complete, so the size of the worker pool limits how many requests are
     * routed at the same time. When false, the route starts on a worker thread with the asynchronous routing engine,
     * and the worker thread is free as soon as the route continues on another thread (such as an asynchronous
     * producer), so the worker pool no longer limits the requests in flight. Keep it false for a route that calls an
     * asynchronous producer using the same Vert.x as the HTTP server (such as vertx-http in Camel Quarkus): with true,
     * such requests can occupy every worker thread while their producers need a worker thread to complete, and then no
     * request completes. (currently only supported by camel-platform-http-vertx)
     */
    public void setSynchronous(boolean synchronous) {
        this.synchronous = synchronous;
    }

    public String getOauthProfile() {
        return oauthProfile;
    }

    /**
     * OAuth profile name for validating incoming Authorization: Bearer tokens. When set, the request is authenticated
     * before the route is processed: a request without a valid token is answered with HTTP status 401 (400 for a
     * malformed Authorization header) and the route is not called. For an authenticated request the Authorization
     * header is removed, and the validation result is the exchange property CamelOAuthTokenValidationResult. This
     * requires an OAuthTokenValidationFactory; camel-oauth provides the default implementation.
     */
    public void setOauthProfile(String oauthProfile) {
        this.oauthProfile = oauthProfile;
    }

    public String getUnmatchedRequestHandling() {
        return unmatchedRequestHandling;
    }

    /**
     * Who answers requests that match no registered operation when using rest-dsl contract-first (such as the
     * rest-openapi component): the HTTP layer (platform) or Camel via the route (camel). When set to camel, a catch-all
     * is registered so unmatched requests are routed to Camel. Currently supported by camel-platform-http-vertx (Camel
     * Main, Quarkus) and the Spring Boot platform-http-starter.
     */
    public void setUnmatchedRequestHandling(String unmatchedRequestHandling) {
        this.unmatchedRequestHandling = unmatchedRequestHandling;
    }
}
