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
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Properties;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.locks.LockSupport;

import org.apache.camel.BindToRegistry;
import org.apache.camel.Exchange;
import org.apache.camel.builder.RouteBuilder;
import org.apache.camel.component.kafka.consumer.KafkaManualCommit;
import org.apache.camel.component.kafka.consumer.support.resume.KafkaResumable;
import org.apache.camel.component.mock.MockEndpoint;
import org.apache.camel.processor.resume.TransientResumeStrategy;
import org.apache.camel.resume.Offset;
import org.apache.camel.resume.OffsetKey;
import org.apache.camel.resume.Resumable;
import org.apache.camel.resume.ResumeAdapter;
import org.apache.camel.resume.ResumeStrategy;
import org.apache.camel.resume.ResumeStrategyConfiguration;
import org.apache.camel.resume.cache.ResumeCache;
import org.apache.camel.support.processor.state.MemoryStateRepository;
import org.apache.camel.test.junit6.CamelTestSupport;
import org.apache.camel.test.junit6.TestExecutionConfiguration;
import org.apache.kafka.clients.consumer.Consumer;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.apache.kafka.clients.consumer.ConsumerRecords;
import org.apache.kafka.clients.consumer.MockConsumer;
import org.apache.kafka.clients.consumer.OffsetAndMetadata;
import org.apache.kafka.clients.consumer.OffsetCommitCallback;
import org.apache.kafka.clients.producer.Producer;
import org.apache.kafka.common.TopicPartition;
import org.apache.kafka.common.errors.TimeoutException;
import org.junit.jupiter.api.Test;

import static org.awaitility.Awaitility.await;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Seek-back of {@code breakOnFirstError}: a partition with no committed offset is read again from the first record of
 * the poll, or from the first record of a failed batch when that batch was dispatched on an empty poll or spanned more
 * than one poll. {@code offsetRepository} and a resume strategy use their stored offsets, a failed {@code committed()}
 * reconnects, two partitions of one poll are both seeked, and an asynchronous manual commit of another partition is
 * kept even when that commit is not visible until a later {@code commitSync}. {@code seekTo} with an old committed
 * offset still retries the failed record, and {@code seekTo=END} does not replay the records it skipped. A
 * {@link MockConsumer} on a simulated log replaces the broker.
 */
class KafkaConsumerBreakOnFirstErrorSeekTest extends CamelTestSupport {

    private static final String TOPIC = "break-seek";
    private static final TopicPartition PARTITION = new TopicPartition(TOPIC, 0);
    private static final TopicPartition PARTITION_1 = new TopicPartition(TOPIC, 1);
    private static final String GROUP = "break-seek-group";

    private final Map<TopicPartition, List<String>> log = new ConcurrentHashMap<>();
    private final Map<TopicPartition, OffsetAndMetadata> committed = new ConcurrentHashMap<>();
    private final AtomicInteger consumersCreated = new AtomicInteger();
    private final AtomicInteger failures = new AtomicInteger();
    private final AtomicInteger errorCommits = new AtomicInteger();
    private final List<String> failOnce = new CopyOnWriteArrayList<>();
    private final List<String> routed = new CopyOnWriteArrayList<>();
    private final AtomicBoolean timeoutCommitted = new AtomicBoolean();
    private final AtomicBoolean delayCommitApply = new AtomicBoolean();
    private final Map<TopicPartition, OffsetAndMetadata> pendingCommits = new ConcurrentHashMap<>();
    private volatile LogMockConsumer current;
    private volatile boolean twoPartitions;
    private volatile int maxRecordsPerPoll = Integer.MAX_VALUE;

    @BindToRegistry("offsetRepo")
    private final MemoryStateRepository offsetRepository = new MemoryStateRepository();

    @BindToRegistry("logFactory")
    private final KafkaClientFactory factory = new KafkaClientFactory() {
        @Override
        public Producer getProducer(Properties kafkaProps) {
            throw new UnsupportedOperationException("producer");
        }

        @Override
        public Consumer getConsumer(Properties kafkaProps) {
            consumersCreated.incrementAndGet();
            String reset = kafkaProps.getProperty("auto.offset.reset", "latest");
            // MockConsumer assigns with earliest/latest only. none and by_duration have no committed offset here, so
            // the simulated log starts at the beginning; the URI still carries none/by_duration for the Camel consumer
            if ("none".equals(reset) || reset.startsWith("by_duration")) {
                reset = "earliest";
            }
            LogMockConsumer consumer = new LogMockConsumer(reset);
            consumer.schedulePollTask(() -> {
                if (twoPartitions) {
                    consumer.rebalance(List.of(PARTITION, PARTITION_1));
                } else {
                    consumer.rebalance(List.of(PARTITION));
                }
            });
            current = consumer;
            return consumer;
        }

        @Override
        public String getBrokers(KafkaConfiguration configuration) {
            return "localhost:9092";
        }
    };

    @Override
    public void configureTest(TestExecutionConfiguration testExecutionConfiguration) {
        testExecutionConfiguration.withUseRouteBuilder(false);
    }

