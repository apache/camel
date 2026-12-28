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
package org.apache.camel.component.http;

import java.io.Closeable;
import java.io.IOException;
import java.net.URI;
import java.util.Map;

import javax.net.ssl.HostnameVerifier;

import org.apache.camel.CamelContextAware;
import org.apache.camel.Category;
import org.apache.camel.Consumer;
import org.apache.camel.Exchange;
import org.apache.camel.LineNumberAware;
import org.apache.camel.PollingConsumer;
import org.apache.camel.Processor;
import org.apache.camel.Producer;
import org.apache.camel.api.management.ManagedAttribute;
import org.apache.camel.api.management.ManagedResource;
import org.apache.camel.http.base.cookie.CookieHandler;
import org.apache.camel.http.common.HttpCommonEndpoint;
import org.apache.camel.spi.BodyType;
import org.apache.camel.spi.BodyType.Carrier;
import org.apache.camel.spi.BodyTypes;
import org.apache.camel.spi.Metadata;
import org.apache.camel.spi.UriEndpoint;
import org.apache.camel.spi.UriParam;
import org.apache.camel.support.OAuthHelper;
import org.apache.camel.support.jsse.SSLContextParameters;
import org.apache.camel.support.service.ServiceHelper;
import org.apache.camel.util.IOHelper;
import org.apache.camel.util.ObjectHelper;
import org.apache.camel.util.StopWatch;
import org.apache.hc.client5.http.classic.HttpClient;
import org.apache.hc.client5.http.cookie.BasicCookieStore;
import org.apache.hc.client5.http.cookie.CookieStore;
import org.apache.hc.client5.http.impl.DefaultRedirectStrategy;
import org.apache.hc.client5.http.impl.classic.HttpClientBuilder;
import org.apache.hc.client5.http.io.HttpClientConnectionManager;
import org.apache.hc.client5.http.ssl.HostnameVerificationPolicy;
import org.apache.hc.core5.http.EntityDetails;
import org.apache.hc.core5.http.HttpEntity;
import org.apache.hc.core5.http.HttpException;
import org.apache.hc.core5.http.HttpHeaders;
import org.apache.hc.core5.http.HttpHost;
import org.apache.hc.core5.http.HttpRequest;
import org.apache.hc.core5.http.HttpRequestInterceptor;
import org.apache.hc.core5.http.HttpResponse;
import org.apache.hc.core5.http.HttpResponseInterceptor;
import org.apache.hc.core5.http.protocol.HttpContext;
import org.apache.hc.core5.pool.ConnPoolControl;
import org.apache.hc.core5.pool.PoolStats;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Send requests to external HTTP servers using Apache HTTP Client 5.x.
 */
@UriEndpoint(firstVersion = "2.3.0", scheme = "http,https", title = "HTTP,HTTPS", syntax = "http://httpUri",
             producerOnly = true, category = { Category.HTTP }, lenientProperties = true, headersClass = HttpConstants.class)
@Metadata(excludeProperties = "httpBinding,matchOnUriPrefix,chunked,transferException", annotations = {
        "protocol=http"
})
@ManagedResource(description = "Managed HttpEndpoint")
@BodyTypes(producerIn = @BodyType(value = { Carrier.NULL, Carrier.TEXT, Carrier.BYTES, Carrier.STREAM, Carrier.FILE },
                                  description = "The request body: text, bytes, a stream or a file. A Map or a List fails:"
                                                + " marshal it first. Without httpMethod, no body sends a GET and a body a"
                                                + " POST"),
           producerOut = @BodyType(value = { Carrier.BYTES, Carrier.STREAM, Carrier.NULL },
                                   description = "The response body: a byte array when its Content-Length is at most"
                                                 + " responsePayloadStreamingThreshold (8192), otherwise the stream cache"
                                                 + " (the stream itself with disableStreamCache); null for a response"
                                                 + " without a body"))
public class HttpEndpoint extends HttpCommonEndpoint implements LineNumberAware {

    private static final Logger LOG = LoggerFactory.getLogger(HttpEndpoint.class);

    private int lineNumber;
    private String location;

    @UriParam(label = "security",
              description = "The SSLContextParameters (key store, trust store, protocols and cipher suites) for the TLS"
                            + " connections of this endpoint, instead of those of the component. With it, the endpoint uses"
                            + " https, also when its URI starts with http. Not applied with a custom clientConnectionManager.")
    protected SSLContextParameters sslContextParameters;

