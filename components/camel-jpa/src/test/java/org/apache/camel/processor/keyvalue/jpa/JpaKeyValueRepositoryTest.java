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
package org.apache.camel.processor.keyvalue.jpa;

import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.temporal.ChronoUnit;
import java.util.Set;
import java.util.concurrent.TimeUnit;

import jakarta.persistence.EntityManager;
import jakarta.persistence.EntityManagerFactory;
import jakarta.persistence.Persistence;

import org.apache.camel.component.jpa.DefaultTransactionStrategy;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import static org.awaitility.Awaitility.await;
import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Tests for {@link JpaKeyValueRepository} using an embedded H2 database with OpenJPA.
 */
class JpaKeyValueRepositoryTest {

    private EntityManagerFactory entityManagerFactory;
    private JpaKeyValueRepository repository;

    @BeforeEach
    void setUp() throws Exception {
        entityManagerFactory = Persistence.createEntityManagerFactory("keyvalueDb");

        // Create the repository with a Spring-managed transaction strategy
        repository = new JpaKeyValueRepository(entityManagerFactory);
        repository.setTransactionStrategy(new DefaultTransactionStrategy(null, entityManagerFactory));
        repository.setJoinTransaction(false);
        repository.setSharedEntityManager(true);
        repository.init();
        repository.start();

        // start clean
        repository.clear();
    }

    @AfterEach
    void tearDown() throws Exception {
        if (repository != null) {
            repository.stop();
        }
        if (entityManagerFactory != null) {
            entityManagerFactory.close();
        }
    }

    @Test
    void testPutAndGet() {
        repository.put("key1", "value1", null);
        assertEquals("value1", repository.get("key1"));
    }

    @Test
    void testGetNonExistentKeyReturnsNull() {
        assertNull(repository.get("nonexistent"));
    }

    @Test
    void testDefaultTransactionStrategy() throws Exception {
        JpaKeyValueRepository repo = new JpaKeyValueRepository(entityManagerFactory);
        repo.init();
        assertInstanceOf(DefaultTransactionStrategy.class, repo.getTransactionStrategy());
    }

    @Test
    void testPutOverwritesExistingValue() {
        repository.put("key1", "value1", null);
        repository.put("key1", "value2", null);
        assertEquals("value2", repository.get("key1"));
    }

    @Test
    void testPutReturnsPreviousValue() {
        assertNull(repository.put("key1", "value1", null));
        assertEquals("value1", repository.put("key1", "value2", null));
    }

    @Test
    void testDelete() {
        repository.put("key1", "value1", null);
        Object deleted = repository.delete("key1");
        assertEquals("value1", deleted);
        assertNull(repository.get("key1"));
    }

    @Test
    void testDeleteNonExistentKeyReturnsNull() {
        assertNull(repository.delete("nonexistent"));
    }

    @Test
    void testContains() {
        repository.put("key1", "value1", null);
        assertTrue(repository.contains("key1"));
        assertFalse(repository.contains("nonexistent"));
    }

    @Test
    void testKeys() {
        repository.put("key1", "value1", null);
        repository.put("key2", "value2", null);
        repository.put("key3", "value3", null);

        Set<String> keys = repository.keys();
        assertEquals(3, keys.size());
        assertTrue(keys.contains("key1"));
        assertTrue(keys.contains("key2"));
        assertTrue(keys.contains("key3"));
    }

    @Test
    void testClear() {
        repository.put("key1", "value1", null);
        repository.put("key2", "value2", null);
        repository.clear();
        assertEquals(0, repository.size());
        assertNull(repository.get("key1"));
    }

    @Test
    void testSize() {
        assertEquals(0, repository.size());
        repository.put("key1", "value1", null);
        assertEquals(1, repository.size());
        repository.put("key2", "value2", null);
        assertEquals(2, repository.size());
    }

    @Test
    void testPutIfAbsentWhenKeyDoesNotExist() {
        Object result = repository.putIfAbsent("key1", "value1", null);
        assertNull(result);
        assertEquals("value1", repository.get("key1"));
    }

    @Test
    void testPutIfAbsentWhenKeyExists() {
        repository.put("key1", "value1", null);
        Object result = repository.putIfAbsent("key1", "value2", null);
        assertEquals("value1", result);
        assertEquals("value1", repository.get("key1"));
    }

