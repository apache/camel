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
package org.apache.camel.impl.engine;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Objects;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentMap;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.atomic.AtomicIntegerFieldUpdater;

import org.apache.camel.AsyncCallback;
import org.apache.camel.CamelContext;
import org.apache.camel.Channel;
import org.apache.camel.DisabledAware;
import org.apache.camel.Endpoint;
import org.apache.camel.Exchange;
import org.apache.camel.ExchangePropertyKey;
import org.apache.camel.MessageHistory;
import org.apache.camel.NamedNode;
import org.apache.camel.NamedRoute;
import org.apache.camel.NonManagedService;
import org.apache.camel.Ordered;
import org.apache.camel.Processor;
import org.apache.camel.Route;
import org.apache.camel.RouteStoppingException;
import org.apache.camel.StatefulService;
import org.apache.camel.StreamCacheException;
import org.apache.camel.impl.debugger.BacklogTracer;
import org.apache.camel.impl.debugger.BacklogTracerCalls;
import org.apache.camel.impl.debugger.DefaultBacklogTracerEventMessage;
import org.apache.camel.spi.BacklogDebugger;
import org.apache.camel.spi.CamelEvent;
import org.apache.camel.spi.CamelInternalProcessorAdvice;
import org.apache.camel.spi.Debugger;
import org.apache.camel.spi.EndpointServiceLocation;
import org.apache.camel.spi.EventNotifier;
import org.apache.camel.spi.InflightRepository;
import org.apache.camel.spi.InternalProcessor;
import org.apache.camel.spi.ManagementInterceptStrategy.InstrumentationProcessor;
import org.apache.camel.spi.MessageHistoryFactory;
import org.apache.camel.spi.PooledObjectFactory;
import org.apache.camel.spi.ReactiveExecutor;
import org.apache.camel.spi.RoutePolicy;
import org.apache.camel.spi.ShutdownStrategy;
import org.apache.camel.spi.StreamCachingStrategy;
import org.apache.camel.spi.Synchronization;
import org.apache.camel.spi.SynchronizationRouteAware;
import org.apache.camel.spi.Tracer;
import org.apache.camel.spi.Transformer;
import org.apache.camel.spi.UnitOfWork;
import org.apache.camel.spi.UnitOfWorkFactory;
import org.apache.camel.support.CamelContextHelper;
import org.apache.camel.support.DefaultConsumer;
import org.apache.camel.support.EventHelper;
import org.apache.camel.support.ExchangeHelper;
import org.apache.camel.support.LoggerHelper;
import org.apache.camel.support.MessageHelper;
import org.apache.camel.support.OrderedComparator;
import org.apache.camel.support.PluginHelper;
import org.apache.camel.support.SimpleEventNotifierSupport;
import org.apache.camel.support.StepHelper;
import org.apache.camel.support.SynchronizationAdapter;
import org.apache.camel.support.UnitOfWorkHelper;
import org.apache.camel.support.processor.DelegateAsyncProcessor;
import org.apache.camel.support.service.ServiceHelper;
import org.apache.camel.util.ObjectHelper;
import org.apache.camel.util.StopWatch;
import org.apache.camel.util.StringHelper;
import org.apache.camel.util.json.JsonObject;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import static java.util.Objects.requireNonNull;
import static org.apache.camel.impl.engine.DefaultChannel.getOrCreateBacklogTracer;

/**
 * Internal {@link Processor} that Camel routing engine used during routing for cross cutting functionality such as:
 * <ul>
 * <li>Execute {@link UnitOfWork}</li>
 * <li>Keeping track which route currently is being routed</li>
 * <li>Execute {@link RoutePolicy}</li>
 * <li>Gather JMX performance statistics</li>
 * <li>Tracing</li>
 * <li>Debugging</li>
 * <li>Message History</li>
 * <li>Stream Caching</li>
 * <li>{@link Transformer}</li>
 * </ul>
 * ... and more.
 * <p>
 * This implementation executes this cross cutting functionality as a {@link CamelInternalProcessorAdvice} advice
 * (before and after advice) by executing the {@link CamelInternalProcessorAdvice#before(org.apache.camel.Exchange)} and
 * {@link CamelInternalProcessorAdvice#after(org.apache.camel.Exchange, Object)} callbacks in correct order during
 * routing. This reduces number of stack frames needed during routing, and reduce the number of lines in stacktraces, as
 * well makes debugging the routing engine easier for end users.
 * <p>
 * <b>Debugging tips:</b> Camel end users who want to debug their Camel applications with the Camel source code, then
 * make sure to read the source code of this class about the debugging tips, which you can find in the
 * {@link #process(org.apache.camel.Exchange, org.apache.camel.AsyncCallback)} method.
 * <p>
 * The added advices can implement {@link Ordered} to control in which order the advices are executed.
 */
public class CamelInternalProcessor extends DelegateAsyncProcessor implements InternalProcessor {

    private static final Logger LOG = LoggerFactory.getLogger(CamelInternalProcessor.class);

    private static final Object[] EMPTY_STATES = new Object[0];

    private static final AtomicIntegerFieldUpdater<AsyncAfterTask> AWAITED
            = AtomicIntegerFieldUpdater.newUpdater(AsyncAfterTask.class, "awaited");

    final CamelContext camelContext;
    private final ReactiveExecutor reactiveExecutor;
    private final ShutdownStrategy shutdownStrategy;
    private final List<CamelInternalProcessorAdvice<?>> advices = new ArrayList<>();
    private byte statefulAdvices;
    private PooledObjectFactory<CamelInternalTask> taskFactory;
    // the id of the step, when this is the channel of a step that asks the step hook itself, as it has no error handler
    // that does (set by DefaultChannel)
    String stepHookNodeId;
    // whether the processor has no error handler around it (set by DefaultChannel for a step without an error handler,
    // such as the steps of a doTry or an onException, or through setCatchProcessorThrows): this then catches an exception that the processor throws instead of
    // calling the callback, which would otherwise be dropped by the reactive executor and leave the exchange hanging
    boolean catchProcessorThrows;
    // whether to not call the processor when stream caching of the message body has failed before it, as the body may be
    // partly read (set by DefaultChannel for a step without an error handler, which would stop it otherwise). Not for
    // other failures: a circuit breaker can start a call late, when its exchange already failed with the timeout
    boolean skipWhenStreamCachingFailed;

    public CamelInternalProcessor(CamelContext camelContext) {
        this.camelContext = camelContext;
        this.reactiveExecutor = requireNonNull(camelContext.getCamelContextExtension().getReactiveExecutor());
        this.shutdownStrategy = camelContext.getShutdownStrategy();
    }

    public CamelInternalProcessor(CamelContext camelContext, Processor processor) {
        super(processor);
        this.camelContext = camelContext;
        this.reactiveExecutor = camelContext.getCamelContextExtension().getReactiveExecutor();
        this.shutdownStrategy = camelContext.getShutdownStrategy();
    }

    @Override
    protected void doBuild() throws Exception {
        boolean pooled = camelContext.getCamelContextExtension().getExchangeFactory().isPooled();

        // only create pooled task factory
        if (pooled) {
            taskFactory = new CamelInternalPooledTaskFactory();
            int capacity = camelContext.getCamelContextExtension().getExchangeFactory().getCapacity();
            taskFactory.setCapacity(capacity);
            LOG.trace("Using TaskFactory: {}", taskFactory);
        }

        ServiceHelper.buildService(taskFactory, processor);
    }

    @Override
    protected void doShutdown() throws Exception {
        super.doShutdown();
        ServiceHelper.stopAndShutdownServices(taskFactory, processor);
    }

    @Override
    public void addAdvice(CamelInternalProcessorAdvice<?> advice) {
        advices.add(advice);
        // ensure advices are sorted so they are in the order we want
        advices.sort(OrderedComparator.get());

        if (advice.hasState()) {
            statefulAdvices++;
        }
    }

    @Override
    public void removeAdvice(CamelInternalProcessorAdvice<?> advice) {
        if (advices.remove(advice) && advice.hasState()) {
            statefulAdvices--;
        }
    }

    @Override
    public <T> T getAdvice(Class<T> type) {
        for (CamelInternalProcessorAdvice<?> task : advices) {
            Object advice = unwrap(task);
            if (type.isInstance(advice)) {
                return type.cast(advice);
            }
        }
        return null;
    }

