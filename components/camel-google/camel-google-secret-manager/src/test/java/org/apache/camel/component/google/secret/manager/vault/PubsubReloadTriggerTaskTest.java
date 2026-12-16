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
package org.apache.camel.component.google.secret.manager.vault;

import java.lang.reflect.Field;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;

import com.google.cloud.pubsub.v1.AckReplyConsumer;
import com.google.cloud.pubsub.v1.Subscriber;
import com.google.protobuf.Timestamp;
import com.google.pubsub.v1.PubsubMessage;
import org.apache.camel.RuntimeCamelException;
import org.apache.camel.impl.DefaultCamelContext;
import org.apache.camel.spi.SecretRotationAware;
import org.apache.camel.spi.SecretRotationException;
import org.apache.camel.support.DefaultContextReloadStrategy;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;

class PubsubReloadTriggerTaskTest {

    private static final class CountingReloadStrategy extends DefaultContextReloadStrategy {
        private final AtomicInteger reloads = new AtomicInteger();

        @Override
        public void onReload(Object source) {
            reloads.incrementAndGet();
        }
    }

    private static final class RecordingAck implements AckReplyConsumer {
        private boolean acked;
        private boolean nacked;

        @Override
        public void ack() {
            acked = true;
        }

        @Override
        public void nack() {
            nacked = true;
        }
    }

    private static void setField(Object target, String name, Object value) throws Exception {
        Field f = PubsubReloadTriggerTask.class.getDeclaredField(name);
        f.setAccessible(true);
        f.set(target, value);
    }

    private static Object getField(Object target, String name) throws Exception {
        Field f = PubsubReloadTriggerTask.class.getDeclaredField(name);
        f.setAccessible(true);
        return f.get(target);
    }

    private static PubsubMessage message(String eventType, String secretId) {
        PubsubMessage.Builder builder = PubsubMessage.newBuilder();
        if (eventType != null) {
            builder.putAttributes("eventType", eventType);
        }
        if (secretId != null) {
            builder.putAttributes("secretId", secretId);
        }
        return builder.build();
    }

    private static PubsubMessage versionedMessage(String messageId, long publishTimeSeconds) {
        return PubsubMessage.newBuilder()
                .setMessageId(messageId)
                .setPublishTime(Timestamp.newBuilder().setSeconds(publishTimeSeconds).build())
                .putAttributes("eventType", "SECRET_UPDATE")
                .putAttributes("secretId", "projects/p/secrets/tracked")
                .build();
    }

    @Test
    void secretsAreReadFromTheGcpVaultConfiguration() throws Exception {
        DefaultCamelContext context = new DefaultCamelContext();
        context.getVaultConfiguration().gcp().setSecrets("gcp-secret");
        context.getVaultConfiguration().aws().setSecrets("aws-secret");

        PubsubReloadTriggerTask task = new PubsubReloadTriggerTask();
        task.setCamelContext(context);

        // no GCP credentials are configured, so starting the task fails once it reaches the gcp properties
        // function. By then the secrets to watch must already have been read from the GCP vault configuration
        assertThatThrownBy(task::start).isInstanceOf(RuntimeCamelException.class);
        assertThat(getField(task, "secrets")).isEqualTo("gcp-secret");
    }

    @Test
    void reloadIsTriggeredOnlyForMatchingSecrets() throws Exception {
        DefaultCamelContext context = new DefaultCamelContext();
        CountingReloadStrategy reload = new CountingReloadStrategy();
        context.addService(reload);
        context.start();

        PubsubReloadTriggerTask task = new PubsubReloadTriggerTask();
        task.setCamelContext(context);
        setField(task, "secrets", "tracked");

        PubsubReloadTriggerTask.FilteringEventMessageReceiver receiver = task.new FilteringEventMessageReceiver();

        RecordingAck matching = new RecordingAck();
        receiver.receiveMessage(message("SECRET_UPDATE", "projects/p/secrets/tracked"), matching);
        assertThat(reload.reloads.get()).isEqualTo(1);
        assertThat(matching.acked).isTrue();
        assertThat(task.getUpdates()).containsKey("tracked");

        // a message for a secret that is not watched must not trigger another reload
        RecordingAck other = new RecordingAck();
        receiver.receiveMessage(message("SECRET_UPDATE", "projects/p/secrets/other"), other);
        assertThat(reload.reloads.get()).isEqualTo(1);
        assertThat(other.acked).isTrue();

        // neither must an event type that is not a secret update
        RecordingAck unrelated = new RecordingAck();
        receiver.receiveMessage(message("SECRET_DELETE", "projects/p/secrets/tracked"), unrelated);
        assertThat(reload.reloads.get()).isEqualTo(1);
        assertThat(unrelated.acked).isTrue();

        context.stop();
    }