    @Test
    void testReplaceMatchingOldValue() {
        repository.put("key1", "value1", null);
        boolean replaced = repository.replace("key1", "value1", "value2", null);
        assertTrue(replaced);
        assertEquals("value2", repository.get("key1"));
    }

    @Test
    void testReplaceNonMatchingOldValue() {
        repository.put("key1", "value1", null);
        boolean replaced = repository.replace("key1", "wrong", "value2", null);
        assertFalse(replaced);
        assertEquals("value1", repository.get("key1"));
    }

    @Test
    void testReplaceMissingKey() {
        boolean replaced = repository.replace("nonexistent", "value1", "value2", null);
        assertFalse(replaced);
    }

    @Test
    void testDeleteWithExpectedValueMatching() {
        repository.put("key1", "value1", null);
        boolean deleted = repository.delete("key1", "value1");
        assertTrue(deleted);
        assertNull(repository.get("key1"));
    }

    @Test
    void testDeleteWithExpectedValueNotMatching() {
        repository.put("key1", "value1", null);
        boolean deleted = repository.delete("key1", "wrong");
        assertFalse(deleted);
        assertEquals("value1", repository.get("key1"));
    }

    @Test
    void testDeleteWithExpectedValueMissingKey() {
        boolean deleted = repository.delete("nonexistent", "value1");
        assertFalse(deleted);
    }

    @Test
    void testTtlExpiration() {
        repository.put("key1", "value1", Duration.ofMillis(500));
        assertEquals("value1", repository.get("key1"));

        await().atMost(5, TimeUnit.SECONDS)
                .untilAsserted(() -> assertNull(repository.get("key1")));
    }

    @Test
    void testTtlExpirationDoesNotAffectNonExpiringEntries() {
        repository.put("key1", "value1", Duration.ofMillis(500));
        repository.put("key2", "value2", null);

        await().atMost(5, TimeUnit.SECONDS)
                .untilAsserted(() -> assertNull(repository.get("key1")));

        assertEquals("value2", repository.get("key2"));
    }

    @Test
    void testStoredNullIsAValue() {
        repository.put("null", null, null);

        // a stored null is kept by putIfAbsent, and matches an expected null, which a missing key does not
        assertNull(repository.putIfAbsent("null", "x", null));
        assertNull(repository.get("null"));
        assertTrue(repository.contains("null"));
        assertFalse(repository.replace("missing", null, "x", null));
        assertFalse(repository.contains("missing"));
        assertTrue(repository.replace("null", null, new byte[] { 1 }, Duration.ofMinutes(1)));
        assertArrayEquals(new byte[] { 1 }, (byte[]) repository.get("null"));
        repository.put("null2", null, null);
        assertTrue(repository.delete("null2", null));
        assertFalse(repository.contains("null2"));
    }

    @Test
    void testOverwriteChangesTheType() {
        repository.put("key", "text", null);

        assertEquals("text", repository.put("key", new byte[] { 1 }, null));
        assertArrayEquals(new byte[] { 1 }, (byte[]) repository.get("key"));
        assertArrayEquals(new byte[] { 1 }, (byte[]) repository.put("key", null, null));
        assertTrue(repository.contains("key"));
        assertNull(repository.put("key", "text", null));
        assertEquals("text", repository.get("key"));
    }

    @Test
    void testReplaceRejectsANewValueOfAnotherType() {
        repository.put("key", "value", null);

        assertThrows(IllegalArgumentException.class, () -> repository.replace("key", "value", 42, null));
        assertEquals("value", repository.get("key"));
    }

    @Test
    void testCompareAndSwapWithTtlComparesBytesByContent() {
        repository.put("binary", new byte[] { 1, 2 }, null);

        assertTrue(repository.replace("binary", new byte[] { 1, 2 }, new byte[] { 3 }, Duration.ofMinutes(1)));
        assertArrayEquals(new byte[] { 3 }, (byte[]) repository.get("binary"));
    }

