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
package org.apache.camel.dsl.jbang.core.commands.tui;

import java.nio.file.Path;
import java.util.List;
import java.util.concurrent.Executor;
import java.util.concurrent.Executors;
import java.util.function.BiConsumer;

import org.apache.camel.dsl.jbang.core.commands.action.MessageRecording;
import org.apache.camel.dsl.jbang.core.common.CliException;
import org.apache.camel.dsl.jbang.core.common.ProcessFinder;
import org.apache.camel.dsl.jbang.core.common.ProcessFinder.CamelProcess;

/**
 * The recording of the messages of a route for a replay, started on the Inspect tab (CAMEL-29035): the one that runs,
 * in the background, as {@code camel trace --save --with-reply} does it. It turns message tracing on when it is off,
 * and off again at the end.
 */
final class MessageRecordings {

    private static final long POLL = 500;
    // how long to wait at exit for tracing to be turned off again
    private static final long CLOSE_TIMEOUT = 3000;

    /**
     * What to record.
     *
     * @param pid       the pid of the integration
     * @param name      its name
     * @param route     the id of the route
     * @param folder    the folder to write to
     * @param shortName the folder as the user gave it
     * @param count     the most messages to record
     * @param mask      hide the values of sensitive headers
     */
    record Request(String pid, String name, String route, Path folder, String shortName, int count, boolean mask) {
    }

    /** What was recorded, and how many messages have an answer of the route; why others are not saved, or empty. */
    record Recorded(int saved, int withReply, String refused) {
    }

    /** Records the messages until there are enough, or the run is stopped. */
    @FunctionalInterface
    interface Recorder {
        Recorded record(Run run) throws Exception;
    }

    /** A recording that runs. */
    static final class Run {
        private final Request request;
        private int saved;
        private boolean stopped;
        private boolean closed;
        private boolean ended;
        // the thread of the AI tool that records, or null
        private Thread tool;

        Run(Request request) {
            this.request = request;
        }

        Request request() {
            return request;
        }

        synchronized int saved() {
            return saved;
        }

        synchronized void saved(int saved) {
            this.saved = saved;
        }

        synchronized boolean isStopped() {
            return stopped;
        }

        synchronized boolean isEnded() {
            return ended;
        }

        /** Ends the recording, with the messages that were sent so far. */
        synchronized void stop() {
            stopped = true;
        }

        synchronized boolean isClosed() {
            return closed;
        }

        /** Ends the recording at once. */
        synchronized void close() {
            closed = true;
            notifyAll();
            if (tool != null && !ended) {
                tool.interrupt();
            }
        }

        private synchronized void end() {
            ended = true;
            notifyAll();
        }

        /** Waits before the traces are read again, unless the run is closed. */
        synchronized void pause(long millis) throws InterruptedException {
            if (!closed) {
                wait(millis);
            }
        }

        private synchronized void awaitEnd(long millis) throws InterruptedException {
            long until = System.nanoTime() + millis * 1_000_000;
            long left = millis;
            while (!ended && left > 0) {
                wait(left);
                left = (until - System.nanoTime()) / 1_000_000;
            }
        }
    }

    private final Recorder recorder;
    private final Executor executor;
    private BiConsumer<String, Boolean> notifier = (message, error) -> {
    };
    private volatile Run current;
    // what was recorded and can be replayed, until it was asked for
    private Request recorded;

    MessageRecordings() {
        this(MessageRecordings::record, Executors.newSingleThreadExecutor(r -> {
            Thread t = new Thread(r, "CamelTuiRecord");
            t.setDaemon(true);
            return t;
        }));
    }

    MessageRecordings(Recorder recorder, Executor executor) {
        this.recorder = recorder;
        this.executor = executor;
    }

    /** Where to say how a recording ended: the notification of the TUI. */
    void setNotifier(BiConsumer<String, Boolean> notifier) {
        this.notifier = notifier;
    }

    /** The recording that runs, or null. */
    Run running() {
        Run run = current;
        return run != null && !run.isEnded() ? run : null;
    }

    private synchronized void recorded(Request request) {
        recorded = request;
    }

    /** The last recording that can be replayed, once: null when it was asked for already, or there is none. */
    synchronized Request takeRecorded() {
        Request answer = recorded;
        recorded = null;
        return answer;
    }

