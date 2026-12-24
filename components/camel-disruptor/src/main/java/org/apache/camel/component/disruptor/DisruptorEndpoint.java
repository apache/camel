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
package org.apache.camel.component.disruptor;

import java.util.Collection;
import java.util.Collections;
import java.util.HashMap;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.CopyOnWriteArraySet;
import java.util.concurrent.atomic.AtomicBoolean;

import com.lmax.disruptor.InsufficientCapacityException;
import org.apache.camel.AsyncEndpoint;
import org.apache.camel.Category;
import org.apache.camel.Component;
import org.apache.camel.Consumer;
import org.apache.camel.Exchange;
import org.apache.camel.MultipleConsumersSupport;
import org.apache.camel.Processor;
import org.apache.camel.Producer;
import org.apache.camel.WaitForTaskToComplete;
import org.apache.camel.api.management.ManagedAttribute;
import org.apache.camel.api.management.ManagedResource;
import org.apache.camel.spi.BodyType;
import org.apache.camel.spi.BodyType.Carrier;
import org.apache.camel.spi.BodyTypes;
import org.apache.camel.spi.Metadata;
import org.apache.camel.spi.UriEndpoint;
import org.apache.camel.spi.UriParam;
import org.apache.camel.spi.UriPath;
import org.apache.camel.support.DefaultEndpoint;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Send and receive messages asynchronously between routes through an LMAX Disruptor ring buffer, within one
 * CamelContext (disruptor) or between the CamelContexts of the JVM (disruptor-vm).
 *
 * This component works much as the standard SEDA Component, but utilizes a Disruptor instead of a BlockingQueue
 * utilized by the standard SEDA.
 */
@ManagedResource(description = "Managed Disruptor Endpoint")
@UriEndpoint(firstVersion = "2.12.0", scheme = "disruptor,disruptor-vm", title = "Disruptor,Disruptor VM",
             remote = false, internal = true, syntax = "disruptor:name", category = { Category.MESSAGING })
@BodyTypes(consumerOut = @BodyType(value = Carrier.UNCHANGED, description = "The body the producer sent"),
           producerIn = @BodyType(Carrier.ANY),
           producerOut = @BodyType(value = Carrier.UNKNOWN,
                                   byOption = @BodyType.When(option = "waitForTaskToComplete", value = "Never",
                                                             carriers = Carrier.UNCHANGED),
                                   description = "Unchanged for a message that expects no reply (InOnly). A message that"
                                                 + " expects one (InOut), or waitForTaskToComplete=Always, waits for the"
                                                 + " body the disruptor route ends with; with more than one consumer route"
                                                 + " (multipleConsumers) the body stays unchanged"))
public class DisruptorEndpoint extends DefaultEndpoint implements AsyncEndpoint, MultipleConsumersSupport {
    /**
     * Property on the exchange published by a producer that waits for the reply. Its value is set to true when the
     * producer no longer waits (timeout or interrupt), so the consumer ignores the exchange if it has not started it
     * yet.
     */
    public static final String DISRUPTOR_IGNORE_EXCHANGE = "disruptor.ignoreExchange";
    private static final Logger LOGGER = LoggerFactory.getLogger(DisruptorEndpoint.class);

    private final Set<DisruptorProducer> producers = new CopyOnWriteArraySet<>();
    private final Set<DisruptorConsumer> consumers = new CopyOnWriteArraySet<>();
    // the consumers of suspended routes: they are not in consumers, but they still use this endpoint
    private final Set<DisruptorConsumer> suspendedConsumers = new CopyOnWriteArraySet<>();
    // the disruptor of the key when the endpoint is initialized, which may be another one than the disruptor the
    // endpoint was created with (see DisruptorComponent#onInitEndpoint)
    private volatile DisruptorReference disruptorReference;

