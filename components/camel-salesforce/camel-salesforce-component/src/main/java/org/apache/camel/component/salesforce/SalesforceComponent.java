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
package org.apache.camel.component.salesforce;

import java.net.URI;
import java.util.HashMap;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.ExecutorService;
import java.util.function.Supplier;
import java.util.regex.Pattern;

import org.apache.avro.specific.SpecificRecord;
import org.apache.camel.CamelContext;
import org.apache.camel.Endpoint;
import org.apache.camel.SSLContextParametersAware;
import org.apache.camel.TypeConverter;
import org.apache.camel.component.salesforce.api.SalesforceException;
import org.apache.camel.component.salesforce.api.dto.AbstractDTOBase;
import org.apache.camel.component.salesforce.api.utils.SecurityUtils;
import org.apache.camel.component.salesforce.internal.OperationName;
import org.apache.camel.component.salesforce.internal.SalesforceSession;
import org.apache.camel.component.salesforce.internal.client.DefaultRawClient;
import org.apache.camel.component.salesforce.internal.client.DefaultRestClient;
import org.apache.camel.component.salesforce.internal.client.RawClient;
import org.apache.camel.component.salesforce.internal.client.RestClient;
import org.apache.camel.component.salesforce.internal.streaming.SubscriptionHelper;
import org.apache.camel.spi.Metadata;
import org.apache.camel.spi.annotations.Component;
import org.apache.camel.support.DefaultComponent;
import org.apache.camel.support.PluginHelper;
import org.apache.camel.support.PropertyBindingSupport;
import org.apache.camel.support.jsse.KeyStoreParameters;
import org.apache.camel.support.jsse.SSLContextParameters;
import org.apache.camel.support.service.ServiceHelper;
import org.apache.camel.util.ObjectHelper;
import org.apache.camel.util.StringHelper;
import org.eclipse.jetty.client.Authentication;
import org.eclipse.jetty.client.BasicAuthentication;
import org.eclipse.jetty.client.DigestAuthentication;
import org.eclipse.jetty.client.HttpProxy;
import org.eclipse.jetty.client.Origin;
import org.eclipse.jetty.client.ProxyConfiguration;
import org.eclipse.jetty.client.Socks4Proxy;
import org.eclipse.jetty.util.ssl.SslContextFactory;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import static org.apache.camel.component.salesforce.SalesforceLoginConfig.DEFAULT_LOGIN_URL;

/**
 * Represents the component that manages {@link SalesforceEndpoint}.
 */
@Metadata(label = "verifiers", enums = "parameters,connectivity")
@Component("salesforce")
public class SalesforceComponent extends DefaultComponent implements SSLContextParametersAware {

    public static final String HTTP_PROXY_HOST = "httpProxyHost";
    public static final String HTTP_PROXY_PORT = "httpProxyPort";
    public static final String HTTP_PROXY_IS_SOCKS4 = "isHttpProxySocks4";
    public static final String HTTP_PROXY_IS_SECURE = "isHttpProxySecure";
    public static final String HTTP_PROXY_INCLUDE = "httpProxyInclude";
    public static final String HTTP_PROXY_EXCLUDE = "httpProxyExclude";
    public static final String HTTP_PROXY_USERNAME = "httpProxyUsername";
    public static final String HTTP_PROXY_PASSWORD = "httpProxyPassword";
    public static final String HTTP_PROXY_USE_DIGEST_AUTH = "httpProxyUseDigestAuth";
    public static final String HTTP_PROXY_AUTH_URI = "httpProxyAuthUri";
    public static final String HTTP_PROXY_REALM = "httpProxyRealm";
    public static final String HTTP_CONNECTION_TIMEOUT = "httpConnectionTimeout";
    public static final String HTTP_IDLE_TIMEOUT = "httpIdleTimeout";
    public static final String HTTP_REQUEST_TIMEOUT = "httpRequestTimeout";
    public static final String HTTP_MAX_CONTENT_LENGTH = "httpMaxContentLength";
    public static final String HTTP_REQUEST_BUFFER_SIZE = "httpRequestBufferSize";

    static final int CONNECTION_TIMEOUT = 60000;
    static final int REQUEST_TIMEOUT = 60000;
    static final int IDLE_TIMEOUT = 10000;
    static final int REQUEST_BUFFER_SIZE = 8192;

    static final Pattern SOBJECT_NAME_PATTERN = Pattern.compile("^.*[\\?&]sObjectName=([^&,]+).*$");
    static final String APEX_CALL_PREFIX = OperationName.APEX_CALL.value() + "/";

    private static final Logger LOG = LoggerFactory.getLogger(SalesforceComponent.class);
    private static final String SALESFORCE_EVENTBUS_PACKAGE = "com.sforce.eventbus";

    @Metadata(description = "All the login options in one SalesforceLoginConfig bean: loginUrl, instanceUrl, clientId,"
                            + " clientSecret, userName, password, refreshToken, keystore, jwtAudience, authenticationType"
                            + " (its type property) and lazyLogin. When it is set, the component options of the same"
                            + " names are ignored.",
              label = "common,security")
    private SalesforceLoginConfig loginConfig;

    @Metadata(description = "Base URL of the Salesforce instance (org) to send the API calls to, for example"
                            + " https://mydomain.my.salesforce.com. When not set, the instance_url that Salesforce returns"
                            + " in the OAuth token response at login is used.",
              label = "common,security")
    private String instanceUrl;

    // allow fine grained login as well
    @Metadata(description = "URL of the Salesforce OAuth 2.0 authorization server to log in at: the component posts the"
                            + " token request to this URL followed by /services/oauth2/token. Use https://test.salesforce.com"
                            + " for a sandbox, or the My Domain URL of the org. A trailing slash is removed. It is also"
                            + " the audience of the JWT assertion when jwtAudience is not set.",
              label = "common,security", defaultValue = DEFAULT_LOGIN_URL)
    private String loginUrl = DEFAULT_LOGIN_URL;

    @Metadata(description = "Consumer key (the OAuth client_id) of the Salesforce connected app to log in with. Every"
                            + " authentication flow sends it, and the JWT flow also uses it as the issuer (iss) of the"
                            + " JWT assertion.",
              label = "common,security", required = true)
    private String clientId;

    @Metadata(description = "Consumer secret (the OAuth client_secret) of the Salesforce connected app. Required by the"
                            + " USERNAME_PASSWORD and CLIENT_CREDENTIALS flows; the REFRESH_TOKEN flow sends it only when"
                            + " it is set, and the JWT flow does not use it.",
              label = "common,security", security = "secret")
    private String clientSecret;

    @Metadata(description = "Refresh token for the OAuth 2.0 refresh token flow (REFRESH_TOKEN), which the component"
                            + " exchanges for an access token at each login. Obtain it beforehand with an OAuth flow of the"
                            + " connected app that has the refresh_token (offline_access) scope, for example with the callback URL"
                            + " https://login.salesforce.com/services/oauth2/success (https://test.salesforce.com/services/oauth2/success for a"
                            + " sandbox), which shows the refresh_token in its URL at the end of the flow.",
              label = "common,security", security = "secret")
    private String refreshToken;

    @Metadata(description = "User name of the Salesforce user to log in as: the username of the OAuth 2.0 username-password"
                            + " flow (USERNAME_PASSWORD), and the subject (sub) of the JWT assertion in the JWT flow.",
              label = "common,security")
    private String userName;

