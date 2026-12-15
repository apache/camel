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
package org.apache.camel.component.nats;

import java.io.IOException;
import java.time.Duration;
import java.time.ZonedDateTime;
import java.util.List;
import java.util.NavigableSet;
import java.util.concurrent.ConcurrentSkipListSet;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicLong;

import io.nats.client.Connection;
import io.nats.client.Dispatcher;
import io.nats.client.JetStreamApiException;
import io.nats.client.JetStreamManagement;
import io.nats.client.JetStreamStatusException;
import io.nats.client.JetStreamSubscription;
import io.nats.client.Message;
import io.nats.client.MessageHandler;
import io.nats.client.PullSubscribeOptions;
import io.nats.client.PushSubscribeOptions;
import io.nats.client.api.AckPolicy;
import io.nats.client.api.ConsumerConfiguration;
import io.nats.client.api.DeliverPolicy;
import io.nats.client.api.RetentionPolicy;
import io.nats.client.api.StreamConfiguration;
import io.nats.client.api.StreamInfo;
import io.nats.client.support.Status;
import org.apache.camel.Exchange;
import org.apache.camel.InvalidPayloadException;
import org.apache.camel.Processor;
import org.apache.camel.spi.HeaderFilterStrategy;
import org.apache.camel.support.DefaultConsumer;
import org.apache.camel.support.SynchronizationAdapter;
import org.apache.camel.trait.message.MessageTrait;
import org.apache.camel.trait.message.RedeliveryTraitPayload;
import org.apache.camel.util.ObjectHelper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

public class NatsConsumer extends DefaultConsumer {

    private static final Logger LOG = LoggerFactory.getLogger(NatsConsumer.class);
    // an idle JetStream pull loop asks the server for its consumer at most this often
    private static final long CONSUMER_CHECK_INTERVAL_NANOS = 5_000_000_000L;

    private final Processor processor;
    private ExecutorService executor;
    private Connection connection;
    private boolean active;
    // the run of the current start, null while the consumer is stopped: its consuming task sets what it made in it, and
    // the stop of that start ends it
    private volatile Run currentRun;

    public NatsConsumer(NatsEndpoint endpoint, Processor processor) {
        super(endpoint, processor);
        this.processor = processor;
    }

    @Override
    public NatsEndpoint getEndpoint() {
        return (NatsEndpoint) super.getEndpoint();
    }

    @Override
    protected void doStart() throws Exception {
        super.doStart();
        LOG.debug("Starting Nats Consumer");
        this.executor = this.getEndpoint().createExecutor(this);

        LOG.debug("Getting Nats Connection");
        this.connection = this.getEndpoint().getConfiguration().getConnection() != null
                ? this.getEndpoint().getConfiguration().getConnection()
                : this.getEndpoint().getConnection();

        NatsConfiguration config = this.getEndpoint().getConfiguration();
        if (config.isManualAck() && !config.isJetstreamEnabled()) {
            LOG.warn("manualAck=true has no effect without jetstreamEnabled=true; standard NATS has no acknowledgment");
        }
        AckPolicy effectiveAckPolicy = config.getConsumerConfiguration() != null
                ? config.getConsumerConfiguration().getAckPolicy()
                : config.getAckPolicy();
        if (config.isManualAck() && effectiveAckPolicy == AckPolicy.None) {
            LOG.warn(
                    "manualAck=true with ackPolicy=None: the server acknowledges automatically on delivery, manual ack/nak calls will have no effect");
        }
        if (config.isJetstreamEnabled() && !config.isReplyToDisabled() && getEndpoint().getExchangePattern().isOutCapable()) {
            LOG.warn(
                    "exchangePattern=InOut has no effect on JetStream messages: replies are for core NATS only, as the reply subject of a JetStream message is its ack subject");
        }
        Run run = new Run(this.executor);
        this.currentRun = run;
        this.executor.submit(new NatsConsumingTask(this.connection, config, run));
    }

