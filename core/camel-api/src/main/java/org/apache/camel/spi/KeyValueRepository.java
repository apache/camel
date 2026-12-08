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
package org.apache.camel.spi;

import java.time.Duration;
import java.util.Objects;
import java.util.Set;

import org.apache.camel.Service;
import org.jspecify.annotations.Nullable;

/**
 * A generic key-value repository SPI that provides a unified abstraction over various state stores.
 * <p>
 * This interface can be used as the single underlying storage mechanism for multiple Camel patterns, including:
 * <ul>
 * <li><b>Idempotent Consumer</b> -- via {@code KeyValueIdempotentRepository} adapter</li>
 * <li><b>Aggregation</b> -- via {@code KeyValueAggregationRepository} adapter</li>
 * </ul>
 * Instead of implementing both {@link IdempotentRepository} and {@link AggregationRepository} separately for each
 * storage technology (Redis, Hazelcast, Infinispan, JDBC, etc.), a single {@code KeyValueRepository} implementation can
 * be wrapped by the appropriate adapter.
 * <p>
 * Implementations must be thread-safe. Entries may optionally have a time-to-live (TTL); a {@code null}, zero, or
 * negative TTL means the entry does not expire.
 * <p>
 * A value is a {@link String}, a {@code byte[]} or {@code null}: implementations must reject a value of any other type
 * with an {@link IllegalArgumentException}, and return a value with the type it was stored with. The implementations of
 * Camel that keep their data outside the JVM store a {@code String} as its UTF-8 text and a {@code byte[]} as it is,
 * never with Java serialization. Compare-and-swap operations compare a {@code byte[]} by its content, and an expected
 * {@code null} matches a stored {@code null}. The methods {@link #get}, {@link #put}, {@link #delete(String)} and
 * {@link #putIfAbsent} return {@code null} both for a missing key and for a stored {@code null}: use {@link #contains}
 * to tell them apart.
 *
 * @since 4.23
 */
public interface KeyValueRepository extends Service {

    /**
     * Retrieves the value associated with the given key.
     *
     * @param  key the key to look up
     * @return     the value, or {@code null} if the key is not present or has expired
     */
    @Nullable
    Object get(String key);

    /**
     * Stores a value under the given key with no expiration.
     * <p>
     * Equivalent to {@code put(key, value, null)}.
     *
     * @param  key   the key
     * @param  value the value to store
     * @return       the previous value associated with the key, or {@code null} if there was no mapping
     */
    @Nullable
    default Object put(String key, @Nullable Object value) {
        return put(key, value, null);
    }

    /**
     * Stores a value under the given key with an optional time-to-live.
     *
     * @param  key   the key
     * @param  value the value to store
     * @param  ttl   the time-to-live; {@code null}, zero, or negative means no expiration
     * @return       the previous value associated with the key, or {@code null} if there was no mapping
     */
    @Nullable
    Object put(String key, @Nullable Object value, @Nullable Duration ttl);

    /**
     * Removes the entry for the given key.
     *
     * @param  key the key to remove
     * @return     the previous value associated with the key, or {@code null} if no mapping existed
     */
    @Nullable
    Object delete(String key);

    /**
     * Tests whether the repository contains a non-expired entry for the given key.
     *
     * @param  key the key to test
     * @return     {@code true} if the key is present and has not expired
     */
    boolean contains(String key);

    /**
     * Returns the set of all non-expired keys in the repository.
     *
     * @return a snapshot of the current key set
     */
    Set<String> keys();

    /**
     * Removes all entries from the repository.
     */
    void clear();

    /**
     * Stores the value under the given key only if no non-expired mapping already exists, with no expiration.
     * <p>
     * Equivalent to {@code putIfAbsent(key, value, null)}.
     *
     * @param  key   the key
     * @param  value the value to store
     * @return       the existing value if the key was already present, or {@code null} if the put succeeded
     */
    @Nullable
    default Object putIfAbsent(String key, @Nullable Object value) {
        return putIfAbsent(key, value, null);
    }

    /**
     * Stores the value under the given key only if no non-expired mapping already exists.
     * <p>
     * The default implementation is not atomic. Implementations backed by stores that support atomic compare-and-set
     * operations should override this method for better concurrency guarantees.
     *
     * @param  key   the key
     * @param  value the value to store
     * @param  ttl   the time-to-live; {@code null}, zero, or negative means no expiration
     * @return       the existing value if the key was already present, or {@code null} if the put succeeded
     */
    @Nullable
    default Object putIfAbsent(String key, @Nullable Object value, @Nullable Duration ttl) {
        Object existing = get(key);
        if (existing != null || contains(key)) {
            return existing;
        }
        put(key, value, ttl);
        return null;
    }

    /**
     * Atomically replaces the value for the given key only if the current value equals the expected old value
     * (compare-and-swap). A {@code byte[]} is compared by its content.
     * <p>
     * The default implementation is not atomic. Implementations backed by stores that support atomic compare-and-swap
     * operations (e.g., {@code ConcurrentMap.replace}, Hazelcast {@code IMap.replace}) should override this method for
     * better concurrency guarantees, and must still compare a {@code byte[]} by its content, which
     * {@code ConcurrentMap.replace} does not do.
     *
     * @param  key              the key
     * @param  expectedOldValue the value that must currently be associated with the key
     * @param  newValue         the new value to store
     * @param  ttl              the time-to-live for the new entry; {@code null}, zero, or negative means no expiration
     * @return                  {@code true} if the value was replaced, {@code false} if the current value did not match
     */
    default boolean replace(
            String key, @Nullable Object expectedOldValue, @Nullable Object newValue, @Nullable Duration ttl) {
        Object current = get(key);
        // a stored null matches an expected null, but a missing key does not
        if (Objects.deepEquals(current, expectedOldValue) && (current != null || contains(key))) {
            put(key, newValue, ttl);
            return true;
        }
        return false;
    }

    /**
     * Removes the entry for the given key only if the current value equals the expected value (compare-and-swap). A
     * {@code byte[]} is compared by its content.
     * <p>
     * The default implementation is not atomic. Implementations backed by stores that support atomic compare-and-remove
     * operations (e.g., {@code ConcurrentMap.remove(key, value)}, Hazelcast {@code IMap.remove(key, value)}) should
     * override this method for better concurrency guarantees.
     *
     * @param  key           the key to remove
     * @param  expectedValue the value that must currently be associated with the key
     * @return               {@code true} if the entry was removed, {@code false} if the current value did not match or
     *                       the key was not present
     */
    default boolean delete(String key, @Nullable Object expectedValue) {
        Object current = get(key);
        // a stored null matches an expected null, but a missing key does not
        if (Objects.deepEquals(current, expectedValue) && (current != null || contains(key))) {
            delete(key);
            return true;
        }
        return false;
    }

    /**
     * Returns the number of non-expired entries in the repository.
     *
     * @return the entry count
     */
    default int size() {
        return keys().size();
    }
}
