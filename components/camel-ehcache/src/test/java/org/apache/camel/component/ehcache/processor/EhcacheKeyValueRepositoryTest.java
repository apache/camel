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
import java.time.temporal.ChronoUnit;
import java.util.Set;
import java.util.concurrent.TimeUnit;

import org.apache.camel.support.KeyValueTtlValue;
import org.ehcache.CacheManager;
import org.ehcache.config.builders.CacheConfigurationBuilder;
import org.ehcache.config.builders.CacheManagerBuilder;
import org.ehcache.config.builders.ResourcePoolsBuilder;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.awaitility.Awaitility.await;

class EhcacheKeyValueRepositoryTest {

    private static final String CACHE_NAME = "test-kvrepo";

    private CacheManager cacheManager;
    private EhcacheKeyValueRepository repository;

    @BeforeEach
    void setUp() throws Exception {
        cacheManager = CacheManagerBuilder.newCacheManagerBuilder()
                .withCache(CACHE_NAME,
                        CacheConfigurationBuilder.newCacheConfigurationBuilder(
                                String.class,
                                String.class,
                                ResourcePoolsBuilder.heap(100)))
                .build(true);

        repository = new EhcacheKeyValueRepository(cacheManager, CACHE_NAME);
        repository.start();
    }

    @AfterEach
    void tearDown() throws Exception {
        repository.stop();
        if (cacheManager != null) {
            cacheManager.close();
        }
    }

    @Test
    void testPutAndGet() {
        repository.put("key1", "value1", null);

        assertThat(repository.get("key1")).isEqualTo("value1");
    }

    @Test
    void testGetMissingKeyReturnsNull() {
        assertThat(repository.get("nonexistent")).isNull();
    }

    @Test
    void testPutOverwritesExistingValue() {
        repository.put("key1", "value1", null);
        repository.put("key1", "value2", null);

        assertThat(repository.get("key1")).isEqualTo("value2");
    }

    @Test
    void testPutReturnsPreviousValue() {
        repository.put("key1", "value1", null);
        Object previous = repository.put("key1", "value2", null);

        assertThat(previous).isEqualTo("value1");
    }

    @Test
    void testPutReturnsNullForNewKey() {
        Object previous = repository.put("key1", "value1", null);

        assertThat(previous).isNull();
    }

    @Test
    void testDelete() {
        repository.put("key1", "value1", null);

        Object deleted = repository.delete("key1");

        assertThat(deleted).isEqualTo("value1");
        assertThat(repository.get("key1")).isNull();
    }

    @Test
    void testDeleteMissingKeyReturnsNull() {
        assertThat(repository.delete("nonexistent")).isNull();
    }

    @Test
    void testContains() {
        repository.put("key1", "value1", null);

        assertThat(repository.contains("key1")).isTrue();
        assertThat(repository.contains("nonexistent")).isFalse();
    }

    @Test
    void testKeys() {
        repository.put("key1", "value1", null);
        repository.put("key2", "value2", null);
        repository.put("key3", "value3", null);

        Set<String> keys = repository.keys();

        assertThat(keys).containsExactlyInAnyOrder("key1", "key2", "key3");
    }

    @Test
    void testKeysEmpty() {
        assertThat(repository.keys()).isEmpty();
    }

    @Test
    void testClear() {
        repository.put("key1", "value1", null);
        repository.put("key2", "value2", null);

        repository.clear();

        assertThat(repository.size()).isZero();
        assertThat(repository.get("key1")).isNull();
        assertThat(repository.get("key2")).isNull();
    }

    @Test
    void testSize() {
        assertThat(repository.size()).isZero();

        repository.put("key1", "value1", null);
        assertThat(repository.size()).isEqualTo(1);

        repository.put("key2", "value2", null);
        assertThat(repository.size()).isEqualTo(2);

        repository.delete("key1");
        assertThat(repository.size()).isEqualTo(1);
    }

    @Test
    void testTtlExpiration() {
        repository.put("key1", "value1", Duration.ofMillis(100));

        assertThat(repository.get("key1")).isEqualTo("value1");
        assertThat(repository.contains("key1")).isTrue();

        await().atMost(2, TimeUnit.SECONDS)
                .untilAsserted(() -> {
                    assertThat(repository.get("key1")).isNull();
                    assertThat(repository.contains("key1")).isFalse();
                });
    }