    @Override
    public void addRoutePolicyAdvice(List<RoutePolicy> routePolicyList) {
        addAdvice(new CamelInternalProcessor.RoutePolicyAdvice(routePolicyList));
    }

    @Override
    public void addRouteInflightRepositoryAdvice(InflightRepository inflightRepository, String routeId) {
        addAdvice(new CamelInternalProcessor.RouteInflightRepositoryAdvice(inflightRepository, routeId));
    }

    @Override
    public void addRouteLifecycleAdvice(CamelContext camelContext, Route route, NamedRoute node) {
        addAdvice(new CamelInternalProcessor.RouteLifecycleAdvice());
        if (route.isStreamCaching()) {
            addAdvice(new StreamCachingAdvice(camelContext.getStreamCachingStrategy()));
        }
        if (camelContext.isBacklogTracingStandby() || route.isBacklogTracing()) {
            addAdvice(new BacklogTracerRouteAdvice(camelContext, node));
        }
    }

    @Override
    public void addManagementInterceptStrategy(InstrumentationProcessor processor) {
        addAdvice(CamelInternalProcessor.wrap(processor));
    }

    /**
     * Whether to catch an exception that the wrapped processor throws from {@code process(exchange, callback)}, instead
     * of setting it on the exchange, and fail the exchange with it. For a processor with no error handler around it, as
     * {@link DefaultChannel} does for a step without an error handler. Must be set before this processor is used.
     */
    public void setCatchProcessorThrows(boolean catchProcessorThrows) {
        this.catchProcessorThrows = catchProcessorThrows;
    }

    @Override
    public void setRouteOnAdvices(Route route) {
        RoutePolicyAdvice task = getAdvice(RoutePolicyAdvice.class);
        if (task != null) {
            task.setRoute(route);
        }
        RouteLifecycleAdvice task2 = getAdvice(RouteLifecycleAdvice.class);
        if (task2 != null) {
            task2.setRoute(route);
        }
        BacklogTracerRouteAdvice task3 = getAdvice(BacklogTracerRouteAdvice.class);
        if (task3 != null) {
            task3.setRoute(route);
        }
    }

    private void finishAfterAdvice(CamelInternalTask task, Exchange exchange, AsyncCallback originalCallback) {
        try {
            AdviceIterator.runAfterTasks(advices, task.getStates(), exchange);
        } finally {
            // ----------------------------------------------------------
            // CAMEL END USER - DEBUG ME HERE +++ START +++
            // ----------------------------------------------------------
            // callback must be called
            if (originalCallback != null) {
                reactiveExecutor.schedule(originalCallback);
            }
            // ----------------------------------------------------------
            // CAMEL END USER - DEBUG ME HERE +++ END +++
            // ----------------------------------------------------------

            // task is done so reset
            if (taskFactory != null) {
                taskFactory.release(task);
            }
        }
    }

    /**
     * A non-pooled callback for steps that need neither per-advice state nor a guard against a throwing processor.
     */
    private final class StatelessTask implements CamelInternalTask {
        private Exchange exchange;
        private AsyncCallback originalCallback;

        @Override
        public void prepare(Exchange exchange, AsyncCallback originalCallback) {
            this.exchange = exchange;
            this.originalCallback = originalCallback;
        }

        @Override
        public Object[] getStates() {
            return EMPTY_STATES;
        }

        @Override
        public void reset() {
            exchange = null;
            originalCallback = null;
        }

        @Override
        public void done(boolean doneSync) {
            finishAfterAdvice(this, exchange, originalCallback);
        }
    }

    private final class AsyncAfterTask implements CamelInternalTask {

        private final Object[] states;
        private Exchange exchange;
        private AsyncCallback originalCallback;
        // only when catchProcessorThrows: n while the callback of call n of the processor with this task is still to
        // come, and -n once call n is settled (0 before the first call). The callback (done) and the takeover of a
        // processor that throws before it calls the callback compete for it (compareAndSet from n to -n), so the
        // exchange is continued exactly once. The calls are numbered because pooled tasks are reused. The counter
        // fits in the padding with 12-byte object headers, but increases the size with compact headers.
        volatile int awaited;

        private AsyncAfterTask(Object[] states) {
            this.states = states;
        }

        @Override
        public void prepare(Exchange exchange, AsyncCallback originalCallback) {
            this.exchange = exchange;
            this.originalCallback = originalCallback;
            if (catchProcessorThrows) {
                int call = Math.abs(awaited) + 1;
                if (call <= 0) {
                    // the numbers wrap around after Integer.MAX_VALUE calls
                    call = 1;
                }
                // an ordered write is enough: the callback reaches another thread only through a hand-off that
                // publishes it
                AWAITED.lazySet(this, call);
            }
        }

        @Override
        public Object[] getStates() {
            return states;
        }

        @Override
        public void reset() {
            Arrays.fill(this.states, null);
            this.exchange = null;
            this.originalCallback = null;
        }

        @Override
        public void done(boolean doneSync) {
            if (catchProcessorThrows) {
                final int call = awaited;
                if (call <= 0 || !AWAITED.compareAndSet(this, call, -call)) {
                    // the logs here do not read the exchange id: it is created on first use, and the exchange may be
                    // in use on another thread
                    // (stepHookNodeId is the id of the step in a channel without an error handler)
                    LOG.warn("The callback of {} (step {}) was called when it was no longer awaited (after the processor"
                             + " had thrown an exception, which failed the exchange instead, or more than once; an"
                             + " AsyncProcessor must not throw from process). This callback is ignored.",
                            processor, stepHookNodeId);
                    return;
                }
            }
            finishAfterAdvice(this, exchange, originalCallback);
        }

        /**
         * Continues the exchange with the exception that the processor threw before it called its callback, unless the
         * callback came first.
         */
        void takeOver(int call, Throwable cause) {
            if (!AWAITED.compareAndSet(this, call, -call)) {
                // the callback continued the exchange (which may already be done, or in use on another thread, so its
                // id is not read here), so this exception is only logged
                LOG.warn("Error processing an exchange by {} (step {}) due to {}. The exchange continued, so this"
                         + " exception is ignored.",
                        processor, stepHookNodeId, cause.getMessage(), cause);
                return;
            }
            // this task still holds the exchange and the callback of this call: only the callback, by winning the
            // compareAndSet, could have released it. Fail the exchange, as when the processor sets the exception on
            // the exchange and calls the callback
            final AsyncCallback originalCallback = this.originalCallback;
            exchange.setException(cause);
            try {
                AdviceIterator.runAfterTasks(advices, states, exchange);
            } finally {
                try {
                    // the after processing of the unit of work that the callback of the processor would have done after
                    // this task (such as clearing the MDC)
                    final UnitOfWork uow = exchange.getUnitOfWork();
                    if (uow != null && uow.isBeforeAfterProcess()) {
                        uow.afterProcess(processor, exchange, this, false);
                    }
                } finally {
                    reactiveExecutor.schedule(originalCallback);
                }
                // this task is not released: the processor may still call its callback (this task), which must find no
                // call awaited and be ignored, instead of continuing an exchange that reuses this task. It keeps no
                // reference to the exchange, which a broken processor may hold on to with its callback
                reset();
            }
        }
    }

