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
package org.apache.camel.component.opensearch;

import java.io.Closeable;
import java.io.IOException;
import java.io.InputStream;
import java.security.KeyStore;
import java.security.cert.Certificate;
import java.security.cert.CertificateFactory;
import java.time.Duration;
import java.util.Collection;
import java.util.List;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Supplier;

import javax.net.ssl.SSLContext;
import javax.net.ssl.TrustManagerFactory;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.SerializationFeature;
import org.apache.camel.AsyncCallback;
import org.apache.camel.CamelExchangeException;
import org.apache.camel.Exchange;
import org.apache.camel.Message;
import org.apache.camel.support.DefaultAsyncProducer;
import org.apache.camel.support.ResourceHelper;
import org.apache.camel.util.IOHelper;
import org.apache.camel.util.ObjectHelper;
import org.apache.hc.client5.http.auth.CredentialsProvider;
import org.apache.hc.client5.http.auth.UsernamePasswordCredentials;
import org.apache.hc.client5.http.config.ConnectionConfig;
import org.apache.hc.client5.http.config.RequestConfig;
import org.apache.hc.client5.http.impl.nio.PoolingAsyncClientConnectionManagerBuilder;
import org.apache.hc.client5.http.ssl.ClientTlsStrategyBuilder;
import org.apache.hc.core5.http.HttpHost;
import org.apache.hc.core5.http.nio.ssl.TlsStrategy;
import org.apache.hc.core5.util.Timeout;
import org.opensearch.client.Node;
import org.opensearch.client.RestClient;
import org.opensearch.client.RestClientBuilder;
import org.opensearch.client.json.jackson.JacksonJsonpMapper;
import org.opensearch.client.opensearch.OpenSearchAsyncClient;
import org.opensearch.client.opensearch.OpenSearchClient;
import org.opensearch.client.opensearch._types.WriteResponseBase;
import org.opensearch.client.opensearch.core.BulkRequest;
import org.opensearch.client.opensearch.core.BulkResponse;
import org.opensearch.client.opensearch.core.DeleteRequest;
import org.opensearch.client.opensearch.core.DeleteResponse;
import org.opensearch.client.opensearch.core.GetRequest;
import org.opensearch.client.opensearch.core.IndexRequest;
import org.opensearch.client.opensearch.core.MgetRequest;
import org.opensearch.client.opensearch.core.MgetResponse;
import org.opensearch.client.opensearch.core.MsearchRequest;
import org.opensearch.client.opensearch.core.MsearchResponse;
import org.opensearch.client.opensearch.core.SearchRequest;
import org.opensearch.client.opensearch.core.SearchResponse;
import org.opensearch.client.opensearch.core.UpdateRequest;
import org.opensearch.client.opensearch.core.UpdateResponse;
import org.opensearch.client.opensearch.indices.DeleteIndexRequest;
import org.opensearch.client.opensearch.indices.DeleteIndexResponse;
import org.opensearch.client.opensearch.indices.ExistsRequest;
import org.opensearch.client.sniff.OpenSearchNodesSniffer;
import org.opensearch.client.sniff.SniffOnFailureListener;
import org.opensearch.client.sniff.Sniffer;
import org.opensearch.client.sniff.SnifferBuilder;
import org.opensearch.client.transport.OpenSearchTransport;
import org.opensearch.client.transport.endpoints.BooleanResponse;
import org.opensearch.client.transport.rest_client.RestClientTransport;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import static org.apache.camel.component.opensearch.OpensearchConstants.PARAM_SCROLL;
import static org.apache.camel.component.opensearch.OpensearchConstants.PARAM_SCROLL_KEEP_ALIVE_MS;

/**
 * Represents an Opensearch producer.
 */
class OpensearchProducer extends DefaultAsyncProducer {

    private static final Logger LOG = LoggerFactory.getLogger(OpensearchProducer.class);

    protected final OpensearchConfiguration configuration;
    private final OpenSearchClient openSearchClient;
    private volatile RestClient client;
    // true when this producer created the client, false when the client is the one of the component, which is
    // shared by every endpoint of the component and is not this producer's to close
    private volatile boolean clientCreated;
    private Sniffer sniffer;

    public OpensearchProducer(OpensearchEndpoint endpoint, OpensearchConfiguration configuration) {
        super(endpoint);
        this.configuration = configuration;
        this.client = endpoint.getClient();
        this.openSearchClient = endpoint.getOpenSearchClient();
    }

