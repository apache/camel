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
package org.apache.camel.component.a2a;

import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.security.GeneralSecurityException;
import java.time.Duration;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.locks.Lock;
import java.util.concurrent.locks.ReentrantLock;
import java.util.function.Supplier;

import javax.net.ssl.SSLContext;
import javax.net.ssl.SSLSession;

import org.apache.camel.Category;
import org.apache.camel.Consumer;
import org.apache.camel.Processor;
import org.apache.camel.Producer;
import org.apache.camel.RuntimeCamelException;
import org.apache.camel.component.a2a.auth.A2AAuthHandler;
import org.apache.camel.component.a2a.auth.A2ASecuritySchemeHandler;
import org.apache.camel.component.a2a.auth.ApiKeySchemeHandler;
import org.apache.camel.component.a2a.auth.HttpBearerSchemeHandler;
import org.apache.camel.component.a2a.auth.OAuth2SchemeHandler;
import org.apache.camel.component.a2a.auth.OpenIdConnectSchemeHandler;
import org.apache.camel.component.a2a.card.AgentCardLoader;
import org.apache.camel.component.a2a.card.AgentCardResolver;
import org.apache.camel.component.a2a.extension.A2AExtensionHandler;
import org.apache.camel.component.a2a.model.AgentCard;
import org.apache.camel.component.a2a.protocol.A2AProtocol;
import org.apache.camel.component.a2a.protocol.JsonRpcProtocol;
import org.apache.camel.component.a2a.protocol.RestProtocol;
import org.apache.camel.component.a2a.push.PushNotificationDispatcher;
import org.apache.camel.component.a2a.push.PushNotificationSubscriber;
import org.apache.camel.component.a2a.state.A2ATaskStore;
import org.apache.camel.component.a2a.state.GuardedTaskStore;
import org.apache.camel.component.a2a.state.InMemoryTaskStore;
import org.apache.camel.spi.BodyType;
import org.apache.camel.spi.BodyType.Carrier;
import org.apache.camel.spi.BodyTypes;
import org.apache.camel.spi.Metadata;
import org.apache.camel.spi.UriEndpoint;
import org.apache.camel.spi.UriParam;
import org.apache.camel.spi.UriPath;
import org.apache.camel.support.DefaultEndpoint;
import org.apache.camel.support.jsse.SSLContextParameters;
import org.apache.camel.support.service.ServiceHelper;
import org.apache.camel.util.function.Suppliers;
import org.apache.hc.client5.http.config.ConnectionConfig;
import org.apache.hc.client5.http.impl.async.CloseableHttpAsyncClient;
import org.apache.hc.client5.http.impl.async.HttpAsyncClients;
import org.apache.hc.client5.http.impl.nio.PoolingAsyncClientConnectionManagerBuilder;
import org.apache.hc.core5.util.Timeout;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Expose a route as an agent and call remote agents with the Agent2Agent (A2A) protocol.
 */
@UriEndpoint(
             firstVersion = "4.21.0",
             scheme = A2AConstants.SCHEME,
             title = "A2A",
             syntax = "a2a:agentCardSource",
             category = { Category.AI },
             headersClass = A2AConstants.class)
