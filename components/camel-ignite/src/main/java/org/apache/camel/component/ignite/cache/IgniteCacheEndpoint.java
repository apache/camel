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
package org.apache.camel.component.ignite.cache;

import java.util.Map;

import javax.cache.Cache.Entry;

import org.apache.camel.CamelException;
import org.apache.camel.Category;
import org.apache.camel.Consumer;
import org.apache.camel.Processor;
import org.apache.camel.Producer;
import org.apache.camel.component.ignite.AbstractIgniteEndpoint;
import org.apache.camel.component.ignite.IgniteConstants;
import org.apache.camel.spi.BodyType;
import org.apache.camel.spi.BodyType.Carrier;
import org.apache.camel.spi.BodyTypes;
import org.apache.camel.spi.Metadata;
import org.apache.camel.spi.UriEndpoint;
import org.apache.camel.spi.UriParam;
import org.apache.camel.spi.UriPath;
import org.apache.ignite.IgniteCache;
import org.apache.ignite.cache.CacheEntryEventSerializableFilter;
import org.apache.ignite.cache.CachePeekMode;
import org.apache.ignite.cache.query.ContinuousQuery;
import org.apache.ignite.cache.query.Query;

import static org.apache.camel.component.ignite.IgniteConstants.SCHEME_CACHE;

/**
 * Perform cache operations on an Ignite cache or consume changes from a continuous query.
 */
@UriEndpoint(firstVersion = "2.17.0", scheme = SCHEME_CACHE, title = "Ignite Cache", syntax = "ignite-cache:cacheName",
             category = { Category.CACHE, Category.CLUSTERING }, headersClass = IgniteConstants.class)
@BodyTypes(consumerOut = @BodyType(value = Carrier.UNKNOWN,
                                   byOption = {
                                           @BodyType.When(option = "oneExchangePerUpdate", value = "false",
                                                          carriers = Carrier.LIST) },
                                   description = "The new value of the cache entry that changed, with its key in the"
                                                 + " CamelIgniteCacheKey header, the old value in CamelIgniteCacheOldValue and"
                                                 + " the event type in CamelIgniteCacheEventType. With oneExchangePerUpdate=false"
                                                 + " a List of the CacheEntryEvents of Ignite per batch; with"
                                                 + " fireExistingQueryResults=true the entries the initial query finds come"
                                                 + " first, each with its value as the body and its key in the"
                                                 + " CamelIgniteCacheKey header"),
           producerIn = @BodyType(value = Carrier.ANY,
                                  description = "PUT and REPLACE store the body as the value of the key in the"
                                                + " CamelIgniteCacheKey header, a Map as well. A PUT of a Map without that"
                                                + " header puts all its entries, unless treatCollectionsAsCacheObjects=true;"
                                                + " no body fails. GET and REMOVE take the key from that header, or else from the"
                                                + " body, where a Set is several keys. QUERY needs an Ignite Query in the body"
                                                + " or the CamelIgniteCacheQuery header. SIZE, CLEAR and REBALANCE do not use"
                                                + " the body. The operation is the operation option or the"
                                                + " CamelIgniteCacheOperation header; with neither the producer fails"),
           producerOut = @BodyType(value = Carrier.UNKNOWN,
                                   dependsOn = "propagateIncomingBodyIfNoReturnValue",
                                   byOption = {
                                           @BodyType.When(option = "operation", value = "PUT",
                                                          carriers = Carrier.UNCHANGED),
                                           @BodyType.When(option = "operation", value = "REPLACE",
                                                          carriers = Carrier.UNCHANGED),
                                           @BodyType.When(option = "operation", value = "REMOVE",
                                                          carriers = Carrier.UNCHANGED),
                                           @BodyType.When(option = "operation", value = "CLEAR",
                                                          carriers = Carrier.UNCHANGED),
                                           @BodyType.When(option = "operation", value = "REBALANCE",
                                                          carriers = Carrier.UNCHANGED),
                                           @BodyType.When(option = "operation", value = "SIZE", carriers = Carrier.VALUE,
                                                          javaType = "java.lang.Integer"),
                                           @BodyType.When(option = "operation", value = "QUERY",
                                                          carriers = Carrier.ITERATOR) },
                                   description = "GET gives the cached value, or null when the key is not cached, and a Map"
                                                 + " of the keys and their values for a Set of keys. QUERY gives an Iterator of"
                                                 + " the entries found, closed when the exchange completes. SIZE gives the"
                                                 + " number of entries. The others leave the body"))
public class IgniteCacheEndpoint extends AbstractIgniteEndpoint {

    @UriPath
    @Metadata(required = true,
              description = "The name of the Ignite cache. The producer and the consumer create it when it does not"
                            + " exist, unless failIfInexistentCache=true.")
    private String cacheName;

