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
package org.apache.camel.component.couchbase;

import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.ArrayDeque;
import java.util.Queue;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.locks.Lock;
import java.util.concurrent.locks.ReentrantLock;

import com.couchbase.client.core.error.DecodingFailureException;
import com.couchbase.client.java.Bucket;
import com.couchbase.client.java.Collection;
import com.couchbase.client.java.Scope;
import com.couchbase.client.java.json.JsonObject;
import com.couchbase.client.java.query.QueryOptions;
import com.couchbase.client.java.query.QueryResult;
import com.couchbase.client.java.query.QueryScanConsistency;
import com.couchbase.client.java.view.ViewOptions;
import com.couchbase.client.java.view.ViewOrdering;
import com.couchbase.client.java.view.ViewResult;
import com.couchbase.client.java.view.ViewRow;
import org.apache.camel.Exchange;
import org.apache.camel.ExchangePropertyKey;
import org.apache.camel.Processor;
import org.apache.camel.resume.ResumeAware;
import org.apache.camel.resume.ResumeStrategy;
import org.apache.camel.support.ScheduledBatchPollingConsumer;
import org.apache.camel.support.SynchronizationAdapter;
import org.apache.camel.support.resume.ResumeStrategyHelper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import static org.apache.camel.component.couchbase.CouchbaseConstants.COUCHBASE_RESUME_ACTION;
import static org.apache.camel.component.couchbase.CouchbaseConstants.HEADER_DESIGN_DOCUMENT_NAME;
import static org.apache.camel.component.couchbase.CouchbaseConstants.HEADER_ID;
import static org.apache.camel.component.couchbase.CouchbaseConstants.HEADER_KEY;
import static org.apache.camel.component.couchbase.CouchbaseConstants.HEADER_VIEWNAME;

public class CouchbaseConsumer extends ScheduledBatchPollingConsumer implements ResumeAware<ResumeStrategy> {

    private static final Logger LOG = LoggerFactory.getLogger(CouchbaseConsumer.class);

    static final String SQL_DOCUMENT_ID_ALIAS = "__id";

    private final Lock lock = new ReentrantLock();
    /**
     * IDs of the documents whose exchange was created by a poll and has not completed or failed yet, with
     * {@code consumerProcessedStrategy=delete}. See {@link #isInFlight(String)}.
     */
    private final Set<String> inFlight = ConcurrentHashMap.newKeySet();
    private final CouchbaseEndpoint endpoint;
    private Bucket bucket;
    private Scope scope;
    private Collection collection;
    private ViewOptions viewOptions;
    private boolean useSqlQuery;
    private String sqlStatement;

    private ResumeStrategy resumeStrategy;

    public CouchbaseConsumer(CouchbaseEndpoint endpoint, Bucket client, Processor processor) {
        super(endpoint, processor);
        this.bucket = client;
        this.endpoint = endpoint;
    }

    @Override
    protected void doInit() throws Exception {
        super.doInit();

        // Determine query mode. This reads only endpoint options, so it does not need a connection
        if (endpoint.getStatement() != null) {
            // Explicit SQL++ statement provided
            useSqlQuery = true;
            sqlStatement = endpoint.getStatement();
        } else if (!endpoint.isUseView()) {
            // Auto-generate SQL++ from endpoint options
            useSqlQuery = true;
            sqlStatement = endpoint.buildSqlQuery();
            LOG.info("Auto-generated SQL++ query: {}", sqlStatement);
        } else {
            // Use deprecated MapReduce views
            useSqlQuery = false;
            initViewOptions();
        }
    }

    private void initViewOptions() {
        this.viewOptions = ViewOptions.viewOptions();
        int limit = endpoint.getLimit();
        if (limit > 0) {
            viewOptions.limit(limit);
        }

        int skip = endpoint.getSkip();
        if (skip > 0) {
            viewOptions.skip(skip);
        }

        if (endpoint.isDescending()) {
            viewOptions.order(ViewOrdering.DESCENDING);
        }

        // the SQL++ query timeout is set on the cluster environment; a view query takes its own
        Long queryTimeout = endpoint.getQueryTimeout();
        if (queryTimeout != null) {
            viewOptions.timeout(Duration.ofMillis(queryTimeout));
        }

        String rangeStartKey = endpoint.getRangeStartKey();
        String rangeEndKey = endpoint.getRangeEndKey();
        if (rangeStartKey == null || rangeStartKey.isEmpty() || rangeEndKey == null || rangeEndKey.isEmpty()) {
            return;
        }
        viewOptions.startKey(rangeStartKey).endKey(rangeEndKey);
    }

