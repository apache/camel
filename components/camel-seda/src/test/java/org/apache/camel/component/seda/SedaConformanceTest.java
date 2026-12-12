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
package org.apache.camel.component.seda;

import java.time.Duration;
import java.util.List;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;

import org.apache.camel.CamelContext;
import org.apache.camel.CamelExecutionException;
import org.apache.camel.Exchange;
import org.apache.camel.ExchangePattern;
import org.apache.camel.ExchangeTimedOutException;
import org.apache.camel.Processor;
import org.apache.camel.ProducerTemplate;
import org.apache.camel.Service;
import org.apache.camel.ServiceStatus;
import org.apache.camel.builder.NotifyBuilder;
import org.apache.camel.builder.RouteBuilder;
import org.apache.camel.impl.DefaultCamelContext;
import org.apache.camel.spi.InMemoryStrategy;
import org.apache.camel.spi.ShutdownPrepared;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import static org.awaitility.Awaitility.await;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Conformance tests of the seda model of camel verify (see {@code design/verify.adoc}, CAMEL-28215): each test drives
 * the seda producer and consumer through one step of the model and checks the outcome the model gives for it. When one
 * of them fails after a change to camel-seda, the seda model needs the same change.
 */
class SedaConformanceTest {

    private CamelContext context;
    private ProducerTemplate template;
    private final List<String> done = new CopyOnWriteArrayList<>();
    private final CountDownLatch entered = new CountDownLatch(1);
    private final CountDownLatch release = new CountDownLatch(1);

    @BeforeEach
    void setUp() {
        context = new DefaultCamelContext();
        // a graceful stop that does not end is a failure of the test, not a wait of 45 seconds
        context.getShutdownStrategy().setTimeout(10);
        // the consumer threads check every 100 ms (not every second) whether they should stop, so the stops are quick
        context.getComponent("seda", SedaComponent.class).setDefaultPollTimeout(100);
        template = context.createProducerTemplate();
    }

    @AfterEach
    void tearDown() {
        release.countDown();
        context.stop();
    }

    /**
     * Seda model, out (hand-off): with the default waitForTaskToComplete=IfReplyExpected, an InOnly send returns once
     * the message is in the queue, before the consumer is done with it, and the consumer works on a copy.
     */
    @Test
    void testInOnlySenderGoesOnBeforeConsumerIsDone() throws Exception {
        addRoute("seda:in", blockOn("A"));
        context.start();

        Exchange sent = template.send("seda:in", e -> e.getMessage().setBody("A"));

        assertTrue(entered.await(10, TimeUnit.SECONDS));
        assertEquals(List.of(), done, "the send returned while the consumer is not done");
        assertNull(sent.getException());
        assertEquals("A", sent.getMessage().getBody());
        release.countDown();
        await().atMost(Duration.ofSeconds(10)).until(() -> done.equals(List.of("A")));
        assertNull(sent.getMessage().getHeader("done"), "the consumer changed its copy, not the exchange of the sender");
    }

    /**
     * Seda model, out (hand-off): a failure of the consumer does not reach an InOnly sender; the message fails in the
     * route of the consumer.
     */
    @Test
    void testInOnlySenderDoesNotSeeFailureOfConsumer() {
        addRoute("seda:in", e -> {
            throw new IllegalStateException("the consumer fails");
        });
        NotifyBuilder failed = new NotifyBuilder(context).fromRoute("in").whenFailed(1).create();
        context.start();

        Exchange sent = template.send("seda:in", e -> e.getMessage().setBody("A"));

        assertNull(sent.getException());
        assertTrue(failed.matches(10, TimeUnit.SECONDS));
    }

    /**
     * Seda model, InOut: the sender waits until the consumer is done, gets its reply, and gets its failure.
     */
    @Test
    void testInOutSenderWaitsForReply() {
        addRoute("seda:in", e -> {
            String body = e.getMessage().getBody(String.class);
            if ("fail".equals(body)) {
                throw new IllegalStateException("the consumer fails");
            }
            e.getMessage().setBody("reply to " + body);
        });
        context.start();

        assertEquals("reply to A", template.requestBody("seda:in", "A"));
        assertEquals(List.of("reply to A"), done, "the consumer is done when the reply is back");
        CamelExecutionException e = assertThrows(CamelExecutionException.class, () -> template.requestBody("seda:in", "fail"));
        assertInstanceOf(IllegalStateException.class, e.getCause());
    }