    @Override
    public boolean process(Exchange exchange, AsyncCallback originalCallback) {
        // ----------------------------------------------------------
        // CAMEL END USER - READ ME FOR DEBUGGING TIPS
        // ----------------------------------------------------------
        // If you want to debug the Camel routing engine, then there is a lot of internal functionality
        // the routing engine executes during routing messages. You can skip debugging this internal
        // functionality and instead debug where the routing engine continues routing to the next node
        // in the routes. The CamelInternalProcessor is a vital part of the routing engine, as its
        // being used in between the nodes. As an end user you can just debug the code in this class
        // in between the:
        //   CAMEL END USER - DEBUG ME HERE +++ START +++
        //   CAMEL END USER - DEBUG ME HERE +++ END +++
        // you can see in the code below within the processTransacted or processNonTransacted methods.
        // ----------------------------------------------------------

        if (processor == null || exchange.isRouteStop()) {
            // no processor or we should not continue then we are done
            originalCallback.done(true);
            return true;
        }
        if (this instanceof Channel ca && ca.getNextProcessor() instanceof DisabledAware da && da.isDisabled()) {
            // skip because the processor is disabled at runtime (in dev mode)
            originalCallback.done(true);
            return true;
        }

        if (shutdownStrategy.isForceShutdown()) {
            return processShutdown(exchange, originalCallback);
        }

        // A pool miss still needs a full task because it will be released to the pool on completion.
        CamelInternalTask afterTask;
        if (taskFactory == null && statefulAdvices == 0 && !catchProcessorThrows) {
            afterTask = new StatelessTask();
        } else {
            afterTask = taskFactory != null ? taskFactory.acquire() : null;
            if (afterTask == null) {
                afterTask = new AsyncAfterTask(statefulAdvices > 0 ? new Object[statefulAdvices] : EMPTY_STATES);
            }
        }
        Object[] states = afterTask.getStates();
        afterTask.prepare(exchange, originalCallback);

        // optimise to use object array for states, and only for the number of advices that keep state
        // optimise for loop using index access to avoid creating iterator object
        for (int i = 0, j = 0; i < advices.size(); i++) {
            CamelInternalProcessorAdvice<?> task = advices.get(i);
            try {
                Object state = task.before(exchange);
                if (task.hasState()) {
                    states[j++] = state;
                }
            } catch (Throwable e) {
                // also an Error (such as a NoClassDefFoundError of the data format of a rest binding): thrown on, it
                // would skip the after of the advices whose before ran (such as the end of the unit of work), and the
                // exchange would stay inflight
                return handleException(exchange, originalCallback, e, afterTask, i, j);
            }
        }

        // debugger can skip processing the exchange
        Object skip = exchange.removeProperty(ExchangePropertyKey.SKIP_OVER);
        if (Boolean.TRUE == skip) {
            if (LOG.isTraceEnabled()) {
                LOG.trace("Skipping exchange for exchangeId: {} -> {}", exchange.getExchangeId(), exchange);
            }
            List<MessageHistory> list = exchange.getProperty(ExchangePropertyKey.MESSAGE_HISTORY, List.class);
            if (list != null && !list.isEmpty()) {
                MessageHistory last = list.get(list.size() - 1);
                last.setDebugSkipOver(true);
            }
            // skip because the processor is specially disabled (such as from debugger)
            // the before advices have been executed, so the after advices must be executed as well
            afterTask.done(true);
            return true;
        }

        if (skipWhenStreamCachingFailed && exchange.getException() != null
                && ObjectHelper.getException(StreamCacheException.class, exchange.getException()) != null) {
            // the step must not run, but the before advices have been executed, so the after advices must be as well
            afterTask.done(true);
            return true;
        }

        if (exchange.isTransacted()) {
            return processTransacted(exchange, afterTask);
        }

        return processNonTransacted(exchange, afterTask);
    }

    private static boolean processShutdown(Exchange exchange, AsyncCallback originalCallback) {
        String msg = "Run not allowed as ShutdownStrategy is forcing shutting down, will reject executing exchange: "
                     + exchange;
        LOG.debug(msg);
        if (exchange.getException() == null) {
            exchange.setException(new RouteStoppingException(msg));
        }
        // force shutdown so we should not continue
        originalCallback.done(true);
        return true;
    }

    private boolean processNonTransacted(Exchange exchange, CamelInternalTask afterTask) {
        // read while this call owns the task: once the callback is called, the task may be released and reused
        final AsyncAfterTask guarded = catchProcessorThrows ? (AsyncAfterTask) afterTask : null;
        final int call = guarded != null ? guarded.awaited : 0;
        final AsyncCallback async = beforeProcess(exchange, afterTask);

        // ----------------------------------------------------------
        // CAMEL END USER - DEBUG ME HERE +++ START +++
        // ----------------------------------------------------------
        if (LOG.isTraceEnabled()) {
            LOG.trace("Processing exchange for exchangeId: {} -> {}", exchange.getExchangeId(), exchange);
        }
        final String nodeId = stepHookNodeId;
        boolean sync;
        try {
            sync = nodeId == null
                    ? processor.process(exchange, async)
                    : StepHelper.process(camelContext.getCamelContextExtension().getStepHook(), exchange, nodeId, processor,
                            async);
        } catch (Throwable e) {
            // a Throwable, not only an Exception, as in the other fixes of this kind (SimpleTask, RedeliveryTask,
            // NoErrorHandler): an Error such as NoClassDefFoundError thrown before the callback would also hang
            if (guarded == null || guarded.awaited != call) {
                // an error handler around the processor handles it, or the callback was called before the exception was
                // thrown and continued the exchange (this task may already be released): leave the exception to the
                // caller, as before
                throw e;
            }
            // the processor threw before it called the callback, such as an AsyncProcessor that throws from
            // process(exchange, callback) instead of setting the exception on the exchange. Take over through the
            // reactive executor, after the work already queued there, so a callback that the processor handed on and
            // that this queued work calls still comes first and continues the exchange (a callback that only work
            // queued after the takeover calls loses to it, and is ignored)
            reactiveExecutor.schedule(() -> guarded.takeOver(call, e));
            sync = false;
        }
        if (!sync) {
            // Deprecated since 4.19.0
            EventHelper.notifyExchangeAsyncProcessingStartedEvent(camelContext, exchange);
        }

        // ----------------------------------------------------------
        // CAMEL END USER - DEBUG ME HERE +++ END +++
        // ----------------------------------------------------------

        // CAMEL-18255: move uow.afterProcess handling to the callback

        if (LOG.isTraceEnabled()) {
            logExchangeContinuity(exchange, sync);
        }
        return sync;
    }

    private static void logExchangeContinuity(Exchange exchange, boolean sync) {
        LOG.trace("Exchange processed and is continued routed {} for exchangeId: {} -> {}",
                sync ? "synchronously" : "asynchronously",
                exchange.getExchangeId(), exchange);
    }

    private AsyncCallback beforeProcess(Exchange exchange, CamelInternalTask afterTask) {
        final UnitOfWork uow = exchange.getUnitOfWork();

        // optimize to only do before uow processing if really needed
        if (uow != null && uow.isBeforeAfterProcess()) {
            return uow.beforeProcess(processor, exchange, afterTask);
        }
        return afterTask;
    }

    private boolean processTransacted(Exchange exchange, CamelInternalTask afterTask) {
        // must be synchronized for transacted exchanges
        if (LOG.isTraceEnabled()) {
            LOG.trace("Transacted Exchange must be routed synchronously for exchangeId: {} -> {}", exchange.getExchangeId(),
                    exchange);
        }
        try {
            // ----------------------------------------------------------
            // CAMEL END USER - DEBUG ME HERE +++ START +++
            // ----------------------------------------------------------
            final String nodeId = stepHookNodeId;
            if (nodeId == null) {
                processor.process(exchange);
            } else {
                StepHelper.process(camelContext.getCamelContextExtension().getStepHook(), exchange, nodeId, processor);
            }
            // ----------------------------------------------------------
            // CAMEL END USER - DEBUG ME HERE +++ END +++
            // ----------------------------------------------------------
        } catch (Throwable e) {
            // also an Error: the after task (the callback) is called in finally, so an Error thrown on after it would
            // not fail the exchange (CAMEL-26741)
            exchange.setException(e);
        } finally {
            // processing is done
            afterTask.done(true);
        }
        // we are done synchronously - must return true
        return true;
    }

    private boolean handleException(
            Exchange exchange, AsyncCallback originalCallback, Throwable e, CamelInternalTask afterTask,
            int count, int stateCount) {
        // error in before so break out
        exchange.setException(e);
        try {
            // the advices whose before was executed must have their after executed as well
            // (such as to remove from inflight repository, and done the unit of work)
            AdviceIterator.runAfterTasks(advices, count, afterTask.getStates(), stateCount, exchange);
        } finally {
            handleExceptionDone(originalCallback, afterTask);
        }
        return true;
    }

    private void handleExceptionDone(AsyncCallback originalCallback, CamelInternalTask afterTask) {
        try {
            originalCallback.done(true);
        } finally {
            // task is done so reset
            if (taskFactory != null) {
                taskFactory.release(afterTask);
            }
        }
    }

    @Override
    public String toString() {
        return processor != null ? processor.toString() : super.toString();
    }

    /**
     * Advice to invoke callbacks for before and after routing, and to keep the doTry block of a calling route out of
     * this route.
     */
    public static class RouteLifecycleAdvice implements CamelInternalProcessorAdvice<Object> {

        private Route route;

        public void setRoute(Route route) {
            this.route = route;
        }

