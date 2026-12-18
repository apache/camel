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

import java.time.Duration;
import java.time.Instant;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.TimeUnit;

import org.apache.camel.CamelContext;
import org.apache.camel.CamelContextAware;
import org.apache.camel.RuntimeCamelException;
import org.apache.camel.component.ibm.secrets.manager.IBMSecretsManagerPropertiesFunction;
import org.apache.camel.spi.ContextReloadStrategy;
import org.apache.camel.spi.PropertiesComponent;
import org.apache.camel.spi.PropertiesFunction;
import org.apache.camel.spi.annotations.PeriodicTask;
import org.apache.camel.support.PatternHelper;
import org.apache.camel.support.SecretRotationRetryPolicy;
import org.apache.camel.support.service.ServiceSupport;
import org.apache.camel.util.ObjectHelper;
import org.apache.camel.vault.IBMSecretsManagerVaultConfiguration;
import org.apache.kafka.clients.CommonClientConfigs;
import org.apache.kafka.clients.consumer.ConsumerConfig;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.apache.kafka.clients.consumer.ConsumerRecords;
import org.apache.kafka.clients.consumer.KafkaConsumer;
import org.apache.kafka.clients.consumer.OffsetAndMetadata;
import org.apache.kafka.common.TopicPartition;
import org.apache.kafka.common.config.SaslConfigs;
import org.apache.kafka.common.errors.InterruptException;
import org.apache.kafka.common.serialization.StringDeserializer;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.node.ArrayNode;

/**
 * Period task which checks if IBM secrets has been updated and can trigger Camel to be reloaded.
 */
@PeriodicTask("ibm-secret-refresh")
public class IBMEventStreamReloadTriggerTask extends ServiceSupport implements CamelContextAware, Runnable {

    private static final String CAMEL_VAULT_IBM_EVENTSTREAM_BOOTSTRAP_SERVERS_ENV
            = "CAMEL_VAULT_IBM_EVENTSTREAM_BOOTSTRAP_SERVERS";
    private static final String CAMEL_VAULT_IBM_EVENTSTREAM_TOPIC_ENV = "CAMEL_VAULT_IBM_EVENTSTREAM_TOPIC";
    private static final String CAMEL_VAULT_IBM_EVENTSTREAM_USERNAME_ENV = "CAMEL_VAULT_IBM_EVENTSTREAM_USERNAME";
    private static final String CAMEL_VAULT_IBM_EVENTSTREAM_PASSWORD_ENV = "CAMEL_VAULT_IBM_EVENTSTREAM_PASSWORD";
    private static final String CAMEL_VAULT_IBM_EVENTSTREAM_CONSUMER_GROUPID_ENV
            = "CAMEL_VAULT_IBM_EVENTSTREAM_CONSUMER_GROUP_ID";
    private static final String CAMEL_VAULT_IBM_EVENTSTREAM_CONSUMER_POLL_TIMEOUT_ENV
            = "CAMEL_VAULT_IBM_EVENTSTREAM_CONSUMER_POLL_TIMEOUT";

    private CamelContext camelContext;

    private boolean reloadEnabled = true;
    private String secrets;
    private IBMSecretsManagerPropertiesFunction propertiesFunction;
    private volatile Instant lastCheckTime;
    private volatile Instant lastReloadTime;
    private final Map<String, Instant> updates = new HashMap<>();
    private volatile int failedReloads;
    volatile KafkaConsumer<String, String> kafkaConsumer;
    private static final String IBM_SECRETS_MANAGER_SECRET_ROTATED_EVENT = "secret_rotated";
    // Backoff for Kafka poll() failures; reload failures are paced by the configured refreshPeriodMillis.
    private static final long POLL_RETRY_DELAY = 1000;
    private static final long MAX_POLL_RETRY_DELAY = 60000;
    private long refreshPeriodMillis = 30000;
    protected long pollTimeout;

    private static final Logger LOG = LoggerFactory.getLogger(IBMEventStreamReloadTriggerTask.class);

