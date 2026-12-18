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
package org.apache.camel.component.ibm.secrets.manager.vault;

import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.time.Duration;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

import org.apache.camel.impl.DefaultCamelContext;
import org.apache.camel.support.DefaultContextReloadStrategy;
import org.apache.camel.vault.IBMSecretsManagerVaultConfiguration;
import org.apache.kafka.clients.consumer.ConsumerConfig;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.apache.kafka.clients.consumer.ConsumerRecords;
import org.apache.kafka.clients.consumer.KafkaConsumer;
import org.apache.kafka.clients.consumer.OffsetAndMetadata;
import org.apache.kafka.common.TopicPartition;
import org.apache.kafka.common.errors.SaslAuthenticationException;
import org.apache.kafka.common.serialization.StringDeserializer;
import org.apache.logging.log4j.Level;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.core.LogEvent;
import org.apache.logging.log4j.core.Logger;
import org.apache.logging.log4j.core.appender.AbstractAppender;
import org.apache.logging.log4j.core.config.Property;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class IBMEventStreamReloadTriggerTaskTest {

    private static final String TOPIC = "secrets-events";
    private static final String ROTATED = "{\"data\":{\"event_type\":\"secret_rotated\",\"secrets\":"
                                          + "[{\"secret_name\":\"database-password\",\"event_time\":\"2026-10-16T10:00:00Z\"}]}}";

    @ParameterizedTest
    @ValueSource(strings = {
            "not json",
            "{\"data\":{\"secrets\":[]}}",
            "{\"data\":{\"event_type\":\"secret_rotated\"}}" })
    void rotationAfterARecordThatCannotBeReadStillTriggersTheReload(String unreadable) throws Exception {
        ScriptedConsumer scripted = new ScriptedConsumer();
        // an event that the task cannot read, then the rotation of a secret that the task watches
        scripted.addRecord(unreadable);
        scripted.addRecord(ROTATED);

        runTask(scripted, "the record [" + unreadable + "]");
        TopicPartition partition = new TopicPartition(TOPIC, 0);
        assertEquals(List.of(Map.of(partition, new OffsetAndMetadata(1L)), Map.of(partition, new OffsetAndMetadata(2L))),
                scripted.committedOffsets);
    }

    @Test
    void rotationAfterAFailedPollStillTriggersTheReload() throws Exception {
        ScriptedConsumer scripted = new ScriptedConsumer();
        // what KafkaConsumer.poll throws when the broker rejects the credentials; the consumer authenticates again on a
        // later poll, here once the broker accepts them again
        scripted.failNextPoll = new SaslAuthenticationException("Authentication failed: Invalid username or password");
        scripted.addRecord(ROTATED);

        Logger logger = (Logger) LogManager.getLogger(IBMEventStreamReloadTriggerTask.class);
        LogEventCaptor captor = new LogEventCaptor();
        logger.addAppender(captor);
        try {
            runTask(scripted, "a failed poll");
        } finally {
            logger.removeAppender(captor);
        }

        assertEquals(List.of(Map.of(new TopicPartition(TOPIC, 0), new OffsetAndMetadata(1L))), scripted.committedOffsets);
        assertTrue(captor.events.stream()
                .anyMatch(event -> event.getLevel() == Level.WARN
                        && event.getMessage().getFormattedMessage().contains("SaslAuthenticationException")),
                "the failed poll was not logged at WARN");
    }

    @Test
    void failedReloadDoesNotCommitTheKafkaOffset() throws Exception {
        ScriptedConsumer scripted = new ScriptedConsumer();
        scripted.addRecord(ROTATED);
        ScriptedConsumer result = runTask(scripted, "a failed IBM reload", false);
        assertTrue(result.committedOffsets.isEmpty(), "a failed reload must leave the event uncommitted");
        assertEquals(Map.of(new TopicPartition(TOPIC, 0), 0L), result.seekedOffsets,
                "the failed event must be retried by the live consumer");
    }

    @Test
    void failedReloadRewindsOnlyUnprocessedRecordsAcrossPartitions() throws Exception {
        ScriptedConsumer scripted = new ScriptedConsumer();
        TopicPartition completed = new TopicPartition(TOPIC, 0);
        TopicPartition failed = new TopicPartition(TOPIC, 1);
        TopicPartition pending = new TopicPartition(TOPIC, 2);
        Map<TopicPartition, List<ConsumerRecord<String, String>>> batch = new LinkedHashMap<>();
        batch.put(completed, List.of(new ConsumerRecord<>(TOPIC, 0, 3L, "key", "{}")));
        batch.put(failed, List.of(new ConsumerRecord<>(TOPIC, 1, 7L, "key", "{}"),
                new ConsumerRecord<>(TOPIC, 1, 9L, "key", ROTATED),
                new ConsumerRecord<>(TOPIC, 1, 10L, "key", ROTATED)));
        batch.put(pending, List.of(new ConsumerRecord<>(TOPIC, 2, 20L, "key", ROTATED),
                new ConsumerRecord<>(TOPIC, 2, 21L, "key", ROTATED)));
        scripted.batches.add(new ConsumerRecords<>(batch, Map.of()));

        runTask(scripted, "a failed reload in a multi-partition poll", false);

        assertEquals(List.of(Map.of(completed, new OffsetAndMetadata(4L)), Map.of(failed, new OffsetAndMetadata(8L))),
                scripted.committedOffsets);
        assertEquals(Map.of(failed, 9L, pending, 20L), scripted.seekedOffsets);
    }

    @ParameterizedTest
    @ValueSource(booleans = { false, true })
    void failedCommitRewindsAllPendingPartitions(boolean failFirstSeek) throws Exception {
        ScriptedConsumer scripted = new ScriptedConsumer();
        TopicPartition failed = new TopicPartition(TOPIC, 0);
        TopicPartition pending = new TopicPartition(TOPIC, 1);
        Map<TopicPartition, List<ConsumerRecord<String, String>>> batch = new LinkedHashMap<>();
        batch.put(failed, List.of(new ConsumerRecord<>(TOPIC, 0, 5L, "key", ROTATED)));
        batch.put(pending, List.of(new ConsumerRecord<>(TOPIC, 1, 12L, "key", ROTATED)));
        scripted.batches.add(new ConsumerRecords<>(batch, Map.of()));
        scripted.failNextCommit = new IllegalStateException("simulated commit failure");
        if (failFirstSeek) {
            scripted.failNextSeek = new IllegalStateException("simulated seek failure");
        }

        runTask(scripted, "a failed commit in a multi-partition poll");

        assertTrue(scripted.committedOffsets.isEmpty());
        assertEquals(Map.of(failed, 5L, pending, 12L), scripted.seekedOffsets);
    }

    @Test
    void failedReloadSeekFailureDoesNotTerminateTaskThread() throws Exception {
        ScriptedConsumer scripted = new ScriptedConsumer();
        scripted.addRecord(ROTATED);
        scripted.failNextSeek = new IllegalStateException("simulated seek failure");

        ScriptedConsumer result = runTask(scripted, "a failed IBM reload and seek", false);
        assertEquals(Map.of(new TopicPartition(TOPIC, 0), 0L), result.seekedOffsets);
        assertTrue(result.committedOffsets.isEmpty());
    }

    @Test
    void commitFailureSeekFailureDoesNotTerminateTaskThread() throws Exception {
        ScriptedConsumer scripted = new ScriptedConsumer();
        scripted.addRecord(ROTATED);
        scripted.failNextCommit = new IllegalStateException("simulated commit failure");
        scripted.failNextSeek = new IllegalStateException("simulated seek failure");

        ScriptedConsumer result = runTask(scripted, "an IBM commit and seek failure");
        assertTrue(result.committedOffsets.isEmpty());
        assertEquals(Map.of(new TopicPartition(TOPIC, 0), 0L), result.seekedOffsets);
    }

    @Test
    void retryLimitTerminalizesOnlyTheCurrentKafkaRecord() throws Exception {
        try (DefaultCamelContext context = new DefaultCamelContext()) {
            context.getVaultConfiguration().ibmSecretsManager().setRefreshMaxReloadAttempts(2);
            AtomicInteger reloadAttempts = new AtomicInteger();
            context.addService(new DefaultContextReloadStrategy() {
                @Override
                public boolean tryReload(Object source) {
                    reloadAttempts.incrementAndGet();
                    return false;
                }
            });
            context.start();
            IBMEventStreamReloadTriggerTask task = new IBMEventStreamReloadTriggerTask();
            task.setCamelContext(context);
            setField(task, "secrets", "database-password");
            Method onRecord = IBMEventStreamReloadTriggerTask.class.getDeclaredMethod("onRecord",
                    tools.jackson.databind.ObjectMapper.class, ConsumerRecord.class);
            onRecord.setAccessible(true);
            tools.jackson.databind.ObjectMapper mapper
                    = tools.jackson.databind.json.JsonMapper.builderWithJackson2Defaults().build();
            ConsumerRecord<String, String> record = new ConsumerRecord<>(TOPIC, 0, 0L, "key", ROTATED);

            assertFalse((Boolean) onRecord.invoke(task, mapper, record));
            assertTrue((Boolean) onRecord.invoke(task, mapper, record),
                    "the current record is committed only after an explicit terminal-failure decision");
            assertEquals(2, reloadAttempts.get());
            assertEquals(0, task.getFailedReloads());
        }
    }

    @Test
    void matchSecretTrimsTheConfiguredNamesAndSkipsEmptyOnes() throws Exception {
        IBMEventStreamReloadTriggerTask task = new IBMEventStreamReloadTriggerTask();
        Field secrets = IBMEventStreamReloadTriggerTask.class.getDeclaredField("secrets");
        secrets.setAccessible(true);
        secrets.set(task, "alpha,, beta");
        assertTrue(task.matchSecret("beta"));
        assertFalse(task.matchSecret("other"));
    }

    /**
     * Runs the task with the scripted consumer, on its own thread for as long as Camel runs (as the period task
     * scheduler runs it), and checks that the rotation in the scripted records triggers a reload and that the task is
     * still running.
     */
    private static ScriptedConsumer runTask(ScriptedConsumer scripted, String before) throws Exception {
        return runTask(scripted, before, true);
    }

    private static ScriptedConsumer runTask(ScriptedConsumer scripted, String before, boolean reloadSucceeds)
            throws Exception {
        AtomicInteger reloadAttempts = new AtomicInteger();
        ExecutorService executor = Executors.newSingleThreadExecutor();
        try (DefaultCamelContext context = new DefaultCamelContext()) {
            context.addService(new DefaultContextReloadStrategy() {
                @Override
                public boolean tryReload(Object source) {
                    reloadAttempts.incrementAndGet();
                    return reloadSucceeds;
                }
            });
            IBMSecretsManagerVaultConfiguration ibm = context.getVaultConfiguration().ibmSecretsManager();
            // the reload trigger task looks up the IBM properties function, which needs these
            ibm.setToken("api-key");
            ibm.setServiceUrl("https://localhost:9443");
            ibm.setSecrets("database-password");
            ibm.setEventStreamBootstrapServers("localhost:9092");
            ibm.setEventStreamTopic(TOPIC);
            ibm.setEventStreamGroupId("camel");
            ibm.setEventStreamPassword("secret");
            ibm.setEventStreamConsumerPollTimeout(100);
            ibm.setRefreshPeriod(1);
            context.start();

            IBMEventStreamReloadTriggerTask task = new IBMEventStreamReloadTriggerTask();
            task.setCamelContext(context);
            task.start();
            // replace the client that doStart created (it never connected) by the scripted one
            KafkaConsumer<String, String> created = task.kafkaConsumer;
            task.kafkaConsumer = scripted;
            created.close(Duration.ZERO);

            try {
                Future<?> running = executor.submit(task);
                // Wait for the whole batch, including all seeks, before stopping the task.
                assertTrue(scripted.polledAfterBatches.await(10, TimeUnit.SECONDS), "the task did not poll again");
                assertEquals(1, reloadAttempts.get(), "expected one reload attempt after " + before);
                assertFalse(running.isDone(), "the reload trigger task ended while Camel was running");
            } finally {
                task.stop();
            }
            return scripted;
        } finally {
            executor.shutdownNow();
            assertTrue(executor.awaitTermination(10, TimeUnit.SECONDS), "the reload trigger task did not end");
        }
    }

    private static void setField(Object target, String name, Object value) throws Exception {
        Field field = IBMEventStreamReloadTriggerTask.class.getDeclaredField(name);
        field.setAccessible(true);
        field.set(target, value);
    }

    /**
     * A Kafka consumer that is never connected: each poll returns the next queued batch, or no record when none is
     * queued within the poll timeout. A poll can be made to throw once instead.
     */
    private static final class ScriptedConsumer extends KafkaConsumer<String, String> {

        private final BlockingQueue<ConsumerRecords<String, String>> batches = new LinkedBlockingQueue<>();
        private final List<Map<TopicPartition, OffsetAndMetadata>> committedOffsets = new CopyOnWriteArrayList<>();
        private final Map<TopicPartition, Long> seekedOffsets = new LinkedHashMap<>();
        private final CountDownLatch polledAfterBatches = new CountDownLatch(1);
        private volatile RuntimeException failNextPoll;
        private volatile RuntimeException failNextCommit;
        private volatile RuntimeException failNextSeek;
        private long offset;

        ScriptedConsumer() {
            super(Map.of(ConsumerConfig.BOOTSTRAP_SERVERS_CONFIG, "localhost:9092",
                    ConsumerConfig.GROUP_ID_CONFIG, "camel",
                    ConsumerConfig.KEY_DESERIALIZER_CLASS_CONFIG, StringDeserializer.class,
                    ConsumerConfig.VALUE_DESERIALIZER_CLASS_CONFIG, StringDeserializer.class));
        }

        void addRecord(String value) {
            TopicPartition partition = new TopicPartition(TOPIC, 0);
            batches.add(new ConsumerRecords<>(
                    Map.of(partition, List.of(new ConsumerRecord<>(TOPIC, 0, offset++, "key", value))), Map.of()));
        }

        @Override
        public void commitSync(Map<TopicPartition, OffsetAndMetadata> offsets) {
            RuntimeException failure = failNextCommit;
            if (failure != null) {
                failNextCommit = null;
                throw failure;
            }
            committedOffsets.add(Map.copyOf(offsets));
        }

        @Override
        public void seek(TopicPartition partition, long offset) {
            seekedOffsets.put(partition, offset);
            RuntimeException failure = failNextSeek;
            if (failure != null) {
                failNextSeek = null;
                throw failure;
            }
        }

        @Override
        public ConsumerRecords<String, String> poll(Duration timeout) {
            RuntimeException failure = failNextPoll;
            if (failure != null) {
                failNextPoll = null;
                throw failure;
            }
            if (batches.isEmpty()) {
                polledAfterBatches.countDown();
            }
            try {
                ConsumerRecords<String, String> batch = batches.poll(timeout.toMillis(), TimeUnit.MILLISECONDS);
                return batch == null ? ConsumerRecords.empty() : batch;
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                return ConsumerRecords.empty();
            }
        }
    }

    private static final class LogEventCaptor extends AbstractAppender {
        private final List<LogEvent> events = new CopyOnWriteArrayList<>();

        LogEventCaptor() {
            super("IBMEventStreamReloadTriggerTaskCaptor", null, null, false, Property.EMPTY_ARRAY);
            start();
        }

        @Override
        public void append(LogEvent event) {
            events.add(event.toImmutable());
        }
    }
}