@BodyTypes(consumerOut = @BodyType(value = Carrier.TEXT,
                                   byOption = @BodyType.When(option = "dataFormat", value = "POJO", carriers = Carrier.POJO,
                                                             javaType = "org.apache.camel.component.a2a.model.Message"),
                                   description = "The message of the caller, for SendMessage and SendStreamingMessage (the"
                                                 + " component answers the task and push config requests itself): the text"
                                                 + " of its parts, one per line, a data part as JSON and a file part as its"
                                                 + " URL. With dataFormat POJO the Message, with RAW the Message as JSON"),
           consumerReply = @BodyType(value = { Carrier.TEXT, Carrier.BYTES, Carrier.STREAM, Carrier.FILE, Carrier.POJO },
                                     description = "The reply of the agent: text, sent as one text part (bytes, a stream or a"
                                                   + " file as their text), or Message content with the consumer task/context identity."
                                                   + " Another body is sent"
                                                   + " as text: a Task as the text of its last message, a Map or a POJO as its"
                                                   + " toString(): marshal it first. The reply goes in a Task, completed"
                                                   + " unless the CamelA2AReplyTaskState header says another state, or as a Message"
                                                   + " when the CamelA2AReplyType header is message"),
           producerIn = @BodyType(value = { Carrier.TEXT, Carrier.BYTES, Carrier.STREAM, Carrier.FILE, Carrier.POJO },
                                  byOption = {
                                          @BodyType.When(option = "operation", value = "TASK_GET", carriers = Carrier.ANY),
                                          @BodyType.When(option = "operation", value = "TASK_LIST", carriers = Carrier.ANY),
                                          @BodyType.When(option = "operation", value = "TASK_CANCEL", carriers = Carrier.ANY),
                                          @BodyType.When(option = "operation", value = "TASK_SUBSCRIBE",
                                                         carriers = Carrier.ANY),
                                          @BodyType.When(option = "operation", value = "PUSH_CONFIG_CREATE",
                                                         carriers = Carrier.POJO,
                                                         javaType = "org.apache.camel.component.a2a.model.TaskPushNotificationConfig"),
                                          @BodyType.When(option = "operation", value = "PUSH_CONFIG_GET",
                                                         carriers = Carrier.ANY),
                                          @BodyType.When(option = "operation", value = "PUSH_CONFIG_LIST",
                                                         carriers = Carrier.ANY),
                                          @BodyType.When(option = "operation", value = "PUSH_CONFIG_DELETE",
                                                         carriers = Carrier.ANY) },
                                  description = "The message to send: text, sent as one text part (bytes, a stream or a"
                                                + " file as their text), or a Message. Forwarding the original consumer Message"
                                                + " instance strips its task/context IDs; route-supplied copies retain theirs. MESSAGE_STREAM also"
                                                + " takes a SendMessageRequest. Another body is sent as its toString(), so a"
                                                + " Map or a POJO needs marshalling first, and JSON text is sent as text."
                                                + " PUSH_CONFIG_CREATE needs a TaskPushNotificationConfig, and the other"
                                                + " operations read headers, not the body"),
           producerOut = @BodyType(value = Carrier.TEXT,
                                   byOption = {
                                           @BodyType.When(option = "operation", value = "MESSAGE_STREAM",
                                                          carriers = Carrier.ITERATOR,
                                                          javaType = "org.apache.camel.component.a2a.streaming.SseEventIterator"),
                                           @BodyType.When(option = "operation", value = "TASK_GET", carriers = Carrier.TEXT),
                                           @BodyType.When(option = "operation", value = "TASK_LIST",
                                                          carriers = { Carrier.LIST, Carrier.NULL }),
                                           @BodyType.When(option = "operation", value = "TASK_CANCEL", carriers = Carrier.TEXT),
                                           @BodyType.When(option = "operation", value = "TASK_SUBSCRIBE",
                                                          carriers = Carrier.ITERATOR,
                                                          javaType = "org.apache.camel.component.a2a.streaming.SseEventIterator"),
                                           @BodyType.When(option = "operation", value = "PUSH_CONFIG_CREATE",
                                                          carriers = Carrier.POJO,
                                                          javaType = "org.apache.camel.component.a2a.model.TaskPushNotificationConfig"),
                                           @BodyType.When(option = "operation", value = "PUSH_CONFIG_GET",
                                                          carriers = Carrier.POJO,
                                                          javaType = "org.apache.camel.component.a2a.model.TaskPushNotificationConfig"),
                                           @BodyType.When(option = "operation", value = "PUSH_CONFIG_LIST",
                                                          carriers = { Carrier.LIST, Carrier.NULL }),
                                           @BodyType.When(option = "operation", value = "PUSH_CONFIG_DELETE",
                                                          carriers = Carrier.MAP),
                                           @BodyType.When(option = "dataFormat", value = "POJO", carriers = Carrier.POJO),
                                           @BodyType.When(option = "dataFormat", value = "RAW", carriers = Carrier.TEXT) },
                                   description = "The reply of the agent as text: the parts of the Message, or of the last"
                                                 + " message in the history of the Task, one per line. TASK_GET and"
                                                 + " TASK_CANCEL give the text of the Task, TASK_LIST a List of Task,"
                                                 + " MESSAGE_STREAM and TASK_SUBSCRIBE an Iterator of the events as they"
                                                 + " arrive (split it), and the push config operations a"
                                                 + " TaskPushNotificationConfig, a List of them, or an empty Map for delete."
                                                 + " With dataFormat POJO the Task or the Message, with RAW the JSON of the"
                                                 + " response as text (a stream of the events for MESSAGE_STREAM and"
                                                 + " TASK_SUBSCRIBE)"))
