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

import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

import org.apache.camel.CamelContext;
import org.apache.camel.ExchangePattern;
import org.apache.camel.ExchangePropertyKey;
import org.apache.camel.Processor;
import org.apache.camel.builder.RouteBuilder;
import org.apache.camel.component.file.FileConstants;
import org.apache.camel.component.file.FileEndpoint;
import org.apache.camel.impl.DefaultCamelContext;
import org.apache.camel.model.RouteDefinition;
import org.apache.camel.spi.IdempotentRepository;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import static org.awaitility.Awaitility.await;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Conformance tests of the seda model of camel verify (see {@code design/verify.adoc}, CAMEL-28215) for the hand-over
 * of the on completions of a file consumer: a route from a file sends the message InOnly to a seda queue, and a second
 * route consumes the queue. The seda producer puts a copy of the exchange in the queue and hands the on completions of
 * the exchange over to the copy (see {@code SedaProducer.addToQueue}), among them the one of the file consumer that
 * moves the file to {@code .camel} on success and rolls it back on failure. So the file is committed or rolled back
 * when the copy is done in the seda route, not when the route of the file is done. When one of the tests fails after a
 * change to camel-seda or camel-file, the seda model (and the file model) needs the same change.
 * <p>
 * camel-file is a test dependency of camel-seda for these tests. Each test has its own CamelContext and its own inbox
 * ({@code @TempDir}); the route of the queue signals when it has a message and waits until the test releases it, so the
 * copy is still in flight while the test checks the file.
 */
class SedaFileHandoverConformanceTest {

    private static final Duration WAIT = Duration.ofSeconds(10);

    @TempDir
    Path dir;

    private CamelContext context;
    private final List<String> received = new CopyOnWriteArrayList<>();
    private final CountDownLatch entered = new CountDownLatch(1);
    private final CountDownLatch release = new CountDownLatch(1);
    private volatile String absolutePath;

    @BeforeEach
    void setUp() throws Exception {
        context = new DefaultCamelContext();
        // a graceful stop that does not end is a failure of the test, not a wait of 45 seconds
        context.getShutdownStrategy().setTimeout(10);
        // the consumer threads check every 100 ms (not every second) whether they should stop, so the stops are quick
        context.getComponent("seda", SedaComponent.class).setDefaultPollTimeout(100);
        Files.createDirectories(inbox());
    }

    @AfterEach
    void tearDown() {
        release.countDown();
        context.stop();
    }

    /**
     * Seda model, out (hand-off) after a file consumer: the route of the file is done once the copy is in the queue,
     * but the file is committed only when the seda route is done with the copy. Until then the file stays in the inbox
     * and in the in-progress repository of the file consumer, so the polls that run meanwhile do not read it again;
     * then it is moved to {@code .camel} and leaves the in-progress repository.
     */
    @Test
    void inOnlyHandOverMovesTheFileWhenTheSedaCopyIsDone() throws Exception {
        addRoutes("seda:q", blockOnFirst());
        Files.writeString(inbox().resolve("a.txt"), "A");
        context.start();

        assertTrue(entered.await(10, TimeUnit.SECONDS), "the seda route should get the copy");
        // the exchange of the file leaves the inflight repository once it is done (after its on completions)
        await().atMost(WAIT).until(() -> context.getInflightRepository().size() == 1);
        assertEquals(1, context.getInflightRepository().size("q"), "the copy should be in flight in the seda route");
        assertEquals(0, context.getInflightRepository().size("files"), "the route of the file should be done");
        assertNotMoved();

        release.countDown();
        awaitMoved();
        assertEquals(List.of("A"), received, "the file should be read once");
    }

