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
package org.apache.camel.dsl.jbang.core.commands.action;

import java.io.IOException;
import java.net.http.HttpClient;
import java.net.http.HttpConnectTimeoutException;
import java.net.http.HttpTimeoutException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Predicate;
import java.util.regex.Pattern;
import java.util.stream.Collectors;
import java.util.stream.Stream;

import org.apache.camel.catalog.DefaultCamelCatalog;
import org.apache.camel.cli.connector.RecordedTypes;
import org.apache.camel.cli.connector.RepeatedSend;
import org.apache.camel.dsl.jbang.core.common.ActionClient;
import org.apache.camel.dsl.jbang.core.common.ActionClient.ActionResult;
import org.apache.camel.dsl.jbang.core.common.CliException;
import org.apache.camel.dsl.jbang.core.common.ProcessFinder.CamelProcess;
import org.apache.camel.dsl.jbang.run.common.VersionHelper;
import org.apache.camel.util.FileUtil;
import org.apache.camel.util.json.JsonArray;
import org.apache.camel.util.json.JsonObject;

/**
 * Sends the recorded messages of a route again, and compares what the route answers and sends with what was recorded:
 * {@code camel cmd replay}, and the Replay tab of the TUI (CAMEL-29031).
 */
public final class MessageReplay {

    /** The end of what the replay says when a system is not stubbed: the option to call it for real. */
    public static final String OR_ALLOW_REMOTE = ", or add --allow-remote to call them";

    // a stream or a file, whose text is as good
    private static final Pattern TEXTS = Pattern.compile("(Stream|StreamCache|Reader|File|Path)$");

    /**
     * What to replay.
     *
     * @param endpoint    the route to send the messages to: its id, or the endpoint it starts from
     * @param folder      the folder with the recorded messages and answers
     * @param ignore      what is different each time: the path of a value in JSON, header:name, or calls
     * @param allowRemote replay also when the route calls external systems that are not stubbed
     * @param timeout     how long to wait for an answer, in millis
     * @param delay       how long a stub waits: recorded, none, or a factor of the recorded time
     */
    public record Options(String endpoint, Path folder, List<String> ignore, boolean allowRemote, long timeout,
            String delay) {
    }

    /**
     * The route to replay to, whether a message is sent to it in memory (through direct, seda or a stub), and the calls
     * of the routes.
     */
    private record Target(String route, boolean inMemory, ExternalCalls external) {
    }

    /**
     * How the replay of a message went.
     *
     * @param differences what is not the same in the answer, and in what the route sends to external systems
     * @param notRestored what the route did not get as it was recorded, when the message is different
     * @param changes     the calls to external systems that are no longer made, or were not recorded
     * @param steps       every call to an external system, recorded or new, in the order they were recorded
     */
    public record Result(String message, String status, List<ReplyComparison.Difference> differences, String reason,
            String request, List<String> notRestored, List<CallsComparison.Change> changes,
            List<CallsComparison.Step> steps) {

        public static final String SAME = "same";
        public static final String DIFFERENT = "different";
        public static final String SKIPPED = "skipped";

        Result(String message, String status, List<ReplyComparison.Difference> differences, String reason) {
            this(message, status, differences, reason, null, List.of(), List.of(), List.of());
        }

        /** The same result, of a message that is an HTTP request. */
        Result of(TraceRecorder.Request r) {
            return new Result(
                    message, status, differences, reason, r.method() + " " + r.path(), notRestored, changes, steps);
        }

        /** The result together with what the route sent to external systems. */
        Result with(CallsComparison calls) {
            String s = calls.isSame() ? status : DIFFERENT;
            List<ReplyComparison.Difference> all = new ArrayList<>(differences);
            all.addAll(calls.differences());
            List<String> lost = new ArrayList<>(notRestored);
            lost.addAll(calls.notRestored());
            return new Result(
                    message, s, all, reason, request, SAME.equals(s) ? List.of() : lost, calls.changes(),
                    calls.steps());
        }

        /** The result without the differences that are to be ignored: the same when nothing else is different. */
        public Result ignoring(List<String> ignore) {
            ReplyComparison comparison = new ReplyComparison(ignore);
            List<ReplyComparison.Difference> left
                    = differences.stream().filter(d -> !comparison.isIgnored(d)).toList();
            if (left.size() == differences.size()) {
                return this;
            }
            boolean same = left.isEmpty() && changes.isEmpty() && reason == null;
            List<CallsComparison.Step> calls = steps.stream()
                    .map(c -> c.state() == CallsComparison.State.DIFFERENT
                            && left.stream().noneMatch(d -> c.endpoint().equals(d.call()))
                                    ? new CallsComparison.Step(c.endpoint(), CallsComparison.State.SAME) : c)
                    .toList();
            return new Result(
                    message, same ? SAME : status, left, reason, request, same ? List.of() : notRestored, changes, calls);
        }
    }

