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

import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.Semaphore;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import java.util.stream.Stream;

import io.github.resilience4j.circuitbreaker.CircuitBreaker;
import org.apache.camel.Exchange;
import org.apache.camel.Processor;
import org.apache.camel.builder.RouteBuilder;
import org.apache.camel.component.mock.MockEndpoint;
import org.apache.camel.model.RouteDefinition;
import org.apache.camel.spi.Registry;
import org.apache.camel.test.junit6.CamelTestSupport;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.MethodSource;
import org.junit.jupiter.params.provider.ValueSource;

import static org.apache.camel.component.ai.guardrail.AiGuardrailConstants.MESSAGE;
import static org.apache.camel.component.ai.guardrail.AiGuardrailConstants.OUTCOME;
import static org.apache.camel.component.ai.guardrail.AiGuardrailConstants.REPROMPT;
import static org.apache.camel.component.ai.guardrail.AiGuardrailType.input;
import static org.apache.camel.component.ai.guardrail.AiGuardrailType.output;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.awaitility.Awaitility.await;

class AiGuardrailExecutorTest extends CamelTestSupport {

    private final CountDownLatch busyEntered = new CountDownLatch(1);
    private final CountDownLatch busyRelease = new CountDownLatch(1);
    private final CountDownLatch stoppingEntered = new CountDownLatch(1);
    private final CountDownLatch stoppingRelease = new CountDownLatch(1);
    private final CountDownLatch drainingEntered = new CountDownLatch(1);
    private final CountDownLatch drainingRelease = new CountDownLatch(1);
    private final CountDownLatch stubbornRelease = new CountDownLatch(1);
    private final CountDownLatch queueRelease = new CountDownLatch(1);
    private final AtomicInteger flakyCalls = new AtomicInteger();

    // ignores the interrupt of the caller that gave up, as a blocking client call can
    private static void awaitIgnoringInterrupts(CountDownLatch latch) {
        long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(10);
        while (latch.getCount() > 0 && System.nanoTime() < deadline) {
            try {
                latch.await(deadline - System.nanoTime(), TimeUnit.NANOSECONDS);
            } catch (InterruptedException e) {
                // ignored on purpose
            }
        }
    }

    // fails every first attempt, so the first redelivery succeeds
    private Processor flaky() {
        return e -> {
            if (flakyCalls.getAndIncrement() % 2 == 0) {
                throw new IllegalStateException("flaky backend");
            }
        };
    }

    @Override
    protected void bindToRegistry(Registry registry) {
        CircuitBreaker open = CircuitBreaker.ofDefaults("open");
        open.transitionToForcedOpenState();
        registry.bind("openBreaker", open);
    }

