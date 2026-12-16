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
import java.util.Map;
import java.util.concurrent.atomic.AtomicBoolean;

import com.google.cloud.pubsub.v1.AckReplyConsumer;
import com.google.pubsub.v1.PubsubMessage;
import org.apache.camel.impl.DefaultCamelContext;
import org.apache.camel.spi.SecretRotationAware;
import org.apache.camel.spi.SecretRotationException;
import org.apache.camel.support.DefaultContextReloadStrategy;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Verifies that a failed critical secret refresh NACKs its Pub/Sub notification so it can be redelivered.
 */
class PubsubReloadTriggerTaskRedeliveryTest {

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
        Field field = PubsubReloadTriggerTask.class.getDeclaredField(name);
        field.setAccessible(true);
        field.set(target, value);
    }

    private static Object getField(Object target, String name) throws Exception {
        Field field = PubsubReloadTriggerTask.class.getDeclaredField(name);
        field.setAccessible(true);
        return field.get(target);
    }

    @Test
    void failedReloadAttemptTrackingIsBounded() throws Exception {
        PubsubReloadTriggerTask task = new PubsubReloadTriggerTask();

        @SuppressWarnings("unchecked")
        Map<String, Integer> failedReloads = (Map<String, Integer>) getField(task, "failedReloadsByMessageId");

        for (int i = 0; i <= 10_000; i++) {
            failedReloads.put("message-" + i, 1);
        }

        assertThat(failedReloads).hasSize(10_000);
        assertThat(failedReloads).doesNotContainKey("message-0");
        assertThat(failedReloads).containsEntry("message-10000", 1);
    }

    private static PubsubMessage message(String messageId) {
        return PubsubMessage.newBuilder()
                .setMessageId(messageId)
                .putAttributes("eventType", "SECRET_UPDATE")
                .putAttributes("secretId", "projects/p/secrets/tracked")
                .build();
    }

    @Test
    void repeatedFailuresAreCappedAndTheNextRotationCanStillBeProcessed() throws Exception {
        DefaultCamelContext context = new DefaultCamelContext();
        context.getVaultConfiguration().gcp().setRefreshMaxReloadAttempts(10);
        AtomicBoolean failRefresh = new AtomicBoolean(true);
        context.getRegistry().bind("criticalSecretRotation", (SecretRotationAware) source -> {
            if (failRefresh.get()) {
                throw new SecretRotationException("Test SSL bundle refresh failure");
            }
        });
        DefaultContextReloadStrategy reload = new DefaultContextReloadStrategy();
        context.addService(reload);
        context.start();

        try {
            PubsubReloadTriggerTask task = new PubsubReloadTriggerTask();
            task.setCamelContext(context);
            setField(task, "secrets", "tracked");
            PubsubReloadTriggerTask.FilteringEventMessageReceiver receiver = task.new FilteringEventMessageReceiver();

            for (int attempt = 1; attempt <= 10; attempt++) {
                RecordingAck result = new RecordingAck();
                receiver.receiveMessage(message("failed-rotation"), result);
                if (attempt < 10) {
                    assertThat(result.acked).isFalse();
                    assertThat(result.nacked).isTrue();
                } else {
                    assertThat(result.acked).isTrue();
                    assertThat(result.nacked).isFalse();
                }
            }
            assertThat(task.getFailedReloads()).isEqualTo(0);
            assertThat(getField(task, "retryExhausted")).isEqualTo(false);

            failRefresh.set(false);
            RecordingAck later = new RecordingAck();
            receiver.receiveMessage(message("later-rotation"), later);
            assertThat(later.acked).isTrue();
            assertThat(reload.getReloadCounter()).isEqualTo(1);
        } finally {
            context.stop();
        }
    }

    @Test
    void failedSecretRefreshNacksTheMessageAndAllowsRedelivery() throws Exception {
        DefaultCamelContext context = new DefaultCamelContext();
        AtomicBoolean failNext = new AtomicBoolean(true);
        context.getRegistry().bind("criticalSecretRotation", (SecretRotationAware) source -> {
            if (failNext.compareAndSet(true, false)) {
                throw new SecretRotationException("Test SSL bundle refresh failure");
            }
        });
        DefaultContextReloadStrategy reload = new DefaultContextReloadStrategy();
        context.addService(reload);
        context.start();

        try {
            PubsubReloadTriggerTask task = new PubsubReloadTriggerTask();
            task.setCamelContext(context);
            setField(task, "secrets", "tracked");
            PubsubReloadTriggerTask.FilteringEventMessageReceiver receiver = task.new FilteringEventMessageReceiver();

            RecordingAck failed = new RecordingAck();
            receiver.receiveMessage(message("redelivery-test-message"), failed);
            assertThat(failed.acked).isFalse();
            assertThat(failed.nacked).isTrue();
            assertThat(reload.getFailedCounter()).isEqualTo(1);

            RecordingAck retried = new RecordingAck();
            receiver.receiveMessage(message("redelivery-test-message"), retried);
            assertThat(retried.acked).isTrue();
            assertThat(retried.nacked).isFalse();
            assertThat(reload.getReloadCounter()).isEqualTo(1);
        } finally {
            context.stop();
        }
    }
}
