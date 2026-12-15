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
package org.apache.camel.component.file;

import java.io.File;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;

import org.apache.camel.CamelContext;
import org.apache.camel.Exchange;
import org.apache.camel.Processor;
import org.apache.camel.ProducerTemplate;
import org.apache.camel.builder.NotifyBuilder;
import org.apache.camel.builder.RouteBuilder;
import org.apache.camel.impl.DefaultCamelContext;
import org.apache.camel.spi.IdempotentRepository;
import org.apache.camel.spi.InMemoryStrategy;
import org.apache.camel.support.KeyValueIdempotentRepository;
import org.apache.camel.support.processor.idempotent.MemoryIdempotentRepository;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import static org.awaitility.Awaitility.await;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Conformance tests of the file model of camel verify (see {@code design/verify.adoc}, CAMEL-28215): each test drives
 * the file consumer or producer through one step of the model and checks the outcome the model gives for it. When one
 * of them fails after a change to camel-file, the file model needs the same change. The steps of a crash and a restart
 * are in {@link FileCrashConformanceTest}.
 */
class FileConformanceTest {

    @TempDir
    Path dir;

    private CamelContext context;
    private final AtomicInteger listed = new AtomicInteger();
    private final List<String> read = new CopyOnWriteArrayList<>();
    private final CountDownLatch release = new CountDownLatch(1);

    @BeforeEach
    void setUp() {
        context = new DefaultCamelContext();
        // counts how often a poll lists f.txt, to wait for later polls without a fixed delay
        context.getRegistry().bind("listed", (GenericFileFilter<File>) file -> {
            if ("f.txt".equals(file.getFileName())) {
                listed.incrementAndGet();
            }
            return true;
        });
    }

    @AfterEach
    void tearDown() {
        // a route still waiting for the test ends now, also when an assertion failed before the release
        release.countDown();
        context.stop();
    }

    /**
     * File model, ack: the consumer moves the file to the .camel folder of the inbox when the exchange completes, and
     * not before: while the route processes the file, it is still in the inbox.
     */
    @Test
    void testCompletedFileIsMovedToCamelFolder() throws Exception {
        Path inbox = writeFile("f.txt", "A");
        AtomicBoolean inInboxWhileRouted = new AtomicBoolean();
        addRoute(inbox, "", e -> inInboxWhileRouted.set(Files.exists(inbox.resolve("f.txt"))));
        NotifyBuilder completed = new NotifyBuilder(context).whenCompleted(1).create();
        context.start();

        assertTrue(completed.matches(10, TimeUnit.SECONDS));
        assertTrue(inInboxWhileRouted.get(), "the file must still be in the inbox while the route processes it");
        assertFalse(Files.exists(inbox.resolve("f.txt")));
        assertEquals("A", Files.readString(inbox.resolve(".camel/f.txt")));
        assertEquals(List.of("A"), read);
    }

    /**
     * File model, ack: with delete=true the consumer deletes the file when the exchange completes.
     */
    @Test
    void testCompletedFileIsDeletedWithDelete() throws Exception {
        Path inbox = writeFile("f.txt", "A");
        addRoute(inbox, "&delete=true", e -> {
        });
        NotifyBuilder completed = new NotifyBuilder(context).whenCompleted(1).create();
        context.start();

        assertTrue(completed.matches(10, TimeUnit.SECONDS));
        assertFalse(Files.exists(inbox.resolve("f.txt")));
        assertFalse(Files.exists(inbox.resolve(".camel/f.txt")));
        assertEquals(List.of("A"), read);
    }

