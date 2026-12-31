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
import java.util.Collection;
import java.util.Comparator;
import java.util.Iterator;
import java.util.LinkedList;
import java.util.List;
import java.util.Queue;
import java.util.Set;
import java.util.TreeSet;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.locks.Condition;
import java.util.concurrent.locks.Lock;
import java.util.concurrent.locks.ReentrantLock;

import org.apache.camel.AsyncCallback;
import org.apache.camel.AsyncProcessor;
import org.apache.camel.CamelContext;
import org.apache.camel.CamelExchangeException;
import org.apache.camel.Exchange;
import org.apache.camel.ExchangePropertyKey;
import org.apache.camel.Expression;
import org.apache.camel.Navigate;
import org.apache.camel.Predicate;
import org.apache.camel.Processor;
import org.apache.camel.RouteStoppingException;
import org.apache.camel.Traceable;
import org.apache.camel.spi.ExceptionHandler;
import org.apache.camel.spi.IdAware;
import org.apache.camel.spi.RouteIdAware;
import org.apache.camel.spi.ShutdownPrepared;
import org.apache.camel.spi.StepIdAware;
import org.apache.camel.support.AsyncProcessorConverterHelper;
import org.apache.camel.support.ExchangeHelper;
import org.apache.camel.support.ExpressionComparator;
import org.apache.camel.support.LoggingExceptionHandler;
import org.apache.camel.support.service.ServiceHelper;
import org.apache.camel.util.ObjectHelper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * An implementation of the <a href="http://camel.apache.org/resequencer.html">Resequencer</a> which can reorder
 * messages within a batch.
 */