    @UriPath(description = "The name of the queue. All the endpoints with the same name share one ring buffer: within the"
                           + " CamelContext (disruptor), or between the CamelContexts of the JVM (disruptor-vm).")
    @Metadata(required = true)
    private String name;
    @UriParam(label = "consumer", defaultValue = "1",
              description = "The number of threads that process the exchanges of each consumer of this endpoint. Each thread is"
                            + " an LMAX Disruptor event handler that sees every exchange and processes only those whose ring"
                            + " buffer sequence modulo concurrentConsumers is its index, so the exchanges are spread round-robin"
                            + " over the threads. With multipleConsumers, each consumer has this number of threads. A value"
                            + " greater than 500 is rejected, and a consumer with a value less than 1 fails to start.")
    private int concurrentConsumers = 1;
    @UriParam(label = "consumer",
              description = "Whether more than one consumer (route) may consume from this endpoint, for publish-subscribe"
                            + " messaging: each consumer receives its own copy of every exchange. A producer that waits for the"
                            + " reply waits until all the consumers are done, and gets the failure of a consumer that failed"
                            + " (the results are not aggregated). All the endpoints of the same name share one ring buffer,"
                            + " so the consumers of all the endpoints of a name receive every exchange: set it to true on"
                            + " every endpoint of the name that has a consumer. When false, starting a second consumer on"
                            + " this endpoint, or on another endpoint of the same name (with disruptor-vm, also of another"
                            + " CamelContext), fails.")
    private boolean multipleConsumers;
    @UriParam(label = "producer", defaultValue = "IfReplyExpected",
              description = "Whether the producer waits for the consumer to complete the exchange before it continues: Always,"
                            + " Never, or IfReplyExpected, which waits only when the exchange expects a reply (InOut). A producer"
                            + " that waits (see the timeout option) gets the result of the consumer, or with multipleConsumers"
                            + " only the failure of a consumer that failed. The exchange property CamelAsyncWait overrides this"
                            + " option for one exchange.")
    private WaitForTaskToComplete waitForTaskToComplete = WaitForTaskToComplete.IfReplyExpected;
    @UriParam(label = "producer", defaultValue = "30000", javaType = "java.time.Duration",
              description = "How long (in milliseconds) a producer that waits for the consumer (see waitForTaskToComplete) waits"
                            + " for the exchange to complete, before it fails the exchange with an ExchangeTimedOutException. The"
                            + " consumer then skips the exchange if it has not started it yet. The time a producer waits for a"
                            + " free slot of a full ring buffer does not count. Use 0 or a negative value to wait without limit.")
    private long timeout = 30000;
    @UriParam(defaultValue = "" + DisruptorComponent.DEFAULT_BUFFER_SIZE,
              description = "The number of exchanges the ring buffer holds, rounded up to the next power of two as the LMAX"
                            + " Disruptor requires (for example 1000 becomes 1024). When not set, the bufferSize option of the"
                            + " component applies. All the endpoints with the same name share one ring buffer, created by the"
                            + " first of them: creating an endpoint whose size differs from the size of the existing ring"
                            + " buffer fails, and an endpoint without a size uses the existing one. To be sure of the size, set"
                            + " it on all the endpoints of the name.")
    private int size;
    @UriParam(label = "producer",
              description = "Whether a producer that sends to a full ring buffer waits for a free slot (true), or fails the"
                            + " exchange at once with an IllegalStateException (false). The wait has no timeout and does not"
                            + " respond to thread interrupts. When not set, the defaultBlockWhenFull option of the component"
                            + " applies, which is true.")
    private boolean blockWhenFull;
    @UriParam(label = "consumer", defaultValue = "Blocking",
              description = "The LMAX Disruptor wait strategy the consumer threads use to wait for new exchanges: Blocking"
                            + " (waits on a lock and condition, the least CPU), Sleeping (spins, then calls Thread.yield(), then"
                            + " parks for 100 nanoseconds at a time), Yielding (spins, then calls Thread.yield()) or BusySpin"
                            + " (spins without pause, the lowest latency, keeps a CPU core busy per thread). The ring buffer"
                            + " uses the wait strategy of the first endpoint created with its name; the value of the other"
                            + " endpoints is ignored.")
    private DisruptorWaitStrategy waitStrategy;
    @UriParam(label = "producer", defaultValue = "Multi",
              description = "The LMAX Disruptor producer type of the ring buffer: Multi, which any number of threads can"
                            + " publish to at the same time, or Single, which is faster but only correct when one thread at a"
                            + " time publishes (Camel rejects a second producer on this endpoint, but does not stop several"
                            + " threads from using one producer). The ring buffer uses the producer type of the first endpoint"
                            + " created with its name; the value of the other endpoints is ignored.")
    private DisruptorProducerType producerType;

    public DisruptorEndpoint(final String endpointUri, final Component component,
                             final DisruptorReference disruptorReference) {
        super(endpointUri, component);
        this.disruptorReference = disruptorReference;
        this.name = disruptorReference.getName();
    }

    @Override
    public boolean isRemote() {
        return false;
    }

    @ManagedAttribute(description = "Queue name")
    public String getName() {
        return name;
    }