    @Test
    void duplicateAndOutOfOrderNotificationsAreHandledSafely() throws Exception {
        DefaultCamelContext context = new DefaultCamelContext();
        CountingReloadStrategy reload = new CountingReloadStrategy();
        context.addService(reload);
        context.start();
        try {
            PubsubReloadTriggerTask task = new PubsubReloadTriggerTask();
            task.setCamelContext(context);
            setField(task, "secrets", "tracked");
            PubsubReloadTriggerTask.FilteringEventMessageReceiver receiver = task.new FilteringEventMessageReceiver();

            PubsubMessage newest = versionedMessage("message-new", 200);
            RecordingAck first = new RecordingAck();
            receiver.receiveMessage(newest, first);
            assertThat(first.acked).isTrue();
            assertThat(reload.reloads.get()).isEqualTo(1);

            RecordingAck duplicate = new RecordingAck();
            receiver.receiveMessage(newest, duplicate);
            assertThat(duplicate.acked).isTrue();
            assertThat(reload.reloads.get()).isEqualTo(1);

            RecordingAck late = new RecordingAck();
            receiver.receiveMessage(versionedMessage("message-old", 100), late);
            assertThat(late.acked).isTrue();
            assertThat(reload.reloads.get())
                    .as("a distinct late message is processed, but it must not move the reported update time backwards")
                    .isEqualTo(2);
            assertThat(task.getUpdates().get("tracked")).isEqualTo(java.time.Instant.ofEpochSecond(200));
        } finally {
            context.stop();
        }
    }

    @Test
    void messagesWithoutAttributesAreAcknowledged() throws Exception {
        DefaultCamelContext context = new DefaultCamelContext();
        PubsubReloadTriggerTask task = new PubsubReloadTriggerTask();
        task.setCamelContext(context);
        setField(task, "secrets", "tracked");

        PubsubReloadTriggerTask.FilteringEventMessageReceiver receiver = task.new FilteringEventMessageReceiver();

        // a message published on the subscription by something other than the secret manager event feed
        RecordingAck noAttributes = new RecordingAck();
        assertThatCode(() -> receiver.receiveMessage(message(null, null), noAttributes)).doesNotThrowAnyException();
        assertThat(noAttributes.acked).isTrue();

        RecordingAck noSecretId = new RecordingAck();
        assertThatCode(() -> receiver.receiveMessage(message("SECRET_UPDATE", null), noSecretId)).doesNotThrowAnyException();
        assertThat(noSecretId.acked).isTrue();
    }

    @Test
    void runWithoutSubscriberDoesNotThrow() {
        PubsubReloadTriggerTask task = new PubsubReloadTriggerTask();
        task.setCamelContext(new DefaultCamelContext());

        assertThatCode(task::run).doesNotThrowAnyException();
        assertThat(task.getLastCheckTime()).isNotNull();
    }

    @Test
    void matchSecretTrimsTheConfiguredNamesAndSkipsEmptyOnes() throws Exception {
        PubsubReloadTriggerTask task = new PubsubReloadTriggerTask();
        setField(task, "secrets", "alpha,, beta");
        assertThat(task.matchSecret("beta")).isTrue();
        assertThat(task.matchSecret("other")).isFalse();
    }

    @Test
    void concurrentMessagesReceiveIndependentAckAndNackOutcomes() throws Exception {
        DefaultCamelContext context = new DefaultCamelContext();
        CountDownLatch firstRefreshEntered = new CountDownLatch(1);
        CountDownLatch releaseFirstRefresh = new CountDownLatch(1);
        AtomicBoolean failFirstRefresh = new AtomicBoolean(true);
        context.getRegistry().bind("criticalSecretRotation", (SecretRotationAware) source -> {
            if (failFirstRefresh.compareAndSet(true, false)) {
                firstRefreshEntered.countDown();
                try {
                    if (!releaseFirstRefresh.await(5, TimeUnit.SECONDS)) {
                        throw new IllegalStateException("timed out waiting to release the first refresh");
                    }
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                    throw new IllegalStateException("interrupted while holding the first refresh", e);
                }
                throw new SecretRotationException("simulated first Pub/Sub refresh failure");
            }
        });
        DefaultContextReloadStrategy reload = new DefaultContextReloadStrategy();
        context.addService(reload);
        context.start();

        ExecutorService executor = Executors.newFixedThreadPool(2);
        try {
            PubsubReloadTriggerTask task = new PubsubReloadTriggerTask();
            task.setCamelContext(context);
            setField(task, "secrets", "tracked");
            PubsubReloadTriggerTask.FilteringEventMessageReceiver receiver = task.new FilteringEventMessageReceiver();
            RecordingAck failed = new RecordingAck();
            RecordingAck succeeded = new RecordingAck();

            Future<?> first = executor.submit(
                    () -> receiver.receiveMessage(versionedMessage("message-failed", 300), failed));
            assertThat(firstRefreshEntered.await(5, TimeUnit.SECONDS)).isTrue();
            Future<?> second = executor.submit(
                    () -> receiver.receiveMessage(versionedMessage("message-succeeded", 301), succeeded));
            releaseFirstRefresh.countDown();

            first.get(10, TimeUnit.SECONDS);
            second.get(10, TimeUnit.SECONDS);

            assertThat(failed.acked).isFalse();
            assertThat(failed.nacked).isTrue();
            assertThat(succeeded.acked).isTrue();
            assertThat(succeeded.nacked).isFalse();
            assertThat(reload.getFailedCounter()).isEqualTo(1);
            assertThat(reload.getReloadCounter()).isEqualTo(1);
        } finally {
            releaseFirstRefresh.countDown();
            executor.shutdownNow();
            context.stop();
        }
    }

