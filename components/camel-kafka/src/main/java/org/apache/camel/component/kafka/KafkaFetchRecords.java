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

import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Properties;
import java.util.Set;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;
import java.util.concurrent.locks.LockSupport;
import java.util.concurrent.locks.ReentrantLock;
import java.util.regex.Pattern;

import org.apache.camel.CamelContext;
import org.apache.camel.component.kafka.consumer.CommitManager;
import org.apache.camel.component.kafka.consumer.CommitManagers;
import org.apache.camel.component.kafka.consumer.devconsole.DefaultMetricsCollector;
import org.apache.camel.component.kafka.consumer.devconsole.DevConsoleMetricsCollector;
import org.apache.camel.component.kafka.consumer.devconsole.NoopMetricsCollector;
import org.apache.camel.component.kafka.consumer.errorhandler.KafkaConsumerListener;
import org.apache.camel.component.kafka.consumer.errorhandler.KafkaErrorStrategies;
import org.apache.camel.component.kafka.consumer.support.KafkaRecordProcessorFacade;
import org.apache.camel.component.kafka.consumer.support.ProcessingResult;
import org.apache.camel.component.kafka.consumer.support.TopicHelper;
import org.apache.camel.component.kafka.consumer.support.batching.KafkaRecordBatchingProcessorFacade;
import org.apache.camel.component.kafka.consumer.support.classic.ClassicRebalanceListener;
import org.apache.camel.component.kafka.consumer.support.classic.OffsetPartitionAssignmentAdapter;
import org.apache.camel.component.kafka.consumer.support.resume.KafkaResumeAdapter;
import org.apache.camel.component.kafka.consumer.support.resume.ResumeRebalanceListener;
import org.apache.camel.component.kafka.consumer.support.streaming.KafkaRecordStreamingProcessorFacade;
import org.apache.camel.component.kafka.consumer.support.subcription.DefaultSubscribeAdapter;
import org.apache.camel.component.kafka.consumer.support.subcription.SubscribeAdapter;
import org.apache.camel.component.kafka.consumer.support.subcription.TopicInfo;
import org.apache.camel.resume.ResumeStrategy;
import org.apache.camel.resume.cache.ResumeCache;
import org.apache.camel.spi.StateRepository;
import org.apache.camel.support.BridgeExceptionHandlerToErrorHandler;
import org.apache.camel.support.task.BackgroundTask;
import org.apache.camel.support.task.TaskRunFailureException;
import org.apache.camel.util.ReflectionHelper;
import org.apache.camel.util.TimeUtils;
import org.apache.kafka.clients.CommonClientConfigs;
import org.apache.kafka.clients.consumer.CloseOptions;
import org.apache.kafka.clients.consumer.Consumer;
import org.apache.kafka.clients.consumer.ConsumerRebalanceListener;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.apache.kafka.clients.consumer.ConsumerRecords;
import org.apache.kafka.clients.consumer.OffsetAndMetadata;
import org.apache.kafka.common.TopicPartition;
import org.apache.kafka.common.errors.InterruptException;
import org.apache.kafka.common.errors.WakeupException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

public class KafkaFetchRecords implements Runnable {

    /*
     This keeps track of the state the record fetcher is. Because the Kafka consumer is not thread safe, it may take
     some time between the pause or resume request is triggered and it is actually set.
     Some of the states may be set but not read. This is done deliberately to avoid the code to enter multiple times
     the branches that handle the *_REQUESTED states.
     */
    private enum State {
        RUNNING,
        PAUSE_REQUESTED,
        PAUSED,
        RESUME_REQUESTED,
    }

    private static final Logger LOG = LoggerFactory.getLogger(KafkaFetchRecords.class);
    // the default of commitTimeoutMs
    private static final long DEFAULT_CLOSE_TIMEOUT_MS = 5000L;
    // whether a Consumer class can be closed with close(CloseOptions), see canCloseWithTimeout
    private static final ClassValue<Boolean> CLOSE_WITH_TIMEOUT = new ClassValue<>() {
        @Override
        protected Boolean computeValue(Class<?> type) {
            return computeCanCloseWithTimeout(type);
        }
    };

    // There are a few of volatile fields here because they are usually read from other threads,
    // like from the health check thread. They are usually only read on those contexts.

    private final KafkaConsumer kafkaConsumer;
    private Consumer consumer;
    private volatile String clientId;
    private final String topicName;
    private final Pattern topicPattern;
    private final String threadId;
    private final Properties kafkaProps;
    private PollExceptionStrategy pollExceptionStrategy;
    private final BridgeExceptionHandlerToErrorHandler bridge;
    private final ReentrantLock lock = new ReentrantLock();
    // whether the fetcher thread is in poll, which stop() may then wake up (CAMEL-25753)
    private volatile boolean polling;
    private CommitManager commitManager;
    // kept while the Kafka consumer is connected: the batching processor holds the records of earlier polls until its
    // batch is complete, and the consumer does not return them again
    private KafkaRecordProcessorFacade recordProcessorFacade;
    // with seekTo and breakOnFirstError, the committed offsets read before the records of the last poll with records were
    // processed (null when they are not known). Kept over empty polls, as the batching processor can dispatch its
    // incomplete batch on one. Only used by the fetcher thread, and by the reconnect task that it waits for
    private Map<TopicPartition, OffsetAndMetadata> committedBeforePoll;
    private volatile Exception lastError;
    private final KafkaConsumerListener consumerListener;

    private volatile boolean terminated;
    private volatile long currentBackoffInterval;
    private volatile boolean reconnect; // The reconnect must be false at init (this is the policy whether to reconnect).
    private volatile boolean connected; // this is the state (connected or not)
    private final AtomicReference<State> state = new AtomicReference<>(State.RUNNING);

    private ScheduledExecutorService reconnectPool;
    private final DevConsoleMetricsCollector metricsCollector;

