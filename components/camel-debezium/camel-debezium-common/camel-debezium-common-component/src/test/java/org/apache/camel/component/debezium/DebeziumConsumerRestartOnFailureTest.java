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
import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.Queue;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;

import org.apache.camel.CamelContext;
import org.apache.camel.RoutesBuilder;
import org.apache.camel.ServiceStatus;
import org.apache.camel.builder.RouteBuilder;
import org.apache.camel.component.debezium.configuration.FileConnectorEmbeddedDebeziumConfiguration;
import org.apache.camel.component.mock.MockEndpoint;
import org.apache.camel.health.HealthCheck;
import org.apache.camel.support.LoggingExceptionHandler;
import org.apache.camel.test.junit6.CamelTestSupport;
import org.apache.kafka.connect.connector.Task;
import org.apache.kafka.connect.file.FileStreamSourceConnector;
import org.apache.kafka.connect.file.FileStreamSourceTask;
import org.apache.kafka.connect.source.SourceRecord;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import static org.awaitility.Awaitility.await;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTimeout;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * With restartOnFailure, an engine that fails after it has started is replaced by a new one, which continues from the
 * stored offsets (CAMEL-28795).
 */
class DebeziumConsumerRestartOnFailureTest extends CamelTestSupport {

    private static final String ROUTE_ID = "debezium-restart";

    private static final AtomicInteger TASK_STARTS = new AtomicInteger();
    private static final AtomicInteger START_FAILURES = new AtomicInteger();
    private static final AtomicBoolean START_FAILS = new AtomicBoolean();
    private static final AtomicBoolean SOURCE_DOWN = new AtomicBoolean();
    private static volatile CountDownLatch startRelease;

    @TempDir
    Path dir;

    private final Queue<String> failures = new ConcurrentLinkedQueue<>();
    private FileConnectorEmbeddedDebeziumConfiguration configuration;
    private DebeziumConsumer consumer;
    private Path input;

    @BeforeEach
    void prepareConsumer() {
        TASK_STARTS.set(0);
        START_FAILURES.set(0);
        START_FAILS.set(false);
        SOURCE_DOWN.set(false);
        startRelease = null;
        consumer = (DebeziumConsumer) context.getRoute(ROUTE_ID).getConsumer();
        // the endpoint has its own copy of the configuration of the component
        configuration = ((DebeziumTestEndpoint) consumer.getEndpoint()).getConfiguration();
        consumer.setExceptionHandler(new LoggingExceptionHandler(context, getClass()) {
            @Override
            public void handleException(String message, Throwable exception) {
                failures.add(message);
            }
        });
    }

    @Test
    void theEngineIsRestartedAndContinuesFromTheStoredOffset() throws Exception {
        configuration.setRestartOnFailure(true);
        configuration.setRestartDelay(500);

        MockEndpoint result = getMockEndpoint("mock:result");
        result.expectedBodiesReceived("first");
        Files.writeString(input, "first\n");
        context.getRouteController().startRoute(ROUTE_ID);
        result.assertIsSatisfied();
        HealthCheck check = consumer.getHealthCheck();
        assertEquals(HealthCheck.State.UP, check.call().getState());

        // the source goes away while the engine polls, and the restarted engines cannot start the task either
        result.reset();
        result.expectedBodiesReceived("second");
        START_FAILS.set(true);
        SOURCE_DOWN.set(true);
        await().atMost(30, TimeUnit.SECONDS)
                .untilAsserted(() -> assertEquals(HealthCheck.State.DOWN, check.call().getState()));
        await().atMost(30, TimeUnit.SECONDS).until(() -> TASK_STARTS.get() >= 3);
        HealthCheck.Result down = check.call();
        assertEquals(HealthCheck.State.DOWN, down.getState());
        assertTrue(down.getMessage().orElseThrow().endsWith(" until the engine is restarted"), down.getMessage().get());
        SOURCE_DOWN.set(false);
        Files.writeString(input, "first\nsecond\n");
        START_FAILS.set(false);

        // only the new line is received: the restarted engine continues where the failed one stopped
        await().atMost(30, TimeUnit.SECONDS)
                .untilAsserted(() -> assertEquals(HealthCheck.State.UP, check.call().getState()));
        result.assertIsSatisfied();
        assertNull(consumer.getEngineFailure());

        assertEquals(TASK_STARTS.get() - 1, failures.size(), "each failure should be reported once: " + failures);
        assertTrue(failures.peek().endsWith(" until it is restarted in 500 ms"), failures.peek());
    }