public class A2AEndpoint extends DefaultEndpoint {

    private static final Logger LOG = LoggerFactory.getLogger(A2AEndpoint.class);

    @UriPath
    @Metadata(required = true,
              description = "Where the agent card comes from: a JSON file on the classpath (classpath:) or in the file"
                            + " system (file:), an http:// or https:// URL that the endpoint downloads the card from when"
                            + " it starts (the producer with the first message when lazyStartProducer is true), or a plain"
                            + " name, which is the agent name when no card gives one. A URL that"
                            + " does not end with .json gets the path /.well-known/agent-card.json. The consumer serves"
                            + " the card as its own. The producer calls the URL that the card gives for protocolBinding,"
                            + " or this URL without the well-known path when the card gives none or when apiKey,"
                            + " bearerToken, oauthProfile or TLS key managers are configured.")
    private String agentCardSource;

    @UriParam
    private A2AConfiguration configuration;

    private volatile AgentCard resolvedCard;
    private volatile AgentCard consumerCard;
    private volatile boolean cardPending;
    private final Lock cardLock = new ReentrantLock();
    private A2AProtocol protocol;
    private A2ATaskStore taskStore;
    private boolean taskStoreOwned;
    private A2AAuthHandler authHandler;
    private PushNotificationDispatcher pushDispatcher;
    private ScheduledExecutorService pushDispatcherExecutor;
    private ExecutorService httpClientExecutor;
    private HttpClient httpClient;
    private boolean clientKeyManagersConfigured;
    private final Map<URI, Supplier<Boolean>> clientCertificateByOrigin = new ConcurrentHashMap<>();
    private HttpClient discoveryClient;
    private CloseableHttpAsyncClient pushWebhookHttpClient;
    private Map<String, A2AExtensionHandler> extensionHandlers = Map.of();
    private boolean producerCreated;
    private boolean consumerCreated;

    public A2AEndpoint(String uri, A2AComponent component, A2AConfiguration configuration) {
        super(uri, component);
        this.configuration = configuration;
    }

    @Override
    public Producer createProducer() throws Exception {
        producerCreated = true;
        return new A2AProducer(this);
    }

    @Override
    public Consumer createConsumer(Processor processor) throws Exception {
        consumerCreated = true;
        A2AConsumer consumer = new A2AConsumer(this, processor);
        configureConsumer(consumer);
        return consumer;
    }

    void configureNestedConsumer(Consumer consumer) throws Exception {
        configureConsumer(consumer);
    }