    KafkaFetchRecords(KafkaConsumer kafkaConsumer,
                      BridgeExceptionHandlerToErrorHandler bridge, String topicName, Pattern topicPattern, String id,
                      Properties kafkaProps, KafkaConsumerListener consumerListener) {
        this.kafkaConsumer = kafkaConsumer;
        this.bridge = bridge;
        this.topicName = topicName;
        this.topicPattern = topicPattern;
        this.consumerListener = consumerListener;
        this.threadId = topicName + "-" + "Thread " + id;
        this.kafkaProps = kafkaProps;
        final boolean devConsoleEnabled = kafkaConsumer.getEndpoint().getCamelContext().isDevConsole();

        if (devConsoleEnabled) {
            metricsCollector = new DefaultMetricsCollector(threadId);
        } else {
            metricsCollector = new NoopMetricsCollector();
        }
    }

    @Override
    public void run() {
        // a suspended consumer keeps its thread, which polls with the consumer paused, so it can be resumed
        if (!isKafkaConsumerRunnableAndNotStopped()) {
            return;
        }

        try {
            do {
                terminated = false;

                if (!isConnected()) {

                    // shutdown existing consumer instance to release resources (heartbeat)
                    if (this.consumer != null) {
                        safeConsumerClose();
                    }

                    // background task that creates and subscribes the kafka consumer
                    currentBackoffInterval
                            = kafkaConsumer.getEndpoint().getComponent().getCreateConsumerBackoffInterval();
                    int maxAttempts
                            = kafkaConsumer.getEndpoint().getComponent().getCreateConsumerBackoffMaxAttempts();
                    if (reconnectPool == null) {
                        reconnectPool = kafkaConsumer.getEndpoint().getCamelContext().getExecutorServiceManager()
                                .newSingleThreadScheduledExecutor(this, "KafkaReconnect");
                    }
                    BackgroundTask task = KafkaReconnectSupport.createReconnectTask(
                            reconnectPool, "KafkaReconnect-" + getPrintableTopic(), maxAttempts, currentBackoffInterval);
                    boolean success
                            = task.run(kafkaConsumer.getEndpoint().getCamelContext(), this::reconnectTask);
                    if (!success) {
                        setupReconnectException(task, maxAttempts);
                        // give up and terminate this consumer
                        terminated = true;
                        break;
                    }

                    setConnected(true);
                    // a new Kafka consumer starts from the committed offsets: the records held for an incomplete batch
                    // of the previous consumer are polled again
                    recordProcessorFacade = createRecordProcessor();
                    // a new Kafka consumer is not paused: pause it again if the consumer is suspended
                    state.compareAndSet(State.PAUSED, State.PAUSE_REQUESTED);
                    if (state.get() == State.PAUSE_REQUESTED) {
                        // partitions assigned without a rebalance (assign() in a custom SubscribeAdapter) are not
                        // paused by the rebalance listener: pause them before the first poll
                        consumer.pause(consumer.assignment());
                    }
                }

                if (isConnected()) {
                    metricsCollector.storeMetadata(consumer);
                }

                setLastError(null);
                startPolling();
            } while ((pollExceptionStrategy.canContinue() || isReconnect()) && isKafkaConsumerRunnableAndNotStopped());

            if (LOG.isInfoEnabled()) {
                LOG.info("Terminating KafkaConsumer thread {} receiving from {}", threadId, getPrintableTopic());
            }

            // the loop also ends when the poll exception strategy gives up, but then the consumer is already closed
            safeConsumerClose(!isKafkaConsumerRunnableAndNotStopped());
        } catch (RuntimeException | Error e) {
            // what the poll loop does not handle, such as an Error that a deserializer throws in poll (the Kafka client
            // only wraps a RuntimeException of a deserializer in a RecordDeserializationException): this task runs in an
            // executor that keeps what it throws in a Future that nobody reads, so terminate visibly
            terminateOnUnhandledFailure(e);
            throw e;
        } finally {
            if (reconnectPool != null) {
                kafkaConsumer.getEndpoint().getCamelContext().getExecutorServiceManager().shutdown(reconnectPool);
                reconnectPool = null;
            }
        }
    }

    private void terminateOnUnhandledFailure(Throwable cause) {
        String msg = "Terminating KafkaConsumer thread " + threadId + " receiving from " + getPrintableTopic()
                     + " due to " + cause + ". Restart the route or the application to recover.";
        LOG.error(msg, cause);
        setLastError(new KafkaConsumerFatalException(msg, cause));
        terminated = true;
        setConnected(false);

        // the Kafka consumer is not used again: close it, so it leaves the consumer group and its partitions are
        // assigned to the other consumers
        safeUnsubscribe();
        safeConsumerClose();
    }

    private void setupReconnectException(BackgroundTask task, int max) {
        String time = TimeUtils.printDuration(task.elapsed(), true);
        String topic = getPrintableTopic();
        String msg = "Gave up creating/subscribing org.apache.kafka.clients.consumer.KafkaConsumer "
                     + threadId + " to " + topic + " after " + max + " attempts (elapsed: " + time + ").";
        LOG.warn(msg);
        setLastError(new KafkaConsumerFatalException(msg, lastError));
    }

    private boolean reconnectTask() {
        try {
            safeConsumerClose();
            createConsumer();
            commitManager
                    = CommitManagers.createCommitManager(consumer, kafkaConsumer, threadId, getPrintableTopic());

            if (consumerListener != null) {
                consumerListener.setConsumer(consumer);
            }

            initializeConsumer();
        } catch (Exception e) {
            setConnected(false);
            LOG.warn("Error creating/subscribing org.apache.kafka.clients.consumer.KafkaConsumer due to: {}",
                    e.getMessage(), e);
            setLastError(e);

            if (kafkaConsumer.getEndpoint().isBridgeErrorHandler()) {
                kafkaConsumer.getExceptionHandler().handleException(e);
            }

            throw new TaskRunFailureException(e);
        }

        return true;
    }

