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
package org.apache.camel.component.debezium;

import java.io.IOException;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.TimeUnit;

import io.debezium.config.Configuration;
import io.debezium.embedded.Connect;
import io.debezium.embedded.async.AsyncEngineConfig;
import io.debezium.engine.ChangeEvent;
import io.debezium.engine.DebeziumEngine;
import org.apache.camel.Exchange;
import org.apache.camel.Processor;
import org.apache.camel.RuntimeCamelException;
import org.apache.camel.component.debezium.configuration.EmbeddedDebeziumConfiguration;
import org.apache.camel.support.DefaultConsumer;
import org.apache.camel.util.ObjectHelper;
import org.apache.camel.util.URISupport;
import org.apache.kafka.connect.source.SourceRecord;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

public class DebeziumConsumer extends DefaultConsumer {

    private static final Logger LOG = LoggerFactory.getLogger(DebeziumConsumer.class);

    private static final String TASKS_MAX = "tasks.max";

    private final DebeziumEndpoint endpoint;
    private final EmbeddedDebeziumConfiguration configuration;

    private ExecutorService executorService;
    private volatile EngineState engineState = new EngineState();

    public DebeziumConsumer(DebeziumEndpoint endpoint, Processor processor) {
        super(endpoint, processor);
        this.endpoint = endpoint;
        this.configuration = endpoint.getConfiguration();
    }

    @Override
    protected void doBuild() throws Exception {
        if (getHealthCheck() == null) {
            setHealthCheck(new DebeziumConsumerHealthCheck(this, "consumer:" + getRouteId()));
        }
        super.doBuild();
    }

    @Override
    protected void doStart() throws Exception {
        if (configuration.isRestartOnFailure() && configuration.getRestartDelay() <= 0) {
            throw new IllegalArgumentException(
                    "restartDelay must be greater than 0, but was " + configuration.getRestartDelay());
        }
        final EngineState state = new EngineState();
        engineState = state;

        super.doStart();

        final Configuration dbzConfiguration = configuration.createDebeziumConfiguration();

        boolean started = false;
        try {
            // start a single threaded pool to monitor events
            executorService = endpoint.createExecutor(this);

            // create engine, which reports an invalid configuration to the completion callback and throws
            try {
                state.engine = createDbzEngine(dbzConfiguration, state);
            } catch (RuntimeException e) {
                final Throwable failure = state.endWaitingForStart();
                throw failedToStart(failure != null ? failure : e);
            }

            // submit task to the thread pool
            executorService.submit(
                    () -> {
                        runEngine(state);
                        while (state.restartEngine && awaitRestart(state)) {
                            if (renewEngine(dbzConfiguration, state)) {
                                runEngine(state);
                            }
                        }
                    });

            awaitEngineStarted(state, startTimeout(dbzConfiguration));
            started = true;
        } finally {
            if (!started) {
                state.endWaitingForStart();
                stopExecutor();
            }
        }
    }

    private void runEngine(EngineState state) {
        try {
            state.engine.run();
        } catch (Throwable e) {
            // the engine reports its own failures through the completion callback and is not
            // expected to throw, so this is only a safety net
            onEngineCompleted(state, false, e.getMessage(), e);
        }
    }

    /**
     * Waits before the engine is restarted.
     *
     * @return <tt>false</tt> if this consumer was stopped meanwhile
     */
    private boolean awaitRestart(EngineState state) {
        try {
            return !state.stopLatch.await(configuration.getRestartDelay(), TimeUnit.MILLISECONDS);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return false;
        }
    }

    /**
     * Replaces the failed engine, which cannot run again, by a new one with the same configuration.
     *
     * @return <tt>false</tt> if the new engine could not be created, or if this consumer was stopped meanwhile
     */
    private boolean renewEngine(Configuration dbzConfiguration, EngineState state) {
        LOG.info("Restarting the Debezium engine after a failure, route: {}", getRouteId());
        state.restarting = true;
        state.restartEngine = false;
        final DebeziumEngine<ChangeEvent<SourceRecord, SourceRecord>> engine;
        try {
            engine = createDbzEngine(dbzConfiguration, state);
        } catch (RuntimeException e) {
            if (!state.restartEngine) {
                // the engine has not reported this failure to the completion callback
                onEngineCompleted(state, false, e.getMessage(), e);
            }
            return false;
        }
        synchronized (state) {
            if (state.isStopRequested()) {
                return false;
            }
            state.engine = engine;
            state.engineStopped = false;
            return true;
        }
    }

