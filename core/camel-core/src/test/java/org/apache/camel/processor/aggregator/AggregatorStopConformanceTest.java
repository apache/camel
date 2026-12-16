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
package org.apache.camel.processor.aggregator;

import java.time.Duration;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;

import org.apache.camel.CamelContext;
import org.apache.camel.builder.RouteBuilder;
import org.apache.camel.impl.DefaultCamelContext;
import org.apache.camel.model.AggregateDefinition;
import org.apache.camel.processor.BodyInAggregatingStrategy;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

import static org.awaitility.Awaitility.await;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Conformance tests of the aggregator model of camel verify (see {@code design/verify.adoc}, CAMEL-28215) for what a
 * graceful stop waits for. {@code DefaultShutdownStrategy} counts the exchanges in flight per route, which only the
 * advice of the route adds to; the exchange of a completed group runs on the thread of the aggregator with a unit of
 * work of its own, so the stop does not count it. Only an aggregator with {@code forceCompletionOnStop} or
 * {@code completeAllOnStop} waits for the groups in progress ({@code doForceCompletionOnStop}); otherwise the shutdown
 * of the aggregator interrupts its thread ({@code shutdownNow} in {@code doShutdown}). The block of the route records
 * whether it was released or interrupted, and the tests check what it recorded. The one time window is in the
 * {@code forceCompletionOnStop} test: for two seconds the stop must still be waiting and the block not interrupted,
 * which is far longer than a stop that does not wait takes to interrupt it. When one of the tests fails after a change
 * to the aggregator or to the shutdown strategy, the aggregator model needs the same change.
 */
class AggregatorStopConformanceTest {

    private static final Duration WAIT = Duration.ofSeconds(20);

    private final CountDownLatch started = new CountDownLatch(1);
    private final CountDownLatch release = new CountDownLatch(1);
    private final AtomicBoolean finished = new AtomicBoolean();
    private final AtomicBoolean interrupted = new AtomicBoolean();
    private final ExecutorService stopper = Executors.newSingleThreadExecutor();
    private CamelContext context;

    @AfterEach
    void tearDown() {
        release.countDown();
        stopper.shutdownNow();
        if (context != null) {
            context.stop();
        }
    }

    /**
     * Aggregator model, stop: with the default options, the stop does not wait for the exchange of a group that is in
     * progress on the thread of the aggregator, and interrupts that thread, so that exchange is not done.
     */
    @Test
    void defaultStopDoesNotWaitForTheExchangeOfACompletedGroup() throws Exception {
        start(false);

        // the block is never released, so it ends only by an interrupt, or after WAIT when the stop waits for it
        context.stop();

        await().atMost(WAIT).untilTrue(interrupted);
        assertFalse(finished.get(), "the exchange of the group should not be done");
    }

    /**
     * Aggregator model, stop: with forceCompletionOnStop, the stop waits until the exchange of a group in progress on
     * the thread of the aggregator is done, and does not interrupt that thread.
     */
    @Test
    void forceCompletionOnStopWaitsForTheExchangeOfACompletedGroup() throws Exception {
        start(true);

        Future<?> stop = stopper.submit(context::stop);
        // a stop that did not wait would interrupt the block, as in the default case, well within this window
        await().during(Duration.ofSeconds(2)).atMost(Duration.ofSeconds(5))
                .until(() -> !stop.isDone() && !interrupted.get());

        release.countDown();
        stop.get(WAIT.toSeconds(), TimeUnit.SECONDS);
        assertTrue(finished.get(), "the exchange of the group should be done before the stop ends");
        assertFalse(interrupted.get(), "the stop should not interrupt the exchange of the group");
    }

    /**
     * Starts a route whose aggregator completes a group of two messages and whose block waits for the test to release
     * it, recording whether it was released or interrupted, sends the two messages, and waits until the exchange of the
     * group is in the block.
     */
    private void start(boolean forceCompletionOnStop) throws Exception {
        context = new DefaultCamelContext();
        context.getShutdownStrategy().setTimeout(30);
        context.addRoutes(new RouteBuilder() {
            @Override
            public void configure() {
                AggregateDefinition aggregate = from("direct:in").routeId("in")
                        .aggregate(constant(true), new BodyInAggregatingStrategy()).completionSize(2);
                if (forceCompletionOnStop) {
                    aggregate.forceCompletionOnStop();
                }
                aggregate.process(exchange -> {
                    started.countDown();
                    try {
                        if (release.await(WAIT.toSeconds(), TimeUnit.SECONDS)) {
                            finished.set(true);
                        }
                    } catch (InterruptedException e) {
                        interrupted.set(true);
                        throw e;
                    }
                });
            }
        });
        context.start();
        context.createProducerTemplate().sendBody("direct:in", "A");
        context.createProducerTemplate().sendBody("direct:in", "B");
        await().atMost(WAIT).until(() -> started.getCount() == 0);
    }
}
