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
package org.apache.camel.dsl.jbang.run;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.text.ParseException;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Predicate;
import java.util.regex.Pattern;
import java.util.stream.Collectors;
import java.util.stream.Stream;

import jdk.jfr.Configuration;
import jdk.jfr.Recording;
import org.apache.camel.CamelContext;
import org.apache.camel.dsl.jbang.run.common.ExportHelper;
import org.apache.camel.dsl.jbang.run.common.PreviousRun;
import org.apache.camel.dsl.jbang.run.common.Printer;
import org.apache.camel.main.KameletMain;
import org.apache.camel.util.FileUtil;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * An integration that runs in this JVM: the Camel Main of a run with the jbang runtime. It runs in the thread that
 * waits for it ({@link #waitFor()}), as camel run does.
 */
final class KameletMainIntegration implements RunningIntegration {

    private static final Logger LOG = LoggerFactory.getLogger(KameletMainIntegration.class);

    /**
     * How deep the hint about .yml files looks into the source folder: the folder and two levels of subfolders, such as
     * routes/orders/order.yml. It only names a few files the run did not load, so it does not walk a large tree.
     */
    private static final int YML_HINT_DEPTH = 3;

    /** The code of a Java source without comments, strings, text blocks and characters, which declare nothing. */
    private static final Pattern NOT_CODE = Pattern.compile(
            "//[^\\n]*|/\\*.*?\\*/|\"\"\"(\\\\.|[^\\\\])*?\"\"\"|\"(\\\\.|[^\"\\\\\\n])*\"|'(\\\\.|[^'\\\\\\n])*'",
            Pattern.DOTALL);
    /** A main method: with String[], String... or String x[] args, or the main() of a compact source file. */
    private static final Pattern MAIN_METHOD = Pattern.compile(
            "\\bvoid\\s+main\\s*\\(\\s*(?:(?:final\\s+)?String\\s*(?:(?:\\[\\s*]|\\.\\.\\.)\\s*\\w+|\\s\\w+\\s*\\[\\s*])\\s*)?\\)");
    /** A class that extends RouteBuilder or EndpointRouteBuilder, which camel run loads. */
    private static final Pattern ROUTE_BUILDER = Pattern.compile("\\bextends\\s+(?:[\\w.]+\\.)?(?:Endpoint)?RouteBuilder\\b");
    /** Larger Java sources are not read for the hint about main methods. */
    private static final long MAIN_HINT_MAX_SIZE = 1024 * 1024;

    /**
     * The exit code of a run that failed, such as one without routes: CliExitCode.FAILURE of camel-jbang-core.
     */
    static final int FAILURE = 1;

    private final KameletMain main;
    private final RunRequest request;
    private final RunContext context;
    private final Printer printer;
    private Recording recording;
    private PreviousRun.Keeper previousLog;
    private boolean ended;
    private volatile boolean stopped;

    KameletMainIntegration(KameletMain main, RunRequest request, RunContext context) {
        this.main = main;
        this.request = request;
        this.context = context;
        this.printer = context.getPrinter();
    }

    /**
     * Starts Camel.
     *
     * @return this integration, or a run that ended (no routes, or a route that did not load with
     *         {@link RunRequest#ignoreLoadingError})
     */
    RunningIntegration start() throws Exception {
        recording = startJfrRecording();
        if (request.logFile != null && request.keepPreviousLog) {
            // CAMEL-25784: the log is kept as the previous log of the integration when the run ends, and so are the
            // logs that runs which were killed left behind
            PreviousRun.keepOrphans();
            previousLog = new PreviousRun.Keeper(request.logFile, this::runName);
        }
        try {
            main.start();
        } catch (Exception e) {
            // such as a route that failed to start: a mistake to fix in the routes, noted as why the run ended
            IntegrationStartException failure = new IntegrationStartException(e);
            ended(context.failureExitCode(failure), failureOf(e));
            if (request.ignoreLoadingError) {
                printer.printErr(e);
                return new EndedIntegration(0);
            }
            throw failure;
        } catch (Error e) {
            // such as a NoClassDefFoundError of a missing dependency
            ended(context.failureExitCode(e), failureOf(e));
            throw e;
        }
        if (hasNoRoutes()) {
            // it would run doing nothing: a file without routes, or a mistake in it
            String failure = noRoutesMessage(request);
            printer.printErr(failure);
            try {
                main.stop();
            } finally {
                ended(FAILURE, failure);
            }
            return new EndedIntegration(FAILURE);
        }
        return this;
    }

    @Override
    public long pid() {
        return ProcessHandle.current().pid();
    }

    @Override
    public int waitFor() throws Exception {
        int exitCode;
        try {
            if (!stopped) {
                main.run();
            }
            int code = main.getExitCode();
            // no exit code is set when Camel is stopped from outside (such as camel stop)
            exitCode = code == Integer.MIN_VALUE ? 0 : code;
        } catch (Exception e) {
            ended(context.failureExitCode(e), failureOf(e));
            if (request.ignoreLoadingError) {
                printer.printErr(e);
                return 0;
            }
            throw e;
        } catch (Error e) {
            ended(context.failureExitCode(e), failureOf(e));
            throw e;
        }
        ended(exitCode, null);
        return exitCode;
    }

    @Override
    public void stop() {
        stopped = true;
        try {
            main.stop();
        } catch (Exception e) {
            // best effort, as the integration may already be stopping
            LOG.debug("Failed to stop the integration: {}", e.getMessage(), e);
        }
    }

    /**
     * Whether Camel started without routes where routes are expected: not with --empty or in dev mode (where files can
     * be added or changed later), and not when Camel runs for another command (such as transform). A source directory,
     * such as camel run ., is checked too: without dev mode nothing is added to it later, and a folder without routes
     * reported Running and exited with 0 (CAMEL-26930).
     */
    boolean hasNoRoutes() {
        if (request.empty || request.dev || request.ignoreLoadingError
                || request.transformRun || request.transformMessageRun || request.scriptRun) {
            return false;
        }
        CamelContext camelContext = main.getCamelContext();
        return camelContext != null && camelContext.getRoutes().isEmpty();
    }

    /**
     * The run ended: the flight recording is written, and the log is kept as the previous log of the integration, or
     * deleted.
     */
    private void ended(Integer exitCode, String failure) {
        if (ended) {
            return;
        }
        ended = true;
        stopJfrRecording();
        if (previousLog != null) {
            previousLog.ended(exitCode, failure);
        } else if (request.logFile != null) {
            // cleanup and delete log file
            FileUtil.deleteFile(request.logFile);
        }
    }

    /**
     * Why the run has no routes, with the YAML files it did not load (the YAML DSL reads .yaml files, not .yml ones),
     * and the Java files with a main method, which camel run does not call (CAMEL-28762).
     */
    static String noRoutesMessage(RunRequest request) {
        String where = request.sourceDir != null ? request.sourceDir : String.join(", ", request.files);
        String answer = where.isEmpty() ? "No routes found" : "No routes found in: " + where;
        List<String> yml = sourceFiles(request, KameletMainIntegration::isYml, f -> true);
        if (!yml.isEmpty()) {
            answer += " (a YAML DSL file ends with .yaml, such as routes.camel.yaml, so these are not loaded: "
                      + String.join(", ", yml) + ")";
        }
        List<String> main = sourceFiles(request, name -> name.endsWith(".java"), KameletMainIntegration::hasMainOnly);
        if (!main.isEmpty()) {
            answer += " (camel run does not call the main method of: " + String.join(", ", main)
                      + "; put the routes in a class that extends RouteBuilder or EndpointRouteBuilder)";
        }
        if (request.sourceDir != null) {
            Path test = Paths.get(request.sourceDir).resolve("test").normalize();
            if (ExportHelper.hasCamelSources(test)) {
                answer += " (the test folder is not part of the integration; to run its files: camel run " + test + ")";
            }
        }
        return answer;
    }

    /**
     * A few of the files of the run with the given name: the files given, or the files of the source folder and two
     * levels of subfolders, without hidden folders and those that are not run.
     */
    private static List<String> sourceFiles(RunRequest request, Predicate<String> name, Predicate<Path> content) {
        List<String> answer = new ArrayList<>();
        if (request.sourceDir != null) {
            Path dir = Paths.get(request.sourceDir);
            try (Stream<Path> files = Files.walk(dir, YML_HINT_DEPTH)) {
                files.filter(f -> name.test(f.getFileName().toString()) && Files.isRegularFile(f))
                        .filter(f -> !hidden(dir.relativize(f)) && !ExportHelper.isInOtherFolder(dir, f))
                        .sorted()
                        .filter(content)
                        .map(f -> dir.relativize(f).toString().replace('\\', '/'))
                        .limit(5).forEach(answer::add);
            } catch (IOException | UncheckedIOException e) {
                // only a hint
            }
        } else {
            for (String file : request.files) {
                if (name.test(FileUtil.stripPath(file)) && content.test(localFile(file))) {
                    answer.add(file);
                }
            }
        }
        return answer;
    }

    /**
     * The file of a route given by its path, or null for a route that is no local file, such as one on GitHub.
     */
    private static Path localFile(String file) {
        try {
            Path answer = Paths.get(file);
            return Files.isRegularFile(answer) ? answer : null;
        } catch (RuntimeException e) {
            return null;
        }
    }

    /**
     * Whether a Java source has a main method and no class that extends RouteBuilder: the routes of such a class, if
     * any, are added in its main method, which camel run does not call.
     */
    static boolean hasMainOnly(Path file) {
        if (file == null) {
            return false;
        }
        try {
            if (Files.size(file) > MAIN_HINT_MAX_SIZE) {
                return false;
            }
            String code = NOT_CODE.matcher(Files.readString(file)).replaceAll(" ");
            return MAIN_METHOD.matcher(code).find() && !ROUTE_BUILDER.matcher(code).find();
        } catch (IOException | RuntimeException e) {
            // only a hint
            return false;
        }
    }

    private static boolean isYml(String name) {
        // docker compose and JKube files are not routes
        return name.endsWith(".yml") && !name.endsWith(".jkube.yml") && !name.equals("docker-compose.yml")
                && !name.equals("compose.yml");
    }

    private static boolean hidden(Path relative) {
        for (Path part : relative) {
            if (part.toString().startsWith(".")) {
                return true;
            }
        }
        return false;
    }

    private static String failureOf(Throwable e) {
        return e.getMessage() != null ? e.getMessage() : e.getClass().getName();
    }

    /**
     * The name of the integration, as camel ps and camel log find it: the name of its CamelContext, which is
     * camel.main.name, else the name of the run when Camel did not get that far.
     */
    private String runName() {
        CamelContext camelContext = main.getCamelContext();
        String answer = camelContext != null ? camelContext.getName() : null;
        return answer != null && !answer.isBlank() ? answer : request.name;
    }

    /**
     * Starts a JDK Flight Recorder recording for the run in this JVM (it does not fork, so the
     * {@code -XX:StartFlightRecording} JVM flag of the runtimes that run with Maven cannot apply here).
     */
    Recording startJfrRecording() {
        if (!request.jfrEnabled()) {
            return null;
        }
        String profile = request.jfrProfile != null ? request.jfrProfile : "default";
        Configuration config;
        try {
            config = Configuration.getConfiguration(profile);
        } catch (IOException | ParseException e) {
            // an unknown profile is a user error, so fail fast instead of silently running without a recording
            String known = Configuration.getConfigurations().stream()
                    .map(Configuration::getName)
                    .collect(Collectors.joining(", "));
            throw new IllegalArgumentException(
                    "Unknown Java Flight Recorder profile: " + profile + ". Supported profiles: " + known, e);
        }
        try {
            Recording answer = new Recording(config);
            answer.setDestination(Paths.get(request.jfrFileName()));
            // also dump if the JVM exits without us getting a chance to stop the recording
            answer.setDumpOnExit(true);
            answer.start();
            printer.println("Java Flight Recorder recording to " + request.jfrFileName());
            return answer;
        } catch (Exception e) {
            printer.printWarn("Failed to start Java Flight Recorder: " + e.getMessage());
            return null;
        }
    }

    private void stopJfrRecording() {
        if (recording == null) {
            return;
        }
        try {
            recording.stop();
            recording.close();
        } catch (Exception e) {
            printer.printWarn("Failed to stop Java Flight Recorder: " + e.getMessage());
        }
    }
}
