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
package org.apache.camel.component.azure.key.vault;

import java.lang.reflect.Field;
import java.time.Instant;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;

import com.azure.messaging.eventhubs.EventData;
import com.azure.messaging.eventhubs.EventProcessorClient;
import com.azure.messaging.eventhubs.models.EventContext;
import com.azure.messaging.eventhubs.models.PartitionContext;
import org.apache.camel.impl.DefaultCamelContext;
import org.apache.camel.spi.SecretRotationAware;
import org.apache.camel.spi.SecretRotationException;
import org.apache.camel.support.DefaultContextReloadStrategy;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * Verifies that onEventListener calls updateCheckpoint() after processing, so that the Event Hubs processor advances
 * its offset on restart instead of replaying from the beginning.
 */
class EventhubsReloadTriggerTaskCheckpointTest {

    @Test
    void testUpdateCheckpointIsCalledAfterProcessing() throws Exception {
        // A JSON array that does not match the SECRET_VERSION_ADD event type —
        // simplest payload that makes the loop execute without triggering reload
        String payload = "[{\"subject\":\"irrelevant\",\"eventType\":\"Other.Event\"}]";

        EventData eventData = mock(EventData.class);
        when(eventData.getBodyAsString()).thenReturn(payload);
        when(eventData.getEnqueuedTime()).thenReturn(Instant.now());

        PartitionContext partitionContext = mock(PartitionContext.class);
        when(partitionContext.getPartitionId()).thenReturn("0");
        EventContext eventContext = mock(EventContext.class);
        when(eventContext.getEventData()).thenReturn(eventData);
        when(eventContext.getPartitionContext()).thenReturn(partitionContext);

        EventhubsReloadTriggerTask task = new EventhubsReloadTriggerTask();
        task.setCamelContext(new DefaultCamelContext());

        task.onEventListener(eventContext);

        // The checkpoint must be written regardless of whether a reload was triggered
        verify(eventContext).updateCheckpoint();
    }

    @Test
    void successfulRefreshOnAnotherPartitionResolvesPendingEventGridIds() throws Exception {
        DefaultCamelContext context = new DefaultCamelContext();
        AtomicBoolean failFirst = new AtomicBoolean(true);
        context.getRegistry().bind("criticalSecretRotation", (SecretRotationAware) source -> {
            if (failFirst.compareAndSet(true, false)) {
                throw new SecretRotationException("Test SSL bundle refresh failure");
            }
        });
        DefaultContextReloadStrategy reload = new DefaultContextReloadStrategy();
        context.addService(reload);
        context.start();
        try {
            EventhubsReloadTriggerTask task = new EventhubsReloadTriggerTask();
            task.setCamelContext(context);
            setField(task, "secrets", "tracked");
            String failedPayload = "[{\"id\":\"event-grid-pending-1\",\"subject\":\"/subscriptions/s/secrets/tracked/version\","
                                   + "\"eventType\":\"Microsoft.KeyVault.SecretNewVersionCreated\"}]";
            String successfulPayload
                    = "[{\"id\":\"event-grid-success-2\",\"subject\":\"/subscriptions/s/secrets/tracked/version\","
                      + "\"eventType\":\"Microsoft.KeyVault.SecretNewVersionCreated\"}]";

            EventContext failed = eventContext(failedPayload, "0");
            task.onEventListener(failed);
            verify(failed, never()).updateCheckpoint();

            // A successful context reload on another partition refreshes all current vault values and therefore
            // resolves the pending failed Event Grid ID from partition 0 as well.
            EventContext successfulOtherPartition = eventContext(successfulPayload, "1");
            task.onEventListener(successfulOtherPartition);
            verify(successfulOtherPartition).updateCheckpoint();

            EventContext replayed = eventContext(failedPayload, "0");
            task.onEventListener(replayed);
            verify(replayed).updateCheckpoint();
            assertEquals(1, reload.getFailedCounter());
            assertEquals(1, reload.getReloadCounter());
        } finally {
            context.stop();
        }
    }

