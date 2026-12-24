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
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.Collection;
import java.util.stream.Stream;

import org.apache.camel.dsl.jbang.run.common.RuntimeType;
import org.apache.camel.dsl.jbang.run.export.ProjectExporter;

/**
 * Runs Camel files, the Java API of camel run. With the jbang runtime, the files run in this JVM. A run with Camel
 * Main, Quarkus or Spring Boot is an export with a run on top: the files are exported to a Maven project in a directory
 * of the run, which is built and started with Maven (Camel Main in a JVM of its own, Quarkus with quarkus:run or
 * quarkus:dev, Spring Boot with spring-boot:run); an existing Maven project (a pom.xml as the file to run) is run with
 * Maven as it is.
 *
 * <pre>
 * RunRequest request = new RunRequest();
 * request.files.add("hello.camel.yaml");
 * RunningIntegration integration = new ProjectRunner().start(request);
 * int exit = integration.waitFor();
 * </pre>
 *
 * What only the command line does is not part of a run: configuring the logging, and running in another JVM (in the
 * background, or with another Camel version).
 *
 * @since 4.24
 */
public class ProjectRunner extends ProjectExporter {

    /**
     * The directory with the projects that are exported to be run, one directory per run.
     */
    public static final String RUN_PLATFORM_DIR = ".camel-jbang-run";

    /**
     * The file in the directory of a run with the pid of the process that runs it (the Camel CLI): a run that is killed
     * or crashes cannot remove its directory, and a later run removes it (CAMEL-26912). The file is hidden, as the
     * project of the run is exported to the directory.
     */
    static final String RUN_PID_FILE = ".camel-run-pid";

    /**
     * Creates the directory of a run in {@link #RUN_PLATFORM_DIR}, with the pid of this process, and removes the
     * directories of the earlier runs whose process is gone.
     */
    public static Path createRunDir() throws IOException {
        removeStaleRunDirs();
        Path dir = Paths.get(RUN_PLATFORM_DIR, Long.toString(System.currentTimeMillis()));
        Files.createDirectories(dir);
        Files.writeString(dir.resolve(RUN_PID_FILE), Long.toString(ProcessHandle.current().pid()));
        return dir;
    }

    /**
     * Removes the directories of the runs in {@link #RUN_PLATFORM_DIR} whose process is gone, killed or crashed before
     * it could remove the directory. The directories of the runs that are running are kept, and so are the directories
     * without the pid of their process (of an earlier Camel version), which may still be running.
     */
    public static void removeStaleRunDirs() {
        removeStaleRunDirs(Paths.get(RUN_PLATFORM_DIR));
    }

    static void removeStaleRunDirs(Path runDirs) {
        if (!Files.isDirectory(runDirs)) {
            return;
        }
        try (Stream<Path> dirs = Files.list(runDirs)) {
            for (Path dir : dirs.filter(Files::isDirectory).toList()) {
                long pid = runPid(dir);
                // not known which process runs it, when it has no pid
                if (pid > 0 && !ProcessHandle.of(pid).map(ProcessHandle::isAlive).orElse(false)) {
                    RunPipeline.removeDir(dir);
                }
            }
        } catch (IOException e) {
            // best effort: the directory was removed by a later run, or cannot be listed (permissions, I/O)
        }
    }

    /**
     * Finds the directory of a run that one of the given processes runs: the given directory itself when it is the
     * directory of a run (Quarkus in dev mode runs the integration there), or else one in {@link #RUN_PLATFORM_DIR} of
     * the given directory. An integration run with Camel Main, Quarkus or Spring Boot is started by camel run
     * (directly, or by the Maven it starts), which removes the directory of the run when it ends with the integration:
     * camel restart then relaunches that camel run, which exports the project again, rather than the integration, whose
     * classes are gone (CAMEL-28443).
     *
     * @param  dir  the working directory of the integration
     * @param  pids the processes that may run it, such as an ancestor of the integration
     * @return      the directory of the run, in the directory camel run runs in, or null when none of them runs one
     */
    public static Path findRunDir(Path dir, Collection<Long> pids) {
        Path parent = dir.getParent();
        if (parent != null && parent.getFileName() != null && RUN_PLATFORM_DIR.equals(parent.getFileName().toString())) {
            return pids.contains(runPid(dir)) ? dir : null;
        }
        Path runDirs = dir.resolve(RUN_PLATFORM_DIR);
        if (!Files.isDirectory(runDirs)) {
            return null;
        }
        try (Stream<Path> dirs = Files.list(runDirs)) {
            return dirs.filter(Files::isDirectory)
                    .filter(d -> pids.contains(runPid(d)))
                    .findFirst()
                    .orElse(null);
        } catch (IOException e) {
            // removed by its run meanwhile, or cannot be listed (permissions, I/O)
            return null;
        }
    }

