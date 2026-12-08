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

import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

import org.apache.camel.ContextTestSupport;
import org.apache.camel.builder.RouteBuilder;
import org.apache.camel.component.mock.MockEndpoint;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

import static org.awaitility.Awaitility.await;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotSame;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Regression tests for CAMEL-27896:
 * <ul>
 * <li>size=1000 (the SEDA default) or size=Integer.MAX_VALUE on an endpoint created after context start must not be
 * treated as "not set" and must not be overridden by the component default.</li>
 * <li>concurrentConsumers=1 with virtualThreadPerTask=true must be preserved and must not be reset to 0.</li>
 * <li>A component-level concurrentConsumers (N≠1) with virtualThreadPerTask=true on the endpoint must be
 * preserved.</li>
 * </ul>
 */
class SedaSentinelTest extends ContextTestSupport {

    /**
     * Per-message release latches: the processor in the concurrency-check route holds each message until the test
     * releases it. Sized for 3 messages in {@link #testVirtualThreadsWithConcurrentConsumersOneEnforcesLimit()}.
     */
    private final CountDownLatch[] releaseLatches = {
            new CountDownLatch(1), new CountDownLatch(1), new CountDownLatch(1) };
    /** Signals when each message has entered the processor (i.e. is "in flight"). */
    private final CountDownLatch[] busyLatches = {
            new CountDownLatch(1), new CountDownLatch(1), new CountDownLatch(1) };
    private final AtomicInteger msgIndex = new AtomicInteger();
    private final AtomicInteger active = new AtomicInteger();
    private final AtomicInteger maxActive = new AtomicInteger();

    @AfterEach
    void releaseAll() {
        for (CountDownLatch l : releaseLatches) {
            l.countDown();
        }
    }

    // ── size sentinel ──────────────────────────────────────────────────────

    /**
     * When a user explicitly sets size=1000 (which equals SedaConstants.QUEUE_SIZE) on an endpoint that is created
     * after context start, the size must not be silently treated as "not set" and must not be replaced by the component
     * default.
     */
    @Test
    void testExplicitSizeOfDefaultValueIsRespected() throws Exception {
        // The component has a custom queueSize different from the endpoint's explicit size=1000.
        SedaComponent comp = context.getComponent("seda", SedaComponent.class);
        int originalComponentQueueSize = comp.getQueueSize();
        comp.setQueueSize(42);
        try {
            // Create endpoint after context start with size explicitly set to 1000.
            SedaEndpoint ep = context.getEndpoint("seda:sentinelQueue1000?size=1000", SedaEndpoint.class);
            ep.getQueue(); // force queue creation
            assertEquals(1000, ep.getQueue().remainingCapacity(),
                    "Explicitly set size=1000 must be respected even though it matches SedaConstants.QUEUE_SIZE");
        } finally {
            comp.setQueueSize(originalComponentQueueSize);
        }
    }

    /**
     * When a user explicitly sets size=Integer.MAX_VALUE on an endpoint (unbounded queue), the size must not be
     * silently treated as "not set" and replaced by the component default.
     */
    @Test
    void testExplicitSizeMaxValueIsRespected() throws Exception {
        SedaComponent comp = context.getComponent("seda", SedaComponent.class);
        int originalComponentQueueSize = comp.getQueueSize();
        comp.setQueueSize(42);
        try {
            SedaEndpoint ep = context.getEndpoint("seda:sentinelQueueMax?size=" + Integer.MAX_VALUE, SedaEndpoint.class);
            ep.getQueue();
            assertEquals(Integer.MAX_VALUE, ep.getQueue().remainingCapacity(),
                    "Explicitly set size=Integer.MAX_VALUE must be respected and must not be replaced by the component default");
        } finally {
            comp.setQueueSize(originalComponentQueueSize);
        }
    }

