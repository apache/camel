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
package org.apache.camel.component.direct;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

import org.apache.camel.CamelContext;
import org.apache.camel.ContextTestSupport;
import org.apache.camel.Exchange;
import org.apache.camel.RouteStoppingException;
import org.apache.camel.builder.RouteBuilder;
import org.apache.camel.component.mock.MockEndpoint;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;

import static org.awaitility.Awaitility.await;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Producers that wait for the consumer of a stopped direct route, on threads Camel does not own, stop waiting when the
 * CamelContext is forced to shut down or the component stops, instead of waiting for the whole timeout (CAMEL-28347).
 * Stopping a single route, even when its graceful stop times out, does not end the wait.
 */
@Timeout(60)
public class DirectProducerWaitOnShutdownTest extends ContextTestSupport {

    // holds an exchange in flight, so the graceful shutdown times out and is forced
    private final CountDownLatch holderEntered = new CountDownLatch(1);
    private final CountDownLatch release = new CountDownLatch(1);
    private final ExecutorService senders = Executors.newCachedThreadPool();
    private final List<Thread> senderThreads = new CopyOnWriteArrayList<>();
    private final List<CompletableFuture<Exchange>> sends = new CopyOnWriteArrayList<>();
    // when set, the component stop first waits for the sends, so a test sees whether they ended before it
    private volatile boolean holdComponentStop;
    private volatile boolean sendsDoneBeforeComponentStop;
    private final AtomicInteger redeliveries = new AtomicInteger();

    @Override
    protected CamelContext createCamelContext() throws Exception {
        CamelContext context = super.createCamelContext();
        context.addComponent("direct", new DirectComponent() {
            @Override
            public void stop() {
                // before the status changes to stopping, which the waiting producers see as well
                if (holdComponentStop) {
                    // only the first call: shutdown() calls stop() again once the component is stopped
                    holdComponentStop = false;
                    try {
                        CompletableFuture.allOf(sends.toArray(new CompletableFuture[0])).get(10, TimeUnit.SECONDS);
                    } catch (Exception e) {
                        // the sends did not end before the component stop
                    }
                    sendsDoneBeforeComponentStop = sends.stream().allMatch(CompletableFuture::isDone);
                }
                super.stop();
            }
        });
        return context;
    }

    @AfterEach
    public void release() throws InterruptedException {
        release.countDown();
        senders.shutdownNow();
        assertTrue(senders.awaitTermination(10, TimeUnit.SECONDS), "The sender threads should end");
    }

    @Test
    public void testWaitingProducersStopWaitingOnForcedShutdown() throws Exception {
        // no other direct consumer is removed during the shutdown, which would wake up the waiting producers
        context.getRouteController().stopRoute("busy");
        holdInFlight("seda:hold");
        context.getRouteController().stopRoute("b");
        for (int i = 0; i < 3; i++) {
            sendAndWaitForConsumer("direct:b?timeout=60000");
        }

        holdComponentStop = true;
        context.getShutdownStrategy().setTimeout(1);
        context.stop();
        assertTrue(context.getShutdownStrategy().isForceShutdown(), "The shutdown should have been forced");

        // ended by the forced shutdown itself, not by the component stop that follows it
        assertTrue(sendsDoneBeforeComponentStop, "The producers should stop waiting before the component stops");
        for (CompletableFuture<Exchange> sent : sends) {
            assertCutOff(sent.get(10, TimeUnit.SECONDS));
        }
    }

    @Test
    public void testWaitingProducerIsCutOffOnForcedShutdownWhenFailIfNoConsumersIsFalse() throws Exception {
        context.getRouteController().stopRoute("busy");
        holdInFlight("seda:hold");
        context.getRouteController().stopRoute("b");
        CompletableFuture<Exchange> sent = sendAndWaitForConsumer("direct:b?timeout=60000&failIfNoConsumers=false");

        context.getShutdownStrategy().setTimeout(1);
        context.stop();

        // a cut-off, not a message silently dropped as when the timeout passes
        assertCutOff(sent.get(10, TimeUnit.SECONDS));
    }