    @ManagedAttribute(description = "Buffer max capacity")
    public int getBufferSize() {
        return disruptorReference.getBufferSize();
    }

    @ManagedAttribute(description = "Remaining capacity in ring buffer")
    public long getRemainingCapacity() throws DisruptorNotStartedException {
        return getDisruptor().getRemainingCapacity();
    }

    @ManagedAttribute(description = "Amount of pending exchanges waiting for consumption in ring buffer")
    public long getPendingExchangeCount() {
        return getDisruptor().getPendingExchangeCount();
    }

    @ManagedAttribute(description = "Number of concurrent consumers")
    public int getConcurrentConsumers() {
        return concurrentConsumers;
    }

    /**
     * The number of threads that process the exchanges of each consumer of this endpoint. Each thread is an LMAX
     * Disruptor event handler that sees every exchange and processes only those whose ring buffer sequence modulo
     * concurrentConsumers is its index, so the exchanges are spread round-robin over the threads. With
     * multipleConsumers, each consumer has this number of threads. A value greater than 500 is rejected, and a consumer
     * with a value less than 1 fails to start.
     */
    public void setConcurrentConsumers(int concurrentConsumers) {
        this.concurrentConsumers = concurrentConsumers;
    }

    @ManagedAttribute(description = "Option to specify whether the caller should wait for the async task to complete or not before continuing")
    public WaitForTaskToComplete getWaitForTaskToComplete() {
        return waitForTaskToComplete;
    }

    /**
     * Whether the producer waits for the consumer to complete the exchange before it continues: Always, Never, or
     * IfReplyExpected, which waits only when the exchange expects a reply (InOut). A producer that waits (see the
     * timeout option) gets the result of the consumer, or with multipleConsumers only the failure of a consumer that
     * failed. The exchange property CamelAsyncWait overrides this option for one exchange.
     */
    public void setWaitForTaskToComplete(final WaitForTaskToComplete waitForTaskToComplete) {
        this.waitForTaskToComplete = waitForTaskToComplete;
    }

    @ManagedAttribute(description = "Timeout (in milliseconds) before a producer will stop waiting for an asynchronous task to complete")
    public long getTimeout() {
        return timeout;
    }

    /**
     * How long (in milliseconds) a producer that waits for the consumer (see waitForTaskToComplete) waits for the
     * exchange to complete, before it fails the exchange with an ExchangeTimedOutException. The consumer then skips the
     * exchange if it has not started it yet. The time a producer waits for a free slot of a full ring buffer does not
     * count. Use 0 or a negative value to wait without limit.
     */
    public void setTimeout(final long timeout) {
        this.timeout = timeout;
    }

    @ManagedAttribute(description = "The maximum capacity of the Disruptors ringbuffer")
    public int getSize() {
        return size;
    }

    /**
     * The number of exchanges the ring buffer holds, rounded up to the next power of two as the LMAX Disruptor requires
     * (for example 1000 becomes 1024). When not set, the bufferSize option of the component applies. All the endpoints
     * with the same name share one ring buffer, created by the first of them: creating an endpoint whose size differs
     * from the size of the existing ring buffer fails, and an endpoint without a size uses the existing one. To be sure
     * of the size, set it on all the endpoints of the name.
     */
    public void setSize(int size) {
        this.size = size;
    }

    @Override
    @ManagedAttribute(description = "Specifies whether multiple consumers are allowed")
    public boolean isMultipleConsumersSupported() {
        return isMultipleConsumers();
    }

    public boolean isMultipleConsumers() {
        return multipleConsumers;
    }

    /**
     * Whether more than one consumer (route) may consume from this endpoint, for publish-subscribe messaging: each
     * consumer receives its own copy of every exchange. A producer that waits for the reply waits until all the
     * consumers are done, and gets the failure of a consumer that failed (the results are not aggregated). All the
     * endpoints of the same name share one ring buffer, so the consumers of all the endpoints of a name receive every
     * exchange: set it to true on every endpoint of the name that has a consumer. When false, starting a second
     * consumer on this endpoint, or on another endpoint of the same name (with disruptor-vm, also of another
     * CamelContext), fails.
     */
    public void setMultipleConsumers(boolean multipleConsumers) {
        this.multipleConsumers = multipleConsumers;
    }

    /**
     * Returns the current active consumers on this endpoint
     */
    public Set<DisruptorConsumer> getConsumers() {
        return Collections.unmodifiableSet(consumers);
    }

