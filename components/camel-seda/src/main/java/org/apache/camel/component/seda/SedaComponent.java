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

import java.util.HashMap;
import java.util.Map;
import java.util.concurrent.BlockingQueue;

import org.apache.camel.Component;
import org.apache.camel.Endpoint;
import org.apache.camel.Exchange;
import org.apache.camel.spi.Metadata;
import org.apache.camel.support.DefaultComponent;
import org.apache.camel.util.StringHelper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * The <a href="http://camel.apache.org/seda.html">SEDA Component</a> is for asynchronous SEDA exchanges on a
 * {@link BlockingQueue} within a CamelContext
 */
@org.apache.camel.spi.annotations.Component("seda")
public class SedaComponent extends DefaultComponent {
    protected final Logger log = LoggerFactory.getLogger(getClass());
    protected final int maxConcurrentConsumers = SedaConstants.MAX_CONCURRENT_CONSUMERS;

    @Metadata(label = "consumer", defaultValue = "" + SedaConstants.CONCURRENT_CONSUMERS,
              description = "The default of the concurrentConsumers option of the endpoints: the number of threads that poll"
                            + " the queue and process the messages.")
    protected int concurrentConsumers = SedaConstants.CONCURRENT_CONSUMERS;
    @Metadata(label = "advanced", defaultValue = "" + SedaConstants.QUEUE_SIZE,
              description = "The default capacity of the queues: the maximum number of messages a queue can hold, used when an"
                            + " endpoint does not set size. 0 or less creates the queues with the default capacity of the queue"
                            + " factory, which is unbounded (Integer.MAX_VALUE) for the default LinkedBlockingQueue.")
    protected int queueSize = SedaConstants.QUEUE_SIZE;
    @Metadata(label = "advanced",
              description = "The BlockingQueueFactory that creates the queues, unless an endpoint gives its own queue or"
                            + " queueFactory. The default creates a LinkedBlockingQueue.")
    protected BlockingQueueFactory<Exchange> defaultQueueFactory = new LinkedBlockingQueueFactory<>();
    @Metadata(label = "producer,advanced",
              description = "The default of the blockWhenFull option of the endpoints: whether a producer that sends to a full"
                            + " queue waits until there is free space, instead of failing.")
    private boolean defaultBlockWhenFull;
    @Metadata(label = "producer,advanced",
              description = "The default of the discardWhenFull option of the endpoints: whether a producer that sends to a full"
                            + " queue drops the message and continues, instead of failing.")
    private boolean defaultDiscardWhenFull;
    @Metadata(label = "producer,advanced",
              description = "The default of the offerTimeout option of the endpoints: the time in milliseconds a producer waits"
                            + " for free space in a full queue, when blockWhenFull is enabled. 0 waits without a time limit.")
    private long defaultOfferTimeout;
    @Metadata(label = "consumer,advanced", defaultValue = "1000",
              description = "The default of the pollTimeout option of the endpoints: the time in milliseconds a consumer thread"
                            + " waits for a message before it checks whether it should keep running.")
    private int defaultPollTimeout = 1000;

    private final Map<String, QueueReference> queues = new HashMap<>();
    private final Map<String, Integer> customSize = new HashMap<>();

    public SedaComponent() {
    }

    /**
     * The default capacity of the queues: the maximum number of messages a queue can hold, used when an endpoint does
     * not set size. 0 or less creates the queues with the default capacity of the queue factory, which is unbounded
     * (Integer.MAX_VALUE) for the default LinkedBlockingQueue.
     */
    public void setQueueSize(int size) {
        queueSize = size;
    }

    public int getQueueSize() {
        return queueSize;
    }

    /**
     * The default of the concurrentConsumers option of the endpoints: the number of threads that poll the queue and
     * process the messages.
     */
    public void setConcurrentConsumers(int size) {
        concurrentConsumers = size;
    }

    public int getConcurrentConsumers() {
        return concurrentConsumers;
    }

    public BlockingQueueFactory<Exchange> getDefaultQueueFactory() {
        return defaultQueueFactory;
    }

    /**
     * The BlockingQueueFactory that creates the queues, unless an endpoint gives its own queue or queueFactory. The
     * default creates a LinkedBlockingQueue.
     */
    public void setDefaultQueueFactory(BlockingQueueFactory<Exchange> defaultQueueFactory) {
        this.defaultQueueFactory = defaultQueueFactory;
    }

    public boolean isDefaultBlockWhenFull() {
        return defaultBlockWhenFull;
    }

    /**
     * The default of the blockWhenFull option of the endpoints: whether a producer that sends to a full queue waits
     * until there is free space, instead of failing.
     */
    public void setDefaultBlockWhenFull(boolean defaultBlockWhenFull) {
        this.defaultBlockWhenFull = defaultBlockWhenFull;
    }

