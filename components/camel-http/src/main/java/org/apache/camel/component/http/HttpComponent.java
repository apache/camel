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

import java.io.IOException;
import java.net.URI;
import java.security.GeneralSecurityException;
import java.util.HashMap;
import java.util.Map;
import java.util.Optional;

import javax.net.ssl.HostnameVerifier;
import javax.net.ssl.SSLContext;

import org.apache.camel.CamelContext;
import org.apache.camel.CamelContextAware;
import org.apache.camel.Endpoint;
import org.apache.camel.Producer;
import org.apache.camel.SSLContextParametersAware;
import org.apache.camel.http.base.HttpHelper;
import org.apache.camel.http.common.HttpBinding;
import org.apache.camel.http.common.HttpCommonComponent;
import org.apache.camel.http.common.HttpConfiguration;
import org.apache.camel.http.common.HttpRestHeaderFilterStrategy;
import org.apache.camel.spi.BeanIntrospection;
import org.apache.camel.spi.HeaderFilterStrategy;
import org.apache.camel.spi.Metadata;
import org.apache.camel.spi.RestConfiguration;
import org.apache.camel.spi.RestProducerFactory;
import org.apache.camel.spi.annotations.Component;
import org.apache.camel.support.CamelContextHelper;
import org.apache.camel.support.EndpointHelper;
import org.apache.camel.support.PluginHelper;
import org.apache.camel.support.PropertyBindingSupport;
import org.apache.camel.support.RestProducerFactoryHelper;
import org.apache.camel.support.http.HttpUtil;
import org.apache.camel.support.jsse.SSLContextParameters;
import org.apache.camel.support.service.ServiceHelper;
import org.apache.camel.util.FileUtil;
import org.apache.camel.util.ObjectHelper;
import org.apache.camel.util.PropertiesHelper;
import org.apache.camel.util.StringHelper;
import org.apache.camel.util.URISupport;
import org.apache.camel.util.UnsafeUriCharactersEncoder;
import org.apache.hc.client5.http.config.ConnectionConfig;
import org.apache.hc.client5.http.config.RequestConfig;
import org.apache.hc.client5.http.cookie.BasicCookieStore;
import org.apache.hc.client5.http.cookie.CookieStore;
import org.apache.hc.client5.http.impl.DefaultRedirectStrategy;
import org.apache.hc.client5.http.impl.classic.HttpClientBuilder;
import org.apache.hc.client5.http.impl.io.PoolingHttpClientConnectionManager;
import org.apache.hc.client5.http.impl.io.PoolingHttpClientConnectionManagerBuilder;
import org.apache.hc.client5.http.io.HttpClientConnectionManager;
import org.apache.hc.client5.http.ssl.ClientTlsStrategyBuilder;
import org.apache.hc.client5.http.ssl.DefaultHostnameVerifier;
import org.apache.hc.client5.http.ssl.HostnameVerificationPolicy;
import org.apache.hc.client5.http.ssl.TlsSocketStrategy;
import org.apache.hc.core5.http.io.SocketConfig;
import org.apache.hc.core5.http.protocol.HttpContext;
import org.apache.hc.core5.pool.PoolConcurrencyPolicy;
import org.apache.hc.core5.ssl.SSLContexts;
import org.apache.hc.core5.util.TimeValue;
import org.apache.hc.core5.util.Timeout;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Defines the HTTP Component
 */
@Metadata(label = "verifiers", enums = "parameters,connectivity")
@Component("http,https")
public class HttpComponent extends HttpCommonComponent implements RestProducerFactory, SSLContextParametersAware {

    private static final Logger LOG = LoggerFactory.getLogger(HttpComponent.class);
    private static final String TARGET_URI_PARAMETER = HttpComponent.class.getName() + ".targetUri";

    @Metadata(label = "advanced",
              description = "The HttpClientConfigurer for the endpoints that have no httpClientConfigurer of their own. It is"
                            + " called with the HttpClientBuilder of the endpoint before the HttpClient is built, for example to"
                            + " configure authentication.")
    protected HttpClientConfigurer httpClientConfigurer;
    @Metadata(label = "advanced",
              description = "A shared HttpClientConnectionManager for all the endpoints of this component, instead of a"
                            + " connection pool per endpoint. The options for the connection pool, the TLS and the sockets"
                            + " (such as maxTotalConnections, connectionsPerRoute, connectionTimeToLive, sslContextParameters,"
                            + " x509HostnameVerifier and soTimeout) are then not applied: configure them on this connection"
                            + " manager. The component closes it when it stops.")
    protected HttpClientConnectionManager clientConnectionManager;
    @Metadata(label = "advanced",
              description = "A custom HttpContext for the endpoints that have no httpContext of their own. Each request runs"
                            + " in a new context that has this one as parent: HttpClient reads attributes from it (such as an"
                            + " AuthCache, a CookieStore or a user token), but the attributes set during a request are not kept"
                            + " in it.")
    protected HttpContext httpContext;
    @Metadata(label = "security",
              description = "The SSLContextParameters (key store, trust store, protocols and cipher suites) for the TLS"
                            + " connections of the endpoints that have no sslContextParameters of their own. An endpoint that"
                            + " has SSLContextParameters uses https, also when its URI starts with http.")
    protected SSLContextParameters sslContextParameters;
    @Metadata(label = "security",
              description = "The HostnameVerifier that checks the host name in the certificate of the server, after the TLS"
                            + " handshake: DefaultHostnameVerifier (the default) or a custom one. NoopHostnameVerifier turns the"
                            + " check off, which is insecure. Not used with hostnameVerificationPolicy BUILTIN.")
    protected HostnameVerifier x509HostnameVerifier = new DefaultHostnameVerifier();
    @Metadata(label = "security", defaultValue = "CLIENT", enums = "CLIENT,BUILTIN,BOTH",
              description = "How the host name in the certificate of the server is verified. CLIENT (the default) uses only"
                            + " x509HostnameVerifier, after the TLS handshake, so a NoopHostnameVerifier turns the check off."
                            + " BUILTIN uses only the check of the JSSE provider (the JDK), during the handshake, and ignores"
                            + " x509HostnameVerifier. BOTH runs the JSSE check and then x509HostnameVerifier, so a"
                            + " NoopHostnameVerifier cannot turn the check off. BOTH is the safer choice when no custom verifier"
                            + " is needed.")
    protected HostnameVerificationPolicy hostnameVerificationPolicy = HostnameVerificationPolicy.CLIENT;
    @Metadata(label = "advanced", defaultValue = "false",
              description = "Whether HttpClient takes its defaults from the JVM system properties: the proxy (http.proxyHost,"
                            + " https.proxyHost and http.nonProxyHosts, through the default ProxySelector), the User-Agent"
                            + " (http.agent), connection reuse (http.keepAlive), the credentials of the default"
                            + " java.net.Authenticator and, without sslContextParameters, the key store and trust store of the"
                            + " TLS connections (javax.net.ssl.*).")
    private boolean useSystemProperties;
    @Metadata(label = "producer,advanced",
              description = "A custom CookieStore for the endpoints that have no cookieStore of their own, instead of a"
                            + " BasicCookieStore (in memory) per endpoint. An endpoint with bridgeEndpoint, a cookieHandler,"
                            + " or an oauthProfile that acts on behalf of the caller of the exchange (a camel-oauth token"
                            + " exchange profile) keeps no cookies and does not use it.")
    protected CookieStore cookieStore;

