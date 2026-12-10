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
package org.apache.camel.component.ai.guardrail;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.Callable;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Future;
import java.util.concurrent.FutureTask;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.Semaphore;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.LongAdder;

import org.apache.camel.CamelContext;
import org.apache.camel.Processor;
import org.apache.camel.ShutdownRunningTask;
import org.apache.camel.StartupListener;
import org.apache.camel.api.management.ManagedAttribute;
import org.apache.camel.api.management.ManagedOperation;
import org.apache.camel.api.management.ManagedResource;
import org.apache.camel.component.ai.guardrail.AiGuardrailEvent.Reason;
import org.apache.camel.spi.ShutdownAware;
import org.apache.camel.spi.ThreadPoolProfile;
import org.apache.camel.support.DefaultConsumer;
import org.apache.camel.util.concurrent.ThreadPoolRejectedPolicy;

/**
 * Registers the guardrail route in the {@link AiGuardrailRegistry} under its tags, and owns the bounded pool the route
 * calls run on.
 * <p>
 * The route is registered from its creation until its shutdown: while it is not started (also
 * {@code autoStartup=false}), stopped or suspended, a call to its tags is fatal instead of silently skipping it. Only a
 * shutdown (the route is removed, or the context stops) deregisters it.
 * <p>
 * The bounds are enforced by semaphores, not by the pool, which is unbounded: with virtual threads
 * ({@code camel.threads.virtual.enabled}) a bounded Camel pool is one thread per task that blocks a caller beyond its
 * bound, outside of the timeout of the call. A call holds its slot until the route really ends, also after its caller
 * gave up, and a queued call until the pool drops it from its queue, so the queue never grows beyond the bound.
 * <p>
 * The counters count the calls since the consumer was created, and are exposed over JMX with camel-management.
 * <p>
 * A graceful shutdown defers the stop of the consumer, so the calls already admitted finish within the shutdown
 * timeout. A new call during a route stop is fatal; during a context stop it is admitted, as it can come from an
 * exchange still in flight. A stop that times out and is aborted leaves the route running, and the route accepts calls
 * again.
 *
 * @since 4.25
 */
@ManagedResource(description = "Managed AI guardrail consumer")
public class AiGuardrailConsumer extends DefaultConsumer implements ShutdownAware, StartupListener {

    private volatile Pool pool;
    private volatile boolean shuttingDown;
    private AiGuardrailSpec spec;
    private final List<String> registeredTags = new ArrayList<>();
    private final LongAdder calls = new LongAdder();
    private final LongAdder successes = new LongAdder();
    private final LongAdder rewrites = new LongAdder();
    private final LongAdder failures = new LongAdder();
    private final LongAdder fatals = new LongAdder();
    private final LongAdder retries = new LongAdder();
    private final LongAdder reprompts = new LongAdder();
    private final LongAdder timeouts = new LongAdder();
    private final LongAdder rejections = new LongAdder();

    public AiGuardrailConsumer(AiGuardrailEndpoint endpoint, Processor processor) {
        super(endpoint, processor);
    }

    @Override
    public AiGuardrailEndpoint getEndpoint() {
        return (AiGuardrailEndpoint) super.getEndpoint();
    }

    Pool getPool() {
        return pool;
    }

    /**
     * Whether a graceful stop of the route has begun: new calls are fatal, the admitted ones finish.
     */
    boolean isShuttingDown() {
        return shuttingDown;
    }

    @Override
    public boolean deferShutdown(ShutdownRunningTask shutdownRunningTask) {
        // keep the pool running while the shutdown waits for the admitted calls. A route stop refuses new calls, a
        // context stop admits them: they can come from exchanges still in flight, which the context waits for too
        shuttingDown = !getEndpoint().getCamelContext().isStopping();
        return true;
    }

    @Override
    public int getPendingExchangesSize() {
        // the admitted calls, running or queued: a queued call is not in the inflight repository yet
        Pool p = pool;
        return p != null ? p.capacity() - p.slots().availablePermits() : 0;
    }

    @Override
    public void prepareShutdown(boolean suspendOnly, boolean forced) {
        // noop
    }

    void count(AiGuardrailResult result, Reason reason) {
        calls.increment();
        switch (result) {
            case AiGuardrailResult.Success s -> successes.increment();
            case AiGuardrailResult.Rewrite r -> rewrites.increment();
            case AiGuardrailResult.Failure f -> failures.increment();
            case AiGuardrailResult.Fatal f -> fatals.increment();
            case AiGuardrailResult.Retry r -> (r.reprompt() != null ? reprompts : retries).increment();
        }
        if (reason == Reason.TIMEOUT) {
            timeouts.increment();
        } else if (reason == Reason.REJECTED) {
            rejections.increment();
        }
    }