    @Override
    protected void doStart() throws Exception {
        // Take the bucket, scope and collection again on every start. The endpoint owns the cluster and
        // disconnects it when it stops, so handles resolved once at init would point at a dead cluster after a
        // restart in place. They used to survive only because the old close was a no-op
        bucket = endpoint.createClient();

        if (endpoint.getScope() != null) {
            this.scope = bucket.scope(endpoint.getScope());
        } else {
            this.scope = bucket.defaultScope();
        }

        if (endpoint.getCollection() != null) {
            this.collection = scope.collection(endpoint.getCollection());
        } else {
            this.collection = bucket.defaultCollection();
        }

        super.doStart();
        ResumeStrategyHelper.resume(getEndpoint().getCamelContext(), this, resumeStrategy, COUCHBASE_RESUME_ACTION);
    }

    @Override
    protected int poll() throws Exception {
        lock.lock();
        try {
            Queue<Object> exchanges = new ArrayDeque<>();
            try {
                if (useSqlQuery) {
                    pollWithSqlQuery(exchanges);
                } else {
                    pollWithView(exchanges);
                }
            } catch (Exception e) {
                // the poll failed part way, so none of the exchanges created so far is handed to the route
                releaseUndelivered(exchanges);
                throw e;
            }
            return processBatch(exchanges);
        } finally {
            lock.unlock();
        }
    }

    private void pollWithSqlQuery(Queue<Object> exchanges) throws Exception {
        QueryOptions queryOptions = QueryOptions.queryOptions()
                .scanConsistency(QueryScanConsistency.REQUEST_PLUS);

        QueryResult result = scope.query(sqlStatement, queryOptions);

        forceConsumerAsReady();

        if (LOG.isTraceEnabled()) {
            LOG.trace("QueryResult: {}", result);
        }

        String consumerProcessedStrategy = endpoint.getConsumerProcessedStrategy();
        boolean removeOnCompletion = "delete".equalsIgnoreCase(consumerProcessedStrategy);

        for (JsonObject row : result.rowsAsObject()) {
            String id = row.getString(SQL_DOCUMENT_ID_ALIAS);
            if (id == null) {
                LOG.warn("Row does not contain '{}' field. "
                         + "Ensure your SQL++ query includes META().id AS {} in the SELECT clause. Skipping row.",
                        SQL_DOCUMENT_ID_ALIAS, SQL_DOCUMENT_ID_ALIAS);
                continue;
            }
            if (removeOnCompletion && isInFlight(id)) {
                continue;
            }

            Object doc;
            if (endpoint.isFullDocument()) {
                doc = CouchbaseCollectionOperation.getDocument(collection, id, endpoint.getKeyValueReadTimeout(),
                        endpoint.getConsumerRetryPause());
            } else {
                doc = row.toString();
            }

            Exchange exchange = createExchange(true);
            exchange.getIn().setBody(doc);
            exchange.getIn().setHeader(HEADER_ID, id);

            if (removeOnCompletion) {
                removeDocumentOnCompletion(exchange, id);
            } else if ("filter".equalsIgnoreCase(consumerProcessedStrategy)) {
                if (LOG.isTraceEnabled()) {
                    LOG.trace("Filtering out ID {}", id);
                }
            } else {
                LOG.trace("No strategy set for already processed docs, beware of duplicates!");
            }

            if (LOG.isTraceEnabled()) {
                LOG.trace("Created exchange = {}", exchange);
                LOG.trace("Added Document in body = {}", doc);
                LOG.trace("ID = {}", id);
            }

            exchanges.add(exchange);
        }
    }