    /**
     * File model, ack on failure: when the exchange fails, the consumer leaves the file in the inbox, and the next poll
     * reads it again (the file input delivers it again).
     */
    @Test
    void testFailedFileIsLeftInInboxAndReadAgain() throws Exception {
        Path inbox = writeFile("f.txt", "A");
        List<Boolean> inInboxWhileRouted = new CopyOnWriteArrayList<>();
        addRoute(inbox, "", e -> {
            inInboxWhileRouted.add(Files.exists(inbox.resolve("f.txt")));
            if (read.size() == 1) {
                throw new IllegalStateException("the first attempt fails");
            }
        });
        NotifyBuilder completed = new NotifyBuilder(context).whenFailed(1).and().whenCompleted(1).create();
        context.start();

        assertTrue(completed.matches(10, TimeUnit.SECONDS));
        assertEquals(List.of("A", "A"), read);
        assertEquals(List.of(true, true), inInboxWhileRouted);
        assertFalse(Files.exists(inbox.resolve("f.txt")));
        assertTrue(Files.exists(inbox.resolve(".camel/f.txt")));
    }

    /**
     * File model, ack on failure: with moveFailed the consumer moves the file that failed to that folder, so it is
     * neither in the inbox nor in the .camel folder, and is not read again.
     */
    @Test
    void testFailedFileIsMovedByMoveFailed() throws Exception {
        Path inbox = writeFile("f.txt", "A");
        addRoute(inbox, "&moveFailed=failed", e -> {
            throw new IllegalStateException("the route fails");
        });
        NotifyBuilder failed = new NotifyBuilder(context).whenFailed(1).create();
        context.start();

        assertTrue(failed.matches(10, TimeUnit.SECONDS));
        assertEquals("A", Files.readString(inbox.resolve("failed/f.txt")));
        assertFalse(Files.exists(inbox.resolve("f.txt")));
        assertFalse(Files.exists(inbox.resolve(".camel/f.txt")));
        assertEquals(List.of("A"), read);
    }

    /**
     * File model, in: while a file is routed it is in the in-progress repository of the endpoint, so the polls that
     * list it in the meantime do not read it again. It leaves the repository when the exchange completes.
     */
    @Test
    void testFileInProgressIsNotReadAgainByLaterPolls() throws Exception {
        Path inbox = writeFile("f.txt", "A");
        context.addRoutes(new RouteBuilder() {
            @Override
            public void configure() {
                // threads() routes the file on another thread, so the consumer polls again while the file is routed
                from(fileUri(inbox, "&filter=#listed")).routeId("model")
                        .process(e -> read.add(e.getIn().getBody(String.class)))
                        .threads(1)
                        .process(e -> release.await(20, TimeUnit.SECONDS));
            }
        });
        NotifyBuilder completed = new NotifyBuilder(context).whenCompleted(1).create();
        context.start();
        IdempotentRepository inProgress = endpoint().getInProgressRepository();
        String key = inbox.resolve("f.txt").toFile().getAbsolutePath();

        await().atMost(10, TimeUnit.SECONDS).until(() -> listed.get() >= 3);
        assertTrue(inProgress.contains(key), "the file must be in progress while it is routed");
        assertEquals(List.of("A"), read);

        release.countDown();
        assertTrue(completed.matches(10, TimeUnit.SECONDS));
        assertFalse(inProgress.contains(key), "the file must leave the in-progress repository on completion");
        assertTrue(Files.exists(inbox.resolve(".camel/f.txt")));
        assertEquals(List.of("A"), read);
    }

