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
import java.util.List;
import java.util.Queue;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

import org.apache.camel.CamelContext;
import org.apache.camel.ContextTestSupport;
import org.apache.camel.Exchange;
import org.apache.camel.Processor;
import org.apache.camel.builder.AggregationStrategies;
import org.apache.camel.builder.RouteBuilder;
import org.apache.camel.component.log.ConsumingAppender;
import org.apache.camel.component.mock.MockEndpoint;
import org.apache.camel.processor.aggregate.DefaultAggregateController;
import org.apache.camel.util.StringHelper;
import org.apache.logging.log4j.Level;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.core.Appender;
import org.apache.logging.log4j.core.LoggerContext;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.parallel.ResourceLock;

import static org.awaitility.Awaitility.await;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * CAMEL-29017: the wait of a graceful shutdown reads the inflight and pending exchanges of each of its routes, one
 * after the other. A pass that has read a message as inflight does not end the wait. This holds also when the exchange
 * ends later in that pass and leaves a pending exchange behind.
 * <p>
 * Each test holds its message in a step of a route, and then stops the CamelContext. The inflight repository of the
 * CamelContext is a subclass of {@link DefaultInflightRepository}. Each pass reads the route {@code last} after the
 * other routes. The first read of {@code last} releases the step and waits up to 10 seconds for the removal of the
 * message. The second read runs a task of the test.
 */
@ResourceLock(DefaultShutdownStrategyBlockedConsumerTest.SHUTDOWN_STRATEGY_LOGGER_LOCK)
public class ShutdownWaitPendingExchangeTest extends ContextTestSupport {

    private static final String SHUTDOWN_LOGGER = DefaultShutdownStrategy.class.getName();

    private final PassInflightRepository repository = new PassInflightRepository();
    private final Queue<String> messages = new ConcurrentLinkedQueue<>();
    // what a failed test still holds: the clean-up lets it go before the tearDown of the support class
    private final List<Runnable> letGo = new ArrayList<>();
    private Appender appender;

    @Override
    public boolean isUseRouteBuilder() {
        return false;
    }

    @Override
    protected int getShutdownTimeout() {
        // above the 10 seconds that the first pass waits at most for the removal of the message
        return 30;
    }

    @Override
    protected CamelContext createCamelContext() throws Exception {
        CamelContext answer = super.createCamelContext();
        answer.setInflightRepository(repository);
        return answer;
    }

    @AfterEach
    public void letGoAndRemoveAppender() {
        letGo.forEach(Runnable::run);
        LoggerContext ctx = (LoggerContext) LogManager.getContext(false);
        ctx.getConfiguration().removeLogger(SHUTDOWN_LOGGER);
        ctx.updateLoggers();
        if (appender != null) {
            appender.stop();
        }
    }

    /**
     * The step holds the message before an aggregator with completeAllOnStop. Without a completion timeout or interval,
     * the wait does not count an open group of an idle route. So the aggregator has a completion timeout of 60 seconds,
     * above the timeout of the shutdown of 30 seconds. The task of the second pass asks the aggregator to complete the
     * group, and the test checks the result.
     */
    @Test
    public void theWaitGoesOnForAGroupOfAnAggregator() throws Exception {
        Hold hold = newHold();
        DefaultAggregateController controller = new DefaultAggregateController();
        AtomicInteger completed = new AtomicInteger();
        context.addRoutes(new RouteBuilder() {
            @Override
            public void configure() {
                from("direct:last").routeId("last").startupOrder(1).to("mock:last");

                from("seda:in").routeId("pendingAggregate").startupOrder(2)
                        .process(hold)
                        .aggregate(header("id"), AggregationStrategies.useLatest()).aggregateController(controller)
                        .completionTimeout(60000).completeAllOnStop()
                        .to("seda:out");

                from("seda:out").routeId("afterAggregate").startupOrder(3).to("mock:out");
            }
        });

        // each pass reads the routes afterAggregate, pendingAggregate and last
        sendStopAndCheck(hold, () -> completed.set(controller.forceCompletionOfGroup("k")), "pendingAggregate", "mock:out");
        assertEquals(1, completed.get(), "the task of the second pass should complete the group");
    }

    /**
     * The step holds the message before a Wire Tap with a thread pool of the test. The Wire Tap EIP counts the tapped
     * message as pending from the submit to that pool. A task of the pool does not run before the task of the second
     * pass opens the gate.
     */
    @Test
    public void theWaitGoesOnForATappedMessage() throws Exception {
        Hold hold = newHold();
        GatedPool pool = newGatedPool();
        context.addRoutes(new RouteBuilder() {
            @Override
            public void configure() {
                from("direct:last").routeId("last").startupOrder(1).to("mock:last");

                from("seda:in").routeId("pendingWireTap").startupOrder(2)
                        .process(hold)
                        .wireTap("mock:tapped").executorService(pool)
                        .to("mock:main");
            }
        });

        // each pass reads the routes pendingWireTap and last
        sendStopAndCheck(hold, pool::open, "pendingWireTap", "mock:tapped");
    }

    /**
     * The step holds the message in a route with an onCompletion that has a thread pool of the test. The onCompletion
     * runs only for a message without a failure, so a failure at the step makes no task. It counts its task as pending
     * from the submit to that pool. A task of the pool does not run before the task of the second pass opens the gate.
     */
    @Test
    public void theWaitGoesOnForATaskOfAnOnCompletion() throws Exception {
        Hold hold = newHold();
        GatedPool pool = newGatedPool();
        context.addRoutes(new RouteBuilder() {
            @Override
            public void configure() {
                from("direct:last").routeId("last").startupOrder(1).to("mock:last");

                from("seda:in").routeId("pendingOnCompletion").startupOrder(2)
                        .onCompletion().onCompleteOnly().executorService(pool).to("mock:completed").end()
                        .process(hold)
                        .to("mock:main");
            }
        });

        // each pass reads the routes pendingOnCompletion and last
        sendStopAndCheck(hold, pool::open, "pendingOnCompletion", "mock:completed");
    }