    @Override
    protected void doStop() throws Exception {
        final NatsConfiguration configuration = this.getEndpoint().getConfiguration();
        // an interrupt during the flush is kept until the end: jnats drops a message to the server (an UNSUB) that is
        // queued on an interrupted thread
        boolean interrupted = false;
        // the task of this run sees from now on that its run ended: what it sets in the run after this is either seen
        // below, or ended by the task itself
        final Run run = this.currentRun;
        this.currentRun = null;

        final NatsJetStreamPushConsumerKeeper keeper = run != null ? run.pushConsumerKeeper : null;
        if (keeper != null) {
            keeper.stop();
        }

        if (configuration.isFlushConnection() && ObjectHelper.isNotEmpty(this.connection)) {
            LOG.debug("Flushing Messages before stopping");
            try {
                this.connection.flush(Duration.ofMillis(configuration.getFlushTimeout()));
            } catch (InterruptedException e) {
                interrupted = true;
                LOG.warn("Interrupted while flushing the NATS connection before stopping the consumer of topic {}",
                        configuration.getTopic());
            } catch (Exception e) {
                // best effort (jnats fails the flush of a connection that is not connected): the consumer must still
                // end its subscriptions, its executor and its own connection
                LOG.warn("Cannot flush the NATS connection before stopping the consumer of topic {} due to: {}",
                        configuration.getTopic(), e.toString());
                LOG.debug("Flush failure", e);
            }
        }

        final Dispatcher stoppedDispatcher = run != null ? run.dispatcher : null;
        if (stoppedDispatcher != null) {
            try {
                stoppedDispatcher.unsubscribe(configuration.getTopic());
            } catch (final Exception e) {
                unsubscribeFailed(stoppedDispatcher, e);
            }
            // a JetStream push subscription belongs to the dispatcher (it cannot unsubscribe directly) and is on its
            // deliver subject, not on the topic: end it through the dispatcher, which matters when the connection is
            // shared and stays open. This does not interrupt the dispatcher thread, which may still run an exchange
            JetStreamSubscription pushSubscription = run.jetStreamSubscription;
            if (pushSubscription != null && pushSubscription.isActive()) {
                try {
                    stoppedDispatcher.unsubscribe(pushSubscription);
                } catch (final Exception e) {
                    unsubscribeFailed(stoppedDispatcher, e);
                }
            }
            // the dispatcher was created by this consumer: close it (which ends its thread) once no message is in
            // flight, as closing it interrupts its thread, and Camel stops a consumer before it waits for the exchanges
            // in flight
            final Connection stoppedConnection = this.connection;
            Runnable close = () -> closeDispatcher(stoppedConnection, stoppedDispatcher);
            NatsConsumingTask.CamelNatsMessageHandler handler = run.dispatcherHandler;
            if (handler != null) {
                // the handler of this dispatcher only: a message of an earlier run that is still in flight (after a
                // forced stop) closes the dispatcher of its own run
                handler.closeWhenIdle(close);
            } else {
                close.run();
            }
        }

        final JetStreamSubscription stoppedSubscription = run != null ? run.jetStreamSubscription : null;
        if (ObjectHelper.isNotEmpty(stoppedSubscription) && stoppedSubscription.isActive()) {
            try {
                stoppedSubscription.unsubscribe();
            } catch (final Exception e) {
                if (stoppedSubscription.isActive()) {
                    this.getExceptionHandler().handleException("Error during unsubscribing", e);
                } else {
                    // the consuming task ended it meanwhile, as it saw the stop after its subscribe
                    LOG.debug("Not unsubscribing the subscription of the stopped consumer, as it is ended already", e);
                }
            }
        }

        LOG.debug("Stopping Nats Consumer");
        try {
            if (this.executor != null) {
                if (this.getEndpoint() != null && this.getEndpoint().getCamelContext() != null) {
                    this.getEndpoint().getCamelContext().getExecutorServiceManager().shutdownNow(this.executor);
                } else {
                    this.executor.shutdownNow();
                }
            }
            this.executor = null;

            if (ObjectHelper.isEmpty(configuration.getConnection()) && ObjectHelper.isNotEmpty(this.connection)) {
                LOG.debug("Closing Nats Connection");
                if (!this.connection.getStatus().equals(Connection.Status.CLOSED)) {
                    this.connection.close();
                }
            }
        } finally {
            if (interrupted) {
                Thread.currentThread().interrupt();
            }
        }
        super.doStop();
    }

    /**
     * Reports a failed unsubscribe of the stopping consumer, unless its dispatcher is closed already: by the consuming
     * task of this run, which saw the stop before it subscribed, or by the close of the connection. jnats does not open
     * a closed dispatcher again, so the check after the failure is not racy.
     */
    private void unsubscribeFailed(Dispatcher stoppedDispatcher, Exception e) {
        if (stoppedDispatcher.isActive()) {
            this.getExceptionHandler().handleException("Error during unsubscribing", e);
        } else {
            LOG.debug("Not unsubscribing the dispatcher of the stopped consumer, as it is closed already", e);
        }
    }

    /**
     * Closes a dispatcher of this consumer, unless its connection is closed (which closed it).
     */
    private void closeDispatcher(Connection c, Dispatcher d) {
        if (c != null && c.getStatus() != Connection.Status.CLOSED) {
            try {
                c.closeDispatcher(d);
            } catch (final Exception e) {
                LOG.debug("Error closing the dispatcher of the stopped consumer", e);
            }
        }
    }

    public boolean isActive() {
        return this.active;
    }

    public void setActive(boolean active) {
        this.active = active;
    }

