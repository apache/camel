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

import java.util.ArrayList;
import java.util.EnumSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

import org.apache.camel.dsl.jbang.core.commands.ai.ToolDescriptor;
import org.apache.camel.dsl.jbang.core.commands.ai.ToolRegistry;
import org.apache.camel.dsl.jbang.core.commands.tui.TuiToolRegistry.ToolDef;
import org.apache.camel.dsl.jbang.core.common.HeaderText;
import org.apache.camel.util.json.JsonArray;
import org.apache.camel.util.json.JsonObject;

import static org.apache.camel.dsl.jbang.core.commands.tui.TuiTool.Flag.CORE;
import static org.apache.camel.dsl.jbang.core.commands.tui.TuiTool.Flag.READ_ONLY;

/**
 * The MCP tools of the TUI, each defined once: the {@code camel_} authoring tools shared with every Camel MCP server
 * ({@link ToolRegistry#authoringTools()}) and the {@code tui_} tools that only make sense in front of the screen. A
 * {@code tui_} tool is one {@link #tool(JsonObject, TuiTool.Handler, TuiTool.Flag...)} entry: its name, description and
 * input schema, the handler that runs it (a {@code call*} method of {@link TuiToolRegistry}), and its flags,
 * {@link TuiTool.Flag#READ_ONLY} and {@link TuiTool.Flag#CORE}.
 */
final class TuiToolDefinitions {

    private TuiToolDefinitions() {
    }

    /**
     * Returns all tool definitions in registry order.
     */
    static List<TuiTool> all(TuiToolRegistry r) {
        List<TuiTool> tools = new ArrayList<>();
        addInteractionTools(tools, r);
        addStructuredDataTools(tools, r);
        addChaosTools(tools, r);
        tools.addAll(TuiReplayTools.definitions(r));
        addDiagramTools(tools, r);
        addSharedTools(tools, r);
        addCatalogTools(tools, r);
        addLogTools(tools, r);
        addExampleTools(tools, r);
        return List.copyOf(tools);
    }

    /**
     * The neutral authoring tools shared with camel-jbang-mcp (CAMEL-24695): defined once in the shared registry and
     * exposed here under the same {@code camel_} names, so an agent gets the same Camel through either MCP server.
     * Three of them get a TUI extra: camel_control also knows the TUI's stop-all and close actions, camel_get_log also
     * reads the log of an infra service, and camel_eval_expression asks the user first in a language that runs code.
     */
    private static void addSharedTools(List<TuiTool> tools, TuiToolRegistry r) {
        for (ToolDescriptor td : ToolRegistry.authoringTools()) {
            JsonObject schema = td.inputSchema();
            JsonObject properties = (JsonObject) schema.get("properties");
            // the TUI answers for the selected integration's Camel version; the argument would only cost tokens
            properties.remove("camelVersion");
            String description = td.description();
            if (TuiToolRegistry.CONTROL_TOOL.equals(td.name())) {
                description += " In the TUI also stop-all (every process) and close (a phantom project).";
                JsonObject action = (JsonObject) properties.get("action");
                action.put("description", action.getString("description") + ", or stop-all, close");
            } else if (TuiToolRegistry.LOG_TOOL.equals(td.name())) {
                description += " With infra=<alias> the log of an infra service instead.";
                properties.put("infra", propDef("string", "Infra service alias whose log to read instead"));
            } else if (TuiToolRegistry.EVAL_TOOL.equals(td.name())) {
                description += " A language that runs code, such as groovy, asks the user first.";
            }
            String name = td.name();
            tools.add(new TuiTool(
                    new ToolDef(name, description, schema), sharedFlags(td),
                    args -> r.executeSharedWithTuiExtras(name, args)));
        }
    }