    @UriParam(label = "producer",
              description = "The cache operation to invoke. The CamelIgniteCacheOperation header overrides it; with"
                            + " neither, the producer fails.")
    private IgniteCacheOperation operation;

    @UriParam(label = "producer", defaultValue = "false",
              description = "Whether to fail when the cache does not exist, instead of creating it"
                            + " (Ignite.createCache). It is checked when the producer is created, and when the"
                            + " continuous query consumer starts.")
    private boolean failIfInexistentCache;

    @UriParam(label = "producer", defaultValue = "ALL",
              description = "The CachePeekMode that selects the entries the SIZE operation counts, such as PRIMARY,"
                            + " BACKUP or NEAR. The CamelIgniteCachePeekMode header overrides it.")
    private CachePeekMode cachePeekMode = CachePeekMode.ALL;

    @UriParam(label = "consumer",
              description = "The initial query of the continuous query consumer (ContinuousQuery.setInitialQuery),"
                            + " such as a ScanQuery. It selects the existing entries that"
                            + " fireExistingQueryResults=true sends to the route; the changes are received whatever"
                            + " this query is. The QUERY operation of the producer does not use it: it takes the"
                            + " query from the CamelIgniteCacheQuery header or the body.")
    private Query<Entry<Object, Object>> query;

    @UriParam(label = "consumer",
              description = "A CacheEntryEventSerializableFilter that Ignite runs on the nodes that hold the cache"
                            + " data, to select the cache entry events sent to the continuous query consumer. By"
                            + " default all events are sent.")
    private CacheEntryEventSerializableFilter<Object, Object> remoteFilter;

    @UriParam(label = "consumer", defaultValue = "true",
              description = "Whether the continuous query consumer sends each cache entry event as its own exchange,"
                            + " with the new value as the body and the key, old value and event type in headers. When"
                            + " false, each batch of events that Ignite delivers is one exchange, with the"
                            + " CacheEntryEvents of the batch as the body.")
    private boolean oneExchangePerUpdate = true;

    @UriParam(label = "consumer", defaultValue = "false",
              description = "Whether the continuous query consumer, when it starts, first sends the entries that the"
                            + " query option finds, each as an exchange with the value as the body and the key in the"
                            + " CamelIgniteCacheKey header. Without the query option, it sends nothing.")
    private boolean fireExistingQueryResults;

    @UriParam(label = "consumer", defaultValue = "true", defaultValueNote = "ContinuousQuery.DFLT_AUTO_UNSUBSCRIBE",
              description = "Whether Ignite removes the remote filter of the continuous query from the other nodes"
                            + " when this node, which started the query, leaves the cluster. When false, the filter"
                            + " is removed only when the consumer stops and closes the query.")
    private boolean autoUnsubscribe = ContinuousQuery.DFLT_AUTO_UNSUBSCRIBE;

    @UriParam(label = "consumer", defaultValue = "1", defaultValueNote = "ContinuousQuery.DFLT_PAGE_SIZE",
              description = "The number of cache entry events that each node buffers before it sends them to the"
                            + " continuous query consumer (ContinuousQuery.setPageSize). 1 sends each event at once;"
                            + " a larger size sends the events in batches, when the buffer is full or after"
                            + " timeInterval. Must be above 0.")
    private int pageSize = ContinuousQuery.DFLT_PAGE_SIZE;

    @UriParam(label = "consumer", defaultValue = "0", defaultValueNote = "ContinuousQuery.DFLT_TIME_INTERVAL",
              description = "The time in milliseconds after which each node sends its buffered cache entry events to"
                            + " the continuous query consumer even when the buffer of pageSize events is not full"
                            + " (ContinuousQuery.setTimeInterval). 0 sends them only when the buffer is full. Only"
                            + " matters with a pageSize above 1; must not be negative.")
    private long timeInterval = ContinuousQuery.DFLT_TIME_INTERVAL;

    public IgniteCacheEndpoint(String endpointUri, String remaining, Map<String, Object> parameters,
                               IgniteCacheComponent igniteComponent) {
        super(endpointUri, igniteComponent);
        cacheName = remaining;
    }

    @Override
    public Producer createProducer() throws Exception {
        return new IgniteCacheProducer(this, obtainCache());
    }

    @Override
    public Consumer createConsumer(Processor processor) throws Exception {
        Consumer consumer = new IgniteCacheContinuousQueryConsumer(this, processor);
        configureConsumer(consumer);
        return consumer;
    }

    protected IgniteCache<Object, Object> obtainCache() throws CamelException {
        IgniteCache<Object, Object> cache = ignite().cache(cacheName);
        if (cache == null) {
            if (failIfInexistentCache) {
                throw new CamelException(
                        String.format("Ignite cache %s doesn't exist, and failIfInexistentCache is true", cacheName));
            }
            cache = ignite().createCache(cacheName);
        }

        return cache;
    }

