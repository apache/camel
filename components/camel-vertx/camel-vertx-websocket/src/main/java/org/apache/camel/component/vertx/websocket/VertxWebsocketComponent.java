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
package org.apache.camel.component.vertx.websocket;

import java.net.URI;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.locks.Lock;
import java.util.concurrent.locks.ReentrantLock;

import io.vertx.core.Vertx;
import io.vertx.core.VertxOptions;
import io.vertx.ext.web.Router;
import org.apache.camel.Endpoint;
import org.apache.camel.SSLContextParametersAware;
import org.apache.camel.spi.Metadata;
import org.apache.camel.spi.annotations.Component;
import org.apache.camel.support.DefaultComponent;
import org.apache.camel.support.jsse.SSLContextParameters;
import org.apache.camel.util.ObjectHelper;
import org.apache.camel.util.PropertiesHelper;
import org.apache.camel.util.URISupport;
import org.apache.camel.util.UnsafeUriCharactersEncoder;

import static org.apache.camel.component.vertx.websocket.VertxWebsocketHelper.createHostKey;

@Component("vertx-websocket")
public class VertxWebsocketComponent extends DefaultComponent implements SSLContextParametersAware {

    private final Map<VertxWebsocketHostKey, VertxWebsocketHost> vertxHostRegistry = new ConcurrentHashMap<>();
    // connect and disconnect of the consumers of one host and port run one at a time (route policies start and stop
    // consumers without the CamelContext lock); a lock is kept after its host goes, so a new host gets the same lock
    private final Map<VertxWebsocketHostKey, Lock> hostLocks = new ConcurrentHashMap<>();
    private boolean managedVertx;

    @Metadata(label = "advanced",
              description = "To use an existing Vert.x instance instead of creating a new one. If not set, the component uses"
                            + " the Vertx bean of the registry when there is exactly one, and otherwise creates its own"
                            + " instance, which it closes when it stops.")
    private Vertx vertx;
    @Metadata(label = "advanced",
              description = "The VertxOptions of the Vert.x instance that the component creates. Not used when the component"
                            + " uses an existing Vert.x instance, from the vertx option or a Vertx bean of the registry.")
    private VertxOptions vertxOptions;
    @Metadata(label = "advanced",
              description = "The Vert.x Router that the HTTP servers of the server consumers use, unless the router option of"
                            + " the endpoint is set. The one router serves the HTTP servers of all hosts and ports. If not set,"
                            + " the Router bean of the registry is used when there is exactly one, and otherwise each HTTP"
                            + " server gets a new router.")
    private Router router;
    @Metadata(label = "security", defaultValue = "false",
              description = "Whether to use the global SSL context parameters of the CamelContext for each endpoint that the"
                            + " component creates and that has no sslContextParameters. See the sslContextParameters endpoint"
                            + " option.")
    private boolean useGlobalSslContextParameters;
    @Metadata(label = "advanced", defaultValue = VertxWebsocketConstants.DEFAULT_VERTX_SERVER_HOST,
              description = "The host of an endpoint whose URI has no host, such as vertx-websocket:/chat. The default 0.0.0.0"
                            + " makes the server consumer bind to all network interfaces.")
    private String defaultHost = VertxWebsocketConstants.DEFAULT_VERTX_SERVER_HOST;
    @Metadata(label = "advanced", defaultValue = "" + VertxWebsocketConstants.DEFAULT_VERTX_SERVER_PORT,
              description = "The port of an endpoint whose URI has no port. With the default 0, the server consumer binds to a"
                            + " free port that the operating system picks, and the producer and a consumer with"
                            + " consumeAsClient=true connect to port 80, or to port 443 with TLS.")
    private int defaultPort = VertxWebsocketConstants.DEFAULT_VERTX_SERVER_PORT;
    @Metadata(label = "security", defaultValue = "true",
              description = "Whether the producer and a consumer with consumeAsClient=true add an Origin header to the"
                            + " WebSocket handshake request, as the default for the endpoints of this component. See the"
                            + " allowOriginHeader endpoint option.")
    private boolean allowOriginHeader = true;
    @Metadata(label = "security",
              description = "The value of the Origin header of the WebSocket handshake request, as the default for the"
                            + " endpoints of this component. See the originHeaderUrl endpoint option.")
    private String originHeaderUrl;
    @Metadata(label = "consumer",
              description = "Whether the consumers route each message synchronously, as the default for the endpoints of this"
                            + " component. See the synchronous endpoint option.")
    private boolean synchronous;