    @Test
    void testLatestWithoutCommittedOffsetRetriesFailedRecord() throws Exception {
        failOnce.add("a");
        startRoute("&autoOffsetReset=latest");
        send(PARTITION, "a", "b", "c");

        MockEndpoint mock = getMockEndpoint("mock:result");
        mock.expectedBodiesReceived("a", "b", "c");
        MockEndpoint.assertIsSatisfied(context, 20, TimeUnit.SECONDS);
        assertEquals(1, failures.get());
        assertEquals(1, consumersCreated.get(), "The break must keep the same Kafka consumer");
    }

    @Test
    void testSeekToBeginningWithoutCommittedOffsetRetriesFailedRecord() throws Exception {
        failOnce.add("a");
        startRoute("&autoOffsetReset=latest&seekTo=BEGINNING");
        send(PARTITION, "a", "b", "c");

        MockEndpoint mock = getMockEndpoint("mock:result");
        mock.expectedBodiesReceived("a", "b", "c");
        MockEndpoint.assertIsSatisfied(context, 20, TimeUnit.SECONDS);
        assertEquals(1, failures.get());
    }

    @Test
    void testCommittedOffsetMatchingThisPollRetriesFailedRecord() throws Exception {
        committed.put(PARTITION, new OffsetAndMetadata(0));
        failOnce.add("a");
        startRoute("&autoOffsetReset=latest");
        send(PARTITION, "a", "b", "c");

        MockEndpoint mock = getMockEndpoint("mock:result");
        mock.expectedBodiesReceived("a", "b", "c");
        MockEndpoint.assertIsSatisfied(context, 20, TimeUnit.SECONDS);
        assertEquals(1, failures.get());
        assertEquals(1, consumersCreated.get(), "The break must keep the same Kafka consumer");
    }

    @Test
    void testEarliestWithCommittedOffsetRetriesFailedRecord() throws Exception {
        committed.put(PARTITION, new OffsetAndMetadata(0));
        failOnce.add("a");
        startRoute("&autoOffsetReset=earliest");
        send(PARTITION, "a", "b", "c");

        MockEndpoint mock = getMockEndpoint("mock:result");
        mock.expectedBodiesReceived("a", "b", "c");
        MockEndpoint.assertIsSatisfied(context, 20, TimeUnit.SECONDS);
        assertEquals(1, failures.get());
    }

    @Test
    void testLaterFailWithoutCommittedOffsetRetriesFailedRecord() throws Exception {
        failOnce.add("b");
        startRoute("&autoOffsetReset=latest");
        send(PARTITION, "a", "b", "c");

        await().atMost(20, TimeUnit.SECONDS).untilAsserted(() -> {
            assertTrue(routed.containsAll(List.of("a", "b", "c")), "routed=" + routed);
        });
        assertEquals(1, failures.get());
    }

    @Test
    void testErrorHandlerCommitOfFailedRecordContinuesWithNextRecord() throws Exception {
        failOnce.add("b");
        startRoute("&autoOffsetReset=earliest&allowManualCommit=true&commitOnError");
        send(PARTITION, "a", "b", "c");

        await().atMost(20, TimeUnit.SECONDS).untilAsserted(() -> {
            assertTrue(routed.containsAll(List.of("a", "c")), "routed=" + routed);
        });
        assertEquals(1, failures.get());
        assertEquals(1, errorCommits.get());
        assertEquals(0, routed.stream().filter("b"::equals).count(), "routed=" + routed);
        assertEquals(1, consumersCreated.get(), "The break must keep the same Kafka consumer");
    }

    @Test
    void testSyncCommitManagerRetriesFailedRecordEvenWhenErrorHandlerCommitsIt() throws Exception {
        failOnce.add("b");
        startRoute("&autoOffsetReset=earliest&allowManualCommit=true&commitOnError&kafkaManualCommitFactory=#class:"
                   + "org.apache.camel.component.kafka.consumer.DefaultKafkaManualCommitFactory");
        send(PARTITION, "a", "b", "c");

        await().atMost(20, TimeUnit.SECONDS).untilAsserted(() -> {
            assertTrue(routed.containsAll(List.of("a", "b", "c")), "routed=" + routed);
        });
        assertEquals(1, failures.get());
        assertEquals(1, errorCommits.get());
        assertEquals(1, routed.stream().filter("a"::equals).count(), "routed=" + routed);
    }

    @Test
    void testAsyncCommitManagerRetriesFailedRecordEvenWhenErrorHandlerCommitsIt() throws Exception {
        failOnce.add("b");
        startRoute("&autoOffsetReset=earliest&allowManualCommit=true&commitOnError&kafkaManualCommitFactory=#class:"
                   + "org.apache.camel.component.kafka.consumer.DefaultKafkaManualAsyncCommitFactory");
        send(PARTITION, "a", "b", "c");

        await().atMost(20, TimeUnit.SECONDS).untilAsserted(() -> {
            assertTrue(routed.containsAll(List.of("a", "b", "c")), "routed=" + routed);
        });
        assertEquals(1, failures.get());
        assertEquals(1, errorCommits.get());
        assertEquals(1, routed.stream().filter("a"::equals).count(), "routed=" + routed);
    }