    /**
     * One start of the consumer, and what its consuming task made for it, which the stop of that start ends.
     * <p>
     * The same consumer can be stopped and started again (a route policy does so, such as the throttling policies, as
     * this consumer is not suspendable) while the task of the first start is still in its subscribe: the task then sees
     * that its run is no longer the current one, ends what it made itself, and does not touch the run of the new start.
     * The task writes each field before it checks {@link #isCurrent()}, and the stop clears the current run before it
     * reads the fields (all volatile): so either the task sees the stop, or the stop sees what the task made (or both,
     * and both end it).
     */
    final class Run {
        // the executor of this start, which the push consumer keeper of this run uses
        private final ExecutorService executor;
        volatile Dispatcher dispatcher;
        // the message handler of the dispatcher, which keeps the messages in flight of that dispatcher
        volatile NatsConsumingTask.CamelNatsMessageHandler dispatcherHandler;
        // set by the consuming task, and again by the push consumer keeper or the pull subscribe again
        volatile JetStreamSubscription jetStreamSubscription;
        volatile NatsJetStreamPushConsumerKeeper pushConsumerKeeper;

        Run(ExecutorService executor) {
            this.executor = executor;
        }

        /**
         * Whether this run is the one of the current start and the consumer runs: false once the consumer stops, and
         * stays false after it is started again.
         */
        boolean isCurrent() {
            return currentRun == this && isRunAllowed();
        }
    }

    class NatsConsumingTask implements Runnable {

        private final Connection connection;
        private final NatsConfiguration configuration;
        private final Run run;
        // stream sequences of the JetStream messages fetched by the pull loop and not acknowledged yet, and the highest
        // fetched: where a new ephemeral consumer must start when the server deleted the one this consumer used
        private final NavigableSet<Long> unacknowledged = new ConcurrentSkipListSet<>();
        private final AtomicLong highestFetched = new AtomicLong();
        // with AckPolicy.None the delivery is the acknowledgement: no fetched sequence waits for an ack
        private boolean trackUnacknowledged = true;
        // when the stream was created, as seen at the subscribe: a different time later means that the stream was
        // created again and its sequences started again at 1
        private ZonedDateTime streamCreated;
        private long lastConsumerCheck = System.nanoTime();
        // whether the WARN that the durable consumer is gone was logged, so that it is logged once until it is back
        private boolean durableGoneReported;

        NatsConsumingTask(Connection connection, NatsConfiguration configuration, Run run) {
            this.connection = connection;
            this.configuration = configuration;
            this.run = run;
        }

        @Override
        public void run() {
            try {
                NatsConfiguration config = getEndpoint().getConfiguration();
                String topic = config.getTopic();
                String queueName = config.getQueueName();
                String maxMessagesStr = config.getMaxMessages();
                Integer maxMessages = null;
                if (ObjectHelper.isNotEmpty(maxMessagesStr)) {
                    maxMessages = Integer.parseInt(maxMessagesStr);
                }

                if (config.isJetstreamEnabled() && connection.getServerInfo() != null
                        && connection.getServerInfo().isJetStreamAvailable()) {
                    setupJetStreamConsumer(topic, queueName);
                } else {
                    if (config.isJetstreamEnabled()) {
                        LOG.warn(
                                "jetstreamEnabled=true, but JetStream is not available on the server; falling back to core NATS for topic {}",
                                topic);
                    }
                    setupStandardNatsConsumer(topic, queueName, maxMessages);
                }
            } catch (final Exception e) {
                if (!run.isCurrent()) {
                    // the consumer stopped meanwhile, and may have started again (its stop closes the dispatcher that a
                    // JetStream push subscribe uses, which then fails): nothing to report
                    LOG.debug("Not consuming from topic {} as the consumer is stopping",
                            getEndpoint().getConfiguration().getTopic(), e);
                } else {
                    NatsConsumer.this.getExceptionHandler().handleException("Error during processing", e);
                }
            }

        }