    @Override
    protected RouteBuilder createRouteBuilder() {
        return new RouteBuilder() {
            // a guardrail route named as its only tag
            private RouteDefinition in(String tag, String options) {
                return from("ai-guardrail:" + tag + "?type=input&tags=" + tag + options);
            }

            private RouteDefinition in(String tag) {
                return in(tag, "");
            }

            @Override
            public void configure() {
                in("pass").routeId("pass").setHeader(OUTCOME, constant("success"));
                in("no-outcome").log("checked");
                in("implicit", "&implicitSuccess=true").log("checked");
                // a body change with no outcome is not a rewrite
                in("http", "&implicitSuccess=true").setBody(constant("{\"status\":200}"));
                in("rewrite").setHeader(OUTCOME, constant("rewrite")).transform(body().convertToString().append("!"));
                in("rewrite-no-body").setHeader(OUTCOME, constant("rewrite")).setBody(constant(null));
                in("failure").setHeader(OUTCOME, constant("failure")).setHeader(MESSAGE, constant("SSN is not allowed"));
                from("ai-guardrail:fatal?type=output&tags=fatal")
                        .setHeader(OUTCOME, constant("Fatal")).setHeader(MESSAGE, constant("Answer is fatal"));
                in("error").throwException(new IllegalStateException("backend down"));
                // a timeout of the route itself is a failure, not the timeout of the call
                in("route-timeout").throwException(new TimeoutException("backend timed out"));

                // a handled or continued exception fails closed, also with implicitSuccess and whatever the outcome
                in("handled", "&implicitSuccess=true").onException(Exception.class).handled(true).end()
                        .throwException(new IllegalStateException("backend down"));
                in("dlc", "&implicitSuccess=true").errorHandler(deadLetterChannel("mock:dlc"))
                        .throwException(new IllegalStateException("backend down"));
                in("caught", "&implicitSuccess=true")
                        .doTry().throwException(new IllegalStateException("backend down"))
                        .doCatch(Exception.class).log("ignored").end();
                in("handled-failure").onException(Exception.class).handled(true)
                        .setHeader(OUTCOME, constant("failure")).setHeader(MESSAGE, constant("backend down, rejected")).end()
                        .throwException(new IllegalStateException("backend down"));
                in("success-handled").onException(Exception.class).handled(true).end()
                        .setHeader(OUTCOME, constant("success")).throwException(new IllegalStateException("backend down"));
                in("success-dlc").errorHandler(deadLetterChannel("mock:dlc"))
                        .setHeader(OUTCOME, constant("success")).throwException(new IllegalStateException("backend down"));
                // doCatch turns an exception into an outcome
                in("caught-failure")
                        .doTry().throwException(new IllegalStateException("backend down"))
                        .doCatch(Exception.class)
                        .setHeader(OUTCOME, constant("failure")).setHeader(MESSAGE, constant("backend down, rejected"))
                        .end();
                in("handled-dropped", "&implicitSuccess=true")
                        .onException(Exception.class).handled(true).removeProperty(Exchange.EXCEPTION_CAUGHT).end()
                        .throwException(new IllegalStateException("backend down"));
                in("continued", "&implicitSuccess=true").onException(Exception.class).continued(true).end()
                        .throwException(new IllegalStateException("backend down"));

                // never started: registered, so its tag fails closed until it starts
                in("lazy").routeId("lazy").autoStartup(false).setHeader(OUTCOME, constant("success"));
                from("ai-guardrail:eager?type=input&tags=lazy").setHeader(OUTCOME, constant("success"));

                // redeliveries: a recovered failure looks like a handled one, so only an explicit outcome passes
                in("redelivered", "&implicitSuccess=true")
                        .errorHandler(defaultErrorHandler().maximumRedeliveries(2).redeliveryDelay(0)).process(flaky());
                in("redelivered-dlc", "&implicitSuccess=true")
                        .errorHandler(deadLetterChannel("mock:dlc").maximumRedeliveries(2).redeliveryDelay(0))
                        .process(flaky());
                in("redelivered-success").errorHandler(defaultErrorHandler().maximumRedeliveries(2).redeliveryDelay(0))
                        .process(flaky()).setHeader(OUTCOME, constant("success"));
                in("redelivered-dlc-success")
                        .errorHandler(deadLetterChannel("mock:dlc").maximumRedeliveries(2).redeliveryDelay(0))
                        .process(flaky()).setHeader(OUTCOME, constant("success"));
                in("exhausted", "&implicitSuccess=true")
                        .onException(Exception.class).maximumRedeliveries(2).redeliveryDelay(0).handled(true).end()
                        .throwException(new IllegalStateException("backend down"));
                in("dlc-exhausted", "&implicitSuccess=true")
                        .errorHandler(deadLetterChannel("mock:dlc").maximumRedeliveries(2).redeliveryDelay(0))
                        .throwException(new IllegalStateException("backend down"));
                // a redelivery succeeds, then a later step fails and is handled, or the other way round
                in("redelivered-caught", "&implicitSuccess=true")
                        .errorHandler(defaultErrorHandler().maximumRedeliveries(2).redeliveryDelay(0)).process(flaky())
                        .doTry().throwException(new IllegalArgumentException("backend down"))
                        .doCatch(Exception.class).log("ignored").end();
                in("redelivered-handled", "&implicitSuccess=true")
                        .errorHandler(defaultErrorHandler().maximumRedeliveries(2).redeliveryDelay(0))
                        .onException(IllegalArgumentException.class).maximumRedeliveries(0).handled(true).end()
                        .process(flaky()).throwException(new IllegalArgumentException("backend down"));
                in("caught-redelivered", "&implicitSuccess=true")
                        .errorHandler(defaultErrorHandler().maximumRedeliveries(2).redeliveryDelay(0))
                        .doTry().throwException(new IllegalArgumentException("backend down"))
                        .doCatch(Exception.class).log("ignored").end()
                        .process(flaky());
                in("redelivered-failure")
                        .onException(Exception.class).maximumRedeliveries(2).redeliveryDelay(0).handled(true)
                        .setHeader(OUTCOME, constant("failure")).setHeader(MESSAGE, constant("backend down, rejected")).end()
                        .throwException(new IllegalStateException("backend down"));

                in("slow", "&timeout=200").delay(10000).syncDelayed();
                // one thread, one queued call: a third call is rejected
                in("busy", "&concurrency=1&queueCapacity=1")
                        .process(e -> {
                            busyEntered.countDown();
                            busyRelease.await(10, TimeUnit.SECONDS);
                        })
                        .setHeader(OUTCOME, constant("success"));
                in("unknown").setHeader(OUTCOME, constant("allow"));
                from("ai-guardrail:retry?type=output&tags=retry").setHeader(OUTCOME, constant("retry"));
                from("ai-guardrail:retry-message?type=output&tags=retry-message")
                        .setHeader(OUTCOME, constant(" Retry ")).setHeader(MESSAGE, constant("too long"));
                from("ai-guardrail:reprompt?type=output&tags=reprompt")
                        .setHeader(OUTCOME, constant("REPROMPT")).setHeader(MESSAGE, constant("too long"))
                        .setHeader(REPROMPT, constant("Answer in one sentence"));
                from("ai-guardrail:reprompt-no-text?type=output&tags=reprompt-no-text")
                        .setHeader(OUTCOME, constant("reprompt"));
                from("ai-guardrail:reprompt-blank?type=output&tags=reprompt-blank")
                        .setHeader(OUTCOME, constant("reprompt")).setHeader(REPROMPT, constant(" "));
                // LangChain4j has no input retry
                in("input-retry").setHeader(OUTCOME, constant("retry"));
                in("input-reprompt").setHeader(OUTCOME, constant("reprompt")).setHeader(REPROMPT, constant("again"));
                // rollback-only and a handled exception win over retry
                from("ai-guardrail:retry-rollback?type=output&tags=retry-rollback")
                        .setHeader(OUTCOME, constant("retry")).markRollbackOnly();
                from("ai-guardrail:retry-handled?type=output&tags=retry-handled")
                        .onException(Exception.class).handled(true).end()
                        .setHeader(OUTCOME, constant("retry")).throwException(new IllegalStateException("backend down"));
                from("ai-guardrail:context?type=output&tags=context")
                        .setHeader(OUTCOME, constant("rewrite"))
                        .setBody(simple("${exchangeProperty.CamelAiGuardrailType}|${exchangeProperty.CamelAiGuardrailName}"
                                        + "|${exchangeProperty.CamelAiGuardrailMemoryId}"
                                        + "|${exchangeProperty.CamelAiGuardrailUserMessage}"
                                        + "|${exchangeProperty.CamelAiGuardrailInvocationParameters[user]}"
                                        + "|${header.CamelAiGuardrailMessage}"));

                // a chain: order decides, a rewrite feeds the next guardrail
                from("ai-guardrail:second?type=input&tags=chain&order=2")
                        .setHeader(OUTCOME, constant("rewrite")).transform(body().convertToString().append("-2"));
                from("ai-guardrail:first?type=input&tags=chain&order=1")
                        .setHeader(OUTCOME, constant("rewrite")).transform(body().convertToString().append("-1"));
                from("ai-guardrail:output-only?type=output&tags=chain").setHeader(OUTCOME, constant("fatal"));

                // two routes under one tag: stopping or suspending one must not leave the other running alone
                from("ai-guardrail:pii?type=input&tags=multi&order=1").routeId("pii")
                        .to("mock:pii").setHeader(OUTCOME, constant("success"));
                from("ai-guardrail:toxicity?type=input&tags=multi&order=2").routeId("toxicity")
                        .to("mock:toxicity").setHeader(OUTCOME, constant("success"));

                // a tag with both types
                from("ai-guardrail:mixed-in?type=input&tags=mixed").setHeader(OUTCOME, constant("success"));
                from("ai-guardrail:mixed-out?type=output&tags=mixed").setHeader(OUTCOME, constant("success"));

                // set to null by an unset variable, or blank: never a silent pass
                in("null-outcome").setHeader(OUTCOME, simple("${variable.decision}"));
                in("blank-outcome").setHeader(OUTCOME, constant(" "));
                in("rollback").markRollbackOnly();
                in("rollback-last").markRollbackOnlyLast();
                // rollback-only wins over an outcome set before it
                in("success-rollback").setHeader(OUTCOME, constant("success")).markRollbackOnly();
                in("rewrite-rollback").setHeader(OUTCOME, constant("rewrite")).setBody(constant("rewritten"))
                        .markRollbackOnly();

                // one thread, one queued call, a long timeout: stopped while a call is queued
                in("stopping", "&concurrency=1&queueCapacity=1&timeout=60000")
                        .process(e -> {
                            stoppingEntered.countDown();
                            stoppingRelease.await(10, TimeUnit.SECONDS);
                        });
                // one thread, one queued call, a short timeout: a timed out call that ignores the interrupt
                in("stubborn", "&concurrency=1&queueCapacity=1&timeout=300")
                        .process(e -> awaitIgnoringInterrupts(stubbornRelease))
                        .setHeader(OUTCOME, constant("success"));
                // one thread, one queued call: the queued call times out while the first one still runs, after its
                // caller gave up
                in("queue-time", "&concurrency=1&queueCapacity=1&timeout=1000")
                        .process(e -> awaitIgnoringInterrupts(queueRelease))
                        .setHeader(OUTCOME, constant("success"));
                in("draining", "&timeout=60000").routeId("draining")
                        .process(e -> {
                            drainingEntered.countDown();
                            drainingRelease.await(30, TimeUnit.SECONDS);
                        })
                        .setHeader(OUTCOME, constant("success"));

                // circuit breakers that end with no exception on the exchange
                in("breaker-open", "&implicitSuccess=true")
                        .circuitBreaker().resilience4jConfiguration().circuitBreaker("openBreaker").end()
                        .log("never called").end();
                in("breaker-ignored", "&implicitSuccess=true")
                        .circuitBreaker().resilience4jConfiguration().ignoreException(IllegalStateException.class).end()
                        .throwException(new IllegalStateException("backend down")).end();
                in("breaker-fallback", "&implicitSuccess=true")
                        .circuitBreaker().throwException(new IllegalStateException("backend down"))
                        .onFallback().log("fallback").end();
                in("breaker-closed", "&implicitSuccess=true").circuitBreaker().log("called").end();
                in("breaker-open-failure")
                        .circuitBreaker().resilience4jConfiguration().circuitBreaker("openBreaker").end()
                        .log("never called").end()
                        .setHeader(OUTCOME, constant("failure")).setHeader(MESSAGE, constant("moderation unavailable"));

                // as in LangChain4j: a failure is collected and the chain goes on, on the current text
                from("ai-guardrail:mask?type=input&tags=collect&order=1")
                        .setHeader(OUTCOME, constant("rewrite")).transform(body().convertToString().append("-masked"));
                from("ai-guardrail:blocker?type=input&tags=collect&order=2")
                        .setHeader(OUTCOME, constant("failure")).setHeader(MESSAGE, constant("first"));
                from("ai-guardrail:after?type=input&tags=collect&order=3").to("mock:after")
                        .setHeader(OUTCOME, constant("failure")).setHeader(MESSAGE, constant("second"));
                from("ai-guardrail:last?type=input&tags=collect&order=4").setHeader(OUTCOME, constant("success"));

                // fatal stops at once, the failures collected before it are dropped
                from("ai-guardrail:halt-failure?type=input&tags=halt&order=1")
                        .setHeader(OUTCOME, constant("failure")).setHeader(MESSAGE, constant("early"));
                from("ai-guardrail:halt-fatal?type=input&tags=halt&order=2")
                        .setHeader(OUTCOME, constant("fatal")).setHeader(MESSAGE, constant("stop"));
                from("ai-guardrail:halt-after?type=input&tags=halt&order=3").to("mock:halt-after")
                        .setHeader(OUTCOME, constant("success"));

                // retry stops at once, the failures collected before it are dropped (as in LangChain4j)
                from("ai-guardrail:again-failure?type=output&tags=again&order=1")
                        .setHeader(OUTCOME, constant("failure")).setHeader(MESSAGE, constant("early"));
                from("ai-guardrail:again-retry?type=output&tags=again&order=2")
                        .setHeader(OUTCOME, constant("retry")).setHeader(MESSAGE, constant("again"));
                from("ai-guardrail:again-after?type=output&tags=again&order=3").to("mock:again-after")
                        .setHeader(OUTCOME, constant("success"));

                // no retry after a rewrite of the chain (LangChain4j blockRetry)
                from("ai-guardrail:rewritten?type=output&tags=rewritten-retry&order=1")
                        .setHeader(OUTCOME, constant("rewrite")).setBody(constant("masked"));
                from("ai-guardrail:rewritten-retry?type=output&tags=rewritten-retry&order=2")
                        .setHeader(OUTCOME, constant("retry"));
            }
        };
    }

