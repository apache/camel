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
package org.apache.camel.dsl.jbang.core.commands;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.Reader;
import java.io.StringWriter;
import java.lang.reflect.Field;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicLong;
import java.util.concurrent.atomic.AtomicReference;
import java.util.stream.Collectors;

import org.aesh.command.CommandDefinition;
import org.aesh.command.option.Option;
import org.apache.camel.dsl.jbang.core.commands.action.MessageTableHelper;
import org.apache.camel.dsl.jbang.core.common.ActionClient;
import org.apache.camel.dsl.jbang.core.common.ActionClient.ActionResult;
import org.apache.camel.dsl.jbang.core.common.CamelCommandHelper;
import org.apache.camel.dsl.jbang.core.common.CliException;
import org.apache.camel.dsl.jbang.core.common.CliExitCode;
import org.apache.camel.dsl.jbang.core.common.CommandLineHelper;
import org.apache.camel.dsl.jbang.core.common.EnvironmentHelper;
import org.apache.camel.dsl.jbang.core.common.ProcessFinder;
import org.apache.camel.dsl.jbang.run.ProjectRunner;
import org.apache.camel.dsl.jbang.run.common.ChildProcess;
import org.apache.camel.dsl.jbang.run.common.MavenCommand;
import org.apache.camel.dsl.jbang.run.common.PathUtils;
import org.apache.camel.dsl.jbang.run.common.VersionHelper;
import org.apache.camel.main.KameletMain;
import org.apache.camel.support.LoggerHelper;
import org.apache.camel.tooling.maven.MavenGav;
import org.apache.camel.util.FileUtil;
import org.apache.camel.util.IOHelper;
import org.apache.camel.util.StringHelper;
import org.apache.camel.util.TimeUtils;
import org.apache.camel.util.URISupport;
import org.apache.camel.util.concurrent.ThreadHelper;
import org.apache.camel.util.json.JsonArray;
import org.apache.camel.util.json.JsonObject;
import org.apache.camel.util.json.Jsoner;
import org.apache.maven.model.Activation;
import org.apache.maven.model.Build;
import org.apache.maven.model.Dependency;
import org.apache.maven.model.Model;
import org.apache.maven.model.Plugin;
import org.apache.maven.model.PluginExecution;
import org.apache.maven.model.Profile;
import org.apache.maven.model.io.xpp3.MavenXpp3Reader;
import org.apache.maven.model.io.xpp3.MavenXpp3Writer;
import org.codehaus.plexus.util.xml.Xpp3Dom;
import org.jline.jansi.Ansi;
import org.jline.jansi.AnsiConsole;

@CommandDefinition(name = "debug", description = "Debug local Camel integration", generateHelp = true,
                   footer = {
                           "Examples:",
                           "  camel debug hello.java",
                           "  camel debug hello.yaml --breakpoint=myBreakpoint",
                           "  camel debug hello.yaml --templates=all",
                           "  camel debug hello.java --stop-on-exit=false" })
public class Debug extends Run {

    // how long a command to the debugger in the integration may wait until the integration took it
    private static final long DEBUG_COMMAND_TIMEOUT = 5000;

    @Option(name = "remote-attach", hasValue = false,
            description = "Attaches debugger remotely to an existing running Camel integration. (Add camel-cli-debug JAR to the existing Camel application and run before attaching this debugger)")
    boolean remoteAttach;

    @Option(name = "breakpoint",
            description = "To set breakpoint at the given node id (Multiple ids can be separated by comma). If no breakpoint is set, then the first route is automatic selected.")
    String breakpoint;

    @Option(name = "templates",
            description = "Which Kamelets and route templates to step into: custom (the ones of the integration, not the Kamelets of the Kamelet catalog), all or none (stepping runs a Kamelet as one step)",
            defaultValue = "custom")
    String templates = "custom";

    @Option(name = "output",
            description = "File to store the current message body (will override). This allows for manual inspecting the message later.")
    String output;

    @Option(name = "stop-on-exit", hasValue = false, description = "Whether to stop the running Camel on exit",
            defaultValue = "true")
    boolean stopOnExit = true;

    @Option(name = "log-lines", description = "Number of log lines to display on top of screen", defaultValue = "10")
    int logLines = 10;

    @Option(name = "timestamp", hasValue = false, description = "Print timestamp.", defaultValue = "true")
    boolean timestamp = true;

    @Option(name = "ago", hasValue = false, description = "Use ago instead of yyyy-MM-dd HH:mm:ss in timestamp.")
    boolean ago;

    @Option(name = "mask", hasValue = false,
            description = "Whether to mask endpoint URIs to avoid printing sensitive information such as password or access keys")
    boolean mask;

    @Option(name = "source", hasValue = false, description = "Prefer to display source filename/code instead of IDs")
    boolean source;

    @Option(name = "show-exchange-properties", hasValue = false, description = "Show exchange properties in debug messages",
            defaultValue = "false")
    boolean showExchangeProperties;

    @Option(name = "show-exchange-variables", hasValue = false, description = "Show exchange variables in debug messages",
            defaultValue = "true")
    boolean showExchangeVariables = true;

    @Option(name = "show-attachments", hasValue = false,
            description = "Show the metadata of the attachments (name, content type, file name and headers) in debug messages",
            defaultValue = "true")
    boolean showAttachments = true;

    @Option(name = "show-headers", hasValue = false, description = "Show message headers in debug messages",
            defaultValue = "true")
    boolean showHeaders = true;

    @Option(name = "show-body", hasValue = false, description = "Show message body in debug messages", defaultValue = "true")
    boolean showBody = true;

    @Option(name = "show-exception", hasValue = false, description = "Show exception and stacktrace for failed messages",
            defaultValue = "true")
    boolean showException = true;

    @Option(name = "pretty", hasValue = false, description = "Pretty print message body when using JSon or XML format")
    boolean pretty;

    private MessageTableHelper tableHelper;

    // state from spawned debugging process
    private Process spawnProcess;
    private InputStream spawnOutput;
    private InputStream spawnError;
    // the output of the spawned process, read all the time, so it never blocks on a full pipe
    private OutputTail logTail;
    private OutputTail errorTail;
    private final AtomicBoolean logUpdated = new AtomicBoolean();
    private SuspendedRow suspendedRow = new SuspendedRow();
    private final AtomicBoolean waitForUser = new AtomicBoolean();
    private final AtomicLong debugCounter = new AtomicLong();
    // the outcome of the last edit of the message, shown below the suspended message
    private volatile String editStatus;