    /**
     * Tools that read or drive the screen: screen text, events, state, captions, navigation, key presses, waiting, tape
     * recording, drawing, themes and actions.
     */
    private static void addInteractionTools(List<TuiTool> tools, TuiToolRegistry r) {
        tools.add(tool(toolDef(
                "tui_get_screen",
                "Returns the current TUI screen content as text. "
                                  + "Shows exactly what the user sees in their terminal. "
                                  + "Use ansi=true to include ANSI color codes for color-related questions. "
                                  + "Also returns a 'selection' field with structured metadata about the active list/table "
                                  + "(type, items, selectedIndex, totalItems, label) when available. "
                                  + "On tabs with master/detail panels, includes 'detailFocused' (true=detail, false=table).",
                Map.of("ansi", propDef("boolean", "Include ANSI color codes in the output (default false)"))), r::callGetScreen,
                READ_ONLY));
        tools.add(tool(toolDef(
                "tui_get_events",
                "Returns recent user input events (key presses, navigation). "
                                  + "Each event has a key, human-readable label, and timestamp.",
                Map.of("limit", propDef("integer", "Maximum number of events to return (default 50)"))), r::callGetEvents,
                READ_ONLY));
        tools.add(tool(toolDef(
                "tui_get_state",
                "Current TUI navigation state: active tab, selected integration and PID, integration count, the "
                                 + "active list/table selection, overlay flags and (on master/detail tabs) which "
                                 + "panel has focus.",
                Map.of()), args -> r.callGetState(), READ_ONLY, CORE));
        tools.add(tool(toolDef(
                "tui_show_caption",
                "Shows a caption message on the TUI screen with a typewriter animation. "
                                    + "Use this to display messages to the user. "
                                    + "Supports \\n for newlines.",
                Map.of("text", propDef("string", "The caption text to display"),
                        "duration", propDef("integer",
                                "Auto-dismiss after this many seconds. Caption won't block key events. "
                                                       + "If omitted, caption stays until dismissed by a key press.")),
                List.of("text")), r::callShowCaption));
        tools.add(tool(toolDef(
                "tui_navigate",
                "Changes what the user sees: switch tab, select an integration, select a route in the Diagram "
                                + "tab, or drill into a processor node. Every parameter is optional. Returns the screen "
                                + "and selection afterwards. Do not use it just to read data; the tui_get_* tools do that.",
                Map.of("tab", propDef("string", "Tab to switch to, e.g. Routes, Log, Diagram (see tui_get_options)"),
                        "integration", propDef("string", "Integration name or PID to select"),
                        "route", propDef("string", "Route ID to select in the Diagram tab"),
                        "node", propDef("string",
                                "Processor/EIP node ID to select inside the route (drills into 'route' first when given)"))),
                r::callNavigate, CORE));

        tools.add(tool(toolDef(
                "tui_send_keys",
                "Sends key presses to the active tab (not the AI panel's input). A human is watching, so pace "
                                 + "them as a skilled user types. Key names: Enter, Esc, Tab, Backspace, Delete, Up, Down, "
                                 + "Left, Right, Home, End, PgUp, PgDn, Space, F1-F12, or any single character. Modifiers: "
                                 + "Ctrl+x, Shift+x, Ctrl+Shift+x. Keys never answer a dialog that asks the user to "
                                 + "confirm an action (quit, a file write): only the user does.",
                Map.of("keys", propDef("array", "Array of key name strings to send"),
                        "delay", propDef("integer",
                                "Delay in milliseconds between keys (default 150, minimum 80)"),
                        "wait", propDef("boolean",
                                "Wait for all keys to be processed and return the resulting screen "
                                                   + "with selection metadata (default false)")),
                List.of("keys")), r::callSendKeys));
        tools.add(tool(toolDef(
                "tui_get_options",
                "Lists the tabs with a description of the data they provide, plus the running integrations. "
                                   + "The tabs are those that apply to the selected integration (SQL Query once it "
                                   + "reports a data source), or all of them when none is selected. "
                                   + "Use it when unsure which tab holds the data for a question (e.g. 'kafka offset' "
                                   + "-> Kafka tab), then read that tab with tui_get_table.",
                Map.of()), args -> r.callGetOptions(), READ_ONLY, CORE));
        tools.add(tool(toolDef(
                "tui_wait_for_idle",
                "Waits for the TUI to render new frames after an action. "
                                     + "Blocks until the specified number of new frames have been rendered, "
                                     + "ensuring the action has been processed. "
                                     + "Returns the screen content with selection metadata after settling. "
                                     + "Use after tui_navigate or tui_send_keys.",
                Map.of("timeout", propDef("integer",
                        "Maximum wait time in milliseconds (default 5000, max 30000)"),
                        "frames", propDef("integer",
                                "Number of new frames to wait for (default 2)"))),
                r::callWaitForIdle, READ_ONLY));
        tools.add(tool(toolDef(
                "tui_tape_start",
                "Start recording TUI interactions as a .tape file for demo playback. "
                                  + "All subsequent tui_send_keys calls will be captured as tape commands. "
                                  + "Stop recording with tui_tape_stop to get the tape content. "
                                  + "Replay with: camel tui monitor --record=<file>.tape",
                Map.of("title", propDef("string", "Description comment for the tape header"))), r::callTapeStart));
        tools.add(tool(toolDef(
                "tui_tape_stop",
                "Stop tape recording and return the generated .tape content. "
                                 + "The tape can be replayed with: camel tui monitor --record=<file>.tape",
                Map.of("save", propDef("boolean",
                        "If true, also save the tape to a local file (camel-tui-tape-<timestamp>.tape). Default false."))),
                r::callTapeStop));
        tools.add(tool(toolDef(
                "tui_sleep",
                "Pauses for the specified duration. "
                             + "When tape recording is active, inserts a Sleep command into the tape. "
                             + "Use this to pace demos and wait for captions to dismiss.",
                Map.of("seconds", propDef("integer",
                        "Number of seconds to sleep (1-30)")),
                List.of("seconds")), r::callSleep));
        tools.add(tool(toolDef(
                "tui_draw",
                "Draws an overlay on top of the TUI screen in one call: many shapes (batch of the tui_draw_shape "
                            + "parameters) and/or individual characters, including emoji. Coordinates are 0-based and "
                            + "match tui_get_screen. Use with tui_show_caption to explain what you drew.",
                Map.of("cells", propDef("array",
                        "Cell objects: x, y, char, optional fg/bg color name, optional bold"),
                        "shapes", propDef("array",
                                "Shape objects with the same fields as tui_draw_shape: shape, x, y, width, height, "
                                                   + "length, text, color"),
                        "duration", propDef("integer",
                                "Auto-dismiss after this many seconds; otherwise stays until tui_draw_clear or the next tui_draw"),
                        "append", propDef("boolean",
                                "Add to the existing drawing instead of replacing it (default false)")),
                List.of()), r::callDraw));
        tools.add(tool(toolDef(
                "tui_draw_clear",
                "Clears the drawing overlay and restores the screen to its normal state. "
                                  + "The underlying content is unchanged since drawing is an overlay.",
                Map.of()), args -> r.callDrawClear()));

        tools.add(tool(toolDef(
                "tui_draw_shape",
                "Draws one shape on the TUI screen overlay. Combine with tui_locate for precise positioning.",
                Map.of("shape", propDef("string",
                        "box (border), highlight (marker-pen background), underline, arrow-down, arrow-up, "
                                                  + "arrow-left, arrow-right, or text"),
                        "x", propDef("integer", "X coordinate (column) of the shape origin"),
                        "y", propDef("integer", "Y coordinate (row) of the shape origin"),
                        "width", propDef("integer", "Width of the shape (for box, highlight, underline)"),
                        "height", propDef("integer", "Height of the shape (for box, highlight). Defaults to 1."),
                        "length", propDef("integer", "Length of arrows"),
                        "text", propDef("string", "Text content to draw (for text shape)"),
                        "color", propDef("string",
                                "red, green, blue, yellow, cyan, magenta, white, gray or black, light_red and so on, "
                                                   + "or #rrggbb (default red, yellow for highlight)"),
                        "duration", propDef("integer", "Auto-dismiss after this many seconds; otherwise stays until cleared"),
                        "append", propDef("boolean", "Add to the existing drawing instead of replacing it (default false)")),
                List.of("shape", "x", "y")), r::callDrawShape));

        tools.add(tool(toolDef(
                "tui_canvas_open",
                "Opens a full blank canvas screen for free-form drawing. "
                                   + "Use tui_draw / tui_draw_shape to draw on the canvas. "
                                   + "The user can press Esc to dismiss.",
                Map.of("shapes", propDef("array",
                        "Optional array of shapes to draw immediately on the canvas. "
                                                  + "Same format as tui_draw shapes parameter. "
                                                  + "Saves a round-trip vs separate tui_canvas_open + tui_draw calls."))),
                r::callCanvasOpen));
        tools.add(tool(toolDef(
                "tui_canvas_close",
                "Closes the canvas and returns to the normal TUI screen. Also clears any drawing.",
                Map.of()), args -> r.callCanvasClose()));
        tools.add(tool(toolDef(
                "tui_animate",
                "Run a keyframe animation on the canvas. Auto-opens the canvas, "
                               + "plays frames sequentially with specified delays, then optionally auto-closes. "
                               + "User can press Esc to stop early. Returns immediately; "
                               + "use tui_animate_status to check progress. "
                               + "Use 'name' for built-in animations (instant start, no token cost): "
                               + String.join(", ", BuiltinAnimations.names()) + ".",
                Map.of("frames", propDef("array",
                        "Array of keyframes. Each keyframe is an object with: "
                                                  + "delay (integer, milliseconds to wait before drawing this frame), "
                                                  + "shapes (array of shape objects, same format as tui_draw shapes). "
                                                  + "Not required when 'name' is provided."),
                        "name", propDef("string",
                                "Name of a built-in animation: "
                                                  + String.join(", ", BuiltinAnimations.names())
                                                  + ". When set, 'frames' is ignored."),
                        "autoClose", propDef("boolean",
                                "If true, close the canvas when animation finishes (default: false)"))),
                r::callAnimate));
        tools.add(tool(toolDef(
                "tui_animate_status",
                "Check progress of a running animation. Returns animationId, status "
                                      + "(running/completed/cancelled), currentFrame, and totalFrames.",
                Map.of("animationId", propDef("string",
                        "Animation ID to check. If omitted, returns status of the latest animation."))),
                r::callAnimateStatus));
    }