    @Metadata(description = "Password of the Salesforce user for the OAuth 2.0 username-password flow"
                            + " (USERNAME_PASSWORD). If the user has a security token, append it to the password. Salesforce"
                            + " advises against this flow, as it passes the credentials in the request; prefer the JWT,"
                            + " refresh token or client credentials flow.",
              label = "common,security", security = "secret")
    private String password;

    @Metadata(description = "KeyStore with the private key that signs the JWT assertion (RS256) in the OAuth 2.0 JWT bearer"
                            + " flow (JWT). The KeyStore must hold exactly one private key entry, whose key password is the"
                            + " KeyStore password. Upload the matching certificate (a self-signed one is fine) to the"
                            + " connected app.",
              label = "common,security")
    private KeyStoreParameters keystore;

    @Metadata(description = "Audience (aud) claim of the JWT assertion in the OAuth 2.0 JWT bearer flow. When not set, the"
                            + " loginUrl is used; set it when the authorization server expects another audience, for example"
                            + " https://login.salesforce.com or https://test.salesforce.com when loginUrl is a My Domain URL.",
              label = "common,security")
    private String jwtAudience;

    @Metadata(description = "OAuth 2.0 flow to log in with: USERNAME_PASSWORD (needs userName, password and clientSecret),"
                            + " REFRESH_TOKEN (refreshToken), JWT (userName and keystore) or CLIENT_CREDENTIALS"
                            + " (clientSecret); each also needs clientId. When not set, the flow is chosen from the options"
                            + " that are set: password, refreshToken or keystore, or else clientId with clientSecret for"
                            + " CLIENT_CREDENTIALS; the login fails if more than one of password, refreshToken and keystore"
                            + " is set.",
              label = "common,security", enums = "USERNAME_PASSWORD,REFRESH_TOKEN,CLIENT_CREDENTIALS,JWT")
    private AuthenticationType authenticationType;

    @Metadata(description = "If true, the component neither checks the login options nor logs in to Salesforce when it"
                            + " starts; it logs in when a producer processes its first message, so login problems only"
                            + " show up then. The subscribe and pubSubSubscribe consumers fail to start when this is true.",
              defaultValue = "false", label = "common,security")
    private boolean lazyLogin;

    @Metadata(description = "Host name of the Salesforce Pub/Sub API gRPC service used by the pubSubSubscribe and"
                            + " pubSubPublish operations. Give a bare host name, without scheme or port.",
              defaultValue = "api.pubsub.salesforce.com", label = "common,security")
    private String pubSubHost = "api.pubsub.salesforce.com";

    @Metadata(description = "TCP port of the Salesforce Pub/Sub API gRPC service used by the pubSubSubscribe and"
                            + " pubSubPublish operations.",
              defaultValue = "7443", label = "common,security")
    private int pubSubPort = 7443;

    @Metadata(description = "Whether the Pub/Sub API gRPC client may connect through the proxy that the default"
                            + " java.net.ProxySelector of the JVM returns for the Pub/Sub host (for example from the"
                            + " https.proxyHost and https.proxyPort system properties). If false, it connects directly. The"
                            + " httpProxy options do not apply to the Pub/Sub API.",
              defaultValue = "true", label = "common,proxy")
    private boolean pubsubAllowUseSystemProxy = true;

    @Metadata(description = "Endpoint configuration shared by all the endpoints of this component: each endpoint starts"
                            + " from a copy of it, and the options in the endpoint URI override its values.",
              label = "common,advanced")
    private SalesforceEndpointConfig config;

    @Metadata(description = "Idle timeout in milliseconds of the connections of the Jetty HttpClient: a connection on which"
                            + " no bytes are sent or received for this long is closed, which fails a request that is still"
                            + " waiting for its response. 0 means no idle timeout. The Streaming API long polling requests"
                            + " are not subject to it.",
              label = "common", defaultValue = "" + IDLE_TIMEOUT)
    private long httpClientIdleTimeout = IDLE_TIMEOUT;

    @Metadata(description = "Timeout in milliseconds for the Jetty HttpClient to open a connection to the Salesforce server"
                            + " (or to the proxy). 0 means no timeout.",
              label = "common", defaultValue = "" + CONNECTION_TIMEOUT)
    private long httpClientConnectionTimeout = CONNECTION_TIMEOUT;

    @Metadata(description = "Total timeout in milliseconds of each request and response exchange of the Salesforce REST,"
                            + " Bulk, Composite, Analytics and raw API calls, and of the login and logout requests. 0 or a"
                            + " negative value means no timeout. It does not apply to the Streaming API and Pub/Sub API.",
              label = "common", defaultValue = "" + REQUEST_TIMEOUT)
    private long httpRequestTimeout = REQUEST_TIMEOUT;

    @Metadata(description = "Maximum size in bytes of the body of a Salesforce API response, which the component buffers in"
                            + " memory; a larger response fails. When not set, 4194304 (4 MB) is used.",
              label = "common")
    private Integer httpMaxContentLength;

    @Metadata(description = "Size in bytes of the buffer that the Jetty HttpClient writes the request line and headers"
                            + " into; a larger value also raises the maximum size of the request headers. Increase it for"
                            + " long SOQL queries, which are sent in the URL.",
              label = "common", defaultValue = "" + REQUEST_BUFFER_SIZE)
    private Integer httpRequestBufferSize;

    @Metadata(description = "Bean properties to set on the HTTP client of the component (a SalesforceHttpClient, which is"
                            + " a Jetty HttpClient), for example maxConnectionsPerDestination or followRedirects. It also"
                            + " takes the timeout, size and proxy settings under the keys of the HTTP_ constants of"
                            + " SalesforceComponent (such as httpIdleTimeout or httpProxyHost). All of them take precedence"
                            + " over the component options.",
              label = "common,advanced")
    private Map<String, Object> httpClientProperties;

    @Metadata(description = "Core number of threads of the pool on which the HTTP client that the component creates runs"
                            + " the response callbacks of the Salesforce API calls, the login retries and the Streaming API"
                            + " (CometD) listeners. Not used when a custom httpClient is set.",
              label = "common,advanced", defaultValue = "10")
    private int workerPoolSize = 10;
    @Metadata(description = "Maximum number of threads of the pool on which the HTTP client that the component creates"
                            + " runs the response callbacks of the Salesforce API calls, the login retries and the Streaming"
                            + " API (CometD) listeners. Not used when a custom httpClient is set.",
              label = "common,advanced", defaultValue = "20")
    private int workerPoolMaxSize = 20;

    @Metadata(description = "Options of the CometD client transport (JettyHttpClientTransport) of the Streaming API"
                            + " (subscribe) consumers, for example maxNetworkDelay (120000 ms by default here) or"
                            + " maxMessageSize.",
              label = "common,advanced")
    private Map<String, Object> longPollingTransportProperties;

    @Metadata(description = "TLS configuration of the HTTP client that the component creates, which logs in and calls the"
                            + " REST, Bulk and Streaming APIs. When not set, the global SSLContextParameters are used if"
                            + " useGlobalSslContextParameters is true, otherwise the default trust store of the JVM. It does"
                            + " not apply to the Pub/Sub API, nor to a custom httpClient.",
              label = "common,security")
    private SSLContextParameters sslContextParameters;
    @Metadata(description = "Whether the HTTP client that the component creates uses the global SSLContextParameters of"
                            + " the CamelContext when sslContextParameters is not set.",
              label = "security", defaultValue = "false")
    private boolean useGlobalSslContextParameters;