    @Override
    public Integer doCall() throws Exception {
        // the debugger reads its commands from the terminal; skip the check in background mode
        if (!background) {
            requireInteractiveTerminal("camel debug");
        }
        if (background && remoteAttach) {
            throw CliException.usage("--background and --remote-attach are mutually exclusive");
        }
        if (!remoteAttach) {
            checkFilesExist();
            skipCitrusTests();
        }
        printConfigurationValues("Debugging integration with the following configuration:");

        Integer exit;
        if (remoteAttach) {
            exit = runRemoteAttach();
        } else {
            exit = runDebug();
        }
        if (exit != null && exit != 0) {
            return exit;
        }

        // in background mode, the integration runs as a detached child process; return immediately
        if (background) {
            return 0;
        }

        // to shut down debug process if ctrl + c
        if (stopOnExit) {
            installHangupInterceptor();
        }

        tableHelper = new MessageTableHelper();
        tableHelper.setPretty(pretty);
        tableHelper.setLoggingColor(loggingOptions.loggingColor);
        tableHelper.setShowExchangeProperties(showExchangeProperties);
        tableHelper.setShowExchangeVariables(showExchangeVariables);
        tableHelper.setShowAttachments(showAttachments);

        // read the output of the spawned process; also with --log-lines=0, so it does not block on a full pipe
        if (spawnOutput != null) {
            logTail = new OutputTail(100, () -> {
                if (logLines > 0) {
                    logUpdated.set(true);
                }
            }).start(spawnOutput, "ReadLog");
        }
        if (spawnError != null) {
            errorTail = new OutputTail(1000, null).start(spawnError, "ReadError");
        }

        final AtomicBoolean quit = new AtomicBoolean();

        // read CLI input from user
        Thread t2 = new Thread(() -> doRead(quit), "ReadCommand");
        t2.start();

        do {
            exit = doWatch();
            if (exit == 0) {
                // wait a little bit before loading again
                Thread.sleep(100);
            } else if (exit == -1) {
                // maybe failed on startup, so dump the last of its log and errors
                printTail(logTail);
                printTail(errorTail);
                return debugExitCode();
            }
        } while (exit == 0 && !quit.get());

        return 0;
    }

    // the debugged integration has ended: its exit code when it was spawned by this command
    private int debugExitCode() {
        if (spawnProcess != null && !spawnProcess.isAlive()) {
            return spawnProcess.exitValue();
        }
        return spawnPid == 0 ? CliExitCode.FAILURE : CliExitCode.OK;
    }

    private Integer runRemoteAttach() {
        // the running integration to attach to (exactly one, or exit 3)
        long pid = ProcessFinder.requireOne(name).pid();

        JsonObject root = new JsonObject();
        root.put("action", "cli-debug");
        root.put("command", "attach");
        if (breakpoint != null) {
            root.put("breakpoint", breakpoint);
        }
        ActionResult result;
        try {
            result = ActionClient.send(pid, root, DEBUG_COMMAND_TIMEOUT);
        } catch (IOException e) {
            printer().printErr("Cannot attach the debugger to PID " + pid + ": " + e.getMessage());
            return CliExitCode.FAILURE;
        }
        if (!result.isOk()) {
            printer().printErr("Cannot attach the debugger to PID " + pid + ": " + result.error());
            return result.exitCode();
        }

        // attach to this pid
        spawnPid = pid;
        logLines = 0; // no logging possible

        return 0;
    }

    // the process has ended: wait a little for the rest of its output, then print what is kept
    private void printTail(OutputTail tail) throws InterruptedException {
        if (tail == null) {
            return;
        }
        tail.awaitEnd(2000);
        for (String line : tail.lines()) {
            printer().println(line);
        }
    }

    private void doRead(AtomicBoolean quit) {
        do {
            String line = EnvironmentHelper.readLine();
            if (line != null) {
                line = line.trim();
                if ("q".equalsIgnoreCase(line) || "quit".equalsIgnoreCase(line) || "exit".equalsIgnoreCase(line)) {
                    quit.set(true);
                } else if ("e".equalsIgnoreCase(line) || "edit".equalsIgnoreCase(line)) {
                    // edit the message, and stay at the breakpoint
                    if (waitForUser.get()) {
                        editStatus = editMessage(suspendedRow);
                        // show the message again (as it is now)
                        debugCounter.decrementAndGet();
                        waitForUser.set(false);
                    }
                    continue;
                } else {
                    editStatus = null;
                    // continue breakpoint
                    if (suspendedRow != null) {
                        // step to exit because it was the last
                        if (suspendedRow.last) {
                            // we need to clear screen so fool by saying log is updated
                            logUpdated.set(true);
                        }
                    }
                    String cmd = "step";
                    int position = lineIsNumber(line);
                    if (line.equalsIgnoreCase("o") || line.equalsIgnoreCase("over")) {
                        cmd = "stepover";
                    } else if (line.equalsIgnoreCase("s") || line.equalsIgnoreCase("skip")) {
                        cmd = "skipover";
                    }
                    sendDebugCommand(spawnPid, cmd, null, position);
                }
                // user have pressed ENTER so continue
                waitForUser.set(false);
            }
        } while (!quit.get());
    }

    @Override
    protected int runSpringBoot() throws Exception {
        if (background) {
            throw CliException.usage("Debug Camel Spring Boot with --background is not supported");
        }
        return super.runSpringBoot();
    }

    @Override
    protected int runQuarkus() throws Exception {
        if (background) {
            throw CliException.usage("Debug Camel Quarkus with --background is not supported");
        }
        return super.runQuarkus();
    }

    @Override
    protected int runDebug(KameletMain main) throws Exception {
        File pom = new File("pom.xml");
        if (pom.isFile() && pom.exists()) {
            try (InputStream is = new FileInputStream(pom)) {
                String text = IOHelper.loadText(is);
                if (text.contains("camel-spring-boot-bom")) {
                    if (background) {
                        throw CliException.usage("Debug Camel Spring Boot with --background is not supported");
                    }
                    return doRunDebugSpringBoot(main);
                } else if (text.contains("org.apache.camel.quarkus")) {
                    if (background) {
                        throw CliException.usage("Debug Camel Quarkus with --background is not supported");
                    }
                    return doRunDebugQuarkus(main);
                }
            }
        }
        return doRunDebug(main);
    }

