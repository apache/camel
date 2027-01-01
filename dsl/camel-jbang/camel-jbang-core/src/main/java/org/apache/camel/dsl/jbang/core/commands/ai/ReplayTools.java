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
package org.apache.camel.dsl.jbang.core.commands.ai;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;

import org.apache.camel.dsl.jbang.core.commands.action.MessageRecording;
import org.apache.camel.dsl.jbang.core.commands.action.MessageReplay;
import org.apache.camel.dsl.jbang.core.commands.action.MessageReplay.Result;
import org.apache.camel.dsl.jbang.core.common.CliException;
import org.apache.camel.dsl.jbang.core.common.ProcessFinder;
import org.apache.camel.dsl.jbang.core.common.ProcessFinder.CamelProcess;
import org.apache.camel.util.json.JsonArray;
import org.apache.camel.util.json.JsonObject;

/**
 * The tools that record the messages of a route, and replay them after a change (CAMEL-29030): what
 * {@code camel trace --save --with-reply} and {@code camel cmd replay} do, with an answer that is short enough for a
 * model. An AI can work on a problem with the same messages over and over again, without the real systems.
 * <p>
 * A replay never calls an external system that is not stubbed: only the command has an option for that, which is for
 * the user to give.
 */
final class ReplayTools {

    static final String RECORD = "record_messages";
    static final String REPLAY = "replay_messages";

    private static final int DEFAULT_COUNT = 20;
    /** The longest a recording waits for messages, in seconds. */
    private static final int MAX_SECONDS = 120;
    /** How long a replay goes on, in millis: a client gives up on a call that takes too long. */
    private static final long MAX_REPLAY = 60_000;
    private static final int DEFAULT_TIMEOUT = 20_000;

    /** How much of a result the answer has: of several messages, or of one, which has it nearly in full. */
    private record Limits(int results, int differences, int value) {

        static final Limits SEVERAL = new Limits(10, 10, 200);
        static final Limits ONE = new Limits(1, 100, 5000);
    }

    private ReplayTools() {
    }

    static void register(Consumer<ToolDescriptor> registry) {
        registry.accept(ToolDescriptor.tool(RECORD,
                "Record the messages of a route of the running integration to a folder, with what the route answered"
                                                    + " and what it sent to external systems and got back, to replay"
                                                    + " them after a change with replay_messages. Takes the messages"
                                                    + " traced so far, oldest first: turn tracing on (trace_control)"
                                                    + " and send the messages first. Or give seconds to record the"
                                                    + " messages that come in from outside in that time.")
                .param("routeId", "string", "The id of the route", true)
                .param("folder", "string",
                        "The folder to write to, relative to the directory, without messages (default: a new one, such"
                                           + " as recordings/orders)",
                        false)
                .param("directory", "string", "Project directory (default: where the integration runs)", false)
                .param("count", "string", "The most messages to record (default 20, at most 999)", false)
                .param("seconds", "string",
                        "How long to wait for messages (default 0, at most 120). Tracing is turned on for that time",
                        false)
                .param("mask", "string",
                        "Hide the values of sensitive headers, such as Authorization (default true). Give false only"
                                         + " when the user agrees: the files then have the secrets",
                        false)
                .readOnly(false)
                .executor(ReplayTools::record));

        registry.accept(ToolDescriptor.tool(REPLAY,
                "Send recorded messages to a route again, one after the other, and compare what the route answers and"
                                                    + " sends to external systems with the recording: which are the"
                                                    + " same or different, and the differences. Use it after a change"
                                                    + " of the route. The external systems must be stubbed (camel_run"
                                                    + " with stub), and then answer what was recorded; else it"
                                                    + " refuses and says what to stub.")
                .param("routeId", "string", "The route to send to: its id, or the endpoint it starts from", true)
                .param("folder", "string", "The folder with the recording, relative to the directory", true)
                .param("directory", "string", "Project directory (default: where the integration runs)", false)
                .param("messages", "string",
                        "Which messages, such as 003, or 001,021-040 (default all). One message gives its differences"
                                             + " in full",
                        false)
                .param("ignore", "string",
                        "What is different each time, comma-separated: the path of a value in JSON such as /createdAt"
                                           + " or /items/*/id, a header such as header:orderTime, or calls to compare"
                                           + " the answers only",
                        false)
                .param("delay", "string",
                        "How long a stub waits before it answers: recorded (default, as long as the real system took),"
                                          + " none for a faster replay, or a factor such as 0.5",
                        false)
                .param("timeout", "string", "How long to wait for the answer to a message, in millis (default 20000)",
                        false)
                // the messages run through the route, which can change data
                .readOnly(false).destructive(true)
                .executor(ReplayTools::replay));
    }