    @Test
    void duplicateEventGridEventIdIsSuppressedAcrossPartitions() throws Exception {
        DefaultCamelContext context = new DefaultCamelContext();
        AtomicInteger rotations = new AtomicInteger();
        context.getRegistry().bind("rotationProbe", (SecretRotationAware) source -> rotations.incrementAndGet());
        DefaultContextReloadStrategy reload = new DefaultContextReloadStrategy();
        context.addService(reload);
        context.start();
        try {
            EventhubsReloadTriggerTask task = new EventhubsReloadTriggerTask();
            task.setCamelContext(context);
            setField(task, "secrets", "tracked");
            String payload = "[{\"id\":\"event-grid-duplicate-1\",\"subject\":\"/subscriptions/s/secrets/tracked/version\","
                             + "\"eventType\":\"Microsoft.KeyVault.SecretNewVersionCreated\"}]";

            EventContext first = eventContext(payload, "0");
            EventContext duplicateOnOtherPartition = eventContext(payload, "1");
            task.onEventListener(first);
            task.onEventListener(duplicateOnOtherPartition);

            verify(first).updateCheckpoint();
            verify(duplicateOnOtherPartition).updateCheckpoint();
            assertEquals(1, reload.getReloadCounter(), "the same Event Grid ID must reload only once across partitions");
            assertEquals(1, rotations.get());
        } finally {
            context.stop();
        }
    }

    @Test
    void eventGridIdIsNotCachedUntilItsSecretRefreshSucceeds() throws Exception {
        DefaultCamelContext context = new DefaultCamelContext();
        AtomicBoolean failFirst = new AtomicBoolean(true);
        context.getRegistry().bind("criticalSecretRotation", (SecretRotationAware) source -> {
            if (failFirst.compareAndSet(true, false)) {
                throw new SecretRotationException("Test SSL bundle refresh failure");
            }
        });
        DefaultContextReloadStrategy reload = new DefaultContextReloadStrategy();
        context.addService(reload);
        context.start();
        try {
            EventhubsReloadTriggerTask task = new EventhubsReloadTriggerTask();
            task.setCamelContext(context);
            setField(task, "secrets", "tracked");
            String payload = "[{\"id\":\"event-grid-retry-1\",\"subject\":\"/subscriptions/s/secrets/tracked/version\","
                             + "\"eventType\":\"Microsoft.KeyVault.SecretNewVersionCreated\"}]";

            EventContext failed = eventContext(payload, "0");
            task.onEventListener(failed);
            verify(failed, never()).updateCheckpoint();
            assertEquals(1, reload.getFailedCounter());

            EventContext retried = eventContext(payload, "0");
            task.onEventListener(retried);
            verify(retried).updateCheckpoint();
            assertEquals(1, reload.getReloadCounter());

            EventContext duplicate = eventContext(payload, "1");
            task.onEventListener(duplicate);
            verify(duplicate).updateCheckpoint();
            assertEquals(1, reload.getReloadCounter(), "a successfully refreshed event ID must be suppressed thereafter");
        } finally {
            context.stop();
        }
    }