        private void setupJetStreamConsumer(String topic, String queueName) throws IOException, JetStreamApiException {
            String streamName = this.configuration.getJetstreamName();
            String durableName = this.configuration.getDurableName();

            String subscriptionType = this.configuration.isPullSubscription() ? "PULL" : "PUSH";
            LOG.debug("Setting up JetStream {}/{} consumer for stream: '{}', topic: {}",
                    subscriptionType,
                    ObjectHelper.isNotEmpty(durableName)
                            ? String.format("DURABLE, durableName: '%s'", durableName) : "EPHEMERAL",
                    streamName,
                    this.configuration.getTopic());

            JetStreamManagement jsm = connection.jetStreamManagement();
            StreamInfo streamInfo = lookupStream(jsm, streamName);
            if (streamInfo != null) {
                LOG.debug("JetStream stream '{}' already exists. Skipping creation.", streamName);
            } else {
                LOG.debug("Creating JetStream {}", streamName);
                StreamConfiguration streamConfig = StreamConfiguration.builder()
                        .name(streamName)
                        .subjects(topic)
                        .build();
                streamInfo = jsm.addStream(streamConfig);
                LOG.info("JetStream stream '{}' created successfully.", streamName);
            }
            streamCreated = streamInfo != null ? streamInfo.getCreateTime() : null;

            ConsumerConfiguration cc = configuration.getConsumerConfiguration();
            if (cc == null) {
                ConsumerConfiguration.Builder ccBuilder = ConsumerConfiguration.builder();
                ccBuilder.deliverSubject(null);
                if (ObjectHelper.isNotEmpty(durableName)) {
                    ccBuilder.durable(durableName + "-durable");
                }
                if (configuration.getAckPolicy() != null) {
                    ccBuilder.ackPolicy(configuration.getAckPolicy());
                }
                if (configuration.getAckWait() > 0) {
                    ccBuilder.ackWait(configuration.getAckWait());
                }
                if (configuration.getMaxDeliver() > 0) {
                    ccBuilder.maxDeliver(configuration.getMaxDeliver());
                }
                cc = ccBuilder.build();
            }
            trackUnacknowledged = cc.getAckPolicy() != AckPolicy.None;

            CamelNatsMessageHandler messageHandler = new CamelNatsMessageHandler(cc.getAckPolicy() == AckPolicy.None);

            if (this.configuration.isPullSubscription()) {
                PullSubscribeOptions pullOptions = PullSubscribeOptions.builder()
                        .configuration(cc)
                        .build();

                LOG.info(
                        "Subscribing topic: {} using AckPolicy: {} (ackWait:{} nackWait:{} pullBatchSize:{} pullFetchTimeout:{})",
                        configuration.getTopic(), cc.getAckPolicy(), configuration.getAckWait(),
                        configuration.getNackWait(), configuration.getPullBatchSize(), configuration.getPullFetchTimeout());

                JetStreamSubscription pullSubscription = this.connection.jetStream().subscribe(
                        NatsConsumer.this.getEndpoint().getConfiguration().getTopic(),
                        pullOptions);
                run.jetStreamSubscription = pullSubscription;
                if (!run.isCurrent()) {
                    // stopped while subscribing (and maybe started again): doStop may have run before the subscription
                    // was set, and then did not end it
                    unsubscribeStopped(pullSubscription);
                    return;
                }

                NatsConsumer.this.setActive(true);
                runPullFetchLoop(pullSubscription, messageHandler, cc);
            } else {
                Dispatcher pushDispatcher = this.connection.createDispatcher(messageHandler);
                run.dispatcher = pushDispatcher;
                run.dispatcherHandler = messageHandler;
                if (stoppedBeforeSubscribe(pushDispatcher)) {
                    return;
                }

                PushSubscribeOptions pushOptions = PushSubscribeOptions.builder()
                        .configuration(cc)
                        .deliverGroup(queueName)
                        .build();

                boolean autoAck = false; // ACK is handled by Camel

                LOG.info("Subscribing topic: {} queue:{} using AckPolicy: {} (ackWait:{} nackWait:{})",
                        configuration.getTopic(), queueName, cc.getAckPolicy(), configuration.getAckWait(),
                        configuration.getNackWait());

                // the keeper subscribes again when the server deleted the ephemeral consumer (after a disconnect of
                // more than its inactive threshold, server restart); a durable consumer is not created again
                NatsJetStreamPushConsumerKeeper keeper = new NatsJetStreamPushConsumerKeeper(
                        NatsConsumer.this, this.connection, streamName, configuration.getTopic(), queueName,
                        pushDispatcher, messageHandler, cc, run.executor, run::isCurrent,
                        sub -> run.jetStreamSubscription = sub);
                JetStreamSubscription pushSubscription = this.connection.jetStream().subscribe(
                        NatsConsumer.this.getEndpoint().getConfiguration().getTopic(),
                        queueName,
                        pushDispatcher,
                        keeper,
                        autoAck,
                        pushOptions);
                run.jetStreamSubscription = pushSubscription;
                run.pushConsumerKeeper = keeper;
                keeper.start(pushSubscription,
                        streamInfo != null ? streamInfo.getCreateTime() : null,
                        streamInfo != null && streamInfo.getStreamState() != null
                                ? streamInfo.getStreamState().getLastSequence() : -1);
                if (!run.isCurrent()) {
                    // stopped while subscribing: doStop did not see the keeper (it saw the dispatcher, as this run was
                    // current after the dispatcher was set, and ends the subscription through it)
                    keeper.stop();
                    return;
                }

                NatsConsumer.this.setActive(true);
            }
        }

