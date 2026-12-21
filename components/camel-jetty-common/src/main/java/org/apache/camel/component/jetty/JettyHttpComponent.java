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
package org.apache.camel.component.jetty;

import java.io.File;
import java.io.IOException;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.net.URI;
import java.net.URISyntaxException;
import java.security.GeneralSecurityException;
import java.util.ArrayList;
import java.util.EventListener;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

import jakarta.servlet.Filter;
import jakarta.servlet.MultipartConfigElement;
import jakarta.servlet.RequestDispatcher;

import javax.management.MBeanServer;

import org.apache.camel.CamelContext;
import org.apache.camel.Consumer;
import org.apache.camel.Endpoint;
import org.apache.camel.Processor;
import org.apache.camel.RuntimeCamelException;
import org.apache.camel.SSLContextParametersAware;
import org.apache.camel.http.common.CamelServlet;
import org.apache.camel.http.common.HttpBinding;
import org.apache.camel.http.common.HttpCommonComponent;
import org.apache.camel.http.common.HttpCommonEndpoint;
import org.apache.camel.http.common.HttpConfiguration;
import org.apache.camel.http.common.HttpConsumer;
import org.apache.camel.http.common.HttpRestServletResolveConsumerStrategy;
import org.apache.camel.spi.HeaderFilterStrategy;
import org.apache.camel.spi.ManagementAgent;
import org.apache.camel.spi.ManagementStrategy;
import org.apache.camel.spi.Metadata;
import org.apache.camel.spi.RestApiConsumerFactory;
import org.apache.camel.spi.RestConfiguration;
import org.apache.camel.spi.RestConsumerFactory;
import org.apache.camel.support.CamelContextHelper;
import org.apache.camel.support.RestComponentHelper;
import org.apache.camel.support.jsse.SSLContextParameters;
import org.apache.camel.support.service.ServiceHelper;
import org.apache.camel.util.FileUtil;
import org.apache.camel.util.ObjectHelper;
import org.apache.camel.util.PropertiesHelper;
import org.apache.camel.util.StringHelper;
import org.apache.camel.util.URISupport;
import org.apache.camel.util.UnsafeUriCharactersEncoder;
import org.apache.camel.util.function.ThrowingRunnable;
import org.eclipse.jetty.ee10.servlet.FilterHolder;
import org.eclipse.jetty.ee10.servlet.ServletContextHandler;
import org.eclipse.jetty.ee10.servlet.ServletHolder;
import org.eclipse.jetty.ee10.servlet.SessionHandler;
import org.eclipse.jetty.ee10.servlets.CrossOriginFilter;
import org.eclipse.jetty.http.HttpStatus;
import org.eclipse.jetty.jmx.MBeanContainer;
import org.eclipse.jetty.server.*;
import org.eclipse.jetty.server.handler.ContextHandlerCollection;
import org.eclipse.jetty.server.handler.ErrorHandler;
import org.eclipse.jetty.util.Callback;
import org.eclipse.jetty.util.component.Container;
import org.eclipse.jetty.util.ssl.SslContextFactory;
import org.eclipse.jetty.util.thread.QueuedThreadPool;
import org.eclipse.jetty.util.thread.ThreadPool;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * An HttpComponent which starts an embedded Jetty for to handle consuming from the http endpoints.
 */
