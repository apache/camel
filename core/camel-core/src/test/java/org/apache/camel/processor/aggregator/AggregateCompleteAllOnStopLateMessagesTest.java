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

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import org.apache.camel.ContextTestSupport;
import org.apache.camel.Exchange;
import org.apache.camel.Processor;
import org.apache.camel.builder.AggregationStrategies;
import org.apache.camel.builder.NotifyBuilder;
import org.apache.camel.builder.RouteBuilder;
import org.apache.camel.component.mock.MockEndpoint;
import org.junit.jupiter.api.Test;

import static org.awaitility.Awaitility.await;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * completeAllOnStop completes the groups when the route or the CamelContext stops, before the graceful shutdown waits
 * for the inflight and pending exchanges. The consumer (seda here) keeps consuming during that wait, and the group its
 * messages form then must be completed too, so that the stop drains within the shutdown timeout and the messages are
 * not lost.
 */
public class AggregateCompleteAllOnStopLateMessagesTest extends ContextTestSupport {

    private final CountDownLatch blocked = new CountDownLatch(1);
    private final CountDownLatch release = new CountDownLatch(1);

    @Test
    public void testMessagesConsumedWhileCamelContextStopsAreCompleted() throws Exception {
        MockEndpoint out = getMockEndpoint("mock:out");
        doTestMessagesConsumedWhileStopping("seda:in", out, () -> context.stop());

        assertFalse(context.getShutdownStrategy().isTimeoutOccurred(),
                "the stop should drain within the shutdown timeout");
        assertEquals(List.of("m0", "m1", "m2", "m3"), bodies(out));
    }

    @Test
    public void testMessagesConsumedWhileRouteStopsAreCompleted() throws Exception {
        // the route of the output keeps running when only the route of the aggregator stops, so the groups reach
        // it, even through a seda queue
        MockEndpoint out = getMockEndpoint("mock:routeOut");
        doTestMessagesConsumedWhileStopping("seda:routeIn", out,
                () -> context.getRouteController().stopRoute("routeAgg"));

        assertFalse(context.getShutdownStrategy().isTimeoutOccurred(),
                "the stop of the route should drain within the shutdown timeout");
        await().atMost(10, TimeUnit.SECONDS).until(() -> out.getReceivedCounter() >= 2);
        assertEquals(List.of("m0", "m1", "m2", "m3"), bodies(out));
    }

    private void doTestMessagesConsumedWhileStopping(String uri, MockEndpoint out, Stopper stopper) throws Exception {
        // shorter than the default, so that a stop that waits for the group runs out of time sooner, and long
        // enough for a loaded CI machine
        context.getShutdownStrategy().setTimeout(10);

        NotifyBuilder first = new NotifyBuilder(context).whenDone(1).create();
        template.sendBody(uri, "m0");
        assertTrue(first.matches(10, TimeUnit.SECONDS));

        // m1 is in flight (blocked before the aggregator), and m2 and m3 wait in the seda queue
        template.sendBody(uri, "m1");
        assertTrue(blocked.await(10, TimeUnit.SECONDS));
        template.sendBody(uri, "m2");
        template.sendBody(uri, "m3");

        ExecutorService executor = Executors.newSingleThreadExecutor();
        try {
            Future<?> stop = executor.submit(() -> {
                stopper.stop();
                return null;
            });
            // the stop completes the group of m0 first, while m1 is still in flight
            await().atMost(10, TimeUnit.SECONDS).until(() -> out.getReceivedCounter() >= 1);
            release.countDown();
            stop.get(20, TimeUnit.SECONDS);
        } finally {
            release.countDown();
            executor.shutdownNow();
        }
    }

    private static List<String> bodies(MockEndpoint out) {
        List<String> bodies = new ArrayList<>();
        for (Exchange e : out.getReceivedExchanges()) {
            for (Object o : e.getMessage().getBody(List.class)) {
                bodies.add((String) o);
            }
        }
        bodies.sort(null);
        return bodies;
    }

    @FunctionalInterface
    private interface Stopper {
        void stop() throws Exception;
    }

    @Override
    protected RouteBuilder createRouteBuilder() {
        return new RouteBuilder() {
            @Override
            public void configure() {
                Processor blockOnM1 = e -> {
                    if ("m1".equals(e.getMessage().getBody(String.class))) {
                        blocked.countDown();
                        assertTrue(release.await(10, TimeUnit.SECONDS));
                    }
                };

                from("seda:in").routeId("agg")
                        .process(blockOnM1)
                        .aggregate(constant(true), AggregationStrategies.groupedBody()).completionSize(100)
                        .completeAllOnStop()
                        .to("mock:out");

                from("seda:routeIn").routeId("routeAgg")
                        .process(blockOnM1)
                        .aggregate(constant(true), AggregationStrategies.groupedBody()).completionSize(100)
                        .completeAllOnStop()
                        .to("seda:routeOut");

                from("seda:routeOut").routeId("routeOut")
                        .to("mock:routeOut");
            }
        };
    }
}
