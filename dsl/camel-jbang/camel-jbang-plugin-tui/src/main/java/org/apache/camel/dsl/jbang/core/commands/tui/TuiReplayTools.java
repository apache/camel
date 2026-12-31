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
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import org.apache.camel.dsl.jbang.core.commands.action.MessageRecording;
import org.apache.camel.dsl.jbang.core.commands.action.MessageReplay;
import org.apache.camel.dsl.jbang.core.commands.action.MessageReplay.Result;
import org.apache.camel.dsl.jbang.core.commands.ai.MessageToolsListener;
import org.apache.camel.dsl.jbang.core.commands.ai.ToolConfirms;
import org.apache.camel.dsl.jbang.core.commands.ai.ToolContext;
import org.apache.camel.dsl.jbang.core.commands.ai.ToolExecutionException;
import org.apache.camel.dsl.jbang.core.commands.ai.ToolRegistry;
import org.apache.camel.util.json.JsonObject;
import org.apache.camel.util.json.Jsoner;

import static org.apache.camel.dsl.jbang.core.commands.tui.TuiToolDefinitions.propDef;
import static org.apache.camel.dsl.jbang.core.commands.tui.TuiToolDefinitions.toolDef;

/**
 * The tools that record the messages of a route and replay them after a change (CAMEL-29092): those of
 * {@code camel ask} and the MCP server, for the selected integration. What they do shows on the screen as if the user
 * did it: a recording at the bottom of the Inspect tab, and the report of a replay on the Replay tab, where the user
 * can stop it or replay it again. One recording and one replay run at a time, whoever started it.
 */
final class TuiReplayTools {

    static final String TRACE = "tui_trace_control";
    static final String RECORD = "tui_record_messages";
    static final String REPLAY = "tui_replay_messages";

    /** The tools, which the core set gets once messages were recorded or replayed. */
    static final List<String> TOOLS = List.of(TRACE, RECORD, REPLAY);

    /** Starts the integration with stubs, which a replay needs: offered with the others. */
    static final String RUN = "camel_run";

    // the names in the texts of the shared tools
    private static final Map<String, String> NAMES
            = Map.of("trace_control", TRACE, "record_messages", RECORD, "replay_messages", REPLAY);
    private static final Pattern NAME = Pattern.compile("\\b(" + String.join("|", NAMES.keySet()) + ")\\b");
    // what changes how the route works, so the same replay can have another outcome
    private static final Set<String> CHANGES = Set.of(TuiToolRegistry.WRITE_TOOL, TuiToolRegistry.EDIT_TOOL,
            TuiToolRegistry.CONTROL_TOOL, RUN);

    private TuiReplayTools() {
    }

    /** The tools, with short texts: a model gets them with every question. */
    static List<TuiTool> definitions(TuiToolRegistry registry) {
        return List.of(
                tool(registry, "trace_control", toolDef(
                        TRACE,
                        "Turns message tracing of the selected integration on or off.",
                        Map.of("action", propDef("string", "enable or disable")),
                        List.of("action"))),
                tool(registry, "record_messages", toolDef(
                        RECORD,
                        "Records the messages of a route to a folder after the user confirms, with its answers and its"
                                + " calls to external systems, for " + REPLAY + ". Takes the messages traced so far ("
                                + TRACE + " first, then send them), or waits for new ones with seconds.",
                        Map.of("routeId", propDef("string", "Route id"),
                                "folder", propDef("string", "New folder in the project (default recordings/<route>)"),
                                "count", propDef("integer", "At most this many (default 20)"),
                                "seconds", propDef("integer", "Wait for messages, at most 120; traces meanwhile"),
                                "mask", propDef("boolean", "false keeps secret headers: only when the user agrees")),
                        List.of("routeId"))),
                tool(registry, "replay_messages", toolDef(
                        REPLAY,
                        "Sends recorded messages to a route again, such as after a change, and compares its answers and"
                                + " its calls to external systems with the recording. These must be stubbed"
                                + " (camel_run with stub).",
                        Map.of("routeId", propDef("string", "Route id"),
                                "folder", propDef("string", "Folder of the recording"),
                                "messages", propDef("string",
                                        "Such as 003 or 001,021-040 (default all); one gives its differences in full"),
                                "ignore", propDef("string",
                                        "What differs each time: /createdAt, /items/*/id, header:name, or calls"),
                                "delay", propDef("string", "Of the stubs: recorded (default), none, or a factor")),
                        List.of("routeId", "folder"))));
    }

