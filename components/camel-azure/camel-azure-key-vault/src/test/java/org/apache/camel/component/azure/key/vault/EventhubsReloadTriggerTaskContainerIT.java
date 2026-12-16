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
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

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
import org.apache.camel.spi.SecretRotationException;
import org.apache.camel.support.DefaultContextReloadStrategy;
import org.apache.camel.test.infra.azure.eventhubs.clients.AzureEventHubsClientUtils;
import org.apache.camel.test.infra.azure.eventhubs.services.AzureEventHubsService;
import org.apache.camel.test.infra.azure.eventhubs.services.AzureEventHubsServiceFactory;
import org.awaitility.Awaitility;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.RegisterExtension;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Exercises the actual Event Hubs processor against Floci AZ and its Testcontainers-backed Blob checkpoint store. */
class EventhubsReloadTriggerTaskContainerIT {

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
    void receivesAProviderEventAndReloadsTheContext() throws Exception {
        String checkpointContainerName = "camel-vault-" + Long.toHexString(System.nanoTime());
        BlobContainerAsyncClient checkpointContainer
                = AzureEventHubsClientUtils.createBlobContainerClient(service, checkpointContainerName);
        checkpointContainer.create().block();

        AtomicInteger notifications = new AtomicInteger();
        DefaultCamelContext context = new DefaultCamelContext();
        DefaultContextReloadStrategy reload = new DefaultContextReloadStrategy();
        context.addService(reload);
        context.getRegistry().bind("azureRotationProbe",
                (SecretRotationAware) source -> notifications.incrementAndGet());
        String secretName = "tracked-secret-" + Long.toHexString(System.nanoTime());
        context.getVaultConfiguration().azure().setSecrets(secretName);
        addStubPropertiesFunction(context);
        context.start();

        EventhubsReloadTriggerTask task = new EventhubsReloadTriggerTask();
        task.setCamelContext(context);
        EventHubProducerAsyncClient producer = new EventHubClientBuilder()
                .connectionString(service.connectionString()).buildAsyncProducerClient();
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
            String event = "[{\"subject\":\"" + secretName + "\","
                           + "\"eventType\":\"Microsoft.KeyVault.SecretNewVersionCreated\"}]";
            producer.send(Collections.singletonList(new EventData(event))).block();

            Awaitility.await().atMost(30, TimeUnit.SECONDS).until(() -> reload.getReloadCounter() > 0);

            assertEquals(1, reload.getReloadCounter(), "the Event Hubs notification must reach the refresh task");
            assertEquals(1, notifications.get(), "the refresh must notify registered secret-rotation listeners");
        } finally {
            task.shutdown();
            producer.close();
            context.stop();
            checkpointContainer.delete().block();
        }
    }

    @Test
    void criticalRefreshFailureDoesNotExposeSecretMaterial() throws Exception {
        String secretMaterial = "azure-test-secret-material-must-not-leak";
        String checkpointContainerName = "camel-vault-failure-" + Long.toHexString(System.nanoTime());
        BlobContainerAsyncClient checkpointContainer
                = AzureEventHubsClientUtils.createBlobContainerClient(service, checkpointContainerName);
        checkpointContainer.create().block();

        DefaultCamelContext context = new DefaultCamelContext();
        DefaultContextReloadStrategy reload = new DefaultContextReloadStrategy();
        context.addService(reload);
        context.getRegistry().bind("azureRotationProbe", (SecretRotationAware) source -> {
            throw new SecretRotationException(secretMaterial);
        });
        String secretName = "tracked-secret-failure-" + Long.toHexString(System.nanoTime());
        context.getVaultConfiguration().azure().setSecrets(secretName);
        addStubPropertiesFunction(context);
        EventhubsReloadTriggerTask task = new EventhubsReloadTriggerTask();
        task.setCamelContext(context);
        EventHubProducerAsyncClient producer = new EventHubClientBuilder()
                .connectionString(service.connectionString()).buildAsyncProducerClient();
        try {
            context.start();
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
            String event = "[{\"subject\":\"" + secretName + "\","
                           + "\"eventType\":\"Microsoft.KeyVault.SecretNewVersionCreated\"}]";
            producer.send(Collections.singletonList(new EventData(event))).block();

            Awaitility.await().atMost(30, TimeUnit.SECONDS).until(() -> reload.getFailedCounter() > 0);
            assertTrue(reload.getFailedCounter() >= 1, "the real Event Hubs callback must record a failed refresh");
            assertEquals("Secret rotation listener failed", reload.getLastError().getMessage());
            assertFalse(reload.getLastError().toString().contains(secretMaterial));
        } finally {
            task.shutdown();
            producer.close();
            context.stop();
            checkpointContainer.delete().block();
        }
    }
}