    /**
     * Returns the current active producers on this endpoint
     */
    public Set<DisruptorProducer> getProducers() {
        return Collections.unmodifiableSet(producers);
    }

    @ManagedAttribute
    public boolean isBlockWhenFull() {
        return blockWhenFull;
    }

    /**
     * Whether a producer that sends to a full ring buffer waits for a free slot (true), or fails the exchange at once
     * with an IllegalStateException (false). The wait has no timeout and does not respond to thread interrupts. When
     * not set, the defaultBlockWhenFull option of the component applies, which is true.
     */
    public void setBlockWhenFull(boolean blockWhenFull) {
        this.blockWhenFull = blockWhenFull;
    }

    @ManagedAttribute(description = "Defines the strategy used by consumer threads to wait on new exchanges to be published")
    public DisruptorWaitStrategy getWaitStrategy() {
        return waitStrategy;
    }

    /**
     * The LMAX Disruptor wait strategy the consumer threads use to wait for new exchanges: Blocking (waits on a lock
     * and condition, the least CPU), Sleeping (spins, then calls Thread.yield(), then parks for 100 nanoseconds at a
     * time), Yielding (spins, then calls Thread.yield()) or BusySpin (spins without pause, the lowest latency, keeps a
     * CPU core busy per thread). The ring buffer uses the wait strategy of the first endpoint created with its name;
     * the value of the other endpoints is ignored.
     */
    public void setWaitStrategy(DisruptorWaitStrategy waitStrategy) {
        this.waitStrategy = waitStrategy;
    }

    @ManagedAttribute(description = " Defines the producers allowed on the Disruptor")
    public DisruptorProducerType getProducerType() {
        return producerType;
    }

    /**
     * The LMAX Disruptor producer type of the ring buffer: Multi, which any number of threads can publish to at the
     * same time, or Single, which is faster but only correct when one thread at a time publishes (Camel rejects a
     * second producer on this endpoint, but does not stop several threads from using one producer). The ring buffer
     * uses the producer type of the first endpoint created with its name; the value of the other endpoints is ignored.
     */
    public void setProducerType(DisruptorProducerType producerType) {
        this.producerType = producerType;
    }

    @Override
    public Producer createProducer() throws Exception {
        if (getProducers().size() == 1 && getDisruptor().getProducerType() == DisruptorProducerType.Single) {
            throw new IllegalStateException(
                    "Endpoint can't support multiple producers when ProducerType SINGLE is configured");
        }
        return new DisruptorProducer(this, getWaitForTaskToComplete(), getTimeout(), isBlockWhenFull());
    }

    @Override
    public Consumer createConsumer(final Processor processor) throws Exception {
        DisruptorComponent.validateConcurrentConsumers(concurrentConsumers);
        return new DisruptorConsumer(this, processor);
    }

    @Override
    protected void doInit() throws Exception {
        super.doInit();
        // notify reference we are using it
        if (getComponent() != null) {
            getComponent().onInitEndpoint(this);
        } else {
            disruptorReference.addEndpoint(this);
        }
    }

    @Override
    public void stop() {
        // the routes that consume from the same uri share this endpoint, and removing one of them stops and shuts down
        // the endpoint of its consumer: that must not shut down the disruptor of the other consumers, also not of the
        // consumers of suspended routes, which are resumed on this endpoint. The check runs under the lock that a
        // consumer takes to register (onStarted), so a consumer starting concurrently is either seen here or registers
        // after the endpoint stopped
        lock.lock();
        try {
            if (consumers.isEmpty() && suspendedConsumers.isEmpty()) {
                super.stop();
            } else {
                LOGGER.debug("Not stopping endpoint {} as it still has {} consumer(s) and {} suspended consumer(s)",
                        getEndpointUri(), consumers.size(), suspendedConsumers.size());
            }
        } finally {
            lock.unlock();
        }
    }

    @Override
    public void shutdown() {
        lock.lock();
        try {
            if (consumers.isEmpty() && suspendedConsumers.isEmpty()) {
                super.shutdown();
            } else {
                LOGGER.debug("Not shutting down endpoint {} as it still has {} consumer(s) and {} suspended consumer(s)",
                        getEndpointUri(), consumers.size(), suspendedConsumers.size());
            }
        } finally {
            lock.unlock();
        }
    }

    @Override
    protected void doStop() throws Exception {
        // notify reference we are shutting down this endpoint
        disruptorReference.removeEndpoint(this);
        super.doStop();
    }

