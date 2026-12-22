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
import java.util.Arrays;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.locks.Lock;
import java.util.concurrent.locks.ReentrantLock;
import java.util.function.BiConsumer;
import java.util.stream.Collectors;

import io.vertx.core.Vertx;
import io.vertx.core.http.ServerWebSocket;
import io.vertx.core.http.WebSocket;
import io.vertx.core.http.WebSocketClient;
import io.vertx.core.http.WebSocketClientOptions;
import io.vertx.core.http.WebSocketConnectOptions;
import org.apache.camel.Category;
import org.apache.camel.Consumer;
import org.apache.camel.Exchange;
import org.apache.camel.Processor;
import org.apache.camel.Producer;
import org.apache.camel.component.vertx.common.VertxHelper;
import org.apache.camel.spi.BodyType;
import org.apache.camel.spi.BodyType.Carrier;
import org.apache.camel.spi.BodyTypes;
import org.apache.camel.spi.EndpointServiceLocation;
import org.apache.camel.spi.HeaderFilterStrategy;
import org.apache.camel.spi.HeaderFilterStrategyAware;
import org.apache.camel.spi.UriEndpoint;
import org.apache.camel.spi.UriParam;
import org.apache.camel.support.DefaultEndpoint;
import org.apache.camel.support.DefaultHeaderFilterStrategy;
import org.apache.camel.support.jsse.SSLContextParameters;
import org.apache.camel.util.ObjectHelper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import static org.apache.camel.component.vertx.websocket.VertxWebsocketConstants.DEFAULT_VERTX_CLIENT_WSS_PORT;
import static org.apache.camel.component.vertx.websocket.VertxWebsocketConstants.DEFAULT_VERTX_CLIENT_WS_PORT;
import static org.apache.camel.component.vertx.websocket.VertxWebsocketConstants.ORIGIN_HTTP_HEADER_NAME;

/**
 * Receive and send WebSocket messages with Vert.x, as a WebSocket server or as a client of a remote WebSocket server.
 */
@UriEndpoint(firstVersion = "3.5.0", scheme = "vertx-websocket", title = "Vert.x WebSocket",
             syntax = "vertx-websocket:host:port/path", category = { Category.HTTP, Category.NETWORKING },
             headersClass = VertxWebsocketConstants.class, lenientProperties = true)
@BodyTypes(consumerOut = @BodyType(value = { Carrier.TEXT, Carrier.BYTES },
                                   byOption = @BodyType.When(option = "fireWebSocketConnectionEvents", value = "true",
                                                             carriers = {
                                                                     Carrier.TEXT, Carrier.BYTES, Carrier.POJO,
                                                                     Carrier.NULL }),
                                   description = "The message received: a String for a text frame, a byte array for a binary"
                                                 + " frame. With fireWebSocketConnectionEvents=true, the OPEN event has the"
                                                 + " Vert.x ServerWebSocket as body and the CLOSE event no body: the"
                                                 + " CamelVertxWebsocket.event header tells them apart"),
           producerIn = @BodyType(value = { Carrier.NULL, Carrier.TEXT, Carrier.BYTES, Carrier.STREAM, Carrier.FILE },
                                  description = "A String is sent as a text frame and a byte array as a binary frame; any other"
                                                + " body is converted to a String and sent as a text frame, so a stream with"
                                                + " binary content must be converted to bytes first, and a Map or a POJO is sent"
                                                + " as its toString: marshal it first. No body sends nothing"),
           producerOut = @BodyType(Carrier.UNCHANGED))
public class VertxWebsocketEndpoint extends DefaultEndpoint implements EndpointServiceLocation, HeaderFilterStrategyAware {

    private static final Logger LOG = LoggerFactory.getLogger(VertxWebsocketEndpoint.class);