    private int doRunDebugSpringBoot(KameletMain main) throws Exception {
        Path pom = Paths.get("pom.xml");
        MavenXpp3Reader mavenReader = new MavenXpp3Reader();
        try (Reader reader = Files.newBufferedReader(pom)) {
            Model model = mavenReader.read(reader);

            // include camel-debug dependency
            Dependency d = new Dependency();
            d.setGroupId("org.apache.camel.springboot");
            d.setArtifactId("camel-debug-starter");
            model.getDependencies().add(d);
            d = new Dependency();
            d.setGroupId("org.apache.camel.springboot");
            d.setArtifactId("camel-cli-connector-starter");
            model.getDependencies().add(d);

            Profile mp = new Profile();
            model.addProfile(mp);
            mp.setId("camel-debug");
            Activation a = new Activation();
            a.setActiveByDefault(true);
            mp.setActivation(a);

            Build b = new Build();
            mp.setBuild(b);

            Plugin pi = new Plugin();
            b.addPlugin(pi);
            pi.setGroupId("org.springframework.boot");
            pi.setArtifactId("spring-boot-maven-plugin");
            pi.setVersion("${spring-boot-version}");
            PluginExecution pe = new PluginExecution();
            pe.addGoal("repackage");
            pi.addExecution(pe);
            Xpp3Dom cfg = new Xpp3Dom("finalName");
            cfg.setValue("camel-jbang-debug");
            Xpp3Dom root = new Xpp3Dom("configuration");
            root.addChild(cfg);
            pi.setConfiguration(root);

            MavenXpp3Writer w = new MavenXpp3Writer();
            FileOutputStream fos = new FileOutputStream("camel-jbang-debug-pom.xml", false);
            w.write(fos, model);
            IOHelper.close(fos);

            printer().println("Preparing Camel Spring Boot for debugging ...");

            // use maven wrapper if present
            String mvnw = MavenCommand.of(Path.of("."));
            // use maven to build the JAR and then run the JAR after-wards
            ProcessBuilder pb = new ProcessBuilder();
            pb.command(mvnw, "-Dmaven.test.skip", "--file", "camel-jbang-debug-pom.xml", "package", "spring-boot:repackage");
            pb.inheritIO();
            Process p = pb.start();

            boolean built = p.waitFor(120, TimeUnit.SECONDS);
            if (built && p.exitValue() != 0) {
                printer().printErr("Building Camel Spring Boot for debugging failed (exit code " + p.exitValue() + ")");
                return CliExitCode.FAILURE;
            }
            if (built) {
                AtomicReference<Process> processRef = new AtomicReference<>();
                // the process (and those it started) stops with this JVM, then the files of the run are removed
                ChildProcess.stopOnExit(processRef::get, () -> {
                    // only the directories of runs that are gone, not those of other runs in this directory
                    ProjectRunner.removeStaleRunDirs();
                    removeDir(CommandLineHelper.getWorkDir());
                    Files.deleteIfExists(Paths.get("camel-jbang-debug-pom.xml"));
                });

                // okay build is complete then run java
                pb = new ProcessBuilder();
                pb.command("java",
                        "-Dcamel.debug.enabled=true",
                        (breakpoint == null
                                ? "-Dcamel.debug.breakpoints=_all_routes_" : "-Dcamel.debug.breakpoints=" + breakpoint),
                        "-Dcamel.debug.loggingLevel=DEBUG",
                        "-Dcamel.debug.singleStepIncludeStartEnd=true",
                        "-Dcamel.debug.debugTemplates=" + templates,
                        loggingOptions.loggingColor
                                ? "-Dspring.output.ansi.enabled=ALWAYS" : "-Dspring.output.ansi.enabled=NEVER",
                        "-jar", "target/camel-jbang-debug.jar");

                p = pb.start();
                processRef.set(p);
                this.spawnOutput = p.getInputStream();
                this.spawnError = p.getErrorStream();
                this.spawnPid = p.pid();
                this.spawnProcess = p;
                printer().println("Debugging Camel Spring Boot integration: " + name + " with PID: " + p.pid());
            } else {
                printer().printErr("Timed out preparing Camel Spring Boot for debugging");
                this.spawnError = p.getErrorStream();
                this.spawnPid = p.pid();
                p.destroy();
                return CliExitCode.TIMEOUT;
            }
        }

        return 0;
    }

