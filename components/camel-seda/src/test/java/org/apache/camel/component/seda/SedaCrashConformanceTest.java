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

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.concurrent.TimeUnit;

import org.apache.camel.CamelContext;
import org.apache.camel.builder.NotifyBuilder;
import org.apache.camel.impl.DefaultCamelContext;
import org.apache.camel.spi.InMemoryStrategy;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Conformance test of the crash step of the seda model of camel verify (see {@code design/verify.adoc}, CAMEL-28215). A
 * child JVM runs {@link SedaCrashApp} and halts while its route has a message and two more wait in the queue; this JVM
 * then checks the logs the child wrote and starts the same route again in a new CamelContext.
 * <p/>
 * The test starts one JVM, so it runs in the normal test run of the module and is kept short.
 */
class SedaCrashConformanceTest {

    // the child halts by itself within SedaCrashApp.CHILD_SECONDS; the test waits longer, to report that
    private static final int PARENT_SECONDS = 60;

    @TempDir
    Path dir;

    /**
     * Seda model, crash: the queue is in the memory of the JVM, so a crash empties it. The three InOnly sends returned
     * before the crash (the hand-off), m1 was in the route, and m2 and m3 were in the queue. After the crash, a new
     * context sees an empty queue: m2 and m3 are never consumed, and a new message is. The default queue says so
     * through InMemoryStrategy, which is what camel verify reads.
     */
    @Test
    void testCrashEmptiesQueue() throws Exception {
        crash();

        assertEquals(List.of("m1", "m2", "m3"), Files.readAllLines(SedaCrashApp.sent(dir)),
                "the three sends returned before the crash");
        assertEquals(List.of("m1"), Files.readAllLines(SedaCrashApp.consumed(dir)));
        assertEquals("2", Files.readString(dir.resolve("queued.txt")), "m2 and m3 were in the queue at the crash");

        CamelContext context = new DefaultCamelContext();
        try {
            SedaCrashApp.addRoute(context, dir, e -> {
            });
            NotifyBuilder done = new NotifyBuilder(context).fromRoute("queue").whenDone(1).create();
            context.start();
            SedaEndpoint endpoint = context.getEndpoint(SedaCrashApp.QUEUE, SedaEndpoint.class);
            assertTrue(assertInstanceOf(InMemoryStrategy.class, endpoint).isInMemory(),
                    "the default queue must say that it keeps its messages in memory only");
            assertEquals(0, endpoint.getQueue().size());

            context.createProducerTemplate().sendBody(SedaCrashApp.QUEUE, "m4");

            assertTrue(done.matches(20, TimeUnit.SECONDS), "m4 is not consumed after the restart");
        } finally {
            context.stop();
        }
        assertEquals(List.of("m1", "m4"), Files.readAllLines(SedaCrashApp.consumed(dir)));
    }

    private void crash() throws Exception {
        Path log = dir.resolve("child.log");
        ProcessBuilder builder = new ProcessBuilder(
                Path.of(System.getProperty("java.home"), "bin", "java").toString(), "-Xmx128m",
                "-cp", System.getProperty("java.class.path"), SedaCrashApp.class.getName(), dir.toString())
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
                () -> "the child JVM should end within " + PARENT_SECONDS + " seconds, its output: " + childOutput(log));
        assertEquals(SedaCrashApp.HALTED, child.exitValue(),
                () -> "the child JVM must halt at the crash point, its output: " + childOutput(log));
    }

    private static String childOutput(Path log) {
        try {
            return Files.readString(log);
        } catch (IOException e) {
            return e.toString();
        }
    }
}