    /**
     * The pid of the process that runs the run in the given directory (the Camel CLI), from {@link #RUN_PID_FILE}.
     *
     * @return the pid, or -1 when it is not known (no pid file, as in a run of an earlier Camel version)
     */
    static long runPid(Path runDir) {
        try {
            return Long.parseLong(Files.readString(runDir.resolve(RUN_PID_FILE)).trim());
        } catch (IOException | NumberFormatException e) {
            return -1;
        }
    }

    public ProjectRunner() {
        this(new RunContext());
    }

    public ProjectRunner(RunContext context) {
        super(context);
    }

    @Override
    public RunContext getContext() {
        return (RunContext) super.getContext();
    }

    /**
     * Starts the integration. With the jbang runtime, Camel starts in this JVM. With Camel Main, Quarkus and Spring
     * Boot, the project is exported and built (the output of Maven goes to the console of this JVM), and the
     * application is started; with Quarkus and Spring Boot, and an existing project, the process of the integration is
     * Maven, which runs the application, and stopping it stops the application too.
     *
     * @param  request the request, which is completed as camel run does: a directory as the file to run (camel run .),
     *                 the runtime of an existing Maven project, and with the jbang runtime what the run finds (such as
     *                 the name, the files and the application properties)
     * @return         the running integration, or a run that ended with the exit code of the failure (such as a build
     *                 that failed)
     */
    public RunningIntegration start(RunRequest request) throws Exception {
        // camel run . or camel run dirName, and the runtime of an existing Maven project, which cannot run in this JVM
        Path dir = RunPipeline.detectDirectory(request);
        if (dir != null) {
            // the directory has the application properties of the run: in this JVM, and of the project that a run with
            // Maven exports (Quarkus and Spring Boot read those of the current directory instead, CAMEL-28408)
            request.baseDir = dir;
        }
        RunPipeline.detectRuntime(request);
        String packagingError = request.packagingError();
        if (packagingError != null) {
            throw new IllegalArgumentException(packagingError);
        }
        if (request.runtime == RuntimeType.main) {
            return new CamelMainRunner(this, request).start();
        } else if (request.runtime == RuntimeType.quarkus) {
            return new QuarkusRunner(this, request).start();
        } else if (request.runtime == RuntimeType.springBoot) {
            return new SpringBootRunner(this, request).start();
        } else if (request.runtime == RuntimeType.jbang) {
            return configure(request).start();
        }
        throw new IllegalArgumentException("Cannot run the runtime " + request.runtime + " with ProjectRunner");
    }

    /**
     * Configures a run with the jbang runtime, which runs in this JVM, without starting it: the work directory, the
     * application properties, the files to run, and the Camel Main of the run. camel run configures the run, and
     * decides only then whether it starts it ({@link ConfiguredRun#start()}), or runs the integration in another JVM
     * (in the background, or with another Camel version). {@link #start(RunRequest)} configures and starts it.
     *
     * @param  request the request with the jbang runtime, which the configuration completes (such as the name, the
     *                 files and the application properties)
     * @return         the configured run, or a run that ended (no files to run, or a file that does not exist)
     */
    public ConfiguredRun configure(RunRequest request) throws Exception {
        // camel run . or camel run dirName, for a caller that configures the run itself (as camel run does); after
        // start(RunRequest) the request has no directory as the file to run any more, so this finds nothing
        Path dir = RunPipeline.detectDirectory(request);
        if (dir != null) {
            request.baseDir = dir;
        }
        if (request.runtime != RuntimeType.jbang) {
            throw new IllegalArgumentException("Only the jbang runtime runs in this JVM, not " + request.runtime);
        }
        return new JBangRunner(this, request).configure();
    }

    /**
     * Starts the integration and waits for it to end, as camel run does.
     *
     * @return the exit code
     */
    public int run(RunRequest request) throws Exception {
        return start(request).waitFor();
    }
}
