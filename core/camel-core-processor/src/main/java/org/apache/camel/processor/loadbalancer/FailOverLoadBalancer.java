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
package org.apache.camel.processor.loadbalancer;

import java.util.List;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

import org.apache.camel.AsyncCallback;
import org.apache.camel.AsyncProcessor;
import org.apache.camel.CamelContext;
import org.apache.camel.CamelContextAware;
import org.apache.camel.Exchange;
import org.apache.camel.RouteStoppingException;
import org.apache.camel.Traceable;
import org.apache.camel.support.ExchangeHelper;
import org.apache.camel.util.ObjectHelper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * This FailOverLoadBalancer will failover to use next processor when an exception occurred
 * <p>
 * This implementation mirrors the logic from the {@link org.apache.camel.processor.Pipeline} in the async variation as
 * the failover load balancer is a specialized pipeline. So the trick is to keep doing the same as the pipeline to
 * ensure it works the same and the async routing engine is flawless.
 */
public class FailOverLoadBalancer extends LoadBalancerSupport implements Traceable, CamelContextAware {

    private static final Logger LOG = LoggerFactory.getLogger(FailOverLoadBalancer.class);
    static final long DEFAULT_ROUND_ROBIN_DELAY = 1000L;

    private final List<Class<?>> exceptions;
    private CamelContext camelContext;
    private boolean roundRobin;
    private boolean sticky;
    private int maximumFailoverAttempts = -1;
    private volatile ScheduledExecutorService executorService;

    // stateful statistics
    private final AtomicInteger counter = new AtomicInteger(-1);
    private final AtomicInteger lastGoodIndex = new AtomicInteger(-1);
    private final ExceptionFailureStatistics statistics = new ExceptionFailureStatistics();

    public FailOverLoadBalancer() {
        this.exceptions = null;
    }

    public FailOverLoadBalancer(List<Class<?>> exceptions) {
        this.exceptions = exceptions;

        // validate its all exception types
        for (Class<?> type : exceptions) {
            if (!ObjectHelper.isAssignableFrom(Throwable.class, type)) {
                throw new IllegalArgumentException("Class is not an instance of Throwable: " + type);
            }
        }

        statistics.init(exceptions);
    }

    @Override
    public CamelContext getCamelContext() {
        return camelContext;
    }

    @Override
    public void setCamelContext(CamelContext camelContext) {
        this.camelContext = camelContext;
    }

    public int getLastGoodIndex() {
        return lastGoodIndex.get();
    }

    public List<Class<?>> getExceptions() {
        return exceptions;
    }

    public boolean isRoundRobin() {
        return roundRobin;
    }

    public void setRoundRobin(boolean roundRobin) {
        this.roundRobin = roundRobin;
    }

    public boolean isSticky() {
        return sticky;
    }

    public void setSticky(boolean sticky) {
        this.sticky = sticky;
    }

    public int getMaximumFailoverAttempts() {
        return maximumFailoverAttempts;
    }

    public void setMaximumFailoverAttempts(int maximumFailoverAttempts) {
        this.maximumFailoverAttempts = maximumFailoverAttempts;
    }

    /**
     * Should the given failed Exchange failover?
     *
     * @param  exchange the exchange that failed
     * @return          <code>true</code> to failover
     */
    protected boolean shouldFailOver(Exchange exchange) {
        if (exchange == null) {
            return false;
        }

        boolean answer = false;

        if (exchange.getException() != null) {
            VirtualMachineError fatal = ObjectHelper.getVirtualMachineError(exchange.getException());
            if (fatal != null) {
                // a VirtualMachineError only fails over when the failover names it or a supertype, as a Java catch:
                // Camel does not recover from it on its own (CAMEL-27515)
                answer = exceptions != null && exceptions.stream().anyMatch(type -> type.isInstance(fatal));
            } else if (exceptions == null || exceptions.isEmpty()) {
                // always failover if no exceptions defined
                answer = true;
            } else {
                answer = matchesException(exchange.getException());
            }

            if (answer) {
                // record the failure in the statistics
                statistics.onHandledFailure(exchange.getException());
            }
        }

        if (LOG.isTraceEnabled()) {
            LOG.trace("Should failover: {} for exchangeId: {}", answer, exchange.getExchangeId());
        }

        return answer;
    }

