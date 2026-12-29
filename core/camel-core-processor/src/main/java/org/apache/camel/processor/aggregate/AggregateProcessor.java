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
package org.apache.camel.processor.aggregate;

import java.io.IOException;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentSkipListSet;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;
import java.util.concurrent.locks.AbstractQueuedSynchronizer;
import java.util.concurrent.locks.Lock;
import java.util.concurrent.locks.ReentrantLock;

import org.apache.camel.AggregationStrategy;
import org.apache.camel.AsyncCallback;
import org.apache.camel.AsyncProcessor;
import org.apache.camel.CamelContext;
import org.apache.camel.CamelContextAware;
import org.apache.camel.CamelExchangeException;
import org.apache.camel.Endpoint;
import org.apache.camel.Exchange;
import org.apache.camel.ExchangePropertyKey;
import org.apache.camel.Expression;
import org.apache.camel.Navigate;
import org.apache.camel.NoSuchEndpointException;
import org.apache.camel.Predicate;
import org.apache.camel.Processor;
import org.apache.camel.ProducerTemplate;
import org.apache.camel.ShutdownRunningTask;
import org.apache.camel.StreamCache;
import org.apache.camel.TimeoutMap;
import org.apache.camel.Traceable;
import org.apache.camel.processor.BaseProcessorSupport;
import org.apache.camel.spi.AggregationRepository;
import org.apache.camel.spi.ExceptionHandler;
import org.apache.camel.spi.IdAware;
import org.apache.camel.spi.InflightRepository;
import org.apache.camel.spi.KeyValueRepository;
import org.apache.camel.spi.OptimisticLockingAggregationRepository;
import org.apache.camel.spi.ReactiveExecutor;
import org.apache.camel.spi.RecoverableAggregationRepository;
import org.apache.camel.spi.RouteIdAware;
import org.apache.camel.spi.ShutdownAware;
import org.apache.camel.spi.StepIdAware;
import org.apache.camel.spi.Synchronization;
import org.apache.camel.support.DefaultExchange;
import org.apache.camel.support.DefaultTimeoutMap;
import org.apache.camel.support.ExchangeHelper;
import org.apache.camel.support.KeyValueAggregationRepository;
import org.apache.camel.support.LRUCacheFactory;
import org.apache.camel.support.LoggingExceptionHandler;
import org.apache.camel.support.NoLock;
import org.apache.camel.support.SynchronizationAdapter;
import org.apache.camel.support.UnitOfWorkHelper;
import org.apache.camel.support.service.ServiceHelper;
import org.apache.camel.util.ObjectHelper;
import org.apache.camel.util.StopWatch;
import org.apache.camel.util.TimeUtils;
import org.apache.camel.util.concurrent.SynchronousExecutorService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * An implementation of the <a href="http://camel.apache.org/aggregator2.html">Aggregator</a> pattern where a batch of
 * messages is processed (up to a maximum amount or until some timeout is reached) and messages for the same correlation
 * key are combined using some kind of {@link AggregationStrategy} (by default the latest message is used) to compress
 * many message exchanges into a smaller number of exchanges.
 * <p>
 * A good example of this is stock market data; you may be receiving 30,000 messages/second, and you may want to
 * throttle it right down so that multiple messages for the same stock are combined (or just the latest message is used
 * and older prices to be discarded). Another idea is to combine line item messages together into a single invoice
 * message.
 */
