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
import org.apache.camel.Exchange;
import org.apache.camel.Producer;
import org.apache.camel.RouteStoppingException;
import org.apache.camel.RoutesBuilder;
import org.apache.camel.builder.RouteBuilder;
import org.apache.camel.impl.engine.DefaultShutdownStrategy;
import org.apache.camel.support.DefaultExchange;
import org.apache.camel.support.service.ServiceHelper;
import org.apache.camel.test.junit6.CamelTestSupport;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;

/**
 * How a kamelet producer looks up a consumer while the CamelContext is forced to shut down, with a shutdown strategy
 * whose forced flag the test sets, and without any wake-up of the waiting producers (CAMEL-28347).
 */
@Timeout(30)
public class KameletProducerForcedShutdownLookupTest extends CamelTestSupport {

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
        assertThat(sender.awaitTermination(10, TimeUnit.SECONDS)).as("The sender thread should end").isTrue();
        ServiceHelper.stopService(producers);
    }

    @Test
    public void testWaitingProducerSeesForcedShutdownWithoutWakeUp() throws Exception {
        context.getRouteController().stopRoute("echo");
        Producer producer = startProducer("kamelet:echo/echo?timeout=60000");
        Exchange exchange = new DefaultExchange(context);
        CountingCallback callback = new CountingCallback();
        CompletableFuture<Void> sent = CompletableFuture.runAsync(() -> {
            senderThread.set(Thread.currentThread());
            ((AsyncProducer) producer).process(exchange, callback);
        }, sender);
        await().atMost(10, TimeUnit.SECONDS)
                .until(() -> senderThread.get() != null
                        && KameletProducerWaitOnShutdownTest.waitsForConsumer(senderThread.get()));

        // no consumer is added or removed, and nothing wakes up the producer: it must see the flag on its own
        forced = true;
        sent.get(10, TimeUnit.SECONDS);
        assertThat(exchange.getException()).isInstanceOf(RouteStoppingException.class);
        assertThat(exchange.getExchangeExtension().isInterrupted())
                .as("The exchange should be marked as interrupted").isTrue();
        callback.assertCalledOnceSynchronously();
    }

    @Test
    public void testLookupDoesNotWaitWhenForced() throws Exception {
        context.getRouteController().stopRoute("echo");
        Producer producer = startProducer("kamelet:echo/echo?timeout=60000");
        forced = true;

        Exchange exchange = new DefaultExchange(context);
        CountingCallback callback = new CountingCallback();
        assertThat(((AsyncProducer) producer).process(exchange, callback))
                .as("The exchange should complete synchronously").isTrue();
        assertThat(exchange.getException()).isInstanceOf(RouteStoppingException.class);
        assertThat(exchange.getExchangeExtension().isInterrupted())
                .as("The exchange should be marked as interrupted").isTrue();
        callback.assertCalledOnceSynchronously();
    }

    @Test
    public void testNoWaitIsUnchangedWhenForced() throws Exception {
        context.getRouteController().stopRoute("echo");
        forced = true;
        // the options are set on the endpoint of the route, as another uri with the same route id would replace the
        // kamelet route with a new, started one
        KameletEndpoint endpoint = context.getEndpoint("kamelet:echo/echo?timeout=60000", KameletEndpoint.class);
        for (boolean block : new boolean[] { false, true }) {
            endpoint.setBlock(block);
            endpoint.setTimeout(block ? 0 : 60000);
            Producer producer = endpoint.createProducer();
            producers.add(producer);
            producer.start();
            Exchange exchange = new DefaultExchange(context);
            ((AsyncProducer) producer).process(exchange, doneSync -> {
            });
            String option = block ? "timeout=0" : "block=false";
            assertThat(exchange.getException()).as(option).isInstanceOf(KameletConsumerNotAvailableException.class);
            assertThat(exchange.getExchangeExtension().isInterrupted()).as(option).isFalse();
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
            assertThat(calls.get()).as("The callback should be called once").isEqualTo(1);
            assertThat(doneSync).as("The callback should be called with doneSync").isTrue();
        }
    }

    @Override
    protected RoutesBuilder createRouteBuilder() {
        return new RouteBuilder() {
            @Override
            public void configure() {
                routeTemplate("echo")
                        .from("kamelet:source")
                        .to("mock:kamelet");

                from("direct:start")
                        .to("kamelet:echo/echo?timeout=60000");
            }
        };
    }
}