    /** The tools that change how the diagram shows the routes. */
    private static void addDiagramTools(List<TuiTool> tools, TuiToolRegistry r) {
        tools.add(tool(toolDef(
                "tui_diagram_zoom",
                "Zoom of the Diagram tab. No arguments: how it is zoomed (level, fit, shown, folds, panels). "
                                    + "fold/unfold take a step id in a route, a group id in the topology.",
                Map.of("level", propDef("string", "overview, bare, compact, detailed or fit"),
                        "fold", propDef("string", "Step or group to fold"),
                        "unfold", propDef("string", "Step or group to unfold"),
                        "foldAll", propDef("boolean", "Fold all"),
                        "expandAll", propDef("boolean", "Unfold all"),
                        "panels", propDef("boolean", "Show the mini panels"))),
                r::callDiagramZoom));
    }

    /**
     * The chaos rules of the selected integration (camel-chaos), which only its tool group adds when chaos is on: check
     * a rule, and add or change one after the user confirms (CAMEL-26721).
     */
    private static void addChaosTools(List<TuiTool> tools, TuiToolRegistry r) {
        tools.add(tool(toolDef(
                TuiToolGroups.CHAOS_CHECK_TOOL,
                "Checks chaos rules without adding them: each rule in plain words, where it can fire, warnings, and "
                                                + "what it would hit now (hits: sends, polls, routes or steps with "
                                                + "their route); a rule that is not valid comes back with the reason.",
                Map.of("rule", propDef("string", "One-line rule, or several separated by ;")),
                List.of("rule")), r::callChaosCheck, READ_ONLY));
        tools.add(tool(toolDef(
                TuiToolGroups.CHAOS_ADD_TOOL,
                "Adds chaos rules to the selected integration after the user confirms; returns their ids and plain "
                                              + "words. Check them with " + TuiToolGroups.CHAOS_CHECK_TOOL + " first.",
                Map.of("rule", propDef("string", "One-line rule, or several separated by ;")),
                List.of("rule")), r::callChaosAdd));
        tools.add(tool(toolDef(
                TransformAiFix.TOOL,
                "Sets the script of a step of the Transform tab to your fix, after the user asked to fix it: the user "
                                     + "confirms the change first. Returns what the step gives then.",
                Map.of("step", propDef("integer", "The step, from 1"),
                        "script", propDef("string", "The fixed script: an expression, or a data format with its options")),
                List.of("step", "script")), args -> TransformAiFix.call(r.facade(), args)));
        tools.add(tool(toolDef(
                TuiToolGroups.CHAOS_CHANGE_TOOL,
                "Changes a chaos rule after the user confirms: the rule with the id gets the new rule and its next "
                                                 + "version; the report keeps the old one.",
                Map.of("id", propDef("string", "The id of the rule, such as r1"),
                        "rule", propDef("string", "The new one-line rule")),
                List.of("id", "rule")), r::callChaosChange));
    }

