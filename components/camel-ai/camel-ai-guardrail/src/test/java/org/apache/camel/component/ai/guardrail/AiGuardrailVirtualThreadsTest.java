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
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;

import org.apache.camel.builder.RouteBuilder;
import org.apache.camel.test.junit6.CamelTestSupport;
import org.apache.camel.util.concurrent.ThreadType;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.parallel.Isolated;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;

/**
 * With virtual threads the Camel pool is one thread per task: the guardrail must still bound the calls by its own
 * admission, and a call must never wait for the pool outside of its timeout. The pool is virtual for a concurrency
 * above 1 only.
 */
@Isolated
class AiGuardrailVirtualThreadsTest extends CamelTestSupport {

    private static final String VIRTUAL_THREADS_PROPERTY = "camel.threads.virtual.enabled";
    private static String previousVirtualThreadsProperty;

    private final CountDownLatch release = new CountDownLatch(1);
    private final AtomicInteger running = new AtomicInteger();
    private final AtomicInteger maxRunning = new AtomicInteger();
    private final AtomicBoolean virtual = new AtomicBoolean(true);

    @BeforeAll
    static void enableVirtualThreads() throws Exception {
        previousVirtualThreadsProperty = System.getProperty(VIRTUAL_THREADS_PROPERTY);
        System.setProperty(VIRTUAL_THREADS_PROPERTY, "true");
        resetThreadType();
    }

    @AfterAll
    static void restoreVirtualThreads() throws Exception {
        if (previousVirtualThreadsProperty == null) {
            System.clearProperty(VIRTUAL_THREADS_PROPERTY);
        } else {
            System.setProperty(VIRTUAL_THREADS_PROPERTY, previousVirtualThreadsProperty);
        }
        resetThreadType();
    }

    private static void resetThreadType() throws Exception {
        Field field = ThreadType.class.getDeclaredField("current");
        field.setAccessible(true);
        field.set(null, null);
    }

    @Override
    protected RouteBuilder createRouteBuilder() {
        return new RouteBuilder() {
            @Override
            public void configure() {
                // a route that ignores the interrupt of the caller that gave up, as a blocking client call can
                from("ai-guardrail:stubborn?type=input&tags=stubborn&concurrency=2&queueCapacity=1&timeout=2000")
                        .process(e -> {
                            virtual.compareAndSet(true, Thread.currentThread().isVirtual());
                            maxRunning.accumulateAndGet(running.incrementAndGet(), Math::max);
                            try {
                                awaitIgnoringInterrupts();
                            } finally {
                                running.decrementAndGet();
                            }
                        })
                        .setHeader(AiGuardrailConstants.OUTCOME, constant("success"));
            }
        };
    }

    private void awaitIgnoringInterrupts() {
        long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(20);
        while (release.getCount() > 0 && System.nanoTime() < deadline) {
            try {
                release.await(deadline - System.nanoTime(), TimeUnit.NANOSECONDS);
            } catch (InterruptedException e) {
                // ignored on purpose
            }
        }
    }

    private Timed run() {
        long start = System.nanoTime();
        AiGuardrailResult result = AiGuardrailExecutor.execute(
                context, List.of("stubborn"), AiGuardrailType.input, AiGuardrailRequest.of("q"));
        return new Timed(result, TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - start));
    }

    private record Timed(AiGuardrailResult result, long millis) {
        String message() {
            return result instanceof AiGuardrailResult.Fatal fatal ? fatal.message() : String.valueOf(result);
        }
    }

    @Test
    void timedOutCallKeepsItsSlotAndNoCallWaitsBeyondItsTimeout() throws Exception {
        try {
            // time out, but the route ignores the interrupt and still runs them
            List<CompletableFuture<Timed>> stubborn
                    = List.of(CompletableFuture.supplyAsync(this::run), CompletableFuture.supplyAsync(this::run));
            for (CompletableFuture<Timed> call : stubborn) {
                assertThat(call.get(20, TimeUnit.SECONDS).message()).isEqualTo("Guardrail 'stubborn' timed out after 2000 ms");
            }
            assertThat(running).hasValue(2);
            List<CompletableFuture<Timed>> calls = new ArrayList<>();
            for (int i = 0; i < 2; i++) {
                calls.add(CompletableFuture.supplyAsync(this::run));
            }
            List<String> messages = new ArrayList<>();
            for (CompletableFuture<Timed> call : calls) {
                Timed timed = call.get(20, TimeUnit.SECONDS);
                messages.add(timed.message());
                // the wait for a free slot or thread is part of the timeout (2 s): well below the 20 s the route
                // blocks, with room for a loaded CI machine
                assertThat(timed.millis()).as(timed.message()).isLessThan(10_000);
            }
            // the still running calls keep their slots: one call queues and times out, the other one is rejected
            assertThat(messages).containsExactlyInAnyOrder(
                    "Guardrail 'stubborn' timed out after 2000 ms", "Guardrail 'stubborn' was rejected (too many calls)");
            assertThat(maxRunning).hasValue(2);
            assertThat(virtual).as("the route ran on virtual threads").isTrue();
        } finally {
            release.countDown();
        }
        await().atMost(10, TimeUnit.SECONDS).untilAsserted(() -> assertThat(running).hasValue(0));
    }
}
