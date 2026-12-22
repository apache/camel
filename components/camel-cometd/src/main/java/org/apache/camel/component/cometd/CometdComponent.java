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
package org.apache.camel.component.cometd;

import java.net.URL;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.EnumSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.locks.Lock;
import java.util.concurrent.locks.ReentrantLock;
import java.util.stream.Collectors;

import jakarta.servlet.DispatcherType;

import org.apache.camel.Endpoint;
import org.apache.camel.SSLContextParametersAware;
import org.apache.camel.spi.Metadata;
import org.apache.camel.spi.annotations.Component;
import org.apache.camel.support.DefaultComponent;
import org.apache.camel.support.jsse.SSLContextParameters;
import org.apache.camel.util.ObjectHelper;
import org.apache.camel.util.StringHelper;
import org.cometd.bayeux.server.BayeuxServer;
import org.cometd.bayeux.server.SecurityPolicy;
import org.cometd.server.BayeuxServerImpl;
import org.cometd.server.http.jakarta.CometDServlet;
import org.eclipse.jetty.ee10.servlet.FilterHolder;
import org.eclipse.jetty.ee10.servlet.ServletContextHandler;
import org.eclipse.jetty.ee10.servlet.ServletHolder;
import org.eclipse.jetty.ee10.servlet.SessionHandler;
import org.eclipse.jetty.ee10.servlets.CrossOriginFilter;
import org.eclipse.jetty.server.Connector;
import org.eclipse.jetty.server.Server;
import org.eclipse.jetty.server.ServerConnector;
import org.eclipse.jetty.server.handler.ContextHandlerCollection;
import org.eclipse.jetty.util.StringUtil;
import org.eclipse.jetty.util.resource.MountedPathResourceFactory;
import org.eclipse.jetty.util.resource.ResourceFactory;
import org.eclipse.jetty.util.ssl.SslContextFactory;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Component for Jetty Cometd
 */
@Component("cometd,cometds")
public class CometdComponent extends DefaultComponent implements SSLContextParametersAware {
    private static final Logger LOG = LoggerFactory.getLogger(CometdComponent.class);

    private final Lock connectorsLock = new ReentrantLock();
    private final Map<String, ConnectorRef> connectors = new LinkedHashMap<>();

    private List<BayeuxServer.BayeuxServerListener> serverListeners;

    @Metadata(label = "security", security = "secret",
              description = "The password of the keystore that sslKeystore points to, for the cometds server. Not used when"
                            + " SSL context parameters are configured.")
    private String sslKeyPassword;
    @Metadata(label = "security", security = "secret",
              description = "The password of the private key in the keystore that sslKeystore points to, for the cometds"
                            + " server. Not used when SSL context parameters are configured.")
    private String sslPassword;
    @Metadata(label = "security",
              description = "The path of the keystore file with the certificate and private key of the cometds server. Not"
                            + " used when SSL context parameters are configured.")
    private String sslKeystore;
    @Metadata(label = "security",
              description = "The CometD SecurityPolicy that decides whether a client may handshake, create a channel,"
                            + " subscribe to a channel or publish to it. It is set on each CometD server that the component"
                            + " starts.")
    private SecurityPolicy securityPolicy;
    @Metadata(label = "advanced",
              description = "The list of BayeuxServer.Extension that can modify or drop the incoming and outgoing Bayeux"
                            + " messages. They are added to each CometD server that the component starts.")
    private List<BayeuxServer.Extension> extensions;
    @Metadata(label = "security",
              description = "The SSL configuration of the cometds server, such as the keystore with its certificate. When"
                            + " set, sslKeystore, sslPassword and sslKeyPassword are not used.")
    private SSLContextParameters sslContextParameters;
    @Metadata(label = "security", defaultValue = "false",
              description = "Whether the cometds server uses the global SSL context parameters of the CamelContext when"
                            + " sslContextParameters is not set.")
    private boolean useGlobalSslContextParameters;

    static class ConnectorRef {
        Connector connector;
        CometDServlet servlet;
        Server server;
        int refCount;