    private int doRunDebugQuarkus(KameletMain main) throws Exception {
        Path pom = Paths.get("pom.xml");
        MavenXpp3Reader mavenReader = new MavenXpp3Reader();
        try (Reader reader = Files.newBufferedReader(pom)) {
            Model model = mavenReader.read(reader);

            // include camel-debug dependency
            Dependency d = new Dependency();
            d.setGroupId("org.apache.camel.quarkus");
            d.setArtifactId("camel-quarkus-debug");
            model.getDependencies().add(d);
            d = new Dependency();
            d.setGroupId("org.apache.camel.quarkus");
            d.setArtifactId("camel-quarkus-cli-connector");
            model.getDependencies().add(d);

            Profile mp = new Profile();
            model.addProfile(mp);
            mp.setId("camel-debug");
            Activation a = new Activation();
            a.setActiveByDefault(true);
            mp.setActivation(a);

            Build b = new Build();
            mp.setBuild(b);

            MavenGav quarkusMavenPlugin = quarkusPlatform
                    .resolve(
                            camelVersion,
                            mavenResolver.downloader()::resolveArtifact,
                            mavenResolver.download(),
                            mavenResolver.fresh())
                    .quarkusMavenPlugin();
            Plugin pi = new Plugin();
            b.addPlugin(pi);
            pi.setGroupId(quarkusMavenPlugin.getGroupId());
            pi.setArtifactId(quarkusMavenPlugin.getArtifactId());
            pi.setVersion(quarkusMavenPlugin.getVersion());
            PluginExecution pe = new PluginExecution();
            pe.addGoal("build");
            pi.addExecution(pe);
            Xpp3Dom cfg = new Xpp3Dom("finalName");
            cfg.setValue("camel-jbang-debug");
            Xpp3Dom root = new Xpp3Dom("configuration");
            root.addChild(cfg);
            pi.setConfiguration(root);

            MavenXpp3Writer w = new MavenXpp3Writer();
            FileOutputStream fos = new FileOutputStream("camel-jbang-debug-pom.xml", false);
            w.write(fos, model);
            IOHelper.close(fos);

            printer().println("Preparing Camel Quarkus for debugging ...");

            // use maven wrapper if present
            String mvnw = MavenCommand.of(Path.of("."));
            // use maven to build the JAR and then run the JAR after-wards
            ProcessBuilder pb = new ProcessBuilder();
            pb.command(mvnw, "-Dmaven.test.skip", "--file", "camel-jbang-debug-pom.xml", "package", "quarkus:build");
            pb.inheritIO();
            Process p = pb.start();

            boolean built = p.waitFor(120, TimeUnit.SECONDS);
            if (built && p.exitValue() != 0) {
                printer().printErr("Building Camel Quarkus for debugging failed (exit code " + p.exitValue() + ")");
                return CliExitCode.FAILURE;
            }
            if (built) {
                AtomicReference<Process> processRef = new AtomicReference<>();
                // the process (and those it started) stops with this JVM, then the files of the run are removed
                ChildProcess.stopOnExit(processRef::get, () -> {
                    // only the directories of runs that are gone, not those of other runs in this directory
                    ProjectRunner.removeStaleRunDirs();
                    removeDir(CommandLineHelper.getWorkDir());
                    Files.deleteIfExists(Paths.get("camel-jbang-debug-pom.xml"));
                });

                // okay build is complete then run java
                pb = new ProcessBuilder();
                pb.command("java",
                        "-Dcamel.debug.enabled=true",
                        (breakpoint == null
                                ? "-Dcamel.debug.breakpoints=_all_routes_" : "-Dcamel.debug.breakpoints=" + breakpoint),
                        "-Dcamel.debug.loggingLevel=DEBUG",
                        "-Dcamel.debug.singleStepIncludeStartEnd=true",
                        "-Dcamel.debug.debugTemplates=" + templates,
                        "-Dcamel.main.sourceLocationEnabled=true",
                        "-jar", "target/quarkus-app/quarkus-run.jar");

                p = pb.start();
                processRef.set(p);
                this.spawnOutput = p.getInputStream();
                this.spawnError = p.getErrorStream();
                this.spawnPid = p.pid();
                this.spawnProcess = p;
                printer().println("Debugging Camel Quarkus integration: " + name + " with PID: " + p.pid());
            } else {
                printer().printErr("Timed out preparing Camel Quarkus for debugging");
                this.spawnError = p.getErrorStream();
                this.spawnPid = p.pid();
                p.destroy();
                return CliExitCode.TIMEOUT;
            }
        }

        return 0;
    }

    protected int doRunDebug(KameletMain main) throws Exception {
        List<String> cmds = new ArrayList<>(originalArgs());

        // debug should be run
        cmds.remove(0);
        cmds.add(0, "run");

        cmds = BackgroundWait.withoutBackgroundOptions(cmds);

        // remove args from debug that are not supported by run
        cmds = withoutDebugOnlyOptions(cmds);

        // enable light-weight debugger (not camel-debug JAR that is for IDEA/VSCode tooling with remote JMX)
        cmds.add("--prop=camel.debug.enabled=true");
        if (breakpoint == null) {
            cmds.add("--prop=camel.debug.breakpoints=_all_routes_");
        } else {
            cmds.add("--prop=camel.debug.breakpoints=" + breakpoint);
        }
        cmds.add("--prop=camel.debug.loggingLevel=DEBUG");
        cmds.add("--prop=camel.debug.singleStepIncludeStartEnd=true");
        cmds.add("--prop=camel.debug.debugTemplates=" + templates);

        RunHelper.addCamelCLICommand(cmds);

        ProcessBuilder pb = new ProcessBuilder();
        pb.command(cmds);
        markSpawned(pb);

        if (background) {
            return runBackgroundProcess(pb, "Camel Debug");
        }

        Process p = pb.start();
        this.spawnOutput = p.getInputStream();
        this.spawnError = p.getErrorStream();
        this.spawnPid = p.pid();
        this.spawnProcess = p;
        printer().println("Debugging Camel integration: " + name + " with PID: " + p.pid());
        return 0;
    }

    /**
     * The arguments for camel run: without the options that only camel debug has. Each goes by its exact name, with its
     * value (--breakpoint=tick, or --breakpoint tick).
     * <p>
     * CAMEL-26930: any argument that started with the name of a field went, such as --source-dir=... for the field
     * source. The value of --breakpoint tick stayed, and camel run took it for a file.
     */
    static List<String> withoutDebugOnlyOptions(List<String> args) {
        // only the options of Debug (not of its super classes), and whether they take a value
        Map<String, Boolean> options = new HashMap<>();
        for (Field field : Debug.class.getDeclaredFields()) {
            Option option = field.getAnnotation(Option.class);
            if (option != null) {
                options.put("--" + option.name(), option.hasValue());
                for (String alias : option.aliases()) {
                    options.put("--" + alias, option.hasValue());
                }
            }
        }
        List<String> answer = new ArrayList<>(args.size());
        for (int i = 0; i < args.size(); i++) {
            String arg = args.get(i);
            int eq = arg.indexOf('=');
            Boolean hasValue = options.get(eq > 0 ? arg.substring(0, eq) : arg);
            if (hasValue == null) {
                answer.add(arg);
            } else if (eq < 0 && hasValue && i + 1 < args.size() && !args.get(i + 1).startsWith("-")) {
                // its value
                i++;
            }
        }
        return answer;
    }

    protected int doWatch() {
        if (spawnPid == 0) {
            return -1;
        }

        // does the process still exists?
        ProcessHandle ph = ProcessHandle.of(spawnPid).orElse(null);
        if (ph == null || !ph.isAlive()) {
            return -1;
        }

        // suspended and waiting to continue
        if (waitForUser.get()) {
            return 0;
        }

        // buffer before writing to screen
        StringWriter sw = new StringWriter();

        if (logLines > 0) {
            // log last 10 lines
            List<String> logBuffer = logTail != null ? logTail.lines() : List.of();
            int start = Math.max(logBuffer.size() - logLines, 0);
            for (int i = start; i < start + logLines; i++) {
                String line = "";
                if (i < logBuffer.size()) {
                    line = logBuffer.get(i);
                }
                sw.write(line);
                sw.write(System.lineSeparator());
            }
        }
        printDebugStatus(spawnPid, sw);

        return 0;
    }