    /**
     * Whether the exception, or one of its causes, is one of the exceptions to failover on. Suppressed exceptions (such
     * as an exception thrown in a doFinally block) are not matched, the same as onException and doCatch.
     */
    private boolean matchesException(Throwable exception) {
        // walk the caused by hierarchy
        for (Throwable throwable : ObjectHelper.createExceptionIterable(exception)) {
            for (Class<?> type : exceptions) {
                if (type.isInstance(throwable)) {
                    return true;
                }
            }
        }
        return false;
    }

    @Override
    public boolean isRunAllowed() {
        // determine if we can still run, or the camel context is forcing a shutdown
        boolean forceShutdown = camelContext.getShutdownStrategy().isForceShutdown();
        if (forceShutdown) {
            LOG.trace("Run not allowed as ShutdownStrategy is forcing shutting down");
        }
        return !forceShutdown && super.isRunAllowed();
    }

    @Override
    public boolean process(final Exchange exchange, final AsyncCallback callback) {
        AsyncProcessor[] processors = doGetProcessors();
        if (processors.length == 0) {
            // no processors but indicate we are done (same as the other load balancers)
            callback.done(false);
            return false;
        }
        exchange.getContext().getCamelContextExtension().getReactiveExecutor()
                .schedule(new State(exchange, callback, processors)::run);
        return false;
    }

    protected class State {

        final Exchange exchange;
        final AsyncCallback callback;
        final AsyncProcessor[] processors;
        int index;
        int attempts;
        // number of endpoints tried for this exchange
        int tried;
        // use a copy of the original exchange before failover to avoid populating side effects
        // directly into the original exchange
        Exchange copy;

        public State(Exchange exchange, AsyncCallback callback, AsyncProcessor[] processors) {
            this.exchange = exchange;
            this.callback = callback;
            this.processors = processors;

            // get the next processor
            if (isSticky()) {
                int idx = lastGoodIndex.get();
                index = Math.max(idx, 0);
            } else if (isRoundRobin()) {
                index = counter.updateAndGet(x -> ++x < processors.length ? x : 0);
            }
            LOG.trace("Failover starting with endpoint index {}", index);
        }