    public boolean isDefaultDiscardWhenFull() {
        return defaultDiscardWhenFull;
    }

    /**
     * The default of the discardWhenFull option of the endpoints: whether a producer that sends to a full queue drops
     * the message and continues, instead of failing.
     */
    public void setDefaultDiscardWhenFull(boolean defaultDiscardWhenFull) {
        this.defaultDiscardWhenFull = defaultDiscardWhenFull;
    }

    public long getDefaultOfferTimeout() {
        return defaultOfferTimeout;
    }

    /**
     * The default of the offerTimeout option of the endpoints: the time in milliseconds a producer waits for free space
     * in a full queue, when blockWhenFull is enabled. 0 waits without a time limit.
     */
    public void setDefaultOfferTimeout(long defaultOfferTimeout) {
        this.defaultOfferTimeout = defaultOfferTimeout;
    }

    public int getDefaultPollTimeout() {
        return defaultPollTimeout;
    }

    /**
     * The default of the pollTimeout option of the endpoints: the time in milliseconds a consumer thread waits for a
     * message before it checks whether it should keep running.
     */
    public void setDefaultPollTimeout(int defaultPollTimeout) {
        this.defaultPollTimeout = defaultPollTimeout;
    }

    public QueueReference getOrCreateQueue(
            SedaEndpoint endpoint, Integer size, Boolean multipleConsumers, BlockingQueueFactory<Exchange> customQueueFactory) {
        lock.lock();
        try {
            String key = getQueueKey(endpoint.getEndpointUri());

            if (size == null) {
                // there may be a custom size during startup
                size = customSize.get(key);
            }

            QueueReference ref = getQueues().get(key);
            if (ref != null) {
                // if the given size is not provided, we just use the existing queue as is
                if (size != null) {
                    // treat null ref size (unbounded queue) as Integer.MAX_VALUE for comparison,
                    // so an endpoint with size=MAX_VALUE does not throw when the queue is unbounded
                    int existing = ref.getSize() != null ? ref.getSize() : Integer.MAX_VALUE;
                    if (size != existing) {
                        // there is already a queue, so make sure the size matches
                        throw new IllegalArgumentException(
                                "Cannot use existing queue " + key + " as the existing queue size "
                                                           + existing + " does not match given queue size " + size);
                    }
                }
                // add the reference before returning queue
                ref.addReference(endpoint);

                if (log.isDebugEnabled()) {
                    log.debug("Reusing existing queue {} with size {} and reference count {}", key, size, ref.getCount());
                }
                return ref;
            }

            // create queue
            BlockingQueue<Exchange> queue;
            BlockingQueueFactory<Exchange> queueFactory = customQueueFactory == null ? defaultQueueFactory : customQueueFactory;
            if (size != null && size > 0 && size < Integer.MAX_VALUE) {
                // bounded queue with an explicit size that is not MAX_VALUE
                queue = queueFactory.create(size);
            } else if (size != null && size == Integer.MAX_VALUE) {
                // explicitly unbounded (size=MAX_VALUE): bypass the component queueSize default
                size = null; // null in QueueReference means unbounded
                queue = queueFactory.create();
            } else {
                // size=null (not set by user): use the component default
                if (getQueueSize() > 0) {
                    size = getQueueSize();
                    queue = queueFactory.create(getQueueSize());
                } else {
                    queue = queueFactory.create();
                }
            }
            log.debug("Created queue {} with size {}", key, size);

            // create and add a new reference queue
            ref = new QueueReference(queue, size, multipleConsumers);
            ref.addReference(endpoint);
            getQueues().put(key, ref);

            return ref;
        } finally {
            lock.unlock();
        }
    }

    public QueueReference registerQueue(SedaEndpoint endpoint, BlockingQueue<Exchange> queue) {
        lock.lock();
        try {
            String key = getQueueKey(endpoint.getEndpointUri());

            QueueReference ref = getQueues().get(key);
            if (ref == null) {
                ref = new QueueReference(queue, endpoint.getSize(), endpoint.isMultipleConsumers());
                ref.addReference(endpoint);
                getQueues().put(key, ref);
            }

            return ref;
        } finally {
            lock.unlock();
        }
    }

    public Map<String, QueueReference> getQueues() {
        return queues;
    }

    public QueueReference getQueueReference(String key) {
        return queues.get(key);
    }