    /**
     * Seda model, waitForTaskToComplete=Always: an InOnly send waits until the consumer is done, as InOut does, and the
     * sender gets the result of the consumer.
     */
    @Test
    void testWaitForTaskToCompleteAlwaysWaitsForInOnly() throws Exception {
        addRoute("seda:in", blockOn("A"));
        context.start();

        CompletableFuture<Exchange> sent
                = template.asyncSend("seda:in?waitForTaskToComplete=Always", e -> e.getMessage().setBody("A"));

        assertTrue(entered.await(10, TimeUnit.SECONDS));
        await().during(Duration.ofMillis(200)).atMost(Duration.ofSeconds(10)).until(() -> !sent.isDone());
        release.countDown();
        Exchange exchange = sent.get(10, TimeUnit.SECONDS);
        assertEquals(List.of("A"), done);
        assertEquals(true, exchange.getMessage().getHeader("done"));
    }

    /**
     * Seda model, waitForTaskToComplete=Never: an InOut send does not wait for the consumer, and its result is the
     * request, not a reply.
     */
    @Test
    void testWaitForTaskToCompleteNeverDoesNotWaitForInOut() throws Exception {
        addRoute("seda:in", blockOn("A"));
        context.start();

        Object reply = template.requestBody("seda:in?waitForTaskToComplete=Never", "A");

        assertEquals("A", reply);
        assertTrue(entered.await(10, TimeUnit.SECONDS));
        assertEquals(List.of(), done);
        release.countDown();
        await().atMost(Duration.ofSeconds(10)).until(() -> done.equals(List.of("A")));
    }

    /**
     * Seda model, InOut with its timeout: a request that waits longer than the timeout fails with
     * ExchangeTimedOutException, and is removed from the queue, so the consumer never runs it. Here the consumer is
     * busy with X for the whole timeout.
     */
    @Test
    void testInOutTimesOutAndIsRemovedFromQueue() throws Exception {
        addRoute("seda:in", blockOn("X"));
        context.start();
        template.sendBody("seda:in", "X");
        assertTrue(entered.await(10, TimeUnit.SECONDS));

        CamelExecutionException e
                = assertThrows(CamelExecutionException.class, () -> template.requestBody("seda:in?timeout=200", "A"));

        assertInstanceOf(ExchangeTimedOutException.class, e.getCause());
        assertEquals(0, queue("seda:in").size(), "the timed out request is removed from the queue");
        release.countDown();
        template.sendBody("seda:in", "B");
        await().atMost(Duration.ofSeconds(10)).until(() -> done.equals(List.of("X", "B")));
    }

    /**
     * Seda model, NoDeadlock (route E7 of the design): a route that sends InOut to its own queue, with one consumer.
     * The nested request waits for the only consumer thread, which waits for the reply of the nested request. The wait
     * is bounded by the timeout of the nested send: it fails with ExchangeTimedOutException, its request is removed
     * from the queue, and the failure is the reply of the outer request.
     */
    @Test
    void testRouteCallingItsOwnQueueInOutTimesOutWithOneConsumer() throws Exception {
        addSelfCallingRoute(1, 500);
        context.start();

        CamelExecutionException e = assertThrows(CamelExecutionException.class,
                () -> template.requestBody("seda:input?timeout=10000", "hi"));

        ExchangeTimedOutException timedOut = assertInstanceOf(ExchangeTimedOutException.class, e.getCause());
        assertEquals(500, timedOut.getTimeout(), "the nested send timed out, not the outer one");
        assertEquals(0, queue("seda:input").size());
        assertEquals(List.of(), done);
    }

    /**
     * Seda model, NoDeadlock (route E7 of the design): the same route with concurrentConsumers=2 and one request. The
     * second consumer thread takes the nested request, so the outer request gets its reply. The timeouts are long, as
     * here they must not run out.
     */
    @Test
    void testRouteCallingItsOwnQueueInOutRepliesWithTwoConsumers() throws Exception {
        addSelfCallingRoute(2, 20000);
        context.start();

        assertEquals("reply to reply to hi", template.requestBody("seda:input?timeout=30000", "hi"));
        assertEquals(List.of("reply to hi", "reply to reply to hi"), done);
    }