    @UriParam(label = "advanced",
              description = "A custom HttpContext, instead of the one of the component. Each request runs in a new context"
                            + " that has this one as parent: HttpClient reads attributes from it (such as an AuthCache, a"
                            + " CookieStore or a user token), but the attributes set during a request are not kept in it.")
    private HttpContext httpContext;
    @UriParam(label = "advanced",
              description = "A custom HttpClientConfigurer that is called with the HttpClientBuilder of the endpoint before"
                            + " the HttpClient is built, for example to configure authentication. It replaces the"
                            + " httpClientConfigurer of the component; the configuration for the auth, proxy and oauth2 options"
                            + " is still applied.")
    private HttpClientConfigurer httpClientConfigurer;
    @UriParam(label = "advanced", prefix = "httpClient.", multiValue = true,
              description = "Options of the HttpClient as key/value pairs with the httpClient. prefix, such as"
                            + " httpClient.maxRedirects=5 or httpClient.expectContinueEnabled=true. Each option sets the property"
                            + " of that name on the HttpClientBuilder or, when it has none, on the RequestConfig.Builder. An"
                            + " unknown option fails the creation of the endpoint.")
    private Map<String, Object> httpClientOptions;
    @UriParam(label = "advanced", prefix = "httpConnection.", multiValue = true,
              description = "Socket options for the connections of the endpoint as key/value pairs with the httpConnection."
                            + " prefix, such as httpConnection.tcpNoDelay=true or httpConnection.soKeepAlive=true. Each option"
                            + " sets the property of that name on the SocketConfig.Builder. Not applied with a custom"
                            + " clientConnectionManager.")
    private Map<String, Object> httpConnectionOptions;
    @UriParam(label = "advanced",
              description = "A custom HttpClientConnectionManager for this endpoint, instead of the connection pool that the"
                            + " component creates for it. The options for the connection pool, the TLS and the sockets (such as"
                            + " maxTotalConnections, sslContextParameters and soTimeout) are then not applied. The endpoint"
                            + " closes it when it stops.")
    private HttpClientConnectionManager clientConnectionManager;
    @UriParam(label = "advanced",
              description = "A custom HttpClientBuilder from which the endpoint builds its HttpClient, instead of the builder"
                            + " that the component creates. The settings that the component makes on its builder are then not"
                            + " applied: the httpClient. options, the timeouts other than soTimeout, the *Disabled options, and"
                            + " the redirect handling that is off without followRedirects (HttpClient follows redirects by"
                            + " default).")
    private HttpClientBuilder clientBuilder;
    @UriParam(label = "advanced",
              description = "A custom HttpClient for the producer, instead of the one that the endpoint builds. The options"
                            + " that configure the HttpClient (such as the timeouts, the connection pool, TLS, authentication,"
                            + " proxy, cookieStore, oauthProfile and httpActivityListener) are not applied to it. The endpoint"
                            + " closes it when it stops.")
    private HttpClient httpClient;
    // true when httpClient was injected via setHttpClient(); false for the lazy-created internal client
    private boolean externalHttpClient;
    @UriParam(label = "advanced", defaultValue = "false",
              description = "Whether HttpClient takes its defaults from the JVM system properties: the proxy (http.proxyHost,"
                            + " https.proxyHost and http.nonProxyHosts, through the default ProxySelector), the User-Agent"
                            + " (http.agent), connection reuse (http.keepAlive), the credentials of the default"
                            + " java.net.Authenticator and, without sslContextParameters, the key store and trust store of the"
                            + " TLS connections (javax.net.ssl.*).")
    private boolean useSystemProperties;