    @Test
    void failedReloadAttemptsAreBoundedAndOnlyTheExhaustedNotificationIsAcknowledged() throws Exception {
        DefaultCamelContext context = new DefaultCamelContext();
        context.getVaultConfiguration().gcp().setRefreshMaxReloadAttempts(2);
        AtomicInteger reloadAttempts = new AtomicInteger();
        context.addService(new DefaultContextReloadStrategy() {
            @Override
            public boolean tryReload(Object source) {
                reloadAttempts.incrementAndGet();
                return false;
            }
        });
        context.start();
        try {
            PubsubReloadTriggerTask task = new PubsubReloadTriggerTask();
            task.setCamelContext(context);
            setField(task, "secrets", "tracked");
            Subscriber subscriber = mock(Subscriber.class);
            setField(task, "subscriber", subscriber);
            PubsubReloadTriggerTask.FilteringEventMessageReceiver receiver = task.new FilteringEventMessageReceiver();

            for (int i = 0; i < 2; i++) {
                RecordingAck ack = new RecordingAck();
                receiver.receiveMessage(versionedMessage("bounded-message", 500), ack);
                if (i == 0) {
                    assertThat(ack.acked).isFalse();
                    assertThat(ack.nacked).isTrue();
                } else {
                    // The notification that reaches the limit is terminally acknowledged; the subscriber stays live.
                    assertThat(ack.acked).isTrue();
                    assertThat(ack.nacked).isFalse();
                }
            }

            assertThat(reloadAttempts.get()).isEqualTo(2);
            assertThat(task.getFailedReloads()).isEqualTo(0);
            assertThat(getField(task, "retryExhausted")).isEqualTo(false);
        } finally {
            context.stop();
        }
    }

    @Test
    void failedReloadBudgetsAreIndependentForDifferentNotifications() throws Exception {
        DefaultCamelContext context = new DefaultCamelContext();
        context.getVaultConfiguration().gcp().setRefreshMaxReloadAttempts(2);
        AtomicInteger reloadAttempts = new AtomicInteger();
        context.addService(new DefaultContextReloadStrategy() {
            @Override
            public boolean tryReload(Object source) {
                reloadAttempts.incrementAndGet();
                return false;
            }
        });
        context.start();
        try {
            PubsubReloadTriggerTask task = new PubsubReloadTriggerTask();
            task.setCamelContext(context);
            setField(task, "secrets", "tracked");
            PubsubReloadTriggerTask.FilteringEventMessageReceiver receiver = task.new FilteringEventMessageReceiver();

            RecordingAck firstMessageAttempt1 = new RecordingAck();
            receiver.receiveMessage(versionedMessage("message-one", 600), firstMessageAttempt1);
            assertThat(firstMessageAttempt1.nacked).isTrue();

            RecordingAck secondMessageAttempt1 = new RecordingAck();
            receiver.receiveMessage(versionedMessage("message-two", 601), secondMessageAttempt1);
            assertThat(secondMessageAttempt1.nacked).isTrue();
            assertThat(task.getFailedReloads()).isEqualTo(2);

            RecordingAck firstMessageAttempt2 = new RecordingAck();
            receiver.receiveMessage(versionedMessage("message-one", 600), firstMessageAttempt2);
            assertThat(firstMessageAttempt2.acked).isTrue();
            assertThat(firstMessageAttempt2.nacked).isFalse();

            RecordingAck secondMessageAttempt2 = new RecordingAck();
            receiver.receiveMessage(versionedMessage("message-two", 601), secondMessageAttempt2);
            assertThat(secondMessageAttempt2.acked).isTrue();
            assertThat(secondMessageAttempt2.nacked).isFalse();

            assertThat(reloadAttempts.get()).isEqualTo(4);
            assertThat(task.getFailedReloads()).isZero();
        } finally {
            context.stop();
        }
    }

    @Test
    void shutdownStopsSubscriberAndClearsTrackedUpdates() throws Exception {
        DefaultCamelContext context = new DefaultCamelContext();
        PubsubReloadTriggerTask task = new PubsubReloadTriggerTask();
        task.setCamelContext(context);
        setField(task, "secrets", "tracked");
        task.setReloadEnabled(false);
        Subscriber subscriber = mock(Subscriber.class);
        setField(task, "subscriber", subscriber);

        PubsubReloadTriggerTask.FilteringEventMessageReceiver receiver = task.new FilteringEventMessageReceiver();
        RecordingAck ack = new RecordingAck();
        receiver.receiveMessage(versionedMessage("shutdown-check", 400), ack);
        assertThat(ack.acked).isTrue();

        task.shutdown();

        verify(subscriber).stopAsync();
        assertThat(task.getUpdates()).isEmpty();
    }
}