        ConnectorRef(Connector connector, CometDServlet servlet, Server server) {
            this.connector = connector;
            this.servlet = servlet;
            this.server = server;
            increment();
        }

        public int increment() {
            return ++refCount;
        }

        public int decrement() {
            return --refCount;
        }
    }

    public CometdComponent() {
    }

    @Override
    protected Endpoint createEndpoint(String uri, String remaining, Map<String, Object> parameters) throws Exception {
        CometdEndpoint endpoint = new CometdEndpoint(this, uri, remaining);
        setProperties(endpoint, parameters);
        return endpoint;
    }

    /**
     * Connects the URL specified on the endpoint to the specified processor.
     */
    public void connect(CometdProducerConsumer prodcon) throws Exception {
        Server server = null;
        // Make sure that there is a connector for the requested endpoint.
        CometdEndpoint endpoint = prodcon.getEndpoint();
        String connectorKey = endpoint.getProtocol() + ":" + endpoint.getUri().getHost() + ":" + endpoint.getPort();

        connectorsLock.lock();
        try {
            ConnectorRef connectorRef = connectors.get(connectorKey);
            if (connectorRef == null) {
                ServerConnector connector;
                server = createServer();
                if ("cometds".equals(endpoint.getProtocol())) {
                    connector = getSslSocketConnector(server);
                } else {
                    connector = new ServerConnector(server);
                }
                connector.setPort(endpoint.getPort());
                connector.setHost(endpoint.getUri().getHost());
                if ("localhost".equalsIgnoreCase(endpoint.getUri().getHost())) {
                    LOG.warn("You use localhost interface! It means that no external connections will be available."
                             + " Don't you want to use 0.0.0.0 instead (all network interfaces)?");
                }

                server.addConnector(connector);

                CometDServlet servlet = createServletForConnector(server, endpoint);
                connectorRef = new ConnectorRef(connector, servlet, server);
                server.start();

                connectors.put(connectorKey, connectorRef);

                // the server is shared by the producers and consumers of this host and port: configure it once,
                // or the extensions and listeners are called once per producer and consumer
                BayeuxServerImpl bayeux = (BayeuxServerImpl) connectorRef.servlet.getBayeuxServer();
                if (securityPolicy != null) {
                    bayeux.setSecurityPolicy(securityPolicy);
                }
                if (extensions != null) {
                    for (BayeuxServer.Extension extension : extensions) {
                        bayeux.addExtension(extension);
                    }
                }
                if (serverListeners != null) {
                    for (BayeuxServer.BayeuxServerListener serverListener : serverListeners) {
                        bayeux.addListener(serverListener);
                    }
                }
            } else {
                connectorRef.increment();
            }

            prodcon.setBayeux((BayeuxServerImpl) connectorRef.servlet.getBayeuxServer());
        } finally {
            connectorsLock.unlock();
        }
    }

    /**
     * Disconnects the URL specified on the endpoint from the specified processor.
     */
    public void disconnect(CometdProducerConsumer prodcon) throws Exception {
        CometdEndpoint endpoint = prodcon.getEndpoint();

        String connectorKey = endpoint.getProtocol() + ":" + endpoint.getUri().getHost() + ":" + endpoint.getPort();

        connectorsLock.lock();
        try {
            ConnectorRef connectorRef = connectors.get(connectorKey);
            if (connectorRef != null && connectorRef.decrement() == 0) {
                connectorRef.server.removeConnector(connectorRef.connector);
                connectorRef.connector.stop();
                connectorRef.server.stop();
                connectors.remove(connectorKey);
            }
        } finally {
            connectorsLock.unlock();
        }
    }

