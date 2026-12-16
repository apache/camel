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
import java.util.List;
import java.util.Set;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.function.Consumer;

import org.apache.camel.CamelContext;
import org.apache.camel.Exchange;
import org.apache.camel.Processor;
import org.apache.camel.ProducerTemplate;
import org.apache.camel.Service;
import org.apache.camel.builder.RouteBuilder;
import org.apache.camel.component.seda.SedaComponent;
import org.apache.camel.impl.DefaultCamelContext;
import org.apache.camel.model.AggregateDefinition;
import org.apache.camel.processor.BodyInAggregatingStrategy;
import org.apache.camel.processor.aggregate.AggregateProcessor;
import org.apache.camel.processor.aggregate.MemoryAggregationRepository;
import org.apache.camel.spi.AggregationRepository;
import org.apache.camel.spi.InMemoryStrategy;
import org.apache.camel.spi.OptimisticLockingAggregationRepository;
import org.apache.camel.spi.ShutdownPrepared;
import org.apache.camel.support.KeyValueAggregationRepository;
import org.apache.camel.support.MemoryKeyValueRepository;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Order;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.parallel.Execution;
import org.junit.jupiter.api.parallel.ExecutionMode;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.params.provider.ValueSource;

import static org.awaitility.Awaitility.await;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Conformance tests of the aggregator model of camel verify (see {@code design/verify.adoc}, CAMEL-28215): each test
 * drives the aggregator through one step of the model and checks the outcome the model gives for it. When one of them
 * fails after a change to the aggregator or its repositories, the aggregator model needs the same change. The crash
 * step is in {@link AggregatorCrashConformanceTest}.
 * <p>
 * Each test has its own CamelContext and records each completed group as its body and how it was completed.
 */
@Order(1)
@Execution(ExecutionMode.CONCURRENT)
class AggregatorConformanceTest {

    private static final Duration WAIT = Duration.ofSeconds(10);

    /**
     * The stop options of the aggregator.
     */
    enum StopOption {
        NONE,
        FORCE_COMPLETION_ON_STOP,
        COMPLETE_ALL_ON_STOP;

        void applyTo(AggregateDefinition aggregate) {
            if (this == FORCE_COMPLETION_ON_STOP) {
                aggregate.forceCompletionOnStop();
            } else if (this == COMPLETE_ALL_ON_STOP) {
                aggregate.completeAllOnStop();
            }
        }
    }

    private CamelContext context;
    private ProducerTemplate template;
    private final List<String> completed = new CopyOnWriteArrayList<>();
    private final CountDownLatch entered = new CountDownLatch(1);
    private final CountDownLatch release = new CountDownLatch(1);
    // the stops of the CamelContext run on their own thread, as the tests wait on them
    private final ExecutorService stopper = Executors.newSingleThreadExecutor();

    @BeforeEach
    void setUp() {
        context = new DefaultCamelContext();
        // a graceful stop that does not end is a failure of the test, not a wait of 45 seconds
        context.getShutdownStrategy().setTimeout(10);
        // the seda consumer threads check every 100 ms (not every second) whether they should stop
        context.getComponent("seda", SedaComponent.class).setDefaultPollTimeout(100);
        template = context.createProducerTemplate();
    }

    @AfterEach
    void tearDown() throws Exception {
        release.countDown();
        try {
            // bounded, so that a stop that does not end fails the test instead of the test run of the module
            stopper.submit(context::stop).get(30, TimeUnit.SECONDS);
        } finally {
            stopper.shutdownNow();
        }
    }

    /**
     * Aggregator model, size completion: the group stays in the repository until it has completionSize messages, and is
     * then completed (by "size") and removed from the repository.
     */
    @Test
    void completionSizeCompletesTheGroupWhenItHasThatManyMessages() throws Exception {
        addAggregateRoute("direct:in", a -> a.completionSize(3));
        context.start();

        send("direct:in", "k", "A", "B");
        assertEquals(Set.of("k"), repository().getKeys());
        assertEquals(List.of(), completed);

        send("direct:in", "k", "C");
        awaitCompleted(List.of("A+B+C by size"));
        assertTrue(repository().getKeys().isEmpty());
    }

