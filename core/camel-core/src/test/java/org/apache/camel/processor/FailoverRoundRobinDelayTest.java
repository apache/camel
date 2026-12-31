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

import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

import org.apache.camel.CamelExecutionException;
import org.apache.camel.ContextTestSupport;
import org.apache.camel.builder.RouteBuilder;
import org.apache.camel.util.StopWatch;
import org.junit.jupiter.api.Test;

import static org.awaitility.Awaitility.await;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

public class FailoverRoundRobinDelayTest extends ContextTestSupport {

    private final AtomicInteger unlimitedCalls = new AtomicInteger();
    private final AtomicInteger maxCalls = new AtomicInteger();

    @Test
    public void testRoundRobinUnlimitedPausesBetweenFailedRounds() {
        unlimitedCalls.set(0);

        // Both endpoints fail in round 1 (no pause between them), then round 2 waits ~1s and succeeds on the 3rd call.
        StopWatch watch = new StopWatch();
        Object result = template.requestBody("direct:unlimited", "Hello");
        long elapsed = watch.taken();

        assertEquals("recovered", result);
        assertEquals(3, unlimitedCalls.get());
        assertTrue(elapsed >= 800, "Expected pause of ~1s between failed rounds, was " + elapsed + " ms");
    }

    @Test
    public void testRoundRobinUnlimitedDoesNotSpinWhenAllFail() {
        unlimitedCalls.set(0);

        template.asyncSendBody("direct:alwaysFail", "Hello");

        // Wait for the first full round (2 endpoints)
        await().atMost(2, TimeUnit.SECONDS).until(() -> unlimitedCalls.get() >= 2);
        // Should pause ~1s before starting round 2 (no tight loop)
        await().during(500, TimeUnit.MILLISECONDS).atMost(700, TimeUnit.MILLISECONDS)
                .until(() -> unlimitedCalls.get() == 2);
    }

    @Test
    public void testRoundRobinWithMaxAttemptsDoesNotDelay() {
        maxCalls.set(0);

        StopWatch watch = new StopWatch();
        assertThrows(CamelExecutionException.class, () -> template.requestBody("direct:max", "Hello"));
        long elapsed = watch.taken();

        assertEquals(4, maxCalls.get());
        assertTrue(elapsed < 500, "Expected immediate failover with maximumFailoverAttempts, was " + elapsed + " ms");
    }

    @Override
    protected RouteBuilder createRouteBuilder() {
        return new RouteBuilder() {
            @Override
            public void configure() {
                from("direct:unlimited")
                        .loadBalance().failover(-1, false, true)
                        .to("direct:u1", "direct:u2");

                from("direct:u1")
                        .process(exchange -> {
                            int n = unlimitedCalls.incrementAndGet();
                            if (n <= 2) {
                                throw new IllegalArgumentException("Forced " + n);
                            }
                            exchange.getMessage().setBody("recovered");
                        });

                from("direct:u2")
                        .process(exchange -> {
                            int n = unlimitedCalls.incrementAndGet();
                            if (n <= 2) {
                                throw new IllegalArgumentException("Forced " + n);
                            }
                            exchange.getMessage().setBody("recovered");
                        });

                from("direct:alwaysFail")
                        .loadBalance().failover(-1, false, true)
                        .to("direct:f1", "direct:f2");

                from("direct:f1")
                        .process(exchange -> {
                            unlimitedCalls.incrementAndGet();
                            throw new IllegalArgumentException("Always fails 1");
                        });

                from("direct:f2")
                        .process(exchange -> {
                            unlimitedCalls.incrementAndGet();
                            throw new IllegalArgumentException("Always fails 2");
                        });

                from("direct:max")
                        .loadBalance().failover(3, false, true)
                        .to("direct:m1", "direct:m2");

                from("direct:m1")
                        .process(exchange -> {
                            maxCalls.incrementAndGet();
                            throw new IllegalArgumentException("Max fail 1");
                        });

                from("direct:m2")
                        .process(exchange -> {
                            maxCalls.incrementAndGet();
                            throw new IllegalArgumentException("Max fail 2");
                        });
            }
        };
    }
}