    /**
     * Seda model, out (hand-off) after a file consumer, with a failure: when the seda route fails on the copy, the on
     * completion that the copy took over rolls the file back. The route of the file did not fail. With the defaults of
     * the file consumer (no {@code moveFailed}, not idempotent) the rollback leaves the file in the inbox and removes
     * it from the in-progress repository, so a later poll reads it again, as a new exchange; here the second time the
     * seda route does not fail, and the file is moved then.
     */
    @Test
    void failureOfTheSedaCopyRollsTheFileBack() throws Exception {
        // the seda copy has the id of the exchange of the file as its correlation id
        List<String> fileExchangeIds = new CopyOnWriteArrayList<>();
        addRoutes("seda:q", e -> {
            fileExchangeIds.add(e.getProperty(ExchangePropertyKey.CORRELATION_ID, String.class));
            if (fileExchangeIds.size() == 1) {
                throw new IllegalStateException("the seda route fails");
            }
            blockOnFirst().process(e);
        });
        Files.writeString(inbox().resolve("a.txt"), "A");
        context.start();

        assertTrue(entered.await(10, TimeUnit.SECONDS), "the file should be read again after the failure");
        assertEquals(2, fileExchangeIds.size());
        assertNotNull(fileExchangeIds.get(0));
        assertNotEquals(fileExchangeIds.get(0), fileExchangeIds.get(1), "the file should be read again as a new exchange");
        assertNotMoved();

        release.countDown();
        awaitMoved();
        assertEquals(List.of("A", "A"), received);
    }

    /**
     * Seda model, waitForTaskToComplete=Always or InOut, for contrast: the seda producer does not hand the on
     * completions over, it waits until the copy is done. So the exchange of the file stays in flight in the route of
     * the file while the seda route holds the copy, and the file is committed when that exchange is done, after the
     * seda route.
     */
    @ParameterizedTest
    @ValueSource(booleans = { false, true })
    void waitingSendMovesTheFileWhenTheRouteOfTheFileIsDone(boolean inOut) throws Exception {
        addRoutes(inOut ? "seda:q" : "seda:q?waitForTaskToComplete=Always", inOut, blockOnFirst());
        Files.writeString(inbox().resolve("a.txt"), "A");
        context.start();

        assertTrue(entered.await(10, TimeUnit.SECONDS), "the seda route should get the copy");
        assertEquals(1, context.getInflightRepository().size("files"),
                "the exchange of the file should wait in its route");
        assertNotMoved();

        release.countDown();
        awaitMoved();
        await().atMost(WAIT).until(() -> context.getInflightRepository().size("files") == 0);
        assertEquals(List.of("A"), received);
    }

    private Path inbox() {
        return dir.resolve("inbox");
    }

    private String fileUri() {
        return "file:" + inbox() + "?initialDelay=0&delay=10";
    }

    private void assertNotMoved() {
        assertTrue(Files.exists(inbox().resolve("a.txt")), "a.txt should still be in the inbox");
        assertFalse(Files.exists(inbox().resolve(".camel/a.txt")), "a.txt should not be moved to .camel yet");
        assertNotNull(absolutePath);
        assertTrue(inProgress().contains(absolutePath), "a.txt should be in the in-progress repository");
    }

    private void awaitMoved() {
        await().atMost(WAIT).until(() -> Files.exists(inbox().resolve(".camel/a.txt"))
                && !Files.exists(inbox().resolve("a.txt")) && !inProgress().contains(absolutePath));
    }

    private IdempotentRepository inProgress() {
        return context.getEndpoint(fileUri(), FileEndpoint.class).getInProgressRepository();
    }

    private void addRoutes(String to, Processor processor) throws Exception {
        addRoutes(to, false, processor);
    }

    /**
     * A route files from the inbox to the given seda endpoint (InOnly, as the file consumer creates its exchanges,
     * unless inOut), and a route q from the queue that records each body and runs the given processor.
     */
    private void addRoutes(String to, boolean inOut, Processor processor) throws Exception {
        context.addRoutes(new RouteBuilder() {
            @Override
            public void configure() {
                RouteDefinition files = from(fileUri()).routeId("files");
                if (inOut) {
                    files.setExchangePattern(ExchangePattern.InOut);
                }
                files.to(to);

                from("seda:q").routeId("q")
                        .process(e -> {
                            absolutePath = e.getMessage().getHeader(FileConstants.FILE_ABSOLUTE_PATH, String.class);
                            received.add(e.getMessage().getBody(String.class));
                        })
                        .process(processor);
            }
        });
    }

    /**
     * A step that signals that it has a copy and waits until the test releases it; only the first copy that reaches it
     * waits.
     */
    private Processor blockOnFirst() {
        return e -> {
            if (entered.getCount() > 0) {
                entered.countDown();
                if (!release.await(20, TimeUnit.SECONDS)) {
                    throw new IllegalStateException("not released");
                }
            }
        };
    }
}