    /**
     * Aggregator model, interval completion: every group in the repository is completed (by "interval") when the
     * interval comes, at any moment from the point of view of the messages. The interval is long enough that the
     * messages, sent right after the start, are all in their groups before it comes.
     */
    @Test
    void completionIntervalCompletesEveryGroup() throws Exception {
        addAggregateRoute("direct:in", a -> a.completionInterval(3000));
        context.start();

        send("direct:in", "k1", "A", "B");
        send("direct:in", "k2", "C");

        await().atMost(WAIT).until(() -> completed.size() == 2);
        assertEquals(Set.of("A+B by interval", "C by interval"), Set.copyOf(completed));
        assertTrue(repository().getKeys().isEmpty());
    }

    /**
     * Aggregator model, timeout completion: a group that gets no new message within completionTimeout is completed (by
     * "timeout") and removed from the repository.
     */
    @Test
    void completionTimeoutCompletesAGroupWithoutNewMessages() throws Exception {
        addAggregateRoute("direct:in", a -> a.completionTimeout(3000).completionTimeoutCheckerInterval(10));
        context.start();

        send("direct:in", "k", "A", "B");

        awaitCompleted(List.of("A+B by timeout"));
        assertTrue(repository().getKeys().isEmpty());
    }

    /**
     * Aggregator model, drops: with discardOnCompletionTimeout the group that times out is dropped, as intended. It is
     * not sent on, and it is removed from the repository, so a later message with the same key starts a new group.
     */
    @Test
    void discardOnCompletionTimeoutDropsTheGroup() throws Exception {
        addAggregateRoute("direct:in",
                a -> a.completionSize(3).completionTimeout(3000).completionTimeoutCheckerInterval(10)
                        .discardOnCompletionTimeout());
        context.start();

        send("direct:in", "k", "A", "B");
        assertEquals(Set.of("k"), repository().getKeys());
        await().atMost(WAIT).until(() -> repository().getKeys().isEmpty());
        assertEquals(List.of(), completed, "the discarded group should not be sent on");

        send("direct:in", "k", "C", "D", "E");
        awaitCompleted(List.of("C+D+E by size"));
    }

    /**
     * Aggregator model, graceful stop of the application: forceCompletionOnStop and completeAllOnStop complete the
     * groups the aggregator holds when the stop starts, before the shutdown strategy waits for the exchanges in flight
     * (here one is in flight in another route until the test releases it). Without either option the group is not
     * completed. In all cases the stop of the application empties the memory repository.
     */
    @ParameterizedTest
    @EnumSource(StopOption.class)
    void stopOptionCompletesTheGroupsWhenTheStopStarts(StopOption option) throws Exception {
        addAggregateRoute("direct:in", a -> {
            a.completionSize(10);
            option.applyTo(a);
        });
        StopStarted stopStarted = new StopStarted(blockOn("X"));
        context.addRoutes(new RouteBuilder() {
            @Override
            public void configure() {
                from("seda:slow").routeId("slow").process(stopStarted);
            }
        });
        context.start();
        AggregationRepository repository = repository();
        send("direct:in", "k", "A", "B");
        template.sendBody("seda:slow", "X");
        assertTrue(entered.await(10, TimeUnit.SECONDS));

        Future<?> stop = stopper.submit(context::stop);
        assertTrue(stopStarted.latch.await(10, TimeUnit.SECONDS));
        if (option != StopOption.NONE) {
            // completed while X is still in flight, so before the wait
            awaitCompleted(List.of("A+B by force"));
            assertEquals(1, context.getInflightRepository().size("slow"), "X should still be in flight");
        }
        release.countDown();
        stop.get(20, TimeUnit.SECONDS);

        assertFalse(context.getShutdownStrategy().isTimeoutOccurred());
        assertEquals(option == StopOption.NONE ? List.of() : List.of("A+B by force"), completed);
        assertTrue(repository.getKeys().isEmpty(), "the stop of the application should empty the memory repository");
    }