    @Override
    protected void doStart() throws Exception {
        super.doStart();

        configuration.validate();

        try {
            httpClientExecutor = getCamelContext().getExecutorServiceManager()
                    .newThreadPool(this, "A2AHttpClient", 1, 4);

            SSLContextParameters parameters = configuration.getSslContextParameters();
            SSLContext sslContext;
            try {
                sslContext = parameters != null ? parameters.createSSLContext(getCamelContext()) : null;
            } catch (GeneralSecurityException | IOException e) {
                throw new IllegalArgumentException(
                        "Cannot initialize A2A sslContextParameters. Check the TLS key and trust configuration.", e);
            }
            clientKeyManagersConfigured = parameters != null && parameters.getKeyManagers() != null;

            // 1-2. Load and resolve the card, but do not call a remote agent yet when the producer is started lazy.
            // The endpoint is started before its producer or consumer is created, so a consumer loads the card itself.
            discoveryClient = createHttpClient(HttpClient.Redirect.NEVER, sslContext);
            if (isLazyStartProducer() && AgentCardLoader.isUrl(agentCardSource)) {
                resolvedCard = null;
                consumerCard = null;
                cardPending = true;
            } else {
                loadCard();
            }

            // 3. Create protocol
            // TODO: Consider a registry-based ProtocolFactory when a third protocol binding is added.
            String binding = configuration.getProtocolBinding();
            if (A2AConstants.PROTOCOL_REST.equalsIgnoreCase(binding)) {
                protocol = new RestProtocol();
            } else if (A2AConstants.PROTOCOL_JSONRPC.equalsIgnoreCase(binding)) {
                protocol = new JsonRpcProtocol();
            } else {
                throw new IllegalArgumentException("Unsupported protocol binding: " + binding);
            }

            boolean roleKnown = producerCreated || consumerCreated;
            boolean initializeConsumerServices = consumerCreated || !roleKnown;

            // 4. Discover or create task store for consumer-side operation serving
            if (initializeConsumerServices) {
                taskStore = getCamelContext().getRegistry().findSingleByType(A2ATaskStore.class);
                if (taskStore != null) {
                    taskStore = new GuardedTaskStore(taskStore, configuration.isAllowLocalWebhookUrls());
                    taskStoreOwned = false;
                } else {
                    LOG.debug("No A2ATaskStore found in registry, creating InMemoryTaskStore");
                    InMemoryTaskStore memStore = new InMemoryTaskStore();
                    memStore.setCompletedTaskTtlMs(configuration.getCompletedTaskTtl());
                    memStore.setAllowLocalWebhookUrls(configuration.isAllowLocalWebhookUrls());
                    taskStore = memStore;
                    taskStoreOwned = true;
                }
            }

            // 5. Create shared HTTP client for producers
            httpClient = configuration.isFollowRedirects()
                    ? createHttpClient(HttpClient.Redirect.NORMAL, sslContext) : discoveryClient;

            // 6. Create push notification dispatcher and wire to store for consumers
            if (initializeConsumerServices) {
                pushDispatcherExecutor = getCamelContext().getExecutorServiceManager()
                        .newScheduledThreadPool(this, "A2APushDispatcher", 4);
                pushWebhookHttpClient = createPushWebhookHttpClient();
                pushWebhookHttpClient.start();
                pushDispatcher = new PushNotificationDispatcher(
                        pushWebhookHttpClient, taskStore,
                        configuration.getPushRetryAttempts(),
                        configuration.getPushRetryBackoffMs(),
                        pushDispatcherExecutor,
                        configuration.isAllowLocalWebhookUrls());
                taskStore.addGlobalSubscriber(new PushNotificationSubscriber(pushDispatcher));
            }

            // 7. Discover security scheme handlers and create auth handler
            Map<String, A2ASecuritySchemeHandler> schemeHandlers = discoverSchemeHandlers();
            authHandler = new A2AAuthHandler(configuration, schemeHandlers);

            // 8. Discover protocol extension handlers
            extensionHandlers = discoverExtensionHandlers();
        } catch (Exception e) {
            cleanupEndpointResources();
            throw e;
        }
    }

    @Override
    protected void doStop() throws Exception {
        cleanupEndpointResources();
        super.doStop();
    }

    /**
     * Loads the card that was not loaded when the endpoint started, as lazyStartProducer is true. When it fails, the
     * next call tries again.
     */
    void loadPendingCard() throws Exception {
        if (cardPending) {
            cardLock.lock();
            try {
                if (cardPending) {
                    loadCard();
                    cardPending = false;
                }
            } finally {
                cardLock.unlock();
            }
        }
    }

