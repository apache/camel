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
package org.apache.camel.component.direct;

import java.util.HashMap;
import java.util.Map;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.locks.Condition;
import java.util.concurrent.locks.Lock;
import java.util.concurrent.locks.ReentrantLock;

import org.apache.camel.Endpoint;
import org.apache.camel.RouteStoppingException;
import org.apache.camel.spi.Metadata;
import org.apache.camel.spi.annotations.Component;
import org.apache.camel.support.DefaultComponent;
import org.apache.camel.support.service.ServiceHelper;
import org.apache.camel.util.StopWatch;

/**
 * The <a href="http://camel.apache.org/direct.html">Direct Component</a> manages {@link DirectEndpoint} and holds the
 * list of named direct endpoints.
 */
@Component("direct")
public class DirectComponent extends DefaultComponent {

    // the longest a producer waits for a consumer before checking again whether the CamelContext is forced to stop
    private static final long SHUTDOWN_CHECK_INTERVAL_MILLIS = 1000;

    // active consumers
    private final Lock consumersLock = new ReentrantLock();
    private final Condition consumersCondition = consumersLock.newCondition();
    private final Map<String, DirectConsumer> consumers = new HashMap<>();
    // counter that is used for producers to keep track if any consumer was added/removed since they last checked
    // this is used for optimization to avoid each producer to get consumer for each message processed
    // (locking via synchronized, and then lookup in the map as the cost)
    // consumers and producers are only added/removed during startup/shutdown or if routes is manually controlled
    private volatile int stateCounter;

    @Metadata(label = "producer", defaultValue = "true",
              description = "The default of the block option of the endpoints: whether the producer waits, for up to the time set by timeout, when no consumer is active on the endpoint, because no route"
                            + " consumes from it, or its route is not started yet, or is suspended or stopped. The producer"
                            + " waits on the caller thread, and calls the route as soon as it starts or resumes. When disabled,"
                            + " the producer does not wait, and failIfNoConsumers decides what happens.")
    private boolean block = true;
    @Metadata(label = "producer", defaultValue = "30000",
              description = "The default of the timeout option of the endpoints: the time in milliseconds that the producer waits for an active consumer when block is enabled. When it expires"
                            + " and there is still no consumer, failIfNoConsumers decides whether the exchange fails or the"
                            + " message is dropped. Zero or a negative value means that the producer does not wait.")
    private long timeout = 30000L;

    public DirectComponent() {
    }

    @Override
    protected Endpoint createEndpoint(String uri, String remaining, Map<String, Object> parameters) throws Exception {
        DirectEndpoint endpoint = new DirectEndpoint(uri, this);
        endpoint.setBlock(block);
        endpoint.setTimeout(timeout);
        setProperties(endpoint, parameters);
        return endpoint;
    }

    @Override
    protected void doStop() throws Exception {
        // the producers waiting for a consumer stop waiting, as the component is no longer running
        wakeUpWaitingProducers();
        super.doStop();
    }

    @Override
    protected void doShutdown() throws Exception {
        ServiceHelper.stopAndShutdownService(consumers);
        consumers.clear();
        super.doShutdown();
    }

    public boolean isBlock() {
        return block;
    }

    /**
     * The default of the block option of the endpoints: whether the producer waits, for up to the time set by timeout,
     * when no consumer is active on the endpoint, because no route consumes from it, or its route is not started yet,
     * or is suspended or stopped. The producer waits on the caller thread, and calls the route as soon as it starts or
     * resumes. When disabled, the producer does not wait, and failIfNoConsumers decides what happens.
     */
    public void setBlock(boolean block) {
        this.block = block;
    }

    public long getTimeout() {
        return timeout;
    }

    /**
     * The default of the timeout option of the endpoints: the time in milliseconds that the producer waits for an
     * active consumer when block is enabled. When it expires and there is still no consumer, failIfNoConsumers decides
     * whether the exchange fails or the message is dropped. Zero or a negative value means that the producer does not
     * wait.
     */
    public void setTimeout(long timeout) {
        this.timeout = timeout;
    }

    int getStateCounter() {
        return stateCounter;
    }

    public void addConsumer(String key, DirectConsumer consumer) {
        consumersLock.lock();
        try {
            if (consumers.putIfAbsent(key, consumer) != null) {
                throw new IllegalArgumentException(
                        "Cannot add a 2nd consumer to the same endpoint: " + key
                                                   + ". DirectEndpoint only allows one consumer.");
            }
            // state changed so inc counter
            stateCounter++;
            consumersCondition.signalAll();
        } finally {
            consumersLock.unlock();
        }
    }

    public void removeConsumer(String key, DirectConsumer consumer) {
        consumersLock.lock();
        try {
            consumers.remove(key, consumer);
            // state changed so inc counter
            stateCounter++;
            consumersCondition.signalAll();
        } finally {
            consumersLock.unlock();
        }
    }

    /**
     * Signals the producers waiting for a consumer, so they check at once whether they may keep waiting, instead of at
     * the end of their current condition wait.
     */
    void wakeUpWaitingProducers() {
        consumersLock.lock();
        try {
            consumersCondition.signalAll();
        } finally {
            consumersLock.unlock();
        }
    }

    /**
     * Gets the consumer of the endpoint, waiting for it up to the timeout when block is enabled and the timeout is
     * positive. The wait is made of condition waits of at most one second, after each of which the producer checks
     * whether the CamelContext is forced to shut down, as a forced shutdown may be blocked before it signals the
     * waiting producers.
     *
     * @throws RouteStoppingException when the producer would wait, or was waiting, for the consumer while the
     *                                CamelContext is forced to shut down or this component is no longer running
     */
    protected DirectConsumer getConsumer(String key, boolean block, long timeout) throws InterruptedException {
        consumersLock.lock();
        try {
            DirectConsumer answer = consumers.get(key);
            if (answer == null && block && timeout > 0) {
                StopWatch watch = new StopWatch();
                for (;;) {
                    answer = consumers.get(key);
                    if (answer != null) {
                        break;
                    }
                    // a shutdown that cuts the wait short wins over the timeout passing at the same time
                    if (isWaitNotAllowed()) {
                        throw new RouteStoppingException(
                                "No consumers available on endpoint: " + key
                                                         + " (consumer wait cancelled, as the CamelContext or the component is shutting down)");
                    }
                    long rem = timeout - watch.taken();
                    if (rem <= 0) {
                        break;
                    }
                    consumersCondition.await(Math.min(rem, SHUTDOWN_CHECK_INTERVAL_MILLIS), TimeUnit.MILLISECONDS);
                }
            }
            return answer;
        } finally {
            consumersLock.unlock();
        }
    }

    /**
     * Whether a producer must not wait for a consumer, as no consumer is expected any more: the CamelContext is forced
     * to shut down, or this component is stopping or stopped.
     */
    private boolean isWaitNotAllowed() {
        return getCamelContext().getShutdownStrategy().isForceShutdown() || isStoppedAfterStart();
    }

    private boolean isStoppedAfterStart() {
        // stopping, stopped, shutting down, shut down or failed (not yet started is not stopped: a producer may wait
        // for a consumer whose route is not started yet)
        return status >= STOPPING;
    }

}