        private void unsubscribeStopped(JetStreamSubscription subscription) {
            // the stop interrupts this thread, and jnats drops a message to the server that is queued on an interrupted
            // thread: clear the interrupt for the unsubscribe, and keep it afterwards
            boolean interrupted = Thread.interrupted();
            try {
                if (subscription.isActive()) {
                    subscription.unsubscribe();
                }
            } catch (Exception e) {
                // doStop may have ended it meanwhile
                LOG.debug("Cannot unsubscribe the pull subscription of the stopped consumer of topic {}",
                        configuration.getTopic(), e);
            } finally {
                if (interrupted) {
                    Thread.currentThread().interrupt();
                }
            }
        }

        private void runPullFetchLoop(
                JetStreamSubscription subscription, CamelNatsMessageHandler messageHandler, ConsumerConfiguration cc) {
            JetStreamSubscription sub = subscription;
            int batchSize = configuration.getPullBatchSize();
            Duration fetchTimeout = Duration.ofMillis(configuration.getPullFetchTimeout());
            while (run.isCurrent() && !Thread.currentThread().isInterrupted()) {
                long fetchStarted = System.nanoTime();
                try {
                    List<Message> messages = sub.fetch(batchSize, fetchTimeout);
                    if (messages.isEmpty()) {
                        // jnats ends a fetch at once when its pull request has no responder (status 503), for example
                        // while the consumer is gone, whereas an idle healthy consumer ends it at its expiry, shortly
                        // before the fetch timeout: only an empty fetch that ended early asks the server for the
                        // consumer, so that an idle healthy consumer does not send that request every few seconds
                        boolean endedEarly = System.nanoTime() - fetchStarted < fetchTimeout.toNanos() / 2;
                        if (endedEarly && consumerCheckDue() && consumerGone(sub)) {
                            sub = consumerDeleted(sub, cc);
                            continue;
                        }
                        // wait for the rest of the fetch timeout, so that the loop does not send pull requests back to
                        // back
                        waitRestOfFetch(fetchStarted, fetchTimeout);
                        continue;
                    }
                    durableGoneReported = false;
                    for (Message msg : messages) {
                        if (!run.isCurrent()) {
                            break;
                        }
                        try {
                            track(msg);
                            messageHandler.onMessage(msg);
                        } catch (InterruptedException e) {
                            Thread.currentThread().interrupt();
                            return;
                        }
                    }
                } catch (JetStreamStatusException e) {
                    // Synchronous pull calls may throw JetStreamStatusException for statuses such as 409. Report it and
                    // continue; for 409 Consumer Deleted an ephemeral consumer is created again (see consumerDeleted).
                    NatsConsumer.this.getExceptionHandler().handleException("JetStream status during pull fetch", e);
                    Status status = e.getStatus();
                    if (status != null && Status.CONSUMER_DELETED.equals(status.getMessage())) {
                        sub = consumerDeleted(sub, cc);
                    } else {
                        // for example 409 Consumer is push based: do not send pull requests back to back
                        try {
                            waitRestOfFetch(fetchStarted, fetchTimeout);
                        } catch (InterruptedException ie) {
                            Thread.currentThread().interrupt();
                            return;
                        }
                    }
                } catch (IllegalStateException e) {
                    // Subscription was closed (e.g. consumer is stopping), exit the loop
                    LOG.debug("Pull subscription closed, stopping fetch loop", e);
                    return;
                } catch (InterruptedException e) {
                    // the consumer is stopping
                    Thread.currentThread().interrupt();
                    return;
                } catch (Exception e) {
                    NatsConsumer.this.getExceptionHandler().handleException("Error during JetStream pull fetch", e);
                    // as for the other error statuses: do not send the next pull request at once
                    try {
                        waitRestOfFetch(fetchStarted, fetchTimeout);
                    } catch (InterruptedException ie) {
                        Thread.currentThread().interrupt();
                        return;
                    }
                }
            }
        }

        private void waitRestOfFetch(long fetchStarted, Duration fetchTimeout) throws InterruptedException {
            long left = fetchTimeout.toNanos() - (System.nanoTime() - fetchStarted);
            if (left > 0) {
                TimeUnit.NANOSECONDS.sleep(left);
            }
        }

        /**
         * Whether the server no longer has the consumer of this pull subscription. The server deletes an ephemeral
         * consumer (no durable name) that saw no pull request for its inactive threshold (5 seconds by default), for
         * example while the connection was down for a few seconds, and a server restart loses it. jnats then answers
         * every fetch with an empty list (the pull request has no responder), and the subscription never receives
         * anything again.
         */
        private boolean consumerCheckDue() {
            long now = System.nanoTime();
            if (now - lastConsumerCheck < CONSUMER_CHECK_INTERVAL_NANOS) {
                return false;
            }
            lastConsumerCheck = now;
            return true;
        }

