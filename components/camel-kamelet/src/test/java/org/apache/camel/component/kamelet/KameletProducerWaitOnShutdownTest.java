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
package org.apache.camel.component.kamelet;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;

import org.apache.camel.CamelContext;
import org.apache.camel.Exchange;
import org.apache.camel.RouteStoppingException;
import org.apache.camel.RoutesBuilder;
import org.apache.camel.builder.RouteBuilder;
import org.apache.camel.test.junit6.CamelTestSupport;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;

/**
 * Producers that wait for the consumer of a stopped kamelet route, on threads Camel does not own, stop waiting when the
 * CamelContext is forced to shut down or the component stops, instead of waiting for the whole timeout (CAMEL-28347).
 */
@Timeout(60)
public class KameletProducerWaitOnShutdownTest extends CamelTestSupport {

    // holds an exchange in flight, so the graceful shutdown times out and is forced
    private final CountDownLatch holderEntered = new CountDownLatch(1);
    private final CountDownLatch release = new CountDownLatch(1);
    private final ExecutorService senders = Executors.newCachedThreadPool();
    private final List<Thread> senderThreads = new CopyOnWriteArrayList<>();
    private final List<CompletableFuture<Exchange>> sends = new CopyOnWriteArrayList<>();
    // when set, the component stop first waits for the sends, so a test sees whether they ended before it
    private volatile boolean holdComponentStop;
    private volatile boolean sendsDoneBeforeComponentStop;

    @Override
    protected CamelContext createCamelContext() throws Exception {
        CamelContext context = super.createCamelContext();
        context.addComponent("kamelet", new KameletComponent() {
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
        assertThat(senders.awaitTermination(10, TimeUnit.SECONDS)).as("The sender threads should end").isTrue();
    }

    @Test
    public void testWaitingProducersStopWaitingOnForcedShutdown() throws Exception {
        template.sendBody("seda:hold", "hold");
        assertThat(holderEntered.await(10, TimeUnit.SECONDS)).as("An exchange should be held in flight").isTrue();
        context.getRouteController().stopRoute("echo");
        for (int i = 0; i < 3; i++) {
            sendAndWaitForConsumer();
        }

        holdComponentStop = true;
        context.getShutdownStrategy().setTimeout(1);
        context.stop();
        assertThat(context.getShutdownStrategy().isForceShutdown())
                .as("The shutdown should have been forced").isTrue();

        // ended by the forced shutdown itself, not by the component stop that follows it
        assertThat(sendsDoneBeforeComponentStop)
                .as("The waiting producers should stop waiting before the component stops").isTrue();
        for (CompletableFuture<Exchange> sent : sends) {
            assertCutOff(sent.get(10, TimeUnit.SECONDS));
        }
    }

    @Test
    public void testWaitingProducerStopsWaitingWhenComponentStops() throws Exception {
        context.getRouteController().stopRoute("echo");
        CompletableFuture<Exchange> sent = sendAndWaitForConsumer();

        // nothing is in flight (the sender is not in a route): the graceful shutdown completes, the component stops
        context.stop();
        assertThat(context.getShutdownStrategy().isForceShutdown())
                .as("The shutdown should not have been forced").isFalse();

        assertCutOff(sent.get(10, TimeUnit.SECONDS));
    }

    /**
     * Sends to the kamelet endpoint directly, not through a route, on a thread Camel does not own, and returns once
     * that thread waits for the consumer of the kamelet route.
     */
    private CompletableFuture<Exchange> sendAndWaitForConsumer() {
        List<Thread> before = new ArrayList<>(senderThreads);
        CompletableFuture<Exchange> sent = CompletableFuture.supplyAsync(() -> {
            senderThreads.add(Thread.currentThread());
            return template.send("kamelet:echo/echo?timeout=60000", e -> e.getMessage().setBody("waiting"));
        }, senders);
        sends.add(sent);
        await().atMost(10, TimeUnit.SECONDS).until(() -> senderThreads.stream()
                .filter(t -> !before.contains(t))
                .anyMatch(KameletProducerWaitOnShutdownTest::waitsForConsumer));
        return sent;
    }

    static boolean waitsForConsumer(Thread thread) {
        return (thread.getState() == Thread.State.WAITING || thread.getState() == Thread.State.TIMED_WAITING)
                && Arrays.stream(thread.getStackTrace())
                        .anyMatch(e -> e.getClassName().equals(KameletComponent.class.getName())
                                && e.getMethodName().equals("getConsumer"));
    }

    private static void assertCutOff(Exchange exchange) {
        assertThat(exchange.getException()).isInstanceOf(RouteStoppingException.class);
        assertThat(exchange.getExchangeExtension().isInterrupted())
                .as("The exchange should be marked as interrupted").isTrue();
    }

    @Override
    protected RoutesBuilder createRouteBuilder() {
        return new RouteBuilder() {
            @Override
            public void configure() {
                routeTemplate("echo")
                        .from("kamelet:source")
                        .to("mock:kamelet");

                from("seda:hold").routeId("hold").process(e -> {
                    holderEntered.countDown();
                    release.await(20, TimeUnit.SECONDS);
                });

                from("direct:start")
                        .to("kamelet:echo/echo?timeout=60000");
            }
        };
    }
}