    // timeout
    @Metadata(label = "timeout", defaultValue = "" + 3 * 60 * 1000,
              description = "The time (in millis) to wait for a free connection of the connection pool, when"
                            + " maxTotalConnections or connectionsPerRoute connections are in use; the request then fails with"
                            + " ConnectionRequestTimeoutException. Zero does not wait: the request fails at once when no"
                            + " connection is free. It can be set on the endpoint too.")
    protected long connectionRequestTimeout = 3 * 60 * 1000L;
    @Metadata(label = "timeout", defaultValue = "" + 3 * 60 * 1000,
              description = "The time (in millis) to wait until a new connection to the server, or to the proxy, is"
                            + " established, including its TLS handshake. Zero means no timeout. It can be set on the endpoint"
                            + " too.")
    protected long connectTimeout = 3 * 60 * 1000L;
    @Metadata(label = "timeout", defaultValue = "" + 3 * 60 * 1000,
              description = "The socket timeout (SO_TIMEOUT, in millis) of the connections: the maximum time to wait for"
                            + " data on a read, while waiting for the response and while reading it. Zero means no timeout. When"
                            + " responseTimeout is set, it replaces this timeout while a request runs. It can be set on the"
                            + " endpoint too.")
    protected long soTimeout = 3 * 60 * 1000L;
    @Metadata(label = "timeout",
              description = "The socket timeout (in millis) while a request runs, instead of soTimeout: the maximum time to"
                            + " wait for data on a read. Zero (the default) means not set, so soTimeout applies. It can be set"
                            + " on the endpoint too.")
    protected long responseTimeout;

    // proxy
    @Metadata(label = "producer,proxy",
              description = "The host name of the HTTP proxy server. A proxy is used only when both proxyHost and proxyPort"
                            + " are set.")
    protected String proxyHost;
    @Metadata(label = "producer,proxy", description = "The port of the HTTP proxy server.")
    protected Integer proxyPort;
    @Metadata(label = "producer,proxy", description = "Comma-separated list of hosts that should bypass the proxy. "
                                                      + "Supports wildcards, e.g., localhost,*.example.com,192.168.*.")
    protected String nonProxyHosts;
    @Metadata(label = "producer,proxy", enums = "http,https", defaultValue = "http",
              description = "Proxy server connection protocol scheme. Defaults to http regardless of the target endpoint scheme,"
                            + " because most corporate HTTP proxies expect a plain HTTP connection on their listener port.")
    protected String proxyAuthScheme;
    @Metadata(label = "producer,proxy", enums = "Basic,Digest,NTLM",
              description = "The authentication method for the proxy server: Basic, Digest or NTLM (NTLM is deprecated)."
                            + " camel-http does not use this option: HttpClient uses the method that the proxy asks for in its"
                            + " 407 response, with NTLM credentials (NTCredentials) when proxyAuthDomain is set.")
    protected String proxyAuthMethod;
    @Metadata(label = "producer,proxy", security = "secret",
              description = "The username for authentication with the proxy server, used together with proxyAuthPassword.")
    protected String proxyAuthUsername;
    @Metadata(label = "producer,proxy", security = "secret",
              description = "The password for authentication with the proxy server, used together with proxyAuthUsername.")
    protected String proxyAuthPassword;
    @Deprecated
    @Metadata(label = "producer,proxy",
              description = "Deprecated: use proxyHost. The host name of the HTTP proxy server; when set, it takes precedence"
                            + " over proxyHost.")
    protected String proxyAuthHost;
    @Deprecated
    @Metadata(label = "producer,proxy",
              description = "Deprecated: use proxyPort. The port of the HTTP proxy server; when set, it takes precedence over"
                            + " proxyPort.")
    protected Integer proxyAuthPort;
    @Deprecated
    @Metadata(label = "producer,proxy",
              description = "The domain for NTLM authentication with the proxy server (NTLM is deprecated). When set, the"
                            + " proxy credentials are NTLM credentials (NTCredentials).")
    protected String proxyAuthDomain;
    @Deprecated
    @Metadata(label = "producer,proxy",
              description = "The workstation name for NTLM authentication with the proxy server, used together with"
                            + " proxyAuthDomain (NTLM is deprecated).")
    protected String proxyAuthNtHost;

    // options to the default created http connection manager
    @Metadata(label = "advanced", defaultValue = "200",
              description = "The maximum number of connections in the connection pool of an endpoint (each endpoint has its"
                            + " own pool, unless clientConnectionManager is set). A request that finds no free connection waits"
                            + " up to connectionRequestTimeout.")
    protected int maxTotalConnections = 200;
    @Metadata(label = "advanced", defaultValue = "20",
              description = "The maximum number of connections to the same route (the scheme, host and port of the target,"
                            + " and the proxy) in the connection pool of an endpoint.")
    protected int connectionsPerRoute = 20;
    // It's MILLISECONDS, the default value is always keepAlive
    @Metadata(label = "advanced",
              description = "The maximum lifetime (in millis) of a pooled connection, counted from when it was opened, whether"
                            + " busy or idle: an older connection is closed instead of being reused. A negative value (the"
                            + " default) means no limit, and zero means that a connection is never reused.")
    protected long connectionTimeToLive = -1;
    @Metadata(label = "advanced",
              description = "The maximum time (in millis) a pooled connection can stay idle and still be reused."
                            + " A connection idle for longer is closed when it would be reused, and the request opens a new one,"
                            + " whatever Keep-Alive timeout the server announced. Set it below the idle timeout of a NAT, firewall"
                            + " or load balancer that drops idle connections silently: the next request on such a connection"
                            + " would otherwise wait for the read timeout and fail."
                            + " Zero (the default) or a negative value means no limit.")
    protected long connectionIdleTimeout;
    @Metadata(label = "advanced", defaultValue = "2000",
              description = "The time (in millis) a pooled connection must have been idle before it is checked, prior to its"
                            + " reuse, for having been closed by the server. A request sent on a connection that the server closed"
                            + " fails with NoHttpResponseException, and HttpClient retries it only for idempotent methods."
                            + " Zero checks the connection before each reuse, at the cost of a read of up to 1 millisecond per"
                            + " request; a negative value disables the check. The check cannot see a connection that a NAT or"
                            + " firewall dropped silently: use connectionIdleTimeout for that.")
    protected long validateAfterInactivity = 2000;
    @Metadata(label = "security", defaultValue = "false",
              description = "Whether the https endpoints that have no sslContextParameters (and whose component has none)"
                            + " use the global SSLContextParameters of the CamelContext.")
    protected boolean useGlobalSslContextParameters;
    @Metadata(label = "producer,advanced", defaultValue = "8192",
              description = "The maximum size in bytes, by its Content-Length, of a response body that is read into a byte"
                            + " array. A larger body, or one without Content-Length, is read into a stream cache. Zero or a"
                            + " negative value always uses the stream cache. With disableStreamCache, the body is always the"
                            + " response stream.")
    protected int responsePayloadStreamingThreshold = 8192;
    @Metadata(label = "advanced",
              description = "Whether to disable the redirect handling of HttpClient, so that redirects are never followed,"
                            + " even with followRedirects enabled. Without followRedirects, redirects are not followed anyway.")
    protected boolean redirectHandlingDisabled;
    @Metadata(label = "advanced",
              description = "Whether to disable the automatic retries of HttpClient. By default HttpClient retries a request"
                            + " once: after some I/O errors (such as NoHttpResponseException, but not a timeout) when the method"
                            + " is idempotent, and after a 429 (Too Many Requests) or 503 (Service Unavailable) response, waiting"
                            + " as long as its Retry-After header asks (1 second without it). A long Retry-After can make the"
                            + " request appear to hang.")
    protected boolean automaticRetriesDisabled;
    @Metadata(label = "advanced",
              description = "Whether to disable the content compression of HttpClient: it then sends no Accept-Encoding"
                            + " header and does not decompress the response body. The producer still decompresses a gzip body,"
                            + " unless bridgeEndpoint is enabled.")
    protected boolean contentCompressionDisabled;
    @Metadata(label = "advanced",
              description = "Whether to disable the cookie management of HttpClient: it then neither keeps the cookies of"
                            + " the responses nor sends the cookies of the cookie store, and clearExpiredCookies does nothing."
                            + " A Cookie message header is still sent.")
    protected boolean cookieManagementDisabled;
    @Metadata(label = "advanced",
              description = "Whether to disable the authentication cache of HttpClient. After a successful authentication,"
                            + " the cache lets the next requests to the same host send the credentials without waiting for a"
                            + " 401 challenge. The cache is kept in the HTTP context of the request, which camel-http creates"
                            + " for each message, so it lasts for one message (its retries and redirects), unless the"
                            + " httpContext option holds an AuthCache.")
    protected boolean authCachingDisabled;
    @Metadata(label = "advanced",
              description = "Whether to disable the connection state tracking of HttpClient. By default a pooled connection"
                            + " that carries a user identity (the principal of an NTLM authentication or of a TLS client"
                            + " certificate) is reused only by a request with the same identity. camel-http starts each message"
                            + " with a new HTTP context, which has no identity, so such connections are not reused unless this"
                            + " option is enabled.")
    protected boolean connectionStateDisabled;
    @Metadata(label = "advanced",
              description = "Whether HttpClient sends no default User-Agent header (Apache-HttpClient and its version) when"
                            + " the userAgent option is not set.")
    protected boolean defaultUserAgentDisabled;
    @Metadata(label = "producer",
              description = "Whether to ignore the Camel control headers of the message: CamelHttpUri, CamelHttpPath,"
                            + " CamelHttpQuery, CamelHttpRawQuery, CamelRestHttpUri, CamelRestHttpQuery, CamelHttpMethod and"
                            + " CamelHttpProtocolVersion. Such headers, left by a previous HTTP component, would otherwise"
                            + " change the URI or the method of the request.")
    private boolean skipControlHeaders;
    @Metadata(label = "producer",
              description = "Whether to send none of the message headers as HTTP request headers, for an HTTP service that"
                            + " must not receive custom headers. The Content-Type header is still used for the request body.")
    protected boolean skipRequestHeaders;
    @Metadata(label = "producer",
              description = "Whether to not map the HTTP response headers to message headers. The CamelHttpResponseCode and"
                            + " CamelHttpResponseText headers are still set.")
    protected boolean skipResponseHeaders;
    @Metadata(label = "producer,advanced",
              defaultValue = "true",
              description = "Whether to copy the headers of the request message to the response message, except the HTTP"
                            + " protocol headers such as Content-Type and Content-Length; a header of the HTTP response with the"
                            + " same name wins. When false, the response message has only the headers of the HTTP response.")
    protected boolean copyHeaders = true;
    @Metadata(label = "producer,advanced", defaultValue = "false",
              description = "Whether HttpClient follows redirect responses (3xx with a Location header) to the new location."
                            + " By default a redirect is not followed: the redirect response is the result, which fails with"
                            + " HttpOperationFailedException (with the redirect location) when throwExceptionOnFailure is"
                            + " enabled.")
    protected boolean followRedirects;
    @Metadata(label = "producer,advanced",
              description = "The User-Agent header that HttpClient adds to the requests that do not have one already, for"
                            + " example from a User-Agent message header.")
    protected String userAgent;
    @Metadata(label = "producer,advanced", autowired = true,
              description = "A custom HttpActivityListener for the endpoints that have no httpActivityListener of their own."
                            + " It is called when a request is sent and when its response is received, for example to log the"
                            + " HTTP traffic.")
    protected HttpActivityListener httpActivityListener;
    @Metadata(label = "producer",
              description = "Whether to log each HTTP request and response with a LoggingHttpActivityListener, when no"
                            + " httpActivityListener is set. To choose what is logged, set a LoggingHttpActivityListener of your"
                            + " own as httpActivityListener.")
    protected boolean logHttpActivity;
    @Metadata(label = "producer,advanced", defaultValue = "true",
              description = "Whether to add the charset of the CamelCharsetName header or exchange property to the"
                            + " Content-Type of a String message body, when the Content-Type has no charset. The body is encoded"
                            + " with the charset of the Content-Type, or UTF-8. When false, CamelCharsetName is not used.")
    protected boolean contentTypeCharsetEnabled = true;

