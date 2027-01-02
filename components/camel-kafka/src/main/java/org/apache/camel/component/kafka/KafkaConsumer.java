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
package org.apache.camel.component.kafka;

import java.util.ArrayList;
import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.Properties;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.TimeUnit;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

import org.apache.camel.Processor;
import org.apache.camel.Suspendable;
import org.apache.camel.api.management.ManagedAttribute;
import org.apache.camel.api.management.ManagedResource;
import org.apache.camel.component.kafka.consumer.DefaultKafkaManualAsyncCommitFactory;
import org.apache.camel.component.kafka.consumer.DefaultKafkaManualCommitFactory;
import org.apache.camel.component.kafka.consumer.KafkaManualCommitFactory;
import org.apache.camel.component.kafka.consumer.errorhandler.KafkaConsumerListener;
import org.apache.camel.component.kafka.consumer.support.streaming.KafkaRecordStreamingProcessorFacade;
import org.apache.camel.health.HealthCheckAware;
import org.apache.camel.health.HealthCheckHelper;
import org.apache.camel.health.HealthCheckRepository;
import org.apache.camel.resume.ConsumerListenerAware;
import org.apache.camel.resume.ResumeAware;
import org.apache.camel.resume.ResumeStrategy;
import org.apache.camel.spi.StateRepository;
import org.apache.camel.support.BridgeExceptionHandlerToErrorHandler;
import org.apache.camel.support.DefaultConsumer;
import org.apache.camel.support.service.ServiceHelper;
import org.apache.camel.support.service.ServiceSupport;
import org.apache.camel.util.ObjectHelper;
import org.apache.kafka.clients.ClientDnsLookup;
import org.apache.kafka.clients.ClientUtils;
import org.apache.kafka.clients.consumer.ConsumerConfig;
import org.apache.kafka.common.TopicPartition;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