    /**
     * Sends a command, such as step, to the debugger in the integration, and waits until the integration took it. The
     * command goes in a file of its own (Camel 4.21 or later), so that another client of the integration cannot
     * overwrite it before the integration read it.
     *
     * @return whether the integration took the command
     */
    static boolean sendDebugCommand(long pid, String command, String breakpoint, int position) {
        JsonObject root = new JsonObject();
        root.put("action", "debug");
        if (command != null) {
            root.put("command", command);
        }
        if (breakpoint != null) {
            root.put("breakpoint", breakpoint);
        }
        if (position > 0) {
            root.put("position", position);
        }
        try {
            return ActionClient.send(pid, root, DEBUG_COMMAND_TIMEOUT).isOk();
        } catch (IOException e) {
            return false;
        }
    }

    private static boolean isStepOverSupported(String version) {
        // step-over is Camel 4.8.3 or 4.10 or better (not in 4.9)
        if ("4.9.0".equals(version)) {
            return false;
        }
        return version == null || VersionHelper.isGE(version, "4.8.3");
    }

    private static boolean isEditSupported(String version) {
        // the debug console can change the suspended message from Camel 4.25 (CAMEL-22358)
        return version == null || VersionHelper.isGE(version, "4.25.0");
    }

    /**
     * Opens the headers, variables, exchange properties and body of the suspended message in an editor, and sends the
     * changes to the debugger.
     *
     * @return what happened, to show below the message
     */
    private String editMessage(SuspendedRow row) {
        if (row == null || row.editMessage == null || row.nodeId == null) {
            return "There is no suspended message to edit.";
        }
        if (!isEditSupported(row.version)) {
            return "Editing the message needs Camel 4.25 or newer in the integration.";
        }
        if (EnvironmentHelper.getActiveTerminal() != null) {
            return "Editing the message is not possible in camel shell: run camel debug in a terminal of its own.";
        }
        DebugMessageEdit edit = new DebugMessageEdit(row.editMessage);
        String text = edit.toText(row.nodeId, row.routeId);
        Path file = null;
        try {
            // only the current user can read it (the message may have secrets)
            file = Files.createTempFile("camel-debug-", ".txt");
            Files.writeString(file, text);
            String problem = openEditor(file);
            if (problem != null) {
                return problem + " The message is not changed.";
            }
            String edited = Files.readString(file);
            if (edited.equals(text)) {
                return "The message is not changed.";
            }
            List<DebugMessageEdit.Change> changes = edit.changes(edited);
            if (changes.isEmpty()) {
                return "The message is not changed.";
            }
            for (DebugMessageEdit.Change change : changes) {
                String error = sendEditCommand(spawnPid, row.nodeId, change);
                if (error != null) {
                    return "Cannot change the " + change.what() + ": " + error;
                }
            }
            return changes.size() == 1
                    ? "The message is changed (1 change)."
                    : "The message is changed (" + changes.size() + " changes).";
        } catch (IllegalArgumentException e) {
            return "The message is not changed: " + e.getMessage();
        } catch (IOException e) {
            return "Cannot edit the message: " + e.getMessage();
        } finally {
            if (file != null) {
                FileUtil.deleteFile(file.toFile());
            }
        }
    }

    /**
     * Opens the file in the editor of the user ($VISUAL, $EDITOR, or else nano, and notepad on Windows), and waits
     * until it is closed.
     *
     * @return why the file could not be edited, or null when it was
     */
    private static String openEditor(Path file) {
        String editor = System.getenv("VISUAL");
        if (editor == null || editor.isBlank()) {
            editor = System.getenv("EDITOR");
        }
        if (editor == null || editor.isBlank()) {
            editor = FileUtil.isWindows() ? "notepad" : "nano";
        }
        List<String> cmd = new ArrayList<>(List.of(editor.trim().split("\\s+")));
        cmd.add(file.toString());
        try {
            Process p = new ProcessBuilder(cmd).inheritIO().start();
            int code = p.waitFor();
            if (code != 0) {
                return "The editor " + editor + " ended with exit code " + code + ".";
            }
            return null;
        } catch (IOException e) {
            return "Cannot start the editor " + editor + " (set the EDITOR environment variable): " + e.getMessage();
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return "The editor was interrupted.";
        }
    }

    /**
     * Sends a change of the suspended message to the debugger.
     *
     * @return why the change failed, or null when it went well
     */
    static String sendEditCommand(long pid, String nodeId, DebugMessageEdit.Change change) {
        JsonObject root = new JsonObject();
        root.put("action", "debug");
        root.put("command", change.command());
        root.put("breakpoint", nodeId);
        if (change.name() != null) {
            root.put("name", change.name());
        }
        if (change.value() != null) {
            root.put("value", change.value());
        }
        if (change.type() != null) {
            root.put("type", change.type());
        }
        try {
            ActionResult result = ActionClient.send(pid, root, DEBUG_COMMAND_TIMEOUT);
            return result.isOk() ? null : result.error();
        } catch (IOException e) {
            return e.getMessage();
        }
    }

    private static boolean isSkipOverSupported(String version) {
        // skip-over is Camel 4.14 or better
        return version == null || VersionHelper.isGE(version, "4.14.0");
    }

