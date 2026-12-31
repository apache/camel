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
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

import org.apache.camel.ContextTestSupport;
import org.apache.camel.builder.RouteBuilder;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import static org.awaitility.Awaitility.await;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * An idle consumer must not wait for its poll timeout when Camel stops, as the waits of all consumers add up
 * (CAMEL-29081).
 */
class SedaShutdownIdleConsumersTest extends ContextTestSupport {

    // much longer than the shutdown of idle consumers may take
    private static final int POLL_TIMEOUT = 20_000;
    private static final Duration MAX_SHUTDOWN = Duration.ofSeconds(10);

    @Override
    public boolean isUseRouteBuilder() {
        return false;
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "", "&concurrentConsumers=3", "&virtualThreadPerTask=true",
            "&virtualThreadPerTask=true&concurrentConsumers=2" })
    void idleConsumersStopAtOnce(String options) throws Exception {
        CountDownLatch received = new CountDownLatch(3);
        context.getShutdownStrategy().setTimeout(60);
        context.addRoutes(new RouteBuilder() {
            @Override
            public void configure() {
                for (int i = 0; i < 3; i++) {
                    from("seda:q" + i + "?pollTimeout=" + POLL_TIMEOUT + options).process(e -> received.countDown());
                }
            }
        });
        context.start();
        // the consumers poll once the context is started
        for (int i = 0; i < 3; i++) {
            template.sendBody("seda:q" + i, "Hello");
        }
        assertTrue(received.await(20, TimeUnit.SECONDS));

        assertStopsAtOnce();
    }

    @Test
    void suspendedConsumersStopAtOnce() throws Exception {
        AtomicInteger received = new AtomicInteger();
        context.getShutdownStrategy().setTimeout(60);
        context.addRoutes(new RouteBuilder() {
            @Override
            public void configure() {
                for (int i = 0; i < 20; i++) {
                    from("seda:q" + i + "?pollTimeout=1000").routeId("route" + i).process(e -> received.incrementAndGet());
                }
            }
        });
        context.start();
        for (int i = 0; i < 20; i++) {
            // each consumer begins to wait a bit later than the one before it
            int count = i + 1;
            template.sendBody("seda:q" + i, "Hello");
            await().pollDelay(50, TimeUnit.MILLISECONDS).until(() -> received.get() == count);
            context.getRouteController().suspendRoute("route" + i);
        }

        assertStopsAtOnce();
    }

    @Test
    void processingThreadIsNotInterrupted() throws Exception {
        List<Boolean> interrupted = new CopyOnWriteArrayList<>();
        CountDownLatch processing = new CountDownLatch(1);
        CountDownLatch release = new CountDownLatch(1);
        context.addRoutes(new RouteBuilder() {
            @Override
            public void configure() {
                from("seda:in?concurrentConsumers=2&pollTimeout=" + POLL_TIMEOUT).routeId("in")
                        .process(e -> {
                            processing.countDown();
                            release.await(20, TimeUnit.SECONDS);
                            interrupted.add(Thread.currentThread().isInterrupted());
                        });
            }
        });
        context.start();
        template.sendBody("seda:in", "Hello");
        assertTrue(processing.await(20, TimeUnit.SECONDS));

        SedaConsumer consumer = (SedaConsumer) context.getRoute("in").getConsumer();
        Thread shutdown = new Thread(() -> consumer.prepareShutdown(false, false));
        shutdown.start();
        // the idle thread ends, and the other one still processes its message
        await().atMost(MAX_SHUTDOWN).until(() -> consumer.latch.getCount() == 1);
        release.countDown();
        shutdown.join(MAX_SHUTDOWN.toMillis());

        assertFalse(shutdown.isAlive());
        assertEquals(List.of(false), interrupted);
    }

    private void assertStopsAtOnce() {
        long start = System.nanoTime();
        context.stop();
        Duration took = Duration.ofNanos(System.nanoTime() - start);
        assertTrue(took.compareTo(MAX_SHUTDOWN) < 0, "The shutdown took " + took);
    }
}