    @Test
    void testNoopCommitWithoutErrorHandlerCommitRetriesFailedRecord() throws Exception {
        failOnce.add("b");
        startRoute("&autoOffsetReset=earliest&allowManualCommit=true");
        send(PARTITION, "a", "b", "c");

        await().atMost(20, TimeUnit.SECONDS).untilAsserted(() -> {
            assertTrue(routed.containsAll(List.of("a", "b", "c")), "routed=" + routed);
        });
        assertEquals(1, failures.get());
    }

    @Test
    void testSeekToBeginningWithOldCommittedOffsetAndErrorHandlerCommitContinuesWithNextRecord() throws Exception {
        committed.put(PARTITION, new OffsetAndMetadata(2));
        failOnce.add("a");
        startRoute("&autoOffsetReset=latest&seekTo=BEGINNING&allowManualCommit=true&commitOnError");
        send(PARTITION, "a", "b", "c");

        await().atMost(20, TimeUnit.SECONDS).untilAsserted(() -> {
            assertTrue(routed.containsAll(List.of("b", "c")), "routed=" + routed);
        });
        assertEquals(1, failures.get());
        assertEquals(1, errorCommits.get());
        assertEquals(0, routed.stream().filter("a"::equals).count(), "routed=" + routed);
    }

    @Test
    void testSeekToEndWithOldCommittedOffsetAndErrorHandlerCommitContinuesWithoutReplayingSkippedRecords()
            throws Exception {
        committed.put(PARTITION, new OffsetAndMetadata(1));
        log.put(PARTITION, new CopyOnWriteArrayList<>(List.of("a", "b", "c")));
        failOnce.add("d");
        startRoute("&autoOffsetReset=latest&seekTo=END&allowManualCommit=true&commitOnError");
        send(PARTITION, "d", "e");

        await().atMost(20, TimeUnit.SECONDS).untilAsserted(() -> {
            assertTrue(routed.contains("e"), "routed=" + routed);
        });
        assertEquals(1, failures.get());
        assertEquals(1, errorCommits.get());
        assertEquals(0, routed.stream().filter("d"::equals).count(), "routed=" + routed);
        assertEquals(0, routed.stream().filter("a"::equals).count(), "seekTo=END must not replay skipped records: " + routed);
        assertEquals(0, routed.stream().filter("b"::equals).count(), "seekTo=END must not replay skipped records: " + routed);
        assertEquals(0, routed.stream().filter("c"::equals).count(), "seekTo=END must not replay skipped records: " + routed);
    }

    @Test
    void testEarliestSeekToBeginningWithOldCommittedOffsetRetriesFailedRecord() throws Exception {
        committed.put(PARTITION, new OffsetAndMetadata(2));
        failOnce.add("b");
        startRoute("&autoOffsetReset=earliest&seekTo=BEGINNING");
        send(PARTITION, "a", "b", "c");

        await().atMost(20, TimeUnit.SECONDS).untilAsserted(() -> {
            assertTrue(routed.containsAll(List.of("a", "b", "c")), "routed=" + routed);
        });
        assertEquals(1, failures.get());
    }

    @Test
    void testBatchingErrorHandlerCommitOfFailedBatchContinuesWithNextBatch() throws Exception {
        failOnce.add("a");
        startRoute(
                "&autoOffsetReset=earliest&batching=true&allowManualCommit=true&commitOnError&maxPollRecords=2&pollTimeoutMs=50");
        send(PARTITION, "a", "b", "c", "d");

        await().atMost(20, TimeUnit.SECONDS).untilAsserted(() -> {
            assertTrue(routed.containsAll(List.of("c", "d")), "routed=" + routed);
        });
        assertEquals(1, failures.get());
        assertEquals(1, errorCommits.get());
        assertEquals(0, routed.stream().filter("a"::equals).count(), "routed=" + routed);
        assertEquals(0, routed.stream().filter("b"::equals).count(), "routed=" + routed);
    }

    @Test
    void testLaterFailWithManualCommitKeepsCommittedRecords() throws Exception {
        failOnce.add("b");
        startRoute("&autoOffsetReset=earliest&allowManualCommit=true&kafkaManualCommitFactory=#class:"
                   + "org.apache.camel.component.kafka.consumer.DefaultKafkaManualCommitFactory");
        send(PARTITION, "a", "b", "c");

        await().atMost(20, TimeUnit.SECONDS).untilAsserted(() -> {
            assertTrue(routed.containsAll(List.of("a", "b", "c")), "routed=" + routed);
        });
        assertEquals(1, failures.get());
        assertEquals(1, routed.stream().filter("a"::equals).count(), "routed=" + routed);
    }

    @Test
    void testSeekToEndWithoutCommittedOffsetRetriesFailedRecordWithoutReplayingSkippedRecords() throws Exception {
        log.put(PARTITION, new CopyOnWriteArrayList<>(List.of("a", "b", "c")));
        failOnce.add("d");
        startRoute("&autoOffsetReset=latest&seekTo=END");
        send(PARTITION, "d");

        await().atMost(20, TimeUnit.SECONDS).untilAsserted(() -> {
            assertTrue(routed.contains("d"), "routed=" + routed);
            assertEquals(1, failures.get());
        });
        assertEquals(0, routed.stream().filter("a"::equals).count(), "seekTo=END must not replay skipped records: " + routed);
        assertEquals(0, routed.stream().filter("b"::equals).count(), "seekTo=END must not replay skipped records: " + routed);
        assertEquals(0, routed.stream().filter("c"::equals).count(), "seekTo=END must not replay skipped records: " + routed);
    }

