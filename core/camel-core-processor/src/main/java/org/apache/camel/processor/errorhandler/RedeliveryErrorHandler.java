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
package org.apache.camel.processor.errorhandler;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicIntegerFieldUpdater;

import org.apache.camel.AsyncCallback;
import org.apache.camel.AsyncProcessor;
import org.apache.camel.CamelContext;
import org.apache.camel.Exchange;
import org.apache.camel.ExchangePropertyKey;
import org.apache.camel.LoggingLevel;
import org.apache.camel.Message;
import org.apache.camel.Navigate;
import org.apache.camel.Predicate;
import org.apache.camel.Processor;
import org.apache.camel.Route;
import org.apache.camel.RouteStoppingException;
import org.apache.camel.RuntimeCamelException;
import org.apache.camel.processor.OnCompletionProcessor;
import org.apache.camel.processor.PooledExchangeTask;
import org.apache.camel.processor.PooledExchangeTaskFactory;
import org.apache.camel.processor.PooledTaskFactory;
import org.apache.camel.processor.PrototypeTaskFactory;
import org.apache.camel.processor.ThrowExceptionProcessor;
import org.apache.camel.spi.AsyncProcessorAwaitManager;
import org.apache.camel.spi.CamelLogger;
import org.apache.camel.spi.ErrorHandlerRedeliveryCustomizer;
import org.apache.camel.spi.ExchangeFormatter;
import org.apache.camel.spi.IdAware;
import org.apache.camel.spi.ReactiveExecutor;
import org.apache.camel.spi.ShutdownPrepared;
import org.apache.camel.spi.ShutdownStrategy;
import org.apache.camel.spi.WrapAwareProcessor;
import org.apache.camel.support.AsyncCallbackToCompletableFutureAdapter;
import org.apache.camel.support.AsyncProcessorConverterHelper;
import org.apache.camel.support.CamelContextHelper;
import org.apache.camel.support.EventHelper;
import org.apache.camel.support.ExchangeHelper;
import org.apache.camel.support.MessageHelper;
import org.apache.camel.support.PluginHelper;
import org.apache.camel.support.StepHelper;
import org.apache.camel.support.processor.DelegateAsyncProcessor;
import org.apache.camel.support.service.ServiceHelper;
import org.apache.camel.util.ObjectHelper;
import org.apache.camel.util.StopWatch;
import org.apache.camel.util.TimeSource;
import org.apache.camel.util.URISupport;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import static java.util.Objects.requireNonNull;

/**
 * Base redeliverable error handler that also supports a final dead letter queue in case all redelivery attempts fail.
 * <p>
 * This implementation should contain all the error handling logic and the sub classes should only configure it
 * according to what they support.
 */
