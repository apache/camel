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

import java.util.Arrays;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

import org.apache.camel.Component;
import org.apache.camel.Consumer;
import org.apache.camel.ContextTestSupport;
import org.apache.camel.Endpoint;
import org.apache.camel.Exchange;
import org.apache.camel.Processor;
import org.apache.camel.Producer;
import org.apache.camel.RouteStoppingException;
import org.apache.camel.builder.RouteBuilder;
import org.apache.camel.support.DefaultComponent;
import org.apache.camel.support.DefaultConsumer;
import org.apache.camel.support.DefaultEndpoint;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;

import static org.awaitility.Awaitility.await;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * A consumer whose listener thread Camel does not own, and which waits for that thread when it stops (as a messaging
 * library listener container does). The thread sends to a stopped direct route and waits for its consumer. A forced
 * shutdown of the CamelContext must end that wait (CAMEL-28347).
 */
@Timeout(60)
public class DirectProducerForeignListenerShutdownTest extends ContextTestSupport {

    private final CountDownLatch go = new CountDownLatch(1);
    private final CompletableFuture<Exchange> sent = new CompletableFuture<>();
    private volatile Thread listener;

    @AfterEach
    public void release() {
        go.countDown();
    }

    @Test
    public void testForcedShutdownEndsWaitOfForeignListener() throws Exception {
        context.getRouteController().stopRoute("b");
        go.countDown();
        await().atMost(10, TimeUnit.SECONDS).until(this::listenerWaitsForConsumer);

        context.getShutdownStrategy().setTimeout(1);
        long start = System.nanoTime();
        CompletableFuture<Void> stopped = CompletableFuture.runAsync(() -> context.stop());

        Exchange exchange = sent.get(15, TimeUnit.SECONDS);
        long waitedMillis = TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - start);
        stopped.get(15, TimeUnit.SECONDS);
        assertTrue(context.getShutdownStrategy().isForceShutdown(), "The shutdown should have been forced");
        assertInstanceOf(RouteStoppingException.class, exchange.getException());
        assertTrue(waitedMillis < 10000, "The listener waited " + waitedMillis + " millis after the stop");
    }

    private boolean listenerWaitsForConsumer() {
        Thread t = listener;
        return t != null && (t.getState() == Thread.State.WAITING || t.getState() == Thread.State.TIMED_WAITING)
                && Arrays.stream(t.getStackTrace())
                        .anyMatch(e -> e.getClassName().equals(DirectComponent.class.getName())
                                && e.getMethodName().equals("getConsumer"));
    }

    @Override
    protected RouteBuilder createRouteBuilder() {
        return new RouteBuilder() {
            public void configure() {
                context.addComponent("listener", new DefaultComponent() {
                    @Override
                    protected Endpoint createEndpoint(String uri, String remaining, Map<String, Object> parameters) {
                        return new ListenerEndpoint(uri, this);
                    }
                });

                from("listener:messages").routeId("listener").to("direct:b?timeout=60000");

                from("direct:b").routeId("b").to("mock:b");
            }
        };
    }

    private final class ListenerEndpoint extends DefaultEndpoint {

        ListenerEndpoint(String uri, Component component) {
            super(uri, component);
        }

        @Override
        public Producer createProducer() {
            throw new UnsupportedOperationException();
        }

        @Override
        public Consumer createConsumer(Processor processor) {
            return new ListenerConsumer(this, processor);
        }
    }

    /**
     * Receives one message on its own thread once the test says go, and waits for that thread when it stops, without
     * interrupting it.
     */
    private final class ListenerConsumer extends DefaultConsumer {

        ListenerConsumer(Endpoint endpoint, Processor processor) {
            super(endpoint, processor);
        }

        @Override
        protected void doStart() throws Exception {
            super.doStart();
            Thread t = new Thread(() -> {
                try {
                    go.await();
                } catch (InterruptedException e) {
                    return;
                }
                Exchange exchange = createExchange(false);
                exchange.getMessage().setBody("message");
                try {
                    getProcessor().process(exchange);
                } catch (Exception e) {
                    exchange.setException(e);
                }
                sent.complete(exchange);
            }, "foreign-listener");
            listener = t;
            t.start();
        }

        @Override
        protected void doStop() throws Exception {
            Thread t = listener;
            long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(40);
            while (t != null && t.isAlive() && System.nanoTime() < deadline) {
                try {
                    t.join(100);
                } catch (InterruptedException e) {
                    // the listener container keeps waiting for its thread
                }
            }
            super.doStop();
        }
    }
}