        @Override
        public Object before(Exchange exchange) throws Exception {
            UnitOfWork uow = exchange.getUnitOfWork();
            if (uow != null) {
                uow.beforeRoute(exchange, route);
            }
            // the try block marker of a doTry turns off the error handler per output of the EIPs in the steps of
            // that doTry (routing slip, dynamic router, multicast, recipient list), but a route called from the doTry
            // has its own error handler, so the marker of the caller is removed here and set again when this route
            // is done
            return exchange.removeProperty(ExchangePropertyKey.TRY_ROUTE_BLOCK);
        }

        @Override
        public void after(Exchange exchange, Object tryRouteBlock) throws Exception {
            try {
                UnitOfWork uow = exchange.getUnitOfWork();
                if (uow != null) {
                    uow.afterRoute(exchange, route);
                }
                stopConsumerOnFatalError(exchange);
            } finally {
                // the caller is in its doTry again (also when this route completed asynchronously)
                if (tryRouteBlock != null) {
                    exchange.setProperty(ExchangePropertyKey.TRY_ROUTE_BLOCK, tryRouteBlock);
                } else {
                    exchange.removeProperty(ExchangePropertyKey.TRY_ROUTE_BLOCK);
                }
            }
        }

        /**
         * An exchange of the consumer of this route that failed with a {@link VirtualMachineError} that the route did
         * not catch stops that consumer, when it pulls work in a loop (CAMEL-27515).
         */
        private void stopConsumerOnFatalError(Exchange exchange) {
            Exception cause = exchange.getException();
            if (cause != null && route != null && route.getRouteId().equals(exchange.getFromRouteId())
                    && route.getConsumer() instanceof DefaultConsumer consumer) {
                VirtualMachineError fatal = ObjectHelper.getVirtualMachineError(cause);
                if (fatal != null) {
                    consumer.handleFatalError(fatal);
                }
            }
        }

        @Override
        public boolean hasState() {
            return true;
        }
    }

    /**
     * Advice to keep the {@link InflightRepository} up to date.
     */
    public static class RouteInflightRepositoryAdvice implements CamelInternalProcessorAdvice<Object> {

        private final InflightRepository inflightRepository;
        private final String id;

        public RouteInflightRepositoryAdvice(InflightRepository inflightRepository, String id) {
            this.inflightRepository = inflightRepository;
            this.id = id;
        }

        @Override
        public Object before(Exchange exchange) throws Exception {
            inflightRepository.add(exchange, id);
            return null;
        }

        @Override
        public void after(Exchange exchange, Object state) throws Exception {
            inflightRepository.remove(exchange, id);
        }

        @Override
        public boolean hasState() {
            return false;
        }
    }

    /**
     * Advice to execute any {@link RoutePolicy} a route may have been configured with.
     */
    public static class RoutePolicyAdvice implements CamelInternalProcessorAdvice<Object> {

        private static final Logger LOG = LoggerFactory.getLogger(RoutePolicyAdvice.class);
        private final List<RoutePolicy> routePolicies;
        private Route route;

        public RoutePolicyAdvice(List<RoutePolicy> routePolicies) {
            this.routePolicies = routePolicies;
        }

        public void setRoute(Route route) {
            this.route = route;
        }

        /**
         * Strategy to determine if this policy is allowed to run
         *
         * @param  policy the policy
         * @return        <code>true</code> to run
         */
        boolean isRoutePolicyRunAllowed(RoutePolicy policy) {
            if (policy instanceof StatefulService ss) {
                return ss.isRunAllowed();
            }
            return true;
        }

        @Override
        public Object before(Exchange exchange) throws Exception {
            // invoke begin
            for (RoutePolicy policy : routePolicies) {
                try {
                    if (isRoutePolicyRunAllowed(policy)) {
                        policy.onExchangeBegin(route, exchange);
                    }
                } catch (VirtualMachineError e) {
                    // left as before (thrown on)
                    throw e;
                } catch (Throwable e) {
                    // also an Error, as for an exception: the other policies are still called
                    LOG.warn("Error occurred during onExchangeBegin on RoutePolicy: {}. This exception will be ignored", policy,
                            e);
                }
            }
            return null;
        }

        @Override
        public void after(Exchange exchange, Object data) throws Exception {
            // do not invoke it if Camel is stopping as we don't want
            // the policy to start a consumer during Camel is stopping
            if (isCamelStopping(exchange.getContext())) {
                return;
            }

            for (RoutePolicy policy : routePolicies) {
                try {
                    if (isRoutePolicyRunAllowed(policy)) {
                        policy.onExchangeDone(route, exchange);
                    }
                } catch (VirtualMachineError e) {
                    // left as before (thrown on)
                    throw e;
                } catch (Throwable e) {
                    // also an Error, as for an exception: the other policies are still called
                    LOG.warn("Error occurred during onExchangeDone on RoutePolicy: {}. This exception will be ignored",
                            policy, e);
                }
            }
        }

        private static boolean isCamelStopping(CamelContext context) {
            if (context != null) {
                return context.isStopping() || context.isStopped();
            }
            return false;
        }

        @Override
        public boolean hasState() {
            return false;
        }
    }

    /**
     * Advice to invoke callbacks for before and after routing for {@link org.apache.camel.spi.BacklogTracer}.
     */
    public static class BacklogTracerRouteAdvice implements CamelInternalProcessorAdvice<DefaultBacklogTracerEventMessage> {

        private final CamelContext camelContext;
        private final NamedRoute routeDefinition;
        private final BacklogTracer backlogTracer;
        private final boolean rest;
        private final boolean template;
        private final boolean skip;
        private Route route;

        public BacklogTracerRouteAdvice(CamelContext camelContext, NamedRoute definition) {
            this.camelContext = camelContext;
            this.routeDefinition = definition;
            if (routeDefinition != null) {
                this.rest = routeDefinition.isCreatedFromRest();
                this.template = routeDefinition.isCreatedFromTemplate();
            } else {
                this.rest = false;
                this.template = false;
            }
            this.backlogTracer = getOrCreateBacklogTracer(camelContext);
            // optimize whether to skip this route or not
            if (this.rest && !backlogTracer.isTraceRests()) {
                this.skip = true;
            } else if (this.template && !backlogTracer.isTraceTemplates()) {
                this.skip = true;
            } else {
                this.skip = false;
            }
        }

        public void setRoute(Route route) {
            this.route = route;
        }

        @Override
        public DefaultBacklogTracerEventMessage before(Exchange exchange) throws Exception {
            if (!skip && backlogTracer.shouldTrace(routeDefinition.getInput(), exchange)) {
                final long created = exchange.getClock().getCreated();
                NamedNode input = routeDefinition.getInput();
                String source = LoggerHelper.getLineNumberLoggerName(input);
                String exchangeId = exchange.getExchangeId();
                String correlationExchangeId = exchange.getProperty(ExchangePropertyKey.CORRELATION_ID, String.class);
                String breadcrumbId = ExchangeHelper.getBreadcrumbId(exchange);
                String routeId = routeDefinition.getRouteId();
                String fromRouteId = exchange.getFromRouteId();
                int level = 1;

                boolean includeExchangeProperties = backlogTracer.isIncludeExchangeProperties();
                boolean includeExchangeVariables = backlogTracer.isIncludeExchangeVariables();
                boolean includeAttachments = backlogTracer.isIncludeAttachments();
                JsonObject data = MessageHelper.dumpAsJSonObject(exchange.getIn(), includeExchangeProperties,
                        includeExchangeVariables, includeAttachments, true,
                        true, backlogTracer.isBodyIncludeStreams(), backlogTracer.isBodyIncludeFiles(),
                        backlogTracer.getBodyMaxChars());

                // the time the exchange entered this route: when it was created in the route it started in, now in
                // a route it is sent to later (direct, seda), so the history does not go back in time
                long entered = routeId != null && !routeId.equals(fromRouteId) ? System.currentTimeMillis() : created;
                DefaultBacklogTracerEventMessage first = new DefaultBacklogTracerEventMessage(
                        camelContext,
                        true, false, backlogTracer.incrementTraceCounter(), entered, source, fromRouteId, routeId,
                        input.getId(),
                        null, null, null,
                        input.getShortName(), input.getLabel(),
                        level, exchangeId, correlationExchangeId, breadcrumbId, rest, template, data);
                if (exchange.getFromEndpoint() instanceof EndpointServiceLocation esl) {
                    first.setEndpointServiceUrl(esl.getServiceUrl());
                    first.setEndpointServiceProtocol(esl.getServiceProtocol());
                    first.setEndpointServiceMetadata(esl.getServiceMetadata());
                }
                // only used by the message history, which begins at the first traced route of an exchange: this one
                // when the route the exchange came from is not traced (such as a rest or template route it skips)
                if (camelContext.isMessageHistory() && fromRouteId != null && !fromRouteId.equals(routeId)
                        && !backlogTracer.isRouteTraced(fromRouteId)) {
                    first.setFromUntracedRoute(true);
                }
                if (backlogTracer.isEnabled()) {
                    first.setCallsStart(BacklogTracerCalls.start(exchange));
                }
                // now, and not when it is done: the traces are read while a slow route still runs
                setEndpoint(first);
                backlogTracer.traceEvent(first);
                return first;
            }
            return null;
        }