    // Proxy host and port
    @Metadata(description = "Host name of the HTTP (or SOCKS4) proxy that the Jetty HttpClient connects through. The proxy"
                            + " is used only when httpProxyPort is set as well. It does not apply to the Pub/Sub API.",
              label = "common,proxy")
    private String httpProxyHost;

    @Metadata(description = "Port of the HTTP (or SOCKS4) proxy. The proxy is used only when httpProxyHost is set as well.",
              label = "common,proxy")
    private Integer httpProxyPort;

    @Metadata(description = "If true, the proxy is a SOCKS4 proxy instead of an HTTP proxy.", defaultValue = "false",
              label = "common,proxy")
    private boolean httpProxySocks4;

    @Metadata(description = "Whether the connection to the proxy itself uses TLS. Set it to false for a proxy that"
                            + " accepts plain (non-TLS) connections; the connections to Salesforce through the proxy use"
                            + " TLS either way.",
              defaultValue = "true",
              label = "common,proxy,security")
    private boolean httpProxySecure = true;

    @Metadata(description = "Destinations to send through the proxy, each a host or host:port that must match the"
                            + " destination exactly (no wildcards). When empty, every destination goes through the proxy,"
                            + " except the excluded ones.",
              label = "common,proxy")
    private Set<String> httpProxyIncludedAddresses;

    @Metadata(description = "Destinations not to send through the proxy, each a host or host:port that must match the"
                            + " destination exactly (no wildcards). An excluded destination is not proxied even when it"
                            + " is also included.",
              label = "common,proxy")
    private Set<String> httpProxyExcludedAddresses;

    // Proxy basic authentication
    @Metadata(description = "User name to authenticate to the proxy with, used together with httpProxyPassword. Both"
                            + " httpProxyAuthUri and httpProxyRealm are then required.",
              label = "common,proxy,security")
    private String httpProxyUsername;

    @Metadata(description = "Password to authenticate to the proxy with, used together with httpProxyUsername.",
              label = "common,proxy,security",
              security = "secret")
    private String httpProxyPassword;

    @Metadata(description = "URI of the proxy that the proxy credentials apply to: the Jetty HttpClient sends them only to"
                            + " a proxy with the same scheme, host and port, so give http://host:port, or https://host:port"
                            + " when httpProxySecure is true, without a path. Required when httpProxyUsername and"
                            + " httpProxyPassword are set.",
              label = "common,proxy,security")
    private String httpProxyAuthUri;

    @Metadata(description = "Realm that the proxy credentials apply to: it must match the realm in the Basic or Digest"
                            + " challenge (the Proxy-Authenticate header) of the proxy. The"
                            + " credentials are sent in answer to that challenge, not preemptively. Required when"
                            + " httpProxyUsername and httpProxyPassword are set.",
              label = "common,proxy,security")
    private String httpProxyRealm;

    @Metadata(description = "If true, the proxy credentials are used for Digest authentication, otherwise for Basic"
                            + " authentication.",
              defaultValue = "false", label = "common,proxy,security")
    private boolean httpProxyUseDigestAuth;

    @Metadata(description = "Comma-separated list of Java packages to scan for the DTO classes generated by"
                            + " camel-salesforce-maven-plugin, so that an SObject name given in sObjectName or in a header"
                            + " maps to its DTO class. Without it, give the DTO class with sObjectClass, or use"
                            + " rawPayload=true.",
              javaType = "java.lang.String", label = "common")
    private String packages;

    @Deprecated
    @Metadata(description = "Deprecated: has no effect, as nothing reads it. It was the time in seconds to validate a custom"
                            + " pubSubReplayId when a Pub/Sub API consumer starts.",
              defaultValue = "30", label = "consumer,advanced")
    private int initialReplyIdTimeout = 30;

    @Metadata(label = "consumer,advanced",
              description = "Whether the subscribe and pubSubSubscribe consumers hand each received event to a thread pool,"
                            + " so that events are routed in parallel (and can complete out of order), instead of routing"
                            + " them on the thread that received them. Each consumer creates its own pool of"
                            + " consumerWorkerPoolSize to consumerWorkerPoolMaxSize threads. Default for the endpoints of"
                            + " this component.")
    private boolean consumerWorkerPoolEnabled;
    @Metadata(label = "consumer,advanced",
              description = "Thread pool that the subscribe and pubSubSubscribe consumers hand each received event to, so"
                            + " that events are routed in parallel. It is used even when consumerWorkerPoolEnabled is false,"
                            + " and Camel does not shut it down. Default for the endpoints of this component.")
    private ExecutorService consumerWorkerPoolExecutorService;
    @Metadata(label = "consumer,advanced",
              description = "Core number of threads of the pool that each subscribe or pubSubSubscribe consumer creates"
                            + " when consumerWorkerPoolEnabled is true. Default for the endpoints of this component.",
              defaultValue = "10")
    private int consumerWorkerPoolSize = 10;
    @Metadata(label = "consumer,advanced",
              description = "Maximum number of threads of the pool that each subscribe or pubSubSubscribe consumer creates"
                            + " when consumerWorkerPoolEnabled is true. Default for the endpoints of this component.",
              defaultValue = "20")
    private int consumerWorkerPoolMaxSize = 20;

    // component state
    private SalesforceHttpClient httpClient;

    private SalesforceSession session;

    private Map<String, Class<?>> classMap;
    private Map<String, Class<?>> eventClassMap;

    // Lazily created helper for consumer endpoints
    private SubscriptionHelper subscriptionHelper;

    public SalesforceComponent() {
        this(null);
    }

    public SalesforceComponent(CamelContext context) {
        super(context);
    }

    @Override
    protected Endpoint createEndpoint(String uri, String remaining, Map<String, Object> parameters) throws Exception {
        // get Operation from remaining URI
        OperationName operationName = null;
        String topicName = null;
        String apexUrl = null;
        LOG.debug("Creating endpoint for: {}", remaining);
        if (remaining.startsWith(APEX_CALL_PREFIX)) {
            // extract APEX URL
            apexUrl = remaining.substring(APEX_CALL_PREFIX.length());
            remaining = OperationName.APEX_CALL.value();
        } else if (remaining.startsWith(OperationName.SUBSCRIBE.value()) || remaining.startsWith("pubSub")) {
            final String[] parts = remaining.split(":");
            if (parts.length != 2) {
                throw new IllegalArgumentException("topicName must be supplied for subscribe/pubsub operations.");
            }
            remaining = parts[0];
            topicName = parts[1];
        }
        operationName = OperationName.fromValue(remaining);

        // create endpoint config
        if (config == null) {
            config = new SalesforceEndpointConfig();
        }

        // create a deep copy and map parameters
        final SalesforceEndpointConfig copy = config.copy();
        setProperties(copy, parameters);

        // set apexUrl in endpoint config
        if (apexUrl != null) {
            copy.setApexUrl(apexUrl);
        }

        final SalesforceEndpoint endpoint = new SalesforceEndpoint(uri, this, copy, operationName, topicName);
        endpoint.setConsumerWorkerPoolEnabled(consumerWorkerPoolEnabled);
        endpoint.setConsumerWorkerPoolExecutorService(consumerWorkerPoolExecutorService);
        endpoint.setConsumerWorkerPoolSize(consumerWorkerPoolSize);
        endpoint.setConsumerWorkerPoolMaxSize(consumerWorkerPoolMaxSize);

        // map remaining parameters to endpoint (specifically, synchronous)
        setProperties(endpoint, parameters);

        // if operation is APEX call, map remaining parameters to query params
        if (operationName == OperationName.APEX_CALL && !parameters.isEmpty()) {
            Map<String, Object> queryParams = new HashMap<>(copy.getApexQueryParams());

            // override component params with endpoint params
            queryParams.putAll(parameters);
            parameters.clear();

            copy.setApexQueryParams(queryParams);
        }

        return endpoint;
    }

