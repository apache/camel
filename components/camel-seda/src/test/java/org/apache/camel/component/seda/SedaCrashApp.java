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

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

import org.apache.camel.CamelContext;
import org.apache.camel.Processor;
import org.apache.camel.ProducerTemplate;
import org.apache.camel.builder.RouteBuilder;
import org.apache.camel.impl.DefaultCamelContext;

/**
 * The child JVM of {@link SedaCrashConformanceTest}. It starts the route on seda:queue, sends m1, m2 and m3 to it
 * InOnly, and writes each to sent.log once its send has returned. The route writes each message it takes to
 * consumed.log and keeps m1 in the route. When the route has m1 and the three sends have returned, the app writes the
 * size of the queue to queued.txt and halts the JVM with {@link Runtime#halt(int)}, as a crash does: nothing is
 * stopped.
 * <p/>
 * Argument: the directory of the logs.
 */
final class SedaCrashApp {

    static final String QUEUE = "seda:queue";

    static final int HALTED = 137;
    static final int NO_CRASH = 2;
    /** The child halts within this time, with {@link #NO_CRASH} when the route did not reach the crash point. */
    static final int CHILD_SECONDS = 20;
    /** The route keeps m1 at most this long, longer than the child waits for it. */
    private static final int CRASH_POINT_SECONDS = 30;

    private SedaCrashApp() {
    }

    public static void main(String[] args) throws Exception {
        Path dir = Path.of(args[0]);

        CamelContext context = new DefaultCamelContext();
        CountDownLatch atCrashPoint = new CountDownLatch(1);
        addRoute(context, dir, e -> {
            if ("m1".equals(e.getMessage().getBody(String.class))) {
                atCrashPoint.countDown();
                // the route keeps m1 here until the JVM is halted
                new CountDownLatch(1).await(CRASH_POINT_SECONDS, TimeUnit.SECONDS);
            }
        });
        context.start();

        ProducerTemplate template = context.createProducerTemplate();
        for (String body : new String[] { "m1", "m2", "m3" }) {
            template.sendBody(QUEUE, body);
            append(sent(dir), body);
        }

        boolean reached = atCrashPoint.await(CHILD_SECONDS, TimeUnit.SECONDS);
        if (reached) {
            Files.writeString(dir.resolve("queued.txt"),
                    String.valueOf(context.getEndpoint(QUEUE, SedaEndpoint.class).getQueue().size()),
                    StandardCharsets.UTF_8, StandardOpenOption.CREATE, StandardOpenOption.WRITE,
                    StandardOpenOption.SYNC);
        }
        Runtime.getRuntime().halt(reached ? HALTED : NO_CRASH);
    }

    /**
     * Adds the route on seda:queue, with the default options: it writes the body of each message to consumed.log, and
     * then runs the crash point.
     */
    static void addRoute(CamelContext context, Path dir, Processor crashPoint) throws Exception {
        context.addRoutes(new RouteBuilder() {
            @Override
            public void configure() {
                from(QUEUE).routeId("queue")
                        .process(e -> append(consumed(dir), e.getMessage().getBody(String.class)))
                        .process(crashPoint);
            }
        });
    }

    static Path sent(Path dir) {
        return dir.resolve("sent.log");
    }

    static Path consumed(Path dir) {
        return dir.resolve("consumed.log");
    }

    private static void append(Path log, String line) throws Exception {
        Files.writeString(log, line + "\n", StandardCharsets.UTF_8, StandardOpenOption.CREATE, StandardOpenOption.APPEND,
                StandardOpenOption.SYNC);
    }
}
