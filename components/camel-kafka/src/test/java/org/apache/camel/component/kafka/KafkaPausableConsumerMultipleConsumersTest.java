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
import java.util.ConcurrentModificationException;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Properties;
import java.util.Set;
import java.util.concurrent.CopyOnWriteArrayList;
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
import org.apache.logging.log4j.Level;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.core.LogEvent;
import org.apache.logging.log4j.core.Logger;
import org.apache.logging.log4j.core.appender.AbstractAppender;
import org.apache.logging.log4j.core.config.Property;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import static org.awaitility.Awaitility.await;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNotSame;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * The pausable EIP with {@code consumersCount=2} (CAMEL-29111): each consumer thread must pause, resume and seek its
 * own Kafka consumer. The mock consumers enforce the thread affinity of the real Kafka consumer, so a listener that is
 * shared between the threads fails here as it does with a broker. Uses {@link MockConsumer}s instead of a broker.
 */
class KafkaPausableConsumerMultipleConsumersTest extends CamelTestSupport {

    private static final String TOPIC = "pausable-multiple-consumers";
    private static final TopicPartition PARTITION_0 = new TopicPartition(TOPIC, 0);
    private static final TopicPartition PARTITION_1 = new TopicPartition(TOPIC, 1);

    private final List<ThreadCheckingMockConsumer> mockConsumers = new CopyOnWriteArrayList<>();
    private final AtomicBoolean canContinue = new AtomicBoolean(true);
    // when set before the route starts, the poll that assigns the partition also returns the records, so a failing
    // check pauses the consumer with records polled and the listener must seek back over them
    private volatile boolean recordsInFirstPoll;
    private final List<String> warnings = new CopyOnWriteArrayList<>();
    private final Logger logger = (Logger) LogManager.getLogger(KafkaConsumer.class);
    private final AbstractAppender appender = new AbstractAppender(
            "KafkaPausableConsumerMultipleConsumersTest", null, null, true, Property.EMPTY_ARRAY) {
        @Override
        public void append(LogEvent event) {
            if (event.getLevel().isMoreSpecificThan(Level.WARN)) {
                warnings.add(event.getMessage().getFormattedMessage());
            }
        }
    };

    @BeforeEach
    void captureWarnings() {
        appender.start();
        logger.addAppender(appender);
    }

    @AfterEach
    void stopCapture() {
        logger.removeAppender(appender);
        appender.stop();
    }