    /**
     * File model, in, idempotent repository: with noop=true the consumer leaves the file in the inbox and keeps its
     * absolute path in the idempotent repository, so the later polls that list the file do not read it again. The
     * default repository keeps its keys in memory only, as its InMemoryStrategy says, which is what camel verify reads
     * (the limitation rule for noop=true without an idempotentRepository). Today it is a MemoryIdempotentRepository of
     * 1000 entries.
     */
    @Test
    // main creates the deprecated MemoryIdempotentRepository by default, and the test pins that
    @SuppressWarnings("deprecation")
    void testNoopFileIsNotReadAgainByLaterPolls() throws Exception {
        Path inbox = writeFile("f.txt", "A");
        addRoute(inbox, "&noop=true&filter=#listed", e -> {
        });
        NotifyBuilder completed = new NotifyBuilder(context).whenCompleted(1).create();
        context.start();

        assertTrue(completed.matches(10, TimeUnit.SECONDS));
        awaitMorePolls(3);
        assertEquals(List.of("A"), read);
        assertTrue(Files.exists(inbox.resolve("f.txt")));
        assertFalse(Files.exists(inbox.resolve(".camel")));
        IdempotentRepository repository = endpoint().getIdempotentRepository();
        assertTrue(repository.contains(inbox.resolve("f.txt").toFile().getAbsolutePath()));
        assertTrue(assertInstanceOf(InMemoryStrategy.class, repository).isInMemory(),
                "the default repository must say that it keeps its keys in memory only");
        assertEquals(1000, assertInstanceOf(MemoryIdempotentRepository.class, repository).getMaxCacheSize());
    }