    private void printDebugStatus(long pid, StringWriter buffer) {
        JsonObject jo = loadDebug(pid);
        if (jo != null) {
            List<SuspendedRow> rows = new ArrayList<>();

            // only read if expecting new data
            long cnt = jo.getLongOrDefault("debugCounter", 0);
            String version = jo.getString("version");
            // clip -SNAPSHOT from version
            if (version != null && version.endsWith("-SNAPSHOT")) {
                version = version.substring(0, version.length() - 9);
            }
            if (cnt > debugCounter.get()) {
                JsonArray arr = jo.getCollection("suspended");
                if (arr != null) {

                    if (arr.size() > 1) {
                        printer().println(
                                "WARN: Multiple suspended breakpoints is not supported (You can use --breakpoint option to specify a starting breakpoint)");
                        return;
                    }

                    for (Object o : arr) {
                        SuspendedRow row = new SuspendedRow();
                        row.pid = String.valueOf(pid);
                        row.version = version;
                        jo = (JsonObject) o;
                        row.uid = jo.getLong("uid");
                        row.first = jo.getBoolean("first");
                        row.last = jo.getBoolean("last");
                        row.location = jo.getString("location");
                        row.routeId = jo.getString("routeId");
                        row.nodeId = jo.getString("nodeId");
                        if ("aggregate".equals(jo.getString("nodeShortName"))) {
                            row.aggregate = new JsonObject();
                            row.aggregate.put("nodeLabel", jo.getString("nodeLabel"));
                        }
                        String uri = jo.getString("endpointUri");
                        if (uri != null) {
                            row.endpoint = new JsonObject();
                            if (mask) {
                                uri = URISupport.sanitizeUri(uri);
                            }
                            row.endpoint.put("endpoint", uri);
                        }
                        JsonObject es = jo.getMap("endpointService");
                        if (es != null) {
                            row.endpointService = es;
                        }
                        Long ts = jo.getLong("timestamp");
                        if (ts != null) {
                            row.timestamp = ts;
                        }
                        row.elapsed = jo.getLong("elapsed");
                        row.failed = jo.getBoolean("failed");
                        row.done = jo.getBoolean("done");
                        row.threadName = jo.getString("threadName");
                        row.message = jo.getMap("message");
                        // all of the message, also the parts that are not shown, to edit it
                        row.editMessage = row.message != null ? new JsonObject(row.message) : null;
                        row.exception = jo.getMap("exception");
                        row.exchangeId = row.message.getString("exchangeId");
                        row.exchangePattern = row.message.getString("exchangePattern");
                        // we should exchangeId/pattern elsewhere
                        row.message.remove("exchangeId");
                        row.message.remove("exchangePattern");
                        if (!showExchangeVariables) {
                            row.message.remove("exchangeVariables");
                        }
                        if (!showAttachments) {
                            row.message.remove("attachments");
                        }
                        if (!showExchangeProperties) {
                            row.message.remove("exchangeProperties");
                        }
                        if (!showHeaders) {
                            row.message.remove("headers");
                        }
                        if (!showBody) {
                            row.message.remove("body");
                        }
                        if (!showException) {
                            row.exception = null;
                        }
                        List<JsonObject> lines = jo.getCollection("code");
                        if (lines != null) {
                            for (JsonObject line : lines) {
                                Code code = new Code();
                                code.line = line.getInteger("line");
                                code.match = line.getBooleanOrDefault("match", false);
                                code.code = line.getString("code");
                                row.code.add(code);
                            }
                        }
                        lines = jo.getCollection("history");
                        if (lines != null) {
                            for (JsonObject line : lines) {
                                // only include if accepted for debugging
                                boolean accept = line.getBooleanOrDefault("acceptDebugger", true);
                                if (accept) {
                                    History history = new History();
                                    history.index = line.getIntegerOrDefault("index", 0);
                                    history.routeId = line.getString("routeId");
                                    history.nodeId = line.getString("nodeId");
                                    history.nodeShortName = line.getString("nodeShortName");
                                    history.nodeLabel = line.getString("nodeLabel");
                                    history.level = line.getIntegerOrDefault("level", 0);
                                    history.elapsed = line.getLongOrDefault("elapsed", 0);
                                    history.skipOver = line.getBooleanOrDefault("skipOver", false);
                                    history.location = line.getString("location");
                                    history.line = line.getIntegerOrDefault("line", -1);
                                    history.code = line.getString("code");
                                    row.history.add(history);
                                }
                            }
                        }
                        rows.add(row);
                    }
                }
            }

            // if no suspended breakpoint and no updated logs then do not refresh screen
            if (rows.isEmpty() && !logUpdated.get()) {
                return;
            }

            logUpdated.set(false);

            // okay there is some updates to the screen, so redraw
            clearScreen();
            // top header
            printer().println(buffer.toString());
            // suspended breakpoints
            for (SuspendedRow row : rows) {
                printSourceAndHistory(row);
                printSuspendedRow(row);
                this.suspendedRow = row;
                // suspended so wait for user and remember position
                this.debugCounter.set(cnt);
                this.waitForUser.set(true);
            }
            if (this.waitForUser.get()) {
                boolean first = this.suspendedRow != null && this.suspendedRow.first;
                boolean last = this.suspendedRow != null && this.suspendedRow.last;
                // save current message to file
                if (output != null && this.suspendedRow != null) {
                    JsonObject j = this.suspendedRow.message;
                    if (j != null) {
                        j = j.getMap("body");
                        if (j != null) {
                            String b = j.getString("value");
                            if (b != null) {
                                b = CamelCommandHelper.valueAsStringPretty(b, false);
                                try {
                                    Path f = Path.of(output);
                                    Files.writeString(f, b);
                                } catch (IOException e) {
                                    // ignore
                                }
                            }
                        }
                    }
                }

                String edit = isEditSupported(version) ? ", e = edit message" : "";
                String msg;
                if (!last && !first && isSkipOverSupported(version)) {
                    msg = "    Breakpoint suspended (i = step into (default), o = step over, s = skip over, N = step to index"
                          + edit + "). Press ENTER to continue (q = quit).";
                } else if (!last && !first && isStepOverSupported(version)) {
                    msg = "    Breakpoint suspended (i = step into (default), o = step over" + edit
                          + "). Press ENTER to continue (q = quit).";
                } else if (!edit.isEmpty()) {
                    msg = "    Breakpoint suspended (e = edit message). Press ENTER to continue (q = quit).";
                } else {
                    msg = "    Breakpoint suspended. Press ENTER to continue (q = quit).";
                }
                if (loggingOptions.loggingColor) {
                    AnsiConsole.out().println(Ansi.ansi().a(Ansi.Attribute.INTENSITY_BOLD).a(msg).reset());
                } else {
                    printer().println(msg);
                }
                String status = editStatus;
                if (status != null) {
                    printer().println("    " + status);
                }
                printer().println();
            }
        }
    }

