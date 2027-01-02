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
package org.apache.camel.processor.idempotent.kafka;

import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Properties;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;

import org.apache.camel.RuntimeCamelException;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.apache.kafka.clients.producer.MockProducer;
import org.apache.kafka.clients.producer.ProducerRecord;
import org.apache.kafka.clients.producer.RecordMetadata;
import org.apache.kafka.common.Cluster;
import org.apache.kafka.common.Node;
import org.apache.kafka.common.PartitionInfo;
import org.apache.kafka.common.serialization.StringDeserializer;
import org.apache.kafka.common.serialization.StringSerializer;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import static org.awaitility.Awaitility.await;
import static org.junit.jupiter.api.Assertions.*;

/**
 * Unit tests for {@link KafkaIdempotentRepository} cache logic, without requiring a Kafka broker.
 */
public class KafkaIdempotentRepositoryTest {

    private Map<String, Object> cache;
    private MockProducer<String, String> mockProducer;
    private KafkaIdempotentRepository repository;

    @BeforeEach
    void setUp() throws Exception {
        cache = new ConcurrentHashMap<>();
        mockProducer = new MockProducer<>(true, null, new StringSerializer(), new StringSerializer());

        repository = new KafkaIdempotentRepository();
        repository.setTopic("test-topic");

        setField(repository, "cache", cache);
        setField(repository, "changelog", changelog(mockProducer));
    }

    @Test
    void testAddReturnsTrueForNewKey() {
        assertTrue(repository.add("key1"));
        assertTrue(cache.containsKey("key1"));
    }

    @Test
    void testAddReturnsFalseForDuplicateKey() {
        assertTrue(repository.add("key1"));
        assertFalse(repository.add("key1"));
    }

    @Test
    void testAddBroadcastsToKafka() {
        repository.add("key1");

        assertEquals(1, mockProducer.history().size());
        ProducerRecord<String, String> record = mockProducer.history().get(0);
        assertEquals("test-topic", record.topic());
        assertEquals("key1", record.key());
        assertEquals("add", record.value());
    }

    @Test
    void testAddRollsBackCacheOnBroadcastFailure() throws Exception {
        MockProducer<String, String> failingProducer
                = new MockProducer<>(false, null, new StringSerializer(), new StringSerializer());
        setField(repository, "changelog", changelog(failingProducer));

        Thread sender = new Thread(() -> {
            try {
                repository.add("key1");
            } catch (RuntimeCamelException e) {
                // expected
            }
        });
        sender.start();

        await().atMost(5, TimeUnit.SECONDS)
                .until(() -> sender.getState() == Thread.State.WAITING
                        || sender.getState() == Thread.State.TIMED_WAITING);
        failingProducer.errorNext(new RuntimeException("Simulated send failure"));
        sender.join(5000);

        assertFalse(cache.containsKey("key1"));
    }

    @Test
    void testAddRollbackKeepsTheKeyAddedByAPeer() throws Exception {
        MockProducer<String, String> failingProducer
                = new MockProducer<>(false, null, new StringSerializer(), new StringSerializer());
        setField(repository, "changelog", changelog(failingProducer));

        AtomicReference<Exception> failure = new AtomicReference<>();
        Thread sender = new Thread(() -> {
            try {
                repository.add("key1");
            } catch (RuntimeCamelException e) {
                failure.set(e);
            }
        });
        sender.start();

        // the add record is sent and add() waits for the result
        await().atMost(5, TimeUnit.SECONDS).until(() -> failingProducer.history().size() == 1);

        // meanwhile the poller applies the add of the same key by a peer
        Method addToCache = KafkaIdempotentRepository.class.getDeclaredMethod("addToCache", ConsumerRecord.class);
        addToCache.setAccessible(true);
        addToCache.invoke(repository, new ConsumerRecord<>("test-topic", 0, 0L, "key1", "add"));

        failingProducer.errorNext(new RuntimeException("Simulated send failure"));
        sender.join(5000);

        assertFalse(sender.isAlive());
        assertNotNull(failure.get());
        // the rollback only undoes the add of this call, the key of the peer stays
        assertTrue(cache.containsKey("key1"));
        assertFalse(repository.add("key1"));
    }

