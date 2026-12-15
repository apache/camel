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
package org.apache.camel.component.kafka;

import java.time.Duration;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Properties;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.locks.LockSupport;

import org.apache.camel.BindToRegistry;
import org.apache.camel.Exchange;
import org.apache.camel.builder.RouteBuilder;
import org.apache.camel.test.junit6.CamelTestSupport;
import org.apache.kafka.clients.consumer.Consumer;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.apache.kafka.clients.consumer.ConsumerRecords;
import org.apache.kafka.clients.consumer.MockConsumer;
import org.apache.kafka.clients.consumer.OffsetAndMetadata;
import org.apache.kafka.clients.consumer.OffsetCommitCallback;
import org.apache.kafka.clients.producer.Producer;
import org.apache.kafka.common.TopicPartition;
import org.junit.jupiter.api.Test;

import static org.awaitility.Awaitility.await;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * With batching and breakOnFirstError (without manual commit), a failed batch is consumed again after the reconnect,
 * also when its partition has no committed offset yet (a new consumer group, a partition added to the topic, or
 * committed offsets that expired). Without a committed offset, the new Kafka consumer would start from autoOffsetReset,
 * which is latest by default, and skip the failed batch and the records after it (CAMEL-28300). A {@link MockConsumer}
 * on a simulated log and committed offsets replaces the broker: each Kafka consumer of the fetcher is a new instance
 * that starts from the committed offset of the group, or else from the end of the partition.
 */
class KafkaBatchingConsumerBreakOnFirstErrorTest extends CamelTestSupport {

    private static final String TOPIC = "batching-break";
    private static final TopicPartition PARTITION = new TopicPartition(TOPIC, 0);

    // the records of the partition (the broker)
    private final List<String> log = new CopyOnWriteArrayList<>();
    // the committed offsets of the consumer group (the broker)
    private final Map<TopicPartition, OffsetAndMetadata> committed = new ConcurrentHashMap<>();
    private final List<String> routed = new CopyOnWriteArrayList<>();
    private final List<String> failOnce = new CopyOnWriteArrayList<>();
    private final AtomicInteger consumersCreated = new AtomicInteger();
    private final AtomicInteger failures = new AtomicInteger();
    private volatile LogMockConsumer current;

    @BindToRegistry("logFactory")
    private final KafkaClientFactory factory = new KafkaClientFactory() {
        @Override
        public Producer getProducer(Properties kafkaProps) {
            throw new UnsupportedOperationException();
        }

        @Override
        public Consumer getConsumer(Properties kafkaProps) {
            consumersCreated.incrementAndGet();
            LogMockConsumer consumer = new LogMockConsumer();
            // the group coordinator assigns the partition in the first poll
            consumer.schedulePollTask(() -> consumer.rebalance(List.of(PARTITION)));
            current = consumer;
            return consumer;
        }

        @Override
        public String getBrokers(KafkaConfiguration configuration) {
            return "localhost:9092";
        }
    };

    @Override
    protected RouteBuilder createRouteBuilder() {
        return new RouteBuilder() {
            @Override
            public void configure() {
                from("kafka:" + TOPIC + "?brokers=localhost:9092&kafkaClientFactory=#logFactory&groupId=batching-break"
                     + "&autoOffsetReset=latest&batching=true&maxPollRecords=2&pollTimeoutMs=10&breakOnFirstError=true")
                        .routeId("kafka")
                        .process(this::process);
            }

            private void process(Exchange exchange) {
                List<?> records = exchange.getMessage().getBody(List.class);
                List<String> bodies = new ArrayList<>();
                for (Object o : records) {
                    if (o instanceof Exchange record) {
                        bodies.add(record.getMessage().getBody(String.class));
                    }
                }
                routed.addAll(bodies);
                for (String body : bodies) {
                    if (failOnce.remove(body)) {
                        failures.incrementAndGet();
                        throw new IllegalStateException("Simulated failure of record " + body);
                    }
                }
            }
        };
    }