    /**
     * Waits until the engine has started its connector tasks or has stopped, and fails the start of this consumer when
     * the engine failed meanwhile. The engine calls pollingStarted once all its tasks have started, which is before an
     * initial snapshot is done, as the snapshot runs while the engine polls, so a long snapshot does not delay the
     * start. The engine bounds the start of each task by its <tt>internal.task.management.timeout.ms</tt>, so the wait
     * only ends by timeout when the engine hangs before that, for example while it opens its offset store; the consumer
     * then starts as it did before: the health check stays at its initial state until the engine polls, and a later
     * failure goes to the exception handler and the health check.
     */
    private void awaitEngineStarted(EngineState state, long timeoutMillis) {
        boolean done = false;
        boolean interrupted = false;
        try {
            done = state.startLatch.await(timeoutMillis, TimeUnit.MILLISECONDS);
        } catch (InterruptedException e) {
            interrupted = true;
            Thread.currentThread().interrupt();
        }

        final Throwable failure = state.endWaitingForStart();
        if (failure != null) {
            throw failedToStart(failure);
        }
        if (interrupted) {
            LOG.debug("Interrupted while waiting for the Debezium engine to start, route: {}", getRouteId());
        } else if (!done) {
            LOG.warn("Debezium engine has not reported that it started within {} ms, route: {} ({}) starts anyway, and a"
                     + " later failure of the engine is reported to the exception handler and the health check",
                    timeoutMillis, getRouteId(), URISupport.sanitizeUri(endpoint.getEndpointUri()));
        } else if (state.engineStopped) {
            LOG.debug("Debezium engine stopped while starting, without a failure, route: {}", getRouteId());
        }
    }

    private RuntimeCamelException failedToStart(Throwable failure) {
        return new RuntimeCamelException(
                "Debezium engine failed to start, route: " + getRouteId() + " ("
                                         + URISupport.sanitizeUri(endpoint.getEndpointUri()) + "): " + describe(failure),
                failure);
    }

    /**
     * How long the start waits for the engine: the engine waits up to <tt>internal.task.management.timeout.ms</tt> for
     * each task to start, and the same again is given to starting the connector and its offset store before that.
     */
    static long startTimeout(Configuration dbzConfiguration) {
        final long taskTimeout = dbzConfiguration.getLong(AsyncEngineConfig.TASK_MANAGEMENT_TIMEOUT_MS.name(),
                AsyncEngineConfig.DEFAULT_TASK_MANAGEMENT_TIMEOUT_MS);
        final int tasks = Math.max(1, dbzConfiguration.getInteger(TASKS_MAX, 1));
        return Math.max(1, taskTimeout) * (tasks + 1L);
    }

    private static String describe(Throwable failure) {
        Throwable root = failure;
        while (root.getCause() != null && root.getCause() != root) {
            root = root.getCause();
        }
        final String message = failure.getMessage() != null ? failure.getMessage() : failure.getClass().getName();
        if (root != failure && root.getMessage() != null && !message.contains(root.getMessage())) {
            return message + " (caused by: " + root.getMessage() + ")";
        }
        return message;
    }

    private void stopExecutor() {
        if (executorService != null) {
            getEndpoint().getCamelContext().getExecutorServiceManager().shutdownGraceful(executorService);
            executorService = null;
        }
    }

    @Override
    protected void doStop() throws Exception {
        final EngineState state = engineState;
        synchronized (state) {
            state.stopLatch.countDown();
        }
        if (state.engine != null && !state.engineStopped) {
            try {
                state.engine.close();
            } catch (IllegalStateException e) {
                // close() rejects three states: the engine stopped on its own between the check above and
                // this call, which leaves nothing to close, but also tasks still starting and a shutdown
                // already in progress, and those two are worth seeing
                if (state.engineStopped) {
                    LOG.debug("Debezium engine was already stopped: {}", e.getMessage());
                } else if (state.eventGivenBack) {
                    LOG.debug("Debezium engine is already stopping, as the route did not complete an event: {}",
                            e.getMessage());
                } else if (state.restarting) {
                    LOG.debug("Debezium engine is restarting, it is closed once its tasks have started: {}", e.getMessage());
                } else {
                    LOG.warn("Debezium engine could not be closed: {}", e.getMessage());
                }
            }
        }

        // shutdown the thread pool gracefully
        stopExecutor();

        // shutdown camel consumer
        super.doStop();
    }