        public void run() {
            if (copy != null && !shouldFailOver(copy)) {
                // remember last good index
                lastGoodIndex.set(index);
                // and copy the current result to original so it will contain this result of this eip
                ExchangeHelper.copyResults(exchange, copy);
                if (LOG.isDebugEnabled()) {
                    LOG.debug("Failover complete for exchangeId: {} >>> {}", exchange.getExchangeId(), exchange);
                }
                callback.done(false);
                return;
            }

            // can we still run
            if (!isRunAllowed()) {
                LOG.trace("Run not allowed, will reject executing exchange: {}", exchange);
                if (exchange.getException() == null) {
                    exchange.setException(new RouteStoppingException("Run is not allowed"));
                }
                // we cannot process so invoke callback
                callback.done(false);
                return;
            }

            if (copy != null) {
                if (isRoundRobin() && maximumFailoverAttempts < 0 && tried >= processors.length) {
                    tried = 0;
                    LOG.debug("All {} failover endpoints failed in this round; waiting {} ms before next round",
                            processors.length, DEFAULT_ROUND_ROBIN_DELAY);
                    if (scheduleRoundRobinRetry(this)) {
                        return;
                    }
                    if (exchange.getException() == null) {
                        exchange.setException(new RouteStoppingException("Run is not allowed"));
                    }
                    callback.done(false);
                    return;
                }

                attempts++;
                // are we exhausted by attempts?
                if (maximumFailoverAttempts > -1 && attempts > maximumFailoverAttempts) {
                    LOG.debug("Breaking out of failover after {} failover attempts", attempts);
                    ExchangeHelper.copyResults(exchange, copy);
                    callback.done(false);
                    return;
                }

                index++;
                counter.incrementAndGet();
            }

            if (index >= processors.length) {
                // out of bounds
                if (isRoundRobin()) {
                    LOG.trace("Failover is round robin enabled and therefore starting from the first endpoint");
                    index = 0;
                    counter.set(0);
                } else if (isSticky() && tried < processors.length) {
                    // sticky mode started from the last known good endpoint, so the endpoints
                    // before it have not been tried yet
                    LOG.trace("Failover is sticky enabled and therefore continuing from the first endpoint");
                    index = 0;
                } else {
                    // no more processors to try
                    LOG.trace("Breaking out of failover as we reached the end of endpoints to use for failover");
                    ExchangeHelper.copyResults(exchange, copy);
                    callback.done(false);
                    return;
                }
            }

            if (isSticky() && !isRoundRobin() && tried >= processors.length) {
                // sticky mode (without round robin) has tried all endpoints once
                LOG.trace("Breaking out of failover as all endpoints have been tried");
                ExchangeHelper.copyResults(exchange, copy);
                callback.done(false);
                return;
            }

            // try again but copy original exchange before we failover
            tried++;
            copy = prepareExchangeForFailover(exchange);
            AsyncProcessor processor = processors[index];

            // process the exchange
            LOG.debug("Processing failover at attempt {} for {}", attempts, copy);
            processor.process(copy, doneSync -> exchange.getContext().getCamelContextExtension().getReactiveExecutor()
                    .schedule(this::run));
        }

    }

    /**
     * Prepares the exchange for failover
     *
     * @param  exchange the exchange
     * @return          a copy of the exchange to use for failover
     */
    protected Exchange prepareExchangeForFailover(Exchange exchange) {
        // use a copy of the exchange to avoid side effects on the original exchange
        return ExchangeHelper.createCopy(exchange, true);
    }

    @Override
    public String getTraceLabel() {
        return "failover";
    }

    public ExceptionFailureStatistics getExceptionFailureStatistics() {
        return statistics;
    }

    public void reset() {
        // reset state
        lastGoodIndex.set(-1);
        counter.set(-1);
        statistics.reset();
    }

    private boolean scheduleRoundRobinRetry(State state) {
        try {
            ScheduledExecutorService service = getOrCreateExecutorService(state.exchange.getContext());
            service.schedule(
                    () -> state.exchange.getContext().getCamelContextExtension().getReactiveExecutor().schedule(state::run),
                    DEFAULT_ROUND_ROBIN_DELAY, TimeUnit.MILLISECONDS);
            return true;
        } catch (RejectedExecutionException e) {
            LOG.trace("Executor service rejected scheduling next failover round; breaking out");
            return false;
        }
    }

    private ScheduledExecutorService getOrCreateExecutorService(CamelContext context) {
        ScheduledExecutorService service = this.executorService;
        if (service == null) {
            synchronized (this) {
                service = this.executorService;
                if (service == null) {
                    CamelContext cc = camelContext != null ? camelContext : context;
                    service = cc.getExecutorServiceManager().newSingleThreadScheduledExecutor(this, "FailoverLoadBalancer");
                    this.executorService = service;
                }
            }
        }
        return service;
    }

    @Override
    protected void doStart() throws Exception {
        super.doStart();

        // reset state
        reset();
    }

    @Override
    protected void doStop() throws Exception {
        ScheduledExecutorService service = this.executorService;
        if (service != null) {
            CamelContext cc = camelContext;
            List<Runnable> pending = cc != null
                    ? cc.getExecutorServiceManager().shutdownNow(service)
                    : service.shutdownNow();
            this.executorService = null;
            for (Runnable task : pending) {
                task.run();
            }
        }
        super.doStop();
    }

}
