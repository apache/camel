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
import java.util.concurrent.TimeUnit;

import org.apache.camel.support.KeyValueTtlValue;
import org.ehcache.Cache;
import org.ehcache.CacheManager;
import org.ehcache.config.builders.CacheConfigurationBuilder;
import org.ehcache.config.builders.CacheManagerBuilder;
import org.ehcache.config.builders.ResourcePoolsBuilder;
import org.ehcache.config.units.MemoryUnit;
import org.ehcache.impl.copy.SerializingCopier;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.awaitility.Awaitility.await;
import static org.junit.jupiter.api.Assertions.assertTimeoutPreemptively;

/**
 * A cache that stores copies of its values (here a serializing value copier) returns and compares copies of the
 * entries, and a byte array value has no value equality: the compare-and-swap operations must still match the stored
 * entry.
 */
class EhcacheKeyValueRepositoryByValueTest {

    private static final String CACHE_NAME = "test-kvrepo-by-value";

    private CacheManager cacheManager;
    private Cache<String, String> cache;
    private EhcacheKeyValueRepository repository;

    @BeforeEach
    void setUp() throws Exception {
        cacheManager = CacheManagerBuilder.newCacheManagerBuilder()
                .withCache(CACHE_NAME,
                        CacheConfigurationBuilder.newCacheConfigurationBuilder(
                                String.class,
                                String.class,
                                // the off-heap tier stores every value with the serializer of the cache
                                ResourcePoolsBuilder.heap(100).offheap(1, MemoryUnit.MB))
                                .withValueCopier(SerializingCopier.<String> asCopierClass()))
                .build(true);
        cache = cacheManager.getCache(CACHE_NAME, String.class, String.class);

        repository = new EhcacheKeyValueRepository(cacheManager, CACHE_NAME);
        repository.start();
    }

    @AfterEach
    void tearDown() throws Exception {
        repository.stop();
        cacheManager.close();
    }

    @Test
    void testPutIfAbsentReplacesExpiredByteArrayValue() {
        repository.put("key1", new byte[] { 1 }, Duration.ofMillis(100));
        // wait on the cache itself, as reading through the repository would remove the expired entry
        await().atMost(2, TimeUnit.SECONDS).until(() -> isExpiredInCache("key1"));

        Object previous = assertTimeoutPreemptively(Duration.ofSeconds(5),
                () -> repository.putIfAbsent("key1", new byte[] { 2 }, null));

        assertThat(previous).isNull();
        assertThat((byte[]) repository.get("key1")).containsExactly(2);
    }

    @Test
    void testGetRemovesExpiredByteArrayValue() {
        repository.put("key1", new byte[] { 1 }, Duration.ofMillis(100));
        await().atMost(2, TimeUnit.SECONDS).until(() -> isExpiredInCache("key1"));

        assertThat(repository.get("key1")).isNull();
        assertThat(cache.get("key1")).isNull();
    }

    @Test
    void testCacheHoldsTheValueAsText() {
        repository.put("text", "a:b", null);
        repository.put("binary", new byte[] { 1, 2 }, null);
        repository.put("null", null, null);

        // a String in the cache is copied and serialized by Ehcache itself, never with Java serialization
        assertThat(cache.get("text")).isEqualTo(Long.MAX_VALUE + ":TEXT:a:b");
        assertThat(cache.get("binary")).isEqualTo(Long.MAX_VALUE + ":BINARY:AQI=");
        assertThat(cache.get("null")).isEqualTo(Long.MAX_VALUE + ":NULL:");
        assertThat(repository.get("text")).isEqualTo("a:b");
        assertThat((byte[]) repository.get("binary")).containsExactly(1, 2);
        assertThat(repository.contains("null")).isTrue();
        assertThat(repository.get("null")).isNull();
    }

    @Test
    void testReplaceAndDeleteMatchTheStoredCopy() {
        repository.put("key1", "value1", null);

        assertThat(repository.replace("key1", "value1", "value2", null)).isTrue();
        assertThat(repository.get("key1")).isEqualTo("value2");
        assertThat(repository.delete("key1", "value2")).isTrue();
        assertThat(cache.get("key1")).isNull();
    }

    @Test
    void testReplaceAndDeleteMatchTheStoredCopyOfByteArray() {
        repository.put("key1", new byte[] { 1 }, null);

        assertThat(repository.replace("key1", new byte[] { 1 }, new byte[] { 2 }, null)).isTrue();
        assertThat((byte[]) repository.get("key1")).containsExactly(2);
        assertThat(repository.delete("key1", new byte[] { 2 })).isTrue();
        assertThat(cache.get("key1")).isNull();
    }

    @Test
    void testKeysAndContainsRemoveExpiredCopies() {
        repository.put("key1", new byte[] { 1 }, Duration.ofMillis(100));
        repository.put("key2", new byte[] { 2 }, Duration.ofMillis(100));
        await().atMost(2, TimeUnit.SECONDS).until(() -> isExpiredInCache("key1") && isExpiredInCache("key2"));

        // the compare-and-remove must match the copy of the expired entry, or it would stay in the cache for ever
        assertThat(repository.keys()).isEmpty();
        assertThat(cache.get("key1")).isNull();
        assertThat(repository.contains("key2")).isFalse();
        assertThat(cache.get("key2")).isNull();
    }

    /**
     * An entry the repository cannot read is handled like an entry of Camel 4.23 or 4.24 in the Redis repository: a
     * read that needs the value fails and says why, a write replaces it, and a compare-and-swap does not match it.
     */
    @Test
    void testEntryOfAnotherApplication() {
        repository.put("good", "value", null);
        cache.put("bad", "hello");

        assertThatThrownBy(() -> repository.get("bad"))
                .isInstanceOf(IllegalStateException.class).hasMessageContaining("bad")
                .hasMessageContaining("no other application uses the same cache");
        assertThatThrownBy(() -> repository.putIfAbsent("bad", "v", null))
                .isInstanceOf(IllegalStateException.class).hasMessageContaining("bad");
        assertThat(repository.contains("bad")).isTrue();
        assertThat(repository.keys()).contains("bad", "good");
        assertThat(repository.size()).isEqualTo(2);
        assertThat(repository.replace("bad", "hello", "v", null)).isFalse();
        assertThat(repository.delete("bad", "hello")).isFalse();

        assertThat(repository.put("bad", "v", null)).isNull();
        assertThat(repository.get("bad")).isEqualTo("v");
        cache.remove("bad");
        cache.put("bad", "hello");
        assertThat(repository.delete("bad")).isNull();
        assertThat(cache.get("bad")).isNull();
        assertThat(repository.get("good")).isEqualTo("value");
    }

    @Test
    void testStartFailsForACacheOfAnOlderVersion() {
        // Camel 4.23 and 4.24 documented a cache of KeyValueTtlValue values
        try (CacheManager old = CacheManagerBuilder.newCacheManagerBuilder()
                .withCache("old", CacheConfigurationBuilder.newCacheConfigurationBuilder(
                        String.class, KeyValueTtlValue.class, ResourcePoolsBuilder.heap(10)))
                .build(true)) {
            EhcacheKeyValueRepository oldRepository = new EhcacheKeyValueRepository(old, "old");

            assertThatThrownBy(oldRepository::start).hasStackTraceContaining(KeyValueTtlValue.class.getName());
        }
    }

    private boolean isExpiredInCache(String key) {
        return KeyValueTtlValue.decode(cache.get(key), key).isExpired();
    }
}