    private final String endpoint;
    private final Path folder;
    private final boolean allowRemote;
    private final long timeout;
    private final double factor;
    private final ReplyComparison comparison;
    // whether the recording has the calls to external systems
    private boolean callsRecorded;
    // the endpoints that the route calls less than it did, which the integration has to wait for only once
    private final Set<String> gone = new LinkedHashSet<>();
    private String route;

    /**
     * @throws CliException when an option is not valid
     */
    public MessageReplay(Options options) {
        if (options.timeout() <= 0) {
            throw CliException.usage("--timeout must be more than 0, was: " + options.timeout());
        }
        this.endpoint = options.endpoint();
        this.folder = options.folder();
        this.allowRemote = options.allowRemote();
        this.timeout = options.timeout();
        this.factor = factor(options.delay());
        try {
            this.comparison = new ReplyComparison(options.ignore());
        } catch (IllegalArgumentException e) {
            throw CliException.usage(e.getMessage());
        }
    }

    /** The id of the route, once it is known. */
    public String route() {
        return route;
    }

    /**
     * Replays the messages, one after the other.
     *
     * @param  process      the integration
     * @param  each         is given each result, and answers whether to go on
     * @return              the results
     * @throws CliException when the messages cannot be replayed
     */
    public List<Result> replay(CamelProcess process, Predicate<Result> each) throws IOException, InterruptedException {
        return replay(process, name -> true, each);
    }

    /**
     * Replays some of the messages, one after the other.
     *
     * @param  process      the integration
     * @param  which        whether to replay the message with a name, such as 001 (see {@link #names})
     * @param  each         is given each result, and answers whether to go on
     * @return              the results
     * @throws CliException when the messages cannot be replayed
     */
    public List<Result> replay(CamelProcess process, Predicate<String> which, Predicate<Result> each)
            throws IOException, InterruptedException {
        List<Path> messages = messages(folder);
        callsRecorded = RecordedCalls.isRecorded(messages);
        Target target = target(process);
        route = target.route();
        HttpRoute http = HttpRoute.of(process.status(), route);
        List<Result> results = new ArrayList<>();
        // redirects are answers to compare
        try (HttpClient client = HttpClient.newBuilder().version(HttpClient.Version.HTTP_1_1)
                .followRedirects(HttpClient.Redirect.NEVER).connectTimeout(Duration.ofSeconds(10)).build()) {
            for (Path message : messages) {
                if (!which.test(name(message))) {
                    continue;
                }
                Result result = replay(process, target, http, client, message, comparison);
                results.add(result);
                if (!each.test(result)) {
                    break;
                }
            }
        }
        return results;
    }

    /** What to ignore, as the text of the --ignore option. */
    public static List<String> ignore(String text) {
        return text == null
                ? List.of() : Arrays.stream(text.split(",")).map(String::strip).filter(s -> !s.isEmpty()).toList();
    }

    /** How many messages a folder has. */
    public static int count(Path folder) throws IOException {
        return messages(folder).size();
    }

    /** The names of the messages of a folder, in the order they are replayed: 001 for 001.json. */
    public static List<String> names(Path folder) throws IOException {
        return messages(folder).stream().map(MessageReplay::name).toList();
    }

    /** How many of the results have the status. */
    public static long count(List<Result> results, String status) {
        return results.stream().filter(r -> status.equals(r.status())).count();
    }

    private static double factor(String delay) {
        if (delay == null || "recorded".equals(delay)) {
            return 1;
        }
        if ("none".equals(delay)) {
            return 0;
        }
        if (delay.matches("\\d{1,4}(\\.\\d{1,4})?")) {
            return Double.parseDouble(delay);
        }
        throw CliException.usage("--delay must be recorded, none or a factor such as 0.5 or 3, was: " + delay);
    }