    public HttpComponent() {
    }

    /**
     * Creates the HttpClientConfigurer based on the given parameters
     *
     * @param  parameters the map of parameters
     * @param  secure     whether the endpoint is secure (e.g., https)
     * @return            the configurer
     * @throws Exception  is thrown if error creating configurer
     */
    protected HttpClientConfigurer createHttpClientConfigurer(Map<String, Object> parameters, boolean secure) throws Exception {
        URI targetUri = (URI) parameters.remove(TARGET_URI_PARAMETER);
        return createHttpClientConfigurer(parameters, secure, targetUri);
    }

    private HttpClientConfigurer createHttpClientConfigurer(Map<String, Object> parameters, boolean secure, URI targetUri)
            throws Exception {
        // prefer to use endpoint configured over component configured
        HttpClientConfigurer configurer
                = resolveAndRemoveReferenceParameter(parameters, "httpClientConfigurer", HttpClientConfigurer.class);
        if (configurer == null) {
            // fallback to component configured
            configurer = getHttpClientConfigurer();
        }
        HttpCredentialsHelper credentialsProvider = new HttpCredentialsHelper();
        configurer = configureBasicAuthentication(parameters, configurer, credentialsProvider, targetUri);
        configurer = configureHttpProxy(parameters, configurer, credentialsProvider);
        configurer = configureOAuth2Authentication(parameters, configurer, targetUri);

        return configurer;
    }

    private HttpClientConfigurer configureOAuth2Authentication(
            Map<String, Object> parameters, HttpClientConfigurer configurer, URI targetUri) {

        String clientId = getParameter(parameters, "oauth2ClientId", String.class);
        String clientSecret = getParameter(parameters, "oauth2ClientSecret", String.class);
        String tokenEndpoint = getParameter(parameters, "oauth2TokenEndpoint", String.class);
        String scope = getParameter(parameters, "oauth2Scope", String.class);
        String resourceIndicator = getParameter(parameters, "oauth2ResourceIndicator", String.class);
        HttpConfiguration configDefaults = new HttpConfiguration();
        boolean cacheTokens = getParameter(
                parameters,
                "oauth2CacheTokens",
                boolean.class,
                configDefaults.isOauth2CacheTokens());
        long cachedTokensDefaultExpirySeconds = getParameter(
                parameters,
                "oauth2CachedTokensDefaultExpirySeconds",
                long.class,
                configDefaults.getOauth2CachedTokensDefaultExpirySeconds());
        long cachedTokensExpirationMarginSeconds = getParameter(
                parameters,
                "oauth2CachedTokensExpirationMarginSeconds",
                long.class,
                configDefaults.getOauth2CachedTokensExpirationMarginSeconds());
        boolean useBodyAuthentication = getParameter(
                parameters,
                "oauth2BodyAuthentication",
                boolean.class,
                configDefaults.isOauth2BodyAuthentication());
        // not removed from the parameters, so the endpoint gets the option too
        OAuth2CachedTokensKeyResolver cachedTokensKeyResolver = null;
        Object resolver = parameters.get("oauth2CachedTokensKeyResolver");
        if (resolver instanceof OAuth2CachedTokensKeyResolver r) {
            cachedTokensKeyResolver = r;
        } else if (resolver != null) {
            cachedTokensKeyResolver = EndpointHelper.resolveReferenceParameter(
                    getCamelContext(), resolver.toString(), OAuth2CachedTokensKeyResolver.class);
            // bind the same instance on the endpoint rather than resolving the reference again
            parameters.put("oauth2CachedTokensKeyResolver", cachedTokensKeyResolver);
        }
        if (cachedTokensKeyResolver == null) {
            cachedTokensKeyResolver = getParameter(
                    parameters,
                    "oauth2CachedTokensKey",
                    OAuth2CachedTokensKey.class,
                    OAuth2CachedTokensKey.HOST_ONLY);
        }
        if (clientId != null && clientSecret != null && tokenEndpoint != null) {
            return CompositeHttpConfigurer.combineConfigurers(configurer,
                    new OAuth2ClientConfigurer(
                            clientId,
                            clientSecret,
                            tokenEndpoint,
                            resourceIndicator,
                            scope,
                            cacheTokens,
                            cachedTokensDefaultExpirySeconds,
                            cachedTokensExpirationMarginSeconds,
                            useBodyAuthentication,
                            targetUri,
                            cachedTokensKeyResolver));
        }
        return configurer;
    }

