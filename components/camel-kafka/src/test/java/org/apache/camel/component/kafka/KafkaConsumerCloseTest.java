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

import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Proxy;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Properties;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.locks.LockSupport;
import java.util.function.Supplier;

import org.apache.camel.BindToRegistry;
import org.apache.camel.ServiceStatus;
import org.apache.camel.builder.RouteBuilder;
import org.apache.camel.test.junit6.CamelTestSupport;
import org.apache.camel.test.junit6.TestExecutionConfiguration;
import org.apache.kafka.clients.consumer.CloseOptions;
import org.apache.kafka.clients.consumer.Consumer;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.apache.kafka.clients.consumer.ConsumerRecords;
import org.apache.kafka.clients.consumer.MockConsumer;
import org.apache.kafka.clients.producer.Producer;
import org.apache.kafka.common.KafkaException;
import org.apache.kafka.common.TopicPartition;
import org.junit.jupiter.api.Test;

import static org.awaitility.Awaitility.await;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * How the Kafka consumer is closed (CAMEL-28444): on stop with close(CloseOptions) bounded by commitTimeoutMs, when the
 * consumer class implements it at the same level as close(), otherwise with close(); on a reconnect always with
 * close(), as before. Uses {@link MockConsumer} instead of a broker.
 */
class KafkaConsumerCloseTest extends CamelTestSupport {

    private static final String TOPIC = "close";
    private static final TopicPartition PARTITION = new TopicPartition(TOPIC, 0);
    private static final long COMMIT_TIMEOUT_MS = 1234;

    private final List<Consumer<Object, Object>> consumers = new CopyOnWriteArrayList<>();
    private volatile Supplier<Consumer<Object, Object>> consumerSupplier;