        private boolean consumerGone(JetStreamSubscription sub) {
            try {
                // jnats answers null when the server has no such consumer (api error 10014), and throws for any other
                // error, for example 404 stream not found (10059)
                if (sub.getConsumerInfo() == null) {
                    return true;
                }
                durableGoneReported = false;
                return false;
            } catch (JetStreamApiException e) {
                return e.getErrorCode() == 404;
            } catch (Exception e) {
                // not connected, timeout: the consumer may well still be there, the next fetch tells
                LOG.debug("Cannot check the JetStream consumer of the pull subscription", e);
                return false;
            }
        }

        /**
         * The server no longer has the consumer of the pull subscription. An ephemeral consumer is created again (see
         * {@link #subscribeAgain}); when that fails, the failure goes to the exception handler and the next consumer
         * check tries again. A durable consumer is not created again: it is gone only when an administrator deleted it
         * or after its inactive threshold, and creating it again from its configuration would replay the stream from
         * its deliver policy. Its subscription is kept, so the fetches work again when the durable is created again
         * with the same name.
         *
         * @return the subscription to fetch from
         */
        private JetStreamSubscription consumerDeleted(JetStreamSubscription sub, ConsumerConfiguration cc) {
            if (cc.getDurable() != null) {
                if (!durableGoneReported) {
                    durableGoneReported = true;
                    LOG.warn("The durable JetStream consumer {} of the pull subscription on topic {} is gone; it is not"
                             + " created again, and the fetches resume when it is created again with the same name",
                            cc.getDurable(), configuration.getTopic());
                }
                return sub;
            }
            try {
                return subscribeAgain(sub, cc);
            } catch (Exception e) {
                NatsConsumer.this.getExceptionHandler().handleException(
                        "Error subscribing again after the JetStream consumer was deleted", e);
                return sub;
            }
        }

        /**
         * Subscribes again after the server deleted the ephemeral consumer, starting at the first message this consumer
         * has not acknowledged, so that nothing is skipped and the stream is not replayed from its deliver policy.
         * <p>
         * A sequence that is never acknowledged stays in the unacknowledged set until this resubscribe, for example a
         * message nak'd until maxDeliver is used up. The new consumer then starts at that old sequence, and the route
         * sees the messages after it again (at-least-once). With ackPolicy=None no sequence is tracked: the new
         * consumer starts after the highest one fetched.
         * <p>
         * The consumer configuration is used as it is (no start sequence) for a stream with WorkQueue retention, which
         * accepts only the deliver policy All and has already removed the acknowledged messages, and for a stream that
         * was created again since the subscribe (its sequences started again at 1).
         */
        private JetStreamSubscription subscribeAgain(JetStreamSubscription old, ConsumerConfiguration cc)
                throws IOException, JetStreamApiException {
            StreamInfo stream = this.connection.jetStreamManagement().getStreamInfo(configuration.getJetstreamName());
            ZonedDateTime created = stream.getCreateTime();
            if (created != null && streamCreated != null && !created.isEqual(streamCreated)) {
                LOG.warn("The JetStream stream {} was created again since the subscribe; consuming it from its deliver"
                         + " policy",
                        configuration.getJetstreamName());
                unacknowledged.clear();
                highestFetched.set(0);
            }
            if (created != null) {
                streamCreated = created;
            }
            boolean workQueue = stream.getConfiguration() != null
                    && stream.getConfiguration().getRetentionPolicy() == RetentionPolicy.WorkQueue;
            ConsumerConfiguration again = cc;
            long start = unacknowledged.isEmpty() ? highestFetched.get() + 1 : unacknowledged.first();
            boolean resume = !workQueue && highestFetched.get() > 0;
            if (resume) {
                // a start time (DeliverPolicy.ByStartTime) together with a start sequence is rejected by the server
                again = ConsumerConfiguration.builder(cc)
                        .deliverPolicy(DeliverPolicy.ByStartSequence)
                        .startSequence(start)
                        .startTime(null)
                        .build();
            }
            LOG.warn("The JetStream consumer of the pull subscription on topic {} is gone; subscribing again{}",
                    configuration.getTopic(), resume ? " from stream sequence " + start : "");
            JetStreamSubscription sub = this.connection.jetStream().subscribe(configuration.getTopic(),
                    PullSubscribeOptions.builder().configuration(again).build());
            unacknowledged.clear();
            run.jetStreamSubscription = sub;
            if (!run.isCurrent()) {
                // stopping: doStop may have unsubscribed the old subscription before this one was assigned, and the
                // stop interrupts this thread
                unsubscribeStopped(sub);
            }
            try {
                old.unsubscribe();
            } catch (Exception e) {
                LOG.debug("Error unsubscribing the pull subscription of the deleted consumer", e);
            }
            return sub;
        }

        private void track(Message msg) {
            if (msg.isJetStream()) {
                long seq = msg.metaData().streamSequence();
                if (trackUnacknowledged) {
                    unacknowledged.add(seq);
                }
                highestFetched.accumulateAndGet(seq, Math::max);
            }
        }

