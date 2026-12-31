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

import java.util.HashSet;
import java.util.List;
import java.util.Queue;
import java.util.Set;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.locks.Lock;
import java.util.concurrent.locks.ReentrantLock;

import org.apache.camel.AsyncCallback;
import org.apache.camel.AsyncProcessor;
import org.apache.camel.Exchange;
import org.apache.camel.ExchangeExtension;
import org.apache.camel.Processor;
import org.apache.camel.ShutdownRunningTask;
import org.apache.camel.Suspendable;
import org.apache.camel.spi.ShutdownAware;
import org.apache.camel.spi.Synchronization;
import org.apache.camel.support.DefaultConsumer;
import org.apache.camel.support.UnitOfWorkHelper;
import org.apache.camel.util.ObjectHelper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * A Consumer for the SEDA component.
 * <p/>
 * In this implementation there is a little <i>slack period</i> when you suspend the consumer, by which the consumer may
 * pickup a newly arrived messages and process it. That period is up till 1 second. A graceful shutdown does not wait
 * for that period: the idle consumer threads end at once.
 */
public class SedaConsumer extends DefaultConsumer implements Runnable, ShutdownAware, Suspendable {

    private static final Logger LOG = LoggerFactory.getLogger(SedaConsumer.class);

    // each start of this consumer submits its own polling tasks, which poll only while their start is the current one
    // and count down the latch of their start when they end: doStop does not wait for the polling threads, so a thread
    // of an earlier start can still be processing an exchange when the consumer is started again
    private final AtomicInteger starts = new AtomicInteger();
    protected volatile CountDownLatch latch;
    // the latches of the earlier starts whose polling threads have not all ended yet
    private final Queue<CountDownLatch> earlierLatches = new ConcurrentLinkedQueue<>();
    // the polling threads that only wait (for a message, or while suspended), which a shutdown can wake up
    private final Set<Thread> waitingThreads = new HashSet<>();
    private final Lock waitingLock = new ReentrantLock();
    private volatile boolean shutdownPending;
    private volatile boolean forceShutdown;
    private ExecutorService executor;
    protected final int pollTimeout;

    public SedaConsumer(SedaEndpoint endpoint, Processor processor) {
        super(endpoint, processor);
        this.pollTimeout = endpoint.getPollTimeout();
    }

    protected int getPollTimeout() {
        return pollTimeout;
    }

    protected boolean isShutdownPending() {
        return shutdownPending;
    }

    protected void setShutdownPending(boolean shutdownPending) {
        this.shutdownPending = shutdownPending;
    }

    @Override
    public SedaEndpoint getEndpoint() {
        return (SedaEndpoint) super.getEndpoint();
    }

    @Override
    public boolean deferShutdown(ShutdownRunningTask shutdownRunningTask) {
        // deny stopping on shutdown as we want seda consumers to run in case some other queues
        // depend on this consumer to run, so it can complete its exchanges
        return true;
    }

    /**
     * Returns the number of pending exchanges the shutdown strategy must wait for before this consumer can be stopped.
     * <p/>
     * Note that this method has side effects and is not only a getter:
     * <ul>
     * <li>if {@code purgeWhenStopping} is enabled, the queue is purged first, so there are no pending exchanges to wait
     * for.</li>
     * <li>if this consumer is suspending or suspended, {@code 0} is returned: a suspended consumer does not poll the
     * queue, so waiting for its pending exchanges would only wait for the shutdown timeout. The pending exchanges are
     * kept on the queue (unless purged as above).</li>
     * </ul>
     * Otherwise the number of exchanges on the queue is returned.
     *
     * @return the number of pending exchanges to wait for
     */
    @Override
    public int getPendingExchangesSize() {
        return getPendingExchangesSize(false);
    }

    @Override
    public int getPendingExchangesSize(boolean suspendOnly) {
        // the route is shutting down, so either we should purge the queue,
        // or return how many exchanges are still on the queue
        // (a suspended route must keep its pending exchanges, so only purge when stopping)
        if (!suspendOnly && getEndpoint().isPurgeWhenStopping()) {
            getEndpoint().purgeQueue();
        }
        if (isSuspending() || isSuspended() || getFatalError() != null) {
            // a suspended consumer, or one that stopped after a fatal error, does not poll the queue, so do not wait for
            // it to complete the pending exchanges (they are kept on the queue, for when the route is started again)
            return 0;
        }
        return getEndpoint().getQueue().size();
    }

