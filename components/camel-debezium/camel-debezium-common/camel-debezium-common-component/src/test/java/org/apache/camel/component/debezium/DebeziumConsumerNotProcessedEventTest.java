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
package org.apache.camel.component.debezium;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Queue;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;

import org.apache.camel.CamelContext;
import org.apache.camel.Exchange;
import org.apache.camel.RoutesBuilder;
import org.apache.camel.ServiceStatus;
import org.apache.camel.ShutdownRoute;
import org.apache.camel.builder.RouteBuilder;
import org.apache.camel.component.debezium.configuration.FileConnectorEmbeddedDebeziumConfiguration;
import org.apache.camel.health.HealthCheck;
import org.apache.camel.impl.DefaultCamelContext;
import org.apache.camel.support.LoggingExceptionHandler;
import org.apache.kafka.connect.errors.RetriableException;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.api.io.TempDir;

import static org.awaitility.Awaitility.await;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * The position of an event that the route did not process is not saved, when the route is stopped meanwhile, and with
 * breakOnFirstError also when the route failed (CAMEL-29146). The three lines of the input file are one batch of the
 * engine: first, bad and good.
 */
@Timeout(120)
class DebeziumConsumerNotProcessedEventTest {

    private static final String ROUTE_ID = "debezium-not-processed";

    @TempDir
    Path dir;

    // the events that reached the route, redeliveries included, and the ones that it completed
    private final Queue<String> attempts = new ConcurrentLinkedQueue<>();
    private final Queue<String> completed = new ConcurrentLinkedQueue<>();
    private final Queue<String> failures = new ConcurrentLinkedQueue<>();
    private final AtomicBoolean fails = new AtomicBoolean(true);
    private final CountDownLatch blocked = new CountDownLatch(1);
    private final CountDownLatch release = new CountDownLatch(1);

    private CamelContext context;

    @BeforeEach
    void createInput() throws Exception {
        Files.writeString(dir.resolve("input.txt"), "first\nbad\ngood\n");
    }

    @AfterEach
    void stopContext() {
        release.countDown();
        stop();
    }

    @Test
    void anEventInterruptedByTheStopDuringARedeliveryDelayComesAgain() throws Exception {
        // a delay below 1 second and a longer one are two ways in the error handler
        interruptedByTheStop(retryForever(500));
    }

    @Test
    void anEventInterruptedByTheStopDuringALongRedeliveryDelayComesAgain() throws Exception {
        interruptedByTheStop(retryForever(30_000));
    }

    @Test
    void anEventRejectedByTheStopWithAnAsynchronousRedeliveryDelayComesAgain() throws Exception {
        interruptedByTheStop(new TestRoute() {
            @Override
            void configureErrorHandler() {
                errorHandler(defaultErrorHandler().maximumRedeliveries(-1).redeliveryDelay(30_000)
                        .allowRedeliveryWhileStopping(false)
                        .asyncDelayedRedelivery());
            }
        });
    }

    @Test
    void anEventRejectedBeforeTheDeferredConsumerIsStoppedComesAgain() throws Exception {
        // the error handler rejects the redelivery while the consumer still runs
        interruptedByTheStop(new TestRoute() {
            @Override
            void configureErrorHandler() {
                errorHandler(defaultErrorHandler().maximumRedeliveries(-1).redeliveryDelay(30_000)
                        .allowRedeliveryWhileStopping(false));
                shutdownRoute = ShutdownRoute.Defer;
            }
        });
    }

    private void interruptedByTheStop(TestRoute route) throws Exception {
        start(route, false, false);
        await().atMost(30, TimeUnit.SECONDS).until(() -> attempts.contains("bad"));
        stop();

        assertEquals(List.of("first"), List.copyOf(completed), "the events after the interrupted one must wait");
        assertTrue(failures.isEmpty(), "the stop should not be reported as a failure: " + failures);

        // the position after first was saved, though bad is of the same batch
        fails.set(false);
        start(route, false, false);
        awaitCompleted("first", "bad", "good");
    }

    @Test
    void anEventThatTheRouteCompletesDuringTheStopIsDone() throws Exception {
        TestRoute route = new TestRoute() {
            @Override
            void onBad() {
                // not interrupted: completes the event after the stop was requested
                blocked.countDown();
                boolean released = false;
                while (!released) {
                    try {
                        released = release.await(30, TimeUnit.SECONDS);
                    } catch (InterruptedException e) {
                        // continue to wait
                    }
                }
            }
        };
        start(route, false, false);
        assertTrue(blocked.await(30, TimeUnit.SECONDS));
        DebeziumConsumer consumer = consumer();
        Thread stopper = new Thread(this::stop, "stopper");
        stopper.start();
        await().atMost(30, TimeUnit.SECONDS).until(consumer::isStopping);
        release.countDown();
        stopper.join(TimeUnit.SECONDS.toMillis(60));
        assertFalse(stopper.isAlive());

        assertEquals(List.of("first", "bad"), List.copyOf(completed), "the event after it must wait");
        assertTrue(failures.isEmpty(), "the stop should not be reported as a failure: " + failures);

        start(route, false, false);
        awaitCompleted("first", "bad", "good");
    }

    @Test
    void aFailedEventIsSkippedByDefault() throws Exception {
        start(new TestRoute(), false, false);
        awaitCompleted("first", "good");
        assertEquals(HealthCheck.State.UP, consumer().getHealthCheck().call().getState());
        assertEquals(List.of("Error processing exchange"), List.copyOf(failures));
        stop();

        fails.set(false);
        start(new TestRoute(), false, false);
        awaitCompleted("first", "good");
    }

