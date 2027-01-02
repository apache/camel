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

import java.io.Serial;
import java.io.Serializable;
import java.util.Collections;
import java.util.HashSet;
import java.util.Iterator;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import java.util.WeakHashMap;

import javax.cache.Cache;
import javax.cache.processor.EntryProcessor;
import javax.cache.processor.MutableEntry;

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

/**
 * An aggregation repository that keeps the groups in a JCache cache.
 * <p>
 * With {@code optimistic=true} a group is updated with an {@link EntryProcessor}. A distributed cache may run it on the
 * node that has the entry, so {@code camel-jcache} must also be on the classpath of that node.
 */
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

    /**
     * The exchange property of the stored group with its version, a new random text for each optimistic write. Two
     * reads of the same group have the same version, whatever the body is. The values cannot be compared themselves: an
     * object that is read and serialized again does not always give the same bytes (such as a {@code HashSet} of
     * objects without {@code hashCode}), and {@link DefaultExchangeHolder} does not have {@code equals}.
     */
    private static final String VERSION = "CamelAggregationRepositoryVersion";

    /**
     * Optimistic locking: the version of the group that each exchange stands for, of the exchanges that
     * {@link #get(CamelContext, String)} returned and {@code add} stored. The keys are exchanges, which do not override
     * {@code equals}, so an entry is found only for the same exchange instance. Weak, so a group that is never updated
     * or removed does not stay.
     */
    private final Map<Exchange, GroupVersion> versions = Collections.synchronizedMap(new WeakHashMap<>());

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
        String version = UUID.randomUUID().toString();
        DefaultExchangeHolder newHolder = marshalVersion(newExchange, version);
        if (oldExchange == null) {
            // putIfAbsent, not getAndPut: a group created concurrently (by another thread or node) must be kept, not
            // overwritten
            if (!cache.putIfAbsent(key, newHolder)) {
                LOG.debug(
                        "Optimistic locking failed for exchange with ID {} and key {}: Cache#putIfAbsent found an existing Exchange, while none was expected",
                        newExchange.getExchangeId(), key);
                throw new OptimisticLockingException();
            }
        } else {
            GroupVersion read = takeVersion(key, oldExchange);
            boolean replaced = read != null
                    ? cache.invoke(key, new UpdateIfSame(read.version(), newHolder))
                    : cache.replace(key, marshalToCompare(key, oldExchange), newHolder);
            if (!replaced) {
                LOG.debug(
                        "Optimistic locking failed for exchange with ID {} and key {}: the stored group is not the one that was read",
                        newExchange.getExchangeId(), key);
                throw new OptimisticLockingException();
            }
        }
        versions.put(newExchange, new GroupVersion(key, version));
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
        DefaultExchangeHolder holder = cache.get(key);
        Exchange exchange = unmarshallExchange(camelContext, holder);
        if (optimistic && exchange != null) {
            versions.put(exchange, new GroupVersion(key, versionOf(holder)));
        }
        return exchange;
    }

    /**
     * The version of the group that the exchange stands for, or {@code null} when the exchange is not from this
     * repository.
     */
    private GroupVersion takeVersion(String key, Exchange exchange) {
        GroupVersion version = versions.remove(exchange);
        return version != null && version.key().equals(key) ? version : null;
    }

    private static String versionOf(DefaultExchangeHolder holder) {
        return (String) DefaultExchangeHolder.getProperty(holder, VERSION);
    }

    /**
     * Whether the stored group is still the one with this version. A group of an older Camel release has no version.
     */
    private static boolean isSameGroup(String version, DefaultExchangeHolder stored) {
        return stored != null && Objects.equals(version, versionOf(stored));
    }

    /** The version of a group when it was read or written, {@code null} for a group of an older Camel release. */
    private record GroupVersion(String key, String version) {
    }

    /**
     * Creates the value to store for an optimistic write, with its new version.
     */
    private DefaultExchangeHolder marshalVersion(Exchange exchange, String version) {
        DefaultExchangeHolder holder = DefaultExchangeHolder.marshalAggregate(exchange, allowSerializedHeaders);
        DefaultExchangeHolder.addProperty(holder, VERSION, version);
        return holder;
    }

    /**
     * For an exchange that is not from this repository, and so has no known version: the value to compare the whole
     * stored group with.
     */
    private DefaultExchangeHolder marshalToCompare(String key, Exchange exchange) {
        DefaultExchangeHolder stored = cache.get(key);
        return marshalVersion(exchange, stored != null ? versionOf(stored) : null);
    }

    @Override
    public void remove(CamelContext camelContext, String key, Exchange exchange) {
        if (optimistic) {
            LOG.trace("Removing an exchange with ID {} for key {} in an optimistic manner.", exchange.getExchangeId(), key);
            GroupVersion read = takeVersion(key, exchange);
            boolean removed = read != null
                    ? cache.invoke(key, new UpdateIfSame(read.version(), null))
                    : cache.remove(key, marshalToCompare(key, exchange));
            if (!removed) {
                LOG.debug(
                        "Optimistic locking failed for exchange with ID {} and key {}: the stored group is not the one that was read",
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
        versions.clear();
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
            exchange.removeProperty(VERSION);
        }
        return exchange;
    }

    /**
     * Replaces the group, or removes it when there is no new value, if the stored group is still the one that was read.
     * <p>
     * An entry processor, as it runs atomically for the key with every JCache provider. {@link Cache#replace} and
     * {@link Cache#remove(Object, Object)} compare the whole value, and not only its version. It is serializable, as a
     * distributed cache may run it on another node.
     */
    private static final class UpdateIfSame
            implements EntryProcessor<String, DefaultExchangeHolder, Boolean>, Serializable {

        private static final @Serial long serialVersionUID = 1L;

        private final String version;
        private final DefaultExchangeHolder newValue;

        private UpdateIfSame(String version, DefaultExchangeHolder newValue) {
            this.version = version;
            this.newValue = newValue;
        }

        @Override
        public Boolean process(MutableEntry<String, DefaultExchangeHolder> entry, Object... arguments) {
            if (!entry.exists() || !isSameGroup(version, entry.getValue())) {
                return false;
            }
            if (newValue != null) {
                entry.setValue(newValue);
            } else {
                entry.remove();
            }
            return true;
        }
    }
}
