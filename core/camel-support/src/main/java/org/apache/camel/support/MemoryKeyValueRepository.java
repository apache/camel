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
package org.apache.camel.support;

import java.io.Serial;
import java.io.Serializable;
import java.time.Duration;
import java.util.Collections;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicBoolean;

import org.apache.camel.api.management.ManagedAttribute;
import org.apache.camel.api.management.ManagedOperation;
import org.apache.camel.api.management.ManagedResource;
import org.apache.camel.spi.Configurer;
import org.apache.camel.spi.InMemoryStrategy;
import org.apache.camel.spi.KeyValueRepository;
import org.apache.camel.spi.Metadata;
import org.apache.camel.support.service.ServiceSupport;

/**
 * An in-memory implementation of {@link KeyValueRepository} backed by a {@link ConcurrentHashMap} with lazy TTL
 * eviction.
 * <p>
 * Expired entries are never returned. They are removed on access ({@link #get}, {@link #contains}), during
 * {@link #keys()} and {@link #size()} scans, and from time to time when entries with a TTL are stored, so the entries
 * that nobody asks for again do not pile up. This avoids the overhead of a background eviction thread.
 * <p>
 * There is no limit for the number of entries, unless {@link #setMaximumSize(int)} is used.
 *
 * @since 4.23
 */
@Metadata(label = "bean",
          description = "Key-value repository that keeps the entries in a map in the memory of the JVM (lost when the"
                        + " application stops), with an optional maximum size, and an optional time to live per entry.",
          annotations = { "interfaceName=org.apache.camel.spi.KeyValueRepository" })
@Configurer(metadataOnly = true)
@ManagedResource(description = "Memory based key-value repository")
public class MemoryKeyValueRepository extends ServiceSupport implements KeyValueRepository, InMemoryStrategy {

    private static final int EVICT_MIN_SIZE = 1000;
    private static final long EVICT_INTERVAL = 60_000;

    private volatile Map<String, Entry> store = new ConcurrentHashMap<>();

    // the next removal of the expired entries: when the store has this many entries, or at this time
    private final AtomicBoolean evicting = new AtomicBoolean();
    private volatile long evictAtSize = EVICT_MIN_SIZE;
    private volatile long evictAtTime = System.currentTimeMillis() + EVICT_INTERVAL;

    @Metadata(description = "Maximum number of entries; when it is exceeded, the entries that were added first are removed,"
                            + " also when they have not expired. 0 or a negative number means no limit.",
              defaultValue = "0")
    private int maximumSize;

    /**
     * Creates a new in-memory key-value repository.
     */
    public MemoryKeyValueRepository() {
    }

    @ManagedAttribute(description = "Maximum number of entries (0 or a negative number means no limit)")
    public int getMaximumSize() {
        return maximumSize;
    }

    /**
     * Maximum number of entries; when it is exceeded, the entries that were added first are removed, also when they
     * have not expired. An entry that gets a new value keeps its place. 0 or a negative number means no limit.
     * <p>
     * Set this before the repository is in use.
     */
    public void setMaximumSize(int maximumSize) {
        Map<String, Entry> map
                = maximumSize > 0 ? Collections.synchronizedMap(new BoundedMap(maximumSize)) : new ConcurrentHashMap<>();
        map.putAll(store);
        this.maximumSize = maximumSize;
        this.store = map;
    }

    @Override
    @ManagedOperation(description = "Get value by key")
    public Object get(String key) {
        Entry entry = store.get(key);
        if (entry == null) {
            return null;
        }
        if (entry.isExpired()) {
            store.remove(key, entry);
            return null;
        }
        return entry.value();
    }

    @Override
    @ManagedOperation(description = "Put a key-value pair with optional TTL")
    public Object put(String key, Object value, Duration ttl) {
        KeyValueRepositoryHelper.valueType(value);
        return putObject(key, value, ttl);
    }

    /**
     * Stores a value of any type, without the check of {@link #put(String, Object, Duration)}: for
     * {@link KeyValueAggregationRepository}, which keeps the exchanges as objects in memory instead of encoding them.
     */
    Object putObject(String key, Object value, Duration ttl) {
        long expiresAt = toExpiresAt(ttl);
        Entry previous = store.put(key, new Entry(value, expiresAt));
        evictExpiredIfDue(expiresAt);
        if (previous == null) {
            return null;
        }
        if (previous.isExpired()) {
            return null;
        }
        return previous.value();
    }

    @Override
    @ManagedOperation(description = "Delete a key")
    public Object delete(String key) {
        Entry entry = store.remove(key);
        if (entry == null) {
            return null;
        }
        if (entry.isExpired()) {
            return null;
        }
        return entry.value();
    }