    @Test
    void testFailedBatchWithoutCommittedOffsetIsConsumedAgain() {
        // the first batch fails, before any offset of the partition is committed
        failOnce.add("b");
        send("a", "b", "c", "d");

        await().atMost(20, TimeUnit.SECONDS).untilAsserted(
                () -> assertEquals(4L, committedOffset(), "The records must all be processed and committed"));
        assertEquals(1, failures.get());
        assertTrue(consumersCreated.get() >= 2, "The break must create a new Kafka consumer");
        // the failed batch is consumed again, also its record that was processed before the error
        assertEquals(List.of("a", "b", "a", "b", "c", "d"), routed);
    }

    @Test
    void testFailedBatchWithCommittedOffsetIsConsumedAgain() {
        // control: the batch before the failed one is committed, so the failed batch is polled again from there
        failOnce.add("c");
        send("a", "b", "c", "d");

        await().atMost(20, TimeUnit.SECONDS).untilAsserted(
                () -> assertEquals(4L, committedOffset(), "The records must all be processed and committed"));
        assertEquals(1, failures.get());
        assertEquals(List.of("a", "b", "c", "d", "c", "d"), routed);
    }

    private void send(String... records) {
        // with autoOffsetReset=latest, the records are sent once the first Kafka consumer has its position
        await().atMost(20, TimeUnit.SECONDS).until(() -> current != null && current.positioned);
        log.addAll(List.of(records));
    }

    private long committedOffset() {
        OffsetAndMetadata offset = committed.get(PARTITION);
        return offset != null ? offset.offset() : -1;
    }

    /**
     * A Kafka consumer of the group: it polls the records of {@link #log} from its position, which a new consumer takes
     * from the committed offset of the group, or else from the end of the partition (autoOffsetReset=latest).
     */
    private final class LogMockConsumer extends MockConsumer<Object, Object> {

        private volatile boolean positioned;

        LogMockConsumer() {
            super("latest");
            updateBeginningOffsets(Map.of(PARTITION, 0L));
            updateEndOffsets(Map.of(PARTITION, (long) log.size()));
        }

        @Override
        public synchronized ConsumerRecords<Object, Object> poll(Duration timeout) {
            // runs the poll tasks (the assignment)
            super.poll(timeout);
            Map<TopicPartition, List<ConsumerRecord<Object, Object>>> records = new HashMap<>();
            Map<TopicPartition, OffsetAndMetadata> nextOffsets = new HashMap<>();
            for (TopicPartition partition : assignment()) {
                if (!positioned) {
                    // the position of the newly assigned partition: its committed offset, else the end of the
                    // partition (MockConsumer with latest takes the end also when an offset is committed)
                    OffsetAndMetadata offset = committed.get(partition);
                    super.seek(partition, offset != null ? offset.offset() : log.size());
                    positioned = true;
                }
                List<ConsumerRecord<Object, Object>> fetched = new ArrayList<>();
                int end = log.size();
                for (long offset = position(partition); offset < end; offset++) {
                    fetched.add(new ConsumerRecord<>(TOPIC, 0, offset, null, log.get((int) offset)));
                }
                if (!fetched.isEmpty()) {
                    records.put(partition, fetched);
                    nextOffsets.put(partition, new OffsetAndMetadata(end));
                    super.seek(partition, end);
                }
            }
            if (records.isEmpty()) {
                // a real consumer waits up to the poll timeout when there is nothing to fetch
                LockSupport.parkNanos(TimeUnit.MILLISECONDS.toNanos(10));
            }
            return new ConsumerRecords<>(records, nextOffsets);
        }

        @Override
        public synchronized void commitAsync(
                Map<TopicPartition, OffsetAndMetadata> offsets, OffsetCommitCallback callback) {
            super.commitAsync(offsets, callback);
            committed.putAll(offsets);
        }

        @Override
        public synchronized Map<TopicPartition, OffsetAndMetadata> committed(Set<TopicPartition> partitions) {
            // as the Kafka consumer: a partition without a committed offset maps to null
            Map<TopicPartition, OffsetAndMetadata> answer = new HashMap<>();
            for (TopicPartition partition : partitions) {
                answer.put(partition, committed.get(partition));
            }
            return answer;
        }
    }
}