    /**
     * Tools that return structured data (tables, logs, errors, diagrams, history, spans, processors) and act on it.
     */
    private static void addStructuredDataTools(List<TuiTool> tools, TuiToolRegistry r) {
        tools.add(tool(toolDef(
                "tui_get_table",
                "Returns structured JSON table data for any tab — the primary way to read tab data. "
                                 + "Much more reliable than parsing screen text. "
                                 + "Returns tab name, rows array with all fields, totalRows, and selectedIndex. "
                                 + "Tip: call tui_get_options first to discover all available tab names "
                                 + "and their descriptions, so you pick the right tab in one call.",
                Map.of("tab", propDef("string",
                        "Tab name to get data from (e.g. 'Routes', 'Endpoints', 'Kafka'). "
                                                + "Use tui_get_options to discover available tab names. "
                                                + "If omitted, uses the active tab."))),
                r::callGetTable, READ_ONLY, CORE));
        tools.add(tool(toolDef(
                "tui_get_status",
                "One section of the integration's status document, for data no tab shows: context (name, version, "
                                  + "state, uptime, statistics), runtime (pid, directory, java), healthChecks, "
                                  + "properties, main-configuration, routeController, services, transformers, rests, "
                                  + "consumers, producers, endpoints, dataSources, memory, threads, gc, classLoading, "
                                  + "trace, events. section='sections' lists them.",
                Map.of("section", propDef("string", "Section name, or 'sections' to list them"),
                        "pid", propDef("string", "Process id (default: the selected integration)")),
                List.of("section")), r::callGetStatus, READ_ONLY, CORE));
        tools.add(tool(toolDef(
                "tui_action",
                "Invokes a TUI action by name or by its F2 menu label (as listed in tui_get_options actions), "
                              + "bypassing fragile key sequences. "
                              + "Names: reset-stats, reset-screen, screenshot, show-keystrokes, "
                              + "tape-recording, doctor, caption, mcp-info, mcp-log, next-theme.",
                Map.of("action", propDef("string",
                        "Action name in kebab-case (e.g. 'reset-stats') or menu label (e.g. 'Run Doctor')")),
                List.of("action")), r::callAction));
        tools.add(tool(toolDef(
                "tui_get_themes",
                "Returns available TUI themes grouped by dark and light, "
                                  + "with the currently active theme marked.",
                Map.of()), args -> r.callGetThemes(), READ_ONLY));
        tools.add(tool(toolDef(
                "tui_set_theme",
                "Switches the TUI to a named theme. Use tui_get_themes to list available theme IDs.",
                Map.of("theme", propDef("string", "Theme ID (e.g. 'dracula', 'nord', 'catppuccin-mocha')")),
                List.of("theme")), r::callSetTheme));
        tools.add(tool(toolDef(
                "tui_get_diagram",
                "The Diagram tab's diagram as JSON: level, boxes (row, col, height, width) and links, "
                                   + "or a route's steps.",
                Map.of()), args -> r.callGetDiagram(), READ_ONLY));
        tools.add(tool(toolDef(
                "tui_get_history",
                "Trace and history data of the Inspect tab with all exchange details (body and headers with types, "
                                   + "properties, variables, thread, source location, node labels); richer than "
                                   + "tui_get_table. The shape follows the tab's mode: traces, trace steps or history. "
                                   + "The history holds only the last completed message (with the routes it reached "
                                   + "downstream); the traces, when message tracing is on, keep many recent exchanges "
                                   + "(up to " + DataRefreshService.MAX_TRACES + " trace steps across them).",
                Map.of("exchangeId", propDef("string",
                        "Trace steps of this exchange (the tab's view does not change); otherwise the current Inspect tab view"))),
                r::callGetHistory, READ_ONLY, CORE));
        tools.add(tool(toolDef(
                "tui_get_topology",
                "Returns the route topology as a structured JSON graph with nodes and edges arrays. "
                                    + "Each node has: routeId, nodeType (route/external-in/external-out/trigger), "
                                    + "layer, description, from (consumer URI), exchangesTotal, exchangesFailed. "
                                    + "Each edge has: from (routeId), to (routeId), endpoint, connectionType, "
                                    + "selfLoop, backEdge, poll (from reads from to). errorPaths (from, to, via, handling): sent to only on failure. "
                                    + "Use this instead of tui_get_diagram when you need to reason about "
                                    + "route connectivity programmatically.",
                Map.of()), args -> r.callGetTopology(), READ_ONLY, CORE));
        tools.add(tool(toolDef(
                "tui_send_message",
                "Sends a message from inside the selected integration: direct:/seda: to feed a route, or a "
                                    + "producer such as paho-mqtt5:, kafka:, jms: to publish to the system a route "
                                    + "consumes from. A route that only consumes from a broker has no direct: endpoint; "
                                    + "publish to the broker with the same component and options the route uses. An "
                                    + "endpoint neither internal (log:, mock:) nor the integration's own asks first.",
                Map.of("endpoint", propDef("string",
                        "Endpoint URI, e.g. 'direct:myRoute', 'paho-mqtt5:temperature?brokerUrl=tcp://localhost:1883'"),
                        "body", propDef("string", "Message body to send"),
                        "headers", propDef("string", HeaderText.DESC),
                        "reply", propDef("boolean", "Return the route's answer; default true for direct:")),
                List.of("endpoint")), r::callSendMessage, CORE));
        // CAMEL-25307: the http tool group; the shared get_http_endpoints and http_request for the selected integration
        tools.add(tool(toolDef(
                "tui_http_endpoints",
                "HTTP endpoints the selected integration serves (Rest DSL, platform-http): method, path, "
                                      + "consumes/produces, route, OpenAPI operation, base URL and contract.",
                Map.of("includeSpec", propDef("boolean", "Add the OpenAPI contract of a contract-first service"))),
                args -> r.executeShared("get_http_endpoints", args), READ_ONLY));
        tools.add(tool(toolDef(
                "tui_http_request",
                "Sends an HTTP request to the selected integration's own server (localhost and its port); returns "
                                    + "status, headers and body. Other hosts are refused.",
                Map.of("method", propDef("string", "GET (default), POST, PUT, PATCH, DELETE"),
                        "path", propDef("string", "Path with query, e.g. /api/orders?status=open"),
                        "headers", propDef("string", HeaderText.DESC),
                        "body", propDef("string", "Request body")),
                List.of("path")), args -> r.executeShared("http_request", args)));
        tools.add(tool(toolDef(
                "tui_execute_sql",
                "Executes SQL against a DataSource of the selected integration: columns and rows for a SELECT, "
                                   + "an update count otherwise. A statement other than SELECT, SHOW or DESCRIBE "
                                   + "asks the user first. Needs the dev console of the integration.",
                Map.of("query", propDef("string", "The SQL query to execute"),
                        "datasource", propDef("string",
                                "Name of the DataSource bean (auto-detected if only one exists)"),
                        "maxRows", propDef("integer",
                                "Maximum number of rows to return (default 100)"),
                        "queryTimeout", propDef("integer",
                                "Query timeout in seconds (default 30)")),
                List.of("query")), r::callExecuteSql));
        tools.add(tool(toolDef(
                "tui_update_row",
                "Updates one row of a table with a PreparedStatement, after tui_execute_sql returned "
                                  + "editable=true with tableName and primaryKeys; asks the user first.",
                Map.of("table", propDef("string", "The table name to update"),
                        "primaryKeyValues", propDef("string",
                                "JSON object of primary key column-value pairs, e.g. {\"id\": 1}"),
                        "columnValues", propDef("string",
                                "JSON object of column-value pairs to update, e.g. {\"name\": \"new\"}"),
                        "datasource", propDef("string",
                                "Name of the DataSource bean (auto-detected if only one exists)")),
                List.of("table", "primaryKeyValues", "columnValues")), r::callUpdateRow));
        tools.add(tool(toolDef(
                "tui_set_log_level",
                "Sets the application's root logger level (WARN silences INFO). Only when the user asks about the "
                                     + "application logging; a route log step's level is a source edit instead.",
                Map.of("level", propDef("string",
                        "Log level to set: ERROR, WARN, INFO, DEBUG, or TRACE")),
                List.of("level")), r::callSetLogLevel));
        tools.add(tool(toolDef(
                "tui_filter",
                "Sets or clears the fuzzy text filter on a tab that supports typing-to-filter. "
                              + "Currently supported on the Classpath tab. "
                              + "Use an empty string to clear the filter.",
                Map.of("filter", propDef("string",
                        "Filter text to apply. Empty string clears the filter."),
                        "tab", propDef("string",
                                "Tab name to filter (e.g. 'Classpath'). If omitted, uses the active tab.")),
                List.of("filter")), r::callFilter));
        addSemanticTools(tools, r);
        tools.add(tool(toolDef(
                "tui_set_input",
                "Edit without submitting. SQL: sql. Transform (runs): sample, steps (JSON [{kind,script}]), "
                                 + "step (number), kind (language, unmarshal, marshal), script. "
                                 + "HTTP: path/body/method/content-type/accept. Spans/Classpath: filter. "
                                 + "Semantic: input, inputMode(text/json), parameter.<name> (maps/lists as JSON); "
                                 + "Sample: sample (exchange JSON), sample.{body,headers,variables}. "
                                 + "Audit: audit.{view,filter,page(latest/older),eventId,case}. "
                                 + "Monitoring: monitoring.{view,source,aggregation(expert/definition/all),definition,expert,availability}. "
                                 + "tui_get_table reads drafts; Ctrl+r explicitly evaluates.",
                Map.of("field", new JsonObject(Map.of("type", "string")),
                        "value", new JsonObject(Map.of("type", "string")),
                        "tab", propDef("string", "Tab name; default: active tab")),
                List.of("field", "value")), r::callSetInput));
        tools.add(tool(toolDef(
                "tui_toggle_trace_display",
                "Toggles which sections are visible in the History tab's detail view. "
                                            + "Controls what data is shown when inspecting trace steps or history entries.",
                Map.of("section", propDef("string",
                        "Section to toggle: headers, properties, variables, body, or wrap"),
                        "enabled", propDef("boolean",
                                "If provided, forces the section on (true) or off (false). "
                                                      + "If omitted, toggles the current state.")),
                List.of("section")), r::callToggleTraceDisplay));
        tools.add(tool(toolDef(
                "tui_get_readme",
                "The README of an integration; without one, the facts derived from its route sources, or with "
                                  + "aiSummary=true camel-summary.md, partly AI-written (aiWritten).",
                Map.of("name", propDef("string", "Integration name (default: the selected one)"),
                        "aiSummary", propDef("boolean",
                                "Without a README, camel-summary.md instead of the facts; only when the user asks"))),
                r::callGetReadme, READ_ONLY, CORE));
        tools.add(tool(toolDef(
                "tui_infra",
                "Lists and controls infra services (brokers, databases started with camel infra run, e.g. "
                             + "mosquitto, kafka, postgres). Actions: list — running services with alias, pid, "
                             + "version and connection properties; log — newest lines of a service's log; "
                             + "start, stop, restart — change state, only when the user asked.",
                Map.of("action", propDef("string", "list, log, start, stop or restart"),
                        "alias", propDef("string", "Service alias (required except for list)"),
                        "limit", propDef("integer", "log: maximum lines to return (default 50)"),
                        "filter", propDef("string", "log: case-insensitive substring filter")),
                List.of("action")), r::callInfra, CORE));
        tools.add(tool(toolDef(
                "tui_open_project",
                "Opens a project directory as a phantom integration (shown as Stopped in Overview). "
                                    + "The project can then be browsed in the Source tab and run via camel_control. "
                                    + "Supports Maven projects (Spring Boot, Quarkus, Camel Main detected via pom.xml) "
                                    + "and flat directories with Camel route files.",
                Map.of("directory", propDef("string",
                        "Absolute path to the project directory to open")),
                List.of("directory")), r::callOpenProject));
        tools.add(tool(toolDef(
                "tui_get_ollama",
                "Performance of the Ollama server the TUI watches (same data as the Ollama tab, with or without "
                                  + "a running integration): version and host, loaded models (size, GPU share, "
                                  + "context length, unload time, architecture, layers, experts), live decode and "
                                  + "prefill tokens per second and context fill from the local runner, GPU and "
                                  + "process load on this host, session totals, and the recent requests with "
                                  + "Ollama's per-request timings (prefill, decode, load, total, tokens, cache).",
                Map.of("limit", propDef("integer", "Maximum number of requests to return (default 50)"))), r::callGetOllama,
                READ_ONLY));
        tools.add(tool(toolDef(
                "tui_get_spans",
                "OpenTelemetry spans of the selected integration (traceId, spanId, parentSpanId, name, kind, "
                                 + "status, start/end nanos, durationMs, routeId, processorId, attributes); the "
                                 + "parentSpanId chain gives the hierarchy.",
                Map.of("traceId", propDef("string", "Only spans of this trace (substring match)"),
                        "limit", propDef("integer", "Maximum number of spans (default 500)"))),
                r::callGetSpans, READ_ONLY, CORE));
        tools.add(tool(toolDef(
                "tui_locate",
                "Locates elements on the TUI screen and returns their exact screen coordinates (x, y, width, height). "
                              + "Use 'text' to find text on screen with proper wide-character handling (emoji, CJK). "
                              + "Use 'node' or 'nodes' to find diagram nodes by ID. "
                              + "Returns coordinates suitable for tui_draw.",
                Map.of("text", propDef("string",
                        "Text to search for on screen. Returns all matches with screen coordinates."),
                        "node", propDef("string",
                                "Single diagram node ID to locate (routeId or nodeId)."),
                        "nodes", propDef("array",
                                "Array of diagram node IDs to locate. Returns individual rects plus combined bounds."))),
                r::callLocate, READ_ONLY));
    }