    private void sendStopAndCheck(Hold hold, Runnable atTheSecondPass, String routeId, String mockUri) {
        context.start();
        MockEndpoint mock = getMockEndpoint(mockUri);

        template.sendBodyAndHeader("seda:in", "X", "id", "k");
        await().atMost(10, TimeUnit.SECONDS).until(() -> hold.exchange != null);

        repository.arm(hold, atTheSecondPass);
        appender = ConsumingAppender.newAppender(SHUTDOWN_LOGGER, "ShutdownWaitPendingExchangeTest", Level.INFO,
                event -> messages.add(event.getMessage().getFormattedMessage()));

        context.stop();
        // read at once, before the clean-up lets anything go that the stop has left behind
        List<Exchange> received = List.copyOf(mock.getReceivedExchanges());
        boolean timeout = context.getShutdownStrategy().isTimeoutOccurred();
        int passes = repository.passes.get();

        assertNull(repository.failure, "the test did not control the moment");
        assertEquals(1, received.size(), "the mock endpoint should have the message when the stop returns");
        assertEquals("X", received.get(0).getMessage().getBody(String.class));
        assertFalse(timeout, "the stop should end without a timeout");
        assertTrue(passes >= 2, "the wait should go on after the first pass, passes: " + passes);

        // other tests may log to the same logger meanwhile, so only the lines with this route alone are checked
        String alone = " Inflights per route: [" + routeId + " = ";
        List<String> lines = messages.stream()
                .filter(m -> m.startsWith("Waiting as there are still") && m.contains(alone))
                .toList();
        // the first pass must count the message in its route, and a later pass the pending exchange
        assertTrue(lines.size() >= 2, "the wait should log at least two lines with this route alone: " + messages);
        assertTrue(lines.get(0).contains(alone + "1]"), "the first line should count one message: " + lines);
        for (String line : lines) {
            // the list has this route alone, so the total of the line must be its count, also in the first pass
            String count = StringHelper.between(line, alone, "]");
            String total = StringHelper.between(line, "still ", " inflight");
            assertEquals(count, total, line);
        }
    }

    private Hold newHold() {
        Hold hold = new Hold();
        letGo.add(hold.release::countDown);
        return hold;
    }

    private GatedPool newGatedPool() {
        GatedPool pool = new GatedPool();
        // a task that still waits for the gate is dropped
        letGo.add(pool::shutdownNow);
        return pool;
    }

    /**
     * A step of a route that holds a message until the test releases it. After 30 seconds without a release, the step
     * fails the message.
     */
    private static final class Hold implements Processor {

        private final CountDownLatch release = new CountDownLatch(1);
        private volatile Exchange exchange;

        @Override
        public void process(Exchange exchange) throws Exception {
            this.exchange = exchange;
            if (!release.await(30, TimeUnit.SECONDS)) {
                throw new IllegalStateException("the step that holds the message was not released");
            }
        }
    }

    /**
     * A thread pool with one thread. A submitted task waits up to 60 seconds for the gate, and it runs only if the gate
     * opens.
     */
    private static final class GatedPool extends ThreadPoolExecutor {

        private final CountDownLatch open = new CountDownLatch(1);

        GatedPool() {
            super(1, 1, 0L, TimeUnit.MILLISECONDS, new LinkedBlockingQueue<>());
        }

        void open() {
            open.countDown();
        }

        @Override
        public void execute(Runnable command) {
            super.execute(() -> {
                try {
                    if (open.await(60, TimeUnit.SECONDS)) {
                        command.run();
                    }
                } catch (InterruptedException e) {
                    // the wait for the gate was interrupted: the task is dropped
                    Thread.currentThread().interrupt();
                }
            });
        }
    }

    /**
     * An inflight repository that acts, once the test has armed it, when a pass of the wait reads the inflight
     * exchanges of the route {@code last}. In the first pass it releases the step that holds the message, and it waits
     * up to 10 seconds until the message has left it. In the second pass it runs the task of the test.
     */
    private static final class PassInflightRepository extends DefaultInflightRepository {

        private final CountDownLatch removed = new CountDownLatch(1);
        private final AtomicInteger passes = new AtomicInteger();
        // the step with the held message and the task of the second pass, from the moment the test arms the repository
        private volatile Hold hold;
        private volatile Runnable atTheSecondPass;
        private volatile String failure;

        void arm(Hold hold, Runnable atTheSecondPass) {
            this.atTheSecondPass = atTheSecondPass;
            this.hold = hold;
        }

        @Override
        public void remove(Exchange exchange) {
            super.remove(exchange);
            Hold armed = hold;
            if (armed != null && exchange == armed.exchange) {
                removed.countDown();
            }
        }

        @Override
        public int size(String routeId) {
            Hold armed = hold;
            if (armed != null && "last".equals(routeId)) {
                int pass = passes.incrementAndGet();
                if (pass == 1) {
                    letGoAndAwaitRemoval(armed);
                } else if (pass == 2) {
                    atTheSecondPass.run();
                }
            }
            return super.size(routeId);
        }

        private void letGoAndAwaitRemoval(Hold armed) {
            armed.release.countDown();
            try {
                if (!removed.await(10, TimeUnit.SECONDS)) {
                    failure = "the message did not leave the inflight repository";
                }
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                failure = "the wait for the message was interrupted";
            }
        }
    }
}
