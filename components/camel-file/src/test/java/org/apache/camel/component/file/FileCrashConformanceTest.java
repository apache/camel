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

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.TimeUnit;

import org.apache.camel.CamelContext;
import org.apache.camel.builder.NotifyBuilder;
import org.apache.camel.impl.DefaultCamelContext;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.OS;
import org.junit.jupiter.api.io.TempDir;

import static org.apache.camel.component.file.FileCrashApp.AFTER_COMPLETION;
import static org.apache.camel.component.file.FileCrashApp.FILE_LOCK;
import static org.apache.camel.component.file.FileCrashApp.IDEMPOTENT_FILE_REPOSITORY;
import static org.apache.camel.component.file.FileCrashApp.IDEMPOTENT_NOT_EAGER_FILE_REPOSITORY;
import static org.apache.camel.component.file.FileCrashApp.MARKER_FILE;
import static org.apache.camel.component.file.FileCrashApp.MARKER_FILE_KEEP_ORPHAN;
import static org.apache.camel.component.file.FileCrashApp.MID_ROUTE;
import static org.apache.camel.component.file.FileCrashApp.NOOP;
import static org.apache.camel.component.file.FileCrashApp.NOOP_FILE_REPOSITORY;
import static org.apache.camel.component.file.FileCrashApp.PLAIN;
import static org.apache.camel.component.file.FileCrashApp.PRE_MOVE;
import static org.apache.camel.component.file.FileCrashApp.PRE_MOVE_LISTED;
import static org.apache.camel.component.file.FileCrashApp.RENAME;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Conformance tests of the crash and restart steps of the file model of camel verify (see {@code design/verify.adoc},
 * CAMEL-28215), with the limitation rules of the model as the behaviour they stand for. A child JVM runs the routes of
 * {@link FileCrashApp} and halts at the crash point; this JVM then checks the files on disk and starts the same routes
 * again, in a new CamelContext, on the same directories.
 * <p/>
 * Each test starts one JVM, so the tests are few. The child runs in the temporary directory of the test and writes only
 * there.
 */
class FileCrashConformanceTest {

    // the child halts by itself within FileCrashApp.CHILD_SECONDS; the test waits longer, to report that
    private static final int PARENT_SECONDS = 90;

    @TempDir
    Path dir;