    @Override
    protected Endpoint createEndpoint(String uri, String remaining, Map<String, Object> parameters) throws Exception {
        String wsUri = remaining;
        if (wsUri.matches("^wss?:.*")) {
            int schemeSeparatorIndex = remaining.indexOf(":");
            String scheme = remaining.substring(0, schemeSeparatorIndex);
            wsUri = scheme + "://" + wsUri.replaceFirst("wss?:/*", "");
        } else {
            String scheme = "ws://";
            // Preserves backwards compatibility for the vertx-websocket  on camel-quarkus / camel-k where the HTTP
            // server is provided by the runtime platform and the host:port configuration is not strictly required
            if (remaining.startsWith("/")) {
                wsUri = scheme + "/" + remaining.replaceAll("^/+", "");
            } else {
                wsUri = scheme + remaining;
            }
        }

        Map<String, Object> handshakeHeaders = PropertiesHelper.extractProperties(parameters, "handshake.");

        VertxWebsocketConfiguration configuration = new VertxWebsocketConfiguration();
        configuration.setAllowOriginHeader(isAllowOriginHeader());
        configuration.setOriginHeaderUrl(getOriginHeaderUrl());
        configuration.setHandshakeHeaders(handshakeHeaders);

        VertxWebsocketEndpoint endpoint = createEndpointInstance(uri, configuration);
        endpoint.setSynchronous(synchronous);
        setProperties(endpoint, parameters);

        URI endpointUri = new URI(UnsafeUriCharactersEncoder.encodeHttpURI(wsUri));
        URI websocketURI = URISupport.createRemainingURI(endpointUri, parameters);

        if (websocketURI.getHost() == null || websocketURI.getPort() == -1 || ObjectHelper.isEmpty(websocketURI.getPath())) {
            String path = websocketURI.getPath();
            String host = websocketURI.getHost();
            int port = websocketURI.getPort();

            if (websocketURI.getHost() == null) {
                host = getDefaultHost();
            }

            if (websocketURI.getPort() == -1) {
                port = getDefaultPort();
            }

            if (ObjectHelper.isEmpty(path)) {
                path = "/";
            }

            // keep the query as it is encoded: the multi-argument URI constructor would decode %2B and %26 of a RAW value
            String rawQuery = websocketURI.getRawQuery();
            websocketURI = new URI(websocketURI.getScheme(), websocketURI.getUserInfo(), host, port, path, null, null);
            if (rawQuery != null) {
                websocketURI = URISupport.createURIWithQuery(websocketURI, rawQuery);
            }
        }

        configuration.setWebsocketURI(websocketURI);

        if (configuration.getSslContextParameters() == null) {
            configuration.setSslContextParameters(retrieveGlobalSslContextParameters());
        }

        return endpoint;
    }

    protected VertxWebsocketEndpoint createEndpointInstance(String uri, VertxWebsocketConfiguration configuration) {
        return new VertxWebsocketEndpoint(uri, this, configuration);
    }

    @Override
    protected void doInit() throws Exception {
        if (vertx == null) {
            Set<Vertx> vertxes = getCamelContext().getRegistry().findByType(Vertx.class);
            if (vertxes.size() == 1) {
                vertx = vertxes.iterator().next();
            }
        }
    }