    private OpensearchOperation resolveOperation(Exchange exchange) {
        // 1. Operation can be driven by either (in order of preference):
        // a. If the body is an ActionRequest the operation is set by the type
        // of request.
        // b. If the body is not an ActionRequest, the operation is set by the
        // header if it exists.
        // c. If neither the operation can not be derived from the body or
        // header, the configuration is used.
        // In the event we can't discover the operation from a, b or c we throw
        // an error.
        Object request = exchange.getIn().getBody();
        if (ObjectHelper.isNotEmpty(request)) {
            LOG.debug("Operation request body: {}", request);
        }

        if (request instanceof IndexRequest) {
            return OpensearchOperation.Index;
        } else if (request instanceof GetRequest) {
            return OpensearchOperation.GetById;
        } else if (request instanceof MgetRequest) {
            return OpensearchOperation.MultiGet;
        } else if (request instanceof UpdateRequest) {
            return OpensearchOperation.Update;
        } else if (request instanceof BulkRequest) {
            return OpensearchOperation.Bulk;
        } else if (request instanceof DeleteRequest) {
            return OpensearchOperation.Delete;
        } else if (request instanceof SearchRequest) {
            return OpensearchOperation.Search;
        } else if (request instanceof MsearchRequest) {
            return OpensearchOperation.MultiSearch;
        } else if (request instanceof DeleteIndexRequest) {
            return OpensearchOperation.DeleteIndex;
        }

        OpensearchOperation operationConfig
                = exchange.getIn().getHeader(OpensearchConstants.PARAM_OPERATION, OpensearchOperation.class);

        LOG.debug("Operation obtained from header {}: {}", OpensearchConstants.PARAM_OPERATION, operationConfig);

        if (operationConfig == null) {
            operationConfig = configuration.getOperation();
        }

        LOG.debug("Operation obtained from config: {}", operationConfig);

        if (operationConfig == null) {
            throw new IllegalArgumentException(
                    OpensearchConstants.PARAM_OPERATION + " value is mandatory");
        }
        return operationConfig;
    }