    public String getCacheName() {
        return cacheName;
    }

    /**
     * The name of the Ignite cache. The producer and the consumer create it when it does not exist, unless
     * failIfInexistentCache=true.
     */
    public void setCacheName(String cacheName) {
        this.cacheName = cacheName;
    }

    public IgniteCacheOperation getOperation() {
        return operation;
    }

    /**
     * The cache operation to invoke. The CamelIgniteCacheOperation header overrides it; with neither, the producer
     * fails.
     */
    public void setOperation(IgniteCacheOperation operation) {
        this.operation = operation;
    }

    public boolean isFailIfInexistentCache() {
        return failIfInexistentCache;
    }

    /**
     * Whether to fail when the cache does not exist, instead of creating it (Ignite.createCache). It is checked when
     * the producer is created, and when the continuous query consumer starts.
     */
    public void setFailIfInexistentCache(boolean failIfInexistentCache) {
        this.failIfInexistentCache = failIfInexistentCache;
    }

    public CachePeekMode getCachePeekMode() {
        return cachePeekMode;
    }

    /**
     * The CachePeekMode that selects the entries the SIZE operation counts, such as PRIMARY, BACKUP or NEAR. The
     * CamelIgniteCachePeekMode header overrides it.
     */
    public void setCachePeekMode(CachePeekMode cachePeekMode) {
        this.cachePeekMode = cachePeekMode;
    }

    public Query<Entry<Object, Object>> getQuery() {
        return query;
    }

    /**
     * The initial query of the continuous query consumer (ContinuousQuery.setInitialQuery), such as a ScanQuery. It
     * selects the existing entries that fireExistingQueryResults=true sends to the route; the changes are received
     * whatever this query is. The QUERY operation of the producer does not use it: it takes the query from the
     * CamelIgniteCacheQuery header or the body.
     */
    public void setQuery(Query<Entry<Object, Object>> query) {
        this.query = query;
    }

    public CacheEntryEventSerializableFilter<Object, Object> getRemoteFilter() {
        return remoteFilter;
    }

    /**
     * A CacheEntryEventSerializableFilter that Ignite runs on the nodes that hold the cache data, to select the cache
     * entry events sent to the continuous query consumer. By default all events are sent.
     */
    public void setRemoteFilter(CacheEntryEventSerializableFilter<Object, Object> remoteFilter) {
        this.remoteFilter = remoteFilter;
    }

    public boolean isOneExchangePerUpdate() {
        return oneExchangePerUpdate;
    }

    /**
     * Whether the continuous query consumer sends each cache entry event as its own exchange, with the new value as the
     * body and the key, old value and event type in headers. When false, each batch of events that Ignite delivers is
     * one exchange, with the CacheEntryEvents of the batch as the body.
     */
    public void setOneExchangePerUpdate(boolean oneExchangePerUpdate) {
        this.oneExchangePerUpdate = oneExchangePerUpdate;
    }

    public boolean isAutoUnsubscribe() {
        return autoUnsubscribe;
    }

    /**
     * Whether Ignite removes the remote filter of the continuous query from the other nodes when this node, which
     * started the query, leaves the cluster. When false, the filter is removed only when the consumer stops and closes
     * the query.
     */
    public void setAutoUnsubscribe(boolean autoUnsubscribe) {
        this.autoUnsubscribe = autoUnsubscribe;
    }

    public int getPageSize() {
        return pageSize;
    }

    /**
     * The number of cache entry events that each node buffers before it sends them to the continuous query consumer
     * (ContinuousQuery.setPageSize). 1 sends each event at once; a larger size sends the events in batches, when the
     * buffer is full or after timeInterval. Must be above 0.
     */
    public void setPageSize(int pageSize) {
        this.pageSize = pageSize;
    }

    public boolean isFireExistingQueryResults() {
        return fireExistingQueryResults;
    }

    /**
     * Whether the continuous query consumer, when it starts, first sends the entries that the query option finds, each
     * as an exchange with the value as the body and the key in the CamelIgniteCacheKey header. Without the query
     * option, it sends nothing.
     */
    public void setFireExistingQueryResults(boolean fireExistingQueryResults) {
        this.fireExistingQueryResults = fireExistingQueryResults;
    }

    public long getTimeInterval() {
        return timeInterval;
    }

    /**
     * The time in milliseconds after which each node sends its buffered cache entry events to the continuous query
     * consumer even when the buffer of pageSize events is not full (ContinuousQuery.setTimeInterval). 0 sends them only
     * when the buffer is full. Only matters with a pageSize above 1; must not be negative.
     */
    public void setTimeInterval(long timeInterval) {
        this.timeInterval = timeInterval;
    }

}
