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
package org.apache.camel.component.seda;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.CopyOnWriteArraySet;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.RejectedExecutionException;

import org.apache.camel.AsyncCallback;
import org.apache.camel.AsyncEndpoint;
import org.apache.camel.AsyncProcessor;
import org.apache.camel.Category;
import org.apache.camel.Component;
import org.apache.camel.Consumer;
import org.apache.camel.Exchange;
import org.apache.camel.MultipleConsumersSupport;
import org.apache.camel.PollingConsumer;
import org.apache.camel.Processor;
import org.apache.camel.Producer;
import org.apache.camel.WaitForTaskToComplete;
import org.apache.camel.api.management.ManagedAttribute;
import org.apache.camel.api.management.ManagedOperation;
import org.apache.camel.api.management.ManagedResource;
import org.apache.camel.spi.BodyType;
import org.apache.camel.spi.BodyType.Carrier;
import org.apache.camel.spi.BodyTypes;
import org.apache.camel.spi.BrowsableEndpoint;
import org.apache.camel.spi.InMemoryStrategy;
import org.apache.camel.spi.Metadata;
import org.apache.camel.spi.UriEndpoint;
import org.apache.camel.spi.UriParam;
import org.apache.camel.spi.UriPath;
import org.apache.camel.support.AsyncProcessorSupport;
import org.apache.camel.support.DefaultEndpoint;
import org.apache.camel.support.PluginHelper;
import org.apache.camel.support.UnitOfWorkHelper;
import org.apache.camel.support.service.ServiceHelper;
import org.apache.camel.util.URISupport;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Call another route in the same CamelContext asynchronously, through an in-memory queue.
 */
@ManagedResource(description = "Managed SedaEndpoint")
@UriEndpoint(firstVersion = "1.1.0", scheme = "seda", title = "SEDA", syntax = "seda:name",
             remote = false, internal = true, category = { Category.CORE, Category.MESSAGING })
@BodyTypes(consumerOut = @BodyType(value = Carrier.UNCHANGED, description = "The body the producer sent"),
           producerIn = @BodyType(Carrier.ANY),
           producerOut = @BodyType(value = Carrier.UNKNOWN,
                                   byOption = @BodyType.When(option = "waitForTaskToComplete", value = "Never",
                                                             carriers = Carrier.UNCHANGED),
                                   description = "Unchanged for a message that expects no reply (InOnly). A message that"
                                                 + " expects one (InOut), or waitForTaskToComplete=Always, waits for the"
                                                 + " body the seda route ends with"))