    @BindToRegistry("mockFactory")
    private final KafkaClientFactory factory = new KafkaClientFactory() {
        @Override
        public Producer getProducer(Properties kafkaProps) {
            throw new UnsupportedOperationException();
        }

        @Override
        public Consumer getConsumer(Properties kafkaProps) {
            Consumer<Object, Object> consumer = consumerSupplier.get();
            consumers.add(consumer);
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
    void testCanCloseWithTimeout() {
        assertTrue(KafkaFetchRecords.canCloseWithTimeout(org.apache.kafka.clients.consumer.KafkaConsumer.class));
        assertTrue(KafkaFetchRecords.canCloseWithTimeout(MockConsumer.class));
        assertTrue(KafkaFetchRecords.canCloseWithTimeout(TrackingMockConsumer.class));
        assertTrue(KafkaFetchRecords.canCloseWithTimeout(CloseOptionsOnlyMockConsumer.class));
        // a subclass that releases its own resources in close(): KafkaConsumer does not call close() from
        // close(CloseOptions), so its close() must be called
        assertFalse(KafkaFetchRecords.canCloseWithTimeout(CloseOnlyMockConsumer.class));
        // a wrapper compiled against kafka-clients older than 4.1 (such as the TracingConsumer of Brave): the
        // close(CloseOptions) that it gets is the abstract method of Consumer
        assertFalse(KafkaFetchRecords.canCloseWithTimeout(OldClientConsumer.class));
    }

    @Test
    void testStopClosesWithTimeout() throws Exception {
        consumerSupplier = TrackingMockConsumer::new;
        startRoute("");
        TrackingMockConsumer consumer = (TrackingMockConsumer) awaitAssigned(0);

        context.getRouteController().stopRoute("kafka");

        await().atMost(20, TimeUnit.SECONDS).until(() -> consumer.closeWithOptionsCalls.get() > 0);
        assertEquals(Optional.of(Duration.ofMillis(COMMIT_TIMEOUT_MS)), consumer.closeTimeout);
        assertEquals(0, consumer.closeCalls.get());
    }

    @Test
    void testStopCallsCloseOfConsumerThatOverridesOnlyClose() throws Exception {
        consumerSupplier = CloseOnlyMockConsumer::new;
        startRoute("");
        CloseOnlyMockConsumer consumer = (CloseOnlyMockConsumer) awaitAssigned(0);

        context.getRouteController().stopRoute("kafka");

        await().atMost(20, TimeUnit.SECONDS).until(() -> consumer.closeCalls.get() > 0);
        assertEquals(1, consumer.closeCalls.get());
    }

    @Test
    void testStopFallsBackToCloseOnAbstractMethodError() throws Exception {
        TrackingMockConsumer delegate = new TrackingMockConsumer();
        consumerSupplier = () -> oldClientWrapper(delegate);
        startRoute("");
        awaitAssigned(0);

        context.getRouteController().stopRoute("kafka");

        assertEquals(ServiceStatus.Stopped, context.getRouteController().getRouteStatus("kafka"));
        await().atMost(20, TimeUnit.SECONDS).until(() -> delegate.closeCalls.get() > 0);
        assertEquals(0, delegate.closeWithOptionsCalls.get());
    }

    @Test
    void testReconnectOnPollErrorClosesWithClose() throws Exception {
        consumerSupplier = TrackingMockConsumer::new;
        startRoute("&pollOnError=RECONNECT");
        TrackingMockConsumer first = (TrackingMockConsumer) awaitAssigned(0);

        first.setPollException(new KafkaException("Simulated poll failure"));

        // the route is not stopping: the old consumer is closed with close(), which waits for its pending async
        // commits with the default timeout of the Kafka client, as before
        awaitAssigned(1);
        assertTrue(first.closeCalls.get() > 0, "The old consumer was not closed with close()");
        assertEquals(0, first.closeWithOptionsCalls.get());
    }

    @Test
    void testBreakOnFirstErrorKeepsTheSameConsumer() throws Exception {
        consumerSupplier = TrackingMockConsumer::new;
        AtomicBoolean failed = new AtomicBoolean();
        context.addRoutes(new RouteBuilder() {
            @Override
            public void configure() {
                from(kafkaUri("&autoCommitEnable=false&breakOnFirstError=true&breakOnFirstErrorDelayMs=0"))
                        .routeId("kafka")
                        .process(e -> {
                            failed.set(true);
                            throw new IllegalStateException("Simulated failure");
                        });
            }
        });
        context.start();
        TrackingMockConsumer first = (TrackingMockConsumer) awaitAssigned(0);

        first.addRecord(new ConsumerRecord<>(TOPIC, 0, 0L, null, "fail"));

        await().atMost(20, TimeUnit.SECONDS).until(failed::get);
        await().during(2, TimeUnit.SECONDS).atMost(5, TimeUnit.SECONDS)
                .until(() -> consumers.size() == 1 && first.closeCalls.get() == 0
                        && first.closeWithOptionsCalls.get() == 0);
    }

    private void startRoute(String options) throws Exception {
        context.addRoutes(new RouteBuilder() {
            @Override
            public void configure() {
                from(kafkaUri(options)).routeId("kafka").to("mock:result");
            }
        });
        context.start();
    }

    private static String kafkaUri(String options) {
        return "kafka:" + TOPIC + "?brokers=localhost:9092&kafkaClientFactory=#mockFactory&groupId=test&commitTimeoutMs="
               + COMMIT_TIMEOUT_MS + options;
    }

    private Consumer<Object, Object> awaitAssigned(int index) {
        await().atMost(20, TimeUnit.SECONDS)
                .until(() -> consumers.size() > index && consumers.get(index).assignment().contains(PARTITION));
        return consumers.get(index);
    }

    /**
     * A wrapper of the consumer that does not implement close(CloseOptions), as one that is compiled against
     * kafka-clients older than 4.1: calling it throws AbstractMethodError.
     */
    @SuppressWarnings("unchecked")
    private static Consumer<Object, Object> oldClientWrapper(Consumer<Object, Object> delegate) {
        return (Consumer<Object, Object>) Proxy.newProxyInstance(KafkaConsumerCloseTest.class.getClassLoader(),
                new Class<?>[] { Consumer.class }, (proxy, method, args) -> {
                    if ("close".equals(method.getName()) && method.getParameterCount() == 1
                            && method.getParameterTypes()[0] == CloseOptions.class) {
                        throw new AbstractMethodError("close(CloseOptions) is not implemented");
                    }
                    try {
                        return method.invoke(delegate, args);
                    } catch (InvocationTargetException e) {
                        throw e.getCause();
                    }
                });
    }

    /**
     * A poll that does not spin, as a real consumer waits up to the poll timeout when there is nothing to fetch.
     */
    private abstract static class ParkingMockConsumer extends MockConsumer<Object, Object> {

        ParkingMockConsumer() {
            super("earliest");
            updateBeginningOffsets(Map.of(PARTITION, 0L));
            schedulePollTask(() -> rebalance(List.of(PARTITION)));
        }

        @Override
        public ConsumerRecords<Object, Object> poll(Duration timeout) {
            ConsumerRecords<Object, Object> records = super.poll(timeout);
            if (records.isEmpty()) {
                LockSupport.parkNanos(TimeUnit.MILLISECONDS.toNanos(10));
            }
            return records;
        }
    }

    /**
     * Overrides both close methods: closed with close(CloseOptions) on stop.
     */
    private static final class TrackingMockConsumer extends ParkingMockConsumer {
        final AtomicInteger closeCalls = new AtomicInteger();
        final AtomicInteger closeWithOptionsCalls = new AtomicInteger();
        volatile Optional<Duration> closeTimeout;

        @Override
        public void close() {
            // keep the mock usable: the consumer is closed more than once on a reconnect
            closeCalls.incrementAndGet();
        }

        @Override
        public void close(CloseOptions options) {
            closeTimeout = options.timeout();
            closeWithOptionsCalls.incrementAndGet();
        }
    }

    /**
     * Overrides only close(), as a KafkaConsumer subclass that releases its own resources there.
     */
    private static final class CloseOnlyMockConsumer extends ParkingMockConsumer {
        final AtomicInteger closeCalls = new AtomicInteger();

        @Override
        public void close() {
            closeCalls.incrementAndGet();
        }
    }

    /**
     * Overrides only close(CloseOptions), which MockConsumer.close() calls.
     */
    private static final class CloseOptionsOnlyMockConsumer extends ParkingMockConsumer {
        @Override
        public void close(CloseOptions options) {
            // nothing to release
        }
    }

    /**
     * The shape of a consumer wrapper compiled against kafka-clients older than 4.1: it implements close() but not
     * close(CloseOptions). Abstract, as such a class cannot be compiled against the current client.
     */
    private abstract static class OldClientConsumer implements Consumer<Object, Object> {
        @Override
        public void close() {
            // nothing to release
        }
    }
}
