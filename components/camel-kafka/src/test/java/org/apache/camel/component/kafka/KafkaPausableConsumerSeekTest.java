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
import java.util.Collection;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Properties;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.locks.LockSupport;

import org.apache.camel.BindToRegistry;
import org.apache.camel.builder.RouteBuilder;
import org.apache.camel.component.kafka.consumer.errorhandler.KafkaConsumerListener;
import org.apache.camel.component.mock.MockEndpoint;
import org.apache.camel.test.junit6.CamelTestSupport;
import org.apache.camel.test.junit6.TestExecutionConfiguration;
import org.apache.kafka.clients.consumer.Consumer;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.apache.kafka.clients.consumer.ConsumerRecords;
import org.apache.kafka.clients.consumer.MockConsumer;
import org.apache.kafka.clients.producer.Producer;
import org.apache.kafka.common.TopicPartition;
import org.junit.jupiter.api.Test;

import static org.awaitility.Awaitility.await;

/**
 * The pausable EIP with a {@link KafkaConsumerListener}: after a pause, the consumer continues with the first record
 * that it did not process, so every record is processed exactly once. Uses a {@link MockConsumer} instead of a broker.
 */
class KafkaPausableConsumerSeekTest extends CamelTestSupport {

    private static final String TOPIC = "pausable-seek";
    private static final TopicPartition PARTITION_0 = new TopicPartition(TOPIC, 0);
    private static final TopicPartition PARTITION_1 = new TopicPartition(TOPIC, 1);

    private final CountingMockConsumer mockConsumer = new CountingMockConsumer();
    private final AtomicBoolean canContinue = new AtomicBoolean(true);
    private final AtomicBoolean failNextB = new AtomicBoolean();
    private final AtomicBoolean failNext = new AtomicBoolean();