    private void loadCard() throws Exception {
        // 1. Load card from file/classpath/URL
        AgentCardLoader loader = new AgentCardLoader(
                discoveryClient,
                Duration.ofMillis(configuration.getConnectTimeout()));
        AgentCard fileCard = loader.load(agentCardSource,
                (uri, session) -> clientCertificateByOrigin.put(httpsOrigin(uri),
                        Suppliers.constant(session.getLocalPrincipal() != null)));

        // 2. Resolve card with layered precedence: file < bean < URI params
        AgentCard declared = AgentCardResolver.merge(fileCard, configuration.getAgentCard(), agentCardSource,
                configuration.getName(), configuration.getDescription(), configuration.getVersion());
        resolvedCard = AgentCardResolver.withDefaultInterface(declared, A2AConstants.PROTOCOL_REST);
        consumerCard = AgentCardResolver.withDefaultInterface(declared, configuration.getProtocolBinding());
    }

    HttpClient getHttpClient() {
        return httpClient;
    }

    public String getAgentCardSource() {
        return agentCardSource;
    }

    /**
     * Where the agent card comes from: a JSON file on the classpath (classpath:) or in the file system (file:), an
     * http:// or https:// URL that the endpoint downloads the card from when it starts (the producer with the first
     * message when lazyStartProducer is true), or a plain name, which is the agent name when no card gives one. A URL
     * that does not end with .json gets the path /.well-known/agent-card.json. The consumer serves the card as its own.
     * The producer calls the URL that the card gives for protocolBinding, or this URL without the well-known path when
     * the card gives none or when apiKey, bearerToken, oauthProfile or TLS key managers are configured.
     */
    public void setAgentCardSource(String agentCardSource) {
        this.agentCardSource = agentCardSource;
    }

    A2AConfiguration getConfiguration() {
        return configuration;
    }

    /**
     * The resolved card used by producers, including the REST fallback for a legacy URL. It is <tt>null</tt> until the
     * first message when the card is downloaded from a URL and lazyStartProducer is true.
     */
    public AgentCard getResolvedCard() {
        return resolvedCard;
    }

    /** The local card with the binding configured on the consumer. */
    public AgentCard getConsumerCard() {
        return consumerCard;
    }

    A2AProtocol getProtocol() {
        return protocol;
    }

    A2ATaskStore getTaskStore() {
        return taskStore;
    }

    A2AAuthHandler getAuthHandler() {
        return authHandler;
    }

    Map<String, A2AExtensionHandler> getExtensionHandlers() {
        return extensionHandlers;
    }

    boolean hasClientKeyManagers() {
        // An engine-aware key manager can select an identity during the handshake. Pin its destination even before then.
        return clientKeyManagersConfigured;
    }

    boolean verifyMutualTlsAt(URI destination) {
        if (!clientKeyManagersConfigured || !"https".equalsIgnoreCase(destination.getScheme())) {
            return false;
        }
        // Concurrent first calls share the probe outside the map lock. Only a completed handshake is cached.
        return clientCertificateByOrigin.computeIfAbsent(httpsOrigin(destination),
                origin -> Suppliers.memorize(() -> probeClientCertificate(origin))).get();
    }

    private static URI httpsOrigin(URI uri) {
        int port = uri.getPort();
        return URI.create("https://" + uri.getHost() + (port == -1 || port == 443 ? "" : ":" + port) + "/");
    }

    private boolean probeClientCertificate(URI origin) {
        // A file/bean card or an explicit host can select a peer other than the discovery peer.
        // HEAD obtains its TLS session without invoking an A2A operation or following redirects.
        HttpRequest probe = HttpRequest.newBuilder(origin)
                .method("HEAD", HttpRequest.BodyPublishers.noBody())
                .timeout(Duration.ofMillis(configuration.getConnectTimeout())).build();
        try {
            return discoveryClient.send(probe, HttpResponse.BodyHandlers.discarding()).sslSession()
                    .map(SSLSession::getLocalPrincipal).isPresent();
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new RuntimeCamelException("Interrupted checking the A2A client certificate", e);
        } catch (IOException e) {
            throw new RuntimeCamelException("Cannot check the A2A client certificate at the configured HTTPS origin", e);
        }
    }

