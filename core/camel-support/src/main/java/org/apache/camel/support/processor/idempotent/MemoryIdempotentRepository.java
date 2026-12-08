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
package org.apache.camel.support.processor.idempotent;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.concurrent.locks.Lock;
import java.util.concurrent.locks.ReentrantLock;

import org.apache.camel.api.management.ManagedAttribute;
import org.apache.camel.api.management.ManagedOperation;
import org.apache.camel.api.management.ManagedResource;
import org.apache.camel.spi.Configurer;
import org.apache.camel.spi.IdempotentRepository;
import org.apache.camel.spi.InMemoryStrategy;
import org.apache.camel.spi.Metadata;
import org.apache.camel.support.LRUCache;
import org.apache.camel.support.LRUCacheFactory;
import org.apache.camel.support.service.ServiceHelper;
import org.apache.camel.support.service.ServiceSupport;

/**
 * A memory based implementation of {@link org.apache.camel.spi.IdempotentRepository} using LRU (default) or FIFO
 * algorithm.
 * <p>
 * Care should be taken to use a suitable underlying {@link Map} to avoid this class being a memory leak.
 *
 * @deprecated since 4.23.0. Use {@link org.apache.camel.support.KeyValueIdempotentRepository} instead. The no-arg
 *             constructor defaults to an in-memory store: {@code new KeyValueIdempotentRepository()}
 */
@Deprecated(since = "4.23.0")
@Metadata(label = "bean",
          description = "Idempotent repository that keeps the message ids in an LRU cache in the memory of the JVM (lost when"
                        + " the application stops).",
          annotations = { "interfaceName=org.apache.camel.spi.IdempotentRepository" })
@Configurer(metadataOnly = true)
@ManagedResource(description = "Memory based idempotent repository")
public class MemoryIdempotentRepository extends ServiceSupport implements IdempotentRepository, InMemoryStrategy {

    private static final int MAX_CACHE_SIZE = 1000;

    private Map<String, Object> cache;
    private final Lock cacheAndStoreLock = new ReentrantLock();

    @Metadata(description = "Maximum number of message ids kept; when it is reached, the least recently used ids are evicted and"
                            + " no longer detected as duplicates. 0 or a negative number uses 1000.",
              defaultValue = "" + MAX_CACHE_SIZE)
    private int cacheSize;

    public MemoryIdempotentRepository() {
    }

    public MemoryIdempotentRepository(Map<String, Object> set) {
        this.cache = set;
    }

    /**
     * Creates a new memory based repository using a {@link LRUCache} with a default of 1000 entries in the cache.
     */
    public static IdempotentRepository memoryIdempotentRepository() {
        return memoryIdempotentRepository(MAX_CACHE_SIZE);
    }

    /**
     * Creates a new memory based repository using a {@link LRUCache}.
     *
     * @param cacheSize the cache size
     */
    public static IdempotentRepository memoryIdempotentRepository(int cacheSize) {
        MemoryIdempotentRepository answer = new MemoryIdempotentRepository();
        answer.setCacheSize(cacheSize);
        ServiceHelper.startService(answer);
        return answer;
    }

    /**
     * Creates a new memory based repository using a {@link LinkedHashMap} as its store, with the given maximum
     * capacity. When a new entry is added and the store has reached its maximum capacity, the oldest entry is removed.
     *
     * @param cacheSize the cache size
     */
    public static IdempotentRepository memoryIdempotentRepositoryFifo(int cacheSize) {
        MemoryIdempotentRepository answer = new MemoryIdempotentRepository(new LinkedHashMap<>() {
            @Override
            protected boolean removeEldestEntry(Map.Entry<String, Object> eldest) {
                return size() > cacheSize;
            }
        });
        answer.setCacheSize(cacheSize);
        return answer;
    }

    /**
     * Creates a new memory based repository using the given {@link Map} to use to store the processed message ids.
     * <p>
     * Care should be taken to use a suitable underlying {@link Map} to avoid this class being a memory leak.
     *
     * @param cache the cache
     */
    public static IdempotentRepository memoryIdempotentRepository(Map<String, Object> cache) {
        return new MemoryIdempotentRepository(cache);
    }

    @Override
    @ManagedOperation(description = "Adds the key to the store")
    public boolean add(String key) {
        cacheAndStoreLock.lock();
        try {
            if (cache.containsKey(key)) {
                return false;
            } else {
                cache.put(key, key);
                return true;
            }
        } finally {
            cacheAndStoreLock.unlock();
        }
    }

    @Override
    @ManagedOperation(description = "Does the store contain the given key")
    public boolean contains(String key) {
        cacheAndStoreLock.lock();
        try {
            return cache.containsKey(key);
        } finally {
            cacheAndStoreLock.unlock();
        }
    }

    @Override
    @ManagedOperation(description = "Remove the key from the store")
    public boolean remove(String key) {
        cacheAndStoreLock.lock();
        try {
            return cache.remove(key) != null;
        } finally {
            cacheAndStoreLock.unlock();
        }
    }

    @Override
    public boolean confirm(String key) {
        // noop
        return true;
    }

    @Override
    @ManagedOperation(description = "Clear the store")
    public void clear() {
        cacheAndStoreLock.lock();
        try {
            cache.clear();
        } finally {
            cacheAndStoreLock.unlock();
        }
    }

    public Map<String, Object> getCache() {
        return cache;
    }

    @ManagedAttribute(description = "The current cache size")
    public int getCacheSize() {
        return cache.size();
    }

    @ManagedAttribute(description = "The maximum cache size")
    public int getMaxCacheSize() {
        return cacheSize;
    }

    @Override
    @ManagedAttribute(description = "Whether the keys are kept only in memory (lost when the application stops)")
    public boolean isInMemory() {
        return true;
    }

    public void setCacheSize(int cacheSize) {
        this.cacheSize = cacheSize;
    }

    @Override
    protected void doStart() throws Exception {
        if (cache == null) {
            cache = LRUCacheFactory.newLRUCache(cacheSize <= 0 ? MAX_CACHE_SIZE : cacheSize);
        }
    }

    @Override
    protected void doStop() throws Exception {
        cache.clear();
    }
}