    protected void createConsumer() {
        // create consumer
        ClassLoader threadClassLoader = Thread.currentThread().getContextClassLoader();
        try {
            // Kafka uses reflection for loading authentication settings, use its classloader
            Thread.currentThread()
                    .setContextClassLoader(org.apache.kafka.clients.consumer.KafkaConsumer.class.getClassLoader());

            // The Kafka consumer should be null at the first try. For every other reconnection event, it will not
            long delay = kafkaConsumer.getEndpoint().getConfiguration().getPollTimeoutMs();
            final String prefix = this.consumer == null ? "Connecting" : "Reconnecting";
            LOG.info("{} Kafka consumer thread ID {} with poll timeout of {} ms", prefix, threadId, delay);

            // Build a fresh SSLContext for this client. Keep kafkaProps free of the context so
            // property inspection and subsequent reconnect attempts do not reuse stale SSL material.
            Properties props = new Properties();
            props.putAll(kafkaProps);
            kafkaConsumer.getEndpoint().getConfiguration().configureSslEngineFactory(
                    props, kafkaConsumer.getEndpoint().getCamelContext());
            this.consumer = kafkaConsumer.getEndpoint().getKafkaClientFactory().getConsumer(props);

            var krbLocation = kafkaConsumer.getEndpoint().getConfiguration().getKerberosConfigLocation();
            if (krbLocation != null) {
                System.setProperty("java.security.krb5.conf", krbLocation);
            }

            // init client id which we may need to get from the kafka producer via reflection
            if (clientId == null) {
                clientId = getKafkaProps().getProperty(CommonClientConfigs.CLIENT_ID_CONFIG);
                if (clientId == null) {
                    try {
                        clientId = (String) ReflectionHelper
                                .getField(consumer.getClass().getDeclaredField("clientId"), consumer);
                    } catch (Exception e) {
                        // ignore
                        clientId = "";
                    }
                }
            }

            this.pollExceptionStrategy = KafkaErrorStrategies.strategies(this, kafkaConsumer.getEndpoint(), consumer);
        } finally {
            Thread.currentThread().setContextClassLoader(threadClassLoader);
        }
    }

    private void initializeConsumer() {
        subscribe();

        // set reconnect to false as the connection and resume is done at this point
        setReconnect(false);

        pollExceptionStrategy.reset();
    }

    private void subscribe() {
        ConsumerRebalanceListener listener;

        if (kafkaConsumer.getResumeStrategy() == null) {
            listener = new ClassicRebalanceListener(
                    threadId, kafkaConsumer.getEndpoint().getConfiguration(), commitManager, consumer,
                    kafkaConsumer.getSeekToApplied());
        } else {
            listener = new ResumeRebalanceListener(
                    threadId, kafkaConsumer.getEndpoint().getConfiguration(),
                    commitManager, consumer, kafkaConsumer.getResumeStrategy());
        }

        TopicInfo topicInfo = new TopicInfo(topicPattern, topicName);

        final CamelContext camelContext = kafkaConsumer.getEndpoint().getCamelContext();
        LOG.info("Searching for a custom subscribe adapter on the registry");
        final SubscribeAdapter adapter = resolveSubscribeAdapter(camelContext);

        adapter.subscribe(consumer, new PausePreservingRebalanceListener(listener), topicInfo);
    }

    private SubscribeAdapter resolveSubscribeAdapter(CamelContext camelContext) {
        SubscribeAdapter adapter = camelContext.getRegistry().lookupByNameAndType(KafkaConstants.KAFKA_SUBSCRIBE_ADAPTER,
                SubscribeAdapter.class);
        if (adapter == null) {
            adapter = new DefaultSubscribeAdapter(
                    kafkaConsumer.getEndpoint().getConfiguration().getTopic(),
                    kafkaConsumer.getEndpoint().getComponent().isSubscribeConsumerTopicMustExists());
        }
        return adapter;
    }