    private HttpClientConfigurer configureBasicAuthentication(
            Map<String, Object> parameters, HttpClientConfigurer configurer,
            HttpCredentialsHelper credentialsProvider, URI targetUri) {
        // not removed from the parameters, so the endpoint gets the options too
        String authMethod = getParameter(parameters, "authMethod", String.class);
        String authUsername = getParameter(parameters, "authUsername", String.class);
        String authPassword = getParameter(parameters, "authPassword", String.class);
        String authBearerToken = getParameter(parameters, "authBearerToken", String.class);
        String authHost = getParameter(parameters, "authHost", String.class);

        if ("bearer".equalsIgnoreCase(authMethod) && authBearerToken != null) {
            return CompositeHttpConfigurer.combineConfigurers(configurer,
                    new DefaultAuthenticationHttpClientConfigurer(
                            null, null, null, authScopeScheme(authHost, targetUri),
                            authScopeHost(authHost, targetUri), authScopePort(authHost, targetUri), authBearerToken,
                            false, credentialsProvider));
        } else if (authUsername != null && authPassword != null) {
            String authDomain = getParameter(parameters, "authDomain", String.class);

            return CompositeHttpConfigurer.combineConfigurers(configurer,
                    new DefaultAuthenticationHttpClientConfigurer(
                            authUsername, authPassword, authDomain, authScopeScheme(authHost, targetUri),
                            authScopeHost(authHost, targetUri), authScopePort(authHost, targetUri), null,
                            "ntlm".equalsIgnoreCase(authMethod), credentialsProvider));
        } else if (this.httpConfiguration != null) {
            String method = this.httpConfiguration.getAuthMethod();
            if ("basic".equalsIgnoreCase(method) || "bearer".equalsIgnoreCase(method) || "ntlm".equalsIgnoreCase(method)) {
                return CompositeHttpConfigurer.combineConfigurers(configurer,
                        new DefaultAuthenticationHttpClientConfigurer(
                                this.httpConfiguration.getAuthUsername(),
                                this.httpConfiguration.getAuthPassword(), this.httpConfiguration.getAuthDomain(),
                                authScopeScheme(this.httpConfiguration.getAuthHost(), targetUri),
                                authScopeHost(this.httpConfiguration.getAuthHost(), targetUri),
                                authScopePort(this.httpConfiguration.getAuthHost(), targetUri),
                                this.httpConfiguration.getAuthBearerToken(),
                                "ntlm".equalsIgnoreCase(method), credentialsProvider));
            }
        }

        return configurer;
    }

    /**
     * The host the credentials are scoped to.
     * <p>
     * {@code authHost} is optional and is unset in the common basic-auth configuration, which made the scope
     * {@code new AuthScope(null, -1)} - matching any host, any port, any scheme. HttpClient then offers the credentials
     * to whichever host issues a 401 challenge, so with {@code followRedirects=true} a redirect chosen by the remote
     * server could collect them. Fall back to the authority the endpoint actually addresses.
     */
    private static String authScopeHost(String authHost, URI targetUri) {
        if (authHost != null) {
            return authHost;
        }
        return targetUri != null ? targetUri.getHost() : null;
    }

    private static String authScopeScheme(String authHost, URI targetUri) {
        return authHost == null && targetUri != null ? targetUri.getScheme() : null;
    }

    private static Integer authScopePort(String authHost, URI targetUri) {
        if (authHost != null || targetUri == null) {
            return null;
        }
        if (targetUri.getPort() >= 0) {
            return targetUri.getPort();
        }
        return "https".equalsIgnoreCase(targetUri.getScheme()) ? 443 : 80;
    }

    private HttpClientConfigurer configureHttpProxy(
            Map<String, Object> parameters, HttpClientConfigurer configurer,
            HttpCredentialsHelper credentialsProvider) {

        String nonProxyhosts = getParameter(parameters, "nonProxyHosts", String.class, getNonProxyHosts());
        String proxyAuthScheme = getParameter(parameters, "proxyAuthScheme", String.class, getProxyAuthScheme());
        if (proxyAuthScheme == null) {
            // proxy connection itself uses http by default regardless of the target endpoint scheme
            proxyAuthScheme = "http";
        }
        // these are old names and are deprecated
        String proxyAuthHost = getParameter(parameters, "proxyAuthHost", String.class, getProxyAuthHost());
        Integer proxyAuthPort = getParameter(parameters, "proxyAuthPort", Integer.class, getProxyAuthPort());
        if (proxyAuthHost == null) {
            proxyAuthHost = getParameter(parameters, "proxyHost", String.class, getProxyHost());
        }
        if (proxyAuthPort == null) {
            proxyAuthPort = getParameter(parameters, "proxyPort", Integer.class, getProxyPort());
        }

        if (proxyAuthHost != null && proxyAuthPort != null) {
            String proxyAuthUsername = getParameter(parameters, "proxyAuthUsername", String.class, getProxyAuthUsername());
            String proxyAuthPassword = getParameter(parameters, "proxyAuthPassword", String.class, getProxyAuthPassword());
            String proxyAuthDomain = getParameter(parameters, "proxyAuthDomain", String.class, getProxyAuthDomain());
            String proxyAuthNtHost = getParameter(parameters, "proxyAuthNtHost", String.class, getProxyAuthNtHost());

            LOG.debug("Configuring HTTP client to use HTTP proxy {}:{}", proxyAuthHost, proxyAuthPort);

            if (proxyAuthUsername != null && proxyAuthPassword != null) {
                return CompositeHttpConfigurer.combineConfigurers(
                        configurer,
                        new ProxyHttpClientConfigurer(
                                proxyAuthHost, proxyAuthPort, proxyAuthScheme, proxyAuthUsername, proxyAuthPassword,
                                proxyAuthDomain, proxyAuthNtHost, credentialsProvider, nonProxyhosts));
            } else {
                return CompositeHttpConfigurer.combineConfigurers(configurer,
                        new ProxyHttpClientConfigurer(proxyAuthHost, proxyAuthPort, proxyAuthScheme, nonProxyhosts));
            }
        }

        return configurer;
    }

