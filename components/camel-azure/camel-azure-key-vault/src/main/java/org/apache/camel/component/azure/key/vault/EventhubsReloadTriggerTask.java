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

import java.time.Instant;
import java.util.Collections;
import java.util.HashSet;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Supplier;

import com.azure.core.amqp.AmqpTransportType;
import com.azure.messaging.eventhubs.EventProcessorClient;
import com.azure.messaging.eventhubs.EventProcessorClientBuilder;
import com.azure.messaging.eventhubs.checkpointstore.blob.BlobCheckpointStore;
import com.azure.messaging.eventhubs.models.ErrorContext;
import com.azure.messaging.eventhubs.models.EventContext;
import com.azure.storage.blob.BlobContainerAsyncClient;
import com.azure.storage.blob.BlobContainerClientBuilder;
import com.azure.storage.common.StorageSharedKeyCredential;
import org.apache.camel.CamelContext;
import org.apache.camel.CamelContextAware;
import org.apache.camel.RuntimeCamelException;
import org.apache.camel.spi.ContextReloadStrategy;
import org.apache.camel.spi.PropertiesComponent;
import org.apache.camel.spi.PropertiesFunction;
import org.apache.camel.spi.annotations.PeriodicTask;
import org.apache.camel.support.PatternHelper;
import org.apache.camel.support.service.ServiceSupport;
import org.apache.camel.util.ObjectHelper;
import org.apache.camel.vault.AzureVaultConfiguration;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.json.JsonMapper;

/**
 * Period task which checks if Azure Key Vaults secrets has been updated and can trigger Camel to be reloaded.
 */
@PeriodicTask("azure-secret-refresh")
public class EventhubsReloadTriggerTask extends ServiceSupport implements CamelContextAware, Runnable {

    private static final Logger LOG = LoggerFactory.getLogger(EventhubsReloadTriggerTask.class);

    private static final String BLOB_SERVICE_URI_SEGMENT = ".blob.core.windows.net";
    private static final String SECRET_VERSION_ADD = "Microsoft.KeyVault.SecretNewVersionCreated";

    private static final ObjectMapper MAPPER = JsonMapper.builderWithJackson2Defaults().build();

    private CamelContext camelContext;
    private boolean reloadEnabled = true;
    private String secrets;
    private EventProcessorClient eventProcessorClient;
    // Injectable so a Testcontainers test can supply a processor with the emulator's Blob checkpoint store endpoint.
    // Production uses the configured Event Hubs and Blob account values below.
    Supplier<EventProcessorClient> eventProcessorClientFactory;
    private KeyVaultPropertiesFunction propertiesFunction;
    private volatile Instant lastCheckTime;
    private volatile Instant lastReloadTime;
    private final Map<String, Instant> updates = new ConcurrentHashMap<>();
    private final Set<String> partitionsWithUncheckpointedFailure = ConcurrentHashMap.newKeySet();
    private final Object eventProcessingLock = new Object();
    private int activeEventCallbacks;
    private boolean stopping;

    public EventhubsReloadTriggerTask() {
    }

    @Override
    public CamelContext getCamelContext() {
        return camelContext;
    }

    @Override
    public void setCamelContext(CamelContext camelContext) {
        this.camelContext = camelContext;
    }

    public boolean isReloadEnabled() {
        return reloadEnabled;
    }

    /**
     * Whether Camel should be reloaded on Azure Key Vault secret updated
     */
    public void setReloadEnabled(boolean reloadEnabled) {
        this.reloadEnabled = reloadEnabled;
    }

    /**
     * A map of the updated secrets with the latest updated time.
     */
    public Map<String, Instant> getUpdates() {
        return Collections.unmodifiableMap(updates);
    }

    /**
     * Last time this task checked Azure Key Vault for updated secrets.
     */
    public Instant getLastCheckTime() {
        return lastCheckTime;
    }

    /**
     * Last time Azure Key Vault secrets update triggered reload.
     */
    public Instant getLastReloadTime() {
        return lastReloadTime;
    }