    /**
     * Seda model, InOut with its timeout: with the same timeout on the outer and the nested send (30 seconds for both
     * by default), the outer wait started first, so it ends first. The test sets that order itself: the route holds the
     * exchange before the nested send until the outer send has returned (500 ms for both). What it pins is that the
     * outer sender gets the ExchangeTimedOutException of its own exchange, and that the nested send, which times out
     * later in the route, does not replace it.
     */
    @Test
    void testOuterInOutTimesOutFirstWithTheSameTimeout() throws Exception {
        assertEquals(30000, context.getEndpoint("seda:input", SedaEndpoint.class).getTimeout());
        CountDownLatch outerReturned = new CountDownLatch(1);
        context.addRoutes(new RouteBuilder() {
            @Override
            public void configure() {
                from("seda:input").routeId("input")
                        .filter(e -> e.getMessage().getHeader("nested") == null)
                            .process(e -> e.getMessage().setHeader("nested", true))
                            .process(e -> awaitInRoute(outerReturned, "the outer send did not return"))
                            .to(ExchangePattern.InOut, "seda:input?timeout=500")
                        .end()
                        .process(e -> done.add(e.getMessage().getBody(String.class)));
            }
        });
        NotifyBuilder failed = new NotifyBuilder(context).fromRoute("input").whenFailed(1).create();
        context.start();

        Exchange outer = template.request("seda:input?timeout=500", e -> e.getMessage().setBody("hi"));
        outerReturned.countDown();

        ExchangeTimedOutException timedOut = assertInstanceOf(ExchangeTimedOutException.class, outer.getException());
        assertSame(outer, timedOut.getExchange(), "the outer send timed out, not the nested one");
        assertTrue(failed.matches(10, TimeUnit.SECONDS), "the nested send should time out in the route");
        assertSame(timedOut, outer.getException(), "the failure of the nested send should not reach the outer sender");
        assertEquals(0, queue("seda:input").size());
        assertEquals(List.of(), done);
    }

    /**
     * Seda model, stop of one route: the seda consumer defers its stop, so a stop of its route waits for the exchange
     * in flight and drains the queue: the messages queued when the stop starts are routed before it returns.
     */
    @Test
    void testStopOfRouteDrainsQueue() throws Exception {
        StopStarted stopStarted = new StopStarted(blockOn("X"));
        addRoute("seda:in", stopStarted);
        context.start();
        template.sendBody("seda:in", "X");
        assertTrue(entered.await(10, TimeUnit.SECONDS));
        template.sendBody("seda:in", "A");
        template.sendBody("seda:in", "B");

        CompletableFuture<Void> stop = stopRouteAsync("in");
        assertTrue(stopStarted.latch.await(10, TimeUnit.SECONDS));
        release.countDown();
        stop.get(20, TimeUnit.SECONDS);

        assertEquals(List.of("X", "A", "B"), done);
        assertEquals(0, queue("seda:in").size());
    }

    /**
     * Seda model, stop of one route that runs out of time: the shutdown strategy forces the stop, the exchange in
     * flight is abandoned, and the queued messages are kept. Messages sent while the route is stopped are queued too
     * (failIfNoConsumers and discardIfNoConsumers are false by default), and a start of the route consumes them all.
     */
    @Test
    void testStopOfRouteThatTimesOutKeepsQueue() throws Exception {
        addRoute("seda:in", blockOn("X"));
        context.start();
        template.sendBody("seda:in", "X");
        assertTrue(entered.await(10, TimeUnit.SECONDS));
        template.sendBody("seda:in", "A");
        template.sendBody("seda:in", "B");

        context.getRouteController().stopRoute("in", 1, TimeUnit.SECONDS);

        assertTrue(context.getShutdownStrategy().isTimeoutOccurred());
        assertEquals(2, queue("seda:in").size());
        template.sendBody("seda:in", "C");
        assertEquals(3, queue("seda:in").size());
        context.getRouteController().startRoute("in");
        await().atMost(Duration.ofSeconds(10)).until(() -> done.equals(List.of("A", "B", "C")));
    }