    private Map<String, Class<?>> parsePackages() {
        Map<String, Class<?>> result = new HashMap<>();
        Set<Class<?>> classes = PluginHelper.getPackageScanClassResolver(getCamelContext())
                .findImplementations(AbstractDTOBase.class, getPackagesAsArray());
        for (Class<?> aClass : classes) {
            result.put(aClass.getSimpleName(), aClass);
        }
        return result;
    }

    private Map<String, Class<?>> scanEventClasses() {
        Map<String, Class<?>> result = new HashMap<>();

        Set<Class<?>> classes = PluginHelper.getPackageScanClassResolver(getCamelContext())
                .findImplementations(SpecificRecord.class, SALESFORCE_EVENTBUS_PACKAGE);
        for (Class<?> aClass : classes) {
            result.put(aClass.getName(), aClass);
        }
        return result;
    }

    public SalesforceHttpClient getHttpClient() {
        return httpClient;
    }

    @Override
    protected void doBuild() throws Exception {
        super.doBuild();

    }

    @Override
    protected void doStart() throws Exception {
        super.doStart();

        if (loginConfig == null) {
            loginConfig = new SalesforceLoginConfig();
            loginConfig.setInstanceUrl(instanceUrl);
            loginConfig.setClientId(clientId);
            loginConfig.setClientSecret(clientSecret);
            loginConfig.setKeystore(keystore);
            loginConfig.setJwtAudience(jwtAudience);
            loginConfig.setLazyLogin(lazyLogin);
            loginConfig.setLoginUrl(loginUrl);
            loginConfig.setPassword(password);
            loginConfig.setRefreshToken(refreshToken);
            loginConfig.setType(authenticationType);
            loginConfig.setUserName(userName);

            LOG.debug("Created login configuration: {}", loginConfig);
        } else {
            LOG.debug("Using shared login configuration: {}", loginConfig);
        }

        // create a Jetty HttpClient if not already set
        if (httpClient == null) {
            if (config != null && config.getHttpClient() != null) {
                httpClient = config.getHttpClient();
            } else {
                final SSLContextParameters contextParameters = Optional.ofNullable(sslContextParameters)
                        .orElseGet(() -> Optional.ofNullable(retrieveGlobalSslContextParameters())
                                .orElseGet(() -> new SSLContextParameters()));

                final SslContextFactory.Client sslContextFactory = new SslContextFactory.Client();
                sslContextFactory.setSslContext(contextParameters.createSSLContext(getCamelContext()));

                httpClient = createHttpClient(this, sslContextFactory, getCamelContext(), workerPoolSize, workerPoolMaxSize);
            }
        }

        // use a copy to not change the properties that were set on the component
        final Map<String, Object> clientProperties = new HashMap<>();
        if (httpClientProperties != null) {
            clientProperties.putAll(httpClientProperties);
        }
        defineComponentPropertiesIn(clientProperties, this);
        setupHttpClient(httpClient, getCamelContext(), clientProperties);

        // support restarts
        if (session == null) {
            session = new SalesforceSession(getCamelContext(), httpClient, httpClient.getTimeout(), loginConfig);
        }
        // set session before calling start()
        httpClient.setSession(session);

        // start the Jetty client to initialize thread pool, etc.
        httpClient.start();

        // login at startup if lazyLogin is disabled
        if (!loginConfig.isLazyLogin()) {
            ServiceHelper.startService(session);
        }

        if (packages != null) {
            // parse the packages to create SObject name to class map
            classMap = parsePackages();
            LOG.info("Found {} generated classes in packages: {}", classMap.size(), packages);
        } else {
            // use an empty map to avoid NPEs later
            LOG.warn("Missing property packages, getSObject* operations will NOT work without property rawPayload=true");
            classMap = new HashMap<>(0);
        }

        this.eventClassMap = scanEventClasses();

        if (subscriptionHelper != null) {
            ServiceHelper.startService(subscriptionHelper);
        }
    }

    @Override
    protected void doStop() throws Exception {
        if (classMap != null) {
            classMap.clear();
        }
        if (eventClassMap != null) {
            eventClassMap.clear();
        }

        try {
            if (subscriptionHelper != null) {
                // shutdown all streaming connections
                // note that this is done in the component, and not in consumer
                ServiceHelper.stopService(subscriptionHelper);
                subscriptionHelper = null;
            }
            if (session != null && session.getAccessToken() != null) {
                // logout of Salesforce
                ServiceHelper.stopService(session);
            }
        } finally {
            if (httpClient != null) {
                // shutdown http client connections
                httpClient.stop();
                // destroy http client if it was created by the component, a restart creates a new one with a new session
                if (config == null || config.getHttpClient() != httpClient) {
                    httpClient.destroy();
                    session = null;
                }
                httpClient = null;
            }
        }
    }

    public SubscriptionHelper getSubscriptionHelper() {
        if (subscriptionHelper == null) {
            // lazily create subscription helper
            subscriptionHelper = new SubscriptionHelper(this);
        }
        return subscriptionHelper;
    }

    public AuthenticationType getAuthenticationType() {
        return authenticationType;
    }

    /**
     * OAuth 2.0 flow to log in with: USERNAME_PASSWORD (needs userName, password and clientSecret), REFRESH_TOKEN
     * (refreshToken), JWT (userName and keystore) or CLIENT_CREDENTIALS (clientSecret); each also needs clientId. When
     * not set, the flow is chosen from the options that are set: password, refreshToken or keystore, or else clientId
     * with clientSecret for CLIENT_CREDENTIALS; the login fails if more than one of password, refreshToken and keystore
     * is set.
     */
    public void setAuthenticationType(AuthenticationType authenticationType) {
        this.authenticationType = authenticationType;
    }

    public SalesforceLoginConfig getLoginConfig() {
        return loginConfig;
    }

    /**
     * All the login options in one SalesforceLoginConfig bean: loginUrl, instanceUrl, clientId, clientSecret, userName,
     * password, refreshToken, keystore, jwtAudience, authenticationType (its type property) and lazyLogin. When it is
     * set, the component options of the same names are ignored.
     */
    public void setLoginConfig(SalesforceLoginConfig loginConfig) {
        this.loginConfig = loginConfig;
    }

    /**
     * Base URL of the Salesforce instance (org) to send the API calls to, for example
     * https://mydomain.my.salesforce.com. When not set, the instance_url that Salesforce returns in the OAuth token
     * response at login is used.
     */
    public void setInstanceUrl(String instanceUrl) {
        this.instanceUrl = instanceUrl;
    }

    public String getInstanceUrl() {
        return instanceUrl;
    }

    public String getLoginUrl() {
        return loginUrl;
    }

    /**
     * URL of the Salesforce OAuth 2.0 authorization server to log in at: the component posts the token request to this
     * URL followed by /services/oauth2/token. Use https://test.salesforce.com for a sandbox, or the My Domain URL of
     * the org. A trailing slash is removed. It is also the audience of the JWT assertion when jwtAudience is not set.
     */
    public void setLoginUrl(String loginUrl) {
        this.loginUrl = loginUrl;
    }

    public String getClientId() {
        return clientId;
    }