    // timeout
    @UriParam(label = "timeout", defaultValue = "" + 3 * 60 * 1000,
              description = "The time (in millis) to wait for a free connection of the connection pool, when"
                            + " maxTotalConnections or connectionsPerRoute connections are in use; the request then fails with"
                            + " ConnectionRequestTimeoutException. Zero does not wait: the request fails at once when no"
                            + " connection is free.")
    private long connectionRequestTimeout = 3 * 60 * 1000L;
    @UriParam(label = "timeout", defaultValue = "" + 3 * 60 * 1000,
              description = "The time (in millis) to wait until a new connection to the server, or to the proxy, is"
                            + " established, including its TLS handshake. Zero means no timeout.")
    private long connectTimeout = 3 * 60 * 1000L;
    @UriParam(label = "timeout", defaultValue = "" + 3 * 60 * 1000,
              description = "The socket timeout (SO_TIMEOUT, in millis) of the connections: the maximum time to wait for"
                            + " data on a read, while waiting for the response and while reading it. Zero means no timeout. When"
                            + " responseTimeout is set, it replaces this timeout while a request runs.")
    private long soTimeout = 3 * 60 * 1000L;
    @UriParam(label = "timeout", defaultValue = "0",
              description = "The socket timeout (in millis) while a request runs, instead of soTimeout: the maximum time to"
                            + " wait for data on a read. Zero (the default) means not set, so soTimeout applies.")
    private long responseTimeout;
    @UriParam(label = "producer,advanced",
              description = "A custom CookieStore that keeps the cookies of the HTTP responses and sends them with the next"
                            + " requests. By default the endpoint uses the cookieStore of the component, or else its own"
                            + " BasicCookieStore, in memory, shared by all its messages. With bridgeEndpoint, a cookieHandler,"
                            + " or an oauthProfile that acts on behalf of the caller of the exchange (a camel-oauth token"
                            + " exchange profile), the endpoint keeps no cookies and does not use it.")
    private CookieStore cookieStore;
    @UriParam(label = "producer,advanced", defaultValue = "true",
              description = "Whether to remove the expired cookies from the cookieStore before each request, so that the store"
                            + " does not keep growing. Not done when the component has cookieManagementDisabled or the endpoint"
                            + " has bridgeEndpoint.")
    private boolean clearExpiredCookies = true;
    @UriParam(label = "producer,security",
              description = "If this option is true, camel-http sends the Basic credentials or the Bearer token with the first"
                            + " request, without waiting for the server to ask for them with a 401 response. The request fails"
                            + " when no credentials are configured.")
    private boolean authenticationPreemptive;
    @UriParam(label = "producer,advanced",
              description = "Whether an HTTP GET request sends the message body. By default a GET request has no body.")
    private boolean getWithBody;
    @UriParam(label = "producer,advanced",
              description = "Whether an HTTP DELETE request sends the message body. By default a DELETE request has no body.")
    private boolean deleteWithBody;
    @UriParam(label = "advanced", defaultValue = "200",
              description = "The maximum number of connections in the connection pool of this endpoint, instead of the value"
                            + " of the component. A request that finds no free connection waits up to connectionRequestTimeout.")
    private int maxTotalConnections;
    @UriParam(label = "advanced", defaultValue = "20",
              description = "The maximum number of connections to the same route (the scheme, host and port of the target,"
                            + " and the proxy) in the connection pool of this endpoint, instead of the value of the component.")
    private int connectionsPerRoute;
    @UriParam(label = "security", security = "insecure:ssl",
              description = "The HostnameVerifier that checks the host name in the certificate of the server, after the TLS"
                            + " handshake, instead of the one of the component (DefaultHostnameVerifier by default)."
                            + " NoopHostnameVerifier turns the check off, which is insecure. Not used with"
                            + " hostnameVerificationPolicy BUILTIN.")
    private HostnameVerifier x509HostnameVerifier;
    @UriParam(label = "security", defaultValue = "CLIENT", enums = "CLIENT,BUILTIN,BOTH",
              description = "How the host name in the certificate of the server is verified. CLIENT (the default) uses only"
                            + " x509HostnameVerifier, after the TLS handshake, so a NoopHostnameVerifier turns the check off."
                            + " BUILTIN uses only the check of the JSSE provider (the JDK), during the handshake, and ignores"
                            + " x509HostnameVerifier. BOTH runs the JSSE check and then x509HostnameVerifier, so a"
                            + " NoopHostnameVerifier cannot turn the check off. BOTH is the safer choice when no custom verifier"
                            + " is needed.")
    private HostnameVerificationPolicy hostnameVerificationPolicy;
    @UriParam(label = "producer,advanced",
              description = "The value of the Host header of the request, instead of the host and port of the request URI."
                            + " preserveHostHeader, when the message has a Host header, takes precedence.")
    private String customHostHeader;
    @UriParam(label = "producer",
              description = "Whether to ignore the Camel control headers of the message: CamelHttpUri, CamelHttpPath,"
                            + " CamelHttpQuery, CamelHttpRawQuery, CamelRestHttpUri, CamelRestHttpQuery, CamelHttpMethod and"
                            + " CamelHttpProtocolVersion. Such headers, left by a previous HTTP component, would otherwise"
                            + " change the URI or the method of the request.")
    private boolean skipControlHeaders;
    @UriParam(label = "producer",
              description = "Whether to send none of the message headers as HTTP request headers, for an HTTP service that"
                            + " must not receive custom headers. The Content-Type header is still used for the request body.")
    private boolean skipRequestHeaders;
    @UriParam(label = "producer",
              description = "Whether to not map the HTTP response headers to message headers. The CamelHttpResponseCode and"
                            + " CamelHttpResponseText headers are still set.")
    private boolean skipResponseHeaders;
    @UriParam(label = "producer,advanced", defaultValue = "false",
              description = "Whether HttpClient follows redirect responses (3xx with a Location header) to the new location."
                            + " By default a redirect is not followed: the redirect response is the result, which fails with"
                            + " HttpOperationFailedException (with the redirect location) when throwExceptionOnFailure is"
                            + " enabled.")
    private boolean followRedirects;
    @UriParam(label = "producer,advanced",
              description = "The User-Agent header that HttpClient adds to the requests that do not have one already, for"
                            + " example from a User-Agent message header.")
    private String userAgent;
    @UriParam(label = "producer,advanced",
              description = "A custom HttpActivityListener that is called when a request is sent and when its response is"
                            + " received, for example to log the HTTP traffic. It is not called with a custom httpClient.")
    private HttpActivityListener httpActivityListener;
    @UriParam(label = "producer",
              description = "Whether to log each HTTP request and response with a LoggingHttpActivityListener, when no"
                            + " httpActivityListener is set. To choose what is logged, set a LoggingHttpActivityListener of your"
                            + " own as httpActivityListener.")
    private boolean logHttpActivity;
    @UriParam(label = "producer",
              description = "Whether to send the message body as a multipart/form-data request with a single part, named by"
                            + " multipartUploadName, for example to upload a file. The part is text for a String body and binary"
                            + " otherwise. To send several parts, set an HttpEntity built with"
                            + " org.apache.hc.client5.http.entity.mime.MultipartEntityBuilder as the body, which is sent as it"
                            + " is.")
    private boolean multipartUpload;
    @UriParam(label = "producer", defaultValue = "data",
              description = "The name of the part in the multipart/form-data request when multipartUpload is enabled.")
    private String multipartUploadName = "data";
    @UriParam(label = "producer,advanced", defaultValue = "true",
              description = "Whether to add the charset of the CamelCharsetName header or exchange property to the"
                            + " Content-Type of a String message body, when the Content-Type has no charset. The body is encoded"
                            + " with the charset of the Content-Type, or UTF-8. When false, CamelCharsetName is not used.")
    private boolean contentTypeCharsetEnabled = true;
    @UriParam(label = "producer,security", defaultValue = "HOST_ONLY",
              description = "How cached OAuth2 tokens are shared between requests when oauth2CacheTokens is enabled."
                            + " FULL_URI uses one token per request URI including the query, HOST_AND_PATH one per path,"
                            + " and HOST_ONLY one per scheme, host and port. The token request does not depend on the"
                            + " request URI, so HOST_AND_PATH and HOST_ONLY request fewer tokens.")
    private OAuth2CachedTokensKey oauth2CachedTokensKey = OAuth2CachedTokensKey.HOST_ONLY;
    @UriParam(label = "producer,security,advanced",
              description = "To use a custom strategy to compute the key of cached OAuth2 tokens when oauth2CacheTokens is"
                            + " enabled. When set, oauth2CachedTokensKey is not used.")
    private OAuth2CachedTokensKeyResolver oauth2CachedTokensKeyResolver;
    @UriParam(label = "producer,security",
              description = "The name of a camel-oauth profile to use for outgoing requests."
                            + " When set, a bearer token is resolved per HTTP request using the named profile"
                            + " (properties under camel.oauth.NAME.*) and injected as an"
                            + " Authorization: Bearer header. Requires camel-oauth on the classpath."
                            + " The token is only attached to requests directed at the endpoint's own authority;"
                            + " redirects to a different host or port do not receive it.")
    private String oauthProfile;

    public HttpEndpoint() {
    }

    public HttpEndpoint(String endPointURI, HttpComponent component, URI httpURI) {
        this(endPointURI, component, httpURI, null);
    }

    public HttpEndpoint(String endPointURI, HttpComponent component, URI httpURI,
                        HttpClientConnectionManager clientConnectionManager) {
        this(endPointURI, component, httpURI, HttpClientBuilder.create(), clientConnectionManager, null);
    }