    /**
     * File model, crash and restart, with a crash while the route processes f.txt:
     * <ul>
     * <li>crash: the file stays in the inbox, and the restart reads it again;</li>
     * <li>limitation rule preMove: the file was moved to the preMove folder before the route, so the crash leaves it
     * there and the restart does not read it;</li>
     * <li>the condition of the preMove rule: with preMove=work-${file:name} the target is in the inbox under a name
     * that is not hidden, so the restart lists it and reads the file again;</li>
     * <li>limitation rule readLock=markerFile with readLockDeleteOrphanLockFiles=false: the crash leaves the .camelLock
     * file, and the restart does not pick up the file it marks;</li>
     * <li>readLock=markerFile and readLock=fileLock with the default readLockDeleteOrphanLockFiles=true: the restart
     * deletes the .camelLock file and reads the file again. readLock=fileLock is not supported on Windows, so that case
     * does not run there;</li>
     * <li>readLock=rename, with the default readLockDeleteOrphanLockFiles=true: it writes the .camelLock file too, but
     * does nothing on startup, so the crash leaves the .camelLock file whatever readLockDeleteOrphanLockFiles says, and
     * the restart does not pick up the file it marks. This pins main as it is today: when CAMEL-27913 makes
     * readLock=rename delete its orphan lock files, the rename case fails on purpose, and the model changes with
     * it;</li>
     * <li>idempotent=true with a FileIdempotentRepository: with the default idempotentEager=true the consumer stores
     * the key when it picks the file, before the route, so the crash leaves the key in the file store although the
     * route never completed, and the restart skips the file, which stays in the inbox;</li>
     * <li>idempotent=true with idempotentEager=false and a FileIdempotentRepository: the key is stored only when the
     * exchange completes, so there is no key at the crash, and the restart reads the file again.</li>
     * </ul>
     */
    @Test
    void testCrashWhileRouted() throws Exception {
        // the scenarios that keep the orphan .camelLock file at the restart
        List<String> orphanKept = new ArrayList<>(List.of(MARKER_FILE_KEEP_ORPHAN, RENAME));
        // and the scenarios that delete it on startup
        List<String> orphanDeleted = new ArrayList<>(List.of(MARKER_FILE));
        if (!OS.WINDOWS.isCurrentOs()) {
            orphanDeleted.add(FILE_LOCK);
        }
        List<String> scenarios = new ArrayList<>(
                List.of(PLAIN, PRE_MOVE, PRE_MOVE_LISTED, IDEMPOTENT_FILE_REPOSITORY,
                        IDEMPOTENT_NOT_EAGER_FILE_REPOSITORY));
        scenarios.addAll(orphanDeleted);
        scenarios.addAll(orphanKept);
        for (String scenario : scenarios) {
            writeFile(scenario, "f.txt", "f");
        }
        crash(MID_ROUTE, scenarios);

        for (String scenario : scenarios) {
            assertEquals(List.of("f"), readLog(scenario), scenario + ": f.txt is read once before the crash");
        }
        assertTrue(Files.exists(inbox(PLAIN).resolve("f.txt")));
        assertFalse(Files.exists(inbox(PRE_MOVE).resolve("f.txt")));
        assertTrue(Files.exists(inbox(PRE_MOVE).resolve("work/f.txt")));
        assertFalse(Files.exists(inbox(PRE_MOVE_LISTED).resolve("f.txt")));
        assertTrue(Files.exists(inbox(PRE_MOVE_LISTED).resolve("work-f.txt")));
        List<String> markerFiles = new ArrayList<>(orphanKept);
        markerFiles.addAll(orphanDeleted);
        for (String scenario : markerFiles) {
            assertTrue(Files.exists(inbox(scenario).resolve("f.txt")), scenario);
            assertTrue(Files.exists(inbox(scenario).resolve("f.txt.camelLock")), scenario);
        }
        assertTrue(Files.exists(inbox(IDEMPOTENT_FILE_REPOSITORY).resolve("f.txt")));
        assertTrue(repositoryKeys(IDEMPOTENT_FILE_REPOSITORY).contains(key(IDEMPOTENT_FILE_REPOSITORY, "f.txt")),
                "the key of f.txt is stored before the route, so it is in the file store at the crash");
        assertTrue(Files.exists(inbox(IDEMPOTENT_NOT_EAGER_FILE_REPOSITORY).resolve("f.txt")));
        assertFalse(repositoryKeys(IDEMPOTENT_NOT_EAGER_FILE_REPOSITORY)
                .contains(key(IDEMPOTENT_NOT_EAGER_FILE_REPOSITORY, "f.txt")),
                "with idempotentEager=false the key of f.txt is stored on completion, so it is not in the file store");

        // g.txt is sorted after f.txt, so the poll that reads g.txt has tried f.txt before
        writeFile(PRE_MOVE, "g.txt", "g");
        for (String scenario : orphanKept) {
            writeFile(scenario, "g.txt", "g");
        }
        writeFile(IDEMPOTENT_FILE_REPOSITORY, "g.txt", "g");
        restart(scenarios);

        assertEquals(List.of("f", "f"), readLog(PLAIN));
        assertTrue(Files.exists(inbox(PLAIN).resolve(".camel/f.txt")));
        assertFalse(Files.exists(inbox(PLAIN).resolve("f.txt")));

        assertEquals(List.of("f", "g"), readLog(PRE_MOVE));
        assertTrue(Files.exists(inbox(PRE_MOVE).resolve("work/f.txt")));

        assertEquals(List.of("f", "f"), readLog(PRE_MOVE_LISTED));
        assertFalse(Files.exists(inbox(PRE_MOVE_LISTED).resolve("work-f.txt")));
        // the restart moves the listed target by preMove again, and then completes it to the .camel folder
        assertTrue(Files.exists(inbox(PRE_MOVE_LISTED).resolve(".camel/work-work-f.txt")));

        for (String scenario : orphanKept) {
            assertEquals(List.of("f", "g"), readLog(scenario), scenario);
            assertTrue(Files.exists(inbox(scenario).resolve("f.txt")), scenario);
            assertTrue(Files.exists(inbox(scenario).resolve("f.txt.camelLock")), scenario);
        }

        for (String scenario : orphanDeleted) {
            assertEquals(List.of("f", "f"), readLog(scenario), scenario);
            assertTrue(Files.exists(inbox(scenario).resolve(".camel/f.txt")), scenario);
            assertFalse(Files.exists(inbox(scenario).resolve("f.txt")), scenario);
            assertFalse(Files.exists(inbox(scenario).resolve("f.txt.camelLock")), scenario);
        }

        assertEquals(List.of("f", "g"), readLog(IDEMPOTENT_FILE_REPOSITORY));
        assertTrue(Files.exists(inbox(IDEMPOTENT_FILE_REPOSITORY).resolve("f.txt")));
        assertTrue(Files.exists(inbox(IDEMPOTENT_FILE_REPOSITORY).resolve(".camel/g.txt")));

        assertEquals(List.of("f", "f"), readLog(IDEMPOTENT_NOT_EAGER_FILE_REPOSITORY));
        assertTrue(Files.exists(inbox(IDEMPOTENT_NOT_EAGER_FILE_REPOSITORY).resolve(".camel/f.txt")));
        assertFalse(Files.exists(inbox(IDEMPOTENT_NOT_EAGER_FILE_REPOSITORY).resolve("f.txt")));
        assertTrue(repositoryKeys(IDEMPOTENT_NOT_EAGER_FILE_REPOSITORY)
                .contains(key(IDEMPOTENT_NOT_EAGER_FILE_REPOSITORY, "f.txt")));
    }