    /**
     * Consumer key (the OAuth client_id) of the Salesforce connected app to log in with. Every authentication flow
     * sends it, and the JWT flow also uses it as the issuer (iss) of the JWT assertion.
     */
    public void setClientId(String clientId) {
        this.clientId = clientId;
    }

    public String getClientSecret() {
        return clientSecret;

    }

    /**
     * Consumer secret (the OAuth client_secret) of the Salesforce connected app. Required by the USERNAME_PASSWORD and
     * CLIENT_CREDENTIALS flows; the REFRESH_TOKEN flow sends it only when it is set, and the JWT flow does not use it.
     */
    public void setClientSecret(String clientSecret) {
        this.clientSecret = clientSecret;
    }

    /**
     * KeyStore with the private key that signs the JWT assertion (RS256) in the OAuth 2.0 JWT bearer flow (JWT). The
     * KeyStore must hold exactly one private key entry, whose key password is the KeyStore password. Upload the
     * matching certificate (a self-signed one is fine) to the connected app.
     */
    public void setKeystore(final KeyStoreParameters keystore) {
        this.keystore = keystore;
    }

    public KeyStoreParameters getKeystore() {
        return keystore;
    }

    public String getJwtAudience() {
        return jwtAudience;
    }

    /**
     * Audience (aud) claim of the JWT assertion in the OAuth 2.0 JWT bearer flow. When not set, the loginUrl is used;
     * set it when the authorization server expects another audience, for example https://login.salesforce.com or
     * https://test.salesforce.com when loginUrl is a My Domain URL.
     */
    public void setJwtAudience(String jwtAudience) {
        this.jwtAudience = jwtAudience;
    }

    public String getRefreshToken() {
        return refreshToken;
    }

    /**
     * Refresh token for the OAuth 2.0 refresh token flow (REFRESH_TOKEN), which the component exchanges for an access
     * token at each login. Obtain it beforehand with an OAuth flow of the connected app that has the refresh_token
     * (offline_access) scope, for example with the callback URL https://login.salesforce.com/services/oauth2/success
     * (https://test.salesforce.com/services/oauth2/success for a sandbox), which shows the refresh_token in its URL at
     * the end of the flow.
     */
    public void setRefreshToken(String refreshToken) {
        this.refreshToken = refreshToken;
    }

    public String getUserName() {
        return userName;
    }

    /**
     * User name of the Salesforce user to log in as: the username of the OAuth 2.0 username-password flow
     * (USERNAME_PASSWORD), and the subject (sub) of the JWT assertion in the JWT flow.
     */
    public void setUserName(String userName) {
        this.userName = userName;
    }

    public String getPassword() {
        return password;
    }

    /**
     * Password of the Salesforce user for the OAuth 2.0 username-password flow (USERNAME_PASSWORD). If the user has a
     * security token, append it to the password. Salesforce advises against this flow, as it passes the credentials in
     * the request; prefer the JWT, refresh token or client credentials flow.
     */
    public void setPassword(String password) {
        this.password = password;
    }

    public boolean isLazyLogin() {
        return lazyLogin;
    }

    /**
     * If true, the component neither checks the login options nor logs in to Salesforce when it starts; it logs in when
     * a producer processes its first message, so login problems only show up then. The subscribe and pubSubSubscribe
     * consumers fail to start when this is true.
     */
    public void setLazyLogin(boolean lazyLogin) {
        this.lazyLogin = lazyLogin;
    }

    public String getPubSubHost() {
        return pubSubHost;
    }

    /**
     * Host name of the Salesforce Pub/Sub API gRPC service used by the pubSubSubscribe and pubSubPublish operations.
     * Give a bare host name, without scheme or port.
     */
    public void setPubSubHost(String pubSubHost) {
        this.pubSubHost = pubSubHost;
    }

    public int getPubSubPort() {
        return pubSubPort;
    }

    /**
     * TCP port of the Salesforce Pub/Sub API gRPC service used by the pubSubSubscribe and pubSubPublish operations.
     */
    public void setPubSubPort(int pubSubPort) {
        this.pubSubPort = pubSubPort;
    }

    public SalesforceEndpointConfig getConfig() {
        return config;
    }

    /**
     * Endpoint configuration shared by all the endpoints of this component: each endpoint starts from a copy of it, and
     * the options in the endpoint URI override its values.
     */
    public void setConfig(SalesforceEndpointConfig config) {
        this.config = config;
    }

    public Map<String, Object> getHttpClientProperties() {
        return httpClientProperties;
    }

    /**
     * Bean properties to set on the HTTP client of the component (a SalesforceHttpClient, which is a Jetty HttpClient),
     * for example maxConnectionsPerDestination or followRedirects. It also takes the timeout, size and proxy settings
     * under the keys of the HTTP_ constants of SalesforceComponent (such as httpIdleTimeout or httpProxyHost). All of
     * them take precedence over the component options.
     */
    public void setHttpClientProperties(Map<String, Object> httpClientProperties) {
        this.httpClientProperties = httpClientProperties;
    }

    public Map<String, Object> getLongPollingTransportProperties() {
        return longPollingTransportProperties;
    }

    /**
     * Options of the CometD client transport (JettyHttpClientTransport) of the Streaming API (subscribe) consumers, for
     * example maxNetworkDelay (120000 ms by default here) or maxMessageSize.
     */
    public void setLongPollingTransportProperties(Map<String, Object> longPollingTransportProperties) {
        this.longPollingTransportProperties = longPollingTransportProperties;
    }

    public SSLContextParameters getSslContextParameters() {
        return sslContextParameters;
    }

    /**
     * TLS configuration of the HTTP client that the component creates, which logs in and calls the REST, Bulk and
     * Streaming APIs. When not set, the global SSLContextParameters are used if useGlobalSslContextParameters is true,
     * otherwise the default trust store of the JVM. It does not apply to the Pub/Sub API, nor to a custom httpClient.
     */
    public void setSslContextParameters(SSLContextParameters sslContextParameters) {
        this.sslContextParameters = sslContextParameters;
    }

    @Override
    public boolean isUseGlobalSslContextParameters() {
        return this.useGlobalSslContextParameters;
    }

    /**
     * Whether the HTTP client that the component creates uses the global SSLContextParameters of the CamelContext when
     * sslContextParameters is not set.
     */
    @Override
    public void setUseGlobalSslContextParameters(boolean useGlobalSslContextParameters) {
        this.useGlobalSslContextParameters = useGlobalSslContextParameters;
    }

    public long getHttpClientIdleTimeout() {
        return httpClientIdleTimeout;
    }

    /**
     * Idle timeout in milliseconds of the connections of the Jetty HttpClient: a connection on which no bytes are sent
     * or received for this long is closed, which fails a request that is still waiting for its response. 0 means no
     * idle timeout. The Streaming API long polling requests are not subject to it.
     */
    public void setHttpClientIdleTimeout(long httpClientIdleTimeout) {
        this.httpClientIdleTimeout = httpClientIdleTimeout;
    }

    public long getHttpClientConnectionTimeout() {
        return httpClientConnectionTimeout;
    }

    /**
     * Timeout in milliseconds for the Jetty HttpClient to open a connection to the Salesforce server (or to the proxy).
     * 0 means no timeout.
     */
    public void setHttpClientConnectionTimeout(long httpClientConnectionTimeout) {
        this.httpClientConnectionTimeout = httpClientConnectionTimeout;
    }

    public long getHttpRequestTimeout() {
        return httpRequestTimeout;
    }

