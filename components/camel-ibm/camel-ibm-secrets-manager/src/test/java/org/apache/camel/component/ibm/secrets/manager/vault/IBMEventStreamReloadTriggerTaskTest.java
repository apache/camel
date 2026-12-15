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
        scripted.batches.add(unreadable);
        scripted.batches.add(ROTATED);

        runTask(scripted, "the record [" + unreadable + "]");
    }

    @Test
    void rotationAfterAFailedPollStillTriggersTheReload() throws Exception {
        ScriptedConsumer scripted = new ScriptedConsumer();
        // what KafkaConsumer.poll throws when the broker rejects the credentials; the consumer authenticates again on a
        // later poll, here once the broker accepts them again
        scripted.failNextPoll = new SaslAuthenticationException("Authentication failed: Invalid username or password");
        scripted.batches.add(ROTATED);

        Logger logger = (Logger) LogManager.getLogger(IBMEventStreamReloadTriggerTask.class);
        LogEventCaptor captor = new LogEventCaptor();
        logger.addAppender(captor);
        try {
            runTask(scripted, "a failed poll");
        } finally {
            logger.removeAppender(captor);
        }

        assertTrue(captor.events.stream()
                .anyMatch(event -> event.getLevel() == Level.WARN
                        && event.getMessage().getFormattedMessage().contains("SaslAuthenticationException")),
                "the failed poll was not logged at WARN");
    }

    @Test
    void failedReloadDoesNotCommitTheKafkaOffset() throws Exception {
        ScriptedConsumer scripted = new ScriptedConsumer();
        scripted.batches.add(ROTATED);
        ScriptedConsumer result = runTask(scripted, "a failed IBM reload", false);
        assertTrue(result.committedOffsets.isEmpty(), "a failed reload must leave the event uncommitted");
        assertTrue(result.seekedOffsets.contains(0L), "the failed event must be retried by the live consumer");
    }

    @Test
    void failedReloadSeekFailureDoesNotTerminateTaskThread() throws Exception {
        ScriptedConsumer scripted = new ScriptedConsumer();
        scripted.batches.add(ROTATED);
        scripted.failNextSeek = new IllegalStateException("simulated seek failure");

        ScriptedConsumer result = runTask(scripted, "a failed IBM reload and seek", false);
        assertTrue(result.seekedOffsets.contains(0L));
        assertTrue(result.committedOffsets.isEmpty());
    }

    @Test
    void commitFailureSeekFailureDoesNotTerminateTaskThread() throws Exception {
        ScriptedConsumer scripted = new ScriptedConsumer();
        scripted.batches.add(ROTATED);
        scripted.failNextCommit = new IllegalStateException("simulated commit failure");
        scripted.failNextSeek = new IllegalStateException("simulated seek failure");

        ScriptedConsumer result = runTask(scripted, "an IBM commit and seek failure");
        assertTrue(result.committedOffsets.isEmpty());
        assertTrue(result.seekedOffsets.contains(0L));
    }

    @Test
    void failedReloadAttemptsAreBoundedAndTheKafkaRecordRemainsPending() throws Exception {
        String previousMax = System.getProperty("camel.vault.refresh.maxReloadAttempts");
        System.setProperty("camel.vault.refresh.maxReloadAttempts", "2");
        try (DefaultCamelContext context = new DefaultCamelContext()) {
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
            assertFalse((Boolean) onRecord.invoke(task, mapper, record));
            assertFalse((Boolean) onRecord.invoke(task, mapper, record));
            assertEquals(2, reloadAttempts.get(), "the third delivery must not issue another full-context reload");
            assertEquals(2, task.getFailedReloads());
        } finally {
            if (previousMax == null) {
                System.clearProperty("camel.vault.refresh.maxReloadAttempts");
            } else {
                System.setProperty("camel.vault.refresh.maxReloadAttempts", previousMax);
            }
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
        CountDownLatch reloaded = new CountDownLatch(1);
        ExecutorService executor = Executors.newSingleThreadExecutor();
        try (DefaultCamelContext context = new DefaultCamelContext()) {
            context.addService(new DefaultContextReloadStrategy() {
                @Override
                public boolean tryReload(Object source) {
                    reloaded.countDown();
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
            context.start();

            IBMEventStreamReloadTriggerTask task = new IBMEventStreamReloadTriggerTask();
            task.setCamelContext(context);
            task.start();
            // replace the client that doStart created (it never connected) by the scripted one
            KafkaConsumer<String, String> created = task.kafkaConsumer;
            task.kafkaConsumer = scripted;
            created.close(Duration.ZERO);

            Future<?> running = executor.submit(task);
            boolean reloadTriggered = reloaded.await(10, TimeUnit.SECONDS);
            if (reloadSucceeds) {
                assertTrue(scripted.commitObserved.await(5, TimeUnit.SECONDS),
                        "successful reload did not commit its Kafka offset");
            } else {
                assertTrue(scripted.seekObserved.await(5, TimeUnit.SECONDS),
                        "failed reload did not seek back for immediate redelivery");
            }
            boolean taskEnded = running.isDone();

            task.stop();
            assertTrue(reloadTriggered, "the rotation of a watched secret did not trigger a reload after " + before);
            assertFalse(taskEnded, "the reload trigger task ended while Camel was running");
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
     * A Kafka consumer that is never connected: each poll returns the next queued record value, or no record when none
     * is queued within the poll timeout. A poll can be made to throw once instead.
     */
    private static final class ScriptedConsumer extends KafkaConsumer<String, String> {

        private final BlockingQueue<String> batches = new LinkedBlockingQueue<>();
        private final List<Map<TopicPartition, OffsetAndMetadata>> committedOffsets = new CopyOnWriteArrayList<>();
        private final List<Long> seekedOffsets = new CopyOnWriteArrayList<>();
        private final CountDownLatch commitObserved = new CountDownLatch(1);
        private final CountDownLatch seekObserved = new CountDownLatch(1);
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

        @Override
        public void commitSync(Map<TopicPartition, OffsetAndMetadata> offsets) {
            commitObserved.countDown();
            RuntimeException failure = failNextCommit;
            if (failure != null) {
                failNextCommit = null;
                throw failure;
            }
            committedOffsets.add(Map.copyOf(offsets));
        }

        @Override
        public void seek(TopicPartition partition, long offset) {
            seekedOffsets.add(offset);
            seekObserved.countDown();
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
            String value;
            try {
                value = batches.poll(timeout.toMillis(), TimeUnit.MILLISECONDS);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                return ConsumerRecords.empty();
            }
            if (value == null) {
                return ConsumerRecords.empty();
            }
            TopicPartition partition = new TopicPartition(TOPIC, 0);
            return new ConsumerRecords<>(
                    Map.of(partition, List.of(new ConsumerRecord<>(TOPIC, 0, offset++, "key", value))), Map.of());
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
