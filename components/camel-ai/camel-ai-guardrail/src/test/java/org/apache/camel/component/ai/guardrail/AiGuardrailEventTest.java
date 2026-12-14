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

import java.lang.reflect.Field;
import java.lang.reflect.Modifier;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

import javax.management.MBeanServer;
import javax.management.ObjectName;

import org.apache.camel.ai.AiEvent;
import org.apache.camel.builder.RouteBuilder;
import org.apache.camel.component.ai.guardrail.AiGuardrailEvent.Reason;
import org.apache.camel.spi.CamelEvent;
import org.apache.camel.support.EventNotifierSupport;
import org.apache.camel.test.junit6.CamelTestSupport;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import static org.apache.camel.component.ai.guardrail.AiGuardrailConstants.MESSAGE;
import static org.apache.camel.component.ai.guardrail.AiGuardrailConstants.OUTCOME;
import static org.apache.camel.component.ai.guardrail.AiGuardrailConstants.REPROMPT;
import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;

class AiGuardrailEventTest extends CamelTestSupport {

    private static final String SECRET = "SECRET-4711";

    private final List<AiGuardrailEvent> events = new CopyOnWriteArrayList<>();
    private final CountDownLatch busyEntered = new CountDownLatch(1);
    private final CountDownLatch release = new CountDownLatch(1);

    AiGuardrailEventTest() {
        testConfigurationBuilder.withJMX(true);
    }

    @Override
    protected RouteBuilder createRouteBuilder() {
        return new RouteBuilder() {
            @Override
            public void configure() {
                from("ai-guardrail:pass?type=input&tags=pass").routeId("pass").log("checked")
                        .setHeader(OUTCOME, constant("success"));
                from("ai-guardrail:silent?type=input&tags=silent").routeId("silent").log("checked");
                from("ai-guardrail:upper?type=input&tags=rewrite").routeId("upper")
                        .setHeader(OUTCOME, constant("rewrite"))
                        .transform(body().convertToString().append("!"));
                // the message quotes the text: the event must not
                from("ai-guardrail:reject?type=input&tags=reject,pii").routeId("reject")
                        .setHeader(OUTCOME, constant("failure"))
                        .setHeader(MESSAGE, simple("found ${body}"));
                from("ai-guardrail:stop?type=output&tags=stop").routeId("stop")
                        .setHeader(OUTCOME, constant("fatal"))
                        .setHeader(MESSAGE, simple("fatal ${body}"));
                // the exception quotes the text: the event must not
                from("ai-guardrail:boom?type=output&tags=boom").routeId("boom")
                        .process(e -> {
                            throw new IllegalStateException("bad " + e.getMessage().getBody(String.class));
                        });
                // the outcome cannot be read: the call must still be counted and fire an event
                from("ai-guardrail:unreadable?type=input&tags=unreadable").routeId("unreadable")
                        .process(e -> e.getMessage().setHeader(OUTCOME, new Object() {
                            @Override
                            public String toString() {
                                throw new IllegalStateException("unreadable outcome");
                            }
                        }));
                from("ai-guardrail:again?type=output&tags=again").routeId("again")
                        .setHeader(OUTCOME, constant("retry"))
                        .setHeader(MESSAGE, simple("again ${body}"));
                from("ai-guardrail:reprompt?type=output&tags=reprompt").routeId("reprompt")
                        .setHeader(OUTCOME, constant("reprompt"))
                        .setHeader(REPROMPT, constant("Be short"));
                // a retry after a rewrite of the chain ends as fatal
                from("ai-guardrail:mask?type=output&tags=rewritten-retry&order=1").routeId("mask")
                        .setHeader(OUTCOME, constant("rewrite")).setBody(constant("masked"));
                from("ai-guardrail:retry-after-rewrite?type=output&tags=rewritten-retry&order=2")
                        .routeId("retry-after-rewrite")
                        .setHeader(OUTCOME, constant("retry"));
                from("ai-guardrail:mask-reprompt?type=output&tags=rewritten-reprompt&order=1").routeId("mask-reprompt")
                        .setHeader(OUTCOME, constant("rewrite")).setBody(constant("masked"));
                from("ai-guardrail:reprompt-after-rewrite?type=output&tags=rewritten-reprompt&order=2")
                        .routeId("reprompt-after-rewrite")
                        .setHeader(OUTCOME, constant("reprompt"))
                        .setHeader(REPROMPT, constant("Be short"));
                from("ai-guardrail:slow?type=input&tags=slow&timeout=100").routeId("slow")
                        .process(e -> release.await(10, TimeUnit.SECONDS));
                from("ai-guardrail:busy?type=input&tags=busy&concurrency=1&queueCapacity=1").routeId("busy")
                        .process(e -> {
                            busyEntered.countDown();
                            release.await(10, TimeUnit.SECONDS);
                        })
                        .setHeader(OUTCOME, constant("success"));
            }
        };
    }