    @Override
    public boolean process(Exchange exchange, AsyncCallback callback) {
        ActionContext ctx = null;
        try {
            OpenSearchTransport transport;
            if (openSearchClient != null) {
                transport = openSearchClient._transport();
            } else {
                if (configuration.isDisconnect() && client == null) {
                    startClient();
                }
                final ObjectMapper mapper = new ObjectMapper();
                mapper.configure(SerializationFeature.FAIL_ON_EMPTY_BEANS, false);
                transport = new RestClientTransport(client, new JacksonJsonpMapper(mapper));
            }
            // 2. Index and type will be set by:
            // a. If the incoming body is already an action request
            // b. If the body is not an action request we will use headers if they
            // are set.
            // c. If the body is not an action request and the headers aren't set we
            // will use the configuration.
            // No error is thrown by the component in the event none of the above
            // conditions are met. The java es client
            // will throw.

            Message message = exchange.getIn();
            final OpensearchOperation operation = resolveOperation(exchange);

            // Set the index/type headers on the exchange if necessary. This is used
            // for type conversion.
            boolean configIndexName = false;
            String indexName = message.getHeader(OpensearchConstants.PARAM_INDEX_NAME, String.class);
            if (indexName == null) {
                message.setHeader(OpensearchConstants.PARAM_INDEX_NAME, configuration.getIndexName());
                configIndexName = true;
            }

            boolean configSize = false;
            Integer size = message.getHeader(OpensearchConstants.PARAM_SIZE, Integer.class);
            if (size == null) {
                message.setHeader(OpensearchConstants.PARAM_SIZE, configuration.getSize());
                configSize = true;
            }

            boolean configFrom = false;
            Integer from = message.getHeader(OpensearchConstants.PARAM_FROM, Integer.class);
            if (from == null) {
                message.setHeader(OpensearchConstants.PARAM_FROM, configuration.getFrom());
                configFrom = true;
            }

            boolean configWaitForActiveShards = false;
            Integer waitForActiveShards = message.getHeader(OpensearchConstants.PARAM_WAIT_FOR_ACTIVE_SHARDS, Integer.class);
            if (waitForActiveShards == null) {
                message.setHeader(OpensearchConstants.PARAM_WAIT_FOR_ACTIVE_SHARDS, configuration.getWaitForActiveShards());
                configWaitForActiveShards = true;
            }

            Class<?> documentClass = resolveDocumentClass(message);

            ctx = new ActionContext(
                    exchange, callback, transport, configIndexName, configWaitForActiveShards, configSize, configFrom);

            switch (operation) {
                case Index -> processIndexAsync(ctx);
                case Update -> processUpdateAsync(ctx, documentClass);
                case GetById -> processGetByIdAsync(ctx, documentClass);
                case Bulk -> processBulkAsync(ctx);
                case Delete -> processDeleteAsync(ctx);
                case DeleteIndex -> processDeleteIndexAsync(ctx);
                case Exists -> processExistsAsync(ctx);
                case Search -> {
                    SearchRequest.Builder searchRequestBuilder = message.getBody(SearchRequest.Builder.class);
                    if (searchRequestBuilder == null) {
                        throw new IllegalArgumentException(
                                "Wrong body type. Only Map, String, SearchRequest or SearchRequest.Builder is allowed as a type");
                    }
                    // is it a scroll request ?
                    boolean useScroll = message.getHeader(PARAM_SCROLL, configuration.isUseScroll(), Boolean.class);
                    if (useScroll) {
                        // As a scroll request is expected, for the sake of simplicity, the synchronous mode is preserved
                        int scrollKeepAliveMs
                                = message.getHeader(PARAM_SCROLL_KEEP_ALIVE_MS, configuration.getScrollKeepAliveMs(),
                                        Integer.class);
                        // NOTE: the stream must be closed by the client.
                        OpensearchScrollRequestIterator<?> scrollRequestIterator = new OpensearchScrollRequestIterator<>( // NOSONAR
                                searchRequestBuilder, new OpenSearchClient(transport), scrollKeepAliveMs, exchange,
                                documentClass);
                        if (configuration.isDisconnect() && clientCreated) {
                            // the iterator sends the next scroll requests while the body is read, so it closes the
                            // client when it is closed, and the next exchange creates a new client
                            scrollRequestIterator.closeOnClose(detachClient(ctx.transport()));
                        }
                        exchange.getIn().setBody(scrollRequestIterator);
                        cleanup(ctx);
                        callback.done(true);
                        return true;
                    } else {
                        onComplete(
                                ctx.getClient().search(searchRequestBuilder.build(), documentClass)
                                        .thenApply(SearchResponse::hits),
                                ctx);
                    }
                }
                case MultiSearch -> processMultiSearchAsync(ctx, documentClass);
                case MultiGet -> processMultiGetAsync(ctx, documentClass);
                case Ping -> processPingAsync(ctx);
                default -> throw new IllegalArgumentException(
                        OpensearchConstants.PARAM_OPERATION + " value '" + operation + "' is not supported");
            }
        } catch (Exception e) {
            exchange.setException(e);
            if (ctx != null) {
                cleanup(ctx);
            }
            callback.done(true);
            return true;
        }
        return false;
    }

    /**
     * Executes asynchronously a ping to the OpenSearch cluster.
     */
    private void processPingAsync(ActionContext ctx) throws IOException {
        onComplete(
                ctx.getClient().ping()
                        .thenApply(BooleanResponse::value),
                ctx);
    }

    /**
     * The class to use when deserializing the documents: the document class header when allowDocumentClassFromHeader is
     * enabled and the header is set, otherwise the documentClass option.
     */
    private Class<?> resolveDocumentClass(Message message) {
        if (configuration.isAllowDocumentClassFromHeader()) {
            Class<?> documentClass = message.getHeader(OpensearchConstants.PARAM_DOCUMENT_CLASS, Class.class);
            if (documentClass != null) {
                return documentClass;
            }
        } else if (message.getHeader(OpensearchConstants.PARAM_DOCUMENT_CLASS) != null) {
            LOG.debug("Ignoring the {} header because allowDocumentClassFromHeader is not enabled",
                    OpensearchConstants.PARAM_DOCUMENT_CLASS);
        }
        return configuration.getDocumentClass();
    }

    /**
     * Executes asynchronously a multi-get request.
     */
    private void processMultiGetAsync(ActionContext ctx, Class<?> documentClass) throws IOException {
        MgetRequest.Builder mgetRequestBuilder = ctx.getMessage().getBody(MgetRequest.Builder.class);
        if (mgetRequestBuilder == null) {
            throw new IllegalArgumentException(
                    "Wrong body type. Only Iterable, MgetRequest or MgetRequest.Builder is allowed as a type");
        }
        onComplete(
                ctx.getClient().mget(mgetRequestBuilder.build(), documentClass)
                        .thenApply(MgetResponse::docs),
                ctx);
    }