@ManagedResource(description = "Managed KafkaConsumer")
public class KafkaConsumer extends DefaultConsumer
        implements ResumeAware<ResumeStrategy>, HealthCheckAware, ConsumerListenerAware<KafkaConsumerListener>,
        Suspendable {

    private static final Logger LOG = LoggerFactory.getLogger(KafkaConsumer.class);

    protected ExecutorService executor;
    private final KafkaEndpoint endpoint;
    private KafkaConsumerHealthCheck consumerHealthCheck;
    private HealthCheckRepository healthCheckRepository;
    // This list helps to work around the infinite loop of KAFKA-1894
    private final List<KafkaFetchRecords> tasks = new ArrayList<>();
    private volatile boolean stopOffsetRepo;
    private final String defaultGroupId = UUID.randomUUID().toString();
    private ResumeStrategy resumeStrategy;
    private KafkaConsumerListener consumerListener;
    // the supplied listener this route claimed, so that stopping releases that instance even if setConsumerListener
    // was called again in between
    private KafkaConsumerListener registeredListener;
    private boolean asynchronousHandoffTrackingRegistered;
    // seekTo is not applied again after the first records of a partition have been polled: a later assignment, after
    // a rebalance or a reconnect, keeps the committed offset (CAMEL-27892). Until that poll, a rebalance that moves
    // the partition applies seekTo again on the new owner
    private final Set<TopicPartition> seekToApplied = ConcurrentHashMap.newKeySet();
    // the last offset that this route committed for each partition since it started: with seekTo, breakOnFirstError must
    // tell it from a committed offset that an earlier run left (CAMEL-28672). Kept when a Kafka consumer is recreated or
    // a partition is assigned again, as seekTo is not applied again either
    private final Map<TopicPartition, Long> committedOffsets = new ConcurrentHashMap<>();

    public KafkaConsumer(KafkaEndpoint endpoint, Processor processor) {
        super(endpoint, processor);
        this.endpoint = endpoint;
    }

    @Override
    public void setResumeStrategy(ResumeStrategy resumeStrategy) {
        this.resumeStrategy = resumeStrategy;
    }

    @Override
    public ResumeStrategy getResumeStrategy() {
        return resumeStrategy;
    }

    @Override
    public KafkaConsumerListener getConsumerListener() {
        return consumerListener;
    }

    @Override
    public void setConsumerListener(KafkaConsumerListener consumerListener) {
        this.consumerListener = consumerListener;
    }

    @Override
    public KafkaEndpoint getEndpoint() {
        return (KafkaEndpoint) super.getEndpoint();
    }

    /**
     * The properties of the Kafka consumer with the given index (0 to consumersCount - 1).
     */
    Properties getProps(int consumerIndex) {
        KafkaConfiguration configuration = endpoint.getConfiguration();

        Properties props = configuration.createConsumerProperties();
        endpoint.updateClassProperties(props);

        ObjectHelper.ifNotEmpty(endpoint.getKafkaClientFactory().getBrokers(configuration),
                v -> props.put(ConsumerConfig.BOOTSTRAP_SERVERS_CONFIG, v));

        String groupId = configuredGroupId();
        props.put(ConsumerConfig.GROUP_ID_CONFIG, groupId != null ? groupId : defaultGroupId);

        ObjectHelper.ifNotEmpty(configuration.getGroupInstanceId(),
                v -> props.put(ConsumerConfig.GROUP_INSTANCE_ID_CONFIG, v));

        // a group instance id is one static member of the group: the consumers of the endpoint would fence each other
        // with the same id, so each one gets the id followed by its index
        Object groupInstanceId = props.get(ConsumerConfig.GROUP_INSTANCE_ID_CONFIG);
        if (configuration.getConsumersCount() > 1 && ObjectHelper.isNotEmpty(groupInstanceId)) {
            props.put(ConsumerConfig.GROUP_INSTANCE_ID_CONFIG, groupInstanceId + "-" + consumerIndex);
        }

        return props;
    }

    /**
     * The consumer group set by the groupId option or, without it, by the group.id additional property. Null when
     * neither sets one: the consumer then uses a generated group id.
     */
    private String configuredGroupId() {
        KafkaConfiguration configuration = endpoint.getConfiguration();
        if (configuration.getGroupId() != null) {
            return configuration.getGroupId();
        }
        Map<String, Object> additionalProperties = configuration.getAdditionalProperties();
        Object groupId = additionalProperties != null ? additionalProperties.get(ConsumerConfig.GROUP_ID_CONFIG) : null;
        return ObjectHelper.isNotEmpty(groupId) ? groupId.toString() : null;
    }

    @Override
    protected void doStart() throws Exception {
        validateExactlyOnceConfiguration();

        LOG.info("Starting Kafka consumer on topic: {} with breakOnFirstError: {}", endpoint.getConfiguration().getTopic(),
                endpoint.getConfiguration().isBreakOnFirstError());
        if (configuredGroupId() == null) {
            LOG.warn("Kafka consumer on topic: {} has no groupId and uses the generated consumer group {}, a new one at each"
                     + " start. It does not resume from the offsets committed before a restart, and each instance of the"
                     + " application receives every record instead of sharing them with the others. Set the groupId"
                     + " option to use a stable consumer group.",
                    endpoint.getConfiguration().getTopic(), defaultGroupId);
        }
        super.doStart();
        seekToApplied.clear();
        committedOffsets.clear();
        if (endpoint.getConfiguration().isExactlyOnce()) {
            KafkaRecordStreamingProcessorFacade.validateNoKafkaWireTaps(endpoint.getCamelContext(), getRouteId());
        }

        // health-check is optional so discover and resolve
        healthCheckRepository = HealthCheckHelper.getHealthCheckRepository(
                endpoint.getCamelContext(),
                "consumers",
                HealthCheckRepository.class);

        if (healthCheckRepository != null) {
            consumerHealthCheck = new KafkaConsumerHealthCheck(this, getRouteId());
            consumerHealthCheck.setEnabled(getEndpoint().getComponent().isHealthCheckConsumerEnabled());
            setHealthCheck(consumerHealthCheck);
        }

        // is the offset repository already started?
        StateRepository<String, String> repo = endpoint.getConfiguration().getOffsetRepository();
        if (repo instanceof ServiceSupport serviceSupport) {
            boolean started = serviceSupport.isStarted();
            // if not already started then we would do that and also stop it
            if (!started) {
                stopOffsetRepo = true;
                LOG.debug("Starting OffsetRepository: {}", repo);
                ServiceHelper.startService(endpoint.getConfiguration().getOffsetRepository());
            }
        }

        executor = endpoint.createExecutor(this);

        String topic = endpoint.getConfiguration().getTopic();
        Pattern pattern = null;
        if (endpoint.getConfiguration().isTopicIsPattern()) {
            pattern = Pattern.compile(topic);
        }

        // validate configuration eager in case bad configuration
        if (endpoint.getConfiguration().isPreValidateHostAndPort()) {
            String brokers = getEndpoint().getConfiguration().getBrokers();
            if (ObjectHelper.isEmpty(brokers)) {
                throw new IllegalArgumentException("URL to the Kafka brokers must be configured with the brokers option.");
            }
            ClientUtils.parseAndValidateAddresses(List.of(brokers.split(",")), ClientDnsLookup.USE_ALL_DNS_IPS.toString());
        }

        BridgeExceptionHandlerToErrorHandler bridge = new BridgeExceptionHandlerToErrorHandler(this);
        if (endpoint.getConfiguration().isExactlyOnce()) {
            KafkaRecordStreamingProcessorFacade.registerAsynchronousHandoffTracking(endpoint.getCamelContext());
            asynchronousHandoffTrackingRegistered = true;
        }
        try {
            // resolve the listener of every consumer thread before any task starts, so a listener that cannot be
            // copied fails the startup instead of leaving some threads running (CAMEL-29111)
            List<KafkaConsumerListener> taskListeners = resolveTaskListeners();
            for (int i = 0; i < endpoint.getConfiguration().getConsumersCount(); i++) {
                Properties props = getProps(i);
                if (i == 0) {
                    // the deserializer is the same for every consumer, so check it once
                    endpoint.checkSchemaRegistrySerde(props, ConsumerConfig.VALUE_DESERIALIZER_CLASS_CONFIG);
                }
                KafkaFetchRecords task = new KafkaFetchRecords(
                        this, bridge, topic, pattern, Integer.toString(i), props, taskListeners.get(i));

                // if camel has not been fully started yet then delay starting this consumer to avoid
                // process incoming message before camel is fully started
                endpoint.getComponent().startConsumer(() -> executor.submit(task));

                tasks.add(task);
            }
        } catch (Exception | Error startupFailure) {
            releaseSuppliedListener();
            unregisterAsynchronousHandoffTracking();
            throw startupFailure;
        }
    }

    /**
     * The listener that each consumer thread works with. A listener keeps the Kafka consumer of its thread and the
     * records of its last poll, so one instance must not run on two threads: the threads would overwrite each other's
     * consumer and pause, resume and seek a consumer that another thread polls, which the Kafka client refuses, and the
     * records of that poll would be skipped and committed (CAMEL-29111).
     * <p>
     * With {@code consumersCount=1} the supplied instance itself runs, as before, unless another running route already
     * works with the same bean. Otherwise each thread works with its own {@link KafkaConsumerListener#copy() copy} of
     * the supplied listener, with the same check. A copy that is not of the type of the supplied listener would
     * silently drop a subclass and its state, so it fails the startup instead.
     */
    private List<KafkaConsumerListener> resolveTaskListeners() {
        int consumersCount = endpoint.getConfiguration().getConsumersCount();
        List<KafkaConsumerListener> taskListeners = new ArrayList<>(consumersCount);
        if (consumerListener == null) {
            for (int i = 0; i < consumersCount; i++) {
                taskListeners.add(null);
            }
            return taskListeners;
        }
        // a route claims the supplied bean before consumersCount is looked at, so that a bean shared with another
        // running route is warned about in every combination of consumersCount, not only between routes with one
        // consumer thread each: the bean holds one check, set by the route that was created last, so the routes may
        // not run with their own check
        boolean claimed = consumerListener.claimInUse();
        if (claimed) {
            registeredListener = consumerListener;
        } else {
            LOG.warn("The KafkaConsumerListener bean is shared with another route and holds one check; give each route"
                     + " its own listener");
        }
        if (consumersCount == 1) {
            taskListeners.add(claimed
                    ? consumerListener
                    : copyOfSuppliedListener(
                            "the same KafkaConsumerListener bean is already used by another running route"));
            return taskListeners;
        }
        Set<KafkaConsumerListener> copies = Collections.newSetFromMap(new IdentityHashMap<>());
        for (int i = 0; i < consumersCount; i++) {
            KafkaConsumerListener copy = copyOfSuppliedListener("consumersCount=" + consumersCount);
            if (!copies.add(copy)) {
                throw new IllegalStateException(
                        "KafkaConsumerListener.copy() of " + consumerListener.getClass().getName()
                                                + " returned the same instance for more than one consumer thread: each"
                                                + " consumer thread needs its own listener instance, so override"
                                                + " newInstance() to return a new instance on every call");
            }
            taskListeners.add(copy);
        }
        return taskListeners;
    }

    private KafkaConsumerListener copyOfSuppliedListener(String reason) {
        KafkaConsumerListener copy = consumerListener.copy();
        if (copy == null || copy == consumerListener || copy.getClass() != consumerListener.getClass()) {
            throw new IllegalStateException(
                    "The KafkaConsumerListener " + consumerListener.getClass().getName()
                                            + " cannot be copied for each consumer thread (" + reason + "): copy() returned "
                                            + (copy == null ? "null"
                                                    : copy == consumerListener ? "itself" : copy.getClass().getName())
                                            + ". A subclass must override newInstance() to return a new instance of its"
                                            + " own type when consumersCount is greater than 1 or the bean is shared");
        }
        return copy;
    }

    private void releaseSuppliedListener() {
        if (registeredListener != null) {
            registeredListener.releaseInUse();
            registeredListener = null;
        }
    }

    /**
     * Validates the source-side prerequisites for transactional read-process-write processing. This must run before the
     * consumer pollers are started: Kafka auto-commit cannot be allowed to commit independently while the producer
     * transaction owns source offsets.
     */
    void validateExactlyOnceConfiguration() {
        KafkaConfiguration configuration = endpoint.getConfiguration();
        if (!configuration.isExactlyOnce()) {
            return;
        }

        // Validate the effective Kafka properties, not only the typed option: additionalProperties can override
        // enable.auto.commit and must not silently re-enable Kafka's background offset commits.
        Properties consumerProperties = configuration.createConsumerProperties();
        Object autoCommit = consumerProperties.get(ConsumerConfig.ENABLE_AUTO_COMMIT_CONFIG);
        if (Boolean.parseBoolean(String.valueOf(autoCommit))) {
            throw new IllegalArgumentException(
                    "exactlyOnce requires autoCommitEnable=false on the Kafka source endpoint "
                                               + "(including additionalProperties[enable.auto.commit])");
        }
        if (!configuration.isAllowManualCommit()) {
            throw new IllegalArgumentException(
                    "exactlyOnce requires allowManualCommit=true on the Kafka source endpoint");
        }
        if (!configuration.isBreakOnFirstError()) {
            throw new IllegalArgumentException(
                    "exactlyOnce requires breakOnFirstError=true on the Kafka source endpoint");
        }
        String groupId = configuration.getGroupId();
        if (groupId == null || groupId.isBlank()) {
            throw new IllegalArgumentException(
                    "exactlyOnce requires an explicit non-blank groupId on the Kafka source endpoint");
        }
        if (configuration.getOffsetRepository() != null) {
            throw new IllegalArgumentException(
                    "exactlyOnce cannot be combined with offsetRepository; offsets are committed in Kafka transactions");
        }
        if (configuration.isBatching()) {
            throw new IllegalArgumentException(
                    "exactlyOnce currently requires batching=false; a batch can span consumer group generations "
                                               + "and cannot be safely replayed as one transaction");
        }
        if (configuration.getConsumersCount() != 1) {
            throw new IllegalArgumentException("exactlyOnce requires consumersCount=1 on the Kafka source endpoint");
        }
        SeekPolicy seekTo = configuration.getSeekTo();
        if (seekTo == null && endpoint.getComponent().getConfiguration() != null) {
            seekTo = endpoint.getComponent().getConfiguration().getSeekTo();
        }
        if (seekTo != null) {
            throw new IllegalArgumentException(
                    "exactlyOnce cannot be combined with seekTo; it would override replay from committed offsets");
        }
        if (getResumeStrategy() != null) {
            throw new IllegalArgumentException(
                    "exactlyOnce cannot be combined with a ResumeStrategy; it may reposition the consumer "
                                               + "past uncommitted records");
        }

        KafkaManualCommitFactory factory = endpoint.getKafkaManualCommitFactory();
        if (factory != null
                && factory.getClass() != DefaultKafkaManualCommitFactory.class
                && factory.getClass() != DefaultKafkaManualAsyncCommitFactory.class) {
            throw new IllegalArgumentException(
                    "exactlyOnce supports only the built-in Kafka manual commit factories; "
                                               + "custom factories are not supported");
        }
    }

    @Override
    protected void doStop() throws Exception {
        try {
            if (endpoint.getConfiguration().isTopicIsPattern()) {
                LOG.info("Stopping Kafka consumer on topic pattern: {}", endpoint.getConfiguration().getTopic());
            } else {
                LOG.info("Stopping Kafka consumer on topic: {}", endpoint.getConfiguration().getTopic());
            }

            if (healthCheckRepository != null && consumerHealthCheck != null) {
                consumerHealthCheck = null;
            }

            if (executor != null) {
                if (getEndpoint() != null && getEndpoint().getCamelContext() != null) {
                    // signal kafka consumer to stop
                    for (KafkaFetchRecords task : tasks) {
                        task.stop();
                    }
                    int timeout = getEndpoint().getConfiguration().getShutdownTimeout();
                    LOG.debug("Shutting down Kafka consumer worker threads with timeout {} millis", timeout);
                    getEndpoint().getCamelContext().getExecutorServiceManager().shutdownGraceful(executor, timeout);
                } else {
                    executor.shutdown();

                    int timeout = endpoint.getConfiguration().getShutdownTimeout();
                    LOG.debug("Shutting down Kafka consumer worker threads with timeout {} millis", timeout);
                    if (!executor.awaitTermination(timeout, TimeUnit.MILLISECONDS)) {
                        LOG.warn("Shutting down Kafka {} consumer worker threads did not finish within {} millis",
                                tasks.size(), timeout);
                    }
                }

                if (!executor.isTerminated()) {
                    tasks.forEach(KafkaFetchRecords::stop);
                    executor.shutdownNow();
                }
            }
            tasks.clear();
            executor = null;

            if (stopOffsetRepo) {
                StateRepository<String, String> repo = endpoint.getConfiguration().getOffsetRepository();
                LOG.debug("Stopping OffsetRepository: {}", repo);
                ServiceHelper.stopAndShutdownService(repo);
            }

            super.doStop();
        } finally {
            releaseSuppliedListener();
            seekToApplied.clear();
            committedOffsets.clear();
            unregisterAsynchronousHandoffTracking();
        }
    }

    /**
     * The partitions of this route whose first records have already been polled since the consumer started. Shared by
     * every fetcher thread of the route. {@code seekTo} is not applied again for those partitions.
     */
    Set<TopicPartition> getSeekToApplied() {
        return seekToApplied;
    }

    /**
     * Records an offset that this route committed to Kafka. Called by the commit managers, only after the commit
     * succeeded.
     *
     * @param partition       the committed partition
     * @param committedOffset the committed offset, which is the one after the last committed record
     */
    public void recordCommittedOffset(TopicPartition partition, long committedOffset) {
        committedOffsets.put(partition, committedOffset);
    }

    /**
     * Whether the given committed offset of a partition is the last one that this route committed since it started. A
     * commit that does not go through the commit manager, such as one of a custom {@code KafkaManualCommitFactory} on
     * the Kafka consumer, is not known.
     */
    boolean isCommittedByThisRoute(TopicPartition partition, long committedOffset) {
        Long offset = committedOffsets.get(partition);
        return offset != null && offset == committedOffset;
    }

    @Override
    protected void doSuspend() throws Exception {
        for (KafkaFetchRecords task : tasks) {
            LOG.info("Pausing Kafka record fetcher task running client ID {}", task.healthState().getClientId());
            task.pause();
        }

        super.doSuspend();
    }

    @Override
    protected void doResume() throws Exception {
        for (KafkaFetchRecords task : tasks) {
            LOG.info("Resuming Kafka record fetcher task running client ID {}", task.healthState().getClientId());
            task.resume();
        }

        super.doResume();
    }

    public List<TaskHealthState> healthStates() {
        return tasks.stream().map(KafkaFetchRecords::healthState).collect(Collectors.toList());
    }

    /**
     * Whether the Kafka client is currently paused
     */
    @ManagedAttribute(description = "Whether the Kafka client is currently paused")
    public boolean isKafkaPaused() {
        return tasks.stream().allMatch(KafkaFetchRecords::isPaused);
    }

    protected List<KafkaFetchRecords> tasks() {
        return Collections.unmodifiableList(tasks);
    }

    @Override
    public String adapterFactoryService() {
        return "kafka-adapter-factory";
    }

    private void unregisterAsynchronousHandoffTracking() {
        if (asynchronousHandoffTrackingRegistered) {
            asynchronousHandoffTrackingRegistered = false;
            KafkaRecordStreamingProcessorFacade.unregisterAsynchronousHandoffTracking(endpoint.getCamelContext());
        }
    }

}