    @BeforeEach
    void registerEventNotifier() {
        context.getManagementStrategy().addEventNotifier(new EventNotifierSupport() {
            @Override
            public void notify(CamelEvent event) {
                if (event instanceof AiGuardrailEvent guardrail) {
                    events.add(guardrail);
                }
            }
        });
    }

    // never leave the slow and busy routes blocked after a test
    @AfterEach
    void releaseBlockedRoutes() {
        release.countDown();
    }

    private AiGuardrailResult run(String tag, AiGuardrailType type) {
        return AiGuardrailExecutor.execute(context, List.of(tag), type, new AiGuardrailRequest(SECRET, null, null, null));
    }

    @Test
    void successAndRewriteFireNoEvent() {
        assertThat(run("pass", AiGuardrailType.input)).isInstanceOf(AiGuardrailResult.Success.class);
        assertThat(run("rewrite", AiGuardrailType.input)).isInstanceOf(AiGuardrailResult.Rewrite.class);
        assertThat(events).isEmpty();
    }

    @Test
    void failureFiresAnEventWithoutTheText() throws Exception {
        assertThat(run("pii", AiGuardrailType.input)).isInstanceOf(AiGuardrailResult.Failure.class);

        assertThat(events).hasSize(1);
        AiGuardrailEvent event = events.get(0);
        assertThat(event).isInstanceOf(AiEvent.class);
        assertThat(event.getType()).isEqualTo(CamelEvent.Type.Ai);
        assertThat(event.getProvider()).isEqualTo("ai-guardrail");
        assertThat(event.getGuardrailName()).isEqualTo("reject");
        assertThat(event.getTags()).containsExactly("reject", "pii");
        assertThat(event.getGuardrailType()).isEqualTo(AiGuardrailType.input);
        assertThat(event.getOutcome()).isEqualTo("failure");
        assertThat(event.getReason()).isEqualTo(Reason.FAILURE);
        assertNoText(event);
    }

    @Test
    void fatalOutcomeFiresAnEvent() throws Exception {
        assertThat(run("stop", AiGuardrailType.output)).isInstanceOf(AiGuardrailResult.Fatal.class);

        assertThat(events).singleElement().satisfies(e -> {
            assertThat(e.getGuardrailName()).isEqualTo("stop");
            assertThat(e.getGuardrailType()).isEqualTo(AiGuardrailType.output);
            assertThat(e.getOutcome()).isEqualTo("fatal");
            assertThat(e.getReason()).isEqualTo(Reason.FATAL);
        });
        assertNoText(events.get(0));
    }

    @Test
    void retryAndRepromptFireAnEventAndAreCounted() throws Exception {
        assertThat(run("again", AiGuardrailType.output)).isInstanceOf(AiGuardrailResult.Retry.class);
        assertThat(run("reprompt", AiGuardrailType.output)).isInstanceOf(AiGuardrailResult.Retry.class);
        assertThat(run("reprompt", AiGuardrailType.output)).isInstanceOf(AiGuardrailResult.Retry.class);

        assertThat(events).extracting(AiGuardrailEvent::getOutcome).containsExactly("retry", "reprompt", "reprompt");
        assertThat(events).extracting(AiGuardrailEvent::getReason)
                .containsExactly(Reason.RETRY, Reason.REPROMPT, Reason.REPROMPT);
        assertNoText(events.get(0));
        assertRetryCounters("again", 1, 0);
        assertRetryCounters("reprompt", 0, 2);
        assertCounters("reprompt", 2, 0, 0, 0, 0, 0, 0);

        guardrailConsumer("reprompt").resetCounters();
        assertRetryCounters("reprompt", 0, 0);
    }