    @ManagedAttribute(description = "Number of guardrail calls")
    public long getCallCount() {
        return calls.sum();
    }

    @ManagedAttribute(description = "Number of calls that passed the text unchanged")
    public long getSuccessCount() {
        return successes.sum();
    }

    @ManagedAttribute(description = "Number of calls that rewrote the text")
    public long getRewriteCount() {
        return rewrites.sum();
    }

    @ManagedAttribute(description = "Number of calls that rejected the text with a failure")
    public long getFailureCount() {
        return failures.sum();
    }

    @ManagedAttribute(description = "Number of fatal calls, timeouts and rejections included")
    public long getFatalCount() {
        return fatals.sum();
    }

    @ManagedAttribute(description = "Number of calls that asked to call the model again (retry)")
    public long getRetryCount() {
        return retries.sum();
    }

    @ManagedAttribute(description = "Number of calls that asked to call the model again with a new prompt (reprompt)")
    public long getRepromptCount() {
        return reprompts.sum();
    }

    @ManagedAttribute(description = "Number of calls that timed out")
    public long getTimeoutCount() {
        return timeouts.sum();
    }

    @ManagedAttribute(description = "Number of calls rejected because the route was saturated")
    public long getRejectedCount() {
        return rejections.sum();
    }

    @ManagedOperation(description = "Resets the counters")
    public void resetCounters() {
        calls.reset();
        successes.reset();
        rewrites.reset();
        failures.reset();
        fatals.reset();
        retries.reset();
        reprompts.reset();
        timeouts.reset();
        rejections.reset();
    }

    /**
     * Registers the route under its tags once the route sets its id, right after it creates the consumer. This also
     * registers a route with {@code autoStartup=false}, whose consumer is not initialized before its start: until it
     * starts, its tags are fatal. The route id tells a restarted route (a new consumer) from a duplicate name.
     */
    @Override
    public void setRouteId(String routeId) {
        super.setRouteId(routeId);
        if (spec == null && routeId != null) {
            register();
        }
    }

    private void register() {
        AiGuardrailEndpoint endpoint = getEndpoint();
        String name = endpoint.getName();
        AiGuardrailConfiguration config = endpoint.getConfiguration();
        List<String> tags = endpoint.parseTags();
        if (config.getType() == null) {
            throw new IllegalArgumentException("Guardrail '" + name + "' needs type=input or type=output");
        }
        if (tags.isEmpty()) {
            throw new IllegalArgumentException("Guardrail '" + name + "' needs at least one tag");
        }
        int concurrency = config.getConcurrency();
        int queueCapacity = config.getQueueCapacity();
        if (config.getTimeout() <= 0 || concurrency < 1 || queueCapacity < 1) {
            throw new IllegalArgumentException(
                    "Guardrail '" + name + "': timeout, concurrency and queueCapacity must be positive");
        }
        if ((long) concurrency + queueCapacity > Integer.MAX_VALUE) {
            throw new IllegalArgumentException(
                    "Guardrail '" + name + "': concurrency + queueCapacity must not exceed " + Integer.MAX_VALUE);
        }
        spec = new AiGuardrailSpec(name, config.getType(), config.getOrder(), tags, this);
        AiGuardrailRegistry registry = AiGuardrailRegistry.getOrCreate(endpoint.getCamelContext());
        try {
            for (String tag : tags) {
                registry.put(tag, spec);
                registeredTags.add(tag);
            }
        } catch (RuntimeException e) {
            deregister();
            throw e;
        }
    }

    /**
     * Called each time the route starts this consumer on a started context, also when a stop that timed out was
     * aborted: the route starts the consumer again, which is still started, so {@link #doStart()} is not called. It
     * fires for every later route start (the consumer stays a listener of the context), never during a graceful stop:
     * stopping and starting a route share the lock of the context.
     */
    @Override
    public void onCamelContextStarted(CamelContext context, boolean alreadyStarted) {
        shuttingDown = false;
    }

    @Override
    protected void doStart() throws Exception {
        super.doStart();
        // on a context start, onCamelContextStarted is called only once all routes started
        shuttingDown = false;
        AiGuardrailEndpoint endpoint = getEndpoint();
        String name = endpoint.getName();
        AiGuardrailConfiguration config = endpoint.getConfiguration();
        int concurrency = config.getConcurrency();
        ThreadPoolProfile profile = new ThreadPoolProfile(name);
        profile.setPoolSize(concurrency);
        profile.setMaxPoolSize(concurrency);
        // the semaphores bound the calls: the pool is unbounded (with virtual threads a bound it never reaches), so it
        // never makes an admitted call wait or rejects it
        profile.setMaxQueueSize(Integer.MAX_VALUE);
        // never caller-runs: a call to a stopped pool is rejected, not run on the caller's thread
        profile.setRejectedPolicy(ThreadPoolRejectedPolicy.Abort);
        pool = new Pool(
                endpoint.getCamelContext().getExecutorServiceManager()
                        .newThreadPool(this, "AiGuardrail[" + name + "]", profile),
                concurrency + config.getQueueCapacity(), new Semaphore(concurrency + config.getQueueCapacity()),
                new Semaphore(concurrency));
    }

