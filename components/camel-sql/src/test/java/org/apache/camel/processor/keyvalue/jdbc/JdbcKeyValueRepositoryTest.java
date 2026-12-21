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
package org.apache.camel.processor.keyvalue.jdbc;

import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.temporal.ChronoUnit;
import java.util.Set;
import java.util.concurrent.TimeUnit;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.parallel.Isolated;
import org.springframework.jdbc.datasource.embedded.EmbeddedDatabase;
import org.springframework.jdbc.datasource.embedded.EmbeddedDatabaseBuilder;
import org.springframework.jdbc.datasource.embedded.EmbeddedDatabaseType;

import static org.awaitility.Awaitility.await;
import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

@Isolated
class JdbcKeyValueRepositoryTest {

    private JdbcKeyValueRepository repository;
    private EmbeddedDatabase dataSource;

    @BeforeEach
    void setUp() {
        dataSource = new EmbeddedDatabaseBuilder()
                .setType(EmbeddedDatabaseType.H2)
                .build();
        repository = new JdbcKeyValueRepository(dataSource);
        repository.init();
        repository.start();
    }

    @AfterEach
    void tearDown() {
        repository.stop();
        dataSource.shutdown();
    }

    @Test
    void testPutAndGet() {
        repository.put("key1", "value1", null);
        assertEquals("value1", repository.get("key1"));
    }

    @Test
    void testGetMissingKeyReturnsNull() {
        assertNull(repository.get("nonexistent"));
    }

    @Test
    void testPutOverwritesExistingValue() {
        repository.put("key1", "value1", null);
        repository.put("key1", "value2", null);
        assertEquals("value2", repository.get("key1"));
    }

    @Test
    void testPutReturnsOldValue() {
        repository.put("key1", "value1", null);
        Object old = repository.put("key1", "value2", null);
        assertEquals("value1", old);
    }

    @Test
    void testPutReturnsNullForNewKey() {
        Object old = repository.put("key1", "value1", null);
        assertNull(old);
    }

    @Test
    void testDelete() {
        repository.put("key1", "value1", null);
        Object deleted = repository.delete("key1");
        assertEquals("value1", deleted);
        assertNull(repository.get("key1"));
    }

