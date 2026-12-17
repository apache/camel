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
import java.util.Optional;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.stream.Stream;

import org.apache.camel.dsl.jbang.core.commands.CamelJBangMain;
import org.apache.camel.dsl.jbang.core.common.BackgroundLog;
import org.apache.camel.dsl.jbang.core.common.CliException;
import org.apache.camel.dsl.jbang.core.common.CliExitCode;
import org.apache.camel.dsl.jbang.core.common.CommandLineHelper;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.MockedStatic;
import org.mockito.junit.jupiter.MockitoExtension;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.mockStatic;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class StopProcessTest extends ProcessCommandTestSupport {

    @Test
    void testStopDeletesPidFile() throws Exception {
        writeStatusFile(TEST_PID, buildContextStatus("myApp", 5));
        // the pid file (named by PID only) signals graceful shutdown when deleted
        Path pidFile = CommandLineHelper.getCamelDir().resolve(Long.toString(TEST_PID));
        Files.writeString(pidFile, "");
        assertTrue(Files.exists(pidFile), "Pid file must exist before stop");
        // the output of an integration that runs in the background
        Path log = BackgroundLog.of(TEST_PID);
        Files.writeString(log, "started");

        StopProcess command = new CamelJBangMain().withPrinter(printer).command(new StopProcess());

        try (MockedStatic<ProcessHandle> mocked = mockStatic(ProcessHandle.class)) {
            ProcessHandle ph = mockProcessHandle(TEST_PID);
            ProcessHandle current = mockCurrentHandle();
            mocked.when(ProcessHandle::current).thenReturn(current);
            mocked.when(ProcessHandle::allProcesses).thenAnswer(inv -> Stream.of(ph));

            int exit = command.doCall();

            assertEquals(0, exit);
            assertFalse(Files.exists(pidFile), "Pid file should be deleted to signal graceful stop");
            assertTrue(printer.getOutput().contains("Shutting down"), "Should print shutdown message");
            assertFalse(Files.exists(log), "the log of a stopped integration is removed");
        }
    }

    @Test
    void testStopWithKillCallsDestroyForcibly() throws Exception {
        writeStatusFile(TEST_PID, buildContextStatus("myApp", 5));

        StopProcess command = new CamelJBangMain().withPrinter(printer).command(new StopProcess());
        command.kill = true;

        try (MockedStatic<ProcessHandle> mocked = mockStatic(ProcessHandle.class)) {
            ProcessHandle ph = mockProcessHandle(TEST_PID);
            ProcessHandle current = mockCurrentHandle();
            mocked.when(ProcessHandle::current).thenReturn(current);
            mocked.when(ProcessHandle::allProcesses).thenAnswer(inv -> Stream.of(ph));
            mocked.when(() -> ProcessHandle.of(TEST_PID)).thenReturn(Optional.of(ph));
            when(ph.onExit()).thenReturn(CompletableFuture.completedFuture(ph));

            int exit = command.doCall();

            assertEquals(0, exit);
            verify(ph).destroyForcibly();
            assertTrue(printer.getOutput().contains("Killing"), "Should print kill message");
        }
    }

    @Test
    void testStopWaitsUntilTheProcessHasExited() throws Exception {
        writeStatusFile(TEST_PID, buildContextStatus("myApp", 5));
        Path pidFile = CommandLineHelper.getCamelDir().resolve(Long.toString(TEST_PID));
        Files.writeString(pidFile, "");

        StopProcess command = new CamelJBangMain().withPrinter(printer).command(new StopProcess());
        command.timeout = 300;

        try (MockedStatic<ProcessHandle> mocked = mockStatic(ProcessHandle.class)) {
            ProcessHandle ph = mockProcessHandle(TEST_PID);
            ProcessHandle current = mockCurrentHandle();
            mocked.when(ProcessHandle::current).thenReturn(current);
            mocked.when(ProcessHandle::allProcesses).thenAnswer(inv -> Stream.of(ph));
            mocked.when(() -> ProcessHandle.of(TEST_PID)).thenReturn(Optional.of(ph));
            // the integration does not stop
            when(ph.onExit()).thenReturn(new CompletableFuture<>());

            CliException e = assertThrows(CliException.class, command::doCall);

            assertEquals(CliExitCode.TIMEOUT, e.getExitCode());
            assertTrue(e.getMessage().contains("did not stop within") && e.getMessage().endsWith("use --kill"),
                    e.getMessage());
        }
    }

    @Test
    void testStopWithoutWaiting() throws Exception {
        writeStatusFile(TEST_PID, buildContextStatus("myApp", 5));
        Path pidFile = CommandLineHelper.getCamelDir().resolve(Long.toString(TEST_PID));
        Files.writeString(pidFile, "");

        Path log = BackgroundLog.of(TEST_PID);
        Files.writeString(log, "started");

        StopProcess command = new CamelJBangMain().withPrinter(printer).command(new StopProcess());
        command.noWait = true;

        try (MockedStatic<ProcessHandle> mocked = mockStatic(ProcessHandle.class)) {
            ProcessHandle ph = mockProcessHandle(TEST_PID);
            ProcessHandle current = mockCurrentHandle();
            mocked.when(ProcessHandle::current).thenReturn(current);
            mocked.when(ProcessHandle::allProcesses).thenAnswer(inv -> Stream.of(ph));

            int exit = command.doCall();

            assertEquals(0, exit);
            assertFalse(Files.exists(pidFile), "Pid file should be deleted to signal graceful stop");
            assertTrue(Files.exists(log), "the integration may still write its log (camel dirty removes it later)");
        }
    }

    @Test
    void testStopWithoutPidFileSendsSigterm() throws Exception {
        writeStatusFile(TEST_PID, buildContextStatus("myApp", 5));

        StopProcess command = new CamelJBangMain().withPrinter(printer).command(new StopProcess());

        try (MockedStatic<ProcessHandle> mocked = mockStatic(ProcessHandle.class)) {
            ProcessHandle ph = mockProcessHandle(TEST_PID);
            ProcessHandle current = mockCurrentHandle();
            mocked.when(ProcessHandle::current).thenReturn(current);
            mocked.when(ProcessHandle::allProcesses).thenAnswer(inv -> Stream.of(ph));
            mocked.when(() -> ProcessHandle.of(TEST_PID)).thenReturn(Optional.of(ph));
            when(ph.onExit()).thenReturn(CompletableFuture.completedFuture(ph));

            int exit = command.doCall();

            assertEquals(0, exit);
            verify(ph).destroy();
            assertTrue(printer.getOutput().contains("with SIGTERM"), printer.getOutput());
        }
    }

    @Test
    void testStopWithNoMatchingProcessDoesNothing() {
        StopProcess command = new CamelJBangMain().withPrinter(printer).command(new StopProcess());
        command.name = "nonExistentApp";

        try (MockedStatic<ProcessHandle> mocked = mockStatic(ProcessHandle.class)) {
            ProcessHandle current = mockCurrentHandle();
            mocked.when(ProcessHandle::current).thenReturn(current);
            mocked.when(ProcessHandle::allProcesses).thenAnswer(inv -> Stream.empty());

            CliException e = assertThrows(CliException.class, command::doCall);

            assertEquals(CliExitCode.NOT_FOUND, e.getExitCode());
            assertEquals("No running Camel integration matches: nonExistentApp", e.getMessage());
            assertEquals("", printer.getOutput().trim(), "No output expected when no processes match");
        }
    }

    @Test
    void testStopWithoutNameWhenSeveralRunStopsNone() throws Exception {
        // CAMEL-26929: a bare camel stop stopped every integration, also those of the user and of other agents
        Path orders = running(TEST_PID, "orders");
        Path billing = running(TEST_PID + 1, "billing");
        StopProcess command = new CamelJBangMain().withPrinter(printer).command(new StopProcess());

        try (MockedStatic<ProcessHandle> mocked = mockStatic(ProcessHandle.class)) {
            mockRunning(mocked);

            CliException e = assertThrows(CliException.class, command::doCall);

            assertEquals(CliExitCode.USAGE, e.getExitCode());
            assertEquals("2 Camel integrations are running: orders (PID: 12345), billing (PID: 12346)."
                         + " Give the name or pid of the one to stop, or --all to stop them all",
                    e.getMessage());
            assertTrue(Files.exists(orders), "orders keeps running");
            assertTrue(Files.exists(billing), "billing keeps running");
        }
    }

    @Test
    void testStopAll() throws Exception {
        Path orders = running(TEST_PID, "orders");
        Path billing = running(TEST_PID + 1, "billing");
        StopProcess command = new CamelJBangMain().withPrinter(printer).command(new StopProcess());
        command.all = true;

        try (MockedStatic<ProcessHandle> mocked = mockStatic(ProcessHandle.class)) {
            mockRunning(mocked);

            assertEquals(0, command.doCall());

            assertFalse(Files.exists(orders), "orders is stopped");
            assertFalse(Files.exists(billing), "billing is stopped");
        }
    }

    @Test
    void testStopAllWithANameIsAUsageError() {
        StopProcess command = new CamelJBangMain().withPrinter(printer).command(new StopProcess());
        command.all = true;
        command.name = "orders";

        CliException e = assertThrows(CliException.class, command::doCall);

        assertEquals(CliExitCode.USAGE, e.getExitCode());
    }

    @Test
    void testStopByThePidOfTheLauncherStopsTheIntegrationItLaunched() throws Exception {
        // CAMEL-27149: Citrus keeps the pid of the JBang launcher of camel run, and the Camel JVM is its child
        long launcherPid = TEST_PID;
        long integrationPid = TEST_PID + 1;
        Path pidFile = running(integrationPid, "orders");
        StopProcess command = new CamelJBangMain().withPrinter(printer).command(new StopProcess());
        command.name = Long.toString(launcherPid);

        try (MockedStatic<ProcessHandle> mocked = mockStatic(ProcessHandle.class)) {
            ProcessHandle integration = mockProcessHandle(integrationPid);
            ProcessHandle launcher = mockLauncher(launcherPid, integration);
            ProcessHandle current = mockCurrentHandle();
            mocked.when(ProcessHandle::current).thenReturn(current);
            mocked.when(ProcessHandle::allProcesses).thenAnswer(inv -> Stream.of(launcher, integration));
            mocked.when(() -> ProcessHandle.of(launcherPid)).thenReturn(Optional.of(launcher));
            mocked.when(() -> ProcessHandle.of(integrationPid)).thenReturn(Optional.of(integration));
            when(integration.onExit()).thenReturn(CompletableFuture.completedFuture(integration));

            assertEquals(0, command.doCall());

            assertFalse(Files.exists(pidFile), "the integration is stopped");
            assertTrue(printer.getOutput().contains(
                    "PID 12345 is not a Camel integration: stopping the Camel integration it launched"),
                    printer.getOutput());
            assertTrue(printer.getOutput().contains("Shutting down Camel integration (PID: 12346)"), printer.getOutput());
            verify(launcher, never()).destroy();
            verify(launcher, never()).destroyForcibly();
        }
    }

    @Test
    void testStopByThePidOfAProcessThatLaunchedNoIntegrationFails() {
        StopProcess command = new CamelJBangMain().withPrinter(printer).command(new StopProcess());
        command.name = Long.toString(TEST_PID);

        try (MockedStatic<ProcessHandle> mocked = mockStatic(ProcessHandle.class)) {
            // a process that is not a Camel integration, with a child that is not one either
            ProcessHandle child = mock(ProcessHandle.class);
            lenient().when(child.pid()).thenReturn(TEST_PID + 1);
            ProcessHandle other = mockLauncher(TEST_PID, child);
            ProcessHandle current = mockCurrentHandle();
            mocked.when(ProcessHandle::current).thenReturn(current);
            mocked.when(ProcessHandle::allProcesses).thenAnswer(inv -> Stream.of(other));
            mocked.when(() -> ProcessHandle.of(TEST_PID)).thenReturn(Optional.of(other));

            CliException e = assertThrows(CliException.class, command::doCall);

            assertEquals(CliExitCode.NOT_FOUND, e.getExitCode());
            assertEquals("No running Camel integration matches: 12345", e.getMessage());
            verify(other, never()).destroy();
            verify(other, never()).destroyForcibly();
        }
    }

    @Test
    void testStopKillAfterAStopThatTimedOutKillsTheIntegration() throws Exception {
        // CAMEL-28435: camel stop timed out and said to use --kill, which then found no integration
        AtomicBoolean alive = new AtomicBoolean(true);

        try (MockedStatic<ProcessHandle> mocked = mockStatic(ProcessHandle.class)) {
            ProcessHandle ph = mockRunsUntilEnded(mocked, alive);
            stopThatTimesOut("orders");

            StopProcess command = new CamelJBangMain().withPrinter(printer).command(new StopProcess());
            command.name = "orders";
            command.kill = true;

            assertEquals(0, command.doCall());
            verify(ph).destroyForcibly();
            assertTrue(printer.getOutput().contains("Killing Camel integration (PID: 12345)"), printer.getOutput());
            assertFalse(Files.exists(stoppingFile()), "the integration is gone");
        }
    }

    @Test
    void testStopAgainAfterAStopThatTimedOutSendsSigterm() throws Exception {
        AtomicBoolean alive = new AtomicBoolean(true);

        try (MockedStatic<ProcessHandle> mocked = mockStatic(ProcessHandle.class)) {
            ProcessHandle ph = mockRunsUntilEnded(mocked, alive);
            stopThatTimesOut("orders");

            StopProcess command = new CamelJBangMain().withPrinter(printer).command(new StopProcess());
            command.name = Long.toString(TEST_PID);

            assertEquals(0, command.doCall());
            // the pid file is gone, so the integration is asked to stop by its process
            verify(ph).destroy();
            assertTrue(printer.getOutput().contains("Shutting down Camel integration (PID: 12345) with SIGTERM"),
                    printer.getOutput());
            assertFalse(Files.exists(stoppingFile()), "the integration is gone");
        }
    }

    // a camel stop of an integration whose Camel stops, and removes its status file, while its JVM keeps running
    private void stopThatTimesOut(String name) throws Exception {
        Path pidFile = running(TEST_PID, name);
        StopProcess command = new CamelJBangMain().withPrinter(printer).command(new StopProcess());
        command.name = name;
        command.timeout = 300;

        CliException e = assertThrows(CliException.class, command::doCall);

        assertEquals(CliExitCode.TIMEOUT, e.getExitCode());
        assertTrue(e.getMessage().startsWith("Camel integration (PID: 12345) did not stop within")
                && e.getMessage().endsWith("use --kill"), e.getMessage());
        assertFalse(Files.exists(pidFile), "the integration is asked to stop");
        assertTrue(Files.exists(stoppingFile()), "camel stop records that it asked the integration to stop");
        Files.delete(CommandLineHelper.getCamelDir().resolve(TEST_PID + "-status.json"));
    }

    private static Path stoppingFile() {
        return CommandLineHelper.getCamelDir().resolve(TEST_PID + "-stopping.json");
    }

    // an integration whose JVM runs until it is killed, or until it is terminated
    private static ProcessHandle mockRunsUntilEnded(MockedStatic<ProcessHandle> mocked, AtomicBoolean alive) {
        ProcessHandle ph = mockProcessHandle(TEST_PID);
        ProcessHandle current = mockCurrentHandle();
        mocked.when(ProcessHandle::current).thenReturn(current);
        mocked.when(ProcessHandle::allProcesses).thenAnswer(inv -> alive.get() ? Stream.of(ph) : Stream.empty());
        mocked.when(() -> ProcessHandle.of(TEST_PID)).thenAnswer(inv -> alive.get() ? Optional.of(ph) : Optional.empty());
        lenient().when(ph.isAlive()).thenAnswer(inv -> alive.get());
        lenient().when(ph.onExit()).thenAnswer(
                inv -> alive.get() ? new CompletableFuture<>() : CompletableFuture.completedFuture(ph));
        lenient().when(ph.destroy()).thenAnswer(inv -> alive.getAndSet(false));
        lenient().when(ph.destroyForcibly()).thenAnswer(inv -> alive.getAndSet(false));
        return ph;
    }

    // a process that is not a Camel integration (no status file), with a child process
    private static ProcessHandle mockLauncher(long pid, ProcessHandle child) {
        ProcessHandle launcher = mock(ProcessHandle.class);
        lenient().when(launcher.pid()).thenReturn(pid);
        lenient().when(launcher.descendants()).thenAnswer(inv -> Stream.of(child));
        return launcher;
    }

    // an integration that runs: its status file and its pid file, which camel stop deletes
    private static Path running(long pid, String name) throws Exception {
        writeStatusFile(pid, buildContextStatus(name, 5));
        Path pidFile = CommandLineHelper.getCamelDir().resolve(Long.toString(pid));
        Files.writeString(pidFile, "");
        return pidFile;
    }

    private static void mockRunning(MockedStatic<ProcessHandle> mocked) {
        ProcessHandle first = mockProcessHandle(TEST_PID);
        ProcessHandle second = mockProcessHandle(TEST_PID + 1);
        ProcessHandle current = mockCurrentHandle();
        mocked.when(ProcessHandle::current).thenReturn(current);
        mocked.when(ProcessHandle::allProcesses).thenAnswer(inv -> Stream.of(first, second));
    }
}
