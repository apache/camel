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
package org.apache.camel.support;

import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;
import java.util.concurrent.locks.Lock;
import java.util.concurrent.locks.ReentrantLock;

import org.apache.camel.Component;
import org.apache.camel.Endpoint;
import org.apache.camel.Exchange;
import org.apache.camel.FailedToCreateConsumerException;
import org.apache.camel.LoggingLevel;
import org.apache.camel.PollingConsumerPollingStrategy;
import org.apache.camel.Processor;
import org.apache.camel.RuntimeCamelException;
import org.apache.camel.Suspendable;
import org.apache.camel.health.HealthCheck;
import org.apache.camel.spi.PollingConsumerPollStrategy;
import org.apache.camel.spi.ScheduledPollConsumerScheduler;
import org.apache.camel.support.service.ServiceHelper;
import org.apache.camel.util.ObjectHelper;
import org.apache.camel.util.PropertiesHelper;
import org.apache.camel.util.StopWatch;
import org.apache.camel.util.URISupport;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * A useful base class for any consumer which is polling based
 */
public abstract class ScheduledPollConsumer extends DefaultConsumer
        implements Runnable, Suspendable, PollingConsumerPollingStrategy {

    private static final Logger LOG = LoggerFactory.getLogger(ScheduledPollConsumer.class);

    private ScheduledPollConsumerScheduler scheduler;
    private ScheduledExecutorService scheduledExecutorService;

    // if adding more options then align with org.apache.camel.support.ScheduledPollEndpoint

    private boolean startScheduler = true;
    private volatile long initialDelay = 1000;
    private volatile long delay = 500;
    private volatile TimeUnit timeUnit = TimeUnit.MILLISECONDS;
    private volatile boolean useFixedDelay = true;
    private PollingConsumerPollStrategy pollStrategy;
    private volatile LoggingLevel runLoggingLevel = LoggingLevel.TRACE;
    private volatile boolean sendEmptyMessageWhenIdle;
    private volatile boolean greedy;
    private int backoffMultiplier;
    private int backoffIdleThreshold;
    private int backoffErrorThreshold;
    private long repeatCount;
    private volatile long healthCheckMaxPollDuration;
    private Map<String, Object> schedulerProperties;

    // state during running
    private final AtomicInteger pollingCounter = new AtomicInteger();
    private final AtomicInteger backoffCounter = new AtomicInteger();
    private final AtomicLong idleCounter = new AtomicLong();
    private final AtomicLong errorCounter = new AtomicLong();
    private final AtomicLong successCounter = new AtomicLong();
    private volatile Throwable lastError;
    private volatile Map<String, Object> lastErrorDetails;
    private final AtomicLong counter = new AtomicLong();
    private volatile boolean firstPollDone;
    // the error counter when the last backoff finished (the error threshold of the backoff counts from this)
    private final AtomicLong backoffErrorBase = new AtomicLong();
    // incremented when the consumer is stopped, so a poll that is still running does not update the state afterwards
    private final AtomicLong generation = new AtomicLong();
    // held by doStop to increment the generation and clear the state, and by a poll to check the generation and
    // update the state: a stop (and start) can then not happen between the check and the update
    private final Lock stateLock = new ReentrantLock();
    // the generation of the poll in progress on this thread, so forceConsumerAsReady() of a poll of before a stop
    // is ignored
    private final ThreadLocal<Long> pollGeneration = new ThreadLocal<>();
    // whether this consumer created the scheduler (and therefore configures it)
    private boolean consumerCreatedScheduler;
    private volatile boolean forceReady;
    // when the last poll was done, and when the last poll that polled messages was done and how many (0 = not since start)
    private volatile long lastPollTimestamp;
    private volatile long lastPollMessagesTimestamp;
    private volatile int lastPollMessagesCount;
    // times the most recent poll (a new watch for each poll), so the health check can see a poll that does not return
    private volatile StopWatch pollStopWatch;

    protected ScheduledPollConsumer(Endpoint endpoint, Processor processor) {
        super(endpoint, processor);
    }

    protected ScheduledPollConsumer(Endpoint endpoint, Processor processor, ScheduledExecutorService scheduledExecutorService) {
        super(endpoint, processor);
        // we have been given an existing thread pool, so we should not manage its lifecycle
        // so we should keep shutdownExecutor as false
        this.scheduledExecutorService = scheduledExecutorService;
        ObjectHelper.notNull(scheduledExecutorService, "scheduledExecutorService");
    }

    /**
     * Invoked whenever we should be polled
     */
    @Override
    public void run() {
        // a run that started before a stop and start must not stop the restarted consumer (CAMEL-27385)
        final long runGeneration = generation.get();
        // avoid this thread to throw exceptions because the thread pool wont re-schedule a new thread
        try {
            // log starting
            if (LoggingLevel.ERROR == runLoggingLevel) {
                LOG.error("Scheduled task started on:   {}", this.getEndpoint());
            } else if (LoggingLevel.WARN == runLoggingLevel) {
                LOG.warn("Scheduled task started on:   {}", this.getEndpoint());
            } else if (LoggingLevel.INFO == runLoggingLevel) {
                LOG.info("Scheduled task started on:   {}", this.getEndpoint());
            } else if (LoggingLevel.DEBUG == runLoggingLevel) {
                LOG.debug("Scheduled task started on:   {}", this.getEndpoint());
            } else {
                LOG.trace("Scheduled task started on:   {}", this.getEndpoint());
            }

            // execute scheduled task
            doRun(runGeneration);

            // log completed
            if (LoggingLevel.ERROR == runLoggingLevel) {
                LOG.error("Scheduled task completed on: {}", this.getEndpoint());
            } else if (LoggingLevel.WARN == runLoggingLevel) {
                LOG.warn("Scheduled task completed on: {}", this.getEndpoint());
            } else if (LoggingLevel.INFO == runLoggingLevel) {
                LOG.info("Scheduled task completed on: {}", this.getEndpoint());
            } else if (LoggingLevel.DEBUG == runLoggingLevel) {
                LOG.debug("Scheduled task completed on: {}", this.getEndpoint());
            } else {
                LOG.trace("Scheduled task completed on: {}", this.getEndpoint());
            }
        } catch (VirtualMachineError e) {
            // a JVM-level failure of the poll (such as in a client library, or in the route of the polled message): the
            // consumer stops polling until the route is restarted, also with concurrentConsumers > 1, and its health
            // check is DOWN with the error (CAMEL-27515). It is not thrown on: the task would end silently, and the
            // Spring and Quartz schedulers would keep running it. A later run returns at once, as isRunAllowed() is false
            LOG.error("Fatal error occurred during running scheduled task on: {}, due: {}.",
                    this.getEndpoint(), e.getMessage(), e);
            stateLock.lock();
            try {
                if (runGeneration == generation.get()) {
                    handleFatalError(e);
                }
            } finally {
                stateLock.unlock();
            }
        } catch (Throwable e) {
            // also another Error, which the poll strategy (on rollback) or the exception handler threw
            LOG.error("Error occurred during running scheduled task on: {}, due: {}."
                      + " This exception is ignored and the task will run again on next poll.",
                    this.getEndpoint(), e.getMessage(), e);
        }
    }

    private void doRun(long currentGeneration) {
        // the generation that run() read: a run that started before a stop and start does not poll for the restarted
        // consumer, which would ignore a fatal error of that poll (CAMEL-27515)
        if (isSuspended()) {
            LOG.trace("Cannot start to poll: {} as its suspended", this.getEndpoint());
            return;
        }
        if (getFatalError() != null) {
            // stopped after a VirtualMachineError: no poll, so the state of the polls (the counters and the last error)
            // is left as it is until the route is restarted (CAMEL-27515)
            LOG.trace("Cannot start to poll: {} as it stopped after a fatal error", this.getEndpoint());
            return;
        }

        stateLock.lock();
        try {
            if (currentGeneration != generation.get()) {
                // the consumer has been stopped since this run started, so it must not use the state of a later start
                LOG.trace("doRun() not polling as the consumer was stopped");
                return;
            }

            // should we backoff if its enabled, and either the idle or error counter is > the threshold
            if (backoffMultiplier > 0
                    // either idle or error threshold could be not in use, so check for that and use MAX_VALUE if not in use
                    && (idleCounter.longValue() >= (backoffIdleThreshold > 0 ? backoffIdleThreshold : Integer.MAX_VALUE)
                            || errorCounter.longValue() - backoffErrorBase.longValue() >= (backoffErrorThreshold > 0
                                    ? backoffErrorThreshold : Integer.MAX_VALUE))) {
                final int currentBackoffCounter = backoffCounter.incrementAndGet();
                if (currentBackoffCounter < backoffMultiplier) {
                    // yes we should backoff
                    if (idleCounter.intValue() > 0) {
                        LOG.debug("doRun() backoff due subsequent {} idles (backoff at {}/{})", idleCounter.longValue(),
                                backoffCounter.intValue(), backoffMultiplier);
                    } else {
                        LOG.debug("doRun() backoff due subsequent {} errors (backoff at {}/{})", errorCounter.intValue(),
                                backoffCounter.intValue(), backoffMultiplier);
                    }
                    return;
                } else {
                    // we are finished with backoff so reset counters, but keep the error counter (the consumer is still
                    // failing until the next poll succeeds) and count the error threshold from now on
                    idleCounter.set(0);
                    backoffErrorBase.set(errorCounter.longValue());
                    backoffCounter.set(0);
                    successCounter.set(0);
                    LOG.trace("doRun() backoff finished, resetting counters.");
                }
            }

            long count = counter.incrementAndGet();
            boolean stopFire = repeatCount > 0 && count > repeatCount;
            if (stopFire) {
                LOG.debug("Cancelling {} scheduler as repeat count limit reached after {} counts.", getEndpoint(),
                        repeatCount);
                // under the lock, so the futures of a later start of the consumer are not cancelled
                scheduler.unscheduleTask();
                return;
            }
        } finally {
            stateLock.unlock();
        }

        int retryCounter = -1;
        boolean done = false;
        Throwable cause = null;
        int polledMessages = 0;

        while (!done) {
            // an Error is caught around the whole attempt, so also an Error that the poll strategy (such as on rollback)
            // or the exception handler (such as a bridged error handler whose route throws a StackOverflowError) throws
            // is kept: run() stops the consumer on a VirtualMachineError, and another Error is a failed poll (CAMEL-27515)
            try {
                try {
                    // eager assume we are done
                    done = true;
                    if (isPollAllowed()) {

                        if (retryCounter == -1) {
                            LOG.trace("Starting to poll: {}", this.getEndpoint());
                        } else {
                            LOG.debug("Retrying attempt {} to poll: {}", retryCounter, this.getEndpoint());
                        }

                        // mark we are polling which should also include the begin/poll/commit
                        // (the watch first, so whoever sees the counter sees the watch of this poll or a later one)
                        pollStopWatch = new StopWatch();
                        pollingCounter.incrementAndGet();
                        try {
                            boolean begin = pollStrategy.begin(this, getEndpoint());
                            if (begin) {
                                retryCounter++;
                                int polled = 0;
                                pollGeneration.set(currentGeneration);
                                try {
                                    polled = poll();
                                } finally {
                                    pollGeneration.remove();
                                    // also a poll that failed, so a consumer that keeps failing is seen polling
                                    onPolled(currentGeneration, polled);
                                }
                                polledMessages = polled;
                                LOG.trace("Polled {} messages", polledMessages);

                                if (polledMessages == 0 && isSendEmptyMessageWhenIdle()) {
                                    // send an "empty" exchange
                                    processEmptyMessage();
                                }

                                pollStrategy.commit(this, getEndpoint(), polledMessages);

                                if (polledMessages > 0 && isGreedy()) {
                                    done = false;
                                    retryCounter = -1;
                                    LOG.trace("Greedy polling after processing {} messages", polledMessages);

                                    stateLock.lock();
                                    try {
                                        if (currentGeneration == generation.get()) {
                                            // clear any error that might be since we have successfully polled, otherwise readiness checks might believe the
                                            // consumer to be unhealthy
                                            errorCounter.set(0);
                                            backoffErrorBase.set(0);
                                            lastError = null;
                                            lastErrorDetails = null;

                                            // setting firstPollDone to true if greedy polling is enabled
                                            firstPollDone = true;
                                        }
                                    } finally {
                                        stateLock.unlock();
                                    }
                                }
                            } else {
                                LOG.debug("Cannot begin polling as pollStrategy returned false: {}", pollStrategy);
                            }
                        } finally {
                            pollingCounter.decrementAndGet();
                        }
                    }

                    LOG.trace("Finished polling: {}", this.getEndpoint());
                } catch (Throwable thrown) {
                    VirtualMachineError fatal = ObjectHelper.getVirtualMachineError(thrown);
                    if (fatal != null) {
                        // also when wrapped by a worker of the poll (such as the parallel receives of aws2-sqs): ends
                        // this run, and run() stops the consumer (CAMEL-27515)
                        throw fatal;
                    }
                    // another Error of the poll (such as a NoClassDefFoundError of a client library) is a failed poll, as
                    // an exception: rolled back, given to the exception handler, and polled again (CAMEL-27515)
                    Exception e = thrown instanceof Exception ex ? ex : new RuntimeCamelException(thrown);
                    // set before the rollback, so an Error that the rollback throws keeps this exception
                    cause = e;
                    try {
                        boolean retry = pollStrategy.rollback(this, getEndpoint(), retryCounter, e);
                        if (retry) {
                            // do not set cause as we retry
                            cause = null;
                            done = false;
                        } else {
                            done = true;
                        }
                    } catch (Exception t) {
                        cause = t;
                        done = true;
                    }
                }

                if (cause != null && isRunAllowed()) {
                    // let exception handler deal with the caused exception
                    // but suppress this during shutdown as the logs may get flooded with exceptions during shutdown/forced shutdown
                    try {
                        getExceptionHandler().handleException("Failed polling endpoint: " + getEndpoint()
                                                              + ". Will try again at next poll",
                                cause);
                    } catch (Exception e) {
                        LOG.warn("Error handling exception. This exception will be ignored.", e);
                    }
                }
            } catch (Error error) {
                if (cause != null && cause != error && error.getSuppressed().length == 0) {
                    // the Error was thrown while handling this exception, so keep it with the Error (only once: a poll
                    // strategy may throw the same Error instance on every failed poll, as another Error than a
                    // VirtualMachineError does not stop the consumer)
                    error.addSuppressed(cause);
                }
                cause = error;
                done = true;
            }
        }

        stateLock.lock();
        try {
            if (currentGeneration != generation.get()) {
                // the consumer has been stopped while polling, so the state (which has been reset) must not be updated
                LOG.trace("doRun() done after the consumer was stopped");
                if (cause instanceof Error error) {
                    // run() logs it, but does not stop the restarted consumer for it, as this run started before
                    throw error;
                }
                return;
            }

            if (cause != null) {
                idleCounter.set(0);
                successCounter.set(0);
                errorCounter.incrementAndGet();
                lastError = cause;
                // the details are for this error only
                lastErrorDetails = null;
                // enrich last error with http response code if possible
                Integer code = ExceptionHelper.getHttpResponseCode(cause);
                if (code != null) {
                    addLastErrorDetail(HealthCheck.HTTP_RESPONSE_CODE, code);
                }
            } else {
                if (polledMessages == 0) {
                    idleCounter.incrementAndGet();
                } else {
                    idleCounter.set(0);
                }
                successCounter.incrementAndGet();
                errorCounter.set(0);
                backoffErrorBase.set(0);
                lastError = null;
                lastErrorDetails = null;
            }

            // now first pool is done after the poll is complete
            firstPollDone = true;
        } finally {
            stateLock.unlock();
        }

        if (cause instanceof Error error) {
            // run() stops the consumer on a VirtualMachineError (CAMEL-27515), and logs another Error (thrown by the
            // rollback or the exception handler), which is a failed poll as an exception
            throw error;
        }

        LOG.trace("doRun() done with idleCounter={}, successCounter={}, errorCounter={}", idleCounter.longValue(),
                successCounter.longValue(), errorCounter.longValue());

        // avoid this thread to throw exceptions because the thread pool wont re-schedule a new thread
    }

    /**
     * Keeps when this poll was done, and when it polled messages also how many: a quiet consumer can then be told from
     * one whose scheduler has stopped. The time is the system clock, as for the other timestamps that management and
     * the developer consoles show (not {@code TimeSource}, which is for waits and durations).
     */
    private void onPolled(long currentGeneration, int polledMessages) {
        stateLock.lock();
        try {
            if (currentGeneration != generation.get()) {
                // the consumer has been stopped while polling, so the state (which has been reset) must not be updated
                return;
            }
            long now = System.currentTimeMillis();
            if (polledMessages > 0) {
                lastPollMessagesCount = polledMessages;
                lastPollMessagesTimestamp = now;
            }
            lastPollTimestamp = now;
        } finally {
            stateLock.unlock();
        }
    }

    /**
     * No messages to poll so send an empty message instead.
     *
     * @throws Exception is thrown if error processing the empty message.
     */
    protected void processEmptyMessage() throws Exception {
        Exchange exchange = getEndpoint().createExchange();
        LOG.debug("Sending empty message as there were no messages from polling: {}", this.getEndpoint());
        getProcessor().process(exchange);
    }

    // Properties
    // -------------------------------------------------------------------------

    protected boolean isPollAllowed() {
        return isRunAllowed() && !isSuspended();
    }

    @Override
    protected boolean isStopOnFatalError() {
        // a polling consumer pulls work in a loop: it stops polling after a VirtualMachineError (CAMEL-27515)
        return true;
    }

    /**
     * Whether polling is currently in progress
     */
    public boolean isPolling() {
        return pollingCounter.get() > 0;
    }

    /**
     * How long the consumer has been polling, in millis: the time since the poll in progress started, or 0 if the
     * consumer is not polling. A poll is the begin, poll and commit of the poll strategy (as {@link #isPolling()}), and
     * each run of a greedy consumer is a poll of its own. With more than one poll in progress (the concurrentConsumers
     * option of the scheduler), it is the time since the most recent poll started.
     *
     * @see   #getHealthCheckMaxPollDuration()
     * @since 4.24
     */
    public long getPollingDuration() {
        if (!isPolling()) {
            return 0;
        }
        StopWatch watch = pollStopWatch;
        return watch != null ? Math.max(0, watch.taken()) : 0;
    }

    public ScheduledPollConsumerScheduler getScheduler() {
        return scheduler;
    }

    public void setScheduler(ScheduledPollConsumerScheduler scheduler) {
        this.scheduler = scheduler;
    }

    public Map<String, Object> getSchedulerProperties() {
        return schedulerProperties;
    }

    public void setSchedulerProperties(Map<String, Object> schedulerProperties) {
        this.schedulerProperties = schedulerProperties;
    }

    public long getInitialDelay() {
        return initialDelay;
    }

    public void setInitialDelay(long initialDelay) {
        this.initialDelay = initialDelay;
    }

    public long getDelay() {
        return delay;
    }

    public void setDelay(long delay) {
        this.delay = delay;
    }

    public TimeUnit getTimeUnit() {
        return timeUnit;
    }

    public void setTimeUnit(TimeUnit timeUnit) {
        this.timeUnit = timeUnit;
    }

    public boolean isUseFixedDelay() {
        return useFixedDelay;
    }

    public void setUseFixedDelay(boolean useFixedDelay) {
        this.useFixedDelay = useFixedDelay;
    }

    public LoggingLevel getRunLoggingLevel() {
        return runLoggingLevel;
    }

    public void setRunLoggingLevel(LoggingLevel runLoggingLevel) {
        this.runLoggingLevel = runLoggingLevel;
    }

    public PollingConsumerPollStrategy getPollStrategy() {
        return pollStrategy;
    }

    public void setPollStrategy(PollingConsumerPollStrategy pollStrategy) {
        this.pollStrategy = pollStrategy;
    }

    public boolean isStartScheduler() {
        return startScheduler;
    }

    public void setStartScheduler(boolean startScheduler) {
        this.startScheduler = startScheduler;
    }

    public void setSendEmptyMessageWhenIdle(boolean sendEmptyMessageWhenIdle) {
        this.sendEmptyMessageWhenIdle = sendEmptyMessageWhenIdle;
    }

    public boolean isSendEmptyMessageWhenIdle() {
        return sendEmptyMessageWhenIdle;
    }

    public boolean isGreedy() {
        return greedy;
    }

    public void setGreedy(boolean greedy) {
        this.greedy = greedy;
    }

    public int getBackoffCounter() {
        return backoffCounter.intValue();
    }

    public int getBackoffMultiplier() {
        return backoffMultiplier;
    }

    public void setBackoffMultiplier(int backoffMultiplier) {
        this.backoffMultiplier = backoffMultiplier;
    }

    public int getBackoffIdleThreshold() {
        return backoffIdleThreshold;
    }

    public void setBackoffIdleThreshold(int backoffIdleThreshold) {
        this.backoffIdleThreshold = backoffIdleThreshold;
    }

    public int getBackoffErrorThreshold() {
        return backoffErrorThreshold;
    }

    public void setBackoffErrorThreshold(int backoffErrorThreshold) {
        this.backoffErrorThreshold = backoffErrorThreshold;
    }

    public long getRepeatCount() {
        return repeatCount;
    }

    public void setRepeatCount(long repeatCount) {
        this.repeatCount = repeatCount;
    }

    /**
     * How long a poll may run before the health check of the consumer reports DOWN, in millis, or 0 (the default) to
     * not check it.
     *
     * @see   #getPollingDuration()
     * @since 4.24
     */
    public long getHealthCheckMaxPollDuration() {
        return healthCheckMaxPollDuration;
    }

    /**
     * How long a poll may run before the health check of the consumer reports DOWN, in millis. The health check is
     * otherwise based on the polls that are done, so it stays UP while a poll hangs. The poll is not interrupted. 0 or
     * less (the default) turns this off.
     *
     * @since 4.24
     */
    public void setHealthCheckMaxPollDuration(long healthCheckMaxPollDuration) {
        this.healthCheckMaxPollDuration = healthCheckMaxPollDuration;
    }

    public ScheduledExecutorService getScheduledExecutorService() {
        return scheduledExecutorService;
    }

    public boolean isSchedulerStarted() {
        return scheduler.isSchedulerStarted();
    }

    public void setScheduledExecutorService(ScheduledExecutorService scheduledExecutorService) {
        this.scheduledExecutorService = scheduledExecutorService;
    }

    /**
     * Gets the error counter. If the counter is > 0 that means the consumer failed polling for the last N number of
     * times. When the consumer is successfully again, then the error counter resets to zero.
     *
     * @see #getSuccessCounter()
     */
    public long getErrorCounter() {
        return errorCounter.longValue();
    }

    /**
     * Gets the success counter. If the success is > 0 that means the consumer succeeded polling for the last N number
     * of times. When the consumer is failing again, then the success counter resets to zero.
     *
     * @see #getErrorCounter()
     */
    public long getSuccessCounter() {
        return successCounter.longValue();
    }

    /**
     * Gets the total number of polls run.
     */
    public long getCounter() {
        return counter.get();
    }

    /**
     * Epoch time in millis of the last poll, or 0 if the consumer has not polled since it was started. A poll that
     * failed counts too.
     *
     * @since 4.24
     */
    public long getLastPollTimestamp() {
        return lastPollTimestamp;
    }

    /**
     * Epoch time in millis of the last poll that polled messages, or 0 if no poll has polled any since the consumer was
     * started.
     *
     * @see   #getLastPollMessagesCount()
     * @since 4.24
     */
    public long getLastPollMessagesTimestamp() {
        return lastPollMessagesTimestamp;
    }

    /**
     * The number of messages the last poll that polled messages gave, or 0 if no poll has polled any since the consumer
     * was started.
     *
     * @see   #getLastPollMessagesTimestamp()
     * @since 4.24
     */
    public int getLastPollMessagesCount() {
        return lastPollMessagesCount;
    }

    /**
     * Whether a first pool attempt has been done (also if the consumer has been restarted).
     */
    public boolean isFirstPollDone() {
        return firstPollDone;
    }

    /**
     * Whether the consumer is ready and has established connection to its target system, or first poll has been
     * completed successfully.
     *
     * The health-check is using this information to know when the consumer is ready for readiness checks.
     */
    public boolean isConsumerReady() {
        // we regard the consumer as ready if it was explicit forced to be ready (component specific)
        // or that it has completed its first poll without an exception was thrown
        // during connecting to target system and accepting data
        return forceReady || firstPollDone;
    }

    // Implementation methods
    // -------------------------------------------------------------------------

    /**
     * Stops this consumer after a fatal error, unless the error comes from a poll that started before the consumer was
     * stopped and started again: it must not stop the restarted consumer (CAMEL-27385).
     */
    @Override
    public boolean handleFatalError(Throwable error) {
        Long pollGen = pollGeneration.get();
        if (pollGen == null) {
            // not called from a poll of this consumer (run() checks the generation itself)
            return super.handleFatalError(error);
        }
        stateLock.lock();
        try {
            return pollGen == generation.get() && super.handleFatalError(error);
        } finally {
            stateLock.unlock();
        }
    }

    /**
     * Forces the consumer to be marked as ready. This can be used by components that need to mark this sooner than
     * usual (default marked as ready after first poll is done). This allows health-checks to be ready before an entire
     * poll is completed.
     *
     * This is for example needed by the FTP component as polling a large file can take long time, causing a
     * health-check to not be ready within reasonable time.
     *
     * When called from a poll that started before the consumer was stopped (such as a long poll that returns after the
     * consumer has been restarted), this does nothing: the poll is not a poll of the restarted consumer.
     */
    protected void forceConsumerAsReady() {
        Long pollGen = pollGeneration.get();
        if (pollGen == null) {
            // not called from a poll of this consumer
            forceReady = true;
            return;
        }
        stateLock.lock();
        try {
            if (pollGen == generation.get()) {
                forceReady = true;
            }
        } finally {
            stateLock.unlock();
        }
    }

    /**
     * Gets the last caused error (exception) for the last poll that failed. When the consumer is successfully again,
     * then the error resets to null.
     */
    protected Throwable getLastError() {
        return lastError;
    }

    /**
     * Gets the last caused error (exception) details for the last poll that failed. When the consumer is successfully
     * again, then the error resets to null.
     *
     * Some consumers can provide additional error details here, besides the caused exception. For example if the
     * consumer uses HTTP then the {@link org.apache.camel.health.HealthCheck#HTTP_RESPONSE_CODE} can be included.
     *
     * @return error details, or null if no details exists.
     */
    protected Map<String, Object> getLastErrorDetails() {
        return lastErrorDetails;
    }

    /**
     * Adds a detail to the last caused error (exception) for the last poll that failed. When the consumer is
     * successfully again, then the error resets to null.
     *
     * Some consumers can provide additional error details here, besides the caused exception. For example if the
     * consumer uses HTTP then the {@link org.apache.camel.health.HealthCheck#HTTP_RESPONSE_CODE} can be included.
     *
     * @param key   the key (see {@link org.apache.camel.health.HealthCheck})
     * @param value the value
     */
    protected void addLastErrorDetail(String key, Object value) {
        if (lastErrorDetails == null) {
            lastErrorDetails = new HashMap<>();
        }
        if (lastErrorDetails != null) {
            lastErrorDetails.put(key, value);
        }
    }

    /**
     * The polling method which is invoked periodically to poll this consumer
     *
     * @return           number of messages polled, will be <code>0</code> if no message was polled at all.
     * @throws Exception can be thrown if an exception occurred during polling
     */
    protected abstract int poll() throws Exception;

    /**
     * The polling method which is invoked periodically to poll this consumer, for components that support
     * {@link org.apache.camel.DynamicPollingConsumer} such as camel-file.
     *
     * @param  dynamic   the current exchange when being used from Poll and PollEnrich EIPs in dynamic mode,
     * @return           number of messages polled, will be <code>0</code> if no message was polled at all.
     * @throws Exception can be thrown if an exception occurred during polling
     */
    protected int poll(Exchange dynamic) throws Exception {
        return poll();
    }

    @Override
    protected void doBuild() throws Exception {
        if (getHealthCheck() == null) {
            String id = "consumer:" + getRouteId();
            ScheduledPollConsumerHealthCheck hc = new ScheduledPollConsumerHealthCheck(this, id);
            // is there a custom initial state the consumer must use
            HealthCheck.State initialState = initialHealthCheckState();
            if (initialState != null) {
                hc.setInitialState(initialState);
            }
            setHealthCheck(hc);
        }
        super.doBuild();
    }

    /**
     * Used to allow special consumers to override the initial state of the health check (readiness check) during
     * startup.
     *
     * Consumers that are internal only such as camel-scheduler uses UP as initial state because the scheduler may be
     * configured to run only very in-frequently and therefore the overall health-check state would be affected and seen
     * as DOWN.
     *
     * @return null to use the initial state configured, otherwise force using the returned state.
     */
    protected HealthCheck.State initialHealthCheckState() {
        return null;
    }

    @Override
    protected void doInit() throws Exception {
        super.doInit();

        Component component = getEndpoint().getComponent();
        if (component instanceof HealthCheckComponent hcc) {
            getHealthCheck().setEnabled(hcc.isHealthCheckConsumerEnabled());
        }

        // validate that if backoff multiplier is in use, the threshold values is set correctly
        if (backoffMultiplier > 0) {
            if (backoffIdleThreshold <= 0 && backoffErrorThreshold <= 0) {
                throw new IllegalArgumentException(
                        "backoffIdleThreshold and/or backoffErrorThreshold must be configured to a positive value when using backoffMultiplier");
            }
            LOG.debug("Using backoff[multiplier={}, idleThreshold={}, errorThreshold={}] on {}", backoffMultiplier,
                    backoffIdleThreshold, backoffErrorThreshold, getEndpoint());
        }
        if (pollStrategy == null) {
            pollStrategy = new DefaultPollingConsumerPollStrategy();
        }
    }

    @Override
    protected void doStart() throws Exception {
        super.doStart();

        boolean newScheduler = false;
        if (scheduler == null) {
            this.scheduler = new DefaultScheduledPollConsumerScheduler(scheduledExecutorService);
            consumerCreatedScheduler = true;
            newScheduler = true;
        }
        if (consumerCreatedScheduler && scheduler instanceof DefaultScheduledPollConsumerScheduler defaultScheduler) {
            // (re)apply the options from this consumer, which may have been changed while stopped (such as via JMX)
            defaultScheduler.setDelay(delay);
            defaultScheduler.setInitialDelay(initialDelay);
            defaultScheduler.setTimeUnit(timeUnit);
            defaultScheduler.setUseFixedDelay(useFixedDelay);
        }
        ObjectHelper.notNull(scheduler, "scheduler", this);
        scheduler.setCamelContext(getEndpoint().getCamelContext());

        // configure scheduler with options from this consumer
        if (schedulerProperties != null && !schedulerProperties.isEmpty()) {
            // need to use a copy in case the consumer is restarted so we keep the properties
            Map<String, Object> copy = new LinkedHashMap<>(schedulerProperties);
            PropertyBindingSupport.build().bind(getEndpoint().getCamelContext(), scheduler, copy);
            // special for trigger and job parameters
            Map<String, Object> triggerParameters = PropertiesHelper.extractProperties(copy, "trigger.");
            Map<String, Object> jobParameters = PropertiesHelper.extractProperties(copy, "job.");
            PropertyBindingSupport.build().bind(getEndpoint().getCamelContext(), scheduler, "triggerParameters",
                    triggerParameters);
            PropertyBindingSupport.build().bind(getEndpoint().getCamelContext(), scheduler, "jobParameters", jobParameters);
            if (!copy.isEmpty()) {
                throw new FailedToCreateConsumerException(
                        getEndpoint(), "There are " + copy.size()
                                       + " scheduler parameters that couldn't be set on the endpoint."
                                       + " Check the uri if the parameters are spelt correctly and that they are properties of the endpoint."
                                       + " Unknown parameters=[" + URISupport.sanitizeParameters(copy) + "]");
            }
        }
        afterConfigureScheduler(scheduler, newScheduler);

        scheduler.onInit(this);

        if (scheduler != null) {
            scheduler.scheduleTask(this);
            ServiceHelper.startService(scheduler);

            if (isStartScheduler()) {
                startScheduler();
            }
        }
    }

    /**
     * After the scheduler has been configured
     *
     * @param scheduler    the scheduler
     * @param newScheduler true if this consumer created a new scheduler, or false if an existing (shared) scheduler is
     *                     being used
     */
    protected void afterConfigureScheduler(ScheduledPollConsumerScheduler scheduler, boolean newScheduler) {
        // noop
    }

    /**
     * Starts the scheduler.
     * <p>
     * If the scheduler is already started, then this is a noop method call.
     */
    public void startScheduler() {
        scheduler.startScheduler();
    }

    @Override
    protected void doStop() throws Exception {
        if (scheduler != null) {
            scheduler.unscheduleTask();
            ServiceHelper.stopAndShutdownServices(scheduler);
        }

        stateLock.lock();
        try {
            // a poll that is still running must not update the state after it has been cleared
            generation.incrementAndGet();

            // clear counters
            backoffCounter.set(0);
            idleCounter.set(0);
            errorCounter.set(0);
            backoffErrorBase.set(0);
            successCounter.set(0);
            counter.set(0);
            lastPollTimestamp = 0;
            lastPollMessagesTimestamp = 0;
            lastPollMessagesCount = 0;
            // clear ready state
            firstPollDone = false;
            forceReady = false;
            lastError = null;
            lastErrorDetails = null;
        } finally {
            stateLock.unlock();
        }

        super.doStop();
    }

    @Override
    protected void doShutdown() throws Exception {
        ServiceHelper.stopAndShutdownServices(scheduler);
        super.doShutdown();
    }

    @Override
    protected void doSuspend() throws Exception {
        // dont stop/cancel the future task since we just check in the run method
    }

    @Override
    public void onInit() throws Exception {
        // make sure the scheduler is starting
        startScheduler = true;
    }

    @Override
    public long beforePoll(long timeout) throws Exception {
        LOG.trace("Before poll {}", getEndpoint());
        // resume or start our self
        if (!ServiceHelper.resumeService(this)) {
            ServiceHelper.startService(this);
        }

        if (timeout <= 0) {
            // the caller does not want to wait (receiveNoWait), so do not wait for the initial delay
            return Math.max(timeout, getDelay());
        }

        // ensure at least timeout is as long as one poll delay
        long delayMillis = getTimeUnit().toMillis(getDelay());
        long answer = Math.max(timeout, delayMillis);
        if (!firstPollDone && consumerCreatedScheduler) {
            // the first poll is after the initial delay (only the default scheduler uses the one of this consumer)
            answer = Math.max(answer, getTimeUnit().toMillis(getInitialDelay()) + delayMillis);
        }
        return answer;
    }

    @Override
    public void afterPoll() throws Exception {
        LOG.trace("After poll {}", getEndpoint());
        // suspend or stop our self
        if (!ServiceHelper.suspendService(this)) {
            ServiceHelper.stopService(this);
        }
    }

}
