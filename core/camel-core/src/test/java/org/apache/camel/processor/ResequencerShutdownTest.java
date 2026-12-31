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
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

import org.apache.camel.ContextTestSupport;
import org.apache.camel.Exchange;
import org.apache.camel.builder.RouteBuilder;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * The messages that wait in the resequencer are only in memory, and their callers were told that they succeeded. So a
 * shutdown sends them, in order. When only the route is stopped or suspended, they are kept.
 */
@Timeout(60)
class ResequencerShutdownTest extends ContextTestSupport {

    private final List<String> received = new CopyOnWriteArrayList<>();
    private final CountDownLatch blocked = new CountDownLatch(1);

    @ParameterizedTest
    @ValueSource(strings = { "batch", "stream", "streamAsync", "batchSeda", "streamSeda" })
    void shutdownSendsTheWaitingMessages(String route) {
        send(route, 1, 5, 3);
        assertEquals(List.of(), received);

        context.stop();

        assertEquals(List.of("1", "3", "5"), received);
    }

    @Test
    void shutdownWaitsForAsynchronousStepsOfTheBatch() {
        send("batchAsync", 1, 5, 3);

        context.stop();

        // a batch does not wait for a message before it sends the next one, so the steps can end in another order
        assertEquals(List.of("1", "3", "5"), received.stream().sorted().toList());
    }

    @ParameterizedTest
    @ValueSource(strings = { "batch", "stream" })
    void aFailedMessageDoesNotStopTheOthers(String route) {
        send(route, 1, 13, 14);

        context.stop();

        // 13 fails
        assertEquals(List.of("1", "14"), received);
    }

    @ParameterizedTest
    @ValueSource(strings = { "batch", "stream" })
    void stoppedAndSuspendedRouteKeepsTheMessages(String route) throws Exception {
        send(route, 1, 5, 3);

        context.getRouteController().suspendRoute(route);
        context.getRouteController().resumeRoute(route);
        context.getRouteController().stopRoute(route);
        assertEquals(List.of(), received);

        context.getRouteController().startRoute(route);
        send(route, 2);
        context.stop();

        assertEquals(List.of("1", "2", "3", "5"), received);
    }

    @ParameterizedTest
    @ValueSource(strings = { "batchBlocked", "streamBlocked" })
    void forcedShutdownDoesNotSendTheOtherMessages(String route) throws Exception {
        context.getShutdownStrategy().setTimeout(1);
        send(route, 1, 5, 3);

        Thread stop = new Thread(() -> context.stop());
        stop.start();
        assertTrue(blocked.await(20, TimeUnit.SECONDS));
        // the shutdown times out while the first message is processed, and interrupts it
        stop.join(TimeUnit.SECONDS.toMillis(40));

        assertFalse(stop.isAlive());
        assertEquals(List.of("1"), received);
    }

    @Test
    void nothingWaiting() {
        context.stop();

        assertEquals(List.of(), received);
    }

    private void send(String route, int... numbers) {
        for (int number : numbers) {
            Exchange out = template.send("direct:" + route, e -> {
                e.getMessage().setBody("" + number);
                e.getMessage().setHeader("seq", (long) number);
            });
            assertNull(out.getException());
        }
    }

    private void receive(Exchange exchange) {
        String body = exchange.getMessage().getBody(String.class);
        if ("13".equals(body)) {
            throw new IllegalArgumentException("Forced");
        }
        received.add(body);
    }

    private void receiveAndBlock(Exchange exchange) throws Exception {
        receive(exchange);
        blocked.countDown();
        Thread.sleep(TimeUnit.SECONDS.toMillis(30));
    }

    @Override
    protected RouteBuilder createRouteBuilder() {
        return new RouteBuilder() {
            @Override
            public void configure() {
                // no test waits as long as this timeout
                long timeout = 120000;

                from("direct:batch").routeId("batch")
                        .resequence(header("seq")).batch().timeout(timeout)
                        .process(e -> receive(e));
                from("direct:stream").routeId("stream")
                        .resequence(header("seq")).stream().timeout(timeout)
                        .process(e -> receive(e));

                // the last step runs in another thread
                from("direct:batchAsync").routeId("batchAsync")
                        .resequence(header("seq")).batch().timeout(timeout)
                        .delay(100).asyncDelayed().process(e -> receive(e));
                from("direct:streamAsync").routeId("streamAsync")
                        .resequence(header("seq")).stream().timeout(timeout)
                        .delay(100).asyncDelayed().process(e -> receive(e));

                // the messages go on to another route
                from("direct:batchSeda").routeId("batchSeda")
                        .resequence(header("seq")).batch().timeout(timeout)
                        .to("seda:next");
                from("direct:streamSeda").routeId("streamSeda")
                        .resequence(header("seq")).stream().timeout(timeout)
                        .to("seda:next");
                from("seda:next").routeId("next")
                        .process(e -> receive(e));

                from("direct:batchBlocked").routeId("batchBlocked")
                        .resequence(header("seq")).batch().timeout(timeout)
                        .process(e -> receiveAndBlock(e));
                from("direct:streamBlocked").routeId("streamBlocked")
                        .resequence(header("seq")).stream().timeout(timeout)
                        .process(e -> receiveAndBlock(e));
            }
        };
    }
}