public class Resequencer extends BaseProcessorSupport
        implements Navigate<Processor>, IdAware, RouteIdAware, StepIdAware, Traceable, ShutdownPrepared {

    public static final long DEFAULT_BATCH_TIMEOUT = 1000L;
    public static final int DEFAULT_BATCH_SIZE = 100;

    private static final Logger LOG = LoggerFactory.getLogger(Resequencer.class);
    private static final long PREVIOUS_SENDER_WARN_TIMEOUT = 10000;

    private String id;
    private String routeId;
    private String stepId;
    private long batchTimeout = DEFAULT_BATCH_TIMEOUT;
    private int batchSize = DEFAULT_BATCH_SIZE;
    private int outBatchSize;
    private boolean groupExchanges;
    private boolean batchConsumer;
    private boolean ignoreInvalidExchanges;
    private boolean reverse;
    private boolean allowDuplicates;
    private Predicate completionPredicate;
    private final Expression expression;

    private final CamelContext camelContext;
    private final AsyncProcessor processor;
    private final Collection<Exchange> collection;
    private ExceptionHandler exceptionHandler;
    private BatchSender sender;
    // the sender of the last start, which may still be delivering an exchange when the route is started again
    private BatchSender stoppedSender;
    // the exchanges waiting for the current batch to complete; like the collection, they are kept when the route is
    // stopped, so the sender of the next start delivers them (the callers were already told that they succeeded)
    private final Queue<Exchange> queue = new LinkedList<>();
    private final Lock queueLock = new ReentrantLock();
    private final Condition exchangeEnqueuedCondition = queueLock.newCondition();
    private final AtomicBoolean exchangeEnqueued = new AtomicBoolean();
    private final Queue<String> completionPredicateMatched = new ConcurrentLinkedQueue<>();
    // signalled when the sender has sent the waiting exchanges before a shutdown (all guarded by the queueLock)
    private final Condition sentCondition = queueLock.newCondition();
    private int inProgress;
    private volatile boolean forcedShutdown;

    public Resequencer(CamelContext camelContext, Processor processor, Expression expression) {
        this(camelContext, processor, createSet(expression, false, false), expression);
    }

    public Resequencer(CamelContext camelContext, Processor processor, Expression expression,
                       boolean allowDuplicates, boolean reverse) {
        this(camelContext, processor, createSet(expression, allowDuplicates, reverse), expression);
    }

    public Resequencer(CamelContext camelContext, Processor processor, Set<Exchange> collection, Expression expression) {
        ObjectHelper.notNull(camelContext, "camelContext");
        ObjectHelper.notNull(processor, "processor");
        ObjectHelper.notNull(collection, "collection");
        ObjectHelper.notNull(expression, "expression");

        // wrap processor in UnitOfWork so what we send out of the batch runs in a UoW
        this.camelContext = camelContext;
        this.processor = AsyncProcessorConverterHelper.convert(processor);
        this.collection = collection;
        this.expression = expression;
        this.exceptionHandler = new LoggingExceptionHandler(camelContext, getClass());
    }

    @Override
    public String toString() {
        return id;
    }

    @Override
    public String getTraceLabel() {
        return "resequencer";
    }

    // Properties
    // -------------------------------------------------------------------------

    public Expression getExpression() {
        return expression;
    }

    public ExceptionHandler getExceptionHandler() {
        return exceptionHandler;
    }

    public void setExceptionHandler(ExceptionHandler exceptionHandler) {
        this.exceptionHandler = exceptionHandler;
    }

    public int getBatchSize() {
        return batchSize;
    }

    /**
     * Sets the <b>in</b> batch size. This is the number of incoming exchanges that this batch processor will process
     * before its completed. The default value is {@link #DEFAULT_BATCH_SIZE}.
     *
     * @param batchSize the size
     */
    public void setBatchSize(int batchSize) {
        // setting batch size to 0 or negative is like disabling it, so we set it as the max value
        // as the code logic is dependent on a batch size having 1..n value
        if (batchSize <= 0) {
            LOG.debug("Disabling batch size, will only be triggered by timeout");
            this.batchSize = Integer.MAX_VALUE;
        } else {
            this.batchSize = batchSize;
        }
    }

    public int getOutBatchSize() {
        return outBatchSize;
    }

    /**
     * Sets the <b>out</b> batch size. If the batch processor holds more exchanges than this out size then the
     * completion is triggered. Can for instance be used to ensure that this batch is completed when a certain number of
     * exchanges has been collected. By default this feature is <b>not</b> enabled.
     *
     * @param outBatchSize the size
     */
    public void setOutBatchSize(int outBatchSize) {
        this.outBatchSize = outBatchSize;
    }

    public long getBatchTimeout() {
        return batchTimeout;
    }

    public void setBatchTimeout(long batchTimeout) {
        this.batchTimeout = batchTimeout;
    }

    public boolean isGroupExchanges() {
        return groupExchanges;
    }

    public void setGroupExchanges(boolean groupExchanges) {
        this.groupExchanges = groupExchanges;
    }

    public boolean isBatchConsumer() {
        return batchConsumer;
    }

    public void setBatchConsumer(boolean batchConsumer) {
        this.batchConsumer = batchConsumer;
    }

    public boolean isIgnoreInvalidExchanges() {
        return ignoreInvalidExchanges;
    }

    public void setIgnoreInvalidExchanges(boolean ignoreInvalidExchanges) {
        this.ignoreInvalidExchanges = ignoreInvalidExchanges;
    }

    public boolean isReverse() {
        return reverse;
    }

    public void setReverse(boolean reverse) {
        this.reverse = reverse;
    }

    public boolean isAllowDuplicates() {
        return allowDuplicates;
    }

    public void setAllowDuplicates(boolean allowDuplicates) {
        this.allowDuplicates = allowDuplicates;
    }

    public Predicate getCompletionPredicate() {
        return completionPredicate;
    }

    public void setCompletionPredicate(Predicate completionPredicate) {
        this.completionPredicate = completionPredicate;
    }

    public Processor getProcessor() {
        return processor;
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

    @Override
    public boolean hasNext() {
        return processor != null;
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

    // Implementation methods
    //-------------------------------------------------------------------------

    protected static Set<Exchange> createSet(Expression expression, boolean allowDuplicates, boolean reverse) {
        return createSet(new ExpressionComparator(expression), allowDuplicates, reverse);
    }

    protected static Set<Exchange> createSet(
            final Comparator<? super Exchange> comparator, boolean allowDuplicates, boolean reverse) {
        Comparator<? super Exchange> answer = comparator;

        if (reverse) {
            answer = comparator.reversed();
        }

        // if we allow duplicates then we need to cater for that in the comparator
        if (allowDuplicates) {
            // they are equal but we should allow duplicates so say that o2 is higher
            // so it will come next
            answer = answer.thenComparing((o1, o2) -> 1);
        }

        return new TreeSet<>(answer);
    }

    /**
     * A strategy method to decide if the "in" batch is completed. That is, whether the resulting exchanges in the in
     * queue should be drained to the "out" collection.
     */
    private boolean isInBatchCompleted(int num) {
        return num >= batchSize;
    }

    /**
     * A strategy method to decide if the "out" batch is completed. That is, whether the resulting exchange in the out
     * collection should be sent.
     */
    private boolean isOutBatchCompleted() {
        if (outBatchSize == 0) {
            // out batch is disabled, so go ahead and send.
            return true;
        }
        return !collection.isEmpty() && collection.size() >= outBatchSize;
    }

    /**
     * Strategy Method to process an exchange in the batch. This method allows derived classes to perform custom
     * processing before or after an individual exchange is processed
     */
    protected void processExchange(Exchange exchange) {
        queueLock.lock();
        try {
            inProgress++;
        } finally {
            queueLock.unlock();
        }
        boolean processed = false;
        try {
            processor.process(exchange, sync -> {
                try {
                    postProcess(exchange);
                } finally {
                    processDone();
                }
            });
            processed = true;
        } finally {
            if (!processed) {
                processDone();
            }
        }
    }

    private void processDone() {
        queueLock.lock();
        try {
            inProgress--;
            sentCondition.signalAll();
        } finally {
            queueLock.unlock();
        }
    }

    protected void postProcess(Exchange exchange) {
        if (exchange.getException() != null) {
            getExceptionHandler().handleException("Error processing aggregated exchange: " + exchange, exchange,
                    exchange.getException());
        }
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
        sender = new BatchSender(stoppedSender);
        stoppedSender = null;
        sender.start();
    }

    @Override
    protected void doStop() throws Exception {
        if (sender != null) {
            stoppedSender = sender;
            try {
                sender.cancel();
            } catch (Exception e) {
                // ignore
            }
            sender = null;
        }
        ServiceHelper.stopService(processor);
    }

    @Override
    protected void doShutdown() throws Exception {
        int size = waitingSize();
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
        BatchSender current = sender;
        // when only the route is stopped, the messages are kept for the next start
        if (current != null && camelContext.getStatus().isStopping() && isRunAllowed()) {
            int size = waitingSize();
            if (size > 0) {
                LOG.info("Route: {} sending {} waiting messages from resequencer: {} before shutdown", routeId, size, id);
            }
            current.sendWaiting();
        }
    }

    private int waitingSize() {
        queueLock.lock();
        try {
            return queue.size() + collection.size();
        } finally {
            queueLock.unlock();
        }
    }

    /**
     * Enqueues an exchange for later batch processing.
     */
    @Override
    public boolean process(Exchange exchange, AsyncCallback callback) {
        try {
            // if batch consumer is enabled then we need to adjust the batch size
            // with the size from the batch consumer
            if (isBatchConsumer()) {
                int size = exchange.getProperty(ExchangePropertyKey.BATCH_SIZE, Integer.class);
                if (batchSize != size) {
                    batchSize = size;
                    LOG.trace("Using batch consumer completion, so setting batch size to: {}", batchSize);
                }
            }

            // validate that the exchange can be used
            if (!isRunAllowed()) {
                // no sender would deliver the exchange unless the route is started again
                throw new RouteStoppingException("Resequencer is stopped: " + this);
            }
            CamelExchangeException invalid = checkValid(exchange);
            if (invalid == null) {
                // exchange is valid so enqueue the exchange
                enqueueExchange(exchange);
            } else if (isIgnoreInvalidExchanges()) {
                LOG.debug("Invalid Exchange. This Exchange will be ignored: {}", exchange, invalid);
            } else {
                throw invalid;
            }
        } catch (Exception e) {
            exchange.setException(e);
        }
        callback.done(true);
        return true;
    }

    /**
     * Checks that the given exchange can be used: the expression must give a value.
     *
     * @param  exchange the given exchange
     * @return          <code>null</code> if valid, otherwise the exception that says why it is not valid
     */
    private CamelExchangeException checkValid(Exchange exchange) {
        Object result;
        Exception failure;
        try {
            result = expression.evaluate(exchange, Object.class);
            // an expression may set its error on the exchange instead of throwing it
            failure = result == null ? exchange.getException() : null;
        } catch (Exception e) {
            result = null;
            failure = e;
        }
        if (result != null) {
            return null;
        }
        if (failure != null) {
            return new CamelExchangeException(
                    "Exchange is not valid to be used by the BatchProcessor: the expression " + expression + " failed: "
                                              + failure.getMessage(),
                    exchange, failure);
        }
        return new CamelExchangeException(
                "Exchange is not valid to be used by the BatchProcessor: the expression " + expression + " returned null",
                exchange);
    }

    /**
     * Queues a copy of the exchange for the current batch. The queue is shared by the senders of all starts.
     */
    private void enqueueExchange(Exchange exchange) {
        LOG.debug("Received exchange to be batched: {}", exchange);
        queueLock.lock();
        try {
            // pre test whether the completion predicate matched
            if (completionPredicate != null) {
                boolean matches = completionPredicate.matches(exchange);
                if (matches) {
                    LOG.trace("Exchange matched completion predicate: {}", exchange);
                    // add this exchange to the list of exchanges which marks the batch as complete
                    completionPredicateMatched.add(exchange.getExchangeId());
                }
            }
            // need to make defensive copy that are put on the sequencer queue
            Exchange copy = ExchangeHelper.createCorrelatedCopy(exchange, true);
            queue.add(copy);
            exchangeEnqueued.set(true);
            exchangeEnqueuedCondition.signal();
        } finally {
            queueLock.unlock();
        }
    }

    /**
     * Sender thread for queued-up exchanges.
     */
    private class BatchSender extends Thread {

        private volatile boolean cancelled;
        private BatchSender previous;
        // guarded by the queueLock
        private boolean sendWaiting;
        private boolean ended;

        BatchSender(BatchSender previous) {
            super(camelContext.getExecutorServiceManager().resolveThreadName("Batch Sender"));
            this.previous = previous;
        }

        @Override
        public void run() {
            try {
                doRun();
            } finally {
                queueLock.lock();
                try {
                    ended = true;
                    sentCondition.signalAll();
                } finally {
                    queueLock.unlock();
                }
            }
        }

        private void doRun() {
            // the previous sender may still be sending from the shared collection, so wait for it to end
            if (previous != null) {
                awaitPrevious();
            }
            if (cancelled) {
                return;
            }

            // Wait until one of either:
            // * an exchange being queued;
            // * the batch timeout expiring; or
            // * the thread being cancelled.
            //
            // If an exchange is queued then we need to determine whether the
            // batch is complete. If it is complete then we send out the batched
            // exchanges. Otherwise we move back into our wait state.
            //
            // If the batch times out then we send out the batched exchanges
            // collected so far.
            //
            // If we receive an interrupt then all blocking operations are
            // interrupted and our thread terminates.
            //
            // The goal of the following algorithm in terms of synchronisation
            // is to provide fine grained locking i.e. retaining the lock only
            // when required. Special consideration is given to releasing the
            // lock when calling an overloaded method i.e. sendExchanges.
            // Unlocking is important as the process of sending out the exchanges
            // would otherwise block new exchanges from being queued.

            queueLock.lock();
            try {
                do {
                    try {
                        if (!sendWaiting && !exchangeEnqueued.get()) {
                            LOG.trace("Waiting for new exchange to arrive or batchTimeout to occur after {} ms.", batchTimeout);
                            exchangeEnqueuedCondition.await(batchTimeout, TimeUnit.MILLISECONDS);
                        }

                        boolean sendAll = sendWaiting;
                        // if the completion predicate was triggered then there is an exchange id which denotes when to complete
                        String id = null;
                        if (!completionPredicateMatched.isEmpty()) {
                            id = completionPredicateMatched.poll();
                        }

                        if (sendAll) {
                            LOG.trace("Collecting all exchanges to be aggregated triggered by shutdown");
                            completionPredicateMatched.clear();
                            exchangeEnqueued.set(false);
                            drainQueueTo(collection, Integer.MAX_VALUE, null);
                        } else if (id != null || !exchangeEnqueued.get()) {
                            if (id != null) {
                                LOG.trace("Collecting exchanges to be aggregated triggered by completion predicate");
                            } else {
                                LOG.trace("Collecting exchanges to be aggregated triggered by batch timeout");
                            }
                            drainQueueTo(collection, batchSize, id);
                        } else {
                            exchangeEnqueued.set(false);
                            boolean drained = false;
                            while (isInBatchCompleted(queue.size())) {
                                drained = true;
                                drainQueueTo(collection, batchSize, id);
                            }
                            if (drained) {
                                LOG.trace("Collecting exchanges to be aggregated triggered by new exchanges received");
                            }

                            if (!isOutBatchCompleted()) {
                                continue;
                            }
                        }

                        queueLock.unlock();
                        try {
                            try {
                                sendExchanges(sendAll);
                            } catch (Exception t) {
                                // a fail safe to handle all exceptions being thrown
                                getExceptionHandler().handleException(t);
                            }
                        } finally {
                            queueLock.lock();
                            if (sendAll) {
                                sendWaiting = false;
                                sentCondition.signalAll();
                            }
                        }

                    } catch (InterruptedException e) {
                        Thread.currentThread().interrupt();
                        break;
                    }

                } while (isRunAllowed() && !cancelled);

            } finally {
                queueLock.unlock();
            }
        }

        /**
         * This method should be called with queueLock held
         */
        private void drainQueueTo(Collection<Exchange> collection, int batchSize, String exchangeId) {
            for (int i = 0; i < batchSize; ++i) {
                Exchange e = queue.poll();
                if (e != null) {
                    try {
                        collection.add(e);
                    } catch (Exception t) {
                        e.setException(t);
                    } catch (Throwable t) {
                        getExceptionHandler().handleException("Error adding exchange", e, t);
                    }
                    if (exchangeId != null && exchangeId.equals(e.getExchangeId())) {
                        // this batch is complete so stop draining
                        break;
                    }
                } else {
                    break;
                }
            }
        }

        private void awaitPrevious() {
            boolean interrupted = false;
            boolean logged = false;
            while (previous.isAlive()) {
                try {
                    previous.join(PREVIOUS_SENDER_WARN_TIMEOUT);
                    if (!logged && previous.isAlive()) {
                        logged = true;
                        LOG.warn("Route: {} waiting for previous batch sender: {} to complete sending its batch", routeId,
                                previous.getName());
                    }
                } catch (InterruptedException e) {
                    // keep waiting, as a sender started later waits for this one
                    interrupted = true;
                }
            }
            previous = null;
            if (interrupted) {
                Thread.currentThread().interrupt();
            }
        }

        /**
         * Sends all the waiting exchanges in order, without waiting for the batch to be complete, and returns when they
         * are processed.
         */
        void sendWaiting() {
            queueLock.lock();
            try {
                sendWaiting = true;
                exchangeEnqueuedCondition.signal();
                while (!ended && !forcedShutdown && (sendWaiting || inProgress > 0)) {
                    sentCondition.await();
                }
            } catch (InterruptedException e) {
                // the shutdown timed out
                Thread.currentThread().interrupt();
            } finally {
                queueLock.unlock();
            }
        }

        public void cancel() {
            // also end on a flag, as the processing may clear the interrupt status
            cancelled = true;
            interrupt();
        }

        private void sendExchanges(boolean beforeShutdown) {
            // only this thread changes the collection, and it holds the lock then, as a shutdown reads the size
            Iterator<Exchange> iter = collection.iterator();
            while (iter.hasNext()) {
                if (forcedShutdown || beforeShutdown && cancelled) {
                    // the shutdown timed out, so the steps after the resequencer are stopped
                    break;
                }
                Exchange exchange = iter.next();
                queueLock.lock();
                try {
                    iter.remove();
                } finally {
                    queueLock.unlock();
                }
                LOG.debug("Sending aggregated exchange: {}", exchange);
                processExchange(exchange);
            }
        }
    }

}