    @Override
    protected void doStart() throws Exception {
        super.doStart();
        synchronized (eventProcessingLock) {
            stopping = false;
        }

        // specific secrets
        secrets = camelContext.getVaultConfiguration().azure().getSecrets();

        // Auto-detect secrets from the Azure properties function only when it has already
        // been registered/resolved by Camel. Resolving it speculatively here would start the
        // Key Vault client even when no azure: property function is used, forcing unrelated
        // Event Hubs notification users to configure Key Vault credentials.
        PropertiesComponent pc = camelContext.getPropertiesComponent();
        if (pc.hasPropertiesFunction("azure")) {
            PropertiesFunction pf = pc.getPropertiesFunction("azure");
            if (pf instanceof KeyVaultPropertiesFunction keyVaultPropertiesFunction) {
                propertiesFunction = keyVaultPropertiesFunction;
                LOG.debug("Auto-detecting secrets from properties-function: {}", pf.getName());
            }
        }
        if (ObjectHelper.isEmpty(secrets) && propertiesFunction == null) {
            throw new IllegalArgumentException("Secrets must be configured on Azure Key vault configuration");
        }

        String eventhubConnectionString = null;
        String blobAccessKey = null;
        String blobAccountName = null;
        String blobContainerName = null;
        AzureVaultConfiguration azureVaultConfiguration = getCamelContext().getVaultConfiguration().azure();
        if (ObjectHelper.isNotEmpty(azureVaultConfiguration)) {
            eventhubConnectionString = azureVaultConfiguration.getEventhubConnectionString();
            blobAccessKey = azureVaultConfiguration.getBlobAccessKey();
            blobAccountName = azureVaultConfiguration.getBlobAccountName();
            blobContainerName = azureVaultConfiguration.getBlobContainerName();
        }
        if (eventProcessorClientFactory != null) {
            eventProcessorClient = eventProcessorClientFactory.get();
        } else if (ObjectHelper.isNotEmpty(eventhubConnectionString) && ObjectHelper.isNotEmpty(blobAccessKey)
                && ObjectHelper.isNotEmpty(blobAccountName) && ObjectHelper.isNotEmpty(blobContainerName)) {
            BlobContainerAsyncClient c = new BlobContainerClientBuilder()
                    .endpoint(String.format(Locale.ROOT, "https://%s" + BLOB_SERVICE_URI_SEGMENT, blobAccountName))
                    .containerName(blobContainerName)
                    .credential(new StorageSharedKeyCredential(blobAccountName, blobAccessKey)).buildAsyncClient();

            EventProcessorClientBuilder eventProcessorClientBuilder = new EventProcessorClientBuilder()
                    .checkpointStore(new BlobCheckpointStore(c)).consumerGroup("$Default")
                    .connectionString(eventhubConnectionString).processEvent(this::onEventListener)
                    .processError(this::onErrorListener).transportType(AmqpTransportType.AMQP);

            eventProcessorClient = eventProcessorClientBuilder.buildEventProcessorClient();
        } else {
            throw new RuntimeCamelException(
                    "Using the Azure Key Vault Secret refresh task requires setting Eventhub connection String, Blob Account Name, Blob Access Key and Blob Container Name  as application properties ");
        }
        eventProcessorClient.start();
    }

    @Override
    protected void doShutdown() throws Exception {
        synchronized (eventProcessingLock) {
            stopping = true;
            while (activeEventCallbacks > 0) {
                eventProcessingLock.wait();
            }
        }
        super.doShutdown();

        if (eventProcessorClient != null) {
            try {
                eventProcessorClient.stop();
            } catch (Exception e) {
                // ignore
            }
            eventProcessorClient = null;
        }

        updates.clear();
        partitionsWithUncheckpointedFailure.clear();
    }

    @Override
    public void run() {
        lastCheckTime = Instant.now();
    }