    @BindToRegistry("mockFactory")
    private final KafkaClientFactory factory = new KafkaClientFactory() {
        @Override
        public Producer getProducer(Properties kafkaProps) {
            throw new UnsupportedOperationException();
        }

        @Override
        public Consumer getConsumer(Properties kafkaProps) {
            return mockConsumer;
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
    void testPausedPollIsProcessedOnceAfterResume() throws Exception {
        startRoute();
        MockEndpoint mock = getMockEndpoint("mock:result");
        mock.expectedBodiesReceived("z");
        mockConsumer.addRecord(new ConsumerRecord<>(TOPIC, 0, 0, null, "z"));
        mock.assertIsSatisfied();

        // the check fails after the poll that returns a, b and c: the records of that poll are not processed
        int poll = addInOnePoll(() -> canContinue.set(false),
                new ConsumerRecord<>(TOPIC, 0, 1, null, "a"),
                new ConsumerRecord<>(TOPIC, 0, 2, null, "b"),
                new ConsumerRecord<>(TOPIC, 1, 0, null, "c"));
        await().atMost(20, TimeUnit.SECONDS).until(() -> mockConsumer.polls.get() > poll);

        // after the resume the consumer continues with a and c: not again from z, and without losing a, b or c
        mock.reset();
        mock.expectedBodiesReceivedInAnyOrder("a", "b", "c");
        mock.setAssertPeriod(500);
        canContinue.set(true);
        mock.assertIsSatisfied();
    }

    @Test
    void testFailedRecordIsProcessedAgainAfterResume() throws Exception {
        startRoute();
        MockEndpoint mock = getMockEndpoint("mock:result");
        mock.expectedBodiesReceived("z");
        mockConsumer.addRecord(new ConsumerRecord<>(TOPIC, 0, 0, null, "z"));
        mock.assertIsSatisfied();

        // b fails once: the consumer continues with b, not again from z, and does not lose c
        mock.reset();
        mock.expectedBodiesReceived("a", "b", "c");
        mock.setAssertPeriod(500);
        addInOnePoll(() -> failNextB.set(true),
                new ConsumerRecord<>(TOPIC, 0, 1, null, "a"),
                new ConsumerRecord<>(TOPIC, 0, 2, null, "b"),
                new ConsumerRecord<>(TOPIC, 0, 3, null, "c"));
        mock.assertIsSatisfied();
    }

    @Test
    void testPartitionAfterFailedRecordIsProcessedOnceAfterResume() throws Exception {
        startRoute();
        MockEndpoint mock = getMockEndpoint("mock:result");
        mock.expectedBodiesReceived("z");
        mockConsumer.addRecord(new ConsumerRecord<>(TOPIC, 0, 0, null, "z"));
        mock.assertIsSatisfied();

        // the first record of the poll fails once, whichever partition the poll returns first: the records of the other
        // partition come after it, and are not lost
        mock.reset();
        mock.expectedBodiesReceivedInAnyOrder("a", "b", "c", "d");
        mock.setAssertPeriod(500);
        addInOnePoll(() -> failNext.set(true),
                new ConsumerRecord<>(TOPIC, 0, 1, null, "a"),
                new ConsumerRecord<>(TOPIC, 0, 2, null, "b"),
                new ConsumerRecord<>(TOPIC, 1, 0, null, "c"),
                new ConsumerRecord<>(TOPIC, 1, 1, null, "d"));
        mock.assertIsSatisfied();
    }

    /**
     * Runs the task and adds the records in the same poll, so that this poll returns all the records.
     */
    @SafeVarargs
    private int addInOnePoll(Runnable task, ConsumerRecord<Object, Object>... records) {
        AtomicInteger poll = new AtomicInteger(-1);
        mockConsumer.schedulePollTask(() -> {
            task.run();
            for (ConsumerRecord<Object, Object> record : records) {
                mockConsumer.addRecord(record);
            }
            poll.set(mockConsumer.polls.get());
        });
        await().atMost(20, TimeUnit.SECONDS).until(() -> poll.get() >= 0);
        return poll.get();
    }

    private void startRoute() throws Exception {
        mockConsumer.updateBeginningOffsets(Map.of(PARTITION_0, 0L, PARTITION_1, 0L));
        mockConsumer.schedulePollTask(() -> mockConsumer.rebalance(List.of(PARTITION_0, PARTITION_1)));
        context.addRoutes(new RouteBuilder() {
            @Override
            public void configure() {
                from("kafka:" + TOPIC + "?brokers=localhost:9092&kafkaClientFactory=#mockFactory&groupId=test&pollTimeoutMs=10")
                        .routeId("kafka")
                        .pausable(new KafkaConsumerListener(), o -> canContinue.get())
                        .process(exchange -> {
                            if ("b".equals(exchange.getMessage().getBody()) && failNextB.compareAndSet(true, false)) {
                                throw new IllegalStateException("b fails once");
                            }
                            if (failNext.compareAndSet(true, false)) {
                                throw new IllegalStateException("the first record fails once");
                            }
                        })
                        .to("mock:result");
            }
        });
        context.start();
        await().atMost(20, TimeUnit.SECONDS).until(() -> mockConsumer.assignment().contains(PARTITION_0));
    }

    /**
     * A {@link MockConsumer} that, like a broker, returns the records again after a seek back: the plain mock forgets
     * the records that a poll returned.
     */
    private static final class CountingMockConsumer extends MockConsumer<Object, Object> {

        private final AtomicInteger polls = new AtomicInteger();
        private final Map<TopicPartition, List<ConsumerRecord<Object, Object>>> returned = new HashMap<>();

        CountingMockConsumer() {
            super("earliest");
        }

        @Override
        public synchronized ConsumerRecords<Object, Object> poll(Duration timeout) {
            // counted before the poll: a poll that starts has seen the end of the processing of the previous one
            polls.incrementAndGet();
            ConsumerRecords<Object, Object> records = super.poll(timeout);
            for (TopicPartition partition : records.partitions()) {
                returned.computeIfAbsent(partition, p -> new ArrayList<>()).addAll(records.records(partition));
            }
            if (records.isEmpty()) {
                // a real consumer waits up to the poll timeout when there is nothing to fetch
                LockSupport.parkNanos(TimeUnit.MILLISECONDS.toNanos(10));
            }
            return records;
        }

        @Override
        public synchronized void seek(TopicPartition partition, long offset) {
            super.seek(partition, offset);
            returnAgainFrom(partition, offset);
        }

        @Override
        public synchronized void seekToBeginning(Collection<TopicPartition> partitions) {
            super.seekToBeginning(partitions);
            partitions.forEach(partition -> returnAgainFrom(partition, 0));
        }

        private void returnAgainFrom(TopicPartition partition, long offset) {
            List<ConsumerRecord<Object, Object>> records = returned.getOrDefault(partition, new ArrayList<>());
            records.stream().filter(r -> r.offset() >= offset).forEach(this::addRecord);
            records.removeIf(r -> r.offset() >= offset);
        }

        @Override
        public synchronized void close() {
            // keep the mock usable: a stopped route closes the consumer
        }
    }
}
