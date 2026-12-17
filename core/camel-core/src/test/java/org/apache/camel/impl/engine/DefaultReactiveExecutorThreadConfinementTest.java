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
package org.apache.camel.impl.engine;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.ThreadFactory;
import java.util.concurrent.TimeUnit;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

public class DefaultReactiveExecutorThreadConfinementTest {

    @Test
    public void testPlatformThreadWorkersAreIsolated() throws Exception {
        assertWorkerIsolation(Thread.ofPlatform().factory());
    }

    @Test
    public void testVirtualThreadWorkersAreIsolated() throws Exception {
        assertWorkerIsolation(Thread.ofVirtual().factory());
    }

    private static void assertWorkerIsolation(ThreadFactory threadFactory) throws Exception {
        DefaultReactiveExecutor executor = new DefaultReactiveExecutor();
        executor.setStatisticsEnabled(true);
        CountDownLatch queued = new CountDownLatch(2);
        CountDownLatch drain = new CountDownLatch(1);
        CountDownLatch running = new CountDownLatch(2);
        CountDownLatch finish = new CountDownLatch(1);

        try (ExecutorService pool = Executors.newThreadPerTaskExecutor(threadFactory)) {
            Future<?> first = pool.submit(() -> exerciseWorker(executor, queued, drain, running, finish));
            Future<?> second = pool.submit(() -> exerciseWorker(executor, queued, drain, running, finish));
            try {
                await(queued);
                assertEquals(2, executor.getCreatedWorkers(), "Each thread must have its own worker");
                assertEquals(2, executor.getPendingTasks(), "Both workers must have a queued task");
                assertEquals(0, executor.getRunningWorkers(), "No worker has started executing");
                assertFalse(executor.executeFromQueue(), "The observing thread must not drain another worker's queue");
                assertEquals(2, executor.getPendingTasks(), "The observing thread must not change pending tasks");

                drain.countDown();
                await(running);
                assertEquals(2, executor.getRunningWorkers(), "Both workers must be running");
                assertEquals(0, executor.getPendingTasks(), "Both workers must have drained their queues");
            } finally {
                // Release both phases even if an assertion fails.
                drain.countDown();
                finish.countDown();
            }

            first.get(30, TimeUnit.SECONDS);
            second.get(30, TimeUnit.SECONDS);
            assertEquals(3, executor.getCreatedWorkers(), "The observing thread has its own worker");
            assertEquals(0, executor.getRunningWorkers(), "All workers must have finished");
            assertEquals(0, executor.getPendingTasks(), "No queued tasks may remain");
        }
    }

    private static void exerciseWorker(
            DefaultReactiveExecutor executor, CountDownLatch queued, CountDownLatch drain,
            CountDownLatch running, CountDownLatch finish) {
        Thread owner = Thread.currentThread();
        List<String> order = new ArrayList<>();
        executor.scheduleQueue(() -> {
            assertSame(owner, Thread.currentThread(), "Queued work must run on its owning thread");
            order.add("queued");
        });

        queued.countDown();
        await(drain);
        assertTrue(executor.executeFromQueue(), "The owning thread must be able to drain its queue");
        assertFalse(executor.executeFromQueue(), "No tasks from other workers may remain");
        assertEquals(List.of("queued"), order, "The queued task must execute exactly once");

        executor.scheduleMain(() -> {
            order.add("start");
            running.countDown();
            await(finish);
            executor.scheduleQueue(() -> order.add("deferred"));
            executor.scheduleSync(() -> order.add("sync"));
            executor.schedule(() -> order.add("later"));
            order.add("end");
        });

        assertEquals(List.of("queued", "start", "sync", "deferred", "end", "later"), order,
                "Nested synchronous work must restore the worker's previous queue and running state");
        assertFalse(executor.executeFromQueue(), "The worker queue must be empty");
    }

    private static void await(CountDownLatch latch) {
        try {
            assertTrue(latch.await(30, TimeUnit.SECONDS), "Timed out waiting for the worker phase");
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new AssertionError("Interrupted while waiting for the worker phase", e);
        }
    }
}