    @UriParam
    private VertxWebsocketConfiguration configuration;
    @UriParam(label = "consumer", defaultValue = "false",
              description = "Whether the consumer routes each message synchronously. When true, the route runs on a thread of the"
                            + " Vert.x worker pool, which waits until the route is complete, so the size of the worker pool limits"
                            + " how many messages are routed at the same time. When false, the route starts on a worker thread"
                            + " with the asynchronous routing engine, and the worker thread is free as soon as the route continues"
                            + " on another thread (such as an asynchronous producer), so the worker pool no longer limits the"
                            + " messages in flight. Keep it false for a route that calls an asynchronous producer using the same"
                            + " Vert.x (such as vertx-http): with true, such messages can occupy every worker thread while their"
                            + " producers need a worker thread to complete, and then no message completes.")
    private boolean synchronous;
    @UriParam(label = "advanced",
              description = "To use a custom HeaderFilterStrategy to filter the query and path parameters of the WebSocket"
                            + " handshake request, which the server consumer sets as headers of each exchange. The producer"
                            + " does not use it.")
    private HeaderFilterStrategy headerFilterStrategy;

    private WebSocketClient client;
    private WebSocketClientOptions resolvedClientOptions;
    private volatile WebSocket webSocket;
    // the consumer that last registered handlers on the endpoint's WebSocket, guarded by clientConsumerConnectLock
    private VertxWebsocketClientConsumer handlerOwner;
    private final Lock clientConsumerConnectLock = new ReentrantLock();

    public VertxWebsocketEndpoint(String uri, VertxWebsocketComponent component, VertxWebsocketConfiguration configuration) {
        super(uri, component);
        this.configuration = configuration;
    }

    @Override
    public String getServiceUrl() {
        return configuration.getHost() + ":" + configuration.getPort();
    }

    @Override
    public String getServiceProtocol() {
        return "websocket";
    }

    @Override
    public boolean isLenientProperties() {
        // Enable custom query parameters to be passed on the producer WebSocket URI
        return true;
    }

    @Override
    public VertxWebsocketComponent getComponent() {
        return (VertxWebsocketComponent) super.getComponent();
    }

    @Override
    public Producer createProducer() throws Exception {
        return new VertxWebsocketProducer(this);
    }

    @Override
    public Consumer createConsumer(Processor processor) throws Exception {
        Consumer consumer;
        if (getConfiguration().isConsumeAsClient()) {
            consumer = new VertxWebsocketClientConsumer(this, processor);
        } else {
            consumer = new VertxWebsocketConsumer(this, processor);
        }
        configureConsumer(consumer);
        return consumer;
    }

    @Override
    protected void doStop() throws Exception {
        // the lock guards the WebSocket and the client against a send or a reconnect that connects at the same time
        clientConsumerConnectLock.lock();
        try {
            if (webSocket != null && !webSocket.isClosed()) {
                webSocket.close();
                webSocket = null;
            }

            if (client != null) {
                client.close();
                client = null;
            }
        } finally {
            clientConsumerConnectLock.unlock();
        }

        super.doStop();
    }

    public VertxWebsocketConfiguration getConfiguration() {
        return configuration;
    }

    @Override
    public HeaderFilterStrategy getHeaderFilterStrategy() {
        if (headerFilterStrategy == null) {
            headerFilterStrategy = new DefaultHeaderFilterStrategy();
        }
        return headerFilterStrategy;
    }

    /**
     * To use a custom HeaderFilterStrategy to filter the query and path parameters of the WebSocket handshake request,
     * which the server consumer sets as headers of each exchange. The producer does not use it.
     */
    @Override
    public void setHeaderFilterStrategy(HeaderFilterStrategy headerFilterStrategy) {
        this.headerFilterStrategy = headerFilterStrategy;
    }

    public boolean isSynchronous() {
        return synchronous;
    }

    /**
     * Whether the consumer routes each message synchronously. When true, the route runs on a thread of the Vert.x
     * worker pool, which waits until the route is complete, so the size of the worker pool limits how many messages are
     * routed at the same time. When false, the route starts on a worker thread with the asynchronous routing engine,
     * and the worker thread is free as soon as the route continues on another thread (such as an asynchronous
     * producer), so the worker pool no longer limits the messages in flight. Keep it false for a route that calls an
     * asynchronous producer using the same Vert.x (such as vertx-http): with true, such messages can occupy every
     * worker thread while their producers need a worker thread to complete, and then no message completes.
     */
    public void setSynchronous(boolean synchronous) {
        this.synchronous = synchronous;
    }

    protected Vertx getVertx() {
        return getComponent().getVertx();
    }