    @Test
    void failedRefreshWithholdsCheckpointUntilALaterMatchingEventRefreshesSuccessfully() throws Exception {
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
            EventhubsReloadTriggerTask task = new EventhubsReloadTriggerTask();
            task.setCamelContext(context);
            setField(task, "secrets", "tracked");

            EventContext failed = eventContext(
                    "[{\"subject\":\"/subscriptions/s/secrets/tracked/version\","
                                               + "\"eventType\":\"Microsoft.KeyVault.SecretNewVersionCreated\"}]",
                    "0");
            task.onEventListener(failed);
            verify(failed, never()).updateCheckpoint();
            assertEquals(1, reload.getFailedCounter());

            // An unrelated later event must not checkpoint past the failed update in this partition.
            EventContext unrelated = eventContext(
                    "[{\"subject\":\"/subscriptions/s/secrets/other/version\","
                                                  + "\"eventType\":\"Other.Event\"}]",
                    "0");
            task.onEventListener(unrelated);
            verify(unrelated, never()).updateCheckpoint();

            // A later matching event successfully reloads the current provider values and releases the checkpoint.
            EventContext retried = eventContext(
                    "[{\"subject\":\"/subscriptions/s/secrets/tracked/version\","
                                                + "\"eventType\":\"Microsoft.KeyVault.SecretNewVersionCreated\"}]",
                    "0");
            task.onEventListener(retried);
            verify(retried).updateCheckpoint();
            assertEquals(1, reload.getReloadCounter());
        } finally {
            context.stop();
        }
    }

    @Test
    void failedRefreshInOnePartitionDoesNotBlockAnotherPartitionCheckpoint() throws Exception {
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
            EventhubsReloadTriggerTask task = new EventhubsReloadTriggerTask();
            task.setCamelContext(context);
            setField(task, "secrets", "tracked");

            EventContext failedPartition = eventContext(
                    "[{\"subject\":\"/subscriptions/s/secrets/tracked/version\","
                                                        + "\"eventType\":\"Microsoft.KeyVault.SecretNewVersionCreated\"}]",
                    "0");
            task.onEventListener(failedPartition);
            verify(failedPartition, never()).updateCheckpoint();

            EventContext healthyPartition = eventContext(
                    "[{\"subject\":\"/subscriptions/s/secrets/other/version\","
                                                         + "\"eventType\":\"Other.Event\"}]",
                    "1");
            task.onEventListener(healthyPartition);
            verify(healthyPartition).updateCheckpoint();

            EventContext stillFailedPartition = eventContext(
                    "[{\"subject\":\"/subscriptions/s/secrets/other/version\","
                                                             + "\"eventType\":\"Other.Event\"}]",
                    "0");
            task.onEventListener(stillFailedPartition);
            verify(stillFailedPartition, never()).updateCheckpoint();
        } finally {
            context.stop();
        }
    }

    @Test
    void outOfOrderNotificationsDoNotMoveTheObservedUpdateTimeBackwards() throws Exception {
        EventhubsReloadTriggerTask task = new EventhubsReloadTriggerTask();
        task.setCamelContext(new DefaultCamelContext());
        setField(task, "secrets", "tracked");
        String payload = "[{\"subject\":\"/subscriptions/s/secrets/tracked/version\","
                         + "\"eventType\":\"Microsoft.KeyVault.SecretNewVersionCreated\"}]";

        task.onEventListener(eventContext(payload, "0", Instant.ofEpochSecond(200)));
        task.onEventListener(eventContext(payload, "0", Instant.ofEpochSecond(100)));

        assertEquals(Instant.ofEpochSecond(200), task.getUpdates().values().iterator().next());
    }

    private static EventContext eventContext(String payload, String partitionId) {
        return eventContext(payload, partitionId, Instant.now());
    }

    private static EventContext eventContext(String payload, String partitionId, Instant enqueuedTime) {
        EventData eventData = mock(EventData.class);
        when(eventData.getBodyAsString()).thenReturn(payload);
        when(eventData.getEnqueuedTime()).thenReturn(enqueuedTime);

        PartitionContext partitionContext = mock(PartitionContext.class);
        when(partitionContext.getPartitionId()).thenReturn(partitionId);

        EventContext eventContext = mock(EventContext.class);
        when(eventContext.getEventData()).thenReturn(eventData);
        when(eventContext.getPartitionContext()).thenReturn(partitionContext);
        return eventContext;
    }

    private static void setField(Object target, String name, Object value) throws Exception {
        Field field = EventhubsReloadTriggerTask.class.getDeclaredField(name);
        field.setAccessible(true);
        field.set(target, value);
    }

    @Test
    void callbacksDoNotBlockWhileCallbackReloadIsInProgressAndConcurrentEventsRemainPending() throws Exception {
        DefaultCamelContext context = new DefaultCamelContext();
        CountDownLatch callbackReloadEntered = new CountDownLatch(1);
        CountDownLatch releaseCallbackReload = new CountDownLatch(1);
        AtomicInteger refreshAttempts = new AtomicInteger();

        context.getRegistry().bind("criticalSecretRotation", (SecretRotationAware) source -> {
            if (refreshAttempts.incrementAndGet() == 1) {
                callbackReloadEntered.countDown();
                try {
                    if (!releaseCallbackReload.await(30, TimeUnit.SECONDS)) {
                        throw new IllegalStateException("timed out waiting to release the callback refresh");
                    }
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                    throw new IllegalStateException("interrupted while holding the callback refresh", e);
                }
            }
        });

        DefaultContextReloadStrategy reload = new DefaultContextReloadStrategy();
        context.addService(reload);
        context.start();

        ExecutorService executor = Executors.newFixedThreadPool(2);
        try {
            EventhubsReloadTriggerTask task = new EventhubsReloadTriggerTask();
            task.setCamelContext(context);
            setField(task, "secrets", "tracked");

            String firstPayload = "[{\"id\":\"event-grid-callback-1\","
                                  + "\"subject\":\"/subscriptions/s/secrets/tracked/version\","
                                  + "\"eventType\":\"Microsoft.KeyVault.SecretNewVersionCreated\"}]";
            String secondPayload = "[{\"id\":\"event-grid-callback-2\","
                                   + "\"subject\":\"/subscriptions/s/secrets/tracked/version\","
                                   + "\"eventType\":\"Microsoft.KeyVault.SecretNewVersionCreated\"}]";

            EventContext firstEvent = eventContext(firstPayload, "0");
            EventContext secondEvent = eventContext(secondPayload, "1");

            // The first Event Hubs callback starts a context reload and blocks inside the rotation listener.
            Future<?> first = executor.submit(() -> task.onEventListener(firstEvent));
            assertTrue(callbackReloadEntered.await(10, TimeUnit.SECONDS),
                    "the callback-triggered reload must enter the context reload");

            // A callback on another partition must record its event and return without waiting for the reload.
            Future<?> second = executor.submit(() -> task.onEventListener(secondEvent));
            second.get(10, TimeUnit.SECONDS);
            verify(secondEvent, never()).updateCheckpoint();

            releaseCallbackReload.countDown();
            first.get(10, TimeUnit.SECONDS);
            verify(firstEvent).updateCheckpoint();

            // The first reload covered only partition 0. The event received during that reload
            // remains pending and is picked up by the timer-driven reload.
            task.run();
            assertEquals(2, reload.getReloadCounter());

            // The original callback already returned without checkpointing. A replay can now checkpoint
            // because the scheduled reload completed its pending notification.
            EventContext secondReplay = eventContext(secondPayload, "1");
            task.onEventListener(secondReplay);
            verify(secondReplay).updateCheckpoint();
            assertEquals(2, reload.getReloadCounter());
        } finally {
            releaseCallbackReload.countDown();
            executor.shutdownNow();
            assertTrue(executor.awaitTermination(10, TimeUnit.SECONDS),
                    "callback executor did not stop");
            context.stop();
        }
    }

    @Test
    void callbacksDoNotBlockWhileTimerReloadIsInProgressAndConcurrentEventsRemainPending() throws Exception {
        DefaultCamelContext context = new DefaultCamelContext();
        CountDownLatch timerRefreshEntered = new CountDownLatch(1);
        CountDownLatch releaseTimerRefresh = new CountDownLatch(1);
        AtomicInteger refreshAttempts = new AtomicInteger();
        context.getRegistry().bind("criticalSecretRotation", (SecretRotationAware) source -> {
            int attempt = refreshAttempts.incrementAndGet();
            if (attempt == 1) {
                throw new SecretRotationException("simulated initial refresh failure");
            }
            if (attempt == 2) {
                timerRefreshEntered.countDown();
                try {
                    if (!releaseTimerRefresh.await(30, TimeUnit.SECONDS)) {
                        throw new IllegalStateException("timed out waiting to release the timer refresh");
                    }
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                    throw new IllegalStateException("interrupted while holding the timer refresh", e);
                }
            }
        });
        DefaultContextReloadStrategy reload = new DefaultContextReloadStrategy();
        context.addService(reload);
        context.start();

        ExecutorService executor = Executors.newFixedThreadPool(2);
        try {
            EventhubsReloadTriggerTask task = new EventhubsReloadTriggerTask();
            task.setCamelContext(context);
            setField(task, "secrets", "tracked");
            String firstPayload = "[{\"id\":\"event-grid-inflight-1\","
                                  + "\"subject\":\"/subscriptions/s/secrets/tracked/version\","
                                  + "\"eventType\":\"Microsoft.KeyVault.SecretNewVersionCreated\"}]";
            String secondPayload = "[{\"id\":\"event-grid-inflight-2\","
                                   + "\"subject\":\"/subscriptions/s/secrets/tracked/version\","
                                   + "\"eventType\":\"Microsoft.KeyVault.SecretNewVersionCreated\"}]";
            EventContext firstEvent = eventContext(firstPayload, "0");
            EventContext secondEvent = eventContext(secondPayload, "1");

            // First callback fails and leaves its partition pending for the scheduled retry.
            task.onEventListener(firstEvent);
            verify(firstEvent, never()).updateCheckpoint();
            assertEquals(1, task.getFailedReloads());

            setField(task, "nextReloadAttempt", Instant.EPOCH);
            Future<?> timer = executor.submit(task::run);
            assertTrue(timerRefreshEntered.await(5, TimeUnit.SECONDS),
                    "the scheduled retry must enter the context reload");

            Future<?> second = executor.submit(() -> task.onEventListener(secondEvent));
            // The callback must return while the timer thread is still blocked in tryReload().
            second.get(10, TimeUnit.SECONDS);
            verify(secondEvent, never()).updateCheckpoint();

            releaseTimerRefresh.countDown();
            timer.get(10, TimeUnit.SECONDS);
            assertEquals(0, task.getFailedReloads());

            // The timer snapshot covered only partition 0. Partition 1 arrived during the reload and must remain
            // pending for a subsequent scheduled attempt rather than being cleared by the first completion.
            task.run();
            assertEquals(0, task.getFailedReloads());

            EventContext firstReplay = eventContext(firstPayload, "0");
            EventContext secondReplay = eventContext(secondPayload, "1");
            task.onEventListener(firstReplay);
            task.onEventListener(secondReplay);
            verify(firstReplay).updateCheckpoint();
            verify(secondReplay).updateCheckpoint();
            assertEquals(2, reload.getReloadCounter());
        } finally {
            releaseTimerRefresh.countDown();
            executor.shutdownNow();
            assertTrue(executor.awaitTermination(10, TimeUnit.SECONDS), "callback executor did not stop");
            context.stop();
        }
    }

    @Test
    void retryLimitAppliesToCurrentRotationAndLaterRotationCanBeProcessed() throws Exception {
        DefaultCamelContext context = new DefaultCamelContext();
        context.getVaultConfiguration().azure().setRefreshMaxReloadAttempts(2);
        AtomicBoolean failRefresh = new AtomicBoolean(true);
        context.getRegistry().bind("criticalSecretRotation", (SecretRotationAware) source -> {
            if (failRefresh.get()) {
                throw new SecretRotationException("persistent test reload failure");
            }
        });
        DefaultContextReloadStrategy reload = new DefaultContextReloadStrategy();
        context.addService(reload);
        context.start();
        try {
            EventhubsReloadTriggerTask task = new EventhubsReloadTriggerTask();
            task.setCamelContext(context);
            setField(task, "secrets", "tracked");
            String payload = "[{\"subject\":\"/subscriptions/s/secrets/tracked/version\","
                             + "\"eventType\":\"Microsoft.KeyVault.SecretNewVersionCreated\"}]";

            EventContext first = eventContext(payload, "0");
            task.onEventListener(first);
            verify(first, never()).updateCheckpoint();
            assertEquals(1, reload.getFailedCounter());

            // The second failed attempt exhausts this rotation's retry budget. It is made terminal so
            // the partition can advance; exhaustion must not disable refreshes for later rotations.
            EventContext second = eventContext(payload, "0");
            task.onEventListener(second);
            verify(second).updateCheckpoint();
            assertEquals(2, reload.getFailedCounter());
            assertEquals(0, task.getFailedReloads());

            failRefresh.set(false);
            EventContext laterRotation = eventContext(payload, "0");
            task.onEventListener(laterRotation);
            verify(laterRotation).updateCheckpoint();
            assertEquals(1, reload.getReloadCounter());
            assertEquals(0, task.getFailedReloads());
        } finally {
            context.stop();
        }
    }

    @Test
    void shutdownStopsTheEventProcessorClient() throws Exception {
        EventhubsReloadTriggerTask task = new EventhubsReloadTriggerTask();
        EventProcessorClient eventProcessorClient = mock(EventProcessorClient.class);
        task.setCamelContext(new DefaultCamelContext());
        setField(task, "eventProcessorClient", eventProcessorClient);

        task.shutdown();

        verify(eventProcessorClient).stop();
    }
}
