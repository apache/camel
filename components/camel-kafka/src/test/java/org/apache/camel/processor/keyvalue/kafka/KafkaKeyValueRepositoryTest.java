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
package org.apache.camel.processor.keyvalue.kafka;

import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.Map;
import java.util.Properties;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

import org.apache.camel.processor.idempotent.kafka.KafkaChangelog;
import org.apache.camel.support.cache.SimpleLRUCache;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.apache.kafka.clients.producer.MockProducer;
import org.apache.kafka.clients.producer.Producer;
import org.apache.kafka.common.serialization.ByteArrayDeserializer;
import org.apache.kafka.common.serialization.ByteArraySerializer;
import org.apache.kafka.common.serialization.StringSerializer;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Unit tests of {@link KafkaKeyValueRepository} (expiry, and the records of the topic it cannot apply), without a Kafka
 * broker: the changelog sends to a {@link MockProducer}, and the records of the topic are applied by calling the
 * repository's poller callback.
 */
public class KafkaKeyValueRepositoryTest {

    // an expiry time long past: the entry has expired when it is applied, as for a record replayed on startup
    private static final long EXPIRED = 1L;

    private MockProducer<String, byte[]> producer;
    private KafkaKeyValueRepository repository;

    @BeforeEach
    void setUp() throws Exception {
        producer = new MockProducer<>(true, null, new StringSerializer(), new ByteArraySerializer());
        repository = new KafkaKeyValueRepository("test-topic", "localhost:9092");
        // the cache that LRUCacheFactory creates by default
        setField("cache", new SimpleLRUCache<>(16, 16, v -> {
        }));
        setField("changelog", changelog(producer));
    }

    @Test
    void keysSkipsAnEntryThatHasExpired() throws Exception {
        repository.put("live", "a", null);
        applyPut("expired", "b", EXPIRED);

        assertEquals(Set.of("live"), repository.keys());
        assertNull(repository.get("expired"));
    }

    @Test
    void sizeCountsOnlyTheEntriesThatHaveNotExpired() throws Exception {
        repository.put("live", "a", null);
        applyPut("expired", "b", EXPIRED);

        assertEquals(1, repository.size());
        assertFalse(cache().containsKey("expired"), "The expired entry was not evicted");
    }

    @Test
    void putIfAbsentReplacesAnEntryThatHasExpired() throws Exception {
        applyPut("key", "old", EXPIRED);

        assertNull(repository.putIfAbsent("key", "new", null));

        assertEquals("new", repository.get("key"));
        assertEquals(1, producer.history().size());
        assertEquals("key", producer.history().get(0).key());
    }

    @Test
    void putIfAbsentStoresAndSendsTheValueWhenTheEntryFoundMeanwhileHasExpired() throws Exception {
        // the poller applies an expired record of the key after putIfAbsent found the key absent, and before it stores
        // its own entry (the poller can lag behind by more than the time to live of the record)
        setField("cache", new ConcurrentHashMap<String, Object>() {
            private boolean applied;

            @Override
            public Object putIfAbsent(String key, Object value) {
                if (!applied) {
                    applied = true;
                    applyPut(key, "peer", EXPIRED);
                }
                return super.putIfAbsent(key, value);
            }
        });

        // null means that the value was stored
        assertNull(repository.putIfAbsent("key", "mine", null));

        assertEquals("mine", repository.get("key"));
        assertEquals(1, producer.history().size(), "The value was not sent to the topic");
    }

    @Test
    void putIfAbsentReturnsTheValueStoredMeanwhileInsteadOfAnExpiredEntry() throws Exception {
        applyPut("key", "old", EXPIRED);
        // the poller applies a live record of the key after putIfAbsent found the expired entry, and before it replaces
        // that entry
        setField("cache", new ConcurrentHashMap<String, Object>(cache()) {
            private boolean applied;

            @Override
            public boolean replace(String key, Object oldValue, Object newValue) {
                if (!applied) {
                    applied = true;
                    applyPut(key, "peer", 0);
                }
                return super.replace(key, oldValue, newValue);
            }
        });

        assertEquals("peer", repository.putIfAbsent("key", "mine", null));

        assertEquals("peer", repository.get("key"));
        assertEquals(0, producer.history().size());
    }

    @Test
    void putIfAbsentReturnsTheValueOfAnEntryThatHasNotExpired() throws Exception {
        applyPut("key", "peer", 0);

        assertEquals("peer", repository.putIfAbsent("key", "mine", null));

        assertEquals("peer", repository.get("key"));
        assertEquals(0, producer.history().size());
    }

    @Test
    void putWithoutKeyIsSkippedAndTheNextRecordsAreApplied() throws Exception {
        applyPut("key1", "a", 0);

        // the repository never writes such a record, another application or a tool can: before, the
        // NullPointerException of the cache failed the start, or the rest of the poll
        apply(null, putPayload("b", 0));
        applyPut("key2", "c", 0);

        assertEquals("a", repository.get("key1"));
        assertEquals("c", repository.get("key2"));
        assertEquals(Set.of("key1", "key2"), repository.keys());
    }

    @Test
    void deleteWithoutKeyIsSkippedAndTheNextRecordsAreApplied() throws Exception {
        applyPut("key1", "a", 0);

        apply(null, new byte[] { 1 });
        applyPut("key2", "c", 0);

        assertEquals(Set.of("key1", "key2"), repository.keys());
    }