    private void printSourceAndHistory(SuspendedRow row) {
        List<Panel> panel = new ArrayList<>();
        if (!row.code.isEmpty()) {
            String loc = StringHelper.beforeLast(row.location, ":", row.location);
            if (loc != null && loc.length() < 72) {
                loc = loc + " ".repeat(72 - loc.length());
            } else {
                loc = "";
            }
            panel.add(Panel.withCode("Source: " + loc).andHistory("History"));
            panel.add(Panel.withCode("-".repeat(80))
                    .andHistory("-".repeat(90)));

            for (int i = 0; i < row.code.size(); i++) {
                Code code = row.code.get(i);
                String c = Jsoner.unescape(code.code);
                String arrow = "    ";
                if (code.match) {
                    if (row.first) {
                        arrow = "*-->";
                    } else if (row.last) {
                        arrow = "<--*";
                    } else {
                        arrow = "--->";
                    }
                }
                String msg = String.format("%4d: %s %s", code.line, arrow, c);
                if (msg.length() > 80) {
                    msg = msg.substring(0, 80);
                }
                int length = msg.length();
                if (loggingOptions.loggingColor && code.match) {
                    Ansi.Color col = Ansi.Color.BLUE;
                    Ansi.Attribute it = Ansi.Attribute.INTENSITY_BOLD;
                    if (row.failed && row.last) {
                        col = Ansi.Color.RED;
                    } else if (row.last) {
                        col = Ansi.Color.GREEN;
                    }
                    // need to fill out entire line, so fill in spaces
                    if (length < 80) {
                        String extra = " ".repeat(80 - length);
                        msg = msg + extra;
                        length = 80;
                    }
                    msg = Ansi.ansi().bg(col).a(it).a(msg).reset().toString();
                } else {
                    // need to fill out entire line, so fill in spaces
                    if (length < 80) {
                        String extra = " ".repeat(80 - length);
                        msg = msg + extra;
                        length = 80;
                    }
                }
                panel.add(Panel.withCode(msg, length));
            }
            for (int i = row.code.size(); i < 11; i++) {
                // empty lines so source code has same height
                panel.add(Panel.withCode(" ".repeat(80)));
            }
        }
        if (!row.history.isEmpty()) {
            if (row.history.size() > (panel.size() - 4)) {
                // cut to only what we can display
                int pos = row.history.size() - (panel.size() - 4);
                if (row.history.size() > pos) {
                    row.history = row.history.subList(pos, row.history.size());
                }
            }
            for (int i = 2; panel.size() > 2 && i < 11; i++) {
                Panel p = panel.get(i);
                if (row.history.size() > (i - 2)) {
                    History h = row.history.get(i - 2);

                    // from camel 4.7 onwards then message history include current line as well
                    // so the history panel needs to output a bit different in this situation
                    boolean top = false;
                    if (row.version != null && VersionHelper.isGE(row.version, "4.7.0")) {
                        top = h == row.history.get(row.history.size() - 1);
                    }

                    String ids;
                    if (source) {
                        ids = locationAndLine(h.location, h.line);
                    } else {
                        ids = h.routeId + "/" + h.nodeId;
                    }
                    if (ids.length() > 30) {
                        ids = ids.substring(ids.length() - 30);
                    }

                    ids = String.format("%-30.30s", ids);
                    if (loggingOptions.loggingColor) {
                        ids = Ansi.ansi().fgCyan().a(ids).reset().toString();
                    }
                    long e = i == 2 ? 0 : h.elapsed; // the pseudo from should have 0 as elapsed
                    String elapsed = "(" + e + "ms)";
                    if (h.skipOver) {
                        elapsed = "(skipped)";
                    }

                    String c = "";
                    if (source && h.code != null) {
                        c = Jsoner.unescape(h.code);
                        c = c.trim();
                    } else {
                        c = Jsoner.escape(h.nodeLabel);
                        c = c.trim();
                    }
                    // pad with level
                    String pad = StringHelper.padString(h.level);
                    c = pad + c;

                    String fids = String.format("%-30.30s", ids);
                    String msg;
                    if (top && !row.last) {
                        msg = String.format("%2d %10.10s %s %4d:   %s", h.index, "--->", fids, h.line, c);
                    } else {
                        msg = String.format("%2d %10.10s %s %4d:   %s", h.index, elapsed, fids, h.line, c);
                    }
                    int len = msg.length();
                    if (loggingOptions.loggingColor) {
                        fids = String.format("%-30.30s", ids);
                        fids = Ansi.ansi().fgCyan().a(fids).reset().toString();
                        if (top && !row.last) {
                            msg = String.format("%2d %10.10s %s %4d:   %s", h.index, "--->", fids, h.line, c);
                        } else {
                            msg = String.format("%2d %10.10s %s %4d:   %s", h.index, elapsed, fids, h.line, c);
                        }
                    }

                    p.history = msg;
                    p.historyLength = len;
                }
            }
        }

        // the ascii-table does not work well with color cells (https://github.com/freva/ascii-table/issues/26)
        for (Panel p : panel) {
            String c = p.code;
            String h = p.history;
            int len = p.historyLength;
            if (len > 90) {
                h = h.substring(0, 90);
            }
            String line = c + "    " + h;
            printer().println(line);
        }
    }

    private void printSuspendedRow(SuspendedRow row) {
        if (timestamp) {
            String ts;
            if (ago) {
                ts = String.format("%12s", TimeUtils.printSince(row.timestamp) + " ago");
            } else {
                SimpleDateFormat sdf = new SimpleDateFormat("yyyy-MM-dd HH:mm:ss.SSS");
                ts = sdf.format(new Date(row.timestamp));
            }
            if (loggingOptions.loggingColor) {
                AnsiConsole.out().print(Ansi.ansi().fgBrightDefault().a(Ansi.Attribute.INTENSITY_FAINT).a(ts).reset());
            } else {
                printer().print(ts);
            }
            printer().print("  ");
        }
        // pid
        String p = String.format("%5.5s", row.pid);
        if (loggingOptions.loggingColor) {
            AnsiConsole.out().print(Ansi.ansi().fgMagenta().a(p).reset());
            AnsiConsole.out().print(Ansi.ansi().fgBrightDefault().a(Ansi.Attribute.INTENSITY_FAINT).a(" --- ").reset());
        } else {
            printer().print(p);
            printer().print(" --- ");
        }
        // thread name
        String tn = row.threadName;
        if (tn.length() > 25) {
            tn = tn.substring(tn.length() - 25);
        }
        tn = String.format("[%25.25s]", tn);
        if (loggingOptions.loggingColor) {
            AnsiConsole.out().print(Ansi.ansi().fgBrightDefault().a(Ansi.Attribute.INTENSITY_FAINT).a(tn).reset());
        } else {
            printer().print(tn);
        }
        printer().print(" ");
        // node ids or source location
        String ids;
        if (source) {
            ids = locationAndLine(row.location, -1);
        } else {
            ids = row.routeId + "/" + getId(row);
        }
        if (ids.length() > 40) {
            ids = ids.substring(ids.length() - 40);
        }
        ids = String.format("%40.40s", ids);
        if (loggingOptions.loggingColor) {
            AnsiConsole.out().print(Ansi.ansi().fgCyan().a(ids).reset());
        } else {
            printer().print(ids);
        }
        printer().print(" : ");
        // uuid
        String u = String.format("%5.5s", row.uid);
        if (loggingOptions.loggingColor) {
            AnsiConsole.out().print(Ansi.ansi().fgMagenta().a(u).reset());
        } else {
            printer().print(u);
        }
        printer().print(" - ");
        // status
        printer().print(getStatus(row));
        // elapsed
        String e = getElapsed(row);
        if (e != null) {
            if (loggingOptions.loggingColor) {
                AnsiConsole.out().print(Ansi.ansi().fgBrightDefault().a(" (" + e + ")").reset());
            } else {
                printer().print("(" + e + ")");
            }
        }
        printer().println();
        printer().println(getDataAsTable(row));
        printer().println();
    }