    @Test
    void testSeekToBeginningWithOldCommittedOffsetRetriesFailedFirstRecord() throws Exception {
        committed.put(PARTITION, new OffsetAndMetadata(2));
        failOnce.add("a");
        startRoute("&autoOffsetReset=latest&seekTo=BEGINNING");
        send(PARTITION, "a", "b", "c");

        MockEndpoint mock = getMockEndpoint("mock:result");
        mock.expectedBodiesReceived("a", "b", "c");
        MockEndpoint.assertIsSatisfied(context, 20, TimeUnit.SECONDS);
        assertEquals(1, failures.get());
        assertEquals(1, consumersCreated.get(), "The break must keep the same Kafka consumer");
    }

    @Test
    void testSeekToBeginningWithOldCommittedOffsetRetriesFailedLaterRecord() throws Exception {
        committed.put(PARTITION, new OffsetAndMetadata(2));
        failOnce.add("b");
        startRoute("&autoOffsetReset=latest&seekTo=BEGINNING");
        send(PARTITION, "a", "b", "c");

        await().atMost(20, TimeUnit.SECONDS).untilAsserted(() -> {
            assertTrue(routed.containsAll(List.of("a", "b", "c")), "routed=" + routed);
        });
        assertEquals(1, failures.get());
    }

    @Test
    void testSeekToBeginningWithOldCommittedOffsetRetriesUnprocessedPartition() throws Exception {
        twoPartitions = true;
        committed.put(PARTITION, new OffsetAndMetadata(2));
        committed.put(PARTITION_1, new OffsetAndMetadata(2));
        log.put(PARTITION, new CopyOnWriteArrayList<>(List.of("a0", "b0")));
        log.put(PARTITION_1, new CopyOnWriteArrayList<>(List.of("a1", "b1")));
        failOnce.add("a0");
        startRoute("&autoOffsetReset=latest&seekTo=BEGINNING");

        await().atMost(20, TimeUnit.SECONDS).untilAsserted(() -> {
            assertTrue(routed.containsAll(List.of("a0", "b0", "a1", "b1")), "routed=" + routed);
        });
        assertEquals(1, failures.get());
    }

    @Test
    void testSeekToEndWithOldCommittedOffsetRetriesFailedRecordWithoutReplayingSkippedRecords() throws Exception {
        committed.put(PARTITION, new OffsetAndMetadata(1));
        log.put(PARTITION, new CopyOnWriteArrayList<>(List.of("a", "b", "c")));
        failOnce.add("d");
        startRoute("&autoOffsetReset=latest&seekTo=END");
        send(PARTITION, "d");

        await().atMost(20, TimeUnit.SECONDS).untilAsserted(() -> {
            assertTrue(routed.contains("d"), "routed=" + routed);
            assertEquals(1, failures.get());
        });
        assertEquals(0, routed.stream().filter("a"::equals).count(), "seekTo=END must not replay skipped records: " + routed);
        assertEquals(0, routed.stream().filter("b"::equals).count(), "seekTo=END must not replay skipped records: " + routed);
        assertEquals(0, routed.stream().filter("c"::equals).count(), "seekTo=END must not replay skipped records: " + routed);
    }

    @Test
    void testTwoPartitionsSeekToEndWithOldCommittedOffsetRetriesUnprocessedPartition() throws Exception {
        twoPartitions = true;
        committed.put(PARTITION, new OffsetAndMetadata(1));
        committed.put(PARTITION_1, new OffsetAndMetadata(1));
        log.put(PARTITION, new CopyOnWriteArrayList<>(List.of("a0", "b0", "c0")));
        log.put(PARTITION_1, new CopyOnWriteArrayList<>(List.of("a1", "b1", "c1")));
        failOnce.add("d0");
        startRoute("&autoOffsetReset=latest&seekTo=END");
        sendBoth("d0", "d1");

        await().atMost(20, TimeUnit.SECONDS).untilAsserted(() -> {
            assertTrue(routed.containsAll(List.of("d0", "d1")), "routed=" + routed);
            assertEquals(1, failures.get());
        });
        assertEquals(0, routed.stream().filter(body -> body.startsWith("a") || body.startsWith("b") || body.startsWith("c"))
                .count(), "seekTo=END must not replay skipped records: " + routed);
    }

    @Test
    void testBatchingSeekToBeginningWithOldCommittedOffsetRetriesFailedBatch() throws Exception {
        committed.put(PARTITION, new OffsetAndMetadata(2));
        failOnce.add("a");
        startRoute(
                "&autoOffsetReset=latest&seekTo=BEGINNING&batching=true&allowManualCommit=true&maxPollRecords=5&pollTimeoutMs=50");
        send(PARTITION, "a", "b");

        await().atMost(20, TimeUnit.SECONDS).untilAsserted(() -> {
            assertTrue(routed.containsAll(List.of("a", "b")), "failed batch must be routed again: " + routed);
            assertEquals(1, failures.get());
        });
    }