    public HttpEndpoint(String endPointURI, HttpComponent component, HttpClientBuilder clientBuilder,
                        HttpClientConnectionManager clientConnectionManager,
                        HttpClientConfigurer clientConfigurer) {
        this(endPointURI, component, null, clientBuilder, clientConnectionManager, clientConfigurer);
    }

    public HttpEndpoint(String endPointURI, HttpComponent component, URI httpURI, HttpClientBuilder clientBuilder,
                        HttpClientConnectionManager clientConnectionManager,
                        HttpClientConfigurer clientConfigurer) {
        super(endPointURI, component, httpURI);
        this.clientBuilder = clientBuilder;
        this.httpClientConfigurer = clientConfigurer;
        this.clientConnectionManager = clientConnectionManager;
    }

    @Override
    public Producer createProducer() throws Exception {
        return new HttpProducer(this);
    }

    @Override
    public Consumer createConsumer(Processor processor) throws Exception {
        throw new UnsupportedOperationException("Cannot consume from http endpoint");
    }

    @Override
    public PollingConsumer createPollingConsumer() throws Exception {
        HttpPollingConsumer answer = new HttpPollingConsumer(this);
        configurePollingConsumer(answer);
        return answer;
    }

    public HttpClient getHttpClient() {
        lock.lock();
        try {
            if (httpClient == null) {
                httpClient = createHttpClient();
            }
            return httpClient;
        } finally {
            lock.unlock();
        }
    }

    /**
     * A custom HttpClient for the producer, instead of the one that the endpoint builds. The options that configure the
     * HttpClient (such as the timeouts, the connection pool, TLS, authentication, proxy, cookieStore, oauthProfile and
     * httpActivityListener) are not applied to it. The endpoint closes it when it stops.
     */
    public void setHttpClient(HttpClient httpClient) {
        lock.lock();
        try {
            this.httpClient = httpClient;
            this.externalHttpClient = httpClient != null;
        } finally {
            lock.unlock();
        }
    }

    /**
     * Factory method to create a new {@link HttpClient} instance
     * <p/>
     * Producers and consumers should use the {@link #getHttpClient()} method instead.
     */
    protected HttpClient createHttpClient() {
        ObjectHelper.notNull(clientBuilder, "httpClientBuilder");
        ObjectHelper.notNull(clientConnectionManager, "httpConnectionManager");

        // setup the cookieStore
        if (cookieStore == null) {
            cookieStore = new BasicCookieStore();
        }
        clientBuilder.setDefaultCookieStore(cookieStore);
        // setup the httpConnectionManager
        clientBuilder.setConnectionManager(clientConnectionManager);

        if (!useSystemProperties) {
            // configure http proxy from camelContext
            if (ObjectHelper.isNotEmpty(getCamelContext().getGlobalOption("http.proxyHost"))
                    && ObjectHelper.isNotEmpty(getCamelContext().getGlobalOption("http.proxyPort"))) {
                String host = getCamelContext().getGlobalOption("http.proxyHost");
                int port = Integer.parseInt(getCamelContext().getGlobalOption("http.proxyPort"));
                String scheme = getCamelContext().getGlobalOption("http.proxyScheme");
                // proxy connection uses http by default regardless of the target endpoint scheme
                if (scheme == null) {
                    scheme = "http";
                }
                LOG.warn(
                        "CamelContext global options [http.proxyHost,http.proxyPort,http.proxyScheme] detected."
                         + " Using global option configuration is deprecated. Instead configure this on the HTTP component."
                         + " Using http proxy host: {} port: {} scheme: {}",
                        host, port, scheme);
                HttpHost proxy = new HttpHost(scheme, host, port);
                clientBuilder.setProxy(proxy);
            }
        } else {
            clientBuilder.useSystemProperties();
        }

        if (isAuthenticationPreemptive()) {
            // setup the preemptive authentication here
            clientBuilder.addExecInterceptorFirst("preemptive-auth", new PreemptiveAuthExecChainHandler(this));
        }
        String userAgent = getUserAgent();
        if (userAgent != null) {
            clientBuilder.setUserAgent(userAgent);
        }

        if (isBridgeEndpoint()) {
            // need to use noop cookiestore as we do not want to keep cookies in memory
            clientBuilder.setDefaultCookieStore(new NoopCookieStore());
        }

        if (isFollowRedirects()) {
            clientBuilder.setRedirectStrategy(DefaultRedirectStrategy.INSTANCE);
        }

        HttpClientConfigurer configurer = getHttpClientConfigurer();
        if (configurer != null) {
            // configurer must run first — OAuth2ClientConfigurer.configureHttpClient() calls
            // clientBuilder.build() on its first line to snapshot the builder and create the
            // token-endpoint HTTP client. Any interceptor already in the builder at that point
            // is baked into that snapshot. Registering the oauthProfile interceptor AFTER the
            // configurer avoids it being inherited by the token-POST client.
            configurer.configureHttpClient(clientBuilder);
        }

        if (ObjectHelper.isNotEmpty(oauthProfile)) {
            final String profile = oauthProfile;
            final URI endpointUri = getHttpUri();
            clientBuilder.addRequestInterceptorFirst((HttpRequest request, EntityDetails entity, HttpContext context) -> {
                try {
                    if (!OAuth2ClientConfigurer.isTargetAuthority(request, endpointUri)) {
                        LOG.debug(
                                "Not attaching the oauthProfile bearer token to request targeting {}, not the endpoint's authority {}",
                                request.getRequestUri(),
                                endpointUri.getAuthority());
                        return;
                    }
                    // resolved for the exchange being sent, so that a profile can act on behalf of its caller; the
                    // polling consumer sends a request without an exchange
                    Exchange exchange = (Exchange) context.getAttribute("org.apache.camel.Exchange");
                    String token = exchange != null
                            ? OAuthHelper.resolveOAuthToken(exchange, profile)
                            : OAuthHelper.resolveOAuthToken(getCamelContext(), profile);
                    if (token == null || token.isBlank()) {
                        throw new HttpException(
                                "OAuth profile '" + profile + "' resolved a null or blank token");
                    }
                    request.setHeader(HttpHeaders.AUTHORIZATION, "Bearer " + token);
                } catch (HttpException e) {
                    throw e;
                } catch (Exception e) {
                    throw new HttpException(
                            "Failed to resolve OAuth token for profile '" + profile + "': " + e.getMessage(), e);
                }
            });
        }

        // Apply the shared-manager flag after all configurers have run so that the endpoint's decision
        // is final.  An OAuth2ClientConfigurer sets connManagerShared=true before building the token
        // client, then resets it to false so the endpoint's own client is not affected by that
        // override.  Setting the flag here, after the configurer loop, ensures the endpoint always
        // wins: if the endpoint uses the component's shared connection manager, its client will not
        // own it; if it owns its own manager, it will close it on doStop().
        if (getComponent() != null && getComponent().getClientConnectionManager() == getClientConnectionManager()) {
            clientBuilder.setConnectionManagerShared(true);
        }

        if (httpActivityListener != null) {
            clientBuilder.addRequestInterceptorLast(new HttpRequestInterceptor() {
                @Override
                public void process(HttpRequest request, EntityDetails entity, HttpContext context)
                        throws HttpException, IOException {
                    Exchange exchange = (Exchange) context.getAttribute("org.apache.camel.Exchange");
                    HttpHost host = (HttpHost) context.getAttribute("org.apache.hc.core5.http.HttpHost");
                    context.setAttribute("org.apache.camel.util.StopWatch", new StopWatch());
                    httpActivityListener.onRequestSubmitted(this, exchange, host, request, (HttpEntity) entity);
                }
            });
            clientBuilder.addResponseInterceptorFirst(new HttpResponseInterceptor() {
                @Override
                public void process(HttpResponse response, EntityDetails entity, HttpContext context)
                        throws HttpException, IOException {
                    long elapsed = -1;
                    StopWatch watch = (StopWatch) context.removeAttribute("org.apache.camel.util.StopWatch");
                    if (watch != null) {
                        elapsed = watch.taken();
                    }
                    Exchange exchange = (Exchange) context.getAttribute("org.apache.camel.Exchange");
                    HttpHost host = (HttpHost) context.getAttribute("org.apache.hc.core5.http.HttpHost");
                    httpActivityListener.onResponseReceived(this, exchange, host, response, (HttpEntity) entity, elapsed);
                }
            });
        }

        LOG.debug("Setup the HttpClientBuilder {}", clientBuilder);

        return clientBuilder.build();
    }