    /** The files with the recorded messages, of which at least one has a recorded answer. */
    private static List<Path> messages(Path folder) throws IOException {
        if (!Files.isDirectory(folder)) {
            throw CliException.usage("The folder with the recorded messages does not exist: " + folder);
        }
        List<Path> messages;
        try (Stream<Path> files = Files.list(folder)) {
            messages = files.filter(f -> Files.isRegularFile(f) && RepeatedSend.isMessage(f.getFileName().toString()))
                    .sorted().toList();
        }
        for (Path message : messages) {
            if (TraceRecorder.readReply(folder, name(message)) != null) {
                return messages;
            }
        }
        throw CliException.usage("The folder " + folder + " has no recorded answers to compare with: record them with"
                                 + " camel trace --save=<folder> --route=<id> --with-reply");
    }

    /** The name of a message: 001 for 001.json. */
    private static String name(Path message) {
        return FileUtil.stripExt(message.getFileName().toString());
    }

    /**
     * The route to replay to.
     *
     * @throws CliException when there is no such route, it cannot be sent to, or it calls external systems for real
     */
    private Target target(CamelProcess process) {
        JsonObject structure = ActionClient.execute(process, "route-structure", root -> root.put("filter", "*"),
                ActionClient.DEFAULT_TIMEOUT).orThrow();
        ExternalCalls calls = new ExternalCalls(new DefaultCamelCatalog(), structure, process.status());
        String route = calls.findRoute(endpoint);
        if (route == null) {
            throw CliException.notFound("No route with the id, or that starts from, " + endpoint + ". The routes are: "
                                        + String.join(", ", calls.routeIds()));
        }
        HttpRoute http = HttpRoute.of(process.status(), route);
        if (http == null && calls.from(route).startsWith("platform-http:")) {
            throw CliException.usage("Route " + route + " takes HTTP requests, but the port of the HTTP server of "
                                     + process.name() + " is not known. Start it with a fixed port, such as"
                                     + " server.port=8080 with Spring Boot");
        }
        if (http == null || !http.isPlatformHttp()) {
            String reason = calls.cannotSendTo(route);
            if (reason != null) {
                throw CliException.usage(reason);
            }
        }
        List<ExternalCalls.Call> external = allowRemote ? List.of() : calls.of(route);
        if (!external.isEmpty()) {
            String stubs = external.stream().map(ExternalCalls.Call::scheme).map(s -> s != null ? s : "remote").distinct()
                    .collect(Collectors.joining(","));
            throw CliException.usage("Route " + route + " calls systems that are not stubbed, and a replay would call"
                                     + " them for real:\n"
                                     + external.stream().map(c -> "  " + c.text()).collect(Collectors.joining("\n"))
                                     + "\nStart the integration with --stub="
                                     + (stubs.contains("remote") ? "remote" : stubs)
                                     + OR_ALLOW_REMOTE);
        }
        return new Target(route, http == null && !calls.from(route).startsWith("rest:"), calls);
    }

    /** Replays a message, together with the calls that the route made for it to external systems. */
    private Result replay(
            CamelProcess process, Target target, HttpRoute http, HttpClient client, Path message, ReplyComparison comparison)
            throws IOException, InterruptedException {
        // a message that is sent through the Rest DSL without its HTTP server known cannot carry them
        JsonArray calls = null;
        if (callsRecorded && takesTypes(process) && (http != null || target.inMemory())) {
            calls = RecordedCalls.read(message.toAbsolutePath().getParent(), name(message));
            if (calls == null) {
                // the route made none for this message
                calls = new JsonArray();
            }
        }
        // the stubs take that much longer
        long wait = timeout + (calls != null ? Math.round(RecordedCalls.elapsed(calls) * factor) : 0);
        AtomicReference<JsonObject> played = new AtomicReference<>();
        Result result = replay(process, target, http, client, message, comparison, calls, wait, played);
        if (calls == null || played.get() == null || Result.SKIPPED.equals(result.status())) {
            return result;
        }
        CallsComparison compared = CallsComparison.of(calls, played.get(), comparison, target.external()::isExternal);
        gone.addAll(compared.gone());
        return result.with(compared);
    }