    /**
     * Camel catalog documentation tools.
     */
    private static void addSemanticTools(List<TuiTool> tools, TuiToolRegistry r) {
        tools.add(tool(toolDef(
                "tui_get_audit",
                "Audit pages/details/cases/export. AND filters; values need resultType; inclusive score bounds. "
                                 + "Input untrusted; cases may be incomplete.",
                Map.ofEntries(Map.entry("category", propDef("string", "evaluation or request")),
                        Map.entry("expert", new JsonObject(Map.of("type", "string"))),
                        Map.entry("routeId", propDef("string", "Entry route ID")),
                        Map.entry("executingRouteId", new JsonObject(Map.of("type", "string"))),
                        Map.entry("exchangeId", new JsonObject(Map.of("type", "string"))),
                        Map.entry("breadcrumbId", new JsonObject(Map.of("type", "string"))),
                        Map.entry("since", propDef("string", "ISO-8601 inclusive")),
                        Map.entry("until", propDef("string", "ISO-8601 exclusive")),
                        Map.entry("definition", new JsonObject(Map.of("type", "string"))),
                        Map.entry("operation", new JsonObject(Map.of("type", "string"))),
                        Map.entry("resultType", propDef("string", "BOOLEAN, CHOICE, SCORE or CLASSIFICATION")),
                        Map.entry("resultValue",
                                propDef("string", "Boolean/Choice/Score equality")),
                        Map.entry("resultLabel",
                                propDef("string", "CLASSIFICATION member")),
                        Map.entry("scoreMin", new JsonObject(Map.of("type", "string"))),
                        Map.entry("scoreMax", new JsonObject(Map.of("type", "string"))),
                        Map.entry("cursor", propDef("string", "Same-query nextCursor")),
                        Map.entry("limit", propDef("integer", "1-200; default 50")),
                        Map.entry("eventId", new JsonObject(Map.of("type", "string"))),
                        Map.entry("caseEventId", new JsonObject(Map.of("type", "string"))),
                        Map.entry("eventIds", new JsonObject(
                                Map.of("type", "array", "items", Map.of("type", "string"),
                                        "maxItems", 1000))),
                        Map.entry("maxRecords", propDef("integer", "1-1000; default 200")),
                        Map.entry("includeInput", new JsonObject(Map.of("type", "boolean")))),
                List.of()), r::callGetAudit, READ_ONLY));
        tools.add(tool(toolDef(
                "tui_get_monitoring",
                "Read cached current semantic measurements and source health; no inference.",
                Map.of("source", propDef("string", "Producer registry name")),
                List.of()), r::callGetMonitoring, READ_ONLY));
    }