        @Override
        public void after(Exchange exchange, DefaultBacklogTracerEventMessage first) throws Exception {
            if (first != null) {

                NamedNode input = routeDefinition.getInput();
                String source = LoggerHelper.getLineNumberLoggerName(input);
                String exchangeId = exchange.getExchangeId();
                String correlationExchangeId = exchange.getProperty(ExchangePropertyKey.CORRELATION_ID, String.class);
                String breadcrumbId = ExchangeHelper.getBreadcrumbId(exchange);
                String routeId = routeDefinition.getRouteId();
                String fromRouteId = exchange.getFromRouteId();
                int level = 1;

                boolean includeExchangeProperties = backlogTracer.isIncludeExchangeProperties();
                boolean includeExchangeVariables = backlogTracer.isIncludeExchangeVariables();
                boolean includeAttachments = backlogTracer.isIncludeAttachments();
                JsonObject data = MessageHelper.dumpAsJSonObject(exchange.getMessage(), includeExchangeProperties,
                        includeExchangeVariables, includeAttachments, true,
                        true, backlogTracer.isBodyIncludeStreams(), backlogTracer.isBodyIncludeFiles(),
                        backlogTracer.getBodyMaxChars());

                // stamped with the time the route was entered, as the first event: the elapsed time set below makes
                // the time it was left (a reader adds the two), also for a route called later by the same exchange
                DefaultBacklogTracerEventMessage last = new DefaultBacklogTracerEventMessage(
                        camelContext,
                        false, true, backlogTracer.incrementTraceCounter(), first.getTimestamp(), source,
                        fromRouteId, routeId,
                        input.getId(),
                        null, null, null,
                        input.getShortName(), input.getLabel(),
                        level, exchangeId, correlationExchangeId, breadcrumbId, rest, template, data);
                if (exchange.getFromEndpoint() instanceof EndpointServiceLocation esl) {
                    last.setEndpointServiceUrl(esl.getServiceUrl());
                    last.setEndpointServiceProtocol(esl.getServiceProtocol());
                    last.setEndpointServiceMetadata(esl.getServiceMetadata());
                }
                last.setCalls(BacklogTracerCalls.since(exchange, first.getCallsStart()));
                doneProcessing(exchange, last);
                doneProcessing(exchange, first);
                // to not be confused then lets store duration on first/last as (first = 0, last = total time to process)
                last.setElapsed(first.getElapsed());
                first.setElapsed(0);
                // when it is complete, as the traces can be read at any time
                backlogTracer.traceEvent(last);
            }
        }

        private void doneProcessing(Exchange exchange, DefaultBacklogTracerEventMessage data) {
            data.doneProcessing();
            setEndpoint(data);

            if (!data.isFirst() && backlogTracer.isIncludeException()) {
                // we want to capture if there was an exception
                Throwable e = exchange.getException();
                if (e != null) {
                    data.setException(e);
                }
            }
        }

        private void setEndpoint(DefaultBacklogTracerEventMessage data) {
            String uri = null;
            boolean remote = true;
            Endpoint endpoint = null;
            Endpoint consumerEndpoint = null;
            if ((data.isFirst() || data.isLast())) {
                if (route.getConsumer() != null) {
                    consumerEndpoint = route.getConsumer().getEndpoint();
                    uri = consumerEndpoint.getEndpointUri();
                    remote = consumerEndpoint.isRemote();
                    endpoint = route.getEndpoint();
                } else {
                    uri = routeDefinition.getEndpointUrl();
                }
            }
            if (uri != null) {
                data.setEndpointUri(uri);
            }
            data.setRemoteEndpoint(remote);
            if ((uri != null && uri.startsWith("stub:"))
                    || (consumerEndpoint != null
                            && "StubEndpoint".equals(consumerEndpoint.getClass().getSimpleName()))) {
                data.setStubEndpoint(true);
            }
            if (endpoint instanceof EndpointServiceLocation esl) {
                data.setEndpointServiceUrl(esl.getServiceUrl());
                data.setEndpointServiceProtocol(esl.getServiceProtocol());
                data.setEndpointServiceMetadata(esl.getServiceMetadata());
            }
        }
    }

    /**
     * Special advice for handling aggregate EIP for the {@link org.apache.camel.spi.BacklogTracer}.
     */
    public static final class BacklogTracerAggregateAdvice
            implements CamelInternalProcessorAdvice<DefaultBacklogTracerEventMessage> {

        private final CamelContext camelContext;
        private final NamedNode processorDefinition;
        private final BacklogTracer backlogTracer;

        public BacklogTracerAggregateAdvice(CamelContext camelContext, NamedNode definition) {
            this.camelContext = camelContext;
            this.processorDefinition = definition;
            this.backlogTracer = getOrCreateBacklogTracer(camelContext);
        }

        @Override
        public DefaultBacklogTracerEventMessage before(Exchange exchange) throws Exception {
            if (!backlogTracer.shouldTrace(processorDefinition, exchange)) {
                return null;
            }
            String exchangeId = exchange.getExchangeId();
            String correlationExchangeId = exchange.getProperty(ExchangePropertyKey.CORRELATION_ID, String.class);
            String breadcrumbId = ExchangeHelper.getBreadcrumbId(exchange);
            int level = processorDefinition.getLevel();
            String routeId = ExchangeHelper.getAtRouteId(exchange);
            String fromRouteId = exchange.getFromRouteId();
            String source = LoggerHelper.getLineNumberLoggerName(processorDefinition);

            boolean includeExchangeProperties = backlogTracer.isIncludeExchangeProperties();
            boolean includeExchangeVariables = backlogTracer.isIncludeExchangeVariables();
            boolean includeAttachments = backlogTracer.isIncludeAttachments();
            JsonObject data = MessageHelper.dumpAsJSonObject(exchange.getIn(), includeExchangeProperties,
                    includeExchangeVariables, includeAttachments, true,
                    true, backlogTracer.isBodyIncludeStreams(), backlogTracer.isBodyIncludeFiles(),
                    backlogTracer.getBodyMaxChars());

            DefaultBacklogTracerEventMessage event = new DefaultBacklogTracerEventMessage(
                    camelContext,
                    true, false, backlogTracer.incrementTraceCounter(), exchange.getClock().getCreated(), source,
                    fromRouteId, routeId,
                    processorDefinition.getId(),
                    null, null, null,
                    processorDefinition.getShortName(), processorDefinition.getLabel(),
                    level + 1, exchangeId, correlationExchangeId, breadcrumbId, false, false, data);
            backlogTracer.traceEvent(event);
            return event;
        }

        @Override
        public void after(Exchange exchange, DefaultBacklogTracerEventMessage first) throws Exception {
            if (first != null) {
                String source = LoggerHelper.getLineNumberLoggerName(processorDefinition);
                String exchangeId = exchange.getExchangeId();
                String correlationExchangeId = exchange.getProperty(ExchangePropertyKey.CORRELATION_ID, String.class);
                String breadcrumbId = ExchangeHelper.getBreadcrumbId(exchange);
                String routeId = ExchangeHelper.getAtRouteId(exchange);
                String fromRouteId = exchange.getFromRouteId();
                int level = 1;

                boolean includeExchangeProperties = backlogTracer.isIncludeExchangeProperties();
                boolean includeExchangeVariables = backlogTracer.isIncludeExchangeVariables();
                boolean includeAttachments = backlogTracer.isIncludeAttachments();
                JsonObject data = MessageHelper.dumpAsJSonObject(exchange.getIn(), includeExchangeProperties,
                        includeExchangeVariables, includeAttachments, true,
                        true, backlogTracer.isBodyIncludeStreams(), backlogTracer.isBodyIncludeFiles(),
                        backlogTracer.getBodyMaxChars());

                // stamped with the time the route was entered, as the first event: the elapsed time set below makes
                // the time it was left (a reader adds the two), also for a route called later by the same exchange
                DefaultBacklogTracerEventMessage last = new DefaultBacklogTracerEventMessage(
                        camelContext,
                        false, true, backlogTracer.incrementTraceCounter(), first.getTimestamp(), source,
                        fromRouteId, routeId,
                        processorDefinition.getId(),
                        null, null, null,
                        processorDefinition.getShortName(), processorDefinition.getLabel(),
                        level, exchangeId, correlationExchangeId, breadcrumbId, false, false, data);
                if (exchange.getFromEndpoint() instanceof EndpointServiceLocation esl) {
                    last.setEndpointServiceUrl(esl.getServiceUrl());
                    last.setEndpointServiceProtocol(esl.getServiceProtocol());
                    last.setEndpointServiceMetadata(esl.getServiceMetadata());
                }
                backlogTracer.traceEvent(last);
                doneProcessing(exchange, last);
                doneProcessing(exchange, first);
                // to not be confused then lets store duration on first/last as (first = 0, last = total time to process)
                last.setElapsed(first.getElapsed());
                first.setElapsed(0);
            }
        }

        private void doneProcessing(Exchange exchange, DefaultBacklogTracerEventMessage data) {
            data.doneProcessing();

            if (!data.isFirst() && backlogTracer.isIncludeException()) {
                // we want to capture if there was an exception
                Throwable e = exchange.getException();
                if (e != null) {
                    data.setException(e);
                }
            }
        }
    }