    @Test
    public void testWaitingProducerStopsWaitingWhenComponentStops() throws Exception {
        context.getRouteController().stopRoute("b");
        CompletableFuture<Exchange> sent = sendAndWaitForConsumer("direct:b?timeout=60000");

        // nothing is in flight (the sender is not in a route): the graceful shutdown completes, the component stops
        context.stop();
        assertFalse(context.getShutdownStrategy().isForceShutdown(), "The shutdown should not have been forced");

        assertCutOff(sent.get(10, TimeUnit.SECONDS));
    }

    @Test
    public void testCutOffExchangeIsNotRedelivered() throws Exception {
        context.getRouteController().stopRoute("b");
        CompletableFuture<Exchange> sent = sendAndWaitForConsumer("direct:retry");

        // only the component stops: the route of the error handler keeps running, so it would redeliver an exchange
        // that failed with an ordinary exception
        context.getComponent("direct").stop();

        Exchange exchange = sent.get(10, TimeUnit.SECONDS);
        assertEquals(0, redeliveries.get(), "The cut-off exchange should not be redelivered");
        assertCutOff(exchange);
    }

    @Test
    public void testWaitingProducerKeepsWaitingWhenAnotherRouteIsForcedToStop() throws Exception {
        MockEndpoint mock = getMockEndpoint("mock:b");
        mock.expectedBodiesReceived("waiting");
        holdInFlight("direct:busy");
        context.getRouteController().stopRoute("b");
        CompletableFuture<Exchange> sent = sendAndWaitForConsumer("direct:b?timeout=60000");

        // the graceful stop of the busy route times out and is forced, and the removal of its direct consumer wakes up
        // the waiting producer, but the CamelContext is not shutting down
        context.getRouteController().stopRoute("busy", 1, TimeUnit.SECONDS);
        assertFalse(context.getShutdownStrategy().isForceShutdown(), "The CamelContext should not be forced to stop");
        assertFalse(sent.isDone(), "The producer should keep waiting for the consumer of route b");

        context.getRouteController().startRoute("b");
        assertNull(sent.get(10, TimeUnit.SECONDS).getException(), "The exchange should reach route b once it starts");
        mock.assertIsSatisfied();
    }

    private void holdInFlight(String uri) throws InterruptedException {
        template.asyncSendBody(uri, "hold");
        assertTrue(holderEntered.await(10, TimeUnit.SECONDS), "An exchange should be held in flight");
    }

    /**
     * Sends on a thread Camel does not own, and returns once that thread waits for the consumer.
     */
    private CompletableFuture<Exchange> sendAndWaitForConsumer(String uri) {
        List<Thread> before = new ArrayList<>(senderThreads);
        CompletableFuture<Exchange> sent = CompletableFuture.supplyAsync(() -> {
            senderThreads.add(Thread.currentThread());
            return template.send(uri, e -> e.getMessage().setBody("waiting"));
        }, senders);
        sends.add(sent);
        await().atMost(10, TimeUnit.SECONDS).until(() -> senderThreads.stream()
                .filter(t -> !before.contains(t))
                .anyMatch(DirectProducerWaitOnShutdownTest::waitsForConsumer));
        return sent;
    }

    private static boolean waitsForConsumer(Thread thread) {
        return (thread.getState() == Thread.State.WAITING || thread.getState() == Thread.State.TIMED_WAITING)
                && Arrays.stream(thread.getStackTrace())
                        .anyMatch(e -> e.getClassName().equals(DirectComponent.class.getName())
                                && e.getMethodName().equals("getConsumer"));
    }

    private static void assertCutOff(Exchange exchange) {
        assertInstanceOf(RouteStoppingException.class, exchange.getException());
        assertTrue(exchange.getExchangeExtension().isInterrupted(), "The exchange should be marked as interrupted");
    }

    @Override
    protected RouteBuilder createRouteBuilder() {
        return new RouteBuilder() {
            public void configure() {
                from("seda:hold").routeId("hold").process(e -> {
                    holderEntered.countDown();
                    release.await(20, TimeUnit.SECONDS);
                });

                from("direct:busy").routeId("busy").process(e -> {
                    holderEntered.countDown();
                    release.await(20, TimeUnit.SECONDS);
                });

                from("direct:retry").routeId("retry")
                        .errorHandler(defaultErrorHandler().maximumRedeliveries(3).redeliveryDelay(0)
                                .onRedelivery(e -> redeliveries.incrementAndGet()))
                        .to("direct:b?timeout=60000");

                from("direct:b").routeId("b").to("mock:b");
            }
        };
    }
}