    /**
     * Seda model, stop of one route with purgeWhenStopping=true: the stop empties the queue, so the queued messages are
     * not routed, now or after a start; the exchange in flight completes.
     */
    @Test
    void testStopOfRouteWithPurgeWhenStoppingEmptiesQueue() throws Exception {
        StopStarted stopStarted = new StopStarted(blockOn("X"));
        addRoute("seda:in?purgeWhenStopping=true", stopStarted);
        context.start();
        template.sendBody("seda:in", "X");
        assertTrue(entered.await(10, TimeUnit.SECONDS));
        template.sendBody("seda:in", "A");
        template.sendBody("seda:in", "B");

        CompletableFuture<Void> stop = stopRouteAsync("in");
        assertTrue(stopStarted.latch.await(10, TimeUnit.SECONDS));
        await().atMost(Duration.ofSeconds(10)).until(() -> queue("seda:in").isEmpty());
        release.countDown();
        stop.get(20, TimeUnit.SECONDS);

        assertEquals(List.of("X"), done);
        context.getRouteController().startRoute("in");
        template.sendBody("seda:in", "C");
        await().atMost(Duration.ofSeconds(10)).until(() -> done.equals(List.of("X", "C")));
    }

    /**
     * Seda model, suspend: a suspended seda route does not take messages from its queue, so the messages sent to it
     * while it is suspended are kept, and a resume of the route drains them. The messages are sent once the route is
     * suspended, as a suspend of a running route waits for the queued messages first (the seda consumer defers its
     * stop). The queue holds the poll of the consumer thread until the messages are queued, as a poll that is already
     * waiting when the suspend comes could still take the first one.
     */
    @Test
    void testSuspendedRouteKeepsQueue() throws Exception {
        GatedQueue gated = new GatedQueue();
        context.getRegistry().bind("gated", gated);
        addRoute("seda:in?queue=#gated", e -> {
        });
        context.start();

        context.getRouteController().suspendRoute("in");
        assertEquals(ServiceStatus.Suspended, context.getRouteController().getRouteStatus("in"));
        template.sendBody("seda:in?queue=#gated", "A");
        template.sendBody("seda:in?queue=#gated", "B");
        gated.open();

        await().during(Duration.ofMillis(200)).atMost(Duration.ofSeconds(10)).until(() -> gated.size() == 2);
        assertEquals(List.of(), done);
        context.getRouteController().resumeRoute("in");
        await().atMost(Duration.ofSeconds(10)).until(() -> done.equals(List.of("A", "B")));
        assertEquals(0, gated.size());
    }

    /**
     * Seda model, graceful stop of the application: a seda consumer defers its stop (deferShutdown), so it still runs
     * while the routes that send to it finish their exchanges in flight, and it stops once its queue is drained. Here
     * route a is in the middle of an exchange when the stop starts, and hands it to seda:b after that.
     */
    @Test
    void testContextStopDrainsQueueAfterSendingRoutes() throws Exception {
        StopStarted stopStarted = new StopStarted(blockOn("X"));
        context.addRoutes(new RouteBuilder() {
            @Override
            public void configure() {
                from("seda:a").routeId("a").process(stopStarted).to("seda:b");
                from("seda:b").routeId("b").process(e -> done.add("b " + e.getMessage().getBody(String.class)));
            }
        });
        context.start();
        template.sendBody("seda:a", "X");
        assertTrue(entered.await(10, TimeUnit.SECONDS));
        template.sendBody("seda:a", "A");

        CompletableFuture<Void> stop = CompletableFuture.runAsync(context::stop);
        assertTrue(stopStarted.latch.await(10, TimeUnit.SECONDS));
        release.countDown();
        stop.get(20, TimeUnit.SECONDS);

        assertFalse(context.getShutdownStrategy().isTimeoutOccurred());
        assertEquals(List.of("b X", "b A"), done);
    }

    /**
     * Seda model, graceful stop of the application: a queue without a consumer is not drained by the stop, and the
     * component drops its queues when it stops, so the messages are gone after a start, as after a crash.
     */
    @Test
    void testContextStopDropsQueueWithoutConsumer() throws Exception {
        context.start();
        template.sendBody("seda:buffer", "A");
        template.sendBody("seda:buffer", "B");
        assertEquals(2, queue("seda:buffer").size());

        context.stop();
        context.start();

        assertNull(context.createConsumerTemplate().receiveBodyNoWait("seda:buffer"));
    }