    /**
     * Executes asynchronously a multi-search request.
     */
    private void processMultiSearchAsync(ActionContext ctx, Class<?> documentClass) throws IOException {
        MsearchRequest.Builder msearchRequestBuilder = ctx.getMessage().getBody(MsearchRequest.Builder.class);
        if (msearchRequestBuilder == null) {
            throw new IllegalArgumentException(
                    "Wrong body type. Only MsearchRequest or MsearchRequest.Builder is allowed as a type");
        }
        onComplete(
                ctx.getClient().msearch(msearchRequestBuilder.build(), documentClass)
                        .thenApply(MsearchResponse::responses),
                ctx);
    }

    /**
     * Checks asynchronously if a given index exists.
     */
    private void processExistsAsync(ActionContext ctx) throws IOException {
        ExistsRequest.Builder builder = new ExistsRequest.Builder();
        builder.index(ctx.getMessage().getHeader(OpensearchConstants.PARAM_INDEX_NAME, String.class));
        onComplete(
                ctx.getClient().indices().exists(builder.build())
                        .thenApply(BooleanResponse::value),
                ctx);
    }

    /**
     * Deletes asynchronously an index.
     */
    private void processDeleteIndexAsync(ActionContext ctx) throws IOException {
        DeleteIndexRequest.Builder deleteIndexRequestBuilder = ctx.getMessage().getBody(DeleteIndexRequest.Builder.class);
        if (deleteIndexRequestBuilder == null) {
            throw new IllegalArgumentException(
                    "Wrong body type. Only String, DeleteIndexRequest or DeleteIndexRequest.Builder is allowed as a type");
        }
        onComplete(
                ctx.getClient().indices().delete(deleteIndexRequestBuilder.build())
                        .thenApply(DeleteIndexResponse::acknowledged),
                ctx);
    }

    /**
     * Deletes asynchronously a document.
     */
    private void processDeleteAsync(ActionContext ctx) throws IOException {
        DeleteRequest.Builder deleteRequestBuilder = ctx.getMessage().getBody(DeleteRequest.Builder.class);
        if (deleteRequestBuilder == null) {
            throw new IllegalArgumentException(
                    "Wrong body type. Only String, DeleteRequest or DeleteRequest.Builder is allowed as a type");
        }
        onComplete(
                ctx.getClient().delete(deleteRequestBuilder.build())
                        .thenApply(DeleteResponse::result),
                ctx);
    }

    /**
     * Executes asynchronously bulk operations.
     */
    private void processBulkAsync(ActionContext ctx) throws IOException {
        BulkRequest.Builder bulkRequestBuilder = ctx.getMessage().getBody(BulkRequest.Builder.class);
        if (bulkRequestBuilder == null) {
            throw new IllegalArgumentException(
                    "Wrong body type. Only Iterable, BulkRequest or BulkRequest.Builder is allowed as a type");
        }
        onComplete(
                ctx.getClient().bulk(bulkRequestBuilder.build())
                        .thenApply(BulkResponse::items),
                ctx);
    }

    /**
     * Finds asynchronously a document by id.
     */
    private void processGetByIdAsync(ActionContext ctx, Class<?> documentClass) throws IOException {
        GetRequest.Builder getRequestBuilder = ctx.getMessage().getBody(GetRequest.Builder.class);
        if (getRequestBuilder == null) {
            throw new IllegalArgumentException(
                    "Wrong body type. Only String, GetRequest or GetRequest.Builder is allowed as a type");
        }
        onComplete(
                ctx.getClient().get(getRequestBuilder.build(), documentClass),
                ctx);
    }

    /**
     * Updates asynchronously a document.
     */
    private void processUpdateAsync(ActionContext ctx, Class<?> documentClass) throws IOException {
        if (ctx.getMessage().getBody() == null) {
            throw new IllegalArgumentException(
                    "The body of the Update operation cannot be null: it is the update of the document, or its request");
        }
        var updateRequestBuilder = ctx.getMessage().getBody(UpdateRequest.Builder.class);
        onComplete(
                ctx.getClient().update(updateRequestBuilder.build(), documentClass)
                        .thenApply(r -> ((UpdateResponse<?>) r).id()),
                ctx);
    }