        private void acknowledged(Message msg) {
            if (msg.isJetStream()) {
                unacknowledged.remove(msg.metaData().streamSequence());
            }
        }

        /**
         * Whether the run ended (the consumer stopped, and may have started again) before it subscribed with the
         * dispatcher it just set; if so, closes that dispatcher, which has no subscription yet. The dispatcher field of
         * the run is volatile and written before the run is checked here, and a stop clears the current run before
         * doStop reads the field: so either this run sees the stop, or doStop sees the dispatcher and closes it (on the
         * stopping thread, and a subscribe on the closed dispatcher fails). Closing it here, before any subscribe,
         * matters: doStop interrupts this thread, and jnats drops the UNSUB of a close on an interrupted thread, so the
         * server would keep a subscription that a later close ended.
         */
        private boolean stoppedBeforeSubscribe(Dispatcher runDispatcher) {
            if (run.isCurrent()) {
                return false;
            }
            LOG.debug("Not subscribing to topic {} as the consumer is stopping", configuration.getTopic());
            closeDispatcher(this.connection, runDispatcher);
            return true;
        }

        private void setupStandardNatsConsumer(String topic, String queueName, Integer maxMessages) {
            CamelNatsMessageHandler messageHandler = new CamelNatsMessageHandler();
            Dispatcher standardDispatcher = connection.createDispatcher(messageHandler);
            run.dispatcher = standardDispatcher;
            run.dispatcherHandler = messageHandler;
            if (stoppedBeforeSubscribe(standardDispatcher)) {
                return;
            }
            if (ObjectHelper.isNotEmpty(queueName)) {
                standardDispatcher.subscribe(topic, queueName);
            } else {
                standardDispatcher.subscribe(topic);
            }
            if (maxMessages != null) {
                standardDispatcher.unsubscribe(topic, maxMessages);
            }
            if (standardDispatcher.isActive()) {
                NatsConsumer.this.setActive(true);
            }
        }

        class CamelNatsMessageHandler implements MessageHandler {

            final boolean ackPolicyNone;
            final boolean manualAckEnabled = configuration.isManualAck() && configuration.isJetstreamEnabled();

            CamelNatsMessageHandler() {
                this(configuration.getAckPolicy() == AckPolicy.None);
            }

            CamelNatsMessageHandler(boolean ackPolicyNone) {
                this.ackPolicyNone = ackPolicyNone;
            }

            // the messages that this handler is processing, and the close of its dispatcher (the consumer stopped)
            // that waits until none is: closing a dispatcher interrupts its thread, which runs the route
            private final Object inFlightLock = new Object();
            private int messagesInFlight;
            private Runnable pendingClose;

            /**
             * Closes the dispatcher of this handler now, or once the message in flight is done.
             */
            void closeWhenIdle(Runnable close) {
                synchronized (inFlightLock) {
                    if (messagesInFlight > 0) {
                        // closed by onMessage once the message is done
                        pendingClose = close;
                        return;
                    }
                }
                // no message in flight: close now (outside the lock, as the close may block)
                close.run();
            }

            @Override
            public void onMessage(Message msg) throws InterruptedException {
                synchronized (inFlightLock) {
                    messagesInFlight++;
                }
                try {
                    processMessage(msg);
                } finally {
                    Runnable close = null;
                    synchronized (inFlightLock) {
                        if (--messagesInFlight == 0) {
                            close = pendingClose;
                            pendingClose = null;
                        }
                    }
                    if (close != null) {
                        // the consumer stopped while this message was processed: close its dispatcher now (on this
                        // thread, which the close interrupts once the message is done)
                        close.run();
                    }
                }
            }

