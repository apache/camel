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
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.Executor;
import java.util.concurrent.Executors;
import java.util.function.BiConsumer;
import java.util.function.Predicate;

import org.apache.camel.dsl.jbang.core.commands.action.MessageReplay;
import org.apache.camel.dsl.jbang.core.commands.action.MessageReplay.Result;
import org.apache.camel.dsl.jbang.core.commands.action.ReplyComparison;
import org.apache.camel.dsl.jbang.core.common.CliException;
import org.apache.camel.dsl.jbang.core.common.ProcessFinder;
import org.apache.camel.dsl.jbang.core.common.ProcessFinder.CamelProcess;

/**
 * The replays of recorded messages, for the Replay screen (CAMEL-29031): the one that runs or ran last, as
 * {@code camel cmd replay} does it. Its report fills in as the messages are replayed, one after the other.
 */
final class MessageReplays {

    // how long to wait for the answer to a message, as the command does
    private static final long TIMEOUT = 20000;

    /**
     * What to replay.
     *
     * @param pid      the pid of the integration
     * @param name     its name, to find it again after a restart
     * @param route    the id of the route
     * @param folder   the folder with the recording
     * @param delay    how long a stub waits: recorded, none, or a factor
     * @param ignore   what is different each time
     * @param messages the names of the messages to replay, such as 001; empty for all
     */
    record Request(String pid, String name, String route, Path folder, String delay, List<String> ignore,
            List<String> messages) {

        Request(String pid, String name, String route, Path folder, String delay, List<String> ignore) {
            this(pid, name, route, folder, delay, ignore, List.of());
        }

        /** Whether the same messages are sent to the same route, maybe with other options. */
        boolean isAgain(Request other) {
            return route.equals(other.route) && folder.equals(other.folder) && messages.equals(other.messages);
        }

        boolean replays(String message) {
            return messages.isEmpty() || messages.contains(message);
        }

        MessageReplay.Options options() {
            // never calls a real system: the replay says which ones to stub
            return new MessageReplay.Options(route, folder, ignore, false, TIMEOUT, delay);
        }
    }

    /** Replays the messages; the predicate is given each result, and answers whether to go on. */
    @FunctionalInterface
    interface Replayer {
        void replay(Request request, Predicate<Result> each) throws Exception;
    }

    /** A replay: running, or ended with the results of its messages or an error. */
    static final class Run {
        private Request request;
        private final int total;
        // how many messages were the same the time before, or -1
        private final long before;
        private List<Result> results = List.of();
        private String error;
        private boolean ended;
        private boolean stopped;

        Run(Request request, int total, long before) {
            this.request = request;
            this.total = total;
            this.before = before;
        }

        synchronized Request request() {
            return request;
        }

        /** How many messages there are to replay. */
        int total() {
            return total;
        }

        /** How many messages were the same the time before this replay, or -1 when it is the first one. */
        long before() {
            return before;
        }

        synchronized List<Result> results() {
            return results;
        }

        /** Why the messages are not replayed, or not all of them; else null. */
        synchronized String error() {
            return error;
        }

        synchronized boolean isEnded() {
            return ended;
        }

        synchronized boolean isStopped() {
            return stopped;
        }

        synchronized void stop() {
            stopped = true;
        }

        long same() {
            return MessageReplay.count(results(), Result.SAME);
        }

        long different() {
            return MessageReplay.count(results(), Result.DIFFERENT);
        }

        long skipped() {
            return MessageReplay.count(results(), Result.SKIPPED);
        }

        /** Adds the result of a message, and answers whether to go on. */
        synchronized boolean add(Result result) {
            List<Result> list = new ArrayList<>(results);
            // what was chosen to be ignored after the replay started
            list.add(result.ignoring(request.ignore()));
            results = List.copyOf(list);
            return !stopped;
        }

        synchronized void end(String error) {
            this.error = error;
            this.ended = true;
        }

        private synchronized void ignore(String what) {
            List<String> ignore = new ArrayList<>(request.ignore());
            if (!ignore.contains(what)) {
                ignore.add(what);
            }
            request = new Request(
                    request.pid(), request.name(), request.route(), request.folder(), request.delay(), List.copyOf(ignore),
                    request.messages());
            results = results.stream().map(r -> r.ignoring(request.ignore())).toList();
        }
    }

