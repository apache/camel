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
package org.apache.camel.component.jcache.processor.aggregate;

import java.util.Collections;
import java.util.HashSet;
import java.util.Iterator;
import java.util.Set;

import javax.cache.Cache;

import org.apache.camel.CamelContext;
import org.apache.camel.CamelContextAware;
import org.apache.camel.Exchange;
import org.apache.camel.component.jcache.JCacheConfiguration;
import org.apache.camel.component.jcache.JCacheHelper;
import org.apache.camel.component.jcache.JCacheManager;
import org.apache.camel.spi.Configurer;
import org.apache.camel.spi.InMemoryStrategy;
import org.apache.camel.spi.Metadata;
import org.apache.camel.spi.OptimisticLockingAggregationRepository;
import org.apache.camel.support.DefaultExchange;
import org.apache.camel.support.DefaultExchangeHolder;
import org.apache.camel.support.service.ServiceSupport;
import org.apache.camel.util.ObjectHelper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

@Metadata(label = "bean",
          description = "Aggregation repository that uses JCache to store exchanges.",
          annotations = { "interfaceName=org.apache.camel.spi.AggregationRepository" })
@Configurer(metadataOnly = true)
public class JCacheAggregationRepository extends ServiceSupport
        implements CamelContextAware, OptimisticLockingAggregationRepository, InMemoryStrategy {

    private static final Logger LOG = LoggerFactory.getLogger(JCacheAggregationRepository.class);

    private CamelContext camelContext;
    private Cache<String, DefaultExchangeHolder> cache;
    private JCacheManager<String, DefaultExchangeHolder> cacheManager;

    @Metadata(description = "The JCache settings: the name of the cache (cacheName), the CachingProvider and its configuration"
                            + " URI, the cache configuration, and whether to create the cache when it does not exist.")
    private JCacheConfiguration configuration;
    @Metadata(description = "Whether to use optimistic locking: a group is only updated when no other update changed it since it"
                            + " was read, otherwise the aggregator retries. Set it to the same value as the optimisticLocking"
                            + " option of the Aggregate EIP, as the repository supports only the mode it is set to.")
    private boolean optimistic;
    @Metadata(label = "advanced", security = "insecure:serialization",
              description = "Whether to also store the headers, exchange properties and variables whose values are other"
                            + " Serializable Java objects. By default only values of simple types such as String, numbers, Boolean"
                            + " and Date are stored, and the others are left out.")
    private boolean allowSerializedHeaders;

    public JCacheAggregationRepository() {
        this.configuration = new JCacheConfiguration();
    }

    @Override
    public CamelContext getCamelContext() {
        return camelContext;
    }

    @Override
    public void setCamelContext(CamelContext camelContext) {
        this.camelContext = camelContext;
    }

    public JCacheConfiguration getConfiguration() {
        return configuration;
    }

    public void setConfiguration(JCacheConfiguration configuration) {
        this.configuration = configuration;
    }

    public String getCacheName() {
        return configuration.getCacheName();
    }

    public void setCacheName(String cacheName) {
        configuration.setCacheName(cacheName);
    }

    public Cache<String, DefaultExchangeHolder> getCache() {
        return cache;
    }

    public void setCache(Cache<String, DefaultExchangeHolder> cache) {
        this.cache = cache;
    }

    /**
     * Whether the aggregates are kept only in memory; see {@link JCacheHelper#isInMemory(Cache)}.
     */
    @Override
    public boolean isInMemory() {
        return JCacheHelper.isInMemory(cache);
    }

    public boolean isOptimistic() {
        return optimistic;
    }

    public void setOptimistic(boolean optimistic) {
        this.optimistic = optimistic;
    }

    public boolean isAllowSerializedHeaders() {
        return allowSerializedHeaders;
    }

    public void setAllowSerializedHeaders(boolean allowSerializedHeaders) {
        this.allowSerializedHeaders = allowSerializedHeaders;
    }

    @Override
    public Exchange add(CamelContext camelContext, String key, Exchange oldExchange, Exchange newExchange)
            throws OptimisticLockingException {
        if (!optimistic) {
            throw new UnsupportedOperationException();
        }

        LOG.trace("Adding an Exchange with ID {} for key {} in an optimistic manner.", newExchange.getExchangeId(), key);
        if (oldExchange == null) {
            DefaultExchangeHolder newHolder = DefaultExchangeHolder.marshalAggregate(newExchange, allowSerializedHeaders);
            // putIfAbsent, not getAndPut: a group created concurrently (by another thread or node) must be kept, not
            // overwritten
            if (!cache.putIfAbsent(key, newHolder)) {
                LOG.debug(
                        "Optimistic locking failed for exchange with ID {} and key {}: Cache#putIfAbsent found an existing Exchange, while none was expected",
                        newExchange.getExchangeId(), key);
                throw new OptimisticLockingException();
            }
        } else {
            DefaultExchangeHolder oldHolder = DefaultExchangeHolder.marshalAggregate(oldExchange, allowSerializedHeaders);
            DefaultExchangeHolder newHolder = DefaultExchangeHolder.marshalAggregate(newExchange, allowSerializedHeaders);
            if (!cache.replace(key, oldHolder, newHolder)) {
                LOG.debug(
                        "Optimistic locking failed for exchange with ID {} and key {}: Cache#replace replaced no Exchange, while it's expected to replace one",
                        newExchange.getExchangeId(), key);
                throw new OptimisticLockingException();
            }
        }
        LOG.trace("Added an Exchange with ID {} for key {} in optimistic manner.", newExchange.getExchangeId(), key);
        return oldExchange;
    }

    @Override
    public Exchange add(CamelContext camelContext, String key, Exchange exchange) {
        if (optimistic) {
            throw new UnsupportedOperationException();
        }
        LOG.trace("Adding an Exchange with ID {} for key {} in a thread-safe manner.", exchange.getExchangeId(), key);
        DefaultExchangeHolder newHolder = DefaultExchangeHolder.marshalAggregate(exchange, allowSerializedHeaders);
        DefaultExchangeHolder oldHolder = cache.getAndPut(key, newHolder);
        return unmarshallExchange(camelContext, oldHolder);
    }

    @Override
    public Exchange get(CamelContext camelContext, String key) {
        return unmarshallExchange(camelContext, cache.get(key));
    }

    @Override
    public void remove(CamelContext camelContext, String key, Exchange exchange) {
        DefaultExchangeHolder holder = DefaultExchangeHolder.marshalAggregate(exchange, allowSerializedHeaders);
        if (optimistic) {
            LOG.trace("Removing an exchange with ID {} for key {} in an optimistic manner.", exchange.getExchangeId(), key);
            if (!cache.remove(key, holder)) {
                LOG.debug(
                        "Optimistic locking failed for exchange with ID {} and key {}: Cache#remove removed no Exchange, while it's expected to remove one",
                        exchange.getExchangeId(), key);
                throw new OptimisticLockingException();
            }
            LOG.trace("Removed an exchange with ID {} for key {} in an optimistic manner.", exchange.getExchangeId(), key);
        } else {
            cache.remove(key);
        }
    }

    @Override
    public void confirm(CamelContext camelContext, String exchangeId) {
        LOG.trace("Confirming an exchange with ID {}.", exchangeId);
    }

    @Override
    public Set<String> getKeys() {
        Set<String> keys = new HashSet<>();

        Iterator<Cache.Entry<String, DefaultExchangeHolder>> entries = cache.iterator();
        while (entries.hasNext()) {
            keys.add(entries.next().getKey());
        }

        return Collections.unmodifiableSet(keys);
    }

    @Override
    protected void doStart() throws Exception {
        ObjectHelper.notNull(camelContext, "camelContext");
        ObjectHelper.notNull(configuration, "configuration");

        if (cache != null) {
            cacheManager = new JCacheManager<>(cache);
        } else {
            cacheManager = JCacheHelper.createManager(getCamelContext(), configuration);
            cache = cacheManager.getCache();
        }
    }

    @Override
    protected void doStop() throws Exception {
        if (cacheManager != null) {
            cacheManager.close();
            if (cacheManager.getConfiguration() != null) {
                // the cache was opened from the configuration, and closing the manager released it (and closed it,
                // when nothing else uses it): it is opened again on the next start, as a repository that is stopped
                // can be started again (such as when its route is removed and added again)
                cache = null;
            }
            cacheManager = null;
        }
    }

    protected Exchange unmarshallExchange(CamelContext camelContext, DefaultExchangeHolder holder) {
        Exchange exchange = null;
        if (holder != null) {
            exchange = new DefaultExchange(camelContext);
            DefaultExchangeHolder.unmarshal(exchange, holder);
        }
        return exchange;
    }
}