    @Override
    protected void doShutdown() throws Exception {
        // notify component we are shutting down this endpoint
        if (getComponent() != null) {
            getComponent().onShutdownEndpoint(this);
        }

        super.doShutdown();
    }

    @Override
    public DisruptorComponent getComponent() {
        return (DisruptorComponent) super.getComponent();
    }

    void onStarted(final DisruptorConsumer consumer) throws Exception {
        lock.lock();
        try {
            suspendedConsumers.remove(consumer);
            // validate multiple consumers have been enabled is necessary
            if (!consumers.isEmpty() && !isMultipleConsumersSupported()) {
                throw new IllegalStateException(
                        "Multiple consumers for the same endpoint is not allowed: " + this);
            }
            // the endpoints of the same name share one disruptor, whose consumers all receive every exchange: the
            // disruptor checks the consumers of the other endpoints, and registers this one under its own lock
            final DisruptorReference reference = getDisruptor();
            reference.addConsumer(this, () -> {
                if (consumers.add(consumer)) {
                    LOGGER.debug("Starting consumer {} on endpoint {}", consumer, getEndpointUri());
                    reference.reconfigure();
                } else {
                    LOGGER.debug("Tried to start Consumer {} on endpoint {} but it was already started", consumer,
                            getEndpointUri());
                }
            });
        } finally {
            lock.unlock();
        }
    }

    void onSuspended(final DisruptorConsumer consumer) throws Exception {
        lock.lock();
        try {
            onStopped(consumer);
            suspendedConsumers.add(consumer);
        } finally {
            lock.unlock();
        }
    }

    void onStopped(final DisruptorConsumer consumer) throws Exception {
        lock.lock();
        try {
            suspendedConsumers.remove(consumer);
            if (consumers.remove(consumer)) {
                LOGGER.debug("Stopping consumer {} on endpoint {}", consumer, getEndpointUri());
                getDisruptor().reconfigure();
            } else {
                LOGGER.debug("Tried to stop Consumer {} on endpoint {} but it was already stopped", consumer, getEndpointUri());
            }
        } finally {
            lock.unlock();
        }
    }

    /**
     * Whether this endpoint has consumers, counting those of suspended routes, which are resumed on this endpoint.
     */
    boolean hasConsumers() {
        return !consumers.isEmpty() || !suspendedConsumers.isEmpty();
    }

    void onStarted(final DisruptorProducer producer) {
        producers.add(producer);
    }

    void onStopped(final DisruptorProducer producer) {
        producers.remove(producer);
    }

    Map<DisruptorConsumer, Collection<LifecycleAwareExchangeEventHandler>> createConsumerEventHandlers() {
        Map<DisruptorConsumer, Collection<LifecycleAwareExchangeEventHandler>> result = new HashMap<>();

        for (final DisruptorConsumer consumer : consumers) {
            result.put(consumer, consumer.createEventHandlers(concurrentConsumers));
        }

        return result;
    }

    /**
     * Called by DisruptorProducers to publish new exchanges on the RingBuffer, blocking when full
     */
    void publish(final Exchange exchange) throws DisruptorNotStartedException {
        disruptorReference.publish(exchange);
    }

    /**
     * Called by DisruptorProducers to publish new exchanges on the RingBuffer, throwing InsufficientCapacityException
     * when full
     *
     * @throws InsufficientCapacityException when the Ringbuffer is full.
     */
    void tryPublish(final Exchange exchange) throws DisruptorNotStartedException, InsufficientCapacityException {
        disruptorReference.tryPublish(exchange);
    }

    DisruptorReference getDisruptor() {
        return disruptorReference;
    }

    void setDisruptor(DisruptorReference disruptorReference) {
        this.disruptorReference = disruptorReference;
    }

    @Override
    public boolean equals(Object object) {
        boolean result = super.equals(object);
        return result && getCamelContext().equals(((DisruptorEndpoint) object).getCamelContext());
    }

    @Override
    public int hashCode() {
        return getEndpointUri().hashCode() * 37 + getCamelContext().hashCode();
    }

    /**
     * Whether the consumer should ignore the given exchange, as the producer that published it no longer waits for it.
     */
    static boolean isIgnoreExchange(Exchange exchange) {
        if (!exchange.hasProperties()) {
            return false;
        }
        Object ignore = exchange.getProperty(DISRUPTOR_IGNORE_EXCHANGE);
        if (ignore instanceof AtomicBoolean flag) {
            return flag.get();
        }
        return Boolean.TRUE.equals(ignore);
    }
}
