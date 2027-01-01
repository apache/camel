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
package org.apache.camel.processor;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.locks.Condition;
import java.util.concurrent.locks.Lock;
import java.util.concurrent.locks.ReentrantLock;

import org.apache.camel.AsyncCallback;
import org.apache.camel.CamelContext;
import org.apache.camel.CamelExchangeException;
import org.apache.camel.Exchange;
import org.apache.camel.Expression;
import org.apache.camel.Navigate;
import org.apache.camel.Processor;
import org.apache.camel.Traceable;
import org.apache.camel.processor.resequencer.ResequencerEngine;
import org.apache.camel.processor.resequencer.SequenceElementComparator;
import org.apache.camel.processor.resequencer.SequenceSender;
import org.apache.camel.spi.ExceptionHandler;
import org.apache.camel.spi.IdAware;
import org.apache.camel.spi.RouteIdAware;
import org.apache.camel.spi.ShutdownPrepared;
import org.apache.camel.spi.StepIdAware;
import org.apache.camel.support.ExchangeHelper;
import org.apache.camel.support.LoggingExceptionHandler;
import org.apache.camel.support.service.ServiceHelper;
import org.apache.camel.util.ObjectHelper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * A resequencer that re-orders a (continuous) stream of {@link Exchange}s. The algorithm implemented by
 * {@link ResequencerEngine} is based on the detection of gaps in a message stream rather than on a fixed batch size.
 * Gap detection in combination with timeouts removes the constraint of having to know the number of messages of a
 * sequence (i.e. the batch size) in advance.
 * <p>
 * Messages must contain a unique sequence number for which a predecessor and a successor is known. For example a
 * message with the sequence number 3 has a predecessor message with the sequence number 2 and a successor message with
 * the sequence number 4. The message sequence 2,3,5 has a gap because the successor of 3 is missing. The resequencer
 * therefore has to retain message 5 until message 4 arrives (or a timeout occurs).
 * <p>
 * Instances of this class poll for {@link Exchange}s from a given <code>endpoint</code>. Resequencing work and the
 * delivery of messages to the next <code>processor</code> is done within the single polling thread.
 *
 * @see ResequencerEngine
 */