    /**
     * Indexes asynchronously a document.
     */
    private void processIndexAsync(ActionContext ctx) throws IOException {
        if (ctx.getMessage().getBody() == null) {
            throw new IllegalArgumentException(
                    "The body of the Index operation cannot be null: it is the document to index, or its request");
        }
        IndexRequest.Builder<?> indexRequestBuilder = ctx.getMessage().getBody(IndexRequest.Builder.class);
        onComplete(
                ctx.getClient().index(indexRequestBuilder.build())
                        .thenApply(WriteResponseBase::id),
                ctx);
    }

    /**
     * Add actions to perform once the given future is complete.
     *
     * @param future the future to complete with specific actions.
     * @param ctx    the context of the asynchronous task.
     * @param <T>    the result type returned by the future.
     */
    private <T> void onComplete(CompletableFuture<T> future, ActionContext ctx) {
        final Exchange exchange = ctx.exchange();
        future.whenComplete(
                (r, e) -> {
                    try {
                        if (e != null) {
                            exchange.setException(new CamelExchangeException(
                                    "An error occurred while executing the action", exchange, e));
                        } else {
                            exchange.getIn().setBody(r);
                        }
                    } finally {
                        cleanup(ctx);
                        ctx.callback().done(false);
                    }
                });
    }

    /**
     * The cleanup task to execute once everything is done.
     */
    private void cleanup(ActionContext ctx) {

        try {
            Message message = ctx.getMessage();

            // If we set params via the configuration on this exchange, remove them
            // now. This preserves legacy behavior for this component and enables a
            // use case where one message can be sent to multiple OpenSearch
            // endpoints where the user is relying on the endpoint configuration
            // (index/type) rather than header values. If we do not clear this out
            // sending the same message (index request, for example) to multiple
            // OpenSearch endpoints would have the effect overriding any
            // subsequent endpoint index/type with the first endpoint index/type.
            if (ctx.configIndexName()) {
                message.removeHeader(OpensearchConstants.PARAM_INDEX_NAME);
            }

            if (ctx.configWaitForActiveShards()) {
                message.removeHeader(OpensearchConstants.PARAM_WAIT_FOR_ACTIVE_SHARDS);
            }
            if (ctx.configSize()) {
                message.removeHeader(OpensearchConstants.PARAM_SIZE);
            }
            if (ctx.configFrom()) {
                message.removeHeader(OpensearchConstants.PARAM_FROM);
            }
            if (configuration.isDisconnect() && clientCreated) {
                closeClient();
                IOHelper.close(ctx.transport());
            }
        } catch (Exception e) {
            LOG.warn("Could not execute the cleanup task", e);
        }
    }

    @Override
    protected void doStart() throws Exception {
        super.doStart();
        if (openSearchClient == null && client == null) {
            if (ObjectHelper.isEmpty(configuration.getHostAddressesList())) {
                throw new IllegalArgumentException(
                        "hostAddresses, client or openSearchClient must be configured");
            }
        }
        if (!configuration.isDisconnect() && openSearchClient == null) {
            startClient();
        }
    }

    private void startClient() {
        if (client == null) {
            lock.lock();
            try {
                if (client == null) {
                    LOG.info("Connecting to the OpenSearch cluster: {}", configuration.getClusterName());
                    client = createClient();
                    clientCreated = true;
                }
            } finally {
                lock.unlock();
            }
        }
    }

