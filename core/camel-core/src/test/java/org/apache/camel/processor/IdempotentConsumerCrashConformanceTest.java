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

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

import org.apache.camel.CamelContext;
import org.apache.camel.Exchange;
import org.apache.camel.Predicate;
import org.apache.camel.builder.NotifyBuilder;
import org.apache.camel.builder.RouteBuilder;
import org.apache.camel.impl.DefaultCamelContext;
import org.apache.camel.support.processor.idempotent.FileIdempotentRepository;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import static org.apache.camel.builder.Builder.exchangeProperty;
import static org.awaitility.Awaitility.await;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Conformance tests of the idempotent consumer model of {@code camel verify} (design/verify.adoc, CAMEL-28215) for a
 * crash, with a repository that survives it. The route is that of E1 in the design: a file consumer, an idempotent
 * consumer on the body with a {@link FileIdempotentRepository}, and a call, which here is a processor that appends the
 * body to a file. The inbox has f1 (body A), f2 (body A) and f3 (body B).
 * <p>
 * The route first runs in a child JVM with the test classpath, which halts ({@link Runtime#halt(int)}) when f3 reaches
 * a step: no on completion runs, as in a crash. Then a new CamelContext in this JVM reads the same inbox with the same
 * repository file. Each test starts a JVM, so they are few. The child runs in the temporary directory of the test, so
 * the relative paths of the test logging configuration do not touch the files of the other tests.
 */
class IdempotentConsumerCrashConformanceTest {

    // the exit status of the halted child JVM (that of a JVM killed with SIGKILL)
    private static final int HALT_STATUS = 137;
    private static final String BEFORE_CALL = "beforeCall";
    private static final String AFTER_CALL = "afterCall";
    private static final String NO_HALT = "none";
    // the child exits with status 2 when it is not halted within this time; the test waits longer, to report that
    private static final int CHILD_SECONDS = 60;
    private static final int PARENT_SECONDS = 90;

    @TempDir
    Path dir;

    /**
     * Model: idempotent consumer, eager=true (the default) with a repository that survives a crash. Steps: key B is
     * stored, the JVM crashes before the call, f3 stays in the inbox; after the restart f3 is read again, key B is
     * found, and f3 is skipped as a duplicate and moved to .camel. The call never gets B (the loss of E1).
     */
    @Test
    void eagerKeyStoredBeforeTheCrashSkipsTheFileAfterTheRestart() throws Exception {
        runChildUntilHalt(true, BEFORE_CALL);

        assertTrue(Files.exists(inbox().resolve("f3.txt")), "f3 should stay in the inbox after the crash");
        assertEquals(List.of("A", "B"), Files.readAllLines(repositoryFile()), "key B should be stored before the crash");
        assertEquals(List.of("A"), Files.readAllLines(callLog()));

        restartAndDrain(true, exchangeProperty(Exchange.DUPLICATE_MESSAGE).isEqualTo(true));

        assertEquals(List.of("A"), Files.readAllLines(callLog()), "the call should never get B");
    }

    /**
     * Model: idempotent consumer, eager=false with a repository that survives a crash. Steps: the call gets B, the JVM
     * crashes before the exchange completes, so key B is not stored and f3 stays in the inbox; after the restart f3 is
     * read again and the call gets B a second time.
     */
    @Test
    void notEagerCrashAfterTheCallCallsAgainAfterTheRestart() throws Exception {
        runChildUntilHalt(false, AFTER_CALL);

        assertTrue(Files.exists(inbox().resolve("f3.txt")), "f3 should stay in the inbox after the crash");
        assertEquals(List.of("A"), Files.readAllLines(repositoryFile()), "key B should not be stored before the crash");
        assertEquals(List.of("A", "B"), Files.readAllLines(callLog()));

        restartAndDrain(false, exchangeProperty(Exchange.DUPLICATE_MESSAGE).isNull());

        assertEquals(List.of("A", "B", "B"), Files.readAllLines(callLog()), "the call should get B twice");
    }

    private Path inbox() {
        return dir.resolve("inbox");
    }

    private Path repositoryFile() {
        return dir.resolve("repository.dat");
    }

    private Path callLog() {
        return dir.resolve("calls.log");
    }

    private void runChildUntilHalt(boolean eager, String haltPoint) throws Exception {
        Files.createDirectories(inbox());
        Files.writeString(inbox().resolve("f1.txt"), "A");
        Files.writeString(inbox().resolve("f2.txt"), "A");
        Files.writeString(inbox().resolve("f3.txt"), "B");

        Path java = Path.of(System.getProperty("java.home"), "bin", "java");
        Path log = dir.resolve("child.log");
        ProcessBuilder builder = new ProcessBuilder(
                java.toString(), "-Xmx128m", "-cp", System.getProperty("java.class.path"), Child.class.getName(),
                inbox().toString(), repositoryFile().toString(), callLog().toString(), String.valueOf(eager), haltPoint)
                .directory(dir.toFile()).redirectErrorStream(true).redirectOutput(log.toFile());
        // the JVM options of the environment could change the child, and the JVM prints that it picked them up
        builder.environment().keySet().removeAll(List.of("JAVA_TOOL_OPTIONS", "JDK_JAVA_OPTIONS", "_JAVA_OPTIONS"));
        Process child = builder.start();
        boolean ended = false;
        try {
            ended = child.waitFor(PARENT_SECONDS, TimeUnit.SECONDS);
        } finally {
            if (!ended) {
                // wait for it, so that it no longer holds the files of the temporary directory
                child.destroyForcibly().waitFor(10, TimeUnit.SECONDS);
            }
        }
        assertTrue(ended,
                () -> "the child JVM should end within " + PARENT_SECONDS + " seconds, its output: " + readLog(log));
        assertEquals(HALT_STATUS, child.exitValue(),
                () -> "the child JVM should halt when f3 reaches " + haltPoint + ", its output: " + readLog(log));
    }

    private static String readLog(Path log) {
        try {
            return Files.readString(log);
        } catch (IOException e) {
            return e.toString();
        }
    }

    private void restartAndDrain(boolean eager, Predicate f3Exchange) throws Exception {
        CamelContext context = new DefaultCamelContext();
        try {
            context.addRoutes(route(inbox(), repositoryFile(), callLog(), eager, NO_HALT));
            NotifyBuilder done = new NotifyBuilder(context).whenExactlyDone(1).and().whenAllDoneMatches(f3Exchange)
                    .create();
            context.start();

            assertTrue(done.matches(30, TimeUnit.SECONDS), "f3 should be read again and its exchange should match");
            await().atMost(30, TimeUnit.SECONDS)
                    .until(() -> Files.exists(inbox().resolve(".camel/f3.txt")));
            assertFalse(Files.exists(inbox().resolve("f3.txt")), "f3 should be moved to .camel");
        } finally {
            context.stop();
        }
    }

    static RouteBuilder route(Path inbox, Path repositoryFile, Path callLog, boolean eager, String haltPoint) {
        return new RouteBuilder() {
            @Override
            public void configure() {
                from("file:" + inbox + "?initialDelay=0&delay=10&sortBy=file:name")
                        .idempotentConsumer(body())
                            .idempotentRepository(FileIdempotentRepository.fileIdempotentRepository(repositoryFile.toFile()))
                            .eager(eager)
                            .process(e -> haltAt(e, BEFORE_CALL, haltPoint))
                            .process(e -> call(e, callLog))
                            .process(e -> haltAt(e, AFTER_CALL, haltPoint))
                        .end();
            }
        };
    }

    private static void haltAt(Exchange exchange, String step, String haltPoint) {
        if (step.equals(haltPoint) && "B".equals(exchange.getIn().getBody(String.class))) {
            Runtime.getRuntime().halt(HALT_STATUS);
        }
    }

    private static void call(Exchange exchange, Path callLog) throws IOException {
        Files.writeString(callLog, exchange.getIn().getBody(String.class) + "\n", StandardCharsets.UTF_8,
                StandardOpenOption.CREATE, StandardOpenOption.APPEND);
    }

    /**
     * The child JVM: runs the route until it halts. Arguments: inbox, repository file, call log, eager, halt point.
     */
    static final class Child {

        private Child() {
        }

        public static void main(String[] args) throws Exception {
            CamelContext context = new DefaultCamelContext();
            context.addRoutes(route(Path.of(args[0]), Path.of(args[1]), Path.of(args[2]), Boolean.parseBoolean(args[3]),
                    args[4]));
            context.start();
            // the route halts this JVM; when it does not, exit with another status before the test stops waiting
            new CountDownLatch(1).await(CHILD_SECONDS, TimeUnit.SECONDS);
            System.exit(2);
        }
    }
}