public abstract class JettyHttpComponent extends HttpCommonComponent
        implements RestConsumerFactory, RestApiConsumerFactory, SSLContextParametersAware {
    public static final String TMP_DIR = "CamelJettyTempDir";

    protected static final Map<String, ConnectorRef> CONNECTORS = new ConcurrentHashMap<>();

    private static final Logger LOG = LoggerFactory.getLogger(JettyHttpComponent.class);
    private static final String JETTY_SSL_KEYSTORE = "org.eclipse.jetty.ssl.keystore";
    private static final String JETTY_SSL_KEYPASSWORD = "org.eclipse.jetty.ssl.keypassword";
    private static final String JETTY_SSL_PASSWORD = "org.eclipse.jetty.ssl.password";

    protected String sslKeyPassword;
    protected String sslPassword;
    protected String sslKeystore;
    protected Map<Integer, ServerConnector> sslSocketConnectors;
    protected Map<Integer, ServerConnector> socketConnectors;
    protected Map<String, Object> sslSocketConnectorProperties;
    protected Map<String, Object> socketConnectorProperties;
    protected Integer minThreads;
    protected Integer maxThreads;
    protected ThreadPool threadPool;
    protected MBeanContainer mbContainer;
    protected boolean enableJmx;
    protected Long continuationTimeout;
    protected boolean useContinuation = true;
    protected SSLContextParameters sslContextParameters;
    protected boolean useGlobalSslContextParameters;
    protected Integer requestBufferSize;
    protected Integer requestHeaderSize;
    protected Integer responseBufferSize;
    protected Integer responseHeaderSize;
    protected String proxyHost;
    protected ErrorHandler errorHandler;
    protected boolean useXForwardedForHeader;
    private Integer proxyPort;
    private boolean sendServerVersion = true;
    private String filesLocation;
    private Long maxFileSize = -1L;
    private Long maxRequestSize = -1L;
    private Integer fileSizeThreshold = 0;
    protected SecureRequestCustomizer secureRequestCustomizer;

    protected JettyHttpComponent() {
    }

    static class ConnectorRef {
        final Server server;
        final ServerConnector connector;
        final CamelServlet servlet;
        // the thread pool created for this server from minThreads / maxThreads, stopped with the server
        final QueuedThreadPool threadPool;
        // the SSLContextParameters the connector was created with (null when none)
        final SSLContextParameters sslContextParameters;
        // whether the connector is one of sslSocketConnectors or socketConnectors, which do not use the
        // SSLContextParameters of the endpoints
        final boolean configuredConnector;
        int refCount;

        ConnectorRef(Server server, ServerConnector connector, CamelServlet servlet, QueuedThreadPool threadPool,
                     SSLContextParameters sslContextParameters, boolean configuredConnector) {
            this.server = server;
            this.connector = connector;
            this.servlet = servlet;
            this.threadPool = threadPool;
            this.sslContextParameters = sslContextParameters;
            this.configuredConnector = configuredConnector;
            increment();
        }

        public int increment() {
            return ++refCount;
        }

        public int decrement() {
            return --refCount;
        }

        public int getRefCount() {
            return refCount;
        }

        public ServerConnector getConnector() {
            return connector;
        }
    }

    @Override
    protected Endpoint createEndpoint(String uri, String remaining, Map<String, Object> parameters) throws Exception {

        // must extract well known parameters before we create the endpoint
        List<Handler> handlerList = resolveAndRemoveReferenceListParameter(parameters, "handlers", Handler.class);
        HttpBinding binding = resolveAndRemoveReferenceParameter(parameters, "httpBindingRef", HttpBinding.class);
        if (binding != null) {
            // TODO: remove httpBindingRef in the future
            LOG.warn("Using httpBindingRef is deprecated, use httpBinding=#beanId instead");
        }
        Boolean enableJmx = getAndRemoveParameter(parameters, "enableJmx", Boolean.class);
        Boolean enableMultipartFilter = getAndRemoveParameter(parameters, "enableMultipartFilter",
                Boolean.class, true);
        Filter multipartFilter = resolveAndRemoveReferenceParameter(parameters, "multipartFilterRef", Filter.class);
        if (binding != null) {
            // TODO: remove multipartFilterRef in the future
            LOG.warn("Using multipartFilterRef is deprecated, use multipartFilter=#beanId instead");
        }
        List<Filter> filters = resolveAndRemoveReferenceListParameter(parameters, "filters", Filter.class);
        Boolean enableCors = getAndRemoveParameter(parameters, "enableCORS", Boolean.class, false);
        HeaderFilterStrategy headerFilterStrategy
                = resolveAndRemoveReferenceParameter(parameters, "headerFilterStrategy", HeaderFilterStrategy.class);
        SSLContextParameters sslContextParameters
                = resolveAndRemoveReferenceParameter(parameters, "sslContextParameters", SSLContextParameters.class);
        SSLContextParameters ssl = sslContextParameters != null ? sslContextParameters : this.sslContextParameters;
        ssl = ssl != null ? ssl : retrieveGlobalSslContextParameters();
        String proxyHost = getAndRemoveParameter(parameters, "proxyHost", String.class, getProxyHost());
        Integer proxyPort = getAndRemoveParameter(parameters, "proxyPort", Integer.class, getProxyPort());
        Boolean async = getAndRemoveParameter(parameters, "async", Boolean.class);
        boolean muteException = getAndRemoveParameter(parameters, "muteException", boolean.class, isMuteException());
        String filesLocation = getAndRemoveParameter(parameters, "filesLocation", String.class, getFilesLocation());
        Integer fileSizeThreshold
                = getAndRemoveParameter(parameters, "fileSizeThreshold", Integer.class, getFileSizeThreshold());
        Long maxFileSize = getAndRemoveParameter(parameters, "maxFileSize", Long.class, getMaxFileSize());
        Long maxRequestSize = getAndRemoveParameter(parameters, "maxRequestSize", Long.class, getMaxRequestSize());

        // extract filterInit. parameters
        Map filterInitParameters = PropertiesHelper.extractProperties(parameters, "filterInit.");
        if (Boolean.TRUE.equals(enableCors)) {
            // has to happen before the map is handed to the endpoint below, which is skipped when it is empty
            applyCorsDefaults(filterInitParameters);
        }

        URI addressUri = new URI(UnsafeUriCharactersEncoder.encodeHttpURI(remaining));
        URI endpointUri = URISupport.createRemainingURI(addressUri, parameters);
        // need to keep the httpMethodRestrict parameter for the endpointUri
        String httpMethodRestrict = getAndRemoveParameter(parameters, "httpMethodRestrict", String.class);
        // restructure uri to be based on the parameters left as we dont want to include the Camel internal options
        URI httpUri = URISupport.createRemainingURI(addressUri, parameters);
        // create endpoint after all known parameters have been extracted from parameters

        // include component scheme in the uri
        String scheme = StringHelper.before(uri, ":");
        endpointUri = new URI(scheme + ":" + endpointUri);

        JettyHttpEndpoint endpoint = createEndpoint(endpointUri, httpUri);
        if (async != null) {
            endpoint.setAsync(async);
        }
        endpoint.setMuteException(muteException);

        if (headerFilterStrategy != null) {
            endpoint.setHeaderFilterStrategy(headerFilterStrategy);
        } else {
            setEndpointHeaderFilterStrategy(endpoint);
        }
        // setup the proxy host and proxy port
        if (proxyHost != null) {
            endpoint.setProxyHost(proxyHost);
            endpoint.setProxyPort(proxyPort);
        }
        if (!filterInitParameters.isEmpty()) {
            endpoint.setFilterInitParameters(filterInitParameters);
        }
        if (!handlerList.isEmpty()) {
            endpoint.setHandlers(handlerList);
        }
        // prefer to use endpoint configured over component configured
        if (binding == null) {
            // fallback to component configured
            binding = getHttpBinding();
        }
        if (binding != null) {
            endpoint.setHttpBinding(binding);
        }
        if (enableJmx != null) {
            endpoint.setEnableJmx(enableJmx);
        } else {
            // set this option based on setting of JettyHttpComponent
            endpoint.setEnableJmx(isEnableJmx());
        }

        endpoint.setEnableMultipartFilter(enableMultipartFilter);
        if (multipartFilter != null) {
            endpoint.setMultipartFilter(multipartFilter);
            endpoint.setEnableMultipartFilter(true);
        }
        if (enableCors) {
            endpoint.setEnableCORS(enableCors);
            if (filters == null) {
                filters = new ArrayList<>(1);
            }
            filters.add(new CrossOriginFilter());
        }
        if (filters != null) {
            endpoint.setFilters(filters);
        }

        if (httpMethodRestrict != null) {
            endpoint.setHttpMethodRestrict(httpMethodRestrict);
        }
        if (ssl != null) {
            endpoint.setSslContextParameters(ssl);
        }
        endpoint.setSendServerVersion(isSendServerVersion());
        endpoint.setFilesLocation(filesLocation);
        endpoint.setFileSizeThreshold(fileSizeThreshold);
        endpoint.setMaxFileSize(maxFileSize);
        endpoint.setMaxRequestSize(maxRequestSize);
        setProperties(endpoint, parameters);

        // re-create http uri after all parameters has been set on the endpoint, as the remainders are for http uri
        httpUri = URISupport.createRemainingURI(addressUri, parameters);
        endpoint.setHttpUri(httpUri);

        return endpoint;
    }

    protected abstract JettyHttpEndpoint createEndpoint(URI endpointUri, URI httpUri) throws URISyntaxException;

    @Override
    public boolean canConnect(HttpConsumer consumer) throws Exception {
        // Make sure that there is a connector for the requested endpoint.
        JettyHttpEndpoint endpoint = (JettyHttpEndpoint) consumer.getEndpoint();
        String connectorKey = getConnectorKey(endpoint);

        ConnectorRef connectorRef = CONNECTORS.get(connectorKey);

        // check if there are already another consumer on the same context-path and if so fail
        if (connectorRef != null) {
            for (Map.Entry<String, HttpConsumer> entry : connectorRef.servlet.getConsumers().entrySet()) {
                String path = entry.getValue().getPath();
                CamelContext camelContext = entry.getValue().getEndpoint().getCamelContext();
                if (consumer.getPath().equals(path)) {
                    // its allowed if they are from the same camel context
                    boolean sameContext = consumer.getEndpoint().getCamelContext() == camelContext;
                    if (!sameContext) {
                        return false;
                    }
                }
            }
        }

        return true;
    }

    /**
     * Connects the URL specified on the endpoint to the specified processor.
     */
    @Override
    public void connect(HttpConsumer consumer) throws Exception {
        // Make sure that there is a connector for the requested endpoint.
        JettyHttpEndpoint endpoint = (JettyHttpEndpoint) consumer.getEndpoint();
        String connectorKey = getConnectorKey(endpoint);

        try {
            CONNECTORS.compute(connectorKey, (cKey, connectorRef) -> {
                try {
                    return connect(consumer, endpoint, cKey, connectorRef);
                } catch (Exception e) {
                    throw new RuntimeCamelException(e);
                }
            });
        } catch (RuntimeCamelException e) {
            throw (Exception) e.getCause();
        }
    }

    private ConnectorRef connect(
            HttpConsumer consumer, JettyHttpEndpoint endpoint, String connectorKey, ConnectorRef connectorRef)
            throws Exception {
        boolean existing = connectorRef != null;
        if (!existing) {
            Server server = createServer();
            ServerConnector connector = getConnector(server, endpoint);
            if ("localhost".equalsIgnoreCase(endpoint.getHttpUri().getHost())) {
                LOG.warn("You use localhost interface! It means that no external connections will be available. "
                         + "Don't you want to use 0.0.0.0 instead (all network interfaces)? {}",
                        endpoint);
            }
            if (endpoint.isEnableJmx()) {
                enableJmx(server);
            }
            server.addConnector(connector);

            connectorRef = new ConnectorRef(
                    server, connector,
                    createServletForConnector(server, connector, endpoint.getHandlers(), endpoint),
                    ownThreadPool(server), endpoint.getSslContextParameters(), isConfiguredConnector(connector));
            // must enable session before we start
            if (endpoint.isSessionSupport()) {
                enableSessionSupport(connectorRef.server, connectorKey);
            }
            connectorRef.server.start();

            LOG.debug("Adding connector key: {} -> {}", connectorKey, connectorRef);
        } else {
            LOG.debug("Using existing connector key: {} -> {}", connectorKey, connectorRef);
            validateSslContextParameters(endpoint, connectorKey, connectorRef);

            // check if there are any new handlers, and if so then we need to re-start the server
            if (endpoint.getHandlers() != null && !endpoint.getHandlers().isEmpty()) {
                List<Handler> existingHandlers = new ArrayList<>();
                if (connectorRef.server.getHandlers() != null && !connectorRef.server.getHandlers().isEmpty()) {
                    existingHandlers = connectorRef.server.getHandlers();
                }
                List<Handler> newHandlers = new ArrayList<>(endpoint.getHandlers());
                boolean changed = !existingHandlers.containsAll(newHandlers) && !newHandlers.containsAll(existingHandlers);
                if (changed) {
                    LOG.debug("Restarting Jetty server due to adding new Jetty Handlers: {}", newHandlers);
                    connectorRef.server.stop();
                    addJettyHandlers(connectorRef.server, endpoint.getHandlers());
                    connectorRef.server.start();
                }
            }
            // check the session support
            if (endpoint.isSessionSupport()) {
                enableSessionSupport(connectorRef.server, connectorKey);
            }
        }

        if (endpoint.isEnableMultipartFilter()) {
            enableMultipartFilter(endpoint, connectorRef.server);
        }

        if (endpoint.getFilters() != null && !endpoint.getFilters().isEmpty()) {
            setFilters(endpoint, connectorRef.server);
        }
        connectorRef.servlet.connect(consumer);
        if (existing) {
            // ref track the connector, once the consumer is connected (disconnect only releases a connected consumer)
            connectorRef.increment();
        }

        return connectorRef;
    }

    /**
     * All consumers on the same host and port are served by the one connector that the first consumer created, so a
     * consumer with other SSLContextParameters would not be served with its own SSL configuration.
     */
    private static void validateSslContextParameters(
            JettyHttpEndpoint endpoint, String connectorKey, ConnectorRef connectorRef) {
        if (connectorRef.configuredConnector) {
            // the connector is configured by sslSocketConnectors or socketConnectors, which do not use the
            // SSLContextParameters of the endpoints
            return;
        }
        SSLContextParameters connectorSslContextParameters = connectorRef.sslContextParameters;
        SSLContextParameters endpointSslContextParameters = endpoint.getSslContextParameters();
        if (endpointSslContextParameters != connectorSslContextParameters) {
            String created;
            if (connectorSslContextParameters == null) {
                created = "without sslContextParameters";
            } else if (endpointSslContextParameters == null) {
                created = "with sslContextParameters";
            } else {
                created = "with other sslContextParameters";
            }
            throw new IllegalArgumentException(
                    "Cannot start the consumer for " + URISupport.sanitizeUri(endpoint.getEndpointUri())
                                               + " because the Jetty connector on " + connectorKey + " was created "
                                               + created + ". All consumers on the same host and port must use the same"
                                               + " SSLContextParameters instance, or none.");
        }
    }

    private boolean isConfiguredConnector(ServerConnector connector) {
        return sslSocketConnectors != null && sslSocketConnectors.containsValue(connector)
                || socketConnectors != null && socketConnectors.containsValue(connector);
    }

    private void enableJmx(Server server) {
        MBeanContainer containerToRegister = getMbContainer();
        if (containerToRegister != null) {
            LOG.info("Jetty JMX Extensions is enabled");
            addServerMBean(server);
            // Since we may have many Servers running, don't tie the MBeanContainer
            // to a Server lifecycle or we end up closing it while it is still in use.
            //server.addBean(mbContainer);
        }
    }

    private void enableSessionSupport(Server server, String connectorKey) throws Exception {
        ServletContextHandler context = server.getDescendant(ServletContextHandler.class);
        if (context.getSessionHandler() == null) {
            SessionHandler sessionHandler = new SessionHandler();
            if (context.isStarted()) {
                LOG.debug("Restarting Jetty server to enable session support on {}", connectorKey);
                server.stop();
                context.setSessionHandler(sessionHandler);
                server.start();
            } else {
                context.setSessionHandler(sessionHandler);
            }
        }
    }

    /**
     * Supplies the CORS defaults Camel wants, for the init parameters the operator did not set.
     * <p>
     * {@code new CrossOriginFilter()} with no init parameters takes Jetty's own defaults, which are
     * {@code allowedOrigins=*} together with {@code allowCredentials=true}. Since the filter reflects the request's
     * origin rather than sending {@code *}, that is the credentialed any-origin configuration the fetch specification
     * refuses to express - reflection being the usual way around that rule. An option named "enable CORS" should not
     * mean "every origin, with credentials".
     * <p>
     * Credentials therefore default to off. Reflection of the origin is left as it was, so enabling CORS keeps working
     * for requests that carry no credentials; an operator who needs credentialed cross-origin requests sets
     * {@code filterInit.allowCredentials=true} and is expected to name the origins in {@code filterInit.allowedOrigins}
     * at the same time, which is warned about here if they do not.
     */
    private void applyCorsDefaults(Map<String, Object> filterInitParameters) {
        Object configuredCredentials = filterInitParameters.get(CrossOriginFilter.ALLOW_CREDENTIALS_PARAM);
        if (configuredCredentials == null) {
            filterInitParameters.put(CrossOriginFilter.ALLOW_CREDENTIALS_PARAM, "false");
            return;
        }
        Object configuredOrigins = filterInitParameters.get(CrossOriginFilter.ALLOWED_ORIGINS_PARAM);
        if (Boolean.parseBoolean(configuredCredentials.toString())
                && (configuredOrigins == null || "*".equals(configuredOrigins.toString().trim()))) {
            LOG.warn("enableCORS is configured with {}=true and no specific {}."
                     + " Every origin will be able to make credentialed cross-origin requests to this endpoint.",
                    CrossOriginFilter.ALLOW_CREDENTIALS_PARAM, CrossOriginFilter.ALLOWED_ORIGINS_PARAM);
        }
    }

    private void setFilters(JettyHttpEndpoint endpoint, Server server) {
        ServletContextHandler context = server.getDescendant(ServletContextHandler.class);
        List<Filter> filters = endpoint.getFilters();
        for (Filter filter : filters) {
            FilterHolder filterHolder = new FilterHolder();
            if (endpoint.getFilterInitParameters() != null) {
                filterHolder.setInitParameters(endpoint.getFilterInitParameters());
            }
            addFilter(endpoint, filter, filterHolder, context);
        }
    }

    private void addFilter(
            JettyHttpEndpoint endpoint, Filter filter, FilterHolder filterHolder, ServletContextHandler context) {
        addFilter(endpoint, filterHolder, filter, context);
    }

    private void addFilter(ServletContextHandler context, FilterHolder filterHolder, String pathSpec) {
        context.getServletHandler().addFilterWithMapping(filterHolder, pathSpec, 0);
    }

    private void enableMultipartFilter(HttpCommonEndpoint endpoint, Server server) throws Exception {
        ServletContextHandler context = server.getDescendant(ServletContextHandler.class);
        CamelContext camelContext = this.getCamelContext();
        FilterHolder filterHolder = new FilterHolder();
        filterHolder.setInitParameter("deleteFiles", "true");
        if (ObjectHelper.isNotEmpty(camelContext.getGlobalOption(TMP_DIR))) {
            File file = new File(camelContext.getGlobalOption(TMP_DIR));
            if (!file.isDirectory()) {
                throw new RuntimeCamelException(
                        "The temp file directory of camel-jetty is not exists, please recheck it with directory name :"
                                                + camelContext.getGlobalOptions().get(TMP_DIR));
            }
            context.setAttribute("jakarta.servlet.context.tempdir", file);
        }
        // if a filter ref was provided, use it.
        Filter filter = ((JettyHttpEndpoint) endpoint).getMultipartFilter();
        if (filter == null) {
            // if no filter ref was provided, use the default filter
            filter = new MultiPartFilter();
        }
        final String pathSpec = addFilter(endpoint, filterHolder, filter, context);
        LOG.debug("using multipart filter implementation {} for path {}", filter.getClass().getName(), pathSpec);
    }

    private String addFilter(
            HttpCommonEndpoint endpoint, FilterHolder filterHolder, Filter filter, ServletContextHandler context) {
        filterHolder.setFilter(new CamelFilterWrapper(filter));
        String pathSpec = endpoint.getPath();
        if (pathSpec == null || pathSpec.isEmpty()) {
            pathSpec = "/";
        }
        if (endpoint.isMatchOnUriPrefix()) {
            pathSpec = pathSpec.endsWith("/") ? pathSpec + "*" : pathSpec + "/*";
        }
        addFilter(context, filterHolder, pathSpec);
        return pathSpec;
    }

    /**
     * Disconnects the URL specified on the endpoint from the specified processor.
     */
    @Override
    public void disconnect(HttpConsumer consumer) throws Exception {
        // If the connector is not needed anymore then stop it
        HttpCommonEndpoint endpoint = consumer.getEndpoint();
        String connectorKey = getConnectorKey(endpoint);

        // the failure to stop the connector of the last consumer, thrown once the connector is removed
        Exception[] stopFailure = new Exception[1];
        CONNECTORS.computeIfPresent(connectorKey, (cKey, connectorRef) -> {
            if (connectorRef.servlet.getConsumers().get(consumer.getEndpoint().getEndpointUri()) != consumer) {
                // the consumer failed to connect (for example its SSL configuration differs from the connector),
                // so it holds no reference to the connector of the consumers that run on this port
                return connectorRef;
            }
            connectorRef.servlet.disconnect(consumer);
            if (connectorRef.decrement() == 0) {
                // remove the connector even when stopping it fails (for example on an interrupted thread),
                // or the next consumer on this port would reuse a connector that no longer listens
                stopFailure[0] = stopConnector(connectorRef);
                return null;
            }
            return connectorRef;
        });
        if (stopFailure[0] != null) {
            throw stopFailure[0];
        }
    }

    /**
     * Stops the connector, the server and the thread pool of a connector that no consumer uses anymore. Each one is
     * stopped even when stopping another one fails.
     *
     * @return the first failure (with the later ones as suppressed), or null when all stopped
     */
    private Exception stopConnector(ConnectorRef connectorRef) {
        Exception failure = null;
        failure = stopStep(failure, () -> connectorRef.server.removeConnector(connectorRef.connector));
        failure = stopStep(failure, connectorRef.connector::stop);
        failure = stopStep(failure, connectorRef.server::stop);
        // Camel controls the lifecycle of these entities so remove the
        // registered MBeans when Camel is done with the managed objects
        // (once the server is stopped, as disconnect has always done)
        if (mbContainer != null) {
            failure = stopStep(failure, () -> removeServerMBean(connectorRef.server));
        }
        failure = stopStep(failure, () -> stopThreadPool(connectorRef));
        return failure;
    }

    private static Exception stopStep(Exception failure, ThrowingRunnable<Exception> step) {
        try {
            step.run();
        } catch (Exception e) {
            if (failure == null) {
                return e;
            }
            failure.addSuppressed(e);
        }
        return failure;
    }

    private String getConnectorKey(HttpCommonEndpoint endpoint) {
        return endpoint.getProtocol() + ":" + endpoint.getHttpUri().getHost() + ":" + endpoint.getPort();
    }

    // Properties
    // -------------------------------------------------------------------------

    public SecureRequestCustomizer getSecureRequestCustomizer() {
        return secureRequestCustomizer;
    }

    @Metadata(description = "A custom Jetty SecureRequestCustomizer for the TLS connectors that the component creates, for example"
                            + " to configure the SNI host check or HSTS. By default a SecureRequestCustomizer with the Jetty defaults is used.",
              label = "advanced")
    public void setSecureRequestCustomizer(SecureRequestCustomizer secureRequestCustomizer) {
        this.secureRequestCustomizer = secureRequestCustomizer;
    }

    public String getSslKeyPassword() {
        return sslKeyPassword;
    }

    @Metadata(description = "The password of the private key entry in the keystore (the -keypass of keytool), set as the key"
                            + " manager password of the Jetty SslContextFactory. When not set, Jetty uses the keystore password (sslPassword)."
                            + " Only used for https endpoints without SSLContextParameters; the JVM system property"
                            + " org.eclipse.jetty.ssl.keypassword takes precedence.",
              label = "security", security = "secret")
    public void setSslKeyPassword(String sslKeyPassword) {
        this.sslKeyPassword = sslKeyPassword;
    }

    public String getSslPassword() {
        return sslPassword;
    }

    @Metadata(description = "The password of the keystore file (the -storepass of keytool), set as the keystore password of the Jetty"
                            + " SslContextFactory. Only used for https endpoints without SSLContextParameters; the JVM system property"
                            + " org.eclipse.jetty.ssl.password takes precedence.",
              label = "security", security = "secret")
    public void setSslPassword(String sslPassword) {
        this.sslPassword = sslPassword;
    }

    @Metadata(description = "The path or URL of the keystore file (PKCS12 by default) that holds the X.509 certificate and private"
                            + " key of the Jetty server. Only used for https endpoints without SSLContextParameters; the JVM system property"
                            + " org.eclipse.jetty.ssl.keystore takes precedence.",
              label = "security")
    public void setKeystore(String sslKeystore) {
        this.sslKeystore = sslKeystore;
    }

    public String getKeystore() {
        return sslKeystore;
    }

    public ErrorHandler getErrorHandler() {
        return errorHandler;
    }

    @Metadata(description = "A custom Jetty ErrorHandler for the Jetty servers that the component creates, which writes the error"
                            + " responses that Jetty generates itself (for example 404 or a timeout). By default Camel uses an ErrorHandler"
                            + " that sends no exception details and answers 504 Gateway Timeout when the continuationTimeout expires.",
              label = "advanced")
    public void setErrorHandler(ErrorHandler errorHandler) {
        this.errorHandler = errorHandler;
    }

    protected ServerConnector getConnector(Server server, JettyHttpEndpoint endpoint) {
        ServerConnector connector;
        if ("https".equals(endpoint.getProtocol())) {
            connector = getSslSocketConnector(server, endpoint);
        } else {
            connector = getSocketConnector(server, endpoint);
        }
        return connector;
    }

    protected ServerConnector getSocketConnector(Server server, JettyHttpEndpoint endpoint) {
        ServerConnector answer = null;
        if (socketConnectors != null) {
            answer = socketConnectors.get(endpoint.getPort());
        }
        if (answer == null) {
            answer = createConnector(server, endpoint);
        }
        return answer;
    }

    protected ServerConnector getSslSocketConnector(Server server, JettyHttpEndpoint endpoint) {
        ServerConnector answer = null;
        if (sslSocketConnectors != null) {
            answer = sslSocketConnectors.get(endpoint.getPort());
        }
        if (answer == null) {
            answer = createConnector(server, endpoint);
        }
        return answer;
    }

    protected ServerConnector createConnector(Server server, JettyHttpEndpoint endpoint) {

        // now we just use the SelectChannelConnector as the default connector
        SslContextFactory.Server sslcf = null;

        // Note that this was set on the endpoint when it was constructed.  It was
        // either explicitly set at the component or on the endpoint, but either way,
        // the value is already set.  We therefore do not need to look at the component
        // level SSLContextParameters again in this method.
        SSLContextParameters endpointSslContextParameters = endpoint.getSslContextParameters();

        if (endpointSslContextParameters != null) {
            try {
                sslcf = (SslContextFactory.Server) createSslContextFactory(endpointSslContextParameters, false);
            } catch (Exception e) {
                throw new RuntimeCamelException(e);
            }
            if (!"https".equals(endpoint.getProtocol())) {
                LOG.warn("The Jetty connector on {}:{} uses TLS, as the endpoint {} has sslContextParameters (or"
                         + " useGlobalSslContextParameters) although its URI uses {}. Use https in the URI (or as the"
                         + " scheme of the rest configuration) when TLS is intended.",
                        endpoint.getHttpUri().getHost(), endpoint.getPort(),
                        URISupport.sanitizeUri(endpoint.getEndpointUri()), endpoint.getProtocol());
            }
        } else if ("https".equals(endpoint.getProtocol())) {
            sslcf = new SslContextFactory.Server();
            sslcf.setEndpointIdentificationAlgorithm(null);
            String keystoreProperty = System.getProperty(JETTY_SSL_KEYSTORE);
            if (keystoreProperty != null) {
                sslcf.setKeyStorePath(keystoreProperty);
            } else if (sslKeystore != null) {
                sslcf.setKeyStorePath(sslKeystore);
            }

            String keystorePassword = System.getProperty(JETTY_SSL_KEYPASSWORD);
            if (keystorePassword != null) {
                sslcf.setKeyManagerPassword(keystorePassword);
            } else if (sslKeyPassword != null) {
                sslcf.setKeyManagerPassword(sslKeyPassword);
            }

            String password = System.getProperty(JETTY_SSL_PASSWORD);
            if (password != null) {
                sslcf.setKeyStorePassword(password);
            } else if (sslPassword != null) {
                sslcf.setKeyStorePassword(sslPassword);
            }
        }

        return createConnectorJettyInternal(server, endpoint, sslcf);
    }

    protected abstract ServerConnector createConnectorJettyInternal(
            Server server, JettyHttpEndpoint endpoint, SslContextFactory.Server sslcf);

    private SslContextFactory createSslContextFactory(SSLContextParameters ssl, boolean client)
            throws GeneralSecurityException, IOException {
        SslContextFactory answer;
        if (!client) {
            answer = new SslContextFactory.Server();
        } else {
            answer = new SslContextFactory.Client();
        }
        if (ssl != null) {
            answer.setSslContext(ssl.createSSLContext(getCamelContext()));
        }

        // jetty default is
        // addExcludeProtocols("SSL", "SSLv2", "SSLv2Hello", "SSLv3");
        // setExcludeCipherSuites("^.*_(MD5|SHA|SHA1)$");

        // configure include/exclude ciphers and protocols
        if (ssl != null && ssl.getCipherSuitesFilter() != null) {
            List<String> includeCiphers = ssl.getCipherSuitesFilter().getInclude();
            if (includeCiphers != null && !includeCiphers.isEmpty()) {
                String[] arr = includeCiphers.toArray(new String[0]);
                answer.setIncludeCipherSuites(arr);
            } else {
                answer.setIncludeCipherSuites(".*");
            }
            List<String> excludeCiphers = ssl.getCipherSuitesFilter().getExclude();
            if (excludeCiphers != null && !excludeCiphers.isEmpty()) {
                String[] arr = excludeCiphers.toArray(new String[0]);
                answer.setExcludeCipherSuites(arr);
            }
        }
        if (ssl != null && ssl.getSecureSocketProtocolsFilter() != null) {
            List<String> includeProtocols = ssl.getSecureSocketProtocolsFilter().getInclude();
            if (includeProtocols != null && !includeProtocols.isEmpty()) {
                String[] arr = includeProtocols.toArray(new String[0]);
                answer.setIncludeProtocols(arr);
            } else {
                answer.setIncludeProtocols(".*");
            }
            List<String> excludeProtocols = ssl.getSecureSocketProtocolsFilter().getExclude();
            if (excludeProtocols != null && !excludeProtocols.isEmpty()) {
                String[] arr = excludeProtocols.toArray(new String[0]);
                answer.setExcludeProtocols(arr);
            }
        }

        return answer;
    }

    protected boolean checkSSLContextFactoryConfig(Object instance) {
        try {
            Method method = instance.getClass().getMethod("checkConfig");
            return (Boolean) method.invoke(instance);
        } catch (IllegalArgumentException | NoSuchMethodException | IllegalAccessException | InvocationTargetException ex) {
            // ignore
        }
        return false;
    }

    public Map<Integer, ServerConnector> getSslSocketConnectors() {
        return sslSocketConnectors;
    }

    @Metadata(description = "A map of port number to a Jetty ServerConnector, used for the https endpoints on that port instead of"
                            + " a connector that the component creates. The other connector options (TLS, header and buffer sizes,"
                            + " sendServerVersion and so on) are not applied to such a connector.",
              label = "security")
    public void setSslSocketConnectors(Map<Integer, ServerConnector> connectors) {
        sslSocketConnectors = connectors;
    }

    @Metadata(description = "A map of port number to a Jetty ServerConnector, used for the http endpoints on that port instead of"
                            + " a connector that the component creates. The other connector options (header and buffer sizes,"
                            + " sendServerVersion and so on) are not applied to such a connector.",
              label = "security")
    public void setSocketConnectors(Map<Integer, ServerConnector> socketConnectors) {
        this.socketConnectors = socketConnectors;
    }

    public Map<Integer, ServerConnector> getSocketConnectors() {
        return socketConnectors;
    }

    public Integer getMinThreads() {
        return minThreads;
    }

    @Metadata(description = "The minimum number of threads of the Jetty QueuedThreadPool that the component creates for each Jetty"
                            + " server (one per port). When only one of minThreads and maxThreads is set, the other keeps the Jetty"
                            + " default (8 and 200). Cannot be combined with threadPool.",
              label = "consumer")
    public void setMinThreads(Integer minThreads) {
        this.minThreads = minThreads;
    }

    public Integer getMaxThreads() {
        return maxThreads;
    }

    @Metadata(description = "The maximum number of threads of the Jetty QueuedThreadPool that the component creates for each Jetty"
                            + " server (one per port). When only one of minThreads and maxThreads is set, the other keeps the Jetty"
                            + " default (8 and 200). Cannot be combined with threadPool.",
              label = "consumer")
    public void setMaxThreads(Integer maxThreads) {
        this.maxThreads = maxThreads;
    }

    public ThreadPool getThreadPool() {
        return threadPool;
    }

    @Metadata(description = "A custom Jetty ThreadPool for the Jetty servers that the component creates; the same instance is used"
                            + " for every server (port). Cannot be combined with minThreads or maxThreads.",
              label = "consumer,advanced")
    public void setThreadPool(ThreadPool threadPool) {
        this.threadPool = threadPool;
    }

    public boolean isEnableJmx() {
        return enableJmx;
    }

    @Metadata(description = "Whether to register the Jetty servers as MBeans (Jetty JMX) in the MBeanServer of the CamelContext,"
                            + " which needs JMX to be enabled in the CamelContext. This is the default for the endpoints that do not set"
                            + " enableJmx.")
    public void setEnableJmx(boolean enableJmx) {
        this.enableJmx = enableJmx;
    }

    @Override
    @Metadata(description = "Not supported on the jetty component: setting it fails with an IllegalArgumentException. Set"
                            + " httpBinding on the endpoint instead.",
              label = "advanced")
    public void setHttpBinding(HttpBinding httpBinding) {
        throw new IllegalArgumentException("Not to be used - use JettyHttpBinding instead.");
    }

    @Override
    @Metadata(description = "Not supported: the jetty component does not use the shared HttpConfiguration, and setting it fails"
                            + " with an IllegalArgumentException.",
              label = "advanced")
    public void setHttpConfiguration(HttpConfiguration httpConfiguration) {
        throw new IllegalArgumentException("Jetty component does not use HttpConfiguration.");
    }

    public MBeanContainer getMbContainer() {
        lock.lock();
        try {
            // If null, provide the default implementation.
            if (mbContainer == null) {
                MBeanServer mbs = null;

                final ManagementStrategy mStrategy = this.getCamelContext().getManagementStrategy();
                final ManagementAgent mAgent = mStrategy.getManagementAgent();
                if (mAgent != null) {
                    mbs = mAgent.getMBeanServer();
                }

                if (mbs != null) {
                    mbContainer = new MBeanContainer(mbs);
                } else {
                    LOG.warn("JMX disabled in CamelContext. Jetty JMX extensions will remain disabled.");
                }
            }

            return this.mbContainer;
        } finally {
            lock.unlock();
        }
    }

    @Metadata(description = "A custom Jetty MBeanContainer to register the MBeans of the Jetty servers with, when enableJmx is"
                            + " enabled. By default the component creates one for the MBeanServer of the CamelContext.",
              label = "advanced")
    public void setMbContainer(MBeanContainer mbContainer) {
        this.mbContainer = mbContainer;
    }

    public Map<String, Object> getSslSocketConnectorProperties() {
        return sslSocketConnectorProperties;
    }

    @Metadata(description = "Properties to set on the Jetty SslContextFactory.Server of the TLS connectors that the component"
                            + " creates (for https endpoints, and for http endpoints with sslContextParameters), for example"
                            + " needClientAuth or excludeProtocols. A property that does not exist fails the creation of the"
                            + " connector.",
              label = "security")
    public void setSslSocketConnectorProperties(Map<String, Object> sslSocketConnectorProperties) {
        this.sslSocketConnectorProperties = sslSocketConnectorProperties;
    }

    public Map<String, Object> getSocketConnectorProperties() {
        return socketConnectorProperties;
    }

    @Metadata(description = "Properties for the http connectors that the component creates. Note that the jetty component does"
                            + " not apply them to the connectors.",
              label = "security")
    public void setSocketConnectorProperties(Map<String, Object> socketConnectorProperties) {
        this.socketConnectorProperties = socketConnectorProperties;
    }

    public void addSocketConnectorProperty(String key, Object value) {
        if (socketConnectorProperties == null) {
            socketConnectorProperties = new HashMap<>();
        }
        socketConnectorProperties.put(key, value);
    }

    public void addSslSocketConnectorProperty(String key, Object value) {
        if (sslSocketConnectorProperties == null) {
            sslSocketConnectorProperties = new HashMap<>();
        }
        sslSocketConnectorProperties.put(key, value);
    }

    public Long getContinuationTimeout() {
        return continuationTimeout;
    }

    @Metadata(description = "The timeout in milliseconds of the asynchronous processing of a request (Servlet AsyncContext"
                            + " timeout), for the endpoints that do not set continuationTimeout. When it expires, the client gets a"
                            + " 504 Gateway Timeout response (with the default errorHandler) and the result of the route is discarded."
                            + " 0 or a negative value means no timeout. Only used when useContinuation is enabled.",
              defaultValue = "30000", label = "consumer")
    public void setContinuationTimeout(Long continuationTimeout) {
        this.continuationTimeout = continuationTimeout;
    }

    public boolean isUseContinuation() {
        return useContinuation;
    }

    @Metadata(description = "Whether to process the requests asynchronously (Servlet async, known as Jetty continuations), so that"
                            + " a request that waits for an asynchronous route does not block a Jetty thread. This is the default for"
                            + " the endpoints that do not set useContinuation.",
              defaultValue = "true",
              label = "consumer")
    public void setUseContinuation(boolean useContinuation) {
        this.useContinuation = useContinuation;
    }

    public SSLContextParameters getSslContextParameters() {
        return sslContextParameters;
    }

    @Metadata(description = "The SSL/TLS configuration (SSLContextParameters) for the endpoints that do not set"
                            + " sslContextParameters. When set, the keystore, sslPassword and sslKeyPassword options are not used.",
              label = "security")
    public void setSslContextParameters(SSLContextParameters sslContextParameters) {
        this.sslContextParameters = sslContextParameters;
    }

    @Override
    public boolean isUseGlobalSslContextParameters() {
        return this.useGlobalSslContextParameters;
    }

    @Override
    @Metadata(description = "Whether to use the global SSLContextParameters of the CamelContext, when neither the endpoint nor the"
                            + " component sets sslContextParameters.",
              label = "security", defaultValue = "false")
    public void setUseGlobalSslContextParameters(boolean useGlobalSslContextParameters) {
        this.useGlobalSslContextParameters = useGlobalSslContextParameters;
    }

    public Integer getResponseBufferSize() {
        return responseBufferSize;
    }

    @Metadata(description = "The size in bytes of the response output buffer of the connectors that the component creates (the"
                            + " outputBufferSize of the Jetty HttpConfiguration, 32768 by default).")
    public void setResponseBufferSize(Integer responseBufferSize) {
        this.responseBufferSize = responseBufferSize;
    }

    public Integer getRequestBufferSize() {
        return requestBufferSize;
    }

    @Metadata(description = "The size in bytes of the request buffer of the connectors. Note that the jetty component does not"
                            + " apply it to the connectors.")
    public void setRequestBufferSize(Integer requestBufferSize) {
        this.requestBufferSize = requestBufferSize;
    }

    public Integer getRequestHeaderSize() {
        return requestHeaderSize;
    }

    @Metadata(description = "The maximum size in bytes of the request line and headers of a request on the connectors that the"
                            + " component creates (the requestHeaderSize of the Jetty HttpConfiguration, 8192 by default). Jetty rejects"
                            + " a request with larger headers.")
    public void setRequestHeaderSize(Integer requestHeaderSize) {
        this.requestHeaderSize = requestHeaderSize;
    }

    public Integer getResponseHeaderSize() {
        return responseHeaderSize;
    }

    @Metadata(description = "The maximum size in bytes of the response headers on the connectors that the component creates (the"
                            + " responseHeaderSize of the Jetty HttpConfiguration, 8192 by default).")
    public void setResponseHeaderSize(Integer responseHeaderSize) {
        this.responseHeaderSize = responseHeaderSize;
    }

    public String getProxyHost() {
        return proxyHost;
    }

    @Metadata(description = "The hostname of an HTTP proxy, copied to the endpoints. Note that the jetty endpoints only consume, so"
                            + " they do not use a proxy.",
              label = "proxy")
    public void setProxyHost(String proxyHost) {
        this.proxyHost = proxyHost;
    }

    public Integer getProxyPort() {
        return proxyPort;
    }

    @Metadata(description = "The port number of an HTTP proxy, copied to the endpoints together with proxyHost. Note that the jetty"
                            + " endpoints only consume, so they do not use a proxy.",
              label = "proxy")
    public void setProxyPort(Integer proxyPort) {
        this.proxyPort = proxyPort;
    }

    public boolean isUseXForwardedForHeader() {
        return useXForwardedForHeader;
    }

    @Metadata(description = "Whether to add the Jetty ForwardedRequestCustomizer to the connectors that the component creates, so"
                            + " that a request takes its client address, scheme, host and port from the Forwarded and X-Forwarded-*"
                            + " headers (for example X-Forwarded-For becomes HttpServletRequest.getRemoteAddr). Enable it only behind"
                            + " a trusted proxy, as any client can send these headers.")
    public void setUseXForwardedForHeader(boolean useXForwardedForHeader) {
        this.useXForwardedForHeader = useXForwardedForHeader;
    }

    public boolean isSendServerVersion() {
        return sendServerVersion;
    }

    @Metadata(description = "Whether the Jetty server sends the Server response header with the Jetty version. This is the default"
                            + " for the endpoints that do not set sendServerVersion. It is set on the connector of a port, so the"
                            + " endpoint that creates the connector decides it for all the endpoints on that port.",
              defaultValue = "true", label = "consumer")
    public void setSendServerVersion(boolean sendServerVersion) {
        this.sendServerVersion = sendServerVersion;
    }

    public long getMaxFileSize() {
        return maxFileSize;
    }

    @Metadata(description = "The maximum size in bytes of one part (such as an uploaded file) of a multipart/form-data request,"
                            + " for the endpoints that do not set maxFileSize. -1 means no limit.",
              defaultValue = "-1", label = "consumer,advanced")
    public void setMaxFileSize(long maxFileSize) {
        this.maxFileSize = maxFileSize;
    }

    public long getMaxRequestSize() {
        return maxRequestSize;
    }

    @Metadata(description = "The maximum size in bytes of a multipart/form-data request, for the endpoints that do not set"
                            + " maxRequestSize. -1 means no limit.",
              defaultValue = "-1", label = "consumer,advanced")
    public void setMaxRequestSize(long maxRequestSize) {
        this.maxRequestSize = maxRequestSize;
    }

    public int getFileSizeThreshold() {
        return fileSizeThreshold;
    }

    @Metadata(description = "The size in bytes above which a part of a multipart/form-data request is written to a file in"
                            + " filesLocation instead of kept in memory, for the endpoints that do not set fileSizeThreshold. With the"
                            + " default 0 every part is written to a file.",
              defaultValue = "0", label = "consumer,advanced")
    public void setFileSizeThreshold(int fileSizeThreshold) {
        this.fileSizeThreshold = fileSizeThreshold;
    }

    public String getFilesLocation() {
        return filesLocation;
    }

    @Metadata(description = "The directory where the parts of multipart/form-data requests are written to, for the endpoints that"
                            + " do not set filesLocation. By default the temporary directory of the JVM (java.io.tmpdir).",
              label = "consumer,advanced")
    public void setFilesLocation(String filesLocation) {
        this.filesLocation = filesLocation;
    }

    // Implementation methods
    // -------------------------------------------------------------------------

    @Override
    public Consumer createConsumer(
            CamelContext camelContext, Processor processor, String verb, String basePath, String uriTemplate,
            String consumes, String produces, RestConfiguration configuration, Map<String, Object> parameters)
            throws Exception {
        return doCreateConsumer(camelContext, processor, verb, basePath, uriTemplate, configuration,
                parameters, false);
    }

    @Override
    public Consumer createApiConsumer(
            CamelContext camelContext, Processor processor, String contextPath,
            RestConfiguration configuration, Map<String, Object> parameters)
            throws Exception {
        // reuse the createConsumer method we already have. The api need to use GET and match on uri prefix
        return doCreateConsumer(camelContext, processor, "GET", contextPath, null, configuration, parameters, true);
    }

    Consumer doCreateConsumer(
            CamelContext camelContext, Processor processor, String verb, String basePath, String uriTemplate,
            RestConfiguration configuration, Map<String, Object> parameters, boolean api)
            throws Exception {

        String path = basePath;
        if (uriTemplate != null) {
            // make sure to avoid double slashes
            if (uriTemplate.startsWith("/")) {
                path = path + uriTemplate;
            } else {
                path = path + "/" + uriTemplate;
            }
        }
        path = FileUtil.stripLeadingSeparator(path);

        String scheme = "http";
        String host = "";
        int port = 0;

        // if no explicit port/host configured, then use port from rest configuration
        RestConfiguration config = configuration;
        if (config == null) {
            config = CamelContextHelper.getRestConfiguration(getCamelContext(), "jetty");
        }

        if (config.getScheme() != null) {
            scheme = config.getScheme();
        }
        if (config.getHost() != null) {
            host = config.getHost();
        }
        int num = config.getPort();
        if (num > 0) {
            port = num;
        }

        // prefix path with context-path if configured in rest-dsl configuration
        String contextPath = config.getContextPath();
        if (ObjectHelper.isNotEmpty(contextPath)) {
            contextPath = FileUtil.stripTrailingSeparator(contextPath);
            contextPath = FileUtil.stripLeadingSeparator(contextPath);
            if (ObjectHelper.isNotEmpty(contextPath)) {
                path = contextPath + "/" + path;
            }
        }

        // if no explicit hostname set then resolve the hostname
        if (ObjectHelper.isEmpty(host)) {
            host = RestComponentHelper.resolveRestHostName(host, config);
        }

        Map<String, Object> map = RestComponentHelper.initRestEndpointProperties("jetty", config);

        boolean cors = config.isEnableCORS();
        if (cors) {
            // allow HTTP Options as we want to handle CORS in rest-dsl
            map.put("optionsEnabled", "true");
        }

        if (api) {
            map.put("matchOnUriPrefix", "true");
        }

        RestComponentHelper.addHttpRestrictParam(map, verb, cors);

        String url = RestComponentHelper.createRestConsumerUrl("jetty", scheme, host, port, path, map);

        JettyHttpEndpoint endpoint = (JettyHttpEndpoint) camelContext.getEndpoint(url, parameters);

        boolean binding = map.containsKey("httpBindingRef") || map.containsKey("httpBinding");

        if (!binding) {
            // use the rest binding, if not using a custom http binding
            endpoint.setHttpBinding(new JettyRestHttpBinding(endpoint));
            // disable this filter as we want to use ours
            endpoint.setEnableMultipartFilter(false);
        }

        // configure consumer properties
        Consumer consumer = endpoint.createConsumer(processor);
        if (config.getConsumerProperties() != null && !config.getConsumerProperties().isEmpty()) {
            setProperties(camelContext, consumer, config.getConsumerProperties());
        }

        // the endpoint must be started before creating the producer
        ServiceHelper.startService(endpoint);

        return consumer;
    }

    protected CamelServlet createServletForConnector(
            Server server, Connector connector,
            List<Handler> handlers, JettyHttpEndpoint endpoint)
            throws Exception {
        ServletContextHandler context
                = new ServletContextHandler("/", false, false);
        server.setHandler(context);

        addJettyHandlers(server, handlers);

        CamelServlet camelServlet = new CamelContinuationServlet();
        ServletHolder holder = new ServletHolder();
        holder.setServlet(camelServlet);
        holder.setAsyncSupported(true);
        holder.setInitParameter(CamelServlet.ASYNC_PARAM, Boolean.toString(endpoint.isAsync()));
        context.addServlet(holder, "/*");

        String location = endpoint.getFilesLocation();
        if (location == null) {
            File file = File.createTempFile("camel", "");
            if (!FileUtil.deleteFile(file)) {
                LOG.error("failed to delete {}", file);
            }
            location = file.getParentFile().getAbsolutePath();
        }

        //must register the MultipartConfig to make jetty server multipart aware
        holder.getRegistration()
                .setMultipartConfig(new MultipartConfigElement(
                        location, endpoint.getMaxFileSize(), endpoint.getMaxRequestSize(), endpoint.getFileSizeThreshold()));

        // use rest enabled resolver in case we use rest
        camelServlet.setServletResolveConsumerStrategy(new HttpRestServletResolveConsumerStrategy());

        return camelServlet;
    }

    protected void addJettyHandlers(Server server, List<Handler> handlers) {
        if (handlers != null && !handlers.isEmpty()) {
            for (Handler handler : handlers) {
                if (handler instanceof Handler.Wrapper) {
                    // avoid setting a handler more than once
                    if (!isHandlerInChain(server.getHandler(), handler)) {
                        ((Handler.Wrapper) handler).setHandler(server.getHandler());
                        server.setHandler(handler);
                    }
                } else {
                    ContextHandlerCollection handlerCollection = new ContextHandlerCollection();
                    handlerCollection.addHandler(server.getHandler());
                    handlerCollection.addHandler(handler);
                    server.setHandler(handlerCollection);
                }
            }
        }
    }

    protected boolean isHandlerInChain(Handler current, Handler handler) {

        if (handler.equals(current)) {
            //Found a match in the chain
            return true;
        } else if (current instanceof Handler.Wrapper) {
            //Inspect the next handler in the chain
            return isHandlerInChain(((Handler.Wrapper) current).getHandler(), handler);
        } else {
            //End of chain
            return false;
        }
    }

    /**
     * The thread pool that {@link #createServer()} created for the server from minThreads / maxThreads, which the
     * server does not stop: each server has its own, so it is kept with the server and stopped when the server is no
     * longer used, not when another server is.
     */
    private QueuedThreadPool ownThreadPool(Server server) {
        if (threadPool == null && (minThreads != null || maxThreads != null)
                && server.getThreadPool() instanceof QueuedThreadPool queuedThreadPool) {
            return queuedThreadPool;
        }
        return null;
    }

    private static void stopThreadPool(ConnectorRef connectorRef) {
        QueuedThreadPool pool = connectorRef.threadPool;
        if (pool != null) {
            try {
                pool.stop();
            } catch (Exception t) {
                pool.destroy();
            }
        }
    }

    protected Server createServer() {

        ThreadPool tp = threadPool;
        QueuedThreadPool defaultQueuedThreadPool = null;
        // configure thread pool if min/max given
        if (minThreads != null || maxThreads != null) {
            if (getThreadPool() != null) {
                throw new IllegalArgumentException(
                        "You cannot configure both minThreads/maxThreads and a custom threadPool on JettyHttpComponent: "
                                                   + this);
            }
            defaultQueuedThreadPool = new QueuedThreadPool();
            if (minThreads != null) {
                defaultQueuedThreadPool.setMinThreads(minThreads.intValue());
            }
            if (maxThreads != null) {
                defaultQueuedThreadPool.setMaxThreads(maxThreads.intValue());
            }
            tp = defaultQueuedThreadPool;

        }

        Server s;
        if (tp != null) {
            s = new Server(tp);
        } else {
            s = new Server();
        }
        if (isEnableJmx()) {
            enableJmx(s);
        }

        if (defaultQueuedThreadPool != null) {
            // let the thread names indicate they are from the server
            defaultQueuedThreadPool.setName("CamelJettyServer(" + ObjectHelper.getIdentityHashCode(s) + ")");
            try {
                defaultQueuedThreadPool.start();
            } catch (Exception e) {
                throw new RuntimeCamelException("Error starting JettyServer thread pool: " + defaultQueuedThreadPool, e);
            }
        }
        ContextHandlerCollection collection = new ContextHandlerCollection();
        s.setHandler(collection);
        // setup the error handler if it set to Jetty component
        if (getErrorHandler() != null) {
            s.setErrorHandler(getErrorHandler());
        } else {
            //need an error handler that won't leak information about the exception back to the client.
            ErrorHandler eh = new ErrorHandler() {
                @Override
                public boolean handle(
                        Request baseRequest, Response response, Callback callback)
                        throws Exception {
                    String msg = HttpStatus.getMessage(response.getStatus());
                    Object timeout = baseRequest.getAttribute(CamelContinuationServlet.TIMEOUT_ERROR);
                    if (Boolean.TRUE.equals(timeout)) {
                        baseRequest.setAttribute(RequestDispatcher.ERROR_STATUS_CODE, 504);
                        response.setStatus(504);
                    }
                    baseRequest.setAttribute(RequestDispatcher.ERROR_MESSAGE, msg);
                    return super.handle(baseRequest, response, callback);
                }
            };
            s.setErrorHandler(eh);
        }
        return s;
    }

    @Override
    protected void doInit() throws Exception {
        super.doInit();

        try {
            RestConfiguration config = CamelContextHelper.getRestConfiguration(getCamelContext(), "jetty");

            // configure additional options on jetty configuration
            if (config.getComponentProperties() != null && !config.getComponentProperties().isEmpty()) {
                setProperties(this, config.getComponentProperties());
            }
        } catch (IllegalArgumentException e) {
            // if there's a mismatch between the component and the rest-configuration,
            // then getRestConfiguration throws IllegalArgumentException which can be
            // safely ignored as it means there's no special conf for this component.
        }
    }

    @Override
    protected void doStop() throws Exception {
        super.doStop();
        for (Map.Entry<String, ConnectorRef> connectorEntry : CONNECTORS.entrySet()) {
            ConnectorRef connectorRef = connectorEntry.getValue();
            if (connectorRef != null && connectorRef.getRefCount() == 0) {
                CONNECTORS.remove(connectorEntry.getKey());
                Exception failure = stopConnector(connectorRef);
                if (failure != null) {
                    LOG.warn("Error stopping Jetty connector: {}. This exception is ignored.", connectorEntry.getKey(),
                            failure);
                }
            }
        }
        if (mbContainer != null) {
            mbContainer.destroy();
            mbContainer = null;
        }
    }

    private void addServerMBean(Server server) {
        if (mbContainer == null) {
            return;
        }

        try {
            Object o = getContainer(server);
            o.getClass().getMethod("addEventListener", EventListener.class).invoke(o, mbContainer);
            mbContainer.getClass().getMethod("beanAdded", Container.class, Object.class)
                    .invoke(mbContainer, null, server);
        } catch (RuntimeException rex) {
            throw rex;
        } catch (Exception r) {
            throw new RuntimeException(r);
        }
    }

    private void removeServerMBean(Server server) {
        try {
            mbContainer.getClass().getMethod("beanRemoved", Container.class, Object.class)
                    .invoke(mbContainer, null, server);
        } catch (RuntimeException rex) {
            throw rex;
        } catch (Exception r) {
            try {
                mbContainer.getClass().getMethod("removeBean", Object.class)
                        .invoke(mbContainer, server);
            } catch (RuntimeException rex) {
                throw rex;
            } catch (Exception r2) {
                throw new RuntimeException(r);
            }
        }
    }

    private static Container getContainer(Object server) {
        if (server instanceof Container) {
            return (Container) server;
        }
        try {
            return (Container) server.getClass().getMethod("getContainer").invoke(server);
        } catch (RuntimeException t) {
            throw t;
        } catch (Exception t) {
            throw new RuntimeException(t);
        }
    }

    ServerConnector findServerConnector(JettyHttpEndpoint endpoint) {
        var connectorRef = CONNECTORS.get(getConnectorKey(endpoint));
        if (connectorRef != null) {
            return connectorRef.getConnector();
        }
        return null;
    }
}