    private void closeEngine(EngineState state) {
        try {
            state.engine.close();
        } catch (IOException | IllegalStateException e) {
            LOG.debug("Debezium engine could not be closed: {}", e.getMessage(), e);
        }
    }

    /**
     * The failure that stopped the embedded engine, or <tt>null</tt> while the engine is starting, running, or was
     * stopped on request. With <tt>restartOnFailure</tt>, it is kept until the new engine polls. Used by
     * {@link DebeziumConsumerHealthCheck}.
     */
    Throwable getEngineFailure() {
        return engineState.engineFailure;
    }

    boolean isEngineReady() {
        return engineState.engineReady;
    }

    /**
     * Whether the engine has failed and a new one is about to be started, or is starting.
     */
    boolean isRestartPending() {
        final EngineState state = engineState;
        return (state.restartEngine || state.restarting) && !state.isStopRequested();
    }

    private DebeziumEngine<ChangeEvent<SourceRecord, SourceRecord>> createDbzEngine(
            Configuration dbzConfiguration, EngineState state) {
        return DebeziumEngine.create(Connect.class)
                .using(dbzConfiguration.asProperties())
                .using((success, message, error) -> onEngineCompleted(state, success, message, error))
                .using(new DebeziumEngine.ConnectorCallback() {
                    @Override
                    public void pollingStarted() {
                        // called once all the tasks have started, before an initial snapshot is done; the start
                        // has succeeded, so a failure from now on goes to the exception handler
                        synchronized (state) {
                            state.waitingForStart = false;
                        }
                        state.engineReady = true;
                        // a restarted engine is healthy again
                        state.engineFailure = null;
                        state.restarting = false;
                        state.startLatch.countDown();
                        if (state.isStopRequested()) {
                            // doStop could not close this engine, as its tasks were starting
                            closeEngine(state);
                        }
                    }

                    @Override
                    public void pollingStopped() {
                        // the engine is no longer polling, so it consumes no further change event, even when it
                        // completed on its own without reporting a failure
                        state.engineReady = false;
                    }
                })
                .notifying((ChangeEvent<SourceRecord, SourceRecord> event) -> onEventListener(state, event))
                .build();
    }

    /**
     * Called by the embedded engine once it has stopped, either because it was closed or because it failed. The engine
     * does not restart itself. An event that was given back while the route is stopping is not a failure. A failure
     * while the consumer starts fails that start; a later failure means this consumer is dead while the route still
     * reports as started, permanently unless <tt>restartOnFailure</tt> is enabled, hence the failure is reported to the
     * exception handler and kept for the health check.
     */
    private void onEngineCompleted(EngineState state, boolean success, String message, Throwable error) {
        final boolean reportToExceptionHandler;
        final Throwable cause;
        synchronized (state) {
            state.engineStopped = true;
            // the engine skips pollingStopped when it is closed while it submits the polling tasks or when a task
            // fails while polling, but always calls the completion callback, so a completed engine is never ready
            state.engineReady = false;
            if (success) {
                cause = null;
                reportToExceptionHandler = false;
                state.restartEngine = false;
            } else {
                cause = error != null ? error : new RuntimeCamelException(message);
                if (state.eventGivenBack && ObjectHelper.getException(EventNotProcessedException.class, cause) != null) {
                    // not a failure: the engine got an event back, as the route is stopping
                    reportToExceptionHandler = false;
                    state.restartEngine = false;
                } else if (state.waitingForStart) {
                    state.engineFailure = cause;
                    // the consumer is starting, so doStart throws the failure instead
                    state.startFailure = cause;
                    reportToExceptionHandler = false;
                } else {
                    state.engineFailure = cause;
                    // an engine that is stopped before it polls completes with a failure
                    reportToExceptionHandler = !(state.restarting && state.isStopRequested());
                    state.restartEngine = configuration.isRestartOnFailure() && !state.isStopRequested();
                }
            }
        }
        state.startLatch.countDown();

        if (success) {
            LOG.debug("Debezium engine stopped: {}", message);
        } else if (reportToExceptionHandler) {
            getExceptionHandler().handleException(
                    "Debezium engine has failed and stopped, no more change events are consumed from "
                                                  + URISupport.sanitizeUri(endpoint.getEndpointUri())
                                                  + (state.restartEngine
                                                          ? " until it is restarted in " + configuration.getRestartDelay()
                                                            + " ms"
                                                          : ""),
                    cause);
        }
    }