    /**
     * Aggregator model, graceful stop of the application with a group that forms during the wait, from the deferred
     * seda consumer of the route. Here X is in flight when the stop starts and A waits in the seda queue, so the group
     * forms only after the first preparation of the stop. forceCompletionOnStop completes the group before the deferred
     * consumers stop. completeAllOnStop, without an interval or timeout completion, no longer counts the group as
     * pending once the route has no exchange in flight, so the wait ends and the group is completed in the same way
     * (CAMEL-28287). With both, the stop drains within the shutdown timeout. The step records the bodies that pass it
     * on their way to the aggregator, so that each case shows that X and A reached it: a stop that ends while A is
     * still in the seda queue does not pass.
     */
    @ParameterizedTest
    @EnumSource(value = StopOption.class, names = { "FORCE_COMPLETION_ON_STOP", "COMPLETE_ALL_ON_STOP" })
    void groupFormedDuringADrainedStop(StopOption option) throws Exception {
        List<String> routed = new CopyOnWriteArrayList<>();
        StopStarted stopStarted = new StopStarted(e -> {
            blockOn("X").process(e);
            routed.add(e.getMessage().getBody(String.class));
        });
        addAggregateRoute("seda:in", stopStarted, a -> {
            a.completionSize(10);
            option.applyTo(a);
        });
        context.start();
        AggregationRepository repository = repository();
        sendBody("seda:in", "k", "X");
        assertTrue(entered.await(10, TimeUnit.SECONDS));
        sendBody("seda:in", "k", "A");

        Future<?> stop = stopper.submit(context::stop);
        assertTrue(stopStarted.latch.await(10, TimeUnit.SECONDS));
        assertTrue(repository.getKeys().isEmpty(), "the group should not have formed when the stop starts");
        release.countDown();
        stop.get(20, TimeUnit.SECONDS);

        assertEquals(List.of("X", "A"), routed, "X and A should have reached the aggregator before the stop ended");
        assertFalse(context.getShutdownStrategy().isTimeoutOccurred());
        awaitCompleted(List.of("X+A by force"));
    }

    /**
     * Aggregator model, graceful stop of the application that runs out of time: the stop options complete the groups
     * held when the stop starts, but when the shutdown timeout runs out the stop is forced, and the aggregator skips
     * its stop options, so a group that formed during the wait is not completed. Here the seda route has two consumers:
     * X stays in flight, and B reaches the aggregator after the stop started. Each case waits for the whole shutdown
     * timeout, as X stays in flight; 10 seconds leave B the time to form its group before the stop is forced.
     * completeAllOnStop counts the group of B as pending while X is in flight, so it does not end the wait early
     * either.
     */
    @ParameterizedTest
    @EnumSource(value = StopOption.class, names = { "FORCE_COMPLETION_ON_STOP", "COMPLETE_ALL_ON_STOP" })
    void forcedStopDoesNotCompleteTheGroupsFormedDuringTheWait(StopOption option) throws Exception {
        CountDownLatch releaseB = new CountDownLatch(1);
        StopStarted stopStarted = new StopStarted(e -> {
            blockOn("X").process(e);
            if ("B".equals(e.getMessage().getBody(String.class))) {
                assertTrue(releaseB.await(20, TimeUnit.SECONDS));
            }
        });
        addAggregateRoute("seda:in?concurrentConsumers=2", stopStarted, a -> {
            a.completionSize(10);
            option.applyTo(a);
        });
        context.getShutdownStrategy().setTimeout(10);
        context.start();
        AggregationRepository repository = repository();
        sendBody("seda:in", "a", "A");
        await().atMost(WAIT).until(() -> repository.getKeys().equals(Set.of("a")));
        sendBody("seda:in", "x", "X");
        assertTrue(entered.await(10, TimeUnit.SECONDS));
        sendBody("seda:in", "b", "B");

        Future<?> stop = stopper.submit(context::stop);
        assertTrue(stopStarted.latch.await(10, TimeUnit.SECONDS));
        awaitCompleted(List.of("A by force"));
        releaseB.countDown();
        await().atMost(WAIT).until(() -> repository.getKeys().equals(Set.of("b")));
        stop.get(20, TimeUnit.SECONDS);

        assertTrue(context.getShutdownStrategy().isTimeoutOccurred());
        assertEquals(List.of("A by force"), completed, "the group of B should not be completed by the forced stop");
    }