    /**
     * Advice to execute the {@link BacklogTracer} if enabled.
     */
    public static final class BacklogTracerAdvice
            implements CamelInternalProcessorAdvice<DefaultBacklogTracerEventMessage> {

        private final TraceAdviceEventNotifier notifier;
        private final CamelContext camelContext;
        private final BacklogTracer backlogTracer;
        private final NamedNode processorDefinition;
        private final NamedRoute routeDefinition;
        private final boolean rest;
        private final boolean template;
        private final boolean skip;

        public BacklogTracerAdvice(CamelContext camelContext, BacklogTracer backlogTracer, NamedNode processorDefinition,
                                   NamedRoute routeDefinition) {
            this.camelContext = camelContext;
            this.backlogTracer = backlogTracer;
            this.processorDefinition = processorDefinition;
            this.routeDefinition = routeDefinition;

            if (routeDefinition != null) {
                this.rest = routeDefinition.isCreatedFromRest();
                this.template = routeDefinition.isCreatedFromTemplate();
            } else {
                this.rest = false;
                this.template = false;
            }
            // optimize whether to skip this route or not
            if (this.rest && !backlogTracer.isTraceRests()) {
                this.skip = true;
            } else if (this.template && !backlogTracer.isTraceTemplates()) {
                this.skip = true;
            } else {
                this.skip = false;
            }
            this.notifier = getOrCreateEventNotifier(camelContext);
        }

        private TraceAdviceEventNotifier getOrCreateEventNotifier(CamelContext camelContext) {
            // use a single instance of this event notifier
            for (EventNotifier en : camelContext.getManagementStrategy().getEventNotifiers()) {
                if (en instanceof TraceAdviceEventNotifier traceAdviceEventNotifier) {
                    return traceAdviceEventNotifier;
                }
            }
            TraceAdviceEventNotifier answer = new TraceAdviceEventNotifier();
            camelContext.getManagementStrategy().addEventNotifier(answer);
            return answer;
        }

        @Override
        public DefaultBacklogTracerEventMessage before(Exchange exchange) throws Exception {
            if (!skip && backlogTracer.shouldTrace(processorDefinition, exchange)) {

                // to capture if the exchange was sent to an endpoint during this event
                notifier.before(exchange);

                long timestamp = System.currentTimeMillis();
                String toNode = processorDefinition.getId();
                String toNodeParentId = processorDefinition.getParentId();
                String toNodeShortName = processorDefinition.getShortName();
                // special for choice as we want to know which when predicate that was triggered
                String toNodeParentWhenId = null;
                String toNodeParentWhenLabel = null;
                NamedNode pn = processorDefinition.getParent();
                if (pn != null && "choice".equals(pn.getShortName())) {
                    NamedNode mn = pn.findMatchingWhen(processorDefinition.getId());
                    if (mn == null) {
                        mn = pn.findMatchingOtherwise(processorDefinition.getId());
                    }
                    if (mn != null) {
                        toNodeParentWhenId = mn.getId();
                        toNodeParentWhenLabel = mn.getLabel();
                    }
                }
                String toNodeLabel = StringHelper.limitLength(processorDefinition.getLabel(), 50, "...");
                String exchangeId = exchange.getExchangeId();
                String correlationExchangeId = exchange.getProperty(ExchangePropertyKey.CORRELATION_ID, String.class);
                String breadcrumbId = ExchangeHelper.getBreadcrumbId(exchange);
                int level = processorDefinition.getLevel();

                boolean includeExchangeProperties = backlogTracer.isIncludeExchangeProperties();
                boolean includeExchangeVariables = backlogTracer.isIncludeExchangeVariables();
                boolean includeAttachments = backlogTracer.isIncludeAttachments();
                JsonObject data = MessageHelper.dumpAsJSonObject(exchange.getIn(), includeExchangeProperties,
                        includeExchangeVariables, includeAttachments, true,
                        true, backlogTracer.isBodyIncludeStreams(), backlogTracer.isBodyIncludeFiles(),
                        backlogTracer.getBodyMaxChars());

                // if first we should add a pseudo trace message as well, so we have a starting message (eg from the route)
                String routeId = routeDefinition != null ? routeDefinition.getRouteId() : null;
                String fromRouteId = exchange.getFromRouteId();
                String source = LoggerHelper.getLineNumberLoggerName(processorDefinition);

                DefaultBacklogTracerEventMessage event = new DefaultBacklogTracerEventMessage(
                        camelContext,
                        false, false, backlogTracer.incrementTraceCounter(), timestamp, source, fromRouteId, routeId, toNode,
                        toNodeParentId,
                        toNodeParentWhenId, toNodeParentWhenLabel,
                        toNodeShortName, toNodeLabel, level,
                        exchangeId, correlationExchangeId, breadcrumbId, rest, template, data);
                backlogTracer.traceEvent(event);
                return event;
            }

            return null;
        }

        @Override
        public void after(Exchange exchange, DefaultBacklogTracerEventMessage data) throws Exception {
            if (data != null) {
                doneProcessing(exchange, data);
            }
        }

        private void doneProcessing(Exchange exchange, DefaultBacklogTracerEventMessage data) {
            data.doneProcessing();

            String uri = null;
            boolean remote = true;
            Endpoint endpoint = notifier.after(exchange);
            Endpoint resolvedEndpoint = endpoint;
            if (endpoint != null) {
                uri = endpoint.getEndpointUri();
                remote = endpoint.isRemote();
            } else if ((data.isFirst() || data.isLast()) && !"aggregate".equals(data.getToNodeShortName())
                    && routeDefinition != null) {
                // pseudo first/last event (the from in the route)
                Route route = camelContext.getRoute(routeDefinition.getRouteId());
                if (route != null && route.getConsumer() != null) {
                    resolvedEndpoint = route.getConsumer().getEndpoint();
                    uri = resolvedEndpoint.getEndpointUri();
                    remote = resolvedEndpoint.isRemote();
                } else {
                    uri = routeDefinition.getEndpointUrl();
                }
            }
            if (uri != null) {
                data.setEndpointUri(uri);
            }
            data.setRemoteEndpoint(remote);
            if ((uri != null && uri.startsWith("stub:"))
                    || (resolvedEndpoint != null
                            && "StubEndpoint".equals(resolvedEndpoint.getClass().getSimpleName()))) {
                data.setStubEndpoint(true);
            }
            if (endpoint instanceof EndpointServiceLocation esl) {
                data.setEndpointServiceUrl(esl.getServiceUrl());
                data.setEndpointServiceProtocol(esl.getServiceProtocol());
                data.setEndpointServiceMetadata(esl.getServiceMetadata());
            }

            if (!data.isFirst() && backlogTracer.isIncludeException()) {
                // we want to capture if there was an exception
                Throwable e = exchange.getException();
                if (e != null) {
                    data.setException(e);
                }
            }
        }
    }