    @Override
    protected Endpoint createEndpoint(String uri, String remaining, Map<String, Object> parameters) throws Exception {
        Map<String, Object> httpClientParameters = new HashMap<>(parameters);
        final Map<String, Object> httpClientOptions = new HashMap<>();

        // timeout values can be configured on both component and endpoint level, where endpoint takes priority
        Timeout valConnectionRequestTimeout
                = getAndRemoveParameter(parameters, "connectionRequestTimeout", Timeout.class,
                        Timeout.ofMilliseconds(connectionRequestTimeout));
        if (!Timeout.ofMinutes(3).equals(valConnectionRequestTimeout)) {
            httpClientOptions.put("connectionRequestTimeout", valConnectionRequestTimeout);
        }
        Timeout valResponseTimeout
                = getAndRemoveParameter(parameters, "responseTimeout", Timeout.class, Timeout.ofMilliseconds(responseTimeout));
        if (!Timeout.ofMilliseconds(0).equals(valResponseTimeout)) {
            httpClientOptions.put("responseTimeout", valResponseTimeout);
        }
        Timeout valConnectTimeout
                = getAndRemoveParameter(parameters, "connectTimeout", Timeout.class, Timeout.ofMilliseconds(connectTimeout));
        if (!Timeout.ofMinutes(3).equals(valConnectTimeout)) {
            httpClientOptions.put("connectTimeout", valConnectTimeout);
        }
        final Map<String, Object> httpConnectionOptions = new HashMap<>();
        Timeout valSoTimeout = getAndRemoveParameter(parameters, "soTimeout", Timeout.class, Timeout.ofMilliseconds(soTimeout));
        if (!Timeout.ofMinutes(3).equals(valSoTimeout)) {
            httpConnectionOptions.put("soTimeout", valSoTimeout);
        }

        HttpBinding httpBinding = resolveAndRemoveReferenceParameter(parameters, "httpBinding", HttpBinding.class);
        HttpContext httpContext = resolveAndRemoveReferenceParameter(parameters, "httpContext", HttpContext.class);

        SSLContextParameters sslContextParameters
                = resolveAndRemoveReferenceParameter(parameters, "sslContextParameters", SSLContextParameters.class);
        if (sslContextParameters == null) {
            sslContextParameters = getSslContextParameters();
        }
        if (sslContextParameters == null) {
            // only secure (https) should use global SSL
            boolean secure = HttpHelper.isSecureConnection(uri);
            if (secure) {
                sslContextParameters = retrieveGlobalSslContextParameters();
            }
        }

        String httpMethodRestrict = getAndRemoveParameter(parameters, "httpMethodRestrict", String.class);
        boolean muteException = getAndRemoveParameter(parameters, "muteException", boolean.class, isMuteException());

        HeaderFilterStrategy headerFilterStrategy
                = resolveAndRemoveReferenceParameter(parameters, "headerFilterStrategy", HeaderFilterStrategy.class);

        // the actual protocol if present in the remainder part should take precedence
        String secureProtocol = uri;
        if (remaining.startsWith("http:") || remaining.startsWith("https:")) {
            secureProtocol = remaining;
        }
        boolean secure = HttpHelper.isSecureConnection(secureProtocol) || sslContextParameters != null;

        // the remaining part should be without protocol as that was how this component was originally created
        remaining = org.apache.camel.component.http.HttpUtil.removeHttpOrHttpsProtocol(remaining);

        // need to set the scheme on address uri depending on if it's secure or not
        String addressUri = (secure ? "https://" : "http://") + remaining;

        addressUri = UnsafeUriCharactersEncoder.encodeHttpURI(addressUri);
        URI uriHttpUriAddress = new URI(addressUri);

        // the endpoint uri should use the component name as the scheme, so we need to re-create it once more
        String scheme = StringHelper.before(uri, "://");

        // uri part should be without protocol as that was how this component was originally created
        uri = org.apache.camel.component.http.HttpUtil.removeHttpOrHttpsProtocol(uri);

        // Keep dispatching through the existing protected method so subclasses overriding it continue to be invoked.
        HttpClientConfigurer configurer;
        parameters.put(TARGET_URI_PARAMETER, uriHttpUriAddress);
        try {
            configurer = createHttpClientConfigurer(parameters, secure);
        } finally {
            parameters.remove(TARGET_URI_PARAMETER);
        }
        URI endpointUri = URISupport.createRemainingURI(uriHttpUriAddress, httpClientParameters);

        endpointUri = URISupport.createRemainingURI(
                new URI(
                        scheme,
                        endpointUri.getUserInfo(),
                        endpointUri.getHost(),
                        endpointUri.getPort(),
                        endpointUri.getPath(),
                        endpointUri.getQuery(),
                        endpointUri.getFragment()),
                httpClientParameters);

        // create the endpoint and set the http uri to be null
        String endpointUriString = endpointUri.toString();

        LOG.debug("Creating endpoint uri {}", endpointUriString);
        final HttpClientConnectionManager localConnectionManager
                = createConnectionManager(parameters, sslContextParameters, httpConnectionOptions);
        final HttpClientBuilder clientBuilder = createHttpClientBuilder(uri, parameters, httpClientOptions);
        HttpEndpoint endpoint = new HttpEndpoint(endpointUriString, this, clientBuilder, localConnectionManager, configurer);
        endpoint.setResponseTimeout(valResponseTimeout.toMilliseconds());
        endpoint.setSoTimeout(valSoTimeout.toMilliseconds());
        endpoint.setConnectTimeout(valConnectTimeout.toMilliseconds());
        endpoint.setConnectionRequestTimeout(valConnectionRequestTimeout.toMilliseconds());
        endpoint.setCopyHeaders(copyHeaders);
        endpoint.setSkipControlHeaders(skipControlHeaders);
        endpoint.setSkipRequestHeaders(skipRequestHeaders);
        endpoint.setSkipResponseHeaders(skipResponseHeaders);
        endpoint.setUserAgent(userAgent);
        endpoint.setMuteException(muteException);
        endpoint.setHttpActivityListener(httpActivityListener);
        endpoint.setLogHttpActivity(logHttpActivity);
        endpoint.setContentTypeCharsetEnabled(contentTypeCharsetEnabled);
        endpoint.setUseSystemProperties(this.useSystemProperties);

        // configure the endpoint with the common configuration from the component
        if (getHttpConfiguration() != null) {
            Map<String, Object> properties = new HashMap<>();
            BeanIntrospection beanIntrospection = PluginHelper.getBeanIntrospection(getCamelContext());
            beanIntrospection.getProperties(getHttpConfiguration(), properties, null);
            setProperties(endpoint, properties);
        }

        // configure the endpoint
        setProperties(endpoint, parameters);

        // we cannot change the port of an URI, we must create a new one with an explicit port value
        URI httpUri = URISupport.createRemainingURI(
                new URI(
                        uriHttpUriAddress.getScheme(),
                        uriHttpUriAddress.getUserInfo(),
                        uriHttpUriAddress.getHost(),
                        uriHttpUriAddress.getPort(),
                        uriHttpUriAddress.getPath(),
                        uriHttpUriAddress.getQuery(),
                        uriHttpUriAddress.getFragment()),
                parameters);

        endpoint.setHttpUri(httpUri);

        if (headerFilterStrategy != null) {
            endpoint.setHeaderFilterStrategy(headerFilterStrategy);
        } else {
            setEndpointHeaderFilterStrategy(endpoint);
        }
        endpoint.setHttpBinding(getHttpBinding());
        if (httpBinding != null) {
            endpoint.setHttpBinding(httpBinding);
        }
        if (httpMethodRestrict != null) {
            endpoint.setHttpMethodRestrict(httpMethodRestrict);
        }
        endpoint.setHttpContext(getHttpContext());
        if (httpContext != null) {
            endpoint.setHttpContext(httpContext);
        }
        if (endpoint.getCookieStore() == null) {
            CookieStore componentCookieStore = getCookieStore();
            endpoint.setCookieStore(componentCookieStore != null ? componentCookieStore : new BasicCookieStore());
        }
        endpoint.setHttpClientOptions(httpClientOptions);
        endpoint.setHttpConnectionOptions(httpConnectionOptions);
        return endpoint;
    }

    protected HttpClientConnectionManager createConnectionManager(
            final Map<String, Object> parameters,
            final SSLContextParameters sslContextParameters, Map<String, Object> httpConnectionOptions)
            throws GeneralSecurityException, IOException {
        if (clientConnectionManager != null) {
            return clientConnectionManager;
        }

        final HostnameVerifier resolvedHostnameVerifier
                = resolveAndRemoveReferenceParameter(parameters, "x509HostnameVerifier", HostnameVerifier.class);
        final HostnameVerifier hostnameVerifier = Optional.ofNullable(resolvedHostnameVerifier).orElse(x509HostnameVerifier);
        final HostnameVerificationPolicy resolvedPolicy
                = getAndRemoveParameter(parameters, "hostnameVerificationPolicy", HostnameVerificationPolicy.class,
                        hostnameVerificationPolicy);

        // need to check the parameters of maxTotalConnections and connectionsPerRoute
        final int maxTotalConnections = getAndRemoveParameter(parameters, "maxTotalConnections", int.class, 0);
        final int connectionsPerRoute = getAndRemoveParameter(parameters, "connectionsPerRoute", int.class, 0);
        // do not remove as we set this later again
        final boolean sysProp = getParameter(parameters, "useSystemProperties", boolean.class, useSystemProperties);
        final TlsSocketStrategy tlsStrategy
                = createTlsStrategy(hostnameVerifier, resolvedPolicy, sslContextParameters, sysProp);

        // allow the builder pattern
        httpConnectionOptions.putAll(PropertiesHelper.extractProperties(parameters, "httpConnection."));
        SocketConfig.Builder socketConfigBuilder = SocketConfig.custom();
        PropertyBindingSupport.bindProperties(getCamelContext(), socketConfigBuilder, httpConnectionOptions);

        return createConnectionManager(tlsStrategy, maxTotalConnections, connectionsPerRoute, socketConfigBuilder.build());
    }