    /**
     * Total timeout in milliseconds of each request and response exchange of the Salesforce REST, Bulk, Composite,
     * Analytics and raw API calls, and of the login and logout requests. 0 or a negative value means no timeout. It
     * does not apply to the Streaming API and Pub/Sub API.
     */
    public void setHttpRequestTimeout(long httpRequestTimeout) {
        this.httpRequestTimeout = httpRequestTimeout;
    }

    public Integer getHttpMaxContentLength() {
        return httpMaxContentLength;
    }

    /**
     * Maximum size in bytes of the body of a Salesforce API response, which the component buffers in memory; a larger
     * response fails. When not set, 4194304 (4 MB) is used.
     */
    public void setHttpMaxContentLength(Integer httpMaxContentLength) {
        this.httpMaxContentLength = httpMaxContentLength;
    }

    public Integer getHttpRequestBufferSize() {
        return httpRequestBufferSize;
    }

    /**
     * Size in bytes of the buffer that the Jetty HttpClient writes the request line and headers into; a larger value
     * also raises the maximum size of the request headers. Increase it for long SOQL queries, which are sent in the
     * URL.
     */
    public void setHttpRequestBufferSize(Integer httpRequestBufferSize) {
        this.httpRequestBufferSize = httpRequestBufferSize;
    }

    public String getHttpProxyHost() {
        return httpProxyHost;
    }

    /**
     * Host name of the HTTP (or SOCKS4) proxy that the Jetty HttpClient connects through. The proxy is used only when
     * httpProxyPort is set as well. It does not apply to the Pub/Sub API.
     */
    public void setHttpProxyHost(String httpProxyHost) {
        this.httpProxyHost = httpProxyHost;
    }

    public Integer getHttpProxyPort() {
        return httpProxyPort;
    }

    /**
     * Port of the HTTP (or SOCKS4) proxy. The proxy is used only when httpProxyHost is set as well.
     */
    public void setHttpProxyPort(Integer httpProxyPort) {
        this.httpProxyPort = httpProxyPort;
    }

    public String getHttpProxyUsername() {
        return httpProxyUsername;
    }

    /**
     * User name to authenticate to the proxy with, used together with httpProxyPassword. Both httpProxyAuthUri and
     * httpProxyRealm are then required.
     */
    public void setHttpProxyUsername(String httpProxyUsername) {
        this.httpProxyUsername = httpProxyUsername;
    }

    public String getHttpProxyPassword() {
        return httpProxyPassword;
    }

    /**
     * Password to authenticate to the proxy with, used together with httpProxyUsername.
     */
    public void setHttpProxyPassword(String httpProxyPassword) {
        this.httpProxyPassword = httpProxyPassword;
    }

    public boolean isHttpProxySocks4() {
        return httpProxySocks4;
    }

    /**
     * If true, the proxy is a SOCKS4 proxy instead of an HTTP proxy.
     */
    public void setHttpProxySocks4(boolean isHttpProxySocks4) {
        this.httpProxySocks4 = isHttpProxySocks4;
    }

    public boolean isHttpProxySecure() {
        return httpProxySecure;
    }

    /**
     * Whether the connection to the proxy itself uses TLS. Set it to false for a proxy that accepts plain (non-TLS)
     * connections; the connections to Salesforce through the proxy use TLS either way.
     */
    public void setHttpProxySecure(boolean isHttpProxySecure) {
        this.httpProxySecure = isHttpProxySecure;
    }

    public Set<String> getHttpProxyIncludedAddresses() {
        return httpProxyIncludedAddresses;
    }

    /**
     * Destinations to send through the proxy, each a host or host:port that must match the destination exactly (no
     * wildcards). When empty, every destination goes through the proxy, except the excluded ones.
     */
    public void setHttpProxyIncludedAddresses(Set<String> httpProxyIncludedAddresses) {
        this.httpProxyIncludedAddresses = httpProxyIncludedAddresses;
    }

    public Set<String> getHttpProxyExcludedAddresses() {
        return httpProxyExcludedAddresses;
    }

    /**
     * Destinations not to send through the proxy, each a host or host:port that must match the destination exactly (no
     * wildcards). An excluded destination is not proxied even when it is also included.
     */
    public void setHttpProxyExcludedAddresses(Set<String> httpProxyExcludedAddresses) {
        this.httpProxyExcludedAddresses = httpProxyExcludedAddresses;
    }

    public String getHttpProxyAuthUri() {
        return httpProxyAuthUri;
    }

    /**
     * URI of the proxy that the proxy credentials apply to: the Jetty HttpClient sends them only to a proxy with the
     * same scheme, host and port, so give http://host:port, or https://host:port when httpProxySecure is true, without
     * a path. Required when httpProxyUsername and httpProxyPassword are set.
     */
    public void setHttpProxyAuthUri(String httpProxyAuthUri) {
        this.httpProxyAuthUri = httpProxyAuthUri;
    }

    public String getHttpProxyRealm() {
        return httpProxyRealm;
    }

    /**
     * Realm that the proxy credentials apply to: it must match the realm in the Basic or Digest challenge (the
     * Proxy-Authenticate header) of the proxy. The credentials are sent in answer to that challenge, not preemptively.
     * Required when httpProxyUsername and httpProxyPassword are set.
     */
    public void setHttpProxyRealm(String httpProxyRealm) {
        this.httpProxyRealm = httpProxyRealm;
    }

    public boolean isHttpProxyUseDigestAuth() {
        return httpProxyUseDigestAuth;
    }

    /**
     * If true, the proxy credentials are used for Digest authentication, otherwise for Basic authentication.
     */
    public void setHttpProxyUseDigestAuth(boolean httpProxyUseDigestAuth) {
        this.httpProxyUseDigestAuth = httpProxyUseDigestAuth;
    }

    public boolean isPubsubAllowUseSystemProxy() {
        return pubsubAllowUseSystemProxy;
    }

    /**
     * Whether the Pub/Sub API gRPC client may connect through the proxy that the default java.net.ProxySelector of the
     * JVM returns for the Pub/Sub host (for example from the https.proxyHost and https.proxyPort system properties). If
     * false, it connects directly. The httpProxy options do not apply to the Pub/Sub API.
     */
    public void setPubsubAllowUseSystemProxy(boolean pubsubAllowUseSystemProxy) {
        this.pubsubAllowUseSystemProxy = pubsubAllowUseSystemProxy;
    }

    public int getWorkerPoolSize() {
        return workerPoolSize;
    }

    /**
     * Core number of threads of the pool on which the HTTP client that the component creates runs the response
     * callbacks of the Salesforce API calls, the login retries and the Streaming API (CometD) listeners. Not used when
     * a custom httpClient is set.
     */
    public void setWorkerPoolSize(int workerPoolSize) {
        this.workerPoolSize = workerPoolSize;
    }

    public int getWorkerPoolMaxSize() {
        return workerPoolMaxSize;
    }

    /**
     * Maximum number of threads of the pool on which the HTTP client that the component creates runs the response
     * callbacks of the Salesforce API calls, the login retries and the Streaming API (CometD) listeners. Not used when
     * a custom httpClient is set.
     */
    public void setWorkerPoolMaxSize(int workerPoolMaxSize) {
        this.workerPoolMaxSize = workerPoolMaxSize;
    }

    public String getPackages() {
        return packages;
    }

    /**
     * Comma-separated list of Java packages to scan for the DTO classes generated by camel-salesforce-maven-plugin, so
     * that an SObject name given in sObjectName or in a header maps to its DTO class. Without it, give the DTO class
     * with sObjectClass, or use rawPayload=true.
     */
    public void setPackages(String packages) {
        this.packages = packages;
    }