    /**
     * Regression for CAMEL-27896: when an unbounded shared queue is first registered (without an explicit size, with a
     * component queueSize of 0), a second distinct endpoint that explicitly sets size=Integer.MAX_VALUE must not throw
     * {@link IllegalArgumentException} due to a size mismatch (null vs. MAX_VALUE). Both mean "unbounded".
     */
    @Test
    void testSharedUnboundedQueueWithExplicitMaxValueDoesNotThrow() throws Exception {
        SedaComponent comp = context.getComponent("seda", SedaComponent.class);
        int originalQueueSize = comp.getQueueSize();
        comp.setQueueSize(0); // component default is unbounded
        try {
            // ep1 registers the queue without an explicit size; the component default of 0 creates an unbounded queue
            // (stored as null in QueueReference).
            SedaEndpoint ep1 = context.getEndpoint("seda:sharedUnbounded2", SedaEndpoint.class);
            ep1.getQueue(); // force queue registration

            // ep2 uses a different URI (blockWhenFull=true) that maps to the same queue key "seda:sharedUnbounded2".
            // It explicitly sets size=MAX_VALUE, which also means unbounded.
            // Before the fix, this threw IllegalArgumentException because MAX_VALUE != null.
            SedaEndpoint ep2 = context.getEndpoint(
                    "seda:sharedUnbounded2?size=" + Integer.MAX_VALUE + "&blockWhenFull=true", SedaEndpoint.class);
            ep2.getQueue(); // must not throw IllegalArgumentException

            // ep1 and ep2 are distinct endpoint instances (different URIs)
            assertNotSame(ep1, ep2, "ep1 and ep2 must be distinct endpoint instances");
            // Both must share the same underlying queue
            assertSame(ep1.getQueue(), ep2.getQueue(), "Both endpoints must share the same queue instance");
            // The queue must be unbounded
            assertEquals(Integer.MAX_VALUE, ep1.getQueue().remainingCapacity(),
                    "Shared unbounded queue must remain unbounded");
        } finally {
            comp.setQueueSize(originalQueueSize);
        }
    }

    /**
     * Regression for CAMEL-27896: a sizeless endpoint joining an unbounded queue registered by a {@code size=MAX_VALUE}
     * endpoint must not throw {@link IllegalArgumentException}. This covers the same-direction complement of
     * {@link #testSharedUnboundedQueueWithExplicitMaxValueDoesNotThrow}: ep1 creates the queue as unbounded (via
     * MAX_VALUE), ep2 has no explicit size; the size-compatibility check must treat the existing unbounded queue as
     * MAX_VALUE so the comparison succeeds.
     */
    @Test
    void testSizelessEndpointJoinsMaxValueUnboundedQueue() throws Exception {
        SedaComponent comp = context.getComponent("seda", SedaComponent.class);
        int originalQueueSize = comp.getQueueSize();
        comp.setQueueSize(42); // non-default component size, to verify it is not used
        try {
            // ep1: explicit size=MAX_VALUE -> creates unbounded queue (stored with size=null in QueueReference)
            SedaEndpoint ep1 = context.getEndpoint(
                    "seda:startupMaxValue?size=" + Integer.MAX_VALUE, SedaEndpoint.class);
            ep1.getQueue(); // force queue registration

            // ep2: no size -> getOrCreateQueue receives null; the existing-queue check treats
            // ref.getSize()==null (unbounded) as MAX_VALUE, so MAX_VALUE==MAX_VALUE -> no IAE
            SedaEndpoint ep2 = context.getEndpoint(
                    "seda:startupMaxValue?blockWhenFull=true", SedaEndpoint.class);
            ep2.getQueue(); // must not throw IllegalArgumentException

            assertNotSame(ep1, ep2, "ep1 and ep2 must be distinct endpoint instances");
            assertSame(ep1.getQueue(), ep2.getQueue(), "Both endpoints must share the same queue instance");
            assertEquals(Integer.MAX_VALUE, ep1.getQueue().remainingCapacity(),
                    "Queue registered as unbounded must remain unbounded");
        } finally {
            comp.setQueueSize(originalQueueSize);
        }
    }

    // ── concurrentConsumers sentinel ───────────────────────────────────────

    /**
     * When a user explicitly sets concurrentConsumers=1 together with virtualThreadPerTask=true, the value must be
     * preserved and must not be reset to 0 by doInit().
     */
    @Test
    void testConcurrentConsumersOneWithVirtualThreadsIsRespected() throws Exception {
        // The route uses concurrentConsumers=1 explicitly with virtualThreadPerTask=true.
        // If the bug is present, doInit() would reset it to 0.
        SedaEndpoint ep = context.getEndpoint(
                "seda:vtQueueExplicit1?virtualThreadPerTask=true&concurrentConsumers=1",
                SedaEndpoint.class);
        // The endpoint is already initialised by context.getEndpoint(); getConcurrentConsumers() reflects doInit().
        assertEquals(1, ep.getConcurrentConsumers(),
                "Explicitly set concurrentConsumers=1 must not be overridden to 0 when virtualThreadPerTask=true");
    }

    /**
     * When virtualThreadPerTask=true and concurrentConsumers is not set, the default must be changed to 0 (unlimited),
     * because the fixed default of 1 defeats the purpose of thread-per-task mode.
     */
    @Test
    void testConcurrentConsumersDefaultsToZeroWithVirtualThreads() throws Exception {
        SedaEndpoint ep = context.getEndpoint(
                "seda:vtQueueDefault1?virtualThreadPerTask=true",
                SedaEndpoint.class);
        assertEquals(0, ep.getConcurrentConsumers(),
                "When virtualThreadPerTask=true and concurrentConsumers is not set explicitly, it should default to 0");
    }

