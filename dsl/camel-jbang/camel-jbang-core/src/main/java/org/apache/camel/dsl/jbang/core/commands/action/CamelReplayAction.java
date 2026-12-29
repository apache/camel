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
import java.util.regex.Pattern;
import java.util.stream.Collectors;
import java.util.stream.Stream;

import org.aesh.command.CommandDefinition;
import org.aesh.command.option.Argument;
import org.aesh.command.option.Option;
import org.apache.camel.catalog.DefaultCamelCatalog;
import org.apache.camel.cli.connector.RecordedTypes;
import org.apache.camel.cli.connector.RepeatedSend;
import org.apache.camel.dsl.jbang.core.common.ActionClient;
import org.apache.camel.dsl.jbang.core.common.ActionClient.ActionResult;
import org.apache.camel.dsl.jbang.core.common.CliException;
import org.apache.camel.dsl.jbang.core.common.CliExitCode;
import org.apache.camel.dsl.jbang.core.common.JsonOutput;
import org.apache.camel.dsl.jbang.core.common.ProcessFinder.CamelProcess;
import org.apache.camel.dsl.jbang.core.common.TimeoutConverter;
import org.apache.camel.dsl.jbang.run.common.VersionHelper;
import org.apache.camel.util.FileUtil;
import org.apache.camel.util.json.JsonArray;
import org.apache.camel.util.json.JsonObject;

/**
 * Sends the messages {@code camel trace --save --with-reply} recorded to a route again, and compares what it answers
 * with the recorded answers (CAMEL-28994). A route that takes HTTP requests gets the recorded request over HTTP
 * (CAMEL-29019).
 */
@CommandDefinition(name = "replay",
                   description = "Send recorded messages to a route again and compare the answers, and what the route sends, with"
                                 + " the recorded ones",
                   generateHelp = true,
                   footer = {
                           "Record the messages and the answers first: camel trace --save --with-reply.",
                           "The replay really runs the route, so it refuses when the route calls external",
                           "systems that are not stubbed. The exit code is 1 when a message is different,",
                           "and 2 when it refuses.",
                           "A route that starts from platform-http, or is one of the Rest DSL, gets the",
                           "recorded request over HTTP.",
                           "The stub of an external system gives the answer that was recorded, after the",
                           "time the real system took (see --delay). What the route sends to these",
                           "systems is compared as well.",
                           "",
                           "Examples:",
                           "  camel trace shop --save=recordings/orders --route=orders --with-reply",
                           "  camel cmd replay shop --endpoint=orders --from=recordings/orders",
                           "  camel cmd replay shop --endpoint=orders --from=recordings/orders --ignore=/createdAt,/items/*/id" })
public class CamelReplayAction extends ActionBaseCommand {

    private static final int MAX_DIFFERENCES = 10;
    private static final int MAX_VALUE = 60;
    // a stream or a file, whose text is as good
    private static final Pattern TEXTS = Pattern.compile("(Stream|StreamCache|Reader|File|Path)$");

    @Argument(description = "Name or pid of running Camel integration")
    String name = "*";

    @Option(name = "endpoint", aliases = { "uri" }, required = true,
            description = "The route to send the messages to: its id, or the endpoint it starts from")
    String endpoint;

    @Option(name = "from", required = true,
            description = "The folder with the recorded messages and answers (see camel trace --save --with-reply)")
    String from;

    @Option(name = "ignore",
            description = "What is different each time, separated by comma: the path of a value in JSON such as /createdAt or"
                          + " /items/*/id, a header such as header:orderTime, or calls to compare the answers only")
    String ignore;

    @Option(name = "allow-remote", hasValue = false,
            description = "Replay also when the route calls external systems that are not stubbed, which are then called"
                          + " for real")
    boolean allowRemote;

    @Option(name = "timeout",
            description = "Timeout waiting for the answer to a message, in millis or as a duration such as 30s",
            defaultValue = "20000", converter = TimeoutConverter.class)
    long timeout = 20000;

    @Option(name = "delay",
            description = "How long the stub of an external system waits before it gives the recorded answer: recorded (as"
                          + " long as the real system took), none, or a factor of that time such as 0.5 or 3",
            defaultValue = "recorded")
    String delay = "recorded";

    @Option(name = "json", hasValue = false, description = "Output in JSON Format")
    boolean jsonOutput;

