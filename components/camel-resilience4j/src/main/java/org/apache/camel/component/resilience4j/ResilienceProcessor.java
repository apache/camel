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
package org.apache.camel.component.resilience4j;

import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.Callable;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;
import java.util.concurrent.CompletionStage;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeoutException;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicLong;
import java.util.concurrent.locks.Lock;
import java.util.concurrent.locks.ReentrantLock;
import java.util.function.Function;
import java.util.function.Predicate;
import java.util.function.Supplier;

import io.github.resilience4j.bulkhead.Bulkhead;
import io.github.resilience4j.bulkhead.BulkheadConfig;
import io.github.resilience4j.bulkhead.BulkheadFullException;
import io.github.resilience4j.bulkhead.BulkheadRegistry;
import io.github.resilience4j.circuitbreaker.CallNotPermittedException;
import io.github.resilience4j.circuitbreaker.CircuitBreaker;
import io.github.resilience4j.circuitbreaker.CircuitBreakerConfig;
import io.github.resilience4j.circuitbreaker.CircuitBreakerRegistry;
import io.github.resilience4j.timelimiter.TimeLimiter;
import io.github.resilience4j.timelimiter.TimeLimiterConfig;
import io.github.resilience4j.timelimiter.TimeLimiterRegistry;
import org.apache.camel.AsyncCallback;
import org.apache.camel.AsyncProcessor;
import org.apache.camel.CamelContext;
import org.apache.camel.CamelContextAware;
import org.apache.camel.Exchange;
import org.apache.camel.ExchangePropertyKey;
import org.apache.camel.Navigate;
import org.apache.camel.Processor;
import org.apache.camel.Route;
import org.apache.camel.RuntimeExchangeException;
import org.apache.camel.Suspendable;
import org.apache.camel.Traceable;
import org.apache.camel.api.management.ManagedAttribute;
import org.apache.camel.api.management.ManagedOperation;
import org.apache.camel.api.management.ManagedResource;
import org.apache.camel.processor.BaseProcessorSupport;
import org.apache.camel.processor.PooledExchangeTask;
import org.apache.camel.processor.PooledExchangeTaskFactory;
import org.apache.camel.processor.PooledTaskFactory;
import org.apache.camel.processor.PrototypeTaskFactory;
import org.apache.camel.spi.IdAware;
import org.apache.camel.spi.ProcessorExchangeFactory;
import org.apache.camel.spi.RouteIdAware;
import org.apache.camel.spi.ThreadPoolProfile;
import org.apache.camel.spi.UnitOfWork;
import org.apache.camel.support.AsyncProcessorConverterHelper;
import org.apache.camel.support.EventHelper;
import org.apache.camel.support.ExchangeHelper;
import org.apache.camel.support.PluginHelper;
import org.apache.camel.support.UnitOfWorkHelper;
import org.apache.camel.support.service.ServiceHelper;
import org.apache.camel.util.ObjectHelper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Implementation of Circuit Breaker EIP using resilience4j.
 */