    protected void startPolling() {
        try {
            long pollTimeoutMs = kafkaConsumer.getEndpoint().getConfiguration().getPollTimeoutMs();
            Duration pollDuration = Duration.ofMillis(pollTimeoutMs);

            if (LOG.isTraceEnabled()) {
                LOG.trace("Polling {} from {} with timeout: {}", threadId, getPrintableTopic(), pollTimeoutMs);
            }

            // the processor of the connection is used again after a failed poll (pollOnError ERROR_HANDLER, DISCARD
            // or RETRY): the records it holds were returned by earlier polls and must still be processed

            while (isKafkaConsumerRunnableAndNotStopped() && isConnected() && pollExceptionStrategy.canContinue()) {

                // if dev-console is in use then a request to fetch the commit offsets can be requested on-demand
                // which must happen using this polling thread, so we use the commitRecordsRequested to trigger this
                metricsCollector.collectCommitMetrics(consumer);

                // the asynchronous manual commits, which the route may call from other threads, are done by this thread
                commitManager.commitRequestedOffsets();

                /*
                 * The poll is not under the lock: stop() wakes up a consumer that is waiting in poll, which then
                 * throws a WakeupException, so the consumer stops at once instead of after the poll timeout
                 * (CAMEL-25753). The stop is checked again once polling is set, so a stop that began just before is
                 * seen here, or stop() sees polling and wakes up the poll.
                 */
                ConsumerRecords<Object, Object> allRecords;
                polling = true;
                try {
                    if (!isKafkaConsumerRunnableAndNotStopped()) {
                        break;
                    }
                    allRecords = consumer.poll(pollDuration);
                } finally {
                    polling = false;
                }
                // seekTo is not applied again after the first records of a partition are polled (CAMEL-27892)
                if (allRecords != null && !allRecords.isEmpty()) {
                    kafkaConsumer.getSeekToApplied().addAll(allRecords.partitions());
                }

                /*
                 * The processing of the polled records is under the lock: stop() waits for it to finish, including
                 * the commit, before it wakes up the consumer, so a WakeupException does not interrupt it.
                 */
                boolean breakOnError = false;
                lock.lock();
                try {
                    if (consumerListener != null) {
                        // while the route is suspended the partitions are paused and the poll returns no records: the
                        // listener of the pausable EIP must not run, as it would resume them. A resume of the route
                        // that comes in the meantime is applied on the next iteration, after the listener
                        if (state.get() == State.PAUSED) {
                            continue;
                        }
                        if (!consumerListener.afterConsume(allRecords)) {
                            continue;
                        }
                    }

                    if (allRecords != null && !allRecords.isEmpty()) {
                        committedBeforePoll = snapshotCommittedOffsets();
                    }
                    ProcessingResult result = recordProcessorFacade.processPolledRecords(allRecords);
                    if (result != null && result.getTopic() != null) {
                        metricsCollector.storeLastRecord(result);
                    }
                    updateTaskState();

                    // when breakOnFirstError, seek the same Kafka consumer back to the last committed offset and poll
                    // again, also when the consumer was just paused
                    if (result != null && result.isBreakOnErrorHit()) {
                        try {
                            seekBackAfterBreak(allRecords, result);
                            breakOnError = true;
                        } catch (WakeupException | InterruptException e) {
                            throw e;
                        } catch (Exception e) {
                            // the seek-back could not work out the position (committed() timed out, a seek failed):
                            // reconnect, as a break used to, so the next consumer starts from the committed offset
                            // and the failed record is not skipped. With seekTo, which is not applied again, that can
                            // still be the committed offset of an earlier run
                            LOG.warn("Cannot seek back after breakOnFirstError, reconnecting instead: {}",
                                    e.getMessage(), e);
                            setReconnect(true);
                            setConnected(false);
                        }
                    }
                } finally {
                    lock.unlock();
                }
                // the delay is outside the lock: a stop of the route must not wait for it
                if (breakOnError) {
                    waitBreakOnFirstErrorDelay();
                }
            }

            if (!isConnected()) {
                LOG.debug("Not reconnecting, check whether to auto-commit or not ...");
                commitManager.commit();
            }

            safeUnsubscribe();
        } catch (InterruptException e) {
            kafkaConsumer.getExceptionHandler().handleException(
                    "Thread " + threadId + " interrupted while consuming from kafka topic",
                    e);
            commitManager.commit();

            LOG.info("Unsubscribing {} from {}", threadId, getPrintableTopic());
            safeUnsubscribe();
            Thread.currentThread().interrupt();
        } catch (WakeupException e) {
            // This is normal: it raises this exception when calling the wakeUp (which happens when we stop)

            if (LOG.isTraceEnabled()) {
                LOG.trace("The kafka consumer was woken up while polling on thread {} for {}", threadId, getPrintableTopic());
            }
        } catch (Exception e) {
            if (LOG.isDebugEnabled()) {
                LOG.warn("Exception {} caught by thread {} while polling {} from kafka: {}",
                        e.getClass().getName(), threadId, getPrintableTopic(), e.getMessage(), e);
            } else {
                LOG.warn("Exception {} caught by thread {} while polling {} from kafka: {}",
                        e.getClass().getName(), threadId, getPrintableTopic(), e.getMessage());
            }

            // why do we set this to -1
            long partitionLastOffset = -1;
            pollExceptionStrategy.handle(partitionLastOffset, e);
        } finally {
            // only close if not retry
            if (!pollExceptionStrategy.canContinue()) {
                safeUnsubscribe();
                safeConsumerClose();
            }
        }
    }

    private KafkaRecordProcessorFacade createRecordProcessor() {
        final KafkaConfiguration configuration = kafkaConsumer.getEndpoint().getConfiguration();
        if (configuration.isBatching()) {
            return new KafkaRecordBatchingProcessorFacade(
                    kafkaConsumer, threadId, commitManager, consumerListener);
        } else {
            return new KafkaRecordStreamingProcessorFacade(
                    kafkaConsumer, threadId, commitManager, consumerListener);
        }
    }

    /**
     * After a breakOnFirstError failure, keeps the same Kafka consumer, seeks every assigned partition back to the
     * position it must read again, and lets the poll loop read the failed record again. No close and no group
     * rebalance. The wait of breakOnFirstErrorDelayMs happens after this, outside the lock.
     * <p>
     * With {@code offsetRepository} the offsets are not in Kafka: the assignment adapter of a reconnect is applied
     * again. With a resume strategy the consumer of this thread is seeked from the resume cache, so a second fetcher
     * thread cannot point the shared adapter at its own consumer. Otherwise the committed offsets of Kafka are used,
     * see {@link #seekBackToCommittedOffsets}. A partition that has no committed offset is seeked to the first record
     * of this poll, or to the first record of the failed batch when that batch started in an earlier poll, so
     * {@code autoOffsetReset=latest} does not skip it.
     */
    private void seekBackAfterBreak(ConsumerRecords<Object, Object> allRecords, ProcessingResult result) {
        // the asynchronous manual commits of this poll are done by the consumer thread before the next poll: commit
        // them now, otherwise discardRecordedOffset drops them and those records are read again
        commitManager.commitRequestedOffsets();
        // breakOnFirstError also commits the records before the failed one with commitAsync when the async manager is
        // used (batching, or the async manual factory). Classic committed() waits for those pending commits;
        // group.protocol=consumer does not. An empty commitSync waits for the callbacks and does not commit the
        // current position, which already sits past the failed record
        flushPendingAsyncCommits();

        Set<TopicPartition> assignment = consumer.assignment();
        if (assignment.isEmpty()) {
            return;
        }

        KafkaConfiguration configuration = kafkaConsumer.getEndpoint().getConfiguration();
        StateRepository<String, String> offsetRepository = configuration.getOffsetRepository();
        if (offsetRepository != null) {
            seekBackWithOffsetRepository(assignment, allRecords, result, offsetRepository);
        } else if (kafkaConsumer.getResumeStrategy() != null) {
            seekBackWithResumeStrategy(assignment, allRecords, result);
        } else {
            seekBackToCommittedOffsets(assignment, allRecords, result);
        }

        for (TopicPartition partition : assignment) {
            commitManager.discardRecordedOffset(partition);
        }
        KafkaRecordProcessorFacade facade = recordProcessorFacade;
        if (facade != null) {
            facade.discardPendingRecords(assignment);
        }
    }