    @Override
    protected void doStart() throws Exception {
        super.doStart();

        if (vertx == null) {
            if (vertxOptions != null) {
                vertx = Vertx.vertx(vertxOptions);
            } else {
                vertx = Vertx.vertx();
            }
            managedVertx = true;
        }
    }

    @Override
    protected void doStop() throws Exception {
        super.doStop();

        if (managedVertx && vertx != null) {
            vertx.close();
        }
        vertx = null;
    }

    public void connectConsumer(VertxWebsocketConsumer consumer) {
        // without the lock, a disconnect between the lookup and the connect could remove the host from the registry
        Lock lock = hostLock(consumer);
        lock.lock();
        try {
            doConnectConsumer(consumer);
        } finally {
            lock.unlock();
        }
    }

    public void disconnectConsumer(VertxWebsocketConsumer consumer) {
        Lock lock = hostLock(consumer);
        lock.lock();
        try {
            doDisconnectConsumer(consumer);
        } finally {
            lock.unlock();
        }
    }

    private Lock hostLock(VertxWebsocketConsumer consumer) {
        VertxWebsocketHostKey hostKey = createHostKey(consumer.getEndpoint().getConfiguration().getWebsocketURI());
        return hostLocks.computeIfAbsent(hostKey, key -> new ReentrantLock());
    }

    private void doConnectConsumer(VertxWebsocketConsumer consumer) {
        VertxWebsocketEndpoint endpoint = consumer.getEndpoint();
        VertxWebsocketConfiguration configuration = endpoint.getConfiguration();
        VertxWebsocketHostKey hostKey = createHostKey(configuration.getWebsocketURI());
        VertxWebsocketHost host = vertxHostRegistry.computeIfAbsent(hostKey, key -> {
            Router vertxRouter = configuration.getRouter();
            if (vertxRouter == null) {
                vertxRouter = router;

                if (vertxRouter == null) {
                    Set<Router> routers = getCamelContext().getRegistry().findByType(Router.class);
                    if (routers.size() == 1) {
                        vertxRouter = routers.iterator().next();
                    }
                }

                if (vertxRouter == null) {
                    vertxRouter = Router.router(getVertx());
                }
            }

            VertxWebsocketHostConfiguration hostConfiguration = new VertxWebsocketHostConfiguration(
                    getVertx(),
                    vertxRouter,
                    configuration.getServerOptions(),
                    configuration.getSslContextParameters());

            return createVertxWebsocketHost(hostConfiguration, hostKey);
        });

        // every consumer on this host and port is served by the one server the first consumer configured, so a consumer
        // with other SSLContextParameters cannot be served with them, and must not start as if it were
        SSLContextParameters hostSslContextParameters = host.getSslContextParameters();
        if (configuration.getSslContextParameters() != hostSslContextParameters) {
            throw new IllegalArgumentException(
                    "Cannot start the consumer for " + configuration.getWebsocketURI() + " because the server on "
                                               + hostKey
                                               + (hostSslContextParameters == null
                                                       ? " was started without TLS"
                                                       : " was started with other sslContextParameters")
                                               + ". All consumers on the same host and port must use the same "
                                               + "SSLContextParameters instance, or none.");
        }

        host.connect(consumer);
        try {
            host.start();
        } catch (Exception e) {
            throw new RuntimeException(e);
        }
    }

    private void doDisconnectConsumer(VertxWebsocketConsumer consumer) {
        VertxWebsocketEndpoint endpoint = consumer.getEndpoint();
        VertxWebsocketConfiguration configuration = endpoint.getConfiguration();
        VertxWebsocketHostKey hostKey = createHostKey(configuration.getWebsocketURI());
        VertxWebsocketHost vertxWebsocketHost = vertxHostRegistry.get(hostKey);

        if (vertxWebsocketHost != null) {
            vertxWebsocketHost.disconnect(consumer);

            // every consumer on this host and port shares the one host, which stops its server as its last
            // consumer goes. Forgetting it any earlier would leave the consumers still on it unable to disconnect
            vertxHostRegistry.computeIfPresent(hostKey, (key, host) -> host.isServingConsumers() ? host : null);
        }
    }