    protected boolean matchSecret(String name) {
        Set<String> set = new HashSet<>();
        if (secrets != null) {
            for (String entry : secrets.split(",")) {
                if (!entry.isBlank()) {
                    set.add(entry.trim());
                }
            }
        }
        if (propertiesFunction != null) {
            set.addAll(propertiesFunction.getSecrets());
        }

        for (String part : set) {
            boolean result = name.contains(part) || PatternHelper.matchPattern(name, part);
            LOG.trace("Matching secret id: {}={} -> {}", name, part, result);
            if (result) {
                return true;
            }
        }

        return false;
    }

    @Override
    public String toString() {
        return "Azure Secrets Refresh Task";
    }

    protected void onEventListener(final EventContext eventContext) {
        synchronized (eventProcessingLock) {
            if (stopping) {
                return;
            }
            activeEventCallbacks++;
        }
        try {
            processEvent(eventContext);
        } finally {
            synchronized (eventProcessingLock) {
                activeEventCallbacks--;
                eventProcessingLock.notifyAll();
            }
        }
    }

    private void processEvent(final EventContext eventContext) {
        boolean triggerReloading = false;
        String partitionId = eventContext.getPartitionContext().getPartitionId();

        final JsonNode actualObj = retrieveEventData(eventContext);

        for (int i = 0; i < actualObj.size(); i++) {
            String secret = actualObj.get(i).get("subject").stringValue(null);
            String eventType = actualObj.get(i).get("eventType").stringValue(null);
            if (ObjectHelper.isNotEmpty(secret) && ObjectHelper.isNotEmpty(eventType)) {
                if (eventType.equalsIgnoreCase(SECRET_VERSION_ADD)) {
                    if (matchSecret(secret)) {
                        Instant enqueuedTime = eventContext.getEventData().getEnqueuedTime();
                        if (ObjectHelper.isNotEmpty(enqueuedTime)) {
                            // Event Grid notifications may be delivered late or out of order. Keep the latest
                            // observed timestamp rather than moving the diagnostic state backwards.
                            updates.merge(secret, enqueuedTime,
                                    (previous, current) -> previous.isAfter(current) ? previous : current);
                        }
                        if (isReloadEnabled()) {
                            LOG.info("Update for Azure secret: {} detected, triggering CamelContext reload", secret);
                            triggerReloading = true;
                        }
                    }
                }
            }
        }
        if (triggerReloading) {
            ContextReloadStrategy reload = camelContext.hasService(ContextReloadStrategy.class);
            if (reload != null) {
                // trigger reload
                lastReloadTime = Instant.now();
                if (!reload.tryReload(this)) {
                    // Do not checkpoint this event or later events in this partition until a subsequent matching
                    // notification successfully refreshes the current secret values. A restart/rebalance will then
                    // resume from the last successful checkpoint and replay the failed notification.
                    partitionsWithUncheckpointedFailure.add(partitionId);
                    LOG.warn("Azure secret refresh failed; withholding the Event Hubs checkpoint for partition {}",
                            partitionId);
                } else {
                    partitionsWithUncheckpointedFailure.remove(partitionId);
                }
            }
        }
        // Checkpoint after processing so that after a restart the processor resumes
        // from the next event rather than from EventPosition.latest() (the default when no checkpoint exists)
        if (!partitionsWithUncheckpointedFailure.contains(partitionId)) {
            eventContext.updateCheckpoint();
        }
    }

    private static JsonNode retrieveEventData(EventContext eventContext) {
        try {
            return MAPPER.readTree(eventContext.getEventData().getBodyAsString());
        } catch (JacksonException e) {
            LOG.warn("Unable to process event data body: {}", e.getMessage(), e);
            // Return empty array instead of throwing exception - the calling code handles empty arrays
            // gracefully by not executing the loop when size() is 0
            return MAPPER.createArrayNode();
        }
    }

    public void onErrorListener(final ErrorContext errorContext) {
        String partitionId = errorContext.getPartitionContext().getPartitionId();
        LOG.warn("Error in Azure Key Vault Event Hubs secret refresh processor for partition {}",
                partitionId, errorContext.getThrowable());
    }
}