    @Override
    @ManagedOperation(description = "Check if key exists")
    public boolean contains(String key) {
        Entry entry = store.get(key);
        if (entry == null) {
            return false;
        }
        if (entry.isExpired()) {
            store.remove(key, entry);
            return false;
        }
        return true;
    }

    @Override
    public Set<String> keys() {
        evictExpired();
        Set<String> answer = new HashSet<>();
        store.forEach((key, entry) -> {
            if (!entry.isExpired()) {
                answer.add(key);
            }
        });
        return Collections.unmodifiableSet(answer);
    }

    @Override
    @ManagedOperation(description = "Clear all entries")
    public void clear() {
        store.clear();
    }

    @Override
    public Object putIfAbsent(String key, Object value, Duration ttl) {
        KeyValueRepositoryHelper.valueType(value);
        long expiresAt = toExpiresAt(ttl);
        Entry newEntry = new Entry(value, expiresAt);
        Entry existing = store.putIfAbsent(key, newEntry);
        while (existing != null) {
            if (!existing.isExpired()) {
                return existing.value();
            }
            // remove the expired entry, and try again, as another thread can be faster
            store.remove(key, existing);
            existing = store.putIfAbsent(key, newEntry);
        }
        evictExpiredIfDue(expiresAt);
        return null;
    }

    @Override
    public boolean replace(String key, Object expectedOldValue, Object newValue, Duration ttl) {
        KeyValueRepositoryHelper.valueType(newValue);
        long expiresAt = toExpiresAt(ttl);
        boolean[] replaced = { false };
        store.computeIfPresent(key, (k, current) -> {
            if (!current.isExpired() && Objects.deepEquals(current.value(), expectedOldValue)) {
                replaced[0] = true;
                return new Entry(newValue, expiresAt);
            }
            return current;
        });
        return replaced[0];
    }

    @Override
    public boolean delete(String key, Object expectedValue) {
        boolean[] removed = { false };
        store.computeIfPresent(key, (k, current) -> {
            if (!current.isExpired() && Objects.deepEquals(current.value(), expectedValue)) {
                removed[0] = true;
                return null; // returning null removes the entry from the map
            }
            return current;
        });
        return removed[0];
    }

    @Override
    @ManagedOperation(description = "The number of entries in the repository")
    public int size() {
        evictExpired();
        return store.size();
    }

    @Override
    @ManagedAttribute(description = "Whether the entries are kept only in memory (lost when the application stops)")
    public boolean isInMemory() {
        return true;
    }

    @Override
    protected void doStop() throws Exception {
        store.clear();
    }

    private static long toExpiresAt(Duration ttl) {
        if (ttl == null || ttl.isZero() || ttl.isNegative()) {
            return Long.MAX_VALUE;
        }
        return KeyValueRepositoryHelper.expiresAt(ttl);
    }

    /**
     * The number of entries in the map, with the expired ones that are not removed yet.
     */
    int storedEntries() {
        return store.size();
    }

    private void evictExpired() {
        store.values().removeIf(Entry::isExpired);
    }

    /**
     * Removes the expired entries when an entry with a TTL was stored, and the store has doubled its size since the
     * last time, or a minute has passed. So the work for each stored entry stays small.
     */
    private void evictExpiredIfDue(long expiresAt) {
        if (expiresAt == Long.MAX_VALUE) {
            return;
        }
        if (store.size() < evictAtSize && System.currentTimeMillis() < evictAtTime) {
            return;
        }
        if (evicting.compareAndSet(false, true)) {
            try {
                evictExpired();
                evictAtSize = Math.max(EVICT_MIN_SIZE, 2L * store.size());
                evictAtTime = System.currentTimeMillis() + EVICT_INTERVAL;
            } finally {
                evicting.set(false);
            }
        }
    }

    /**
     * A map that removes the entry that was added first when it has more entries than the maximum size.
     */
    private static final class BoundedMap extends LinkedHashMap<String, MemoryKeyValueRepository.Entry> {

        @Serial
        private static final long serialVersionUID = 1L;

        private final int maximumSize;

        private BoundedMap(int maximumSize) {
            this.maximumSize = maximumSize;
        }

        @Override
        protected boolean removeEldestEntry(Map.Entry<String, MemoryKeyValueRepository.Entry> eldest) {
            return size() > maximumSize;
        }
    }

    /**
     * An entry in the repository holding the value and its expiration timestamp.
     */
    static final class Entry implements Serializable {

        @Serial
        private static final long serialVersionUID = 1L;

        private final Object value;
        private final long expiresAt;

        Entry(Object value, long expiresAt) {
            this.value = value;
            this.expiresAt = expiresAt;
        }

        Object value() {
            return value;
        }

        boolean isExpired() {
            return System.currentTimeMillis() >= expiresAt;
        }
    }
}