    @Test
    void testContainsReflectsCacheState() {
        assertFalse(repository.contains("key1"));
        cache.put("key1", "key1");
        assertTrue(repository.contains("key1"));
    }

    @Test
    void testClearEmptiesLocalCache() {
        repository.add("key1");
        repository.add("key2");
        assertEquals(2, cache.size());

        repository.clear();
        assertTrue(cache.isEmpty());
    }

    @Test
    void testClearBroadcastsToKafka() {
        repository.clear();

        // a compacted topic rejects a record without a key, so the clear record has a reserved key; it is the
        // latest record of that key in its partition, so compaction keeps it and a restart still clears the ids
        // before it. The MockProducer knows no partition of the topic here, so one clear record is written; a real
        // producer fetches the metadata of the topic, or throws
        assertEquals(1, mockProducer.history().size());
        ProducerRecord<String, String> record = mockProducer.history().get(0);
        assertEquals("camel-repository-clear", record.key());
        assertEquals("clear", record.value());
    }

    @Test
    void testClearWritesAClearRecordToEveryPartition() throws Exception {
        MockProducer<String, String> producer
                = new MockProducer<>(cluster(3), true, null, new StringSerializer(), new StringSerializer());
        setField(repository, "changelog", changelog(producer));

        repository.clear();

        // Kafka orders records only within a partition, so every partition needs its own clear record
        assertEquals(3, producer.history().size());
        assertEquals(List.of(0, 1, 2), producer.history().stream().map(ProducerRecord::partition).toList());
        for (ProducerRecord<String, String> record : producer.history()) {
            assertEquals("camel-repository-clear", record.key());
            assertEquals("clear", record.value());
        }
    }

    @Test
    void testClearTriesEveryPartitionWhenOneFails() throws Exception {
        repository.add("key1");
        MockProducer<String, String> failingProducer = failingProducer(1);
        setField(repository, "changelog", changelog(failingProducer));

        assertThrows(RuntimeCamelException.class, repository::clear);

        // the partitions after the failing one are still cleared, and the ids are not restored: a clear record
        // that was written has cleared its partition on the other instances and on a restart
        assertEquals(List.of(0, 2), failingProducer.history().stream().map(ProducerRecord::partition).toList());
        assertTrue(cache.isEmpty());
    }

    @Test
    void testClearRestoresTheIdsWhenNoClearRecordCouldBeWritten() throws Exception {
        repository.add("key1");
        MockProducer<String, String> failingProducer = failingProducer(0, 1, 2);
        setField(repository, "changelog", changelog(failingProducer));

        assertThrows(RuntimeCamelException.class, repository::clear);

        assertTrue(failingProducer.history().isEmpty());
        assertTrue(cache.containsKey("key1"));
    }

    @Test
    void testClearRestoresTheIdsWhenThePartitionsCannotBeRead() throws Exception {
        repository.add("key1");
        MockProducer<String, String> failingProducer
                = new MockProducer<>(true, null, new StringSerializer(), new StringSerializer()) {
                    @Override
                    public List<PartitionInfo> partitionsFor(String topic) {
                        throw new RuntimeCamelException("Simulated partitions failure");
                    }
                };
        setField(repository, "changelog", changelog(failingProducer));

        RuntimeCamelException e = assertThrows(RuntimeCamelException.class, repository::clear);

        // no clear record was written, so the ids are restored, as when every send fails
        assertEquals("Simulated partitions failure", e.getMessage());
        assertTrue(failingProducer.history().isEmpty());
        assertTrue(cache.containsKey("key1"));
    }

    private MockProducer<String, String> failingProducer(Integer... failingPartitions) {
        List<Integer> failing = List.of(failingPartitions);
        return new MockProducer<>(cluster(3), true, null, new StringSerializer(), new StringSerializer()) {
            @Override
            public Future<RecordMetadata> send(ProducerRecord<String, String> record) {
                if (record.partition() != null && failing.contains(record.partition())) {
                    throw new RuntimeCamelException("Simulated send failure");
                }
                return super.send(record);
            }
        };
    }

