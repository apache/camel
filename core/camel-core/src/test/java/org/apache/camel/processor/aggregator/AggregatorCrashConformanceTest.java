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
package org.apache.camel.processor.aggregator;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.time.Duration;
import java.util.List;
import java.util.Set;
import java.util.concurrent.TimeUnit;

import org.apache.camel.CamelContext;
import org.apache.camel.Exchange;
import org.apache.camel.builder.RouteBuilder;
import org.apache.camel.impl.DefaultCamelContext;
import org.apache.camel.model.AggregateDefinition;
import org.apache.camel.processor.BodyInAggregatingStrategy;
import org.apache.camel.processor.aggregate.AggregateProcessor;
import org.apache.camel.spi.AggregationRepository;
import org.apache.camel.spi.InMemoryStrategy;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import static org.awaitility.Awaitility.await;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Conformance test of the aggregator model of camel verify (design/verify.adoc, CAMEL-28215) for a crash, with a
 * repository that keeps its groups in memory. The route is that of E2 in the design: a file is split into its records,
 * the records go into an aggregator on the default repository with completionInterval, and a completed group is
 * uploaded, which here is a processor that appends it to a file. The inbox has books.csv with three records.
 * <p>
 * The route first runs in a child JVM with the test classpath. Once the file has been moved to {@code .camel}, which
 * happens when its exchange completes, with the records held in the group, the child halts ({@link Runtime#halt(int)}):
 * no stop runs, as in a crash. Then a new CamelContext in this JVM starts the same route on the same inbox. Each test
 * starts a JVM, so they are few. The child runs in the temporary directory of the test, so the relative paths of the
 * test logging configuration do not touch the files of the other tests.
 */
class AggregatorCrashConformanceTest {

    // the exit status of the halted child JVM (that of a JVM killed with SIGKILL)
    private static final int HALT_STATUS = 137;
    // the child exits with status 2 when it does not halt within this time; the test waits longer, to report that
    private static final int CHILD_SECONDS = 60;
    private static final int PARENT_SECONDS = 90;
    private static final String GROUP = "the group holds ";

    @TempDir
    Path dir;

    /**
     * Model: aggregator, crash with a memory repository. Steps: the records of books.csv are in the group, the file is
     * moved to .camel, the JVM crashes before the interval; the group is gone, and the restart has no file to read
     * again and no group to complete, so nothing is uploaded (the loss of E2). The stop options do not change this, as
     * a crash runs no stop.
     */
    @ParameterizedTest
    @ValueSource(booleans = { false, true })
    void groupInAMemoryRepositoryIsGoneAfterACrash(boolean stopOptions) throws Exception {
        String childLog = runChildUntilHalt(stopOptions);

        assertTrue(childLog.contains(GROUP + "r1+r2+r3"), () -> "the group should hold the records, child output: "
                                                                + childLog);
        assertTrue(Files.exists(inbox().resolve(".camel/books.csv")), "books.csv should be moved to .camel");
        assertFalse(Files.exists(inbox().resolve("books.csv")), "books.csv should not be in the inbox");
        assertFalse(Files.exists(uploads()), "nothing should be uploaded before the crash");

        CamelContext context = new DefaultCamelContext();
        try {
            context.addRoutes(route(inbox(), uploads(), stopOptions));
            context.start();
            AggregateProcessor aggregator = context.getProcessor("agg", AggregateProcessor.class);
            AggregationRepository repository = aggregator.getAggregationRepository();
            assertTrue(assertInstanceOf(InMemoryStrategy.class, repository).isInMemory(),
                    "the default repository should say that it keeps its groups in memory only");

            assertEquals(Set.of(), repository.getKeys(), "the new repository should have no group");
            assertEquals(0, aggregator.forceCompletionOfAllGroups(), "there should be no group to complete");
        } finally {
            context.stop();
        }
        assertFalse(Files.exists(uploads()), "the records of books.csv should never be uploaded");
        assertFalse(Files.exists(inbox().resolve("books.csv")), "books.csv should not be read again");
    }

    private Path inbox() {
        return dir.resolve("inbox");
    }

    private Path uploads() {
        return dir.resolve("uploads.log");
    }

    private String runChildUntilHalt(boolean stopOptions) throws Exception {
        Files.createDirectories(inbox());
        Files.writeString(inbox().resolve("books.csv"), "r1\nr2\nr3");

        Path java = Path.of(System.getProperty("java.home"), "bin", "java");
        Path log = dir.resolve("child.log");
        ProcessBuilder builder = new ProcessBuilder(
                java.toString(), "-Xmx128m", "-cp", System.getProperty("java.class.path"), Child.class.getName(),
                inbox().toString(), uploads().toString(), String.valueOf(stopOptions))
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
                () -> "the child JVM should halt once books.csv is moved, its output: " + readLog(log));
        return readLog(log);
    }

    private static String readLog(Path log) {
        try {
            return Files.readString(log);
        } catch (IOException e) {
            return e.toString();
        }
    }

    static RouteBuilder route(Path inbox, Path uploads, boolean stopOptions) {
        return new RouteBuilder() {
            @Override
            public void configure() {
                AggregateDefinition aggregate = from("file:" + inbox + "?initialDelay=0&delay=10")
                        .split(body().tokenize("\n"))
                        .aggregate(constant(true), new BodyInAggregatingStrategy()).id("agg")
                        .completionInterval(60000);
                if (stopOptions) {
                    aggregate.completeAllOnStop().forceCompletionOnStop();
                }
                aggregate.process(e -> upload(e, uploads));
            }
        };
    }

    private static void upload(Exchange exchange, Path uploads) throws IOException {
        Files.writeString(uploads, exchange.getIn().getBody(String.class) + "\n", StandardCharsets.UTF_8,
                StandardOpenOption.CREATE, StandardOpenOption.APPEND);
    }

    /**
     * The child JVM: runs the route until books.csv is moved, prints the group and halts. Arguments: inbox, uploads
     * file, stop options.
     */
    static final class Child {

        private Child() {
        }

        public static void main(String[] args) throws Exception {
            Path inbox = Path.of(args[0]);
            CamelContext context = new DefaultCamelContext();
            context.addRoutes(route(inbox, Path.of(args[1]), Boolean.parseBoolean(args[2])));
            context.start();
            AggregationRepository repository
                    = context.getProcessor("agg", AggregateProcessor.class).getAggregationRepository();
            try {
                await().atMost(Duration.ofSeconds(CHILD_SECONDS))
                        .until(() -> Files.exists(inbox.resolve(".camel/books.csv")));
            } catch (RuntimeException e) {
                // not halted: exit with another status before the test stops waiting
                e.printStackTrace();
                System.exit(2);
            }
            for (String key : repository.getKeys()) {
                Exchange group = repository.get(context, key);
                System.out.println(GROUP + group.getIn().getBody(String.class));
            }
            System.out.flush();
            Runtime.getRuntime().halt(HALT_STATUS);
        }
    }
}
