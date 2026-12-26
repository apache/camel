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

package org.apache.camel.dsl.jbang.core.commands.test;

import java.io.IOException;
import java.io.PrintStream;
import java.io.Reader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Properties;
import java.util.Set;

import org.aesh.command.CommandException;
import org.aesh.command.CommandResult;
import org.aesh.command.invocation.CommandInvocation;
import org.aesh.command.option.Option;
import org.apache.camel.dsl.jbang.run.common.RuntimeUtil;
import org.apache.camel.util.FileUtil;
import org.apache.camel.util.json.Jsoner;
import org.citrusframework.jbang.cli.CitrusJBangMain;
import org.citrusframework.jbang.cli.Printer;
import org.citrusframework.jbang.cli.commands.Run;

/**
 * Adjusts the thread context class loader and configures logging for the duration of the Citrus test run so that Citrus
 * can resolve its resources. Ends the output with one line about the first failed test, and prints only the result as
 * JSON with --json (CAMEL-27522).
 */
public class TestRun extends Run {

    /** The file with the output of a run with --json, in the working directory of Citrus. */
    static final String JSON_RUN_LOG = "test-run.log";

    /**
     * The progress of a run with --json, as JSON lines (CAMEL-28438), in the working directory of Citrus: what a tool
     * that shows the run while it runs reads, instead of the log.
     */
    static final String JSON_RUN_PROGRESS = "test-run-progress.jsonl";

    /** The logging configuration of a run with --json, which logs to {@link #JSON_RUN_LOG}. */
    static final String JSON_RUN_LOGGING = "test-run-log4j2.properties";

    @Option(name = "json", hasValue = false,
            description = "Prints only the result as JSON: whether the tests passed, and for a failed test the action"
                          + " that failed, where it is in the test, its error and the first cause. The output of the"
                          + " run goes to a log file, and its progress to a file of JSON lines, which the JSON names")
    boolean jsonOutput;

    // the printer of the Citrus commands during a run with --json, which writes to the log file
    private Printer runPrinter;

    public TestRun(CitrusJBangMain citrus) {
        super(citrus);
    }

    @Override
    public CommandResult execute(CommandInvocation invocation) throws CommandException, InterruptedException {
        addProjectDependencies();
        return TestPlugin.withClassLoader(inv -> jsonOutput ? withoutBanner(() -> runJson(inv)) : runText(inv),
                invocation);
    }

    /**
     * Adds the run.deps of the jbang.properties beside the tests to the dependencies of the run, as --dep does: what
     * JBang did when it ran the tests, and the export does (CAMEL-27523). Only the libraries of the test itself, such
     * as the JDBC driver of a database the test fills: the Citrus modules are in the plugin, and the Camel dependencies
     * are those of the integration, which camel run resolves.
     */
    private void addProjectDependencies() {
        try {
            List<String> files = TestPlugin.readField(Run.class, "files", this);
            List<String> added = testDependencies(Path.of("").toAbsolutePath(), files);
            if (added.isEmpty()) {
                return;
            }
            List<String> dependencies = TestPlugin.readField(Run.class, "dependencies", this);
            List<String> all = new ArrayList<>(dependencies != null ? dependencies : List.of());
            for (String dependency : added) {
                if (!all.contains(dependency)) {
                    all.add(dependency);
                }
            }
            TestPlugin.writeField(Run.class, "dependencies", this, all);
        } catch (ReflectiveOperationException e) {
            // the run goes on with the dependencies of --dep
        }
    }