    private Result replay(
            CamelProcess process, Target target, HttpRoute http, HttpClient client, Path message, ReplyComparison comparison,
            JsonArray calls, long wait, AtomicReference<JsonObject> played)
            throws IOException, InterruptedException {
        String route = target.route();
        String number = name(message);
        TraceRecorder.Reply recorded = TraceRecorder.readReply(message.toAbsolutePath().getParent(), number);
        if (recorded == null) {
            return new Result(number, Result.SKIPPED, List.of(), "no answer was recorded");
        }
        TraceRecorder.Request request = TraceRecorder.readRequest(message.toAbsolutePath().getParent(), number);
        if (http != null && request != null) {
            if (calls == null) {
                return request(route, http, client, message, request, recorded, comparison, wait).of(request);
            }
            // an HTTP request cannot carry them: they are for the next request of the route
            replayCalls(process, route, calls);
            try {
                return request(route, http, client, message, request, recorded, comparison, wait).of(request);
            } finally {
                played.set(replayCalls(process, null, null));
            }
        }
        if (http != null && http.isPlatformHttp()) {
            return new Result(
                    number, Result.SKIPPED, List.of(),
                    "no HTTP request was recorded: there is no " + number + ".request.properties");
        }
        TraceRecorder.Source source = target.inMemory() && takesTypes(process)
                ? TraceRecorder.readSource(message.toAbsolutePath().getParent(), number) : null;
        JsonArray headers = headers(message, source);
        // wait longer than the timeout of sending
        ActionResult result = ActionClient.execute(process, "send", root -> {
            root.put("endpoint", route);
            root.put("exchangePattern", "InOut");
            root.put("pollTimeout", wait);
            root.put("bodyMaxChars", "0");
            root.put("body", "file:" + message.toAbsolutePath());
            root.put("headers", headers);
            if (source != null) {
                root.put("types", source.types());
            }
            if (calls != null) {
                root.put("calls", calls);
                root.put("callsDelay", factor);
                root.put("callsGone", new JsonArray(gone));
                if (source == null) {
                    root.put("types", new JsonObject(Map.of(RecordedTypes.BODY, RecordedTypes.TEXT)));
                }
            }
        }, wait + 10000);
        JsonObject jo = result.reply();
        if (jo == null) {
            // the integration stopped, or does not answer: the next messages would fail as well
            throw new CliException(result.exitCode(), result.error());
        }
        played.set(jo.getMap("calls"));
        String status = jo.getString("status");
        if ("timeout".equals(status)) {
            return new Result(number, Result.DIFFERENT, List.of(), "no answer within " + wait + " millis");
        }
        JsonObject exception = jo.getMap("exception");
        if (exception == null && !"success".equals(status)) {
            throw CliException.failure(result.error() != null ? result.error() : "The message was not sent: " + status);
        }
        TraceRecorder.Reply now = TraceRecorder.reply(jo.getMap("message"), exception, false);
        if (now.refused() != null) {
            return new Result(number, Result.SKIPPED, List.of(), "the answer cannot be compared: " + now.refused());
        }
        String sentTo = jo.getString("endpoint");
        boolean rest = sentTo != null && sentTo.startsWith("rest:");
        List<ReplyComparison.Difference> differences = comparison.compare(recorded, now, rest);
        if (!differences.isEmpty()) {
            return new Result(number, Result.DIFFERENT, differences, null, null, notRestored(source), List.of(), List.of());
        }
        Integer code = rest && now.isFailed() ? ReplyComparison.statusCode(now) : null;
        return new Result(
                number, Result.SAME, List.of(),
                code != null ? "status code " + code + ", the body is not compared" : null);
    }

    /**
     * Gives the integration the recorded calls for the next request of the route, or without a route, ends that.
     *
     * @return what went differently than recorded, or null
     */
    private JsonObject replayCalls(CamelProcess process, String route, JsonArray calls) {
        ActionResult result = ActionClient.execute(process, "replay-calls", root -> {
            if (route != null) {
                root.put("route", route);
                root.put("calls", calls);
                root.put("callsDelay", factor);
            } else {
                root.put("callsGone", new JsonArray(gone));
            }
        }, ActionClient.DEFAULT_TIMEOUT);
        return result.reply() != null ? result.reply().getMap("calls") : null;
    }

