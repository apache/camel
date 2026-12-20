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
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.stream.Stream;

import org.aesh.command.CommandDefinition;
import org.aesh.command.option.Argument;
import org.aesh.command.option.Option;
import org.apache.camel.dsl.jbang.core.common.BackgroundLog;
import org.apache.camel.dsl.jbang.core.common.CliException;
import org.apache.camel.dsl.jbang.core.common.CommandLineHelper;
import org.apache.camel.dsl.jbang.core.common.ProcessFinder;
import org.apache.camel.dsl.jbang.core.common.ProcessFinder.CamelProcess;
import org.apache.camel.dsl.jbang.core.common.ProcessHelper;
import org.apache.camel.dsl.jbang.core.common.TimeoutConverter;
import org.apache.camel.dsl.jbang.run.ProjectRunner;
import org.apache.camel.dsl.jbang.run.common.PathUtils;
import org.apache.camel.util.TimeUtils;
import org.apache.camel.util.json.JsonObject;

@CommandDefinition(name = "restart", description = "Restarts running Camel integrations (stop + re-launch)",
                   generateHelp = true,
                   footer = {
                           "Examples:",
                           "  camel restart hello",
                           "  camel restart 12345" })
public class RestartProcess extends ProcessBaseCommand {

    /**
     * The phase of a Camel that has started (see the status file).
     */
    private static final int STARTED = 5;

    @Argument(paramLabel = "name", required = true, description = "Name or pid of running Camel integration")
    String name;

    @Option(name = "timeout",
            description = "How long to wait for the integration to stop, and again to start, in millis or as a"
                          + " duration such as 30s",
            defaultValue = "60000", converter = TimeoutConverter.class)
    long timeout = 60000;

    /**
     * How long, in millis, the camel run that ran the integration has to end once the integration has stopped: it ends
     * right away, unless it runs on, such as camel shell. Not an option; tests shorten it.
     */
    long camelRunGrace = 10000;

    @Override
    public Integer doCall() throws Exception {
        CamelProcess process = ProcessFinder.requireOne(name);
        long pid = process.pid();
        ProcessHandle ph = ProcessHandle.of(pid)
                .orElseThrow(() -> CliException.notFound("No running Camel integration matches: " + name));
        String displayName = process.name();

        // get working directory from status file
        String directory = null;
        JsonObject runtime = (JsonObject) process.status().get("runtime");
        if (runtime != null) {
            directory = runtime.getString("directory");
        }

        // with Camel Main, Quarkus and Spring Boot, the camel run that exported the project is relaunched when it ends
        // with the integration, as it removes the project then (CAMEL-28443)
        CamelRun camelRun = directory != null ? findCamelRun(ph, Path.of(directory)) : null;
        List<String> camelRunCmd = camelRun != null ? commandLine(camelRun.process()) : List.of();

        // capture the command line before stopping
        List<String> cmd = commandLine(ph);
        if (cmd.isEmpty() && camelRunCmd.isEmpty()) {
            throw CliException.failure("Cannot restart: command line not available for PID " + pid);
        }

        stop(ph, displayName);
        BackgroundLog.remove(pid);
        // camel run is never stopped: when it runs on (such as camel shell) it keeps the directory of the run, and
        // the integration itself is relaunched
        Path relaunchDir = directory != null ? Path.of(directory) : null;
        if (!camelRunCmd.isEmpty()
                && StopProcess.awaitExit(camelRun.process().pid(), System.currentTimeMillis() + camelRunGrace)) {
            // it ended with the integration, and removed the directory of its run
            cmd = camelRunCmd;
            relaunchDir = camelRun.directory();
        } else if (cmd.isEmpty()) {
            // known only now, once the integration has stopped
            throw CliException.failure("Stopped Camel integration: " + displayName + " (PID: " + pid
                                       + "), but cannot restart it: its command line is not available, and its"
                                       + " camel run (PID: " + camelRun.process().pid() + ") keeps running");
        }

        // re-launch, with its output in a log file that stays (the path is printed)
        ProcessBuilder pb = new ProcessBuilder(cmd);
        if (relaunchDir != null) {
            pb.directory(relaunchDir.toFile());
        }
        BackgroundLog.Started run = BackgroundLog.start(pb);
        Process started = run.process();
        Path log = run.log();

        long integration = awaitStarted(started, displayName, log);
        if (integration != started.pid()) {
            // started by the relaunched camel run
            log = BackgroundLog.started(log, integration);
        }
        printer().println("Restarted Camel integration: " + displayName + " (PID: " + integration + ")");
        printer().println("Log: " + BackgroundLog.logOf(integration, log));
        return 0;
    }

    /**
     * The command line of the process: all of it, also where the JDK cuts a long one short (Linux).
     *
     * @return the command and its arguments, or empty when it is not known
     */
    private static List<String> commandLine(ProcessHandle ph) {
        List<String> cmd = ProcessHelper.commandLine(ph);
        if (cmd == null) {
            // a command line in one text, unless it was cut short: relaunched, its classpath would be broken
            String commandLine = ph.info().commandLine().orElse("");
            cmd = ProcessHelper.isCut(commandLine) ? List.of() : parseCommandLine(commandLine);
        }
        return cmd;
    }