    @SuppressWarnings("deprecation")
    protected CometDServlet createServletForConnector(Server server, CometdEndpoint endpoint)
            throws Exception {
        CometDServlet servlet = new CometDServlet();

        ServletContextHandler context
                = new ServletContextHandler("/", false, false);

        server.setHandler(context);

        ServletHolder holder = new ServletHolder();
        holder.setServlet(servlet);
        holder.setAsyncSupported(true);

        // Use baseResource to pass as a parameter the url
        // pointing to by example classpath:webapp
        String baseResource = endpoint.getBaseResource();
        if (baseResource != null) {
            // split at the first colon only, as the location may have colons too (such as file:C:/web)
            String prefix = StringHelper.before(baseResource, ":");
            String location = StringHelper.after(baseResource, ":");
            LOG.debug("Base resource prefix: {}, and location: {}", prefix, location);

            if ("file".equals(prefix)) {
                context.setBaseResource(new MountedPathResourceFactory().newResource(location));
            } else if ("classpath".equals(prefix)) {
                // Create a URL handler using classpath protocol
                URL url = this.getCamelContext().getClassResolver().loadResourceAsURL(location);
                if (url == null) {
                    throw new IllegalArgumentException(
                            "The baseResource " + baseResource + " is not found on the classpath");
                }
                // a directory (file:) or a folder in a jar (jar:), which is mounted while the context runs
                context.setBaseResource(ResourceFactory.of(context).newResource(url));
            } else {
                throw new IllegalArgumentException(
                        "The baseResource " + baseResource
                                                   + " must start with file: or classpath:, such as classpath:webapp");
            }
        }

        applyCrossOriginFiltering(endpoint, context);

        context.addServlet(holder, "/cometd/*");
        context.addServlet("org.eclipse.jetty.ee10.servlet.DefaultServlet", "/");
        context.setSessionHandler(new SessionHandler());

        holder.setInitParameter("timeout", Integer.toString(endpoint.getTimeout()));
        holder.setInitParameter("interval", Integer.toString(endpoint.getInterval()));
        holder.setInitParameter("maxInterval", Integer.toString(endpoint.getMaxInterval()));
        holder.setInitParameter("multiFrameInterval", Integer.toString(endpoint.getMultiFrameInterval()));
        holder.setInitParameter("JSONCommented", Boolean.toString(endpoint.isJsonCommented()));
        holder.setInitParameter("logLevel", Integer.toString(endpoint.getLogLevel()));
        if (endpoint.getAllowedTransports() != null) {
            String transports = Arrays.stream(endpoint.getAllowedTransports().split(","))
                    .map(String::trim)
                    .filter(s -> !s.isEmpty())
                    .collect(Collectors.joining(","));
            holder.setInitParameter("allowedTransports", transports);
        }

        return servlet;
    }

    protected ServerConnector getSslSocketConnector(Server server) throws Exception {
        ServerConnector sslSocketConnector = null;
        SSLContextParameters sslParams = this.sslContextParameters;
        if (sslParams == null) {
            sslParams = retrieveGlobalSslContextParameters();
        }

        SslContextFactory.Server sslContextFactory = new SslContextFactory.Server();
        sslContextFactory.setEndpointIdentificationAlgorithm(null);
        if (sslParams != null) {
            sslContextFactory.setSslContext(sslParams.createSSLContext(getCamelContext()));
        } else {
            sslContextFactory.setKeyStorePassword(sslKeyPassword);
            sslContextFactory.setKeyManagerPassword(sslPassword);
            if (sslKeystore != null) {
                sslContextFactory.setKeyStorePath(sslKeystore);
            }
        }
        sslSocketConnector = new ServerConnector(server, sslContextFactory);
        return sslSocketConnector;
    }

    public String getSslKeyPassword() {
        return sslKeyPassword;
    }

    public String getSslPassword() {
        return sslPassword;
    }

    public String getSslKeystore() {
        return sslKeystore;
    }

    /**
     * The password of the keystore that sslKeystore points to, for the cometds server. Not used when SSL context
     * parameters are configured.
     */
    public void setSslKeyPassword(String sslKeyPassword) {
        this.sslKeyPassword = sslKeyPassword;
    }

    /**
     * The password of the private key in the keystore that sslKeystore points to, for the cometds server. Not used when
     * SSL context parameters are configured.
     */
    public void setSslPassword(String sslPassword) {
        this.sslPassword = sslPassword;
    }