    @Test
    void testClearRecordWithTheReservedKeyIsApplied() throws Exception {
        addToCache(new ConsumerRecord<>("test-topic", 0, 0L, "key1", "add"));

        addToCache(new ConsumerRecord<>("test-topic", 0, 1L, "camel-repository-clear", "clear"));

        assertTrue(cache.isEmpty());
    }

    @Test
    void testMultiPartitionClearReplayedOnRestart() throws Exception {
        // the topic of a clear on a topic with two partitions, read back in an order that mixes the partitions:
        // old0 and old1 were added before the clear, new0 and new1 after it. The clear record of partition 0 is
        // read after new1, and the one of partition 1 after old1
        List<ConsumerRecord<String, String>> topic = List.of(
                new ConsumerRecord<>("test-topic", 0, 0L, "old0", "add"),
                new ConsumerRecord<>("test-topic", 1, 0L, "old1", "add"),
                new ConsumerRecord<>("test-topic", 1, 1L, "camel-repository-clear", "clear"),
                new ConsumerRecord<>("test-topic", 1, 2L, "new1", "add"),
                new ConsumerRecord<>("test-topic", 0, 1L, "camel-repository-clear", "clear"),
                new ConsumerRecord<>("test-topic", 0, 2L, "new0", "add"));

        for (ConsumerRecord<String, String> record : topic) {
            addToCache(record);
        }
        // the ids before the clear do not come back, and the ids after it are not removed by the clear record of
        // the other partition
        assertEquals(Set.of("new0", "new1"), cache.keySet());

        // a second restart reads the same topic again, with the same result
        KafkaIdempotentRepository restarted = new KafkaIdempotentRepository();
        restarted.setTopic("test-topic");
        Map<String, Object> restartedCache = new ConcurrentHashMap<>();
        setField(restarted, "cache", restartedCache);
        setField(restarted, "changelog", changelog(mockProducer));
        for (ConsumerRecord<String, String> record : topic) {
            addToCache(restarted, record);
        }
        assertEquals(Set.of("new0", "new1"), restartedCache.keySet());
    }

    @Test
    void testAddWrittenBeforeTheClearOfItsPartitionIsSkippedWhenReadAfterIt() throws Exception {
        addToCache(new ConsumerRecord<>("test-topic", 0, 5L, "camel-repository-clear", "clear"));

        // an add of partition 0 written before the clear, read after it, and an add of the other partition
        addToCache(new ConsumerRecord<>("test-topic", 0, 3L, "old0", "add"));
        addToCache(new ConsumerRecord<>("test-topic", 1, 3L, "new1", "add"));

        assertEquals(Set.of("new1"), cache.keySet());
    }

    @Test
    void testClearRecordReadBackDoesNotRemoveAnIdAddedAfterTheClear() throws Exception {
        MockProducer<String, String> producer
                = new MockProducer<>(cluster(2), true, null, new StringSerializer(), new StringSerializer());
        setField(repository, "changelog", changelog(producer));
        repository.add("old"); // partition 0, offset 0
        repository.clear(); // partition 0, offset 1 and partition 1, offset 0
        repository.add("new"); // partition 0, offset 2

        // the poller reads the clear records back after the add of the new id
        try {
            addToCache(new ConsumerRecord<>("test-topic", 0, 1L, "camel-repository-clear", "clear"));
            addToCache(new ConsumerRecord<>("test-topic", 1, 0L, "camel-repository-clear", "clear"));
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }

        assertEquals(Set.of("new"), cache.keySet());
    }

