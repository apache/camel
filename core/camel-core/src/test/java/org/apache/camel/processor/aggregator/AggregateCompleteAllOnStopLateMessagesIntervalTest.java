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

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

import org.apache.camel.CamelContext;
import org.apache.camel.Exchange;
import org.apache.camel.Processor;
import org.apache.camel.ProducerTemplate;
import org.apache.camel.Service;
import org.apache.camel.ShutdownRunningTask;
import org.apache.camel.builder.RouteBuilder;
import org.apache.camel.component.mock.MockEndpoint;
import org.apache.camel.component.seda.SedaComponent;
import org.apache.camel.impl.DefaultCamelContext;
import org.apache.camel.model.AggregateDefinition;
import org.apache.camel.processor.BodyInAggregatingStrategy;
import org.apache.camel.spi.ShutdownAware;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;

import static org.apache.camel.builder.Builder.constant;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * completeAllOnStop with an interval or timeout completion, and an aggregator that sends to a seda route. A group that
 * forms during the wait of a graceful stop of the CamelContext is completed by the interval or the timeout during that
 * wait, while the seda route that reads the output still runs, so it is delivered. The stop must keep waiting for that
 * completion, and not end its wait once the route of the aggregator is idle: the prepare after the wait would complete
 * the group only after the seda route of the output has drained and stopped, and the group would be lost.
 */
public class AggregateCompleteAllOnStopLateMessagesIntervalTest {

    /**
     * The interval or timeout completion of the aggregator, and the value of CamelAggregatedCompletedBy it gives.
     */
    enum Completion {
        INTERVAL("interval"),
        TIMEOUT("timeout"),
        TIMEOUT_EXPRESSION("timeout");

        private final String completedBy;

        Completion(String completedBy) {
            this.completedBy = completedBy;
        }

        void applyTo(AggregateDefinition aggregate) {
            if (this == INTERVAL) {
                aggregate.completionInterval(2000);
            } else if (this == TIMEOUT) {
                aggregate.completionTimeout(2000);
            } else {
                aggregate.completionTimeout(constant(2000));
            }
        }
    }

    private CamelContext context;
    private ProducerTemplate template;
    private final List<String> routed = new CopyOnWriteArrayList<>();
    private final CountDownLatch entered = new CountDownLatch(1);
    private final CountDownLatch release = new CountDownLatch(1);
    private final ExecutorService stopper = Executors.newSingleThreadExecutor();

    @BeforeEach
    void setUp() {
        context = new DefaultCamelContext();
        // a stop that waits for the group runs out of time sooner than the default, and this leaves the interval or
        // timeout enough time on a loaded CI machine
        context.getShutdownStrategy().setTimeout(10);
        // the seda consumer threads check every 100 ms (not every second) whether they should stop
        context.getComponent("seda", SedaComponent.class).setDefaultPollTimeout(100);
        template = context.createProducerTemplate();
    }

    @AfterEach
    void tearDown() throws Exception {
        release.countDown();
        try {
            stopper.submit(context::stop).get(30, TimeUnit.SECONDS);
        } finally {
            stopper.shutdownNow();
        }
    }