    /** Whether messages were recorded, or are. */
    boolean isUsed() {
        return current != null;
    }

    /** Records in the background, unless a recording runs. */
    void start(Request request) {
        Run run = begin(new Run(request));
        if (run == null) {
            notifier.accept("A recording is running", true);
            return;
        }
        executor.execute(() -> execute(run));
    }

    /**
     * A recording that an AI tool makes, on the thread of the caller, which ends it with {@link #end}.
     *
     * @return the recording, or null when another one runs
     */
    Run begin(Request request) {
        Run run = new Run(request);
        run.tool = Thread.currentThread();
        return begin(run);
    }

    private synchronized Run begin(Run run) {
        if (running() != null) {
            return null;
        }
        current = run;
        return run;
    }

    /** Ends a recording of an AI tool: with answers of the route it can be replayed. */
    void end(Run run, int withReply) {
        if (withReply > 0) {
            recorded(run.request());
        }
        run.end();
    }

    /** Ends the recording that runs: what it has so far is kept. */
    void stop() {
        Run run = running();
        if (run != null) {
            run.stop();
        }
    }

    /** Ends the recording that runs, and waits a moment for tracing to be as it was. */
    void close() {
        Run run = running();
        if (run != null) {
            run.close();
            try {
                run.awaitEnd(CLOSE_TIMEOUT);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
        }
    }

    private void execute(Run run) {
        String message;
        boolean error = true;
        try {
            Recorded recorded = recorder.record(run);
            message = summary(run.request(), recorded);
            error = recorded.withReply() == 0;
            if (!error) {
                recorded(run.request());
            }
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            message = "The recording was interrupted";
        } catch (Exception e) {
            message = "Recording of " + run.request().route() + ": "
                      + (e.getMessage() != null ? e.getMessage().lines().findFirst().orElse("") : e.toString());
        }
        run.end();
        notifier.accept(message, error);
    }

    /** What was recorded: Recorded 3 messages of orders in recordings/orders (F2, Replay Messages). */
    static String summary(Request request, Recorded recorded) {
        if (recorded.saved() == 0) {
            return "No messages of " + request.route() + " recorded" + recorded.refused();
        }
        int without = recorded.saved() - recorded.withReply();
        return "Recorded " + recorded.saved() + (recorded.saved() == 1 ? " message" : " messages") + " of "
               + request.route() + " in " + request.shortName()
               + (without > 0 ? ", " + without + " without an answer" : "") + recorded.refused()
               + (recorded.withReply() > 0 ? ": F2, Replay Messages sends them again" : "");
    }

    private static Recorded record(Run run) throws Exception {
        Request request = run.request();
        List<CamelProcess> found = ProcessFinder.find(request.pid());
        if (found.size() != 1) {
            throw CliException.notFound(request.name() + " is not running");
        }
        CamelProcess process = found.get(0);
        MessageRecording recording = new MessageRecording(
                process.pid(),
                new MessageRecording.Options(request.route(), request.folder(), request.count(), true, request.mask()));
        boolean turnOn = !MessageRecording.isTracing(process);
        if (turnOn) {
            // the traces of an earlier recording, maybe of a route that was changed since
            recording.skipTraced();
            MessageRecording.setTracing(process, true);
        }
        try {
            long stoppedAt = -1;
            boolean last;
            do {
                // reads once more after the integration ended
                last = run.isClosed() || !isAlive(process)
                        || stoppedAt != -1 && System.nanoTime() - stoppedAt > MessageRecording.LAST_TRACES * 1_000_000;
                if (stoppedAt == -1 && run.isStopped()) {
                    stoppedAt = System.nanoTime();
                }
                last |= recording.read();
                run.saved(recording.saved());
                if (!last) {
                    run.pause(POLL);
                }
            } while (!last);
            recording.finish();
        } finally {
            if (turnOn && isAlive(process)) {
                MessageRecording.setTracing(process, false);
            }
        }
        return new Recorded(recording.saved(), recording.withReply(), recording.refusedText());
    }

    private static boolean isAlive(CamelProcess process) {
        return ProcessHandle.of(process.pid()).map(ProcessHandle::isAlive).orElse(false);
    }
}
