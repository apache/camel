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

import java.io.InputStream;
import java.time.Instant;
import java.util.Collections;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.function.Supplier;

import com.google.api.core.ApiService;
import com.google.api.gax.core.CredentialsProvider;
import com.google.api.gax.core.FixedCredentialsProvider;
import com.google.auth.Credentials;
import com.google.auth.oauth2.GoogleCredentials;
import com.google.auth.oauth2.ServiceAccountCredentials;
import com.google.cloud.pubsub.v1.AckReplyConsumer;
import com.google.cloud.pubsub.v1.MessageReceiver;
import com.google.cloud.pubsub.v1.Subscriber;
import com.google.pubsub.v1.ProjectSubscriptionName;
import com.google.pubsub.v1.PubsubMessage;
import org.apache.camel.CamelContext;
import org.apache.camel.CamelContextAware;
import org.apache.camel.RuntimeCamelException;
import org.apache.camel.component.google.secret.manager.GoogleSecretManagerPropertiesFunction;
import org.apache.camel.spi.ContextReloadStrategy;
import org.apache.camel.spi.PropertiesComponent;
import org.apache.camel.spi.PropertiesFunction;
import org.apache.camel.spi.annotations.PeriodicTask;
import org.apache.camel.support.PatternHelper;
import org.apache.camel.support.ResourceHelper;
import org.apache.camel.support.SecretRotationRetryPolicy;
import org.apache.camel.support.service.ServiceSupport;
import org.apache.camel.util.ObjectHelper;
import org.apache.camel.vault.GcpVaultConfiguration;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Period task which checks if Google secrets has been updated and can trigger Camel to be reloaded.
 */
@PeriodicTask("gcp-secret-refresh")
public class PubsubReloadTriggerTask extends ServiceSupport implements CamelContextAware, Runnable {

    private static final String CAMEL_VAULT_GCP_SERVICE_ACCOUNT_KEY = "CAMEL_VAULT_GCP_SERVICE_ACCOUNT_KEY";
    private static final String CAMEL_VAULT_GCP_PROJECT_ID = "CAMEL_VAULT_GCP_PROJECT_ID";
    private static final String CAMEL_VAULT_GCP_USE_DEFAULT_INSTANCE = "CAMEL_VAULT_GCP_USE_DEFAULT_INSTANCE";
    private static final String CAMEL_VAULT_GCP_SUBSCRIPTION_NAME = "CAMEL_VAULT_GCP_SUBSCRIPTION_NAME";

    private static final Logger LOG = LoggerFactory.getLogger(PubsubReloadTriggerTask.class);

    private CamelContext camelContext;
    private boolean reloadEnabled = true;
    private String secrets;
    // run() runs on the timer thread that all the periodic tasks of the CamelContext share: how long it waits for the
    // subscriber it starts to be running
    private static final long SUBSCRIBER_START_TIMEOUT = 5000;
    // Pub/Sub is at-least-once. Bound the message-ID cache used to suppress duplicate delivery; update timestamps
    // are merged monotonically so a distinct late notification never moves diagnostics backwards.
    private static final int MAX_PROCESSED_MESSAGE_IDS = 10_000;
    private static final int MAX_FAILED_RELOAD_MESSAGE_IDS = 10_000;
    // builds a new subscriber with the receiver of this task: set by doStart (package-private for tests)
    Supplier<Subscriber> subscriberFactory;
    private volatile Subscriber subscriber;
    // subscribers in a row that failed or stopped (only used by run(), on the timer thread)
    private int failedSubscribers;
    private GoogleSecretManagerPropertiesFunction propertiesFunction;
    private volatile Instant lastCheckTime;
    private volatile Instant lastReloadTime;
    private final Map<String, Instant> updates = new ConcurrentHashMap<>();
    private final Object messageProcessingLock = new Object();
    private final LinkedHashMap<String, Boolean> processedMessageIds = new LinkedHashMap<>(128, 0.75f, true) {
        @Override
        protected boolean removeEldestEntry(Map.Entry<String, Boolean> eldest) {
            return size() > MAX_PROCESSED_MESSAGE_IDS;
        }
    };
    private volatile boolean retryExhausted;
    // Bound retry state for messages that are dead-lettered or expire before retry exhaustion.
    private final LinkedHashMap<String, Integer> failedReloadsByMessageId = new LinkedHashMap<>(128, 0.75f, true) {
        @Override
        protected boolean removeEldestEntry(Map.Entry<String, Integer> eldest) {
            return size() > MAX_FAILED_RELOAD_MESSAGE_IDS;
        }
    };