    @Test
    void stoppingTheRouteCancelsThePendingRestart() throws Exception {
        configuration.setRestartOnFailure(true);
        configuration.setRestartDelay(TimeUnit.HOURS.toMillis(1));

        SOURCE_DOWN.set(true);
        context.getRouteController().startRoute(ROUTE_ID);
        await().atMost(30, TimeUnit.SECONDS).until(() -> !failures.isEmpty());

        assertTimeout(Duration.ofSeconds(5), () -> context.getRouteController().stopRoute(ROUTE_ID));

        // the route can be started again
        SOURCE_DOWN.set(false);
        context.getRouteController().startRoute(ROUTE_ID);
        assertEquals(ServiceStatus.Started, context.getRouteController().getRouteStatus(ROUTE_ID));
        // a started route has a new consumer
        DebeziumConsumer restarted = (DebeziumConsumer) context.getRoute(ROUTE_ID).getConsumer();
        assertEquals(HealthCheck.State.UP, restarted.getHealthCheck().call().getState());
        assertEquals(2, TASK_STARTS.get());
        assertEquals(1, failures.size());
    }

    @Test
    void stoppingTheRouteWhileTheEngineRestartsClosesTheNewEngine() throws Exception {
        configuration.setRestartOnFailure(true);
        configuration.setRestartDelay(1);

        SOURCE_DOWN.set(true);
        startRelease = new CountDownLatch(1);
        context.getRouteController().startRoute(ROUTE_ID);
        await().atMost(30, TimeUnit.SECONDS).until(() -> TASK_STARTS.get() == 2);

        // the engine cannot be closed while its task is starting, so it is closed after that
        SOURCE_DOWN.set(false);
        Files.writeString(input, "first\n");
        CompletableFuture<Void> stop = CompletableFuture.runAsync(consumer::stop);
        await().atMost(5, TimeUnit.SECONDS).until(consumer::isStopping);
        await().pollDelay(200, TimeUnit.MILLISECONDS).until(() -> !stop.isDone());
        startRelease.countDown();
        stop.get(5, TimeUnit.SECONDS);

        assertFalse(consumer.isEngineReady());
        assertEquals(2, TASK_STARTS.get());
        assertEquals(1, failures.size(), "the stop should not be reported as a failure: " + failures);
        assertEquals(0, getMockEndpoint("mock:result").getReceivedCounter());
    }

    @Test
    void anEngineOfThePreviousStartDoesNotAffectTheNextStart() throws Exception {
        configuration.setRestartOnFailure(true);
        configuration.setRestartDelay(1);
        // the stop does not wait long for the engine, which cannot be closed while its task is starting
        context.getExecutorServiceManager().setShutdownAwaitTermination(100);

        SOURCE_DOWN.set(true);
        CountDownLatch oldRelease = new CountDownLatch(1);
        startRelease = oldRelease;
        context.getRouteController().startRoute(ROUTE_ID);
        await().atMost(30, TimeUnit.SECONDS).until(() -> TASK_STARTS.get() == 2);
        consumer.stop();

        // start the same consumer again, while the old engine still starts its task
        SOURCE_DOWN.set(false);
        Files.writeString(input, "first\n");
        CountDownLatch newRelease = new CountDownLatch(1);
        startRelease = newRelease;
        CompletableFuture<Void> start = CompletableFuture.runAsync(consumer::start);
        await().atMost(30, TimeUnit.SECONDS).until(() -> TASK_STARTS.get() == 3);

        // the old engine fails now, which is neither a failure of the new start nor a reason for another engine
        START_FAILS.set(true);
        oldRelease.countDown();
        await().atMost(30, TimeUnit.SECONDS).until(() -> START_FAILURES.get() == 1);
        await().during(1, TimeUnit.SECONDS).atMost(5, TimeUnit.SECONDS)
                .until(() -> !start.isDone() && TASK_STARTS.get() == 3);
        START_FAILS.set(false);
        getMockEndpoint("mock:result").expectedBodiesReceived("first");
        newRelease.countDown();
        start.get(30, TimeUnit.SECONDS);

        MockEndpoint.assertIsSatisfied(context);
        assertEquals(HealthCheck.State.UP, consumer.getHealthCheck().call().getState());
        assertEquals(3, TASK_STARTS.get());
        assertEquals(1, failures.size(), "only the first failure should be reported: " + failures);
    }

