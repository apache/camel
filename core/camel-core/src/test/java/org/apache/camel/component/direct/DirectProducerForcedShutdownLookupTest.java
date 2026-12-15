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
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;

import org.apache.camel.AsyncCallback;
import org.apache.camel.AsyncProducer;
import org.apache.camel.CamelContext;
import org.apache.camel.ContextTestSupport;
import org.apache.camel.Exchange;
import org.apache.camel.Producer;
import org.apache.camel.RouteStoppingException;
import org.apache.camel.impl.engine.DefaultShutdownStrategy;
import org.apache.camel.support.DefaultExchange;
import org.apache.camel.support.service.ServiceHelper;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;

import static org.awaitility.Awaitility.await;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * How a direct producer looks up a consumer while the CamelContext is forced to shut down, with a shutdown strategy
 * whose forced flag the test sets, and without any wake-up of the waiting producers (CAMEL-28347).
 */
@Timeout(30)
public class DirectProducerForcedShutdownLookupTest extends ContextTestSupport {

    private volatile boolean forced;
    private final ExecutorService sender = Executors.newSingleThreadExecutor();
    private final AtomicReference<Thread> senderThread = new AtomicReference<>();
    private final List<Producer> producers = new ArrayList<>();

    @Override
    protected CamelContext createCamelContext() throws Exception {
        CamelContext context = super.createCamelContext();
        context.setShutdownStrategy(new DefaultShutdownStrategy(context) {
            @Override
            public boolean isForceShutdown() {
                return forced || super.isForceShutdown();
            }
        });
        return context;
    }

    @AfterEach
    public void reset() throws InterruptedException {
        forced = false;
        sender.shutdownNow();
        assertTrue(sender.awaitTermination(10, TimeUnit.SECONDS), "The sender thread should end");
        ServiceHelper.stopService(producers);
    }

    @Test
    public void testWaitingProducerSeesForcedShutdownWithoutWakeUp() throws Exception {
        Producer producer = startProducer("direct:none?timeout=60000");
        Exchange exchange = new DefaultExchange(context);
        CountingCallback callback = new CountingCallback();
        CompletableFuture<Void> sent = CompletableFuture.runAsync(() -> {
            senderThread.set(Thread.currentThread());
            ((AsyncProducer) producer).process(exchange, callback);
        }, sender);
        await().atMost(10, TimeUnit.SECONDS).until(this::senderWaitsForConsumer);

        // no consumer is added or removed, and nothing wakes up the producer: it must see the flag on its own
        forced = true;
        sent.get(10, TimeUnit.SECONDS);
        assertInstanceOf(RouteStoppingException.class, exchange.getException());
        assertTrue(exchange.getExchangeExtension().isInterrupted(), "The exchange should be marked as interrupted");
        callback.assertCalledOnceSynchronously();
    }

    @Test
    public void testLookupDoesNotWaitWhenForced() throws Exception {
        Producer producer = startProducer("direct:none?timeout=60000");
        forced = true;

        Exchange exchange = new DefaultExchange(context);
        assertThrows(RouteStoppingException.class, () -> producer.process(exchange));
        assertTrue(exchange.getExchangeExtension().isInterrupted(), "The exchange should be marked as interrupted");

        Exchange async = new DefaultExchange(context);
        CountingCallback callback = new CountingCallback();
        assertTrue(((AsyncProducer) producer).process(async, callback), "The exchange should complete synchronously");
        assertInstanceOf(RouteStoppingException.class, async.getException());
        assertTrue(async.getExchangeExtension().isInterrupted(), "The exchange should be marked as interrupted");
        callback.assertCalledOnceSynchronously();
    }

    @Test
    public void testNoWaitIsUnchangedWhenForced() throws Exception {
        forced = true;
        for (String uri : new String[] { "direct:none?block=false", "direct:none?timeout=0" }) {
            Producer producer = startProducer(uri);
            Exchange exchange = new DefaultExchange(context);
            assertThrows(DirectConsumerNotAvailableException.class, () -> producer.process(exchange), uri);
            assertFalse(exchange.getExchangeExtension().isInterrupted(), uri);
        }
    }

    private Producer startProducer(String uri) throws Exception {
        Producer producer = context.getEndpoint(uri).createProducer();
        producers.add(producer);
        producer.start();
        return producer;
    }

    private static final class CountingCallback implements AsyncCallback {
        private final AtomicInteger calls = new AtomicInteger();
        private volatile boolean doneSync;

        @Override
        public void done(boolean doneSync) {
            this.doneSync = doneSync;
            calls.incrementAndGet();
        }

        void assertCalledOnceSynchronously() {
            assertEquals(1, calls.get(), "The callback should be called once");
            assertTrue(doneSync, "The callback should be called with doneSync");
        }
    }

    private boolean senderWaitsForConsumer() {
        Thread thread = senderThread.get();
        return thread != null
                && (thread.getState() == Thread.State.WAITING || thread.getState() == Thread.State.TIMED_WAITING)
                && Arrays.stream(thread.getStackTrace())
                        .anyMatch(e -> e.getClassName().equals(DirectComponent.class.getName())
                                && e.getMethodName().equals("getConsumer"));
    }
}