    @Override
    protected void doStart() throws Exception {
        super.doStart();
        failedReloads = 0;
        refreshPeriodMillis = camelContext.getVaultConfiguration().ibmSecretsManager().getRefreshPeriod();

        // auto-detect secrets in-use
        PropertiesComponent pc = camelContext.getPropertiesComponent();
        PropertiesFunction pf = pc.getPropertiesFunction("ibm");
        if (pf instanceof IBMSecretsManagerPropertiesFunction) {
            propertiesFunction = (IBMSecretsManagerPropertiesFunction) pf;
            LOG.debug("Auto-detecting secrets from properties-function: {}", pf.getName());
        }
        // specific secrets
        secrets = camelContext.getVaultConfiguration().ibmSecretsManager().getSecrets();
        if (ObjectHelper.isEmpty(secrets) && propertiesFunction == null) {
            throw new IllegalArgumentException("Secrets must be configured on IBM vault configuration");
        }

        String bootstrapServers = System.getenv(CAMEL_VAULT_IBM_EVENTSTREAM_BOOTSTRAP_SERVERS_ENV);
        String groupId = System.getenv(CAMEL_VAULT_IBM_EVENTSTREAM_CONSUMER_GROUPID_ENV);
        String topic = System.getenv(CAMEL_VAULT_IBM_EVENTSTREAM_TOPIC_ENV);
        String username = System.getenv(CAMEL_VAULT_IBM_EVENTSTREAM_USERNAME_ENV);
        String password = System.getenv(CAMEL_VAULT_IBM_EVENTSTREAM_PASSWORD_ENV);
        if (ObjectHelper.isNotEmpty(System.getenv(CAMEL_VAULT_IBM_EVENTSTREAM_CONSUMER_POLL_TIMEOUT_ENV))) {
            pollTimeout = Long.parseLong(System.getenv(CAMEL_VAULT_IBM_EVENTSTREAM_CONSUMER_POLL_TIMEOUT_ENV));
        } else {
            pollTimeout = getCamelContext().getVaultConfiguration().getIBMSecretsManagerVaultConfiguration()
                    .getEventStreamConsumerPollTimeout();
        }

        if (ObjectHelper.isEmpty(bootstrapServers) && ObjectHelper.isEmpty(groupId) && ObjectHelper.isEmpty(topic)
                && ObjectHelper.isEmpty(password)) {
            IBMSecretsManagerVaultConfiguration ibmVaultConfiguration
                    = getCamelContext().getVaultConfiguration().ibmSecretsManager();
            if (ObjectHelper.isNotEmpty(ibmVaultConfiguration)) {
                bootstrapServers = ibmVaultConfiguration.getEventStreamBootstrapServers();
                groupId = ibmVaultConfiguration.getEventStreamGroupId();
                topic = ibmVaultConfiguration.getEventStreamTopic();
                if (ObjectHelper.isEmpty(username)) {
                    username = ibmVaultConfiguration.getEventStreamUsername();
                }
                password = ibmVaultConfiguration.getEventStreamPassword();
            }
        }
        if (ObjectHelper.isEmpty(username)) {
            username = "token";
        }
        if (ObjectHelper.isEmpty(bootstrapServers) || ObjectHelper.isEmpty(groupId) || ObjectHelper.isEmpty(topic)
                || ObjectHelper.isEmpty(password)) {
            throw new RuntimeCamelException(
                    "Using the IBM Secrets Refresh Task requires setting IBM Event Stream bootstrap servers, topic, groupId, username and password as application properties or environment variables");
        }

        // create consumer configs
        Map<String, Object> configs = new HashMap<>();
        configs.put(ConsumerConfig.BOOTSTRAP_SERVERS_CONFIG, bootstrapServers);
        configs.put(ConsumerConfig.KEY_DESERIALIZER_CLASS_CONFIG, StringDeserializer.class);
        configs.put(ConsumerConfig.VALUE_DESERIALIZER_CLASS_CONFIG, StringDeserializer.class);
        configs.put(ConsumerConfig.GROUP_ID_CONFIG, groupId);
        configs.put(ConsumerConfig.AUTO_OFFSET_RESET_CONFIG, "latest");
        configs.put(ConsumerConfig.ENABLE_AUTO_COMMIT_CONFIG, "false");
        configs.put(CommonClientConfigs.SECURITY_PROTOCOL_CONFIG, "SASL_SSL");
        configs.put(SaslConfigs.SASL_MECHANISM, "PLAIN");
        configs.put(SaslConfigs.SASL_JAAS_CONFIG,
                "org.apache.kafka.common.security.plain.PlainLoginModule required username=" + username + " password="
                                                  + password + ";");

        // create consumer
        Thread.currentThread().setContextClassLoader(this.getClass().getClassLoader());
        kafkaConsumer = new KafkaConsumer<String, String>(configs);

        kafkaConsumer.subscribe(Arrays.asList(topic));
    }

    @Override
    protected void doStop() throws Exception {
        super.doStop();
        if (kafkaConsumer != null) {
            try {
                LOG.info("Closing IBM Event Stream Kafka consumer");
                kafkaConsumer.close();
            } catch (Exception e) {
                LOG.warn("Error closing Kafka consumer: {}", e.getMessage(), e);
            } finally {
                kafkaConsumer = null;
            }
        }
    }

