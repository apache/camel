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
package org.apache.camel.processor;

import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.TimeUnit;

import org.apache.camel.CamelExecutionException;
import org.apache.camel.ContextTestSupport;
import org.apache.camel.Exchange;
import org.apache.camel.RouteStoppingException;
import org.apache.camel.builder.RouteBuilder;
import org.apache.camel.util.StopWatch;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import static org.awaitility.Awaitility.await;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Round robin waits before it starts again, when all the endpoints have failed.
 */
class FailoverRoundRobinDelayTest extends ContextTestSupport {

    // the thread and the time of each call
    private final List<Thread> threads = new CopyOnWriteArrayList<>();
    private final List<Long> times = new CopyOnWriteArrayList<>();
    private volatile int failures;

    @BeforeEach
    void clear() {
        threads.clear();
        times.clear();
    }

    @Test
    void defaultDelayWhenItNeverGivesUp() {
        failures = 3;
        assertEquals("ok", template.requestBody("direct:default", "hello"));

        assertEquals(4, times.size());
        // the failover inside a round is immediate
        assertTrue(millis(0, 1) < 500, "Was " + millis(0, 1));
        assertTrue(millis(1, 2) >= 900, "Was " + millis(1, 2));
        assertTrue(millis(2, 3) < 500, "Was " + millis(2, 3));
    }

    @Test
    void configuredDelay() {
        failures = 4;
        assertEquals("ok", template.requestBody("direct:configured", "hello"));

        assertEquals(5, times.size());
        assertTrue(millis(1, 2) >= 180 && millis(1, 2) < 900, "Was " + millis(1, 2));
        assertTrue(millis(3, 4) >= 180 && millis(3, 4) < 900, "Was " + millis(3, 4));
    }

    @Test
    void noDelay() {
        failures = 1000;
        StopWatch watch = new StopWatch();
        assertEquals("ok", template.requestBody("direct:none", "hello"));

        assertEquals(1001, times.size());
        assertTrue(watch.taken() < 10000, "Was " + watch.taken());
    }

    @Test
    void noDefaultDelayWithMaximumFailoverAttempts() {
        failures = Integer.MAX_VALUE;
        assertThrows(CamelExecutionException.class, () -> template.requestBody("direct:maximum", "hello"));

        assertEquals(6, times.size());
        assertTrue(millis(0, 5) < 900, "Was " + millis(0, 5));
    }

    @Test
    void configuredDelayWithMaximumFailoverAttempts() {
        failures = Integer.MAX_VALUE;
        assertThrows(CamelExecutionException.class, () -> template.requestBody("direct:maximumConfigured", "hello"));

        assertEquals(4, times.size());
        assertTrue(millis(1, 2) >= 180, "Was " + millis(1, 2));
    }

    @Test
    void transactedStaysOnTheSameThread() {
        failures = 3;
        assertEquals("ok", template.requestBody("direct:transacted", "hello"));

        assertEquals(4, times.size());
        assertTrue(millis(1, 2) >= 180, "Was " + millis(1, 2));
        assertEquals(1, threads.stream().distinct().count());
    }

    @Test
    void stopWhileWaiting() {
        failures = Integer.MAX_VALUE;
        CompletableFuture<Exchange> future = template.asyncSend("direct:long", e -> e.getMessage().setBody("hello"));
        await().atMost(5, TimeUnit.SECONDS).until(() -> times.size() == 2);

        StopWatch watch = new StopWatch();
        context.getShutdownStrategy().setTimeout(1);
        context.stop();
        assertTrue(watch.taken() < 10000, "Was " + watch.taken());

        // the exchange is failed, and not forgotten
        Exchange exchange = future.orTimeout(5, TimeUnit.SECONDS).join();
        assertInstanceOf(RouteStoppingException.class, exchange.getException());
        assertEquals(2, times.size());
    }

    private long millis(int from, int to) {
        return TimeUnit.NANOSECONDS.toMillis(times.get(to) - times.get(from));
    }

    private void call(Exchange exchange) {
        threads.add(Thread.currentThread());
        times.add(System.nanoTime());
        if (times.size() <= failures) {
            throw new IllegalArgumentException("Forced");
        }
        exchange.getMessage().setBody("ok");
    }

    @Override
    protected RouteBuilder createRouteBuilder() {
        return new RouteBuilder() {
            @Override
            public void configure() {
                errorHandler(noErrorHandler());

                from("direct:default")
                        .loadBalance().failover(-1, false, true).to("direct:a", "direct:b");
                from("direct:configured")
                        .loadBalance().failover(-1, false, true, false, "200ms").to("direct:a", "direct:b");
                from("direct:none")
                        .loadBalance().failover(-1, false, true, false, "0").to("direct:a", "direct:b");
                from("direct:maximum")
                        .loadBalance().failover(5, false, true).to("direct:a", "direct:b");
                from("direct:maximumConfigured")
                        .loadBalance().failover(3, false, true, false, "200ms").to("direct:a", "direct:b");
                from("direct:transacted")
                        .process(e -> e.getUnitOfWork().beginTransactedBy("test"))
                        .loadBalance().failover(-1, false, true, false, "200ms").to("direct:a", "direct:b").end()
                        .process(e -> e.getUnitOfWork().endTransactedBy("test"));
                from("direct:long")
                        .loadBalance().failover(-1, false, true, false, "1m").to("direct:a", "direct:b");

                from("direct:a").process(FailoverRoundRobinDelayTest.this::call);
                from("direct:b").process(FailoverRoundRobinDelayTest.this::call);
            }
        };
    }
}