    // ---- record ----

    private static String record(ToolContext ctx, Map<String, String> args) {
        String route = required(args, "routeId");
        int count = atMost("count", args, DEFAULT_COUNT, MessageRecording.MAX_COUNT);
        int seconds = atMost("seconds", args, 0, MAX_SECONDS);
        CamelProcess process = process(ctx);
        List<String> routes = routes(process);
        if (!routes.isEmpty() && !routes.contains(route)) {
            throw new ToolExecutionException(
                    "No route with the id " + route + ". The routes are: " + String.join(", ", routes));
        }
        Path directory = directory(ctx, args, process);
        String folder = args.get("folder");
        if (folder == null || folder.isBlank()) {
            folder = MessageRecording.newFolder(directory, route);
        }
        Path path = folder(directory, folder);
        MessageRecording.Options options
                = new MessageRecording.Options(route, path, count, true, isMasked(args.get("mask")));
        MessageRecording recording;
        boolean stopped;
        try {
            recording = new MessageRecording(process.pid(), options);
            MessageToolsListener.Recording listener
                    = ctx.messageToolsListener().recording(process.pid(), options, folder);
            try {
                stopped = !record(recording, process, seconds, listener);
            } finally {
                listener.ended(recording.withReply());
            }
        } catch (IOException e) {
            throw new ToolExecutionException("Cannot record to " + path + ": " + e.getMessage());
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new ToolExecutionException("The recording was interrupted");
        } catch (CliException e) {
            throw new ToolExecutionException(e.getMessage());
        }
        // tracing may have been turned on right before
        boolean tracing = ProcessFinder.find(String.valueOf(process.pid())).stream().anyMatch(MessageRecording::isTracing);
        if (recording.saved() == 0) {
            throw new ToolExecutionException(
                    stopped
                            ? "The user stopped the recording, before a message came to route " + route
                            : nothingRecorded(route, seconds, tracing, recording.refusedText()));
        }
        JsonObject answer = new JsonObject();
        answer.put("routeId", route);
        answer.put("folder", folder);
        answer.put("directory", directory.toString());
        answer.put("saved", recording.saved());
        answer.put("withAnswer", recording.withReply());
        putReasons(answer, "withoutAnswer", recording.noReply());
        putReasons(answer, "notSaved", recording.refused());
        putReasons(answer, "notReplayed", recording.notInFull());
        if (stopped) {
            answer.put("stopped", "The user stopped the recording");
        }
        if (seconds == 0 && tracing) {
            answer.put("tracing", "on: turn it off with trace_control (action disable) when you are done");
        }
        answer.put("note", "The files have real data: do not commit " + folder
                           + ", and tell the user where it is");
        if (recording.withReply() > 0) {
            answer.put("next", REPLAY + " with this routeId and folder sends the messages again and compares");
        }
        return answer.toJson();
    }

    /** Whether the values of sensitive headers are hidden: unless the mask argument is false. */
    static boolean isMasked(String mask) {
        return mask == null || !"false".equalsIgnoreCase(mask.strip());
    }

    /** Records the messages, and answers whether it was not stopped. */
    private static boolean record(
            MessageRecording recording, CamelProcess process, int seconds, MessageToolsListener.Recording listener)
            throws IOException, InterruptedException {
        boolean goOn = true;
        BooleanSupplier running = () -> ProcessHandle.of(process.pid()).map(ProcessHandle::isAlive).orElse(false);
        boolean turnOn = seconds > 0 && !MessageRecording.isTracing(process);
        if (turnOn) {
            // the traces of an earlier recording, maybe of a route that was changed since
            recording.skipTraced();
            MessageRecording.setTracing(process, true);
        }
        try {
            long start = System.nanoTime();
            while (seconds > 0 && !recording.read()) {
                goOn = listener.saved(recording.saved());
                if (!goOn || !running.getAsBoolean() || System.nanoTime() - start >= seconds * 1_000_000_000L) {
                    break;
                }
                Thread.sleep(250);
            }
            // the last messages, or their answers, may not be in the trace file yet
            recording.readLast(running);
            recording.finish();
            listener.saved(recording.saved());
        } finally {
            if (turnOn && running.getAsBoolean()) {
                MessageRecording.setTracing(process, false);
            }
        }
        return goOn;
    }

    private static String nothingRecorded(String route, int seconds, boolean tracing, String refused) {
        if (!refused.isEmpty()) {
            return "No messages of route " + route + " recorded" + refused;
        }
        if (seconds > 0) {
            return "No messages came to route " + route + " in " + seconds + " seconds";
        }
        return "No messages of route " + route + " in the traces: " + (tracing
                ? "" : "message tracing is off, turn it on with trace_control (action enable), ")
               + "send messages to the route, and record again. Or give seconds to wait for messages from outside";
    }