public class AggregateProcessor extends BaseProcessorSupport
        implements Navigate<Processor>, Traceable, ShutdownAware, IdAware, RouteIdAware, StepIdAware {

    public static final String AGGREGATE_TIMEOUT_CHECKER = "AggregateTimeoutChecker";
    public static final String AGGREGATE_OPTIMISTIC_LOCKING_EXECUTOR = "AggregateOptimisticLockingExecutor";

    public static final String COMPLETED_BY_SIZE = "size";
    public static final String COMPLETED_BY_PREDICATE = "predicate";
    public static final String COMPLETED_BY_CONSUMER = "consumer";
    public static final String COMPLETED_BY_STRATEGY = "strategy";
    public static final String COMPLETED_BY_INTERVAL = "interval";
    public static final String COMPLETED_BY_TIMEOUT = "timeout";
    public static final String COMPLETED_BY_FORCE = "force";

    private static final Logger LOG = LoggerFactory.getLogger(AggregateProcessor.class);
    // set by doOnCompletion on the aggregated exchange of a group that was never stored (completed by its first
    // exchange), and removed by onSubmitCompletion
    private static final String NOT_STORED = "CamelAggregatedNotStored";
    private volatile Lock lock;
    private final AtomicBoolean aggregateRepositoryWarned = new AtomicBoolean();
    private final AtomicBoolean batchSizeWarned = new AtomicBoolean();
    private final CamelContext camelContext;
    private final ReactiveExecutor reactiveExecutor;
    private final AsyncProcessor processor;
    private String id;
    private String routeId;
    private String stepId;
    private AggregationStrategy aggregationStrategy;
    private boolean preCompletion;
    private Expression correlationExpression;
    private AggregateController aggregateController;
    private final ExecutorService executorService;
    private final boolean shutdownExecutorService;
    private OptimisticLockRetryPolicy optimisticLockRetryPolicy = new OptimisticLockRetryPolicy();
    private ScheduledExecutorService timeoutCheckerExecutorService;
    private boolean shutdownTimeoutCheckerExecutorService;
    private ScheduledExecutorService optimisticLockingExecutorService;
    private boolean shutdownOptimisticLockingExecutorService;
    private ScheduledExecutorService recoverService;
    // store correlation key -> exchange id in timeout map
    private TimeoutMap<String, String> timeoutMap;
    private ExceptionHandler exceptionHandler;
    private AggregationRepository aggregationRepository;
    private Map<String, String> closedCorrelationKeys;
    // with optimistic locking: the correlation keys that a completion is closing (it removes the group from the
    // repository, or checks that the key has no group), until they are put in closedCorrelationKeys (correlation key ->
    // number of such completions)
    private final Map<String, Integer> closingCorrelationKeys = new ConcurrentHashMap<>();
    // with optimistic locking: the correlation keys that an exchange is closing on its own (its group was never stored)
    private final Set<String> closingAloneCorrelationKeys = ConcurrentHashMap.newKeySet();
    private final Set<String> batchConsumerCorrelationKeys = new ConcurrentSkipListSet<>();
    private final Set<String> inProgressCompleteExchanges = ConcurrentHashMap.newKeySet();
    private final WaitableInteger inProgressCount = new WaitableInteger();
    private final Set<String> unconfirmedCompleteExchanges = ConcurrentHashMap.newKeySet();
    private final Set<String> inProgressCompleteExchangesForRecoveryTask = ConcurrentHashMap.newKeySet();
    // aggregated exchanges being completed (exchange id -> count): moved to the completed store of a recoverable
    // repository, but not yet registered in inProgressCompleteExchanges by onSubmitCompletion
    private final Map<String, Integer> completingExchanges = new ConcurrentHashMap<>();
    // the references to spooled stream caches that the groups in the repository hold, by correlation key (only when
    // isKeepingReferences, and guarded by the lock)
    private final Map<String, SpooledStreamCaches> groupSpooledStreamCaches = new HashMap<>();
    private final Map<String, RedeliveryData> redeliveryState = new ConcurrentHashMap<>();

    private final AggregateProcessorStatistics statistics = new Statistics();
    private final AtomicLong totalIn = new AtomicLong();
    private final AtomicLong totalCompleted = new AtomicLong();
    private final AtomicLong completedBySize = new AtomicLong();
    private final AtomicLong completedByStrategy = new AtomicLong();
    private final AtomicLong completedByInterval = new AtomicLong();
    private final AtomicLong completedByTimeout = new AtomicLong();
    private final AtomicLong completedByPredicate = new AtomicLong();
    private final AtomicLong completedByBatchConsumer = new AtomicLong();
    private final AtomicLong completedByForce = new AtomicLong();
    private final AtomicLong discarded = new AtomicLong();
    private final AtomicBoolean recoveryInProgress = new AtomicBoolean(false);

    // keep booking about redelivery (the counter is only read and written by the recover task, and the recover checks
    // of two starts of the route do not overlap, see recoveryInProgress)
    private static class RedeliveryData {
        int redeliveryCounter;
    }

    private class Statistics implements AggregateProcessorStatistics {

        private boolean statisticsEnabled = true;

        @Override
        public long getTotalIn() {
            return totalIn.get();
        }

        @Override
        public long getTotalCompleted() {
            return totalCompleted.get();
        }

        @Override
        public long getCompletedBySize() {
            return completedBySize.get();
        }

        @Override
        public long getCompletedByStrategy() {
            return completedByStrategy.get();
        }

        @Override
        public long getCompletedByInterval() {
            return completedByInterval.get();
        }

        @Override
        public long getCompletedByTimeout() {
            return completedByTimeout.get();
        }

        @Override
        public long getCompletedByPredicate() {
            return completedByPredicate.get();
        }

        @Override
        public long getCompletedByBatchConsumer() {
            return completedByBatchConsumer.get();
        }

        @Override
        public long getCompletedByForce() {
            return completedByForce.get();
        }

        @Override
        public long getDiscarded() {
            return discarded.get();
        }

        @Override
        public void reset() {
            totalIn.set(0);
            totalCompleted.set(0);
            completedBySize.set(0);
            completedByStrategy.set(0);
            completedByTimeout.set(0);
            completedByPredicate.set(0);
            completedByInterval.set(0);
            completedByBatchConsumer.set(0);
            completedByForce.set(0);
            discarded.set(0);
        }

        @Override
        public boolean isStatisticsEnabled() {
            return statisticsEnabled;
        }

        @Override
        public void setStatisticsEnabled(boolean statisticsEnabled) {
            this.statisticsEnabled = statisticsEnabled;
        }
    }

    // options
    private boolean ignoreInvalidCorrelationKeys;
    private Integer closeCorrelationKeyOnCompletion;
    private boolean parallelProcessing;
    private boolean optimisticLocking;
    private boolean optimisticLockingSyncRetry;

    // different ways to have completion triggered
    private boolean eagerCheckCompletion;
    private Predicate completionPredicate;
    private long completionTimeout;
    private Expression completionTimeoutExpression;
    private long completionInterval;
    private int completionSize;
    private Expression completionSizeExpression;
    private boolean completionFromBatchConsumer;
    private boolean completionOnNewCorrelationGroup;
    private final AtomicInteger batchConsumerCounter = new AtomicInteger();
    private boolean discardOnCompletionTimeout;
    private boolean discardOnAggregationFailure;
    private boolean forceCompletionOnStop;
    private boolean completeAllOnStop;
    private long completionTimeoutCheckerInterval = 1000;

    private ProducerTemplate deadLetterProducerTemplate;
    private boolean isRecoverableRepository;

    public AggregateProcessor(CamelContext camelContext, AsyncProcessor processor,
                              Expression correlationExpression, AggregationStrategy aggregationStrategy,
                              ExecutorService executorService, boolean shutdownExecutorService) {
        ObjectHelper.notNull(camelContext, "camelContext");
        ObjectHelper.notNull(processor, "processor");
        ObjectHelper.notNull(correlationExpression, "correlationExpression");
        ObjectHelper.notNull(aggregationStrategy, "aggregationStrategy");
        ObjectHelper.notNull(executorService, "executorService");
        this.camelContext = camelContext;
        this.reactiveExecutor = camelContext.getCamelContextExtension().getReactiveExecutor();
        this.processor = processor;
        this.correlationExpression = correlationExpression;
        this.aggregationStrategy = aggregationStrategy;
        this.executorService = executorService;
        this.shutdownExecutorService = shutdownExecutorService;
        this.exceptionHandler = new LoggingExceptionHandler(camelContext, getClass());
    }

    @Override
    public String toString() {
        return id;
    }

    @Override
    public String getTraceLabel() {
        return "aggregate[" + correlationExpression + "]";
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

    public String getRouteId() {
        return routeId;
    }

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
    public boolean process(Exchange exchange, AsyncCallback callback) {
        try {
            return doProcess(exchange, callback);
        } catch (Exception e) {
            exchange.setException(e);
            callback.done(true);
            return true;
        }
    }

    protected boolean doProcess(Exchange exchange, AsyncCallback callback) throws Exception {
        if (getStatistics().isStatisticsEnabled()) {
            totalIn.incrementAndGet();
        }

        // check for the special header to force completion of all groups (and ignore the exchange otherwise)
        if (isCompleteAllGroups(exchange)) {
            removeFlagCompleteAllGroups(exchange);
            forceCompletionOfAllGroups();
            callback.done(true);
            return true;
        }

        // compute correlation expression
        String key = correlationExpression.evaluate(exchange, String.class);
        if (ObjectHelper.isEmpty(key)) {
            // we have a bad correlation key
            if (isIgnoreInvalidCorrelationKeys()) {
                LOG.debug("Invalid correlation key. This Exchange will be ignored: {}", exchange);
            } else {
                exchange.setException(new CamelExchangeException("Invalid correlation key", exchange));
            }
            callback.done(true);
            return true;
        }

        // is the correlation key closed?
        if (closedCorrelationKeys != null && closedCorrelationKeys.containsKey(key)) {
            exchange.setException(new ClosedCorrelationKeyException(key, exchange));
            callback.done(true);
            return true;
        }

        if (optimisticLocking) {
            return doInOptimisticLock(exchange, key, callback, 0, true);
        } else {
            return doProcess(exchange, key, callback, true);
        }
    }

    protected boolean doInOptimisticLock(Exchange exchange, String key, AsyncCallback callback, int attempt, boolean sync) {
        while (true) {
            attempt++;
            try {
                return doProcess(exchange, key, callback, sync);
            } catch (OptimisticLockingAggregationRepository.OptimisticLockingException e) {
                LOG.trace(
                        "On attempt {} OptimisticLockingAggregationRepository: {} threw OptimisticLockingException while trying to aggregate exchange: {}",
                        attempt, aggregationRepository, exchange, e);
                if (optimisticLockRetryPolicy.shouldRetry(attempt)) {
                    if (optimisticLockingSyncRetry) {
                        // Synchronous retry: delay in the same thread instead of
                        // scheduling on a background thread. This ensures aggregation
                        // stays within a single thread (e.g. for transactional processing).
                        try {
                            optimisticLockRetryPolicy.doDelay(attempt);
                        } catch (InterruptedException ie) {
                            Thread.currentThread().interrupt();
                            exchange.setException(ie);
                            callback.done(sync);
                            return sync;
                        }
                        continue;
                    }
                    long delay = optimisticLockRetryPolicy.getDelay(attempt);
                    if (delay > 0) {
                        int nextAttempt = attempt;
                        getOptimisticLockingExecutorService().schedule(() -> {
                            try {
                                doInOptimisticLock(exchange, key, callback, nextAttempt, false);
                            } catch (Exception t) {
                                exchange.setException(t);
                                callback.done(false);
                            }
                        }, delay, TimeUnit.MILLISECONDS);
                        return false;
                    }
                } else {
                    exchange.setException(new CamelExchangeException(
                            "Exhausted optimistic locking retry attempts, tried " + attempt + " times", exchange,
                            new OptimisticLockingAggregationRepository.OptimisticLockingException()));
                    callback.done(sync);
                    return sync;
                }
            }
        }
    }

    protected boolean doProcess(Exchange exchange, String key, AsyncCallback callback, boolean sync) {
        // copy exchange, and do not share the unit of work
        // the aggregated output runs in another unit of work
        Exchange copy = ExchangeHelper.createCorrelatedCopy(exchange, false);
        // when using a synchronous executor the completion task runs on the caller thread,
        // so it can preserve the transacted flag; this ensures downstream Pipeline.process()
        // uses scheduleQueue instead of scheduleMain, avoiding queue-swap deadlocks in the
        // reactive executor's executeFromQueue loop
        if (executorService instanceof SynchronousExecutorService && exchange.isTransacted()) {
            copy.getExchangeExtension().setTransacted(true);
            if (copy.getProperty(Exchange.TRANSACTION_CONTEXT_DATA) == null) {
                copy.setProperty(Exchange.TRANSACTION_CONTEXT_DATA, exchange.getProperty(Exchange.TRANSACTION_CONTEXT_DATA));
            }
        }

        // remove the complete all groups flags as it should not be on the copy
        removeFlagCompleteCurrentGroup(copy);
        removeFlagCompleteAllGroups(copy);
        removeFlagCompleteAllGroupsInclusive(copy);

        // a stream cache spooled to disk is deleted when the incoming exchange is done, but the group keeps the body
        // for later, so the copy takes its own reference, which the aggregator releases when it is done with the body
        SpooledStreamCaches spooled = null;
        if (copy.getIn().getBody() instanceof StreamCache sc && !sc.inMemory()) {
            // the copy is independent of the unit of work that the incoming exchange may release its stream caches with
            // (such as the parent of a split), as the wire tap does
            copy.removeProperty(ExchangePropertyKey.STREAM_CACHE_UNIT_OF_WORK);
            try {
                StreamCache copied = sc.copy(copy);
                if (copied != null) {
                    copy.getIn().setBody(copied);
                }
            } catch (IOException e) {
                UnitOfWorkHelper.doneSynchronizations(copy, copy.getExchangeExtension().handoverCompletions());
                exchange.setException(e);
                callback.done(sync);
                return sync;
            }
            // the copy has no on completions of its own, so these are only the releases of the reference, which are
            // kept apart from the on completions that the aggregation strategy may add to the exchanges (such as the
            // ZipAggregationStrategy deleting its zip file when the aggregated exchange is done)
            spooled = new SpooledStreamCaches();
            spooled.add(copy.getExchangeExtension().handoverCompletions());
        }

        List<Exchange> aggregated = new ArrayList<>();
        lock.lock();
        try {
            // check again under the lock (and on every optimistic locking retry), as the key may have been closed
            // by a completion that happened after the check in doProcess(Exchange, AsyncCallback)
            if (closedCorrelationKeys != null && closedCorrelationKeys.containsKey(key)) {
                throw new ClosedCorrelationKeyException(key, exchange);
            }
            doAggregation(key, copy, spooled, aggregated);
        } catch (CamelExchangeException e) {
            exchange.setException(e);
        } finally {
            lock.unlock();
            if (spooled != null) {
                // release the reference unless it was handed over to the group or the aggregated exchange: the copy
                // failed, is retried with a new copy due to optimistic locking, or is discarded, or the repository has
                // read the body when the copy was added (see isKeepingReferences)
                spooled.onDone(copy);
            }
            // we are completed so submit to completion outside the lock. This must also be done when the aggregation
            // failed, or must be retried due to optimistic locking, after a group was completed (such as a group
            // completed by pre-completion), as that group has already been removed from the repository
            submitCompletions(key, aggregated);
        }

        // check for the special header to force completion of all groups (inclusive of the message)
        if (isCompleteAllGroupsInclusive(exchange)) {
            removeFlagCompleteAllGroupsInclusive(exchange);
            forceCompletionOfAllGroups();
        }

        callback.done(sync);
        return sync;
    }

    private Object removeFlagCompleteCurrentGroup(Exchange exchange) {
        return exchange.removeProperty(ExchangePropertyKey.AGGREGATION_COMPLETE_CURRENT_GROUP);
    }

    private Boolean isCompleteCurrentGroup(Exchange exchange) {
        return exchange.getProperty(ExchangePropertyKey.AGGREGATION_COMPLETE_CURRENT_GROUP, boolean.class);
    }

    private Object removeFlagCompleteAllGroups(Exchange exchange) {
        Object removedHeader = exchange.getIn().removeHeader(Exchange.AGGREGATION_COMPLETE_ALL_GROUPS);
        Object removedProp = exchange.removeProperty(ExchangePropertyKey.AGGREGATION_COMPLETE_ALL_GROUPS);
        return removedHeader == null ? removedProp : removedHeader;
    }

    private Boolean isCompleteAllGroups(Exchange exchange) {
        boolean retVal = exchange.getIn().getHeader(Exchange.AGGREGATION_COMPLETE_ALL_GROUPS, false, boolean.class);
        if (!retVal) {
            // according to doc it is a property but it is sometimes read as header
            // some test don't fail because they use the header expression which contains a fallback to properties
            retVal = exchange.getProperty(ExchangePropertyKey.AGGREGATION_COMPLETE_ALL_GROUPS, boolean.class);
        }
        return retVal;
    }

    private Object removeFlagCompleteAllGroupsInclusive(Exchange exchange) {
        Object removedHeader = exchange.getIn().removeHeader(Exchange.AGGREGATION_COMPLETE_ALL_GROUPS_INCLUSIVE);
        Object removedProp = exchange.removeProperty(ExchangePropertyKey.AGGREGATION_COMPLETE_ALL_GROUPS_INCLUSIVE);
        return removedHeader == null ? removedProp : removedHeader;
    }

    private Boolean isCompleteAllGroupsInclusive(Exchange exchange) {
        boolean retVal = exchange.getIn().getHeader(Exchange.AGGREGATION_COMPLETE_ALL_GROUPS_INCLUSIVE, false, boolean.class);
        if (!retVal) {
            retVal = exchange.getProperty(ExchangePropertyKey.AGGREGATION_COMPLETE_ALL_GROUPS_INCLUSIVE, boolean.class);
        }
        return retVal;
    }

    /**
     * Aggregates the exchange with the given correlation key
     * <p>
     * This method <b>must</b> be run synchronized as we cannot aggregate the same correlation key in parallel.
     * <p>
     * The completed {@link Exchange}(s) are added to the given list as soon as they are completed (and removed from the
     * repository), also if this method fails afterwards. They should be sent downstream using the
     * {@link #onSubmitCompletion(String, org.apache.camel.Exchange)} method which sends out the aggregated and
     * completed {@link Exchange}.
     *
     * @param  key                                     the correlation key
     * @param  newExchange                             the exchange
     * @param  spooled                                 the references that the exchange holds to spooled stream caches,
     *                                                 which are taken when they are handed over, or <code>null</code>
     * @param  list                                    the list to add the aggregated exchange(s) which are complete to
     * @throws org.apache.camel.CamelExchangeException is thrown if error aggregating
     */
    private void doAggregation(String key, Exchange newExchange, SpooledStreamCaches spooled, List<Exchange> list)
            throws CamelExchangeException {
        LOG.trace("onAggregation +++ start +++ with correlation key: {}", key);

        String complete = null;

        Exchange answer;
        Exchange originalExchange = aggregationRepository.get(newExchange.getContext(), key);
        if (optimisticLocking && closedCorrelationKeys != null) {
            checkClosedCorrelationKey(key, newExchange);
        }
        Exchange oldExchange = originalExchange;

        Integer size = 1;
        if (oldExchange != null) {
            // hack to support legacy AggregationStrategy's that modify and return the oldExchange, these will not
            // working when using an identify based approach for optimistic locking like the MemoryAggregationRepository.
            if (optimisticLocking && aggregationRepository instanceof MemoryAggregationRepository) {
                oldExchange = originalExchange.copy();
            }
            size = oldExchange.getProperty(ExchangePropertyKey.AGGREGATED_SIZE, 0, Integer.class);
            size++;
        }

        // prepare the exchanges for aggregation
        ExchangeHelper.prepareAggregation(oldExchange, newExchange);

        // the group records its completion timeout (see updateGroupTimeout), so only a timeout that this aggregator
        // tracks for the exchange counts
        boolean groupTimeout = isGroupTimeout();
        if (groupTimeout) {
            newExchange.removeProperty(ExchangePropertyKey.AGGREGATED_TIMEOUT);
        }

        // check if we are pre complete
        if (preCompletion) {
            try {
                // put the current aggregated size on the exchange so its avail during completion check
                newExchange.setProperty(ExchangePropertyKey.AGGREGATED_SIZE, size);
                newExchange.setProperty(ExchangePropertyKey.AGGREGATED_CORRELATION_KEY, key);
                complete = isPreCompleted(key, oldExchange, newExchange);
                // make sure to track timeouts if not complete
                if (complete == null) {
                    trackTimeout(key, newExchange);
                }
                // remove it afterwards
                newExchange.removeProperty(ExchangePropertyKey.AGGREGATED_SIZE);
                newExchange.removeProperty(ExchangePropertyKey.AGGREGATED_CORRELATION_KEY);
            } catch (Exception e) {
                // must catch any exception from aggregation
                throw new CamelExchangeException("Error occurred during preComplete", newExchange, e);
            }
        } else if (isEagerCheckCompletion()) {
            // put the current aggregated size on the exchange so its avail during completion check
            newExchange.setProperty(ExchangePropertyKey.AGGREGATED_SIZE, size);
            newExchange.setProperty(ExchangePropertyKey.AGGREGATED_CORRELATION_KEY, key);
            complete = isCompleted(key, newExchange);
            // make sure to track timeouts if not complete
            if (complete == null) {
                trackTimeout(key, newExchange);
            }
            // remove it afterwards
            newExchange.removeProperty(ExchangePropertyKey.AGGREGATED_SIZE);
            newExchange.removeProperty(ExchangePropertyKey.AGGREGATED_CORRELATION_KEY);
        }

        boolean preCompleted = false;
        if (preCompletion && complete != null) {
            // need to pre complete the current group before we aggregate
            doAggregationComplete(complete, list, key, originalExchange, oldExchange, false);
            preCompleted = true;
            // as we complete the current group eager, we should indicate the new group is not complete
            complete = null;
            // and clear old/original exchange as we start on a new group
            oldExchange = null;
            originalExchange = null;
            // and reset the size to 1
            size = 1;
            // make sure to track timeout as we just restart the correlation group when we are in pre completion mode
            trackTimeout(key, newExchange);
        }

        // aggregate the exchanges
        boolean aggregateFailed = false;
        try {
            answer = onAggregation(oldExchange, newExchange);
        } catch (Exception e) {
            aggregateFailed = true;
            if (isDiscardOnAggregationFailure()) {
                // discard due failure in aggregation strategy
                LOG.debug(
                        "Aggregation for correlation key {} discarding aggregated exchange: {} due to failure in AggregationStrategy caused by: {}",
                        key, oldExchange, e.getMessage());
                complete = COMPLETED_BY_STRATEGY;
                answer = oldExchange;
                if (answer == null) {
                    // first message in group failed during aggregation and we should just discard this
                    return;
                }
            } else {
                // must catch any exception from aggregation
                throw new CamelExchangeException("Error occurred during aggregation", newExchange, e);
            }
        }
        if (answer == null) {
            throw new CamelExchangeException(
                    "AggregationStrategy " + aggregationStrategy + " returned null which is not allowed", newExchange);
        }

        // check for the special exchange property to force completion of all groups
        if (isCompleteAllGroups(answer)) {
            removeFlagCompleteAllGroups(answer);
            forceCompletionOfAllGroups();
        } else if (isCompletionOnNewCorrelationGroup() && originalExchange == null) {
            // its a new group so force complete of all existing groups
            forceCompletionOfAllGroups();
        }

        // special for some repository implementations
        if (isRecoverableRepository()) {
            boolean valid = oldExchange == null || answer.getExchangeId().equals(oldExchange.getExchangeId());
            if (!valid && aggregateRepositoryWarned.compareAndSet(false, true)) {
                LOG.warn(
                        "AggregationStrategy should return the oldExchange instance instead of the newExchange whenever possible"
                         + " as otherwise this can lead to unexpected behavior with some RecoverableAggregationRepository implementations");
            }
        }

        // update the aggregated size
        answer.setProperty(ExchangePropertyKey.AGGREGATED_SIZE, size);

        // maybe we should check completion after the aggregation
        if (!preCompletion && !isEagerCheckCompletion()) {
            complete = isCompleted(key, answer);
            // make sure to track timeouts if not complete
            if (complete == null) {
                trackTimeout(key, newExchange);
            }
        }

        if (!aggregateFailed && complete == null) {
            if (groupTimeout) {
                updateGroupTimeout(newExchange, originalExchange, answer);
            }
            // only need to update aggregation repository if we are not complete
            doAggregationRepositoryAdd(newExchange.getContext(), key, originalExchange, answer);
            if (originalExchange == null && !preCompleted && optimisticLocking && closedCorrelationKeys != null) {
                checkClosedCorrelationKeyAfterNewGroup(key, answer, newExchange);
            }
            if (spooled != null && isKeepingReferences()) {
                // the group keeps the references until it is completed (see doOnCompletion)
                groupSpooledStreamCaches.computeIfAbsent(key, k -> new SpooledStreamCaches()).add(spooled.take());
            }
        } else {
            // if we are complete then add the answer to the list
            doAggregationComplete(complete, list, key, originalExchange, answer, aggregateFailed);
            if (spooled != null && containsInstance(list, answer)) {
                // the aggregated exchange takes over the references (onCompletion has handed over those of the group)
                SpooledStreamCaches release = new SpooledStreamCaches();
                release.add(spooled.take());
                answer.getExchangeExtension().addOnCompletion(release);
            }
        }

        LOG.trace("onAggregation +++  end  +++ with correlation key: {}", key);
    }

    /**
     * With optimistic locking, checks the correlation key again after the group was read from the repository.
     * <p>
     * The check before the read is not enough, as there is no lock: a completion can remove the group from the
     * repository after that check, and close the key only after the read, which then finds no group and would start a
     * new group for the closed key. A completion therefore marks the key as closing before it removes the group (see
     * {@link #onCompletion(String, Exchange, Exchange, boolean, boolean)}), and this check runs after the read: if the
     * read found no group because a completion removed it, the key is seen as closing or closed. If the read found the
     * group, adding to it fails when a completion removes it (optimistic locking), and is tried again.
     * <p>
     * The closing keys are read before the closed keys, as a completion closes the key before it ends the closing.
     */
    private void checkClosedCorrelationKey(String key, Exchange exchange) throws ClosedCorrelationKeyException {
        if (closingCorrelationKeys.containsKey(key)) {
            // the completion may still fail (optimistic locking) and leave the key open, so try again, and the next
            // attempt is rejected once the key is closed
            LOG.trace("The group with correlation key: {} is being completed, will try again", key);
            throw new OptimisticLockingAggregationRepository.OptimisticLockingException();
        }
        if (closedCorrelationKeys.containsKey(key)) {
            throw new ClosedCorrelationKeyException(key, exchange);
        }
    }

    /**
     * With optimistic locking, checks the correlation key again after a new group was added to the repository.
     * <p>
     * The read of the repository may be older than the add: another exchange may have completed the key in between,
     * either on its own (its group was never stored) or by removing a group that was stored after the read. The add
     * then succeeds, as the key has no group, and would start a group for the closed key. A completion marks the key as
     * closing before it removes the group, or before it checks that the key has no group (see
     * {@link #onCompletion(String, Exchange, Exchange, boolean, boolean)}), so either this check sees the key as
     * closing or closed, or that completion sees this group and does not complete on its own. If the key is closing or
     * closed, the new group is removed again and the exchange is tried again or rejected. If the group can no longer be
     * removed, it was changed or completed by another thread, with this exchange in it, so the add stands.
     * <p>
     * This only guarantees at most one aggregate per closed key, not progress: an exchange that completes on its own
     * and an exchange that adds a new group can both back off in the same round (each sees the other), and their next
     * attempts sort it out by timing.
     */
    private void checkClosedCorrelationKeyAfterNewGroup(String key, Exchange group, Exchange exchange)
            throws ClosedCorrelationKeyException {
        boolean closing = closingCorrelationKeys.containsKey(key);
        if (!closing && !closedCorrelationKeys.containsKey(key)) {
            return;
        }
        // read the group again, as a repository may need what it reads to remove it (such as a version), and remove
        // it only while it is still the group of only this exchange
        Exchange current = aggregationRepository.get(exchange.getContext(), key);
        if (current == null || !current.getExchangeId().equals(group.getExchangeId())
                || current.getProperty(ExchangePropertyKey.AGGREGATED_SIZE, 0, Integer.class) != 1) {
            return;
        }
        // as for a discarded group: a recoverable repository moves the exchange to its completed store when it is
        // removed, so it is marked as being completed until it is confirmed, and the recover task does not send it
        boolean recoverable = isRecoverableRepository();
        String exchangeId = current.getExchangeId();
        if (recoverable) {
            markCompleting(exchangeId);
        }
        try {
            current.setProperty(ExchangePropertyKey.AGGREGATED_CORRELATION_KEY, key);
            try {
                aggregationRepository.remove(exchange.getContext(), key, current);
            } catch (OptimisticLockingAggregationRepository.OptimisticLockingException e) {
                // usually another thread changed or completed the group, with this exchange in it. A repository whose
                // remove cannot match a group it read again fails here too, and then this check does not protect the key
                LOG.debug("The new group with correlation key: {} was added while the key was closed or being closed,"
                          + " and cannot be removed again (the repository reports it as changed): the add stands",
                        key);
                return;
            }
            if (recoverable) {
                confirmDiscarded(current);
            } else {
                aggregationRepository.confirm(exchange.getContext(), exchangeId);
            }
        } finally {
            if (recoverable) {
                unmarkCompleting(exchangeId);
            }
        }
        LOG.trace("The new group with correlation key: {} was added while the key was closed or being closed", key);
        if (closing) {
            throw new OptimisticLockingAggregationRepository.OptimisticLockingException();
        }
        throw new ClosedCorrelationKeyException(key, exchange);
    }

    protected void doAggregationComplete(
            String complete, List<Exchange> list, String key,
            Exchange originalExchange, Exchange answer, boolean aggregateFailed) {
        if (COMPLETED_BY_CONSUMER.equals(complete)) {
            for (String batchKey : batchConsumerCorrelationKeys) {
                Exchange batchAnswer;
                Exchange batchOriginalExchange;
                if (batchKey.equals(key)) {
                    // skip the current aggregated key as we have already aggregated it and have the answer
                    batchAnswer = answer;
                    batchOriginalExchange = originalExchange;
                } else {
                    batchAnswer = aggregationRepository.get(camelContext, batchKey);
                    batchOriginalExchange = batchAnswer;
                }

                if (batchAnswer != null) {
                    batchAnswer.setProperty(ExchangePropertyKey.AGGREGATED_COMPLETED_BY, complete);
                    onCompletion(batchKey, batchOriginalExchange, batchAnswer, false, aggregateFailed);
                    list.add(batchAnswer);
                }
            }
            batchConsumerCorrelationKeys.clear();
            // we have already submitted to completion, so answer should be null
            answer = null;
        } else if (answer != null) {
            // we are complete for this exchange
            answer.setProperty(ExchangePropertyKey.AGGREGATED_COMPLETED_BY, complete);
            answer = onCompletion(key, originalExchange, answer, false, aggregateFailed);
        }

        if (answer != null) {
            list.add(answer);
        }
    }

    /**
     * Whether the groups in the repository keep the references to the spooled stream caches of their exchanges until
     * they are completed. This is only the case with the memory repository, which keeps the exchange instances (and
     * their bodies), and without optimistic locking, as all access to the groups is then under the lock. A persistent
     * repository has read the body when the exchange is added, so the reference is released after the add. With
     * optimistic locking the reference is released after the add as well, and only the body of the exchange that
     * completes the group is kept.
     */
    private boolean isKeepingReferences() {
        return !optimisticLocking && aggregationRepository instanceof MemoryAggregationRepository;
    }

    protected void doAggregationRepositoryAdd(
            CamelContext camelContext, String key, Exchange oldExchange, Exchange newExchange) {
        LOG.trace("In progress aggregated oldExchange: {}, newExchange: {} with correlation key: {}", oldExchange, newExchange,
                key);
        if (optimisticLocking) {
            try {
                ((OptimisticLockingAggregationRepository) aggregationRepository).add(camelContext, key, oldExchange,
                        newExchange);
            } catch (OptimisticLockingAggregationRepository.OptimisticLockingException e) {
                onOptimisticLockingFailure(oldExchange, newExchange);
                throw e;
            }
        } else {
            aggregationRepository.add(camelContext, key, newExchange);
        }
    }

    protected void onOptimisticLockingFailure(Exchange oldExchange, Exchange newExchange) {
        aggregationStrategy.onOptimisticLockFailure(oldExchange, newExchange);
    }

    /**
     * Tests whether the given exchange is pre-complete or not
     *
     * @param  key         the correlation key
     * @param  oldExchange the existing exchange
     * @param  newExchange the incoming exchange
     * @return             <code>null</code> if not pre-completed, otherwise a String with the type that triggered the
     *                     pre-completion
     */
    protected String isPreCompleted(String key, Exchange oldExchange, Exchange newExchange) {
        return aggregationStrategy.preComplete(oldExchange, newExchange) ? COMPLETED_BY_STRATEGY : null;
    }

    /**
     * Tests whether the given exchange is complete or not
     *
     * @param  key      the correlation key
     * @param  exchange the incoming exchange
     * @return          <code>null</code> if not completed, otherwise a String with the type that triggered the
     *                  completion
     */
    protected String isCompleted(String key, Exchange exchange) {
        // batch consumer completion must always run first
        if (isCompletionFromBatchConsumer()) {
            batchConsumerCorrelationKeys.add(key);
            batchConsumerCounter.incrementAndGet();
            int size = exchange.getProperty(ExchangePropertyKey.BATCH_SIZE, 0, Integer.class);
            if (size > 0 && batchConsumerCounter.intValue() >= size) {
                // batch consumer is complete then reset the counter
                batchConsumerCounter.set(0);
                return COMPLETED_BY_CONSUMER;
            }
            if (size <= 0 && batchSizeWarned.compareAndSet(false, true)) {
                LOG.warn("Aggregator {} (route: {}) uses completionFromBatchConsumer, but the exchange has no {} property,"
                         + " so completionFromBatchConsumer cannot complete the group on this exchange. If the exchanges are"
                         + " from a batch consumer that sets the property (such as file, ftp or jpa), then enable"
                         + " eagerCheckCompletion, as the AggregationStrategy or the AggregationRepository may not keep it."
                         + " Otherwise set the property in the route, at least on the last exchange of the batch, or use"
                         + " another completion. This is only logged once per aggregator.",
                        getId(), getRouteId(), Exchange.BATCH_SIZE);
            }
        }

        if (isCompleteCurrentGroup(exchange)) {
            removeFlagCompleteCurrentGroup(exchange);
            return COMPLETED_BY_STRATEGY;
        }

        if (getCompletionPredicate() != null) {
            boolean answer = getCompletionPredicate().matches(exchange);
            if (answer) {
                return COMPLETED_BY_PREDICATE;
            }
        }

        boolean sizeChecked = false;
        if (getCompletionSizeExpression() != null) {
            Integer value = getCompletionSizeExpression().evaluate(exchange, Integer.class);
            if (value != null && value > 0) {
                // mark as already checked size as expression takes precedence over static configured
                sizeChecked = true;
                int size = exchange.getProperty(ExchangePropertyKey.AGGREGATED_SIZE, 1, Integer.class);
                if (size >= value) {
                    return COMPLETED_BY_SIZE;
                }
            }
        }
        if (!sizeChecked && getCompletionSize() > 0) {
            int size = exchange.getProperty(ExchangePropertyKey.AGGREGATED_SIZE, 1, Integer.class);
            if (size >= getCompletionSize()) {
                return COMPLETED_BY_SIZE;
            }
        }

        // not complete
        return null;
    }

    /**
     * Whether the group records if it has a completion timeout, and the timeout checker only completes a group that has
     * one.
     * <p>
     * With optimistic locking the timeout entry of a completed group is not removed (see
     * {@link #onCompletion(String, Exchange, Exchange, boolean, boolean)}), so it can be left over when a new group for
     * the same correlation key starts. A new group normally replaces the entry with its own timeout, but with a
     * completion timeout expression a new group can have no timeout, and the left over entry must then not complete it.
     */
    private boolean isGroupTimeout() {
        return optimisticLocking && completionTimeoutExpression != null;
    }

    /**
     * Records the completion timeout of the group on the aggregated exchange, which is stored in the repository: the
     * timeout tracked for the new exchange, otherwise the timeout of the group so far.
     */
    private static void updateGroupTimeout(Exchange newExchange, Exchange originalExchange, Exchange answer) {
        Object timeout = newExchange.getProperty(ExchangePropertyKey.AGGREGATED_TIMEOUT);
        if (timeout == null && originalExchange != null) {
            timeout = originalExchange.getProperty(ExchangePropertyKey.AGGREGATED_TIMEOUT);
        }
        if (timeout != null) {
            answer.setProperty(ExchangePropertyKey.AGGREGATED_TIMEOUT, timeout);
        } else {
            answer.removeProperty(ExchangePropertyKey.AGGREGATED_TIMEOUT);
        }
    }

    protected void trackTimeout(String key, Exchange exchange) {
        // timeout can be either evaluated based on an expression or from a fixed value
        // expression takes precedence
        boolean timeoutSet = false;
        if (getCompletionTimeoutExpression() != null) {
            Long value = getCompletionTimeoutExpression().evaluate(exchange, Long.class);
            if (value != null && value > 0) {
                if (LOG.isTraceEnabled()) {
                    LOG.trace("Updating correlation key {} to timeout after {} ms. as exchange received: {}",
                            key, value, exchange);
                }
                addExchangeToTimeoutMap(key, exchange, value);
                timeoutSet = true;
            }
        }
        if (!timeoutSet && getCompletionTimeout() > 0) {
            // timeout is used so use the timeout map to keep an eye on this
            if (LOG.isTraceEnabled()) {
                LOG.trace("Updating correlation key {} to timeout after {} ms. as exchange received: {}",
                        key, getCompletionTimeout(), exchange);
            }
            addExchangeToTimeoutMap(key, exchange, getCompletionTimeout());
        }
    }

    protected Exchange onAggregation(Exchange oldExchange, Exchange newExchange) {
        return aggregationStrategy.aggregate(oldExchange, newExchange);
    }

    protected Exchange onCompletion(
            final String key, final Exchange original, final Exchange aggregated, boolean fromTimeout,
            boolean aggregateFailed) {
        // a recoverable repository moves the exchange to its completed store when it is removed, so mark it as being
        // completed until onSubmitCompletion has registered it as in progress, as otherwise the recover task could
        // recover and send it as well
        final boolean completing = original != null && isRecoverableRepository();
        if (completing) {
            markCompleting(aggregated.getExchangeId());
        }
        // with optimistic locking there is no lock, so the key is marked as closing from before the group is removed
        // until the key is closed (or the remove failed), see checkClosedCorrelationKey. The mark is kept apart from
        // the closed keys, so a remove that fails (the group was changed or completed by another thread) never reopens
        // a key that another completion has closed, and a bounded (LRU) closed keys cache cannot evict it.
        final boolean closing = optimisticLocking && closedCorrelationKeys != null;
        // a group that was never stored is completed by this exchange on its own, with no repository call to fail if
        // the key changed since the read, so at most one exchange of a key at a time does this
        final boolean alone = closing && original == null;
        if (alone && !closingAloneCorrelationKeys.add(key)) {
            throw new OptimisticLockingAggregationRepository.OptimisticLockingException();
        }
        if (closing) {
            closingCorrelationKeys.merge(key, 1, Integer::sum);
        }
        Exchange answer = null;
        try {
            if (alone && (aggregationRepository.get(aggregated.getContext(), key) != null
                    || closingCorrelationKeys.getOrDefault(key, 0) > 1 || closedCorrelationKeys.containsKey(key))) {
                // since this exchange read the repository, another exchange has started a group for the key (see
                // checkClosedCorrelationKeyAfterNewGroup), or another completion is closing or has closed the key: try
                // again, to aggregate with that group or to be rejected, instead of closing the key on its own
                LOG.trace("The correlation key: {} has changed since it was read, will try again", key);
                throw new OptimisticLockingAggregationRepository.OptimisticLockingException();
            }
            answer = doOnCompletion(key, original, aggregated, fromTimeout, aggregateFailed);
            return answer;
        } finally {
            if (closing) {
                closingCorrelationKeys.computeIfPresent(key, (k, count) -> count > 1 ? count - 1 : null);
            }
            if (alone) {
                closingAloneCorrelationKeys.remove(key);
            }
            if (completing && answer == null) {
                // not removed, or not to be sent
                unmarkCompleting(aggregated.getExchangeId());
            }
        }
    }

    private Exchange doOnCompletion(
            final String key, final Exchange original, final Exchange aggregated, boolean fromTimeout,
            boolean aggregateFailed) {
        // store the correlation key as property before we remove so the repository has that information
        if (original != null) {
            original.setProperty(ExchangePropertyKey.AGGREGATED_CORRELATION_KEY, key);
        }
        aggregated.setProperty(ExchangePropertyKey.AGGREGATED_CORRELATION_KEY, key);

        // only remove if we have previous added (as we could potentially complete with only 1 exchange)
        // (if we have previous added then we have that as the original exchange)
        if (original != null) {
            // remove from repository as its completed, we do this first as to trigger any OptimisticLockingException's
            aggregationRepository.remove(aggregated.getContext(), key, original);
            // the aggregated exchange takes over the references that the group holds to spooled stream caches
            SpooledStreamCaches spooled = takeGroupSpooledStreamCaches(key);
            if (spooled != null) {
                aggregated.getExchangeExtension().addOnCompletion(spooled);
            }
        } else if (isRecoverableRepository()) {
            // the group was never added, so the repository has no completed exchange to confirm for it
            aggregated.setProperty(NOT_STORED, Boolean.TRUE);
        }

        // cleanup timeout map if it was a incoming exchange which triggered the timeout (and not the timeout checker)
        // but not with optimistic locking: the timeout map is keyed by correlation key, and without a lock the entry
        // may already belong to a new group for the same key, which would then never time out. An entry left behind
        // does no harm, as the timeout checker completes a group only if it can remove it from the repository.
        if (!fromTimeout && timeoutMap != null && !optimisticLocking) {
            LOG.trace("Removing correlation key {} from timeout", key);
            timeoutMap.remove(key);
        }

        // this key has been closed so add it to the closed map
        if (closedCorrelationKeys != null) {
            closedCorrelationKeys.put(key, key);
        }

        if (fromTimeout) {
            // invoke timeout to allow any custom processing before discarding the exchange
            long timeout = getCompletionTimeout() > 0 ? getCompletionTimeout() : -1;
            aggregationStrategy.timeout(aggregated, -1, -1, timeout);
        }

        Exchange answer;
        if (fromTimeout && isDiscardOnCompletionTimeout()) {
            discard(key, aggregated);
            answer = null;
        } else if (aggregateFailed && isDiscardOnAggregationFailure()) {
            discard(key, aggregated);
            // the completion was failed during aggregation and we should just discard it
            answer = null;
        } else {
            // the aggregated exchange should be published (sent out)
            answer = aggregated;
        }

        return answer;
    }

    private void markCompleting(String exchangeId) {
        completingExchanges.merge(exchangeId, 1, Integer::sum);
    }

    private void unmarkCompleting(String exchangeId) {
        completingExchanges.computeIfPresent(exchangeId, (id, count) -> count > 1 ? count - 1 : null);
    }

    private void discard(String key, Exchange aggregated) {
        // this exchange is discarded
        discarded.incrementAndGet();
        // discard due timeout
        LOG.debug("Aggregation for correlation key {} discarding aggregated exchange: {}", key, aggregated);
        // must confirm the discarded exchange
        if (isRecoverableRepository()) {
            confirmDiscarded(aggregated);
        } else {
            aggregationRepository.confirm(aggregated.getContext(), aggregated.getExchangeId());
        }
        // and remove redelivery state as well
        redeliveryState.remove(aggregated.getExchangeId());
        // and release the references that the discarded exchange holds to spooled stream caches (only those, as the
        // other on completions of the exchange are left as they are when it is not discarded)
        releaseSpooledStreamCaches(aggregated);
        // the completion was from timeout and we should just discard it
    }

    /**
     * Confirms a discarded exchange, which a recoverable repository has moved to its completed store. When the confirm
     * fails, the exchange is kept as not confirmed, as a processed exchange (see AggregateOnCompletion), so the recover
     * task tries to confirm it again instead of recovering it and sending it.
     */
    private void confirmDiscarded(Exchange aggregated) {
        String exchangeId = aggregated.getExchangeId();
        boolean confirmed;
        try {
            confirmed = ((RecoverableAggregationRepository) aggregationRepository).confirmWithResult(aggregated.getContext(),
                    exchangeId);
        } catch (VirtualMachineError e) {
            // left as before: a JVM-level failure is not handled here
            throw e;
        } catch (RuntimeException | Error e) {
            LOG.warn("Error confirming the aggregated exchange with id: {}, which was discarded. It is kept as not"
                     + " confirmed: the recover task will try to confirm it again, and will not send it.",
                    exchangeId, e);
            confirmed = false;
        }
        if (!confirmed) {
            // the exchange is still marked as being completed, so a recover check cannot recover it before this: a
            // check that has already taken its snapshot must see it as well, as onSubmitCompletion does
            unconfirmedCompleteExchanges.add(exchangeId);
            if (recoveryInProgress.get()) {
                inProgressCompleteExchangesForRecoveryTask.add(exchangeId);
            }
        }
    }

    /**
     * Takes the references that the group holds to spooled stream caches, when the group is removed from the
     * repository.
     */
    private SpooledStreamCaches takeGroupSpooledStreamCaches(String key) {
        return isKeepingReferences() ? groupSpooledStreamCaches.remove(key) : null;
    }

    /**
     * Releases the references that the aggregator handed over to a discarded exchange (see doOnCompletion).
     */
    private static void releaseSpooledStreamCaches(Exchange exchange) {
        List<Synchronization> completions = exchange.getExchangeExtension().handoverCompletions();
        if (completions != null) {
            for (Synchronization completion : completions) {
                if (completion instanceof SpooledStreamCaches spooled) {
                    spooled.onDone(exchange);
                } else {
                    exchange.getExchangeExtension().addOnCompletion(completion);
                }
            }
        }
    }

    /**
     * The on completions that release references that the aggregator took to spooled stream caches, so the bodies can
     * be read until the aggregator is done with them. They are kept apart from the other on completions of the
     * exchanges, which the aggregator leaves as they are. When added to an exchange as on completion, they are released
     * when the exchange is done.
     */
    private static final class SpooledStreamCaches extends SynchronizationAdapter {
        private List<Synchronization> releases;

        void add(List<Synchronization> synchronizations) {
            if (synchronizations != null && !synchronizations.isEmpty()) {
                if (releases == null) {
                    releases = new ArrayList<>(synchronizations);
                } else {
                    releases.addAll(synchronizations);
                }
            }
        }

        List<Synchronization> take() {
            List<Synchronization> answer = releases;
            releases = null;
            return answer;
        }

        @Override
        public void onDone(Exchange exchange) {
            // release only once
            UnitOfWorkHelper.doneSynchronizations(exchange, take());
        }

        @Override
        public String toString() {
            return "AggregateOnCompletion[SpooledStreamCaches]";
        }
    }

    private static boolean containsInstance(List<Exchange> list, Exchange exchange) {
        for (Exchange e : list) {
            if (e == exchange) {
                return true;
            }
        }
        return false;
    }

    /**
     * Sends the aggregated exchanges (more than one when the batch consumer completes all its groups). None of them is
     * in the repository any more, so when one of them fails to be submitted (the thread pool rejects it, or the
     * aggregation strategy throws an exception or an Error on completion), the others are still sent (or failed too),
     * and then the first failure is thrown.
     */
    private void submitCompletions(String key, List<Exchange> aggregated) {
        Throwable failure = null;
        for (Exchange agg : aggregated) {
            try {
                onSubmitCompletion(key, agg);
            } catch (RuntimeException | Error e) {
                // also an Error of the aggregation strategy, as for an exception, but a VirtualMachineError is not hidden
                // by the exception of an earlier group (CAMEL-27515)
                if (failure == null || (ObjectHelper.getVirtualMachineError(e) != null
                        && ObjectHelper.getVirtualMachineError(failure) == null)) {
                    failure = e;
                }
            }
        }
        if (failure instanceof Error err) {
            throw err;
        } else if (failure != null) {
            throw (RuntimeException) failure;
        }
    }

    private void onSubmitCompletion(final String key, final Exchange exchange) {
        LOG.debug("Aggregation complete for correlation key {} sending aggregated exchange: {}", key, exchange);
        final boolean stored = exchange.removeProperty(NOT_STORED) == null;

        // add this as in progress before we submit the task
        inProgressCount.increment();
        inProgressCompleteExchanges.add(exchange.getExchangeId());
        if (recoveryInProgress.get()) {
            inProgressCompleteExchangesForRecoveryTask.add(exchange.getExchangeId());
        }
        // registered as in progress, so no longer needs to be marked as being completed
        unmarkCompleting(exchange.getExchangeId());
        // invoke the on completion callback
        try {
            aggregationStrategy.onCompletion(exchange);
        } catch (Throwable e) {
            // it must not throw, but the exchange is in progress already: fail it as when the thread pool rejects it
            exchange.getExchangeExtension().addOnCompletion(new AggregateOnCompletion(exchange.getExchangeId(), stored));
            failCompletion(exchange, e, "Error processing aggregated exchange: AggregationStrategy onCompletion failed");
            // and let the caller fail as before
            throw e;
        }

        if (getStatistics().isStatisticsEnabled()) {
            totalCompleted.incrementAndGet();

            aggregateCompletionCounter(exchange);
        }

        LOG.debug("Processing aggregated exchange: {}", exchange);

        // add on completion task so we remember to update the inProgressCompleteExchanges
        exchange.getExchangeExtension().addOnCompletion(new AggregateOnCompletion(exchange.getExchangeId(), stored));

        // send this exchange
        try {
            executorService.execute(() -> {
                ExchangeHelper.prepareOutToIn(exchange);

                AsyncCallback completionCallback = done -> {
                    // log exception if there was a problem
                    if (exchange.getException() != null) {
                        // if there was an exception then let the exception handler handle it
                        getExceptionHandler().handleException("Error processing aggregated exchange", exchange,
                                exchange.getException());
                    } else {
                        LOG.trace("Processing aggregated exchange: {} complete.", exchange);
                    }
                };

                if (executorService instanceof SynchronousExecutorService) {
                    // CAMEL-23281: process inline to avoid deadlock with transacted exchanges
                    processor.process(exchange, completionCallback);
                } else {
                    Runnable task = () -> processor.process(exchange, completionCallback);
                    // execute the task using this thread sync (similar to multicast eip in parallel mode)
                    if (exchange.isTransacted()) {
                        reactiveExecutor.scheduleQueue(task);
                    } else {
                        reactiveExecutor.scheduleSync(task);
                    }
                }
            });
        } catch (RejectedExecutionException e) {
            failCompletion(exchange, e, "Error processing aggregated exchange: the thread pool rejected it");
            // and let the caller fail as before (such as the exchange that completed the group)
            throw e;
        }
    }

    /**
     * The aggregated exchange cannot be sent: the thread pool rejected the task that sends it, or the aggregation
     * strategy failed on completion. The group has already been removed from the aggregation repository, so the
     * aggregated exchange fails as if its processing had failed: its on completions run (the aggregator then no longer
     * counts it as in progress, and does not confirm it, so a recoverable repository recovers it), and it is passed to
     * the exception handler.
     */
    private void failCompletion(Exchange exchange, Throwable cause, String message) {
        exchange.setException(cause);
        UnitOfWorkHelper.doneSynchronizations(exchange, exchange.getExchangeExtension().handoverCompletions());
        getExceptionHandler().handleException(message, exchange, cause);
    }

    private void aggregateCompletionCounter(Exchange exchange) {
        String completedBy = exchange.getProperty(ExchangePropertyKey.AGGREGATED_COMPLETED_BY, String.class);
        if (completedBy == null) {
            return;
        }
        switch (completedBy) {
            case COMPLETED_BY_INTERVAL:
                completedByInterval.incrementAndGet();
                break;
            case COMPLETED_BY_TIMEOUT:
                completedByTimeout.incrementAndGet();
                break;
            case COMPLETED_BY_FORCE:
                completedByForce.incrementAndGet();
                break;
            case COMPLETED_BY_CONSUMER:
                completedByBatchConsumer.incrementAndGet();
                break;
            case COMPLETED_BY_PREDICATE:
                completedByPredicate.incrementAndGet();
                break;
            case COMPLETED_BY_SIZE:
                completedBySize.incrementAndGet();
                break;
            case COMPLETED_BY_STRATEGY:
                completedByStrategy.incrementAndGet();
                break;
            default:
                LOG.error("Invalid value of {} property: {}", Exchange.AGGREGATED_COMPLETED_BY, exchange);
                break;
        }
    }

    /**
     * Restores the timeout map with timeout values from the aggregation repository.
     * <p>
     * This is needed in case the aggregator has been stopped and started again (for example a server restart). Then the
     * existing exchanges from the {@link AggregationRepository} must have their timeout conditions restored.
     */
    protected void restoreTimeoutMapFromAggregationRepository() throws Exception {
        // grab the timeout value for each partly aggregated exchange
        Set<String> keys = aggregationRepository.getKeys();
        if (keys == null || keys.isEmpty()) {
            return;
        }

        StopWatch watch = new StopWatch();
        LOG.trace("Starting restoring CompletionTimeout for {} existing exchanges from the aggregation repository...",
                keys.size());

        for (String key : keys) {
            Exchange exchange = aggregationRepository.get(camelContext, key);
            if (exchange != null) {
                // grab the timeout value
                long timeout = exchange.getProperty(ExchangePropertyKey.AGGREGATED_TIMEOUT, 0L, long.class);
                if (timeout > 0) {
                    if (LOG.isTraceEnabled()) {
                        LOG.trace("Restoring CompletionTimeout for exchangeId: {} with timeout: {} millis.",
                                exchange.getExchangeId(), timeout);
                    }
                    addExchangeToTimeoutMap(key, exchange, timeout);
                }
            }
        }

        // log duration of this task so end user can see how long it takes to pre-check this upon starting
        LOG.info("Restored {} CompletionTimeout conditions in the AggregationTimeoutChecker in {}",
                timeoutMap.size(), TimeUtils.printDuration(watch.taken(), true));
    }

    /**
     * Adds the given exchange to the timeout map, which is used by the timeout checker task to trigger timeouts.
     *
     * @param key      the correlation key
     * @param exchange the exchange
     * @param timeout  the timeout value in millis
     */
    private void addExchangeToTimeoutMap(String key, Exchange exchange, long timeout) {
        // store the timeout value on the exchange as well, in case we need it later
        exchange.setProperty(ExchangePropertyKey.AGGREGATED_TIMEOUT, timeout);
        timeoutMap.put(key, exchange.getExchangeId(), timeout);
    }

    /**
     * Current number of closed correlation keys in the memory cache
     */
    public int getClosedCorrelationKeysCacheSize() {
        if (closedCorrelationKeys != null) {
            return closedCorrelationKeys.size();
        } else {
            return 0;
        }
    }

    /**
     * Clear all the closed correlation keys stored in the cache
     */
    public void clearClosedCorrelationKeysCache() {
        if (closedCorrelationKeys != null) {
            closedCorrelationKeys.clear();
        }
    }

    public AggregateProcessorStatistics getStatistics() {
        return statistics;
    }

    public int getInProgressCompleteExchanges() {
        return inProgressCompleteExchanges.size();
    }

    public Predicate getCompletionPredicate() {
        return completionPredicate;
    }

    public void setCompletionPredicate(Predicate completionPredicate) {
        this.completionPredicate = completionPredicate;
    }

    public boolean isEagerCheckCompletion() {
        return eagerCheckCompletion;
    }

    public void setEagerCheckCompletion(boolean eagerCheckCompletion) {
        this.eagerCheckCompletion = eagerCheckCompletion;
    }

    public long getCompletionTimeout() {
        return completionTimeout;
    }

    public void setCompletionTimeout(long completionTimeout) {
        this.completionTimeout = completionTimeout;
    }

    public Expression getCompletionTimeoutExpression() {
        return completionTimeoutExpression;
    }

    public void setCompletionTimeoutExpression(Expression completionTimeoutExpression) {
        this.completionTimeoutExpression = completionTimeoutExpression;
    }

    public long getCompletionInterval() {
        return completionInterval;
    }

    public void setCompletionInterval(long completionInterval) {
        this.completionInterval = completionInterval;
    }

    public int getCompletionSize() {
        return completionSize;
    }

    public void setCompletionSize(int completionSize) {
        this.completionSize = completionSize;
    }

    public Expression getCompletionSizeExpression() {
        return completionSizeExpression;
    }

    public void setCompletionSizeExpression(Expression completionSizeExpression) {
        this.completionSizeExpression = completionSizeExpression;
    }

    public boolean isIgnoreInvalidCorrelationKeys() {
        return ignoreInvalidCorrelationKeys;
    }

    public void setIgnoreInvalidCorrelationKeys(boolean ignoreInvalidCorrelationKeys) {
        this.ignoreInvalidCorrelationKeys = ignoreInvalidCorrelationKeys;
    }

    public Integer getCloseCorrelationKeyOnCompletion() {
        return closeCorrelationKeyOnCompletion;
    }

    public void setCloseCorrelationKeyOnCompletion(Integer closeCorrelationKeyOnCompletion) {
        this.closeCorrelationKeyOnCompletion = closeCorrelationKeyOnCompletion;
    }

    public boolean isCompletionFromBatchConsumer() {
        return completionFromBatchConsumer;
    }

    public void setCompletionFromBatchConsumer(boolean completionFromBatchConsumer) {
        this.completionFromBatchConsumer = completionFromBatchConsumer;
    }

    public boolean isCompletionOnNewCorrelationGroup() {
        return completionOnNewCorrelationGroup;
    }

    public void setCompletionOnNewCorrelationGroup(boolean completionOnNewCorrelationGroup) {
        this.completionOnNewCorrelationGroup = completionOnNewCorrelationGroup;
    }

    public boolean isCompleteAllOnStop() {
        return completeAllOnStop;
    }

    public long getCompletionTimeoutCheckerInterval() {
        return completionTimeoutCheckerInterval;
    }

    public void setCompletionTimeoutCheckerInterval(long completionTimeoutCheckerInterval) {
        this.completionTimeoutCheckerInterval = completionTimeoutCheckerInterval;
    }

    public ExceptionHandler getExceptionHandler() {
        return exceptionHandler;
    }

    public void setExceptionHandler(ExceptionHandler exceptionHandler) {
        this.exceptionHandler = exceptionHandler;
    }

    public boolean isParallelProcessing() {
        return parallelProcessing;
    }

    public void setParallelProcessing(boolean parallelProcessing) {
        this.parallelProcessing = parallelProcessing;
    }

    public boolean isOptimisticLocking() {
        return optimisticLocking;
    }

    public void setOptimisticLocking(boolean optimisticLocking) {
        this.optimisticLocking = optimisticLocking;
    }

    public boolean isOptimisticLockingSyncRetry() {
        return optimisticLockingSyncRetry;
    }

    public void setOptimisticLockingSyncRetry(boolean optimisticLockingSyncRetry) {
        this.optimisticLockingSyncRetry = optimisticLockingSyncRetry;
    }

    public AggregationRepository getAggregationRepository() {
        return aggregationRepository;
    }

    public void setAggregationRepository(AggregationRepository aggregationRepository) {
        this.aggregationRepository = aggregationRepository;
        this.isRecoverableRepository = aggregationRepository instanceof RecoverableAggregationRepository;
    }

    private boolean isRecoverableRepository() {
        return isRecoverableRepository;
    }

    public boolean isDiscardOnCompletionTimeout() {
        return discardOnCompletionTimeout;
    }

    public void setDiscardOnCompletionTimeout(boolean discardOnCompletionTimeout) {
        this.discardOnCompletionTimeout = discardOnCompletionTimeout;
    }

    public boolean isDiscardOnAggregationFailure() {
        return discardOnAggregationFailure;
    }

    public void setDiscardOnAggregationFailure(boolean discardOnAggregationFailure) {
        this.discardOnAggregationFailure = discardOnAggregationFailure;
    }

    public boolean isForceCompletionOnStop() {
        return forceCompletionOnStop;
    }

    public void setForceCompletionOnStop(boolean forceCompletionOnStop) {
        this.forceCompletionOnStop = forceCompletionOnStop;
    }

    public void setCompleteAllOnStop(boolean completeAllOnStop) {
        this.completeAllOnStop = completeAllOnStop;
    }

    public void setTimeoutCheckerExecutorService(ScheduledExecutorService timeoutCheckerExecutorService) {
        this.timeoutCheckerExecutorService = timeoutCheckerExecutorService;
    }

    public ScheduledExecutorService getTimeoutCheckerExecutorService() {
        return timeoutCheckerExecutorService;
    }

    public boolean isShutdownTimeoutCheckerExecutorService() {
        return shutdownTimeoutCheckerExecutorService;
    }

    public void setShutdownTimeoutCheckerExecutorService(boolean shutdownTimeoutCheckerExecutorService) {
        this.shutdownTimeoutCheckerExecutorService = shutdownTimeoutCheckerExecutorService;
    }

    public void setOptimisticLockingExecutorService(ScheduledExecutorService optimisticLockingExecutorService) {
        this.optimisticLockingExecutorService = optimisticLockingExecutorService;
    }

    public ScheduledExecutorService getOptimisticLockingExecutorService() {
        return optimisticLockingExecutorService;
    }

    public boolean isShutdownOptimisticLockingExecutorService() {
        return shutdownOptimisticLockingExecutorService;
    }

    public void setShutdownOptimisticLockingExecutorService(boolean shutdownOptimisticLockingExecutorService) {
        this.shutdownOptimisticLockingExecutorService = shutdownOptimisticLockingExecutorService;
    }

    public void setOptimisticLockRetryPolicy(OptimisticLockRetryPolicy optimisticLockRetryPolicy) {
        this.optimisticLockRetryPolicy = optimisticLockRetryPolicy;
    }

    public OptimisticLockRetryPolicy getOptimisticLockRetryPolicy() {
        return optimisticLockRetryPolicy;
    }

    public AggregationStrategy getAggregationStrategy() {
        return aggregationStrategy;
    }

    public void setAggregationStrategy(AggregationStrategy aggregationStrategy) {
        this.aggregationStrategy = aggregationStrategy;
    }

    public Expression getCorrelationExpression() {
        return correlationExpression;
    }

    public void setCorrelationExpression(Expression correlationExpression) {
        this.correlationExpression = correlationExpression;
    }

    public AggregateController getAggregateController() {
        return aggregateController;
    }

    public void setAggregateController(AggregateController aggregateController) {
        this.aggregateController = aggregateController;
    }

    /**
     * On completion task which keeps the booking of the in progress up to date
     */
    private final class AggregateOnCompletion implements Synchronization {
        private final String exchangeId;
        private final boolean stored;

        private AggregateOnCompletion(String exchangeId, boolean stored) {
            // must use the original exchange id as it could potentially change if send over SEDA etc.
            this.exchangeId = exchangeId;
            this.stored = stored;
        }

        @Override
        public void onFailure(Exchange exchange) {
            LOG.trace("Aggregated exchange onFailure: {}", exchange);

            // must remember to remove in progress when we failed
            inProgressCompleteExchanges.remove(exchangeId);
            inProgressCount.decrement();
            // do not remove redelivery state as we need it when we redeliver again later
        }

        @Override
        public void onComplete(Exchange exchange) {
            LOG.trace("Aggregated exchange onComplete: {}", exchange);

            // only confirm if we processed without a problem
            try {
                boolean confirmed;
                if (!stored) {
                    // completed by its first exchange: the group was never stored, so there is nothing to confirm (a
                    // recoverable repository would not find it, and it would be kept as unconfirmed for good)
                    confirmed = true;
                } else if (isRecoverableRepository()) {
                    confirmed = confirmWithResult(exchange.getContext());
                } else {
                    aggregationRepository.confirm(exchange.getContext(), exchangeId);
                    confirmed = true;
                }
                // and remove redelivery state as well
                redeliveryState.remove(exchangeId);
                if (!confirmed) {
                    unconfirmedCompleteExchanges.add(exchangeId);
                }
            } finally {
                // must remember to remove in progress when we are complete
                inProgressCompleteExchanges.remove(exchangeId);
                inProgressCount.decrement();
            }
        }

        private boolean confirmWithResult(CamelContext context) {
            try {
                return ((RecoverableAggregationRepository) aggregationRepository).confirmWithResult(context, exchangeId);
            } catch (VirtualMachineError e) {
                // left as before: a JVM-level failure is not handled here
                throw e;
            } catch (RuntimeException | Error e) {
                // the exchange was processed: keep it as not confirmed, as when the repository returns false, so the
                // recover task tries to confirm it again instead of recovering it and sending it again
                LOG.warn("Error confirming the aggregated exchange with id: {}, which was processed. It is kept as not"
                         + " confirmed: the recover task will try to confirm it again, and will not send it again.",
                        exchangeId, e);
                return false;
            }
        }

        @Override
        public String toString() {
            return "AggregateOnCompletion";
        }
    }

    /**
     * Background task that looks for aggregated exchanges which is triggered by completion timeouts.
     */
    private final class AggregationTimeoutMap extends DefaultTimeoutMap<String, String> {

        // the keys whose completion by timeout failed and is tried again: only the first failure is logged at WARN, so
        // that a failure that does not go away does not log a WARN at every check
        private final Set<String> retriedKeys = ConcurrentHashMap.newKeySet();

        private AggregationTimeoutMap(ScheduledExecutorService executor, long requestMapPollTimeMillis) {
            // do NOT use locking on the timeout map as this aggregator has its own shared lock we will use instead
            super(executor, requestMapPollTimeMillis, optimisticLocking);
            addListener(this::onEviction);
        }

        @Override
        public String put(String key, String value, long timeoutMillis) {
            // a new message or group for the key: a failure of its timeout is a new one
            forgetRetry(key);
            return super.put(key, value, timeoutMillis);
        }

        @Override
        public String remove(String key) {
            forgetRetry(key);
            return super.remove(key);
        }

        private void forgetRetry(String key) {
            if (!retriedKeys.isEmpty()) {
                retriedKeys.remove(key);
            }
        }

        @Override
        protected void purge() {
            // wait for lock to be created
            if (lock != null) {
                // must acquire the shared aggregation lock to be able to purge
                lock.lock();
                try {
                    super.purge();
                } finally {
                    lock.unlock();
                }
            }
        }

        private void onEviction(Listener.Type type, String key, String exchangeId) {
            if (type != Listener.Type.Evict) {
                return;
            }
            try {
                doOnEviction(key, exchangeId);
                forgetRetry(key);
            } catch (VirtualMachineError e) {
                // left as before: a JVM-level failure is not handled here
                throw e;
            } catch (Throwable e) {
                // also an Error of the aggregation strategy (its timeout or onCompletion), as for an exception
                // the entry is no longer in the timeout map, and the timeout map ignores errors of its listeners, so
                // without a new entry a group the repository could not read or remove would never time out (an entry
                // that a new message for the key has put in the meantime is kept)
                long delay = getCompletionTimeoutCheckerInterval();
                if (retriedKeys.add(key)) {
                    LOG.warn("Error completing the group with correlation key: {} by its completion timeout,"
                             + " will try again every {} ms (further failures for this key are logged at DEBUG)."
                             + " Caused by: {}",
                            key, delay, e.toString());
                    LOG.debug("Error completing the group with correlation key: {} by its completion timeout", key, e);
                } else {
                    LOG.debug("Error completing the group with correlation key: {} by its completion timeout again,"
                              + " will try again in {} ms",
                            key, delay, e);
                }
                if (isRunAllowed()) {
                    putIfAbsent(key, exchangeId, delay);
                }
            }
        }

        private void doOnEviction(String key, String exchangeId) {
            log.debug("Completion timeout triggered for correlation key: {}", key);

            // with optimistic locking the exchange id in the entry can belong to a group that has been completed
            // while a newer group for the same key is in the repository, so the repository decides (see below)
            boolean inProgress = !optimisticLocking && inProgressCompleteExchanges.contains(exchangeId);
            if (inProgress) {
                log.trace("Aggregated exchange with id: {} is already in progress.", exchangeId);
                return;
            }

            // get the aggregated exchange
            boolean evictionStolen = false;
            Exchange answer = aggregationRepository.get(camelContext, key);
            if (answer == null) {
                evictionStolen = true;
            } else if (isGroupTimeout() && answer.getProperty(ExchangePropertyKey.AGGREGATED_TIMEOUT) == null) {
                // the entry is left over from a completed group, and the current group has no completion timeout
                log.debug("Completion timeout for correlation key: {} is left over from a completed group, as the group"
                          + " has no completion timeout",
                        key);
            } else {
                // indicate it was completed by timeout
                answer.setProperty(ExchangePropertyKey.AGGREGATED_COMPLETED_BY, COMPLETED_BY_TIMEOUT);
                try {
                    answer = onCompletion(key, answer, answer, true, false);
                    if (answer != null) {
                        onSubmitCompletion(key, answer);
                    }
                } catch (OptimisticLockingAggregationRepository.OptimisticLockingException e) {
                    evictionStolen = true;
                }
            }

            if (optimisticLocking && evictionStolen) {
                log.debug("Another Camel instance has already successfully correlated or processed this timeout eviction "
                          + "for exchange with id: {} and correlation id: {}",
                        exchangeId, key);
            }
        }
    }

    /**
     * Background task that triggers completion based on interval.
     */
    private final class AggregationIntervalTask implements Runnable {

        @Override
        public void run() {
            // only run if CamelContext has been fully started or is stopping (when completeAllOnStop is enabled)
            boolean allow = camelContext.getStatus().isStarted()
                    || (completeAllOnStop && camelContext.getStatus().isStopping());
            if (!allow) {
                LOG.trace("Completion interval task cannot start due CamelContext({}) has not been started yet",
                        camelContext.getName());
                return;
            }

            LOG.trace("Starting completion interval task");

            // must catch and log exception otherwise the executor will not schedule next interval task
            try {
                // trigger completion for all in the repository
                Set<String> keys = aggregationRepository.getKeys();

                if (keys != null && !keys.isEmpty()) {
                    // must acquire the shared aggregation lock to be able to trigger interval completion
                    lock.lock();
                    try {
                        for (String key : keys) {
                            boolean stolenInterval = false;
                            Exchange exchange = aggregationRepository.get(camelContext, key);
                            if (exchange == null) {
                                stolenInterval = true;
                            } else {
                                LOG.trace("Completion interval triggered for correlation key: {}", key);
                                // indicate it was completed by interval
                                exchange.setProperty(ExchangePropertyKey.AGGREGATED_COMPLETED_BY, COMPLETED_BY_INTERVAL);
                                try {
                                    Exchange answer = onCompletion(key, exchange, exchange, false, false);
                                    if (answer != null) {
                                        onSubmitCompletion(key, answer);
                                    }
                                } catch (OptimisticLockingAggregationRepository.OptimisticLockingException e) {
                                    stolenInterval = true;
                                }
                            }
                            if (optimisticLocking && stolenInterval) {
                                LOG.debug(
                                        "Another Camel instance has already processed this interval aggregation for exchange with correlation id: {}",
                                        key);
                            }
                        }
                    } finally {
                        lock.unlock();
                    }
                }
            } catch (VirtualMachineError e) {
                // left as before: a JVM-level failure is not handled, and ends the interval task
                throw e;
            } catch (Throwable e) {
                // also an Error (such as of the aggregation strategy), which would otherwise end the interval task
                LOG.warn("Error during completion interval task. This exception is ignored.", e);
            }

            LOG.trace("Completion interval task complete");
        }
    }

    /**
     * Background task that looks for aggregated exchanges to recover.
     */
    private final class RecoverTask implements Runnable {
        private final RecoverableAggregationRepository recoverable;

        private RecoverTask(RecoverableAggregationRepository recoverable) {
            this.recoverable = recoverable;
        }

        @Override
        public void run() {
            // only run if CamelContext has been fully started
            if (!camelContext.getStatus().isStarted()) {
                LOG.trace("Recover check cannot start due CamelContext({}) has not been started yet", camelContext.getName());
                return;
            }
            // a recover check of an earlier start may still run (a stop does not wait for it): two checks must not run
            // at the same time, as they share the exchanges in progress
            LOG.trace("Starting recover check");
            if (!recoveryInProgress.compareAndSet(false, true)) {
                LOG.debug("Skipping recover check as the previous recover check is still running");
                return;
            }
            try {
                // copy the current in progress before doing scan
                inProgressCompleteExchangesForRecoveryTask.clear();
                inProgressCompleteExchangesForRecoveryTask.addAll(inProgressCompleteExchanges);
                // These are delivered but still in complete repository!
                inProgressCompleteExchangesForRecoveryTask.addAll(unconfirmedCompleteExchanges);
                final Set<String> exchangeIds = recoverable.scan(camelContext);
                // the redelivery state is kept across a route stop and start: drop the state of the exchanges that are
                // no longer in the repository (such as confirmed by another node), only this task adds to it
                redeliveryState.keySet().retainAll(exchangeIds);
                for (String exchangeId : exchangeIds) {

                    // we may shutdown while doing recovery
                    if (!isRunAllowed()) {
                        LOG.info("We are shutting down so stop recovering");
                        return;
                    }
                    // a start creates a new lock, so unlock the lock that was locked
                    final Lock recoverLock = lock;
                    recoverLock.lock();
                    try {
                        // consider in progress if it was in progress before we did the scan, or currently after we did the scan
                        // (or is being completed and not yet registered as in progress)
                        // its safer to consider it in progress than risk duplicates due both in progress + recovered
                        final boolean inProgress = inProgressCompleteExchangesForRecoveryTask.contains(exchangeId)
                                || completingExchanges.containsKey(exchangeId);
                        if (inProgress) {
                            LOG.trace("Aggregated exchange with id: {} is already in progress.", exchangeId);
                            if (unconfirmedCompleteExchanges.contains(exchangeId)) {
                                retryConfirm(exchangeId);
                            }
                        } else {
                            LOG.debug("Loading aggregated exchange with id: {} to be recovered.", exchangeId);
                            Exchange exchange = recoverable.recover(camelContext, exchangeId);
                            if (exchange != null) {
                                // get the correlation key
                                String key = exchange.getProperty(ExchangePropertyKey.AGGREGATED_CORRELATION_KEY, String.class);
                                // and mark it as redelivered
                                exchange.getIn().setHeader(Exchange.REDELIVERED, Boolean.TRUE);

                                // get the current redelivery data
                                RedeliveryData data = redeliveryState.get(exchange.getExchangeId());

                                // if we are exhausted, then move to dead letter channel
                                // (without a dead letter channel there is no limit, so keep redelivering)
                                if (data != null && recoverable.getDeadLetterUri() != null
                                        && recoverable.getMaximumRedeliveries() > 0
                                        && data.redeliveryCounter >= recoverable.getMaximumRedeliveries()) {
                                    LOG.warn("The recovered exchange is exhausted after {} attempts, will now be moved to "
                                             + "dead letter channel: {}",
                                            recoverable.getMaximumRedeliveries(), recoverable.getDeadLetterUri());

                                    // send to DLC
                                    try {
                                        // set redelivery counter
                                        exchange.getIn().setHeader(Exchange.REDELIVERY_COUNTER, data.redeliveryCounter);
                                        // and prepare for sending to DLC
                                        exchange.getExchangeExtension().setRedeliveryExhausted(false);
                                        exchange.setRollbackOnly(false);
                                        deadLetterProducerTemplate.send(recoverable.getDeadLetterUri(), exchange);
                                    } catch (Exception e) {
                                        exchange.setException(e);
                                    }

                                    // handle if failed
                                    if (exchange.getException() != null) {
                                        getExceptionHandler()
                                                .handleException("Failed to move recovered Exchange to dead letter channel: "
                                                                 + recoverable.getDeadLetterUri(),
                                                        exchange,
                                                        exchange.getException());
                                    } else {
                                        // it was ok, so it is done (remove its redelivery state as well), and confirm it,
                                        // so we wont recover it again
                                        redeliveryState.remove(exchange.getExchangeId());
                                        confirmMovedToDeadLetter(exchangeId);
                                    }
                                } else {
                                    // update current redelivery state
                                    if (data == null) {
                                        // create new data
                                        data = new RedeliveryData();
                                        redeliveryState.put(exchange.getExchangeId(), data);
                                    }
                                    data.redeliveryCounter++;

                                    // set redelivery counter
                                    exchange.getIn().setHeader(Exchange.REDELIVERY_COUNTER, data.redeliveryCounter);
                                    if (recoverable.getDeadLetterUri() != null && recoverable.getMaximumRedeliveries() > 0) {
                                        exchange.getIn().setHeader(Exchange.REDELIVERY_MAX_COUNTER,
                                                recoverable.getMaximumRedeliveries());
                                    }

                                    LOG.debug("Delivery attempt: {} to recover aggregated exchange with id: {}",
                                            data.redeliveryCounter, exchangeId);

                                    // not exhaust so resubmit the recovered exchange
                                    try {
                                        onSubmitCompletion(key, exchange);
                                    } catch (VirtualMachineError e) {
                                        // left as before: a JVM-level failure is not handled, and ends the recover task
                                        throw e;
                                    } catch (RuntimeException | Error e) {
                                        // it has been failed and passed to the exception handler, and is recovered
                                        // again on a later run, so go on with the other exchanges
                                        LOG.debug("Error resubmitting recovered exchange with id: {}", exchangeId, e);
                                    }
                                }
                            }
                        }
                    } finally {
                        recoverLock.unlock();
                    }
                }
            } catch (VirtualMachineError e) {
                // left as before: a JVM-level failure is not handled, and ends the recover task
                throw e;
            } catch (Throwable e) {
                // must catch and log exception (also an Error) otherwise the executor will not schedule next recover task
                LOG.warn("Error during recover task. This exception is ignored.", e);
            } finally {
                // clear the snapshot before a recover check of a new start can begin: it takes its own snapshot then
                inProgressCompleteExchangesForRecoveryTask.clear();
                recoveryInProgress.set(false);
            }
            LOG.trace("Recover check complete");
        }

        private void retryConfirm(String exchangeId) {
            // Confirm that the exchange was processed
            boolean confirmed;
            try {
                confirmed = recoverable.confirmWithResult(camelContext, exchangeId);
            } catch (VirtualMachineError e) {
                // left as before: a JVM-level failure is not handled, and ends the recover task
                throw e;
            } catch (RuntimeException | Error e) {
                // as when it returns false: try again on the next run, and go on with the other exchanges of the scan
                LOG.warn("Still unable to confirm removal of exchange {}. Caused by: {}", exchangeId, e.toString());
                LOG.debug("Error confirming removal of exchange {}", exchangeId, e);
                return;
            }
            if (confirmed) {
                unconfirmedCompleteExchanges.remove(exchangeId);
                LOG.debug("Removal of exchange {} confirmed.", exchangeId);
            } else {
                LOG.warn("Still unable to confirm removal of exchange {}.", exchangeId);
            }
        }

        private void confirmMovedToDeadLetter(String exchangeId) {
            boolean confirmed;
            try {
                confirmed = recoverable.confirmWithResult(camelContext, exchangeId);
            } catch (VirtualMachineError e) {
                // left as before: a JVM-level failure is not handled, and ends the recover task
                throw e;
            } catch (RuntimeException | Error e) {
                // as when it returns false, and go on with the other exchanges of the scan
                LOG.warn("Error confirming the recovered exchange with id: {}, which was moved to the dead letter channel."
                         + " It is kept as not confirmed: the recover task will try to confirm it again, and will not move it"
                         + " again.",
                        exchangeId, e);
                confirmed = false;
            }
            if (!confirmed) {
                // keep it as not confirmed, as a processed exchange whose confirm failed (AggregateOnCompletion), so the
                // recover task tries to confirm it again instead of recovering it and moving it again
                unconfirmedCompleteExchanges.add(exchangeId);
            }
        }
    }

    @Override
    protected void doStart() throws Exception {
        CamelContextAware.trySetCamelContext(aggregationRepository, camelContext);
        CamelContextAware.trySetCamelContext(aggregationStrategy, camelContext);
        if (aggregationStrategy.canPreComplete()) {
            preCompletion = true;
            LOG.info("Aggregator {} is in pre-completion mode.", getId());
        }

        if (!preCompletion) {
            // if not in pre completion mode then check we configured the completion required
            if (getCompletionTimeout() <= 0 && getCompletionInterval() <= 0 && getCompletionSize() <= 0
                    && getCompletionPredicate() == null
                    && !isCompletionFromBatchConsumer() && getCompletionTimeoutExpression() == null
                    && getCompletionSizeExpression() == null) {
                throw new IllegalStateException(
                        "At least one of the completions options"
                                                + " [completionTimeout, completionInterval, completionSize, completionPredicate, completionFromBatchConsumer] must be set");
            }
        }

        if (getCloseCorrelationKeyOnCompletion() != null) {
            if (getCloseCorrelationKeyOnCompletion() > 0) {
                LOG.info("Using ClosedCorrelationKeys with a LRUCache with a capacity of {}",
                        getCloseCorrelationKeyOnCompletion());
                closedCorrelationKeys = LRUCacheFactory.newLRUCache(getCloseCorrelationKeyOnCompletion());
            } else {
                LOG.info("Using ClosedCorrelationKeys with unbounded capacity");
                closedCorrelationKeys = new ConcurrentHashMap<>();
            }
        }

        if (aggregationRepository == null) {
            // Auto-discover a KeyValueRepository from the registry and wrap it
            KeyValueRepository kvRepo = camelContext.getRegistry().findSingleByType(KeyValueRepository.class);
            if (kvRepo != null) {
                // every aggregator without a repository discovers the same KeyValueRepository, so each one keeps its
                // completed exchanges under its own name and recovers only those
                String recoveryName = routeId != null && id != null ? routeId + "/" + id : null;
                setAggregationRepository(new KeyValueAggregationRepository(kvRepo, recoveryName));
                LOG.info("Auto-discovered KeyValueRepository from registry, wrapping as AggregationRepository");
            } else {
                aggregationRepository = new MemoryAggregationRepository(optimisticLocking);
                LOG.info("Defaulting to MemoryAggregationRepository");
            }
        }

        if (optimisticLocking) {
            if (!(aggregationRepository instanceof OptimisticLockingAggregationRepository)) {
                throw new IllegalArgumentException(
                        "Optimistic locking cannot be enabled without using an AggregationRepository that implements OptimisticLockingAggregationRepository");
            }
            LOG.info("Optimistic locking is enabled");
        }

        ServiceHelper.startService(aggregationStrategy, processor, aggregationRepository);

        // should we use recover checker
        if (isRecoverableRepository()) {
            RecoverableAggregationRepository recoverable = (RecoverableAggregationRepository) aggregationRepository;
            if (recoverable.isUseRecovery()) {
                long interval = recoverable.getRecoveryInterval();
                if (interval <= 0) {
                    throw new IllegalArgumentException(
                            "AggregationRepository has recovery enabled and the RecoveryInterval option must be a positive number, was: "
                                                       + interval);
                }

                // create a background recover thread to check every interval
                recoverService
                        = camelContext.getExecutorServiceManager().newScheduledThreadPool(this, "AggregateRecoverChecker", 1);
                Runnable recoverTask = new RecoverTask(recoverable);
                LOG.info("Using RecoverableAggregationRepository by scheduling recover checker to run every {} millis.",
                        interval);
                // use fixed delay so there is X interval between each run
                recoverService.scheduleWithFixedDelay(recoverTask, 1000L, interval, TimeUnit.MILLISECONDS);

                if (recoverable.getDeadLetterUri() != null) {
                    int max = recoverable.getMaximumRedeliveries();
                    if (max <= 0) {
                        throw new IllegalArgumentException("Option maximumRedeliveries must be a positive number, was: " + max);
                    }
                    LOG.info("After {} failed redelivery attempts Exchanges will be moved to deadLetterUri: {}", max,
                            recoverable.getDeadLetterUri());

                    // dead letter uri must be a valid endpoint
                    Endpoint endpoint = camelContext.getEndpoint(recoverable.getDeadLetterUri());
                    if (endpoint == null) {
                        throw new NoSuchEndpointException(recoverable.getDeadLetterUri());
                    }
                    deadLetterProducerTemplate = camelContext.createProducerTemplate();
                } else if (recoverable.getMaximumRedeliveries() > 0) {
                    LOG.info("No deadLetterUri is configured, so maximumRedeliveries: {} has no effect, and recovered"
                             + " Exchanges are redelivered until they succeed",
                            recoverable.getMaximumRedeliveries());
                }
            }
        }

        if (getCompletionInterval() > 0 && getCompletionTimeout() > 0) {
            throw new IllegalArgumentException("Only one of completionInterval or completionTimeout can be used, not both.");
        }
        if (getCompletionInterval() > 0) {
            LOG.info("Using CompletionInterval to run every {} millis.", getCompletionInterval());
            if (getTimeoutCheckerExecutorService() == null) {
                setTimeoutCheckerExecutorService(camelContext.getExecutorServiceManager().newSingleThreadScheduledExecutor(this,
                        AGGREGATE_TIMEOUT_CHECKER));
                shutdownTimeoutCheckerExecutorService = true;
            }
            // trigger completion based on interval
            getTimeoutCheckerExecutorService().scheduleAtFixedRate(new AggregationIntervalTask(), getCompletionInterval(),
                    getCompletionInterval(), TimeUnit.MILLISECONDS);
        }

        // start timeout service if its in use
        if (getCompletionTimeout() > 0 || getCompletionTimeoutExpression() != null) {
            LOG.info("Using CompletionTimeout to trigger after {} millis of inactivity.", getCompletionTimeout());
            if (getTimeoutCheckerExecutorService() == null) {
                setTimeoutCheckerExecutorService(camelContext.getExecutorServiceManager().newSingleThreadScheduledExecutor(this,
                        AGGREGATE_TIMEOUT_CHECKER));
                shutdownTimeoutCheckerExecutorService = true;
            }
            // check for timed out aggregated messages once every second
            timeoutMap = new AggregationTimeoutMap(getTimeoutCheckerExecutorService(), getCompletionTimeoutCheckerInterval());
            // fill in existing timeout values from the aggregation repository, for example if a restart occurred, then we
            // need to re-establish the timeout map so timeout can trigger
            restoreTimeoutMapFromAggregationRepository();
            ServiceHelper.startService(timeoutMap);
        }

        if (aggregateController == null) {
            aggregateController = new DefaultAggregateController();
        }
        aggregateController.onStart(this);

        if (optimisticLocking) {
            lock = NoLock.INSTANCE;
            if (getOptimisticLockingExecutorService() == null) {
                setOptimisticLockingExecutorService(camelContext.getExecutorServiceManager()
                        .newSingleThreadScheduledExecutor(this, AGGREGATE_OPTIMISTIC_LOCKING_EXECUTOR));
                shutdownOptimisticLockingExecutorService = true;
            }
        } else {
            lock = new ReentrantLock();
        }
    }

    @Override
    protected void doStop() throws Exception {
        // note: we cannot do doForceCompletionOnStop from this doStop method
        // as this is handled in the prepareShutdown method which is also invoked when stopping a route
        // and is better suited for preparing to shutdown than this doStop method is

        if (aggregateController != null) {
            aggregateController.onStop(this);
        }

        if (recoverService != null) {
            camelContext.getExecutorServiceManager().shutdown(recoverService);
        }

        if (shutdownTimeoutCheckerExecutorService && timeoutCheckerExecutorService != null) {
            camelContext.getExecutorServiceManager().shutdown(timeoutCheckerExecutorService);
            timeoutCheckerExecutorService = null;
            shutdownTimeoutCheckerExecutorService = false;
        }

        ServiceHelper.stopService(timeoutMap, processor, deadLetterProducerTemplate);

        if (closedCorrelationKeys != null) {
            // it may be a service so stop it as well
            ServiceHelper.stopService(closedCorrelationKeys);
            closedCorrelationKeys.clear();
        }
        batchConsumerCorrelationKeys.clear();
        // the redelivery state is kept, so the recover task of the next start goes on counting the redeliveries of
        // the exchanges still in the repository (it is cleared in doShutdown)
    }

    @Override
    public void prepareShutdown(boolean suspendOnly, boolean forced) {
        if (suspendOnly) {
            // only complete the groups when stopping (not when suspending)
            return;
        }
        // we are shutting down, so force completion if this option was enabled
        // but only do this when forced=false, as that is when we have chance to
        // send out new messages to be routed by Camel. When forced=true, then
        // we have to shutdown in a hurry
        if (!forced && (forceCompletionOnStop || completeAllOnStop)) {
            doForceCompletionOnStop();
        }
    }

    @Override
    public boolean deferShutdown(ShutdownRunningTask shutdownRunningTask) {
        // not in use
        return true;
    }

    @Override
    public int getPendingExchangesSize(boolean suspendOnly) {
        if (suspendOnly) {
            // a suspend keeps the groups (they are not completed), so there is nothing to wait for
            return 0;
        }
        int size = getPendingGroupsSize();
        if (size > 0 && completionInterval <= 0 && completionTimeout <= 0 && completionTimeoutExpression == null) {
            InflightRepository inflight = camelContext.getInflightRepository();
            if ((routeId != null ? inflight.size(routeId) : inflight.size()) == 0) {
                // the shutdown strategy calls this while it waits during a stop of the route or of the CamelContext,
                // after prepareShutdown completed the groups held when the stop started. No interval or timeout
                // completion can complete these groups during the wait, and the route is idle, so they were formed
                // during the wait (such as by a deferred seda consumer). Let the strategy end its wait (it still
                // waits for the queue of the consumer and for the other routes it stops), as it then prepares the
                // services again, which completes these groups. The completed groups still in progress are counted
                // below, as the stop must wait until they have been sent
                size = 0;
            }
        }
        return size + getInProgressPendingSize();
    }

    @Override
    public int getPendingExchangesSize() {
        return getPendingGroupsSize() + getInProgressPendingSize();
    }

    private int getPendingGroupsSize() {
        if (completeAllOnStop) {
            // we want to regard all pending exchanges in the repo as inflight
            Set<String> keys = getAggregationRepository().getKeys();
            return keys != null ? keys.size() : 0;
        } else {
            return 0;
        }
    }

    private int getInProgressPendingSize() {
        // a group that was completed (by the interval, the timeout or the prepare of a stop) is no longer in the
        // repository, but it is still pending until it has been sent to the rest of the route: the shutdown must wait
        // for it, as otherwise it stops the consumers of the routes it is sent to before it arrives
        return completeAllOnStop ? inProgressCompleteExchanges.size() : 0;
    }

    private void doForceCompletionOnStop() {
        int expected = forceCompletionOfAllGroups();

        StopWatch watch = new StopWatch();
        if (!inProgressCompleteExchanges.isEmpty()) {
            LOG.trace("Waiting for {} inflight exchanges to complete", getInProgressCompleteExchanges());
            try {
                inProgressCount.await();
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                // break out as we got interrupted such as the JVM terminating
                LOG.warn("Interrupted while waiting for {} inflight exchanges to complete.", getInProgressCompleteExchanges());
            }
        }

        if (expected > 0) {
            LOG.info("Forcing completion of all groups with {} exchanges completed in {}", expected,
                    TimeUtils.printDuration(watch.taken(), true));
        }
    }

    @Override
    protected void doShutdown() throws Exception {
        // shutdown aggregation repository and the strategy
        ServiceHelper.stopAndShutdownServices(aggregationRepository, aggregationStrategy);

        // the memory repository has dropped the groups, so release the references they held to spooled stream caches
        if (!groupSpooledStreamCaches.isEmpty()) {
            lock.lock();
            try {
                Exchange dummy = new DefaultExchange(camelContext);
                groupSpooledStreamCaches.values().forEach(spooled -> spooled.onDone(dummy));
                groupSpooledStreamCaches.clear();
            } finally {
                lock.unlock();
            }
        }

        // cleanup when shutting down
        inProgressCompleteExchanges.clear();
        completingExchanges.clear();
        redeliveryState.clear();
        inProgressCount.reset();

        if (shutdownExecutorService) {
            camelContext.getExecutorServiceManager().shutdownNow(executorService);
        }
        if (shutdownTimeoutCheckerExecutorService) {
            camelContext.getExecutorServiceManager().shutdownNow(timeoutCheckerExecutorService);
            timeoutCheckerExecutorService = null;
        }
        if (shutdownOptimisticLockingExecutorService) {
            camelContext.getExecutorServiceManager().shutdownNow(optimisticLockingExecutorService);
            optimisticLockingExecutorService = null;
        }

        super.doShutdown();
    }

    public int forceCompletionOfGroup(String key) {
        // must acquire the shared aggregation lock to be able to trigger force completion
        int total = 0;

        lock.lock();
        try {
            Exchange exchange = aggregationRepository.get(camelContext, key);
            if (exchange != null) {
                LOG.trace("Force completion triggered for correlation key: {}", key);
                // indicate it was completed by a force completion request
                exchange.setProperty(ExchangePropertyKey.AGGREGATED_COMPLETED_BY, COMPLETED_BY_FORCE);
                if (forceCompletion(key, exchange)) {
                    total = 1;
                }
            }
        } finally {
            lock.unlock();
        }
        LOG.trace("Completed force completion of group {}", key);

        if (total > 0) {
            LOG.debug("Forcing completion of group {} with {} exchanges", key, total);
        }
        return total;
    }

    public int forceCompletionOfAllGroups() {

        // only run if CamelContext has been fully started or is stopping
        boolean allow = camelContext.getStatus().isStarted() || camelContext.getStatus().isStopping();
        if (!allow) {
            LOG.warn("Cannot start force completion of all groups because CamelContext({}) has not been started",
                    camelContext.getName());
            return 0;
        }

        LOG.trace("Starting force completion of all groups task");

        // trigger completion for all in the repository
        Set<String> keys = aggregationRepository.getKeys();

        int total = 0;
        if (keys != null && !keys.isEmpty()) {
            // must acquire the shared aggregation lock to be able to trigger force completion
            lock.lock();
            total = keys.size();
            try {
                for (String key : keys) {
                    Exchange exchange = aggregationRepository.get(camelContext, key);
                    if (exchange != null) {
                        LOG.trace("Force completion triggered for correlation key: {}", key);
                        // indicate it was completed by a force completion request
                        exchange.setProperty(ExchangePropertyKey.AGGREGATED_COMPLETED_BY, COMPLETED_BY_FORCE);
                        forceCompletion(key, exchange);
                    }
                }
            } finally {
                lock.unlock();
            }
        }
        LOG.trace("Completed force completion of all groups task");

        if (total > 0) {
            LOG.debug("Forcing completion of all groups with {} exchanges", total);
        }
        return total;
    }

    public int forceDiscardingOfGroup(String key) {
        // must acquire the shared aggregation lock to be able to trigger force completion
        int total = 0;

        lock.lock();
        try {
            Exchange exchange = aggregationRepository.get(camelContext, key);
            if (exchange != null) {
                LOG.trace("Force discarded triggered for correlation key: {}", key);
                if (forceDiscarding(key, exchange)) {
                    total = 1;
                }
            }
        } finally {
            lock.unlock();
        }
        LOG.trace("Completed force discarded of group {}", key);

        if (total > 0) {
            LOG.debug("Forcing discarding of group {} with {} exchanges", key, total);
        }
        return total;
    }

    public int forceDiscardingOfAllGroups() {

        // only run if CamelContext has been fully started or is stopping
        boolean allow = camelContext.getStatus().isStarted() || camelContext.getStatus().isStopping();
        if (!allow) {
            LOG.warn("Cannot start force discarding of all groups because CamelContext({}) has not been started",
                    camelContext.getName());
            return 0;
        }

        LOG.trace("Starting force discarding of all groups task");

        // trigger completion for all in the repository
        Set<String> keys = aggregationRepository.getKeys();

        int total = 0;
        if (keys != null && !keys.isEmpty()) {
            // must acquire the shared aggregation lock to be able to trigger force completion
            lock.lock();
            total = keys.size();
            try {
                for (String key : keys) {
                    Exchange exchange = aggregationRepository.get(camelContext, key);
                    if (exchange != null) {
                        LOG.trace("Force discarded triggered for correlation key: {}", key);
                        forceDiscarding(key, exchange);
                    }
                }
            } finally {
                lock.unlock();
            }
        }
        LOG.trace("Completed force discarding of all groups task");

        if (total > 0) {
            LOG.debug("Forcing discarding of all groups with {} exchanges", total);
        }
        return total;
    }

    /**
     * Completes the group and sends the aggregated exchange. Must be called while holding the lock.
     *
     * @return {@code false} if another Camel instance has already completed the group (optimistic locking)
     */
    private boolean forceCompletion(String key, Exchange exchange) {
        try {
            Exchange answer = onCompletion(key, exchange, exchange, false, false);
            if (answer != null) {
                onSubmitCompletion(key, answer);
            }
            return true;
        } catch (OptimisticLockingAggregationRepository.OptimisticLockingException e) {
            LOG.debug("Another Camel instance has already completed the group with correlation key: {}", key);
            return false;
        }
    }

    /**
     * Discards the group. Must be called while holding the lock.
     *
     * @return {@code false} if another Camel instance has already removed the group from the repository (optimistic
     *         locking)
     */
    private boolean forceDiscarding(String key, Exchange exchange) {
        try {
            // force discarding by setting aggregate failed as true
            Exchange answer = onCompletion(key, exchange, exchange, false, true);
            if (answer != null) {
                // onCompletion only discards on aggregation failure when discardOnAggregationFailure is enabled,
                // so discard here, as otherwise the group is removed without being confirmed (and a recoverable
                // repository would recover and send it later)
                try {
                    discard(key, answer);
                } finally {
                    // onCompletion returned the exchange, so it is still marked as being completed, but it is
                    // discarded instead of passed to onSubmitCompletion, so clear the mark here
                    unmarkCompleting(answer.getExchangeId());
                }
            }
            return true;
        } catch (OptimisticLockingAggregationRepository.OptimisticLockingException e) {
            LOG.debug("Another Camel instance has already completed the group with correlation key: {}", key);
            return false;
        }
    }

    /**
     * Synchronization class to avoid busy-loop when waiting for exchanges to be processed during shutdown.
     */
    protected static final class WaitableInteger extends AbstractQueuedSynchronizer {

        // await for this integer to be equal to zero
        public void await() throws InterruptedException {
            acquireSharedInterruptibly(0); // the arg is not used, see below
        }

        // decrement the integer
        public void decrement() {
            releaseShared(-1);
        }

        // increment the integer
        public void increment() {
            releaseShared(1);
        }

        // reset the integer to zero, this call won't trigger threads blocked on an await() call
        public void reset() {
            setState(0);
        }

        // the arg is passed through from acquireSharedInterruptibly, but not used
        @Override
        protected int tryAcquireShared(int unused) {
            return (getState() == 0) ? 1 : -1;
        }

        // called from releaseShared, i.e. from increment() and decrement()
        @Override
        protected boolean tryReleaseShared(int releases) {
            for (;;) {
                int c = getState();
                int nextc = c + releases;
                if (compareAndSetState(c, nextc))
                    return nextc == 0;
            }
        }
    }

}