    @Override
    protected void doStop() throws Exception {
        // after a graceful shutdown the admitted calls are done: shutdownNow only cuts calls on a forced stop or timeout
        // a stopped route stays registered: calls to its tags are fatal until it starts again or is removed
        shutdownPool();
        super.doStop();
    }

    @Override
    protected void doShutdown() throws Exception {
        deregister();
        shutdownPool();
        super.doShutdown();
    }

    private void deregister() {
        AiGuardrailRegistry registry = AiGuardrailRegistry.getOrCreate(getEndpoint().getCamelContext());
        for (String tag : registeredTags) {
            registry.remove(tag, spec);
        }
        registeredTags.clear();
        spec = null;
    }

    private void shutdownPool() {
        Pool p = pool;
        pool = null;
        if (p != null) {
            // interrupts the running calls, and with virtual threads the calls waiting for their turn
            List<Runnable> queued = getEndpoint().getCamelContext().getExecutorServiceManager().shutdownNow(p.executor());
            if (queued != null) {
                // complete the queued calls, so their callers fail closed now instead of after the timeout
                for (Runnable task : queued) {
                    if (task instanceof Future<?> future) {
                        future.cancel(false);
                    }
                }
            }
        }
    }

    /**
     * The pool of the route and its bounds. slots: admission, held by a call from its submission until the route ends,
     * also after its caller gave up, or until the pool drops it from its queue when it was cancelled before it ran.
     * running: held while the route runs; with platform threads the pool size already bounds it, with virtual threads a
     * call waits for it on its own thread, which is the queue.
     */
    record Pool(ExecutorService executor, int capacity, Semaphore slots, Semaphore running) {

        boolean isShutdown() {
            return executor.isShutdown();
        }

        /**
         * Submits the task, rejected at once when no slot is free. A call that does not reach the route by the deadline
         * ({@link System#nanoTime()}) fails with a {@link TimeoutException}.
         */
        <T> Future<T> submit(Callable<T> task, long deadline) {
            if (!slots.tryAcquire()) {
                throw new RejectedExecutionException("no free slot");
            }
            // the slot is released exactly once, whichever path gets there first
            AtomicBoolean released = new AtomicBoolean();
            Runnable release = () -> {
                if (released.compareAndSet(false, true)) {
                    slots.release();
                }
            };
            FutureTask<T> future = new FutureTask<>(() -> {
                try {
                    return runInTurn(task, deadline);
                } finally {
                    // released before its caller sees the result
                    release.run();
                }
            }) {
                @Override
                public void run() {
                    // a call cancelled while queued does not run: its slot is released when the pool takes it from its
                    // queue, so the queue never grows beyond the bound while the routes hold all threads
                    try {
                        super.run();
                    } finally {
                        release.run();
                    }
                }
            };
            try {
                executor.execute(future);
            } catch (Throwable e) {
                // Throwable on purpose: the slot is released also on an Error (e.g. OutOfMemoryError when the pool
                // cannot start a thread). The task may already be queued: cancel it so it never runs the route later
                future.cancel(false);
                release.run();
                throw e;
            }
            return future;
        }

        private <T> T runInTurn(Callable<T> task, long deadline) throws Exception {
            try {
                // the deadline first: a late call never starts the route, also when a thread is free
                long remaining = deadline - System.nanoTime();
                if (remaining <= 0 || !running.tryAcquire(remaining, TimeUnit.NANOSECONDS)) {
                    throw new AdmissionTimeoutException();
                }
            } catch (InterruptedException e) {
                // the route stopped, or the caller gave up, while the call waited for its turn
                Thread.currentThread().interrupt();
                throw new RejectedExecutionException("stopped before the call reached the route", e);
            }
            try {
                return task.call();
            } finally {
                running.release();
            }
        }
    }

    /**
     * The call did not reach the route by its deadline; a {@link TimeoutException} of the route itself is a failure.
     */
    static final class AdmissionTimeoutException extends TimeoutException {
        AdmissionTimeoutException() {
            super("timed out before the call reached the route");
        }
    }
}
