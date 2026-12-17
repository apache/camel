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
import java.util.Collection;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.CancellationException;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.Future;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.function.Supplier;

import org.apache.camel.CamelContext;
import org.apache.camel.Exchange;
import org.apache.camel.ExchangePattern;
import org.apache.camel.ExchangePropertyKey;
import org.apache.camel.Message;
import org.apache.camel.component.ai.guardrail.AiGuardrailEvent.Reason;
import org.apache.camel.support.EventHelper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Runs guardrail routes, independent of the AI framework. AI framework adapters map the {@link AiGuardrailResult}.
 * <p>
 * Each route runs on its own exchange (InOut, no header of the caller) on the bounded pool of its consumer, and the
 * call waits at most the {@code timeout} of the endpoint. It fails closed: a route exception, a timeout, a rejected
 * call, a stopped or suspended route, a tag with no route of the type, a blank or unknown outcome, a rollback-only
 * exchange or an exception handled by the error handler ({@code onException} handled, dead letter channel), whatever
 * the outcome, or no outcome at all is {@link AiGuardrailResult.Fatal}. Only with {@code implicitSuccess=true} does a
 * route without an outcome pass, and then only when it did not fail: an exception the route continues
 * ({@code onException} continued, {@code doCatch}), a failure that a redelivery recovered, or a failed circuit breaker
 * is still fatal. Otherwise an explicit outcome wins. The body of the route is the new text only when the route sets
 * {@link AiGuardrailConstants#OUTCOME} to {@code rewrite}. Bodies are never logged.
 * <p>
 * An output route may return {@code retry} or {@code reprompt} ({@link AiGuardrailResult.Retry}): the AI framework then
 * calls the model again. On an input route, or a reprompt without its text, it is fatal.
 * <p>
 * Each call is counted on its consumer, and a {@code failure}, {@code fatal}, {@code retry} or {@code reprompt} result
 * fires an {@link AiGuardrailEvent}, which never carries the text. A retry or reprompt after a rewrite is counted and
 * reported as the fatal it ends as.
 * <p>
 * A call made within {@link #withCaller(Exchange, Supplier)} continues the trace of the caller exchange: only its
 * tracing span is set on the guardrail exchange.
 *
 * @since 4.25
 */
public final class AiGuardrailExecutor {

    private static final Logger LOG = LoggerFactory.getLogger(AiGuardrailExecutor.class);

    private static final AiGuardrailResult.Success SUCCESS = new AiGuardrailResult.Success();

    // the exchange property of the active span of camel-telemetry (SpanStorageManagerExchange)
    private static final String TELEMETRY_ACTIVE_SPAN = "tracing.activeSpan";

    private static final ThreadLocal<Exchange> CALLER = new ThreadLocal<>();

    private AiGuardrailExecutor() {
    }

    /**
     * Runs the guardrails of the given type under the given tags, by order, with the chain rules of LangChain4j: a
     * rewrite passes the new text to the next guardrail; a failure is collected and the next guardrail still runs, on
     * the current text; the first fatal stops the chain at once. The collected failures make one
     * {@link AiGuardrailResult.Failure}. A retry or reprompt stops the chain too and drops the failures collected
     * before it, as LangChain4j does: the next answer of the model is checked by all guardrails again. After a rewrite
     * of the chain, a retry or reprompt is fatal, as LangChain4j does not allow it after a rewritten output. A tag with
     * no guardrail route of the given type is fatal, and so is a stopped or suspended guardrail route.
     */
    public static AiGuardrailResult execute(
            CamelContext context, Collection<String> tags, AiGuardrailType type, AiGuardrailRequest request) {
        List<AiGuardrailSpec> specs;
        try {
            specs = AiGuardrailRegistry.getOrCreate(context).getGuardrails(tags, type);
        } catch (IllegalStateException e) {
            fireEvent(context, null, tags == null ? List.of() : tags, type, AiGuardrailConstants.OUTCOME_FATAL,
                    Reason.NO_ROUTE);
            return new AiGuardrailResult.Fatal(null, e.getMessage(), e);
        }
        AiGuardrailRequest current = request;
        boolean rewritten = false;
        List<AiGuardrailResult.Failure.Rejection> rejections = new ArrayList<>();
        for (AiGuardrailSpec spec : specs) {
            Call call = call(spec, current);
            if (rewritten && call.result() instanceof AiGuardrailResult.Retry retry) {
                // counted and reported as the fatal it ends as, with the reason the route returned
                call = new Call(
                        new AiGuardrailResult.Fatal(
                                retry.guardrail(), "Retry or reprompt is not allowed after a rewritten output", null),
                        call.reason());
            }
            AiGuardrailResult result = record(spec, call);
            if (result instanceof AiGuardrailResult.Rewrite rewrite) {
                current = current.withText(rewrite.text());
                rewritten = true;
            } else if (result instanceof AiGuardrailResult.Failure failure) {
                rejections.addAll(failure.rejections());
            } else if (result instanceof AiGuardrailResult.Fatal || result instanceof AiGuardrailResult.Retry) {
                // the failures collected before are dropped on a retry, as in LangChain4j
                return result;
            }
        }
        if (!rejections.isEmpty()) {
            return new AiGuardrailResult.Failure(rejections);
        }
        return rewritten ? new AiGuardrailResult.Rewrite(current.text()) : SUCCESS;
    }

    /**
     * Runs the call with the given exchange as the caller of the guardrails it runs on the current thread: the
     * guardrail routes continue the trace of the caller. No header or other property of the caller is passed on.
     */
    public static <T> T withCaller(Exchange caller, Supplier<T> call) {
        Exchange previous = CALLER.get();
        CALLER.set(caller);
        try {
            return call.get();
        } finally {
            if (previous != null) {
                CALLER.set(previous);
            } else {
                CALLER.remove();
            }
        }
    }

    /**
     * Runs one guardrail route.
     */
    public static AiGuardrailResult execute(AiGuardrailSpec spec, AiGuardrailRequest request) {
        return record(spec, call(spec, request));
    }

    private static Call call(AiGuardrailSpec spec, AiGuardrailRequest request) {
        try {
            return run(spec, request);
        } catch (RuntimeException e) {
            // never skip the counters and the event, whatever fails
            return fatal(spec.getName(), Reason.ROUTE_ERROR, "failed", e);
        }
    }

    // counts the final result of the call and fires its event
    private static AiGuardrailResult record(AiGuardrailSpec spec, Call call) {
        AiGuardrailConsumer consumer = spec.getConsumer();
        consumer.count(call.result(), call.reason());
        if (call.reason() != null) {
            String outcome = call.result() instanceof AiGuardrailResult.Fatal
                    ? AiGuardrailConstants.OUTCOME_FATAL : switch (call.reason()) {
                        case FAILURE -> AiGuardrailConstants.OUTCOME_FAILURE;
                        case RETRY -> AiGuardrailConstants.OUTCOME_RETRY;
                        case REPROMPT -> AiGuardrailConstants.OUTCOME_REPROMPT;
                        default -> AiGuardrailConstants.OUTCOME_FATAL;
                    };
            fireEvent(consumer.getEndpoint().getCamelContext(), spec.getName(), spec.getTags(), spec.getType(), outcome,
                    call.reason());
        }
        return call.result();
    }

    // the event never carries the text, the message of the route or an exception
    private static void fireEvent(
            CamelContext context, String name, Collection<String> tags, AiGuardrailType type, String outcome, Reason reason) {
        EventHelper.notifyAiEvent(context, () -> new AiGuardrailEvent(name, tags, type, outcome, reason));
    }

    private static Call run(AiGuardrailSpec spec, AiGuardrailRequest request) {
        String name = spec.getName();
        AiGuardrailConsumer consumer = spec.getConsumer();
        AiGuardrailConsumer.Pool pool = consumer.getPool();
        if (pool == null || !consumer.isRunAllowed() || consumer.isSuspendingOrSuspended() || consumer.isShuttingDown()) {
            return fatal(name, Reason.NOT_RUNNING, "is not running", null);
        }
        // the timeout counts from here: the wait for a free thread is part of it
        long timeout = consumer.getEndpoint().getConfiguration().getTimeout();
        long deadline = System.nanoTime() + TimeUnit.MILLISECONDS.toNanos(timeout);
        Exchange exchange = consumer.getEndpoint().createExchange(ExchangePattern.InOut);
        exchange.getMessage().setBody(request.text());
        exchange.setProperty(AiGuardrailConstants.TYPE, spec.getType().name());
        exchange.setProperty(AiGuardrailConstants.NAME, name);
        setProperty(exchange, AiGuardrailConstants.MEMORY_ID, request.memoryId());
        setProperty(exchange, AiGuardrailConstants.USER_MESSAGE, request.userMessage());
        setProperty(exchange, AiGuardrailConstants.INVOCATION_PARAMETERS, request.invocationParameters());
        setCallerSpan(exchange);

        Future<?> future;
        try {
            future = pool.submit(() -> {
                consumer.getProcessor().process(exchange);
                return null;
            }, deadline);
        } catch (RejectedExecutionException e) {
            return pool.isShutdown()
                    ? fatal(name, Reason.STOPPED, "was stopped", e)
                    : fatal(name, Reason.REJECTED, "was rejected (too many calls)", e);
        }
        try {
            future.get(Math.max(0, deadline - System.nanoTime()), TimeUnit.NANOSECONDS);
        } catch (TimeoutException e) {
            future.cancel(true);
            return fatal(name, Reason.TIMEOUT, "timed out after " + timeout + " ms", e);
        } catch (InterruptedException e) {
            future.cancel(true);
            Thread.currentThread().interrupt();
            return fatal(name, Reason.INTERRUPTED, "was interrupted", e);
        } catch (CancellationException e) {
            // the route stopped while the call was queued
            return fatal(name, Reason.STOPPED, "was stopped", e);
        } catch (ExecutionException e) {
            // with virtual threads a call waiting for its turn is interrupted when the route stops, or times out
            if (e.getCause() instanceof AiGuardrailConsumer.AdmissionTimeoutException) {
                return fatal(name, Reason.TIMEOUT, "timed out after " + timeout + " ms", e.getCause());
            }
            return e.getCause() instanceof RejectedExecutionException
                    ? fatal(name, Reason.STOPPED, "was stopped", e.getCause())
                    : fatal(name, Reason.ROUTE_ERROR, "failed", e.getCause());
        }
        if (exchange.getException() != null) {
            return fatal(name, Reason.ROUTE_ERROR, "failed", exchange.getException());
        }
        Call call = toResult(spec, exchange);
        LOG.debug("Guardrail '{}' returned {}", name, call.result().getClass().getSimpleName());
        return call;
    }

    private static Call toResult(AiGuardrailSpec spec, Exchange exchange) {
        String name = spec.getName();
        // rollback-only is fatal whatever the outcome, also one set before markRollbackOnly()
        if (exchange.isRollbackOnly() || exchange.isRollbackOnlyLast()) {
            return fatal(name, Reason.ROLLBACK_ONLY, "was marked rollback only", null);
        }
        // an exception handled by the error handler (onException handled, dead letter channel) is fatal whatever the
        // outcome, also one set before the failing step
        if (exchange.getExchangeExtension().isFailureHandled()) {
            return fatal(name, Reason.ROUTE_ERROR, "failed", exchange.getProperty(Exchange.EXCEPTION_CAUGHT, Throwable.class));
        }
        Message message = exchange.getMessage();
        String outcome = message.getHeader(AiGuardrailConstants.OUTCOME, String.class);
        if (outcome == null ? message.getHeaders().containsKey(AiGuardrailConstants.OUTCOME) : outcome.isBlank()) {
            // set to null or blank, such as by an unset variable in setHeader(OUTCOME, simple(...)): never a silent pass
            return fatal(name, Reason.BLANK_OUTCOME, "returned a blank outcome", null);
        }
        if (outcome == null && !spec.getConsumer().getEndpoint().getConfiguration().isImplicitSuccess()) {
            // an explicit outcome is required: a misspelled header or a forgotten branch must never pass the text
            return fatal(name, Reason.NO_OUTCOME, "returned no outcome", null);
        }
        if (outcome == null) {
            // implicitSuccess: the route continued an exception (onException continued, doCatch) or recovered it by a
            // redelivery, and set no outcome. A successful redelivery leaves the same exchange state
            // as a doCatch followed by a successful redelivery, so it cannot be told apart and is fatal too
            Throwable caught = exchange.getProperty(Exchange.EXCEPTION_CAUGHT, Throwable.class);
            if (caught != null) {
                return fatal(name, Reason.ROUTE_ERROR, "failed", caught);
            }
            // a circuit breaker (Resilience4j, MicroProfile Fault Tolerance) that is open, ignored an exception or ran
            // its fallback reports an unsuccessful execution, often with no exception on the exchange
            if (Boolean.FALSE.equals(exchange.getProperty(
                    ExchangePropertyKey.CIRCUIT_BREAKER_RESPONSE_SUCCESSFUL_EXECUTION, Boolean.class))) {
                return fatal(name, Reason.CIRCUIT_BREAKER, "had an unsuccessful circuit breaker call", null);
            }
            return new Call(SUCCESS, null);
        }
        String text = message.getHeader(AiGuardrailConstants.MESSAGE, String.class);
        String value = outcome.trim().toLowerCase(Locale.ROOT);
        boolean retry = AiGuardrailConstants.OUTCOME_RETRY.equals(value)
                || AiGuardrailConstants.OUTCOME_REPROMPT.equals(value);
        if (retry && spec.getType() != AiGuardrailType.output) {
            // LangChain4j cannot retry an input guardrail: fail closed
            return fatal(name, Reason.UNSUPPORTED_OUTCOME, "returned " + value + " on an input guardrail", null);
        }
        switch (value) {
            case AiGuardrailConstants.OUTCOME_SUCCESS:
                return new Call(SUCCESS, null);
            case AiGuardrailConstants.OUTCOME_REWRITE:
                String body = message.getBody(String.class);
                return body != null
                        ? new Call(new AiGuardrailResult.Rewrite(body), null)
                        : fatal(name, Reason.REWRITE_WITHOUT_BODY, "returned rewrite without a body", null);
            case AiGuardrailConstants.OUTCOME_FAILURE:
                return new Call(
                        new AiGuardrailResult.Failure(
                                name, text != null ? text : "Guardrail '" + name + "' rejected the text"),
                        Reason.FAILURE);
            case AiGuardrailConstants.OUTCOME_FATAL:
                return new Call(
                        new AiGuardrailResult.Fatal(
                                name, text != null ? text : "Guardrail '" + name + "' rejected the text", null),
                        Reason.FATAL);
            case AiGuardrailConstants.OUTCOME_RETRY:
                return new Call(
                        new AiGuardrailResult.Retry(
                                name, text != null ? text : "Guardrail '" + name + "' rejected the text", null),
                        Reason.RETRY);
            case AiGuardrailConstants.OUTCOME_REPROMPT:
                String reprompt = message.getHeader(AiGuardrailConstants.REPROMPT, String.class);
                if (reprompt == null || reprompt.isBlank()) {
                    return fatal(name, Reason.REPROMPT_WITHOUT_TEXT, "returned reprompt without a reprompt text", null);
                }
                return new Call(
                        new AiGuardrailResult.Retry(
                                name, text != null ? text : "Guardrail '" + name + "' rejected the text", reprompt),
                        Reason.REPROMPT);
            default:
                // fail closed like any unknown outcome
                return fatal(name, Reason.UNSUPPORTED_OUTCOME, "returned the unsupported outcome '" + outcome + "'",
                        null);
        }
    }

    // the span of the caller, read on its thread, makes the guardrail route span its child
    @SuppressWarnings("deprecation")
    private static void setCallerSpan(Exchange exchange) {
        Exchange caller = CALLER.get();
        if (caller != null) {
            setProperty(exchange, TELEMETRY_ACTIVE_SPAN, caller.getProperty(TELEMETRY_ACTIVE_SPAN));
            setProperty(exchange, Exchange.OTEL_ACTIVE_SPAN, caller.getProperty(ExchangePropertyKey.OTEL_ACTIVE_SPAN));
        }
    }

    private static void setProperty(Exchange exchange, String name, Object value) {
        if (value != null) {
            exchange.setProperty(name, value);
        }
    }

    // the message never contains the exception text, which may quote the checked text
    private static Call fatal(String name, Reason reason, String what, Throwable cause) {
        return new Call(new AiGuardrailResult.Fatal(name, "Guardrail '" + name + "' " + what, cause), reason);
    }

    // reason is null for success and rewrite
    private record Call(AiGuardrailResult result, Reason reason) {
    }
}