    @Test
    void testValuesAreStoredAsTheyAreWithTheirType() {
        String json = "{\"id\":\"C-1\",\"name\":\"Zo\u00eb\"}";
        repository.put("text", json, null);
        repository.put("binary", new byte[] { 0, (byte) 0xAC, (byte) 0xED }, null);
        repository.put("null", null, null);

        // the table holds the text as UTF-8, not as Java serialization (AC ED 00 05)
        KeyValueEntry text = storedEntry("text");
        assertArrayEquals(json.getBytes(StandardCharsets.UTF_8), text.getItemValue());
        assertEquals("TEXT", text.getValueType());
        assertEquals("BINARY", storedEntry("binary").getValueType());
        assertEquals("NULL", storedEntry("null").getValueType());

        Object value = repository.get("text");
        assertInstanceOf(String.class, value);
        assertEquals(json, value);
        assertArrayEquals(new byte[] { 0, (byte) 0xAC, (byte) 0xED }, (byte[]) repository.get("binary"));
        assertNull(repository.get("null"));
        assertTrue(repository.contains("null"));
    }

    @Test
    void testOtherValueTypesAreRejected() {
        IllegalArgumentException e = assertThrows(IllegalArgumentException.class, () -> repository.put("integer", 42, null));
        assertEquals("The value must be a String or byte[], but was Integer", e.getMessage());
        assertThrows(IllegalArgumentException.class, () -> repository.putIfAbsent("boolean", Boolean.TRUE, null));

        assertFalse(repository.contains("integer"));
        assertFalse(repository.contains("boolean"));
    }

    @Test
    void testCompareAndSwapComparesBytesByContent() {
        repository.put("binary", new byte[] { 1, 2 }, null);
        repository.put("text", "a", null);

        assertTrue(repository.replace("binary", new byte[] { 1, 2 }, new byte[] { 3 }, null));
        assertArrayEquals(new byte[] { 3 }, (byte[]) repository.get("binary"));
        assertTrue(repository.delete("binary", new byte[] { 3 }));
        assertFalse(repository.contains("binary"));

        // the same bytes, but not the same type
        assertFalse(repository.replace("text", new byte[] { 'a' }, "b", null));
        assertFalse(repository.delete("text", new byte[] { 'a' }));
        assertEquals("a", repository.get("text"));
    }

    private KeyValueEntry storedEntry(String key) {
        EntityManager em = entityManagerFactory.createEntityManager();
        try {
            return em.find(KeyValueEntry.class, key);
        } finally {
            em.close();
        }
    }

    @Test
    void testConveniencePut() {
        repository.put("key1", "value1");
        assertEquals("value1", repository.get("key1"));
    }

    @Test
    void testConveniencePutIfAbsent() {
        assertNull(repository.putIfAbsent("key1", "value1"));
        assertEquals("value1", repository.putIfAbsent("key1", "value2"));
        assertEquals("value1", repository.get("key1"));
    }

    @Test
    void testNoTtlWithZero() {
        repository.put("key1", "value1", Duration.ZERO);

        assertEquals("value1", repository.get("key1"));
        assertEquals(Set.of("key1"), repository.keys());
    }

    @Test
    void testNoTtlWithNegative() {
        repository.put("key1", "value1", Duration.ofMillis(-1));

        assertEquals("value1", repository.get("key1"));
        assertEquals(Set.of("key1"), repository.keys());
    }

    @Test
    void testTtlTooLargeToAddToTheCurrentTimeDoesNotExpire() {
        // the current time plus this TTL is beyond Long.MAX_VALUE
        Duration huge = Duration.ofMillis(Long.MAX_VALUE);
        assertNull(repository.put("key1", "value1", huge));
        assertNull(repository.putIfAbsent("key2", "value2", huge));
        repository.put("key3", "value3", huge);
        assertTrue(repository.replace("key3", "value3", "value3b", huge));

        assertEquals("value1", repository.get("key1"));
        assertTrue(repository.contains("key1"));
        assertEquals("value2", repository.putIfAbsent("key2", "other", null));
        assertEquals("value3b", repository.get("key3"));
        assertEquals(Set.of("key1", "key2", "key3"), repository.keys());
        assertEquals(3, repository.size());
    }

    @Test
    void testTtlLongerThanLongMaxValueMillisDoesNotExpire() {
        // Duration.toMillis() overflows for this TTL
        repository.put("key1", "value1", ChronoUnit.FOREVER.getDuration());

        assertEquals("value1", repository.get("key1"));
        assertEquals(Set.of("key1"), repository.keys());
    }
}