    /**
     * Seda model, concurrentConsumers: with the default of one consumer, the messages are routed one at a time, in the
     * order of the queue. While the consumer holds m1, m2 and m3 stay in the queue.
     */
    @Test
    void testOneConsumerRoutesInQueueOrder() throws Exception {
        addRoute("seda:in", blockOn("m1"));
        context.start();

        for (int i = 1; i <= 3; i++) {
            template.sendBody("seda:in", "m" + i);
        }

        assertTrue(entered.await(10, TimeUnit.SECONDS));
        // while m1 is held, the only consumer thread is busy, so m2 and m3 wait in the queue
        await().during(Duration.ofMillis(200)).atMost(Duration.ofSeconds(10)).until(() -> queue("seda:in").size() == 2);
        assertEquals(List.of(), done);
        release.countDown();
        await().atMost(Duration.ofSeconds(10)).until(() -> done.size() == 3);
        assertEquals(List.of("m1", "m2", "m3"), done);
    }

    /**
     * Seda model, concurrentConsumers=3: three messages are in the route at the same time, each on its own thread.
     */
    @Test
    void testConcurrentConsumersRouteAtTheSameTime() {
        CyclicBarrier allThree = new CyclicBarrier(3);
        addRoute("seda:in?concurrentConsumers=3", e -> allThree.await(10, TimeUnit.SECONDS));
        NotifyBuilder completed = new NotifyBuilder(context).whenCompleted(3).create();
        context.start();

        for (int i = 1; i <= 3; i++) {
            template.sendBody("seda:in", "m" + i);
        }

        assertTrue(completed.matches(15, TimeUnit.SECONDS), "the three messages must meet in the route");
        assertEquals(3, done.size());
    }

    /**
     * Seda model, queue size: a send to a full queue fails at the sender, the message is not queued, and the queue
     * keeps what it has.
     */
    @Test
    void testSendToFullQueueFails() {
        context.start();
        template.sendBody("seda:full?size=2", "A");
        template.sendBody("seda:full?size=2", "B");

        CamelExecutionException e = assertThrows(CamelExecutionException.class,
                () -> template.sendBody("seda:full?size=2", "C"));

        assertInstanceOf(IllegalStateException.class, e.getCause());
        assertEquals(2, queue("seda:full?size=2").size());
    }

    /**
     * Seda model, blockWhenFull=true: a send to a full queue waits until there is room, and with offerTimeout it fails
     * when the timeout runs out first.
     */
    @Test
    void testBlockWhenFullWaitsForRoom() throws Exception {
        context.start();
        template.sendBody("seda:full?size=1&blockWhenFull=true", "A");

        CompletableFuture<Object> sent = template.asyncSendBody("seda:full?size=1&blockWhenFull=true", "B");
        await().during(Duration.ofMillis(200)).atMost(Duration.ofSeconds(10)).until(() -> !sent.isDone());
        assertEquals("A", context.createConsumerTemplate().receiveBody("seda:full", 5000));
        sent.get(10, TimeUnit.SECONDS);
        assertEquals(List.of("B"), queue("seda:full").stream().map(x -> x.getMessage().getBody()).toList());

        CamelExecutionException e = assertThrows(CamelExecutionException.class,
                () -> template.sendBody("seda:full?size=1&blockWhenFull=true&offerTimeout=100", "C"));
        assertInstanceOf(IllegalStateException.class, e.getCause());
    }

    /**
     * Seda model, drops: with discardWhenFull=true a send to a full queue is dropped without telling the sender, and
     * the queue keeps what it has.
     */
    @Test
    void testDiscardWhenFullDropsWithoutFailure() {
        context.start();
        String uri = "seda:full?size=1&discardWhenFull=true";

        Exchange first = template.send(uri, e -> e.getMessage().setBody("A"));
        Exchange second = template.send(uri, e -> e.getMessage().setBody("B"));

        assertNull(first.getException());
        assertNull(second.getException(), "the dropped send should not fail");
        assertEquals(List.of("A"), queue(uri).stream().map(x -> x.getMessage().getBody()).toList());
    }

    /**
     * Seda model, drops: with discardIfNoConsumers=true a send to a queue without a consumer is dropped without telling
     * the sender, and nothing is queued.
     */
    @Test
    void testDiscardIfNoConsumersDropsWithoutFailure() {
        context.start();
        String uri = "seda:none?discardIfNoConsumers=true";

        Exchange sent = template.send(uri, e -> e.getMessage().setBody("A"));

        assertNull(sent.getException(), "the dropped send should not fail");
        assertEquals(0, queue(uri).size());
    }