    @Test
    void testTheReservedClearKeyCannotBeUsedAsAMessageId() throws Exception {
        // an add of the reserved key after a clear would replace the clear record in a compacted topic, so the
        // ids before the clear would come back on a restart
        assertThrows(IllegalArgumentException.class, () -> repository.add("camel-repository-clear"));
        assertThrows(IllegalArgumentException.class, () -> repository.remove("camel-repository-clear"));
        assertTrue(mockProducer.history().isEmpty());

        // nor is an add or remove record of that key, written by an older version or another application, applied
        addToCache(new ConsumerRecord<>("test-topic", 0, 0L, "camel-repository-clear", "add"));
        addToCache(new ConsumerRecord<>("test-topic", 0, 1L, "camel-repository-clear", "remove"));
        assertFalse(cache.containsKey("camel-repository-clear"));
    }

    @Test
    void testRemoveDeletesFromCache() {
        repository.add("key1");
        assertTrue(repository.contains("key1"));

        repository.remove("key1");
        assertFalse(repository.contains("key1"));
    }

    @Test
    void testRemoveThenAddSucceeds() {
        repository.add("key1");
        repository.remove("key1");
        assertTrue(repository.add("key1"));
    }

    @Test
    void testTombstoneIsSkippedAndTheNextRecordsAreApplied() throws Exception {
        cache.put("key1", "key1");

        // a tombstone (an operator or a tool can write one) in the topic: skipped, not applied as a remove
        addToCache(new ConsumerRecord<>("test-topic", 0, 0L, "key1", null));
        addToCache(new ConsumerRecord<>("test-topic", 0, 1L, "key2", "add"));

        assertTrue(cache.containsKey("key1"));
        assertTrue(cache.containsKey("key2"));
    }

    @Test
    void testAddOrRemoveWithoutKeyIsSkipped() throws Exception {
        cache.put("key1", "key1");

        addToCache(new ConsumerRecord<>("test-topic", 0, 0L, null, "add"));
        addToCache(new ConsumerRecord<>("test-topic", 0, 1L, null, "remove"));
        addToCache(new ConsumerRecord<>("test-topic", 0, 2L, "key2", "add"));

        assertEquals(Set.of("key1", "key2"), cache.keySet());
    }

    @Test
    void testClearWithoutKeyIsApplied() throws Exception {
        // a clear record written by an older version, without a key, is still applied to its partition
        addToCache(new ConsumerRecord<>("test-topic", 0, 0L, "key1", "add"));

        addToCache(new ConsumerRecord<>("test-topic", 0, 1L, null, "clear"));

        assertTrue(cache.isEmpty());
    }

    @Test
    void testOlderOwnAddDoesNotUndoALaterRemove() throws Exception {
        // the route fails and the idempotent consumer removes the key before the poller read the add back
        assertTrue(repository.add("key1")); // offset 0
        repository.remove("key1"); // offset 1

        addToCache(new ConsumerRecord<>("test-topic", 0, 0L, "key1", "add"));

        // the redelivery is not taken for a duplicate
        assertFalse(cache.containsKey("key1"));
        assertTrue(repository.add("key1"));
    }

    @Test
    void testOlderOwnRemoveDoesNotUndoALaterAdd() throws Exception {
        assertTrue(repository.add("key1")); // offset 0
        repository.remove("key1"); // offset 1
        assertTrue(repository.add("key1")); // offset 2

        addToCache(new ConsumerRecord<>("test-topic", 0, 0L, "key1", "add"));
        addToCache(new ConsumerRecord<>("test-topic", 0, 1L, "key1", "remove"));

        // a duplicate is still rejected
        assertTrue(cache.containsKey("key1"));
        assertFalse(repository.add("key1"));
    }

    @Test
    void testOlderPeerRecordIsSkippedAndNewerIsApplied() throws Exception {
        assertTrue(repository.add("other1")); // offset 0
        assertTrue(repository.add("other2")); // offset 1
        assertTrue(repository.add("key1")); // offset 2

        // a remove of a peer written before the add of this instance
        addToCache(new ConsumerRecord<>("test-topic", 0, 1L, "key1", "remove"));
        assertTrue(cache.containsKey("key1"));

        // the add of this instance is read back, then a remove of a peer written after it
        addToCache(new ConsumerRecord<>("test-topic", 0, 2L, "key1", "add"));
        addToCache(new ConsumerRecord<>("test-topic", 0, 3L, "key1", "remove"));
        assertFalse(cache.containsKey("key1"));
    }

