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

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

import org.apache.camel.CamelContext;
import org.apache.camel.Processor;
import org.apache.camel.builder.NotifyBuilder;
import org.apache.camel.builder.RouteBuilder;
import org.apache.camel.impl.DefaultCamelContext;
import org.apache.camel.support.processor.idempotent.FileIdempotentRepository;

/**
 * The child JVM of {@link FileCrashConformanceTest}. It starts the routes of the scenarios it is given, each on its own
 * directory below the base directory, waits until every route is at the crash point, and halts the JVM there with
 * {@link Runtime#halt(int)}, as a crash does: no on completion runs and nothing is stopped.
 * <p/>
 * Arguments: the base directory, the crash point ({@link #MID_ROUTE} or {@link #AFTER_COMPLETION}), and the scenarios.
 */
final class FileCrashApp {

    /** Each route has read its file and waits inside the route. */
    static final String MID_ROUTE = "midRoute";
    /** Each route has completed its file. */
    static final String AFTER_COMPLETION = "afterCompletion";

    static final String PLAIN = "plain";
    static final String PRE_MOVE = "preMove";
    static final String PRE_MOVE_LISTED = "preMoveListed";
    static final String MARKER_FILE_KEEP_ORPHAN = "markerFileKeepOrphan";
    static final String MARKER_FILE = "markerFile";
    static final String FILE_LOCK = "fileLock";
    static final String RENAME = "rename";
    static final String NOOP = "noop";
    static final String NOOP_FILE_REPOSITORY = "noopFileRepository";
    static final String IDEMPOTENT_FILE_REPOSITORY = "idempotentFileRepository";
    static final String IDEMPOTENT_NOT_EAGER_FILE_REPOSITORY = "idempotentNotEagerFileRepository";
    /** The scenarios with a FileIdempotentRepository, bound under the name of the scenario. */
    private static final List<String> FILE_REPOSITORIES
            = List.of(NOOP_FILE_REPOSITORY, IDEMPOTENT_FILE_REPOSITORY, IDEMPOTENT_NOT_EAGER_FILE_REPOSITORY);

    static final int HALTED = 137;
    static final int NO_CRASH = 2;
    /** The child halts within this time, with {@link #NO_CRASH} when the routes did not reach the crash point. */
    static final int CHILD_SECONDS = 30;

    private FileCrashApp() {
    }

    public static void main(String[] args) throws Exception {
        Path base = Path.of(args[0]);
        boolean midRoute = MID_ROUTE.equals(args[1]);
        List<String> scenarios = List.of(args).subList(2, args.length);

        CamelContext context = new DefaultCamelContext();
        CountDownLatch atCrashPoint = new CountDownLatch(scenarios.size());
        Processor crashPoint = e -> {
            if (midRoute) {
                atCrashPoint.countDown();
                // the route stays here until the JVM is halted, which the main thread does within CHILD_SECONDS
                new CountDownLatch(1).await(2L * CHILD_SECONDS, TimeUnit.SECONDS);
            }
        };
        // the event that an exchange is done comes after its on completion, which moved or kept the file
        NotifyBuilder done = new NotifyBuilder(context).whenDone(scenarios.size()).create();
        addRoutes(context, base, scenarios, crashPoint);
        context.start();

        boolean reached = midRoute
                ? atCrashPoint.await(CHILD_SECONDS, TimeUnit.SECONDS) : done.matches(CHILD_SECONDS, TimeUnit.SECONDS);
        Runtime.getRuntime().halt(reached ? HALTED : NO_CRASH);
    }

    /**
     * Adds one route per scenario. Each route reads the inbox of its scenario, sorted by name, appends the body of the
     * file to the read.log of its scenario, and then runs the crash point. A scenario with a FileIdempotentRepository
     * gets one on the repository.dat of its directory.
     */
    static void addRoutes(CamelContext context, Path base, List<String> scenarios, Processor crashPoint)
            throws Exception {
        for (String scenario : scenarios) {
            if (FILE_REPOSITORIES.contains(scenario)) {
                context.getRegistry().bind(scenario,
                        FileIdempotentRepository.fileIdempotentRepository(repositoryFile(base, scenario).toFile()));
            }
        }
        context.addRoutes(new RouteBuilder() {
            @Override
            public void configure() {
                for (String scenario : scenarios) {
                    Path log = readLog(base, scenario);
                    from("file:" + inbox(base, scenario).toAbsolutePath() + "?initialDelay=0&delay=10&sortBy=file:name"
                         + options(scenario))
                            .routeId(scenario)
                            .process(e -> Files.writeString(log, e.getIn().getBody(String.class) + "\n",
                                    StandardCharsets.UTF_8, StandardOpenOption.CREATE, StandardOpenOption.APPEND,
                                    StandardOpenOption.SYNC))
                            .process(crashPoint);
                }
            }
        });
    }

    static Path inbox(Path base, String scenario) {
        return base.resolve(scenario).resolve("inbox");
    }

    static Path readLog(Path base, String scenario) {
        return base.resolve(scenario).resolve("read.log");
    }

    static Path repositoryFile(Path base, String scenario) {
        return base.resolve(scenario).resolve("repository.dat");
    }

    private static String options(String scenario) {
        return switch (scenario) {
            case PLAIN -> "";
            case PRE_MOVE -> "&preMove=work";
            case PRE_MOVE_LISTED -> "&preMove=work-${file:name}";
            case MARKER_FILE_KEEP_ORPHAN -> "&readLock=markerFile&readLockDeleteOrphanLockFiles=false";
            case MARKER_FILE -> "&readLock=markerFile";
            case FILE_LOCK -> "&readLock=fileLock";
            case RENAME -> "&readLock=rename";
            case NOOP -> "&noop=true";
            case NOOP_FILE_REPOSITORY -> "&noop=true&idempotentRepository=#" + NOOP_FILE_REPOSITORY;
            case IDEMPOTENT_FILE_REPOSITORY -> "&idempotent=true&idempotentRepository=#" + IDEMPOTENT_FILE_REPOSITORY;
            case IDEMPOTENT_NOT_EAGER_FILE_REPOSITORY -> "&idempotent=true&idempotentEager=false&idempotentRepository=#"
                                                         + IDEMPOTENT_NOT_EAGER_FILE_REPOSITORY;
            default -> throw new IllegalArgumentException("Unknown scenario: " + scenario);
        };
    }
}