    @Test
    void testDeleteMissingKeyReturnsNull() {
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
    void testKeysEmpty() {
        assertTrue(repository.keys().isEmpty());
    }

    @Test
    void testClear() {
        repository.put("key1", "value1", null);
        repository.put("key2", "value2", null);
        repository.clear();
        assertEquals(0, repository.size());
        assertNull(repository.get("key1"));
        assertNull(repository.get("key2"));
    }

    @Test
    void testSize() {
        assertEquals(0, repository.size());
        repository.put("key1", "value1", null);
        assertEquals(1, repository.size());
        repository.put("key2", "value2", null);
        assertEquals(2, repository.size());
        repository.delete("key1");
        assertEquals(1, repository.size());
    }

    @Test
    void testPutIfAbsentNewKey() {
        Object result = repository.putIfAbsent("key1", "value1", null);
        assertNull(result);
        assertEquals("value1", repository.get("key1"));
    }

    @Test
    void testPutIfAbsentExistingKey() {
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
    void testReplaceExpiredEntry() {
        storeExpired(repository, "key1", "value1");
        assertFalse(repository.replace("key1", "value1", "value2", Duration.ofHours(1)),
                "an expired entry must not be replaced");
        assertStoredExpired(repository, "key1", "value1");
        assertNull(repository.get("key1"));
    }

    @Test
    void testDeleteWithExpectedValueExpiredEntry() {
        storeExpired(repository, "key1", "value1");
        assertFalse(repository.delete("key1", "value1"), "an expired entry must not be deleted as a match");
        assertStoredExpired(repository, "key1", "value1");
        assertNull(repository.get("key1"));
    }

    @Test
    void testReplaceAndDeleteWithExpectedValueEntryWithTtl() {
        repository.put("key1", "value1", Duration.ofHours(1));
        assertTrue(repository.replace("key1", "value1", "value2", Duration.ofHours(1)));
        assertEquals("value2", repository.get("key1"));
        assertTrue(repository.delete("key1", "value2"));
        assertNull(repository.get("key1"));
    }

    @Test
    void testReplaceAndDeleteWithExpectedValueCustomTableName() {
        repository.stop();
        repository = new JdbcKeyValueRepository(dataSource);
        repository.setTableName("CUSTOM_KV_TABLE");
        repository.init();
        repository.start();

        storeExpired(repository, "expired", "value1");
        assertFalse(repository.replace("expired", "value1", "value2", null));
        assertFalse(repository.delete("expired", "value1"));
        assertStoredExpired(repository, "expired", "value1");

        repository.put("key1", "value1", Duration.ofHours(1));
        assertTrue(repository.replace("key1", "value1", "value2", null));
        assertEquals("value2", repository.get("key1"));
        assertTrue(repository.delete("key1", "value2"));
        assertNull(repository.get("key1"));
    }

    /**
     * Stores an entry that expired long ago, without going through the repository, which would not store it.
     */
    private static void storeExpired(JdbcKeyValueRepository repository, String key, String value) {
        repository.getJdbcTemplate().update(repository.getInsertString(), key, value.getBytes(StandardCharsets.UTF_8),
                "TEXT", 1L);
    }

    /**
     * Asserts that the row of the key is unchanged, read directly as {@link JdbcKeyValueRepository#get(String)} would
     * delete it.
     */
    private static void assertStoredExpired(JdbcKeyValueRepository repository, String key, String value) {
        Object[] row = repository.getJdbcTemplate().queryForObject(repository.getSelectString(),
                (rs, rowNum) -> new Object[] { rs.getBytes(1), rs.getLong(3) }, key);
        assertArrayEquals(value.getBytes(StandardCharsets.UTF_8), (byte[]) row[0], "the value must be unchanged");
        assertEquals(1L, row[1], "the expiry must be unchanged");
    }

    @Test
    void testTtlExpiration() {
        repository.put("key1", "value1", Duration.ofMillis(50));
        assertEquals("value1", repository.get("key1"));
        assertTrue(repository.contains("key1"));

        await().atMost(500, TimeUnit.MILLISECONDS)
                .untilAsserted(() -> {
                    assertNull(repository.get("key1"));
                    assertFalse(repository.contains("key1"));
                });
    }

    @Test
    void testTtlExpirationOnKeys() {
        repository.put("key1", "value1", Duration.ofMillis(50));
        repository.put("key2", "value2", null); // no expiration

        await().atMost(500, TimeUnit.MILLISECONDS)
                .untilAsserted(() -> {
                    Set<String> keys = repository.keys();
                    assertEquals(1, keys.size());
                    assertTrue(keys.contains("key2"));
                });
    }

    @Test
    void testTtlExpirationOnDelete() {
        repository.put("key1", "value1", Duration.ofMillis(50));

        await().atMost(500, TimeUnit.MILLISECONDS)
                .untilAsserted(() -> assertNull(repository.delete("key1")));
    }

    @Test
    void testPutIfAbsentWithExpiredEntry() {
        repository.put("key1", "value1", Duration.ofMillis(50));

        await().atMost(500, TimeUnit.MILLISECONDS)
                .untilAsserted(() -> {
                    Object result = repository.putIfAbsent("key1", "value2", null);
                    assertNull(result);
                    assertEquals("value2", repository.get("key1"));
                });
    }

    @Test
    void testNoTtlWithNull() {
        repository.put("key1", "value1", null);
        assertEquals("value1", repository.get("key1"));
        assertTrue(repository.contains("key1"));
    }

    @Test
    void testNoTtlWithZero() {
        repository.put("key1", "value1", Duration.ZERO);
        assertEquals("value1", repository.get("key1"));
        assertTrue(repository.contains("key1"));
    }

    @Test
    void testNoTtlWithNegative() {
        repository.put("key1", "value1", Duration.ofMillis(-1));
        assertEquals("value1", repository.get("key1"));
        assertTrue(repository.contains("key1"));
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

        // a SQL query reads the text as UTF-8, not as Java serialization (AC ED 00 05)
        assertArrayEquals(json.getBytes(StandardCharsets.UTF_8), storedValue("text"));
        assertEquals("TEXT", storedType("text"));
        assertArrayEquals(new byte[] { 0, (byte) 0xAC, (byte) 0xED }, storedValue("binary"));
        assertEquals("BINARY", storedType("binary"));
        assertEquals("NULL", storedType("null"));

        Object text = repository.get("text");
        assertInstanceOf(String.class, text);
        assertEquals(json, text);
        assertArrayEquals(new byte[] { 0, (byte) 0xAC, (byte) 0xED }, (byte[]) repository.get("binary"));
        assertNull(repository.get("null"));
        assertTrue(repository.contains("null"));
        assertNull(repository.putIfAbsent("null2", null, null));
        assertNull(repository.putIfAbsent("null2", "ignored", null));
        assertTrue(repository.contains("null2"));
        // putIfAbsent kept the stored null
        assertNull(repository.get("null2"));
    }

    @Test
    void testEntryOfAnOlderVersionFailsClearlyAndCanBeReplaced() {
        // a row whose VALUE_TYPE the repository did not write, such as after an incomplete upgrade from Camel 4.24
        repository.getJdbcTemplate().update(repository.getInsertString(), "old", new byte[] { (byte) 0xAC, (byte) 0xED },
                "?", 0L);

        IllegalStateException e = assertThrows(IllegalStateException.class, () -> repository.get("old"));
        assertTrue(e.getMessage().startsWith("The entry 'old' has no valid value type (?)"), e.getMessage());
        // the entry does not block the writes that replace it
        assertNull(repository.put("old", "new", null));
        assertEquals("new", repository.get("old"));
        repository.getJdbcTemplate().update("UPDATE CAMEL_KEYVALUE SET VALUE_TYPE = '?' WHERE ITEM_KEY = 'old'");
        assertNull(repository.delete("old"));
        assertFalse(repository.contains("old"));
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
    void testCompareAndSwapComparesTheBytesAndTheType() {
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

    private byte[] storedValue(String key) {
        return repository.getJdbcTemplate().queryForObject("SELECT ITEM_VALUE FROM CAMEL_KEYVALUE WHERE ITEM_KEY = ?",
                byte[].class, key);
    }

    private String storedType(String key) {
        return repository.getJdbcTemplate().queryForObject("SELECT VALUE_TYPE FROM CAMEL_KEYVALUE WHERE ITEM_KEY = ?",
                String.class, key);
    }

    @Test
    void testTableNameKeepsAStatementThatIsSet() {
        repository.stop();
        repository = new JdbcKeyValueRepository(dataSource);
        String select = JdbcKeyValueRepository.DEFAULT_SELECT_STRING.replace("CAMEL_KEYVALUE", "OTHER_KV_TABLE");
        repository.setSelectString(select);
        repository.setTableName("CUSTOM_KV_TABLE");
        repository.init();

        assertEquals(select, repository.getSelectString());
        assertEquals(JdbcKeyValueRepository.DEFAULT_CREATE_STRING.replace("CAMEL_KEYVALUE", "CUSTOM_KV_TABLE"),
                repository.getCreateString());
    }

    @Test
    void testAutoCreateTable() {
        repository.stop();
        repository = new JdbcKeyValueRepository(dataSource);
        repository.setTableName("CUSTOM_KV_TABLE");
        repository.init();
        repository.start();

        repository.put("key1", "value1", null);
        assertEquals("value1", repository.get("key1"));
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