    @Test
    void testBatchingSeekToEndWithOldCommittedOffsetRetriesFailedBatchWithoutReplayingSkippedRecords() throws Exception {
        committed.put(PARTITION, new OffsetAndMetadata(1));
        log.put(PARTITION, new CopyOnWriteArrayList<>(List.of("a", "b", "c")));
        failOnce.add("d");
        startRoute(
                "&autoOffsetReset=latest&seekTo=END&batching=true&allowManualCommit=true&maxPollRecords=5&pollTimeoutMs=50");
        send(PARTITION, "d", "e");

        await().atMost(20, TimeUnit.SECONDS).untilAsserted(() -> {
            assertTrue(routed.containsAll(List.of("d", "e")), "failed batch must be routed again: " + routed);
            assertEquals(1, failures.get());
        });
        assertEquals(0, routed.stream().filter("a"::equals).count(), "seekTo=END must not replay skipped records: " + routed);
        assertEquals(0, routed.stream().filter("b"::equals).count(), "seekTo=END must not replay skipped records: " + routed);
        assertEquals(0, routed.stream().filter("c"::equals).count(), "seekTo=END must not replay skipped records: " + routed);
    }

    @Test
    void testBatchingEmptyPollSeekToBeginningWithOldCommittedOffsetRetriesFailedBatch() throws Exception {
        committed.put(PARTITION, new OffsetAndMetadata(2));
        failOnce.add("a");
        startRoute(
                "&autoOffsetReset=latest&seekTo=BEGINNING&batching=true&allowManualCommit=true&maxPollRecords=5&pollTimeoutMs=50");
        send(PARTITION, "a", "b");

        await().atMost(20, TimeUnit.SECONDS).untilAsserted(() -> {
            assertTrue(routed.containsAll(List.of("a", "b")), "failed batch must be routed again: " + routed);
            assertEquals(1, failures.get());
        });
    }

    @Test
    void testOffsetRepositoryRetriesFailedRecord() throws Exception {
        failOnce.add("a");
        startRoute("&autoOffsetReset=latest&offsetRepository=#offsetRepo");
        send(PARTITION, "a", "b", "c");

        MockEndpoint mock = getMockEndpoint("mock:result");
        mock.expectedBodiesReceived("a", "b", "c");
        MockEndpoint.assertIsSatisfied(context, 20, TimeUnit.SECONDS);
        assertEquals(1, failures.get());
        assertEquals(1, consumersCreated.get(), "The break must keep the same Kafka consumer");
    }

    @Test
    void testCommittedTimeoutReconnectsAndRetriesFailedRecord() throws Exception {
        failOnce.add("a");
        timeoutCommitted.set(true);
        startRoute("&autoOffsetReset=earliest");
        send(PARTITION, "a", "b", "c");

        MockEndpoint mock = getMockEndpoint("mock:result");
        mock.expectedBodiesReceived("a", "b", "c");
        MockEndpoint.assertIsSatisfied(context, 20, TimeUnit.SECONDS);
        assertEquals(1, failures.get());
        await().atMost(20, TimeUnit.SECONDS)
                .until(() -> consumersCreated.get() >= 2);
    }

    @Test
    void testTwoPartitionsAreBothSeekedBack() throws Exception {
        twoPartitions = true;
        failOnce.add("a0");
        startRoute("&autoOffsetReset=earliest");
        sendBoth("a0", "b0", "a1", "b1");

        await().atMost(20, TimeUnit.SECONDS).untilAsserted(() -> {
            assertTrue(routed.containsAll(List.of("a0", "b0", "a1", "b1")), "routed=" + routed);
        });
        assertEquals(1, failures.get());
        assertEquals(1, consumersCreated.get(), "The break must keep the same Kafka consumer");
    }

    @Test
    void testAsyncManualCommitOfTheOtherPartitionIsKept() throws Exception {
        twoPartitions = true;
        failOnce.add("a1");
        startRoute("&autoOffsetReset=earliest&allowManualCommit=true&kafkaManualCommitFactory=#class:"
                   + "org.apache.camel.component.kafka.consumer.DefaultKafkaManualAsyncCommitFactory");
        sendBoth("a0", "b0", "a1", "b1");

        await().atMost(20, TimeUnit.SECONDS).untilAsserted(() -> {
            assertTrue(routed.containsAll(List.of("a0", "b0", "a1", "b1")), "routed=" + routed);
        });
        assertEquals(1, failures.get());
        // partition 0 was processed and committed before partition 1 failed: its records are not read again
        assertEquals(1, routed.stream().filter("a0"::equals).count(), "routed=" + routed);
        assertEquals(1, routed.stream().filter("b0"::equals).count(), "routed=" + routed);
    }

    @Test
    void testNoneUriWithoutCommittedOffsetRetriesFailedRecord() throws Exception {
        failOnce.add("a");
        startRoute("&autoOffsetReset=none");
        send(PARTITION, "a", "b", "c");

        MockEndpoint mock = getMockEndpoint("mock:result");
        mock.expectedBodiesReceived("a", "b", "c");
        MockEndpoint.assertIsSatisfied(context, 20, TimeUnit.SECONDS);
        assertEquals(1, failures.get());
        assertEquals(1, consumersCreated.get(), "The break must keep the same Kafka consumer");
    }