    /**
     * The path of the keystore file with the certificate and private key of the cometds server. Not used when SSL
     * context parameters are configured.
     */
    public void setSslKeystore(String sslKeystore) {
        this.sslKeystore = sslKeystore;
    }

    /**
     * The CometD SecurityPolicy that decides whether a client may handshake, create a channel, subscribe to a channel
     * or publish to it. It is set on each CometD server that the component starts.
     */
    public void setSecurityPolicy(SecurityPolicy securityPolicy) {
        this.securityPolicy = securityPolicy;
    }

    public SecurityPolicy getSecurityPolicy() {
        return securityPolicy;
    }

    public List<BayeuxServer.Extension> getExtensions() {
        return extensions;
    }

    /**
     * The list of BayeuxServer.Extension that can modify or drop the incoming and outgoing Bayeux messages. They are
     * added to each CometD server that the component starts.
     */
    public void setExtensions(List<BayeuxServer.Extension> extensions) {
        this.extensions = extensions;
    }

    public void addExtension(BayeuxServer.Extension extension) {
        if (extensions == null) {
            extensions = new ArrayList<>();
        }
        extensions.add(extension);
    }

    public void addServerListener(BayeuxServer.BayeuxServerListener serverListener) {
        if (serverListeners == null) {
            serverListeners = new ArrayList<>();
        }
        serverListeners.add(serverListener);
    }

    public SSLContextParameters getSslContextParameters() {
        return sslContextParameters;
    }

    /**
     * The SSL configuration of the cometds server, such as the keystore with its certificate. When set, sslKeystore,
     * sslPassword and sslKeyPassword are not used.
     */
    public void setSslContextParameters(SSLContextParameters sslContextParameters) {
        this.sslContextParameters = sslContextParameters;
    }

    @Override
    public boolean isUseGlobalSslContextParameters() {
        return this.useGlobalSslContextParameters;
    }

    /**
     * Whether the cometds server uses the global SSL context parameters of the CamelContext when sslContextParameters
     * is not set.
     */
    @Override
    public void setUseGlobalSslContextParameters(boolean useGlobalSslContextParameters) {
        this.useGlobalSslContextParameters = useGlobalSslContextParameters;
    }

    protected Server createServer() {
        Server server = new Server();
        ContextHandlerCollection collection = new ContextHandlerCollection();
        server.setHandler(collection);
        return server;
    }

    @Override
    protected void doStop() throws Exception {
        connectorsLock.lock();
        try {
            for (ConnectorRef connectorRef : connectors.values()) {
                connectorRef.connector.stop();
            }
            connectors.clear();
        } finally {
            connectorsLock.unlock();
        }

        super.doStop();
    }

    private void applyCrossOriginFiltering(CometdEndpoint endpoint, ServletContextHandler context) {
        if (endpoint.isCrossOriginFilterOn()) {
            FilterHolder filterHolder = new FilterHolder();
            CrossOriginFilter filter = new CrossOriginFilter();
            filterHolder.setFilter(filter);
            String allowedOrigins = endpoint.getAllowedOrigins();
            filterHolder.setInitParameter(CrossOriginFilter.ALLOWED_ORIGINS_PARAM, allowedOrigins);
            // Jetty's filter allows credentials unless told otherwise: only allow them for origins that were named
            filterHolder.setInitParameter(CrossOriginFilter.ALLOW_CREDENTIALS_PARAM,
                    Boolean.toString(isNamedOrigins(allowedOrigins)));
            context.addFilter(filterHolder, endpoint.getFilterPath(), EnumSet.allOf(DispatcherType.class));
        }
    }

    private static boolean isNamedOrigins(String allowedOrigins) {
        if (ObjectHelper.isEmpty(allowedOrigins)) {
            return false;
        }
        // parse the same way as the filter, and treat any wildcard (such as https://*) or null (the origin sent by
        // sandboxed pages) as not naming the origin
        for (String origin : StringUtil.csvSplit(allowedOrigins)) {
            if (origin.contains("*") || "null".equalsIgnoreCase(origin)) {
                return false;
            }
        }
        return true;
    }

}