    RestClient createClient() {
        final OpenSearchNodesSniffer.Scheme sniffedNodesScheme
                = configuration.isEnableSniffer() ? sniffedNodesScheme(configuration.getHostAddressesList()) : null;
        final RestClientBuilder builder = RestClient.builder(configuration.getHostAddressesList().toArray(new HttpHost[0]));
        // the credentials provider reads the nodes from the client, as the sniffer can change them
        final AtomicReference<RestClient> restClientRef = new AtomicReference<>();

        builder.setHttpClientConfigCallback(httpClientBuilder -> {
            // RestClientBuilder seeds its RequestConfig with a 1 s connect timeout, and a connect timeout on the
            // RequestConfig wins over the one of the ConnectionConfig below. Replace it with one that has no connect
            // timeout, and apply the socket/read timeout for both plain-HTTP and SSL connections, not only for SSL
            httpClientBuilder.setDefaultRequestConfig(RequestConfig.custom()
                    .setResponseTimeout(Timeout.of(Duration.ofMillis(configuration.getSocketTimeout())))
                    .build());
            CredentialsProvider credentialsProvider = createCredentialsProvider(() -> nodeHosts(restClientRef.get()));
            if (credentialsProvider != null) {
                httpClientBuilder.setDefaultCredentialsProvider(credentialsProvider);
            }
            if (ObjectHelper.isNotEmpty(configuration.getApiKey())) {
                httpClientBuilder.addRequestInterceptorLast(
                        new NodeScopedApiKeyInterceptor(
                                configuration.getApiKey(),
                                NodeScopedCredentialsProvider.schemesOf(configuration.getHostAddressesList()),
                                () -> nodeHosts(restClientRef.get())));
            }

            // The connect and socket timeouts live on the connection config of the connection manager (the
            // RequestConfig connect timeout is deprecated). Set the same pool sizes as RestClient's default (10 per
            // route, 30 total); replacing the connection manager would otherwise reset them to the HttpClient
            // defaults (5 and 25)
            final PoolingAsyncClientConnectionManagerBuilder connectionManagerBuilder
                    = PoolingAsyncClientConnectionManagerBuilder.create()
                            .setDefaultConnectionConfig(ConnectionConfig.custom()
                                    .setConnectTimeout(Timeout.of(Duration.ofMillis(configuration.getConnectionTimeout())))
                                    .setSocketTimeout(Timeout.of(Duration.ofMillis(configuration.getSocketTimeout())))
                                    .build())
                            .setMaxConnPerRoute(RestClientBuilder.DEFAULT_MAX_CONN_PER_ROUTE)
                            .setMaxConnTotal(RestClientBuilder.DEFAULT_MAX_CONN_TOTAL);

            // Configure SSL if enabled
            if (configuration.isEnableSSL()) {
                SSLContext sslContext = null;
                if (configuration.getSslContextParameters() != null) {
                    // Use SSLContextParameters (allows configuring named groups, cipher suites, protocols)
                    try {
                        sslContext = configuration.getSslContextParameters()
                                .createSSLContext(getEndpoint().getCamelContext());
                    } catch (Exception e) {
                        throw new RuntimeException("Failed to create SSLContext from SSLContextParameters", e);
                    }
                } else if (ObjectHelper.isNotEmpty(configuration.getCertificatePath())) {
                    // Use custom certificate
                    sslContext = createSslContextFromCa();
                } else {
                    // Use default SSL context
                    try {
                        sslContext = SSLContext.getDefault();
                    } catch (Exception e) {
                        sslContext = null;
                    }
                }

                // Build TLS strategy
                ClientTlsStrategyBuilder tlsStrategyBuilder = ClientTlsStrategyBuilder.create()
                        .setHostnameVerifier(configuration.getHostnameVerifier());

                // Set SSL context if available
                if (sslContext != null) {
                    tlsStrategyBuilder.setSslContext(sslContext);
                }

                TlsStrategy tlsStrategy = tlsStrategyBuilder.build();

                connectionManagerBuilder.setTlsStrategy(tlsStrategy);
            }
            httpClientBuilder.setConnectionManager(connectionManagerBuilder.build());
            return httpClientBuilder;
        });

        if (configuration.isEnableSniffer()) {
            SniffOnFailureListener sniffOnFailureListener = new SniffOnFailureListener();
            builder.setFailureListener(sniffOnFailureListener);
            final RestClient restClient = builder.build();
            restClientRef.set(restClient);
            SnifferBuilder snifferBuilder = Sniffer.builder(restClient);
            snifferBuilder.setNodesSniffer(new OpenSearchNodesSniffer(
                    restClient, OpenSearchNodesSniffer.DEFAULT_SNIFF_REQUEST_TIMEOUT, sniffedNodesScheme));
            snifferBuilder.setSniffIntervalMillis(configuration.getSnifferInterval());
            snifferBuilder.setSniffAfterFailureDelayMillis(configuration.getSniffAfterFailureDelay());
            sniffer = snifferBuilder.build();
            sniffOnFailureListener.setSniffer(sniffer);
            return restClient;
        } else {
            final RestClient restClient = builder.build();
            restClientRef.set(restClient);
            return restClient;
        }
    }