    /**
     * Aggregator model, stop of one route: the groups of a memory repository stay, as the aggregator does not stop its
     * repository when its route stops, and the group goes on after a start of the route. This holds for the repository
     * the aggregator creates when none is set and for a KeyValueAggregationRepository in memory.
     */
    @ParameterizedTest
    @ValueSource(booleans = { false, true })
    void routeStopKeepsTheGroupsOfAMemoryRepository(boolean keyValueRepository) throws Exception {
        addAggregateRoute("direct:in", a -> {
            a.completionSize(3);
            if (keyValueRepository) {
                a.aggregationRepository(new KeyValueAggregationRepository());
            }
        });
        context.start();
        AggregationRepository repository = repository();
        send("direct:in", "k", "A", "B");

        context.getRouteController().stopRoute("aggRoute");
        assertEquals(Set.of("k"), repository.getKeys(), "a stop of the route should keep the group");
        assertEquals(List.of(), completed);

        context.getRouteController().startRoute("aggRoute");
        send("direct:in", "k", "C");
        awaitCompleted(List.of("A+B+C by size"));
    }

    /**
     * Aggregator model, stop of one route: only the removal of the route (or a stop of the application) shuts the
     * aggregator down, which stops its repository, and a memory repository then drops its groups.
     */
    @ParameterizedTest
    @ValueSource(booleans = { false, true })
    void routeRemovalEmptiesAMemoryRepository(boolean keyValueRepository) throws Exception {
        addAggregateRoute("direct:in", a -> {
            a.completionSize(3);
            if (keyValueRepository) {
                a.aggregationRepository(new KeyValueAggregationRepository());
            }
        });
        context.start();
        AggregationRepository repository = repository();
        send("direct:in", "k", "A", "B");

        context.getRouteController().stopRoute("aggRoute");
        assertTrue(context.removeRoute("aggRoute"));

        assertTrue(repository.getKeys().isEmpty(), "the removal of the route should empty the memory repository");
        assertEquals(List.of(), completed);
    }

    /**
     * Aggregator model, repository: the repository the aggregator creates when none is set, and a
     * MemoryAggregationRepository set by its bean name (as in E4 of the design), say through InMemoryStrategy that a
     * crash empties them.
     */
    @Test
    @SuppressWarnings("deprecation")
    void theDefaultAndTheMemoryRepositoryAreInMemory() throws Exception {
        context.getRegistry().bind("aggregatorRepository", new MemoryAggregationRepository());
        context.addRoutes(new RouteBuilder() {
            @Override
            public void configure() {
                from("direct:default").aggregate(header("id"), new BodyInAggregatingStrategy()).id("default")
                        .completionSize(3).to("mock:default");
                from("direct:bean").aggregate(header("id"), new BodyInAggregatingStrategy()).id("bean")
                        .aggregationRepository("aggregatorRepository").completionSize(3).to("mock:bean");
            }
        });
        context.start();

        for (String id : List.of("default", "bean")) {
            AggregationRepository repository = context.getProcessor(id, AggregateProcessor.class).getAggregationRepository();
            assertInstanceOf(MemoryAggregationRepository.class, repository, id);
            assertTrue(((InMemoryStrategy) repository).isInMemory(), id);
        }
    }

    /**
     * Aggregator model, optimistic locking: it needs a repository that supports it. The repository the aggregator
     * creates when none is set does; a KeyValueAggregationRepository does not, and the route does not start.
     */
    @Test
    void optimisticLockingNeedsARepositoryThatSupportsIt() throws Exception {
        context.addRoutes(new RouteBuilder() {
            @Override
            public void configure() {
                from("direct:default").aggregate(header("id"), new BodyInAggregatingStrategy()).id("default")
                        .completionSize(3).optimisticLocking().to("mock:default");
            }
        });
        context.start();
        assertInstanceOf(OptimisticLockingAggregationRepository.class,
                context.getProcessor("default", AggregateProcessor.class).getAggregationRepository());

        CamelContext keyValue = new DefaultCamelContext();
        try {
            keyValue.addRoutes(new RouteBuilder() {
                @Override
                public void configure() {
                    from("direct:keyValue").aggregate(header("id"), new BodyInAggregatingStrategy())
                            .aggregationRepository(new KeyValueAggregationRepository()).completionSize(3)
                            .optimisticLocking().to("mock:keyValue");
                }
            });
            Exception e = assertThrows(Exception.class, keyValue::start);
            assertOptimisticLockingRefused(e);
        } finally {
            keyValue.stop();
        }
    }