    @Test
    void breakOnFirstErrorStopsTheEngineAtTheFailedEvent() throws Exception {
        start(new TestRoute(), true, false);
        await().atMost(30, TimeUnit.SECONDS).until(() -> failures.size() == 2);
        assertEquals("Error processing exchange", failures.poll());
        assertTrue(failures.peek().startsWith("Debezium engine has failed and stopped"), failures.peek());
        assertEquals(HealthCheck.State.DOWN, consumer().getHealthCheck().call().getState());
        assertEquals(ServiceStatus.Started, context.getRouteController().getRouteStatus(ROUTE_ID));
        assertEquals(List.of("first"), List.copyOf(completed));
        assertEquals(List.of("first", "bad"), List.copyOf(attempts));

        // the route gets the same event again when it is restarted
        fails.set(false);
        context.getRouteController().stopRoute(ROUTE_ID);
        context.getRouteController().startRoute(ROUTE_ID);
        awaitCompleted("first", "bad", "good");
        assertEquals(HealthCheck.State.UP, consumer().getHealthCheck().call().getState());
    }

    @Test
    void breakOnFirstErrorWithRestartOnFailureTriesTheEventAgain() throws Exception {
        start(new TestRoute(), true, true);
        await().atMost(30, TimeUnit.SECONDS)
                .until(() -> attempts.stream().filter("bad"::equals).count() >= 3);
        assertEquals(List.of("first"), List.copyOf(completed));

        fails.set(false);
        awaitCompleted("first", "bad", "good");
        await().atMost(30, TimeUnit.SECONDS).untilAsserted(() -> assertNull(consumer().getEngineFailure()));
        assertEquals(HealthCheck.State.UP, consumer().getHealthCheck().call().getState());
    }

    @Test
    void breakOnFirstErrorDoesNotDependOnTheTypeOfTheException() throws Exception {
        // the engine would handle this exception itself, and continue after the failed event
        start(new TestRoute() {
            @Override
            void onBad() {
                throw new RetriableException("Forced");
            }
        }, true, false);
        await().atMost(30, TimeUnit.SECONDS).until(() -> failures.size() == 2);
        assertEquals(List.of("first"), List.copyOf(completed));
        assertEquals(List.of("first", "bad"), List.copyOf(attempts));
    }

    @Test
    void breakOnFirstErrorContinuesAfterAHandledException() throws Exception {
        start(new TestRoute() {
            @Override
            void configureErrorHandler() {
                errorHandler(deadLetterChannel("log:dead"));
            }
        }, true, false);
        awaitCompleted("first", "good");
        assertTrue(failures.isEmpty(), "a handled exception is not a failure: " + failures);
        assertEquals(HealthCheck.State.UP, consumer().getHealthCheck().call().getState());
    }

    private void awaitCompleted(String... events) {
        await().atMost(30, TimeUnit.SECONDS).until(() -> completed.size() >= events.length);
        assertEquals(List.of(events), List.copyOf(completed));
    }

    private DebeziumConsumer consumer() {
        return (DebeziumConsumer) context.getRoute(ROUTE_ID).getConsumer();
    }

    private TestRoute retryForever(long delay) {
        return new TestRoute() {
            @Override
            void configureErrorHandler() {
                errorHandler(defaultErrorHandler().maximumRedeliveries(-1).redeliveryDelay(delay));
            }
        };
    }

    private void start(RoutesBuilder route, boolean breakOnFirstError, boolean restartOnFailure) throws Exception {
        FileConnectorEmbeddedDebeziumConfiguration configuration = new FileConnectorEmbeddedDebeziumConfiguration();
        configuration.setName("not_processed");
        configuration.setTopicConfig("not_processed");
        configuration.setTestFilePath(dir.resolve("input.txt"));
        // the default periodic commit does not run in this test, so the position is saved when the engine stops
        configuration.setOffsetStorageFileName(dir.resolve("offsets.dat").toString());
        configuration.setBreakOnFirstError(breakOnFirstError);
        configuration.setRestartOnFailure(restartOnFailure);
        configuration.setRestartDelay(100);

        context = new DefaultCamelContext();
        context.disableJMX();
        context.getRegistry().bind("failures", new LoggingExceptionHandler(context, getClass()) {
            @Override
            public void handleException(String message, Throwable exception) {
                failures.add(message);
            }

            @Override
            public void handleException(String message, Exchange exchange, Throwable exception) {
                failures.add(message);
            }
        });
        DebeziumTestComponent component = new DebeziumTestComponent(context);
        component.setConfiguration(configuration);
        context.addComponent("debezium", component);
        context.addRoutes(route);
        context.start();
    }

    private void stop() {
        if (context != null) {
            context.stop();
        }
    }

    private class TestRoute extends RouteBuilder {

        ShutdownRoute shutdownRoute = ShutdownRoute.Default;

        void configureErrorHandler() {
            errorHandler(noErrorHandler());
        }

        void onBad() {
            if (fails.get()) {
                throw new IllegalStateException("Forced");
            }
        }

        @Override
        public void configure() {
            configureErrorHandler();
            from("debezium:dummy?exceptionHandler=#failures").routeId(ROUTE_ID).shutdownRoute(shutdownRoute)
                    .process(e -> {
                        String body = e.getMessage().getBody(String.class);
                        attempts.add(body);
                        if ("bad".equals(body)) {
                            onBad();
                        }
                    })
                    .process(e -> completed.add(e.getMessage().getBody(String.class)));
        }
    }
}