    @Override
    @SuppressWarnings("unchecked")
    protected Endpoint createEndpoint(String uri, String remaining, Map<String, Object> parameters) throws Exception {
        // Check before consuming the parameter whether the user explicitly set concurrentConsumers in the URI
        boolean concurrentConsumersExplicit = parameters.containsKey("concurrentConsumers");
        int consumers = getAndRemoveOrResolveReferenceParameter(parameters, "concurrentConsumers", Integer.class,
                concurrentConsumers);
        boolean limitConcurrentConsumers
                = getAndRemoveOrResolveReferenceParameter(parameters, "limitConcurrentConsumers", Boolean.class, true);
        if (limitConcurrentConsumers && consumers > maxConcurrentConsumers) {
            throw new IllegalArgumentException(
                    "The limitConcurrentConsumers flag in set to true. ConcurrentConsumers cannot be set at a value greater than "
                                               + maxConcurrentConsumers + " was " + consumers);
        }

        // Resolve queue reference
        BlockingQueue<Exchange> queue = resolveAndRemoveReferenceParameter(parameters, "queue", BlockingQueue.class);
        SedaEndpoint answer;
        // Resolve queue factory when no queue specified
        if (queue == null) {
            BlockingQueueFactory<Exchange> queueFactory
                    = resolveAndRemoveReferenceParameter(parameters, "queueFactory", BlockingQueueFactory.class);
            // defer creating queue till endpoint is started, so we pass the queue factory
            answer = createEndpoint(uri, this, queueFactory, consumers);
        } else {
            answer = createEndpoint(uri, this, queue, consumers);
        }
        answer.setName(remaining);

        // if blockWhenFull is set on endpoint, defaultBlockWhenFull is ignored.
        boolean blockWhenFull = getAndRemoveParameter(parameters, "blockWhenFull", Boolean.class, defaultBlockWhenFull);
        // if discardWhenFull is set on endpoint, defaultBlockWhenFull is ignored.
        boolean discardWhenFull = getAndRemoveParameter(parameters, "discardWhenFull", Boolean.class, defaultDiscardWhenFull);
        // if offerTimeout is set on endpoint, defaultOfferTimeout is ignored.
        long offerTimeout = getAndRemoveParameter(parameters, "offerTimeout", long.class, defaultOfferTimeout);
        // if offerTimeout is set on endpoint, defaultOfferTimeout is ignored.
        int pollTimeout = getAndRemoveParameter(parameters, "pollTimeout", int.class, defaultPollTimeout);

        // using custom size?
        Integer size = getAndRemoveParameter(parameters, "size", Integer.class);
        if (size != null) {
            answer.setSize(size);
            // this queue has a custom size remember this while setting up routes
            if (!getCamelContext().isStarted()) {
                String key = getQueueKey(uri);
                customSize.put(key, size);
            }
        }

        answer.setOfferTimeout(offerTimeout);
        answer.setBlockWhenFull(blockWhenFull);
        answer.setDiscardWhenFull(discardWhenFull);
        // Use the user-facing setter (which sets concurrentConsumersSet=true) only when the user explicitly
        // provided the value in the URI; otherwise use the internal default-setter so that the vthread
        // doInit() logic can still apply the right default.
        if (concurrentConsumersExplicit) {
            answer.setConcurrentConsumers(consumers);
        } else {
            answer.setConcurrentConsumersDefault(consumers);
        }
        answer.setLimitConcurrentConsumers(limitConcurrentConsumers);
        answer.setPollTimeout(pollTimeout);
        setProperties(answer, parameters);
        return answer;
    }

    protected SedaEndpoint createEndpoint(
            String endpointUri, Component component, BlockingQueueFactory<Exchange> queueFactory, int concurrentConsumers) {
        return new SedaEndpoint(endpointUri, component, queueFactory, concurrentConsumers);
    }

    protected SedaEndpoint createEndpoint(
            String endpointUri, Component component, BlockingQueue<Exchange> queue, int concurrentConsumers) {
        return new SedaEndpoint(endpointUri, component, queue, concurrentConsumers);
    }

    public String getQueueKey(String uri) {
        return StringHelper.before(uri, "?", uri);
    }

    @Override
    protected void doStop() throws Exception {
        getQueues().clear();
        customSize.clear();
        super.doStop();
    }

    /**
     * On shutting down the endpoint
     *
     * @param endpoint the endpoint
     */
    void onShutdownEndpoint(SedaEndpoint endpoint) {
        lock.lock();
        try {
            // we need to remove the endpoint from the reference counter
            String key = getQueueKey(endpoint.getEndpointUri());
            QueueReference ref = getQueues().get(key);
            if (ref != null && endpoint.getConsumers().isEmpty() && endpoint.getProducers().isEmpty()) {
                // only remove the endpoint when both consumers and producers are removed
                ref.removeReference(endpoint);
                if (ref.getCount() <= 0 && !ref.hasConsumers() && !ref.hasProducers()
                        && ref.getQueue().isEmpty()) {
                    // reference no longer needed so remove from queues; keep it when the queue
                    // still holds messages so a consumer that starts later can drain them
                    getQueues().remove(key);
                }
            }
        } finally {
            lock.unlock();
        }
    }

}