    @Test
    void clearWithoutKeyIsApplied() throws Exception {
        // control: the repository writes a clear without a key
        applyPut("key1", "a", 0);

        apply(null, new byte[] { 2 });

        assertEquals(0, repository.size());
    }

    @Test
    void putRecordKeepsTheValueAsItIsAfterItsTypeAndExpiry() throws Exception {
        repository.put("text", "{\"name\":\"Zo\u00eb\"}", null);
        repository.put("binary", new byte[] { (byte) 0xAC, (byte) 0xED }, null);
        repository.put("null", null, null);

        // [action: the type of the value][8 bytes expiresAt][the value]: the text is readable by another consumer of
        // the topic, never Java serialization
        assertArrayEquals(record(3, "{\"name\":\"Zo\u00eb\"}".getBytes(StandardCharsets.UTF_8)),
                producer.history().get(0).value());
        assertArrayEquals(record(4, new byte[] { (byte) 0xAC, (byte) 0xED }), producer.history().get(1).value());
        assertArrayEquals(record(5, new byte[0]), producer.history().get(2).value());
    }

    @Test
    void putRecordsAreReadBackWithTheTypeOfTheirValue() throws Exception {
        applyPut("text", "hello", 0);
        applyPut("binary", new byte[] { 'h', 'i' }, 0);
        applyPut("null", null, 0);

        assertEquals("hello", repository.get("text"));
        assertArrayEquals(new byte[] { 'h', 'i' }, (byte[]) repository.get("binary"));
        assertNull(repository.get("null"));
        assertTrue(repository.contains("null"));
    }

    @Test
    void putOfAnotherTypeIsRejectedAndNotSent() {
        IllegalArgumentException e = assertThrows(IllegalArgumentException.class, () -> repository.put("key1", 42, null));

        assertEquals("The value must be a String or byte[], but was Integer", e.getMessage());
        assertFalse(repository.contains("key1"));
        assertTrue(producer.history().isEmpty());
    }

    @Test
    void putSerializedByAnOlderVersionRemovesTheKey() throws Exception {
        applyPut("key1", "old", 0);

        // a put of Camel 4.23 or 4.24: action 0, then a Java-serialized value. It is the value of the key now, which
        // cannot be read: the key is absent, instead of keeping the value it replaced
        apply("key1", record(0, new byte[] { (byte) 0xAC, (byte) 0xED, 0, 5 }));
        applyPut("key2", "b", 0);

        assertNull(repository.get("key1"));
        assertFalse(repository.contains("key1"));
        assertEquals("b", repository.get("key2"));
    }

    @Test
    void truncatedPutIsSkipped() throws Exception {
        applyPut("key1", "old", 0);

        // shorter than the action and the expiry time
        apply("key1", Arrays.copyOf(putPayload("ignored", 0), 5));
        applyPut("key2", "b", 0);

        assertEquals("old", repository.get("key1"));
        assertEquals("b", repository.get("key2"));
    }

    private static byte[] record(int action, byte[] value) {
        return ByteBuffer.allocate(9 + value.length).put((byte) action).putLong(0).put(value).array();
    }

    /**
     * Applies a put record of the topic to the cache, as the poller does.
     */
    private void applyPut(String key, Object value, long expiresAt) {
        apply(key, putPayload(value, expiresAt));
    }

    private byte[] putPayload(Object value, long expiresAt) {
        try {
            Method serialize = KafkaKeyValueRepository.class.getDeclaredMethod("serializePutAction", Object.class, long.class);
            serialize.setAccessible(true);
            return (byte[]) serialize.invoke(repository, value, expiresAt);
        } catch (ReflectiveOperationException e) {
            throw new IllegalStateException(e);
        }
    }

    /**
     * Applies a record of the topic to the cache, as the poller does.
     */
    private void apply(String key, byte[] payload) {
        try {
            Method addToCache = KafkaKeyValueRepository.class.getDeclaredMethod("addToCache", ConsumerRecord.class);
            addToCache.setAccessible(true);
            addToCache.invoke(repository, new ConsumerRecord<>("test-topic", 0, 0L, key, payload));
        } catch (ReflectiveOperationException e) {
            throw new IllegalStateException(e);
        }
    }

    @SuppressWarnings("unchecked")
    private Map<String, Object> cache() throws Exception {
        Field field = KafkaKeyValueRepository.class.getDeclaredField("cache");
        field.setAccessible(true);
        return (Map<String, Object>) field.get(repository);
    }

    private static KafkaChangelog<byte[]> changelog(Producer<String, byte[]> producer) throws Exception {
        KafkaChangelog<byte[]> changelog = new KafkaChangelog<>(
                "KafkaKeyValueRepository", "test-topic", new Properties(), new Properties(), ByteArrayDeserializer.class,
                ByteArraySerializer.class, 100, true, record -> {
                });
        Method setProducer = KafkaChangelog.class.getDeclaredMethod("setProducer", Producer.class);
        setProducer.setAccessible(true);
        setProducer.invoke(changelog, producer);
        return changelog;
    }

    private void setField(String name, Object value) throws Exception {
        Field field = KafkaKeyValueRepository.class.getDeclaredField(name);
        field.setAccessible(true);
        field.set(repository, value);
    }
}