    private static void addCatalogTools(List<TuiTool> tools, TuiToolRegistry r) {
        tools.add(tool(toolDef(
                "tui_get_processor_detail",
                "The processors of a route with their configured options (type, id, endpointUri, attributes, "
                                            + "expressions), like the Diagram tab's detail panel. includeDocs adds the "
                                            + "catalog documentation of each option.",
                Map.of("routeId", propDef("string", "Route ID, or * for all routes (default)"),
                        "includeDocs", propDef("boolean",
                                "Add description, type, default, required, deprecated and enum values per option"))),
                r::callGetProcessorDetail, READ_ONLY, CORE));
    }

    /**
     * AI panel and MCP server activity log tools.
     */
    private static void addLogTools(List<TuiTool> tools, TuiToolRegistry r) {
        tools.add(tool(toolDef(
                "tui_get_ai_log",
                "Returns the TUI's built-in AI panel activity log as structured JSON. "
                                  + "Shows the AI panel's questions, tool calls, tool results, responses, and errors. "
                                  + "Useful to see what the built-in AI has already investigated "
                                  + "before repeating the same work.",
                Map.of("limit", propDef("integer",
                        "Maximum number of entries to return (default 50)"))),
                r::callGetAiLog, READ_ONLY));

        tools.add(tool(toolDef(
                "tui_get_mcp_log",
                "Returns the TUI MCP server's tool call log as structured JSON. "
                                   + "Shows external MCP client connections and tool call requests/responses. "
                                   + "Useful for debugging and auditing MCP interactions.",
                Map.of("limit", propDef("integer",
                        "Maximum number of entries to return (default 50)"))),
                r::callGetMcpLog, READ_ONLY));
    }