    @ParameterizedTest
    @EnumSource(Completion.class)
    void groupFormedDuringTheStopIsCompletedByIntervalOrTimeout(Completion completion) throws Exception {
        Processor blocker = e -> {
            String body = e.getMessage().getBody(String.class);
            if ("X".equals(body)) {
                entered.countDown();
                if (!release.await(20, TimeUnit.SECONDS)) {
                    throw new IllegalStateException("not released");
                }
            }
            routed.add(body);
        };
        // its latch is counted down in the wait loop of the shutdown strategy, after all the services of the routes
        // were prepared: the test must not release X before that, or X reaches the aggregator while a prepare of it
        // is still to come, and its group is completed by force
        StopStarted stopStarted = new StopStarted(e -> {
        });
        context.addRoutes(new RouteBuilder() {
            @Override
            public void configure() {
                AggregateDefinition aggregate = from("seda:in").routeId("aggRoute").process(blocker)
                        .aggregate(header("id"), new BodyInAggregatingStrategy()).id("agg")
                        .completionSize(10).completeAllOnStop();
                completion.applyTo(aggregate);
                aggregate.process(stopStarted).to("seda:out");

                from("seda:out").routeId("outRoute").to("mock:out");
            }
        });
        context.start();
        MockEndpoint out = context.getEndpoint("mock:out", MockEndpoint.class);

        // X is in flight (blocked before the aggregator) when the stop starts, and A waits in the seda queue
        template.sendBodyAndHeader("seda:in", "X", "id", "k");
        assertTrue(entered.await(10, TimeUnit.SECONDS));
        template.sendBodyAndHeader("seda:in", "A", "id", "k");

        Future<?> stop = stopper.submit(context::stop);
        assertTrue(stopStarted.latch.await(10, TimeUnit.SECONDS));
        release.countDown();
        stop.get(20, TimeUnit.SECONDS);

        assertEquals(List.of("X", "A"), routed, "X and A should have reached the aggregator before the stop ended");
        if (completion == Completion.INTERVAL) {
            // the interval completes every group on each tick, whatever its age, so a tick between X and A reaching
            // the aggregator gives two exchanges, X and then A: check the bodies across all the exchanges
            List<String> bodies = new ArrayList<>();
            for (Exchange received : out.getReceivedExchanges()) {
                assertEquals(completion.completedBy, received.getProperty(Exchange.AGGREGATED_COMPLETED_BY));
                bodies.addAll(List.of(received.getMessage().getBody(String.class).split("\\+")));
            }
            bodies.sort(null);
            assertEquals(List.of("A", "X"), bodies, "the group should reach the seda route of the output");
        } else {
            // the timeout counts from the last update of the group, so X and A are in one group
            assertEquals(1, out.getReceivedExchanges().size(), "the group should reach the seda route of the output");
            Exchange received = out.getReceivedExchanges().get(0);
            assertEquals("X+A", received.getMessage().getBody(String.class));
            assertEquals(completion.completedBy, received.getProperty(Exchange.AGGREGATED_COMPLETED_BY));
        }
        assertFalse(context.getShutdownStrategy().isTimeoutOccurred(),
                "the stop should drain within the shutdown timeout");
    }

    /**
     * The group completed during the wait of the stop is still being sent to the rest of the route (a step after the
     * aggregator holds it) when the aggregator has no group left in the repository, and the route of the aggregator is
     * idle. The stop must keep waiting until the group has been sent, and not stop the seda route of the output (which
     * would lose the group) while it is held. The step releases the group only in the second iteration of the wait loop
     * after it holds the group, so a stop that ends its wait at once loses the group, whatever the speed of the
     * machine.
     */
    @Test
    void stopWaitsForTheCompletedGroupStillBeingSent() throws Exception {
        Processor blocker = e -> {
            String body = e.getMessage().getBody(String.class);
            if ("X".equals(body)) {
                entered.countDown();
                if (!release.await(20, TimeUnit.SECONDS)) {
                    throw new IllegalStateException("not released");
                }
            }
        };
        StopStarted stopStarted = new StopStarted(e -> {
        });
        HoldCompletedGroup hold = new HoldCompletedGroup();
        context.addRoutes(new RouteBuilder() {
            @Override
            public void configure() {
                from("seda:in").routeId("aggRoute").process(blocker)
                        .aggregate(header("id"), new BodyInAggregatingStrategy()).id("agg")
                        .completionSize(10).completionTimeout(1000).completeAllOnStop()
                        .process(stopStarted).process(hold).to("seda:out");

                from("seda:out").routeId("outRoute").to("mock:out");
            }
        });
        context.start();
        MockEndpoint out = context.getEndpoint("mock:out", MockEndpoint.class);

        // X is in flight (blocked before the aggregator) when the stop starts, so its group forms during the wait
        template.sendBodyAndHeader("seda:in", "X", "id", "k");
        assertTrue(entered.await(10, TimeUnit.SECONDS));

        Future<?> stop = stopper.submit(context::stop);
        assertTrue(stopStarted.latch.await(10, TimeUnit.SECONDS));
        release.countDown();
        stop.get(30, TimeUnit.SECONDS);

        assertTrue(hold.held.await(0, TimeUnit.SECONDS), "the completed group should have reached the step that holds it");
        assertEquals(1, out.getReceivedExchanges().size(), "the group should reach the seda route of the output");
        Exchange received = out.getReceivedExchanges().get(0);
        assertEquals("X", received.getMessage().getBody(String.class));
        assertEquals("timeout", received.getProperty(Exchange.AGGREGATED_COMPLETED_BY));
        assertFalse(context.getShutdownStrategy().isTimeoutOccurred(),
                "the stop should drain within the shutdown timeout");
    }