    @Test
    void testByDurationUriWithoutCommittedOffsetRetriesFailedRecord() throws Exception {
        failOnce.add("a");
        startRoute("&autoOffsetReset=by_duration");
        send(PARTITION, "a", "b", "c");

        MockEndpoint mock = getMockEndpoint("mock:result");
        mock.expectedBodiesReceived("a", "b", "c");
        MockEndpoint.assertIsSatisfied(context, 20, TimeUnit.SECONDS);
        assertEquals(1, failures.get());
        assertEquals(1, consumersCreated.get(), "The break must keep the same Kafka consumer");
    }

    @Test
    void testResumeStrategyRetriesFailedRecord() throws Exception {
        failOnce.add("b");
        startResumeRoute();
        send(PARTITION, "a", "b", "c");

        await().atMost(20, TimeUnit.SECONDS).untilAsserted(() -> {
            assertTrue(routed.containsAll(List.of("a", "b", "c")), "routed=" + routed);
        });
        assertEquals(1, failures.get());
        assertEquals(1, consumersCreated.get(), "The break must keep the same Kafka consumer");
        // the resume cache holds the last successful offset, so that record is read again
        assertTrue(routed.stream().filter("a"::equals).count() >= 2, "routed=" + routed);
    }

    @Test
    void testDefaultDelayRetriesFailedRecord() throws Exception {
        failOnce.add("a");
        startRoute("&autoOffsetReset=earliest&useDefaultDelay");
        send(PARTITION, "a", "b", "c");

        MockEndpoint mock = getMockEndpoint("mock:result");
        mock.expectedBodiesReceived("a", "b", "c");
        MockEndpoint.assertIsSatisfied(context, 20, TimeUnit.SECONDS);
        assertEquals(1, failures.get());
    }

    @Test
    void testAsyncCommitThatIsNotVisibleYetIsKept() throws Exception {
        twoPartitions = true;
        delayCommitApply.set(true);
        failOnce.add("a1");
        startRoute("&autoOffsetReset=earliest&allowManualCommit=true&kafkaManualCommitFactory=#class:"
                   + "org.apache.camel.component.kafka.consumer.DefaultKafkaManualAsyncCommitFactory");
        sendBoth("a0", "b0", "a1", "b1");

        await().atMost(20, TimeUnit.SECONDS).untilAsserted(() -> {
            assertTrue(routed.containsAll(List.of("a0", "b0", "a1", "b1")), "routed=" + routed);
        });
        assertEquals(1, failures.get());
        assertEquals(1, routed.stream().filter("a0"::equals).count(), "routed=" + routed);
        assertEquals(1, routed.stream().filter("b0"::equals).count(), "routed=" + routed);
    }

    @Test
    void testBatchingManualCommitRetriesBatchDispatchedOnEmptyPoll() throws Exception {
        failOnce.add("a");
        startRoute("&autoOffsetReset=latest&batching=true&allowManualCommit=true&maxPollRecords=5&pollTimeoutMs=50");
        send(PARTITION, "a", "b");

        await().atMost(20, TimeUnit.SECONDS).untilAsserted(() -> {
            assertTrue(routed.containsAll(List.of("a", "b")), "failed batch must be routed again: " + routed);
            assertEquals(1, failures.get());
        });
        assertEquals(1, consumersCreated.get(), "The break must keep the same Kafka consumer");
    }

    @Test
    void testBatchingManualCommitRetriesBatchThatSpansPolls() throws Exception {
        maxRecordsPerPoll = 1;
        failOnce.add("a");
        startRoute("&autoOffsetReset=latest&batching=true&allowManualCommit=true&maxPollRecords=2&pollTimeoutMs=50");
        send(PARTITION, "a", "b");

        await().atMost(20, TimeUnit.SECONDS).untilAsserted(() -> {
            assertTrue(routed.containsAll(List.of("a", "b")), "failed batch must be routed again: " + routed);
            assertEquals(1, failures.get());
        });
        assertEquals(1, consumersCreated.get(), "The break must keep the same Kafka consumer");
    }