    private void seekBackWithOffsetRepository(
            Set<TopicPartition> assignment, ConsumerRecords<Object, Object> allRecords, ProcessingResult result,
            StateRepository<String, String> offsetRepository) {
        OffsetPartitionAssignmentAdapter adapter = new OffsetPartitionAssignmentAdapter(offsetRepository);
        adapter.setConsumer(consumer);
        Set<TopicPartition> resumed = new HashSet<>();
        for (TopicPartition partition : assignment) {
            String state = offsetRepository.getState(OffsetPartitionAssignmentAdapter.serializeOffsetKey(partition));
            if (state != null && !state.isEmpty()) {
                resumed.add(partition);
            }
        }
        adapter.handlePartitionAssignment(assignment);
        for (TopicPartition partition : assignment) {
            if (!resumed.contains(partition)) {
                seekToRetryOffset(partition, allRecords, result);
            }
        }
    }

    private void seekBackWithResumeStrategy(
            Set<TopicPartition> assignment, ConsumerRecords<Object, Object> allRecords, ProcessingResult result) {
        ResumeStrategy resumeStrategy = kafkaConsumer.getResumeStrategy();
        KafkaResumeAdapter adapter = resumeStrategy.getAdapter(KafkaResumeAdapter.class);
        // seek this thread's consumer from the cache: the adapter is shared by the route, and setConsumer + resume
        // can interleave with another fetcher thread when consumersCount > 1
        ResumeCache<?> cache = adapter.getCache();
        Set<TopicPartition> resumed = new HashSet<>();
        if (cache != null) {
            cache.forEach((key, value) -> {
                if (key instanceof TopicPartition partition && assignment.contains(partition)
                        && value instanceof Number offset) {
                    LOG.debug("Seeking partition {} back to the resume offset {} after breakOnFirstError", partition,
                            offset.longValue());
                    consumer.seek(partition, offset.longValue());
                    resumed.add(partition);
                }
                return false;
            });
        }
        for (TopicPartition partition : assignment) {
            if (!resumed.contains(partition)) {
                seekToRetryOffset(partition, allRecords, result);
            }
        }
    }

    /**
     * The committed offsets before the records of this poll are processed, so that the seek-back can tell a commit of
     * this poll from a committed offset that an earlier run left. The commits that go through the commit manager are
     * known without it (see {@link KafkaConsumer#recordCommittedOffset}): it is for the other ones, such as those of a
     * custom {@code KafkaManualCommitFactory} on the Kafka consumer. Only {@code seekTo} starts a run away from the
     * committed offset, so {@code null} without it, and when the seek-back does not use the committed offsets of Kafka.
     * <p>
     * Also {@code null} when the offsets cannot be read. The seek-back then does not know those other commits, so it
     * can read records again but does not skip them. A reconnect would drop the polled records, and the new consumer
     * would not apply {@code seekTo} again.
     */
    private Map<TopicPartition, OffsetAndMetadata> snapshotCommittedOffsets() {
        KafkaConfiguration configuration = kafkaConsumer.getEndpoint().getConfiguration();
        if (configuration.getSeekTo() == null || !configuration.isBreakOnFirstError()
                || configuration.getOffsetRepository() != null || kafkaConsumer.getResumeStrategy() != null) {
            return null;
        }
        try {
            Map<TopicPartition, OffsetAndMetadata> committed
                    = consumer.committed(consumer.assignment(), Duration.ofMillis(getCloseTimeoutMs()));
            // a copy, as the partitions that are assigned again are removed from it
            return new HashMap<>(committed);
        } catch (WakeupException | InterruptException e) {
            throw e;
        } catch (Exception e) {
            LOG.warn("Cannot read the committed offsets before processing the records of this poll. If a record fails,"
                     + " breakOnFirstError may read records again that a custom KafkaManualCommitFactory committed: {}",
                    e.getMessage(), e);
            return null;
        }
    }

    /**
     * Seeks to the committed offsets. Without {@code seekTo}, the committed offset is always used, also when it is
     * before this poll: the route may not be done with the records that it did not commit.
     * <p>
     * With {@code seekTo}, the committed offset can be one that an earlier run left. It is used when this run committed
     * it, or when it is neither before the first record that must be read again nor after the records that were
     * processed. Otherwise the partition is seeked to the first record that must be read again, so the failed record is
     * not skipped and the records {@code seekTo} skipped are not replayed.
     */
    private void seekBackToCommittedOffsets(
            Set<TopicPartition> assignment, ConsumerRecords<Object, Object> allRecords, ProcessingResult result) {
        Map<TopicPartition, OffsetAndMetadata> committed
                = consumer.committed(assignment, Duration.ofMillis(getCloseTimeoutMs()));
        KafkaConfiguration configuration = kafkaConsumer.getEndpoint().getConfiguration();
        boolean seekTo = configuration.getSeekTo() != null;
        Set<TopicPartition> fullyProcessed
                = configuration.isBatching() ? Set.of() : fullyProcessedPartitions(allRecords, result);
        for (TopicPartition partition : assignment) {
            OffsetAndMetadata offset = committed.get(partition);
            if (offset != null && (!seekTo || isUsableWithSeekTo(
                    partition, offset, allRecords, result, fullyProcessed.contains(partition)))) {
                LOG.debug("Seeking partition {} back to the committed offset {} after breakOnFirstError", partition,
                        offset.offset());
                consumer.seek(partition, offset.offset());
            } else {
                seekToRetryOffset(partition, allRecords, result);
            }
        }
    }