    @Test
    void retryAfterARewriteIsCountedAndReportedAsFatal() throws Exception {
        assertThat(run("rewritten-retry", AiGuardrailType.output)).isInstanceOf(AiGuardrailResult.Fatal.class);

        assertThat(events).singleElement().satisfies(e -> {
            assertThat(e.getGuardrailName()).isEqualTo("retry-after-rewrite");
            assertThat(e.getOutcome()).isEqualTo("fatal");
            assertThat(e.getReason()).isEqualTo(Reason.RETRY);
        });
        assertRetryCounters("retry-after-rewrite", 0, 0);
        assertCounters("retry-after-rewrite", 1, 0, 0, 0, 1, 0, 0);
        assertCounters("mask", 1, 0, 1, 0, 0, 0, 0);
    }

    @Test
    void repromptAfterARewriteIsCountedAndReportedAsFatal() throws Exception {
        assertThat(run("rewritten-reprompt", AiGuardrailType.output)).isInstanceOf(AiGuardrailResult.Fatal.class);

        assertThat(events).singleElement().satisfies(e -> {
            assertThat(e.getGuardrailName()).isEqualTo("reprompt-after-rewrite");
            assertThat(e.getOutcome()).isEqualTo("fatal");
            assertThat(e.getReason()).isEqualTo(Reason.REPROMPT);
        });
        assertRetryCounters("reprompt-after-rewrite", 0, 0);
        assertCounters("reprompt-after-rewrite", 1, 0, 0, 0, 1, 0, 0);
        assertCounters("mask-reprompt", 1, 0, 1, 0, 0, 0, 0);
    }

    @Test
    void routeExceptionFiresAFatalEventWithoutTheException() throws Exception {
        AiGuardrailResult result = run("boom", AiGuardrailType.output);
        assertThat(((AiGuardrailResult.Fatal) result).cause()).hasMessageContaining(SECRET);

        assertThat(events).singleElement().satisfies(e -> {
            assertThat(e.getOutcome()).isEqualTo("fatal");
            assertThat(e.getReason()).isEqualTo(Reason.ROUTE_ERROR);
        });
        assertNoText(events.get(0));
    }

    @Test
    void noOutcomeFiresAFatalEvent() {
        assertThat(run("silent", AiGuardrailType.input)).isInstanceOf(AiGuardrailResult.Fatal.class);

        assertThat(events).singleElement().satisfies(e -> {
            assertThat(e.getOutcome()).isEqualTo("fatal");
            assertThat(e.getReason()).isEqualTo(Reason.NO_OUTCOME);
        });
    }

    @Test
    void tagWithoutRouteFiresAnEvent() {
        assertThat(run("pass", AiGuardrailType.output)).isInstanceOf(AiGuardrailResult.Fatal.class);

        assertThat(events).singleElement().satisfies(e -> {
            assertThat(e.getGuardrailName()).isNull();
            assertThat(e.getTags()).containsExactly("pass");
            assertThat(e.getGuardrailType()).isEqualTo(AiGuardrailType.output);
            assertThat(e.getReason()).isEqualTo(Reason.NO_ROUTE);
        });
    }

    @Test
    void nullTagsAreFatal() {
        AiGuardrailResult result = AiGuardrailExecutor.execute(context, null, AiGuardrailType.input,
                new AiGuardrailRequest(SECRET, null, null, null));

        assertThat(result).isInstanceOf(AiGuardrailResult.Fatal.class);
        assertThat(events).singleElement().satisfies(e -> {
            assertThat(e.getTags()).isEmpty();
            assertThat(e.getReason()).isEqualTo(Reason.NO_ROUTE);
        });
    }

