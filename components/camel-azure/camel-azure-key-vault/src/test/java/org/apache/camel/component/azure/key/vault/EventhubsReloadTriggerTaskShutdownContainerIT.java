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

import java.time.Duration;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;

import com.azure.core.amqp.AmqpTransportType;
import com.azure.messaging.eventhubs.EventData;
import com.azure.messaging.eventhubs.EventHubClientBuilder;
import com.azure.messaging.eventhubs.EventHubProducerAsyncClient;
import com.azure.messaging.eventhubs.EventProcessorClientBuilder;
import com.azure.messaging.eventhubs.checkpointstore.blob.BlobCheckpointStore;
import com.azure.messaging.eventhubs.models.EventPosition;
import com.azure.storage.blob.BlobContainerAsyncClient;
import org.apache.camel.impl.DefaultCamelContext;
import org.apache.camel.spi.PropertiesFunction;
import org.apache.camel.spi.SecretRotationAware;
import org.apache.camel.support.DefaultContextReloadStrategy;
import org.apache.camel.test.infra.azure.eventhubs.clients.AzureEventHubsClientUtils;
import org.apache.camel.test.infra.azure.eventhubs.services.AzureEventHubsService;
import org.apache.camel.test.infra.azure.eventhubs.services.AzureEventHubsServiceFactory;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.RegisterExtension;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Verifies shutdown waits for a real Event Hubs callback before stopping its processor. */
class EventhubsReloadTriggerTaskShutdownContainerIT {

    @RegisterExtension
    static final AzureEventHubsService service = AzureEventHubsServiceFactory.createService();

    private static void addStubPropertiesFunction(DefaultCamelContext context) {
        context.getPropertiesComponent().addPropertiesFunction(new PropertiesFunction() {
            @Override
            public String getName() {
                return "azure";
            }

            @Override
            public String apply(String remainder) {
                return null;
            }
        });
    }

    @Test
    void shutdownWaitsForAnInFlightEventHubRefresh() throws Exception {
        String containerName = "camel-vault-shutdown-" + Long.toHexString(System.nanoTime());
        BlobContainerAsyncClient checkpointContainer
                = AzureEventHubsClientUtils.createBlobContainerClient(service, containerName);
        checkpointContainer.create().block();

        CountDownLatch callbackEntered = new CountDownLatch(1);
        CountDownLatch releaseCallback = new CountDownLatch(1);
        DefaultCamelContext context = new DefaultCamelContext();
        DefaultContextReloadStrategy reload = new DefaultContextReloadStrategy();
        context.addService(reload);
        String secretName = "tracked-secret-shutdown-" + Long.toHexString(System.nanoTime());
        context.getVaultConfiguration().azure().setSecrets(secretName);
        addStubPropertiesFunction(context);
        context.getRegistry().bind("blockingAzureRotationProbe", (SecretRotationAware) source -> {
            callbackEntered.countDown();
            if (!releaseCallback.await(30, TimeUnit.SECONDS)) {
                throw new IllegalStateException("timed out waiting to release the Event Hubs callback");
            }
        });
        context.start();

        EventhubsReloadTriggerTask task = new EventhubsReloadTriggerTask();
        task.setCamelContext(context);
        EventHubProducerAsyncClient producer = new EventHubClientBuilder()
                .connectionString(service.connectionString()).buildAsyncProducerClient();
        ExecutorService executor = Executors.newSingleThreadExecutor();
        try {
            List<String> partitionIds = producer.getPartitionIds()
                    .collectList()
                    .block(Duration.ofSeconds(15));
            assertTrue(partitionIds != null && !partitionIds.isEmpty(),
                    "The Event Hubs test service must expose at least one partition");

            Map<String, EventPosition> initialPositions = new HashMap<>();
            partitionIds.forEach(id -> initialPositions.put(id, EventPosition.earliest()));

            CountDownLatch partitionsInitialized = new CountDownLatch(partitionIds.size());
            task.eventProcessorClientFactory = () -> new EventProcessorClientBuilder()
                    .checkpointStore(new BlobCheckpointStore(checkpointContainer))
                    .initialPartitionEventPosition(initialPositions)
                    .consumerGroup("$Default")
                    .connectionString(service.connectionString())
                    .processPartitionInitialization(ignored -> partitionsInitialized.countDown())
                    .loadBalancingUpdateInterval(Duration.ofSeconds(1))
                    .processEvent(task::onEventListener)
                    .processError(task::onErrorListener)
                    .transportType(AmqpTransportType.AMQP)
                    .buildEventProcessorClient();
            task.start();
            assertTrue(partitionsInitialized.await(45, TimeUnit.SECONDS),
                    "The Event Hubs processor must initialize all partitions before publishing the test event");
            producer.send(Collections.singletonList(new EventData(
                    "[{\"subject\":\"" + secretName + "\","
                                                                  + "\"eventType\":\"Microsoft.KeyVault.SecretNewVersionCreated\"}]")))
                    .block();
            assertTrue(callbackEntered.await(30, TimeUnit.SECONDS),
                    "the Event Hubs processor must enter the secret-rotation callback");

            CountDownLatch shutdownRequested = new CountDownLatch(1);
            Future<?> shutdown = executor.submit(() -> {
                shutdownRequested.countDown();
                task.shutdown();
                return null;
            });
            assertTrue(shutdownRequested.await(10, TimeUnit.SECONDS), "the shutdown call must be scheduled");
            assertThrows(TimeoutException.class, () -> shutdown.get(150, TimeUnit.MILLISECONDS),
                    "shutdown must wait for the active Event Hubs callback");
            releaseCallback.countDown();
            shutdown.get(30, TimeUnit.SECONDS);
            assertEquals(1, reload.getReloadCounter());
            assertTrue(task.getUpdates().isEmpty(), "shutdown clears the task state after the callback completes");
        } finally {
            releaseCallback.countDown();
            executor.shutdownNow();
            task.shutdown();
            producer.close();
            context.stop();
            checkpointContainer.delete().block();
        }
    }
}