    public String[] getPackagesAsArray() {
        if (packages != null) {
            return packages.split(",");
        } else {
            return null;
        }
    }

    public int getInitialReplyIdTimeout() {
        return initialReplyIdTimeout;
    }

    /**
     * Deprecated: has no effect, as nothing reads it. It was the time in seconds to validate a custom pubSubReplayId
     * when a Pub/Sub API consumer starts.
     */
    public void setInitialReplyIdTimeout(int initialReplyIdTimeout) {
        this.initialReplyIdTimeout = initialReplyIdTimeout;
    }

    public boolean isConsumerWorkerPoolEnabled() {
        return consumerWorkerPoolEnabled;
    }

    /**
     * Whether the subscribe and pubSubSubscribe consumers hand each received event to a thread pool, so that events are
     * routed in parallel (and can complete out of order), instead of routing them on the thread that received them.
     * Each consumer creates its own pool of consumerWorkerPoolSize to consumerWorkerPoolMaxSize threads. Default for
     * the endpoints of this component.
     */
    public void setConsumerWorkerPoolEnabled(boolean consumerWorkerPoolEnabled) {
        this.consumerWorkerPoolEnabled = consumerWorkerPoolEnabled;
    }

    public ExecutorService getConsumerWorkerPoolExecutorService() {
        return consumerWorkerPoolExecutorService;
    }

    /**
     * Thread pool that the subscribe and pubSubSubscribe consumers hand each received event to, so that events are
     * routed in parallel. It is used even when consumerWorkerPoolEnabled is false, and Camel does not shut it down.
     * Default for the endpoints of this component.
     */
    public void setConsumerWorkerPoolExecutorService(ExecutorService consumerWorkerPoolExecutorService) {
        this.consumerWorkerPoolExecutorService = consumerWorkerPoolExecutorService;
    }

    public int getConsumerWorkerPoolSize() {
        return consumerWorkerPoolSize;
    }

    /**
     * Core number of threads of the pool that each subscribe or pubSubSubscribe consumer creates when
     * consumerWorkerPoolEnabled is true. Default for the endpoints of this component.
     */
    public void setConsumerWorkerPoolSize(int consumerWorkerPoolSize) {
        this.consumerWorkerPoolSize = consumerWorkerPoolSize;
    }

    public int getConsumerWorkerPoolMaxSize() {
        return consumerWorkerPoolMaxSize;
    }

    /**
     * Maximum number of threads of the pool that each subscribe or pubSubSubscribe consumer creates when
     * consumerWorkerPoolEnabled is true. Default for the endpoints of this component.
     */
    public void setConsumerWorkerPoolMaxSize(int consumerWorkerPoolMaxSize) {
        this.consumerWorkerPoolMaxSize = consumerWorkerPoolMaxSize;
    }

    public SalesforceSession getSession() {
        return session;
    }

    public Map<String, Class<?>> getClassMap() {
        return classMap;
    }

    public Map<String, Class<?>> getEventClassMap() {
        return eventClassMap;
    }

    public RestClient createRestClientFor(final SalesforceEndpoint endpoint) throws SalesforceException {
        final SalesforceEndpointConfig endpointConfig = endpoint.getConfiguration();

        return createRestClientFor(endpointConfig);
    }

    RestClient createRestClientFor(SalesforceEndpointConfig endpointConfig) throws SalesforceException {
        final String version = endpointConfig.getApiVersion();

        return new DefaultRestClient(getHttpClientFor(endpointConfig), version, session, loginConfig);
    }

    RestClient createRestClient(final Map<String, Object> properties) throws Exception {
        final SalesforceEndpointConfig modifiedConfig = Optional.ofNullable(config).map(SalesforceEndpointConfig::copy)
                .orElseGet(() -> new SalesforceEndpointConfig());
        final CamelContext camelContext = getCamelContext();

        PropertyBindingSupport.bindProperties(camelContext, modifiedConfig, properties);

        return createRestClientFor(modifiedConfig);
    }

    static RestClient createRestClient(final CamelContext camelContext, final Map<String, Object> properties) throws Exception {

        final SalesforceEndpointConfig config = new SalesforceEndpointConfig();
        // let's work with a copy so original properties are intact
        PropertyBindingSupport.bindProperties(camelContext, config, new HashMap<>(properties));

        final SalesforceLoginConfig loginConfig = new SalesforceLoginConfig();
        // let's work with a copy so original properties are intact
        PropertyBindingSupport.bindProperties(camelContext, loginConfig, new HashMap<>(properties));

        final SSLContextParameters sslContextParameters
                = Optional.ofNullable(camelContext.getSSLContextParameters()).orElseGet(() -> new SSLContextParameters());
        // let's work with a copy so original properties are intact
        PropertyBindingSupport.bindProperties(camelContext, sslContextParameters, new HashMap<>(properties));

        final SslContextFactory.Client sslContextFactory = new SslContextFactory.Client();
        sslContextFactory.setSslContext(sslContextParameters.createSSLContext(camelContext));

        final SalesforceHttpClient httpClient
                = createHttpClient("SalesforceComponent", sslContextFactory, camelContext, 10, 20);
        setupHttpClient(httpClient, camelContext, properties);

        final SalesforceSession session = new SalesforceSession(camelContext, httpClient, httpClient.getTimeout(), loginConfig);
        httpClient.setSession(session);

        return new DefaultRestClient(httpClient, config.getApiVersion(), session, loginConfig);
    }

    public RawClient createRawClientFor(SalesforceEndpoint endpoint) throws SalesforceException {
        return new DefaultRawClient(getHttpClientFor(endpoint.getConfiguration()), "", session, loginConfig);
    }

    private SalesforceHttpClient getHttpClientFor(SalesforceEndpointConfig endpointConfig) {
        final SalesforceHttpClient endpointHttpClient = endpointConfig.getHttpClient();
        return endpointHttpClient != null ? endpointHttpClient : httpClient;
    }

    static SalesforceHttpClient createHttpClient(
            Object source, final SslContextFactory.Client sslContextFactory, final CamelContext context, int workerPoolSize,
            int workerPoolMaxSize) {
        SecurityUtils.adaptToIBMCipherNames(sslContextFactory);

        final SalesforceHttpClient httpClient = new SalesforceHttpClient(
                context, context.getExecutorServiceManager().newThreadPool(source, "SalesforceHttpClient", workerPoolSize,
                        workerPoolMaxSize),
                sslContextFactory);
        // default settings, use httpClientProperties to set other
        // properties
        httpClient.setConnectTimeout(CONNECTION_TIMEOUT);
        httpClient.setIdleTimeout(IDLE_TIMEOUT);

        return httpClient;
    }