    protected HttpClientBuilder createHttpClientBuilder(
            final String uri, final Map<String, Object> parameters,
            final Map<String, Object> httpClientOptions) {
        // http client can be configured from URI options
        HttpClientBuilder clientBuilder = HttpClientBuilder.create();
        // allow the builder pattern
        httpClientOptions.putAll(PropertiesHelper.extractProperties(parameters, "httpClient."));
        PropertyBindingSupport.bindProperties(getCamelContext(), clientBuilder, httpClientOptions);
        // set the Request configure this way and allow the builder pattern
        RequestConfig.Builder requestConfigBuilder = RequestConfig.custom();
        PropertyBindingSupport.bindProperties(getCamelContext(), requestConfigBuilder, httpClientOptions);
        clientBuilder.setDefaultRequestConfig(requestConfigBuilder.build());

        // validate that we could resolve all httpClient. parameters as this component is lenient
        validateParameters(uri, httpClientOptions, null);

        // endpoint parameter can override component level
        boolean fr = getParameter(parameters, "followRedirects", Boolean.class, followRedirects);

        if (redirectHandlingDisabled || !fr) {
            clientBuilder.disableRedirectHandling();
        }
        if (automaticRetriesDisabled) {
            clientBuilder.disableAutomaticRetries();
        }
        if (contentCompressionDisabled) {
            clientBuilder.disableContentCompression();
        }
        if (cookieManagementDisabled) {
            clientBuilder.disableCookieManagement();
        }
        if (authCachingDisabled) {
            clientBuilder.disableAuthCaching();
        }
        if (connectionStateDisabled) {
            clientBuilder.disableConnectionState();
        }
        if (defaultUserAgentDisabled) {
            clientBuilder.disableDefaultUserAgent();
        }
        if (fr) {
            clientBuilder.setRedirectStrategy(DefaultRedirectStrategy.INSTANCE);
        }

        return clientBuilder;
    }

    protected TlsSocketStrategy createTlsStrategy(
            HostnameVerifier x509HostnameVerifier, HostnameVerificationPolicy hostnameVerificationPolicy,
            SSLContextParameters sslContextParams, boolean useSystemProperties)
            throws GeneralSecurityException, IOException {
        SSLContext sslContext = sslContextParams != null
                ? sslContextParams.createSSLContext(getCamelContext())
                : (useSystemProperties ? SSLContexts.createSystemDefault() : SSLContexts.createDefault());
        return ClientTlsStrategyBuilder.create()
                .setSslContext(sslContext)
                .setHostnameVerifier(x509HostnameVerifier)
                .setHostVerificationPolicy(hostnameVerificationPolicy)
                .buildClassic();
    }

    protected HttpClientConnectionManager createConnectionManager(
            TlsSocketStrategy tlsStrategy,
            int maxTotalConnections, int connectionsPerRoute, SocketConfig defaultSocketConfig) {
        // set up the connection using the builder pattern
        ConnectionConfig.Builder connConfigBuilder = ConnectionConfig.custom()
                .setTimeToLive(TimeValue.ofMilliseconds(getConnectionTimeToLive()))
                .setValidateAfterInactivity(TimeValue.ofMilliseconds(getValidateAfterInactivity()));
        if (getConnectionIdleTimeout() > 0) {
            // checked when a connection is leased: no background thread, and it applies whatever keep-alive
            // the server announced
            connConfigBuilder.setIdleTimeout(Timeout.ofMilliseconds(getConnectionIdleTimeout()));
        }
        ConnectionConfig connConfig = connConfigBuilder.build();
        PoolingHttpClientConnectionManagerBuilder builder = PoolingHttpClientConnectionManagerBuilder.create()
                .setTlsSocketStrategy(tlsStrategy)
                .setPoolConcurrencyPolicy(PoolConcurrencyPolicy.STRICT)
                .setDefaultConnectionConfig(connConfig)
                .setDefaultSocketConfig(defaultSocketConfig);

        int localMaxTotalConnections = maxTotalConnections;
        if (localMaxTotalConnections == 0) {
            localMaxTotalConnections = getMaxTotalConnections();
        }
        if (localMaxTotalConnections > 0) {
            builder.setMaxConnTotal(localMaxTotalConnections);
        }

        int localConnectionsPerRoute = connectionsPerRoute;
        if (localConnectionsPerRoute == 0) {
            localConnectionsPerRoute = getConnectionsPerRoute();
        }
        if (localConnectionsPerRoute > 0) {
            builder.setMaxConnPerRoute(localConnectionsPerRoute);
        }

        PoolingHttpClientConnectionManager answer = builder.build();
        LOG.debug("Created ClientConnectionManager {}", answer);

        return answer;
    }

    @Override
    protected boolean useIntrospectionOnEndpoint() {
        return false;
    }

    @SuppressWarnings("unchecked")
    @Override
    public Producer createProducer(
            CamelContext camelContext, String host,
            String verb, String basePath, String uriTemplate, String queryParameters,
            String consumes, String produces, RestConfiguration configuration, Map<String, Object> parameters)
            throws Exception {

        // avoid leading slash
        basePath = FileUtil.stripLeadingSeparator(basePath);
        uriTemplate = FileUtil.stripLeadingSeparator(uriTemplate);

        // get the endpoint
        String url = host;
        if (!ObjectHelper.isEmpty(basePath)) {
            url += "/" + basePath;
        }
        if (!ObjectHelper.isEmpty(uriTemplate)) {
            url += "/" + uriTemplate;
        }

        RestConfiguration config = configuration;
        if (config == null) {
            config = CamelContextHelper.getRestConfiguration(getCamelContext(), null, "http");
        }

        Map<String, Object> map = new HashMap<>();
        // build query string, and append any endpoint configuration properties
        if (config.getProducerComponent() == null || config.getProducerComponent().equals("http")) {
            // setup endpoint options
            map.put("httpMethod", verb);
            if (config.getEndpointProperties() != null && !config.getEndpointProperties().isEmpty()) {
                map.putAll(config.getEndpointProperties());
            }
        }

        parameters = parameters != null ? new HashMap<>(parameters) : new HashMap<>();
        Map<String, Object> componentProperties = (Map<String, Object>) parameters.remove("component");

        // the options of this producer (such as the login options given on a rest-openapi endpoint) are part of
        // the endpoint uri, as on a plain http endpoint, so producers with different options get their own endpoint,
        // instead of all of them using the endpoint (and the login) of the first producer created for the same url
        for (Map.Entry<String, Object> entry : parameters.entrySet()) {
            if (isUriValue(entry.getValue())) {
                map.put(entry.getKey(), asUriValue(entry.getValue()));
            }
        }

        url = HttpUtil.recreateUrl(map, url);

        // there are cases where we might end up here without component being created beforehand
        // we need to abide by the component properties specified in the parameters when creating
        // the component, one such case is when we switch from "http" to "https" component name
        RestProducerFactoryHelper.setupComponentFor(url, camelContext, componentProperties);

        HttpEndpoint endpoint = (HttpEndpoint) camelContext.getEndpoint(url, parameters);

        String path = uriTemplate != null ? uriTemplate : basePath;

        HeaderFilterStrategy headerFilterStrategy
                = resolveAndRemoveReferenceParameter(parameters, "headerFilterStrategy", HeaderFilterStrategy.class);
        if (headerFilterStrategy != null) {
            endpoint.setHeaderFilterStrategy(headerFilterStrategy);
        } else {
            endpoint.setHeaderFilterStrategy(new HttpRestHeaderFilterStrategy(path, queryParameters));
        }
        // the endpoint must be started before creating the producer
        ServiceHelper.startService(endpoint);

        return endpoint.createProducer();
    }

    /**
     * Whether the option value can be written in an endpoint uri. Other values (such as a bean instance) are still
     * given to the endpoint, but are not part of its uri.
     */
    private static boolean isUriValue(Object value) {
        return value instanceof CharSequence || value instanceof Number || value instanceof Boolean
                || value instanceof Character || value instanceof Enum<?>;
    }

    /**
     * The value as written in the endpoint uri. Text is written as a RAW value, as a percent-encoded value is decoded
     * when the uri is normalized: an & or + in a password would then split the option into another option, which the
     * producer sends as a query parameter. The endpoint still gets the value as given, as the parameters take
     * precedence over the uri.
     */
    private static Object asUriValue(Object value) {
        if (!(value instanceof CharSequence) && !(value instanceof Character)) {
            return value;
        }
        String text = value.toString();
        for (char start : URISupport.RAW_TOKEN_START) {
            if (text.startsWith(URISupport.RAW_TOKEN_PREFIX + start)) {
                return text;
            }
        }
        // a RAW value ends at the first closing bracket followed by &, so use RAW{...} when the value has a )&.
        // A value with both a )& and a }& cannot be written as RAW: its uri is split, and the producer sends the
        // rest of the value as a query parameter (the endpoint still gets the value from the parameters)
        int kind = text.contains(URISupport.RAW_TOKEN_END[0] + "&") ? 1 : 0;
        return URISupport.RAW_TOKEN_PREFIX + URISupport.RAW_TOKEN_START[kind] + text + URISupport.RAW_TOKEN_END[kind];
    }