    /** Each reason once, when there are any. */
    private static void putReasons(JsonObject answer, String key, Iterable<String> reasons) {
        Set<String> once = new LinkedHashSet<>();
        reasons.forEach(once::add);
        if (!once.isEmpty()) {
            answer.put(key, new JsonArray(once));
        }
    }

    // ---- replay ----

    private static String replay(ToolContext ctx, Map<String, String> args) {
        String route = required(args, "routeId");
        String folder = required(args, "folder");
        int timeout = ToolLimits.limit("timeout", args.get("timeout"), DEFAULT_TIMEOUT);
        CamelProcess process = process(ctx);
        Path path = folder(directory(ctx, args, process), folder);
        if (!Files.isDirectory(path)) {
            throw new ToolExecutionException(
                    "There is no recording in " + path + ": record messages of the route with record_messages first");
        }
        try {
            MessageReplay.Options options = new MessageReplay.Options(
                    route, path, MessageReplay.ignore(args.get("ignore")), false, timeout, args.get("delay"));
            MessageReplay replay = new MessageReplay(options);
            List<String> all = MessageReplay.names(path);
            List<String> names = select(all, args.get("messages"));
            MessageToolsListener.Replaying listener
                    = ctx.messageToolsListener().replaying(process.pid(), options, names, names.size() == all.size());
            boolean[] stopped = new boolean[1];
            List<Result> results = replay(replay, process, names, listener, stopped);
            List<String> left = names.subList(results.size(), names.size());
            if (stopped[0] && !left.isEmpty()) {
                JsonObject answer = answer(replay.route(), folder, results, List.of());
                answer.put("stopped", "The user stopped the replay before " + ranges(left)
                                      + ": do not go on unless the user asks for it");
                return answer.toJson();
            }
            return answer(replay.route(), folder, results, left).toJson();
        } catch (IOException e) {
            throw new ToolExecutionException("Cannot replay " + path + ": " + e.getMessage());
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new ToolExecutionException("The replay was interrupted");
        } catch (CliException e) {
            // the real systems are for the user to call
            throw new ToolExecutionException(
                    e.getMessage().replace(MessageReplay.OR_ALLOW_REMOTE,
                            ": stop it with camel_control, and start it with camel_run and that value as stub. To"
                                                                          + " call the real systems is for the user to"
                                                                          + " decide, with camel cmd replay"
                                                                          + " --allow-remote"));
        }
    }

    /** Replays the messages until the user stops it, or it takes too long. */
    private static List<Result> replay(
            MessageReplay replay, CamelProcess process, List<String> names, MessageToolsListener.Replaying listener,
            boolean[] stopped)
            throws IOException, InterruptedException {
        long start = System.nanoTime();
        String error = "The replay was interrupted";
        try {
            List<Result> results = replay.replay(process, names::contains, r -> {
                stopped[0] = !listener.test(r);
                return !stopped[0] && System.nanoTime() - start < MAX_REPLAY * 1_000_000;
            });
            error = null;
            return results;
        } catch (IOException | RuntimeException e) {
            error = e.getMessage() != null ? e.getMessage() : e.toString();
            throw e;
        } finally {
            listener.ended(error);
        }
    }

    /** The names of the messages that a text such as 003 or 001,021-040 names; all of them without a text. */
    static List<String> select(List<String> names, String text) {
        if (text == null || text.isBlank() || "all".equalsIgnoreCase(text.strip())) {
            return names;
        }
        Set<String> selected = new LinkedHashSet<>();
        for (String part : text.split(",")) {
            String s = part.strip();
            List<String> found = names.stream().filter(n -> n.equals(s) || inRange(n, s)).toList();
            if (found.isEmpty()) {
                throw new ToolExecutionException("No message " + s + " in the recording. It has " + ranges(names));
            }
            selected.addAll(found);
        }
        return names.stream().filter(selected::contains).toList();
    }

    /** Whether the name is a number that the range has: 3, or 3-12, with leading zeros or without. */
    private static boolean inRange(String name, String range) {
        if (!name.matches("\\d{1,9}") || !range.matches("\\d{1,9}(\\s*-\\s*\\d{1,9})?")) {
            return false;
        }
        String[] ends = range.split("-");
        int n = Integer.parseInt(name);
        return n >= Integer.parseInt(ends[0].strip()) && n <= Integer.parseInt(ends[ends.length - 1].strip());
    }