    @Override
    public HttpComponent getComponent() {
        return (HttpComponent) super.getComponent();
    }

    @Override
    protected void doStart() throws Exception {
        super.doStart();
        if (logHttpActivity && httpActivityListener == null) {
            httpActivityListener = new LoggingHttpActivityListener();
        }
        CamelContextAware.trySetCamelContext(httpActivityListener, getCamelContext());
        ServiceHelper.startService(httpActivityListener, httpClientConfigurer);
        if (ObjectHelper.isNotEmpty(oauthProfile) && externalHttpClient) {
            LOG.warn(
                    "oauthProfile is set but a custom HttpClient was also configured on endpoint {}."
                     + " The oauthProfile bearer token injection is applied via a request interceptor"
                     + " registered in createHttpClient() — it will NOT be applied to a pre-built custom HttpClient."
                     + " Remove the custom HttpClient to let Camel build one with the interceptor included.",
                    this);
        }
        HttpClientConfigurer configurer = getHttpClientConfigurer();
        boolean hasOauth2Configurer = configurer instanceof OAuth2ClientConfigurer
                || (configurer instanceof CompositeHttpConfigurer composite
                        && composite.contains(OAuth2ClientConfigurer.class));
        if (ObjectHelper.isNotEmpty(oauthProfile) && hasOauth2Configurer) {
            LOG.warn(
                    "oauthProfile and oauth2* options are both set on endpoint {}."
                     + " Both inject an Authorization: Bearer header; the oauth2* interceptor runs after the oauthProfile"
                     + " interceptor and overwrites it. The oauth2* token wins and the oauthProfile token is computed"
                     + " but discarded on every request. Remove one of the two options.",
                    this);
        }
    }

    @Override
    protected void doStop() throws Exception {
        if (getComponent() != null && getComponent().getClientConnectionManager() != clientConnectionManager) {
            // need to shutdown the ConnectionManager
            clientConnectionManager.close();
        }
        if (httpClient instanceof Closeable closeable) {
            IOHelper.close(closeable);
        }
        ServiceHelper.stopService(httpActivityListener, httpClientConfigurer);
        super.doStop();
    }

    // Properties
    //-------------------------------------------------------------------------

    @Override
    public int getLineNumber() {
        return lineNumber;
    }

    @Override
    public void setLineNumber(int lineNumber) {
        this.lineNumber = lineNumber;
    }

    @Override
    public String getLocation() {
        return location;
    }

    @Override
    public void setLocation(String location) {
        this.location = location;
    }

    public HttpClientBuilder getClientBuilder() {
        return clientBuilder;
    }

    /**
     * A custom HttpClientBuilder from which the endpoint builds its HttpClient, instead of the builder that the
     * component creates. The settings that the component makes on its builder are then not applied: the httpClient.
     * options, the timeouts other than soTimeout, the *Disabled options, and the redirect handling that is off without
     * followRedirects (HttpClient follows redirects by default).
     */
    public void setClientBuilder(HttpClientBuilder clientBuilder) {
        this.clientBuilder = clientBuilder;
    }

    public HttpClientConfigurer getHttpClientConfigurer() {
        return httpClientConfigurer;
    }