    public HttpClientConfigurer getHttpClientConfigurer() {
        return httpClientConfigurer;
    }

    /**
     * The HttpClientConfigurer for the endpoints that have no httpClientConfigurer of their own. It is called with the
     * HttpClientBuilder of the endpoint before the HttpClient is built, for example to configure authentication.
     */
    public void setHttpClientConfigurer(HttpClientConfigurer httpClientConfigurer) {
        this.httpClientConfigurer = httpClientConfigurer;
    }

    public HttpClientConnectionManager getClientConnectionManager() {
        return clientConnectionManager;
    }

    /**
     * A shared HttpClientConnectionManager for all the endpoints of this component, instead of a connection pool per
     * endpoint. The options for the connection pool, the TLS and the sockets (such as maxTotalConnections,
     * connectionsPerRoute, connectionTimeToLive, sslContextParameters, x509HostnameVerifier and soTimeout) are then not
     * applied: configure them on this connection manager. The component closes it when it stops.
     */
    public void setClientConnectionManager(HttpClientConnectionManager clientConnectionManager) {
        this.clientConnectionManager = clientConnectionManager;
    }

    public HttpContext getHttpContext() {
        return httpContext;
    }

    /**
     * A custom HttpContext for the endpoints that have no httpContext of their own. Each request runs in a new context
     * that has this one as parent: HttpClient reads attributes from it (such as an AuthCache, a CookieStore or a user
     * token), but the attributes set during a request are not kept in it.
     */
    public void setHttpContext(HttpContext httpContext) {
        this.httpContext = httpContext;
    }

    public SSLContextParameters getSslContextParameters() {
        return sslContextParameters;
    }

    /**
     * The SSLContextParameters (key store, trust store, protocols and cipher suites) for the TLS connections of the
     * endpoints that have no sslContextParameters of their own. An endpoint that has SSLContextParameters uses https,
     * also when its URI starts with http.
     */
    public void setSslContextParameters(SSLContextParameters sslContextParameters) {
        this.sslContextParameters = sslContextParameters;
    }

    @Override
    public boolean isUseGlobalSslContextParameters() {
        return this.useGlobalSslContextParameters;
    }

    /**
     * Whether the https endpoints that have no sslContextParameters (and whose component has none) use the global
     * SSLContextParameters of the CamelContext.
     */
    @Override
    public void setUseGlobalSslContextParameters(boolean useGlobalSslContextParameters) {
        this.useGlobalSslContextParameters = useGlobalSslContextParameters;
    }

    public HostnameVerifier getX509HostnameVerifier() {
        return x509HostnameVerifier;
    }

    /**
     * The HostnameVerifier that checks the host name in the certificate of the server, after the TLS handshake:
     * DefaultHostnameVerifier (the default) or a custom one. NoopHostnameVerifier turns the check off, which is
     * insecure. Not used with hostnameVerificationPolicy BUILTIN.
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
     * The maximum number of connections in the connection pool of an endpoint (each endpoint has its own pool, unless
     * clientConnectionManager is set). A request that finds no free connection waits up to connectionRequestTimeout.
     */
    public void setMaxTotalConnections(int maxTotalConnections) {
        this.maxTotalConnections = maxTotalConnections;
    }

    public int getConnectionsPerRoute() {
        return connectionsPerRoute;
    }

    /**
     * The maximum number of connections to the same route (the scheme, host and port of the target, and the proxy) in
     * the connection pool of an endpoint.
     */
    public void setConnectionsPerRoute(int connectionsPerRoute) {
        this.connectionsPerRoute = connectionsPerRoute;
    }

    public long getConnectionTimeToLive() {
        return connectionTimeToLive;
    }

    /**
     * The maximum lifetime (in millis) of a pooled connection, counted from when it was opened, whether busy or idle:
     * an older connection is closed instead of being reused. A negative value (the default) means no limit, and zero
     * means that a connection is never reused.
     */
    public void setConnectionTimeToLive(long connectionTimeToLive) {
        this.connectionTimeToLive = connectionTimeToLive;
    }

    public long getConnectionIdleTimeout() {
        return connectionIdleTimeout;
    }

    /**
     * The maximum time (in millis) a pooled connection can stay idle and still be reused. A connection idle for longer
     * is closed when it would be reused, and the request opens a new one, whatever Keep-Alive timeout the server
     * announced. Set it below the idle timeout of a NAT, firewall or load balancer that drops idle connections
     * silently: the next request on such a connection would otherwise wait for the read timeout and fail. Zero (the
     * default) or a negative value means no limit.
     */
    public void setConnectionIdleTimeout(long connectionIdleTimeout) {
        this.connectionIdleTimeout = connectionIdleTimeout;
    }

    public long getValidateAfterInactivity() {
        return validateAfterInactivity;
    }

    /**
     * The time (in millis) a pooled connection must have been idle before it is checked, prior to its reuse, for having
     * been closed by the server. A request sent on a connection that the server closed fails with
     * NoHttpResponseException, and HttpClient retries it only for idempotent methods. Zero checks the connection before
     * each reuse, at the cost of a read of up to 1 millisecond per request; a negative value disables the check. The
     * check cannot see a connection that a NAT or firewall dropped silently: use connectionIdleTimeout for that.
     */
    public void setValidateAfterInactivity(long validateAfterInactivity) {
        this.validateAfterInactivity = validateAfterInactivity;
    }

    public CookieStore getCookieStore() {
        return cookieStore;
    }

    /**
     * A custom CookieStore for the endpoints that have no cookieStore of their own, instead of a BasicCookieStore (in
     * memory) per endpoint. An endpoint with bridgeEndpoint, a cookieHandler, or an oauthProfile that acts on behalf of
     * the caller of the exchange (a camel-oauth token exchange profile) keeps no cookies and does not use it.
     */
    public void setCookieStore(CookieStore cookieStore) {
        this.cookieStore = cookieStore;
    }

    public long getConnectionRequestTimeout() {
        return connectionRequestTimeout;
    }

    /**
     * The time (in millis) to wait for a free connection of the connection pool, when maxTotalConnections or
     * connectionsPerRoute connections are in use; the request then fails with ConnectionRequestTimeoutException. Zero
     * does not wait: the request fails at once when no connection is free. It can be set on the endpoint too.
     */
    public void setConnectionRequestTimeout(long connectionRequestTimeout) {
        this.connectionRequestTimeout = connectionRequestTimeout;
    }

    public long getConnectTimeout() {
        return connectTimeout;
    }

    /**
     * The time (in millis) to wait until a new connection to the server, or to the proxy, is established, including its
     * TLS handshake. Zero means no timeout. It can be set on the endpoint too.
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
     * this timeout while a request runs. It can be set on the endpoint too.
     */
    public void setSoTimeout(long soTimeout) {
        this.soTimeout = soTimeout;
    }

    public long getResponseTimeout() {
        return responseTimeout;
    }

    /**
     * The socket timeout (in millis) while a request runs, instead of soTimeout: the maximum time to wait for data on a
     * read. Zero (the default) means not set, so soTimeout applies. It can be set on the endpoint too.
     */
    public void setResponseTimeout(long responseTimeout) {
        this.responseTimeout = responseTimeout;
    }

    public String getProxyHost() {
        return proxyHost;
    }

    /**
     * The host name of the HTTP proxy server. A proxy is used only when both proxyHost and proxyPort are set.
     */
    public void setProxyHost(String proxyHost) {
        this.proxyHost = proxyHost;
    }

    public Integer getProxyPort() {
        return proxyPort;
    }