    @Test
    void testTtlExpirationOnKeys() {
        repository.put("key1", "value1", Duration.ofMillis(100));
        repository.put("key2", "value2", null); // no expiration

        await().atMost(2, TimeUnit.SECONDS)
                .untilAsserted(() -> {
                    assertThat(repository.keys()).containsExactly("key2");
                    assertThat(repository.size()).isEqualTo(1);
                });
    }

    @Test
    void testNoTtlWithZero() {
        repository.put("key1", "value1", Duration.ZERO);

        assertThat(repository.get("key1")).isEqualTo("value1");
        assertThat(repository.contains("key1")).isTrue();
    }

    @Test
    void testNoTtlWithNegative() {
        repository.put("key1", "value1", Duration.ofMillis(-1));

        assertThat(repository.get("key1")).isEqualTo("value1");
        assertThat(repository.contains("key1")).isTrue();
    }

    @Test
    void testStoredNullIsAValue() {
        repository.put("null", null, null);

        // a stored null is kept by putIfAbsent, and matches an expected null, which a missing key does not
        assertThat(repository.putIfAbsent("null", "x", null)).isNull();
        assertThat(repository.get("null")).isNull();
        assertThat(repository.contains("null")).isTrue();
        assertThat(repository.replace("missing", null, "x", null)).isFalse();
        assertThat(repository.contains("missing")).isFalse();
        assertThat(repository.replace("null", null, new byte[] { 1 }, Duration.ofMinutes(1))).isTrue();
        assertThat(repository.get("null")).isEqualTo(new byte[] { 1 });
        repository.put("null2", null, null);
        assertThat(repository.delete("null2", null)).isTrue();
        assertThat(repository.contains("null2")).isFalse();
    }

    @Test
    void testOverwriteChangesTheType() {
        repository.put("key", "text", null);

        assertThat(repository.put("key", new byte[] { 1 }, null)).isEqualTo("text");
        assertThat(repository.get("key")).isInstanceOf(byte[].class).isEqualTo(new byte[] { 1 });
        assertThat(repository.put("key", null, null)).isEqualTo(new byte[] { 1 });
        assertThat(repository.contains("key")).isTrue();
        assertThat(repository.put("key", "text", null)).isNull();
        assertThat(repository.get("key")).isEqualTo("text");
    }

    @Test
    void testReplaceRejectsANewValueOfAnotherType() {
        repository.put("key", "value", null);

        assertThatThrownBy(() -> repository.replace("key", "value", 42, null)).isInstanceOf(IllegalArgumentException.class);
        assertThat(repository.get("key")).isEqualTo("value");
    }

    @Test
    void testCompareAndSwapWithTtlComparesBytesByContent() {
        repository.put("binary", new byte[] { 1, 2 }, null);

        assertThat(repository.replace("binary", new byte[] { 1, 2 }, new byte[] { 3 }, Duration.ofMinutes(1))).isTrue();
        assertThat(repository.get("binary")).isEqualTo(new byte[] { 3 });
    }

    @Test
    void testValuesKeepTheirType() {
        repository.put("text", "{\"id\":\"C-1\",\"name\":\"Zo\u00eb\"}", null);
        repository.put("binary", new byte[] { 0, (byte) 0xAC, (byte) 0xED }, null);
        repository.put("null", null, null);

        assertThat(repository.get("text")).isInstanceOf(String.class).isEqualTo("{\"id\":\"C-1\",\"name\":\"Zo\u00eb\"}");
        assertThat(repository.get("binary")).isInstanceOf(byte[].class).isEqualTo(new byte[] { 0, (byte) 0xAC, (byte) 0xED });
        assertThat(repository.get("null")).isNull();
        assertThat(repository.contains("null")).isTrue();
    }

    @Test
    void testOtherValueTypesAreRejected() {
        assertThatThrownBy(() -> repository.put("integer", 42, null))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("The value must be a String or byte[], but was Integer");
        assertThatThrownBy(() -> repository.putIfAbsent("boolean", Boolean.TRUE, null))
                .isInstanceOf(IllegalArgumentException.class);

        assertThat(repository.contains("integer")).isFalse();
        assertThat(repository.contains("boolean")).isFalse();
    }

    @Test
    void testCompareAndSwapComparesBytesByContent() {
        repository.put("binary", new byte[] { 1, 2 }, null);

        // another array with the same content, as a value read back from the store is
        assertThat(repository.replace("binary", new byte[] { 1, 2 }, new byte[] { 3 }, null)).isTrue();
        assertThat(repository.get("binary")).isEqualTo(new byte[] { 3 });
        assertThat(repository.delete("binary", new byte[] { 3 })).isTrue();
        assertThat(repository.contains("binary")).isFalse();
    }

