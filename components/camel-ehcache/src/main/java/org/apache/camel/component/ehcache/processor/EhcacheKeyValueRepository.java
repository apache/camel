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
 * stores each value with its expiration timestamp as the text that {@link KeyValueTtlValue#encode()} writes, so the
 * cache holds only {@link String} values (Ehcache stores them with its own String serializer, unless configured
 * otherwise). Expired entries are removed lazily on access and during key scans, similar to how
 * {@code MemoryKeyValueRepository} handles TTL.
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

    private Cache<String, String> cache;
    private EhcacheManager ehcacheManager;

    @Metadata(description = "Name of the Ehcache cache that holds the entries. The cache must be configured in the CacheManager,"
                            + " with String keys and String values.",
              defaultValue = "EhcacheKeyValueRepository")
    private String cacheName = EhcacheKeyValueRepository.class.getSimpleName();

    @Metadata(description = "The Ehcache CacheManager in which the cache is configured.", required = true)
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
        Object stored = entries().get(key);
        if (stored == null) {
            return null;
        }
        KeyValueTtlValue entry = KeyValueTtlValue.decode(stored, key);
        if (entry.isExpired()) {
            // remove only the expired entry, not a new entry stored for the key in the meantime
            entries().remove(key, stored);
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
        String entry = newEntry(value, ttl);
        // an entry that cannot be read (such as one of Camel 4.23 or 4.24) is replaced, and returned as null
        KeyValueTtlValue previous = KeyValueTtlValue.tryDecode(entries().get(key));
        entries().put(key, entry);
        if (previous == null || previous.isExpired()) {
            return null;
        }
        return previous.value();
    }

    @Override
    @ManagedOperation(description = "Delete a key")
    public Object delete(String key) {
        // an entry that cannot be read (such as one of Camel 4.23 or 4.24) is removed, and returned as null
        KeyValueTtlValue entry = KeyValueTtlValue.tryDecode(entries().get(key));
        entries().remove(key);
        if (entry == null || entry.isExpired()) {
            return null;
        }
        return entry.value();
    }

    @Override
    @ManagedOperation(description = "Check if key exists")
    public boolean contains(String key) {
        Object stored = entries().get(key);
        if (stored == null) {
            return false;
        }
        KeyValueTtlValue entry = KeyValueTtlValue.tryDecode(stored);
        if (entry != null && entry.isExpired()) {
            // remove only the expired entry, not a new entry stored for the key in the meantime
            entries().remove(key, stored);
            return false;
        }
        // an entry that cannot be read (such as one of Camel 4.23 or 4.24) exists as well: get reports it
        return true;
    }

    @Override
    public Set<String> keys() {
        Set<String> keys = new HashSet<>();
        Iterator<Cache.Entry<String, Object>> it = entries().iterator();
        while (it.hasNext()) {
            Cache.Entry<String, Object> stored = it.next();
            KeyValueTtlValue entry = KeyValueTtlValue.tryDecode(stored.getValue());
            if (entry == null || !entry.isExpired()) {
                // an entry that cannot be read (such as one of Camel 4.23 or 4.24) is listed: get reports it
                keys.add(stored.getKey());
            } else {
                entries().remove(stored.getKey(), stored.getValue());
            }
        }
        return Set.copyOf(keys);
    }

    @Override
    public Object putIfAbsent(String key, Object value, Duration ttl) {
        KeyValueRepositoryHelper.valueType(value);
        String entry = newEntry(value, ttl);
        while (true) {
            Object stored = entries().putIfAbsent(key, entry);
            if (stored == null) {
                return null;
            }
            KeyValueTtlValue existing = KeyValueTtlValue.decode(stored, key);
            if (!existing.isExpired()) {
                return existing.value();
            }
            // an expired entry counts as absent: replace it, unless it was changed in the meantime. The cache compares
            // the stored text, so the swap matches the stored entry also when the cache stores copies, and it fails only
            // if the text changed (another thread wrote another value or expiry, or removed the key): the loop ends when
            // no other thread does
            if (entries().replace(key, stored, entry)) {
                return null;
            }
        }
    }

    @Override
    public boolean replace(String key, Object expectedOldValue, Object newValue, Duration ttl) {
        KeyValueRepositoryHelper.valueType(newValue);
        String entry = newEntry(newValue, ttl);
        while (true) {
            Object stored = entries().get(key);
            // an entry that cannot be read (such as one of Camel 4.23 or 4.24) does not match
            KeyValueTtlValue current = KeyValueTtlValue.tryDecode(stored);
            if (current == null || current.isExpired() || !Objects.deepEquals(current.value(), expectedOldValue)) {
                return false;
            }
            // compare-and-swap, so a concurrent update of the key to another value or expiry is not overwritten
            if (entries().replace(key, stored, entry)) {
                return true;
            }
        }
    }

    @Override
    public boolean delete(String key, Object expectedValue) {
        while (true) {
            Object stored = entries().get(key);
            // an entry that cannot be read (such as one of Camel 4.23 or 4.24) does not match
            KeyValueTtlValue current = KeyValueTtlValue.tryDecode(stored);
            if (current == null || current.isExpired() || !Objects.deepEquals(current.value(), expectedValue)) {
                return false;
            }
            // compare-and-remove, so a concurrent update of the key to another value or expiry is not removed
            if (entries().remove(key, stored)) {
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

    private static String newEntry(Object value, Duration ttl) {
        long expiresAt = hasPositiveTtl(ttl) ? KeyValueRepositoryHelper.expiresAt(ttl) : Long.MAX_VALUE;
        return new KeyValueTtlValue(value, expiresAt).encode();
    }

    /**
     * The cache as a cache of objects: this repository stores only encoded texts, but reads each entry as an object, so
     * that an entry of another type (such as the {@code KeyValueTtlValue} that Camel 4.23 and 4.24 stored) reaches
     * {@link KeyValueTtlValue#decode(Object, String)}, which reports it, instead of failing with a
     * {@link ClassCastException}.
     */
    @SuppressWarnings("unchecked")
    private Cache<String, Object> entries() {
        return (Cache<String, Object>) (Cache<String, ?>) cache;
    }

    private static boolean hasPositiveTtl(Duration ttl) {
        return ttl != null && !ttl.isZero() && !ttl.isNegative();
    }

    @Override
    protected void doStart() throws Exception {
        ObjectHelper.notNull(cacheManager, "cacheManager");
        ehcacheManager = new EhcacheManager(cacheManager, false, null);
        ehcacheManager.start();
        cache = ehcacheManager.getCache(cacheName, String.class, String.class);
    }

    @Override
    protected void doStop() throws Exception {
        if (ehcacheManager != null) {
            ehcacheManager.stop();
        }
    }
}
