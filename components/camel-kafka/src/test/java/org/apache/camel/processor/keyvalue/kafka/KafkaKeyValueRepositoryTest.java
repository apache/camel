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
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.Properties;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;

import org.apache.camel.RuntimeCamelException;
import org.apache.camel.processor.idempotent.kafka.KafkaChangelog;
import org.apache.camel.support.cache.SimpleLRUCache;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.apache.kafka.clients.producer.MockProducer;
import org.apache.kafka.clients.producer.Producer;
import org.apache.kafka.clients.producer.ProducerRecord;
import org.apache.kafka.clients.producer.RecordMetadata;
import org.apache.kafka.common.Cluster;
import org.apache.kafka.common.Node;
import org.apache.kafka.common.PartitionInfo;
import org.apache.kafka.common.serialization.ByteArrayDeserializer;
import org.apache.kafka.common.serialization.ByteArraySerializer;
import org.apache.kafka.common.serialization.StringSerializer;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import static org.awaitility.Awaitility.await;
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
    void keysSkipsAnEntryThatHasExpired() {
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
    void putIfAbsentReplacesAnEntryThatHasExpired() {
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
    void putIfAbsentReturnsTheValueOfAnEntryThatHasNotExpired() {
        applyPut("key", "peer", 0);

        assertEquals("peer", repository.putIfAbsent("key", "mine", null));

        assertEquals("peer", repository.get("key"));
        assertEquals(0, producer.history().size());
    }

    @Test
    void putWithoutKeyIsSkippedAndTheNextRecordsAreApplied() {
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
    void deleteWithoutKeyIsSkippedAndTheNextRecordsAreApplied() {
        applyPut("key1", "a", 0);

        apply(null, new byte[] { 1 });
        applyPut("key2", "c", 0);

        assertEquals(Set.of("key1", "key2"), repository.keys());
    }

    @Test
    void clearWithoutKeyIsApplied() {
        // a clear record written by an older version, without a key, is still applied to its partition
        applyPut("key1", "a", 0);

        apply(0, 1L, null, new byte[] { 2 });

        assertEquals(0, repository.size());
    }

    @Test
    void clearWritesARecordWithAKeySoACompactedTopicAcceptsIt() {
        repository.put("key1", "a", null);
        producer.clear();

        repository.clear();

        // a compacted topic rejects a record without a key, so the clear record has a reserved key; it is the
        // latest record of that key in its partition, so compaction keeps it and a restart still clears the entries
        // before it. The MockProducer knows no partition of the topic here, so one clear record is written; a real
        // producer fetches the metadata of the topic, or throws
        assertEquals(0, repository.size());
        assertEquals(1, producer.history().size());
        assertEquals("camel-repository-clear", producer.history().get(0).key());
        assertArrayEquals(new byte[] { 2 }, producer.history().get(0).value());

        // and such a record clears the entries of its partition of the instance that reads it
        applyPut("key2", "b", 0);
        apply(0, 1L, producer.history().get(0).key(), producer.history().get(0).value());
        assertEquals(0, repository.size());
    }

    @Test
    void clearOfAnEmptyCacheStillWritesTheClearRecord() {
        // the keys of the other instances are not in this cache, so the clear must reach them anyway
        repository.clear();

        assertEquals(1, producer.history().size());
        assertEquals("camel-repository-clear", producer.history().get(0).key());
    }

    @Test
    void clearWritesAClearRecordToEveryPartition() throws Exception {
        MockProducer<String, byte[]> producer
                = new MockProducer<>(cluster(3), true, null, new StringSerializer(), new ByteArraySerializer());
        setField("changelog", changelog(producer));

        repository.clear();

        // Kafka orders records only within a partition, so every partition needs its own clear record
        assertEquals(3, producer.history().size());
        assertEquals(List.of(0, 1, 2), producer.history().stream().map(ProducerRecord::partition).toList());
        for (ProducerRecord<String, byte[]> record : producer.history()) {
            assertEquals("camel-repository-clear", record.key());
            assertArrayEquals(new byte[] { 2 }, record.value());
        }
    }

    @Test
    void clearTriesEveryPartitionAndDoesNotRestoreTheEntriesWhenOneWasCleared() throws Exception {
        MockProducer<String, byte[]> failingProducer = failingProducer(1);
        setField("changelog", changelog(failingProducer));
        repository.put("key1", "a", null);
        failingProducer.clear();

        assertThrows(RuntimeCamelException.class, repository::clear);

        // the partitions after the failing one are still cleared, and the entries are not restored: a clear record
        // that was written has cleared its partition on the other instances and on a restart
        assertEquals(List.of(0, 2), failingProducer.history().stream().map(ProducerRecord::partition).toList());
        assertEquals(0, repository.size());
    }

    @Test
    void clearRestoresTheEntriesWhenNoClearRecordCouldBeWritten() throws Exception {
        MockProducer<String, byte[]> failingProducer = failingProducer(0, 1, 2);
        setField("changelog", changelog(failingProducer));
        repository.put("key1", "a", null);
        failingProducer.clear();

        assertThrows(RuntimeCamelException.class, repository::clear);

        assertTrue(failingProducer.history().isEmpty());
        assertEquals("a", repository.get("key1"));
    }

    @Test
    void clearRestoresTheEntriesWhenThePartitionsCannotBeRead() throws Exception {
        MockProducer<String, byte[]> failingProducer
                = new MockProducer<>(true, null, new StringSerializer(), new ByteArraySerializer()) {
                    @Override
                    public List<PartitionInfo> partitionsFor(String topic) {
                        throw new RuntimeCamelException("Simulated partitions failure");
                    }
                };
        setField("changelog", changelog(failingProducer));
        repository.put("key1", "a", null);
        failingProducer.clear();

        RuntimeCamelException e = assertThrows(RuntimeCamelException.class, repository::clear);

        // no clear record was written, so the entries are restored, as when every send fails
        assertEquals("Simulated partitions failure", e.getMessage());
        assertTrue(failingProducer.history().isEmpty());
        assertEquals("a", repository.get("key1"));
    }

    @Test
    void clearSendsToEveryPartitionBeforeWaitingForAnyOfThem() throws Exception {
        // a producer that completes no send until the test completes it: with one synchronous send after the other,
        // only the record of the first partition would be sent while clear() waits for it
        MockProducer<String, byte[]> slowProducer
                = new MockProducer<>(cluster(3), false, null, new StringSerializer(), new ByteArraySerializer());
        setField("changelog", changelog(slowProducer));
        AtomicReference<Exception> failure = new AtomicReference<>();
        Thread clearer = new Thread(() -> {
            try {
                repository.clear();
            } catch (Exception e) {
                failure.set(e);
            }
        });
        clearer.setDaemon(true);
        clearer.start();

        await().atMost(20, TimeUnit.SECONDS).until(() -> slowProducer.history().size() == 3);
        assertEquals(List.of(0, 1, 2), slowProducer.history().stream().map(ProducerRecord::partition).toList());

        slowProducer.completeNext();
        slowProducer.completeNext();
        slowProducer.completeNext();
        clearer.join(20000);

        assertFalse(clearer.isAlive());
        assertNull(failure.get());
        assertEquals(0, repository.size());
    }

    private MockProducer<String, byte[]> failingProducer(Integer... failingPartitions) {
        List<Integer> failing = List.of(failingPartitions);
        MockProducer<String, byte[]> failingProducer
                = new MockProducer<>(cluster(3), true, null, new StringSerializer(), new ByteArraySerializer()) {
                    @Override
                    public Future<RecordMetadata> send(ProducerRecord<String, byte[]> record) {
                        if (record.partition() != null && failing.contains(record.partition())) {
                            throw new RuntimeCamelException("Simulated send failure");
                        }
                        return super.send(record);
                    }
                };
        return failingProducer;
    }

    @Test
    void multiPartitionClearReplayedOnRestart() throws Exception {
        // the topic of a clear on a topic with two partitions, read back in an order that mixes the partitions:
        // old0 and old1 were put before the clear, new0 and new1 after it. The clear record of partition 0 is read
        // after new1, and the one of partition 1 after old1
        replayClear(repository);
        // the entries before the clear do not come back, and the entries after it are not removed by the clear
        // record of the other partition
        assertEquals(Set.of("new0", "new1"), repository.keys());
        assertEquals("b", repository.get("new1"));

        // a second restart reads the same topic again, with the same result
        KafkaKeyValueRepository restarted = new KafkaKeyValueRepository("test-topic", "localhost:9092");
        Field cache = KafkaKeyValueRepository.class.getDeclaredField("cache");
        cache.setAccessible(true);
        cache.set(restarted, new SimpleLRUCache<>(16, 16, v -> {
        }));
        replayClear(restarted);
        assertEquals(Set.of("new0", "new1"), restarted.keys());
    }

    private void replayClear(KafkaKeyValueRepository target) {
        applyPut(target, 0, 0L, "old0", "a");
        applyPut(target, 1, 0L, "old1", "a");
        apply(target, 1, 1L, "camel-repository-clear", new byte[] { 2 });
        applyPut(target, 1, 2L, "new1", "b");
        apply(target, 0, 1L, "camel-repository-clear", new byte[] { 2 });
        applyPut(target, 0, 2L, "new0", "b");
    }

    @Test
    void putWrittenBeforeTheClearOfItsPartitionIsSkippedWhenReadAfterIt() {
        apply(0, 5L, "camel-repository-clear", new byte[] { 2 });

        // a put of partition 0 written before the clear, read after it, and a put of the other partition
        applyPut(0, 3L, "old0", "a");
        applyPut(1, 3L, "new1", "b");

        assertEquals(Set.of("new1"), repository.keys());
    }

    @Test
    void clearRecordReadBackDoesNotRemoveAnEntryPutAfterTheClear() throws Exception {
        MockProducer<String, byte[]> producer
                = new MockProducer<>(cluster(2), true, null, new StringSerializer(), new ByteArraySerializer());
        setField("changelog", changelog(producer));
        repository.put("old", "a", null); // partition 0, offset 0
        repository.clear(); // partition 0, offset 1 and partition 1, offset 0
        repository.put("new", "b", null); // partition 0, offset 2

        // the poller reads the clear records back after the put of the new entry
        apply(0, 1L, "camel-repository-clear", new byte[] { 2 });
        apply(1, 0L, "camel-repository-clear", new byte[] { 2 });

        assertEquals(Set.of("new"), repository.keys());
        assertEquals("b", repository.get("new"));
    }

    @Test
    void theReservedClearKeyCannotBeUsedAsAKey() {
        // a put of the reserved key after a clear would replace the clear record in a compacted topic, so the
        // entries before the clear would come back on a restart
        assertThrows(IllegalArgumentException.class, () -> repository.put("camel-repository-clear", "a", null));
        assertThrows(IllegalArgumentException.class,
                () -> repository.putIfAbsent("camel-repository-clear", "a", null));
        assertThrows(IllegalArgumentException.class, () -> repository.delete("camel-repository-clear"));
        assertTrue(producer.history().isEmpty());

        // nor is a put or delete record of that key, written by an older version or another application, applied
        applyPut("camel-repository-clear", "a", 0);
        apply("camel-repository-clear", new byte[] { 1 });
        assertEquals(0, repository.size());
        assertFalse(repository.contains("camel-repository-clear"));
    }

    @Test
    void putRecordKeepsTheValueAsItIsAfterItsTypeAndExpiry() {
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
    void putRecordsAreReadBackWithTheTypeOfTheirValue() {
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
    void putSerializedByAnOlderVersionRemovesTheKey() {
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
    void truncatedPutIsSkipped() {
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

    private void applyPut(int partition, long offset, String key, Object value) {
        applyPut(repository, partition, offset, key, value);
    }

    private void applyPut(KafkaKeyValueRepository target, int partition, long offset, String key, Object value) {
        apply(target, partition, offset, key, putPayload(value, 0));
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
        apply(repository, 0, 0L, key, payload);
    }

    private void apply(int partition, long offset, String key, byte[] payload) {
        apply(repository, partition, offset, key, payload);
    }

    private void apply(KafkaKeyValueRepository target, int partition, long offset, String key, byte[] payload) {
        try {
            Method addToCache = KafkaKeyValueRepository.class.getDeclaredMethod("addToCache", ConsumerRecord.class);
            addToCache.setAccessible(true);
            addToCache.invoke(target, new ConsumerRecord<>("test-topic", partition, offset, key, payload));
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

    /** A cluster whose test-topic has the given number of partitions, for a MockProducer that knows them. */
    private static Cluster cluster(int partitions) {
        Node node = new Node(0, "localhost", 9092);
        List<PartitionInfo> infos = new ArrayList<>();
        for (int i = 0; i < partitions; i++) {
            infos.add(new PartitionInfo("test-topic", i, node, new Node[] { node }, new Node[] { node }));
        }
        return new Cluster("test-cluster", List.of(node), infos, Set.of(), Set.of());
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
