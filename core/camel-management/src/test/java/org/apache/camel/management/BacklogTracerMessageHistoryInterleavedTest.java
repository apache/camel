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
package org.apache.camel.management;

import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import org.apache.camel.Exchange;
import org.apache.camel.builder.RouteBuilder;
import org.apache.camel.spi.BacklogTracer;
import org.apache.camel.spi.BacklogTracerEventMessage;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.DisabledOnOs;
import org.junit.jupiter.api.condition.OS;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * The latest message history must keep updating when exchanges interleave, including when an exchange that is already
 * in flight reaches the end of its route just after another exchange completed its history.
 */
@DisabledOnOs(OS.AIX)
public class BacklogTracerMessageHistoryInterleavedTest extends ManagementTestSupport {

    private final CountDownLatch firstWaiting = new CountDownLatch(1);
    private final CountDownLatch releaseFirst = new CountDownLatch(1);
    private final CountDownLatch secondWaiting = new CountDownLatch(1);
    private final CountDownLatch releaseSecond = new CountDownLatch(1);

    @Test
    public void testHistoryUpdatesAfterInterleavedExchanges() throws Exception {
        // The first exchange begins the history, then waits in the middle of the route
        Future<Exchange> first = template.asyncSend("direct:start", exchange -> exchange.getMessage().setBody("first"));
        assertTrue(firstWaiting.await(10, TimeUnit.SECONDS));

        // The second exchange starts while the history belongs to the first one, then waits at the end of the route
        Future<Exchange> second = template.asyncSend("direct:start", exchange -> exchange.getMessage().setBody("second"));
        assertTrue(secondWaiting.await(10, TimeUnit.SECONDS));

        // The first exchange completes the history
        releaseFirst.countDown();
        first.get(10, TimeUnit.SECONDS);

        // The next event is the last event of the second exchange, which must not begin a new history
        releaseSecond.countDown();
        second.get(10, TimeUnit.SECONDS);

        Exchange third = template.send("direct:start", exchange -> exchange.getMessage().setBody("third"));

        BacklogTracer tracer = context.getCamelContextExtension().getContextPlugin(BacklogTracer.class);
        List<BacklogTracerEventMessage> events = tracer.dumpLatestMessageHistory();
        assertFalse(events.isEmpty());
        assertTrue(events.get(0).isFirst());
        assertTrue(events.get(events.size() - 1).isLast());
        events.forEach(event -> assertEquals(third.getExchangeId(), event.getExchangeId()));
    }

    @Override
    protected RouteBuilder createRouteBuilder() {
        return new RouteBuilder() {
            @Override
            public void configure() {
                context.setUseBreadcrumb(false);
                context.setBacklogTracing(true);
                context.setMessageHistory(true);

                from("direct:start").routeId("myRoute")
                        .process(exchange -> {
                            if ("first".equals(exchange.getMessage().getBody())) {
                                firstWaiting.countDown();
                                releaseFirst.await(10, TimeUnit.SECONDS);
                            }
                        }).id("waitFirst")
                        .to("mock:result").id("result")
                        .process(exchange -> {
                            if ("second".equals(exchange.getMessage().getBody())) {
                                secondWaiting.countDown();
                                releaseSecond.await(10, TimeUnit.SECONDS);
                            }
                        }).id("waitSecond");
            }
        };
    }
}
