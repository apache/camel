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
package org.apache.camel.dsl.jbang.core.commands.process;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.CompletableFuture;
import java.util.function.Consumer;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Stream;

import org.apache.camel.dsl.jbang.core.commands.CamelJBangMain;
import org.apache.camel.dsl.jbang.core.common.BackgroundLog;
import org.apache.camel.dsl.jbang.core.common.CliException;
import org.apache.camel.dsl.jbang.core.common.CliExitCode;
import org.apache.camel.dsl.jbang.core.common.CommandLineHelper;
import org.apache.camel.dsl.jbang.core.common.ProcessHelper;
import org.apache.camel.util.json.JsonObject;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.DisabledOnOs;
import org.junit.jupiter.api.condition.OS;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.api.io.TempDir;
import org.mockito.MockedStatic;
import org.mockito.junit.jupiter.MockitoExtension;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.RETURNS_DEEP_STUBS;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.mockStatic;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class RestartProcessTest extends ProcessCommandTestSupport {

    @Test
    void testReturnsErrorWhenNoMatchingProcess() {
        RestartProcess command = new CamelJBangMain().withPrinter(printer).command(new RestartProcess());
        command.name = "nonExistentApp";

        try (MockedStatic<ProcessHandle> mocked = mockStatic(ProcessHandle.class)) {
            ProcessHandle current = mockCurrentHandle();
            mocked.when(ProcessHandle::current).thenReturn(current);
            mocked.when(ProcessHandle::allProcesses).thenAnswer(inv -> Stream.empty());

            CliException e = assertThrows(CliException.class, command::doCall);

            assertEquals(CliExitCode.NOT_FOUND, e.getExitCode(), "Should return not found when no process matches");
            assertEquals("No running Camel integration matches: nonExistentApp", e.getMessage());
        }
    }

    @Test
    void testReturnsErrorWhenMultipleProcessesMatch() throws Exception {
        long pid2 = TEST_PID + 1;
        writeStatusFile(TEST_PID, buildContextStatus("myApp", 5));
        writeStatusFile(pid2, buildContextStatus("myApp", 5));

        RestartProcess command = new CamelJBangMain().withPrinter(printer).command(new RestartProcess());
        command.name = "myApp";

        try (MockedStatic<ProcessHandle> mocked = mockStatic(ProcessHandle.class)) {
            ProcessHandle ph1 = mockProcessHandle(TEST_PID);
            ProcessHandle ph2 = mockProcessHandle(pid2);
            ProcessHandle current = mockCurrentHandle();
            mocked.when(ProcessHandle::current).thenReturn(current);
            mocked.when(ProcessHandle::allProcesses).thenAnswer(inv -> Stream.of(ph1, ph2));

            CliException e = assertThrows(CliException.class, command::doCall);

            assertEquals(CliExitCode.NOT_FOUND, e.getExitCode(), "Should return not found when multiple processes match");
            assertTrue(e.getMessage().contains("matches 2 running Camel integrations"), e.getMessage());
        }
    }

    @Test
    void testCommandLineNotAvailableIsAFailure() throws Exception {
        writeStatusFile(TEST_PID, buildContextStatus("myApp", 5));

        RestartProcess command = new CamelJBangMain().withPrinter(printer).command(new RestartProcess());
        command.name = "myApp";

        try (MockedStatic<ProcessHandle> mocked = mockStatic(ProcessHandle.class)) {
            ProcessHandle ph = mockProcessHandle(TEST_PID);
            ProcessHandle current = mockCurrentHandle();
            mocked.when(ProcessHandle::current).thenReturn(current);
            mocked.when(ProcessHandle::allProcesses).thenAnswer(inv -> Stream.of(ph));
            mocked.when(() -> ProcessHandle.of(TEST_PID)).thenReturn(Optional.of(ph));
            when(ph.info().command()).thenReturn(Optional.empty());
            when(ph.info().arguments()).thenReturn(Optional.empty());

            CliException e = assertThrows(CliException.class, command::doCall);

            assertEquals(CliExitCode.FAILURE, e.getExitCode());
            assertEquals("Cannot restart: command line not available for PID " + TEST_PID, e.getMessage());
            // the integration is not stopped
            verify(ph, never()).destroy();
        }
    }

    @Test
    @DisabledOnOs(OS.WINDOWS)
    void testRestartStopsAndRelaunchesTheIntegration() throws Exception {
        // the integration: it writes the status of a started Camel for its pid, as Camel does, and runs until stopped
        // (exec: the shell becomes the sleep, so stopping the pid stops it)
        String script = "echo '{\"context\":{\"name\":\"myApp\",\"phase\":5}}' > '"
                        + CommandLineHelper.getCamelDir().toAbsolutePath() + "'/$$-status.json; echo started; exec sleep 60";

        int exit;
        try {
            exit = restart("/bin/sh", "-c", script);
        } finally {
            stopTheRelaunchedIntegration();
        }

        assertEquals(0, exit);
        String out = printer.getOutput();
        assertTrue(out.contains("Stopping Camel integration: myApp (PID: " + TEST_PID + ")"), out);
        assertTrue(out.contains("Restarted Camel integration: myApp (PID: "), out);
        assertTrue(out.contains("Log: "), out);
    }

    @Test
    @DisabledOnOs(OS.WINDOWS)
    void testRelaunchThatStopsRightAwayIsAFailure() {
        CliException e = assertThrows(CliException.class, () -> restart("/bin/sh", "-c", "echo boom; exit 3"));

        assertEquals(CliExitCode.FAILURE, e.getExitCode());
        assertTrue(e.getMessage().contains("stopped right after the restart (exit code 3)"), e.getMessage());
        // the end of its log
        assertTrue(printer.getStderr().contains("boom"), printer.getStderr());
    }

    /**
     * CAMEL-26397: on Linux the JDK gives no arguments of a process whose command line is longer than a page (4 KB),
     * such as camel run started through jbang, and its command line cut short. The integration is restarted with the
     * whole command line, from /proc/&lt;pid&gt;/cmdline.
     */
    @Test
    @DisabledOnOs(OS.WINDOWS)
    void testRestartRelaunchesTheWholeCommandLine(@TempDir Path proc) throws Exception {
        String script = "echo '{\"context\":{\"name\":\"myApp\",\"phase\":5}}' > '"
                        + CommandLineHelper.getCamelDir().toAbsolutePath() + "'/$$-status.json; echo started; exec sleep 60";
        // as long as a classpath
        String longArgument = "/m2/a.jar:".repeat(500);
        Path dir = Files.createDirectories(proc.resolve(Long.toString(TEST_PID)));
        Files.writeString(dir.resolve("cmdline"), String.join("\0", "sh", "-c", script, "sh", longArgument) + "\0");
        ProcessHelper.useProcRoot(proc);

        int exit;
        try {
            exit = restart(cutShort("/bin/sh", "/bin/sh -c " + script + " sh " + longArgument));
        } finally {
            ProcessHelper.useProcRoot(null);
            stopTheRelaunchedIntegration();
        }

        assertEquals(0, exit);
        assertTrue(printer.getOutput().contains("Restarted Camel integration: myApp (PID: "), printer.getOutput());
    }

    @Test
    void testCommandLineCutShortIsNotRelaunched(@TempDir Path proc) throws Exception {
        writeStatusFile(TEST_PID, buildContextStatus("myApp", 5));
        // no /proc/<pid>/cmdline
        ProcessHelper.useProcRoot(proc);

        RestartProcess command = new CamelJBangMain().withPrinter(printer).command(new RestartProcess());
        command.name = "myApp";

        try (MockedStatic<ProcessHandle> mocked = mockStatic(ProcessHandle.class)) {
            ProcessHandle ph = mockProcessHandle(TEST_PID);
            ProcessHandle current = mockCurrentHandle();
            mocked.when(ProcessHandle::current).thenReturn(current);
            mocked.when(ProcessHandle::allProcesses).thenAnswer(inv -> Stream.of(ph));
            mocked.when(() -> ProcessHandle.of(TEST_PID)).thenReturn(Optional.of(ph));
            cutShort("/opt/java/bin/java", "/opt/java/bin/java -classpath " + "/m2/a.jar:".repeat(500) + " Main")
                    .accept(ph);

            CliException e = assertThrows(CliException.class, command::doCall);

            // relaunched, its classpath would be cut short
            assertEquals("Cannot restart: command line not available for PID " + TEST_PID, e.getMessage());
            verify(ph, never()).destroy();
        } finally {
            ProcessHelper.useProcRoot(null);
        }
    }

    /**
     * CAMEL-28443: with Camel Main, Quarkus and Spring Boot, camel run exports the project to a directory of its run,
     * starts the integration from there (with Maven, or with java -jar), and removes the directory when the integration
     * stops. The integration is restarted by relaunching camel run, in its directory, and the restart waits for the
     * integration it starts.
     */
    @Test
    @DisabledOnOs(OS.WINDOWS)
    void testRestartRelaunchesTheCamelRunOfAMavenRun(@TempDir Path dir) throws Exception {
        long camelRunPid = TEST_PID + 1;
        // camel run: it starts the integration from its directory, as Maven does, and runs until it stops
        Path camelRunScript = dir.resolve("camel-run.sh");
        // (relaunched only once the old one has ended: it then removed the directory of its run)
        Files.writeString(camelRunScript, "test -f old-camel-run-ended || exit 7\n/bin/sh app.sh &\nwait\n");
        // the integration: it writes its pid, and the status of a started Camel, as Camel does
        Files.writeString(dir.resolve("app.sh"), "echo $$ > app.pid\n"
                                                 + "echo '{\"context\":{\"name\":\"myApp\",\"phase\":5}}' > '"
                                                 + CommandLineHelper.getCamelDir().toAbsolutePath()
                                                 + "'/$$-status.json\nexec sleep 60\n");
        Path runDir = Files.createDirectories(dir.resolve(".camel-jbang-run").resolve("1797526630888"));
        Files.writeString(runDir.resolve(".camel-run-pid"), Long.toString(camelRunPid));
        JsonObject status = buildContextStatus("myApp", 5);
        JsonObject runtime = new JsonObject();
        runtime.put("directory", dir.toString());
        status.put("runtime", runtime);
        writeStatusFile(TEST_PID, status);

        RestartProcess restart = new CamelJBangMain().withPrinter(printer).command(new RestartProcess());
        restart.name = "myApp";
        restart.timeout = 10000;

        int exit;
        try (MockedStatic<ProcessHandle> mocked = mockStatic(ProcessHandle.class)) {
            ProcessHandle ph = mockProcessHandle(TEST_PID);
            ProcessHandle camelRun = mock(ProcessHandle.class, RETURNS_DEEP_STUBS);
            when(camelRun.pid()).thenReturn(camelRunPid);
            when(camelRun.info().command()).thenReturn(Optional.of("/bin/sh"));
            when(camelRun.info().arguments()).thenReturn(Optional.of(new String[] { camelRunScript.toString() }));
            when(ph.parent()).thenReturn(Optional.of(camelRun));
            ProcessHandle current = mockCurrentHandle();
            mocked.when(ProcessHandle::current).thenReturn(current);
            mocked.when(ProcessHandle::allProcesses).thenAnswer(inv -> Stream.of(ph));
            // found, and gone once it is stopped
            mocked.when(() -> ProcessHandle.of(TEST_PID)).thenReturn(Optional.of(ph), Optional.empty());
            // camel run ends once the restart waits for it, after it removed the directory of its run
            when(camelRun.onExit()).thenAnswer(inv -> {
                Files.createFile(dir.resolve("old-camel-run-ended"));
                return CompletableFuture.completedFuture(camelRun);
            });
            mocked.when(() -> ProcessHandle.of(camelRunPid)).thenReturn(Optional.of(camelRun));

            exit = restart.doCall();
            verify(ph).destroy();
            // camel run ends with the integration
            verify(camelRun, never()).destroy();
        } finally {
            Path appPid = dir.resolve("app.pid");
            if (Files.exists(appPid)) {
                ProcessHandle.of(Long.parseLong(Files.readString(appPid).trim())).ifPresent(app -> {
                    app.parent().ifPresent(ProcessHandle::destroyForcibly);
                    app.destroyForcibly();
                });
            }
        }

        assertEquals(0, exit);
        // started in the directory of camel run, and the integration it started is the one restarted
        String app = Files.readString(dir.resolve("app.pid")).trim();
        String out = printer.getOutput();
        assertTrue(out.contains("Restarted Camel integration: myApp (PID: " + app + ")"), out);
        // its log is named after it, so camel stop removes it
        assertTrue(out.contains("Log: " + BackgroundLog.of(Long.parseLong(app))), out);
        assertTrue(Files.exists(BackgroundLog.of(Long.parseLong(app))));
    }

    /**
     * CAMEL-28443: a camel run that runs on once the integration stopped, such as camel shell, keeps the directory of
     * its run. It is never stopped: the integration itself is relaunched.
     */
    @Test
    @DisabledOnOs(OS.WINDOWS)
    void testRestartRelaunchesTheIntegrationOfACamelRunThatRunsOn(@TempDir Path dir) throws Exception {
        long camelRunPid = TEST_PID + 1;
        Path camelRunScript = dir.resolve("camel-run.sh");
        Files.writeString(camelRunScript, "touch relaunched\n");
        Path runDir = Files.createDirectories(dir.resolve(".camel-jbang-run").resolve("1797526630888"));
        Files.writeString(runDir.resolve(".camel-run-pid"), Long.toString(camelRunPid));
        JsonObject status = buildContextStatus("myApp", 5);
        JsonObject runtime = new JsonObject();
        runtime.put("directory", dir.toString());
        status.put("runtime", runtime);
        writeStatusFile(TEST_PID, status);
        String script = "echo '{\"context\":{\"name\":\"myApp\",\"phase\":5}}' > '"
                        + CommandLineHelper.getCamelDir().toAbsolutePath() + "'/$$-status.json; exec sleep 60";

        RestartProcess restart = new CamelJBangMain().withPrinter(printer).command(new RestartProcess());
        restart.name = "myApp";
        restart.timeout = 10000;
        restart.camelRunGrace = 100;

        int exit;
        try (MockedStatic<ProcessHandle> mocked = mockStatic(ProcessHandle.class)) {
            ProcessHandle ph = mockProcessHandle(TEST_PID);
            when(ph.info().command()).thenReturn(Optional.of("/bin/sh"));
            when(ph.info().arguments()).thenReturn(Optional.of(new String[] { "-c", script }));
            ProcessHandle camelRun = mock(ProcessHandle.class, RETURNS_DEEP_STUBS);
            when(camelRun.pid()).thenReturn(camelRunPid);
            when(camelRun.info().command()).thenReturn(Optional.of("/bin/sh"));
            when(camelRun.info().arguments()).thenReturn(Optional.of(new String[] { camelRunScript.toString() }));
            // it runs on
            when(camelRun.onExit()).thenReturn(new CompletableFuture<>());
            when(ph.parent()).thenReturn(Optional.of(camelRun));
            ProcessHandle current = mockCurrentHandle();
            mocked.when(ProcessHandle::current).thenReturn(current);
            mocked.when(ProcessHandle::allProcesses).thenAnswer(inv -> Stream.of(ph));
            mocked.when(() -> ProcessHandle.of(TEST_PID)).thenReturn(Optional.of(ph), Optional.empty());
            mocked.when(() -> ProcessHandle.of(camelRunPid)).thenReturn(Optional.of(camelRun));

            exit = restart.doCall();
            verify(ph).destroy();
            verify(camelRun, never()).destroy();
            verify(camelRun, never()).destroyForcibly();
        } finally {
            // once ProcessHandle is no longer mocked
            stopTheRelaunchedIntegration();
        }

        assertEquals(0, exit);
        assertFalse(Files.exists(dir.resolve("relaunched")), "camel run is not relaunched");
        String out = printer.getOutput();
        assertTrue(out.contains("Restarted Camel integration: myApp (PID: "), out);
    }

    /**
     * CAMEL-28443: the integration's own command line is not known, but the one of its camel run is. When that camel
     * run runs on once the integration stopped, nothing can be relaunched, and the failure says that the integration
     * was stopped.
     */
    @Test
    void testCommandLineNotAvailableOfACamelRunThatRunsOn(@TempDir Path dir) throws Exception {
        long camelRunPid = TEST_PID + 1;
        Path runDir = Files.createDirectories(dir.resolve(".camel-jbang-run").resolve("1797526630888"));
        Files.writeString(runDir.resolve(".camel-run-pid"), Long.toString(camelRunPid));
        JsonObject status = buildContextStatus("myApp", 5);
        JsonObject runtime = new JsonObject();
        runtime.put("directory", dir.toString());
        status.put("runtime", runtime);
        writeStatusFile(TEST_PID, status);

        RestartProcess restart = new CamelJBangMain().withPrinter(printer).command(new RestartProcess());
        restart.name = "myApp";
        restart.timeout = 10000;
        restart.camelRunGrace = 100;

        try (MockedStatic<ProcessHandle> mocked = mockStatic(ProcessHandle.class)) {
            ProcessHandle ph = mockProcessHandle(TEST_PID);
            when(ph.info().command()).thenReturn(Optional.empty());
            when(ph.info().arguments()).thenReturn(Optional.empty());
            ProcessHandle camelRun = mock(ProcessHandle.class, RETURNS_DEEP_STUBS);
            when(camelRun.pid()).thenReturn(camelRunPid);
            when(camelRun.info().command()).thenReturn(Optional.of("/bin/sh"));
            when(camelRun.info().arguments()).thenReturn(Optional.of(new String[] { "camel-run.sh" }));
            // it runs on
            when(camelRun.onExit()).thenReturn(new CompletableFuture<>());
            when(ph.parent()).thenReturn(Optional.of(camelRun));
            ProcessHandle current = mockCurrentHandle();
            mocked.when(ProcessHandle::current).thenReturn(current);
            mocked.when(ProcessHandle::allProcesses).thenAnswer(inv -> Stream.of(ph));
            mocked.when(() -> ProcessHandle.of(TEST_PID)).thenReturn(Optional.of(ph), Optional.empty());
            mocked.when(() -> ProcessHandle.of(camelRunPid)).thenReturn(Optional.of(camelRun));

            CliException e = assertThrows(CliException.class, restart::doCall);

            assertEquals(CliExitCode.FAILURE, e.getExitCode());
            assertEquals("Stopped Camel integration: myApp (PID: " + TEST_PID + "), but cannot restart it: its command"
                         + " line is not available, and its camel run (PID: " + camelRunPid + ") keeps running",
                    e.getMessage());
            verify(ph).destroy();
            verify(camelRun, never()).destroy();
            verify(camelRun, never()).destroyForcibly();
        }
    }

    @Test
    void testFindCamelRun(@TempDir Path dir) throws Exception {
        // pids no process has, as the lookup compares them with the pid of this JVM
        long camelRunPid = (1L << 40) + 100;
        ProcessHandle camelRun = mock(ProcessHandle.class);
        when(camelRun.pid()).thenReturn(camelRunPid);
        ProcessHandle maven = mock(ProcessHandle.class);
        when(maven.pid()).thenReturn(camelRunPid + 100);
        when(maven.parent()).thenReturn(Optional.of(camelRun));
        ProcessHandle integration = mock(ProcessHandle.class);
        when(integration.parent()).thenReturn(Optional.of(maven));

        // not run with Maven
        assertNull(RestartProcess.findCamelRun(integration, dir));

        Path runDirs = dir.resolve(".camel-jbang-run");
        // the run of another camel run, and one of a Camel version that wrote no pid
        writeRunPid(runDirs.resolve("1"), Long.toString(camelRunPid + 200));
        Files.createDirectories(runDirs.resolve("2"));
        assertNull(RestartProcess.findCamelRun(integration, dir));

        writeRunPid(runDirs.resolve("3"), camelRunPid + "\n");
        RestartProcess.CamelRun found = RestartProcess.findCamelRun(integration, dir);
        assertSame(camelRun, found.process());
        assertEquals(dir, found.directory());

        // Quarkus in dev mode runs the integration in the directory of the run
        found = RestartProcess.findCamelRun(integration, runDirs.resolve("3"));
        assertSame(camelRun, found.process());
        assertEquals(dir, found.directory());
        // that another camel run runs
        assertNull(RestartProcess.findCamelRun(integration, runDirs.resolve("1")));

        // the nearest one: camel shell, which started camel run, runs another run in the directory, and is never looked
        // at (lenient: so it is not reached)
        ProcessHandle shell = mock(ProcessHandle.class);
        lenient().when(camelRun.parent()).thenReturn(Optional.of(shell));
        writeRunPid(runDirs.resolve("0"), Long.toString(camelRunPid + 300));
        assertSame(camelRun, RestartProcess.findCamelRun(integration, dir).process());
        verify(shell, never()).pid();

        // never this process (camel restart in camel shell), though it runs a run in the directory
        long self = ProcessHandle.current().pid();
        ProcessHandle current = mock(ProcessHandle.class);
        when(current.pid()).thenReturn(self);
        ProcessHandle background = mock(ProcessHandle.class);
        when(background.parent()).thenReturn(Optional.of(current));
        writeRunPid(runDirs.resolve("5"), Long.toString(self));
        assertNull(RestartProcess.findCamelRun(background, dir));
    }

    private static void writeRunPid(Path runDir, String pid) throws Exception {
        Files.writeString(Files.createDirectories(runDir).resolve(".camel-run-pid"), pid);
    }

    // the JDK has no arguments of the process, and the first page (4 KB) of its command line
    private static Consumer<ProcessHandle> cutShort(String command, String commandLine) {
        return ph -> {
            when(ph.info().command()).thenReturn(Optional.of(command));
            when(ph.info().arguments()).thenReturn(Optional.empty());
            when(ph.info().commandLine()).thenReturn(Optional.of(commandLine.substring(0, 4096)));
        };
    }

    @Test
    void testCommandLineOfTheIntegration() {
        assertEquals(List.of("java", "-jar", "app.jar"), RestartProcess.parseCommandLine("java  -jar app.jar"));
        assertEquals(List.of("java", "-Dname=my app", "-jar", "app.jar"),
                RestartProcess.parseCommandLine("java \"-Dname=my app\" -jar app.jar"));
        assertEquals(List.of("echo", "say \"hi\""), RestartProcess.parseCommandLine("echo \"say \\\"hi\\\"\""));
        // a Windows command line keeps the backslashes of its paths
        assertEquals(List.of("C:\\Program Files\\Java\\bin\\java.exe", "-jar", "C:\\work\\app.jar"),
                RestartProcess.parseCommandLine(
                        "\"C:\\Program Files\\Java\\bin\\java.exe\" -jar C:\\work\\app.jar"));
        // and a quoted path that ends with a backslash: two backslashes in front of the closing quote are one
        assertEquals(List.of("\\\\server\\share\\", "-x"),
                RestartProcess.parseCommandLine("\"\\\\server\\share\\\\\" -x"));
        // three are one and a quote character
        assertEquals(List.of("say \\\"hi"), RestartProcess.parseCommandLine("\"say \\\\\\\"hi\""));
    }

    // restarts myApp, which runs the given command
    private int restart(String command, String... args) throws Exception {
        return restart(ph -> {
            when(ph.info().command()).thenReturn(Optional.of(command));
            when(ph.info().arguments()).thenReturn(Optional.of(args));
        });
    }

    // restarts myApp, whose command line the JDK gives as stubbed
    private int restart(Consumer<ProcessHandle> commandLine) throws Exception {
        writeStatusFile(TEST_PID, buildContextStatus("myApp", 5));
        RestartProcess restart = new CamelJBangMain().withPrinter(printer).command(new RestartProcess());
        restart.name = "myApp";
        restart.timeout = 10000;

        try (MockedStatic<ProcessHandle> mocked = mockStatic(ProcessHandle.class)) {
            ProcessHandle ph = mockProcessHandle(TEST_PID);
            ProcessHandle current = mockCurrentHandle();
            mocked.when(ProcessHandle::current).thenReturn(current);
            mocked.when(ProcessHandle::allProcesses).thenAnswer(inv -> Stream.of(ph));
            // found, and gone once it is stopped
            mocked.when(() -> ProcessHandle.of(TEST_PID)).thenReturn(Optional.of(ph), Optional.empty());
            commandLine.accept(ph);

            int exit = restart.doCall();
            // there is no pid file of camel run to delete, so the integration is asked to stop by its process
            verify(ph).destroy();
            return exit;
        }
    }

    private void stopTheRelaunchedIntegration() {
        Matcher m = Pattern.compile("Restarted Camel integration: myApp \\(PID: (\\d+)\\)").matcher(printer.getOutput());
        if (m.find()) {
            ProcessHandle.of(Long.parseLong(m.group(1))).ifPresent(ProcessHandle::destroyForcibly);
        }
    }

    @Test
    void testTailOfTheLog(@TempDir Path dir) throws Exception {
        Path log = dir.resolve("restart.log");
        Files.writeString(log, "one\ntwo\nthree\n");

        assertEquals("two" + System.lineSeparator() + "three", BackgroundLog.tail(log, 2));
        assertEquals("", BackgroundLog.tail(dir.resolve("missing.log"), 2));
    }
}