    /**
     * The run.deps of the jbang.properties in the directories of the tests (the working directory when no test is
     * given), without the Citrus and Camel artifacts.
     */
    static List<String> testDependencies(Path cwd, List<String> files) {
        Set<Path> dirs = new LinkedHashSet<>();
        if (files == null || files.isEmpty()) {
            dirs.add(cwd);
        } else {
            for (String file : files) {
                Path path = cwd.resolve(file).normalize();
                dirs.add(Files.isDirectory(path) ? path : path.getParent());
            }
        }
        List<String> answer = new ArrayList<>();
        for (Path dir : dirs) {
            Path props = dir != null ? dir.resolve("jbang.properties") : null;
            if (props == null || !Files.isRegularFile(props)) {
                continue;
            }
            Properties p = new Properties();
            try (Reader reader = Files.newBufferedReader(props, StandardCharsets.UTF_8)) {
                p.load(reader);
            } catch (IOException e) {
                continue;
            }
            for (String dependency : p.getProperty("run.deps", "").split(",")) {
                dependency = dependency.trim();
                if (!dependency.isEmpty() && !dependency.startsWith("org.citrusframework:")
                        && !dependency.startsWith("org.apache.camel") && !answer.contains(dependency)) {
                    answer.add(dependency);
                }
            }
        }
        return answer;
    }

    /** Whether Citrus prints its banner: the system property and environment variable of Citrus. */
    static final String PRINT_BANNER = "citrus.print.banner";
    static final String PRINT_BANNER_ENV = "CITRUS_PRINT_BANNER";

    @FunctionalInterface
    interface RunAction<T> {
        T run() throws CommandException, InterruptedException;
    }

    /**
     * Runs without the banner of Citrus, unless the user asks for it: in the log of a run with --json, which a person
     * or a model reads for why a test failed, it is a dozen lines of no use (CAMEL-28440).
     */
    static <T> T withoutBanner(RunAction<T> run) throws CommandException, InterruptedException {
        if (System.getProperty(PRINT_BANNER) != null || System.getenv(PRINT_BANNER_ENV) != null) {
            return run.run();
        }
        System.setProperty(PRINT_BANNER, "false");
        try {
            return run.run();
        } finally {
            // camel shell runs more commands in this JVM
            System.clearProperty(PRINT_BANNER);
        }
    }

    @Override
    protected Printer printer() {
        return runPrinter != null ? runPrinter : super.printer();
    }

    private CommandResult runText(CommandInvocation invocation) throws CommandException, InterruptedException {
        configureLogging(null);
        TestRunReport report = new TestRunReport();
        report.register();
        try {
            CommandResult result = super.execute(invocation);
            // at the end, after the summary of the test engine: the one line to read first
            String line = report.firstFailureLine();
            if (line != null) {
                printer().println(line);
            }
            return result;
        } finally {
            report.unregister();
        }
    }

    /**
     * Runs the tests with the output going to a log file in the working directory of Citrus (the console of the run,
     * its logging and the summary of the test engine), and prints only the result as JSON.
     */
    private CommandResult runJson(CommandInvocation invocation) throws CommandException, InterruptedException {
        Path log;
        Path logging;
        Path work;
        try {
            // no colours in a file
            TestPlugin.writeField(Run.class, "loggingColor", this, false);
            work = Path.of(CitrusJBangMain.Settings.getWorkDir()).toAbsolutePath();
            if (TestPlugin.<Boolean> readField(Run.class, "clear", this)) {
                // cleared now, or the run would remove the log file it writes to
                FileUtil.removeDir(work.toFile());
                TestPlugin.writeField(Run.class, "clear", this, false);
            }
            Files.createDirectories(work);
            log = work.resolve(JSON_RUN_LOG);
            // empty: the run and the logging both append to it
            Files.writeString(log, "");
            logging = Files.writeString(work.resolve(JSON_RUN_LOGGING), fileLogging(log));
        } catch (Exception e) {
            return printJson(new TestRunReport(), 1, "Cannot write the log of the run: " + e.getMessage(), null, 0);
        }

        TestRunReport report = new TestRunReport();
        try {
            report.progressTo(work.resolve(JSON_RUN_PROGRESS));
        } catch (Exception e) {
            // the progress is an aid: the run goes on without it
        }
        List<String> errors = new ArrayList<>();
        PrintStream out = System.out;
        PrintStream err = System.err;
        long start = System.nanoTime();
        int exitCode;
        try (PrintStream file = new PrintStream(
                Files.newOutputStream(log, StandardOpenOption.APPEND), true, StandardCharsets.UTF_8)) {
            // the test engine prints its summary on the console
            System.setOut(file);
            System.setErr(file);
            runPrinter = new LogPrinter(file, errors);
            report.register();
            // the logging keeps the console it had when it was configured: it logs to the file instead, also when
            // the logging was configured before in this JVM (camel shell, or the CLI that turned it off at startup)
            RuntimeUtil.newCommand();
            configureLogging(logging);
            try {
                exitCode = super.execute(invocation).isSuccess() ? 0 : 1;
            } catch (RuntimeException e) {
                e.printStackTrace(file);
                errors.add(TestRunReport.describe(e));
                exitCode = 1;
            }
        } catch (Exception e) {
            errors.add("Cannot write the log of the run: " + e.getMessage());
            exitCode = 1;
        } finally {
            System.setOut(out);
            System.setErr(err);
            runPrinter = null;
            report.unregister();
        }
        long millis = (System.nanoTime() - start) / 1_000_000;
        return printJson(report, exitCode, errors.isEmpty() ? null : errors.get(errors.size() - 1), log, millis);
    }

