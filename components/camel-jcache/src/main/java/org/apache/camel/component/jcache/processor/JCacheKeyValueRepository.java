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
package org.apache.camel.component.jcache.processor;

import java.time.Duration;
import java.util.HashSet;
import java.util.Iterator;
import java.util.Objects;
import java.util.Set;

import javax.cache.Cache;

import org.apache.camel.CamelContext;
import org.apache.camel.CamelContextAware;
import org.apache.camel.api.management.ManagedAttribute;
import org.apache.camel.api.management.ManagedOperation;
import org.apache.camel.api.management.ManagedResource;
import org.apache.camel.component.jcache.JCacheConfiguration;
import org.apache.camel.component.jcache.JCacheHelper;
import org.apache.camel.component.jcache.JCacheManager;
import org.apache.camel.spi.Configurer;
import org.apache.camel.spi.InMemoryStrategy;
import org.apache.camel.spi.KeyValueRepository;
import org.apache.camel.spi.Metadata;
import org.apache.camel.support.KeyValueRepositoryHelper;
import org.apache.camel.support.KeyValueTtlValue;
import org.apache.camel.support.service.ServiceSupport;
import org.apache.camel.util.ObjectHelper;

/**
 * A {@link KeyValueRepository} implementation backed by a JCache (JSR-107) {@link Cache}.
 * <p/>
 * JCache does not support per-entry TTL natively (expiry is configured at the cache level via
 * {@link javax.cache.expiry.ExpiryPolicy}). This implementation wraps each value in a {@link KeyValueTtlValue} that
 * records the entry's expiration timestamp. Expired entries are removed lazily on access and during key scans.
 * <p/>
 * This single implementation can serve as idempotent repository, aggregation repository, and state store via the
 * adapters in {@code camel-support} ({@code KeyValueIdempotentRepository} and {@code KeyValueAggregationRepository}).
 *
 * @since 4.23
 */
@Metadata(label = "bean",
          description = "Key-value repository that keeps the entries in a JCache (JSR-107) cache, with a time to live per"
                        + " entry (an expired entry is removed when it is read).",
          annotations = { "interfaceName=org.apache.camel.spi.KeyValueRepository" })