    /**
     * File model, in, idempotent repository: the key is the absolute path of the file, not its content, so with
     * noop=true a new file written later under the same name is not read.
     */
    @Test
    void testNoopFileWithSameNameIsNotReadAgain() throws Exception {
        Path inbox = writeFile("f.txt", "A");
        addRoute(inbox, "&noop=true&filter=#listed", e -> {
        });
        NotifyBuilder completed = new NotifyBuilder(context).whenCompleted(1).create();
        context.start();
        assertTrue(completed.matches(10, TimeUnit.SECONDS));

        Path tmp = Files.writeString(dir.resolve("f.tmp"), "B");
        Files.move(tmp, inbox.resolve("f.txt"), StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
        awaitMorePolls(3);
        assertEquals(List.of("A"), read);
        assertEquals("B", Files.readString(inbox.resolve("f.txt")));
    }

    /**
     * File model, ack on failure with noop=true: the consumer removes the key of the file from the idempotent
     * repository when the exchange fails, so the next poll reads the file again.
     */
    @Test
    void testNoopFailedFileIsReadAgain() throws Exception {
        Path inbox = writeFile("f.txt", "A");
        addRoute(inbox, "&noop=true", e -> {
            if (read.size() == 1) {
                throw new IllegalStateException("the first attempt fails");
            }
        });
        NotifyBuilder completed = new NotifyBuilder(context).whenFailed(1).and().whenCompleted(1).create();
        context.start();

        assertTrue(completed.matches(10, TimeUnit.SECONDS));
        assertEquals(List.of("A", "A"), read);
        assertTrue(Files.exists(inbox.resolve("f.txt")));
    }

    /**
     * File model, in, noop=true with idempotent=false: noop=true turns idempotent on only when it is not set, so here
     * there is no idempotent check, and the file, which stays in the inbox, is read again on every poll. Without an
     * idempotentRepository the consumer has none; with one, the consumer keeps it but does not use it, so it gets no
     * key.
     */
    @ParameterizedTest
    @ValueSource(booleans = { false, true })
    void testNoopWithoutIdempotentFileIsReadOnEveryPoll(boolean withRepository) throws Exception {
        Path inbox = writeFile("f.txt", "A");
        IdempotentRepository repository = new KeyValueIdempotentRepository();
        String options = "&noop=true&idempotent=false&filter=#listed";
        if (withRepository) {
            context.getRegistry().bind("repository", repository);
            options += "&idempotentRepository=#repository";
        }
        addRoute(inbox, options, e -> {
        });
        NotifyBuilder completed = new NotifyBuilder(context).whenCompleted(1).create();
        context.start();

        assertTrue(completed.matches(10, TimeUnit.SECONDS));
        awaitMorePolls(3);
        // a poll routes the file it lists before the next poll lists it again, so 3 more listings mean 3 reads or more
        assertTrue(read.size() >= 3, "the file must be read again by the later polls, read: " + read);
        assertTrue(read.stream().allMatch("A"::equals));
        assertTrue(Files.exists(inbox.resolve("f.txt")));
        assertFalse(Files.exists(inbox.resolve(".camel")));
        if (withRepository) {
            assertSame(repository, endpoint().getIdempotentRepository());
            assertFalse(repository.contains(inbox.resolve("f.txt").toFile().getAbsolutePath()),
                    "with idempotent=false the consumer should not add the key to the repository");
        } else {
            assertNull(endpoint().getIdempotentRepository());
        }
    }

    /**
     * File model, in, read lock: readLock=changed writes the .camelLock marker file when it takes the read lock, so the
     * marker is there while the route processes the file, and it is deleted when the exchange completes.
     */
    @Test
    void testChangedReadLockWritesMarkerFile() throws Exception {
        Path inbox = writeFile("f.txt", "A");
        AtomicBoolean markerWhileRouted = new AtomicBoolean();
        // the file does not change, so the read lock is taken after one check interval
        addRoute(inbox, "&readLock=changed&readLockCheckInterval=10",
                e -> markerWhileRouted.set(Files.exists(inbox.resolve("f.txt.camelLock"))));
        NotifyBuilder completed = new NotifyBuilder(context).whenCompleted(1).create();
        context.start();

        assertTrue(completed.matches(10, TimeUnit.SECONDS));
        assertTrue(markerWhileRouted.get(), "the marker file must be there while the route processes the file");
        assertFalse(Files.exists(inbox.resolve("f.txt.camelLock")));
        assertTrue(Files.exists(inbox.resolve(".camel/f.txt")));
        assertEquals(List.of("A"), read);
    }

    /**
     * File model, out (producer): the file producer has written the file when its exchange completes, and the file is
     * then the input of a route that reads that directory.
     */
    @Test
    void testProducerWriteIsInputOfRoute() throws Exception {
        Path outbox = dir.resolve("outbox");
        context.addRoutes(new RouteBuilder() {
            @Override
            public void configure() {
                from(fileUri(outbox, "")).routeId("reader").autoStartup(false)
                        .process(e -> read.add(e.getIn().getBody(String.class)));
            }
        });
        NotifyBuilder completed = new NotifyBuilder(context).fromRoute("reader").whenCompleted(1).create();
        context.start();

        try (ProducerTemplate template = context.createProducerTemplate()) {
            Exchange sent = template.send("file:" + outbox.toAbsolutePath(), e -> {
                e.getIn().setBody("A");
                e.getIn().setHeader(Exchange.FILE_NAME, "f.txt");
            });
            assertNull(sent.getException());
        }
        assertEquals("A", Files.readString(outbox.resolve("f.txt")), "the file must be written when the send returns");

        context.getRouteController().startRoute("reader");
        assertTrue(completed.matches(10, TimeUnit.SECONDS));
        assertEquals(List.of("A"), read);
        assertTrue(Files.exists(outbox.resolve(".camel/f.txt")));
    }

    private Path writeFile(String name, String body) throws Exception {
        Path inbox = Files.createDirectories(dir.resolve("inbox"));
        Files.writeString(inbox.resolve(name), body);
        return inbox;
    }

    private static String fileUri(Path directory, String options) {
        return "file:" + directory.toAbsolutePath() + "?initialDelay=0&delay=10" + options;
    }

    private void addRoute(Path inbox, String options, Processor processor) throws Exception {
        context.addRoutes(new RouteBuilder() {
            @Override
            public void configure() {
                from(fileUri(inbox, options)).routeId("model")
                        .process(e -> read.add(e.getIn().getBody(String.class)))
                        .process(processor);
            }
        });
    }

    private GenericFileEndpoint<?> endpoint() {
        return (GenericFileEndpoint<?>) context.getRoute("model").getEndpoint();
    }

    private void awaitMorePolls(int polls) {
        int now = listed.get();
        await().atMost(10, TimeUnit.SECONDS).until(() -> listed.get() >= now + polls);
    }
}