    /**
     * The logging of a run with --json: the logging of the CLI without colours, to the log file instead of the console.
     */
    static String fileLogging(Path log) {
        // a properties value: no backslashes of a Windows path
        String file = log.toAbsolutePath().toString().replace('\\', '/');
        return """
                appender.file.type = File
                appender.file.name = file
                appender.file.fileName = %s
                appender.file.append = true
                appender.file.layout.type = PatternLayout
                appender.file.layout.pattern = %%d{yyyy-MM-dd HH:mm:ss.SSS} %%5p %%pid --- [%%15.15t] %%-35.35c : %%m%%n
                rootLogger = INFO,file
                rootLogger.level = INFO
                # the Maven resolution of the Citrus modules of the test: of no use to find why a test failed
                logger.maven.name = org.citrusframework.jbang.cli.maven
                logger.maven.level = WARN
                logger.aether.name = org.eclipse.aether
                logger.aether.level = WARN
                """.formatted(file);
    }

    private CommandResult printJson(TestRunReport report, int exitCode, String error, Path log, long millis) {
        super.printer().println(Jsoner.serialize(report.toJson(exitCode, error, log, millis)));
        return exitCode == 0 ? CommandResult.SUCCESS : CommandResult.FAILURE;
    }

    /**
     * Reconfigure the existing Log4j2 context so that Citrus SLF4J log output appears on the console. Citrus's
     * LoggingSupport creates a separate named context that the SLF4J loggers do not use.
     */
    private void configureLogging(Path loggingConfig) {
        try {
            boolean logging = TestPlugin.readField(Run.class, "logging", this);
            boolean loggingColor = TestPlugin.readField(Run.class, "loggingColor", this);
            String loggingLevel = TestPlugin.readField(Run.class, "loggingLevel", this);

            if (logging) {
                RuntimeUtil.configureLog(loggingLevel, loggingColor, false, false, false,
                        loggingConfig != null ? loggingConfig.toString() : null, null);
            } else {
                RuntimeUtil.configureLog("off", false, false, false, false, null, null);
            }
        } catch (Exception e) {
            printer().printErr("Failed to configure logging for run command '%s': %s"
                    .formatted(e.getClass().getName(), e.getMessage()));
        }
    }

    /**
     * The printer of the Citrus commands during a run with --json: it writes to the log file, and keeps the errors,
     * such as a test file that does not exist, for the JSON.
     */
    private record LogPrinter(PrintStream file, List<String> errors) implements Printer {
        @Override
        public void println() {
            file.println();
        }

        @Override
        public void println(String line) {
            file.println(line);
        }

        @Override
        public void print(String output) {
            file.print(output);
        }

        @Override
        public void printf(String format, Object... args) {
            file.printf(format, args);
        }

        @Override
        public void printErr(String message) {
            file.println("ERROR: " + message);
            errors.add(message);
        }
    }
}