    /**
     * Aggregator model, repository: without a repository set, the aggregator wraps the KeyValueRepository bean of the
     * registry when there is exactly one. The wrapper does not support optimistic locking, so with such a bean a route
     * with optimisticLocking() and no repository does not start.
     */
    @Test
    void aggregatorWrapsTheKeyValueRepositoryBeanOfTheRegistry() throws Exception {
        MemoryKeyValueRepository bean = new MemoryKeyValueRepository();
        context.getRegistry().bind("keyValueRepository", bean);
        addAggregateRoute("direct:in", a -> a.completionSize(3));
        context.start();

        KeyValueAggregationRepository wrapper = assertInstanceOf(KeyValueAggregationRepository.class, repository());
        assertSame(bean, wrapper.getRepository());
        send("direct:in", "k", "A", "B");
        assertEquals(Set.of("k"), wrapper.getKeys());

        CamelContext locking = new DefaultCamelContext();
        try {
            locking.getRegistry().bind("keyValueRepository", new MemoryKeyValueRepository());
            locking.addRoutes(new RouteBuilder() {
                @Override
                public void configure() {
                    from("direct:locking").aggregate(header("id"), new BodyInAggregatingStrategy())
                            .completionSize(3).optimisticLocking().to("mock:locking");
                }
            });
            Exception e = assertThrows(Exception.class, locking::start);
            assertOptimisticLockingRefused(e);
        } finally {
            locking.stop();
        }
    }

    private static void assertOptimisticLockingRefused(Exception e) {
        Throwable cause = rootCause(e);
        assertInstanceOf(IllegalArgumentException.class, cause);
        assertTrue(cause.getMessage().contains("OptimisticLockingAggregationRepository"),
                () -> "the route should not start because of optimistic locking, but: " + cause.getMessage());
    }

    private static Throwable rootCause(Throwable e) {
        Throwable cause = e;
        while (cause.getCause() != null) {
            cause = cause.getCause();
        }
        return cause;
    }

    private void addAggregateRoute(String from, Consumer<AggregateDefinition> options)
            throws Exception {
        addAggregateRoute(from, e -> {
        }, options);
    }

    /**
     * A route aggRoute from the given endpoint, through the given step, to an aggregator with id agg on the header id
     * that joins the bodies with +, and records each completed group.
     */
    private void addAggregateRoute(
            String from, Processor step, Consumer<AggregateDefinition> options)
            throws Exception {
        context.addRoutes(new RouteBuilder() {
            @Override
            public void configure() {
                AggregateDefinition aggregate = from(from).routeId("aggRoute").process(step)
                        .aggregate(header("id"), new BodyInAggregatingStrategy()).id("agg");
                options.accept(aggregate);
                aggregate.process(e -> completed.add(e.getMessage().getBody(String.class) + " by "
                                                     + e.getProperty(Exchange.AGGREGATED_COMPLETED_BY)));
            }
        });
    }

    private void awaitCompleted(List<String> expected) {
        await().atMost(WAIT).until(() -> completed.equals(expected));
    }

    private AggregationRepository repository() {
        return context.getProcessor("agg", AggregateProcessor.class).getAggregationRepository();
    }

    private void send(String uri, String id, String... bodies) {
        for (String body : bodies) {
            sendBody(uri, id, body);
        }
    }

    private void sendBody(String uri, String id, String body) {
        template.sendBodyAndHeader(uri, body, "id", id);
    }

    /**
     * A step that, for the given body, signals that it has the exchange and waits until the test releases it.
     */
    private Processor blockOn(String body) {
        return e -> {
            if (body.equals(e.getMessage().getBody(String.class))) {
                entered.countDown();
                if (!release.await(20, TimeUnit.SECONDS)) {
                    throw new IllegalStateException("not released");
                }
            }
        };
    }

    /**
     * A step of the route that the shutdown strategy prepares for the stop once it has stopped, suspended or deferred
     * the consumers of the routes, and before it waits for the exchanges: its latch tells the test that the stop has
     * reached that point.
     */
    private static final class StopStarted implements Processor, Service, ShutdownPrepared {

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
            latch.countDown();
        }

        @Override
        public void start() {
        }

        @Override
        public void stop() {
        }
    }
}
