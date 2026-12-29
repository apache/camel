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

import java.nio.file.Path;
import java.util.List;

import org.aesh.command.CommandDefinition;
import org.aesh.command.option.Argument;
import org.aesh.command.option.Option;
import org.apache.camel.dsl.jbang.core.commands.action.MessageReplay.Result;
import org.apache.camel.dsl.jbang.core.common.CliExitCode;
import org.apache.camel.dsl.jbang.core.common.JsonOutput;
import org.apache.camel.dsl.jbang.core.common.ProcessFinder.CamelProcess;
import org.apache.camel.dsl.jbang.core.common.TimeoutConverter;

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

    @Override
    public Integer doCall() throws Exception {
        MessageReplay replay = new MessageReplay(
                new MessageReplay.Options(
                        endpoint, Path.of(from), MessageReplay.ignore(ignore), allowRemote, timeout, delay));
        // what is wrong with the folder is told also when the integration does not run
        MessageReplay.count(Path.of(from));
        CamelProcess process = findOne(name);
        List<Result> results = replay.replay(process, result -> {
            if (!jsonOutput) {
                print(result);
            }
            return true;
        });
        long same = MessageReplay.count(results, Result.SAME);
        long different = MessageReplay.count(results, Result.DIFFERENT);
        if (jsonOutput) {
            JsonOutput.print(printer(), MessageReplay.json(replay.route(), results));
        } else {
            printer().println(same + " of " + (same + different) + " the same"
                              + (same + different < results.size()
                                      ? " (" + MessageReplay.count(results, Result.SKIPPED) + " skipped)" : ""));
        }
        // when every message was skipped, nothing tells that the route answers the same
        return different > 0 || same == 0 ? CliExitCode.FAILURE : CliExitCode.OK;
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
}
