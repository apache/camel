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
package org.apache.camel.component.ehcache.processor;

import java.time.Duration;
import java.util.HashSet;
import java.util.Iterator;
import java.util.Objects;
import java.util.Set;

import org.apache.camel.api.management.ManagedAttribute;
import org.apache.camel.api.management.ManagedOperation;
import org.apache.camel.api.management.ManagedResource;
import org.apache.camel.component.ehcache.EhcacheManager;
import org.apache.camel.spi.Configurer;
import org.apache.camel.spi.InMemoryStrategy;
import org.apache.camel.spi.KeyValueRepository;
import org.apache.camel.spi.Metadata;
import org.apache.camel.support.KeyValueRepositoryHelper;
import org.apache.camel.support.KeyValueTtlValue;
import org.apache.camel.support.service.ServiceSupport;
import org.apache.camel.util.ObjectHelper;
import org.ehcache.Cache;
import org.ehcache.CacheManager;

/**
 * A {@link KeyValueRepository} implementation backed by an Ehcache {@link Cache}.
 * <p/>
 * Ehcache does not support per-entry TTL natively (TTL is set at the cache configuration level). This implementation
 * wraps each value in a {@link KeyValueTtlValue} that records the entry's expiration timestamp. Expired entries are
 * removed lazily on access and during key scans, similar to how {@code MemoryKeyValueRepository} handles TTL.
 * <p/>
 * This single implementation can serve as idempotent repository, aggregation repository, and state store via the
 * adapters in {@code camel-support} ({@code KeyValueIdempotentRepository} and {@code KeyValueAggregationRepository}).
 *
 * @since 4.23
 */
@Metadata(label = "bean",
          description = "Key-value repository that keeps the entries in an Ehcache cache, with a time to live per entry (an"
                        + " expired entry is removed when it is read).",
          annotations = { "interfaceName=org.apache.camel.spi.KeyValueRepository" })
@Configurer(metadataOnly = true)
@ManagedResource(description = "Ehcache based key-value repository")
public class EhcacheKeyValueRepository extends ServiceSupport implements KeyValueRepository, InMemoryStrategy {

    private Cache<String, KeyValueTtlValue> cache;
    private EhcacheManager ehcacheManager;

    @Metadata(description = "Name of the Ehcache cache that holds the entries. The cache must be configured in the CacheManager,"
                            + " with String keys and KeyValueTtlValue values.",
              defaultValue = "EhcacheKeyValueRepository")
    private String cacheName = EhcacheKeyValueRepository.class.getSimpleName();

    @Metadata(description = "The Ehcache CacheManager in which the cache is configured. Required.")
    private CacheManager cacheManager;

    /**
     * Creates a new Ehcache-backed key-value repository. A {@link CacheManager} must be provided before starting.
     */
    public EhcacheKeyValueRepository() {
    }

    /**
     * Creates a new Ehcache-backed key-value repository using the given cache manager.
     */
    public EhcacheKeyValueRepository(CacheManager cacheManager) {
        this(cacheManager, EhcacheKeyValueRepository.class.getSimpleName());
    }

    /**
     * Creates a new Ehcache-backed key-value repository using the given cache manager and cache name.
     */
    public EhcacheKeyValueRepository(CacheManager cacheManager, String cacheName) {
        this.cacheManager = cacheManager;
        this.cacheName = cacheName;
    }

    public void setCacheName(String cacheName) {
        this.cacheName = cacheName;
    }

    @ManagedAttribute(description = "The cache name")
    public String getCacheName() {
        return cacheName;
    }

    public CacheManager getCacheManager() {
        return cacheManager;
    }

    public void setCacheManager(CacheManager cacheManager) {
        this.cacheManager = cacheManager;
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
     * previous value may be stale. Ehcache does not provide a native {@code getAndPut} equivalent for its
     * {@code Cache<K,V>} API.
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
            KeyValueTtlValue existing = cache.putIfAbsent(key, entry);
            if (existing == null) {
                return null;
            }
            if (!existing.isExpired()) {
                return existing.value();
            }
            // an expired entry counts as absent: replace it, unless it was changed in the meantime. KeyValueTtlValue
            // equality is per write, so the swap matches the stored entry also when the cache stores copies, and it
            // fails only if another thread wrote or removed the key: the loop ends when no other thread does
            if (cache.replace(key, existing, entry)) {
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

    @Override
    @ManagedAttribute(description = "Whether the entries are kept only in memory (lost when the application stops)")
    public boolean isInMemory() {
        return EhcacheManager.isInMemory(cache);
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
        ObjectHelper.notNull(cacheManager, "cacheManager");
        ehcacheManager = new EhcacheManager(cacheManager, false, null);
        ehcacheManager.start();
        cache = ehcacheManager.getCache(cacheName, String.class, KeyValueTtlValue.class);
    }

    @Override
    protected void doStop() throws Exception {
        if (ehcacheManager != null) {
            ehcacheManager.stop();
        }
    }
}