    /**
     * Routes a change event. When this method returns, the engine marks the event as processed, and saves its position
     * with the next commit. When it throws, the engine stops: it saves the position of the events before this one, and
     * this event and the ones after it come again when the engine or the route is started again.
     */
    private void onEventListener(final EngineState state, final ChangeEvent<SourceRecord, SourceRecord> event) {
        if (state.isStopRequested()) {
            // the engine gives the rest of its batch to this method also when it is being closed
            throw giveBack(state, "The change event was not routed, as the route is stopping", null);
        }

        final Exchange exchange = endpoint.createDbzExchange(this, event.value());
        RuntimeException notProcessed = null;

        try {
            // send message to next processor in the route
            getProcessor().process(exchange);
        } catch (Exception ex) {
            exchange.setException(ex);
        } finally {
            final Exception failure = exchange.getException();
            if (isStopping(state) && (failure != null || exchange.getExchangeExtension().isInterrupted())) {
                // the stop interrupts the thread of the engine, such as while the error handler waits before the next
                // redelivery, so the failure can be any exception: the event comes again after the restart
                LOG.info("The route is stopping and did not complete a change event, which comes again when the route is"
                         + " started again. Route: {}, exchangeId: {}, caused by: {}",
                        getRouteId(), exchange.getExchangeId(), String.valueOf(failure));
                notProcessed = giveBack(state, "The route was stopped before it completed the change event", failure);
            } else if (failure != null) {
                // log exception if an exception occurred and was not handled
                getExceptionHandler().handleException("Error processing exchange", exchange, failure);
                if (configuration.isBreakOnFirstError()) {
                    notProcessed = new EventNotProcessedException(
                            "The route failed to process a change event, and breakOnFirstError is enabled", failure);
                }
            }
            releaseExchange(exchange, false);
        }

        if (notProcessed != null) {
            throw notProcessed;
        }
    }

    /**
     * Whether this consumer or the CamelContext is stopping. The context stops the other routes as well, and can stop
     * this consumer after them (such as with shutdownRoute=Defer), so an event can fail before doStop is called.
     */
    private boolean isStopping(EngineState state) {
        return state.isStopRequested() || endpoint.getCamelContext().isStopping();
    }

    private static RuntimeException giveBack(EngineState state, String message, Throwable cause) {
        state.eventGivenBack = true;
        return new EventNotProcessedException(message, cause);
    }

    /**
     * Thrown to the engine for an event that it must not mark as processed. The exception of the route is never thrown
     * as it is: the engine polls the next events after a RetriableException, and marks the event of a
     * StopEngineException as processed, so both would lose the event.
     */
    private static final class EventNotProcessedException extends RuntimeCamelException {

        private EventNotProcessedException(String message, Throwable cause) {
            super(message, cause);
        }
    }

    /**
     * The state of the engine of one start of this consumer, and of the engines that replace it after a failure. Each
     * start has its own, as an engine that cannot be closed while its tasks are starting may still run when this
     * consumer is started again.
     * <p>
     * Its lock guards waitingForStart and startFailure, so that an engine failure is either thrown by doStart or handed
     * to the exception handler, never both and never neither; and the switch to a new engine, so that doStop closes
     * that one.
     */
    private static final class EngineState {
        private final CountDownLatch startLatch = new CountDownLatch(1);
        // counted down when this consumer stops, which also ends the wait before a restart of the engine
        private final CountDownLatch stopLatch = new CountDownLatch(1);
        private volatile DebeziumEngine<ChangeEvent<SourceRecord, SourceRecord>> engine;
        private volatile Throwable engineFailure;
        private volatile boolean engineStopped;
        private volatile boolean engineReady;
        private volatile boolean restartEngine;
        // from the restart after a failure until the new engine polls
        private volatile boolean restarting;
        // an event was not processed, as this consumer is stopping
        private volatile boolean eventGivenBack;
        private boolean waitingForStart = true;
        private Throwable startFailure;

        private boolean isStopRequested() {
            return stopLatch.getCount() == 0;
        }

        /**
         * Ends the start: from now on a failure of the engine goes to the exception handler.
         *
         * @return the failure of the engine that the start has to throw, or <tt>null</tt>
         */
        private synchronized Throwable endWaitingForStart() {
            waitingForStart = false;
            final Throwable answer = startFailure;
            startFailure = null;
            return answer;
        }
    }
}