public abstract class RedeliveryErrorHandler extends ErrorHandlerSupport
        implements ErrorHandlerRedeliveryCustomizer, AsyncProcessor, ShutdownPrepared, Navigate<Processor> {

    private static final Logger LOG = LoggerFactory.getLogger(RedeliveryErrorHandler.class);

    /**
     * Exchange property key (internal): set to {@code Boolean.TRUE} by {@link SimpleTask#runNotAllowed()} immediately
     * after it emits the cut-off WARN. Propagated across sub-exchange boundaries by
     * {@link org.apache.camel.processor.MulticastProcessor} so that outer error handlers know a WARN was already logged
     * for this cut-off and must not log a second one.
     */
    // Internal on purpose: a plain property, not an ExchangePropertyKey or a constant on Exchange, so it is not public
    // API. As any plain property, it shows in Exchange.getProperties() and in tracer or debugger listings, and
    // removeProperties("*") removes it.
    public static final String CUTOFF_WARN_LOGGED = "CamelErrorHandlerCutOffLogged";

    // the exception of a failure that was continued (onException continued), which is not a previous exception of a
    // later failure. A key of its own: Exchange.EXCEPTION_HANDLED is the doCatch's marker that a previous doCatch of
    // the doTry handled the exception, and a direct call shares the exchange with the caller's doTry.
    // Internal on purpose: a plain property, not an ExchangePropertyKey or a constant on Exchange, so it is not public
    // API. As any plain property, it shows in Exchange.getProperties() and in tracer or debugger listings, and
    // removeProperties("*") removes it.
    private static final String CONTINUED_EXCEPTION = "CamelErrorHandlerContinuedException";
    // The redelivery counter header of a redelivery that is over: the step was redelivered and then succeeded. The
    // headers stay on the message, so the next steps can see that it was redelivered, but a later failure (of another
    // step, or of a route that gets the exchange or a copy of it next) does not count on from them (CAMEL-26734).
    // Internal, as CONTINUED_EXCEPTION.
    private static final String REDELIVERY_OVER = "CamelErrorHandlerRedeliveryOver";

    // factory
    protected PooledExchangeTaskFactory taskFactory;

    // state
    protected final AtomicInteger redeliverySleepCounter = new AtomicInteger();
    protected ScheduledExecutorService executorService;
    protected volatile boolean preparingShutdown;

    // output
    protected Processor output;
    protected AsyncProcessor outputAsync;
    // the id of the step whose processor is the output, when this error handler asks the step hook for it
    private String stepHookNodeId;

    // the output when it is an onCompletion, which is a step that only registers itself on the exchange
    private OnCompletionProcessor onCompletion;

    // configuration
    protected final CamelContext camelContext;
    protected final ReactiveExecutor reactiveExecutor;
    protected final AsyncProcessorAwaitManager awaitManager;
    protected final ShutdownStrategy shutdownStrategy;
    protected final Processor deadLetter;
    protected final String deadLetterUri;
    protected final boolean deadLetterHandleNewException;
    protected final Processor redeliveryProcessor;
    protected final RedeliveryPolicy redeliveryPolicy;
    protected final Predicate retryWhilePolicy;
    protected final CamelLogger logger;
    protected final boolean useOriginalMessagePolicy;
    protected final boolean useOriginalBodyPolicy;
    protected boolean redeliveryEnabled;
    protected boolean simpleTask;
    protected final ExchangeFormatter exchangeFormatter;
    protected final boolean customExchangeFormatter;
    protected final Processor onPrepareProcessor;
    protected final Processor onExceptionProcessor;

    protected RedeliveryErrorHandler(CamelContext camelContext, Processor output, CamelLogger logger,
                                     Processor redeliveryProcessor, RedeliveryPolicy redeliveryPolicy, Processor deadLetter,
                                     String deadLetterUri, boolean deadLetterHandleNewException,
                                     boolean useOriginalMessagePolicy,
                                     boolean useOriginalBodyPolicy,
                                     Predicate retryWhile, ScheduledExecutorService executorService,
                                     Processor onPrepareProcessor,
                                     Processor onExceptionProcessor) {

        ObjectHelper.notNull(camelContext, "CamelContext", this);
        ObjectHelper.notNull(redeliveryPolicy, "RedeliveryPolicy", this);

        this.camelContext = camelContext;
        this.reactiveExecutor = requireNonNull(camelContext.getCamelContextExtension().getReactiveExecutor());
        this.awaitManager = PluginHelper.getAsyncProcessorAwaitManager(camelContext);
        this.shutdownStrategy = requireNonNull(camelContext.getShutdownStrategy());
        this.redeliveryProcessor = redeliveryProcessor;
        this.deadLetter = deadLetter;
        this.output = output;
        this.outputAsync = AsyncProcessorConverterHelper.convert(output);
        this.redeliveryPolicy = redeliveryPolicy;
        this.logger = logger;
        this.deadLetterUri = deadLetterUri;
        this.deadLetterHandleNewException = deadLetterHandleNewException;
        this.useOriginalMessagePolicy = useOriginalMessagePolicy;
        this.useOriginalBodyPolicy = useOriginalBodyPolicy;
        this.retryWhilePolicy = retryWhile;
        this.executorService = executorService;
        this.onPrepareProcessor = onPrepareProcessor;
        this.onExceptionProcessor = onExceptionProcessor;

        if (ObjectHelper.isNotEmpty(redeliveryPolicy.getExchangeFormatterRef())) {
            ExchangeFormatter formatter = camelContext.getRegistry()
                    .lookupByNameAndType(redeliveryPolicy.getExchangeFormatterRef(), ExchangeFormatter.class);
            if (formatter != null) {
                this.exchangeFormatter = formatter;
                this.customExchangeFormatter = true;
            } else {
                throw new IllegalArgumentException(
                        "Cannot find the exchangeFormatter by using reference id "
                                                   + redeliveryPolicy.getExchangeFormatterRef());
            }
        } else {
            this.customExchangeFormatter = false;
            this.exchangeFormatter = DEFAULT_EXCHANGE_FORMATTER;
            try {
                Integer maxChars = CamelContextHelper.parseInteger(camelContext,
                        camelContext.getGlobalOption(Exchange.LOG_DEBUG_BODY_MAX_CHARS));
                if (maxChars != null) {
                    DEFAULT_EXCHANGE_FORMATTER.setMaxChars(maxChars);
                }
            } catch (Exception e) {
                throw RuntimeCamelException.wrapRuntimeCamelException(e);
            }
        }

        ExceptionPolicyStrategy customExceptionPolicy
                = CamelContextHelper.findSingleByType(camelContext, ExceptionPolicyStrategy.class);
        if (customExceptionPolicy != null) {
            exceptionPolicy = customExceptionPolicy;
        }
    }

    @Override
    public void process(Exchange exchange) {
        if (output == null) {
            // no output then just return
            return;
        }
        awaitManager.process(this, exchange);
    }

    /**
     * Process the exchange using redelivery error handling.
     */
    @Override
    public boolean process(final Exchange exchange, final AsyncCallback callback) {
        try {
            // Create the redelivery task object for this exchange (optimize to only create task can do redelivery or not)
            Runnable task = taskFactory.acquire(exchange, callback);

            // Run it
            if (exchange.isTransacted()) {
                reactiveExecutor.scheduleQueue(task);
            } else {
                reactiveExecutor.scheduleMain(task);
            }
            return false;
        } catch (Exception e) {
            exchange.setException(e);
            callback.done(true);
            return true;
        }
    }

    @Override
    public CompletableFuture<Exchange> processAsync(Exchange exchange) {
        AsyncCallbackToCompletableFutureAdapter<Exchange> callback = new AsyncCallbackToCompletableFutureAdapter<>(exchange);
        process(exchange, callback);
        return callback.getFuture();
    }

    @Override
    public void changeOutput(Processor output) {
        this.output = output;
        this.outputAsync = AsyncProcessorConverterHelper.convert(output);
    }

    @Override
    public boolean useStepHook(String nodeId) {
        this.stepHookNodeId = nodeId;
        return nodeId != null;
    }

    /**
     * Calls the output: the processor of the step, with the {@link org.apache.camel.spi.StepHook} asked first when this
     * is the error handler of a step (see {@link #useStepHook(String)}), so that a failure from the hook is handled
     * here as a failure of the processor.
     */
    private boolean processOutput(Exchange exchange, AsyncCallback callback) {
        final String nodeId = stepHookNodeId;
        if (nodeId == null) {
            return outputAsync.process(exchange, callback);
        }
        return StepHelper.process(camelContext.getCamelContextExtension().getStepHook(), exchange, nodeId, outputAsync,
                callback);
    }

    @Override
    public boolean supportTransacted() {
        return false;
    }

    @Override
    public boolean hasNext() {
        return output != null;
    }

    @Override
    public List<Processor> next() {
        if (!hasNext()) {
            return null;
        }
        List<Processor> answer = new ArrayList<>(1);
        answer.add(output);
        return answer;
    }

    protected boolean isRunAllowedOnPreparingShutdown() {
        return false;
    }

    @Override
    public void prepareShutdown(boolean suspendOnly, boolean forced) {
        if (suspendOnly) {
            return;
        }
        // prepare for shutdown, eg do not allow redelivery if configured
        LOG.trace("Prepare shutdown on error handler: {}", this);
        preparingShutdown = true;
    }

    /**
     * <p>
     * Determines the redelivery delay time by first inspecting the Message header {@link Exchange#REDELIVERY_DELAY} and
     * if not present, defaulting to {@link RedeliveryPolicy#calculateRedeliveryDelay(long, int)}
     * </p>
     *
     * <p>
     * In order to prevent manipulation of the RedeliveryData state, the values of
     * {@link RedeliveryTask#redeliveryDelay} and {@link RedeliveryTask#redeliveryCounter} are copied in.
     * </p>
     *
     * @param  exchange          The current exchange in question.
     * @param  redeliveryPolicy  The RedeliveryPolicy to use in the calculation.
     * @param  redeliveryDelay   The default redelivery delay from RedeliveryData
     * @param  redeliveryCounter The redeliveryCounter
     * @return                   The time to wait before the next redelivery.
     */
    protected long determineRedeliveryDelay(
            Exchange exchange, RedeliveryPolicy redeliveryPolicy, long redeliveryDelay, int redeliveryCounter) {
        Message message = exchange.getIn();
        Long delay = message.getHeader(Exchange.REDELIVERY_DELAY, Long.class);
        if (delay == null) {
            delay = redeliveryPolicy.calculateRedeliveryDelay(redeliveryDelay, redeliveryCounter);
            LOG.debug("Redelivery delay calculated as {}", delay);
        } else {
            LOG.debug("Redelivery delay is {} from Message Header [{}]", delay, Exchange.REDELIVERY_DELAY);
        }
        return delay;
    }

    /**
     * Performs a defensive copy of the exchange if needed
     *
     * @param      exchange the exchange
     * @return              the defensive copy, or <code>null</code> if not needed (redelivery is not enabled).
     * @deprecated          since 4.24.0. No longer called: redelivery only restores the IN message, so the error
     *                      handler keeps a copy of the IN message instead of the whole exchange.
     */
    @Deprecated(since = "4.24.0")
    protected Exchange defensiveCopyExchangeIfNeeded(Exchange exchange) {
        // only do a defensive copy if redelivery is enabled
        if (redeliveryEnabled) {
            return ExchangeHelper.createCopy(exchange, true);
        } else {
            return null;
        }
    }

    /**
     * Strategy to determine if the exchange is done so we can continue
     */
    protected boolean isDone(Exchange exchange) {
        if (exchange.getExchangeExtension().isInterrupted()) {
            // mark the exchange to stop continue routing when interrupted
            // as we do not want to continue routing (for example a task has been cancelled)
            if (LOG.isTraceEnabled()) {
                LOG.trace("Is exchangeId: {} interrupted? true", exchange.getExchangeId());
            }
            exchange.setRouteStop(true);
            return true;
        }

        // only done if the exchange hasn't failed
        // and it has not been handled by the failure processor
        // or we are exhausted
        boolean answer = exchange.getException() == null
                || ExchangeHelper.isFailureHandled(exchange)
                || exchange.getExchangeExtension().isRedeliveryExhausted();

        if (LOG.isTraceEnabled()) {
            LOG.trace("Is exchangeId: {} done? {}", exchange.getExchangeId(), answer);
        }
        return answer;
    }

    @Override
    public Processor getOutput() {
        return output;
    }

    /**
     * Returns the dead letter that message exchanges will be sent to if the redelivery attempts fail
     */
    public Processor getDeadLetter() {
        return deadLetter;
    }

    public String getDeadLetterUri() {
        return deadLetterUri;
    }

    public boolean isUseOriginalMessagePolicy() {
        return useOriginalMessagePolicy;
    }

    public boolean isUseOriginalBodyPolicy() {
        return useOriginalBodyPolicy;
    }

    public boolean isDeadLetterHandleNewException() {
        return deadLetterHandleNewException;
    }

    public RedeliveryPolicy getRedeliveryPolicy() {
        return redeliveryPolicy;
    }

    public CamelLogger getLogger() {
        return logger;
    }

    protected Predicate getDefaultHandledPredicate() {
        // Default is to not handle errors
        return null;
    }

    /**
     * The onPrepareFailure processor failed (threw an exception), so the exchange is not delivered to the failure
     * processor (such as the dead letter channel). A dead letter channel handles the new exception if
     * deadLetterHandleNewException is enabled (default), otherwise the exchange fails with the new exception. The
     * original caused exception is added as suppressed to the new exception.
     */
    protected void handleOnPrepareFailure(
            Exchange exchange, Exception e, Processor processor, boolean isDeadLetterChannel) {
        Throwable original = exchange.getProperty(ExchangePropertyKey.EXCEPTION_CAUGHT, Throwable.class);
        if (original != null && original != e) {
            e.addSuppressed(original);
        }
        ExchangeHelper.setFailureHandled(exchange);
        // but not a VirtualMachineError: Camel does not recover from it (CAMEL-27515)
        boolean fatal = ObjectHelper.getVirtualMachineError(e) != null;
        boolean handled = isDeadLetterChannel && deadLetterHandleNewException && !fatal;
        String target = isDeadLetterChannel && deadLetterUri != null ? URISupport.sanitizeUri(deadLetterUri) : "" + processor;
        String message = "Error during processing the onPrepareFailure processor on exchange: {}. The exchange is not"
                         + " delivered to: {} and the new exception is {}. Caused by: {}";
        if (fatal) {
            // logged at ERROR, as any VirtualMachineError that fails an exchange (CAMEL-27515)
            LOG.error(message, exchange.getExchangeId(), target, "not handled", e.getMessage(), e);
        } else {
            LOG.warn(message, exchange.getExchangeId(), target, handled ? "handled" : "not handled", e.getMessage(), e);
        }
        if (handled) {
            exchange.setException(null);
            exchange.getExchangeExtension().setErrorHandlerHandled(true);
        } else {
            exchange.getExchangeExtension().setErrorHandlerHandled(false);
            exchange.setException(e);
        }
    }

    /**
     * Marks the redelivery headers on the message as those of a redelivery that is over: they stay, so the next steps
     * can see that the message was redelivered, but a later failure does not count on from them. The redelivery task
     * calls it when a redelivered step succeeded (CAMEL-26734), and a doCatch when it takes over the failure of a route
     * that the doTry called and whose error handler redelivered it (CAMEL-26857).
     * <p>
     * Internal API, for the processors of Camel.
     */
    public static void markRedeliveryOver(Exchange exchange) {
        Integer counter = exchange.getIn().getHeader(Exchange.REDELIVERY_COUNTER, Integer.class);
        if (counter != null) {
            exchange.setProperty(REDELIVERY_OVER, counter);
        }
    }

    /**
     * Evaluates a predicate of the error handler (such as handled or continued). A predicate that fails (throws an
     * exception) is regarded as <code>false</code>, as the error handler must still handle the exchange (such as the
     * dead letter channel which always handles the exchange). The original caused exception is kept, and the exception
     * from the predicate is logged and added as suppressed to the original exception (unless that is the exception
     * instance of a throwException step, which all the messages share).
     */
    static boolean matchesPredicate(Predicate predicate, Exchange exchange, String name) {
        try {
            return predicate.matches(exchange);
        } catch (Exception e) {
            onPredicateFailure(exchange, name, e);
            return false;
        }
    }

    static void onPredicateFailure(Exchange exchange, String name, Exception e) {
        Throwable original = exchange.getProperty(ExchangePropertyKey.EXCEPTION_CAUGHT, Throwable.class);
        if (original == null) {
            original = exchange.getException();
        }
        if (original != null && original != e && !ThrowExceptionProcessor.isSharedException(original)) {
            original.addSuppressed(e);
        }
        LOG.warn("Error evaluating the {} predicate of the error handler on exchange: {}. The predicate is regarded as false."
                 + " Caused by: {}",
                name, exchange.getExchangeId(), e.getMessage(), e);
    }

    /**
     * Simple task to perform calling the processor with no redelivery support
     */
    protected class SimpleTask implements PooledExchangeTask, AsyncCallback {
        private static final AtomicIntegerFieldUpdater<SimpleTask> AWAITED
                = AtomicIntegerFieldUpdater.newUpdater(SimpleTask.class, "awaited");

        private Exchange exchange;
        private AsyncCallback callback;
        private boolean first;
        // whether the exchange was already failed when this task first ran: the processor did not run, so the failure
        // happened before this node (such as in the rest binding, or a consumer failure bridged to the error handler)
        private boolean failedBeforeNode;
        // Zero before the first call, n while awaiting the callback of call n, -n once settled. The callback and
        // takeover compete to change n to -n. Keep the call number across pool reuse so an old, queued takeover
        // cannot claim a later call of the same task.
        private volatile int awaited;
        // the exchange whose failure this task took over (it is then not used again), for the log of a late callback
        private volatile String takenOverExchangeId;

        public SimpleTask() {
        }

        public void prepare(Exchange exchange, AsyncCallback callback) {
            this.exchange = exchange;
            this.callback = callback;
            this.first = true;
            this.failedBeforeNode = false;
        }

        @Override
        public String toString() {
            return "SimpleTask";
        }

        public void reset() {
            this.exchange = null;
            this.callback = null;
            // not first: a callback that a processor calls again after the task was released must not start the task
            // (prepare sets it back when the task is used again)
            this.first = false;
            this.failedBeforeNode = false;
        }

        @Override
        public void done(boolean doneSync) {
            // the run method decides what to do when we are done
            run();
        }

        /**
         * Processing logic.
         */
        @Override
        public void run() {
            if (!first) {
                // this task is the callback of the processor: called by done, or by run when the callback is scheduled on
                // the reactive executor
                final int call = awaited;
                if (call <= 0 || !AWAITED.compareAndSet(this, call, -call)) {
                    final String takenOver = takenOverExchangeId;
                    if (takenOver != null) {
                        // the processor threw before it called this callback, and the error handler took over that failure
                        LOG.warn("The callback of the processor of exchangeId: {} was called after the processor had thrown"
                                 + " an exception, which the error handler handled instead. This callback is ignored.",
                                takenOver);
                    } else {
                        // the processor called its callback a second time, or after it had thrown while the takeover is
                        // under way (a task used again meanwhile cannot be told apart)
                        LOG.warn("The callback of a processor was called when it was no longer awaited (more than once, or"
                                 + " after the processor had thrown an exception). This callback is ignored.");
                    }
                    return;
                }
            }
            doRun();
        }

        private void doRun() {
            // can we still run
            if (shutdownStrategy.isForceShutdown() || isStoppingOrStopped()) {
                runNotAllowed();
                return;
            }

            if (exchange.getExchangeExtension().isInterrupted()) {
                runInterrupted();
                return;
            }

            if (isFailedOrBridged(exchange, first)) {
                // previous processing cause an exception (before the processor of this node, when this is the first run)
                failedBeforeNode = first;
                if (first && onCompletion != null && exchange.getExchangeExtension().isRedeliveryExhausted()
                        && !ExchangeHelper.isErrorHandlerBridge(exchange)) {
                    // the steps do not run, but the onCompletion must still run when the exchange is done
                    onCompletion.register(exchange);
                }
                handlePreviousFailure();
            } else if (first) {
                // first time call the target processor
                handleFirst();
            } else {
                // we are done so continue callback
                AsyncCallback cb = callback;
                taskFactory.release(this);
                reactiveExecutor.schedule(cb);
            }
        }

        private boolean isFailedOrBridged(Exchange exchange, boolean first) {
            // only new failure if the exchange has exception
            // and it has not been handled by the failure processor before
            // or not exhausted (exhausted counts only after the processor of this node ran: on the first run, it marks a
            // failure before this node that cannot be redelivered, such as when stream caching of the message body fails)
            // (the error handler of a route, for a failure before the first step, has no output: it is always new then)
            final boolean failure = exchange.getException() != null
                    && (output == null || (first || !exchange.getExchangeExtension().isRedeliveryExhausted())
                            && !ExchangeHelper.isFailureHandled(exchange));
            // error handled bridged
            final boolean bridge = ExchangeHelper.isErrorHandlerBridge(exchange);

            return failure || bridge;
        }

        private void handleFirst() {
            first = false;
            // read while this task still owns them: once the callback is called, the task may be released and reused
            final Exchange processed = exchange;
            final AsyncCallback cb = callback;
            int call = Math.abs(awaited) + 1;
            if (call <= 0) {
                // wrap after Integer.MAX_VALUE calls, keeping zero reserved for a new task
                call = 1;
            }
            // an ordered write is enough: the callback reaches another thread only through a hand-off that publishes it
            AWAITED.lazySet(this, call);
            try {
                processOutput(processed, this);
            } catch (Throwable e) {
                // a Throwable, not only an Exception: an Error (such as NoClassDefFoundError or StackOverflowError) thrown
                // before the callback is called would also leave the exchange hanging, as the reactive executor catches
                // only exceptions
                if (awaited != call) {
                    // the callback was called before the exception was thrown, and it continued the exchange (this task
                    // may already be released), so leave the exception to the reactive executor, as before (a precise
                    // rethrow: only unchecked exceptions and errors reach here)
                    throw e;
                }
                // the processor threw before it called the callback, such as an AsyncProcessor that throws from
                // process(exchange, callback) instead of setting the exception on the exchange. The reactive executor
                // would drop the exception, and the exchange would never complete. Take over through the reactive
                // executor, after the work already queued there, so a callback that the processor handed on and that this
                // queued work calls (such as the reply of a route behind a direct producer whose steps each schedule
                // the next one ahead of the takeover) still comes first and continues the exchange, as before. A callback
                // that only work queued after the takeover calls loses to it
                final int thrownCall = call;
                final String exchangeId = processed.getExchangeId();
                reactiveExecutor.schedule(() -> takeOverThrownFailure(thrownCall, processed, exchangeId, cb, e));
            }
        }

        private void takeOverThrownFailure(
                int call, Exchange processed, String exchangeId, AsyncCallback cb, Throwable cause) {
            if (AWAITED.compareAndSet(this, call, -call)) {
                // a failure of the processor, so continue as when the processor sets the exception on the exchange and
                // calls the callback. Continue in a new task and do not release this one: the processor may still call
                // its callback (this task), which must find it with no call awaited and ignore it, instead of
                // continuing an exchange that reuses this task
                processed.setException(cause);
                takenOverExchangeId = exchangeId;
                // this task keeps no reference to the exchange, which a broken processor may hold on to with its callback
                exchange = null;
                callback = null;
                // acquire it from the task factory, which also releases it, so the pooled statistics stay consistent
                SimpleTask task = (SimpleTask) taskFactory.acquire(processed, cb);
                task.first = false;
                task.doRun();
            } else {
                // the queued callback continued the exchange (which may already be done and released), so this
                // exception is only logged, as before
                logIgnoredAfterCallback(cause,
                        "Error processing exchangeId: {} in processor: {} due to {}. The exchange continued, so this exception is ignored.",
                        exchangeId, outputAsync, cause.getMessage(), cause);
            }
        }

        /**
         * Handles bridged errors from consumers with bridgeErrorHandler=true.
         * <p>
         * When a consumer is configured with bridgeErrorHandler=true, exceptions that occur in the consumer are bridged
         * to the Camel error handler. These bridged errors are marked with ERRORHANDLER_BRIDGE=true and
         * RedeliveryExhausted=true properties.
         * <p>
         * This method ensures that the onException route (failure processor) is properly invoked for bridged errors,
         * even when handled(false) is configured. This allows error handling logic in subroutes to execute while
         * keeping the exchange in a failed state.
         * <p>
         * This fix addresses CAMEL-22907 where bridged errors with handled(false) were not executing the onException
         * route body.
         *
         * @see BridgeExceptionHandlerToErrorHandler
         */
        private void handlePreviousFailure() {
            // classify the failure before the onExceptionOccurred processor can replace the exception (CAMEL-27515)
            VirtualMachineError fatal = ObjectHelper.getVirtualMachineError(exchange.getException());
            handleException();
            onExceptionOccurred();
            VirtualMachineError hookError = ObjectHelper.getVirtualMachineError(exchange.getException());
            if (hookError != null && hookError != fatal) {
                // a VirtualMachineError of the onExceptionOccurred processor itself: the route does not catch it, as for
                // an Error thrown in a Java catch block (CAMEL-27515)
                handleFatalFailure(exchange, hookError);
                AsyncCallback cb = callback;
                taskFactory.release(this);
                reactiveExecutor.schedule(cb);
                return;
            }

            // For bridged errors, we need to invoke the failure processor (onException route)
            // similar to how RedeliveryTask handles exhausted redeliveries
            Processor failureProcessor = null;
            Predicate handledPredicate = null;
            Predicate continuedPredicate = null;
            boolean useOriginalInMessage = false;
            boolean useOriginalInBody = false;

            Exception e = exchange.getException();
            if (e != null || fatal != null) {
                ExceptionPolicy exceptionPolicy = getExceptionPolicy(exchange, fatal != null ? fatal : e);
                if (exceptionPolicy == null && fatal != null) {
                    // a VirtualMachineError that no onException names: no dead letter channel (CAMEL-27515)
                    handleFatalFailure(exchange, fatal);
                    AsyncCallback cb = callback;
                    taskFactory.release(this);
                    reactiveExecutor.schedule(cb);
                    return;
                }
                if (exceptionPolicy != null) {
                    Route rc = ExchangeHelper.getRoute(exchange);
                    if (rc != null) {
                        failureProcessor = rc.getOnException(exceptionPolicy.getId());
                    }
                    handledPredicate = exceptionPolicy.getHandledPolicy();
                    continuedPredicate = exceptionPolicy.getContinuedPolicy();
                    useOriginalInMessage = exceptionPolicy.isUseOriginalInMessage();
                    useOriginalInBody = exceptionPolicy.isUseOriginalInBody();
                }
            }

            // Determine the target processor (failure processor or dead letter). A VirtualMachineError that an onException
            // names goes to its outputs only, never to the dead letter channel (CAMEL-27515)
            Processor target = failureProcessor != null ? failureProcessor : fatal != null ? null : deadLetter;
            boolean isDeadLetterChannel = isDeadLetterChannel() && target == deadLetter;

            // If we have a target processor, deliver to it
            if (target != null) {
                deliverToFailureProcessor(target, isDeadLetterChannel, handledPredicate, continuedPredicate,
                        useOriginalInMessage, useOriginalInBody);
            } else {
                // No failure processor, just prepare and continue
                prepareExchangeAfterFailure(exchange);
                AsyncCallback cb = callback;
                taskFactory.release(this);
                reactiveExecutor.schedule(cb);
            }
        }

        /**
         * Delivers the exchange to the failure processor (onException route) for bridged errors.
         * <p>
         * This method processes the onException route for bridged errors from consumers. It temporarily clears the
         * exception to allow the route to execute, then restores it based on the handled/continued predicates.
         * <p>
         * The key behavior is:
         * <ul>
         * <li>If handled(true): exception is cleared and exchange is marked as successful</li>
         * <li>If handled(false): exception is restored and exchange remains failed</li>
         * <li>If continued(true): exception is cleared but exchange continues processing</li>
         * </ul>
         *
         * @param processor            the failure processor (onException route) to invoke
         * @param isDeadLetterChannel  true if using dead letter channel
         * @param handledPredicate     predicate to determine if exception should be handled
         * @param continuedPredicate   predicate to determine if processing should continue
         * @param useOriginalInMessage whether to use original IN message
         * @param useOriginalInBody    whether to use original IN body
         */
        private void deliverToFailureProcessor(
                final Processor processor, final boolean isDeadLetterChannel,
                final Predicate handledPredicate, final Predicate continuedPredicate,
                final boolean useOriginalInMessage, final boolean useOriginalInBody) {

            // we did not success so now we let the failure processor handle it
            // clear exception as we let the failure processor handle it
            Exception caught = exchange.getException();
            if (caught != null) {
                exchange.setException(null);
            }

            final boolean shouldHandle = shouldHandle(exchange, handledPredicate);
            final boolean shouldContinue = shouldContinue(exchange, continuedPredicate);

            // always handle if dead letter channel
            boolean handleOrContinue = isDeadLetterChannel || shouldHandle || shouldContinue;
            if (handleOrContinue) {
                // its handled then remove traces of redelivery attempted
                exchange.getIn().removeHeader(Exchange.REDELIVERED);
                exchange.getIn().removeHeader(Exchange.REDELIVERY_COUNTER);
                exchange.getIn().removeHeader(Exchange.REDELIVERY_MAX_COUNTER);
                exchange.removeProperty(REDELIVERY_OVER);
                exchange.getExchangeExtension().setRedeliveryExhausted(false);
                exchange.getExchangeExtension().setRedeliveryCounter(-1);
                exchange.getExchangeExtension().setRedeliveryMaxCounter(-1);

                // and remove traces of rollback only and uow exhausted markers
                exchange.setRollbackOnly(false);
                exchange.removeProperty(ExchangePropertyKey.UNIT_OF_WORK_EXHAUSTED);
            }

            // we should allow using the failure processor if we should not continue
            // or in case of continue then the failure processor is NOT a dead letter channel
            // because you can continue and still let the failure processor do some routing
            // before continue in the main route.
            boolean allowFailureProcessor = !shouldContinue || !isDeadLetterChannel;

            if (allowFailureProcessor && processor != null) {

                // prepare original IN message/body if it should be moved instead of current message/body
                if (useOriginalInMessage || useOriginalInBody) {
                    Message original = ExchangeHelper.getOriginalInMessage(exchange);
                    if (useOriginalInMessage) {
                        LOG.trace("Using the original IN message instead of current");
                        // the exchange remembers the current breadcrumb, which the original message may not have
                        ExchangeHelper.rememberBreadcrumbId(exchange);
                        exchange.setIn(original != null ? original.copy() : null);
                    } else {
                        LOG.trace("Using the original IN message body instead of current");
                        exchange.getIn().setBody(original.getBody());
                    }
                    if (exchange.hasOut()) {
                        LOG.trace("Removing the out message to avoid some uncertain behavior");
                        exchange.setOut(null);
                    }
                }

                // reset cached streams so they can be read again
                MessageHelper.resetStreamCache(exchange.getIn());

                // store the last to endpoint as the failure endpoint
                exchange.setProperty(ExchangePropertyKey.FAILURE_ENDPOINT,
                        exchange.getProperty(ExchangePropertyKey.TO_ENDPOINT));
                // and store the route id, so we know in which route we failed
                Route rc = ExchangeHelper.getRoute(exchange);
                if (rc != null) {
                    exchange.setProperty(ExchangePropertyKey.FAILURE_ROUTE_ID, rc.getRouteId());
                }

                // invoke custom on prepare
                if (onPrepareProcessor != null) {
                    Exception prepareException;
                    try {
                        LOG.trace("OnPrepare processor {} is processing Exchange: {}", onPrepareProcessor, exchange);
                        onPrepareProcessor.process(exchange);
                        // the processor may be wrapped and set the exception on the exchange instead of throwing
                        prepareException = exchange.getException();
                    } catch (Exception e) {
                        prepareException = e;
                    }
                    if (prepareException != null) {
                        // a new exception was thrown during prepare, then the exchange is not delivered to the
                        // failure processor
                        handleOnPrepareFailure(exchange, prepareException, processor, isDeadLetterChannel);
                        AsyncCallback cb = callback;
                        taskFactory.release(this);
                        reactiveExecutor.schedule(cb);
                        return;
                    }
                }

                LOG.trace("Failure processor {} is processing Exchange: {}", processor, exchange);

                // fire event as we had a failure processor to handle it, which there is a event for
                final boolean deadLetterChannel = processor == deadLetter;

                if (camelContext.getCamelContextExtension().isEventNotificationApplicable()) {
                    EventHelper.notifyExchangeFailureHandling(exchange.getContext(), exchange, processor, deadLetterChannel,
                            deadLetterUri);
                }

                // the failure processor could also be asynchronous
                AsyncProcessor afp = AsyncProcessorConverterHelper.convert(processor);
                afp.process(exchange, sync -> {
                    LOG.trace("Failure processor done: {} processing Exchange: {}", processor, exchange);
                    try {
                        prepareExchangeAfterFailure(exchange, isDeadLetterChannel, shouldHandle, shouldContinue);
                        // fire event as we had a failure processor to handle it, which there is a event for
                        if (camelContext.getCamelContextExtension().isEventNotificationApplicable()) {
                            EventHelper.notifyExchangeFailureHandled(exchange.getContext(), exchange, processor,
                                    deadLetterChannel, deadLetterUri);
                        }
                    } finally {
                        // if the fault was handled asynchronously, this should be reflected in the callback as well
                        reactiveExecutor.schedule(callback);

                        // create log message
                        String msg = "Failed delivery for " + ExchangeHelper.logIds(exchange) + failureOrigin(exchange);
                        msg = msg + ". Caught: " + caught;
                        if (isDeadLetterChannel && deadLetterUri != null) {
                            msg = msg + ". Handled by DeadLetterChannel: [" + URISupport.sanitizeUri(deadLetterUri) + "]";
                        } else {
                            msg = msg + ". Processed by failure processor: " + processor;
                        }

                        // log that we failed delivery
                        logFailedDelivery(exchange, msg, null);

                        // we are done so we can release the task
                        taskFactory.release(this);
                    }
                });
            } else {
                try {
                    // store the last to endpoint as the failure endpoint
                    exchange.setProperty(ExchangePropertyKey.FAILURE_ENDPOINT,
                            exchange.getProperty(ExchangePropertyKey.TO_ENDPOINT));
                    // and store the route id, so we know in which route we failed
                    Route rc = ExchangeHelper.getRoute(exchange);
                    if (rc != null) {
                        exchange.setProperty(ExchangePropertyKey.FAILURE_ROUTE_ID, rc.getRouteId());
                    }

                    // invoke custom on prepare
                    if (onPrepareProcessor != null) {
                        try {
                            LOG.trace("OnPrepare processor {} is processing Exchange: {}", onPrepareProcessor, exchange);
                            onPrepareProcessor.process(exchange);
                        } catch (Exception e) {
                            // a new exception was thrown during prepare
                            exchange.setException(e);
                        }
                    }
                    // no processor but we need to prepare after failure as well
                    prepareExchangeAfterFailure(exchange, isDeadLetterChannel, shouldHandle, shouldContinue);
                } finally {
                    // callback we are done
                    reactiveExecutor.schedule(callback);

                    // create log message
                    String msg = "Failed delivery for " + ExchangeHelper.logIds(exchange) + failureOrigin(exchange);
                    msg = msg + ". Caught: " + caught;
                    if (processor != null) {
                        if (deadLetterUri != null) {
                            msg = msg + ". Handled by DeadLetterChannel: [" + URISupport.sanitizeUri(deadLetterUri) + "]";
                        } else {
                            msg = msg + ". Processed by failure processor: " + processor;
                        }
                    }

                    // log that we failed delivery
                    logFailedDelivery(exchange, msg, null);

                    // we are done so we can release the task
                    taskFactory.release(this);
                }
            }
        }

        private boolean shouldHandle(Exchange exchange, Predicate handledPredicate) {
            if (handledPredicate != null) {
                return matchesPredicate(handledPredicate, exchange, "handled");
            }
            return false;
        }

        private boolean shouldContinue(Exchange exchange, Predicate continuedPredicate) {
            if (continuedPredicate != null) {
                return matchesPredicate(continuedPredicate, exchange, "continued");
            }
            return false;
        }

        protected void prepareExchangeAfterFailure(
                final Exchange exchange, final boolean isDeadLetterChannel,
                final boolean shouldHandle, final boolean shouldContinue) {

            Exception newException = exchange.getException();

            // we could not process the exchange so we let the failure processor handled it
            ExchangeHelper.setFailureHandled(exchange);

            if (ObjectHelper.getVirtualMachineError(newException) != null) {
                // a VirtualMachineError of the failure processor (such as the dead letter endpoint) is not handled,
                // whatever the handled policy of the original failure: the exchange fails with it (CAMEL-27515)
                exchange.getExchangeExtension().setErrorHandlerHandled(false);
                exchange.setException(newException);
                return;
            }

            // honor if already set a handling
            boolean alreadySet = exchange.getExchangeExtension().isErrorHandlerHandledSet();
            if (alreadySet) {
                boolean handled = exchange.getExchangeExtension().isErrorHandlerHandled();
                LOG.trace("This exchange has already been marked for handling: {}", handled);
                if (!handled) {
                    // exception not handled, put exception back in the exchange
                    exchange.setException(exchange.getProperty(ExchangePropertyKey.EXCEPTION_CAUGHT, Exception.class));
                    // and put failure endpoint back as well
                    exchange.setProperty(ExchangePropertyKey.FAILURE_ENDPOINT,
                            exchange.getProperty(ExchangePropertyKey.TO_ENDPOINT));
                }
                return;
            }

            // dead letter channel is special
            if (shouldContinue) {
                LOG.trace("This exchange is continued: {}", exchange);
                // okay we want to continue then prepare the exchange for that as well
                prepareExchangeForContinue(exchange, isDeadLetterChannel);
            } else if (shouldHandle) {
                LOG.trace("This exchange is handled so its marked as not failed: {}", exchange);
                exchange.getExchangeExtension().setErrorHandlerHandled(true);
            } else {
                // okay the redelivery policy are not explicit set to true, so we should allow to check for some
                // special situations when using dead letter channel
                if (isDeadLetterChannel) {

                    // DLC is always handling the first thrown exception,
                    // but if its a new exception then use the configured option
                    // but not a VirtualMachineError of the dead letter route: Camel does not recover from it (CAMEL-27515)
                    boolean handled = newException == null
                            || deadLetterHandleNewException && ObjectHelper.getVirtualMachineError(newException) == null;

                    if (handled) {
                        LOG.trace("This exchange is handled so its marked as not failed: {}", exchange);
                        exchange.getExchangeExtension().setErrorHandlerHandled(true);
                        return;
                    }
                }

                // not handled by default
                prepareExchangeAfterFailureNotHandled(exchange);
            }
        }

        private void prepareExchangeForContinue(Exchange exchange, boolean isDeadLetterChannel) {
            Exception e = exchange.getProperty(ExchangePropertyKey.EXCEPTION_CAUGHT, Exception.class);

            // we continue so clear any exceptions
            exchange.setException(null);
            exchange.removeProperty(ExchangePropertyKey.EXCEPTION_CAUGHT);
            // clear rollback flags
            exchange.setRollbackOnly(false);
            // and remove traces of rollback only and uow exhausted markers
            exchange.removeProperty(ExchangePropertyKey.UNIT_OF_WORK_EXHAUSTED);
            // continue but keep the caused exception stored as a property
            // (by default we do not log the failure as we continue routing)
            exchange.setProperty(CONTINUED_EXCEPTION, e);
            exchange.getExchangeExtension().setErrorHandlerHandled(true);

            LOG.trace("This exchange is continued: {}", exchange);
        }

        private void runInterrupted() {
            // mark the exchange to stop continue routing when interrupted
            // as we do not want to continue routing (for example a task has been cancelled)
            if (LOG.isTraceEnabled()) {
                LOG.trace("Is exchangeId: {} interrupted? true", exchange.getExchangeId());
            }
            exchange.setRouteStop(true);
            // we should not continue routing so call callback
            AsyncCallback cb = callback;
            taskFactory.release(this);
            cb.done(false);
        }

        private void runNotAllowed() {
            LOG.trace("Run not allowed, will reject executing exchange: {}", exchange);
            if (exchange.getException() == null) {
                exchange.setException(new RouteStoppingException(notAllowedReason()));
            } else if (logger != null && !Boolean.TRUE.equals(exchange.getProperty(CUTOFF_WARN_LOGGED))) {
                // log the cut-off WARN when the exchange already has an exception and a WARN has not yet
                // been logged for this cut-off: logCutOffByRouteStop guards for instanceof RouteStoppingException
                // and is a no-op for other exceptions. The exchange is passing through a stopped error handler
                // (e.g. in MulticastProcessor.doStop()) while inflight. Mark CUTOFF_WARN_LOGGED after logging
                // so that nested error handlers (e.g. a split inside a filter) do not each log their own WARN
                // for the same exchange. Note: isInterrupted() is NOT used as the gate here — it may already
                // be true from DirectProducer (CAMEL-25502) even when no WARN has been emitted yet.
                if (logCutOffByRouteStop(exchange, exchange.getException(), logger.getLevel())) {
                    exchange.getExchangeExtension().setInterrupted(true);
                    exchange.setProperty(CUTOFF_WARN_LOGGED, Boolean.TRUE);
                }
            }
            AsyncCallback cb = callback;
            taskFactory.release(this);
            cb.done(false);
        }

        protected void handleException() {
            Exception e = exchange.getException();
            // e is never null

            Throwable previous = exchange.getProperty(ExchangePropertyKey.EXCEPTION_CAUGHT, Throwable.class);
            if (previous != null && previous == exchange.getProperty(CONTINUED_EXCEPTION)) {
                // the previous exception was handled (continued) so this is a new failure
                previous = null;
            }
            if (previous != null && previous != e && e != null && !ThrowExceptionProcessor.isSharedException(e)) {
                // a 2nd exception was thrown while handling a previous exception
                // so we need to add the previous as suppressed by the new exception
                // (but not to an exception that a throwException step shares with all the messages)
                // see also FatalFallbackErrorHandler
                Throwable[] suppressed = e.getSuppressed();
                boolean found = false;
                for (Throwable t : suppressed) {
                    if (t == previous) {
                        found = true;
                        break;
                    }
                }
                if (!found) {
                    // okay before adding suppression then we must be sure its not referring to same method
                    // which otherwise can lead to add the same exception over and over again
                    final boolean same = isSame(e, previous);
                    if (!same) {
                        e.addSuppressed(previous);
                    }
                }
            }

            // store the original caused exception in a property, so we can restore it later
            if (e != null) {
                exchange.setProperty(ExchangePropertyKey.EXCEPTION_CAUGHT, e);
            }

            // store the route, node and location where the exception happened, before any failure processor
            // (onException, dead letter channel, ...) runs and adds its own entries to the message history
            ExchangeHelper.captureFailureOrigin(exchange, failedBeforeNode);
        }

        /**
         * Gives an optional configured OnExceptionOccurred processor a chance to process just after an exception was
         * thrown while processing the Exchange. This allows to execute the processor at the same time the exception was
         * thrown.
         */
        protected void onExceptionOccurred() {
            if (onExceptionProcessor == null) {
                return;
            }

            // run this synchronously as its just a Processor
            try {
                if (LOG.isTraceEnabled()) {
                    LOG.trace("OnExceptionOccurred processor {} is processing Exchange: {} due exception occurred",
                            onExceptionProcessor, exchange);
                }
                onExceptionProcessor.process(exchange);
            } catch (VirtualMachineError e) {
                // not ignored, unlike an exception: the exchange fails with it (CAMEL-27515)
                exchange.setException(e);
            } catch (Exception e) {
                // we dont not want new exception to override existing, so log it as a WARN
                LOG.warn("Error during processing OnExceptionOccurred. This exception is ignored.", e);
            }
            LOG.trace("OnExceptionOccurred processor done");
        }

        protected void prepareExchangeAfterFailure(final Exchange exchange) {
            // we could not process the exchange so we let the failure processor handled it
            ExchangeHelper.setFailureHandled(exchange);

            // honor if already set a handling
            boolean alreadySet = exchange.getExchangeExtension().isErrorHandlerHandledSet();
            if (alreadySet) {
                boolean handled = exchange.getExchangeExtension().isErrorHandlerHandled();
                LOG.trace("This exchange has already been marked for handling: {}", handled);
                if (!handled) {
                    // exception not handled, put exception back in the exchange
                    exchange.setException(exchange.getProperty(ExchangePropertyKey.EXCEPTION_CAUGHT, Exception.class));
                    // and put failure endpoint back as well
                    exchange.setProperty(ExchangePropertyKey.FAILURE_ENDPOINT,
                            exchange.getProperty(ExchangePropertyKey.TO_ENDPOINT));
                }
                return;
            }

            // not handled by default
            prepareExchangeAfterFailureNotHandled(exchange);
        }

        private void prepareExchangeAfterFailureNotHandled(Exchange exchange) {
            LOG.trace("This exchange is not handled or continued so its marked as failed: {}", exchange);
            // exception not handled, put exception back in the exchange
            exchange.getExchangeExtension().setErrorHandlerHandled(false);
            exchange.setException(exchange.getProperty(ExchangePropertyKey.EXCEPTION_CAUGHT, Exception.class));
            // and put failure endpoint back as well
            exchange.setProperty(ExchangePropertyKey.FAILURE_ENDPOINT, exchange.getProperty(ExchangePropertyKey.TO_ENDPOINT));
            // and store the route id, so we know in which route we failed
            Route rc = ExchangeHelper.getRoute(exchange);
            if (rc != null) {
                exchange.setProperty(ExchangePropertyKey.FAILURE_ROUTE_ID, rc.getRouteId());
            }

            if (redeliveryPolicy.isLogExhausted()) {
                // create log message
                String msg = "Failed delivery for " + ExchangeHelper.logIds(exchange) + failureOrigin(exchange);
                msg = msg + ". Exhausted after delivery attempt: 1 caught: " + exchange.getException();

                // log that we failed delivery as we are exhausted
                logFailedDelivery(exchange, msg, null);
            }
        }

        private void logFailedDelivery(Exchange exchange, String message, Throwable e) {
            if (logger == null) {
                return;
            }

            if (e == null) {
                e = exchange.getProperty(ExchangePropertyKey.EXCEPTION_CAUGHT, Exception.class);
            }

            if (logCutOffByRouteStop(exchange, e, logger.getLevel())) {
                return;
            }

            if (exchange.isRollbackOnly() || exchange.isRollbackOnlyLast()) {
                String msg = "Rollback " + ExchangeHelper.logIds(exchange) + failureOrigin(exchange);
                Throwable cause = exchange.getException() != null
                        ? exchange.getException() : exchange.getProperty(ExchangePropertyKey.EXCEPTION_CAUGHT, Throwable.class);
                if (cause != null) {
                    msg = msg + " due: " + cause.getMessage();
                }

                // should we include message history
                if (redeliveryPolicy.isLogExhaustedMessageHistory()) {
                    // only use the exchange formatter if we should log exhausted message body (and if using a custom formatter then always use it)
                    ExchangeFormatter formatter = customExchangeFormatter
                            ? exchangeFormatter
                            : (redeliveryPolicy.isLogExhaustedMessageBody() || camelContext.isLogExhaustedMessageBody()
                                    ? exchangeFormatter : null);
                    String routeStackTrace = MessageHelper.dumpMessageHistoryStacktrace(exchange, formatter, false);
                    msg = msg + "\n" + routeStackTrace;
                }

                if (logger.getLevel() == LoggingLevel.ERROR) {
                    // log intended rollback on maximum WARN level (not ERROR)
                    logger.log(msg, LoggingLevel.WARN);
                } else {
                    // otherwise use the desired logging level
                    logger.log(msg);
                }
            } else {
                String msg = message;
                // should we include message history
                if (redeliveryPolicy.isLogExhaustedMessageHistory()) {
                    // only use the exchange formatter if we should log exhausted message body (and if using a custom formatter then always use it)
                    ExchangeFormatter formatter = customExchangeFormatter
                            ? exchangeFormatter
                            : (redeliveryPolicy.isLogExhaustedMessageBody() || camelContext.isLogExhaustedMessageBody()
                                    ? exchangeFormatter : null);
                    String routeStackTrace = MessageHelper.dumpMessageHistoryStacktrace(exchange, formatter,
                            e != null && redeliveryPolicy.isLogStackTrace());
                    msg = msg + "\n" + routeStackTrace;
                }

                if (e != null && redeliveryPolicy.isLogStackTrace()) {
                    logger.log(msg, e);
                } else {
                    logger.log(msg);
                }
            }
        }
    }

    /**
     * Task to perform calling the processor and handling redelivery if it fails (more advanced than ProcessTask)
     */
    protected class RedeliveryTask implements PooledExchangeTask {
        private static final AtomicIntegerFieldUpdater<RedeliveryTask> AWAITED
                = AtomicIntegerFieldUpdater.newUpdater(RedeliveryTask.class, "awaited");

        // state
        private Message original;
        private Exchange exchange;
        private AsyncCallback callback;
        private int redeliveryCounter;
        private long redeliveryDelay;
        // the VirtualMachineError of the current failure, and whether an onException names it (CAMEL-27515)
        private VirtualMachineError fatal;
        private boolean fatalCaught;
        // the number of the first delivery whose callback is still to come, or 0 when none. The callback and the
        // takeover of a first delivery that throws before it calls the callback compete for it (compareAndSet), so the
        // exchange is continued exactly once. A field, not an object per delivery, as the first delivery runs for every
        // step of a route whose error handler can redeliver
        private volatile int awaited;
        // numbers the first deliveries of this task (it is reused when tasks are pooled), so a callback of an earlier
        // exchange never matches
        private int deliveries;
        private boolean started;
        // whether the exchange was already failed when this task first ran: the processor did not run, so the failure
        // happened before this node (such as in the rest binding, or a consumer failure bridged to the error handler)
        private boolean failedBeforeNode;

        // default behavior which can be overloaded on a per exception basis
        private Predicate retryWhilePredicate;
        private RedeliveryPolicy currentRedeliveryPolicy;
        private Processor failureProcessor;
        private Processor onRedeliveryProcessor;
        private Processor onExceptionProcessor;
        private Predicate handledPredicate;
        private Predicate continuedPredicate;
        private boolean useOriginalInMessage;
        private boolean useOriginalInBody;

        public RedeliveryTask() {
        }

        @Override
        public String toString() {
            return "RedeliveryTask";
        }

        @Override
        public void prepare(Exchange exchange, AsyncCallback callback) {
            useErrorHandlerDefaults();
            // do a defensive copy of the original IN message, which is needed for redelivery so we can ensure the
            // original message is being redelivered, and not a mutated message. Only the IN message is restored on
            // redelivery, and this runs for every node on the success path, so do not copy the whole Exchange
            this.original = redeliveryEnabled ? exchange.getIn().copy() : null;
            this.exchange = exchange;
            this.callback = callback;
        }

        /**
         * Uses the behaviour configured on the error handler itself, which an exception policy (onException) matching
         * the caught exception can then override.
         */
        private void useErrorHandlerDefaults() {
            this.retryWhilePredicate = retryWhilePolicy;
            this.currentRedeliveryPolicy = redeliveryPolicy;
            this.failureProcessor = null;
            this.handledPredicate = getDefaultHandledPredicate();
            this.continuedPredicate = null;
            this.useOriginalInMessage = useOriginalMessagePolicy;
            this.useOriginalInBody = useOriginalBodyPolicy;
            this.onRedeliveryProcessor = redeliveryProcessor;
            this.onExceptionProcessor = RedeliveryErrorHandler.this.onExceptionProcessor;
        }

        @Override
        public void reset() {
            this.retryWhilePredicate = null;
            this.currentRedeliveryPolicy = null;
            this.failureProcessor = null;
            this.handledPredicate = null;
            this.continuedPredicate = null;
            this.useOriginalInMessage = false;
            this.useOriginalInBody = false;
            this.onRedeliveryProcessor = null;
            this.onExceptionProcessor = null;
            this.original = null;
            this.exchange = null;
            this.callback = null;
            this.redeliveryCounter = 0;
            this.redeliveryDelay = 0;
            this.fatal = null;
            this.fatalCaught = false;
            this.started = false;
            this.failedBeforeNode = false;
        }

        /**
         * Processing and redelivery logic.
         */
        @Override
        public void run() {
            // can we still run
            if (!isRunAllowed()) {
                LOG.trace("Run not allowed, will reject executing exchange: {}", exchange);
                if (exchange.getException() == null) {
                    exchange.setException(new RouteStoppingException(notAllowedReason()));
                }
                AsyncCallback cb = callback;
                taskFactory.release(this);
                cb.done(false);
                return;
            }

            try {
                doRun();
            } catch (Exception e) {
                // unexpected exception during running so set exception and trigger callback
                exchange.setException(e);
                AsyncCallback cb = callback;
                taskFactory.release(this);
                cb.done(false);
            }
        }

        private void doRun() throws Exception {
            // an exception on the first run is from before the processor of this node, which has not run yet
            failedBeforeNode = !started && exchange.getException() != null;
            started = true;
            // did previous processing cause an exception?
            if (exchange.getException() != null) {
                handleException();
                onExceptionOccurred();
                VirtualMachineError hookError = ObjectHelper.getVirtualMachineError(exchange.getException());
                if (hookError != null && hookError != fatal) {
                    // a VirtualMachineError of the onExceptionOccurred processor itself: the route does not catch it, as
                    // for an Error thrown in a Java catch block (CAMEL-27515)
                    fatal = hookError;
                    fatalCaught = false;
                }
                if (fatal != null && !fatalCaught) {
                    // a VirtualMachineError that no onException names: no redelivery and no dead letter channel, also
                    // when it happens on a redelivery (CAMEL-27515)
                    handleFatalFailure(exchange, fatal);
                    AsyncCallback cb = callback;
                    taskFactory.release(this);
                    reactiveExecutor.schedule(cb);
                    return;
                }
            }

            // compute if we are exhausted or cannot redeliver
            boolean redeliverAllowed = redeliveryCounter == 0 || isRedeliveryAllowed();
            boolean exhausted = false;
            if (redeliverAllowed) {
                // we can redeliver but check if we are exhausted first (optimized to only check when needed)
                // (the error handler of a route, for a failure before the first step, has no output to redeliver to)
                exhausted = output == null || exchange.getExchangeExtension().isRedeliveryExhausted()
                        || exchange.isRollbackOnly();
                if (!exhausted && redeliveryCounter > 0) {
                    // its a potential redelivery so determine if we should redeliver or not
                    try {
                        redeliverAllowed
                                = currentRedeliveryPolicy.shouldRedeliver(exchange, redeliveryCounter, retryWhilePredicate);
                    } catch (Exception e) {
                        // the retryWhile predicate failed, so do not redeliver (the failure processor handles it)
                        onPredicateFailure(exchange, "retryWhile", e);
                        redeliverAllowed = false;
                    }
                }
            }
            // if we are exhausted or redelivery is not allowed, then deliver to failure processor (eg such as DLC)
            if (!redeliverAllowed || exhausted) {
                // a VirtualMachineError that an onException names goes to its outputs only, never to the dead letter
                // channel (CAMEL-27515)
                Processor target = failureProcessor != null ? failureProcessor : fatal != null ? null : deadLetter;
                // we should always invoke the deliverToFailureProcessor as it prepares, logs and does a fair
                // bit of work for exhausted exchanges (its only the target processor which may be null if handled by a savepoint)
                boolean isDeadLetterChannel = isDeadLetterChannel() && target == deadLetter;
                deliverToFailureProcessor(target, isDeadLetterChannel, exchange);
                // we are breaking out
            } else if (redeliveryCounter > 0) {
                // calculate the redelivery delay
                redeliveryDelay
                        = determineRedeliveryDelay(exchange, currentRedeliveryPolicy, redeliveryDelay, redeliveryCounter);

                if (redeliveryDelay > 0) {
                    // okay there is a delay so create a scheduled task to have it executed in the future

                    if (currentRedeliveryPolicy.isAsyncDelayedRedelivery() && !exchange.isTransacted()) {
                        runAsynchronousRedelivery();
                    } else {
                        // async delayed redelivery was disabled or we are transacted so we must be synchronous
                        // as the transaction manager requires to execute in the same thread context
                        runSynchronousRedelivery();
                    }
                } else {
                    // execute the task immediately
                    reactiveExecutor.schedule(this::redeliver);
                }
            } else {
                // Simple delivery
                deliver();
            }
        }

        /**
         * The first delivery. When the processor throws before it calls the callback, such as an AsyncProcessor that
         * throws from process(exchange, callback) instead of setting the exception on the exchange, the error handler
         * takes over that failure as when the processor sets it on the exchange (redelivery, the dead letter channel
         * and onException apply), as a redelivery that throws does.
         */
        private void deliver() {
            // read while this task still owns it: once the callback is called, the task may be released and reused
            final Exchange delivered = exchange;
            int number = ++deliveries;
            if (number == 0) {
                number = ++deliveries;
            }
            final int delivery = number;
            // an ordered write is enough: the callback reaches another thread only through a hand-off that publishes it
            AWAITED.lazySet(this, delivery);
            try {
                processOutput(delivered, doneSync -> onDelivered(delivery));
            } catch (Throwable e) {
                // a Throwable, not only an Exception: an Error (such as NoClassDefFoundError) thrown before the callback
                // is called would also leave the exchange hanging, as the reactive executor catches only exceptions
                if (awaited != delivery) {
                    // the callback was called before the exception was thrown, and it continued the exchange (this task
                    // may already be released), so only log the exception: the exchange must not be continued again.
                    // This log does not read the exchange id: it is created on first use, and the exchange may be in use
                    // on another thread (or, pooled, by another exchange)
                    logIgnoredAfterCallback(e,
                            "Error executing the first delivery by the processor {} due to {}. The exchange continued, so"
                                               + " this exception is ignored.",
                            outputAsync, e.getMessage(), e);
                    return;
                }
                // take over through the reactive executor, after the work already queued there, so a callback that the
                // processor handed on and that this queued work calls (such as the reply of a route behind a direct
                // producer whose steps each schedule the next one there, as with its default error handler) still
                // comes first and continues the exchange. A callback that only work queued after the takeover calls
                // (such as a route with noErrorHandler()) loses to it
                final String exchangeId = delivered.getExchangeId();
                reactiveExecutor.schedule(() -> takeOverFailedDelivery(delivery, delivered, exchangeId, e));
            }
        }

        private void onDelivered(int delivery) {
            if (!AWAITED.compareAndSet(this, delivery, 0)) {
                // the processor threw before it called the callback, and the error handler took over that failure, or
                // the processor called the callback a second time
                LOG.warn("The callback of the first delivery by the processor {} was called when it was no longer awaited"
                         + " (after the processor had thrown an exception, which the error handler handled instead, or"
                         + " more than once; an AsyncProcessor must not throw from process). This callback is ignored.",
                        outputAsync);
                return;
            }
            continueAfterDelivery();
        }

        private void takeOverFailedDelivery(int delivery, Exchange delivered, String exchangeId, Throwable cause) {
            if (AWAITED.compareAndSet(this, delivery, 0)) {
                // a failure of the processor, so continue as when the processor sets the exception on the exchange and
                // calls the callback: the error handler handles it (redeliver, onException or the dead letter channel)
                delivered.setException(cause);
                continueAfterDelivery();
            } else {
                // the queued callback continued the exchange (which may already be done and released), so this
                // exception is only logged
                logIgnoredAfterCallback(cause,
                        "Error executing the first delivery of exchangeId: {} by the processor {} due to {}. The exchange"
                                               + " continued, so this exception is ignored.",
                        exchangeId, outputAsync, cause.getMessage(), cause);
            }
        }

        private void continueAfterDelivery() {
            // only continue with callback if we are done
            if (isDone(exchange)) {
                AsyncCallback cb = callback;
                taskFactory.release(this);
                reactiveExecutor.schedule(cb);
            } else {
                // error occurred so loop back around and call ourselves
                reactiveExecutor.schedule(this);
            }
        }

        private void runAsynchronousRedelivery() {
            // we are doing a redelivery then a thread pool must be configured (see the doStart method)
            ObjectHelper.notNull(executorService,
                    "Redelivery is enabled but ExecutorService has not been configured.", this);

            // schedule the redelivery task
            if (LOG.isTraceEnabled()) {
                LOG.trace("Scheduling redelivery task to run in {} millis for exchangeId: {}", redeliveryDelay,
                        exchange.getExchangeId());
            }
            if (currentRedeliveryPolicy.isAllowRedeliveryWhileStopping()) {
                executorService.schedule(() -> reactiveExecutor.schedule(this::redeliver), redeliveryDelay,
                        TimeUnit.MILLISECONDS);
            } else {
                // the redelivery is not allowed while stopping, so wake up every second to check whether we are
                // preparing for shutdown, the same as the synchronous redelivery does (see sleep())
                scheduleAsynchronousRedelivery(new StopWatch());
            }
        }

        private void scheduleAsynchronousRedelivery(StopWatch watch) {
            long delay = Math.max(0, Math.min(1000, redeliveryDelay - watch.taken()));
            executorService.schedule(() -> reactiveExecutor.schedule(() -> onAsynchronousRedeliveryWakeUp(watch)), delay,
                    TimeUnit.MILLISECONDS);
        }

        private void onAsynchronousRedeliveryWakeUp(StopWatch watch) {
            if (preparingShutdown) {
                LOG.debug("Rejected redelivery while stopping");
                rejectRedelivery(new RejectedExecutionException("Redelivery not allowed while stopping"));
            } else if (watch.taken() < redeliveryDelay) {
                try {
                    scheduleAsynchronousRedelivery(watch);
                } catch (RejectedExecutionException e) {
                    rejectRedelivery(e);
                }
            } else {
                redeliver();
            }
        }

        private void rejectRedelivery(RejectedExecutionException cause) {
            // the task was rejected
            exchange.setException(cause);
            // mark the exchange as redelivery exhausted so the failure processor / dead letter channel can process the exchange
            exchange.getExchangeExtension().setRedeliveryExhausted(true);
            // jump to start of loop which then detects that we are failed and exhausted
            reactiveExecutor.schedule(this);
        }

        private void runSynchronousRedelivery() {
            try {
                // we are doing synchronous redelivery and use thread sleep, so we keep track using a counter how many are sleeping
                redeliverySleepCounter.incrementAndGet();
                boolean complete = sleep();
                redeliverySleepCounter.decrementAndGet();
                if (!complete) {
                    // the task was rejected
                    exchange.setException(new RejectedExecutionException("Redelivery not allowed while stopping"));
                    // mark the exchange as redelivery exhausted so the failure processor / dead letter channel can process the exchange
                    exchange.getExchangeExtension().setRedeliveryExhausted(true);
                    // jump to start of loop which then detects that we are failed and exhausted
                    reactiveExecutor.schedule(this);
                } else {
                    reactiveExecutor.schedule(this::redeliver);
                }
            } catch (InterruptedException e) {
                redeliverySleepCounter.decrementAndGet();
                // we was interrupted so break out
                exchange.setException(e);
                // mark the exchange to stop continue routing when interrupted
                // as we do not want to continue routing (for example a task has been cancelled)
                exchange.setRouteStop(true);
                reactiveExecutor.schedule(callback);

                Thread.currentThread().interrupt();
            }
        }

        protected boolean isRunAllowed() {
            // if camel context is forcing a shutdown then do not allow running
            if (shutdownStrategy.isForceShutdown()) {
                return false;
            }

            // redelivery policy can control if redelivery is allowed during stopping/shutdown
            // but this only applies during a redelivery (counter must > 0)
            if (redeliveryCounter > 0) {
                if (currentRedeliveryPolicy.allowRedeliveryWhileStopping) {
                    return true;
                } else if (preparingShutdown) {
                    // we are preparing for shutdown, now determine if we can still run
                    return isRunAllowedOnPreparingShutdown();
                }
            }

            // we cannot run if we are stopping/stopped
            return !isStoppingOrStopped();
        }

        protected boolean isRedeliveryAllowed() {
            // redelivery policy can control if redelivery is allowed during stopping/shutdown
            // but this only applies during a redelivery (this method is only invoked when counter > 0)
            boolean stopping = isStoppingOrStopped();
            if (!preparingShutdown && !stopping) {
                // we are not preparing to shutdown and are not stopping so we can redeliver
                return true;
            } else {
                // we are stopping or preparing to shutdown, so see policy
                return currentRedeliveryPolicy.allowRedeliveryWhileStopping;
            }
        }

        protected void redeliver() {
            // the exchange is continued by whichever comes first: the callback given to the processor, or the takeover
            // below when the redelivery throws before that callback is called. So it is continued exactly once
            final AtomicBoolean continued = new AtomicBoolean();
            // read while this redelivery still owns the task
            final Exchange redelivered = exchange;
            final String exchangeId = redelivered.getExchangeId();
            try {
                doRedeliver(continued, exchangeId);
            } catch (Throwable e) {
                // a Throwable, not only an Exception, as in deliver()
                if (continued.get()) {
                    // the callback was called before the exception was thrown, and it continued the exchange (this task
                    // may already be released), so leave the exception to the reactive executor, as before (a precise
                    // rethrow: only unchecked exceptions and errors reach here)
                    throw e;
                }
                // the redelivery threw before the callback was called, such as an AsyncProcessor that throws from
                // process(exchange, callback) instead of setting the exception on the exchange. The reactive executor
                // would drop the exception, and the exchange would never complete. Take over through the reactive
                // executor, after the work already queued there, so a callback that the processor handed on and that is
                // already queued there (such as the reply of a route behind a direct producer, whose steps are queued
                // on the reactive executor) still comes first and continues the exchange, as before
                reactiveExecutor.schedule(() -> takeOverFailedRedelivery(continued, redelivered, exchangeId, e));
            }
        }

        private void takeOverFailedRedelivery(
                AtomicBoolean continued, Exchange redelivered, String exchangeId, Throwable cause) {
            if (continued.compareAndSet(false, true)) {
                // a new failure of the redelivery, so let the error handler handle it (redeliver again or give up), as
                // when the processor sets the exception on the exchange or the onRedelivery processor fails
                redelivered.setException(cause);
                run();
            } else {
                // the queued callback continued the exchange (which may already be done and released), so this
                // exception is only logged, as before
                logIgnoredAfterCallback(cause,
                        "Error executing the redelivery of exchangeId: {} by its processor {} due to {}. The exchange"
                                               + " continued, so this exception is ignored.",
                        exchangeId, outputAsync, cause.getMessage(), cause);
            }
        }

        private void doRedeliver(AtomicBoolean continued, String exchangeId) {
            // prepare for redelivery
            prepareExchangeForRedelivery();

            // letting onRedeliver be executed at first
            deliverToOnRedeliveryProcessor();

            if (exchange.getException() != null) {
                // the on redelivery processor failed, which is a new failure (the exchange must not be redelivered
                // with the exception set), so loop back around to handle the new exception
                reactiveExecutor.schedule(this);
                return;
            }

            if (exchange.isRouteStop()) {
                // the on redelivery can mark that the exchange should stop and therefore not perform a redelivery
                // and if so then we are done so continue callback
                continued.set(true);
                AsyncCallback cb = callback;
                taskFactory.release(this);
                reactiveExecutor.schedule(cb);
                return;
            }

            if (LOG.isTraceEnabled()) {
                LOG.trace("Redelivering exchangeId: {} -> {} for Exchange: {}", exchange.getExchangeId(), outputAsync,
                        exchange);
            }

            // emit event we are doing redelivery
            if (camelContext.getCamelContextExtension().isEventNotificationApplicable()) {
                EventHelper.notifyExchangeRedelivery(exchange.getContext(), exchange, redeliveryCounter);
            }

            // process the exchange (also redelivery)
            processOutput(exchange, doneSync -> {
                if (!continued.compareAndSet(false, true)) {
                    // the processor threw before it called the callback, and the error handler took over that failure
                    LOG.warn("The callback of the redelivery of exchangeId: {} was called after its processor {} had thrown an"
                             + " exception (an AsyncProcessor must not throw from process). This callback is ignored.",
                            exchangeId, outputAsync);
                    return;
                }
                if (LOG.isTraceEnabled()) {
                    LOG.trace("Redelivering exchangeId: {}", exchangeId);
                }

                // only process if the exchange hasn't failed
                // and it has not been handled by the error processor
                if (isDone(exchange)) {
                    if (exchange.getException() == null) {
                        // the redelivered step succeeded, so its redelivery is over (CAMEL-26734)
                        RedeliveryErrorHandler.markRedeliveryOver(exchange);
                    }
                    AsyncCallback cb = callback;
                    taskFactory.release(this);
                    reactiveExecutor.schedule(cb);
                } else {
                    // error occurred so loop back around which we do by invoking the processAsyncErrorHandler
                    reactiveExecutor.schedule(this);
                }
            });
        }

        protected void prepareExchangeForContinue(Exchange exchange, boolean isDeadLetterChannel) {
            Exception caught = exchange.getException();
            if (caught != null) {
                // we continue so clear any exceptions
                exchange.setException(null);
            }
            // clear rollback flags
            exchange.setRollbackOnly(false);
            // reset cached streams so they can be read again
            MessageHelper.resetStreamCache(exchange.getIn());

            // its continued then remove traces of redelivery attempted and caught exception
            exchange.getIn().removeHeader(Exchange.REDELIVERED);
            exchange.getIn().removeHeader(Exchange.REDELIVERY_COUNTER);
            exchange.getIn().removeHeader(Exchange.REDELIVERY_MAX_COUNTER);
            exchange.removeProperty(REDELIVERY_OVER);
            // also reset the exchange counter; a continued exchange is not redelivered
            exchange.getExchangeExtension().setRedeliveryCounter(-1);
            exchange.getExchangeExtension().setRedeliveryMaxCounter(-1);
            exchange.getExchangeExtension().setFailureHandled(false);
            // keep the Exchange.EXCEPTION_CAUGHT as property so end user knows the caused exception
            // and mark it as handled (continued), so it is not regarded as a previous exception of a later failure
            Exception handled = exchange.getProperty(ExchangePropertyKey.EXCEPTION_CAUGHT, Exception.class);
            if (handled != null) {
                exchange.setProperty(CONTINUED_EXCEPTION, handled);
            }

            // create log message
            String msg = "Failed delivery for " + ExchangeHelper.logIds(exchange) + failureOrigin(exchange);
            msg = msg + ". Exhausted after delivery attempt: " + redeliveryCounter + " caught: " + caught;
            msg = msg + ". Handled and continue routing.";

            // log that we failed but want to continue
            logFailedDelivery(false, false, false, true, isDeadLetterChannel, exchange, msg, null);
        }

        protected void prepareExchangeForRedelivery() {
            if (!redeliveryEnabled) {
                throw new IllegalStateException(
                        "Redelivery is not enabled on " + RedeliveryErrorHandler.this
                                                + ". Make sure you have configured the error handler properly.");
            }
            // there must be a defensive copy of the exchange
            ObjectHelper.notNull(this.original, "Defensive copy of IN message is null", RedeliveryErrorHandler.this);

            // okay we will give it another go so clear the exception so we can try again
            exchange.setException(null);

            // clear rollback flags
            exchange.setRollbackOnly(false);

            // we are redelivering so copy from original back to exchange
            exchange.getIn().copyFrom(this.original);
            exchange.setOut(null);
            // reset cached streams so they can be read again
            MessageHelper.resetStreamCache(exchange.getIn());

            // restore redelivery headers from internal state (not from the exchange headers,
            // which user routes may have removed via removeHeaders("*"))
            if (redeliveryCounter > 0) {
                exchange.getIn().setHeader(Exchange.REDELIVERY_COUNTER, redeliveryCounter);
                exchange.getIn().setHeader(Exchange.REDELIVERED, Boolean.TRUE);
                exchange.getExchangeExtension().setRedeliveryCounter(redeliveryCounter);
                if (currentRedeliveryPolicy.getMaximumRedeliveries() > 0) {
                    exchange.getIn().setHeader(Exchange.REDELIVERY_MAX_COUNTER,
                            currentRedeliveryPolicy.getMaximumRedeliveries());
                    exchange.getExchangeExtension().setRedeliveryMaxCounter(
                            currentRedeliveryPolicy.getMaximumRedeliveries());
                }
            }
        }

        protected void handleException() {
            Exception e = exchange.getException();
            // e is never null

            Throwable previous = exchange.getProperty(ExchangePropertyKey.EXCEPTION_CAUGHT, Throwable.class);
            if (previous != null && previous == exchange.getProperty(CONTINUED_EXCEPTION)) {
                // the previous exception was handled (continued) so this is a new failure
                previous = null;
            }
            if (previous != null && previous != e && !ThrowExceptionProcessor.isSharedException(e)) {
                // a 2nd exception was thrown while handling a previous exception
                // so we need to add the previous as suppressed by the new exception
                // (but not to an exception that a throwException step shares with all the messages)
                // see also FatalFallbackErrorHandler
                Throwable[] suppressed = e.getSuppressed();
                boolean found = false;
                for (Throwable t : suppressed) {
                    if (t == previous) {
                        found = true;
                        break;
                    }
                }
                if (!found) {
                    // okay before adding suppression then we must be sure its not referring to same method
                    // which otherwise can lead to add the same exception over and over again
                    final boolean same = isSame(e, previous);
                    if (!same) {
                        e.addSuppressed(previous);
                    }
                }
            }

            // store the original caused exception in a property, so we can restore it later
            exchange.setProperty(ExchangePropertyKey.EXCEPTION_CAUGHT, e);

            // the exception may differ from the one caught on a previous attempt, so start over from the
            // error handler defaults and do not keep what a previous exception policy set (CAMEL-24981)
            useErrorHandlerDefaults();

            // classify the failure once, before the onExceptionOccurred processor can replace the exception
            // (CAMEL-27515)
            fatal = ObjectHelper.getVirtualMachineError(e);
            // find the error handler to use (if any)
            ExceptionPolicy exceptionPolicy = getExceptionPolicy(exchange, e);
            fatalCaught = fatal != null && exceptionPolicy != null;
            if (exceptionPolicy != null) {
                // a VirtualMachineError is only redelivered when the onException that names it says so, not by the
                // redelivery of the error handler (CAMEL-27515)
                RedeliveryPolicy parent = currentRedeliveryPolicy;
                if (fatal != null) {
                    parent = parent.copy();
                    parent.setMaximumRedeliveries(0);
                }
                currentRedeliveryPolicy = exceptionPolicy.createRedeliveryPolicy(exchange.getContext(), parent);
                handledPredicate = exceptionPolicy.getHandledPolicy();
                continuedPredicate = exceptionPolicy.getContinuedPolicy();
                retryWhilePredicate = exceptionPolicy.getRetryWhilePolicy();
                useOriginalInMessage = exceptionPolicy.isUseOriginalInMessage();
                useOriginalInBody = exceptionPolicy.isUseOriginalInBody();

                // route specific failure handler?
                Processor processor = null;
                Route rc = ExchangeHelper.getRoute(exchange);
                if (rc != null) {
                    processor = rc.getOnException(exceptionPolicy.getId());
                } else {
                    // note this should really not happen, but we have this code as a fail safe
                    // to be backwards compatible with the old behavior
                    LOG.warn(
                            "Cannot determine current route from Exchange with id: {}, will fallback and use first error handler.",
                            exchange.getExchangeId());
                }
                if (processor != null) {
                    failureProcessor = processor;
                }

                // route specific on redelivery?
                processor = exceptionPolicy.getOnRedelivery();
                if (processor != null) {
                    onRedeliveryProcessor = processor;
                }
                // route specific on exception occurred?
                processor = exceptionPolicy.getOnExceptionOccurred();
                if (processor != null) {
                    onExceptionProcessor = processor;
                }
            }

            // store the route, node and location where the exception happened, before any failure processor
            // (onException, dead letter channel, ...) runs and adds its own entries to the message history,
            // and before the message below is built so that it can say where the failure is (CAMEL-24974)
            ExchangeHelper.captureFailureOrigin(exchange, failedBeforeNode);

            // only log if not failure handled or not an exhausted unit of work
            if (!ExchangeHelper.isFailureHandled(exchange) && !ExchangeHelper.isUnitOfWorkExhausted(exchange)) {
                String msg = "Failed delivery for " + ExchangeHelper.logIds(exchange) + failureOrigin(exchange)
                             + ". On delivery attempt: " + redeliveryCounter + " caught: " + e;
                logFailedDelivery(true, false, false, false, isDeadLetterChannel(), exchange, msg, e);
            }

            redeliveryCounter = incrementRedeliveryCounter(exchange);
        }

        /**
         * Gives an optional configured OnExceptionOccurred processor a chance to process just after an exception was
         * thrown while processing the Exchange. This allows to execute the processor at the same time the exception was
         * thrown.
         */
        protected void onExceptionOccurred() {
            if (onExceptionProcessor == null) {
                return;
            }

            // run this synchronously as its just a Processor
            try {
                if (LOG.isTraceEnabled()) {
                    LOG.trace("OnExceptionOccurred processor {} is processing Exchange: {} due exception occurred",
                            onExceptionProcessor, exchange);
                }
                onExceptionProcessor.process(exchange);
            } catch (VirtualMachineError e) {
                // not ignored, unlike an exception: the exchange fails with it (CAMEL-27515)
                exchange.setException(e);
            } catch (Exception e) {
                // we dont not want new exception to override existing, so log it as a WARN
                LOG.warn("Error during processing OnExceptionOccurred. This exception is ignored.", e);
            }
            LOG.trace("OnExceptionOccurred processor done");
        }

        /**
         * Gives an optional configured redelivery processor a chance to process before the Exchange will be
         * redelivered. This can be used to alter the Exchange.
         */
        protected void deliverToOnRedeliveryProcessor() {
            if (onRedeliveryProcessor == null) {
                return;
            }

            if (LOG.isTraceEnabled()) {
                LOG.trace("Redelivery processor {} is processing Exchange: {} before its redelivered",
                        onRedeliveryProcessor, exchange);
            }

            // run this synchronously as its just a Processor
            try {
                onRedeliveryProcessor.process(exchange);
            } catch (Exception e) {
                exchange.setException(e);
            }
            LOG.trace("Redelivery processor done");
        }

        /**
         * All redelivery attempts failed so move the exchange to the dead letter queue
         */
        protected void deliverToFailureProcessor(
                final Processor processor, final boolean isDeadLetterChannel, final Exchange exchange) {

            // we did not success with the redelivery so now we let the failure processor handle it
            // clear exception as we let the failure processor handle it
            Exception caught = exchange.getException();
            if (caught != null) {
                exchange.setException(null);
            }

            final boolean shouldHandle = shouldHandle(exchange);
            final boolean shouldContinue = shouldContinue(exchange);
            // regard both handled or continued as being handled
            boolean handled = false;

            // always handle if dead letter channel
            boolean handleOrContinue = isDeadLetterChannel || shouldHandle || shouldContinue;
            if (handleOrContinue) {
                // its handled then remove traces of redelivery attempted
                exchange.getIn().removeHeader(Exchange.REDELIVERED);
                exchange.getIn().removeHeader(Exchange.REDELIVERY_COUNTER);
                exchange.getIn().removeHeader(Exchange.REDELIVERY_MAX_COUNTER);
                exchange.removeProperty(REDELIVERY_OVER);
                exchange.getExchangeExtension().setRedeliveryExhausted(false);
                exchange.getExchangeExtension().setRedeliveryCounter(-1);
                exchange.getExchangeExtension().setRedeliveryMaxCounter(-1);

                // and remove traces of rollback only and uow exhausted markers
                exchange.setRollbackOnly(false);
                exchange.removeProperty(ExchangePropertyKey.UNIT_OF_WORK_EXHAUSTED);

                handled = true;
            } else {
                // must decrement the redelivery counter as we didn't process the redelivery but is
                // handling by the failure handler. So we must -1 to not let the counter be out-of-sync
                decrementRedeliveryCounter();
            }

            // we should allow using the failure processor if we should not continue
            // or in case of continue then the failure processor is NOT a dead letter channel
            // because you can continue and still let the failure processor do some routing
            // before continue in the main route.
            boolean allowFailureProcessor = !shouldContinue || !isDeadLetterChannel;
            final boolean fHandled = handled;

            if (allowFailureProcessor && processor != null) {

                // prepare original IN message/body if it should be moved instead of current message/body
                if (useOriginalInMessage || useOriginalInBody) {
                    Message original = ExchangeHelper.getOriginalInMessage(exchange);
                    if (useOriginalInMessage) {
                        LOG.trace("Using the original IN message instead of current");
                        // the exchange remembers the current breadcrumb, which the original message may not have
                        ExchangeHelper.rememberBreadcrumbId(exchange);
                        exchange.setIn(original != null ? original.copy() : null);
                    } else {
                        LOG.trace("Using the original IN message body instead of current");
                        exchange.getIn().setBody(original.getBody());
                    }
                    if (exchange.hasOut()) {
                        LOG.trace("Removing the out message to avoid some uncertain behavior");
                        exchange.setOut(null);
                    }
                }

                // reset cached streams so they can be read again
                MessageHelper.resetStreamCache(exchange.getIn());

                // store the last to endpoint as the failure endpoint
                exchange.setProperty(ExchangePropertyKey.FAILURE_ENDPOINT,
                        exchange.getProperty(ExchangePropertyKey.TO_ENDPOINT));
                // and store the route id, so we know in which route we failed
                Route rc = ExchangeHelper.getRoute(exchange);
                if (rc != null) {
                    exchange.setProperty(ExchangePropertyKey.FAILURE_ROUTE_ID, rc.getRouteId());
                }

                // invoke custom on prepare
                if (onPrepareProcessor != null) {
                    Exception prepareException;
                    try {
                        LOG.trace("OnPrepare processor {} is processing Exchange: {}", onPrepareProcessor, exchange);
                        onPrepareProcessor.process(exchange);
                        // the processor may be wrapped and set the exception on the exchange instead of throwing
                        prepareException = exchange.getException();
                    } catch (Exception e) {
                        prepareException = e;
                    }
                    if (prepareException != null) {
                        // a new exception was thrown during prepare, then the exchange is not delivered to the
                        // failure processor
                        handleOnPrepareFailure(exchange, prepareException, processor, isDeadLetterChannel);
                        AsyncCallback cb = callback;
                        taskFactory.release(this);
                        reactiveExecutor.schedule(cb);
                        return;
                    }
                }

                LOG.trace("Failure processor {} is processing Exchange: {}", processor, exchange);

                // fire event as we had a failure processor to handle it, which there is a event for
                final boolean deadLetterChannel = processor == deadLetter;

                if (camelContext.getCamelContextExtension().isEventNotificationApplicable()) {
                    EventHelper.notifyExchangeFailureHandling(exchange.getContext(), exchange, processor, deadLetterChannel,
                            deadLetterUri);
                }

                // the failure processor could also be asynchronous
                AsyncProcessor afp = AsyncProcessorConverterHelper.convert(processor);
                afp.process(exchange, sync -> {
                    LOG.trace("Failure processor done: {} processing Exchange: {}", processor, exchange);
                    try {
                        prepareExchangeAfterFailure(exchange, isDeadLetterChannel, shouldHandle, shouldContinue);
                        // fire event as we had a failure processor to handle it, which there is a event for
                        if (camelContext.getCamelContextExtension().isEventNotificationApplicable()) {
                            EventHelper.notifyExchangeFailureHandled(exchange.getContext(), exchange, processor,
                                    deadLetterChannel, deadLetterUri);
                        }
                    } finally {
                        // if the fault was handled asynchronously, this should be reflected in the callback as well
                        reactiveExecutor.schedule(callback);

                        // create log message
                        String msg = "Failed delivery for " + ExchangeHelper.logIds(exchange) + failureOrigin(exchange);
                        msg = msg + ". Exhausted after delivery attempt: " + redeliveryCounter + " caught: " + caught;
                        if (isDeadLetterChannel && deadLetterUri != null) {
                            msg = msg + ". Handled by DeadLetterChannel: [" + URISupport.sanitizeUri(deadLetterUri) + "]";
                        } else {
                            msg = msg + ". Processed by failure processor: " + processor;
                        }

                        // log that we failed delivery as we are exhausted
                        logFailedDelivery(false, false, fHandled, false, isDeadLetterChannel, exchange, msg, null);

                        // we are done so we can release the task
                        taskFactory.release(this);
                    }
                });
            } else {
                try {
                    // store the last to endpoint as the failure endpoint
                    exchange.setProperty(ExchangePropertyKey.FAILURE_ENDPOINT,
                            exchange.getProperty(ExchangePropertyKey.TO_ENDPOINT));
                    // and store the route id, so we know in which route we failed
                    Route rc = ExchangeHelper.getRoute(exchange);
                    if (rc != null) {
                        exchange.setProperty(ExchangePropertyKey.FAILURE_ROUTE_ID, rc.getRouteId());
                    }

                    // invoke custom on prepare
                    if (onPrepareProcessor != null) {
                        try {
                            LOG.trace("OnPrepare processor {} is processing Exchange: {}", onPrepareProcessor, exchange);
                            onPrepareProcessor.process(exchange);
                        } catch (Exception e) {
                            // a new exception was thrown during prepare
                            exchange.setException(e);
                        }
                    }
                    // no processor but we need to prepare after failure as well
                    prepareExchangeAfterFailure(exchange, isDeadLetterChannel, shouldHandle, shouldContinue);
                } finally {
                    // callback we are done
                    reactiveExecutor.schedule(callback);

                    // create log message
                    String msg = "Failed delivery for " + ExchangeHelper.logIds(exchange) + failureOrigin(exchange);
                    msg = msg + ". Exhausted after delivery attempt: " + redeliveryCounter + " caught: " + caught;
                    if (processor != null) {
                        if (deadLetterUri != null) {
                            msg = msg + ". Handled by DeadLetterChannel: [" + URISupport.sanitizeUri(deadLetterUri) + "]";
                        } else {
                            msg = msg + ". Processed by failure processor: " + processor;
                        }
                    }

                    // log that we failed delivery as we are exhausted
                    logFailedDelivery(false, false, fHandled, false, isDeadLetterChannel, exchange, msg, null);

                    // we are done so we can release the task
                    taskFactory.release(this);
                }
            }
        }

        protected void prepareExchangeAfterFailure(
                final Exchange exchange, final boolean isDeadLetterChannel,
                final boolean shouldHandle, final boolean shouldContinue) {

            Exception newException = exchange.getException();

            // we could not process the exchange so we let the failure processor handled it
            ExchangeHelper.setFailureHandled(exchange);

            if (ObjectHelper.getVirtualMachineError(newException) != null) {
                // a VirtualMachineError of the failure processor (such as the dead letter endpoint) is not handled,
                // whatever the handled policy of the original failure: the exchange fails with it (CAMEL-27515)
                exchange.getExchangeExtension().setErrorHandlerHandled(false);
                exchange.setException(newException);
                return;
            }

            // honor if already set a handling
            boolean alreadySet = exchange.getExchangeExtension().isErrorHandlerHandledSet();
            if (alreadySet) {
                boolean handled = exchange.getExchangeExtension().isErrorHandlerHandled();
                LOG.trace("This exchange has already been marked for handling: {}", handled);
                if (!handled) {
                    // exception not handled, put exception back in the exchange
                    exchange.setException(exchange.getProperty(ExchangePropertyKey.EXCEPTION_CAUGHT, Exception.class));
                    // and put failure endpoint back as well
                    exchange.setProperty(ExchangePropertyKey.FAILURE_ENDPOINT,
                            exchange.getProperty(ExchangePropertyKey.TO_ENDPOINT));
                }
                return;
            }

            // dead letter channel is special
            if (shouldContinue) {
                LOG.trace("This exchange is continued: {}", exchange);
                // okay we want to continue then prepare the exchange for that as well
                prepareExchangeForContinue(exchange, isDeadLetterChannel);
            } else if (shouldHandle) {
                LOG.trace("This exchange is handled so its marked as not failed: {}", exchange);
                exchange.getExchangeExtension().setErrorHandlerHandled(true);
            } else {
                // okay the redelivery policy are not explicit set to true, so we should allow to check for some
                // special situations when using dead letter channel
                if (isDeadLetterChannel) {

                    // DLC is always handling the first thrown exception,
                    // but if its a new exception then use the configured option
                    // but not a VirtualMachineError of the dead letter route: Camel does not recover from it (CAMEL-27515)
                    boolean handled = newException == null
                            || deadLetterHandleNewException && ObjectHelper.getVirtualMachineError(newException) == null;

                    // when using DLC then log new exception whether its being handled or not, as otherwise it may appear as
                    // the DLC swallow new exceptions by default (which is by design to ensure the DLC always complete,
                    // to avoid causing endless poison messages that fails forever)
                    if (newException != null && currentRedeliveryPolicy.isLogNewException()) {
                        String uri = URISupport.sanitizeUri(deadLetterUri);
                        String msg = "New exception occurred during processing by the DeadLetterChannel[" + uri + "] due "
                                     + newException.getMessage();
                        if (handled) {
                            msg += ". The new exception is being handled as deadLetterHandleNewException=true.";
                        } else {
                            msg += ". The new exception is not handled as deadLetterHandleNewException=false.";
                        }
                        logFailedDelivery(false, true, handled, false, true, exchange, msg, newException);
                    }

                    if (handled) {
                        LOG.trace("This exchange is handled so its marked as not failed: {}", exchange);
                        exchange.getExchangeExtension().setErrorHandlerHandled(true);
                        return;
                    }
                }

                // not handled by default
                prepareExchangeAfterFailureNotHandled(exchange);
            }
        }

        private void prepareExchangeAfterFailureNotHandled(Exchange exchange) {
            LOG.trace("This exchange is not handled or continued so its marked as failed: {}", exchange);
            // exception not handled, put exception back in the exchange
            exchange.getExchangeExtension().setErrorHandlerHandled(false);
            exchange.setException(exchange.getProperty(ExchangePropertyKey.EXCEPTION_CAUGHT, Exception.class));
            // and put failure endpoint back as well
            exchange.setProperty(ExchangePropertyKey.FAILURE_ENDPOINT, exchange.getProperty(ExchangePropertyKey.TO_ENDPOINT));
            // and store the route id so we know in which route we failed
            String routeId = ExchangeHelper.getAtRouteId(exchange);
            if (routeId != null) {
                exchange.setProperty(ExchangePropertyKey.FAILURE_ROUTE_ID, routeId);
            }
        }

        private void logFailedDelivery(
                boolean shouldRedeliver, boolean newException, boolean handled, boolean continued, boolean isDeadLetterChannel,
                Exchange exchange, String message, Throwable e) {
            if (logger == null) {
                return;
            }

            if (!exchange.isRollbackOnly() && !exchange.isRollbackOnlyLast()) {
                if (newException && !currentRedeliveryPolicy.isLogNewException()) {
                    // do not log new exception
                    return;
                }

                // if we should not rollback, then check whether logging is enabled

                if (!newException && handled && !currentRedeliveryPolicy.isLogHandled()) {
                    // do not log handled
                    return;
                }

                if (!newException && continued && !currentRedeliveryPolicy.isLogContinued()) {
                    // do not log handled
                    return;
                }

                if (!newException && shouldRedeliver && !currentRedeliveryPolicy.isLogRetryAttempted()) {
                    // do not log retry attempts
                    return;
                }

                if (!newException && shouldRedeliver) {
                    if (currentRedeliveryPolicy.isLogRetryAttempted()) {
                        if (currentRedeliveryPolicy.getRetryAttemptedLogInterval() > 1
                                && redeliveryCounter % currentRedeliveryPolicy.getRetryAttemptedLogInterval() != 0) {
                            // do not log retry attempt because it is excluded by the retryAttemptedLogInterval
                            return;
                        }
                    } else {
                        // do not log retry attempts
                        return;
                    }
                }

                if (!newException && !shouldRedeliver && !currentRedeliveryPolicy.isLogExhausted()) {
                    // do not log exhausted
                    return;
                }
            }

            LoggingLevel newLogLevel;
            boolean logStackTrace;
            if (exchange.isRollbackOnly() || exchange.isRollbackOnlyLast()) {
                newLogLevel = currentRedeliveryPolicy.getRetriesExhaustedLogLevel();
                logStackTrace = currentRedeliveryPolicy.isLogStackTrace();
            } else if (shouldRedeliver) {
                newLogLevel = currentRedeliveryPolicy.getRetryAttemptedLogLevel();
                logStackTrace = currentRedeliveryPolicy.isLogRetryStackTrace();
            } else {
                newLogLevel = currentRedeliveryPolicy.getRetriesExhaustedLogLevel();
                logStackTrace = currentRedeliveryPolicy.isLogStackTrace();
            }
            if (e == null) {
                e = exchange.getProperty(ExchangePropertyKey.EXCEPTION_CAUGHT, Exception.class);
            }

            if (!newException && logCutOffByRouteStop(exchange, e, newLogLevel)) {
                return;
            }

            if (newException) {
                // log at most WARN level
                if (newLogLevel == LoggingLevel.ERROR) {
                    newLogLevel = LoggingLevel.WARN;
                }
                String msg = message;
                if (msg == null) {
                    msg = "New exception " + ExchangeHelper.logIds(exchange) + failureOrigin(exchange);
                    // special for logging the new exception
                    if (e != null) {
                        msg = msg + " due: " + e.getMessage();
                    }
                }

                if (e != null && logStackTrace) {
                    logger.log(msg, e, newLogLevel);
                } else {
                    logger.log(msg, newLogLevel);
                }
            } else if (exchange.isRollbackOnly() || exchange.isRollbackOnlyLast()) {
                String msg = "Rollback " + ExchangeHelper.logIds(exchange) + failureOrigin(exchange);
                Throwable cause = exchange.getException() != null
                        ? exchange.getException() : exchange.getProperty(ExchangePropertyKey.EXCEPTION_CAUGHT, Throwable.class);
                if (cause != null) {
                    msg = msg + " due: " + cause.getMessage();
                }

                // should we include message history
                if (!shouldRedeliver && currentRedeliveryPolicy.isLogExhaustedMessageHistory()) {
                    // only use the exchange formatter if we should log exhausted message body (and if using a custom formatter then always use it)
                    ExchangeFormatter formatter = customExchangeFormatter
                            ? exchangeFormatter
                            : (currentRedeliveryPolicy.isLogExhaustedMessageBody() || camelContext.isLogExhaustedMessageBody()
                                    ? exchangeFormatter : null);
                    String routeStackTrace = MessageHelper.dumpMessageHistoryStacktrace(exchange, formatter, false);
                    msg = msg + "\n" + routeStackTrace;
                }

                if (newLogLevel == LoggingLevel.ERROR) {
                    // log intended rollback on maximum WARN level (not ERROR)
                    logger.log(msg, LoggingLevel.WARN);
                } else {
                    // otherwise use the desired logging level
                    logger.log(msg, newLogLevel);
                }
            } else {
                String msg = message;
                // should we include message history
                if (!shouldRedeliver && currentRedeliveryPolicy.isLogExhaustedMessageHistory()) {
                    // only use the exchange formatter if we should log exhausted message body (and if using a custom formatter then always use it)
                    ExchangeFormatter formatter = customExchangeFormatter
                            ? exchangeFormatter
                            : (currentRedeliveryPolicy.isLogExhaustedMessageBody() || camelContext.isLogExhaustedMessageBody()
                                    ? exchangeFormatter : null);
                    String routeStackTrace
                            = MessageHelper.dumpMessageHistoryStacktrace(exchange, formatter, e != null && logStackTrace);
                    msg = msg + "\n" + routeStackTrace;
                }

                if (e != null && logStackTrace) {
                    logger.log(msg, e, newLogLevel);
                } else {
                    logger.log(msg, newLogLevel);
                }
            }
        }

        /**
         * Determines whether or not to continue if we are exhausted.
         *
         * @param  exchange the current exchange
         * @return          <code>true</code> to continue, or <code>false</code> to exhaust.
         */
        private boolean shouldContinue(Exchange exchange) {
            if (continuedPredicate != null) {
                return matchesPredicate(continuedPredicate, exchange, "continued");
            }
            // do not continue by default
            return false;
        }

        /**
         * Determines whether or not to handle if we are exhausted.
         *
         * @param  exchange the current exchange
         * @return          <code>true</code> to handle, or <code>false</code> to exhaust.
         */
        private boolean shouldHandle(Exchange exchange) {
            if (handledPredicate != null) {
                return matchesPredicate(handledPredicate, exchange, "handled");
            }
            // do not handle by default
            return false;
        }

        /**
         * Increments the redelivery counter and adds the redelivered flag if the message has been redelivered
         */
        private int incrementRedeliveryCounter(Exchange exchange) {
            Message in = exchange.getIn();
            // use the internal field as the authoritative counter, not the header,
            // because user routes may remove headers (e.g. removeHeaders("*"))
            // however, if the header carries a higher value from a nested error handler
            // (e.g. per-endpoint redelivery in routing slip), respect that accumulated count
            // (but not one of a redelivery that is over, see markRedeliveryOver)
            Integer counter = liveRedeliveryCounter(exchange);
            int base = counter != null ? Math.max(redeliveryCounter, counter) : redeliveryCounter;
            int next = base + 1;
            // the header counts this redelivery now, so it is no longer of one that is over
            exchange.removeProperty(REDELIVERY_OVER);
            in.setHeader(Exchange.REDELIVERY_COUNTER, next);
            in.setHeader(Exchange.REDELIVERED, Boolean.TRUE);
            exchange.getExchangeExtension().setRedeliveryCounter(next);
            // if maximum redeliveries is used, then provide that information as well
            if (currentRedeliveryPolicy.getMaximumRedeliveries() > 0) {
                in.setHeader(Exchange.REDELIVERY_MAX_COUNTER, currentRedeliveryPolicy.getMaximumRedeliveries());
                exchange.getExchangeExtension().setRedeliveryMaxCounter(currentRedeliveryPolicy.getMaximumRedeliveries());
            }
            return next;
        }

        /**
         * The redelivery counter header, unless it is of a redelivery that is over (see markRedeliveryOver).
         */
        private Integer liveRedeliveryCounter(Exchange exchange) {
            Integer counter = exchange.getIn().getHeader(Exchange.REDELIVERY_COUNTER, Integer.class);
            if (counter != null && counter.equals(exchange.getProperty(REDELIVERY_OVER))) {
                return null;
            }
            return counter;
        }

        /**
         * Decrements the redelivery counter when the failure handler takes over without processing the redelivery.
         */
        private void decrementRedeliveryCounter() {
            Message in = exchange.getIn();
            // use the same Math.max(header, field) pattern as incrementRedeliveryCounter:
            // a nested error handler may have bumped the counter in the header beyond our field
            Integer counter = liveRedeliveryCounter(exchange);
            int base = counter != null ? Math.max(redeliveryCounter, counter) : redeliveryCounter;
            int prev = Math.max(base - 1, 0);
            in.setHeader(Exchange.REDELIVERY_COUNTER, prev);
            in.setHeader(Exchange.REDELIVERED, prev > 0 ? Boolean.TRUE : Boolean.FALSE);
            // and the counter of the exchange, which ExchangeHelper.isRedelivered reads first (CAMEL-26729)
            exchange.getExchangeExtension().setRedeliveryCounter(prev);
        }

        /**
         * Method for sleeping during redelivery attempts.
         * <p>
         * This task is for the synchronous blocking. If using async delayed then a scheduled thread pool is used for
         * sleeping and trigger redeliveries.
         */
        @SuppressWarnings("BusyWait")
        public boolean sleep() throws InterruptedException {
            // for small delays then just sleep
            if (redeliveryDelay < 1000) {
                currentRedeliveryPolicy.sleep(redeliveryDelay);
                return true;
            }

            StopWatch watch = new StopWatch();

            LOG.debug("Sleeping for: {} millis until attempting redelivery", redeliveryDelay);
            while (watch.taken() < redeliveryDelay) {
                // sleep using 1 sec interval

                long delta = redeliveryDelay - watch.taken();
                long max = Math.min(1000, delta);
                if (max > 0) {
                    LOG.trace("Sleeping for: {} millis until waking up for re-check", max);
                    TimeSource.sleep(max);
                }

                // are we preparing for shutdown then only do redelivery if allowed
                if (preparingShutdown && !currentRedeliveryPolicy.isAllowRedeliveryWhileStopping()) {
                    LOG.debug("Rejected redelivery while stopping");
                    return false;
                }
            }

            return true;
        }
    }

    private static boolean isSame(Exception e, Throwable previous) {
        StackTraceElement[] ste1 = e.getStackTrace();
        StackTraceElement[] ste2 = previous.getStackTrace();
        boolean same = false;
        if (ste1 != null && ste2 != null && ste1.length > 0 && ste2.length > 0) {
            same = ste1[0].getClassName().equals(ste2[0].getClassName())
                    && ste1[0].getLineNumber() == ste2[0].getLineNumber();
        }
        return same;
    }

    @Override
    public boolean determineIfRedeliveryIsEnabled() throws Exception {
        // determine if redeliver is enabled either on error handler
        if (getRedeliveryPolicy().getMaximumRedeliveries() != 0) {
            // must check for != 0 as (-1 means redeliver forever)
            return true;
        }
        if (retryWhilePolicy != null) {
            return true;
        }

        // or on the exception policies
        if (exceptionPolicies != null && !exceptionPolicies.isEmpty()) {
            // walk them to see if any of them have a maximum redeliveries > 0 or retry until set
            for (ExceptionPolicy def : exceptionPolicies.values()) {
                if (def.determineIfRedeliveryIsEnabled(camelContext)) {
                    return true;
                }
            }
        }

        return false;
    }

    @Override
    protected void doStart() throws Exception {
        // determine if redeliver is enabled or not
        redeliveryEnabled = determineIfRedeliveryIsEnabled();
        if (LOG.isTraceEnabled()) {
            LOG.trace("Redelivery enabled: {} on error handler: {}", redeliveryEnabled, this);
        }

        // we only need thread pool if redelivery is enabled
        if (redeliveryEnabled) {
            if (executorService == null) {
                // use default shared executor service
                executorService = PluginHelper.getErrorHandlerExecutorService(camelContext);
            }
            if (LOG.isDebugEnabled()) {
                LOG.debug("Using ExecutorService: {} for redeliveries on error handler: {}", executorService, this);
            }
        }

        // reset flag when starting
        preparingShutdown = false;
        redeliverySleepCounter.set(0);

        // calculate if we can use simple task or not
        // if we need redelivery and other things then we cannot)
        // however if we dont then its less memory overhead (and a bit less cpu) of using the simple task
        simpleTask = deadLetter == null && !redeliveryEnabled && (exceptionPolicies == null || exceptionPolicies.isEmpty())
                && onPrepareProcessor == null;
        onCompletion = findOnCompletion(output);

        boolean pooled = camelContext.getCamelContextExtension().getExchangeFactory().isPooled();
        if (pooled) {
            // the error handler of a route, for an exchange that failed before the first step, has no output
            String id = output instanceof IdAware idAware ? idAware.getId() : String.valueOf(output);
            taskFactory = new PooledTaskFactory(id) {
                @Override
                public PooledExchangeTask create(Exchange exchange, AsyncCallback callback) {
                    return simpleTask ? new SimpleTask() : new RedeliveryTask();
                }
            };
            int capacity = camelContext.getCamelContextExtension().getExchangeFactory().getCapacity();
            taskFactory.setCapacity(capacity);
        } else {
            taskFactory = new PrototypeTaskFactory() {
                @Override
                public PooledExchangeTask create(Exchange exchange, AsyncCallback callback) {
                    return simpleTask ? new SimpleTask() : new RedeliveryTask();
                }
            };
        }
        LOG.trace("Using TaskFactory: {}", taskFactory);

        ServiceHelper.startService(taskFactory, output, outputAsync, deadLetter);
    }

    /**
     * The onCompletion that the output is, also when it is wrapped (such as by an interceptor), or null.
     */
    private static OnCompletionProcessor findOnCompletion(Processor output) {
        Processor target = output;
        while (target != null && !(target instanceof OnCompletionProcessor)) {
            if (target instanceof WrapAwareProcessor wrap) {
                target = wrap.getWrapped();
            } else if (target instanceof DelegateAsyncProcessor delegate) {
                target = delegate.getProcessor();
            } else {
                target = null;
            }
        }
        return (OnCompletionProcessor) target;
    }

    @Override
    protected void doResume() throws Exception {
        super.doResume();
        // reset flag when resuming
        preparingShutdown = false;
    }

    @Override
    protected void doShutdown() throws Exception {
        ServiceHelper.stopAndShutdownServices(deadLetter, output, outputAsync, taskFactory);
    }

    /**
     * Fails the exchange with a {@link VirtualMachineError} that no onException of the route names (CAMEL-27515). Camel
     * does not recover from it on its own: there is no redelivery and no dead letter channel, and the caller gets the
     * failure. It is logged once at ERROR, also when the exchange goes through the error handlers of several routes.
     */
    protected void handleFatalFailure(Exchange exchange, Throwable fatal) {
        boolean logged = ExchangeHelper.isFailureHandled(exchange);
        // the exception recorded before the onExceptionOccurred processor, which may have replaced it
        Exception caught = exchange.getProperty(ExchangePropertyKey.EXCEPTION_CAUGHT, Exception.class);
        if (caught == null || ObjectHelper.getVirtualMachineError(caught) != fatal) {
            // such as a VirtualMachineError of the onExceptionOccurred processor itself
            caught = exchange.getException();
        }
        if (ObjectHelper.getVirtualMachineError(caught) != fatal) {
            // the onExceptionOccurred processor replaced the exception and removed the caught one: the exchange still
            // fails with the error, and the other exception is added to it as suppressed
            Exception other = caught;
            exchange.setException(fatal);
            caught = exchange.getException();
            if (other != null) {
                caught.addSuppressed(other);
            }
        }
        // marks the failure as handled by an error handler (so the error handler of a calling route does not handle it
        // again), which clears the exception: put it back, as the exchange is not handled
        ExchangeHelper.setFailureHandled(exchange);
        exchange.getExchangeExtension().setErrorHandlerHandled(false);
        exchange.setException(caught);
        exchange.setProperty(ExchangePropertyKey.FAILURE_ENDPOINT, exchange.getProperty(ExchangePropertyKey.TO_ENDPOINT));
        Route rc = ExchangeHelper.getRoute(exchange);
        if (rc != null) {
            exchange.setProperty(ExchangePropertyKey.FAILURE_ROUTE_ID, rc.getRouteId());
        }
        if (!logged) {
            LOG.error("Failed delivery for {}{} caught: {}. Camel does not recover from a VirtualMachineError (no redelivery"
                      + " or dead letter channel), unless an onException or a doCatch of the route names it.",
                    ExchangeHelper.logIds(exchange), failureOrigin(exchange), fatal, fatal);
        }
    }

    /**
     * Logs an exception that a processor threw after it called the callback, which already continued the exchange: it
     * can only be logged. A {@link VirtualMachineError} at ERROR, as it must not go unnoticed (CAMEL-27515).
     */
    private static void logIgnoredAfterCallback(Throwable cause, String format, Object... args) {
        if (ObjectHelper.getVirtualMachineError(cause) != null) {
            LOG.error(format, args);
        } else {
            LOG.warn(format, args);
        }
    }

    /**
     * Where the failure happened, as the route and node the exchange was at and where that node is in the source, such
     * as {@code at route1[to3] orders.camel.yaml:18}. Empty when nothing was captured - message history or source
     * location can be off - so the message keeps its shape (CAMEL-24974).
     */
    private static String failureOrigin(Exchange exchange) {
        String routeId = exchange.getProperty(ExchangePropertyKey.FAILURE_ROUTE_ID, String.class);
        String nodeId = exchange.getProperty(ExchangePropertyKey.FAILURE_NODE_ID, String.class);
        String location = exchange.getProperty(ExchangePropertyKey.FAILURE_LOCATION, String.class);
        if (routeId == null && nodeId == null && location == null) {
            return "";
        }
        StringBuilder sb = new StringBuilder(64).append(" at ");
        if (routeId != null) {
            sb.append(routeId);
        }
        if (nodeId != null) {
            sb.append("[").append(nodeId).append("]");
        }
        if (location != null) {
            if (routeId != null || nodeId != null) {
                sb.append(" ");
            }
            sb.append(location);
        }
        return sb.toString();
    }

    /**
     * Why an exchange cannot go on: its route is being stopped. Without a message the error reads
     * {@code RejectedExecutionException - null}, which looks like a fault in the route, while it is a route stop or a
     * dev mode reload cutting the exchange off (CAMEL-25365).
     */
    static final String ROUTE_STOPPING_REASON = "The exchange cannot continue: its route is being stopped or reloaded";

    String notAllowedReason() {
        return shutdownStrategy.isForceShutdown()
                ? "The exchange cannot continue: its route was forced to shut down, as the graceful shutdown timed out"
                  + " while it was in flight (the CamelContext is being stopped)"
                : ROUTE_STOPPING_REASON;
    }

    /**
     * Whether the failure is an exchange cut off by a route stop, a dev mode reload or a CamelContext stop: nothing in
     * the route failed, and a consumer that rolls back, such as file, delivers it again (CAMEL-25484, CAMEL-25502).
     */
    static boolean isCutOffByRouteStop(Throwable e) {
        return e instanceof RouteStoppingException;
    }

    /**
     * Logs an exchange that a route stop, a dev mode reload or a CamelContext stop cut off as one line at most WARN,
     * without the message history and stack trace of a failure, as nothing in the route failed (CAMEL-25484).
     *
     * @return whether the exchange was cut off, and so is logged
     */
    boolean logCutOffByRouteStop(Exchange exchange, Throwable e, LoggingLevel level) {
        if (!isCutOffByRouteStop(e) || exchange.isRollbackOnly() || exchange.isRollbackOnlyLast()) {
            return false;
        }
        String reason = shutdownStrategy.isForceShutdown()
                ? "the CamelContext is being stopped" : "its route is being stopped or reloaded";
        logger.log("Exchange cut off " + ExchangeHelper.logIds(exchange) + failureOrigin(exchange)
                   + ": " + reason + ", so it is not continued."
                   + " A consumer that rolls back, such as file, delivers it again",
                level == LoggingLevel.ERROR ? LoggingLevel.WARN : level);
        return true;
    }
}