    /**
     * Bundled example discovery and launch tools.
     */
    private static void addExampleTools(List<TuiTool> tools, TuiToolRegistry r) {
        tools.add(tool(toolDef(
                "tui_list_examples",
                "Lists the Camel examples by group in reading order: groups (level, title, intro, count) and "
                                     + "examples (name, title, description, level, order, tags, teaches, bundled, "
                                     + "requiresDocker, infraServices). Use name with tui_run_example.",
                Map.of("filter", propDef("string", "Substring filter on name, title, description or tags"),
                        "level", propDef("string", "One group, e.g. quick-start, run, ai"),
                        "limit", propDef("integer", "Max examples (default all)"))),
                r::callListExamples, READ_ONLY));
        tools.add(tool(toolDef(
                "tui_run_example",
                "Launches a named bundled example as a background process. "
                                   + "Bypasses the F2 menu entirely — no UI navigation needed. "
                                   + "Automatically starts required infra services (Docker containers) if needed. "
                                   + "Waits up to 30 seconds for the example to start: status started, failed (with "
                                   + "the end of its log), starting, or starting_infra. "
                                   + "Use tui_list_examples to discover available example names.",
                Map.of("name", propDef("string",
                        "Example name from the catalog (e.g. 'quick-start/timer-log')"),
                        "profile", propDef("string",
                                "Camel profile to use (e.g. 'dev'). Optional.")),
                List.of("name")), r::callRunExample));
    }