    @Test
    void testTextNeverEqualsTheSameBytes() {
        repository.put("text", "a", null);

        assertThat(repository.replace("text", new byte[] { 'a' }, "b", null)).isFalse();
        assertThat(repository.delete("text", new byte[] { 'a' })).isFalse();
        assertThat(repository.get("text")).isEqualTo("a");
    }

    @Test
    void testPutIfAbsentAddsMissingKey() {
        assertThat(repository.putIfAbsent("key1", "value1", null)).isNull();

        assertThat(repository.get("key1")).isEqualTo("value1");
    }

    @Test
    void testPutIfAbsentKeepsExistingValue() {
        repository.put("key1", "value1", null);

        assertThat(repository.putIfAbsent("key1", "value2", null)).isEqualTo("value1");
        assertThat(repository.get("key1")).isEqualTo("value1");
    }

    @Test
    void testPutIfAbsentReplacesExpiredValue() {
        repository.put("key1", "value1", Duration.ofMillis(100));
        // wait on the cache itself, as reading through the repository would remove the expired entry
        await().atMost(2, TimeUnit.SECONDS)
                .until(() -> KeyValueTtlValue
                        .decode(cacheManager.getCache(CACHE_NAME, String.class, String.class).get("key1"), "key1").isExpired());

        assertThat(repository.putIfAbsent("key1", "value2", null)).isNull();
        assertThat(repository.get("key1")).isEqualTo("value2");
    }

    @Test
    void testReplaceMatchingValue() {
        repository.put("key1", "value1", null);

        boolean replaced = repository.replace("key1", "value1", "value2", null);

        assertThat(replaced).isTrue();
        assertThat(repository.get("key1")).isEqualTo("value2");
    }

    @Test
    void testReplaceNonMatchingValue() {
        repository.put("key1", "value1", null);

        boolean replaced = repository.replace("key1", "wrong", "value2", null);

        assertThat(replaced).isFalse();
        assertThat(repository.get("key1")).isEqualTo("value1");
    }

    @Test
    void testReplaceMissingKey() {
        boolean replaced = repository.replace("nonexistent", "value1", "value2", null);

        assertThat(replaced).isFalse();
    }

    @Test
    void testDeleteWithMatchingValue() {
        repository.put("key1", "value1", null);

        boolean deleted = repository.delete("key1", "value1");

        assertThat(deleted).isTrue();
        assertThat(repository.get("key1")).isNull();
    }

    @Test
    void testDeleteWithNonMatchingValue() {
        repository.put("key1", "value1", null);

        boolean deleted = repository.delete("key1", "wrong");

        assertThat(deleted).isFalse();
        assertThat(repository.get("key1")).isEqualTo("value1");
    }

    @Test
    void testDeleteWithMissingKey() {
        boolean deleted = repository.delete("nonexistent", "value1");

        assertThat(deleted).isFalse();
    }

    @Test
    void testTtlTooLargeToAddToTheCurrentTimeDoesNotExpire() {
        // the current time plus this TTL is beyond Long.MAX_VALUE
        Duration huge = Duration.ofMillis(Long.MAX_VALUE);
        assertThat(repository.put("key1", "value1", huge)).isNull();
        assertThat(repository.putIfAbsent("key2", "value2", huge)).isNull();
        repository.put("key3", "value3", huge);
        assertThat(repository.replace("key3", "value3", "value3b", huge)).isTrue();

        assertThat(repository.get("key1")).isEqualTo("value1");
        assertThat(repository.contains("key1")).isTrue();
        assertThat(repository.putIfAbsent("key2", "other", null)).isEqualTo("value2");
        assertThat(repository.get("key3")).isEqualTo("value3b");
        assertThat(repository.keys()).containsExactlyInAnyOrder("key1", "key2", "key3");
        assertThat(repository.size()).isEqualTo(3);
    }

    @Test
    void testTtlLongerThanLongMaxValueMillisDoesNotExpire() {
        // Duration.toMillis() overflows for this TTL
        repository.put("key1", "value1", ChronoUnit.FOREVER.getDuration());

        assertThat(repository.get("key1")).isEqualTo("value1");
        assertThat(repository.keys()).containsExactly("key1");
    }
}