    public Vertx getVertx() {
        return vertx;
    }

    /**
     * To use an existing Vert.x instance instead of creating a new one. If not set, the component uses the Vertx bean
     * of the registry when there is exactly one, and otherwise creates its own instance, which it closes when it stops.
     */
    public void setVertx(Vertx vertx) {
        this.vertx = vertx;
    }

    public VertxOptions getVertxOptions() {
        return vertxOptions;
    }

    /**
     * The VertxOptions of the Vert.x instance that the component creates. Not used when the component uses an existing
     * Vert.x instance, from the vertx option or a Vertx bean of the registry.
     */
    public void setVertxOptions(VertxOptions vertxOptions) {
        this.vertxOptions = vertxOptions;
    }

    public Router getRouter() {
        return router;
    }

    /**
     * The Vert.x Router that the HTTP servers of the server consumers use, unless the router option of the endpoint is
     * set. The one router serves the HTTP servers of all hosts and ports. If not set, the Router bean of the registry
     * is used when there is exactly one, and otherwise each HTTP server gets a new router.
     */
    public void setRouter(Router router) {
        this.router = router;
    }

    @Override
    public boolean isUseGlobalSslContextParameters() {
        return this.useGlobalSslContextParameters;
    }

    /**
     * Whether to use the global SSL context parameters of the CamelContext for each endpoint that the component creates
     * and that has no sslContextParameters. See the sslContextParameters endpoint option.
     */
    @Override
    public void setUseGlobalSslContextParameters(boolean useGlobalSslContextParameters) {
        this.useGlobalSslContextParameters = useGlobalSslContextParameters;
    }

    protected Map<VertxWebsocketHostKey, VertxWebsocketHost> getVertxHostRegistry() {
        return this.vertxHostRegistry;
    }

    public boolean isAllowOriginHeader() {
        return allowOriginHeader;
    }

    /**
     * Whether the producer and a consumer with consumeAsClient=true add an Origin header to the WebSocket handshake
     * request, as the default for the endpoints of this component. See the allowOriginHeader endpoint option.
     */
    public void setAllowOriginHeader(boolean allowOriginHeader) {
        this.allowOriginHeader = allowOriginHeader;
    }

    public String getOriginHeaderUrl() {
        return originHeaderUrl;
    }

    /**
     * The value of the Origin header of the WebSocket handshake request, as the default for the endpoints of this
     * component. See the originHeaderUrl endpoint option.
     */
    public void setOriginHeaderUrl(String originHeaderUrl) {
        this.originHeaderUrl = originHeaderUrl;
    }

    protected VertxWebsocketHost createVertxWebsocketHost(
            VertxWebsocketHostConfiguration hostConfiguration, VertxWebsocketHostKey hostKey) {
        return new VertxWebsocketHost(getCamelContext(), hostConfiguration, hostKey);
    }

    /**
     * The host of an endpoint whose URI has no host, such as vertx-websocket:/chat. The default 0.0.0.0 makes the
     * server consumer bind to all network interfaces.
     */
    public void setDefaultHost(String defaultHost) {
        this.defaultHost = defaultHost;
    }

    public String getDefaultHost() {
        return this.defaultHost;
    }

    /**
     * The port of an endpoint whose URI has no port. With the default 0, the server consumer binds to a free port that
     * the operating system picks, and the producer and a consumer with consumeAsClient=true connect to port 80, or to
     * port 443 with TLS.
     */
    public void setDefaultPort(int defaultPort) {
        this.defaultPort = defaultPort;
    }

    public int getDefaultPort() {
        return this.defaultPort;
    }

    public boolean isSynchronous() {
        return synchronous;
    }

    /**
     * Whether the consumers route each message synchronously, as the default for the endpoints of this component. See
     * the synchronous endpoint option.
     */
    public void setSynchronous(boolean synchronous) {
        this.synchronous = synchronous;
    }
}
