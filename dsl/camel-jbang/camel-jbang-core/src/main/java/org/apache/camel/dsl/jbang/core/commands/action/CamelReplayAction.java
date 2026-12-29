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
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Properties;
import java.util.stream.Collectors;
import java.util.stream.Stream;

import org.aesh.command.CommandDefinition;
import org.aesh.command.option.Argument;
import org.aesh.command.option.Option;
import org.apache.camel.catalog.DefaultCamelCatalog;
import org.apache.camel.cli.connector.RepeatedSend;
import org.apache.camel.dsl.jbang.core.common.ActionClient;
import org.apache.camel.dsl.jbang.core.common.ActionClient.ActionResult;
import org.apache.camel.dsl.jbang.core.common.CliException;
import org.apache.camel.dsl.jbang.core.common.CliExitCode;
import org.apache.camel.dsl.jbang.core.common.JsonOutput;
import org.apache.camel.dsl.jbang.core.common.ProcessFinder.CamelProcess;
import org.apache.camel.dsl.jbang.core.common.TimeoutConverter;
import org.apache.camel.util.FileUtil;
import org.apache.camel.util.json.JsonArray;
import org.apache.camel.util.json.JsonObject;

/**
 * Sends the messages {@code camel trace --save --with-reply} recorded to a route again, and compares what it answers
 * with the recorded answers (CAMEL-28994).
 */
@CommandDefinition(name = "replay",
                   description = "Send recorded messages to a route again and compare the answers with the recorded ones",
                   generateHelp = true,
                   footer = {
                           "Record the messages and the answers first: camel trace --save --with-reply.",
                           "The replay really runs the route, so it refuses when the route calls external",
                           "systems that are not stubbed. The exit code is 1 when an answer is different,",
                           "and 2 when it refuses.",
                           "",
                           "Examples:",
                           "  camel trace shop --save=recordings/orders --route=orders --with-reply",
                           "  camel cmd replay shop --endpoint=orders --from=recordings/orders",
                           "  camel cmd replay shop --endpoint=orders --from=recordings/orders --ignore=/createdAt,/items/*/id" })
public class CamelReplayAction extends ActionBaseCommand {

    private static final int MAX_DIFFERENCES = 10;
    private static final int MAX_VALUE = 60;

    @Argument(description = "Name or pid of running Camel integration")
    String name = "*";

    @Option(name = "endpoint", aliases = { "uri" }, required = true,
            description = "The route to send the messages to: its id, or the endpoint it starts from")
    String endpoint;

    @Option(name = "from", required = true,
            description = "The folder with the recorded messages and answers (see camel trace --save --with-reply)")
    String from;

    @Option(name = "ignore",
            description = "Values in a JSON answer that are different each time, as paths separated by comma, such as"
                          + " /createdAt,/items/*/id")
    String ignore;

    @Option(name = "allow-remote", hasValue = false,
            description = "Replay also when the route calls external systems that are not stubbed, which are then called"
                          + " for real")
    boolean allowRemote;

    @Option(name = "timeout",
            description = "Timeout waiting for the answer to a message, in millis or as a duration such as 30s",
            defaultValue = "20000", converter = TimeoutConverter.class)
    long timeout = 20000;

    @Option(name = "json", hasValue = false, description = "Output in JSON Format")
    boolean jsonOutput;

    /** How the replay of a message went. */
    private record Result(String message, String status, List<ReplyComparison.Difference> differences, String reason) {

        static final String SAME = "same";
        static final String DIFFERENT = "different";
        static final String SKIPPED = "skipped";
    }