    @BindToRegistry("mockFactory")
    private final KafkaClientFactory factory = new KafkaClientFactory() {
        @Override
        public Producer getProducer(Properties kafkaProps) {
            throw new UnsupportedOperationException();
        }

        @Override
        public synchronized Consumer getConsumer(Properties kafkaProps) {
            TopicPartition partition = mockConsumers.isEmpty() ? PARTITION_0 : PARTITION_1;
            ThreadCheckingMockConsumer consumer = new ThreadCheckingMockConsumer(partition);
            consumer.updateBeginningOffsets(Map.of(partition, 0L));
            consumer.schedulePollTask(() -> {
                consumer.rebalance(List.of(partition));
                if (recordsInFirstPoll) {
                    addRecords(consumer);
                }
            });
            mockConsumers.add(consumer);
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
    void testRecordsOfBothConsumersAreProcessedWhenCheckPasses() throws Exception {
        startRoute();
        MockEndpoint mock = getMockEndpoint("mock:result");
        mock.expectedBodiesReceivedInAnyOrder("a0", "a1", "a2", "a3", "b0", "b1", "b2", "b3");
        addRecords();
        mock.assertIsSatisfied();
    }

    @Test
    void testRecordsOfBothConsumersAreProcessedOnceAfterPauseAndResume() throws Exception {
        canContinue.set(false);
        recordsInFirstPoll = true;
        startRoute();
        MockEndpoint mock = getMockEndpoint("mock:result");
        mock.expectedMessageCount(0);
        // both consumers polled the records, paused and sought back over them: no record is processed while the
        // check fails, and none is lost, so every record is processed once after the resume
        await().atMost(20, TimeUnit.SECONDS)
                .until(() -> mockConsumers.stream()
                        .allMatch(consumer -> consumer.paused && consumer.soughtBack));
        mock.assertIsSatisfied();

        mock.reset();
        mock.expectedBodiesReceivedInAnyOrder("a0", "a1", "a2", "a3", "b0", "b1", "b2", "b3");
        mock.setAssertPeriod(500);
        canContinue.set(true);
        mock.assertIsSatisfied();
    }

    @Test
    void testSuppliedSubclassRunsItselfWithOneConsumer() throws Exception {
        CountingListener listener = new CountingListener(new AtomicInteger());
        startRoute(listener, 1);
        MockEndpoint mock = getMockEndpoint("mock:result");
        mock.expectedBodiesReceivedInAnyOrder("a0", "a1", "a2", "a3");
        addRecords();
        mock.assertIsSatisfied();
        // with consumersCount=1 the supplied instance itself runs, as before CAMEL-29111
        assertTrue(listener.afterConsumeCalls.get() > 0, "the supplied subclass instance must run");
        assertNotNull(listener.getConsumer(), "the consumer of the thread is set on the supplied instance");
    }

    @Test
    void testSuppliedListenerRunsItselfAgainAfterRouteRestart() throws Exception {
        CountingListener listener = new CountingListener(new AtomicInteger());
        startRoute(listener, 1);
        MockEndpoint mock = getMockEndpoint("mock:result");
        mock.expectedBodiesReceivedInAnyOrder("a0", "a1", "a2", "a3");
        addRecords();
        mock.assertIsSatisfied();
        assertSame(mockConsumers.get(0), listener.getConsumer());

        // stopping the route releases the supplied listener, so the restarted route works with the supplied
        // instance itself again: a listener that is still marked in use would be copied, and a subclass that does
        // not override newInstance() would then fail the startup
        context.getRouteController().stopRoute("kafka");
        int callsBeforeRestart = listener.afterConsumeCalls.get();
        context.getRouteController().startRoute("kafka");
        await().atMost(20, TimeUnit.SECONDS)
                .until(() -> mockConsumers.size() == 2
                        && mockConsumers.stream().allMatch(consumer -> consumer.assigned));
        mock.reset();
        mock.expectedBodiesReceivedInAnyOrder("b0", "b1", "b2", "b3");
        addRecords(mockConsumers.get(1));
        mock.assertIsSatisfied();
        assertTrue(listener.afterConsumeCalls.get() > callsBeforeRestart,
                "the supplied instance itself must run again after the restart");
        assertSame(mockConsumers.get(1), listener.getConsumer(),
                "the consumer of the restarted route is set on the supplied instance, not on a copy");
    }

    @Test
    void testSubclassWithoutNewInstanceFailsStartupWithMultipleConsumers() throws Exception {
        context.addRoutes(routeBuilder(new CountingListener(new AtomicInteger()), 2));
        Exception failure = assertThrows(Exception.class, () -> context.start());
        StringBuilder messages = new StringBuilder();
        for (Throwable cause = failure; cause != null; cause = cause.getCause()) {
            messages.append(cause.getMessage()).append('\n');
        }
        assertTrue(messages.toString().contains("must override")
                && messages.toString().contains("newInstance()"),
                "startup must tell the user to override newInstance(), but was: " + messages);
        assertEquals(0, mockConsumers.size(), "no consumer thread must start when the listener cannot be copied");
    }

    @Test
    void testSubclassWithNewInstanceRunsAsCopiesWithMultipleConsumers() throws Exception {
        AtomicInteger newInstanceCalls = new AtomicInteger();
        CopyingListener listener = new CopyingListener(newInstanceCalls);
        startRoute(listener, 2);
        MockEndpoint mock = getMockEndpoint("mock:result");
        mock.expectedBodiesReceivedInAnyOrder("a0", "a1", "a2", "a3", "b0", "b1", "b2", "b3");
        addRecords();
        mock.assertIsSatisfied();
        assertEquals(2, newInstanceCalls.get(), "one new instance per consumer thread");
        assertTrue(listener.afterConsumeCalls.get() > 0, "the copies of the subclass must run");
    }

    @Test
    void testSharedListenerBeanLosesNoRecords() throws Exception {
        // a listener bean shared by two routes holds one check, so the routes may not run with their own check (a WARN
        // is logged), but no record must be lost
        canContinue.set(false);
        recordsInFirstPoll = true;
        KafkaConsumerListener shared = new KafkaConsumerListener();
        context.addRoutes(new RouteBuilder() {
            @Override
            public void configure() {
                from("kafka:" + TOPIC
                     + "?brokers=localhost:9092&kafkaClientFactory=#mockFactory&groupId=test-first&pollTimeoutMs=10")
                        .routeId("kafka-first")
                        .pausable(shared, o -> true)
                        .to("mock:result");
                from("kafka:" + TOPIC
                     + "?brokers=localhost:9092&kafkaClientFactory=#mockFactory&groupId=test-second&pollTimeoutMs=10")
                        .routeId("kafka-second")
                        .pausable(shared, o -> canContinue.get())
                        .to("mock:result");
            }
        });
        context.start();
        await().atMost(20, TimeUnit.SECONDS)
                .until(() -> mockConsumers.size() == 2
                        && mockConsumers.stream().allMatch(consumer -> consumer.assigned));
        MockEndpoint mock = getMockEndpoint("mock:result");
        mock.expectedMessageCount(0);
        // both consumers polled the records, paused and sought back over them, so the seek back where records used
        // to be lost is exercised before the check passes
        await().atMost(20, TimeUnit.SECONDS)
                .until(() -> mockConsumers.stream()
                        .allMatch(consumer -> consumer.paused && consumer.soughtBack));
        mock.assertIsSatisfied();

        mock.reset();
        mock.expectedBodiesReceivedInAnyOrder("a0", "a1", "a2", "a3", "b0", "b1", "b2", "b3");
        mock.setAssertPeriod(500);
        canContinue.set(true);
        mock.assertIsSatisfied();
    }

    @Test
    void testSharedListenerBeanWarnsWhenBothRoutesHaveMultipleConsumers() throws Exception {
        // the WARN about a shared bean must not depend on consumersCount: with two consumer threads each, neither
        // route works with the bean itself, but both copies still get the check of the route created last
        startTwoRoutesSharingOneListener(2, 2);
        assertEquals(1, sharedBeanWarnings(), "one WARN for the shared bean: " + warnings);
    }

    @Test
    void testSharedListenerBeanWarnsWhenOnlyOneRouteHasMultipleConsumers() throws Exception {
        startTwoRoutesSharingOneListener(1, 2);
        assertEquals(1, sharedBeanWarnings(), "one WARN for the shared bean: " + warnings);
    }

    @Test
    void testEqualButDistinctListenersEachRunThemselvesWithOneConsumer() throws Exception {
        // the in-use claim is on the instance: two distinct instances that are equal() to each other are not the same
        // bean, so each route works with its own supplied instance instead of a copy (a copy of this subclass, which
        // does not override newInstance(), would fail the startup)
        EqualListener first = new EqualListener(new AtomicInteger());
        EqualListener second = new EqualListener(new AtomicInteger());
        assertEquals(first, second);
        context.addRoutes(new RouteBuilder() {
            @Override
            public void configure() {
                from("kafka:" + TOPIC
                     + "?brokers=localhost:9092&kafkaClientFactory=#mockFactory&groupId=test-first&pollTimeoutMs=10")
                        .routeId("kafka-first")
                        .pausable(first, o -> true)
                        .to("mock:result");
                from("kafka:" + TOPIC
                     + "?brokers=localhost:9092&kafkaClientFactory=#mockFactory&groupId=test-second&pollTimeoutMs=10")
                        .routeId("kafka-second")
                        .pausable(second, o -> true)
                        .to("mock:result");
            }
        });
        context.start();
        await().atMost(20, TimeUnit.SECONDS)
                .until(() -> mockConsumers.size() == 2
                        && mockConsumers.stream().allMatch(consumer -> consumer.assigned));
        MockEndpoint mock = getMockEndpoint("mock:result");
        mock.expectedBodiesReceivedInAnyOrder("a0", "a1", "a2", "a3", "b0", "b1", "b2", "b3");
        addRecords();
        mock.assertIsSatisfied();
        assertTrue(first.afterConsumeCalls.get() > 0, "the first supplied instance itself must run");
        assertTrue(second.afterConsumeCalls.get() > 0, "the second supplied instance itself must run");
        assertNotNull(first.getConsumer());
        assertNotNull(second.getConsumer());
        assertNotSame(first.getConsumer(), second.getConsumer(),
                "each supplied instance works with the consumer of its own route");
    }

    private void startTwoRoutesSharingOneListener(int firstConsumersCount, int secondConsumersCount) throws Exception {
        KafkaConsumerListener shared = new KafkaConsumerListener();
        context.addRoutes(new RouteBuilder() {
            @Override
            public void configure() {
                from("kafka:" + TOPIC
                     + "?brokers=localhost:9092&kafkaClientFactory=#mockFactory&groupId=test-first&pollTimeoutMs=10"
                     + "&consumersCount=" + firstConsumersCount)
                        .routeId("kafka-first")
                        .pausable(shared, o -> true)
                        .to("mock:result");
                from("kafka:" + TOPIC
                     + "?brokers=localhost:9092&kafkaClientFactory=#mockFactory&groupId=test-second&pollTimeoutMs=10"
                     + "&consumersCount=" + secondConsumersCount)
                        .routeId("kafka-second")
                        .pausable(shared, o -> true)
                        .to("mock:result");
            }
        });
        context.start();
        await().atMost(20, TimeUnit.SECONDS)
                .until(() -> mockConsumers.size() == firstConsumersCount + secondConsumersCount
                        && mockConsumers.stream().allMatch(consumer -> consumer.assigned));
    }

    private long sharedBeanWarnings() {
        return warnings.stream()
                .filter(message -> message.contains("KafkaConsumerListener bean is shared with another route"))
                .count();
    }

    private void addRecords() {
        for (ThreadCheckingMockConsumer consumer : mockConsumers) {
            addRecords(consumer);
        }
    }

    private void addRecords(ThreadCheckingMockConsumer consumer) {
        String prefix = consumer.partition.partition() == 0 ? "a" : "b";
        for (int i = 0; i < 4; i++) {
            consumer.addRecord(new ConsumerRecord<>(TOPIC, consumer.partition.partition(), i, null, prefix + i));
        }
    }

    private void startRoute() throws Exception {
        startRoute(new KafkaConsumerListener(), 2);
    }

    private void startRoute(KafkaConsumerListener listener, int consumersCount) throws Exception {
        context.addRoutes(routeBuilder(listener, consumersCount));
        context.start();
        // every consumer thread created its consumer and got its partition, so every thread called setConsumer on
        // its listener before any record is added
        await().atMost(20, TimeUnit.SECONDS)
                .until(() -> mockConsumers.size() == consumersCount
                        && mockConsumers.stream().allMatch(consumer -> consumer.assigned));
    }

    private RouteBuilder routeBuilder(KafkaConsumerListener listener, int consumersCount) {
        return new RouteBuilder() {
            @Override
            public void configure() {
                from("kafka:" + TOPIC
                     + "?brokers=localhost:9092&kafkaClientFactory=#mockFactory&groupId=test&pollTimeoutMs=10"
                     + "&consumersCount=" + consumersCount)
                        .routeId("kafka")
                        .pausable(listener, o -> canContinue.get())
                        .to("mock:result");
            }
        };
    }

    /**
     * A subclass that does not override {@code newInstance()}: it runs itself with one consumer, and cannot be copied.
     */
    private static class CountingListener extends KafkaConsumerListener {
        final AtomicInteger afterConsumeCalls;

        CountingListener(AtomicInteger afterConsumeCalls) {
            this.afterConsumeCalls = afterConsumeCalls;
        }

        @Override
        public boolean afterConsume(Object polled) {
            afterConsumeCalls.incrementAndGet();
            return super.afterConsume(polled);
        }
    }

    /**
     * A subclass whose instances are all {@code equal()} to each other and share one {@code hashCode()}: distinct
     * instances must still not be mistaken for one shared bean.
     */
    private static final class EqualListener extends CountingListener {
        EqualListener(AtomicInteger afterConsumeCalls) {
            super(afterConsumeCalls);
        }

        @Override
        public boolean equals(Object other) {
            return other instanceof EqualListener;
        }

        @Override
        public int hashCode() {
            return 42;
        }
    }

    /**
     * A subclass that overrides only {@code newInstance()} to return a new instance of its own type: it does not set
     * the check on the new instance, {@code copy()} of the base class carries the check over.
     */
    private static final class CopyingListener extends CountingListener {
        private final AtomicInteger newInstanceCalls;

        CopyingListener(AtomicInteger newInstanceCalls) {
            super(new AtomicInteger());
            this.newInstanceCalls = newInstanceCalls;
        }

        private CopyingListener(AtomicInteger newInstanceCalls, AtomicInteger afterConsumeCalls) {
            super(afterConsumeCalls);
            this.newInstanceCalls = newInstanceCalls;
        }

        @Override
        protected KafkaConsumerListener newInstance() {
            newInstanceCalls.incrementAndGet();
            return new CopyingListener(newInstanceCalls, afterConsumeCalls);
        }
    }

    /**
     * A {@link MockConsumer} that, like the real Kafka consumer, refuses to be used from a thread other than the one
     * that polls it, and that returns the records again after a seek back.
     */
    private static final class ThreadCheckingMockConsumer extends MockConsumer<Object, Object> {

        private final TopicPartition partition;
        private final Map<TopicPartition, List<ConsumerRecord<Object, Object>>> returned = new HashMap<>();
        private volatile Thread owner;
        private volatile boolean assigned;
        private volatile boolean paused;
        private volatile boolean soughtBack;

        ThreadCheckingMockConsumer(TopicPartition partition) {
            super("earliest");
            this.partition = partition;
        }

        private void checkThread() {
            Thread current = Thread.currentThread();
            if (owner != null && owner != current) {
                throw new ConcurrentModificationException(
                        "KafkaConsumer is not safe for multi-threaded access: " + partition
                                                          + " is polled by " + owner.getName()
                                                          + " but used by " + current.getName());
            }
        }

        @Override
        public synchronized ConsumerRecords<Object, Object> poll(Duration timeout) {
            owner = Thread.currentThread();
            ConsumerRecords<Object, Object> records = super.poll(timeout);
            assigned = !assignment().isEmpty();
            for (TopicPartition tp : records.partitions()) {
                returned.computeIfAbsent(tp, p -> new ArrayList<>()).addAll(records.records(tp));
            }
            if (records.isEmpty()) {
                // a real consumer waits up to the poll timeout when there is nothing to fetch
                LockSupport.parkNanos(TimeUnit.MILLISECONDS.toNanos(10));
            }
            return records;
        }

        @Override
        public synchronized Set<TopicPartition> assignment() {
            checkThread();
            return super.assignment();
        }

        @Override
        public synchronized void pause(Collection<TopicPartition> partitions) {
            checkThread();
            paused = true;
            super.pause(partitions);
        }

        @Override
        public synchronized void resume(Collection<TopicPartition> partitions) {
            checkThread();
            paused = false;
            super.resume(partitions);
        }

        @Override
        public synchronized void seek(TopicPartition tp, long offset) {
            checkThread();
            List<ConsumerRecord<Object, Object>> records = returned.getOrDefault(tp, new ArrayList<>());
            // a seek over records a poll already returned is the listener seeking back; a seek when the partition is
            // assigned happens before any record was returned
            if (records.stream().anyMatch(r -> r.offset() >= offset)) {
                soughtBack = true;
            }
            super.seek(tp, offset);
            records.stream().filter(r -> r.offset() >= offset).forEach(this::addRecord);
            records.removeIf(r -> r.offset() >= offset);
        }

        @Override
        public synchronized void close() {
            // keep the mock usable: a stopped route closes the consumer
        }
    }
}