    /**
     * A custom HttpClientConfigurer that is called with the HttpClientBuilder of the endpoint before the HttpClient is
     * built, for example to configure authentication. It replaces the httpClientConfigurer of the component; the
     * configuration for the auth, proxy and oauth2 options is still applied.
     */
    public void setHttpClientConfigurer(HttpClientConfigurer httpClientConfigurer) {
        this.httpClientConfigurer = httpClientConfigurer;
    }

    public HttpContext getHttpContext() {
        return httpContext;
    }

    /**
     * A custom HttpContext, instead of the one of the component. Each request runs in a new context that has this one
     * as parent: HttpClient reads attributes from it (such as an AuthCache, a CookieStore or a user token), but the
     * attributes set during a request are not kept in it.
     */
    public void setHttpContext(HttpContext httpContext) {
        this.httpContext = httpContext;
    }

    public HttpClientConnectionManager getClientConnectionManager() {
        return clientConnectionManager;
    }

    /**
     * A custom HttpClientConnectionManager for this endpoint, instead of the connection pool that the component creates
     * for it. The options for the connection pool, the TLS and the sockets (such as maxTotalConnections,
     * sslContextParameters and soTimeout) are then not applied. The endpoint closes it when it stops.
     */
    public void setClientConnectionManager(HttpClientConnectionManager clientConnectionManager) {
        this.clientConnectionManager = clientConnectionManager;
    }

    public boolean isClearExpiredCookies() {
        return clearExpiredCookies;
    }

    /**
     * Whether to remove the expired cookies from the cookieStore before each request, so that the store does not keep
     * growing. Not done when the component has cookieManagementDisabled or the endpoint has bridgeEndpoint.
     */
    public void setClearExpiredCookies(boolean clearExpiredCookies) {
        this.clearExpiredCookies = clearExpiredCookies;
    }

    public boolean isDeleteWithBody() {
        return deleteWithBody;
    }

    /**
     * Whether an HTTP DELETE request sends the message body. By default a DELETE request has no body.
     */
    public void setDeleteWithBody(boolean deleteWithBody) {
        this.deleteWithBody = deleteWithBody;
    }

    public boolean isGetWithBody() {
        return getWithBody;
    }

    /**
     * Whether an HTTP GET request sends the message body. By default a GET request has no body.
     */
    public void setGetWithBody(boolean getWithBody) {
        this.getWithBody = getWithBody;
    }

    public CookieStore getCookieStore() {
        return cookieStore;
    }

    /**
     * A custom CookieStore that keeps the cookies of the HTTP responses and sends them with the next requests. By
     * default the endpoint uses the cookieStore of the component, or else its own BasicCookieStore, in memory, shared
     * by all its messages. With bridgeEndpoint, a cookieHandler, or an oauthProfile that acts on behalf of the caller
     * of the exchange (a camel-oauth token exchange profile), the endpoint keeps no cookies and does not use it.
     */
    public void setCookieStore(CookieStore cookieStore) {
        this.cookieStore = cookieStore;
    }

    @Override
    public void setCookieHandler(CookieHandler cookieHandler) {
        super.setCookieHandler(cookieHandler);
        // if we set an explicit cookie handler
        this.cookieStore = new NoopCookieStore();
    }

    public boolean isAuthenticationPreemptive() {
        return authenticationPreemptive;
    }

    /**
     * If this option is true, camel-http sends the Basic credentials or the Bearer token with the first request,
     * without waiting for the server to ask for them with a 401 response. The request fails when no credentials are
     * configured.
     */
    public void setAuthenticationPreemptive(boolean authenticationPreemptive) {
        this.authenticationPreemptive = authenticationPreemptive;
    }

    public Map<String, Object> getHttpClientOptions() {
        return httpClientOptions;
    }

    /**
     * Options of the HttpClient as key/value pairs with the httpClient. prefix, such as httpClient.maxRedirects=5 or
     * httpClient.expectContinueEnabled=true. Each option sets the property of that name on the HttpClientBuilder or,
     * when it has none, on the RequestConfig.Builder. An unknown option fails the creation of the endpoint.
     */
    public void setHttpClientOptions(Map<String, Object> httpClientOptions) {
        this.httpClientOptions = httpClientOptions;
    }

    public Map<String, Object> getHttpConnectionOptions() {
        return httpConnectionOptions;
    }

    /**
     * Socket options for the connections of the endpoint as key/value pairs with the httpConnection. prefix, such as
     * httpConnection.tcpNoDelay=true or httpConnection.soKeepAlive=true. Each option sets the property of that name on
     * the SocketConfig.Builder. Not applied with a custom clientConnectionManager.
     */
    public void setHttpConnectionOptions(Map<String, Object> httpConnectionOptions) {
        this.httpConnectionOptions = httpConnectionOptions;
    }

    public boolean isUseSystemProperties() {
        return useSystemProperties;
    }

    /**
     * Whether HttpClient takes its defaults from the JVM system properties: the proxy (http.proxyHost, https.proxyHost
     * and http.nonProxyHosts, through the default ProxySelector), the User-Agent (http.agent), connection reuse
     * (http.keepAlive), the credentials of the default java.net.Authenticator and, without sslContextParameters, the
     * key store and trust store of the TLS connections (javax.net.ssl.*).
     */
    public void setUseSystemProperties(boolean useSystemProperties) {
        this.useSystemProperties = useSystemProperties;
    }

    public int getMaxTotalConnections() {
        return maxTotalConnections;
    }

    /**
     * The maximum number of connections in the connection pool of this endpoint, instead of the value of the component.
     * A request that finds no free connection waits up to connectionRequestTimeout.
     */
    public void setMaxTotalConnections(int maxTotalConnections) {
        this.maxTotalConnections = maxTotalConnections;
    }

    public int getConnectionsPerRoute() {
        return connectionsPerRoute;
    }

    /**
     * The maximum number of connections to the same route (the scheme, host and port of the target, and the proxy) in
     * the connection pool of this endpoint, instead of the value of the component.
     */
    public void setConnectionsPerRoute(int connectionsPerRoute) {
        this.connectionsPerRoute = connectionsPerRoute;
    }