    @Override
    public void prepareShutdown(boolean suspendOnly, boolean forced) {
        // if we are suspending then we want to keep the thread running but just not route the exchange
        // this logic is only when we stop or shutdown the consumer
        if (suspendOnly) {
            LOG.debug("Skip preparing to shutdown as consumer is being suspended");
            return;
        }

        // signal we want to shutdown
        shutdownPending = true;
        forceShutdown = forced;

        // the shutdown strategy prepares one consumer at a time, so do not wait for the poll timeout of each of them
        wakeUpWaitingThreads();

        CountDownLatch current = latch;
        if (current != null) {
            LOG.debug("Preparing to shutdown, waiting for {} consumer threads to complete.", current.getCount());

            // wait for all threads to end, using the shutdown strategy timeout: the threads of this start, and the
            // threads of earlier starts still processing the exchange they polled before the consumer was stopped
            try {
                long timeout = getEndpoint().getCamelContext().getShutdownStrategy().getTimeout();
                TimeUnit timeUnit = getEndpoint().getCamelContext().getShutdownStrategy().getTimeUnit();
                long deadline = System.nanoTime() + timeUnit.toNanos(timeout);
                boolean done = current.await(timeout, timeUnit);
                for (CountDownLatch earlier : earlierLatches) {
                    done = done && earlier.await(deadline - System.nanoTime(), TimeUnit.NANOSECONDS);
                }
                if (!done) {
                    long left = current.getCount() + earlierLatches.stream().mapToLong(CountDownLatch::getCount).sum();
                    LOG.warn("Timeout waiting for {} consumer threads to complete during shutdown (waited {} {}).",
                            left, timeout, timeUnit);
                }
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
        }
    }

    @Override
    public boolean isRunAllowed() {
        // if we force shutdown, or the consumer stopped after a fatal error, then do not allow running anymore
        if (forceShutdown || getFatalError() != null) {
            return false;
        }

        if (isSuspending() || isSuspended()) {
            // allow to run even if we are suspended as we want to
            // keep the thread task running
            return true;
        }
        return super.isRunAllowed();
    }

    @Override
    protected boolean isStopOnFatalError() {
        // the consumer pulls work from the queue in a loop: it stops after a VirtualMachineError (CAMEL-27515)
        return true;
    }

    @Override
    public void run() {
        // a thread that runs this consumer directly polls for the current start
        run(starts.get(), latch);
    }

    private void run(int start, CountDownLatch startLatch) {
        try {
            doRun(start);
        } finally {
            if (startLatch != null) {
                startLatch.countDown();
                LOG.debug("Ending this polling consumer thread, there are still {} consumer threads left.",
                        startLatch.getCount());
            }
        }
    }

    /**
     * Whether the given start is the current start of this consumer. A subclass that overrides {@link #doRun(int)}
     * polls only while this returns true (and {@link #isRunAllowed()} is true), so that its threads stop polling once
     * the consumer was stopped and started again.
     *
     * @param  start the start of this consumer that submitted the polling task
     * @return       true if no later start has happened since
     */
    protected boolean isCurrentStart(int start) {
        return start == starts.get();
    }

    /**
     * Polls the queue and processes the exchanges while the given start is the current start of this consumer.
     *
     * @param start the start of this consumer that submitted the polling task
     */
    protected void doRun(int start) {
        BlockingQueue<Exchange> queue = getEndpoint().getQueue();
        // loop while we are allowed, or if we are stopping loop until the queue is empty. A thread of an earlier start
        // (still processing an exchange when the consumer was stopped and started again) stops polling: this start
        // has its own threads, and the earlier stop may have interrupted this thread, so its polls would only fail
        while (queue != null && isCurrentStart(start) && isRunAllowed()) {

            // do not poll during CamelContext is starting, as we should only poll when CamelContext is fully started
            if (getEndpoint().getCamelContext().getStatus().isStarting()) {
                LOG.trace("CamelContext is starting so skip polling");
                try {
                    // sleep at most 1 sec
                    Thread.sleep(Math.min(pollTimeout, 1000));
                } catch (InterruptedException e) {
                    LOG.debug("Sleep interrupted, are we stopping? {}", isStopping() || isStopped());
                    Thread.currentThread().interrupt();
                }
                continue;
            }

            // do not poll if we are suspended or starting again after resuming
            if (isSuspending() || isSuspended() || isStarting()) {
                // a suspended consumer does not poll the task queue, so break out without waiting for the queue to be
                // empty (any pending exchanges are kept on the queue), but a consumer that is starting will poll it,
                // so only break out once the queue is empty
                if (shutdownPending && (isSuspending() || isSuspended() || queue.isEmpty())) {
                    LOG.trace("Consumer is suspended or starting and shutdown is pending, so this consumer thread is"
                              + " breaking out.");
                    break;
                } else {
                    LOG.trace("Consumer is suspended so skip polling");
                    try {
                        sleepWhileSuspended();
                    } catch (InterruptedException e) {
                        LOG.debug("Sleep interrupted, are we stopping? {}", isStopping() || isStopped());
                        Thread.currentThread().interrupt();
                    }
                    continue;
                }
            }

            Exchange exchange = null;
            try {
                // hook for subclasses to prepare before polling (e.g., acquire permits)
                if (!beforePoll()) {
                    continue;
                }

                // use the end user configured poll timeout
                exchange = pollQueue(queue);
                if (LOG.isTraceEnabled()) {
                    LOG.trace("Polled queue {} with timeout {} ms. -> {}", ObjectHelper.getIdentityHashCode(queue), pollTimeout,
                            exchange);
                }
                if (exchange != null) {
                    try {
                        // process the exchange (subclasses can override to dispatch to another thread)
                        processPolledExchange(exchange);
                    } catch (Exception e) {
                        getExceptionHandler().handleException("Error processing exchange", exchange, e);
                    }
                } else {
                    // hook for subclasses to cleanup after empty poll (e.g., release permits)
                    afterPollEmpty();
                    if (shutdownPending && queue.isEmpty()) {
                        LOG.trace(
                                "Shutdown is pending, so this consumer thread is breaking out because the task queue is empty.");
                        // we want to shutdown so break out if there queue is empty
                        break;
                    }
                }
            } catch (InterruptedException e) {
                LOG.debug("Sleep interrupted, are we stopping? {}", isStopping() || isStopped());
                Thread.currentThread().interrupt();
            } catch (VirtualMachineError e) {
                // a JVM-level failure of the consumer: it stops consuming until the route is restarted, and the loop
                // ends, as isRunAllowed() is false (CAMEL-27515). A thread of an earlier start (CAMEL-27413) only logs it:
                // it does not stop the consumer started again since, and its loop ends anyway
                LOG.error("Fatal error consuming from: {}. The consumer stops consuming until the route is restarted.",
                        getEndpoint(), e);
                if (isCurrentStart(start)) {
                    handleFatalError(e);
                }
            } catch (Throwable e) {
                // also another Error, as an exception: the loop goes on (CAMEL-27515)
                if (exchange != null) {
                    getExceptionHandler().handleException("Error processing exchange", exchange, e);
                } else {
                    getExceptionHandler().handleException(e);
                }
            }
        }
    }

    private Exchange pollQueue(BlockingQueue<Exchange> queue) throws InterruptedException {
        // only a thread that has to wait needs to be woken up (an interrupted thread must not take a message)
        Exchange exchange = Thread.currentThread().isInterrupted() ? null : queue.poll();
        if (exchange != null) {
            return exchange;
        }
        beginWaiting();
        try {
            if (shutdownPending && queue.isEmpty()) {
                return null;
            }
            return queue.poll(pollTimeout, TimeUnit.MILLISECONDS);
        } catch (InterruptedException e) {
            if (!isWokenUp()) {
                throw e;
            }
            return null;
        } finally {
            endWaiting();
        }
    }

    private void sleepWhileSuspended() throws InterruptedException {
        beginWaiting();
        try {
            if (!shutdownPending || isStarting()) {
                // sleep at most 1 sec
                Thread.sleep(Math.min(pollTimeout, 1000));
            }
        } catch (InterruptedException e) {
            if (!isWokenUp()) {
                throw e;
            }
        } finally {
            endWaiting();
        }
    }

    private void beginWaiting() {
        waitingLock.lock();
        try {
            waitingThreads.add(Thread.currentThread());
        } finally {
            waitingLock.unlock();
        }
    }

    private boolean isWokenUp() {
        waitingLock.lock();
        try {
            return !waitingThreads.contains(Thread.currentThread());
        } finally {
            waitingLock.unlock();
        }
    }

    private void endWaiting() {
        waitingLock.lock();
        try {
            if (!waitingThreads.remove(Thread.currentThread())) {
                // woken up by the shutdown: clear the interrupt, so it does not disturb the processing of an exchange
                Thread.interrupted();
            }
        } finally {
            waitingLock.unlock();
        }
    }

    /**
     * Interrupts the polling threads that only wait, and not those that process an exchange.
     */
    private void wakeUpWaitingThreads() {
        waitingLock.lock();
        try {
            waitingThreads.forEach(Thread::interrupt);
            waitingThreads.clear();
        } finally {
            waitingLock.unlock();
        }
    }

    /**
     * Hook called before polling the queue. Subclasses can override to acquire resources (e.g., permits).
     *
     * @return                      true to proceed with polling, false to skip this poll iteration
     * @throws InterruptedException if interrupted while acquiring resources
     */
    protected boolean beforePoll() throws InterruptedException {
        return true;
    }

    /**
     * Hook called when poll returned no exchange. Subclasses can override to release resources (e.g., permits).
     */
    protected void afterPollEmpty() {
        // nothing by default
    }

    /**
     * Process a polled exchange. Subclasses can override to dispatch to another thread.
     *
     * @param exchange the exchange to process
     */
    protected void processPolledExchange(Exchange exchange) {
        final Exchange original = exchange;
        // prepare the exchange before sending to consumer
        final Exchange prepared = prepareExchange(exchange);
        // callback to be executed when sending to consumer and processing is done
        AsyncCallback callback = doneSync -> onProcessingDone(original, prepared);
        // process the exchange
        try {
            sendToConsumers(prepared, callback);
        } catch (Exception e) {
            getExceptionHandler().handleException("Error processing exchange", exchange, e);
        }
    }

    /**
     * Strategy to invoke when the exchange is done being processed.
     * <p/>
     * This method is meant to be overridden by subclasses to be able to mimic the behavior of the legacy component
     * camel-vm, that is why the parameter {@code prepared} is not used by default.
     *
     * @param original the exchange before being processed
     * @param prepared the exchange processed
     */
    protected void onProcessingDone(Exchange original, Exchange prepared) {
        // log exception if an exception occurred and was not handled
        if (original.getException() != null) {
            getExceptionHandler().handleException("Error processing exchange", original,
                    original.getException());
        }
    }

    /**
     * Strategy to prepare exchange for being processed by this consumer
     * <p/>
     * This method is meant to be overridden by subclasses to be able to mimic the behavior of the legacy component
     * camel-vm, that is why the prepared exchange is returned.
     *
     * @param  exchange the exchange
     * @return          the exchange to process by this consumer
     */
    protected Exchange prepareExchange(Exchange exchange) {
        // this consumer grabbed the exchange so mark it's from this route/endpoint
        ExchangeExtension exchangeExtension = exchange.getExchangeExtension();
        exchangeExtension.setFromEndpoint(getEndpoint());
        exchangeExtension.setFromRouteId(getRouteId());
        return exchange;
    }

    /**
     * Send the given {@link Exchange} to the consumer(s).
     * <p/>
     * If multiple consumers then they will each receive a copy of the Exchange. A multicast processor will send the
     * exchange in parallel to the multiple consumers.
     * <p/>
     * If there is only a single consumer then its dispatched directly to it using same thread.
     *
     * @param  exchange  the exchange
     * @param  callback  exchange callback to continue routing
     * @throws Exception can be thrown if processing of the exchange failed
     */
    protected void sendToConsumers(final Exchange exchange, final AsyncCallback callback) throws Exception {
        // validate multiple consumers has been enabled
        int size = getEndpoint().getConsumers().size();
        if (size > 1 && !getEndpoint().isMultipleConsumersSupported()) {
            throw new IllegalStateException("Multiple consumers for the same endpoint is not allowed: " + getEndpoint());
        }

        // if there are multiple consumers then multicast to them
        if (getEndpoint().isMultipleConsumersSupported()) {

            if (LOG.isTraceEnabled()) {
                LOG.trace("Multicasting to {} consumers for Exchange: {}", size, exchange);
            }

            // handover completions, as we need to done this when the multicast is done
            final List<Synchronization> completions = exchange.getExchangeExtension().handoverCompletions();

            // use a multicast processor to process it
            AsyncProcessor mp = getEndpoint().getConsumerMulticastProcessor();
            ObjectHelper.notNull(mp, "ConsumerMulticastProcessor", this);

            // and use the asynchronous routing engine to support it
            mp.process(exchange, doneSync -> {
                // done the uow on the completions
                try {
                    UnitOfWorkHelper.doneSynchronizations(exchange, completions);
                } finally {
                    callback.done(doneSync);
                }
            });
        } else {
            // use the regular processor and use the asynchronous routing engine to support it
            getAsyncProcessor().process(exchange, callback);
        }
    }

    @Override
    protected void doStart() throws Exception {
        super.doStart();
        // the threads of the previous start (doStop does not wait for them) end after the exchange they are processing,
        // and a graceful shutdown waits for them too
        CountDownLatch previous = latch;
        if (previous != null && previous.getCount() > 0) {
            earlierLatches.add(previous);
        }
        // a latch is only dropped here, at a later start, once its count is 0: every polling task gets a worker of its
        // own from the fixed pool, so each task runs and counts down the latch of its start
        earlierLatches.removeIf(l -> l.getCount() == 0);
        starts.incrementAndGet();
        latch = new CountDownLatch(getPollingTasks());
        shutdownPending = false;
        forceShutdown = false;

        setupTasks();
        getEndpoint().onStarted(this);
    }

    @Override
    protected void doSuspend() throws Exception {
        getEndpoint().onStopped(this);
    }

    @Override
    protected void doResume() throws Exception {
        getEndpoint().onStarted(this);
    }

    @Override
    protected void doStop() throws Exception {
        // ensure queue is purged if we stop the consumer
        if (getEndpoint().isPurgeWhenStopping()) {
            getEndpoint().purgeQueue();
        }

        getEndpoint().onStopped(this);

        shutdownExecutor();

        super.doStop();
    }

    @Override
    protected void doShutdown() throws Exception {
        shutdownExecutor();
    }

    /**
     * Shuts down the executor service.
     */
    protected void shutdownExecutor() {
        if (executor != null) {
            getEndpoint().getCamelContext().getExecutorServiceManager().shutdownNow(executor);
            executor = null;
        }
    }

    /**
     * Creates the executor service used for consumer threads.
     * <p/>
     * Subclasses can override this method to provide a different executor, such as one using virtual threads.
     *
     * @param  poolSize the number of concurrent consumers
     * @return          the executor service
     */
    protected ExecutorService createExecutor(int poolSize) {
        return getEndpoint().getCamelContext().getExecutorServiceManager()
                .newFixedThreadPool(this, getEndpoint().getEndpointUri(), poolSize);
    }

    /**
     * The number of polling tasks each start of this consumer submits: concurrentConsumers, at least one.
     */
    protected int getPollingTasks() {
        return Math.max(1, getEndpoint().getConcurrentConsumers());
    }

    /**
     * Setup the thread pool and submits the polling tasks of this start
     */
    protected void setupTasks() {
        int poolSize = getEndpoint().getConcurrentConsumers();

        // create thread pool if needed
        if (executor == null) {
            executor = createExecutor(poolSize);
        }

        // submit the tasks of this start: each polls while this start is the current one, and counts down its latch
        final int start = starts.get();
        final CountDownLatch startLatch = latch;
        int tasks = getPollingTasks();
        LOG.debug("Creating {} queue pooler with poll timeout {} ms.", tasks, pollTimeout);
        for (int i = 0; i < tasks; i++) {
            executor.execute(() -> run(start, startLatch));
        }
    }

}