    @Override
    public void run() {

        lastCheckTime = Instant.now();
        ObjectMapper mapper = JsonMapper.builderWithJackson2Defaults().build();
        long retryDelay = POLL_RETRY_DELAY;
        int failedPolls = 0;

        // this task runs only once (until Camel stops): nothing submits it again when it ends, so a failed poll must
        // not end it, or no later secret rotation would trigger a reload any more
        while (isRunAllowed()) {
            KafkaConsumer<String, String> consumer = kafkaConsumer;
            if (consumer == null) {
                // closed by doStop
                break;
            }
            ConsumerRecords<String, String> records;
            try {
                records = consumer.poll(Duration.ofMillis(pollTimeout));
            } catch (VirtualMachineError e) {
                throw e;
            } catch (Throwable e) {
                if (!isRunAllowed() || e instanceof InterruptException) {
                    // stopping (InterruptException keeps the interrupt flag of this thread set)
                    break;
                }
                failedPolls++;
                logPollFailure(failedPolls, retryDelay, e);
                if (!waitBeforeNextPoll(retryDelay)) {
                    break;
                }
                retryDelay = Math.min(retryDelay * 2, MAX_POLL_RETRY_DELAY);
                continue;
            }
            if (failedPolls > 0) {
                LOG.info("Polling the IBM Event Streams topic for secret rotations works again after {} failed poll(s)",
                        failedPolls);
                failedPolls = 0;
                retryDelay = POLL_RETRY_DELAY;
            }
            lastCheckTime = Instant.now();

            ConsumerRecord<String, String> failed = null;
            Iterator<ConsumerRecord<String, String>> remaining = records.iterator();
            while (remaining.hasNext()) {
                ConsumerRecord<String, String> record = remaining.next();
                boolean processed = true;
                try {
                    processed = onRecord(mapper, record);
                } catch (Exception e) {
                    // Commit malformed/unreadable events so a poison record cannot block the partition forever.
                    LOG.warn("Skipping the IBM Event Streams record at offset {} of {}, as it cannot be processed: {}",
                            record.offset(), record.topic(), e.getMessage());
                    LOG.debug("Cannot process the IBM Event Streams record at offset {} of {}", record.offset(),
                            record.topic(), e);
                }
                if (!processed) {
                    failed = record;
                    LOG.warn("IBM secret refresh reload failed at offset {}; leaving the offset uncommitted for redelivery",
                            record.offset());
                    break;
                }
                TopicPartition partition = new TopicPartition(record.topic(), record.partition());
                try {
                    consumer.commitSync(Map.of(partition, new OffsetAndMetadata(record.offset() + 1)));
                } catch (Exception e) {
                    failed = record;
                    LOG.warn("Unable to commit IBM Event Streams offset {} of {}; the record may be redelivered",
                            record.offset(), record.topic(), e);
                    break;
                }
            }
            if (failed != null) {
                seekUnprocessed(consumer, failed, remaining);
                if (!waitBeforeNextPoll(refreshPeriodMillis)) {
                    break;
                }
            }
            retryDelay = POLL_RETRY_DELAY;
        }

    }

    private static void seekUnprocessed(
            KafkaConsumer<String, String> consumer, ConsumerRecord<String, String> failed,
            Iterator<ConsumerRecord<String, String>> remaining) {
        // poll() advanced every partition in the batch. Rewind each to its first uncommitted record.
        Map<TopicPartition, Long> offsets = new LinkedHashMap<>();
        offsets.put(new TopicPartition(failed.topic(), failed.partition()), failed.offset());
        remaining.forEachRemaining(record -> offsets.putIfAbsent(
                new TopicPartition(record.topic(), record.partition()), record.offset()));
        offsets.forEach((partition, offset) -> {
            try {
                consumer.seek(partition, offset);
            } catch (Exception e) {
                LOG.warn("Unable to seek back to uncommitted IBM Event Streams offset {} of {}; "
                         + "the event may be redelivered after the consumer restarts",
                        offset, partition, e);
            }
        });
    }

    private static void logPollFailure(int failedPolls, long retryDelay, Throwable e) {
        if (e instanceof Error) {
            LOG.error("Polling the IBM Event Streams topic for secret rotations failed, polling again in {} ms",
                    retryDelay, e);
        } else if (failedPolls == 1) {
            // the first failure in a row at WARN, the repeats at DEBUG (a later poll that works is logged at INFO)
            LOG.warn("Polling the IBM Event Streams topic for secret rotations failed, polling again in {} ms: {}",
                    retryDelay, e.toString());
            LOG.debug("Polling the IBM Event Streams topic for secret rotations failed", e);
        } else {
            LOG.debug("Polling the IBM Event Streams topic failed {} times in a row, polling again in {} ms",
                    failedPolls, retryDelay, e);
        }
    }