    /**
     * Advice to execute the {@link BacklogDebugger} if enabled.
     */
    public static final class BacklogDebuggerAdvice implements CamelInternalProcessorAdvice<StopWatch> {

        private final BacklogDebugger backlogDebugger;
        private final Processor target;
        private final NamedNode definition;

        public BacklogDebuggerAdvice(BacklogDebugger backlogDebugger, Processor target, NamedNode definition) {
            this.backlogDebugger = backlogDebugger;
            this.target = target;
            this.definition = definition;
        }

        @Override
        public StopWatch before(Exchange exchange) throws Exception {
            if (definition.acceptDebugger(exchange)) {
                return backlogDebugger.beforeProcess(exchange, target, definition);
            }
            return null;
        }

        @Override
        public void after(Exchange exchange, StopWatch stopWatch) throws Exception {
            if (stopWatch != null) {
                backlogDebugger.afterProcess(exchange, target, definition, stopWatch.taken());
            }
        }
    }

    /**
     * Advice to execute when using custom debugger.
     */
    public static final class DebuggerAdvice implements CamelInternalProcessorAdvice<StopWatch> {

        private final Debugger debugger;
        private final Processor target;
        private final NamedNode definition;

        public DebuggerAdvice(Debugger debugger, Processor target, NamedNode definition) {
            this.debugger = debugger;
            this.target = target;
            this.definition = definition;
        }

        @Override
        public StopWatch before(Exchange exchange) throws Exception {
            if (definition.acceptDebugger(exchange)) {
                debugger.beforeProcess(exchange, target, definition);
                return new StopWatch();
            }
            return null;
        }

        @Override
        public void after(Exchange exchange, StopWatch stopWatch) throws Exception {
            if (stopWatch != null) {
                debugger.afterProcess(exchange, target, definition, stopWatch.taken());
            }
        }

    }

    /**
     * Advice to inject new {@link UnitOfWork} to the {@link Exchange} if needed, and as well to ensure the
     * {@link UnitOfWork} is done and stopped.
     */
    public static class UnitOfWorkProcessorAdvice implements CamelInternalProcessorAdvice<UnitOfWork>, Ordered {

        private final Route route;
        private String routeId;
        private final UnitOfWorkFactory uowFactory;

        public UnitOfWorkProcessorAdvice(Route route, CamelContext camelContext) {
            this.route = route;
            if (route != null) {
                this.routeId = route.getRouteId();
            }
            this.uowFactory = PluginHelper.getUnitOfWorkFactory(camelContext);
            // optimize uow factory to initialize it early and once per advice
            this.uowFactory.afterPropertiesConfigured(camelContext);
        }

        @Override
        public UnitOfWork before(Exchange exchange) throws Exception {
            // if the exchange doesn't have from route id set, then set it if it originated
            // from this unit of work
            if (route != null && exchange.getFromRouteId() == null) {
                if (routeId == null) {
                    this.routeId = route.getRouteId();
                }
                exchange.getExchangeExtension().setFromRouteId(routeId);
            }

            // only return UnitOfWork if we created a new as then its us that handle the lifecycle to done the created UoW

            UnitOfWork uow = exchange.getUnitOfWork();

            UnitOfWork created = null;
            if (uow == null) {
                // If there is no existing UoW, then we should start one and
                // terminate it once processing is completed for the exchange.
                created = createUnitOfWork(exchange);
                exchange.getExchangeExtension().setUnitOfWork(created);
                uow = created;
            } else {
                // reuse existing exchange
                if (uow.onPrepare(exchange)) {
                    // need to re-attach uow
                    exchange.getExchangeExtension().setUnitOfWork(uow);
                    // we are prepared for reuse and can regard it as-if we created the unit of work
                    // so the after method knows that this is the outer bounds and should done the unit of work
                    created = uow;
                }
            }

            // for any exchange we should push/pop route context so we can keep track of which route we are routing
            if (route != null) {
                uow.pushRoute(route);
            }

            return created;
        }

        @Override
        public void after(Exchange exchange, UnitOfWork uow) throws Exception {
            UnitOfWork existing = exchange.getUnitOfWork();

            // execute done on uow if we created it, and the consumer is not doing it
            if (uow != null) {
                UnitOfWorkHelper.doneUow(uow, exchange);
            }

            // after UoW is done lets pop the route context which must be done on every existing UoW
            if (route != null && existing != null) {
                existing.popRoute();
            }
        }

        protected UnitOfWork createUnitOfWork(Exchange exchange) {
            if (uowFactory != null) {
                return uowFactory.createUnitOfWork(exchange);
            } else {
                return PluginHelper.getUnitOfWorkFactory(exchange.getContext()).createUnitOfWork(exchange);
            }
        }

        @Override
        public int getOrder() {
            // UnitOfWorkProcessorAdvice must run first in before() (to set up the UoW) and
            // last in after() (to tear it down). Using HIGHEST (Integer.MIN_VALUE) places it
            // at position 0 in the sorted advice list; before() runs in ascending order (UoW
            // first), after() runs in reverse (UoW last).
            //
            // StreamCachingAdvice uses HIGHEST + 1 so that:
            //   before(): UoW → StreamCaching → tracers/debuggers (stream is cached before being read)
            //   after():  tracers → StreamCaching → UoW (stream is reset before TempFileManager
            //             onCompletion deletes the spool file)
            // This fixes CAMEL-26640 without regressing CAMEL-10096 or CAMEL-24392.
            return Ordered.HIGHEST;
        }

    }

    /**
     * Advice when Message History has been enabled.
     */
    @SuppressWarnings("unchecked")
    public static class MessageHistoryAdvice implements CamelInternalProcessorAdvice<MessageHistory> {

        private final MessageHistoryFactory factory;
        private final NamedNode definition;
        private final String routeId;

        public MessageHistoryAdvice(MessageHistoryFactory factory, NamedNode definition) {
            this.factory = factory;
            this.definition = definition;
            this.routeId = CamelContextHelper.getRouteId(definition);
        }

        @Override
        public MessageHistory before(Exchange exchange) throws Exception {
            // we may be routing outside a route in an onException or interceptor and if so then grab
            // route id from the exchange UoW state
            String targetRouteId = this.routeId;
            if (targetRouteId == null) {
                targetRouteId = ExchangeHelper.getRouteId(exchange);
            }

            MessageHistory history = factory.newMessageHistory(targetRouteId, definition, exchange);
            if (history != null) {
                List<MessageHistory> list = exchange.getProperty(ExchangePropertyKey.MESSAGE_HISTORY, List.class);
                if (list == null) {
                    // use thread-safe list as message history may be accessed concurrently
                    list = new CopyOnWriteArrayList<>();
                    exchange.setProperty(ExchangePropertyKey.MESSAGE_HISTORY, list);
                }
                list.add(history);
            }
            return history;
        }

        @Override
        public void after(Exchange exchange, MessageHistory history) throws Exception {
            if (history != null) {
                Long delta = (Long) exchange.removeProperty(ExchangePropertyKey.DEBUGGER_SELF_TIME);
                if (delta != null) {
                    history.nodeProcessingDone(delta);
                } else {
                    history.nodeProcessingDone();
                }
            }
        }
    }

    /**
     * Advice that stores the node id and label of the processor that is processing the exchange.
     */
    public static class NodeHistoryAdvice implements CamelInternalProcessorAdvice<String> {

        private final String id;
        private final String label;
        private final String source;

        public NodeHistoryAdvice(NamedNode definition) {
            this.id = definition.getId();
            this.label = definition.getLabel();
            this.source = LoggerHelper.getLineNumberLoggerName(definition);
        }

        @Override
        public String before(Exchange exchange) throws Exception {
            exchange.getExchangeExtension().setHistoryNodeId(id);
            exchange.getExchangeExtension().setHistoryNodeLabel(label);
            exchange.getExchangeExtension().setHistoryNodeSource(source);
            return null;
        }

        @Override
        public void after(Exchange exchange, String data) throws Exception {
            exchange.getExchangeExtension().setHistoryNodeId(null);
            exchange.getExchangeExtension().setHistoryNodeLabel(null);
            exchange.getExchangeExtension().setHistoryNodeSource(null);
        }

        @Override
        public boolean hasState() {
            return false;
        }
    }

    /**
     * Advice for {@link org.apache.camel.spi.StreamCachingStrategy}
     */
    public static class StreamCachingAdvice implements CamelInternalProcessorAdvice, Ordered {