    public PubsubReloadTriggerTask() {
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
     * Whether Camel should be reloaded on GCP secret updated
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
     * Last time this task checked GCP for updated secrets: the last refresh that found the Google Pub/Sub subscriber
     * running (or that ran before the task was started).
     */
    public Instant getLastCheckTime() {
        return lastCheckTime;
    }

    /**
     * Last time GCP secrets update triggered reload.
     */
    public Instant getLastReloadTime() {
        return lastReloadTime;
    }

    /** Total failed reload attempts currently tracked across pending Pub/Sub messages. */
    public int getFailedReloads() {
        synchronized (messageProcessingLock) {
            return failedReloadsByMessageId.values().stream().mapToInt(Integer::intValue).sum();
        }
    }

    @Override
    protected void doStart() throws Exception {
        super.doStart();
        synchronized (messageProcessingLock) {
            processedMessageIds.clear();
            failedReloadsByMessageId.clear();
            retryExhausted = false;
        }

        // specific secrets
        secrets = camelContext.getVaultConfiguration().gcp().getSecrets();

        // auto-detect secrets in-use
        PropertiesComponent pc = camelContext.getPropertiesComponent();
        PropertiesFunction pf = pc.getPropertiesFunction("gcp");
        if (pf instanceof GoogleSecretManagerPropertiesFunction) {
            propertiesFunction = (GoogleSecretManagerPropertiesFunction) pf;
            LOG.debug("Auto-detecting secrets from properties-function: {}", pf.getName());
        }

        if (ObjectHelper.isEmpty(secrets) && propertiesFunction == null) {
            throw new IllegalArgumentException("Secrets must be configured on GCP vault configuration");
        }

        // Tests may inject a real emulator-backed Subscriber without requiring application-default GCP credentials.
        if (subscriberFactory == null) {
            String serviceAccountKey = System.getenv(CAMEL_VAULT_GCP_SERVICE_ACCOUNT_KEY);
            boolean useDefaultInstance = Boolean.parseBoolean(System.getenv(CAMEL_VAULT_GCP_USE_DEFAULT_INSTANCE));
            String projectId = System.getenv(CAMEL_VAULT_GCP_PROJECT_ID);
            String subscription = System.getenv(CAMEL_VAULT_GCP_SUBSCRIPTION_NAME);
            if (ObjectHelper.isEmpty(serviceAccountKey) && ObjectHelper.isEmpty(projectId)
                    && ObjectHelper.isEmpty(subscription)) {
                GcpVaultConfiguration gcpVaultConfiguration = getCamelContext().getVaultConfiguration().gcp();
                if (ObjectHelper.isNotEmpty(gcpVaultConfiguration)) {
                    serviceAccountKey = gcpVaultConfiguration.getServiceAccountKey();
                    projectId = gcpVaultConfiguration.getProjectId();
                    useDefaultInstance = gcpVaultConfiguration.isUseDefaultInstance();
                    subscription = gcpVaultConfiguration.getSubscriptionName();
                }
            }
            CredentialsProvider credentialsProvider;
            if (ObjectHelper.isNotEmpty(serviceAccountKey) && ObjectHelper.isNotEmpty(projectId)
                    && ObjectHelper.isNotEmpty(subscription)) {
                InputStream resolveMandatoryResourceAsInputStream
                        = ResourceHelper.resolveMandatoryResourceAsInputStream(getCamelContext(), serviceAccountKey);
                Credentials myCredentials = ServiceAccountCredentials
                        .fromStream(resolveMandatoryResourceAsInputStream);
                credentialsProvider = FixedCredentialsProvider.create(myCredentials);
            } else if (useDefaultInstance && ObjectHelper.isNotEmpty(projectId) && ObjectHelper.isNotEmpty(subscription)) {
                credentialsProvider = FixedCredentialsProvider.create(GoogleCredentials.getApplicationDefault());
            } else {
                throw new RuntimeCamelException(
                        "Using the GCP Secret refresh task requires setting GCP service account key, project Id and Google Pubsub subscription name as application properties or environment variables");
            }
            ProjectSubscriptionName subscriptionName = ProjectSubscriptionName.of(projectId, subscription);
            subscriberFactory = () -> Subscriber.newBuilder(subscriptionName, new FilteringEventMessageReceiver())
                    .setCredentialsProvider(credentialsProvider)
                    .build();
        }
        subscriber = subscriberFactory.get();
    }

    @Override
    protected void doShutdown() throws Exception {
        super.doShutdown();

        if (subscriber != null) {
            try {
                subscriber.stopAsync();
            } catch (Exception e) {
                // ignore
            }
            subscriber = null;
        }

        updates.clear();
        synchronized (messageProcessingLock) {
            processedMessageIds.clear();
            failedReloadsByMessageId.clear();
            retryExhausted = false;
        }
    }

    /** Stops Pub/Sub without acknowledging the failed update; restart the application to resume delivery. */
    private void pauseSubscriber(String reason) {
        if (retryExhausted) {
            return;
        }
        retryExhausted = true;
        LOG.error("{}. The Pub/Sub update is not acknowledged and remains pending; restart the application "
                  + "after correcting the cause to resume secret refresh.",
                reason);
        Subscriber current = subscriber;
        if (current != null) {
            current.stopAsync();
        }
    }

    @Override
    public void run() {
        if (retryExhausted) {
            lastCheckTime = Instant.now();
            return;
        }
        Subscriber current = subscriber;
        if (current == null) {
            lastCheckTime = Instant.now();
            return;
        }
        ApiService.State state = current.state();
        // running at the previous refresh already, so its streaming pull works: a subscriber that has just started
        // reports RUNNING before the service answers its streaming pull, which can still be refused right after
        boolean runningSincePreviousRefresh = state == ApiService.State.RUNNING;
        if (state == ApiService.State.FAILED || state == ApiService.State.TERMINATED) {
            if (!isRunAllowed()) {
                return;
            }
            // a Subscriber that failed (for example on a non-retryable status of its streaming pull, such as
            // PERMISSION_DENIED) receives nothing any more and cannot be started again: replace it with a new one
            failedSubscribers++;
            logSubscriberNotRunning(current, state);
            current = subscriberFactory.get();
            subscriber = current;
            state = current.state();
        }
        // the subscriber is push based, so it only has to be started once. A Google ApiService can only be
        // started while it is still NEW, starting it again on every period would fail with an IllegalStateException
        if (state == ApiService.State.NEW) {
            current.startAsync();
            if (!isRunAllowed()) {
                // stopped meanwhile: doShutdown may have missed the new subscriber
                current.stopAsync();
                return;
            }
            try {
                // run() runs on the timer thread that all the periodic tasks of the CamelContext share: do not wait
                // without a bound
                current.awaitRunning(SUBSCRIBER_START_TIMEOUT, TimeUnit.MILLISECONDS);
            } catch (TimeoutException e) {
                LOG.debug("The Google Pub/Sub subscriber of the GCP secret refresh task is not running after {} ms,"
                          + " it is checked again at the next refresh",
                        SUBSCRIBER_START_TIMEOUT);
            } catch (IllegalStateException e) {
                // it failed while starting: it is reported and replaced at the next refresh
                LOG.debug("The Google Pub/Sub subscriber of the GCP secret refresh task failed to start", e);
            }
        }
        // only a running subscriber receives the secret events: the dev console shows a stale last check otherwise. A
        // subscriber that replaced a failed one counts once it is still running at the next refresh, so that while
        // the streaming pull keeps being refused there is one WARN, and the last check does not move
        if (current.state() == ApiService.State.RUNNING && (failedSubscribers == 0 || runningSincePreviousRefresh)) {
            lastCheckTime = Instant.now();
            if (failedSubscribers > 0) {
                LOG.info("The Google Pub/Sub subscriber of the GCP secret refresh task is running again, after {}"
                         + " subscriber(s) that did not run",
                        failedSubscribers);
                failedSubscribers = 0;
            }
        }
    }

    private void logSubscriberNotRunning(Subscriber current, ApiService.State state) {
        String cause = "stopped";
        if (state == ApiService.State.FAILED) {
            // the failure cause of the Subscriber wraps the failure of its streaming pull (the gRPC status)
            Throwable root = current.failureCause();
            while (root.getCause() != null && root.getCause() != root) {
                root = root.getCause();
            }
            cause = root.toString();
            LOG.debug("The Google Pub/Sub subscriber of the GCP secret refresh task failed", current.failureCause());
        }
        if (failedSubscribers == 1) {
            // the first one in a row at WARN, the repeats at DEBUG (a subscriber that runs again is logged at INFO)
            LOG.warn("The Google Pub/Sub subscriber of the GCP secret refresh task is {} ({}): starting a new subscriber",
                    state, cause);
        } else {
            LOG.debug("The Google Pub/Sub subscriber of the GCP secret refresh task is {} ({}), {} times in a row:"
                      + " starting a new subscriber",
                    state, cause, failedSubscribers);
        }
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
        return "Google Secrets Refresh Task";
    }

    public class FilteringEventMessageReceiver implements MessageReceiver {

        private static final String SECRET_UPDATE = "SECRET_UPDATE";
        private static final String SECRET_VERSION_ADD = "SECRET_VERSION_ADD";

        @Override
        public void receiveMessage(PubsubMessage message, AckReplyConsumer consumer) {
            // Pub/Sub NACKs are immediate; redelivery timing is controlled by the subscription retry policy.
            // Keep a separate failure budget for each Pub/Sub message ID so concurrent rotations cannot consume
            // one another's attempts. The lock order is messageProcessingLock -> reload strategy lock.
            synchronized (messageProcessingLock) {
                if (retryExhausted) {
                    consumer.nack();
                    return;
                }
                String messageId = message.getMessageId();
                String retryKey = messageRetryKey(message);
                if (ObjectHelper.isNotEmpty(messageId) && processedMessageIds.containsKey(messageId)) {
                    consumer.ack();
                    return;
                }

                boolean triggerReloading = false;
                String trackedSecretId = null;
                String secretId = message.getAttributesMap().get("secretId");
                String eventType = message.getAttributesMap().get("eventType");
                if (SECRET_UPDATE.equalsIgnoreCase(eventType) || SECRET_VERSION_ADD.equalsIgnoreCase(eventType)) {
                    if (secretId != null && matchSecret(secretId)) {
                        trackedSecretId = secretId;
                        Instant publishTime = Instant.ofEpochSecond(
                                message.getPublishTime().getSeconds(), message.getPublishTime().getNanos());
                        int secretNameBeginInd = secretId.lastIndexOf("/") + 1;
                        String secretName = secretId.substring(secretNameBeginInd);
                        // Distinct messages can be delivered out of order. Process each distinct message (a reload
                        // reads the provider's current value), but never move the diagnostic update time backwards.
                        updates.merge(secretName, publishTime,
                                (previous, current) -> previous.isAfter(current) ? previous : current);
                        if (isReloadEnabled()) {
                            LOG.info("Update for GCP secret: {} detected, triggering CamelContext reload", secretId);
                            triggerReloading = true;
                        }
                    }
                }

                if (!triggerReloading) {
                    if (trackedSecretId != null) {
                        rememberProcessedMessage(messageId);
                    }
                    consumer.ack();
                    return;
                }

                ContextReloadStrategy reload = camelContext.hasService(ContextReloadStrategy.class);
                if (reload == null) {
                    pauseSubscriber("No ContextReloadStrategy is available for the GCP secret update");
                    consumer.nack();
                    return;
                }

                lastReloadTime = Instant.now();
                boolean succeeded;
                try {
                    // Use the result of this invocation, not a delta of the context-wide failure counter.
                    succeeded = reload.tryReload(this);
                } catch (RuntimeException e) {
                    LOG.warn("Error reloading CamelContext after a GCP secret update: {}", e.getMessage(), e);
                    succeeded = false;
                }
                if (succeeded) {
                    failedReloadsByMessageId.remove(retryKey);
                    rememberProcessedMessage(messageId);
                    consumer.ack();
                } else {
                    int failedReloads = SecretRotationRetryPolicy.increment(
                            failedReloadsByMessageId.getOrDefault(retryKey, 0));
                    failedReloadsByMessageId.put(retryKey, failedReloads);
                    int maxReloadAttempts = camelContext.getVaultConfiguration().gcp().getRefreshMaxReloadAttempts();
                    if (SecretRotationRetryPolicy.isExhausted(failedReloads, maxReloadAttempts)) {
                        LOG.error(
                                "The GCP secret refresh retry limit of {} failed context reload attempts was reached for message {}. "
                                  + "Treating this notification as a terminal failure; later rotations will still be processed.",
                                maxReloadAttempts, messageId);
                        failedReloadsByMessageId.remove(retryKey);
                        rememberProcessedMessage(messageId);
                        consumer.ack();
                    } else {
                        if (failedReloads == 1 || (failedReloads & (failedReloads - 1)) == 0) {
                            LOG.warn("GCP secret refresh failed for Pub/Sub message {} (context reload attempt {}); "
                                     + "the notification remains pending",
                                    messageId, failedReloads);
                        }
                        consumer.nack();
                    }
                }
            }
        }

        private String messageRetryKey(PubsubMessage message) {
            String messageId = message.getMessageId();
            if (ObjectHelper.isNotEmpty(messageId)) {
                return messageId;
            }
            // Pub/Sub always assigns a message ID. Keep a deterministic fallback for receiver unit tests and
            // custom MessageReceiver callers that construct messages directly.
            return message.getAttributesMap().getOrDefault("secretId", "") + "|"
                   + message.getAttributesMap().getOrDefault("eventType", "") + "|"
                   + message.getPublishTime().getSeconds() + ':' + message.getPublishTime().getNanos();
        }

        private void rememberProcessedMessage(String messageId) {
            if (ObjectHelper.isNotEmpty(messageId)) {
                processedMessageIds.put(messageId, Boolean.TRUE);
            }
        }

    }
}