            private void processMessage(Message msg) throws InterruptedException {
                LOG.debug("Received Message: {}", msg);
                final Exchange exchange = NatsConsumer.this.createExchange(false);

                if (!manualAckEnabled) {
                    exchange.getExchangeExtension().addOnCompletion(new SynchronizationAdapter() {
                        @Override
                        public void onComplete(Exchange exchange) {
                            LOG.debug("ACK");
                            msg.ack();
                            acknowledged(msg);
                        }

                        @Override
                        public void onFailure(Exchange exchange) {
                            if (ackPolicyNone) {
                                // ACK policy is none which means that we should auto ACK even if the message processed failed in Camel
                                LOG.debug("ACK");
                                msg.ack();
                                acknowledged(msg);
                            } else {
                                LOG.debug("NACK (delay:{})", configuration.getNackWait());
                                if (configuration.getNackWait() <= 0) {
                                    msg.nak();
                                } else {
                                    msg.nakWithDelay(configuration.getNackWait());
                                }
                            }
                        }
                    });
                }
                try {
                    exchange.getIn().setBody(msg.getData());
                    exchange.getIn().setHeader(NatsConstants.NATS_REPLY_TO, msg.getReplyTo());
                    exchange.getIn().setHeader(NatsConstants.NATS_SID, msg.getSID());
                    exchange.getIn().setHeader(NatsConstants.NATS_SUBJECT, msg.getSubject());
                    exchange.getIn().setHeader(NatsConstants.NATS_QUEUE_NAME, msg.getSubscription().getQueueName());
                    exchange.getIn().setHeader(NatsConstants.NATS_MESSAGE_TIMESTAMP, System.currentTimeMillis());
                    if (msg.isStatusMessage() && msg.getStatus() != null) {
                        exchange.getIn().setHeader(NatsConstants.NATS_STATUS_CODE, msg.getStatus().getCode());
                        exchange.getIn().setHeader(NatsConstants.NATS_STATUS_ERROR, msg.getStatus().getMessage());
                    }
                    if (msg.getHeaders() != null) {
                        final HeaderFilterStrategy strategy = NatsConsumer.this.getEndpoint()
                                .getConfiguration()
                                .getHeaderFilterStrategy();
                        msg.getHeaders().entrySet().forEach(entry -> {
                            if (!strategy.applyFilterToExternalHeaders(entry.getKey(), entry.getValue(), exchange)) {
                                if (entry.getValue().size() == 1) {
                                    // going from camel to nats add all headers in lists, so we extract them in the opposite
                                    // way if it contains a single value
                                    exchange.getIn().setHeader(entry.getKey(), entry.getValue().get(0));
                                } else {
                                    exchange.getIn().setHeader(entry.getKey(), entry.getValue());
                                }
                            } else {
                                LOG.debug("Excluding header {} as per strategy", entry.getKey());
                            }
                        });
                    }

                    // redelivery information
                    exchange.getMessage().setPayloadForTrait(MessageTrait.REDELIVERY,
                            evalRedeliveryMessageTrait(msg, exchange));

                    if (manualAckEnabled) {
                        exchange.getIn().setHeader(NatsConstants.NATS_MANUAL_ACK,
                                new DefaultNatsManualAck(msg, () -> acknowledged(msg)));
                    }

                    NatsConsumer.this.processor.process(exchange);

                    // is there a reply? only send reply if exchange pattern supports output (InOut)
                    // NATS has no error reply, so a failed exchange is not answered (the requester times out)
                    // instead of answering with the body of the failed exchange as if it succeeded
                    // a JetStream message is never answered, as its reply subject is the ack subject
                    if (!NatsConsumingTask.this.configuration.isReplyToDisabled()
                            && msg.getReplyTo() != null && msg.getConnection() != null
                            && !msg.isJetStream()
                            && exchange.getPattern().isOutCapable()
                            && !exchange.isFailed() && !exchange.isRollbackOnly()) {
                        sendReply(msg, exchange);
                    }
                } catch (final Exception e) {
                    NatsConsumer.this.getExceptionHandler().handleException("Error during processing", exchange, e);
                } finally {
                    NatsConsumer.this.releaseExchange(exchange, false);
                }
            }

            private void sendReply(Message msg, Exchange exchange) {
                final byte[] data;
                if (exchange.getMessage().getBody() == null) {
                    // answer with an empty reply, so the requester gets a reply instead of a timeout
                    data = new byte[0];
                } else {
                    try {
                        data = exchange.getMessage().getMandatoryBody(byte[].class);
                    } catch (InvalidPayloadException e) {
                        String text = "Cannot send the reply to " + msg.getReplyTo()
                                      + ": the body does not convert to byte[], so no reply is sent";
                        NatsConsumer.this.getExceptionHandler().handleException(text, exchange, e);
                        return;
                    }
                }
                LOG.debug("Publishing replyTo: {} message", msg.getReplyTo());
                msg.getConnection().publish(msg.getReplyTo(), data);
            }
        }
    }

    /**
     * @return the stream, or null when the server does not have it
     */
    private static StreamInfo lookupStream(JetStreamManagement jsm, String streamName)
            throws IOException, JetStreamApiException {
        try {
            return jsm.getStreamInfo(streamName);
        } catch (JetStreamApiException jsae) {
            if (jsae.getErrorCode() == 404) {
                return null;
            }
            throw jsae;
        }
    }

    private static RedeliveryTraitPayload evalRedeliveryMessageTrait(Message msg, Exchange exchange) {
        long counter = 1;
        if (msg.isJetStream()) {
            counter = msg.metaData().deliveredCount();
        }
        exchange.getIn().setHeader(NatsConstants.NATS_DELIVERY_COUNTER, counter);

        if (counter > 1) {
            return RedeliveryTraitPayload.IS_REDELIVERY;
        }
        return RedeliveryTraitPayload.NON_REDELIVERY;
    }

}