    /**
     * The port of the HTTP proxy server.
     */
    public void setProxyPort(Integer proxyPort) {
        this.proxyPort = proxyPort;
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
     * The authentication method for the proxy server: Basic, Digest or NTLM (NTLM is deprecated). camel-http does not
     * use this option: HttpClient uses the method that the proxy asks for in its 407 response, with NTLM credentials
     * (NTCredentials) when proxyAuthDomain is set.
     */
    public void setProxyAuthMethod(String proxyAuthMethod) {
        this.proxyAuthMethod = proxyAuthMethod;
    }

    public String getProxyAuthUsername() {
        return proxyAuthUsername;
    }

    /**
     * The username for authentication with the proxy server, used together with proxyAuthPassword.
     */
    public void setProxyAuthUsername(String proxyAuthUsername) {
        this.proxyAuthUsername = proxyAuthUsername;
    }

    public String getProxyAuthPassword() {
        return proxyAuthPassword;
    }

    /**
     * The password for authentication with the proxy server, used together with proxyAuthUsername.
     */
    public void setProxyAuthPassword(String proxyAuthPassword) {
        this.proxyAuthPassword = proxyAuthPassword;
    }

    @Deprecated
    public String getProxyAuthHost() {
        return proxyAuthHost;
    }

    /**
     * Deprecated: use proxyHost. The host name of the HTTP proxy server; when set, it takes precedence over proxyHost.
     */
    @Deprecated
    public void setProxyAuthHost(String proxyAuthHost) {
        this.proxyAuthHost = proxyAuthHost;
    }

    @Deprecated
    public Integer getProxyAuthPort() {
        return proxyAuthPort;
    }

    /**
     * Deprecated: use proxyPort. The port of the HTTP proxy server; when set, it takes precedence over proxyPort.
     */
    @Deprecated
    public void setProxyAuthPort(Integer proxyAuthPort) {
        this.proxyAuthPort = proxyAuthPort;
    }

    public String getProxyAuthDomain() {
        return proxyAuthDomain;
    }

    /**
     * The domain for NTLM authentication with the proxy server (NTLM is deprecated). When set, the proxy credentials
     * are NTLM credentials (NTCredentials).
     */
    public void setProxyAuthDomain(String proxyAuthDomain) {
        this.proxyAuthDomain = proxyAuthDomain;
    }

    public String getProxyAuthNtHost() {
        return proxyAuthNtHost;
    }

    /**
     * The workstation name for NTLM authentication with the proxy server, used together with proxyAuthDomain (NTLM is
     * deprecated).
     */
    public void setProxyAuthNtHost(String proxyAuthNtHost) {
        this.proxyAuthNtHost = proxyAuthNtHost;
    }

    public int getResponsePayloadStreamingThreshold() {
        return responsePayloadStreamingThreshold;
    }

    /**
     * The maximum size in bytes, by its Content-Length, of a response body that is read into a byte array. A larger
     * body, or one without Content-Length, is read into a stream cache. Zero or a negative value always uses the stream
     * cache. With disableStreamCache, the body is always the response stream.
     */
    public void setResponsePayloadStreamingThreshold(int responsePayloadStreamingThreshold) {
        this.responsePayloadStreamingThreshold = responsePayloadStreamingThreshold;
    }

    public boolean isRedirectHandlingDisabled() {
        return redirectHandlingDisabled;
    }

    /**
     * Whether to disable the redirect handling of HttpClient, so that redirects are never followed, even with
     * followRedirects enabled. Without followRedirects, redirects are not followed anyway.
     */
    public void setRedirectHandlingDisabled(boolean redirectHandlingDisabled) {
        this.redirectHandlingDisabled = redirectHandlingDisabled;
    }

    public boolean isAutomaticRetriesDisabled() {
        return automaticRetriesDisabled;
    }

    /**
     * Whether to disable the automatic retries of HttpClient. By default HttpClient retries a request once: after some
     * I/O errors (such as NoHttpResponseException, but not a timeout) when the method is idempotent, and after a 429
     * (Too Many Requests) or 503 (Service Unavailable) response, waiting as long as its Retry-After header asks (1
     * second without it). A long Retry-After can make the request appear to hang.
     */
    public void setAutomaticRetriesDisabled(boolean automaticRetriesDisabled) {
        this.automaticRetriesDisabled = automaticRetriesDisabled;
    }

    public boolean isContentCompressionDisabled() {
        return contentCompressionDisabled;
    }

    /**
     * Whether to disable the content compression of HttpClient: it then sends no Accept-Encoding header and does not
     * decompress the response body. The producer still decompresses a gzip body, unless bridgeEndpoint is enabled.
     */
    public void setContentCompressionDisabled(boolean contentCompressionDisabled) {
        this.contentCompressionDisabled = contentCompressionDisabled;
    }

    public boolean isCookieManagementDisabled() {
        return cookieManagementDisabled;
    }

    /**
     * Whether to disable the cookie management of HttpClient: it then neither keeps the cookies of the responses nor
     * sends the cookies of the cookie store, and clearExpiredCookies does nothing. A Cookie message header is still
     * sent.
     */
    public void setCookieManagementDisabled(boolean cookieManagementDisabled) {
        this.cookieManagementDisabled = cookieManagementDisabled;
    }

    public boolean isAuthCachingDisabled() {
        return authCachingDisabled;
    }

    /**
     * Whether to disable the authentication cache of HttpClient. After a successful authentication, the cache lets the
     * next requests to the same host send the credentials without waiting for a 401 challenge. The cache is kept in the
     * HTTP context of the request, which camel-http creates for each message, so it lasts for one message (its retries
     * and redirects), unless the httpContext option holds an AuthCache.
     */
    public void setAuthCachingDisabled(boolean authCachingDisabled) {
        this.authCachingDisabled = authCachingDisabled;
    }

    public boolean isConnectionStateDisabled() {
        return connectionStateDisabled;
    }

    /**
     * Whether to disable the connection state tracking of HttpClient. By default a pooled connection that carries a
     * user identity (the principal of an NTLM authentication or of a TLS client certificate) is reused only by a
     * request with the same identity. camel-http starts each message with a new HTTP context, which has no identity, so
     * such connections are not reused unless this option is enabled.
     */
    public void setConnectionStateDisabled(boolean connectionStateDisabled) {
        this.connectionStateDisabled = connectionStateDisabled;
    }

    public boolean isDefaultUserAgentDisabled() {
        return defaultUserAgentDisabled;
    }

    /**
     * Whether HttpClient sends no default User-Agent header (Apache-HttpClient and its version) when the userAgent
     * option is not set.
     */
    public void setDefaultUserAgentDisabled(boolean defaultUserAgentDisabled) {
        this.defaultUserAgentDisabled = defaultUserAgentDisabled;
    }

    public boolean isCopyHeaders() {
        return copyHeaders;
    }

    /**
     * Whether to copy the headers of the request message to the response message, except the HTTP protocol headers such
     * as Content-Type and Content-Length; a header of the HTTP response with the same name wins. When false, the
     * response message has only the headers of the HTTP response.
     */
    public void setCopyHeaders(boolean copyHeaders) {
        this.copyHeaders = copyHeaders;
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
     * A custom HttpActivityListener for the endpoints that have no httpActivityListener of their own. It is called when
     * a request is sent and when its response is received, for example to log the HTTP traffic.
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

    public String getNonProxyHosts() {
        return this.nonProxyHosts;
    }

    /**
     * Comma-separated list of hosts that should bypass the proxy. Supports wildcards, e.g.,
     * localhost,*.example.com,192.168.*.
     */
    public void setNonProxyHosts(String nonProxyHosts) {
        this.nonProxyHosts = nonProxyHosts;
    }

    @Override
    public void doStart() throws Exception {
        super.doStart();
        if (logHttpActivity && httpActivityListener == null) {
            httpActivityListener = new LoggingHttpActivityListener();
        }
        CamelContextAware.trySetCamelContext(httpActivityListener, getCamelContext());
        ServiceHelper.startService(httpActivityListener);
    }

    @Override
    public void doStop() throws Exception {
        // shutdown connection manager
        if (clientConnectionManager != null) {
            LOG.info("Shutting down ClientConnectionManager: {}", clientConnectionManager);
            clientConnectionManager.close();
            clientConnectionManager = null;
        }
        ServiceHelper.stopService(httpActivityListener);

        super.doStop();
    }
}