    /** Sends the recorded HTTP request to the route, and compares the response. */
    private Result request(
            String route, HttpRoute http, HttpClient client, Path message, TraceRecorder.Request request,
            TraceRecorder.Reply recorded, ReplyComparison comparison, long wait)
            throws IOException, InterruptedException {
        String number = name(message);
        if (!http.serves(request)) {
            // not sent: another route may serve it
            return new Result(
                    number, Result.DIFFERENT, List.of(), "route " + route + " serves " + http.describe() + " only");
        }
        Map<String, String> headers = TraceRecorder.readProperties(message.resolveSibling(number + ".properties"));
        if (TraceRecorder.hasContentType(headers, "multipart/")) {
            return new Result(
                    number, Result.SKIPPED, List.of(), "a multipart form is not recorded as the client sent it");
        }
        TraceRecorder.Reply response;
        try {
            response = http.send(client, request, headers, Files.readAllBytes(message), wait);
        } catch (HttpConnectTimeoutException e) {
            throw noConnection(http, e);
        } catch (HttpTimeoutException e) {
            return new Result(number, Result.DIFFERENT, List.of(), "no answer within " + wait + " millis");
        } catch (IOException e) {
            throw noConnection(http, e);
        }
        List<ReplyComparison.Difference> differences = comparison.compareResponse(recorded, response, request.method());
        if (!differences.isEmpty()) {
            return new Result(number, Result.DIFFERENT, differences, null);
        }
        return new Result(
                number, Result.SAME, List.of(),
                recorded.isFailed()
                        ? "status code " + response.headers().get(TraceRecorder.HTTP_CODE) + ", the body was not recorded"
                        : null);
    }

    private static CliException noConnection(HttpRoute http, IOException e) {
        // the next messages would fail as well
        return CliException.failure("No answer from the HTTP server " + http.server() + ": "
                                    + (e.getMessage() != null ? e.getMessage() : e.getClass().getSimpleName()));
    }

    /** Whether the integration can make the recorded types again: an older one has no way to. */
    private static boolean takesTypes(CamelProcess process) {
        JsonObject context = ExternalCalls.map(process.status(), "context");
        String version = context != null ? context.getString("version") : null;
        // a snapshot of 4.25.0 can as well
        return version == null || VersionHelper.isGE(version.replaceFirst("-.*", ""), "4.25.0");
    }

    /** What the route did not get as it was recorded: a value of a type that is not made again. */
    private static List<String> notRestored(TraceRecorder.Source source) {
        List<String> answer = new ArrayList<>();
        if (source != null) {
            source.types().forEach((path, type) -> {
                if (!RecordedTypes.isKnown(type.toString()) && !TEXTS.matcher(type.toString()).find()) {
                    answer.add(path.replaceFirst("^header/", "header ") + " (" + type + ")");
                }
            });
        }
        return answer;
    }

    /** The headers of a message, from the properties file next to it, and those its source gave. */
    private static JsonArray headers(Path message, TraceRecorder.Source source) throws IOException {
        Map<String, Object> headers
                = new LinkedHashMap<>(TraceRecorder.readProperties(message.resolveSibling(name(message) + ".properties")));
        if (source != null) {
            headers.putAll(source.headers());
        }
        JsonArray answer = new JsonArray();
        headers.forEach((key, value) -> {
            JsonObject header = new JsonObject();
            header.put("key", key);
            header.put("value", value);
            answer.add(header);
        });
        return answer;
    }

    /** The results as {@code camel cmd replay --json} prints them. */
    public static JsonObject json(String route, List<Result> results) {
        JsonObject answer = new JsonObject();
        answer.put("route", route);
        answer.put("messages", results.size());
        for (String status : List.of(Result.SAME, Result.DIFFERENT, Result.SKIPPED)) {
            answer.put(status, count(results, status));
        }
        JsonArray list = new JsonArray();
        for (Result r : results) {
            list.add(json(r));
        }
        answer.put("results", list);
        return answer;
    }

    /** The result of a message as {@code camel cmd replay --json} prints it. */
    public static JsonObject json(Result r) {
        JsonObject jo = new JsonObject();
        jo.put("message", r.message());
        jo.put("status", r.status());
        if (r.request() != null) {
            jo.put("request", r.request());
        }
        if (r.reason() != null) {
            jo.put("reason", r.reason());
        }
        if (!r.differences().isEmpty()) {
            JsonArray differences = new JsonArray();
            for (ReplyComparison.Difference d : r.differences()) {
                JsonObject difference = new JsonObject();
                if (d.call() != null) {
                    difference.put("call", d.call());
                }
                difference.put("where", d.where());
                difference.put("recorded", d.recorded());
                difference.put("now", d.now());
                differences.add(difference);
            }
            jo.put("differences", differences);
        }
        if (!r.notRestored().isEmpty()) {
            jo.put("notRestored", new JsonArray(r.notRestored()));
        }
        if (!r.changes().isEmpty()) {
            JsonArray changes = new JsonArray();
            for (CallsComparison.Change c : r.changes()) {
                JsonObject change = new JsonObject();
                change.put("endpoint", c.endpoint());
                change.put("change", c.kind().name().toLowerCase(Locale.ROOT));
                changes.add(change);
            }
            jo.put("calls", changes);
        }
        return jo;
    }
}