        private final StreamCachingStrategy strategy;

        public StreamCachingAdvice(StreamCachingStrategy strategy) {
            this.strategy = strategy;
        }

        @Override
        public Object before(Exchange exchange) throws Exception {
            StreamCachingHelper.convertToStreamCache(strategy, exchange, exchange.getIn());
            return null;
        }

        @Override
        public void after(Exchange exchange, Object data) throws Exception {
            // reset cached streams so they can be read again
            MessageHelper.resetStreamCache(exchange.getMessage());
        }

        @Override
        public boolean hasState() {
            return false;
        }

        @Override
        public int getOrder() {
            // HIGHEST + 1: immediately after UnitOfWorkProcessorAdvice (HIGHEST), so the stream
            // is cached before tracers read it (before()) and reset before TempFileManager deletes
            // the spool file (after()). See UnitOfWorkProcessorAdvice.getOrder() for the full
            // ordering rationale.
            return Ordered.HIGHEST + 1;
        }
    }

    /**
     * Advice for delaying
     */
    public static class DelayerAdvice implements CamelInternalProcessorAdvice<Object> {

        private static final Logger LOG = LoggerFactory.getLogger(DelayerAdvice.class);
        private final long delay;

        public DelayerAdvice(long delay) {
            this.delay = delay;
        }

        @Override
        public Object before(Exchange exchange) throws Exception {
            try {
                LOG.trace("Sleeping for: {} millis", delay);
                Thread.sleep(delay);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                throw e;
            }
            return null;
        }

        @Override
        public void after(Exchange exchange, Object data) throws Exception {
            // noop
        }

        @Override
        public boolean hasState() {
            return false;
        }
    }

    /**
     * Advice for tracing
     */
    public static class TracingAdvice implements CamelInternalProcessorAdvice<StopWatch> {

        private final TraceAdviceEventNotifier notifier;
        private final Tracer tracer;
        private final NamedNode processorDefinition;
        private final NamedRoute routeDefinition;
        private final Synchronization tracingAfterRoute;
        private final boolean skip;

        public TracingAdvice(CamelContext camelContext, Tracer tracer, NamedNode processorDefinition,
                             NamedRoute routeDefinition, boolean first) {
            this.tracer = tracer;
            this.processorDefinition = processorDefinition;
            this.routeDefinition = routeDefinition;
            this.tracingAfterRoute
                    = routeDefinition != null
                            ? new TracingAfterRoute(tracer, routeDefinition.getRouteId(), routeDefinition) : null;

            boolean rest;
            boolean template;
            if (routeDefinition != null) {
                rest = routeDefinition.isCreatedFromRest();
                template = routeDefinition.isCreatedFromTemplate();
            } else {
                rest = false;
                template = false;
            }
            // optimize whether to skip this route or not
            if (rest && !tracer.isTraceRests()) {
                this.skip = true;
            } else if (template && !tracer.isTraceTemplates()) {
                this.skip = true;
            } else {
                this.skip = false;
            }
            this.notifier = getOrCreateEventNotifier(camelContext);
        }

        private TraceAdviceEventNotifier getOrCreateEventNotifier(CamelContext camelContext) {
            // use a single instance of this event notifier
            for (EventNotifier en : camelContext.getManagementStrategy().getEventNotifiers()) {
                if (en instanceof TraceAdviceEventNotifier traceAdviceEventNotifier) {
                    return traceAdviceEventNotifier;
                }
            }
            TraceAdviceEventNotifier answer = new TraceAdviceEventNotifier();
            camelContext.getManagementStrategy().addEventNotifier(answer);
            return answer;
        }

        @Override
        public StopWatch before(Exchange exchange) throws Exception {
            if (!skip && tracer.isEnabled()) {

                // to capture if the exchange was sent to an endpoint during this event
                notifier.before(exchange);

                if (tracingAfterRoute != null) {
                    // add before route and after route tracing but only once per route, so check if there is already an existing
                    boolean contains = exchange.getUnitOfWork().containsSynchronization(tracingAfterRoute);
                    if (!contains) {
                        tracer.traceBeforeRoute(routeDefinition, exchange);
                        exchange.getExchangeExtension().addOnCompletion(tracingAfterRoute);
                    }
                }
                tracer.traceBeforeNode(processorDefinition, exchange);
                return new StopWatch();
            }
            return null;
        }

        @Override
        public void after(Exchange exchange, StopWatch data) throws Exception {
            if (data != null) {
                Endpoint endpoint = notifier.after(exchange);
                long elapsed = data.taken();
                if (endpoint != null) {
                    tracer.traceSentNode(processorDefinition, exchange, endpoint, elapsed);
                }
                tracer.traceAfterNode(processorDefinition, exchange);
            }
        }

        private static final class TracingAfterRoute extends SynchronizationAdapter {

            private final Tracer tracer;
            private final String routeId;
            private final NamedRoute node;

            private TracingAfterRoute(Tracer tracer, String routeId, NamedRoute node) {
                this.tracer = tracer;
                this.routeId = routeId;
                this.node = node;
            }

            @Override
            public SynchronizationRouteAware getRouteSynchronization() {
                return new SynchronizationRouteAware() {
                    @Override
                    public void onBeforeRoute(Route route, Exchange exchange) {
                        // NO-OP
                    }

                    @Override
                    public void onAfterRoute(Route route, Exchange exchange) {
                        if (routeId.equals(route.getId())) {
                            tracer.traceAfterRoute(node, exchange);
                        }
                    }
                };
            }

            @Override
            public boolean equals(Object o) {
                // only match equals on route id so we can check this from containsSynchronization
                // to avoid adding multiple times for the same route id
                if (this == o) {
                    return true;
                }
                if (o == null || getClass() != o.getClass()) {
                    return false;
                }
                TracingAfterRoute that = (TracingAfterRoute) o;
                return routeId.equals(that.routeId);
            }

            @Override
            public int hashCode() {
                return Objects.hash(routeId);
            }
        }
    }

    /**
     * Wrap an InstrumentationProcessor into a CamelInternalProcessorAdvice
     */
    public static <T> CamelInternalProcessorAdvice<T> wrap(InstrumentationProcessor<T> instrumentationProcessor) {
        if (instrumentationProcessor instanceof CamelInternalProcessorAdvice camelInternalProcessor) {
            return camelInternalProcessor;
        } else {
            return new CamelInternalProcessorAdviceWrapper<>(instrumentationProcessor);
        }
    }

    public static Object unwrap(CamelInternalProcessorAdvice<?> advice) {
        if (advice instanceof CamelInternalProcessorAdviceWrapper<?> wrapped) {
            return wrapped.unwrap();
        } else {
            return advice;
        }
    }

    record CamelInternalProcessorAdviceWrapper<T>(
            InstrumentationProcessor<T> instrumentationProcessor) implements CamelInternalProcessorAdvice<T>, Ordered {

        InstrumentationProcessor<T> unwrap() {
            return instrumentationProcessor;
        }

        @Override
        public int getOrder() {
            return instrumentationProcessor.getOrder();
        }

        @Override
        public T before(Exchange exchange) throws Exception {
            return instrumentationProcessor.before(exchange);
        }

        @Override
        public void after(Exchange exchange, T data) throws Exception {
            instrumentationProcessor.after(exchange, data);
        }
    }

    /**
     * Event notifier for {@link TracingAdvice} and {@link BacklogTracerAdvice} to capture {@link Exchange} sent to
     * endpoints during tracing.
     */
    private static final class TraceAdviceEventNotifier extends SimpleEventNotifierSupport implements NonManagedService {

        private final Object dummy = new Object();

        private final ConcurrentMap<Exchange, Object> uris = new ConcurrentHashMap<>();

        public TraceAdviceEventNotifier() {
            // only capture sending events
            setIgnoreExchangeEvents(false);
            setIgnoreExchangeSendingEvents(false);
        }

        @Override
        public void notify(CamelEvent event) throws Exception {
            if (event instanceof CamelEvent.ExchangeSendingEvent ess) {
                Exchange e = ess.getExchange();
                uris.computeIfPresent(e, (key, val) -> ess.getEndpoint());
            }
        }

        public void before(Exchange exchange) {
            uris.put(exchange, dummy);
        }

        public Endpoint after(Exchange exchange) {
            Object o = uris.remove(exchange);
            if (o == dummy) {
                return null;
            }
            return (Endpoint) o;
        }

    }
}