    @Test
    void nullTagIsFatal() {
        AiGuardrailResult result = AiGuardrailExecutor.execute(context, Arrays.asList("pass", null), AiGuardrailType.input,
                new AiGuardrailRequest(SECRET, null, null, null));

        assertThat(result).isInstanceOf(AiGuardrailResult.Fatal.class);
        assertThat(events).singleElement().satisfies(e -> {
            assertThat(e.getTags()).containsExactly("pass", null);
            assertThat(e.getReason()).isEqualTo(Reason.NO_ROUTE);
        });
    }

    @Test
    void unexpectedErrorIsCountedAndFiresAnEvent() throws Exception {
        assertThat(run("unreadable", AiGuardrailType.input)).isInstanceOf(AiGuardrailResult.Fatal.class);

        assertCounters("unreadable", 1, 0, 0, 0, 1, 0, 0);
        assertThat(events).singleElement().extracting(AiGuardrailEvent::getReason).isEqualTo(Reason.ROUTE_ERROR);
    }

    @Test
    void countersCountEachResult() throws Exception {
        run("pass", AiGuardrailType.input);
        run("pass", AiGuardrailType.input);
        run("rewrite", AiGuardrailType.input);
        run("reject", AiGuardrailType.input);
        run("stop", AiGuardrailType.output);
        run("slow", AiGuardrailType.input);

        assertCounters("pass", 2, 2, 0, 0, 0, 0, 0);
        assertCounters("upper", 1, 0, 1, 0, 0, 0, 0);
        assertCounters("reject", 1, 0, 0, 1, 0, 0, 0);
        assertCounters("stop", 1, 0, 0, 0, 1, 0, 0);
        assertCounters("slow", 1, 0, 0, 0, 1, 1, 0);
        assertThat(events).extracting(AiGuardrailEvent::getReason).contains(Reason.TIMEOUT);
    }

    @Test
    void rejectedCallIsCounted() throws Exception {
        CompletableFuture<AiGuardrailResult> first = CompletableFuture.supplyAsync(() -> run("busy", AiGuardrailType.input));
        assertThat(busyEntered.await(10, TimeUnit.SECONDS)).isTrue();
        CompletableFuture<AiGuardrailResult> queued = CompletableFuture.supplyAsync(() -> run("busy", AiGuardrailType.input));
        AiGuardrailConsumer consumer = guardrailConsumer("busy");
        await().atMost(10, TimeUnit.SECONDS).until(() -> consumer.getPool().slots().availablePermits() == 0);
        try {
            assertThat(run("busy", AiGuardrailType.input)).isInstanceOf(AiGuardrailResult.Fatal.class);
        } finally {
            release.countDown();
        }
        assertThat(first.get(10, TimeUnit.SECONDS)).isInstanceOf(AiGuardrailResult.Success.class);
        assertThat(queued.get(10, TimeUnit.SECONDS)).isInstanceOf(AiGuardrailResult.Success.class);

        assertCounters("busy", 3, 2, 0, 0, 1, 0, 1);
        assertThat(events).singleElement().extracting(AiGuardrailEvent::getReason).isEqualTo(Reason.REJECTED);
    }

    @Test
    void resetCountersZeroesTheCounters() throws Exception {
        run("pass", AiGuardrailType.input);
        run("stop", AiGuardrailType.output);
        run("slow", AiGuardrailType.input);

        guardrailConsumer("pass").resetCounters();
        guardrailConsumer("stop").resetCounters();
        guardrailConsumer("slow").resetCounters();

        assertCounters("pass", 0, 0, 0, 0, 0, 0, 0);
        assertCounters("stop", 0, 0, 0, 0, 0, 0, 0);
        assertCounters("slow", 0, 0, 0, 0, 0, 0, 0);
    }

