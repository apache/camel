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
import java.util.concurrent.TimeUnit;

import javax.cache.Cache;

import org.apache.camel.component.jcache.JCacheConfiguration;
import org.apache.camel.component.jcache.JCacheHelper;
import org.apache.camel.component.jcache.JCacheManager;
import org.apache.camel.component.jcache.support.HazelcastTest;
import org.apache.camel.support.KeyValueTtlValue;
import org.apache.camel.test.junit6.CamelTestSupport;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.awaitility.Awaitility.await;
import static org.junit.jupiter.api.Assertions.assertTimeoutPreemptively;

/**
 * A JCache that stores values by value (the default of {@link JCacheConfiguration}) returns copies of the entries. A
 * provider may compare them with {@code equals()} in {@code replace(key, old, new)} and {@code remove(key, old)}, as
 * the Ehcache provider does, and a byte array value has no value equality: the compare-and-swap operations must still
 * match the stored entry, which they do as the cache holds the encoded text of each value: two texts are equal by
 * {@code equals()} and by their serialized form (which the Hazelcast provider of the tests compares) alike.
 */
@HazelcastTest
class JCacheKeyValueRepositoryByValueTest extends CamelTestSupport {

    private JCacheManager<String, String> cacheManager;
    private Cache<String, String> cache;
    private JCacheKeyValueRepository repository;

    @Override
    public void doPostSetup() throws Exception {
        cacheManager = JCacheHelper.createManager(context, new JCacheConfiguration("kvrepo-by-value"));
        cache = cacheManager.getCache();

        repository = new JCacheKeyValueRepository();
        repository.setCamelContext(context);
        repository.setCache(cache);
        repository.start();
    }

    @Override
    protected void cleanupResources() throws Exception {
        if (repository != null) {
            repository.stop();
        }
        if (cacheManager != null) {
            cacheManager.close();
        }
    }

    @Test
    void testPutIfAbsentReplacesExpiredByteArrayValue() {
        repository.put("key1", new byte[] { 1 }, Duration.ofMillis(100));
        // wait on the cache itself, as reading through the repository would remove the expired entry
        await().atMost(10, TimeUnit.SECONDS).until(() -> isExpiredInCache("key1"));

        Object previous = assertTimeoutPreemptively(Duration.ofSeconds(5),
                () -> repository.putIfAbsent("key1", new byte[] { 2 }, null));

        assertThat(previous).isNull();
        assertThat((byte[]) repository.get("key1")).containsExactly(2);
    }

    @Test
    void testGetRemovesExpiredByteArrayValue() {
        repository.put("key1", new byte[] { 1 }, Duration.ofMillis(100));
        await().atMost(10, TimeUnit.SECONDS).until(() -> isExpiredInCache("key1"));

        assertThat(repository.get("key1")).isNull();
        assertThat(cache.get("key1")).isNull();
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
    void testCacheHoldsTheValueAsText() {
        repository.put("key1", new byte[] { 1, 2 }, null);

        // Hazelcast stores a String natively
        assertThat(cache.get("key1")).isEqualTo(Long.MAX_VALUE + ":BINARY:AQI=");
    }

    @Test
    void testKeysAndContainsRemoveExpiredCopies() {
        repository.put("key1", new byte[] { 1 }, Duration.ofMillis(100));
        repository.put("key2", new byte[] { 2 }, Duration.ofMillis(100));
        await().atMost(10, TimeUnit.SECONDS).until(() -> isExpiredInCache("key1") && isExpiredInCache("key2"));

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
    @SuppressWarnings({ "unchecked", "rawtypes" })
    void testObjectOfAnOlderVersion() {
        repository.put("good", "value", null);
        // stands for the KeyValueTtlValue object that Camel 4.23 and 4.24 stored
        ((Cache) cache).put("old", 42);

        assertThatThrownBy(() -> repository.get("old"))
                .isInstanceOf(IllegalStateException.class).hasMessageContaining("old")
                .hasMessageContaining("4.25 upgrade guide");
        assertThat(repository.contains("old")).isTrue();
        assertThat(repository.keys()).contains("old", "good");
        assertThat(repository.replace("old", "x", "v", null)).isFalse();
        assertThat(repository.put("old", "v", null)).isNull();
        assertThat(repository.get("old")).isEqualTo("v");
    }

    private boolean isExpiredInCache(String key) {
        return KeyValueTtlValue.decode(cache.get(key), key).isExpired();
    }
}