    /**
     * Seda model, crash: the queues are in the SedaComponent of a CamelContext, in the memory of the JVM, so a new
     * context, as after a restart, has an empty queue on the same uri, while the queue of the first one still holds its
     * messages. A crash loses the queue for the same reason, so this step needs no child JVM. The default queue says
     * through InMemoryStrategy that it keeps its messages in memory only, which is what camel verify reads.
     */
    @Test
    void testQueueIsInTheMemoryOfItsContext() {
        context.start();
        template.sendBody("seda:queue", "m1");
        template.sendBody("seda:queue", "m2");
        SedaEndpoint endpoint = context.getEndpoint("seda:queue", SedaEndpoint.class);
        assertTrue(assertInstanceOf(InMemoryStrategy.class, endpoint).isInMemory(),
                "the default queue must say that it keeps its messages in memory only");
        assertEquals(2, endpoint.getQueue().size());

        CamelContext next = new DefaultCamelContext();
        try {
            next.start();
            assertEquals(0, next.getEndpoint("seda:queue", SedaEndpoint.class).getQueue().size(),
                    "a new context should start with an empty queue");
        } finally {
            next.stop();
        }
        assertEquals(2, endpoint.getQueue().size(), "the first context should keep its own queue");
    }

    private void addRoute(String uri, Processor processor) {
        try {
            context.addRoutes(new RouteBuilder() {
                @Override
                public void configure() {
                    from(uri).routeId("in").process(processor).process(e -> done.add(e.getMessage().getBody(String.class)));
                }
            });
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
    }

    /**
     * Route E7 of the design: a route on seda:input that, for a request that is not nested, first sends a nested
     * request InOut to seda:input, with the given timeout, and then replies.
     */
    private void addSelfCallingRoute(int consumers, long nestedTimeout) throws Exception {
        context.addRoutes(new RouteBuilder() {
            @Override
            public void configure() {
                from("seda:input?concurrentConsumers=" + consumers).routeId("input")
                        .filter(e -> e.getMessage().getHeader("nested") == null)
                            .process(e -> e.getMessage().setHeader("nested", true))
                            .to(ExchangePattern.InOut, "seda:input?timeout=" + nestedTimeout)
                        .end()
                        .process(e -> e.getMessage().setBody("reply to " + e.getMessage().getBody(String.class)))
                        .process(e -> done.add(e.getMessage().getBody(String.class)));
            }
        });
    }

    /**
     * A step that, for the given body, signals that it has the exchange, waits until the test releases it, and then
     * sets the header done.
     */
    private Processor blockOn(String body) {
        return e -> {
            if (body.equals(e.getMessage().getBody(String.class))) {
                entered.countDown();
                if (!release.await(20, TimeUnit.SECONDS)) {
                    throw new IllegalStateException("not released");
                }
                e.getMessage().setHeader("done", true);
            }
        };
    }

    /**
     * Waits in a step of a route until the test counts the latch down, and throws with the given message when the wait
     * runs out, as the blockOn steps do. Like a failed assertion, this fails only the exchange, but with a message that
     * says what went wrong.
     */
    private static void awaitInRoute(CountDownLatch latch, String failure) throws InterruptedException {
        if (!latch.await(20, TimeUnit.SECONDS)) {
            throw new IllegalStateException(failure);
        }
    }

    private CompletableFuture<Void> stopRouteAsync(String routeId) {
        return CompletableFuture.runAsync(() -> {
            try {
                context.getRouteController().stopRoute(routeId);
            } catch (Exception e) {
                throw new IllegalStateException(e);
            }
        });
    }

    private BlockingQueue<Exchange> queue(String uri) {
        return context.getEndpoint(uri, SedaEndpoint.class).getQueue();
    }

    /**
     * A queue whose polls, until it is opened, wait for that and then return nothing, as a poll that runs out of time
     * does. Once open, it is a plain LinkedBlockingQueue.
     */
    private static final class GatedQueue extends LinkedBlockingQueue<Exchange> {

        private final transient CountDownLatch opened = new CountDownLatch(1);

        void open() {
            opened.countDown();
        }

        @Override
        public Exchange poll(long timeout, TimeUnit unit) throws InterruptedException {
            if (opened.getCount() > 0) {
                opened.await(20, TimeUnit.SECONDS);
                return null;
            }
            return super.poll(timeout, unit);
        }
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