    private AiGuardrailConsumer guardrailConsumer(String routeId) {
        return (AiGuardrailConsumer) context.getRoute(routeId).getConsumer();
    }

    private void assertCounters(
            String routeId, long calls, long success, long rewrite, long failure, long fatal, long timeout, long rejected)
            throws Exception {
        AiGuardrailConsumer consumer = guardrailConsumer(routeId);
        assertThat(Map.of("calls", consumer.getCallCount(), "success", consumer.getSuccessCount(),
                "rewrite", consumer.getRewriteCount(), "failure", consumer.getFailureCount(),
                "fatal", consumer.getFatalCount(), "timeout", consumer.getTimeoutCount(),
                "rejected", consumer.getRejectedCount()))
                .as(routeId)
                .isEqualTo(Map.of("calls", calls, "success", success, "rewrite", rewrite, "failure", failure,
                        "fatal", fatal, "timeout", timeout, "rejected", rejected));

        // the same counters over JMX
        MBeanServer mbeanServer = context.getManagementStrategy().getManagementAgent().getMBeanServer();
        Set<ObjectName> names = mbeanServer.queryNames(new ObjectName(
                "org.apache.camel:context=" + context.getManagementName() + ",type=consumers,*"), null);
        ObjectName name = names.stream()
                .filter(n -> {
                    try {
                        return routeId.equals(mbeanServer.getAttribute(n, "RouteId"));
                    } catch (Exception e) {
                        return false;
                    }
                })
                .findFirst().orElseThrow();
        assertThat(mbeanServer.getAttribute(name, "CallCount")).as(routeId).isEqualTo(calls);
        assertThat(mbeanServer.getAttribute(name, "SuccessCount")).as(routeId).isEqualTo(success);
        assertThat(mbeanServer.getAttribute(name, "RewriteCount")).as(routeId).isEqualTo(rewrite);
        assertThat(mbeanServer.getAttribute(name, "FailureCount")).as(routeId).isEqualTo(failure);
        assertThat(mbeanServer.getAttribute(name, "FatalCount")).as(routeId).isEqualTo(fatal);
        assertThat(mbeanServer.getAttribute(name, "TimeoutCount")).as(routeId).isEqualTo(timeout);
        assertThat(mbeanServer.getAttribute(name, "RejectedCount")).as(routeId).isEqualTo(rejected);
    }

    private void assertRetryCounters(String routeId, long retry, long reprompt) throws Exception {
        AiGuardrailConsumer consumer = guardrailConsumer(routeId);
        assertThat(consumer.getRetryCount()).as(routeId).isEqualTo(retry);
        assertThat(consumer.getRepromptCount()).as(routeId).isEqualTo(reprompt);
        MBeanServer mbeanServer = context.getManagementStrategy().getManagementAgent().getMBeanServer();
        ObjectName name = mbeanServer.queryNames(new ObjectName(
                "org.apache.camel:context=" + context.getManagementName() + ",type=consumers,*"), null).stream()
                .filter(n -> {
                    try {
                        return routeId.equals(mbeanServer.getAttribute(n, "RouteId"));
                    } catch (Exception e) {
                        return false;
                    }
                })
                .findFirst().orElseThrow();
        assertThat(mbeanServer.getAttribute(name, "RetryCount")).as(routeId).isEqualTo(retry);
        assertThat(mbeanServer.getAttribute(name, "RepromptCount")).as(routeId).isEqualTo(reprompt);
    }

    // no field, nor the source, of the event holds the checked text
    private static void assertNoText(AiGuardrailEvent event) throws Exception {
        assertThat(String.valueOf(event.getSource())).doesNotContain(SECRET);
        assertThat(event.toString()).doesNotContain(SECRET);
        for (Class<?> c = event.getClass(); c != null; c = c.getSuperclass()) {
            for (Field field : c.getDeclaredFields()) {
                if (Modifier.isStatic(field.getModifiers()) || !field.trySetAccessible()) {
                    continue;
                }
                assertThat(String.valueOf(field.get(event))).as(field.getName()).doesNotContain(SECRET);
            }
        }
    }
}