public class SedaEndpoint extends DefaultEndpoint
        implements AsyncEndpoint, BrowsableEndpoint, MultipleConsumersSupport, InMemoryStrategy {

    private static final Logger LOG = LoggerFactory.getLogger(SedaEndpoint.class);

    private final Set<SedaProducer> producers = new CopyOnWriteArraySet<>();
    private final Set<SedaConsumer> consumers = new CopyOnWriteArraySet<>();
    private volatile AsyncProcessor consumerMulticastProcessor;
    private volatile boolean multicastStarted;
    private volatile ExecutorService multicastExecutor;

    @UriPath(description = "The name of the queue. All the endpoints with the same name in the CamelContext share one queue,"
                           + " whatever their options.")
    @Metadata(required = true)
    private String name;
    @UriParam(label = "advanced",
              description = "A custom BlockingQueue to use as the queue, instead of one that the queue factory creates. Its"
                            + " remaining capacity becomes the size. It is only used when no queue with this name exists yet;"
                            + " otherwise the existing queue is used.")
    private BlockingQueue<Exchange> queue;
    @UriParam(defaultValue = "" + SedaConstants.QUEUE_SIZE,
              description = "The capacity of the queue: the maximum number of messages it can hold. If not set, the queueSize of"
                            + " the component is used. The endpoint that creates the queue sets its capacity, and an endpoint"
                            + " with the same name that sets a different size fails to start. A PriorityBlockingQueue (from"
                            + " PriorityBlockingQueueFactory) is unbounded and uses it only as its initial capacity.")
    private int size = SedaConstants.QUEUE_SIZE;
    // true when the user explicitly set size via URI parameter or setter (even to the default value)
    private boolean sizeSet;
    @UriParam(label = "advanced", defaultValue = "100",
              description = "Not used by this endpoint: browsing it returns all the messages waiting in the queue. The value is"
                            + " only shown as the browse limit in JMX.")
    @Metadata(deprecationNote = "Has no effect on this endpoint. Browsing always returns "
                                + "all messages waiting in the queue.")
    @Deprecated
    private int browseLimit = 100;

    @UriParam(label = "consumer", defaultValue = "1",
              description = "The number of threads that poll the queue and process the messages (at most 500, unless"
                            + " limitConcurrentConsumers is disabled). When virtualThreadPerTask is enabled, it is instead the"
                            + " maximum number of messages processed at the same time, where 0 means no limit; when not set"
                            + " explicitly, the default of 1 is changed to 0 (no limit).")
    private int concurrentConsumers = 1;
    // true when the user explicitly set concurrentConsumers via URI parameter or setter (even to the default value)
    private boolean concurrentConsumersSet;
    @UriParam(label = "consumer,advanced", defaultValue = "true",
              description = "Whether to limit the number of concurrentConsumers to the maximum of 500. By default, an exception will be thrown"
                            + " if an endpoint is configured with a greater number. You can disable that check by turning this option off.")
    private boolean limitConcurrentConsumers = true;
    @UriParam(label = "consumer,advanced",
              description = "Whether several consumers can consume from the queue, each receiving its own copy of every message"
                            + " (publish-subscribe). When disabled, each message goes to one consumer only. Enable it on every"
                            + " consumer endpoint of the queue: a consumer whose setting differs from that of the queue fails to"
                            + " start.")
    private boolean multipleConsumers;
    @UriParam(label = "consumer,advanced",
              description = "Whether to discard the messages waiting in the queue when the consumer stops, so the route stops at"
                            + " once instead of waiting until they are processed. Each discarded message fails with a"
                            + " RejectedExecutionException, which also ends the wait of a producer waiting for its reply."
                            + " Suspending the route keeps the messages.")
    private boolean purgeWhenStopping;
    @UriParam(label = "consumer,advanced", defaultValue = "1000",
              description = "The timeout (in milliseconds) used when polling. When a timeout occurs, the consumer can check whether it is"
                            + " allowed to continue running. Setting a lower value allows the consumer to react more quickly upon shutdown.")
    private int pollTimeout = 1000;
    @UriParam(label = "consumer,advanced",
              description = "Whether the consumer processes each message in a task of its own, instead of in a fixed pool of"
                            + " concurrentConsumers threads: one thread polls the queue and hands each message to a new task of a"
                            + " cached thread pool, and concurrentConsumers becomes the maximum number of tasks at the same time"
                            + " (0 means no limit). The tasks run on virtual threads when they are enabled with"
                            + " camel.threads.virtual.enabled=true, and on platform threads otherwise.")
    private boolean virtualThreadPerTask;

    @UriParam(label = "producer", defaultValue = "IfReplyExpected",
              description = "Whether the producer waits until the consumer route has processed the message, and then uses its"
                            + " result as the reply. Always waits, Never does not wait (the caller continues with its message"
                            + " unchanged), and IfReplyExpected waits only for a message that expects a reply (exchange pattern"
                            + " InOut). The exchange property CamelAsyncWait overrides it for one message.")
    private WaitForTaskToComplete waitForTaskToComplete = WaitForTaskToComplete.IfReplyExpected;
    @UriParam(label = "producer", defaultValue = "30000", javaType = "java.time.Duration",
              description = "The time in milliseconds the producer waits for the consumer route to process the message, when it"
                            + " waits (see waitForTaskToComplete). On timeout the exchange fails with ExchangeTimedOutException,"
                            + " and the message is removed from the queue if no consumer has taken it yet. 0 or a negative value"
                            + " waits without a time limit.")
    private long timeout = 30000;
    @UriParam(label = "producer,advanced", javaType = "java.time.Duration",
              description = "The time in milliseconds a producer waits for free space in a full queue, when blockWhenFull is"
                            + " enabled, before it fails with IllegalStateException. 0 waits without a time limit.")
    private long offerTimeout;
    @UriParam(label = "producer,advanced",
              description = "Whether a producer that sends to a full queue waits until there is free space (up to offerTimeout),"
                            + " instead of failing at once with IllegalStateException (Queue full). It cannot be enabled together"
                            + " with discardWhenFull.")
    private boolean blockWhenFull;
    @UriParam(label = "producer,advanced",
              description = "Whether a producer that sends to a full queue drops the message and continues, instead of failing"
                            + " with IllegalStateException (Queue full). A producer that waits for the reply fails with"
                            + " RejectedExecutionException instead. It cannot be enabled together with blockWhenFull.")
    private boolean discardWhenFull;
    @UriParam(label = "producer,advanced",
              description = "Whether the producer fails with SedaConsumerNotAvailableException, instead of adding the message to"
                            + " the queue, when no consumer is active on the queue (no route consumes from it, or its route is"
                            + " suspended or stopped). It takes precedence over discardIfNoConsumers.")
    private boolean failIfNoConsumers;
    @UriParam(label = "producer,advanced",
              description = "Whether the producer drops the message, instead of adding it to the queue, when no consumer is active"
                            + " on the queue (no route consumes from it, or its route is suspended or stopped). A producer that"
                            + " waits for the reply fails with RejectedExecutionException. When failIfNoConsumers is also"
                            + " enabled, it takes precedence.")
    private boolean discardIfNoConsumers;

    @UriParam(label = "advanced",
              description = "A custom BlockingQueueFactory to use when creating queues. It is only used when no queue"
                            + " with this name exists yet; otherwise the existing queue is used. Set it to"
                            + " PriorityBlockingQueueFactory to use a priority queue."
                            + " The queue option takes precedence over this option.")
    private BlockingQueueFactory<Exchange> queueFactory;
    private volatile QueueReference ref;

    public SedaEndpoint() {
        queueFactory = new LinkedBlockingQueueFactory<>();
    }

    public SedaEndpoint(String endpointUri, Component component, BlockingQueue<Exchange> queue) {
        this(endpointUri, component, queue, 1);
    }

    public SedaEndpoint(String endpointUri, Component component, BlockingQueue<Exchange> queue, int concurrentConsumers) {
        this(endpointUri, component, concurrentConsumers);
        this.queue = queue;
        if (queue != null) {
            this.size = queue.remainingCapacity();
        }
        queueFactory = new LinkedBlockingQueueFactory<>();
        getComponent().registerQueue(this, queue);
    }

    public SedaEndpoint(String endpointUri, Component component, BlockingQueueFactory<Exchange> queueFactory,
                        int concurrentConsumers) {
        this(endpointUri, component, concurrentConsumers);
        this.queueFactory = queueFactory;
    }

    private SedaEndpoint(String endpointUri, Component component, int concurrentConsumers) {
        super(endpointUri, component);
        this.concurrentConsumers = concurrentConsumers;
    }

    @Override
    public boolean isRemote() {
        return false;
    }

    @Override
    public SedaComponent getComponent() {
        return (SedaComponent) super.getComponent();
    }

    @Override
    public Producer createProducer() throws Exception {
        return new SedaProducer(
                this, getWaitForTaskToComplete(), getTimeout(),
                isBlockWhenFull(), isDiscardWhenFull(), getOfferTimeout());
    }

    @Override
    public Consumer createConsumer(Processor processor) throws Exception {
        if (getComponent() != null) {
            // all consumers must match having the same multipleConsumers options
            String key = getComponent().getQueueKey(getEndpointUri());
            QueueReference ref = getComponent().getQueueReference(key);
            if (ref != null && ref.getMultipleConsumers() != isMultipleConsumers()) {
                // there is already a multiple consumers, so make sure they matches
                throw new IllegalArgumentException(
                        "Cannot use existing queue " + key + " as the existing queue multiple consumers "
                                                   + ref.getMultipleConsumers() + " does not match given multiple consumers "
                                                   + multipleConsumers);
            }
        }

        Consumer answer = createNewConsumer(processor);
        configureConsumer(answer);
        return answer;
    }

    protected SedaConsumer createNewConsumer(Processor processor) {
        if (virtualThreadPerTask) {
            return new ThreadPerTaskSedaConsumer(this, processor);
        }
        return new SedaConsumer(this, processor);
    }

    @Override
    public PollingConsumer createPollingConsumer() throws Exception {
        SedaPollingConsumer answer = new SedaPollingConsumer(this);
        configureConsumer(answer);
        return answer;
    }

    public BlockingQueue<Exchange> getQueue() {
        lock.lock();
        try {
            if (queue == null || (getComponent() != null && (ref == null || !ref.isReferenced(this)))) {
                // prefer to lookup queue from component, so if this endpoint is re-created or re-started
                // then the existing queue from the component can be used, so new producers and consumers
                // can use the already existing queue referenced from the component; a released or
                // de-listed reference must not be reused as the component no longer tracks it
                if (getComponent() != null) {
                    // use null to indicate default size (= use what the existing queue has been configured with);
                    // only treat the size as "not set" when the user has not explicitly configured it.
                    // MAX_VALUE (unbounded) is passed as-is; getOrCreateQueue() handles the normalisation.
                    Integer size = sizeSet ? getSize() : null;
                    ref = getComponent().getOrCreateQueue(this, size, isMultipleConsumers(), queueFactory);
                    queue = ref.getQueue();
                    String key = getComponent().getQueueKey(getEndpointUri());
                    LOG.debug("Endpoint {} is using shared queue: {} with size: {}", this, key,
                            ref.getSize() != null ? ref.getSize() : Integer.MAX_VALUE);
                    // and set the size we are using (direct assignment: this is internal sync, not a user setting)
                    if (ref.getSize() != null) {
                        this.size = ref.getSize();
                    }
                } else {
                    // fallback and create queue (as this endpoint has no component)
                    queue = createQueue();
                    LOG.debug("Endpoint {} is using queue: {} with size: {}", this, getEndpointUri(), getSize());
                }
            }
            return queue;
        } finally {
            lock.unlock();
        }
    }

    protected BlockingQueue<Exchange> createQueue() {
        if (size > 0) {
            return queueFactory.create(size);
        } else {
            return queueFactory.create();
        }
    }

    /**
     * Gets the {@link QueueReference} for this endpoint.
     *
     * @return the reference, or <tt>null</tt> if no queue reference exists.
     */
    public QueueReference getQueueReference() {
        if (ref == null || ref.getCount() == 0) {
            ref = tryQueueRefInit();
        }

        return ref;
    }

    private QueueReference tryQueueRefInit() {
        final SedaComponent component = getComponent();
        if (component != null) {
            final String key = component.getQueueKey(getEndpointUri());
            return component.getQueueReference(key);
        }

        return null;
    }

    protected AsyncProcessor getConsumerMulticastProcessor() {
        lock.lock();
        try {
            if (!multicastStarted && consumerMulticastProcessor != null) {
                // only start it on-demand to avoid starting it during stopping
                ServiceHelper.startService(consumerMulticastProcessor);
                multicastStarted = true;
            }
            return consumerMulticastProcessor;
        } finally {
            lock.unlock();
        }
    }

    protected void updateMulticastProcessor() throws Exception {
        lock.lock();
        try {
            // only needed if we support multiple consumers
            if (!isMultipleConsumersSupported()) {
                return;
            }

            // stop old before we create a new
            if (consumerMulticastProcessor != null) {
                ServiceHelper.stopService(consumerMulticastProcessor);
                consumerMulticastProcessor = null;
            }

            // the consumer threads of this endpoint multicast to every consumer of the (shared) queue,
            // which includes consumers on other endpoints for the same queue name that use different uri options
            if (!getConsumers().isEmpty()) {
                if (multicastExecutor == null) {
                    // create multicast executor as we need it when we have more than 1 processor
                    multicastExecutor = getCamelContext().getExecutorServiceManager().newDefaultThreadPool(this,
                            URISupport.sanitizeUri(getEndpointUri()) + "(multicast)");
                }
                // create list of consumers to multicast to
                Set<SedaConsumer> queueConsumers = getQueueConsumers();
                List<Processor> processors = new ArrayList<>(queueConsumers.size());
                for (SedaConsumer consumer : queueConsumers) {
                    // the consumer starts and stops its own processor (its route), so the multicast processor, which
                    // is stopped and created again when a consumer starts or stops, must not stop it
                    processors.add(new ConsumerProcessor(consumer));
                }
                // create multicast processor
                multicastStarted = false;

                consumerMulticastProcessor = (AsyncProcessor) PluginHelper.getProcessorFactory(getCamelContext())
                        .createProcessor(getCamelContext(), "MulticastProcessor",
                                new Object[] { processors, multicastExecutor, false });
            }
        } finally {
            lock.unlock();
        }
    }

    /**
     * Gets the active consumers of this endpoint and of the other multiple consumers endpoints that share the same
     * queue, as they may be using the same queue name with different uri options.
     */
    private Set<SedaConsumer> getQueueConsumers() {
        Set<SedaConsumer> answer = new LinkedHashSet<>(getConsumers());
        QueueReference queueReference = ref;
        if (queueReference != null) {
            for (SedaEndpoint endpoint : queueReference.getEndpoints()) {
                if (endpoint != this && endpoint.isMultipleConsumers()) {
                    answer.addAll(endpoint.getConsumers());
                }
            }
        }
        return answer;
    }

    /**
     * Updates the multicast processor of this endpoint, and of the other multiple consumers endpoints with active
     * consumers that share the same queue, so they all multicast to the current set of consumers of the queue.
     */
    private void updateMulticastProcessors() throws Exception {
        updateMulticastProcessor();
        QueueReference queueReference = ref;
        if (queueReference != null) {
            for (SedaEndpoint endpoint : queueReference.getEndpoints()) {
                if (endpoint != this && endpoint.isMultipleConsumers() && endpoint.hasConsumers()) {
                    // do not hold the lock of this endpoint while updating the other endpoint
                    endpoint.updateMulticastProcessor();
                }
            }
        }
    }

    /**
     * The name of the queue. All the endpoints with the same name in the CamelContext share one queue, whatever their
     * options.
     */
    void setName(String name) {
        this.name = name;
    }

    @ManagedAttribute(description = "Queue name")
    public String getName() {
        return name;
    }

    /**
     * A custom BlockingQueue to use as the queue, instead of one that the queue factory creates. Its remaining capacity
     * becomes the size. It is only used when no queue with this name exists yet; otherwise the existing queue is used.
     */
    public void setQueue(BlockingQueue<Exchange> queue) {
        this.queue = queue;
        this.size = queue.remainingCapacity();
    }

    @ManagedAttribute(description = "Queue max capacity")
    public int getSize() {
        return size;
    }

    /**
     * The capacity of the queue: the maximum number of messages it can hold. If not set, the queueSize of the component
     * is used. The endpoint that creates the queue sets its capacity, and an endpoint with the same name that sets a
     * different size fails to start. A PriorityBlockingQueue (from PriorityBlockingQueueFactory) is unbounded and uses
     * it only as its initial capacity.
     */
    public void setSize(int size) {
        this.size = size;
        this.sizeSet = true;
    }

    /**
     * Whether the messages waiting in the queue are kept only in memory, so they are lost when the application stops:
     * the queues of the JDK, which the queue factories of Camel create, are. A queue of another kind, given with the
     * queue option, can keep them elsewhere.
     */
    @Override
    @ManagedAttribute(description = "Whether the messages waiting in the queue are kept only in memory (lost when the application stops)")
    public boolean isInMemory() {
        BlockingQueue<Exchange> current = queue;
        if (current != null) {
            return current.getClass().getName().startsWith("java.util.concurrent.");
        }
        return queueFactory instanceof LinkedBlockingQueueFactory || queueFactory instanceof ArrayBlockingQueueFactory
                || queueFactory instanceof PriorityBlockingQueueFactory;
    }

    @ManagedAttribute(description = "Current queue size")
    public int getCurrentQueueSize() {
        return queue.size();
    }

    @Override
    @ManagedAttribute(description = "Not used by this endpoint (deprecated): browsing returns all messages in the queue")
    public int getBrowseLimit() {
        return browseLimit;
    }

    /**
     * Not used by this endpoint: browsing it returns all the messages waiting in the queue. The value is only shown as
     * the browse limit in JMX.
     */
    @Override
    public void setBrowseLimit(int browseLimit) {
        this.browseLimit = browseLimit;
    }

    /**
     * Whether a producer that sends to a full queue waits until there is free space (up to offerTimeout), instead of
     * failing at once with IllegalStateException (Queue full). It cannot be enabled together with discardWhenFull.
     */
    public void setBlockWhenFull(boolean blockWhenFull) {
        this.blockWhenFull = blockWhenFull;
    }

    @ManagedAttribute(description = "Whether the caller will block sending to a full queue")
    public boolean isBlockWhenFull() {
        return blockWhenFull;
    }

    /**
     * Whether a producer that sends to a full queue drops the message and continues, instead of failing with
     * IllegalStateException (Queue full). A producer that waits for the reply fails with RejectedExecutionException
     * instead. It cannot be enabled together with blockWhenFull.
     */
    public void setDiscardWhenFull(boolean discardWhenFull) {
        this.discardWhenFull = discardWhenFull;
    }

    @ManagedAttribute(description = "Whether the caller will discard sending to a full queue")
    public boolean isDiscardWhenFull() {
        return discardWhenFull;
    }

    /**
     * The number of threads that poll the queue and process the messages (at most 500, unless limitConcurrentConsumers
     * is disabled). When virtualThreadPerTask is enabled, it is instead the maximum number of messages processed at the
     * same time, where 0 means no limit; when not set explicitly, the default of 1 is changed to 0 (no limit).
     */
    public void setConcurrentConsumers(int concurrentConsumers) {
        this.concurrentConsumers = concurrentConsumers;
        this.concurrentConsumersSet = true;
    }

    /**
     * Package-private: applies the component-level default without marking the value as user-set. Called by
     * {@link SedaComponent} to propagate its default; {@link #setConcurrentConsumers(int)} is for user-facing calls.
     * <p>
     * Callers must ensure that any user-provided override is applied afterwards via
     * {@link #setConcurrentConsumers(int)}, so that {@code concurrentConsumersSet} reflects user intent.
     */
    void setConcurrentConsumersDefault(int concurrentConsumers) {
        this.concurrentConsumers = concurrentConsumers;
    }

    @ManagedAttribute(description = "Number of concurrent consumers")
    public int getConcurrentConsumers() {
        return concurrentConsumers;
    }

    @ManagedAttribute
    public boolean isLimitConcurrentConsumers() {
        return limitConcurrentConsumers;
    }

    /**
     * Whether to limit the number of concurrentConsumers to the maximum of 500. By default, an exception will be thrown
     * if an endpoint is configured with a greater number. You can disable that check by turning this option off.
     */
    public void setLimitConcurrentConsumers(boolean limitConcurrentConsumers) {
        this.limitConcurrentConsumers = limitConcurrentConsumers;
    }

    public WaitForTaskToComplete getWaitForTaskToComplete() {
        return waitForTaskToComplete;
    }

    /**
     * Whether the producer waits until the consumer route has processed the message, and then uses its result as the
     * reply. Always waits, Never does not wait (the caller continues with its message unchanged), and IfReplyExpected
     * waits only for a message that expects a reply (exchange pattern InOut). The exchange property CamelAsyncWait
     * overrides it for one message.
     */
    public void setWaitForTaskToComplete(WaitForTaskToComplete waitForTaskToComplete) {
        this.waitForTaskToComplete = waitForTaskToComplete;
    }

    @ManagedAttribute
    public long getTimeout() {
        return timeout;
    }

    /**
     * The time in milliseconds the producer waits for the consumer route to process the message, when it waits (see
     * waitForTaskToComplete). On timeout the exchange fails with ExchangeTimedOutException, and the message is removed
     * from the queue if no consumer has taken it yet. 0 or a negative value waits without a time limit.
     */
    public void setTimeout(long timeout) {
        this.timeout = timeout;
    }

    @ManagedAttribute
    public long getOfferTimeout() {
        return offerTimeout;
    }

    /**
     * The time in milliseconds a producer waits for free space in a full queue, when blockWhenFull is enabled, before
     * it fails with IllegalStateException. 0 waits without a time limit.
     */
    public void setOfferTimeout(long offerTimeout) {
        this.offerTimeout = offerTimeout;
    }

    @ManagedAttribute
    public boolean isFailIfNoConsumers() {
        return failIfNoConsumers;
    }

    /**
     * Whether the producer fails with SedaConsumerNotAvailableException, instead of adding the message to the queue,
     * when no consumer is active on the queue (no route consumes from it, or its route is suspended or stopped). It
     * takes precedence over discardIfNoConsumers.
     */
    public void setFailIfNoConsumers(boolean failIfNoConsumers) {
        this.failIfNoConsumers = failIfNoConsumers;
    }

    @ManagedAttribute
    public boolean isDiscardIfNoConsumers() {
        return discardIfNoConsumers;
    }

    /**
     * Whether the producer drops the message, instead of adding it to the queue, when no consumer is active on the
     * queue (no route consumes from it, or its route is suspended or stopped). A producer that waits for the reply
     * fails with RejectedExecutionException. When failIfNoConsumers is also enabled, it takes precedence.
     */
    public void setDiscardIfNoConsumers(boolean discardIfNoConsumers) {
        this.discardIfNoConsumers = discardIfNoConsumers;
    }

    @ManagedAttribute
    public boolean isMultipleConsumers() {
        return multipleConsumers;
    }

    /**
     * Whether several consumers can consume from the queue, each receiving its own copy of every message
     * (publish-subscribe). When disabled, each message goes to one consumer only. Enable it on every consumer endpoint
     * of the queue: a consumer whose setting differs from that of the queue fails to start.
     */
    public void setMultipleConsumers(boolean multipleConsumers) {
        this.multipleConsumers = multipleConsumers;
    }

    @ManagedAttribute
    public int getPollTimeout() {
        return pollTimeout;
    }

    /**
     * The timeout (in milliseconds) used when polling. When a timeout occurs, the consumer can check whether it is
     * allowed to continue running. Setting a lower value allows the consumer to react more quickly upon shutdown.
     */
    public void setPollTimeout(int pollTimeout) {
        this.pollTimeout = pollTimeout;
    }

    @ManagedAttribute
    public boolean isVirtualThreadPerTask() {
        return virtualThreadPerTask;
    }

    /**
     * Whether the consumer processes each message in a task of its own, instead of in a fixed pool of
     * concurrentConsumers threads: one thread polls the queue and hands each message to a new task of a cached thread
     * pool, and concurrentConsumers becomes the maximum number of tasks at the same time (0 means no limit). The tasks
     * run on virtual threads when they are enabled with camel.threads.virtual.enabled=true, and on platform threads
     * otherwise.
     */
    public void setVirtualThreadPerTask(boolean virtualThreadPerTask) {
        this.virtualThreadPerTask = virtualThreadPerTask;
    }

    @ManagedAttribute
    public boolean isPurgeWhenStopping() {
        return purgeWhenStopping;
    }

    /**
     * Whether to discard the messages waiting in the queue when the consumer stops, so the route stops at once instead
     * of waiting until they are processed. Each discarded message fails with a RejectedExecutionException, which also
     * ends the wait of a producer waiting for its reply. Suspending the route keeps the messages.
     */
    public void setPurgeWhenStopping(boolean purgeWhenStopping) {
        this.purgeWhenStopping = purgeWhenStopping;
    }

    public BlockingQueueFactory<Exchange> getQueueFactory() {
        return queueFactory;
    }

    /**
     * A custom BlockingQueueFactory to use when creating queues. It is only used when no queue with this name exists
     * yet; otherwise the existing queue is used. Set it to PriorityBlockingQueueFactory to use a priority queue. The
     * queue option takes precedence over this option.
     */
    public void setQueueFactory(BlockingQueueFactory<Exchange> queueFactory) {
        this.queueFactory = queueFactory;
    }

    /**
     * Returns the current pending exchanges
     */
    @Override
    public List<Exchange> getExchanges() {
        return new ArrayList<>(getQueue());
    }

    @Override
    @ManagedAttribute
    public boolean isMultipleConsumersSupported() {
        return isMultipleConsumers();
    }

    /**
     * Purges the queue.
     * <p/>
     * The discarded exchanges are failed with a {@link RejectedExecutionException} and their on completions are
     * executed, so a producer waiting for the reply of a discarded exchange is released.
     */
    @ManagedOperation(description = "Purges the seda queue")
    public void purgeQueue() {
        LOG.debug("Purging queue with {} exchanges", queue.size());
        List<Exchange> discarded = new ArrayList<>();
        queue.drainTo(discarded);
        for (Exchange exchange : discarded) {
            exchange.setException(new RejectedExecutionException("Exchange discarded as the SEDA queue was purged"));
            UnitOfWorkHelper.doneSynchronizations(exchange, exchange.getExchangeExtension().handoverCompletions());
        }
    }

    /**
     * Returns the current active consumers on this endpoint
     */
    public Set<SedaConsumer> getConsumers() {
        return consumers;
    }

    /**
     * Returns the current active producers on this endpoint
     */
    public Set<SedaProducer> getProducers() {
        return new HashSet<>(producers);
    }

    void onStarted(SedaProducer producer) {
        producers.add(producer);
        registerQueueIfStale();
    }

    void onStopped(SedaProducer producer) {
        producers.remove(producer);
        if (getConsumers().isEmpty() && getProducers().isEmpty() && getComponent() != null) {
            // may also be invoked from shutdown(); onShutdownEndpoint is idempotent
            getComponent().onShutdownEndpoint(this);
        }
    }

    void onStarted(SedaConsumer consumer) throws Exception {
        consumers.add(consumer);
        registerQueueIfStale();
        if (isMultipleConsumers()) {
            updateMulticastProcessors();
        }
    }

    void onStopped(SedaConsumer consumer) throws Exception {
        consumers.remove(consumer);
        if (isMultipleConsumers()) {
            updateMulticastProcessors();
        }
    }

    private void registerQueueIfStale() {
        if (getComponent() != null && (ref == null || queue == null || !ref.isReferenced(this))) {
            // re-register when a producer or consumer restarts after the queue was released on stop, or
            // when this endpoint was dropped from a reference still shared with other endpoints; the
            // stale ref/queue fields may be non-null while no longer registered with the component.
            // MAX_VALUE (unbounded) is passed as-is; getOrCreateQueue() handles the normalisation.
            Integer size = sizeSet ? getSize() : null;
            ref = getComponent().getOrCreateQueue(this, size, isMultipleConsumers(), queueFactory);
            queue = ref.getQueue();
        }
    }

    public boolean hasConsumers() {
        return !this.consumers.isEmpty();
    }

    @Override
    protected void doInit() throws Exception {
        super.doInit();

        // When virtualThreadPerTask is enabled, default concurrentConsumers to 0 (unlimited)
        // since the traditional default of 1 defeats the purpose of thread-per-task mode.
        // Only apply this when the user has not explicitly set concurrentConsumers.
        if (virtualThreadPerTask && !concurrentConsumersSet && concurrentConsumers == SedaConstants.CONCURRENT_CONSUMERS) {
            concurrentConsumers = 0;
        }

        if (discardWhenFull && blockWhenFull) {
            throw new IllegalArgumentException(
                    "Cannot enable both discardWhenFull=true and blockWhenFull=true."
                                               + " You can only either discard or block when full.");
        }
    }

    @Override
    protected void doStart() throws Exception {
        super.doStart();

        // force creating queue when starting
        if (queue == null) {
            queue = getQueue();
        }

        ref = tryQueueRefInit();
    }

    @Override
    public void stop() {
        if (getConsumers().isEmpty() && getProducers().isEmpty()) {
            super.stop();
            ref = null;
        } else {
            LOG.debug("There are still active consumers or producers.");
        }
    }

    @Override
    public void shutdown() {
        if (isShutdown()) {
            LOG.trace("Service already shut down");
            return;
        }

        // notify component we are shutting down this endpoint (onStopped may invoke this too; safe to call twice)
        if (getComponent() != null) {
            getComponent().onShutdownEndpoint(this);
        }

        if (getConsumers().isEmpty() && getProducers().isEmpty()) {
            super.shutdown();
        } else {
            LOG.debug("There are still active consumers or producers.");
        }
    }

    @Override
    protected void doShutdown() throws Exception {
        // shutdown thread pool if it was in use
        if (multicastExecutor != null) {
            getCamelContext().getExecutorServiceManager().shutdownNow(multicastExecutor);
            multicastExecutor = null;
        }

        // clear queue, as we are shutdown, so if re-created then the queue must be updated
        queue = null;
        ref = null;
    }

    /**
     * The processor of a consumer, as an output of the multicast processor of the consumers, which does not start or
     * stop the processor of the consumer.
     */
    private static final class ConsumerProcessor extends AsyncProcessorSupport {

        private final SedaConsumer consumer;
        private final AsyncProcessor processor;

        private ConsumerProcessor(SedaConsumer consumer) {
            this.consumer = consumer;
            this.processor = consumer.getAsyncProcessor();
        }

        @Override
        public boolean process(Exchange exchange, AsyncCallback callback) {
            return processor.process(exchange, doneSync -> {
                try {
                    if (exchange.getException() != null) {
                        consumer.getExceptionHandler().handleException("Error processing exchange", exchange,
                                exchange.getException());
                    }
                } finally {
                    callback.done(doneSync);
                }
            });
        }

        @Override
        public String toString() {
            return processor.toString();
        }
    }
}