    /**
     * The lock that guards the client and the WebSocket of this endpoint: every lookup or connect of the shared
     * WebSocket is made under it, by the producers and by the client consumers ({@code consumeAsClient=true}). It
     * belongs to the endpoint and not to the consumer, because a route that is stopped and started again gets a new
     * consumer while a reconnect attempt of the previous one can still be running: a stop cancels its pending connect,
     * but an attempt that was already scheduled can still take the lock.
     * <p>
     * A connect holds the lock until its handshake completes or the connect timeout expires, so a send that arrives
     * meanwhile on the same endpoint waits for it. When the remote host does not answer at all, the senders that wait
     * each run their own connect in turn, as the client consumers already do when they reconnect.
     */
    Lock getClientConsumerConnectLock() {
        return clientConsumerConnectLock;
    }

    /**
     * Clears the message, close, and exception handlers on the endpoint's WebSocket, but only if it is still open and
     * {@code consumer} is the current handler owner. The caller must hold {@link #clientConsumerConnectLock}.
     * <p>
     * Checking the consumer rather than the socket prevents one consumer from detaching another's handlers when two
     * routes consume the same {@code consumeAsClient} URI and therefore share this endpoint's WebSocket.
     */
    void clearWebSocketHandlers(VertxWebsocketClientConsumer consumer) {
        if (consumer != null && handlerOwner == consumer && webSocket != null && !webSocket.isClosed()) {
            webSocket.textMessageHandler(null);
            webSocket.binaryMessageHandler(null);
            webSocket.closeHandler(null);
            webSocket.exceptionHandler(null);
            handlerOwner = null;
        }
    }

    /**
     * Records {@code consumer} as the current handler owner on the endpoint's WebSocket. The caller must hold
     * {@link #clientConsumerConnectLock}.
     */
    void setHandlerOwner(VertxWebsocketClientConsumer consumer) {
        this.handlerOwner = consumer;
    }

    /**
     * Closes the given WebSocket, and makes the next {@link #getWebSocket()} connect again instead of returning it. A
     * WebSocket only reports itself as closed once the closing handshake with the server is done. The caller must hold
     * {@link #clientConsumerConnectLock}.
     */
    void discardWebSocket(WebSocket discarded) {
        if (webSocket == discarded) {
            webSocket = null;
            handlerOwner = null;
        }
        discarded.close();
    }

    protected WebSocket getWebSocket() throws Exception {
        return getWebSocket((java.util.function.Consumer<WebSocket>) null);
    }

    /**
     * Connects to the WebSocket server, optionally invoking a setup callback on the socket <em>before</em> the blocking
     * {@code future.get()} returns. This guarantees that any message/close/exception handlers supplied by the callback
     * are registered atomically with the connection, so no messages sent by the server immediately after the handshake
     * can be missed.
     * <p>
     * If the WebSocket is already open (e.g. a producer connected first, or the consumer route was stopped and
     * restarted while the connection was healthy), the setup callback is still invoked on the existing socket so that
     * the caller's handlers are registered.
     */
    protected WebSocket getWebSocket(java.util.function.Consumer<WebSocket> setupCallback) throws Exception {
        return getWebSocket(setupCallback != null ? (ws, alreadyOpen) -> setupCallback.accept(ws) : null);
    }

    /**
     * Like {@link #getWebSocket(java.util.function.Consumer)}, but the setup callback also receives a flag indicating
     * whether the WebSocket was already open before this call ({@code true}) or was newly connected ({@code false}).
     * This lets the caller distinguish the two cases without a racy external check, since {@code getWebSocket} itself
     * knows which branch it took.
     */
    WebSocket getWebSocket(BiConsumer<WebSocket, Boolean> setupCallback) throws Exception {
        return getWebSocket(setupCallback, null);
    }