    public HostnameVerifier getX509HostnameVerifier() {
        return x509HostnameVerifier;
    }

    /**
     * The HostnameVerifier that checks the host name in the certificate of the server, after the TLS handshake, instead
     * of the one of the component (DefaultHostnameVerifier by default). NoopHostnameVerifier turns the check off, which
     * is insecure. Not used with hostnameVerificationPolicy BUILTIN.
     */
    public void setX509HostnameVerifier(HostnameVerifier x509HostnameVerifier) {
        this.x509HostnameVerifier = x509HostnameVerifier;
    }

    public HostnameVerificationPolicy getHostnameVerificationPolicy() {
        return hostnameVerificationPolicy;
    }

    /**
     * How the host name in the certificate of the server is verified. CLIENT (the default) uses only
     * x509HostnameVerifier, after the TLS handshake, so a NoopHostnameVerifier turns the check off. BUILTIN uses only
     * the check of the JSSE provider (the JDK), during the handshake, and ignores x509HostnameVerifier. BOTH runs the
     * JSSE check and then x509HostnameVerifier, so a NoopHostnameVerifier cannot turn the check off. BOTH is the safer
     * choice when no custom verifier is needed.
     */
    public void setHostnameVerificationPolicy(HostnameVerificationPolicy hostnameVerificationPolicy) {
        this.hostnameVerificationPolicy = hostnameVerificationPolicy;
    }

    public SSLContextParameters getSslContextParameters() {
        return sslContextParameters;
    }

    /**
     * The SSLContextParameters (key store, trust store, protocols and cipher suites) for the TLS connections of this
     * endpoint, instead of those of the component. With it, the endpoint uses https, also when its URI starts with
     * http. Not applied with a custom clientConnectionManager.
     */
    public void setSslContextParameters(SSLContextParameters sslContextParameters) {
        this.sslContextParameters = sslContextParameters;
    }

    public long getConnectionRequestTimeout() {
        return connectionRequestTimeout;
    }

    /**
     * The time (in millis) to wait for a free connection of the connection pool, when maxTotalConnections or
     * connectionsPerRoute connections are in use; the request then fails with ConnectionRequestTimeoutException. Zero
     * does not wait: the request fails at once when no connection is free.
     */
    public void setConnectionRequestTimeout(long connectionRequestTimeout) {
        this.connectionRequestTimeout = connectionRequestTimeout;
    }

    public long getConnectTimeout() {
        return connectTimeout;
    }

    /**
     * The time (in millis) to wait until a new connection to the server, or to the proxy, is established, including its
     * TLS handshake. Zero means no timeout.
     */
    public void setConnectTimeout(long connectTimeout) {
        this.connectTimeout = connectTimeout;
    }

    public long getSoTimeout() {
        return soTimeout;
    }

    /**
     * The socket timeout (SO_TIMEOUT, in millis) of the connections: the maximum time to wait for data on a read, while
     * waiting for the response and while reading it. Zero means no timeout. When responseTimeout is set, it replaces
     * this timeout while a request runs.
     */
    public void setSoTimeout(long soTimeout) {
        this.soTimeout = soTimeout;
    }

    public long getResponseTimeout() {
        return responseTimeout;
    }

    /**
     * The socket timeout (in millis) while a request runs, instead of soTimeout: the maximum time to wait for data on a
     * read. Zero (the default) means not set, so soTimeout applies.
     */
    public void setResponseTimeout(long responseTimeout) {
        this.responseTimeout = responseTimeout;
    }

    /**
     * The value of the Host header of the request, instead of the host and port of the request URI. preserveHostHeader,
     * when the message has a Host header, takes precedence.
     */
    public void setCustomHostHeader(String customHostHeader) {
        this.customHostHeader = customHostHeader;
    }

    public String getCustomHostHeader() {
        return customHostHeader;
    }

    public boolean isSkipRequestHeaders() {
        return skipRequestHeaders;
    }

    /**
     * Whether to send none of the message headers as HTTP request headers, for an HTTP service that must not receive
     * custom headers. The Content-Type header is still used for the request body.
     */
    public void setSkipRequestHeaders(boolean skipRequestHeaders) {
        this.skipRequestHeaders = skipRequestHeaders;
    }

    public boolean isSkipControlHeaders() {
        return skipControlHeaders;
    }

    /**
     * Whether to ignore the Camel control headers of the message: CamelHttpUri, CamelHttpPath, CamelHttpQuery,
     * CamelHttpRawQuery, CamelRestHttpUri, CamelRestHttpQuery, CamelHttpMethod and CamelHttpProtocolVersion. Such
     * headers, left by a previous HTTP component, would otherwise change the URI or the method of the request.
     */
    public void setSkipControlHeaders(boolean skipControlHeaders) {
        this.skipControlHeaders = skipControlHeaders;
    }

    public boolean isFollowRedirects() {
        return followRedirects;
    }

    /**
     * Whether HttpClient follows redirect responses (3xx with a Location header) to the new location. By default a
     * redirect is not followed: the redirect response is the result, which fails with HttpOperationFailedException
     * (with the redirect location) when throwExceptionOnFailure is enabled.
     */
    public void setFollowRedirects(boolean followRedirects) {
        this.followRedirects = followRedirects;
    }

    public boolean isSkipResponseHeaders() {
        return skipResponseHeaders;
    }

    /**
     * Whether to not map the HTTP response headers to message headers. The CamelHttpResponseCode and
     * CamelHttpResponseText headers are still set.
     */
    public void setSkipResponseHeaders(boolean skipResponseHeaders) {
        this.skipResponseHeaders = skipResponseHeaders;
    }

    public String getUserAgent() {
        return userAgent;
    }

    /**
     * The User-Agent header that HttpClient adds to the requests that do not have one already, for example from a
     * User-Agent message header.
     */
    public void setUserAgent(String userAgent) {
        this.userAgent = userAgent;
    }