    /**
     * When the SEDA component has a custom concurrentConsumers default (e.g. 3) and an endpoint uses
     * virtualThreadPerTask=true without an explicit concurrentConsumers, the component value must be preserved.
     */
    @Test
    void testComponentConcurrentConsumersPreservedWithVirtualThreads() throws Exception {
        SedaComponent comp = context.getComponent("seda", SedaComponent.class);
        int originalConcurrentConsumers = comp.getConcurrentConsumers();
        comp.setConcurrentConsumers(3);
        try {
            SedaEndpoint ep = context.getEndpoint(
                    "seda:vtQueueCompDefault?virtualThreadPerTask=true",
                    SedaEndpoint.class);
            assertEquals(3, ep.getConcurrentConsumers(),
                    "Component-level concurrentConsumers=3 must not be reset to 0 when virtualThreadPerTask=true");
        } finally {
            comp.setConcurrentConsumers(originalConcurrentConsumers);
        }
    }

    /**
     * Full route smoke test: an endpoint with virtualThreadPerTask=true and concurrentConsumers=1 must actually process
     * messages correctly.
     */
    @Test
    void testVirtualThreadsWithConcurrentConsumersOneProcessesMessages() throws Exception {
        MockEndpoint mock = getMockEndpoint("mock:vtResult1");
        mock.expectedMessageCount(3);

        for (int i = 0; i < 3; i++) {
            template.sendBody("seda:vtQueueRoute1?virtualThreadPerTask=true&concurrentConsumers=1", "msg" + i);
        }

        mock.assertIsSatisfied();
    }

    /**
     * Verifies that concurrentConsumers=1 is enforced at runtime: at most one message is processed at the same time.
     * <p>
     * The processor holds each message until the test explicitly releases it. Messages 0, 1, and 2 are sent
     * asynchronously; with the limit in effect, only message 0 enters the processor while 1 and 2 wait in the queue.
     */
    @Test
    void testVirtualThreadsWithConcurrentConsumersOneEnforcesLimit() throws Exception {
        MockEndpoint mock = getMockEndpoint("mock:vtConcCheck");
        mock.expectedMessageCount(3);

        // Send all 3 asynchronously so they all arrive before any is processed.
        for (int i = 0; i < 3; i++) {
            template.asyncSendBody("seda:vtQueueConcCheck?virtualThreadPerTask=true&concurrentConsumers=1", "msg" + i);
        }

        // Message 0 must become active; 1 and 2 must remain queued.
        assertTrue(busyLatches[0].await(10, TimeUnit.SECONDS), "Message 0 never entered the processor");
        // With concurrentConsumers=1, no second message must start while message 0 is held.
        await().during(200, TimeUnit.MILLISECONDS).atMost(5, TimeUnit.SECONDS)
                .until(() -> active.get() == 1 && busyLatches[1].getCount() == 1);

        // Release messages one by one, verifying sequential processing each time.
        for (int i = 0; i < 2; i++) {
            releaseLatches[i].countDown();
            assertTrue(busyLatches[i + 1].await(10, TimeUnit.SECONDS),
                    "Message " + (i + 1) + " never entered the processor after releasing message " + i);
            await().during(100, TimeUnit.MILLISECONDS).atMost(5, TimeUnit.SECONDS)
                    .until(() -> active.get() == 1);
        }
        releaseLatches[2].countDown();

        mock.assertIsSatisfied();
        assertEquals(1, maxActive.get(),
                "At most one message must be processed at a time with concurrentConsumers=1");
    }

    @Override
    protected RouteBuilder createRouteBuilder() {
        return new RouteBuilder() {
            @Override
            public void configure() {
                from("seda:vtQueueRoute1?virtualThreadPerTask=true&concurrentConsumers=1")
                        .to("mock:vtResult1");

                from("seda:vtQueueConcCheck?virtualThreadPerTask=true&concurrentConsumers=1")
                        .process(e -> {
                            int idx = msgIndex.getAndIncrement();
                            int a = active.incrementAndGet();
                            maxActive.accumulateAndGet(a, Math::max);
                            try {
                                busyLatches[idx].countDown();
                                assertTrue(releaseLatches[idx].await(10, TimeUnit.SECONDS),
                                        "Release latch " + idx + " timed out");
                            } finally {
                                active.decrementAndGet();
                            }
                        })
                        .to("mock:vtConcCheck");
            }
        };
    }
}