    /**
     * Like {@link #getWebSocket(BiConsumer)}, but {@code onPending} receives the future of a new connect before the
     * caller waits for it. Cancelling that future ends the wait at once: the connect is abandoned, this call throws a
     * {@link java.util.concurrent.CancellationException}, and a handshake that completes later closes its WebSocket.
     * {@code onPending} may be {@code null}, and is not called when the WebSocket is already open.
     * <p>
     * The WebSocket is shared by the producers and the client consumers of the endpoint, so it is looked up or
     * connected under {@link #clientConsumerConnectLock}: producers that send at the same time on a new endpoint would
     * otherwise each create a client and connect, and the one that replaces the other's client and WebSocket makes it
     * fail.
     */
    WebSocket getWebSocket(
            BiConsumer<WebSocket, Boolean> setupCallback,
            java.util.function.Consumer<CompletableFuture<WebSocket>> onPending)
            throws Exception {
        clientConsumerConnectLock.lock();
        try {
            return connectWebSocket(setupCallback, onPending);
        } finally {
            clientConsumerConnectLock.unlock();
        }
    }

    private WebSocket connectWebSocket(
            BiConsumer<WebSocket, Boolean> setupCallback,
            java.util.function.Consumer<CompletableFuture<WebSocket>> onPending)
            throws Exception {
        if (client == null) {
            resolvedClientOptions = configuration.getClientOptions();
            if (resolvedClientOptions == null) {
                resolvedClientOptions = new WebSocketClientOptions();
            }

            SSLContextParameters sslContextParameters = configuration.getSslContextParameters();
            if (sslContextParameters != null) {
                VertxHelper.setupSSLOptions(getCamelContext(), sslContextParameters, resolvedClientOptions);
            }

            client = getVertx().createWebSocketClient(resolvedClientOptions);
        }

        if (webSocket == null || webSocket.isClosed()) {
            WebSocketConnectOptions connectOptions = getWebSocketConnectOptions(resolvedClientOptions);
            CompletableFuture<WebSocket> future = new CompletableFuture<>();
            client.connect(connectOptions).onComplete(result -> {
                if (result.succeeded()) {
                    WebSocket ws = result.result();
                    if (future.isDone()) {
                        // the caller gave up waiting (see below): nobody would use or close this WebSocket
                        ws.close();
                        return;
                    }
                    LOG.info("Connected to WebSocket on {}", ws.remoteAddress());
                    if (setupCallback != null) {
                        try {
                            setupCallback.accept(ws, false);
                        } catch (Exception e) {
                            ws.close();
                            future.completeExceptionally(e);
                            return;
                        }
                    }
                    if (!future.complete(ws)) {
                        ws.close();
                    }
                } else {
                    future.completeExceptionally(result.cause());
                }
            });
            if (onPending != null) {
                onPending.accept(future);
            }
            try {
                webSocket = future.get(resolvedClientOptions.getConnectTimeout(), TimeUnit.MILLISECONDS);
            } catch (Exception e) {
                webSocket = null;
                abandonConnect(future);
                throw e;
            }
        } else {
            if (setupCallback != null) {
                // WebSocket already open — register the caller's handlers on the existing socket (CAMEL-25601).
                setupCallback.accept(webSocket, true);
            }
        }
        return webSocket;
    }

    /**
     * Gives up on a connect the caller stopped waiting for. A connect that completes from now on closes its own
     * WebSocket. One that completed after the wait timed out but before this call is closed here, as nobody will use
     * it.
     */
    static void abandonConnect(CompletableFuture<WebSocket> future) {
        if (!future.cancel(false) && !future.isCompletedExceptionally()) {
            // the future completed normally, so join() returns at once
            future.join().close();
        }
    }

    protected WebSocket getWebSocket(Exchange exchange) throws Exception {
        // The handler stays on the WebSocket after the exchange is done. A lost connection is not set on the exchange: a
        // closed WebSocket is replaced by a new connection on the next send, and a write in flight fails through its result
        return getWebSocket().exceptionHandler(exception -> {
            if (!VertxWebsocketHelper.isConnectionClosed(exception)) {
                exchange.setException(exception);
            }
        });
    }

