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
package org.apache.camel.spring;

import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;

import org.apache.camel.CamelContext;
import org.apache.camel.ProducerTemplate;
import org.apache.camel.RuntimeCamelException;
import org.apache.camel.builder.RouteBuilder;
import org.apache.camel.spi.OnCamelContextStopping;
import org.apache.camel.support.LifecycleStrategySupport;
import org.junit.jupiter.api.Test;
import org.springframework.context.support.GenericApplicationContext;

import static org.awaitility.Awaitility.await;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class SpringCamelContextLifecycleTest {

    @Test
    void isRunningShouldRemainTrueWhileContextIsStopping() throws Exception {
        GenericApplicationContext applicationContext = new GenericApplicationContext();
        applicationContext.refresh();

        SpringCamelContext context = new SpringCamelContext(applicationContext);
        ProducerTemplate template = null;

        CountDownLatch exchangeStarted = new CountDownLatch(1);
        CountDownLatch releaseExchange = new CountDownLatch(1);

        ExecutorService executor = Executors.newSingleThreadExecutor();

        try {
            context.addRoutes(new RouteBuilder() {
                @Override
                public void configure() {
                    from("direct:start")
                            .process(exchange -> {
                                exchangeStarted.countDown();
                                assertTrue(releaseExchange.await(10, TimeUnit.SECONDS));
                            });
                }
            });

            context.start();

            assertTrue(context.isRunning());

            template = context.createProducerTemplate();
            Future<Object> exchangeFuture = template.asyncSendBody("direct:start", "hello");

            assertTrue(exchangeStarted.await(5, TimeUnit.SECONDS),
                    "Exchange should start processing");

            Future<?> stopFuture = executor.submit(context::stop);

            await().atMost(10, TimeUnit.SECONDS).until(context::isStopping);

            assertTrue(context.isStopping(), "Context should be stopping");

            assertTrue(context.isRunning(),
                    "Context should report running while graceful shutdown is in progress");

            releaseExchange.countDown();

            exchangeFuture.get(10, TimeUnit.SECONDS);
            stopFuture.get(10, TimeUnit.SECONDS);

            assertFalse(context.isRunning(),
                    "Context should report not running after shutdown completes");

        } finally {
            releaseExchange.countDown();
            context.stop();
            if (template != null) {
                template.stop();
            }
            executor.shutdownNow();
            applicationContext.close();
        }
    }

    @Test
    void shouldWaitForExistingShutdownWhenStopIsCalledConcurrently() throws Exception {
        GenericApplicationContext applicationContext = new GenericApplicationContext();
        applicationContext.refresh();

        SpringCamelContext context = new SpringCamelContext(applicationContext);
        ProducerTemplate template = null;

        CountDownLatch exchangeStarted = new CountDownLatch(1);
        CountDownLatch releaseExchange = new CountDownLatch(1);
        CountDownLatch secondStopStarted = new CountDownLatch(1);
        CountDownLatch stoppingCallbackCalled = new CountDownLatch(1);

        AtomicInteger stoppingCallbacks = new AtomicInteger();
        AtomicReference<Thread> secondStopThread = new AtomicReference<>();

        ExecutorService executor = Executors.newFixedThreadPool(2);

        try {
            // Count actual onContextStopping() lifecycle callbacks.
            context.getRegistry().bind("testStoppingCallback",
                    (OnCamelContextStopping) camelContext -> {
                        stoppingCallbacks.incrementAndGet();
                        stoppingCallbackCalled.countDown();
                    });

            context.addRoutes(new RouteBuilder() {
                @Override
                public void configure() {
                    from("direct:start")
                            .process(exchange -> {
                                exchangeStarted.countDown();
                                assertTrue(releaseExchange.await(10, TimeUnit.SECONDS));
                            });
                }
            });

            context.start();

            // Start an exchange and deliberately block its processing.
            template = context.createProducerTemplate();
            Future<Object> exchangeFuture = template.asyncSendBody("direct:start", "hello");

            assertTrue(exchangeStarted.await(5, TimeUnit.SECONDS),
                    "Exchange should start processing");

            // Thread A: initiates shutdown.
            Future<?> firstStop = executor.submit(context::stop);

            // Wait until Camel enters STOPPING.
            await().atMost(10, TimeUnit.SECONDS).until(context::isStopping);

            assertTrue(context.isStopping(), "Context should enter STOPPING");

            // Thread B: attempts to stop Camel while Thread A is stopping it.
            Future<?> secondStop = executor.submit(() -> {
                secondStopThread.set(Thread.currentThread());
                secondStopStarted.countDown();
                context.stop();
            });

            assertTrue(secondStopStarted.await(5, TimeUnit.SECONDS),
                    "Second stop thread should start");

            // Wait until Thread B is waiting inside awaitStopEnd().
            await().atMost(10, TimeUnit.SECONDS)
                    .until(() -> isWaitingInAwaitStopEnd(secondStopThread.get()));

            assertTrue(isWaitingInAwaitStopEnd(secondStopThread.get()),
                    "Second stop thread should be waiting inside awaitStopEnd()");

            assertFalse(secondStop.isDone(),
                    "Second stop caller should not finish before shutdown completes");

            // Make sure the callback has actually run before checking the count.
            assertTrue(stoppingCallbackCalled.await(5, TimeUnit.SECONDS),
                    "onContextStopping() should be called");
            assertEquals(1, stoppingCallbacks.get(),
                    "onContextStopping() should be called exactly once");

            // Release the in-flight exchange.
            releaseExchange.countDown();

            // Both stop calls should finish.
            exchangeFuture.get(10, TimeUnit.SECONDS);
            firstStop.get(10, TimeUnit.SECONDS);
            secondStop.get(10, TimeUnit.SECONDS);

            assertEquals(1, stoppingCallbacks.get(),
                    "onContextStopping() should be called exactly once");

            assertFalse(context.isRunning(),
                    "Context should be stopped after shutdown completes");

        } finally {
            releaseExchange.countDown();
            context.stop();
            if (template != null) {
                template.stop();
            }
            executor.shutdownNow();
            applicationContext.close();
        }
    }

    @Test
    void shouldContinueWaitingWhenSecondStopThreadIsInterrupted() throws Exception {
        GenericApplicationContext applicationContext = new GenericApplicationContext();
        applicationContext.refresh();

        SpringCamelContext context = new SpringCamelContext(applicationContext);
        ProducerTemplate template = null;

        CountDownLatch exchangeStarted = new CountDownLatch(1);
        CountDownLatch releaseExchange = new CountDownLatch(1);
        CountDownLatch secondStopStarted = new CountDownLatch(1);

        AtomicReference<Thread> secondStopThread = new AtomicReference<>();

        ExecutorService executor = Executors.newFixedThreadPool(2);

        try {
            context.addRoutes(new RouteBuilder() {
                @Override
                public void configure() {
                    from("direct:start")
                            .process(exchange -> {
                                exchangeStarted.countDown();
                                releaseExchange.await();
                            });
                }
            });

            context.start();

            // Start an exchange and block its processing.
            template = context.createProducerTemplate();
            Future<Object> exchangeFuture = template.asyncSendBody("direct:start", "hello");

            assertTrue(exchangeStarted.await(5, TimeUnit.SECONDS),
                    "Exchange should start processing");

            // Thread A initiates graceful shutdown.
            Future<?> firstStop = executor.submit(context::stop);

            await().atMost(10, TimeUnit.SECONDS).until(context::isStopping);

            assertTrue(context.isStopping(), "Context should enter STOPPING");

            // Thread B attempts to stop Camel while Thread A owns shutdown.
            Future<Boolean> secondStop = executor.submit(() -> {
                secondStopThread.set(Thread.currentThread());
                secondStopStarted.countDown();

                context.stop();

                // Check whether interrupt status was restored.
                return Thread.currentThread().isInterrupted();
            });

            assertTrue(secondStopStarted.await(5, TimeUnit.SECONDS));

            // Verify Thread B is waiting inside awaitStopEnd().
            await().atMost(10, TimeUnit.SECONDS)
                    .until(() -> isWaitingInAwaitStopEnd(secondStopThread.get()));

            assertTrue(isWaitingInAwaitStopEnd(secondStopThread.get()),
                    "Second stop thread should be waiting inside awaitStopEnd()");

            // Interrupt Thread B while it is waiting.
            secondStopThread.get().interrupt();

            // If the bug is present, B returns almost immediately and get() succeeds.
            assertThrows(TimeoutException.class,
                    () -> secondStop.get(500, TimeUnit.MILLISECONDS),
                    "Interrupted second stop thread must keep waiting for the first stop");

            assertTrue(context.isStopping(), "First stop must still be in progress");

            // Allow the in-flight exchange to complete.
            releaseExchange.countDown();

            exchangeFuture.get(10, TimeUnit.SECONDS);
            firstStop.get(10, TimeUnit.SECONDS);

            // Second thread should finish and retain its interrupt status.
            assertTrue(secondStop.get(10, TimeUnit.SECONDS),
                    "Interrupt status should be restored after shutdown completes");

            assertFalse(context.isRunning(),
                    "Camel should be completely stopped");

        } finally {
            releaseExchange.countDown();
            context.stop();
            if (template != null) {
                template.stop();
            }
            executor.shutdownNow();
            applicationContext.close();
        }
    }

    private static boolean isWaitingInAwaitStopEnd(Thread thread) {
        if (thread == null || thread.getState() != Thread.State.WAITING) {
            return false;
        }

        for (StackTraceElement element : thread.getStackTrace()) {
            if (element.getClassName().equals(SpringCamelContext.class.getName())
                    && element.getMethodName().equals("awaitStopEnd")) {
                return true;
            }
        }

        return false;
    }

    @Test
    void testStopDuringFailedStartDoesNotDeadlock() throws Exception {
        CountDownLatch startEntered = new CountDownLatch(1);
        CountDownLatch allowStartToFail = new CountDownLatch(1);
        CountDownLatch stopCallbackEntered = new CountDownLatch(1);

        GenericApplicationContext applicationContext = new GenericApplicationContext();
        applicationContext.refresh();

        SpringCamelContext context = new SpringCamelContext() {
            @Override
            protected void doStart() throws Exception {
                startEntered.countDown();

                if (!allowStartToFail.await(10, TimeUnit.SECONDS)) {
                    throw new IllegalStateException("Timed out waiting to fail startup");
                }

                throw new IllegalStateException("Simulated startup failure");
            }
        };

        context.setApplicationContext(applicationContext);

        context.addLifecycleStrategy(new LifecycleStrategySupport() {
            @Override
            public void onContextStopping(CamelContext camelContext) {
                stopCallbackEntered.countDown();
            }
        });

        ExecutorService executor = Executors.newFixedThreadPool(2, r -> {
            Thread thread = new Thread(r);
            thread.setDaemon(true);
            return thread;
        });

        try {
            // Thread B: Start Camel and wait inside doStart().
            Future<?> startFuture = executor.submit(() -> assertThrows(RuntimeCamelException.class, context::start));

            assertTrue(
                    startEntered.await(10, TimeUnit.SECONDS),
                    "Startup did not enter doStart()");

            // Thread A: Initiate shutdown.
            Future<?> stopFuture = executor.submit(context::stop);

            // Wait until shutdown reaches its lifecycle callback.
            assertTrue(
                    stopCallbackEntered.await(10, TimeUnit.SECONDS),
                    "Shutdown did not reach onContextStopping()");

            // Allow Thread B to fail startup.
            allowStartToFail.countDown();

            // Both operations must complete within 10 seconds.
            startFuture.get(10, TimeUnit.SECONDS);
            stopFuture.get(10, TimeUnit.SECONDS);

        } finally {
            allowStartToFail.countDown();

            executor.shutdownNow();

            assertTrue(
                    executor.awaitTermination(10, TimeUnit.SECONDS),
                    "Executor did not terminate");

            applicationContext.close();
        }
    }
}