    static SalesforceHttpClient setupHttpClient(
            final SalesforceHttpClient httpClient, final CamelContext camelContext,
            final Map<String, Object> httpClientProperties)
            throws Exception {

        if (httpClientProperties == null || httpClientProperties.isEmpty()) {
            return httpClient;
        }

        // set HTTP client parameters
        final TypeConverter typeConverter = camelContext.getTypeConverter();
        final Long httpConnectionTimeout
                = typeConverter.convertTo(Long.class, httpClientProperties.get(HTTP_CONNECTION_TIMEOUT));
        final Long httpIdleTimeout = typeConverter.convertTo(Long.class, httpClientProperties.get(HTTP_IDLE_TIMEOUT));
        final Long httpRequestTimeout = typeConverter.convertTo(Long.class, httpClientProperties.get(HTTP_REQUEST_TIMEOUT));
        final Integer maxContentLength
                = typeConverter.convertTo(Integer.class, httpClientProperties.get(HTTP_MAX_CONTENT_LENGTH));
        Integer requestBufferSize
                = typeConverter.convertTo(Integer.class, httpClientProperties.get(HTTP_REQUEST_BUFFER_SIZE));
        if (requestBufferSize == null) {
            requestBufferSize = REQUEST_BUFFER_SIZE;
        }

        final String httpProxyHost = typeConverter.convertTo(String.class, httpClientProperties.get(HTTP_PROXY_HOST));
        final Integer httpProxyPort = typeConverter.convertTo(Integer.class, httpClientProperties.get(HTTP_PROXY_PORT));
        final boolean isHttpProxySocks4
                = typeConverter.convertTo(boolean.class, httpClientProperties.get(HTTP_PROXY_IS_SOCKS4));
        final boolean isHttpProxySecure
                = typeConverter.convertTo(boolean.class, httpClientProperties.get(HTTP_PROXY_IS_SECURE));
        @SuppressWarnings("unchecked")
        final Set<String> httpProxyIncludedAddresses = (Set<String>) httpClientProperties.get(HTTP_PROXY_INCLUDE);
        @SuppressWarnings("unchecked")
        final Set<String> httpProxyExcludedAddresses = (Set<String>) httpClientProperties.get(HTTP_PROXY_EXCLUDE);
        final String httpProxyUsername = typeConverter.convertTo(String.class, httpClientProperties.get(HTTP_PROXY_USERNAME));
        final String httpProxyPassword = typeConverter.convertTo(String.class, httpClientProperties.get(HTTP_PROXY_PASSWORD));
        final String httpProxyAuthUri = typeConverter.convertTo(String.class, httpClientProperties.get(HTTP_PROXY_AUTH_URI));
        final String httpProxyRealm = typeConverter.convertTo(String.class, httpClientProperties.get(HTTP_PROXY_REALM));
        final boolean httpProxyUseDigestAuth
                = typeConverter.convertTo(boolean.class, httpClientProperties.get(HTTP_PROXY_USE_DIGEST_AUTH));

        // set HTTP timeout settings
        if (httpIdleTimeout != null) {
            httpClient.setIdleTimeout(httpIdleTimeout);
        }
        if (httpConnectionTimeout != null) {
            httpClient.setConnectTimeout(httpConnectionTimeout);
        }
        if (maxContentLength != null) {
            httpClient.setMaxContentLength(maxContentLength);
        }
        if (httpRequestTimeout != null) {
            httpClient.setTimeout(httpRequestTimeout);
        }
        httpClient.setRequestBufferSize(requestBufferSize);

        // set the bean properties last, as they take precedence over the component options and the defaults above
        PropertyBindingSupport.bindProperties(camelContext, httpClient, new HashMap<>(httpClientProperties));

        // set HTTP proxy settings
        if (httpProxyHost != null && httpProxyPort != null) {
            Origin.Address proxyAddress = new Origin.Address(httpProxyHost, httpProxyPort);
            ProxyConfiguration.Proxy proxy;
            if (isHttpProxySocks4) {
                proxy = new Socks4Proxy(proxyAddress, isHttpProxySecure);
            } else {
                proxy = new HttpProxy(proxyAddress, isHttpProxySecure);
            }
            if (httpProxyIncludedAddresses != null && !httpProxyIncludedAddresses.isEmpty()) {
                proxy.getIncludedAddresses().addAll(httpProxyIncludedAddresses);
            }
            if (httpProxyExcludedAddresses != null && !httpProxyExcludedAddresses.isEmpty()) {
                proxy.getExcludedAddresses().addAll(httpProxyExcludedAddresses);
            }
            httpClient.getProxyConfiguration().addProxy(proxy);
        }
        if (httpProxyUsername != null && httpProxyPassword != null) {
            StringHelper.notEmpty(httpProxyAuthUri, "httpProxyAuthUri");
            StringHelper.notEmpty(httpProxyRealm, "httpProxyRealm");

            final Authentication authentication;
            if (httpProxyUseDigestAuth) {
                authentication = new DigestAuthentication(
                        new URI(httpProxyAuthUri), httpProxyRealm, httpProxyUsername, httpProxyPassword);
            } else {
                authentication = new BasicAuthentication(
                        new URI(httpProxyAuthUri), httpProxyRealm, httpProxyUsername, httpProxyPassword);
            }
            httpClient.getAuthenticationStore().addAuthentication(authentication);
        }
        return httpClient;
    }

    private static void defineComponentPropertiesIn(
            final Map<String, Object> httpClientProperties, final SalesforceComponent salesforce) {
        putValueIfGivenTo(httpClientProperties, HTTP_IDLE_TIMEOUT, salesforce::getHttpClientIdleTimeout);
        putValueIfGivenTo(httpClientProperties, HTTP_CONNECTION_TIMEOUT, salesforce::getHttpClientConnectionTimeout);
        putValueIfGivenTo(httpClientProperties, HTTP_REQUEST_TIMEOUT, salesforce::getHttpRequestTimeout);

        putValueIfGivenTo(httpClientProperties, HTTP_PROXY_HOST, salesforce::getHttpProxyHost);
        putValueIfGivenTo(httpClientProperties, HTTP_PROXY_PORT, salesforce::getHttpProxyPort);
        putValueIfGivenTo(httpClientProperties, HTTP_PROXY_INCLUDE, salesforce::getHttpProxyIncludedAddresses);
        putValueIfGivenTo(httpClientProperties, HTTP_PROXY_EXCLUDE, salesforce::getHttpProxyExcludedAddresses);
        putValueIfGivenTo(httpClientProperties, HTTP_PROXY_USERNAME, salesforce::getHttpProxyUsername);
        putValueIfGivenTo(httpClientProperties, HTTP_PROXY_PASSWORD, salesforce::getHttpProxyPassword);
        putValueIfGivenTo(httpClientProperties, HTTP_PROXY_REALM, salesforce::getHttpProxyRealm);
        putValueIfGivenTo(httpClientProperties, HTTP_PROXY_AUTH_URI, salesforce::getHttpProxyAuthUri);
        putValueIfGivenTo(httpClientProperties, HTTP_MAX_CONTENT_LENGTH, salesforce::getHttpMaxContentLength);
        putValueIfGivenTo(httpClientProperties, HTTP_REQUEST_BUFFER_SIZE, salesforce::getHttpRequestBufferSize);

        if (ObjectHelper.isNotEmpty(salesforce.getHttpProxyHost())) {
            // let's not put `false` values in client properties if no proxy is
            // used
            putValueIfGivenTo(httpClientProperties, HTTP_PROXY_IS_SOCKS4, salesforce::isHttpProxySocks4);
            putValueIfGivenTo(httpClientProperties, HTTP_PROXY_IS_SECURE, salesforce::isHttpProxySecure);
            putValueIfGivenTo(httpClientProperties, HTTP_PROXY_USE_DIGEST_AUTH, salesforce::isHttpProxyUseDigestAuth);
        }
    }

    private static void putValueIfGivenTo(
            final Map<String, Object> properties, final String key, final Supplier<Object> valueSupplier) {
        final Object value = valueSupplier.get();
        if (ObjectHelper.isNotEmpty(value)) {
            properties.putIfAbsent(key, value);
        }
    }
}
