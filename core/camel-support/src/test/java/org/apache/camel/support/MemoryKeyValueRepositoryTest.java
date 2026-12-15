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

import java.time.Duration;
import java.time.temporal.ChronoUnit;
import java.util.Set;
import java.util.concurrent.TimeUnit;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.awaitility.Awaitility.await;

class MemoryKeyValueRepositoryTest {

    private MemoryKeyValueRepository repository;

    @BeforeEach
    void setUp() throws Exception {
        repository = new MemoryKeyValueRepository();
        repository.start();
    }

    @AfterEach
    void tearDown() throws Exception {
        repository.stop();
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
    void testPutIfAbsentNewKey() {
        Object result = repository.putIfAbsent("key1", "value1", null);

        assertThat(result).isNull();
        assertThat(repository.get("key1")).isEqualTo("value1");
    }

    @Test
    void testPutIfAbsentExistingKey() {
        repository.put("key1", "value1", null);

        Object result = repository.putIfAbsent("key1", "value2", null);

        assertThat(result).isEqualTo("value1");
        assertThat(repository.get("key1")).isEqualTo("value1");
    }

    @Test
    void testReplaceMatchingOldValue() {
        repository.put("key1", "value1", null);

        boolean replaced = repository.replace("key1", "value1", "value2", null);

        assertThat(replaced).isTrue();
        assertThat(repository.get("key1")).isEqualTo("value2");
    }

    @Test
    void testReplaceNonMatchingOldValue() {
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
    void testDeleteWithExpectedValueMatching() {
        repository.put("key1", "value1", null);

        boolean deleted = repository.delete("key1", "value1");

        assertThat(deleted).isTrue();
        assertThat(repository.get("key1")).isNull();
    }

    @Test
    void testDeleteWithExpectedValueNotMatching() {
        repository.put("key1", "value1", null);

        boolean deleted = repository.delete("key1", "wrong");

        assertThat(deleted).isFalse();
        assertThat(repository.get("key1")).isEqualTo("value1");
    }

    @Test
    void testDeleteWithExpectedValueMissingKey() {
        boolean deleted = repository.delete("nonexistent", "value1");

        assertThat(deleted).isFalse();
    }

    @Test
    void testTtlExpiration() {
        // Use a very short TTL
        repository.put("key1", "value1", Duration.ofMillis(50));

        assertThat(repository.get("key1")).isEqualTo("value1");
        assertThat(repository.contains("key1")).isTrue();

        // Wait for the entry to expire
        await().atMost(500, TimeUnit.MILLISECONDS)
                .untilAsserted(() -> {
                    assertThat(repository.get("key1")).isNull();
                    assertThat(repository.contains("key1")).isFalse();
                });
    }

    @Test
    void testTtlExpirationOnKeys() {
        repository.put("key1", "value1", Duration.ofMillis(50));
        repository.put("key2", "value2", null); // no expiration

        await().atMost(500, TimeUnit.MILLISECONDS)
                .untilAsserted(() -> {
                    assertThat(repository.keys()).containsExactly("key2");
                    assertThat(repository.size()).isEqualTo(1);
                });
    }

    @Test
    void testTtlExpirationOnDelete() {
        repository.put("key1", "value1", Duration.ofMillis(50));

        await().atMost(500, TimeUnit.MILLISECONDS)
                .untilAsserted(() -> {
                    // Deleting an expired entry should return null
                    assertThat(repository.delete("key1")).isNull();
                });
    }

    @Test
    void testPutIfAbsentWithExpiredEntry() {
        repository.put("key1", "value1", Duration.ofMillis(50));

        await().atMost(500, TimeUnit.MILLISECONDS)
                .untilAsserted(() -> {
                    // The entry has expired, so putIfAbsent should succeed
                    Object result = repository.putIfAbsent("key1", "value2", null);
                    assertThat(result).isNull();
                    assertThat(repository.get("key1")).isEqualTo("value2");
                });
    }

    @Test
    void testNoTtlWithNull() {
        repository.put("key1", "value1", null);

        // Entry with null TTL should not expire
        assertThat(repository.get("key1")).isEqualTo("value1");
        assertThat(repository.contains("key1")).isTrue();
    }

    @Test
    void testNoTtlWithZero() {
        repository.put("key1", "value1", Duration.ZERO);

        // Entry with zero TTL should not expire
        assertThat(repository.get("key1")).isEqualTo("value1");
        assertThat(repository.contains("key1")).isTrue();
    }

    @Test
    void testNoTtlWithNegative() {
        repository.put("key1", "value1", Duration.ofMillis(-1));

        // Entry with negative TTL should not expire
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
        repository.put("text", "hello", null);
        repository.put("binary", new byte[] { 1, 2 }, null);
        repository.put("null", null, null);

        assertThat(repository.get("text")).isInstanceOf(String.class).isEqualTo("hello");
        assertThat(repository.get("binary")).isInstanceOf(byte[].class).isEqualTo(new byte[] { 1, 2 });
        assertThat(repository.get("null")).isNull();
        assertThat(repository.contains("null")).isTrue();
    }

    @Test
    void testOtherValueTypesAreRejected() {
        // a store in memory accepts the same values as the stores outside the JVM, so a route behaves the same on both
        assertThatThrownBy(() -> repository.put("integer", 42, null))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("The value must be a String or byte[], but was Integer");
        assertThatThrownBy(() -> repository.putIfAbsent("boolean", Boolean.TRUE, null))
                .isInstanceOf(IllegalArgumentException.class);
        repository.put("key", "value", null);
        assertThatThrownBy(() -> repository.replace("key", "value", 42, null))
                .isInstanceOf(IllegalArgumentException.class);

        assertThat(repository.contains("integer")).isFalse();
        assertThat(repository.contains("boolean")).isFalse();
        assertThat(repository.get("key")).isEqualTo("value");
    }

    @Test
    void testCompareAndSwapComparesBytesByContent() {
        repository.put("binary", new byte[] { 1, 2 }, null);

        // another array with the same content, as a value read back from a store outside the JVM would be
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
    void testReplaceWithTtl() {
        repository.put("key1", "value1", null);

        boolean replaced = repository.replace("key1", "value1", "value2", Duration.ofMillis(500));

        assertThat(replaced).isTrue();
        assertThat(repository.get("key1")).isEqualTo("value2");

        await().atMost(5, TimeUnit.SECONDS)
                .untilAsserted(() -> assertThat(repository.get("key1")).isNull());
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