    @Test
    void theRestartDelayMustBePositive() {
        configuration.setRestartOnFailure(true);
        configuration.setRestartDelay(0);

        Exception e = assertThrows(Exception.class, () -> context.getRouteController().startRoute(ROUTE_ID));
        assertTrue(e.getMessage().contains("restartDelay must be greater than 0"), e.getMessage());
        assertEquals(0, TASK_STARTS.get());
    }

    @Test
    void theEngineIsNotRestartedByDefault() throws Exception {
        configuration.setRestartDelay(1);

        SOURCE_DOWN.set(true);
        context.getRouteController().startRoute(ROUTE_ID);
        await().atMost(30, TimeUnit.SECONDS).until(() -> !failures.isEmpty());

        await().during(1, TimeUnit.SECONDS).atMost(5, TimeUnit.SECONDS).until(() -> TASK_STARTS.get() == 1);
        assertEquals(HealthCheck.State.DOWN, consumer.getHealthCheck().call().getState());
        assertTrue(failures.peek().startsWith("Debezium engine has failed and stopped"), failures.peek());
    }

    @Override
    protected CamelContext createCamelContext() throws Exception {
        CamelContext context = super.createCamelContext();
        input = Files.createFile(dir.resolve("input.txt"));

        FileConnectorEmbeddedDebeziumConfiguration configuration = new FileConnectorEmbeddedDebeziumConfiguration() {
            @Override
            protected Class<?> configureConnectorClass() {
                return UnreliableConnector.class;
            }
        };
        configuration.setName("restart");
        configuration.setTopicConfig("restart");
        configuration.setTestFilePath(input);
        configuration.setOffsetStorageFileName(dir.resolve("offsets.dat").toString());
        // save the offset after each batch
        configuration.setOffsetFlushIntervalMs(0);

        DebeziumTestComponent component = new DebeziumTestComponent(context);
        component.setConfiguration(configuration);
        context.addComponent("debezium", component);
        context.disableJMX();
        return context;
    }

    @Override
    protected RoutesBuilder createRouteBuilder() {
        return new RouteBuilder() {
            @Override
            public void configure() {
                from("debezium:dummy").routeId(ROUTE_ID).autoStartup(false).to("mock:result");
            }
        };
    }

    public static class UnreliableConnector extends FileStreamSourceConnector {
        @Override
        public Class<? extends Task> taskClass() {
            return UnreliableTask.class;
        }
    }

    public static class UnreliableTask extends FileStreamSourceTask {
        @Override
        public void start(Map<String, String> props) {
            // the first start is the one of the route
            boolean restart = TASK_STARTS.incrementAndGet() > 1;
            CountDownLatch release = startRelease;
            if (restart && release != null) {
                try {
                    release.await(30, TimeUnit.SECONDS);
                } catch (InterruptedException e) {
                    throw new IllegalStateException(e);
                }
            }
            if (restart && START_FAILS.get()) {
                START_FAILURES.incrementAndGet();
                throw new IllegalStateException("The source cannot be reached");
            }
            super.start(props);
        }

        @Override
        public List<SourceRecord> poll() throws InterruptedException {
            if (SOURCE_DOWN.get()) {
                throw new IllegalStateException("The source went away");
            }
            return super.poll();
        }
    }
}