    /** The names as a short text that {@link #select} takes: 001-003,007. */
    static String ranges(List<String> names) {
        List<String> answer = new ArrayList<>();
        int i = 0;
        while (i < names.size()) {
            int last = i;
            while (last + 1 < names.size() && follows(names.get(last), names.get(last + 1))) {
                last++;
            }
            answer.add(last == i ? names.get(i) : names.get(i) + "-" + names.get(last));
            i = last + 1;
        }
        return String.join(",", answer);
    }

    private static boolean follows(String name, String next) {
        return name.matches("\\d{1,9}") && next.matches("\\d{1,9}")
                && Integer.parseInt(next) == Integer.parseInt(name) + 1;
    }

    /** The outcome, with the messages that are not the same: the first ones with their differences. */
    static JsonObject answer(String route, String folder, List<Result> results, List<String> left) {
        Limits limits = results.size() == 1 && left.isEmpty() ? Limits.ONE : Limits.SEVERAL;
        JsonObject answer = MessageReplay.json(route, results);
        answer.remove("results");
        answer.remove("route");
        answer.put("routeId", route);
        answer.put("folder", folder);
        List<Result> tell = results.stream().filter(r -> !Result.SAME.equals(r.status())).toList();
        if (!tell.isEmpty()) {
            JsonArray list = new JsonArray();
            tell.stream().limit(limits.results()).forEach(r -> list.add(limit(MessageReplay.json(r), limits)));
            answer.put("results", list);
        }
        if (tell.size() > limits.results()) {
            answer.put("notShown", ranges(tell.stream().skip(limits.results()).map(Result::message).toList())
                                   + ": not the same either, ask for them with messages");
        }
        if (!left.isEmpty()) {
            answer.put("next", "The replay ended after " + MAX_REPLAY / 1000 + " seconds: go on with messages="
                               + ranges(left));
        }
        return answer;
    }

    /** The result of a message with not too many differences and calls, and long values cut. */
    private static JsonObject limit(JsonObject result, Limits limits) {
        for (String key : List.of("differences", "calls")) {
            if (result.get(key) instanceof JsonArray list) {
                JsonArray some = new JsonArray();
                list.stream().limit(limits.differences()).forEach(some::add);
                for (Object o : some) {
                    if (o instanceof JsonObject jo) {
                        jo.replaceAll((k, v) -> v instanceof String s ? cut(s, limits.value()) : v);
                    }
                }
                result.put(key, some);
                if (list.size() > some.size()) {
                    result.put("more" + Character.toUpperCase(key.charAt(0)) + key.substring(1),
                            list.size() - some.size());
                }
            }
        }
        return result;
    }

    private static String cut(String value, int max) {
        return value.length() > max ? value.substring(0, max) + "... (" + value.length() + " characters)" : value;
    }

    // ---- both ----

    private static String required(Map<String, String> args, String name) {
        String value = args.get(name);
        if (value == null || value.isBlank()) {
            throw new ToolExecutionException(name + " is required");
        }
        return value.strip();
    }

    private static int atMost(String name, Map<String, String> args, int defaultValue, int max) {
        int value = ToolLimits.limit(name, args.get(name), defaultValue);
        if (value > max) {
            throw new ToolExecutionException(name + " must be at most " + max + ", was: " + value);
        }
        return value;
    }

    private static CamelProcess process(ToolContext ctx) {
        ctx.requireProcess();
        List<CamelProcess> found = ProcessFinder.find(String.valueOf(ctx.pid()));
        if (found.size() != 1) {
            throw new ToolExecutionException("The integration with pid " + ctx.pid() + " does not run any more");
        }
        return found.get(0);
    }

    private static List<String> routes(CamelProcess process) {
        List<String> answer = new ArrayList<>();
        if (process.status() != null && process.status().get("routes") instanceof JsonArray routes) {
            for (Object o : routes) {
                if (o instanceof JsonObject route && route.getString("routeId") != null) {
                    answer.add(route.getString("routeId"));
                }
            }
        }
        return answer;
    }

    /** The directory of the folder: the one the call names, else where the integration runs. */
    private static Path directory(ToolContext ctx, Map<String, String> args, CamelProcess process) {
        String directory = args.get("directory");
        if ((directory == null || directory.isBlank()) && process.status() != null
                && process.status().get("runtime") instanceof JsonObject runtime) {
            directory = runtime.getString("directory");
        }
        return ctx.resolveDirectory(directory);
    }

    private static Path folder(Path directory, String folder) {
        try {
            return AuthoringTools.resolveFile(directory, folder);
        } catch (ToolExecutionException e) {
            throw new ToolExecutionException(
                    "The folder must be inside the directory " + directory + ", was: " + folder);
        }
    }
}