    protected WebSocketConnectOptions getWebSocketConnectOptions(WebSocketClientOptions options) {
        URI websocketURI = configuration.getWebsocketURI();
        WebSocketConnectOptions connectOptions = new WebSocketConnectOptions();
        connectOptions.setHost(websocketURI.getHost());
        connectOptions.setURI(rawPathAndQuery(websocketURI));
        connectOptions.setSsl(options.isSsl() || websocketURI.getScheme().length() == 3);

        if (websocketURI.getPort() > 0) {
            connectOptions.setPort(websocketURI.getPort());
        } else {
            connectOptions.setPort(connectOptions.isSsl() ? DEFAULT_VERTX_CLIENT_WSS_PORT : DEFAULT_VERTX_CLIENT_WS_PORT);
        }

        String subProtocols = configuration.getClientSubProtocols();
        if (ObjectHelper.isNotEmpty(subProtocols)) {
            connectOptions.setSubProtocols(Arrays.asList(subProtocols.split(",")));
        }

        connectOptions.setAllowOriginHeader(configuration.isAllowOriginHeader());

        String defaultOriginHeader = configuration.getOriginHeaderUrl();
        if (ObjectHelper.isNotEmpty(defaultOriginHeader)) {
            connectOptions.addHeader(ORIGIN_HTTP_HEADER_NAME, defaultOriginHeader);
        }

        if (ObjectHelper.isNotEmpty(configuration.getHandshakeHeaders())) {
            configuration.getHandshakeHeaders()
                    .forEach((headerName, headerValue) -> connectOptions.addHeader(headerName, headerValue.toString()));
        }

        return connectOptions;
    }

    /**
     * The path and query of the request to the remote server, as they are encoded in the URI, so a RAW value with + or
     * & reaches the server as written. URISupport.pathAndQueryOf uses the decoded path and query.
     */
    static String rawPathAndQuery(URI uri) {
        String path = uri.getRawPath();
        if (ObjectHelper.isEmpty(path)) {
            path = "/";
        }
        String query = uri.getRawQuery();
        return ObjectHelper.isNotEmpty(query) ? path + "?" + query : path;
    }

    protected Map<VertxWebsocketHostKey, VertxWebsocketHost> getVertxHostRegistry() {
        return getComponent().getVertxHostRegistry();
    }

    /**
     * Finds a WebSocket associated with host for the given connection key
     */
    protected ServerWebSocket findPeerForConnectionKey(String connectionKey) {
        Map<VertxWebsocketHostKey, VertxWebsocketHost> registry = getVertxHostRegistry();
        for (VertxWebsocketHost host : registry.values()) {
            VertxWebsocketPeer peer = host.getConnectedPeer(connectionKey);
            if (peer != null && host.isManagedHost(getConfiguration().getWebsocketURI().getHost())
                    && host.isManagedPort(getConfiguration().getWebsocketURI().getPort())) {
                return peer.getWebSocket();
            }
        }
        return null;
    }

    /**
     * Whether a server consumer of this component serves the host name and port of this endpoint, so that a peer with a
     * connection key can be connected to it
     */
    protected boolean isServedByServerConsumer() {
        URI websocketURI = getConfiguration().getWebsocketURI();
        return getVertxHostRegistry()
                .values()
                .stream()
                .anyMatch(host -> host.isManagedHost(websocketURI.getHost())
                        && host.isManagedPort(websocketURI.getPort())
                        && host.isServingConsumers());
    }

    /**
     * Finds all WebSockets associated with a host matching this endpoint configured port and resource path
     */
    protected Map<String, ServerWebSocket> findPeersForHostPort() {
        return getVertxHostRegistry()
                .values()
                .stream()
                .filter(host -> host.isManagedHost(getConfiguration().getWebsocketURI().getHost()))
                .filter(host -> host.isManagedPort(getConfiguration().getWebsocketURI().getPort()))
                .flatMap(host -> host.getConnectedPeers().stream())
                .filter(connectedPeer -> {
                    String producerPath = getConfiguration().getWebsocketURI().getPath();
                    String peerConnectedPath;
                    if (producerPath.contains("{") || producerPath.contains("*")) {
                        peerConnectedPath = connectedPeer.getRawPath();
                    } else {
                        peerConnectedPath = connectedPeer.getPath();
                    }
                    return VertxWebsocketHelper.webSocketHostPathMatches(peerConnectedPath, producerPath);
                })
                .collect(Collectors.toMap(VertxWebsocketPeer::getConnectionKey, VertxWebsocketPeer::getWebSocket));
    }
}