    /**
     * The camel run that runs the integration with Camel Main, Quarkus or Spring Boot: it exported the project to a
     * directory of its run, and started the integration from there (with Maven, or with java -jar), so the integration
     * is one of its descendants. When it ends with the integration, it removes the directory, and the classes with it:
     * it is camel run that is relaunched then, which exports the project again.
     *
     * @param  integration the integration
     * @param  directory   the working directory of the integration: the one camel run runs in, or the directory of the
     *                     run (Quarkus in dev mode)
     * @return             the camel run, or null when no other process exported a project for the integration (such as
     *                     with the jbang runtime, where the integration is camel run itself, or a camel shell that runs
     *                     this restart)
     */
    static CamelRun findCamelRun(ProcessHandle integration, Path directory) {
        long self = ProcessHandle.current().pid();
        // the nearest one, as a farther one (such as camel shell) may run another run in the directory
        for (Optional<ProcessHandle> p = integration.parent(); p.isPresent(); p = p.get().parent()) {
            ProcessHandle ancestor = p.get();
            // not this process (camel restart in camel shell): it keeps the directory of its run, and cannot wait for
            // itself to end
            if (ancestor.pid() != self) {
                Path runDir = ProjectRunner.findRunDir(directory, List.of(ancestor.pid()));
                if (runDir != null) {
                    // the directory of the run is in the one camel run runs in
                    return new CamelRun(ancestor, runDir.getParent().getParent());
                }
            }
        }
        return null;
    }

    /**
     * The camel run of an integration, and the directory it runs in.
     */
    record CamelRun(ProcessHandle process, Path directory) {
    }

    /**
     * Stops the integration like camel stop does, and terminates it when it does not stop in time: the old one must be
     * gone before the new one starts.
     */
    private void stop(ProcessHandle ph, String displayName) {
        long pid = ph.pid();
        printer().println("Stopping Camel integration: " + displayName + " (PID: " + pid + ")");
        Path pidFile = CommandLineHelper.getCamelDir().resolve(Long.toString(pid));
        if (Files.exists(pidFile)) {
            PathUtils.deleteFile(pidFile);
        } else {
            ph.destroy();
        }
        if (StopProcess.awaitExit(pid, System.currentTimeMillis() + timeout)) {
            return;
        }
        printer().printWarn("Camel integration (PID: " + pid + ") did not stop within "
                            + TimeUtils.printDuration(timeout) + "; terminating it");
        ph.destroy();
        if (StopProcess.awaitExit(pid, System.currentTimeMillis() + 10000)) {
            return;
        }
        ph.destroyForcibly();
        if (!StopProcess.awaitExit(pid, System.currentTimeMillis() + 5000)) {
            throw CliException.timeout("Camel integration (PID: " + pid + ") did not stop, so it is not restarted");
        }
    }

    /**
     * Waits until the new integration has started: the relaunched process, or one it started, such as the integration
     * that a relaunched camel run starts with Maven.
     *
     * @return              the pid of the integration
     * @throws CliException with exit code 1 when it stopped right away, or 124 when it did not start in time (it is
     *                      left running)
     */
    private long awaitStarted(Process started, String displayName, Path log) throws Exception {
        long deadline = System.currentTimeMillis() + timeout;
        while (System.currentTimeMillis() < deadline) {
            if (!started.isAlive()) {
                printer().printDiagnostic(BackgroundLog.tail(log, 20));
                throw CliException.failure("Camel integration " + displayName + " stopped right after the restart (exit code "
                                           + started.exitValue() + "); the log is in " + log);
            }
            Optional<ProcessHandle> integration = Stream.concat(Stream.of(started.toHandle()), started.descendants())
                    .filter(p -> isStarted(loadStatus(p.pid())))
                    .findFirst();
            if (integration.isPresent()) {
                return integration.get().pid();
            }
            Thread.sleep(ProcessFinder.STATUS_POLL_INTERVAL);
        }
        throw CliException.timeout("Camel integration " + displayName + " (PID: " + started.pid() + ") did not start within "
                                   + TimeUtils.printDuration(timeout) + "; it is still starting, the log is in "
                                   + log);
    }

    private static boolean isStarted(JsonObject status) {
        return status != null && status.get("context") instanceof JsonObject context
                && context.getIntegerOrDefault("phase", 0) == STARTED;
    }

    /**
     * The arguments of a command line in one text (as Windows has it): a space separates them, except between quotes,
     * and a backslash is a character, except in front of a quote, where 2n backslashes are n backslashes and the quote
     * starts or ends a quoted part, and 2n + 1 backslashes are n backslashes and a quote character.
     */
    static List<String> parseCommandLine(String commandLine) {
        List<String> tokens = new ArrayList<>();
        StringBuilder current = new StringBuilder();
        boolean inQuotes = false;
        int length = commandLine.length();

        for (int i = 0; i < length; i++) {
            char c = commandLine.charAt(i);
            if (c == '\\') {
                int backslashes = 1;
                while (i + backslashes < length && commandLine.charAt(i + backslashes) == '\\') {
                    backslashes++;
                }
                if (i + backslashes < length && commandLine.charAt(i + backslashes) == '"') {
                    current.append("\\".repeat(backslashes / 2));
                    if (backslashes % 2 == 1) {
                        current.append('"');
                    } else {
                        inQuotes = !inQuotes;
                    }
                    // the quote too
                    i += backslashes;
                } else {
                    // such as in a Windows path
                    current.append("\\".repeat(backslashes));
                    i += backslashes - 1;
                }
            } else if (c == '"') {
                inQuotes = !inQuotes;
            } else if (c == ' ' && !inQuotes) {
                if (!current.isEmpty()) {
                    tokens.add(current.toString());
                    current.setLength(0);
                }
            } else {
                current.append(c);
            }
        }
        if (!current.isEmpty()) {
            tokens.add(current.toString());
        }
        return tokens;
    }
}