    /**
     * The scheme of the nodes that the sniffer finds: the scheme of the configured hosts. The sniffer gives the same
     * scheme to every node, so the configured hosts must not mix http and https.
     */
    static OpenSearchNodesSniffer.Scheme sniffedNodesScheme(Collection<HttpHost> hosts) {
        Set<String> schemes = NodeScopedCredentialsProvider.schemesOf(hosts);
        if (schemes.size() > 1) {
            throw new IllegalArgumentException(
                    "The hosts " + hosts + " mix http and https, which enableSniffer does not support:"
                                               + " the nodes that the sniffer finds all get the same scheme");
        }
        return schemes.contains("https") ? OpenSearchNodesSniffer.Scheme.HTTPS : OpenSearchNodesSniffer.Scheme.HTTP;
    }

    /**
     * Creates the provider of the configured user and password, which offers them only to the given nodes - every node
     * of the cluster, not only the first configured host - over the schemes of the configured hosts, or returns null
     * when no credentials are configured.
     */
    CredentialsProvider createCredentialsProvider(Supplier<? extends Collection<HttpHost>> nodes) {
        if (ObjectHelper.isEmpty(configuration.getUser()) || ObjectHelper.isEmpty(configuration.getPassword())) {
            return null;
        }
        return new NodeScopedCredentialsProvider(
                new UsernamePasswordCredentials(configuration.getUser(), configuration.getPassword().toCharArray()),
                NodeScopedCredentialsProvider.schemesOf(configuration.getHostAddressesList()), nodes);
    }

    private List<HttpHost> nodeHosts(RestClient restClient) {
        if (restClient == null) {
            return configuration.getHostAddressesList();
        }
        return restClient.getNodes().stream().map(Node::getHost).toList();
    }

    @Override
    protected void doStop() throws Exception {
        if (clientCreated) {
            LOG.info("Disconnecting from OpenSearch cluster: {}", configuration.getClusterName());
            closeClient();
        }
        super.doStop();
    }

    private Closeable detachClient(OpenSearchTransport transport) {
        lock.lock();
        try {
            final Sniffer detachedSniffer = sniffer;
            final RestClient detachedClient = client;
            sniffer = null;
            client = null;
            clientCreated = false;
            return () -> {
                // the sniffer is closed first, it uses the client
                IOHelper.close(detachedSniffer);
                IOHelper.close(detachedClient);
                IOHelper.close(transport);
            };
        } finally {
            lock.unlock();
        }
    }

    /**
     * Closes the client this producer created, so that a start creates a new one.
     */
    private void closeClient() {
        lock.lock();
        try {
            // the sniffer is closed first, it uses the client
            IOHelper.close(sniffer);
            sniffer = null;
            IOHelper.close(client);
            client = null;
            clientCreated = false;
        } finally {
            lock.unlock();
        }
    }

    public RestClient getClient() {
        return client;
    }

    /**
     * An SSL context based on the self-signed CA, so that using this SSL Context allows to connect to the OpenSearch
     * service
     *
     * @return a customized SSL Context
     */
    private SSLContext createSslContextFromCa() {
        try {
            CertificateFactory factory = CertificateFactory.getInstance("X.509");
            InputStream resolveMandatoryResourceAsInputStream
                    = ResourceHelper.resolveMandatoryResourceAsInputStream(getEndpoint().getCamelContext(),
                            configuration.getCertificatePath());
            Certificate trustedCa = factory.generateCertificate(resolveMandatoryResourceAsInputStream);
            KeyStore trustStore = KeyStore.getInstance("pkcs12");
            trustStore.load(null, null);
            trustStore.setCertificateEntry("ca", trustedCa);

            final SSLContext sslContext = SSLContext.getInstance("TLSv1.3");
            TrustManagerFactory trustManagerFactory
                    = TrustManagerFactory.getInstance(TrustManagerFactory.getDefaultAlgorithm());
            trustManagerFactory.init(trustStore);
            sslContext.init(null, trustManagerFactory.getTrustManagers(), null);
            return sslContext;
        } catch (Exception e) {
            throw new RuntimeException(e);
        }
    }

    /**
     * An inner class providing all the information that an asynchronous action could need.
     */
    private record ActionContext(Exchange exchange, AsyncCallback callback, OpenSearchTransport transport,
            boolean configIndexName, boolean configWaitForActiveShards, boolean configSize, boolean configFrom) {

        OpenSearchAsyncClient getClient() {
            return new OpenSearchAsyncClient(transport);
        }

        Message getMessage() {
            return exchange.getIn();
        }
    }
}