    // --- Schema helpers ---

    static JsonObject toolDef(String name, String description, Map<String, JsonObject> properties) {
        return toolDef(name, description, properties, List.of());
    }

    static JsonObject toolDef(
            String name, String description, Map<String, JsonObject> properties, List<String> required) {
        JsonObject schema = new JsonObject();
        schema.put("type", "object");
        if (!properties.isEmpty()) {
            JsonObject props = new JsonObject();
            props.putAll(properties);
            schema.put("properties", props);
        }
        if (!required.isEmpty()) {
            JsonArray req = new JsonArray();
            req.addAll(required);
            schema.put("required", req);
        }
        JsonObject tool = new JsonObject();
        tool.put("name", name);
        tool.put("description", description);
        tool.put("inputSchema", schema);
        return tool;
    }

    static JsonObject propDef(String type, String description) {
        JsonObject prop = new JsonObject();
        prop.put("type", type);
        prop.put("description", description);
        return prop;
    }

    /** A tui_ tool: its definition, the handler that runs it, and its flags. */
    static TuiTool tool(JsonObject json, TuiTool.Handler handler, TuiTool.Flag... flags) {
        return new TuiTool(toToolDef(json), Set.of(flags), handler);
    }

    /** The flags of a shared tool, as the shared registry declares them. */
    private static Set<TuiTool.Flag> sharedFlags(ToolDescriptor td) {
        Set<TuiTool.Flag> flags = EnumSet.noneOf(TuiTool.Flag.class);
        if (td.isReadOnly()) {
            flags.add(READ_ONLY);
        }
        if (td.isCore()) {
            flags.add(CORE);
        }
        return flags;
    }

    private static ToolDef toToolDef(JsonObject json) {
        return new ToolDef(
                (String) json.get("name"),
                (String) json.get("description"),
                (JsonObject) json.get("inputSchema"));
    }
}