    /**
     * Whether the seek-back can use the committed offset of a partition when {@code seekTo} is set, see
     * {@link #seekBackToCommittedOffsets}.
     */
    private boolean isUsableWithSeekTo(
            TopicPartition partition, OffsetAndMetadata committed, ConsumerRecords<Object, Object> allRecords,
            ProcessingResult result, boolean fullyProcessed) {
        if (kafkaConsumer.isCommittedByThisRoute(partition, committed.offset())
                || isCommittedByThisPoll(partition, committed)) {
            return true;
        }
        Long retryOffset = retryOffset(partition, allRecords, result);
        if (retryOffset == null || committed.offset() < retryOffset) {
            return false;
        }
        // the first offset that was not processed: a committed offset up to it does not skip a record
        long unprocessed = retryOffset;
        if (fullyProcessed) {
            List<ConsumerRecord<Object, Object>> records = allRecords.records(partition);
            unprocessed = records.get(records.size() - 1).offset() + 1;
        } else if (!kafkaConsumer.getEndpoint().getConfiguration().isBatching() && isFailedPartition(partition, result)) {
            unprocessed = result.getOffset();
        }
        return committed.offset() <= unprocessed;
    }

    private boolean isCommittedByThisPoll(TopicPartition partition, OffsetAndMetadata committed) {
        // a partition that is not in the snapshot is not known, while one without a committed offset has a null value
        if (committedBeforePoll == null || !committedBeforePoll.containsKey(partition)) {
            return false;
        }
        OffsetAndMetadata before = committedBeforePoll.get(partition);
        return before == null || committed.offset() != before.offset();
    }

    /**
     * Streaming partitions whose records of this poll were all processed, in the same order as
     * {@code processPolledRecords}. Partitions after the failed one were not processed.
     */
    private static Set<TopicPartition> fullyProcessedPartitions(
            ConsumerRecords<Object, Object> allRecords, ProcessingResult result) {
        Set<TopicPartition> processed = new HashSet<>();
        if (result == null || result.getTopic() == null) {
            return processed;
        }
        for (TopicPartition partition : allRecords.partitions()) {
            if (isFailedPartition(partition, result)) {
                break;
            }
            processed.add(partition);
        }
        return processed;
    }

    private static boolean isFailedPartition(TopicPartition partition, ProcessingResult result) {
        return result != null && result.getTopic() != null && partition.topic().equals(result.getTopic())
                && partition.partition() == result.getPartition();
    }

    /**
     * The first offset that must be read again. Streaming uses the first record of this poll. Batching uses the first
     * record of the failed batch, which can be before this poll when the batch spanned polls or was dispatched on an
     * empty poll, and after the first record of this poll when an earlier batch of the same poll already succeeded.
     * {@code null} when the partition has neither, so it did not move.
     */
    private static Long retryOffset(
            TopicPartition partition, ConsumerRecords<Object, Object> allRecords, ProcessingResult result) {
        Long batchOffset = result != null ? result.getBatchFirstOffsets().get(partition) : null;
        if (batchOffset != null) {
            return batchOffset;
        }
        List<ConsumerRecord<Object, Object>> records = allRecords.records(partition);
        if (!records.isEmpty()) {
            return records.get(0).offset();
        }
        return null;
    }

    /**
     * A partition with no usable committed offset is seeked to the first record that must be read again. A partition
     * with neither a poll record nor a failed batch did not move.
     */
    private void seekToRetryOffset(
            TopicPartition partition, ConsumerRecords<Object, Object> allRecords, ProcessingResult result) {
        Long offset = retryOffset(partition, allRecords, result);
        if (offset == null) {
            return;
        }
        LOG.debug("Seeking partition {} back to offset {} after breakOnFirstError", partition, offset);
        consumer.seek(partition, offset);
    }

    /**
     * Waits for the commitAsync calls of this break. {@code commitSync} of the current positions would commit the
     * failed record; an empty map commits nothing and still completes the pending async commits.
     */
    private void flushPendingAsyncCommits() {
        consumer.commitSync(Collections.emptyMap(), Duration.ofMillis(getCloseTimeoutMs()));
    }

    private void waitBreakOnFirstErrorDelay() {
        long delay = kafkaConsumer.getEndpoint().getConfiguration().getBreakOnFirstErrorDelayMs();
        if (delay <= 0) {
            return;
        }
        long deadline = System.nanoTime() + TimeUnit.MILLISECONDS.toNanos(delay);
        while (isKafkaConsumerRunnableAndNotStopped()) {
            long remaining = deadline - System.nanoTime();
            if (remaining <= 0) {
                return;
            }
            LockSupport.parkNanos(Math.min(remaining, TimeUnit.MILLISECONDS.toNanos(50)));
        }
    }

    private void updateTaskState() {
        // pause() and resume() are called from other threads: only move to PAUSED or RUNNING when no other request
        // was made in the meantime, otherwise that request is handled on the next iteration
        switch (state.get()) {
            case PAUSE_REQUESTED:
                LOG.info("Pausing the consumer as a response to a pause request");
                consumer.pause(consumer.assignment());
                state.compareAndSet(State.PAUSE_REQUESTED, State.PAUSED);
                break;
            case RESUME_REQUESTED:
                LOG.info("Resuming the consumer as a response to a resume request");
                if (consumer.committed(this.consumer.assignment()) != null) {
                    List<TopicPartition> seeked = new ArrayList<>();
                    consumer.committed(this.consumer.assignment()).forEach((k, v) -> {
                        if (v != null) {
                            final TopicPartition tp = (TopicPartition) k;
                            LOG.info("Resuming from the offset {} for the topic {} with partition {}",
                                    ((OffsetAndMetadata) v).offset(), tp.topic(), tp.partition());
                            consumer.seek(tp, ((OffsetAndMetadata) v).offset());
                            // an offset recorded after the committed one (its commit failed) must not be committed
                            // any more: the records after the committed offset are read and committed again
                            commitManager.discardRecordedOffset(tp);
                            seeked.add(tp);
                        }
                    });
                    // the records of these partitions that are held for an incomplete batch are read again from the
                    // committed offset: keeping them would process them twice, and the commit of the batch that holds
                    // them could move the committed offset back
                    recordProcessorFacade.discardPendingRecords(seeked);
                }
                consumer.resume(consumer.assignment());
                state.compareAndSet(State.RESUME_REQUESTED, State.RUNNING);
                break;
            default:
                break;
        }
    }