    private final Replayer replayer;
    private final Executor executor;
    private BiConsumer<String, Boolean> notifier = (message, error) -> {
    };
    private volatile Run current;

    MessageReplays() {
        this(MessageReplays::replay, Executors.newSingleThreadExecutor(r -> {
            Thread t = new Thread(r, "CamelTuiReplay");
            t.setDaemon(true);
            return t;
        }));
    }

    MessageReplays(Replayer replayer, Executor executor) {
        this.replayer = replayer;
        this.executor = executor;
    }

    /** Where to say how a replay ended: the notification of the TUI. */
    void setNotifier(BiConsumer<String, Boolean> notifier) {
        this.notifier = notifier;
    }

    /** The replay that runs or ran last, or null. */
    Run current() {
        return current;
    }

    boolean isEmpty() {
        return current == null;
    }

    boolean isBusy() {
        Run run = current;
        return run != null && !run.isEnded();
    }

    /** Replays the messages in the background, unless a replay runs. */
    Run run(Request request, int total) {
        Run run = begin(request, total);
        if (run == null) {
            notifier.accept("A replay is running", true);
            return current;
        }
        executor.execute(() -> execute(run));
        return run;
    }

    /**
     * A replay that an AI tool makes, on the thread of the caller, which ends it with {@link Run#end}.
     *
     * @return the replay, or null when another one runs
     */
    synchronized Run begin(Request request, int total) {
        if (isBusy()) {
            return null;
        }
        Run previous = current;
        boolean again = previous != null && previous.request().isAgain(request);
        // a replay without results, as the integration did not run, does not count
        long before = !again ? -1 : previous.results().isEmpty() ? previous.before() : previous.same();
        Run run = new Run(request, total, before);
        current = run;
        return run;
    }

    /** Replays the same messages again, such as after a change of the route. */
    Run rerun() {
        Run run = current;
        return run == null ? null : run(run.request(), run.total());
    }

    /**
     * Leaves out a value that is different, in the report and the next time.
     *
     * @return what is ignored, or null when the difference cannot be ignored
     */
    String ignore(ReplyComparison.Difference difference) {
        String what = difference.ignore();
        Run run = current;
        if (what == null || run == null) {
            return null;
        }
        run.ignore(what);
        return what;
    }

    private void execute(Run run) {
        String error = null;
        try {
            replayer.replay(run.request(), run::add);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            error = "The replay was interrupted";
        } catch (Exception e) {
            error = e.getMessage() != null ? e.getMessage() : e.toString();
        }
        run.end(error);
        String label = "Replay to " + run.request().route() + ": ";
        if (error != null) {
            notifier.accept(label + error.lines().findFirst().orElse(""), true);
        } else {
            notifier.accept(label + summary(run), run.same() == 0 || run.different() > 0);
        }
    }

    /** How many messages are the same, as the command says it: 2 of 3 the same (1 skipped). */
    static String summary(Run run) {
        long compared = run.same() + run.different();
        List<String> more = new ArrayList<>();
        if (run.skipped() > 0) {
            more.add(run.skipped() + " skipped");
        }
        if (run.isStopped() && run.results().size() < run.total()) {
            more.add("stopped");
        }
        return run.same() + " of " + compared + " the same" + (more.isEmpty() ? "" : " (" + String.join(", ", more) + ")");
    }

    private static void replay(Request request, Predicate<Result> each) throws Exception {
        try {
            new MessageReplay(request.options()).replay(process(request), request::replays, each);
        } catch (CliException e) {
            // the screen has no such option
            throw CliException.usage(e.getMessage().replace(MessageReplay.OR_ALLOW_REMOTE, ""));
        }
    }

    /** The integration, which has another pid when it was started again. */
    private static CamelProcess process(Request request) {
        List<CamelProcess> found = ProcessFinder.find(request.pid());
        if (found.isEmpty()) {
            found = ProcessFinder.find(request.name() + "!");
        }
        if (found.size() != 1) {
            throw CliException.notFound(found.isEmpty()
                    ? request.name() + " is not running"
                    : found.size() + " integrations with the name " + request.name() + " are running");
        }
        return found.get(0);
    }
}