    private AiGuardrailResult run(String tag, AiGuardrailType type, String text) {
        return AiGuardrailExecutor.execute(context, List.of(tag), type, AiGuardrailRequest.of(text));
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "pass", "implicit", "http", "redelivered-success", "redelivered-dlc-success", "breaker-closed" })
    void success(String tag) {
        assertThat(run(tag, input, "hello")).isInstanceOf(AiGuardrailResult.Success.class);
    }

    static Stream<Arguments> explicitOutcomes() {
        return Stream.of(
                Arguments.of("rewrite", input, new AiGuardrailResult.Rewrite("hello!")),
                Arguments.of("failure", input, new AiGuardrailResult.Failure("failure", "SSN is not allowed")),
                // the outcome is case-insensitive
                Arguments.of("fatal", output, new AiGuardrailResult.Fatal("fatal", "Answer is fatal", null)),
                Arguments.of("caught-failure", input,
                        new AiGuardrailResult.Failure("caught-failure", "backend down, rejected")),
                Arguments.of("breaker-open-failure", input,
                        new AiGuardrailResult.Failure("breaker-open-failure", "moderation unavailable")),
                Arguments.of("retry", output,
                        new AiGuardrailResult.Retry("retry", "Guardrail 'retry' rejected the text", null)),
                // the outcome is trimmed and case-insensitive
                Arguments.of("retry-message", output, new AiGuardrailResult.Retry("retry-message", "too long", null)),
                Arguments.of("reprompt", output,
                        new AiGuardrailResult.Retry("reprompt", "too long", "Answer in one sentence")),
                // the chain runs by order and only the routes of the type
                Arguments.of("chain", input, new AiGuardrailResult.Rewrite("hello-1-2")));
    }

    @ParameterizedTest
    @MethodSource("explicitOutcomes")
    void explicitOutcome(String tag, AiGuardrailType type, AiGuardrailResult expected) {
        assertThat(run(tag, type, "hello")).isEqualTo(expected);
    }

    /**
     * Fail-closed cases: the message of the result (when given) and the message of its cause (when given). The checked
     * text never appears in the message.
     */
    @ParameterizedTest
    @CsvSource(quoteCharacter = '"', nullValues = "-", value = {
            "no-outcome, input, Guardrail 'no-outcome' returned no outcome, -",
            "rewrite-no-body, input, Guardrail 'rewrite-no-body' returned rewrite without a body, -",
            "error, input, Guardrail 'error' failed, backend down",
            "route-timeout, input, Guardrail 'route-timeout' failed, backend timed out",
            "handled, input, -, backend down",
            "dlc, input, -, backend down",
            "caught, input, -, -",
            "handled-failure, input, -, backend down",
            "success-handled, input, -, backend down",
            "success-dlc, input, -, backend down",
            "handled-dropped, input, -, -",
            "continued, input, -, backend down",
            "redelivered, input, -, flaky backend",
            "redelivered-dlc, input, -, flaky backend",
            "exhausted, input, -, backend down",
            "dlc-exhausted, input, -, backend down",
            "redelivered-caught, input, -, backend down",
            "redelivered-handled, input, -, backend down",
            "caught-redelivered, input, -, flaky backend",
            "redelivered-failure, input, -, backend down",
            "slow, input, Guardrail 'slow' timed out after 200 ms, -",
            "unknown, input, Guardrail 'unknown' returned the unsupported outcome 'allow', -",
            "reprompt-no-text, output, Guardrail 'reprompt-no-text' returned reprompt without a reprompt text, -",
            "reprompt-blank, output, Guardrail 'reprompt-blank' returned reprompt without a reprompt text, -",
            "input-retry, input, Guardrail 'input-retry' returned retry on an input guardrail, -",
            "input-reprompt, input, Guardrail 'input-reprompt' returned reprompt on an input guardrail, -",
            "retry-rollback, output, Guardrail 'retry-rollback' was marked rollback only, -",
            "retry-handled, output, -, backend down",
            "null-outcome, input, Guardrail 'null-outcome' returned a blank outcome, -",
            "blank-outcome, input, Guardrail 'blank-outcome' returned a blank outcome, -",
            "rollback, input, Guardrail 'rollback' was marked rollback only, -",
            "rollback-last, input, Guardrail 'rollback-last' was marked rollback only, -",
            "success-rollback, input, Guardrail 'success-rollback' was marked rollback only, -",
            "rewrite-rollback, input, Guardrail 'rewrite-rollback' was marked rollback only, -",
            "breaker-open, input, Guardrail 'breaker-open' had an unsuccessful circuit breaker call, -",
            "breaker-ignored, input, Guardrail 'breaker-ignored' had an unsuccessful circuit breaker call, -",
            "breaker-fallback, input, -, -",
            "nope, input, No ai-guardrail route is registered under tag 'nope', -" })
    void failsClosed(String tag, AiGuardrailType type, String message, String cause) {
        AiGuardrailResult result = run(tag, type, "secret text");
        assertThat(result).isInstanceOf(AiGuardrailResult.Fatal.class);
        AiGuardrailResult.Fatal fatal = (AiGuardrailResult.Fatal) result;
        assertThat(fatal.message()).doesNotContain("secret text");
        if (message != null) {
            assertThat(fatal.message()).isEqualTo(message);
        }
        if (cause != null) {
            assertThat(fatal.cause()).hasMessage(cause);
        }
    }

    @Test
    void neverStartedRouteFailsClosed() throws Exception {
        assertFatalMessage(run("lazy", input, "x"), "Guardrail 'lazy' is not running");
        context.getRouteController().startRoute("lazy");
        assertThat(run("lazy", input, "x")).isInstanceOf(AiGuardrailResult.Success.class);
    }

    @Test
    void interruptedCallerFailsClosed() {
        Thread.currentThread().interrupt();
        try {
            assertFatalMessage(run("slow", input, "hello"), "Guardrail 'slow' was interrupted");
            assertThat(Thread.currentThread().isInterrupted()).isTrue();
        } finally {
            Thread.interrupted();
        }
    }

    @Test
    void fullPoolFailsClosed() throws Exception {
        ThreadPoolExecutor pool = (ThreadPoolExecutor) consumer("busy").getPool().executor();
        CompletableFuture<AiGuardrailResult> first = CompletableFuture.supplyAsync(() -> run("busy", input, "a"));
        assertThat(busyEntered.await(10, TimeUnit.SECONDS)).isTrue();
        CompletableFuture<AiGuardrailResult> queued = CompletableFuture.supplyAsync(() -> run("busy", input, "b"));
        await().atMost(10, TimeUnit.SECONDS).until(() -> !pool.getQueue().isEmpty());
        AiGuardrailResult rejected = run("busy", input, "c");
        busyRelease.countDown();
        assertFatalMessage(rejected, "Guardrail 'busy' was rejected (too many calls)");
        assertThat(first.get(10, TimeUnit.SECONDS)).isInstanceOf(AiGuardrailResult.Success.class);
        assertThat(queued.get(10, TimeUnit.SECONDS)).isInstanceOf(AiGuardrailResult.Success.class);
    }

    @Test
    void timedOutCallKeepsItsSlotUntilTheRouteEnds() throws Exception {
        try {
            // times out, but the route ignores the interrupt and still runs
            assertFatalMessage(run("stubborn", input, "a"), "Guardrail 'stubborn' timed out after 300 ms");
            assertThat(consumer("stubborn").getPendingExchangesSize()).isEqualTo(1);
            CompletableFuture<AiGuardrailResult> queued = CompletableFuture.supplyAsync(() -> run("stubborn", input, "b"));
            await().atMost(10, TimeUnit.SECONDS).until(() -> consumer("stubborn").getPendingExchangesSize() == 2);
            // the running call and the queued one use the whole capacity: a third call is rejected at once
            assertFatalMessage(run("stubborn", input, "c"), "Guardrail 'stubborn' was rejected (too many calls)");
            assertFatalMessage(queued.get(10, TimeUnit.SECONDS), "Guardrail 'stubborn' timed out after 300 ms");
        } finally {
            stubbornRelease.countDown();
        }
        await().atMost(10, TimeUnit.SECONDS).until(() -> consumer("stubborn").getPendingExchangesSize() == 0);
    }

    @Test
    void timedOutQueuedCallsDoNotPileUpInThePool() throws Exception {
        ThreadPoolExecutor pool = (ThreadPoolExecutor) consumer("stubborn").getPool().executor();
        try {
            // the route ignores the interrupt and holds the only thread
            assertFatalMessage(run("stubborn", input, "a"), "Guardrail 'stubborn' timed out after 300 ms");
            // a queued call that timed out stays in the queue while the thread is held: it keeps its slot
            assertFatalMessage(run("stubborn", input, "b"), "Guardrail 'stubborn' timed out after 300 ms");
            for (int i = 0; i < 3; i++) {
                assertFatalMessage(run("stubborn", input, "c"), "Guardrail 'stubborn' was rejected (too many calls)");
            }
            assertThat(pool.getQueue()).hasSize(1);
        } finally {
            stubbornRelease.countDown();
        }
        await().atMost(10, TimeUnit.SECONDS).until(() -> consumer("stubborn").getPendingExchangesSize() == 0);
        assertThat(pool.getQueue()).isEmpty();
        // every slot is back once, also the one of the cancelled call the pool dropped from its queue
        AiGuardrailConsumer.Pool stubborn = consumer("stubborn").getPool();
        await().atMost(10, TimeUnit.SECONDS).until(() -> stubborn.slots().availablePermits() == stubborn.capacity());
        assertThat(run("stubborn", input, "d")).isInstanceOf(AiGuardrailResult.Success.class);
    }

    @Test
    void lateCallNeverStartsTheRoute() throws Exception {
        ExecutorService executor = Executors.newSingleThreadExecutor();
        try {
            AiGuardrailConsumer.Pool pool
                    = new AiGuardrailConsumer.Pool(executor, 1, new Semaphore(1), new Semaphore(1));
            AtomicBoolean called = new AtomicBoolean();
            // a free thread, but the deadline has passed
            Future<Object> future = pool.submit(() -> {
                called.set(true);
                return null;
            }, System.nanoTime() - 1);
            assertThatThrownBy(() -> future.get(10, TimeUnit.SECONDS))
                    .hasCauseInstanceOf(AiGuardrailConsumer.AdmissionTimeoutException.class);
            assertThat(called).isFalse();
            assertThat(pool.slots().availablePermits()).isEqualTo(1);
        } finally {
            executor.shutdownNow();
        }
    }

    @Test
    void slotIsFreeBeforeTheCallerSeesTheResult() throws Exception {
        ExecutorService executor = Executors.newSingleThreadExecutor();
        try {
            AtomicReference<Future<Object>> submitted = new AtomicReference<>();
            CountDownLatch go = new CountDownLatch(1);
            AtomicReference<Boolean> doneAtRelease = new AtomicReference<>();
            Semaphore slots = new Semaphore(1) {
                @Override
                public void release() {
                    doneAtRelease.set(submitted.get().isDone());
                    super.release();
                }
            };
            AiGuardrailConsumer.Pool pool = new AiGuardrailConsumer.Pool(executor, 1, slots, new Semaphore(1));
            submitted.set(pool.submit(() -> {
                awaitIgnoringInterrupts(go);
                return "ok";
            }, System.nanoTime() + TimeUnit.SECONDS.toNanos(10)));
            go.countDown();
            assertThat(submitted.get().get(10, TimeUnit.SECONDS)).isEqualTo("ok");
            // a next call right after the result is never rejected for a slot still held
            assertThat(doneAtRelease).hasValue(false);
            assertThat(slots.availablePermits()).isEqualTo(1);
        } finally {
            executor.shutdownNow();
        }
    }

    @Test
    void failedSubmissionReleasesTheSlot() {
        ThreadPoolExecutor executor = new ThreadPoolExecutor(
                1, 1, 0, TimeUnit.SECONDS, new LinkedBlockingQueue<>(), (r, e) -> {
                    throw new IllegalStateException("broken pool");
                });
        executor.shutdown();
        AiGuardrailConsumer.Pool pool = new AiGuardrailConsumer.Pool(executor, 1, new Semaphore(1), new Semaphore(1));
        assertThatThrownBy(() -> pool.submit(() -> null, System.nanoTime() + TimeUnit.SECONDS.toNanos(10)))
                .isInstanceOf(IllegalStateException.class);
        assertThat(pool.slots().availablePermits()).isEqualTo(1);
    }

    @Test
    void submissionFailingAfterQueueingReleasesTheSlotOnce() {
        // the pool queued the task, then failed (as when it cannot start a worker thread)
        AtomicReference<Runnable> queued = new AtomicReference<>();
        ExecutorService executor = new ThreadPoolExecutor(
                1, 1, 0, TimeUnit.SECONDS, new LinkedBlockingQueue<>()) {
            @Override
            public void execute(Runnable command) {
                queued.set(command);
                throw new OutOfMemoryError("unable to create native thread");
            }
        };
        try {
            AtomicBoolean called = new AtomicBoolean();
            AiGuardrailConsumer.Pool pool = new AiGuardrailConsumer.Pool(executor, 1, new Semaphore(1), new Semaphore(1));
            assertThatThrownBy(() -> pool.submit(() -> {
                called.set(true);
                return null;
            }, System.nanoTime() + TimeUnit.SECONDS.toNanos(10)))
                    .isInstanceOf(OutOfMemoryError.class);
            assertThat(pool.slots().availablePermits()).isEqualTo(1);
            // a worker takes the queued task later: it does not run the route, nor release the slot again
            queued.get().run();
            assertThat(called).isFalse();
            assertThat(pool.slots().availablePermits()).isEqualTo(1);
        } finally {
            executor.shutdownNow();
        }
    }

    @Test
    void queueTimeCountsIntoTheTimeout() throws Exception {
        CompletableFuture<AiGuardrailResult> first = CompletableFuture.supplyAsync(() -> run("queue-time", input, "a"));
        try {
            await().atMost(10, TimeUnit.SECONDS).until(() -> consumer("queue-time").getPendingExchangesSize() == 1);
            // queued behind the first call, which runs longer than the timeout: the queued call times out on time,
            // not once it reaches the route
            CompletableFuture<AiGuardrailResult> queued
                    = CompletableFuture.supplyAsync(() -> run("queue-time", input, "b"));
            assertFatalMessage(queued.get(5, TimeUnit.SECONDS), "Guardrail 'queue-time' timed out after 1000 ms");
            assertFatalMessage(first.get(10, TimeUnit.SECONDS), "Guardrail 'queue-time' timed out after 1000 ms");
        } finally {
            queueRelease.countDown();
        }
    }

    @Test
    void contextIsGivenAsProperties() {
        AiGuardrailRequest request = new AiGuardrailRequest("answer", "mem-1", "question", Map.of("user", "alice"));
        assertThat(AiGuardrailExecutor.execute(context, List.of("context"), output, request))
                .isEqualTo(new AiGuardrailResult.Rewrite("output|context|mem-1|question|alice|"));
    }

    @Test
    void failureLetsTheChainRunAndCollectsTheMessages() throws Exception {
        MockEndpoint after = getMockEndpoint("mock:after");
        after.expectedBodiesReceived("x-masked");
        AiGuardrailResult result = run("collect", input, "x");
        after.assertIsSatisfied();
        assertThat(result).isEqualTo(new AiGuardrailResult.Failure(
                List.of(new AiGuardrailResult.Failure.Rejection("blocker", "first"),
                        new AiGuardrailResult.Failure.Rejection("after", "second"))));
        assertThat(((AiGuardrailResult.Failure) result).message()).isEqualTo("first; second");
    }

    @Test
    void fatalStopsTheChain() throws Exception {
        MockEndpoint after = getMockEndpoint("mock:halt-after");
        after.expectedMessageCount(0);
        assertThat(run("halt", input, "x")).isEqualTo(new AiGuardrailResult.Fatal("halt-fatal", "stop", null));
        after.assertIsSatisfied();
    }

    @Test
    void retryStopsTheChainAndDropsTheEarlierFailures() throws Exception {
        MockEndpoint after = getMockEndpoint("mock:again-after");
        after.expectedMessageCount(0);
        assertThat(run("again", output, "x")).isEqualTo(new AiGuardrailResult.Retry("again-retry", "again", null));
        after.assertIsSatisfied();
    }

    @Test
    void retryAfterARewriteIsFatal() {
        assertThat(run("rewritten-retry", output, "x")).isEqualTo(new AiGuardrailResult.Fatal(
                "rewritten-retry", "Retry or reprompt is not allowed after a rewritten output", null));
    }

    @ParameterizedTest
    @ValueSource(strings = { "", " " })
    void retryWithABlankRepromptIsRejected(String reprompt) {
        // a blank reprompt would send an empty user message to the model
        assertThatThrownBy(() -> new AiGuardrailResult.Retry("g", "m", reprompt))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("The reprompt of guardrail 'g' is blank");
    }

    @ParameterizedTest
    @CsvSource({ "fatal, input", "pass, output" })
    void tagWithoutARouteOfTheTypeFailsClosed(String tag, AiGuardrailType type) {
        String message = "No " + type + " guardrail route for tag '" + tag + "'";
        assertFatalMessage(run(tag, type, "x"), message);
        assertThatThrownBy(() -> registry().validateTags(List.of(tag), type)).hasMessage(message);
    }

    @Test
    void validateTags() {
        assertThatThrownBy(() -> registry().validateTags(List.of("pass", "nope")))
                .isInstanceOf(IllegalStateException.class).hasMessageContaining("'nope'");
        assertThatThrownBy(() -> registry().validateTags(List.of("nope"), input))
                .isInstanceOf(IllegalStateException.class).hasMessageContaining("'nope'");
        // the untyped check accepts a tag of any type
        registry().validateTags(List.of("pass", "fatal"));
        registry().validateTags(List.of("mixed"), input);
        registry().validateTags(List.of("mixed"), output);
        assertThat(run("mixed", input, "x")).isInstanceOf(AiGuardrailResult.Success.class);
        assertThat(run("mixed", output, "x")).isInstanceOf(AiGuardrailResult.Success.class);
    }

    @Test
    void everyTagOfACallNeedsARouteOfTheType() {
        // "pass" has an input route, "fatal" has none: the input route of "pass" alone is not enough
        assertFatalMessage(AiGuardrailExecutor.execute(context, List.of("pass", "fatal"), input, AiGuardrailRequest.of("x")),
                "No input guardrail route for tag 'fatal'");
        assertThatThrownBy(() -> registry().validateTags(List.of("pass", "fatal"), input))
                .isInstanceOf(IllegalStateException.class);
    }

    @Test
    void stoppedRouteFailsClosed() throws Exception {
        context.getRouteController().stopRoute("pass");
        assertFatalMessage(run("pass", input, "x"), "Guardrail 'pass' is not running");
    }

    @Test
    void stoppedOrSuspendedRouteOfATagFailsClosedAndRunsAgainOnceRestarted() throws Exception {
        MockEndpoint pii = getMockEndpoint("mock:pii");
        pii.expectedMessageCount(1);
        context.getRouteController().stopRoute("toxicity");
        assertFatalMessage(run("multi", input, "x"), "Guardrail 'toxicity' is not running");
        // pii runs first (order=1) and passes, then the stopped toxicity is fatal
        pii.assertIsSatisfied();
        // the typed check still sees the stopped route: it is the call that fails
        registry().validateTags(List.of("multi"), input);
        context.getRouteController().startRoute("toxicity");
        assertThat(run("multi", input, "x")).isInstanceOf(AiGuardrailResult.Success.class);

        context.getRouteController().suspendRoute("toxicity");
        assertFatalMessage(run("multi", input, "x"), "Guardrail 'toxicity' is not running");
        context.getRouteController().resumeRoute("toxicity");
        assertThat(run("multi", input, "x")).isInstanceOf(AiGuardrailResult.Success.class);
    }

    @Test
    void removedRouteLeavesItsTags() throws Exception {
        MockEndpoint toxicity = getMockEndpoint("mock:toxicity");
        toxicity.expectedMessageCount(0);
        context.getRouteController().stopRoute("toxicity");
        assertThat(context.removeRoute("toxicity")).isTrue();
        // an explicit removal deregisters the route: the tag has one route left
        assertThat(run("multi", input, "x")).isInstanceOf(AiGuardrailResult.Success.class);
        toxicity.assertIsSatisfied();
        context.getRouteController().stopRoute("pii");
        context.removeRoute("pii");
        assertFatalMessage(run("multi", input, "x"), "No ai-guardrail route is registered under tag 'multi'");
    }

    @Test
    void queuedCallFailsClosedWhenTheRouteStops() throws Exception {
        AiGuardrailConsumer consumer = consumer("stopping");
        ThreadPoolExecutor pool = (ThreadPoolExecutor) consumer.getPool().executor();
        CompletableFuture<AiGuardrailResult> running = CompletableFuture.supplyAsync(() -> run("stopping", input, "a"));
        try {
            assertThat(stoppingEntered.await(10, TimeUnit.SECONDS)).isTrue();
            CompletableFuture<AiGuardrailResult> queued = CompletableFuture.supplyAsync(() -> run("stopping", input, "b"));
            await().atMost(10, TimeUnit.SECONDS).until(() -> !pool.getQueue().isEmpty());
            consumer.stop();
            // completed long before the 60 s timeout of the route
            assertFatalMessage(queued.get(10, TimeUnit.SECONDS), "Guardrail 'stopping' was stopped");
            assertThat(running.get(10, TimeUnit.SECONDS)).isInstanceOf(AiGuardrailResult.Fatal.class);
        } finally {
            stoppingRelease.countDown();
        }
    }

    @Test
    void gracefulStopLetsTheAdmittedCallFinishAndRefusesNewCalls() throws Exception {
        AiGuardrailConsumer consumer = consumer("draining");
        CompletableFuture<AiGuardrailResult> running = CompletableFuture.supplyAsync(() -> run("draining", input, "a"));
        try {
            assertThat(drainingEntered.await(10, TimeUnit.SECONDS)).isTrue();
            CompletableFuture<Void> stop = CompletableFuture.runAsync(() -> {
                try {
                    context.getRouteController().stopRoute("draining");
                } catch (Exception e) {
                    throw new IllegalStateException(e);
                }
            });
            // the stop waits for the admitted call, and new calls are fatal meanwhile
            await().atMost(10, TimeUnit.SECONDS).until(consumer::isShuttingDown);
            assertThat(consumer.getPendingExchangesSize()).isEqualTo(1);
            assertFatalMessage(run("draining", input, "b"), "Guardrail 'draining' is not running");
            assertThat(stop).isNotDone();

            drainingRelease.countDown();
            assertThat(running.get(10, TimeUnit.SECONDS)).isInstanceOf(AiGuardrailResult.Success.class);
            stop.get(30, TimeUnit.SECONDS);
        } finally {
            drainingRelease.countDown();
        }
    }

    @Test
    void abortedStopKeepsTheRouteRunning() throws Exception {
        CompletableFuture<AiGuardrailResult> running = CompletableFuture.supplyAsync(() -> run("draining", input, "a"));
        try {
            assertThat(drainingEntered.await(10, TimeUnit.SECONDS)).isTrue();
            // the stop times out on the admitted call and is aborted: the route stays started
            assertThat(context.getRouteController().stopRoute("draining", 1, TimeUnit.SECONDS, true)).isFalse();
            assertThat(context.getRouteController().getRouteStatus("draining").isStarted()).isTrue();
        } finally {
            drainingRelease.countDown();
        }
        assertThat(running.get(10, TimeUnit.SECONDS)).isInstanceOf(AiGuardrailResult.Success.class);
        assertThat(run("draining", input, "b")).isInstanceOf(AiGuardrailResult.Success.class);
    }

    @Test
    void gracefulContextStopAdmitsTheCallsOfTheInflightExchanges() throws Exception {
        AiGuardrailConsumer consumer = consumer("draining");
        CompletableFuture<AiGuardrailResult> running = CompletableFuture.supplyAsync(() -> run("draining", input, "a"));
        try {
            assertThat(drainingEntered.await(10, TimeUnit.SECONDS)).isTrue();
            CompletableFuture<Void> stop = CompletableFuture.runAsync(context::stop);
            // the context waits for the admitted call: an exchange still in flight can call the guardrail meanwhile
            await().atMost(10, TimeUnit.SECONDS).until(context::isStopping);
            CompletableFuture<AiGuardrailResult> late = CompletableFuture.supplyAsync(() -> run("draining", input, "b"));
            await().atMost(10, TimeUnit.SECONDS).until(() -> consumer.getPendingExchangesSize() == 2);
            assertThat(stop).isNotDone();

            drainingRelease.countDown();
            assertThat(running.get(10, TimeUnit.SECONDS)).isInstanceOf(AiGuardrailResult.Success.class);
            assertThat(late.get(10, TimeUnit.SECONDS)).isInstanceOf(AiGuardrailResult.Success.class);
            stop.get(30, TimeUnit.SECONDS);
            // once stopped, a call fails closed
            assertThat(run("draining", input, "c")).isInstanceOf(AiGuardrailResult.Fatal.class);
        } finally {
            drainingRelease.countDown();
        }
    }

    @Test
    void timeoutAcceptsADuration() {
        assertThat(context.getEndpoint("ai-guardrail:duration?type=input&tags=duration&timeout=2s", AiGuardrailEndpoint.class)
                .getConfiguration().getTimeout()).isEqualTo(2000);
        assertThat(context.getEndpoint("ai-guardrail:millis?type=input&tags=millis&timeout=1500", AiGuardrailEndpoint.class)
                .getConfiguration().getTimeout()).isEqualTo(1500);
    }

    @Test
    void producerIsNotSupported() {
        assertThatThrownBy(() -> context.getEndpoint("ai-guardrail:producer?type=input&tags=producer").createProducer())
                .isInstanceOf(UnsupportedOperationException.class)
                .hasMessageStartingWith("ai-guardrail does not support producer mode.");
    }

    @ParameterizedTest
    @CsvSource(quoteCharacter = '"', delimiter = '|', value = {
            "ai-guardrail:no-type?tags=x | Guardrail 'no-type' needs type=input or type=output",
            "ai-guardrail:no-tags?type=input&tags=, | Guardrail 'no-tags' needs at least one tag",
            "ai-guardrail:zero-timeout?type=input&tags=x&timeout=0 | timeout, concurrency and queueCapacity must be positive",
            "ai-guardrail:zero-concurrency?type=input&tags=x&concurrency=0 | timeout, concurrency and queueCapacity must be positive",
            "ai-guardrail:zero-queue?type=input&tags=x&queueCapacity=0 | timeout, concurrency and queueCapacity must be positive",
            "ai-guardrail:pass?type=output&tags=pass | Duplicate guardrail name 'pass' under tag 'pass'" })
    void startupFails(String uri, String message) {
        assertThatThrownBy(() -> context.addRoutes(new RouteBuilder() {
            @Override
            public void configure() {
                from(uri).log("x");
            }
        })).hasStackTraceContaining(message);
    }

    private AiGuardrailRegistry registry() {
        return AiGuardrailRegistry.getOrCreate(context);
    }

    private AiGuardrailConsumer consumer(String tag) {
        return registry().getGuardrails(List.of(tag), input).get(0).getConsumer();
    }

    private static void assertFatalMessage(AiGuardrailResult result, String message) {
        assertThat(result).isInstanceOf(AiGuardrailResult.Fatal.class);
        assertThat(((AiGuardrailResult.Fatal) result).message()).isEqualTo(message);
    }
}