    @Test
    void testStopDoesNotWaitForTheDelay() throws Exception {
        failOnce.add("a");
        startRoute("&autoOffsetReset=earliest&breakOnFirstErrorDelayMs=30000");
        send(PARTITION, "a", "b", "c");

        await().atMost(20, TimeUnit.SECONDS).until(() -> failures.get() >= 1);
        long started = System.nanoTime();
        context.getRouteController().stopRoute("kafka");
        await().atMost(10, TimeUnit.SECONDS).until(() -> !context.getRouteController().getRouteStatus("kafka").isStarted());
        long elapsedMs = TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - started);
        assertTrue(elapsedMs < 10000, "Stop waited for the delay: " + elapsedMs + " ms");
    }

    private void startRoute(String options) throws Exception {
        startRoute(options, false);
    }

    private void startResumeRoute() throws Exception {
        startRoute("&autoOffsetReset=latest", true);
    }

    private void startRoute(String options, boolean resume) throws Exception {
        boolean allowManualCommit = options.contains("allowManualCommit=true");
        boolean commitOnError = options.contains("commitOnError");
        boolean defaultDelay = options.contains("useDefaultDelay");
        String routeOptions = options.replace("&useDefaultDelay", "").replace("&commitOnError", "");
        InMemoryKafkaResumeStrategy resumeStrategy = resume ? new InMemoryKafkaResumeStrategy() : null;
        context.addRoutes(new RouteBuilder() {
            @Override
            public void configure() {
                String uri = "kafka:" + TOPIC + "?brokers=localhost:9092&kafkaClientFactory=#logFactory"
                             + "&groupId=" + GROUP
                             + (routeOptions.contains("pollTimeoutMs") ? "" : "&pollTimeoutMs=10")
                             + "&autoCommitEnable=false&breakOnFirstError=true"
                             + (defaultDelay || routeOptions.contains("breakOnFirstErrorDelayMs")
                                     ? "" : "&breakOnFirstErrorDelayMs=0")
                             + routeOptions;
                if (commitOnError) {
                    onException(IllegalStateException.class)
                            .handled(false)
                            .process(exchange -> {
                                errorCommits.incrementAndGet();
                                commitManual(exchange);
                            });
                }
                if (resume) {
                    from(uri).routeId("kafka")
                            .process(exchange -> exchange.getMessage()
                                    .setHeader(Exchange.OFFSET, KafkaResumable.of(exchange)))
                            .resumable().resumeStrategy(resumeStrategy)
                            .process(KafkaConsumerBreakOnFirstErrorSeekTest.this::process)
                            .to("mock:result");
                } else {
                    from(uri).routeId("kafka")
                            .process(KafkaConsumerBreakOnFirstErrorSeekTest.this::process)
                            .process(exchange -> {
                                if (allowManualCommit) {
                                    commitManual(exchange);
                                }
                            })
                            .to("mock:result");
                }
            }
        });
        context.start();
        await().atMost(20, TimeUnit.SECONDS).until(() -> current != null && !current.assignment().isEmpty());
    }

    private void send(TopicPartition partition, String... records) {
        log.computeIfAbsent(partition, p -> new CopyOnWriteArrayList<>()).addAll(List.of(records));
        LogMockConsumer consumer = current;
        if (consumer != null) {
            consumer.updateEndOffsets(partitionEndOffsets());
        }
    }

    private void sendBoth(String partition0, String partition1) {
        sendAssigned(List.of(partition0), List.of(partition1));
    }

    private void sendBoth(String partition0a, String partition0b, String partition1a, String partition1b) {
        sendAssigned(List.of(partition0a, partition0b), List.of(partition1a, partition1b));
    }

    private void sendAssigned(List<String> first, List<String> second) {
        LogMockConsumer consumer = current;
        if (consumer != null) {
            synchronized (consumer) {
                log.computeIfAbsent(PARTITION, p -> new CopyOnWriteArrayList<>()).addAll(first);
                log.computeIfAbsent(PARTITION_1, p -> new CopyOnWriteArrayList<>()).addAll(second);
                consumer.updateEndOffsets(partitionEndOffsets());
            }
        } else {
            log.computeIfAbsent(PARTITION, p -> new CopyOnWriteArrayList<>()).addAll(first);
            log.computeIfAbsent(PARTITION_1, p -> new CopyOnWriteArrayList<>()).addAll(second);
        }
    }

    private Map<TopicPartition, Long> partitionEndOffsets() {
        Map<TopicPartition, Long> ends = new HashMap<>();
        log.forEach((partition, records) -> ends.put(partition, (long) records.size()));
        if (ends.isEmpty()) {
            ends.put(PARTITION, 0L);
        }
        return ends;
    }

    private static void commitManual(Exchange exchange) {
        KafkaManualCommit manual = exchange.getMessage().getHeader(KafkaConstants.MANUAL_COMMIT, KafkaManualCommit.class);
        if (manual != null) {
            manual.commit();
        }
    }

    private void process(Exchange exchange) {
        Object body = exchange.getMessage().getBody();
        if (body instanceof List<?> batch) {
            for (Object item : batch) {
                if (item instanceof Exchange record) {
                    processRecord(record.getMessage().getBody(String.class));
                }
            }
            return;
        }
        processRecord(exchange.getMessage().getBody(String.class));
    }

    private void processRecord(String body) {
        if (failOnce.remove(body)) {
            failures.incrementAndGet();
            throw new IllegalStateException("Simulated failure of record " + body);
        }
        routed.add(body);
    }

    private final class LogMockConsumer extends MockConsumer<Object, Object> {

        LogMockConsumer(String reset) {
            super(reset);
            Map<TopicPartition, Long> beginning = new HashMap<>();
            beginning.put(PARTITION, 0L);
            beginning.put(PARTITION_1, 0L);
            updateBeginningOffsets(beginning);
            updateEndOffsets(partitionEndOffsets());
            if (!committed.isEmpty()) {
                super.commitAsync(new HashMap<>(committed), null);
            }
        }

        @Override
        public synchronized ConsumerRecords<Object, Object> poll(Duration timeout) {
            updateEndOffsets(partitionEndOffsets());
            super.poll(timeout);
            Map<TopicPartition, List<ConsumerRecord<Object, Object>>> records = new LinkedHashMap<>();
            Map<TopicPartition, OffsetAndMetadata> nextOffsets = new HashMap<>();
            List<TopicPartition> partitions = new ArrayList<>(assignment());
            partitions.sort((left, right) -> Integer.compare(left.partition(), right.partition()));
            for (TopicPartition partition : partitions) {
                List<String> partitionLog = log.getOrDefault(partition, List.of());
                List<ConsumerRecord<Object, Object>> fetched = new ArrayList<>();
                long limit = Math.min(partitionLog.size(), position(partition) + (long) maxRecordsPerPoll);
                for (long offset = position(partition); offset < limit; offset++) {
                    fetched.add(new ConsumerRecord<>(
                            TOPIC, partition.partition(), offset, null, partitionLog.get((int) offset)));
                }
                if (!fetched.isEmpty()) {
                    records.put(partition, fetched);
                    long next = fetched.get(fetched.size() - 1).offset() + 1;
                    nextOffsets.put(partition, new OffsetAndMetadata(next));
                    super.seek(partition, next);
                }
            }
            if (records.isEmpty()) {
                LockSupport.parkNanos(TimeUnit.MILLISECONDS.toNanos(10));
            }
            return new ConsumerRecords<>(records, nextOffsets);
        }

        @Override
        public synchronized void commitSync(Map<TopicPartition, OffsetAndMetadata> offsets) {
            super.commitSync(offsets);
            applyPendingCommits();
            committed.putAll(offsets);
        }

        @Override
        public synchronized void commitSync(Map<TopicPartition, OffsetAndMetadata> offsets, Duration timeout) {
            commitSync(offsets);
        }

        @Override
        public synchronized void commitAsync(
                Map<TopicPartition, OffsetAndMetadata> offsets, OffsetCommitCallback callback) {
            super.commitAsync(offsets, callback);
            if (delayCommitApply.get()) {
                pendingCommits.putAll(offsets);
            } else {
                committed.putAll(offsets);
            }
            if (callback != null) {
                callback.onComplete(offsets, null);
            }
        }

        private void applyPendingCommits() {
            committed.putAll(pendingCommits);
            pendingCommits.clear();
        }

        @Override
        public synchronized Map<TopicPartition, OffsetAndMetadata> committed(Set<TopicPartition> partitions) {
            if (timeoutCommitted.compareAndSet(true, false)) {
                throw new TimeoutException("Simulated committed() timeout");
            }
            Map<TopicPartition, OffsetAndMetadata> answer = new HashMap<>();
            for (TopicPartition partition : partitions) {
                answer.put(partition, committed.get(partition));
            }
            return answer;
        }

        @Override
        public synchronized Map<TopicPartition, OffsetAndMetadata> committed(
                Set<TopicPartition> partitions, Duration timeout) {
            return committed(partitions);
        }
    }

    /**
     * In-memory resume strategy whose cache stores the last successful offset of each partition. The Kafka adapter
     * seeks to that offset, so the last successful record is read again.
     */
    private static final class InMemoryKafkaResumeStrategy implements ResumeStrategy {
        private final ResumeCache<Object> cache = TransientResumeStrategy.createSimpleCache();
        private final ResumeStrategyConfiguration configuration = new ResumeStrategyConfiguration() {
            @Override
            public String resumeStrategyService() {
                return "transient-resume-strategy";
            }
        };
        private ResumeAdapter adapter;

        InMemoryKafkaResumeStrategy() {
            configuration.setResumeCache(cache);
        }

        @Override
        public void setAdapter(ResumeAdapter adapter) {
            this.adapter = adapter;
        }

        @Override
        public ResumeAdapter getAdapter() {
            return adapter;
        }

        @Override
        public <T extends Resumable> void updateLastOffset(T offset) {
            Object key = offset.getOffsetKey().getValue();
            String[] parts = String.valueOf(key).split("/");
            TopicPartition partition = new TopicPartition(parts[0], Integer.parseInt(parts[1]));
            Object value = offset.getLastOffset().getValue();
            cache.add(partition, value instanceof Long l ? l : Long.valueOf(String.valueOf(value)));
        }

        @Override
        public <T extends Resumable> void updateLastOffset(T offset, UpdateCallBack updateCallBack) {
            updateLastOffset(offset);
            if (updateCallBack != null) {
                updateCallBack.onUpdate(null);
            }
        }

        @Override
        public void updateLastOffset(OffsetKey<?> offsetKey, Offset<?> offset) {
            // the route updates through the Resumable of the exchange
        }

        @Override
        public void updateLastOffset(OffsetKey<?> offsetKey, Offset<?> offset, UpdateCallBack updateCallBack) {
            updateLastOffset(offsetKey, offset);
        }

        @Override
        public void setResumeStrategyConfiguration(ResumeStrategyConfiguration resumeStrategyConfiguration) {
            // the cache is set in the constructor
        }

        @Override
        public ResumeStrategyConfiguration getResumeStrategyConfiguration() {
            return configuration;
        }

        @Override
        public void start() {
            // no-op
        }

        @Override
        public void stop() {
            // no-op
        }
    }
}