    /**
     * Waits before the next poll, in short steps so that stopping Camel does not wait for the whole delay.
     *
     * @return false when this task should end (stopping, or interrupted)
     */
    private boolean waitBeforeNextPoll(long delay) {
        long deadline = System.nanoTime() + TimeUnit.MILLISECONDS.toNanos(delay);
        try {
            long remaining;
            while (isRunAllowed() && (remaining = deadline - System.nanoTime()) > 0) {
                TimeUnit.NANOSECONDS.sleep(Math.min(remaining, TimeUnit.MILLISECONDS.toNanos(100)));
            }
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return false;
        }
        return isRunAllowed();
    }

    private boolean onRecord(ObjectMapper mapper, ConsumerRecord<String, String> record) {
        boolean triggerReloading = false;
        boolean reloadSucceeded = true;
        JsonNode recordJson = mapper.readTree(record.value());
        JsonNode payload = recordJson.get("data");
        if (payload != null) {
            String secretType = payload.get("event_type").asString("");
            if (secretType != null) {
                if (secretType.equalsIgnoreCase(IBM_SECRETS_MANAGER_SECRET_ROTATED_EVENT)) {
                    ArrayNode secretsRotated = (ArrayNode) payload.get("secrets");
                    for (JsonNode secret : secretsRotated) {
                        if (secret != null) {
                            String name = secret.get("secret_name").asString("");
                            if (matchSecret(name)) {
                                updates.put(name, Instant.parse(secret.get("event_time").asString("")));
                                if (isReloadEnabled()) {
                                    LOG.info("Update for IBM secret: {} detected, triggering CamelContext reload", name);
                                    triggerReloading = true;
                                }
                                if (triggerReloading) {
                                    ContextReloadStrategy reload = camelContext.hasService(ContextReloadStrategy.class);
                                    if (reload == null) {
                                        LOG.warn("No ContextReloadStrategy is available for IBM secret refresh; " +
                                                 "leaving the event uncommitted");
                                        reloadSucceeded = false;
                                    } else {
                                        // Offset acknowledgement follows the result of this reload invocation.
                                        lastReloadTime = Instant.now();
                                        try {
                                            reloadSucceeded = reload.tryReload(this);
                                        } catch (RuntimeException e) {
                                            LOG.warn("Error reloading CamelContext after an IBM secret update: {}",
                                                    e.getMessage(), e);
                                            reloadSucceeded = false;
                                        }
                                        if (reloadSucceeded) {
                                            failedReloads = 0;
                                        } else {
                                            failedReloads = SecretRotationRetryPolicy.increment(failedReloads);
                                            if (SecretRotationRetryPolicy.isExhausted(failedReloads,
                                                    camelContext.getVaultConfiguration().ibmSecretsManager()
                                                            .getRefreshMaxReloadAttempts())) {
                                                LOG.error(
                                                        "The IBM secret refresh retry limit of {} failed reload attempts was reached. "
                                                          + "Treating this record as a terminal failure; later rotations will still be processed.",
                                                        camelContext.getVaultConfiguration().ibmSecretsManager()
                                                                .getRefreshMaxReloadAttempts());
                                                failedReloads = 0;
                                                reloadSucceeded = true;
                                            } else {
                                                LOG.warn(
                                                        "IBM secret refresh reload failed on attempt {}; leaving the Kafka offset uncommitted",
                                                        failedReloads);
                                            }
                                        }
                                    }
                                    triggerReloading = false;
                                }
                                break;
                            }
                        }
                    }
                }
            }
        }
        return reloadSucceeded;
    }

    @Override
    public CamelContext getCamelContext() {
        return camelContext;
    }

    @Override
    public void setCamelContext(CamelContext camelContext) {
        this.camelContext = camelContext;
    }

    /**
     * Whether Camel should be reloaded on IBM secret updated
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
     * Last time this task checked IBM for updated secrets: when it started, and after each poll of the IBM Event
     * Streams topic that did not fail.
     */
    public Instant getLastCheckTime() {
        return lastCheckTime;
    }

    /**
     * Last time IBM secrets update triggered reload.
     */
    public Instant getLastReloadTime() {
        return lastReloadTime;
    }

    /** Number of consecutive failed context reload attempts for the pending Kafka record. */
    public int getFailedReloads() {
        return failedReloads;
    }

    public boolean isReloadEnabled() {
        return reloadEnabled;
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
}