    private static TuiTool tool(TuiToolRegistry registry, String shared, JsonObject def) {
        // only what the tool offers: the folder is always in that of the integration
        JsonObject properties = (JsonObject) ((JsonObject) def.get("inputSchema")).get("properties");
        Set<String> offered = Set.copyOf(properties.keySet());
        return TuiToolDefinitions.tool(def, args -> call(registry, shared, args, offered));
    }

    /** The text with the names that the tools have in the TUI. */
    static String names(String text) {
        Matcher m = NAME.matcher(text);
        return m.replaceAll(r -> NAMES.get(r.group(1)));
    }

    /**
     * Counts a call of the AI in a turn, and answers how many times it was made with the same arguments: a replay
     * starts again after a change, as it is made to be repeated.
     */
    static int repeats(Map<String, Integer> counts, String tool, String key) {
        if (CHANGES.contains(tool)) {
            counts.keySet().removeIf(k -> k.startsWith(REPLAY + " "));
        }
        return counts.merge(key, 1, Integer::sum);
    }

    private static String call(
            TuiToolRegistry registry, String shared, Map<String, Object> given, Set<String> offered) {
        McpFacade facade = registry.facade();
        ToolContext ctx = registry.sharedContext();
        if (facade == null || !ctx.hasProcess()) {
            throw new ToolExecutionException("No running integration is selected");
        }
        // the user may select another integration before the answer to the question
        ctx.setMessageToolsListener(new OnScreen(facade, facade.getSelectedIntegrationName()));
        Map<String, String> args = new HashMap<>(TuiToolRegistry.stringArgs(given));
        args.keySet().retainAll(offered);
        Path directory = facade.selectedProjectDirectory();
        if (directory != null) {
            // the same as on the screens
            args.put("directory", directory.toString());
        }
        if (RECORD.equals(NAMES.get(shared))) {
            JsonObject rejected
                    = facade.confirm(ToolConfirms.record(args.get("routeId"), args.get("folder"), args.get("mask")));
            if (rejected != null) {
                return Jsoner.serialize(rejected);
            }
        }
        try {
            return answer(shared, ToolRegistry.execute(shared, ctx, args));
        } catch (ToolExecutionException e) {
            throw new ToolExecutionException(names(e.getMessage()), e);
        }
    }

    private static String answer(String shared, Object result) {
        JsonObject answer = result == null ? null : Jsoner.deserialize(result.toString(), (JsonObject) null);
        if (answer == null) {
            // the trace tool may answer with a text
            return result == null ? "" : result.toString();
        }
        // not in the messages of the route
        answer.replaceAll((key, value) -> value instanceof String s ? names(s) : value);
        if (REPLAY.equals(NAMES.get(shared))) {
            answer.put("screen", "The user has this report on the Replay tab (under More > Project)");
        }
        return answer.toJson();
    }

    /** Shows what the tools do on the screens of the TUI. */
    record OnScreen(McpFacade facade, String integration) implements MessageToolsListener {

        @Override
        public Recording recording(long pid, MessageRecording.Options options, String folder) {
            MessageRecordings recordings = facade.messageRecordings();
            MessageRecordings.Run run = recordings.begin(new MessageRecordings.Request(
                    Long.toString(pid), integration, options.route(), options.folder(), folder, options.count(),
                    options.mask()));
            if (run == null) {
                throw new ToolExecutionException(
                        "Another recording runs: wait until it ends, or ask the user to stop it (r on the Inspect tab)");
            }
            return new Recording() {
                @Override
                public boolean saved(int saved) {
                    run.saved(saved);
                    return !run.isStopped();
                }

                @Override
                public void ended(int withReply) {
                    recordings.end(run, withReply);
                }
            };
        }

        @Override
        public Replaying replaying(long pid, MessageReplay.Options options, List<String> messages, boolean all) {
            MessageReplays.Run run = facade.messageReplays().begin(new MessageReplays.Request(
                    Long.toString(pid), integration, options.endpoint(), options.folder(),
                    options.delay() == null ? "recorded" : options.delay(), options.ignore(),
                    all ? List.of() : List.copyOf(messages)), messages.size());
            if (run == null) {
                throw new ToolExecutionException(
                        "Another replay runs: wait until it ends, or ask the user to stop it (s on the Replay tab)");
            }
            return new Replaying() {
                @Override
                public boolean test(Result result) {
                    return run.add(result);
                }

                @Override
                public void ended(String error) {
                    // the screen has no such option
                    run.end(error == null ? null : error.replace(MessageReplay.OR_ALLOW_REMOTE, ""));
                }
            };
        }
    }
}