    private HttpClient createHttpClient(HttpClient.Redirect redirectPolicy, SSLContext sslContext) {
        HttpClient.Builder builder = HttpClient.newBuilder()
                .executor(httpClientExecutor)
                .followRedirects(redirectPolicy)
                .connectTimeout(Duration.ofMillis(configuration.getConnectTimeout()));
        if (sslContext != null) {
            builder.sslContext(sslContext);
        }
        return builder.build();
    }

    /**
     * Creates the client used to deliver push notifications to caller-registered webhooks. Redirects are never
     * followed: a redirect would be resolved and connected to by the client itself, escaping the SSRF validation
     * applied to the registered URL. The dispatcher pins each request to the address it validated.
     */
    CloseableHttpAsyncClient createPushWebhookHttpClient() {
        return HttpAsyncClients.custom()
                .disableRedirectHandling()
                .setConnectionManager(PoolingAsyncClientConnectionManagerBuilder.create()
                        .setDefaultConnectionConfig(ConnectionConfig.custom()
                                .setConnectTimeout(Timeout.ofMilliseconds(configuration.getConnectTimeout()))
                                .build())
                        .build())
                .build();
    }

    private void cleanupEndpointResources() {
        if (taskStoreOwned && taskStore != null) {
            try {
                ServiceHelper.stopService(taskStore);
            } catch (Exception e) {
                LOG.debug("Error stopping A2A task store: {}", e.getMessage());
            }
        }
        if (pushDispatcher != null) {
            pushDispatcher.shutdown();
        }
        pushDispatcher = null;
        if (pushWebhookHttpClient != null) {
            try {
                pushWebhookHttpClient.close();
            } catch (Exception e) {
                LOG.debug("Error closing A2A push webhook HTTP client: {}", e.getMessage());
            }
            pushWebhookHttpClient = null;
        }
        if (pushDispatcherExecutor != null) {
            getCamelContext().getExecutorServiceManager().shutdownNow(pushDispatcherExecutor);
            pushDispatcherExecutor = null;
        }
        if (httpClient != null && httpClient != discoveryClient) {
            httpClient.shutdownNow();
        }
        httpClient = null;
        if (discoveryClient != null) {
            discoveryClient.shutdownNow();
            discoveryClient = null;
        }
        if (httpClientExecutor != null) {
            getCamelContext().getExecutorServiceManager().shutdownGraceful(httpClientExecutor);
            httpClientExecutor = null;
        }
        clientCertificateByOrigin.clear();
        cardPending = false;
        protocol = null;
        authHandler = null;
        extensionHandlers = Map.of();
    }

    private Map<String, A2ASecuritySchemeHandler> discoverSchemeHandlers() {
        Map<String, A2ASecuritySchemeHandler> handlerMap = new LinkedHashMap<>();

        // Default handlers
        handlerMap.put("http", new HttpBearerSchemeHandler());
        handlerMap.put("apiKey", new ApiKeySchemeHandler());
        handlerMap.put("oauth2", new OAuth2SchemeHandler());
        handlerMap.put("openIdConnect", new OpenIdConnectSchemeHandler());

        // User-registered handlers override defaults
        Set<A2ASecuritySchemeHandler> discovered = getCamelContext().getRegistry()
                .findByType(A2ASecuritySchemeHandler.class);
        for (A2ASecuritySchemeHandler handler : discovered) {
            handlerMap.put(handler.schemeType(), handler);
            LOG.info("Registered custom A2ASecuritySchemeHandler for scheme type: {}", handler.schemeType());
        }

        return handlerMap;
    }

    private Map<String, A2AExtensionHandler> discoverExtensionHandlers() {
        Map<String, A2AExtensionHandler> handlerMap = new LinkedHashMap<>();
        Set<A2AExtensionHandler> discovered = getCamelContext().getRegistry()
                .findByType(A2AExtensionHandler.class);
        for (A2AExtensionHandler handler : discovered) {
            String uri = handler.extensionUri();
            if (uri != null && !uri.isBlank()) {
                handlerMap.put(uri, handler);
                LOG.debug("Registered custom A2AExtensionHandler for extension URI: {}", uri);
            }
        }
        return handlerMap;
    }
}