    /**
     * A step after the aggregator that holds the aggregated exchange until the wait loop of the shutdown strategy has
     * gone through a second iteration since it holds the exchange. The strategy polls a service several times in one
     * iteration (it is a child of several services of the route) and sleeps one second between two iterations, so only
     * a poll at least half a second after the previous counted one is a new iteration. It reports no pending exchange
     * itself: the exchange it holds is not in flight in the route, as the aggregator sends it from its own thread.
     */
    private static final class HoldCompletedGroup implements Processor, Service, ShutdownAware {

        private final CountDownLatch held = new CountDownLatch(1);
        private final CountDownLatch released = new CountDownLatch(1);
        private final AtomicInteger iterations = new AtomicInteger();
        private long lastIteration;

        @Override
        public void process(Exchange exchange) throws Exception {
            held.countDown();
            // the fallback only ends the wait of a stop that did not poll again, so the test fails instead of hanging
            released.await(15, TimeUnit.SECONDS);
        }

        @Override
        public void prepareShutdown(boolean suspendOnly, boolean forced) {
        }

        @Override
        public boolean deferShutdown(ShutdownRunningTask shutdownRunningTask) {
            return false;
        }

        @Override
        public synchronized int getPendingExchangesSize() {
            long now = System.nanoTime();
            if (held.getCount() == 0 && (iterations.get() == 0 || now - lastIteration > TimeUnit.MILLISECONDS.toNanos(500))) {
                lastIteration = now;
                if (iterations.incrementAndGet() >= 2) {
                    released.countDown();
                }
            }
            return 0;
        }

        @Override
        public void start() {
        }

        @Override
        public void stop() {
        }
    }

    /**
     * A step of the route that tells the test that the stop has reached the wait loop of the shutdown strategy. The
     * strategy calls {@link ShutdownAware#getPendingExchangesSize()} only in that loop, after it has prepared all the
     * services of the routes (and each of them more than once), so from then on the aggregator no longer completes the
     * groups by force when it is prepared, and the test can release X.
     */
    private static final class StopStarted implements Processor, Service, ShutdownAware {

        private final Processor processor;
        private final CountDownLatch latch = new CountDownLatch(1);

        StopStarted(Processor processor) {
            this.processor = processor;
        }

        @Override
        public void process(Exchange exchange) throws Exception {
            processor.process(exchange);
        }

        @Override
        public void prepareShutdown(boolean suspendOnly, boolean forced) {
        }

        @Override
        public boolean deferShutdown(ShutdownRunningTask shutdownRunningTask) {
            return false;
        }

        @Override
        public int getPendingExchangesSize() {
            // called in the wait loop, after all services of the routes were prepared: only then may X reach the aggregator
            latch.countDown();
            return 0;
        }

        @Override
        public void start() {
        }

        @Override
        public void stop() {
        }
    }
}