    private void safeConsumerClose() {
        safeConsumerClose(false);
    }

    /**
     * Closes the Kafka consumer, catching all exceptions: a Kafka exception that leaks from the fetcher causes
     * unspecified behavior.
     *
     * @param stopping whether the consumer is closed because the route stops. A consumer that still has its partitions
     *                 (stop() woke it up in poll) makes a last auto-commit or waits for its pending async commits in
     *                 close: on stop that is bounded by commitTimeoutMs instead of the 30 s default of the Kafka
     *                 client, so a broker that is gone does not hold the stop (CAMEL-28444). Otherwise (a reconnect, or
     *                 a consumer that terminates on an error) the consumer is closed with close() as before, which
     *                 waits for the pending async commits with the default timeout of the client.
     */
    private void safeConsumerClose(boolean stopping) {
        // read by the consumer that is closed: a new consumer must not use it
        committedBeforePoll = null;
        if (consumer == null) {
            return;
        }
        try {
            if (stopping && canCloseWithTimeout(consumer.getClass())) {
                long timeout = getCloseTimeoutMs();
                LOG.debug("Closing consumer {} with a timeout of {} ms", threadId, timeout);
                try {
                    consumer.close(CloseOptions.timeout(Duration.ofMillis(timeout)));
                } catch (AbstractMethodError e) {
                    // a Consumer implementation compiled against kafka-clients older than 4.1
                    LOG.debug("Consumer {} does not implement close(CloseOptions): closing it with close()", threadId);
                    consumer.close();
                }
            } else {
                LOG.debug("Closing consumer {}", threadId);
                consumer.close();
            }
        } catch (Exception e) {
            LOG.error("Error closing the Kafka consumer: {} (this error will be ignored)", e.getMessage(), e);
        }
    }

    /**
     * Whether a consumer of this class can be closed with close(CloseOptions) instead of close(). Only when close() and
     * close(CloseOptions) are implemented at the same level: a consumer wrapper compiled against kafka-clients older
     * than 4.1 does not implement close(CloseOptions) (such as the TracingConsumer of Brave), and a KafkaConsumer
     * subclass that overrides only close() must still have its close() called, as KafkaConsumer does not call close()
     * from close(CloseOptions).
     */
    static boolean canCloseWithTimeout(Class<?> type) {
        return CLOSE_WITH_TIMEOUT.get(type);
    }

    private static boolean computeCanCloseWithTimeout(Class<?> type) {
        try {
            Method close = type.getMethod("close");
            Method closeWithOptions = type.getMethod("close", CloseOptions.class);
            return !Modifier.isAbstract(closeWithOptions.getModifiers())
                    && close.getDeclaringClass().isAssignableFrom(closeWithOptions.getDeclaringClass());
        } catch (Exception e) {
            LOG.debug("Cannot check the close methods of {}: closing it with close()", type.getName(), e);
            return false;
        }
    }

    private long getCloseTimeoutMs() {
        Long timeout = kafkaConsumer.getEndpoint().getConfiguration().getCommitTimeoutMs();
        return timeout != null && timeout >= 0 ? timeout : DEFAULT_CLOSE_TIMEOUT_MS;
    }

    private void safeUnsubscribe() {
        if (consumer == null) {
            return;
        }

        final String printableTopic = getPrintableTopic();
        try {
            LOG.debug("Unsubscribing from Kafka");
            consumer.unsubscribe();
            LOG.debug("Done unsubscribing from Kafka");
        } catch (IllegalStateException e) {
            LOG.warn("The consumer is likely already closed. Skipping unsubscribing thread {} from kafka {}", threadId,
                    printableTopic);
        } catch (WakeupException e) {
            // stop() woke up the consumer after the last poll: the consumer is closed next, which leaves the group
            LOG.debug("The kafka consumer was woken up while unsubscribing thread {} from {}", threadId, printableTopic);
        } catch (Exception e) {
            LOG.debug("Something went wrong while unsubscribing from Kafka: {}", e.getMessage());
            kafkaConsumer.getExceptionHandler().handleException(
                    "Error unsubscribing thread " + threadId + " from kafka " + printableTopic, e);
        }
    }

    /*
     * This is only used for presenting log messages that take into consideration that it might be subscribed to a topic
     * or a topic pattern.
     */
    private String getPrintableTopic() {
        return TopicHelper.getPrintableTopic(topicPattern, topicName);
    }

    private boolean isKafkaConsumerRunnableAndNotStopped() {
        return kafkaConsumer.isRunAllowed() && !kafkaConsumer.isStoppingOrStopped();
    }

    boolean isReconnect() {
        return reconnect;
    }

    public void setReconnect(boolean value) {
        reconnect = value;
    }