    @SuppressWarnings("deprecation")
    private void pollWithView(Queue<Object> exchanges) throws Exception {
        ViewResult result = bucket.viewQuery(endpoint.getDesignDocumentName(), endpoint.getViewName(), this.viewOptions);

        // okay we have some response from CouchBase so lets mark the consumer as ready
        forceConsumerAsReady();

        if (LOG.isTraceEnabled()) {
            LOG.trace("ViewResponse: {}", result);
        }

        String consumerProcessedStrategy = endpoint.getConsumerProcessedStrategy();
        boolean removeOnCompletion = "delete".equalsIgnoreCase(consumerProcessedStrategy);

        for (ViewRow row : result.rows()) {
            Object doc;
            // the rows of a reduce view have no document ID: there is no document to fetch or to remove, so the
            // value of the row is the body
            String id = row.id().orElse(null);
            if (id != null && removeOnCompletion && isInFlight(id)) {
                continue;
            }
            if (id != null && endpoint.isFullDocument()) {
                doc = CouchbaseCollectionOperation.getDocument(collection, id, endpoint.getKeyValueReadTimeout(),
                        endpoint.getConsumerRetryPause());
            } else {
                // the SDK returns the value as an Optional, which is empty when the view emitted no value (null)
                doc = row.valueAs(Object.class).orElse(null);
            }

            String key = viewKey(row);
            String designDocumentName = endpoint.getDesignDocumentName();
            String viewName = endpoint.getViewName();

            Exchange exchange = createExchange(true);
            exchange.getIn().setBody(doc);
            if (id != null) {
                exchange.getIn().setHeader(HEADER_ID, id);
            }
            exchange.getIn().setHeader(HEADER_KEY, key);
            exchange.getIn().setHeader(HEADER_DESIGN_DOCUMENT_NAME, designDocumentName);
            exchange.getIn().setHeader(HEADER_VIEWNAME, viewName);

            if (id == null) {
                LOG.trace("View row without a document ID, such as a row of a reduce view: no strategy applies");
            } else if (removeOnCompletion) {
                removeDocumentOnCompletion(exchange, id);
            } else if ("filter".equalsIgnoreCase(consumerProcessedStrategy)) {
                if (LOG.isTraceEnabled()) {
                    LOG.trace("Filtering out ID {}", id);
                }
                // add filter for already processed docs
            } else {
                LOG.trace("No strategy set for already processed docs, beware of duplicates!");
            }

            logDetails(id, doc, key, designDocumentName, viewName, exchange);
            exchanges.add(exchange);
        }
    }

    /**
     * The key of the view row as text: a string key as it is, any other key, such as the compound key
     * {@code [2024, "orders"]}, as its JSON text.
     * <p/>
     * Uses String.class instead of the shaded JsonNode class to avoid conflicts when Jackson is on the classpath
     * (CAMEL-22090). The Couchbase SDK's auto-detection of non-shaded Jackson would otherwise cause deserialization
     * failures when trying to deserialize into the shaded JsonNode class.
     */
    private static String viewKey(ViewRow row) {
        try {
            return row.keyAs(String.class).orElse(null);
        } catch (DecodingFailureException e) {
            // an array or an object is not a JSON string. The serializer hands byte[] over as it is, the JSON text
            return row.keyAs(byte[].class).map(bytes -> new String(bytes, StandardCharsets.UTF_8)).orElse(null);
        }
    }

    /**
     * Whether the exchange of this document, created by an earlier poll, has not completed or failed yet.
     * <p/>
     * With {@code consumerProcessedStrategy=delete} the document is removed only when its exchange completes. If the
     * route hands the exchange over to another thread (for example {@code seda} with
     * {@code waitForTaskToComplete=Never}, or an asynchronous producer), that can be after the next poll has read the
     * same document again, which would deliver it twice. Such a document is skipped until its exchange is done, as the
     * in-progress repository of the file and aws2-s3 consumers does. A skipped row does not count towards
     * {@code maxMessagesPerPoll}, as no exchange is created for it.
     * <p/>
     * The other strategies leave the document in place, so reading it again on the next poll is what they do anyway;
     * they are not guarded. The guard is kept per consumer, it does not stop another consumer, for example on another
     * node, from reading the same document.
     */
    private boolean isInFlight(String id) {
        // only the poll adds an ID, under the poll lock, so checking first and adding later does not race
        if (inFlight.contains(id)) {
            LOG.trace("Skipping document with ID {} as its exchange is still in progress", id);
            return true;
        }
        return false;
    }

