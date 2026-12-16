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
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.TimeUnit;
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
import org.apache.camel.support.SecretRotationRetryPolicy;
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
    private static final int MAX_PROCESSED_EVENT_IDS = 10_000;
    private static final int MAX_PENDING_EVENT_IDS_PER_PARTITION = 10_000;
    private static final String EVENT_WITHOUT_ID_PREFIX = "__camel_event_without_id__:";
    private static final long SHUTDOWN_CALLBACK_TIMEOUT_MILLIS = 30_000;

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
    private volatile int failedReloads;
    private long refreshPeriodMillis = 30000;
    private volatile Instant nextReloadAttempt;
    private final Map<String, Instant> updates = new ConcurrentHashMap<>();
    private final Set<String> partitionsWithUncheckpointedFailure = ConcurrentHashMap.newKeySet();
    private final Object eventProcessingLock = new Object();
    // Event Grid event IDs are globally unique; the completed cache is shared across partitions. Failed IDs are
    // retained separately per partition until a successful context-wide refresh allows those partitions to advance.
    private final Object eventDeduplicationLock = new Object();
    // Guarded by eventDeduplicationLock: callbacks only enqueue events while a context reload is in flight.
    private boolean reloadInProgress;
    private long anonymousEventSequence;
    private final LinkedHashMap<String, Boolean> processedEventIds = new LinkedHashMap<>(128, 0.75f, true) {
        @Override
        protected boolean removeEldestEntry(Map.Entry<String, Boolean> eldest) {
            return size() > MAX_PROCESSED_EVENT_IDS;
        }
    };
    private final Map<String, Set<String>> pendingEventIdsByPartition = new HashMap<>();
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

    /** Number of consecutive context reload failures for pending Event Hubs updates. */
    public int getFailedReloads() {
        return failedReloads;
    }

    @Override
    protected void doStart() throws Exception {
        super.doStart();
        failedReloads = 0;
        refreshPeriodMillis = camelContext.getVaultConfiguration().azure().getRefreshPeriod();
        nextReloadAttempt = null;
        synchronized (eventProcessingLock) {
            stopping = false;
        }
        synchronized (eventDeduplicationLock) {
            reloadInProgress = false;
            anonymousEventSequence = 0;
            processedEventIds.clear();
            pendingEventIdsByPartition.clear();
        }
        updates.clear();
        partitionsWithUncheckpointedFailure.clear();

        // specific secrets
        secrets = camelContext.getVaultConfiguration().azure().getSecrets();

        // Camel Main can start this task before route placeholders are resolved. Look up the function
        // lazily instead of testing the already-resolved properties-function map.
        PropertiesComponent pc = camelContext.getPropertiesComponent();
        PropertiesFunction pf = pc.getPropertiesFunction("azure");
        if (pf instanceof KeyVaultPropertiesFunction keyVaultPropertiesFunction) {
            propertiesFunction = keyVaultPropertiesFunction;
            LOG.debug("Auto-detecting secrets from properties-function: {}", pf.getName());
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
        boolean interrupted = false;
        boolean callbacksDrained;
        synchronized (eventProcessingLock) {
            stopping = true;
            long deadline = System.nanoTime() + TimeUnit.MILLISECONDS.toNanos(SHUTDOWN_CALLBACK_TIMEOUT_MILLIS);
            while (activeEventCallbacks > 0) {
                long remaining = deadline - System.nanoTime();
                if (remaining <= 0) {
                    break;
                }
                try {
                    TimeUnit.NANOSECONDS.timedWait(eventProcessingLock, remaining);
                } catch (InterruptedException e) {
                    interrupted = true;
                    break;
                }
            }
            callbacksDrained = activeEventCallbacks == 0;
            if (!callbacksDrained) {
                LOG.warn(
                        "Timed out waiting {} ms for Azure Event Hubs callbacks to finish during shutdown; {} callback(s) remain active",
                        SHUTDOWN_CALLBACK_TIMEOUT_MILLIS, activeEventCallbacks);
            }
        }
        super.doShutdown();

        EventProcessorClient client = eventProcessorClient;
        eventProcessorClient = null;
        if (client != null) {
            try {
                client.stop();
            } catch (Exception e) {
                LOG.warn("Unable to stop the Azure Event Hubs secret refresh processor cleanly", e);
            }
        }

        // Do not contend with an event callback that exceeded the drain timeout. State is bounded and will be reset
        // on the next start; the callback may still finish safely after shutdown has been requested.
        if (callbacksDrained) {
            synchronized (eventDeduplicationLock) {
                processedEventIds.clear();
                pendingEventIdsByPartition.clear();
            }
            updates.clear();
            partitionsWithUncheckpointedFailure.clear();
        }
        if (interrupted) {
            Thread.currentThread().interrupt();
        }
    }

    @Override
    public void run() {
        lastCheckTime = Instant.now();

        ContextReloadStrategy reload;
        Map<String, Set<String>> pendingSnapshot;
        synchronized (eventDeduplicationLock) {
            if (pendingEventIdsByPartition.isEmpty() || reloadInProgress
                    || (nextReloadAttempt != null && Instant.now().isBefore(nextReloadAttempt))) {
                return;
            }
            reload = camelContext.hasService(ContextReloadStrategy.class);
            if (reload == null) {
                return;
            }
            // Snapshot only the notifications this reload is responsible for. Event callbacks can continue to
            // record later notifications while the full CamelContext reload runs outside the deduplication lock.
            reloadInProgress = true;
            pendingSnapshot = snapshotPendingEvents();
            lastReloadTime = Instant.now();
        }

        boolean succeeded = false;
        try {
            succeeded = tryReload(reload);
        } finally {
            synchronized (eventDeduplicationLock) {
                reloadInProgress = false;
                finishReload(succeeded, pendingSnapshot);
            }
        }
    }

    /** Must be called while holding eventDeduplicationLock. */
    private void completePendingEvents(Map<String, Set<String>> completedSnapshot) {
        Set<String> completedIds = new HashSet<>();
        for (Set<String> eventIds : completedSnapshot.values()) {
            completedIds.addAll(eventIds);
        }
        rememberProcessedEventIds(completedIds);

        // Remove only notifications covered by this reload. Events received while tryReload() was running remain
        // pending, including events from partitions that were already part of the snapshot.
        for (Set<String> pending : pendingEventIdsByPartition.values()) {
            pending.removeAll(completedIds);
        }
        pendingEventIdsByPartition.entrySet().removeIf(entry -> entry.getValue().isEmpty());
        partitionsWithUncheckpointedFailure.clear();
        partitionsWithUncheckpointedFailure.addAll(pendingEventIdsByPartition.keySet());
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
        String partitionId = eventContext.getPartitionContext().getPartitionId();
        Set<String> eventIdsToRemember = new LinkedHashSet<>();
        ContextReloadStrategy reload = null;
        Map<String, Set<String>> pendingSnapshot = null;

        synchronized (eventDeduplicationLock) {
            boolean triggerReloading = collectEventIds(eventContext, eventIdsToRemember);
            if (triggerReloading) {
                Set<String> pending = pendingEventIdsByPartition.computeIfAbsent(partitionId,
                        ignored -> new LinkedHashSet<>());
                pending.addAll(eventIdsToRemember);
                while (pending.size() > MAX_PENDING_EVENT_IDS_PER_PARTITION) {
                    pending.remove(pending.iterator().next());
                }
                partitionsWithUncheckpointedFailure.add(partitionId);

                // Only one reload is in flight. Other Event Hubs callbacks record their notifications and return
                // without waiting for a route restart; the timer or a later callback will process the remainder.
                if (!reloadInProgress) {
                    reload = camelContext.hasService(ContextReloadStrategy.class);
                    if (reload != null) {
                        reloadInProgress = true;
                        pendingSnapshot = snapshotPendingEvents();
                        lastReloadTime = Instant.now();
                    } else {
                        LOG.warn(
                                "No ContextReloadStrategy is available for Azure secret refresh; "
                                 + "withholding checkpoint for partition {}",
                                partitionId);
                    }
                }
            }
        }

        if (reload != null) {
            boolean succeeded = false;
            try {
                succeeded = tryReload(reload);
            } finally {
                synchronized (eventDeduplicationLock) {
                    reloadInProgress = false;
                    finishReload(succeeded, pendingSnapshot);
                }
            }
        }

        boolean checkpoint;
        synchronized (eventDeduplicationLock) {
            checkpoint = !partitionsWithUncheckpointedFailure.contains(partitionId);
        }
        if (checkpoint) {
            eventContext.updateCheckpoint();
        }
    }

    /** Must be called while holding eventDeduplicationLock. */
    private boolean collectEventIds(final EventContext eventContext, Set<String> eventIdsToRemember) {
        boolean triggerReloading = false;
        final JsonNode actualObj = retrieveEventData(eventContext);

        for (int i = 0; i < actualObj.size(); i++) {
            JsonNode event = actualObj.get(i);
            if (event == null || !event.isObject()) {
                LOG.debug("Ignoring non-object entry in Azure Key Vault event notification");
                continue;
            }
            JsonNode subjectNode = event.get("subject");
            JsonNode eventTypeNode = event.get("eventType");
            JsonNode eventIdNode = event.get("id");
            String secret = subjectNode != null ? subjectNode.stringValue(null) : null;
            String eventType = eventTypeNode != null ? eventTypeNode.stringValue(null) : null;
            String eventId = eventIdNode != null ? eventIdNode.stringValue(null) : null;
            if (ObjectHelper.isNotEmpty(secret) && ObjectHelper.isNotEmpty(eventType)
                    && eventType.equalsIgnoreCase(SECRET_VERSION_ADD) && matchSecret(secret)) {
                // Event Grid IDs are globally unique; cache them only after a successful or terminal refresh.
                if (ObjectHelper.isNotEmpty(eventId)) {
                    if (isEventIdProcessed(eventId) || !eventIdsToRemember.add(eventId)) {
                        continue;
                    }
                } else {
                    // Keep an uncheckpointed marker even for synthetic/test events without an Event Grid ID.
                    eventIdsToRemember.add(EVENT_WITHOUT_ID_PREFIX + (++anonymousEventSequence));
                }
                Instant enqueuedTime = eventContext.getEventData().getEnqueuedTime();
                if (ObjectHelper.isNotEmpty(enqueuedTime)) {
                    // Event Grid notifications may be delivered late or out of order. Keep the latest observed time.
                    updates.merge(secret, enqueuedTime,
                            (previous, current) -> previous.isAfter(current) ? previous : current);
                }
                if (isReloadEnabled()) {
                    LOG.info("Update for Azure secret: {} detected, triggering CamelContext reload", secret);
                    triggerReloading = true;
                }
            }
        }
        return triggerReloading;
    }

    /** Must be called while holding eventDeduplicationLock. */
    private Map<String, Set<String>> snapshotPendingEvents() {
        Map<String, Set<String>> snapshot = new HashMap<>();
        pendingEventIdsByPartition.forEach((partition, eventIds) -> snapshot.put(partition, new LinkedHashSet<>(eventIds)));
        return snapshot;
    }

    /** Performs the context reload without holding eventDeduplicationLock. */
    private boolean tryReload(ContextReloadStrategy reload) {
        try {
            return reload.tryReload(this);
        } catch (RuntimeException e) {
            LOG.warn("Error reloading CamelContext after an Azure secret update: {}", e.getMessage(), e);
            return false;
        }
    }

    /** Must be called while holding eventDeduplicationLock. */
    private void finishReload(boolean succeeded, Map<String, Set<String>> pendingSnapshot) {
        if (succeeded) {
            failedReloads = 0;
            nextReloadAttempt = null;
            completePendingEvents(pendingSnapshot);
            return;
        }

        failedReloads = SecretRotationRetryPolicy.increment(failedReloads);
        int maxReloadAttempts = camelContext.getVaultConfiguration().azure().getRefreshMaxReloadAttempts();
        if (SecretRotationRetryPolicy.isExhausted(failedReloads, maxReloadAttempts)) {
            LOG.error("The Azure secret refresh retry limit of {} failed reload attempts was reached. "
                      + "Treating notifications included in this reload as terminal failures; "
                      + "later rotations will still be processed.",
                    maxReloadAttempts);
            failedReloads = 0;
            nextReloadAttempt = null;
            completePendingEvents(pendingSnapshot);
        } else {
            nextReloadAttempt = Instant.now().plusMillis(refreshPeriodMillis);
            LOG.warn("Azure secret refresh reload failed on attempt {}; retrying no sooner than {} ms",
                    failedReloads, refreshPeriodMillis);
        }
    }

    private boolean isEventIdProcessed(String eventId) {
        // get() (rather than containsKey()) also refreshes the entry's position in the access-ordered LRU cache.
        return processedEventIds.get(eventId) != null;
    }

    private void rememberProcessedEventIds(Set<String> eventIds) {
        for (String eventId : eventIds) {
            if (ObjectHelper.isNotEmpty(eventId) && !eventId.startsWith(EVENT_WITHOUT_ID_PREFIX)) {
                processedEventIds.put(eventId, Boolean.TRUE);
            }
        }
    }

    private static JsonNode retrieveEventData(EventContext eventContext) {
        try {
            JsonNode data = MAPPER.readTree(eventContext.getEventData().getBodyAsString());
            if (data == null) {
                return MAPPER.createArrayNode();
            }
            if (data.isArray()) {
                return data;
            }
            if (data.isObject()) {
                return MAPPER.createArrayNode().add(data);
            }
            LOG.warn("Ignoring Azure Key Vault event notification with an unexpected JSON value type");
        } catch (JacksonException e) {
            // Avoid logging the body or parser message because the payload may contain secret metadata.
            LOG.warn("Unable to process Azure Key Vault event notification body ({})", e.getClass().getSimpleName());
        }
        return MAPPER.createArrayNode();
    }

    public void onErrorListener(final ErrorContext errorContext) {
        String partitionId = errorContext.getPartitionContext().getPartitionId();
        LOG.warn("Error in Azure Key Vault Event Hubs secret refresh processor for partition {}",
                partitionId, errorContext.getThrowable());
    }
}