    /*
     * This wraps a safe stop procedure that should help ensure a clean termination procedure for consumer code.
     * This means that it should wait for the last process call to finish cleanly, including the commit of the
     * record being processed at the current moment. The lock is held only while records are processed: when the
     * consumer is waiting in poll, the lock is free and the wakeup ends the poll at once (CAMEL-25753).
     *
     * Note: keep in mind that the KafkaConsumer is not thread-safe, so no other call to the consumer instance
     * should be made here besides the wakeUp.
     */
    private void safeStop() {
        if (consumer == null) {
            return;
        }

        long timeout = kafkaConsumer.getEndpoint().getConfiguration().getShutdownTimeout();
        try {
            /*
             Try to wait for the processing to finish before giving up and waking up the Kafka consumer regardless
             of whether the processing have finished or not.
             */
            LOG.info("Waiting up to {} milliseconds for the processing to finish", timeout);
            boolean locked = lock.tryLock(timeout, TimeUnit.MILLISECONDS);
            if (!locked) {
                LOG.warn("The processing of the current record did not finish within {} seconds", timeout);
            }

            // As advised in the KAFKA-1894 ticket, calling this wakeup method breaks the infinite loop. Only a
            // consumer in poll is woken up: a consumer between two polls sees the stop before it polls again, and a
            // wakeup would stay pending and interrupt the processing of the records it already has. A processing
            // that did not finish in time is woken up regardless, as before.
            if (polling || !locked) {
                LOG.trace("Waking up Kafka consumer");
                consumer.wakeup();
            }
        } catch (InterruptedException e) {
            LOG.trace("Interrupted while waiting for processing to finish: waking up Kafka consumer");
            consumer.wakeup();
            Thread.currentThread().interrupt();
        } finally {
            if (lock.isHeldByCurrentThread()) {
                lock.unlock();
            }
        }
    }

    void stop() {
        safeStop();
    }

    public boolean isConnected() {
        return connected;
    }

    public boolean isPaused() {
        // cannot use consumer directly as you can have ConcurrentModificationException as kafka client does not permit
        // multiple threads to use the client consumer, so we check the state only
        return state.get() == State.PAUSED;
    }

    public void setConnected(boolean connected) {
        this.connected = connected;
    }

    private boolean isReady() {
        if (!connected) {
            return false;
        }
        return KafkaNetworkHealthHelper.consumerHasReadyNodes(consumer);
    }

    private Properties getKafkaProps() {
        return kafkaProps;
    }

    private boolean isTerminated() {
        return terminated;
    }

    private boolean isRecoverable() {
        // a suspended consumer keeps polling and reconnecting, a terminated consumer does not
        return !terminated
                && (pollExceptionStrategy != null && pollExceptionStrategy.canContinue() || isReconnect())
                && isKafkaConsumerRunnableAndNotStopped();
    }

    // concurrent access happens here
    public TaskHealthState healthState() {
        return new TaskHealthState(
                isReady(), isTerminated(), isRecoverable(), lastError, clientId,
                currentBackoffInterval, kafkaProps);
    }

    public BridgeExceptionHandlerToErrorHandler getBridge() {
        return bridge;
    }

    /*
     * This is for manually pausing the consumer. This is mostly used for directly calling pause from Java code
     * or via JMX
     */
    public void pause() {
        LOG.info("A pause request was issued and the consumer thread will pause after current processing has finished");
        state.set(State.PAUSE_REQUESTED);
    }

    /*
     * This is for manually resuming the consumer (not to be confused w/ the Resume API). This is
     * mostly used for directly calling resume from Java code or via JMX
     */
    public void resume() {
        LOG.info("A resume request was issued and the consumer thread will resume after current processing has finished");
        state.set(State.RESUME_REQUESTED);
    }

    private void setLastError(Exception lastError) {
        this.lastError = lastError;
    }

    /**
     * Gets the metrics collector for the dev console. Defaults to the {@link NoopMetricsCollector} unless the dev
     * console is enabled
     */
    public DevConsoleMetricsCollector getMetricsCollector() {
        return metricsCollector;
    }

    String getState() {
        return state.get().name();
    }

    private class PausePreservingRebalanceListener implements ConsumerRebalanceListener {
        private final ConsumerRebalanceListener delegate;

        PausePreservingRebalanceListener(ConsumerRebalanceListener delegate) {
            this.delegate = delegate;
        }

        @Override
        public void onPartitionsRevoked(Collection<TopicPartition> partitions) {
            discardPendingRecords(partitions);
            discardCommittedBeforePoll(partitions);
            delegate.onPartitionsRevoked(partitions);
        }

        @Override
        public void onPartitionsAssigned(Collection<TopicPartition> partitions) {
            State current = state.get();
            if (current == State.PAUSED || current == State.PAUSE_REQUESTED) {
                // the consumer is suspended: pause the assigned partitions now (this runs on the fetcher thread, inside
                // poll), so that the poll does not return their records, e.g. the first poll of a consumer that starts
                // or reconnects while suspended
                consumer.pause(partitions);
            }
            if (state.compareAndSet(State.PAUSED, State.PAUSE_REQUESTED)) {
                LOG.debug("Partitions were assigned while paused, the consumer will be re-paused");
            }
            discardCommittedBeforePoll(partitions);
            delegate.onPartitionsAssigned(partitions);
        }

        @Override
        public void onPartitionsLost(Collection<TopicPartition> partitions) {
            discardPendingRecords(partitions);
            discardCommittedBeforePoll(partitions);
            delegate.onPartitionsLost(partitions);
        }

        private void discardPendingRecords(Collection<TopicPartition> partitions) {
            // the records of these partitions that are held for an incomplete batch must not be processed and committed
            // by this consumer: the new owner of a partition reads them again from the committed offset
            KafkaRecordProcessorFacade facade = recordProcessorFacade;
            if (facade != null) {
                facade.discardPendingRecords(partitions);
            }
        }

        private void discardCommittedBeforePoll(Collection<TopicPartition> partitions) {
            // another consumer may have committed these partitions in the meantime, and seekTo may be applied to them
            // again. The other partitions are kept: this consumer can still hold their records for an incomplete batch
            if (committedBeforePoll != null) {
                partitions.forEach(committedBeforePoll::remove);
            }
        }
    }
}