@ManagedResource(description = "Managed Resilience Processor")
public class ResilienceProcessor extends BaseProcessorSupport
        implements CamelContextAware, Navigate<Processor>, Traceable, IdAware, RouteIdAware, Suspendable {

    private static final Logger LOG = LoggerFactory.getLogger(ResilienceProcessor.class);

    private CircuitBreakerRegistry circuitBreakerRegistry;
    private TimeLimiterRegistry timeLimiterRegistry;
    private BulkheadRegistry bulkheadRegistry;
    private CircuitBreaker circuitBreaker;
    private boolean createCircuitBreaker = true;
    private CamelContext camelContext;
    private String id;
    private String routeId;
    private final CircuitBreakerConfig circuitBreakerConfig;
    private final BulkheadConfig bulkheadConfig;
    private Bulkhead bulkhead;
    private final TimeLimiterConfig timeLimiterConfig;
    private TimeLimiter timeLimiter;
    private final Processor processor;
    private final Processor fallback;
    private final boolean throwExceptionWhenHalfOpenOrOpenState;
    private final Predicate<Throwable> recordPredicate;
    private final Predicate<Throwable> ignorePredicate;
    private boolean asynchronous;
    private boolean shutdownExecutorService;
    private ExecutorService executorService;
    private ScheduledExecutorService scheduledExecutorService;
    // the scheduler of the timeouts in asynchronous mode, when created by this processor
    private ScheduledExecutorService timeoutScheduler;
    // runs the fallback and the rest of the route after a timeout in asynchronous mode, instead of the timeout thread
    private volatile ExecutorService timeoutContinuation;
    private ProcessorExchangeFactory processorExchangeFactory;
    private PooledExchangeTaskFactory taskFactory;
    private PooledExchangeTaskFactory fallbackTaskFactory;
    // counters for what the circuit breaker metrics do not tell apart
    private final AtomicLong fallbackCalls = new AtomicLong();
    private final AtomicLong timedOutCalls = new AtomicLong();
    private final AtomicLong bulkheadRejectedCalls = new AtomicLong();

    public ResilienceProcessor(CircuitBreakerConfig circuitBreakerConfig, BulkheadConfig bulkheadConfig,
                               TimeLimiterConfig timeLimiterConfig, Processor processor,
                               Processor fallback, boolean throwExceptionWhenHalfOpenOrOpenState,
                               Predicate<Throwable> recordPredicate, Predicate<Throwable> ignorePredicate) {
        this.circuitBreakerConfig = circuitBreakerConfig;
        this.bulkheadConfig = bulkheadConfig;
        this.timeLimiterConfig = timeLimiterConfig;
        this.processor = processor;
        this.fallback = fallback;
        this.throwExceptionWhenHalfOpenOrOpenState = throwExceptionWhenHalfOpenOrOpenState;
        this.recordPredicate = recordPredicate;
        this.ignorePredicate = ignorePredicate;
    }

    @Override
    protected void doBuild() throws Exception {
        ObjectHelper.notNull(camelContext, "CamelContext", this);

        boolean pooled = camelContext.getCamelContextExtension().getExchangeFactory().isPooled();
        if (pooled) {
            int capacity = camelContext.getCamelContextExtension().getExchangeFactory().getCapacity();
            taskFactory = new PooledTaskFactory(getId()) {
                @Override
                public PooledExchangeTask create(Exchange exchange, AsyncCallback callback) {
                    return new CircuitBreakerTask();
                }
            };
            taskFactory.setCapacity(capacity);
            fallbackTaskFactory = new PooledTaskFactory(getId()) {
                @Override
                public PooledExchangeTask create(Exchange exchange, AsyncCallback callback) {
                    return new CircuitBreakerFallbackTask();
                }
            };
            fallbackTaskFactory.setCapacity(capacity);
        } else {
            taskFactory = new PrototypeTaskFactory() {
                @Override
                public PooledExchangeTask create(Exchange exchange, AsyncCallback callback) {
                    return new CircuitBreakerTask();
                }
            };
            fallbackTaskFactory = new PrototypeTaskFactory() {
                @Override
                public PooledExchangeTask create(Exchange exchange, AsyncCallback callback) {
                    return new CircuitBreakerFallbackTask();
                }
            };
        }

        // create a per processor exchange factory
        this.processorExchangeFactory = getCamelContext().getCamelContextExtension()
                .getProcessorExchangeFactory().newProcessorExchangeFactory(this);
        this.processorExchangeFactory.setRouteId(getRouteId());
        this.processorExchangeFactory.setId(getId());

        ServiceHelper.buildService(processorExchangeFactory, taskFactory, fallbackTaskFactory, processor);
    }

    @Override
    protected void doStart() throws Exception {
        if (createCircuitBreaker && circuitBreaker == null) {
            circuitBreaker = circuitBreakerRegistry.circuitBreaker(id, circuitBreakerConfig);
        }
        if (timeLimiterConfig != null) {
            timeLimiter = timeLimiterRegistry.timeLimiter(id, timeLimiterConfig);
        }
        if (bulkheadConfig != null) {
            bulkhead = bulkheadRegistry.bulkhead(id, bulkheadConfig);
        }
        if (asynchronous && timeLimiter != null && scheduledExecutorService == null && timeoutScheduler == null) {
            // the timeouts get their own threads: when they were tasks of the pool that runs the calls, a timeout
            // could not fire while every thread of that pool was blocked in a call, which is what the timeout is for
            // the threads of the default thread pool profile, without its queue limit: the time limiter schedules the
            // timeout after the call was submitted, so a rejected timeout failed an exchange whose call still ran. A
            // timeout stays queued until it fires or is cancelled, and the time limiter cancels it (which removes it
            // from the queue) only when the call succeeds: the queue holds the timeouts of the calls in flight and of
            // the calls that failed within the timeout duration, and the one of a failed call holds its exception
            ThreadPoolProfile profile = new ThreadPoolProfile("CircuitBreakerTimeout");
            profile.setMaxQueueSize(-1);
            timeoutScheduler = camelContext.getExecutorServiceManager().newScheduledThreadPool(this,
                    "CircuitBreakerTimeout", profile);
        }
        if (asynchronous && timeLimiter != null && timeoutContinuation == null) {
            // a cached thread pool, as a fallback that blocks holds its thread: with a bounded pool the next fallbacks
            // would wait behind the blocked ones (with the timeout threads, the next timeouts would)
            timeoutContinuation = camelContext.getExecutorServiceManager().newCachedThreadPool(this,
                    "CircuitBreakerFallback");
        }
        ServiceHelper.startService(processorExchangeFactory, taskFactory, fallbackTaskFactory, processor);
    }

    @Override
    protected void doSuspend() throws Exception {
        // noop - preserve circuit breaker state across suspend/resume
    }

    @Override
    protected void doResume() throws Exception {
        // noop - circuit breaker state was preserved during suspend
    }

    @Override
    protected void doStop() throws Exception {
        // the thread pools are shut down when the route is removed (doShutdown), and not here: the thread pool that
        // runs the calls is created once, with the route, and a route that is stopped is started again with it
        ServiceHelper.stopService(processorExchangeFactory, taskFactory, fallbackTaskFactory, processor);

        if (createCircuitBreaker) {
            circuitBreakerRegistry.remove(id);
            circuitBreaker = null;
        }
        if (timeLimiter != null) {
            timeLimiterRegistry.remove(id);
        }
        if (bulkhead != null) {
            bulkheadRegistry.remove(id);
        }
    }

    @Override
    protected void doShutdown() throws Exception {
        if (shutdownExecutorService && executorService != null) {
            getCamelContext().getExecutorServiceManager().shutdownNow(executorService);
        }
        if (timeoutScheduler != null) {
            getCamelContext().getExecutorServiceManager().shutdownNow(timeoutScheduler);
            timeoutScheduler = null;
        }
        if (timeoutContinuation != null) {
            getCamelContext().getExecutorServiceManager().shutdownNow(timeoutContinuation);
            timeoutContinuation = null;
        }
        ServiceHelper.stopAndShutdownServices(processorExchangeFactory, taskFactory, fallbackTaskFactory, processor);
    }

    @Override
    public CamelContext getCamelContext() {
        return camelContext;
    }

    @Override
    public void setCamelContext(CamelContext camelContext) {
        this.camelContext = camelContext;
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

    public CircuitBreakerRegistry getCircuitBreakerRegistry() {
        return circuitBreakerRegistry;
    }

    public void setCircuitBreakerRegistry(CircuitBreakerRegistry circuitBreakerRegistry) {
        this.circuitBreakerRegistry = circuitBreakerRegistry;
    }

    public TimeLimiterRegistry getTimeLimiterRegistry() {
        return timeLimiterRegistry;
    }

    public void setTimeLimiterRegistry(TimeLimiterRegistry timeLimiterRegistry) {
        this.timeLimiterRegistry = timeLimiterRegistry;
    }

    public BulkheadRegistry getBulkheadRegistry() {
        return bulkheadRegistry;
    }

    public void setBulkheadRegistry(BulkheadRegistry bulkheadRegistry) {
        this.bulkheadRegistry = bulkheadRegistry;
    }

    public CircuitBreaker getCircuitBreaker() {
        return circuitBreaker;
    }

    public void setCircuitBreaker(CircuitBreaker circuitBreaker) {
        this.circuitBreaker = circuitBreaker;
        this.createCircuitBreaker = false;
    }

    public boolean isShutdownExecutorService() {
        return shutdownExecutorService;
    }

    public void setShutdownExecutorService(boolean shutdownExecutorService) {
        this.shutdownExecutorService = shutdownExecutorService;
    }

    public ExecutorService getExecutorService() {
        return executorService;
    }

    public void setExecutorService(ExecutorService executorService) {
        this.executorService = executorService;
    }

    public ScheduledExecutorService getScheduledExecutorService() {
        return scheduledExecutorService;
    }

    public void setScheduledExecutorService(ScheduledExecutorService scheduledExecutorService) {
        this.scheduledExecutorService = scheduledExecutorService;
    }

    @ManagedAttribute(description = "Whether asynchronous (non-blocking) processing is enabled")
    public boolean isAsynchronous() {
        return asynchronous;
    }

    public void setAsynchronous(boolean asynchronous) {
        this.asynchronous = asynchronous;
    }

    @Override
    public String getTraceLabel() {
        return "resilience4j";
    }

    @ManagedAttribute(description = "Returns the current failure rate in percentage.")
    public float getFailureRate() {
        if (circuitBreaker != null) {
            return circuitBreaker.getMetrics().getFailureRate();
        } else {
            return 0;
        }
    }

    @ManagedAttribute(description = "Returns the current percentage of calls which were slower than a certain threshold.")
    public float getSlowCallRate() {
        if (circuitBreaker != null) {
            return circuitBreaker.getMetrics().getSlowCallRate();
        } else {
            return 0;
        }
    }

    @ManagedAttribute(description = "Returns the current total number of calls which were slower than a certain threshold.")
    public int getNumberOfSlowCalls() {
        if (circuitBreaker != null) {
            return circuitBreaker.getMetrics().getNumberOfSlowCalls();
        } else {
            return 0;
        }
    }

    @ManagedAttribute(description = "Returns the current number of successful calls which were slower than a certain threshold.")
    public int getNumberOfSlowSuccessfulCalls() {
        if (circuitBreaker != null) {
            return circuitBreaker.getMetrics().getNumberOfSlowSuccessfulCalls();
        } else {
            return 0;
        }
    }

    @ManagedAttribute(description = "Returns the current number of failed calls which were slower than a certain threshold.")
    public int getNumberOfSlowFailedCalls() {
        if (circuitBreaker != null) {
            return circuitBreaker.getMetrics().getNumberOfSlowFailedCalls();
        } else {
            return 0;
        }
    }

    @ManagedAttribute(description = "Returns the current total number of buffered calls in the ring buffer.")
    public int getNumberOfBufferedCalls() {
        if (circuitBreaker != null) {
            return circuitBreaker.getMetrics().getNumberOfBufferedCalls();
        } else {
            return 0;
        }
    }

    @ManagedAttribute(description = "Returns the current number of failed buffered calls in the ring buffer.")
    public int getNumberOfFailedCalls() {
        if (circuitBreaker != null) {
            return circuitBreaker.getMetrics().getNumberOfFailedCalls();
        } else {
            return 0;
        }
    }

    @ManagedAttribute(description = "Returns the current number of successful buffered calls in the ring buffer")
    public int getNumberOfSuccessfulCalls() {
        if (circuitBreaker != null) {
            return circuitBreaker.getMetrics().getNumberOfSuccessfulCalls();
        } else {
            return 0;
        }
    }

    @ManagedAttribute(description = "Returns the current number of not permitted calls, when the state is OPEN.")
    public long getNumberOfNotPermittedCalls() {
        if (circuitBreaker != null) {
            return circuitBreaker.getMetrics().getNumberOfNotPermittedCalls();
        } else {
            return 0;
        }
    }

    @ManagedAttribute(description = "Returns the number of calls answered by the onFallback (failed, timed out and rejected calls alike).")
    public long getNumberOfFallbackCalls() {
        return fallbackCalls.get();
    }

    @ManagedAttribute(description = "Returns the number of calls that timed out (the circuit breaker counts them as failed calls).")
    public long getNumberOfTimedOutCalls() {
        return timedOutCalls.get();
    }

    @ManagedAttribute(description = "Returns the number of calls rejected because the bulkhead was full (not included in the not permitted calls).")
    public long getNumberOfBulkheadRejectedCalls() {
        return bulkheadRejectedCalls.get();
    }

    @ManagedAttribute(description = "Returns the current state of the circuit breaker")
    public String getCircuitBreakerState() {
        if (circuitBreaker != null) {
            return circuitBreaker.getState().name();
        } else {
            return null;
        }
    }

    @ManagedOperation(description = "Transitions the circuit breaker to CLOSED state and resets the fallback, timed out and bulkhead rejected call counters.")
    public void transitionToCloseState() {
        if (circuitBreaker != null) {
            circuitBreaker.transitionToClosedState();
        }
        fallbackCalls.set(0);
        timedOutCalls.set(0);
        bulkheadRejectedCalls.set(0);
    }

    @ManagedOperation(description = "Transitions the circuit breaker to OPEN state.")
    public void transitionToOpenState() {
        if (circuitBreaker != null) {
            circuitBreaker.transitionToOpenState();
        }
    }

    @ManagedOperation(description = "Transitions the circuit breaker to HALF_OPEN state.")
    public void transitionToHalfOpenState() {
        if (circuitBreaker != null) {
            circuitBreaker.transitionToHalfOpenState();
        }
    }

    @ManagedOperation(description = "Transitions the state machine to a FORCED_OPEN state, stopping state transition, metrics and event publishing.")
    public void transitionToForcedOpenState() {
        if (circuitBreaker != null) {
            circuitBreaker.transitionToForcedOpenState();
        }
    }

    @ManagedAttribute
    public float getCircuitBreakerFailureRateThreshold() {
        return circuitBreakerConfig.getFailureRateThreshold();
    }

    @ManagedAttribute
    public float getCircuitBreakerSlowCallRateThreshold() {
        return circuitBreakerConfig.getSlowCallRateThreshold();
    }

    @ManagedAttribute
    public int getCircuitBreakerMinimumNumberOfCalls() {
        return circuitBreakerConfig.getMinimumNumberOfCalls();
    }

    @ManagedAttribute
    public int getCircuitBreakerPermittedNumberOfCallsInHalfOpenState() {
        return circuitBreakerConfig.getPermittedNumberOfCallsInHalfOpenState();
    }

    @ManagedAttribute
    public int getCircuitBreakerSlidingWindowSize() {
        return circuitBreakerConfig.getSlidingWindowSize();
    }

    @ManagedAttribute
    public String getCircuitBreakerSlidingWindowType() {
        return circuitBreakerConfig.getSlidingWindowType().name();
    }

    @ManagedAttribute
    public long getCircuitBreakerWaitDurationInOpenState() {
        return Duration.ofMillis(circuitBreakerConfig.getWaitIntervalFunctionInOpenState().apply(1)).toMillis();
    }

    @ManagedAttribute
    public boolean isCircuitBreakerTransitionFromOpenToHalfOpenEnabled() {
        return circuitBreakerConfig.isAutomaticTransitionFromOpenToHalfOpenEnabled();
    }

    @ManagedAttribute
    public boolean isCircuitBreakerWritableStackTraceEnabled() {
        return circuitBreakerConfig.isWritableStackTraceEnabled();
    }

    @ManagedAttribute
    public boolean isBulkheadEnabled() {
        return bulkheadConfig != null;
    }

    @ManagedAttribute
    public int getBulkheadMaxConcurrentCalls() {
        if (bulkheadConfig != null) {
            return bulkheadConfig.getMaxConcurrentCalls();
        } else {
            return 0;
        }
    }

    @ManagedAttribute()
    public long getBulkheadMaxWaitDuration() {
        if (bulkheadConfig != null) {
            return bulkheadConfig.getMaxWaitDuration().toMillis();
        } else {
            return 0;
        }
    }

    @ManagedAttribute
    public boolean isTimeoutEnabled() {
        return timeLimiterConfig != null;
    }

    @ManagedAttribute
    public long getTimeoutDuration() {
        if (timeLimiterConfig != null) {
            return timeLimiterConfig.getTimeoutDuration().toMillis();
        } else {
            return 0;
        }
    }

    @Override
    public List<Processor> next() {
        if (!hasNext()) {
            return null;
        }
        List<Processor> answer = new ArrayList<>();
        answer.add(processor);
        if (fallback != null) {
            answer.add(fallback);
        }
        return answer;
    }

    @Override
    public boolean hasNext() {
        return true;
    }

    @Override
    public boolean process(Exchange exchange, AsyncCallback callback) {
        // run this as if we run inside try .. catch so there is no regular
        // Camel error handler
        Object previousTryRouteBlock = exchange.getProperty(ExchangePropertyKey.TRY_ROUTE_BLOCK);
        Object previousHandled = exchange.removeProperty(ExchangePropertyKey.EXCEPTION_HANDLED);
        exchange.setProperty(ExchangePropertyKey.TRY_ROUTE_BLOCK, true);
        AsyncCallback restoreScope = doneSync -> {
            restoreScopeProperty(exchange, ExchangePropertyKey.TRY_ROUTE_BLOCK, previousTryRouteBlock);
            restoreScopeProperty(exchange, ExchangePropertyKey.EXCEPTION_HANDLED, previousHandled);
            callback.done(doneSync);
        };

        if (asynchronous) {
            return processAsync(exchange, restoreScope);
        }
        return processSync(exchange, restoreScope);
    }

    /**
     * Sets the property back to the value of the enclosing scope, or removes it when that scope had none (as
     * {@code TryProcessor} does for a nested doTry).
     */
    private static void restoreScopeProperty(Exchange exchange, ExchangePropertyKey key, Object value) {
        if (value != null) {
            exchange.setProperty(key, value);
        } else {
            exchange.removeProperty(key);
        }
    }

    private boolean processSync(Exchange exchange, AsyncCallback callback) {
        CircuitBreakerFallbackTask fallbackTask = null;
        CircuitBreakerTask task = null;
        try {
            fallbackTask = (CircuitBreakerFallbackTask) fallbackTaskFactory.acquire(exchange, callback);
            task = (CircuitBreakerTask) taskFactory.acquire(exchange, callback);
            // guard to prevent the worker thread from writing results back to the original exchange
            // after a timeout has triggered fallback processing on the caller thread
            ExchangeWriteGuard exchangeWriteGuard = new ExchangeWriteGuard();
            task.exchangeWriteGuard = exchangeWriteGuard;
            fallbackTask.exchangeWriteGuard = exchangeWriteGuard;
            final CircuitBreakerTask ctask = task; // annoying final java thingy!
            // with a bulkhead, the call claims its start, so that a call that timed out before it started is not
            // started later (without a bulkhead, the time limiter cancels the future of the call itself)
            final CallStart callStart = timeLimiter != null && bulkhead != null ? new CallStart() : null;
            final Supplier<Exchange> ftask = callStart != null ? callStart.claiming(ctask) : ctask;
            Callable<Exchange> callable;

            if (timeLimiter != null) {
                Supplier<CompletionStage<Exchange>> stage = () -> ThreadPoolCall.start(ftask, executorService);
                if (bulkhead != null) {
                    // the bulkhead goes inside the time limiter, so the permit is held until the task is done,
                    // and not released when the timeout fires while the task is still running
                    stage = Bulkhead.decorateCompletionStage(bulkhead, callStart.submitting(stage));
                    // on timeout the time limiter cancels the future of the bulkhead, and not the one of the call:
                    // pass the cancel on to a call that has not started yet
                    stage = cancelOnCancel(exchange, stage, callStart);
                }
                final Supplier<CompletionStage<Exchange>> fstage = stage;
                Supplier<CompletableFuture<Exchange>> futureSupplier = () -> fstage.get().toCompletableFuture();
                callable = TimeLimiter.decorateFutureSupplier(timeLimiter, futureSupplier);
            } else {
                callable = task;
                if (bulkhead != null) {
                    callable = Bulkhead.decorateCallable(bulkhead, callable);
                }
            }

            callable = CircuitBreaker.decorateCallable(circuitBreaker, callable);
            if (LOG.isTraceEnabled()) {
                LOG.trace("Processing exchange: {} using circuit breaker: {}", exchange.getExchangeId(), id);
            }
            try {
                Exchange result = callable.call();
                successState(result);
            } catch (Exception e) {
                fallbackTask.apply(e);
            }
        } catch (Exception e) {
            exchange.setException(e);
        } finally {
            if (task != null) {
                taskFactory.release(task);
            }
            if (fallbackTask != null) {
                fallbackTaskFactory.release(fallbackTask);
            }
        }

        if (LOG.isTraceEnabled()) {
            boolean failed = exchange.isFailed();
            LOG.trace("Processing exchange: {} using circuit breaker: {} complete (failed: {})", exchange.getExchangeId(), id,
                    failed);
        }

        callback.done(true);
        return true;
    }

    private boolean processAsync(Exchange exchange, AsyncCallback callback) {
        CircuitBreakerFallbackTask fallbackTask = null;
        try {
            fallbackTask = (CircuitBreakerFallbackTask) fallbackTaskFactory.acquire(exchange, callback);
            ExchangeWriteGuard exchangeWriteGuard = new ExchangeWriteGuard();
            fallbackTask.exchangeWriteGuard = exchangeWriteGuard;

            if (LOG.isTraceEnabled()) {
                LOG.trace("Processing exchange: {} using circuit breaker: {} (async)", exchange.getExchangeId(), id);
            }

            // build the CompletionStage supplier for the main task
            Supplier<CompletionStage<Exchange>> supplier;
            final CallStart callStart = timeLimiter != null ? new CallStart() : null;
            if (timeLimiter != null) {
                // with timeout: submit work to executor so the supplier returns immediately
                // and the TimeLimiter can schedule the timeout check
                supplier = () -> {
                    CompletableFuture<Exchange> future = callStart.submitted(new CompletableFuture<>());
                    executorService.submit(() -> {
                        // a call that timed out before it started is not started: callStart.cancel() claimed it on the
                        // timeout
                        if (callStart.tryStart()) {
                            processTaskAsync(exchange, exchangeWriteGuard, future);
                        }
                    });
                    return future;
                };
            } else {
                // without timeout: run directly on the caller thread
                // if the downstream processor is async, it returns immediately
                supplier = () -> processTaskAsync(exchange, exchangeWriteGuard, new CompletableFuture<>());
            }

            // decorate with resilience4j CompletionStage decorators
            // (the bulkhead inside the time limiter, so the permit is held until the task is done)
            if (bulkhead != null) {
                supplier = Bulkhead.decorateCompletionStage(bulkhead, supplier);
            }
            if (timeLimiter != null) {
                ScheduledExecutorService scheduler
                        = scheduledExecutorService != null ? scheduledExecutorService : timeoutScheduler;
                supplier = TimeLimiter.decorateCompletionStage(timeLimiter, scheduler, supplier);
                if (timeLimiter.getTimeLimiterConfig().shouldCancelRunningFuture()) {
                    // the timeout completes the future, and nothing cancels the call: cancel a call that has not
                    // started yet, as the time limiter does in synchronous mode
                    supplier = cancelOnTimeout(exchange, supplier, callStart);
                }
            }
            supplier = CircuitBreaker.decorateCompletionStage(circuitBreaker, supplier);

            // trigger the chain and handle completion
            final CircuitBreakerFallbackTask fFallbackTask = fallbackTask;
            supplier.get().whenComplete((result, throwable) -> {
                Throwable cause = throwable instanceof CompletionException ? throwable.getCause() : throwable;
                ExecutorService continuation = timeoutContinuation;
                if (cause instanceof TimeoutException && continuation != null) {
                    // a timeout completes the future on a thread of the timeout scheduler: hand the fallback and the
                    // rest of the route to another thread, so a fallback that blocks does not hold the thread that the
                    // next timeouts need
                    try {
                        continuation.execute(() -> completeAsync(exchange, result, cause, fFallbackTask, callback));
                        return;
                    } catch (RejectedExecutionException e) {
                        // the route is being removed: continue on this thread
                        LOG.debug("Continuing exchange: {} on the timeout thread: {}", exchange.getExchangeId(),
                                e.getMessage());
                    }
                }
                completeAsync(exchange, result, cause, fFallbackTask, callback);
            });
            return false;
        } catch (Exception e) {
            // setup failure before the CompletionStage was created
            exchange.setException(e);
            if (fallbackTask != null) {
                fallbackTaskFactory.release(fallbackTask);
            }
            callback.done(true);
            return true;
        }
    }

    private void completeAsync(
            Exchange exchange, Exchange result, Throwable cause, CircuitBreakerFallbackTask fallbackTask,
            AsyncCallback callback) {
        try {
            if (cause != null) {
                fallbackTask.apply(cause);
            } else {
                successState(result);
            }
        } catch (Exception e) {
            exchange.setException(e);
        } finally {
            fallbackTaskFactory.release(fallbackTask);
        }

        if (LOG.isTraceEnabled()) {
            boolean failed = exchange.isFailed();
            LOG.trace("Processing exchange: {} using circuit breaker: {} complete (async, failed: {})",
                    exchange.getExchangeId(), id, failed);
        }

        callback.done(false);
    }

    private void successState(Exchange exchange) {
        exchange.setProperty(ExchangePropertyKey.CIRCUIT_BREAKER_RESPONSE_SUCCESSFUL_EXECUTION, true);
        exchange.setProperty(ExchangePropertyKey.CIRCUIT_BREAKER_RESPONSE_STATE, circuitBreaker.getState().name());
    }

    private Exchange processTask(Exchange exchange, ExchangeWriteGuard exchangeWriteGuard) {
        String state = circuitBreaker.getState().name();

        Exchange copy = null;
        UnitOfWork uow = null;
        Throwable cause;
        try {
            if (LOG.isTraceEnabled()) {
                LOG.trace("Processing exchange: {} using circuit breaker ({}):{} with processor: {}",
                        exchange.getExchangeId(), state, id, processor);
            }
            // prepare a copy of exchange so downstream processors don't
            // cause side-effects if they mutate the exchange
            // in case timeout processing and continue with the fallback etc
            copy = processorExchangeFactory.createCorrelatedCopy(exchange, false);
            if (copy.getUnitOfWork() != null) {
                uow = copy.getUnitOfWork();
            } else {
                // prepare uow on copy
                uow = PluginHelper.getUnitOfWorkFactory(copy.getContext()).createUnitOfWork(copy);
                copy.getExchangeExtension().setUnitOfWork(uow);
                // the copy must be starting from the route where its copied from
                Route route = ExchangeHelper.getRoute(exchange);
                if (route != null) {
                    uow.pushRoute(route);
                }
            }

            // process the processor until its fully done
            processor.process(copy);

            // handle the processing result, but only write back if the fallback has not taken over
            if (exchangeWriteGuard.tryClaimForWriteBack()) {
                try {
                    if (copy.getException() != null) {
                        exchange.setException(copy.getException());
                    } else {
                        // copy the result as its regarded as success
                        ExchangeHelper.copyResults(exchange, copy);
                        exchange.setProperty(ExchangePropertyKey.CIRCUIT_BREAKER_RESPONSE_SUCCESSFUL_EXECUTION, true);
                        exchange.setProperty(ExchangePropertyKey.CIRCUIT_BREAKER_RESPONSE_FROM_FALLBACK, false);
                    }
                } finally {
                    exchangeWriteGuard.writeBackDone();
                }
            }
        } catch (Exception e) {
            if (exchangeWriteGuard.tryClaimForWriteBack()) {
                try {
                    exchange.setException(e);
                } finally {
                    exchangeWriteGuard.writeBackDone();
                }
            }
        } finally {
            // must done uow
            UnitOfWorkHelper.doneUow(uow, copy);
            // remember any thrown exception
            cause = exchange.getException();
        }

        // and release correlated copy back in pool
        if (copy != null) {
            processorExchangeFactory.release(copy);
        }

        if (cause != null) {
            // throw exception so resilient4j know it was a failure
            throw RuntimeExchangeException.wrapRuntimeException(cause);
        }
        return exchange;
    }

    private CompletableFuture<Exchange> processTaskAsync(
            Exchange exchange, ExchangeWriteGuard exchangeWriteGuard, CompletableFuture<Exchange> future) {
        String state = circuitBreaker.getState().name();

        Exchange copy = null;
        UnitOfWork uow = null;
        try {
            if (LOG.isTraceEnabled()) {
                LOG.trace("Processing exchange: {} using circuit breaker ({}):{} with processor: {} (async)",
                        exchange.getExchangeId(), state, id, processor);
            }
            copy = processorExchangeFactory.createCorrelatedCopy(exchange, false);
            if (copy.getUnitOfWork() != null) {
                uow = copy.getUnitOfWork();
            } else {
                uow = PluginHelper.getUnitOfWorkFactory(copy.getContext()).createUnitOfWork(copy);
                copy.getExchangeExtension().setUnitOfWork(uow);
                Route route = ExchangeHelper.getRoute(exchange);
                if (route != null) {
                    uow.pushRoute(route);
                }
            }

            final Exchange fCopy = copy;
            final UnitOfWork fUow = uow;
            AsyncProcessor asyncProcessor = AsyncProcessorConverterHelper.convert(processor);
            asyncProcessor.process(copy, doneSync -> {
                try {
                    if (exchangeWriteGuard.tryClaimForWriteBack()) {
                        try {
                            if (fCopy.getException() != null) {
                                exchange.setException(fCopy.getException());
                            } else {
                                ExchangeHelper.copyResults(exchange, fCopy);
                                exchange.setProperty(ExchangePropertyKey.CIRCUIT_BREAKER_RESPONSE_SUCCESSFUL_EXECUTION,
                                        true);
                                exchange.setProperty(ExchangePropertyKey.CIRCUIT_BREAKER_RESPONSE_FROM_FALLBACK, false);
                            }
                        } finally {
                            exchangeWriteGuard.writeBackDone();
                        }
                    }
                } catch (Exception e) {
                    if (exchangeWriteGuard.tryClaimForWriteBack()) {
                        try {
                            exchange.setException(e);
                        } finally {
                            exchangeWriteGuard.writeBackDone();
                        }
                    }
                } finally {
                    UnitOfWorkHelper.doneUow(fUow, fCopy);
                    processorExchangeFactory.release(fCopy);
                }

                Throwable cause = exchange.getException();
                if (cause != null) {
                    future.completeExceptionally(cause);
                } else {
                    future.complete(exchange);
                }
            });
        } catch (Exception e) {
            // cleanup on failure to set up async processing
            if (copy != null) {
                UnitOfWorkHelper.doneUow(uow, copy);
                processorExchangeFactory.release(copy);
            }
            future.completeExceptionally(e);
        }
        return future;
    }

    /**
     * Asynchronous mode: cancels the call when the time limiter completes the future with a timeout.
     */
    private static Supplier<CompletionStage<Exchange>> cancelOnTimeout(
            Exchange exchange, Supplier<CompletionStage<Exchange>> supplier, CallStart callStart) {
        return () -> supplier.get().whenComplete((result, throwable) -> {
            Throwable cause = throwable instanceof CompletionException ? throwable.getCause() : throwable;
            if (cause instanceof TimeoutException) {
                cancelCall(exchange, callStart);
            }
        });
    }

    /**
     * Synchronous mode with a bulkhead: cancels the call when the time limiter cancels the future of the bulkhead (it
     * does so on timeout, when timeoutCancelRunningFuture is true).
     */
    private static Supplier<CompletionStage<Exchange>> cancelOnCancel(
            Exchange exchange, Supplier<CompletionStage<Exchange>> supplier, CallStart callStart) {
        return () -> {
            CompletableFuture<Exchange> future = supplier.get().toCompletableFuture();
            future.whenComplete((result, throwable) -> {
                if (future.isCancelled()) {
                    cancelCall(exchange, callStart);
                }
            });
            return future;
        };
    }

    private static void cancelCall(Exchange exchange, CallStart callStart) {
        if (callStart.cancel()) {
            LOG.debug("Exchange: {} timed out before its call started: the call is not started", exchange.getExchangeId());
        }
    }

    /**
     * The start of one call on the thread pool, when the caller may give up on the call (on timeout) before a thread of
     * the pool starts it. The thread that starts the call and the caller that cancels it both claim the call, and only
     * one of them gets it: a call that has started is not cancelled (nor interrupted) and keeps its bulkhead permit
     * until it is done, and a call that is cancelled is never started. Cancelling completes the future of the call at
     * once, which releases its bulkhead permit.
     */
    private static final class CallStart {
        private final AtomicBoolean claimed = new AtomicBoolean();
        private volatile CompletableFuture<Exchange> future;

        /**
         * Records the future of the call, which {@link #cancel()} completes.
         */
        CompletableFuture<Exchange> submitted(CompletableFuture<Exchange> future) {
            this.future = future;
            return future;
        }

        Supplier<CompletionStage<Exchange>> submitting(Supplier<CompletionStage<Exchange>> stage) {
            return () -> submitted(stage.get().toCompletableFuture());
        }

        /**
         * The task of the call, which runs only if it claims the call first (else it returns null, to a future that is
         * already cancelled).
         */
        Supplier<Exchange> claiming(Supplier<Exchange> task) {
            return () -> tryStart() ? task.get() : null;
        }

        /**
         * Claims the call for its start.
         *
         * @return true to start the call, false if it was cancelled
         */
        boolean tryStart() {
            return claimed.compareAndSet(false, true);
        }

        /**
         * Cancels the call if it has not started.
         *
         * @return true if the call was cancelled, false if it had started (or was not submitted)
         */
        boolean cancel() {
            CompletableFuture<Exchange> f = future;
            if (f != null && claimed.compareAndSet(false, true)) {
                f.cancel(false);
                return true;
            }
            return false;
        }
    }

    /**
     * Makes the write-back of the task and the takeover by the caller (the fallback, or the timeout exception) mutually
     * exclusive, for one call. The task writes its result only if it claims the exchange before the caller. The caller
     * always writes: if it takes over while the write-back of the task is in progress, it waits until that is done, and
     * then works on the exchange that holds the result of the task.
     */
    private static final class ExchangeWriteGuard {
        private final Lock lock = new ReentrantLock();
        private boolean claimed;

        /**
         * Claims the exchange for the write-back of the task. When this returns true, the lock is held until
         * {@link #writeBackDone()} is called.
         */
        boolean tryClaimForWriteBack() {
            lock.lock();
            if (claimed) {
                lock.unlock();
                return false;
            }
            claimed = true;
            return true;
        }

        /**
         * Ends the write-back of the task, after {@link #tryClaimForWriteBack()} returned true. Must be called in a
         * {@code finally} block, as the lock stays held until then.
         */
        void writeBackDone() {
            lock.unlock();
        }

        /**
         * Claims the exchange for the caller. This always succeeds; it waits for a write-back of the task that is in
         * progress, and stops the task from writing afterwards.
         */
        void claim() {
            lock.lock();
            try {
                claimed = true;
            } finally {
                lock.unlock();
            }
        }
    }

    private final class CircuitBreakerTask implements PooledExchangeTask, Callable<Exchange>, Supplier<Exchange> {

        private Exchange exchange;
        private ExchangeWriteGuard exchangeWriteGuard;

        @Override
        public void prepare(Exchange exchange, AsyncCallback callback) {
            this.exchange = exchange;
            // callback not in use
        }

        @Override
        public void reset() {
            this.exchange = null;
            this.exchangeWriteGuard = null;
        }

        @Override
        public void run() {
            // not in use
        }

        @Override
        public Exchange call() throws Exception {
            // this task is either use as callable or supplier
            // therefore we must call process task before returning the response
            return processTask(exchange, exchangeWriteGuard);
        }

        @Override
        public Exchange get() {
            // this task is either use as callable or supplier
            // therefore we must call process task before returning the response
            return processTask(exchange, exchangeWriteGuard);
        }
    }

    /**
     * A call of the synchronous mode with a timeout, run on the thread pool, as {@code CompletableFuture.supplyAsync}
     * does: a call that is cancelled before it starts is skipped. The time limiter cancels the call when it times out,
     * and a call cancelled while it waits in the queue of a {@link ThreadPoolExecutor} is also removed from the queue,
     * so the calls that timed out do not take the queue slots of the next calls until a thread is free to skip them.
     */
    private static final class ThreadPoolCall extends CompletableFuture<Exchange> implements Runnable {

        private final Supplier<Exchange> task;
        private final ThreadPoolExecutor threadPool;

        private ThreadPoolCall(Supplier<Exchange> task, ThreadPoolExecutor threadPool) {
            this.task = task;
            this.threadPool = threadPool;
        }

        /**
         * Submits the call; throws {@code RejectedExecutionException} when the thread pool rejects it (the thread pool
         * that Camel creates rejects a call when all its threads are busy and its queue is full).
         */
        static ThreadPoolCall start(Supplier<Exchange> task, ExecutorService executorService) {
            ThreadPoolCall call = new ThreadPoolCall(
                    task, executorService instanceof ThreadPoolExecutor tpe ? tpe : null);
            executorService.execute(call);
            return call;
        }

        @Override
        public void run() {
            if (!isDone()) {
                try {
                    complete(task.get());
                } catch (Throwable e) {
                    completeExceptionally(e);
                }
            }
        }

        @Override
        public boolean cancel(boolean mayInterruptIfRunning) {
            boolean cancelled = super.cancel(mayInterruptIfRunning);
            if (cancelled && threadPool != null) {
                threadPool.remove(this);
            }
            return cancelled;
        }
    }

    private final class CircuitBreakerFallbackTask implements PooledExchangeTask, Function<Throwable, Exchange> {

        private Exchange exchange;
        private ExchangeWriteGuard exchangeWriteGuard;

        @Override
        public void prepare(Exchange exchange, AsyncCallback callback) {
            this.exchange = exchange;
            // callback not in use
        }

        @Override
        public void reset() {
            this.exchange = null;
            this.exchangeWriteGuard = null;
        }

        @Override
        public void run() {
            // not in use
        }

        @Override
        public Exchange apply(Throwable throwable) {
            // prevent the worker thread from writing results back to the original exchange (waits for a
            // write-back that the worker has already started)
            if (exchangeWriteGuard != null) {
                exchangeWriteGuard.claim();
            }

            String state = circuitBreaker.getState().name();
            exchange.setProperty(ExchangePropertyKey.CIRCUIT_BREAKER_RESPONSE_STATE, state);

            if (ObjectHelper.getVirtualMachineError(throwable) != null) {
                // a VirtualMachineError fails the exchange: Camel does not recover from it with a fallback, nor ignore
                // it (CAMEL-27515)
                exchange.setProperty(ExchangePropertyKey.CIRCUIT_BREAKER_RESPONSE_SUCCESSFUL_EXECUTION, false);
                exchange.setProperty(ExchangePropertyKey.CIRCUIT_BREAKER_RESPONSE_FROM_FALLBACK, false);
                exchange.setProperty(ExchangePropertyKey.CIRCUIT_BREAKER_RESPONSE_SHORT_CIRCUITED, false);
                exchange.setException(throwable);
                return exchange;
            }

            // resilience4j's own rejection and timeout exceptions are not application exceptions to record or ignore
            // (in asynchronous mode with a timeout, a TimeoutException thrown by the route cannot be told apart from
            // the time limiter's own)
            boolean resilienceException = throwable instanceof CallNotPermittedException
                    || throwable instanceof BulkheadFullException
                    || (timeLimiter != null && throwable instanceof TimeoutException);

            // check again if we should ignore or not record the throw exception as a failure
            if (!resilienceException && ignorePredicate != null && ignorePredicate.test(throwable)) {
                if (LOG.isTraceEnabled()) {
                    LOG.trace("Processing exchange: {} recover task using circuit breaker ({}):{} ignored exception: {}",
                            exchange.getExchangeId(), state, id, throwable);
                }
                // exception should be ignored
                exchange.setProperty(ExchangePropertyKey.CIRCUIT_BREAKER_RESPONSE_SUCCESSFUL_EXECUTION, false);
                exchange.setProperty(ExchangePropertyKey.CIRCUIT_BREAKER_RESPONSE_FROM_FALLBACK, false);
                exchange.setProperty(ExchangePropertyKey.CIRCUIT_BREAKER_RESPONSE_SHORT_CIRCUITED, false);
                exchange.setProperty(ExchangePropertyKey.CIRCUIT_BREAKER_RESPONSE_IGNORED, true);
                exchange.setException(null);
                return exchange;
            }
            if (!resilienceException && recordPredicate != null && !recordPredicate.test(throwable)) {
                if (LOG.isTraceEnabled()) {
                    LOG.trace("Processing exchange: {} recover task using circuit breaker ({}):{} success exception: {}",
                            exchange.getExchangeId(), state, id, throwable);
                }
                // exception is a success
                exchange.setProperty(ExchangePropertyKey.CIRCUIT_BREAKER_RESPONSE_SUCCESSFUL_EXECUTION, true);
                exchange.setProperty(ExchangePropertyKey.CIRCUIT_BREAKER_RESPONSE_FROM_FALLBACK, false);
                exchange.setProperty(ExchangePropertyKey.CIRCUIT_BREAKER_RESPONSE_SHORT_CIRCUITED, false);
                exchange.setException(null);
                return exchange;
            }

            if (LOG.isTraceEnabled()) {
                LOG.trace("Processing exchange: {} recover task using circuit breaker ({}):{} failed exception: {}",
                        exchange.getExchangeId(), state, id, throwable);
            }

            if (fallback == null) {
                if (throwable instanceof TimeoutException) {
                    // the circuit breaker triggered a timeout (and there is no
                    // fallback) so lets mark the exchange as failed
                    timedOutCalls.incrementAndGet();
                    exchange.setProperty(ExchangePropertyKey.CIRCUIT_BREAKER_RESPONSE_SUCCESSFUL_EXECUTION, false);
                    exchange.setProperty(ExchangePropertyKey.CIRCUIT_BREAKER_RESPONSE_FROM_FALLBACK, false);
                    exchange.setProperty(ExchangePropertyKey.CIRCUIT_BREAKER_RESPONSE_SHORT_CIRCUITED, false);
                    exchange.setProperty(ExchangePropertyKey.CIRCUIT_BREAKER_RESPONSE_TIMED_OUT, true);
                    exchange.setException(throwable);
                    return exchange;
                } else if (throwable instanceof CallNotPermittedException) {
                    // the circuit breaker triggered a call rejected
                    exchange.setProperty(ExchangePropertyKey.CIRCUIT_BREAKER_RESPONSE_SUCCESSFUL_EXECUTION, false);
                    exchange.setProperty(ExchangePropertyKey.CIRCUIT_BREAKER_RESPONSE_FROM_FALLBACK, false);
                    exchange.setProperty(ExchangePropertyKey.CIRCUIT_BREAKER_RESPONSE_SHORT_CIRCUITED, true);
                    exchange.setProperty(ExchangePropertyKey.CIRCUIT_BREAKER_RESPONSE_REJECTED, true);
                    if (throwExceptionWhenHalfOpenOrOpenState) {
                        exchange.setException(throwable);
                    }
                    return exchange;
                } else if (throwable instanceof BulkheadFullException) {
                    // the circuit breaker bulkhead is full
                    bulkheadRejectedCalls.incrementAndGet();
                    exchange.setProperty(ExchangePropertyKey.CIRCUIT_BREAKER_RESPONSE_SUCCESSFUL_EXECUTION, false);
                    exchange.setProperty(ExchangePropertyKey.CIRCUIT_BREAKER_RESPONSE_FROM_FALLBACK, false);
                    exchange.setProperty(ExchangePropertyKey.CIRCUIT_BREAKER_RESPONSE_SHORT_CIRCUITED, true);
                    exchange.setProperty(ExchangePropertyKey.CIRCUIT_BREAKER_RESPONSE_REJECTED, true);
                    exchange.setException(throwable);
                    return exchange;
                } else {
                    // other kind of exception
                    exchange.setProperty(ExchangePropertyKey.CIRCUIT_BREAKER_RESPONSE_SUCCESSFUL_EXECUTION, false);
                    exchange.setProperty(ExchangePropertyKey.CIRCUIT_BREAKER_RESPONSE_FROM_FALLBACK, false);
                    exchange.setProperty(ExchangePropertyKey.CIRCUIT_BREAKER_RESPONSE_SHORT_CIRCUITED, true);
                    exchange.setProperty(ExchangePropertyKey.CIRCUIT_BREAKER_RESPONSE_REJECTED, true);
                    exchange.setException(throwable);
                    return exchange;
                }
            }

            // fallback route is handling the exception so its short-circuited
            exchange.setProperty(ExchangePropertyKey.CIRCUIT_BREAKER_RESPONSE_SUCCESSFUL_EXECUTION, false);
            exchange.setProperty(ExchangePropertyKey.CIRCUIT_BREAKER_RESPONSE_FROM_FALLBACK, true);
            exchange.setProperty(ExchangePropertyKey.CIRCUIT_BREAKER_RESPONSE_SHORT_CIRCUITED, true);
            // rejected means the call was never attempted (breaker open or bulkhead full),
            // so the fallback can tell that apart from a call that was made and failed
            boolean rejected = throwable instanceof CallNotPermittedException || throwable instanceof BulkheadFullException;
            exchange.setProperty(ExchangePropertyKey.CIRCUIT_BREAKER_RESPONSE_REJECTED, rejected);
            fallbackCalls.incrementAndGet();
            if (throwable instanceof BulkheadFullException) {
                bulkheadRejectedCalls.incrementAndGet();
            }
            if (throwable instanceof TimeoutException) {
                timedOutCalls.incrementAndGet();
                exchange.setProperty(ExchangePropertyKey.CIRCUIT_BREAKER_RESPONSE_TIMED_OUT, true);
            }

            // store the last to endpoint as the failure endpoint
            if (exchange.getProperty(ExchangePropertyKey.FAILURE_ENDPOINT) == null) {
                exchange.setProperty(ExchangePropertyKey.FAILURE_ENDPOINT,
                        exchange.getProperty(ExchangePropertyKey.TO_ENDPOINT));
            }
            // give the rest of the pipeline another chance
            exchange.setProperty(ExchangePropertyKey.EXCEPTION_HANDLED, true);
            // use the guard-level throwable for EXCEPTION_CAUGHT since the exchange
            // may not have the exception set (e.g. on timeout the exception is thrown
            // by the TimeLimiter on the caller thread, not set on the exchange)
            Throwable caught = exchange.getException() != null ? exchange.getException() : throwable;
            exchange.setProperty(ExchangePropertyKey.EXCEPTION_CAUGHT, caught);
            exchange.setRouteStop(false);
            exchange.setException(null);
            // and we should not be regarded as exhausted as we are in a try ..
            // catch block
            exchange.getExchangeExtension().setRedeliveryExhausted(false);
            // run the fallback processor
            try {
                if (LOG.isTraceEnabled()) {
                    LOG.trace("Processing exchange: {} using circuit breaker ({}):{} with fallback: {}",
                            exchange.getExchangeId(), state, id, fallback);
                }
                // the failure is handled by the fallback: say so with the events a doCatch emits, so the error
                // registry (camel get errors, the dev console) records a recovered failure as handled (CAMEL-24863)
                EventHelper.notifyExchangeFailureHandling(exchange.getContext(), exchange, fallback, false, null);
                // process the fallback until its fully done
                fallback.process(exchange);
                if (exchange.getException() == null) {
                    EventHelper.notifyExchangeFailureHandled(exchange.getContext(), exchange, fallback, false, null);
                }
            } catch (Throwable e) {
                exchange.setException(e);
            }

            return exchange;
        }
    }
}