    @Test
    void testRecordsReadWhileTheAddIsSentAreDecidedByItsOffset() throws Exception {
        MockProducer<String, String> slowProducer
                = new MockProducer<>(false, null, new StringSerializer(), new StringSerializer());
        setField(repository, "changelog", changelog(slowProducer));
        addAndComplete(slowProducer, "other1"); // offset 0
        addAndComplete(slowProducer, "other2"); // offset 1

        Thread sender = new Thread(() -> repository.add("key1")); // offset 2
        sender.start();
        await().atMost(5, TimeUnit.SECONDS).until(() -> slowProducer.history().size() == 3);

        // the poller reads an older remove of a peer and the add of this instance before the send completes
        addToCache(new ConsumerRecord<>("test-topic", 0, 1L, "key1", "remove"));
        assertTrue(cache.containsKey("key1"));
        addToCache(new ConsumerRecord<>("test-topic", 0, 2L, "key1", "add"));
        assertTrue(cache.containsKey("key1"));

        slowProducer.completeNext();
        sender.join(5000);
        assertFalse(sender.isAlive());
        assertTrue(cache.containsKey("key1"));

        // the add was read back: a later remove of a peer is applied at once
        addToCache(new ConsumerRecord<>("test-topic", 0, 3L, "key1", "remove"));
        assertFalse(cache.containsKey("key1"));
    }

    @Test
    void testNewerPeerRecordReadWhileTheAddIsSentIsApplied() throws Exception {
        MockProducer<String, String> slowProducer
                = new MockProducer<>(false, null, new StringSerializer(), new StringSerializer());
        setField(repository, "changelog", changelog(slowProducer));

        Thread sender = new Thread(() -> repository.add("key1")); // offset 0
        sender.start();
        await().atMost(5, TimeUnit.SECONDS).until(() -> slowProducer.history().size() == 1);

        // the record of this instance and a remove of a peer written after it, read before the send completes
        addToCache(new ConsumerRecord<>("test-topic", 0, 0L, "key1", "add"));
        addToCache(new ConsumerRecord<>("test-topic", 0, 1L, "key1", "remove"));

        slowProducer.completeNext();
        sender.join(5000);
        assertFalse(sender.isAlive());
        assertFalse(cache.containsKey("key1"));
    }

    private void addAndComplete(MockProducer<String, String> producer, String key) throws Exception {
        int sent = producer.history().size();
        Thread sender = new Thread(() -> repository.add(key));
        sender.start();
        await().atMost(5, TimeUnit.SECONDS).until(() -> producer.history().size() == sent + 1);
        producer.completeNext();
        sender.join(5000);
        assertFalse(sender.isAlive());
    }

    private void addToCache(ConsumerRecord<String, String> consumerRecord) throws Exception {
        addToCache(repository, consumerRecord);
    }

    private static void addToCache(KafkaIdempotentRepository repository, ConsumerRecord<String, String> consumerRecord)
            throws Exception {
        Method addToCache = KafkaIdempotentRepository.class.getDeclaredMethod("addToCache", ConsumerRecord.class);
        addToCache.setAccessible(true);
        addToCache.invoke(repository, consumerRecord);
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

    private static KafkaChangelog<String> changelog(MockProducer<String, String> producer) {
        KafkaChangelog<String> changelog = new KafkaChangelog<>(
                "KafkaIdempotentRepository", "test-topic", new Properties(), new Properties(), StringDeserializer.class,
                StringSerializer.class, 100, true, record -> {
                });
        changelog.setProducer(producer);
        return changelog;
    }

    private static void setField(Object target, String fieldName, Object value) throws Exception {
        Field field = target.getClass().getDeclaredField(fieldName);
        field.setAccessible(true);
        field.set(target, value);
    }
}