    /**
     * File model, crash and restart with noop=true, with a crash after f.txt has completed:
     * <ul>
     * <li>limitation rule noop=true without an idempotentRepository: the names of the files read are only in memory, so
     * the restart reads the file again;</li>
     * <li>noop=true with a FileIdempotentRepository: the name is in the file store, so the restart does not read the
     * file again.</li>
     * </ul>
     */
    @Test
    void testCrashAfterNoopCompleted() throws Exception {
        List<String> scenarios = List.of(NOOP, NOOP_FILE_REPOSITORY);
        for (String scenario : scenarios) {
            writeFile(scenario, "f.txt", "f");
        }
        crash(AFTER_COMPLETION, scenarios);

        for (String scenario : scenarios) {
            assertEquals(List.of("f"), readLog(scenario), scenario + ": f.txt is read once before the crash");
            assertTrue(Files.exists(inbox(scenario).resolve("f.txt")), scenario);
        }
        assertTrue(repositoryKeys(NOOP_FILE_REPOSITORY).contains(key(NOOP_FILE_REPOSITORY, "f.txt")));

        // g.txt is sorted after f.txt, so the poll that reads g.txt has tried f.txt before
        writeFile(NOOP_FILE_REPOSITORY, "g.txt", "g");
        restart(scenarios);

        assertEquals(List.of("f", "f"), readLog(NOOP));
        assertEquals(List.of("f", "g"), readLog(NOOP_FILE_REPOSITORY));
    }

    private void crash(String crashPoint, List<String> scenarios) throws Exception {
        List<String> command = new ArrayList<>();
        command.add(Path.of(System.getProperty("java.home"), "bin", "java").toString());
        command.add("-Xmx128m");
        command.add("-cp");
        command.add(System.getProperty("java.class.path"));
        command.add(FileCrashApp.class.getName());
        command.add(dir.toString());
        command.add(crashPoint);
        command.addAll(scenarios);
        Path log = dir.resolve("child-" + crashPoint + ".log");
        ProcessBuilder builder = new ProcessBuilder(command).directory(dir.toFile()).redirectErrorStream(true)
                .redirectOutput(log.toFile());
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
        assertEquals(FileCrashApp.HALTED, child.exitValue(),
                () -> "the child JVM must halt at the crash point, its output: " + childOutput(log));
    }

    private static String childOutput(Path log) {
        try {
            return Files.readString(log);
        } catch (IOException e) {
            return e.toString();
        }
    }

    /**
     * Starts the routes again in a new CamelContext, and waits until each route has completed one file. No scenario
     * expects a failed exchange after the restart, so a failure does not count.
     */
    private void restart(List<String> scenarios) throws Exception {
        CamelContext context = new DefaultCamelContext();
        try {
            FileCrashApp.addRoutes(context, dir, scenarios, e -> {
            });
            Map<String, NotifyBuilder> done = new HashMap<>();
            for (String scenario : scenarios) {
                done.put(scenario, new NotifyBuilder(context).fromRoute(scenario).whenCompleted(1).create());
            }
            context.start();
            for (String scenario : scenarios) {
                assertTrue(done.get(scenario).matches(20, TimeUnit.SECONDS),
                        scenario + ": no file completed after the restart");
            }
        } finally {
            context.stop();
        }
    }

    private void writeFile(String scenario, String name, String body) throws Exception {
        Path inbox = Files.createDirectories(inbox(scenario));
        Files.writeString(inbox.resolve(name), body);
    }

    private Path inbox(String scenario) {
        return FileCrashApp.inbox(dir, scenario);
    }

    private List<String> readLog(String scenario) throws Exception {
        return Files.readAllLines(FileCrashApp.readLog(dir, scenario));
    }

    private List<String> repositoryKeys(String scenario) throws Exception {
        return Files.readAllLines(FileCrashApp.repositoryFile(dir, scenario));
    }

    /**
     * The key of a file in the idempotent repository: its absolute path.
     */
    private String key(String scenario, String name) {
        return inbox(scenario).resolve(name).toFile().getAbsolutePath();
    }
}