    /**
     * Removes the document once its exchange has been processed successfully.
     * <p/>
     * Removing it while the exchanges are built, before any of them is handed to the route, loses the document when its
     * exchange fails, or when it is never delivered at all because the batch is cut short by {@code maxMessagesPerPoll}
     * or by the consumer stopping. The on-completion runs only for an exchange that went through the route and
     * completed: a failed exchange keeps its document for the next poll, and an undelivered one is not touched.
     * <p/>
     * The on-completion is handed over with the exchange, so that the document is not removed before an asynchronous
     * part of the route has processed it. Until then the document is marked as in progress (see
     * {@link #isInFlight(String)}), and it is released when the exchange completes or fails, or by
     * {@link #releaseUndelivered(Queue)} when the exchange is never handed to the route.
     */
    private void removeDocumentOnCompletion(Exchange exchange, String id) {
        inFlight.add(id);
        exchange.getExchangeExtension().addOnCompletion(new SynchronizationAdapter() {
            @Override
            public void onComplete(Exchange exchange) {
                if (LOG.isTraceEnabled()) {
                    LOG.trace("Deleting doc with ID {}", id);
                }
                try {
                    CouchbaseCollectionOperation.removeDocument(collection, id, endpoint.getWriteQueryTimeout(),
                            endpoint.getConsumerRetryPause());
                } catch (Exception e) {
                    getExceptionHandler().handleException("Error removing document with ID " + id, exchange, e);
                } finally {
                    inFlight.remove(id);
                }
            }

            @Override
            public void onFailure(Exchange exchange) {
                // the document is kept, so a later poll may consume it again
                inFlight.remove(id);
            }
        });
    }

    /**
     * Releases exchanges that were created by a poll but never handed to the route, and their documents.
     * <p/>
     * Nothing else will release these, and a pooled exchange that is never released never returns to the pool. With
     * {@code consumerProcessedStrategy=delete} their documents are left in place, as the removal only runs on
     * completion, and are no longer marked as in progress, so a later poll picks them up.
     */
    private void releaseUndelivered(Queue<Object> exchanges) {
        Object next;
        while ((next = exchanges.poll()) != null) {
            Exchange exchange = (Exchange) next;
            String id = exchange.getIn().getHeader(HEADER_ID, String.class);
            if (id != null) {
                inFlight.remove(id);
            }
            releaseExchange(exchange, false);
        }
    }

    @Override
    public int processBatch(Queue<Object> exchanges) throws Exception {
        int total = exchanges.size();
        int answer = total;
        if (this.maxMessagesPerPoll > 0 && total > this.maxMessagesPerPoll) {
            LOG.debug("Limiting to maximum messages to poll {} as there were {} messages in this poll.",
                    this.maxMessagesPerPoll, total);
            total = this.maxMessagesPerPoll;
        }

        for (int index = 0; index < total && this.isBatchAllowed(); ++index) {
            Exchange exchange = (Exchange) exchanges.poll();
            exchange.setProperty(ExchangePropertyKey.BATCH_INDEX, index);
            exchange.setProperty(ExchangePropertyKey.BATCH_SIZE, total);
            exchange.setProperty(ExchangePropertyKey.BATCH_COMPLETE, index == total - 1);
            this.pendingExchanges = total - index - 1;
            processExchange(exchange);
        }

        // Anything still queued was never handed to the route - the batch was cut short because the consumer is
        // stopping, or the poll returned more rows than maxMessagesPerPoll
        releaseUndelivered(exchanges);

        return answer;
    }

    /**
     * Hands the exchange to the route and reports a failure through the consumer's exception handler.
     * <p/>
     * A failing route does not throw out of {@code process()} - the consumer processor is asynchronous, so the failure
     * is left on the exchange instead. That is why the exception is read back afterwards rather than only caught: a
     * try/catch on its own never sees the common case, and the consumer would go on to the next poll as though the
     * exchange had been delivered.
     * <p/>
     * The route's own error handler has already logged the exhausted failure by this point, so this is not the only
     * record of it; what it adds is that the consumer no longer treats a failed exchange as a delivered one.
     */
    private void processExchange(Exchange exchange) {
        try {
            getProcessor().process(exchange);
        } catch (Exception e) {
            exchange.setException(e);
        }
        Exception cause = exchange.getException();
        if (cause != null) {
            getExceptionHandler().handleException("Error processing exchange", exchange, cause);
        }
    }

    private void logDetails(String id, Object doc, String key, String designDocumentName, String viewName, Exchange exchange) {
        if (LOG.isTraceEnabled()) {
            LOG.trace("Created exchange = {}", exchange);
            LOG.trace("Added Document in body = {}", doc);
            LOG.trace("Adding to Header");
            LOG.trace("ID = {}", id);
            LOG.trace("Key = {}", key);
            LOG.trace("Design Document Name = {}", designDocumentName);
            LOG.trace("View Name = {}", viewName);
        }
    }

    @Override
    public ResumeStrategy getResumeStrategy() {
        return resumeStrategy;
    }

    @Override
    public void setResumeStrategy(ResumeStrategy resumeStrategy) {
        this.resumeStrategy = resumeStrategy;
    }
}
