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
package org.apache.camel.impl;

import java.util.concurrent.TimeUnit;

import org.apache.camel.ContextTestSupport;
import org.apache.camel.support.DefaultScheduledPollConsumerScheduler;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;

/**
 * A polling consumer must wait long enough for the first poll of a scheduled consumer, which is done after the initial
 * delay (CAMEL-28721).
 */
public class ScheduledPollConsumerBeforePollTest extends ContextTestSupport {

    // long enough for the scheduler to not poll during a test
    private static final long INITIAL_DELAY = 600_000;

    @Test
    public void testReceiveTimeoutShorterThanInitialDelay() {
        assertNotNull(consumer.receive("scheduler:foo?initialDelay=1000", 500));
    }

    @Test
    public void testFirstPoll() throws Exception {
        MockScheduledPollConsumer consumer = createConsumer();
        try {
            assertEquals(INITIAL_DELAY + 500, consumer.beforePoll(100));
            // a longer timeout is kept
            assertEquals(INITIAL_DELAY + 501, consumer.beforePoll(INITIAL_DELAY + 501));
            assertEquals(Long.MAX_VALUE, consumer.beforePoll(Long.MAX_VALUE));

            // suspended and resumed before the first poll
            consumer.afterPoll();
            assertEquals(INITIAL_DELAY + 500, consumer.beforePoll(100));

            // only the delay counts when the first poll is done
            consumer.run();
            assertEquals(500, consumer.beforePoll(100));
            consumer.afterPoll();
            assertEquals(500, consumer.beforePoll(100));

            // the initial delay is in use again after a restart
            consumer.stop();
            assertEquals(INITIAL_DELAY + 500, consumer.beforePoll(100));
        } finally {
            consumer.stop();
        }
    }

    @Test
    public void testTimeUnit() throws Exception {
        MockScheduledPollConsumer consumer = createConsumer();
        consumer.setInitialDelay(600);
        consumer.setDelay(5);
        consumer.setTimeUnit(TimeUnit.SECONDS);
        try {
            assertEquals(605_000, consumer.beforePoll(100));
            consumer.run();
            assertEquals(5000, consumer.beforePoll(100));
        } finally {
            consumer.stop();
        }
    }

    @Test
    public void testNoWait() throws Exception {
        MockScheduledPollConsumer consumer = createConsumer();
        try {
            // does not wait for the initial delay
            assertEquals(500, consumer.beforePoll(0));
        } finally {
            consumer.stop();
        }
    }

    @Test
    public void testCustomScheduler() throws Exception {
        MockScheduledPollConsumer consumer = createConsumer();
        // has its own initial delay, so the one of the consumer is not in use
        DefaultScheduledPollConsumerScheduler scheduler = new DefaultScheduledPollConsumerScheduler();
        scheduler.setInitialDelay(INITIAL_DELAY);
        consumer.setScheduler(scheduler);
        try {
            assertEquals(500, consumer.beforePoll(100));
        } finally {
            consumer.stop();
        }
    }

    private MockScheduledPollConsumer createConsumer() {
        MockScheduledPollConsumer consumer = new MockScheduledPollConsumer(getMockEndpoint("mock:foo"), (Exception) null);
        consumer.setInitialDelay(INITIAL_DELAY);
        return consumer;
    }
}