    public HttpActivityListener getHttpActivityListener() {
        return httpActivityListener;
    }

    /**
     * A custom HttpActivityListener that is called when a request is sent and when its response is received, for
     * example to log the HTTP traffic. It is not called with a custom httpClient.
     */
    public void setHttpActivityListener(HttpActivityListener httpActivityListener) {
        this.httpActivityListener = httpActivityListener;
    }

    public boolean isLogHttpActivity() {
        return logHttpActivity;
    }

    /**
     * Whether to log each HTTP request and response with a LoggingHttpActivityListener, when no httpActivityListener is
     * set. To choose what is logged, set a LoggingHttpActivityListener of your own as httpActivityListener.
     */
    public void setLogHttpActivity(boolean logHttpActivity) {
        this.logHttpActivity = logHttpActivity;
    }

    public boolean isMultipartUpload() {
        return multipartUpload;
    }

    /**
     * Whether to send the message body as a multipart/form-data request with a single part, named by
     * multipartUploadName, for example to upload a file. The part is text for a String body and binary otherwise. To
     * send several parts, set an HttpEntity built with org.apache.hc.client5.http.entity.mime.MultipartEntityBuilder as
     * the body, which is sent as it is.
     */
    public void setMultipartUpload(boolean multipartUpload) {
        this.multipartUpload = multipartUpload;
    }

    public String getMultipartUploadName() {
        return multipartUploadName;
    }

    /**
     * The name of the part in the multipart/form-data request when multipartUpload is enabled.
     */
    public void setMultipartUploadName(String multipartUploadName) {
        this.multipartUploadName = multipartUploadName;
    }

    public boolean isContentTypeCharsetEnabled() {
        return contentTypeCharsetEnabled;
    }

    /**
     * Whether to add the charset of the CamelCharsetName header or exchange property to the Content-Type of a String
     * message body, when the Content-Type has no charset. The body is encoded with the charset of the Content-Type, or
     * UTF-8. When false, CamelCharsetName is not used.
     */
    public void setContentTypeCharsetEnabled(boolean contentTypeCharsetEnabled) {
        this.contentTypeCharsetEnabled = contentTypeCharsetEnabled;
    }

    @ManagedAttribute(description = "Maximum number of allowed persistent connections")
    public int getClientConnectionsPoolStatsMax() {
        ConnPoolControl<?> pool = null;
        if (clientConnectionManager instanceof ConnPoolControl<?> connPoolControl) {
            pool = connPoolControl;
        }
        if (pool != null) {
            PoolStats stats = pool.getTotalStats();
            if (stats != null) {
                return stats.getMax();
            }
        }
        return -1;
    }

    @ManagedAttribute(description = "Number of available idle persistent connections")
    public int getClientConnectionsPoolStatsAvailable() {
        ConnPoolControl<?> pool = null;
        if (clientConnectionManager instanceof ConnPoolControl<?> connPoolControl) {
            pool = connPoolControl;
        }
        if (pool != null) {
            PoolStats stats = pool.getTotalStats();
            if (stats != null) {
                return stats.getAvailable();
            }
        }
        return -1;
    }

    @ManagedAttribute(description = "Number of persistent connections tracked by the connection manager currently being used to execute requests")
    public int getClientConnectionsPoolStatsLeased() {
        ConnPoolControl<?> pool = null;
        if (clientConnectionManager instanceof ConnPoolControl<?> connPoolControl) {
            pool = connPoolControl;
        }
        if (pool != null) {
            PoolStats stats = pool.getTotalStats();
            if (stats != null) {
                return stats.getLeased();
            }
        }
        return -1;
    }

    @ManagedAttribute(description = "Number of connection requests being blocked awaiting a free connection."
                                    + " This can happen only if there are more worker threads contending for fewer connections.")
    public int getClientConnectionsPoolStatsPending() {
        ConnPoolControl<?> pool = null;
        if (clientConnectionManager instanceof ConnPoolControl<?> connPoolControl) {
            pool = connPoolControl;
        }
        if (pool != null) {
            PoolStats stats = pool.getTotalStats();
            if (stats != null) {
                return stats.getPending();
            }
        }
        return -1;
    }

    public OAuth2CachedTokensKey getOauth2CachedTokensKey() {
        return oauth2CachedTokensKey;
    }

    /**
     * How cached OAuth2 tokens are shared between requests when oauth2CacheTokens is enabled. FULL_URI uses one token
     * per request URI including the query, HOST_AND_PATH one per path, and HOST_ONLY one per scheme, host and port. The
     * token request does not depend on the request URI, so HOST_AND_PATH and HOST_ONLY request fewer tokens.
     */
    public void setOauth2CachedTokensKey(OAuth2CachedTokensKey oauth2CachedTokensKey) {
        this.oauth2CachedTokensKey = oauth2CachedTokensKey;
    }

    public OAuth2CachedTokensKeyResolver getOauth2CachedTokensKeyResolver() {
        return oauth2CachedTokensKeyResolver;
    }

    /**
     * To use a custom strategy to compute the key of cached OAuth2 tokens when oauth2CacheTokens is enabled. When set,
     * oauth2CachedTokensKey is not used.
     */
    public void setOauth2CachedTokensKeyResolver(OAuth2CachedTokensKeyResolver oauth2CachedTokensKeyResolver) {
        this.oauth2CachedTokensKeyResolver = oauth2CachedTokensKeyResolver;
    }

    public String getOauthProfile() {
        return oauthProfile;
    }

    /**
     * The name of a camel-oauth profile to use for outgoing requests. When set, a bearer token is resolved per HTTP
     * request using the named profile (properties under camel.oauth.NAME.*) and injected as an Authorization: Bearer
     * header. Requires camel-oauth on the classpath. The token is only attached to requests directed at the endpoint's
     * own authority; redirects to a different host or port do not receive it.
     */
    public void setOauthProfile(String oauthProfile) {
        this.oauthProfile = oauthProfile;
    }
}