    private static String locationAndLine(String loc, int line) {
        // shorten path as there is no much space (there are no scheme as add fake)
        loc = LoggerHelper.sourceNameOnly("file:" + FileUtil.stripPath(loc));
        return line == -1 ? loc : loc + ":" + line;
    }

    private void clearScreen() {
        AnsiConsole.out().print(Ansi.ansi().eraseScreen().cursor(1, 1));
    }

    private void handleHangup() {
        if (spawnPid > 0) {
            Path pidPath = CommandLineHelper.getCamelDir().resolve(Long.toString(spawnPid));
            if (Files.exists(pidPath)) {
                printer().println("Shutting down Camel integration (PID: " + spawnPid + ")");
                PathUtils.deleteFile(pidPath);
            }
        }
    }

    private void installHangupInterceptor() {
        Thread task = new Thread(this::handleHangup);
        task.setName(ThreadHelper.resolveThreadName(null, "CamelHangupInterceptor"));
        Runtime.getRuntime().addShutdownHook(task);
    }

    JsonObject loadDebug(long pid) {
        try {
            Path p = getDebugFile(Long.toString(pid));
            if (p != null && Files.exists(p)) {
                String text = Files.readString(p);
                return (JsonObject) Jsoner.deserialize(text);
            }
        } catch (Exception e) {
            // ignore
        }
        return null;
    }

    private String getDataAsTable(SuspendedRow r) {
        return tableHelper.getDataAsTable(r.exchangeId, r.exchangePattern, r.aggregate, r.endpoint, r.endpointService,
                r.message,
                r.exception);
    }

    private String getStatus(SuspendedRow r) {
        boolean remote = r.endpoint != null && r.endpoint.getBooleanOrDefault("remote", false);

        if (r.first) {
            String s = "Created";
            if (loggingOptions.loggingColor) {
                return Ansi.ansi().fg(Ansi.Color.GREEN).a(s).reset().toString();
            } else {
                return s;
            }
        } else if (r.last) {
            String done = r.exception != null
                    ? "Completed (exception)" : r.failed ? "Completed (failed)" : "Completed (success)";
            if (loggingOptions.loggingColor) {
                return Ansi.ansi().fg(r.failed ? Ansi.Color.RED : Ansi.Color.GREEN).a(done).reset().toString();
            } else {
                return done;
            }
        }
        if (!r.done) {
            if (loggingOptions.loggingColor) {
                return Ansi.ansi().fg(Ansi.Color.BLUE).a("Breakpoint").reset().toString();
            } else {
                return "Breakpoint";
            }
        } else if (r.failed) {
            String fail = r.exception != null ? "Exception" : "Failed";
            if (loggingOptions.loggingColor) {
                return Ansi.ansi().fg(Ansi.Color.RED).a(fail).reset().toString();
            } else {
                return fail;
            }
        } else {
            String s = remote ? "Sent" : "Processed";
            if (loggingOptions.loggingColor) {
                return Ansi.ansi().fg(Ansi.Color.GREEN).a(s).reset().toString();
            } else {
                return s;
            }
        }
    }

    private String getId(SuspendedRow r) {
        if (r.first) {
            return "*-->";
        } else if (r.last) {
            return "*<--";
        } else {
            return r.nodeId;
        }
    }

    private String getElapsed(SuspendedRow r) {
        if (!r.first) {
            return TimeUtils.printDuration(r.elapsed, true);
        }
        return null;
    }

    private static int lineIsNumber(String line) {
        try {
            return Integer.parseInt(line);
        } catch (Exception e) {
            return 0;
        }
    }

    private static class SuspendedRow {
        String pid;
        String version;
        boolean first;
        boolean last;
        long uid;
        String exchangeId;
        String exchangePattern;
        String threadName;
        String location;
        String routeId;
        String nodeId;
        long timestamp;
        long elapsed;
        boolean done;
        boolean failed;
        JsonObject aggregate;
        JsonObject endpoint;
        JsonObject endpointService;
        JsonObject message;
        JsonObject editMessage;
        JsonObject exception;
        List<Code> code = new ArrayList<>();
        List<History> history = new ArrayList<>();
    }

    private static class Code {
        int line;
        String code;
        boolean match;
    }

    private static class History {
        int index;
        String routeId;
        String nodeId;
        String nodeShortName;
        String nodeLabel;
        int level;
        long elapsed;
        boolean skipOver;
        String location;
        int line;
        String code;
    }

    private static class Panel {
        String code = "";
        String history = "";
        int codeLength;
        int historyLength;

        static Panel withCode(String code) {
            return withCode(code, code.length());
        }

        static Panel withCode(String code, int length) {
            Panel p = new Panel();
            p.code = code;
            p.codeLength = length;
            return p;
        }

        Panel andHistory(String history) {
            return andHistory(history, history.length());
        }

        Panel andHistory(String history, int length) {
            this.history = history;
            this.historyLength = length;
            return this;
        }

    }

    List<Long> findPids(String name) {
        // the running integrations that match the name or pid (see ProcessFinder)
        return ProcessFinder.find(name).stream().map(ProcessFinder.CamelProcess::pid)
                .collect(Collectors.toCollection(ArrayList::new));
    }

    JsonObject loadStatus(long pid) {
        try {
            Path f = getStatusFile(Long.toString(pid));
            if (f != null && Files.exists(f)) {
                String text = Files.readString(f);
                return (JsonObject) Jsoner.deserialize(text);
            }
        } catch (Exception e) {
            // ignore
        }
        return null;
    }

}