    private double factor = 1;
    // whether the recording has the calls to external systems
    private boolean callsRecorded;
    // the endpoints that the route calls less than it did, which the integration has to wait for only once
    private final Set<String> gone = new LinkedHashSet<>();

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
     */
    private record Result(String message, String status, List<ReplyComparison.Difference> differences, String reason,
            String request, List<String> notRestored, List<CallsComparison.Change> changes) {

        static final String SAME = "same";
        static final String DIFFERENT = "different";
        static final String SKIPPED = "skipped";

        Result(String message, String status, List<ReplyComparison.Difference> differences, String reason) {
            this(message, status, differences, reason, null, List.of(), List.of());
        }

        /** The same result, of a message that is an HTTP request. */
        Result of(TraceRecorder.Request r) {
            return new Result(message, status, differences, reason, r.method() + " " + r.path(), notRestored, changes);
        }

        /** The result together with what the route sent to external systems. */
        Result with(CallsComparison calls) {
            String s = calls.isSame() ? status : DIFFERENT;
            List<ReplyComparison.Difference> all = new ArrayList<>(differences);
            all.addAll(calls.differences());
            List<String> lost = new ArrayList<>(notRestored);
            lost.addAll(calls.notRestored());
            return new Result(message, s, all, reason, request, SAME.equals(s) ? List.of() : lost, calls.changes());
        }
    }

    @Override
    public Integer doCall() throws Exception {
        if (timeout <= 0) {
            throw CliException.usage("--timeout must be more than 0, was: " + timeout);
        }
        factor = factor(delay);
        ReplyComparison comparison;
        try {
            comparison = new ReplyComparison(
                    ignore == null
                            ? List.of()
                            : Arrays.stream(ignore.split(",")).map(String::strip).filter(s -> !s.isEmpty()).toList());
        } catch (IllegalArgumentException e) {
            throw CliException.usage(e.getMessage());
        }
        Path folder = Path.of(from);
        List<Path> messages = messages(folder);
        callsRecorded = RecordedCalls.isRecorded(messages);
        CamelProcess process = findOne(name);
        Target target = target(process);
        String route = target.route();
        HttpRoute http = HttpRoute.of(process.status(), route);

        List<Result> results = new ArrayList<>();
        // redirects are answers to compare
        try (HttpClient client = HttpClient.newBuilder().version(HttpClient.Version.HTTP_1_1)
                .followRedirects(HttpClient.Redirect.NEVER).connectTimeout(Duration.ofSeconds(10)).build()) {
            for (Path message : messages) {
                Result result = replay(process, target, http, client, message, comparison);
                results.add(result);
                if (!jsonOutput) {
                    print(result);
                }
            }
        }
        long same = count(results, Result.SAME);
        long different = count(results, Result.DIFFERENT);
        if (jsonOutput) {
            JsonOutput.print(printer(), json(route, results));
        } else {
            printer().println(same + " of " + (same + different) + " the same"
                              + (same + different < results.size()
                                      ? " (" + count(results, Result.SKIPPED) + " skipped)" : ""));
        }
        // when every message was skipped, nothing tells that the route answers the same
        return different > 0 || same == 0 ? CliExitCode.FAILURE : CliExitCode.OK;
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

    private static long count(List<Result> results, String status) {
        return results.stream().filter(r -> status.equals(r.status())).count();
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
                                     + ", or add --allow-remote to call them");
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
            return new Result(number, Result.DIFFERENT, differences, null, null, notRestored(source), List.of());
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

    private void print(Result result) {
        printer().println(result.message() + "  " + result.status()
                          + (result.request() != null ? "  " + cap(result.request()) : "")
                          + (result.reason() != null ? " (" + result.reason() + ")" : ""));
        result.differences().stream().limit(MAX_DIFFERENCES).forEach(d -> {
            printer().println("     " + (d.call() != null ? "sent to " + CallsComparison.show(d.call()) + ": " : "")
                              + d.where());
            printer().println("       recorded  " + cap(d.recorded()));
            printer().println("       now       " + cap(d.now()));
        });
        if (result.differences().size() > MAX_DIFFERENCES) {
            printer().println("     ... and " + (result.differences().size() - MAX_DIFFERENCES)
                              + " more (use --json to see all)");
        }
        result.changes().stream().limit(MAX_DIFFERENCES).forEach(c -> printer().println("     " + c.text()));
        if (result.changes().size() > MAX_DIFFERENCES) {
            printer().println("     ... and " + (result.changes().size() - MAX_DIFFERENCES)
                              + " more calls (use --json to see all)");
        }
        if (!result.notRestored().isEmpty()) {
            printer().println("     not given to the route as it was recorded: " + String.join(", ", result.notRestored()));
        }
    }

    private static String cap(String value) {
        return cap(value, MAX_VALUE);
    }

    static String cap(String value, int max) {
        String text = value.strip().replaceAll("\\s+", " ");
        return text.length() > max ? text.substring(0, max) + "..." : text;
    }

    private static JsonObject json(String route, List<Result> results) {
        JsonObject answer = new JsonObject();
        answer.put("route", route);
        answer.put("messages", results.size());
        for (String status : List.of(Result.SAME, Result.DIFFERENT, Result.SKIPPED)) {
            answer.put(status, count(results, status));
        }
        JsonArray list = new JsonArray();
        for (Result r : results) {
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
            list.add(jo);
        }
        answer.put("results", list);
        return answer;
    }
}