@Configurer(metadataOnly = true)
@ManagedResource(description = "JCache based key-value repository")
public class JCacheKeyValueRepository extends ServiceSupport
        implements CamelContextAware, KeyValueRepository, InMemoryStrategy {

    private CamelContext camelContext;
    private Cache<String, KeyValueTtlValue> cache;
    private JCacheManager<String, KeyValueTtlValue> cacheManager;

    @Metadata(description = "The JCache settings: the name of the cache (cacheName), the CachingProvider and its configuration"
                            + " URI, the cache configuration, and whether to create the cache when it does not exist.")
    private JCacheConfiguration configuration;

    /**
     * Creates a new JCache-backed key-value repository with a default configuration.
     */
    public JCacheKeyValueRepository() {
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

    public Cache<String, KeyValueTtlValue> getCache() {
        return cache;
    }

    public void setCache(Cache<String, KeyValueTtlValue> cache) {
        this.cache = cache;
    }

    public void setCacheName(String cacheName) {
        configuration.setCacheName(cacheName);
    }

    @ManagedAttribute(description = "The cache name")
    public String getCacheName() {
        return configuration.getCacheName();
    }

    @Override
    @ManagedOperation(description = "Get value by key")
    public Object get(String key) {
        KeyValueTtlValue entry = cache.get(key);
        if (entry == null) {
            return null;
        }
        if (entry.isExpired()) {
            // remove only the expired entry, not a new entry stored for the key in the meantime
            cache.remove(key, entry);
            return null;
        }
        return entry.value();
    }

    /**
     * Stores a value with optional TTL.
     * <p/>
     * <b>Note:</b> The previous value is read in a separate call before the put. This is not atomic — another thread
     * could modify the entry between the read and the write. The stored value is always correct, but the returned
     * previous value may be stale. JCache does not provide a {@code getAndPut} equivalent that also accepts a custom
     * value type with per-entry TTL.
     */
    @Override
    @ManagedOperation(description = "Put a key-value pair with optional TTL")
    public Object put(String key, Object value, Duration ttl) {
        KeyValueRepositoryHelper.valueType(value);
        KeyValueTtlValue entry = newEntry(value, ttl);
        KeyValueTtlValue previous = cache.get(key);
        cache.put(key, entry);
        if (previous == null || previous.isExpired()) {
            return null;
        }
        return previous.value();
    }

    @Override
    @ManagedOperation(description = "Delete a key")
    public Object delete(String key) {
        KeyValueTtlValue entry = cache.get(key);
        cache.remove(key);
        if (entry == null || entry.isExpired()) {
            return null;
        }
        return entry.value();
    }

    @Override
    @ManagedOperation(description = "Check if key exists")
    public boolean contains(String key) {
        KeyValueTtlValue entry = cache.get(key);
        if (entry == null) {
            return false;
        }
        if (entry.isExpired()) {
            // remove only the expired entry, not a new entry stored for the key in the meantime
            cache.remove(key, entry);
            return false;
        }
        return true;
    }

    @Override
    public Set<String> keys() {
        Set<String> keys = new HashSet<>();
        Iterator<Cache.Entry<String, KeyValueTtlValue>> it = cache.iterator();
        while (it.hasNext()) {
            Cache.Entry<String, KeyValueTtlValue> entry = it.next();
            if (!entry.getValue().isExpired()) {
                keys.add(entry.getKey());
            } else {
                cache.remove(entry.getKey(), entry.getValue());
            }
        }
        return Set.copyOf(keys);
    }

    @Override
    public Object putIfAbsent(String key, Object value, Duration ttl) {
        KeyValueRepositoryHelper.valueType(value);
        KeyValueTtlValue entry = newEntry(value, ttl);
        while (true) {
            if (cache.putIfAbsent(key, entry)) {
                return null;
            }
            KeyValueTtlValue existing = cache.get(key);
            if (existing != null && !existing.isExpired()) {
                return existing.value();
            }
            // an expired entry counts as absent: replace it, unless it was changed in the meantime. KeyValueTtlValue
            // equality is per write, so the swap matches the stored entry also when the cache stores copies, and it
            // fails only if another thread wrote or removed the key: the loop ends when no other thread does
            if (existing != null && cache.replace(key, existing, entry)) {
                return null;
            }
        }
    }

    @Override
    public boolean replace(String key, Object expectedOldValue, Object newValue, Duration ttl) {
        KeyValueRepositoryHelper.valueType(newValue);
        KeyValueTtlValue entry = newEntry(newValue, ttl);
        while (true) {
            KeyValueTtlValue current = cache.get(key);
            if (current == null || current.isExpired() || !Objects.deepEquals(current.value(), expectedOldValue)) {
                return false;
            }
            // compare-and-swap, so a concurrent update of the key is not overwritten
            if (cache.replace(key, current, entry)) {
                return true;
            }
        }
    }

    @Override
    public boolean delete(String key, Object expectedValue) {
        while (true) {
            KeyValueTtlValue current = cache.get(key);
            if (current == null || current.isExpired() || !Objects.deepEquals(current.value(), expectedValue)) {
                return false;
            }
            // compare-and-remove, so a concurrent update of the key is not removed
            if (cache.remove(key, current)) {
                return true;
            }
        }
    }

    @Override
    @ManagedOperation(description = "Clear all entries")
    public void clear() {
        cache.clear();
    }

    /**
     * Whether the entries are kept only in memory; see {@link JCacheHelper#isInMemory(Cache)}.
     */
    @Override
    @ManagedAttribute(description = "Whether the entries are kept only in memory (lost when the application stops)")
    public boolean isInMemory() {
        return JCacheHelper.isInMemory(cache);
    }

    @Override
    @ManagedOperation(description = "The number of entries in the repository")
    public int size() {
        return keys().size();
    }

    private static KeyValueTtlValue newEntry(Object value, Duration ttl) {
        long expiresAt = hasPositiveTtl(ttl) ? KeyValueRepositoryHelper.expiresAt(ttl) : Long.MAX_VALUE;
        return new KeyValueTtlValue(value, expiresAt);
    }

    private static boolean hasPositiveTtl(Duration ttl) {
        return ttl != null && !ttl.isZero() && !ttl.isNegative();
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
}