    @Override
    public Integer doCall() throws Exception {
        if (timeout <= 0) {
            throw CliException.usage("--timeout must be more than 0, was: " + timeout);
        }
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
        CamelProcess process = findOne(name);
        String route = route(process);

        List<Result> results = new ArrayList<>();
        for (Path message : messages) {
            Result result = replay(process, route, message, comparison);
            results.add(result);
            if (!jsonOutput) {
                print(result);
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
        return different > 0 ? CliExitCode.FAILURE : CliExitCode.OK;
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
     * The id of the route to replay to.
     *
     * @throws CliException when there is no such route, it cannot be sent to, or it calls external systems for real
     */
    private String route(CamelProcess process) {
        JsonObject structure = ActionClient.execute(process, "route-structure", root -> root.put("filter", "*"),
                ActionClient.DEFAULT_TIMEOUT).orThrow();
        ExternalCalls calls = new ExternalCalls(new DefaultCamelCatalog(), structure, process.status());
        String route = calls.findRoute(endpoint);
        if (route == null) {
            throw CliException.notFound("No route with the id, or that starts from, " + endpoint + ". The routes are: "
                                        + String.join(", ", calls.routeIds()));
        }
        String reason = calls.cannotSendTo(route);
        if (reason != null) {
            throw CliException.usage(reason);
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
        return route;
    }

    private Result replay(CamelProcess process, String route, Path message, ReplyComparison comparison)
            throws IOException {
        String number = name(message);
        TraceRecorder.Reply recorded = TraceRecorder.readReply(message.toAbsolutePath().getParent(), number);
        if (recorded == null) {
            return new Result(number, Result.SKIPPED, List.of(), "no answer was recorded");
        }
        JsonArray headers = headers(message);
        // wait longer than the timeout of sending
        ActionResult result = ActionClient.execute(process, "send", root -> {
            root.put("endpoint", route);
            root.put("exchangePattern", "InOut");
            root.put("pollTimeout", timeout);
            root.put("bodyMaxChars", "0");
            root.put("body", "file:" + message.toAbsolutePath());
            root.put("headers", headers);
        }, timeout + 10000);
        JsonObject jo = result.reply();
        if (jo == null) {
            // the integration stopped, or does not answer: the next messages would fail as well
            throw new CliException(result.exitCode(), result.error());
        }
        String status = jo.getString("status");
        if ("timeout".equals(status)) {
            return new Result(number, Result.DIFFERENT, List.of(), "no answer within " + timeout + " millis");
        }
        JsonObject exception = jo.getMap("exception");
        if (exception == null && !"success".equals(status)) {
            throw CliException.failure(result.error() != null ? result.error() : "The message was not sent: " + status);
        }
        TraceRecorder.Reply now = TraceRecorder.reply(jo.getMap("message"), exception, false);
        if (now.refused() != null) {
            return new Result(number, Result.SKIPPED, List.of(), "the answer cannot be compared: " + now.refused());
        }
        String target = jo.getString("endpoint");
        boolean http = target != null && target.startsWith("rest:");
        List<ReplyComparison.Difference> differences = comparison.compare(recorded, now, http);
        if (!differences.isEmpty()) {
            return new Result(number, Result.DIFFERENT, differences, null);
        }
        Integer code = http && now.isFailed() ? ReplyComparison.statusCode(now) : null;
        return new Result(
                number, Result.SAME, List.of(),
                code != null ? "status code " + code + ", the body is not compared" : null);
    }

    /** The headers of a message, from the properties file next to it. */
    private static JsonArray headers(Path message) throws IOException {
        JsonArray answer = new JsonArray();
        Path file = message.resolveSibling(name(message) + ".properties");
        if (Files.isRegularFile(file)) {
            Properties properties = new Properties();
            try (InputStream is = Files.newInputStream(file)) {
                properties.load(is);
            }
            properties.stringPropertyNames().stream().sorted().forEach(key -> {
                JsonObject header = new JsonObject();
                header.put("key", key);
                header.put("value", properties.getProperty(key));
                answer.add(header);
            });
        }
        return answer;
    }

    private void print(Result result) {
        printer().println(result.message() + "  " + result.status()
                          + (result.reason() != null ? " (" + result.reason() + ")" : ""));
        result.differences().stream().limit(MAX_DIFFERENCES).forEach(d -> {
            printer().println("     " + d.where());
            printer().println("       recorded  " + cap(d.recorded()));
            printer().println("       now       " + cap(d.now()));
        });
        if (result.differences().size() > MAX_DIFFERENCES) {
            printer().println("     ... and " + (result.differences().size() - MAX_DIFFERENCES)
                              + " more (use --json to see all)");
        }
    }

    private static String cap(String value) {
        String text = value.strip().replaceAll("\\s+", " ");
        return text.length() > MAX_VALUE ? text.substring(0, MAX_VALUE) + "..." : text;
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
            if (r.reason() != null) {
                jo.put("reason", r.reason());
            }
            if (!r.differences().isEmpty()) {
                JsonArray differences = new JsonArray();
                for (ReplyComparison.Difference d : r.differences()) {
                    JsonObject difference = new JsonObject();
                    difference.put("where", d.where());
                    difference.put("recorded", d.recorded());
                    difference.put("now", d.now());
                    differences.add(difference);
                }
                jo.put("differences", differences);
            }
            list.add(jo);
        }
        answer.put("results", list);
        return answer;
    }
}