public class StreamResequencer extends BaseProcessorSupport
        implements SequenceSender<Exchange>, Navigate<Processor>, Traceable, IdAware, RouteIdAware, StepIdAware,
        ShutdownPrepared {

    private static final Logger LOG = LoggerFactory.getLogger(StreamResequencer.class);

    private String id;
    private String routeId;
    private String stepId;
    private final CamelContext camelContext;
    private final ExceptionHandler exceptionHandler;
    private final ResequencerEngine<Exchange> engine;
    private final Processor processor;
    private final Expression expression;
    private Delivery delivery;
    private int capacity;
    private boolean ignoreInvalidExchanges;
    private volatile boolean forcedShutdown;
    private long deliveryAttemptInterval = 1000L;

    /**
     * Creates a new {@link StreamResequencer} instance.
     *
     * @param processor  next processor that processes re-ordered exchanges.
     * @param comparator a sequence element comparator for exchanges.
     */
    public StreamResequencer(CamelContext camelContext, Processor processor, SequenceElementComparator<Exchange> comparator,
                             Expression expression) {
        ObjectHelper.notNull(camelContext, "CamelContext");
        this.camelContext = camelContext;
        this.engine = new ResequencerEngine<>(comparator);
        this.engine.setSequenceSender(this);
        this.processor = processor;
        this.expression = expression;
        this.exceptionHandler = new LoggingExceptionHandler(camelContext, getClass());
    }

    public Expression getExpression() {
        return expression;
    }

    /**
     * Returns this resequencer's exception handler.
     */
    public ExceptionHandler getExceptionHandler() {
        return exceptionHandler;
    }

    /**
     * Returns the next processor.
     */
    public Processor getProcessor() {
        return processor;
    }

    /**
     * Returns this resequencer's capacity. The capacity is the maximum number of exchanges that can be managed by this
     * resequencer at a given point in time. If the capacity if reached, polling from the endpoint will be skipped for
     * <code>timeout</code> milliseconds giving exchanges the possibility to time out and to be delivered after the
     * waiting period.
     *
     * @return this resequencer's capacity.
     */
    public int getCapacity() {
        return capacity;
    }

    /**
     * Returns this resequencer's timeout. This sets the resequencer engine's timeout via
     * {@link ResequencerEngine#setTimeout(long)}. This value is also used to define the polling timeout from the
     * endpoint.
     *
     * @return this resequencer's timeout. (Processor)
     * @see    ResequencerEngine#setTimeout(long)
     */
    public long getTimeout() {
        return engine.getTimeout();
    }

    public void setCapacity(int capacity) {
        this.capacity = capacity;
    }

    public void setTimeout(long timeout) {
        engine.setTimeout(timeout);
    }

    public void setDeliveryAttemptInterval(long deliveryAttemptInterval) {
        this.deliveryAttemptInterval = deliveryAttemptInterval;
    }

    public boolean isIgnoreInvalidExchanges() {
        return ignoreInvalidExchanges;
    }

    public void setRejectOld(Boolean rejectOld) {
        engine.setRejectOld(rejectOld);
    }

    public boolean isRejectOld() {
        return engine.getRejectOld() != null && engine.getRejectOld();
    }

    /**
     * Sets whether to ignore invalid exchanges which cannot be used by this stream resequencer.
     * <p>
     * Default is <code>false</code>, by which a {@link CamelExchangeException} is thrown if the {@link Exchange} is
     * invalid.
     */
    public void setIgnoreInvalidExchanges(boolean ignoreInvalidExchanges) {
        this.ignoreInvalidExchanges = ignoreInvalidExchanges;
    }

    @Override
    public String toString() {
        return id;
    }

    @Override
    public String getTraceLabel() {
        return "streamResequence";
    }

    @Override
    public String getId() {
        return id;
    }

    @Override
    public void setId(String id) {
        this.id = id;
    }

    @Override
    public String getRouteId() {
        return routeId;
    }

    @Override
    public void setRouteId(String routeId) {
        this.routeId = routeId;
    }

    @Override
    public String getStepId() {
        return stepId;
    }

    @Override
    public void setStepId(String stepId) {
        this.stepId = stepId;
    }

    @Override
    protected void doBuild() throws Exception {
        ServiceHelper.buildService(processor);
    }

    @Override
    protected void doInit() throws Exception {
        ServiceHelper.initService(processor);
    }

    @Override
    protected void doStart() throws Exception {
        ServiceHelper.startService(processor);
        forcedShutdown = false;
        delivery = new Delivery();
        engine.start();
        delivery.start();
    }

    @Override
    protected void doStop() throws Exception {
        // let's stop everything in the reverse order
        // this also releases the callers waiting for capacity
        engine.stop();
        // end the worker thread, so that a quick restart does not leave it running next to the new one
        if (delivery != null) {
            delivery.cancel();
        }
        ServiceHelper.stopService(processor);
    }

    @Override
    protected void doShutdown() throws Exception {
        int size = engine.size();
        if (size > 0) {
            LOG.warn("Route: {} is shutdown, and {} messages that were waiting in resequencer: {} are lost", routeId, size,
                    id);
        }
        super.doShutdown();
    }

    @Override
    public void prepareShutdown(boolean suspendOnly, boolean forced) {
        if (suspendOnly) {
            return;
        }
        if (forced) {
            // the shutdown is in a hurry, so do not send more messages
            forcedShutdown = true;
            return;
        }
        // when only the route is stopped, the messages are kept for the next start
        if (camelContext.getStatus().isStopping() && isRunAllowed()) {
            sendWaitingExchanges();
        }
    }

    /**
     * Sends the waiting exchanges in order, without the ones that are missing. They are only in memory, and the callers
     * were already told that they succeeded.
     */
    private void sendWaitingExchanges() {
        int size = engine.size();
        if (size > 0) {
            LOG.info("Route: {} sending {} waiting messages from resequencer: {} before shutdown", routeId, size, id);
        }
        boolean more = true;
        while (more && !Thread.currentThread().isInterrupted()) {
            if (forcedShutdown || camelContext.getShutdownStrategy().isTimeoutOccurred()) {
                break;
            }
            try {
                more = engine.deliverNow();
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            } catch (Exception e) {
                // the exchange is no longer in the engine, so go on with the next one
                getExceptionHandler().handleException(e);
            }
        }
    }

    /**
     * Sends the <code>exchange</code> to the next <code>processor</code>.
     *
     * @param exchange exchange to send.
     */
    @Override
    public void sendElement(Exchange exchange) throws Exception {
        processor.process(exchange);
    }

    @Override
    public boolean process(Exchange exchange, AsyncCallback callback) {
        try {
            engine.waitUntil(s -> s.size() < capacity);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            // we were interrupted so break out
            exchange.setException(e);
            callback.done(true);
            return true;
        } catch (RejectedExecutionException e) {
            // stopped while waiting for capacity
            exchange.setException(e);
            callback.done(true);
            return true;
        }

        try {
            // need to make defensive copy that are put on the sequencer queue
            Exchange copy = ExchangeHelper.createCorrelatedCopy(exchange, true);
            engine.insert(copy);
            delivery.request();
        } catch (RejectedExecutionException e) {
            // stopped after the wait for capacity: the exchange is not queued, so it must fail even when invalid
            // exchanges are ignored
            exchange.setException(e);
        } catch (Exception e) {
            if (isIgnoreInvalidExchanges()) {
                LOG.debug("Invalid Exchange. This Exchange will be ignored: {}", exchange);
            } else {
                exchange.setException(
                        new CamelExchangeException("Error processing Exchange in StreamResequencer", exchange, e));
            }
        }

        callback.done(true);
        return true;
    }

    @Override
    public boolean hasNext() {
        return processor != null;
    }

    @Override
    public List<Processor> next() {
        if (!hasNext()) {
            return null;
        }
        List<Processor> answer = new ArrayList<>(1);
        answer.add(processor);
        return answer;
    }

    class Delivery extends Thread {

        private final Lock deliveryRequestLock = new ReentrantLock();
        private final Condition deliveryRequestCondition = deliveryRequestLock.newCondition();
        private volatile boolean cancelled;

        Delivery() {
            super(camelContext.getExecutorServiceManager().resolveThreadName("Resequencer Delivery"));
        }

        @Override
        public void run() {
            while (isRunAllowed() && !cancelled) {
                try {
                    deliveryRequestLock.lock();
                    try {
                        deliveryRequestCondition.await(deliveryAttemptInterval, TimeUnit.MILLISECONDS);
                    } finally {
                        deliveryRequestLock.unlock();
                    }
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                    break;
                }
                if (cancelled) {
                    break;
                }
                try {
                    engine.deliver();
                } catch (Exception t) {
                    // a fail-safe to handle all exceptions being thrown
                    getExceptionHandler().handleException(t);
                }
            }
        }

        public void cancel() {
            // a flag rather than an interrupt, as this thread may be delivering an exchange right now
            cancelled = true;
            request();
        }

        public void request() {
            deliveryRequestLock.lock();
            try {
                deliveryRequestCondition.signal();
            } finally {
                deliveryRequestLock.unlock();
            }
        }

    }

}
