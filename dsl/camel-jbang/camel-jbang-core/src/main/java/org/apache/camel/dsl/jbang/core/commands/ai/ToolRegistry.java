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
import java.io.InputStream;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.function.Consumer;
import java.util.stream.Collectors;

import org.apache.camel.catalog.CamelCatalog;
import org.apache.camel.cli.connector.RepeatedSend;
import org.apache.camel.dsl.jbang.core.commands.action.CamelRouteStructureAction;
import org.apache.camel.dsl.jbang.core.common.ActionClient;
import org.apache.camel.dsl.jbang.core.common.ChaosExperimentRun;
import org.apache.camel.dsl.jbang.core.common.CliException;
import org.apache.camel.dsl.jbang.core.common.ExampleHelper;
import org.apache.camel.dsl.jbang.core.common.HeaderText;
import org.apache.camel.dsl.jbang.core.common.ProcessFinder;
import org.apache.camel.dsl.jbang.core.common.RuntimeHelper;
import org.apache.camel.support.PatternHelper;
import org.apache.camel.tooling.model.BaseOptionModel;
import org.apache.camel.tooling.model.ComponentModel;
import org.apache.camel.tooling.model.EipModel;
import org.apache.camel.util.IOHelper;
import org.apache.camel.util.StringHelper;
import org.apache.camel.util.json.DeserializationException;
import org.apache.camel.util.json.JsonArray;
import org.apache.camel.util.json.JsonObject;
import org.apache.camel.util.json.Jsoner;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import static org.apache.camel.dsl.jbang.core.commands.ai.ToolDescriptor.tool;

/**
 * Central registry of all shared AI tool descriptors. Tools registered here are available to {@code camel ask}
 * ({@code AskTools}) and the MCP servers. The CLI tools that depend on {@code CamelJBangMain} remain in
 * {@code AskTools}.
 */
public final class ToolRegistry {

    private static final Logger LOG = LoggerFactory.getLogger(ToolRegistry.class);

    private static final List<ToolDescriptor> TOOLS = new ArrayList<>();
    private static final Map<String, ToolDescriptor> BY_NAME = new LinkedHashMap<>();

    static {
        registerProcessTools();
        registerRuntimeStatusTools();
        registerRuntimeActionTools();
        registerDevConsoleTools();
        registerChaosTools();
        registerExampleTools();
        AuthoringTools.register(ToolRegistry::register);
        ReplayTools.register(ToolRegistry::register);
    }

    private ToolRegistry() {
    }

    public static List<ToolDescriptor> allTools() {
        return Collections.unmodifiableList(TOOLS);
    }

    /**
     * The tools that a server over HTTP offers: the development MCP server of {@code camel run --mcp}
     * ({@code JbangDevMcpServer}), which has no hints and does not ask. All but the chaos tools that change the rules:
     * over HTTP chaos only lists and reports, as its developer console does (design/chaos.adoc). And not the recording
     * of messages, which writes real data to files, and the replay of them.
     */
    public static List<ToolDescriptor> httpTools() {
        // chaos_check is read-only, but the integration parses the rule, and exception= loads a class; chaos_suggest
        // is read-only, but an action of the CLI connector, not of the console: off HTTP too
        return TOOLS.stream()
                .filter(t -> !t.name().startsWith("chaos_") || "chaos_list".equals(t.name())
                        || "chaos_report".equals(t.name()))
                .filter(t -> !ReplayTools.RECORD.equals(t.name()) && !ReplayTools.REPLAY.equals(t.name()))
                .toList();
    }

    public static ToolDescriptor findTool(String name) {
        return BY_NAME.get(name);
    }

    /**
     * The neutral authoring tools ({@code camel_*}, see {@link AuthoringTools}) that every Camel MCP server exposes
     * under the same names, in registration order.
     */
    public static List<ToolDescriptor> authoringTools() {
        return TOOLS.stream().filter(t -> t.name().startsWith("camel_")).toList();
    }

    public static Object execute(String name, ToolContext ctx, Map<String, String> args) {
        ToolDescriptor desc = BY_NAME.get(name);
        if (desc == null) {
            throw new ToolExecutionException("Unknown tool: " + name);
        }
        return desc.executor().execute(ctx, args);
    }

    private static void register(ToolDescriptor descriptor) {
        TOOLS.add(descriptor);
        BY_NAME.put(descriptor.name(), descriptor);
    }

    /** A whole number argument, or the default when it is not given. */
    private static int intArg(Map<String, String> args, String name, int defaultValue) {
        String value = args.get(name);
        if (value == null || value.isBlank()) {
            return defaultValue;
        }
        try {
            return Integer.parseInt(value.trim());
        } catch (NumberFormatException e) {
            throw new ToolExecutionException(name + " must be a whole number, was: " + value);
        }
    }

    // ---- Process discovery and selection ----

    private static void registerProcessTools() {
        register(tool("list_processes",
                "List all running Camel processes with their PID and name. Use this to discover available processes before selecting one.")
                .core(true)
                .executor((ctx, args) -> {
                    List<RuntimeHelper.ProcessInfo> processes = ctx.discoverProcesses();
                    if (processes.isEmpty()) {
                        return "No running Camel processes found. Start one with: camel run <file>";
                    }
                    JsonObject response = new JsonObject();
                    response.put("count", processes.size());
                    List<JsonObject> list = new ArrayList<>();
                    for (RuntimeHelper.ProcessInfo p : processes) {
                        JsonObject entry = new JsonObject();
                        entry.put("pid", p.pid());
                        entry.put("name", p.name());
                        entry.put("selected", p.pid() == ctx.pid());
                        list.add(entry);
                    }
                    response.put("processes", list);
                    if (!ctx.hasProcess()) {
                        response.put("hint", "No process selected. Use select_process to connect to one.");
                    }
                    return response.toJson();
                }));

        register(tool("select_process",
                "Select a running Camel process by name or PID to inspect. Required when multiple processes are running.")
                .param("name", "string", "Name or PID of the Camel process to connect to", true)
                .core(true)
                .executor((ctx, args) -> {
                    String name = args.get("name");
                    if (name == null || name.isBlank()) {
                        throw new ToolExecutionException("name or PID is required");
                    }
                    ToolContext.refuseThisProcess(name);
                    RuntimeHelper.ProcessInfo found = ctx.findProcess(name);
                    if (found == null) {
                        List<RuntimeHelper.ProcessInfo> processes = ctx.discoverProcesses();
                        if (processes.isEmpty()) {
                            return "No running Camel processes found.";
                        }
                        StringBuilder sb
                                = new StringBuilder("No process found matching: " + name + ". Available:\n");
                        processes.forEach(
                                p -> sb.append("  ").append(p.name()).append(" (PID ").append(p.pid()).append(")\n"));
                        return sb.toString();
                    }
                    ctx.selectProcess(found.pid());
                    return "Connected to " + found.name() + " (PID " + found.pid()
                           + "). Runtime tools are now active.";
                }));
    }

    // ---- Runtime status (simple read-section) tools ----

    private static void registerRuntimeStatusTools() {
        registerCoreStatusTool("get_context", "context",
                "Get Camel context info: name, version, state, uptime, route count, exchange statistics.");
        registerCoreStatusTool("get_routes", "routes",
                "List all routes with their state, uptime, messages processed, last error, and throughput.");
        registerCoreStatusTool("get_health", "healthChecks",
                "Get health check status for the Camel application.");
        registerListStatusTool("get_endpoints", "endpoints", true,
                "List all endpoints registered in the Camel context with URIs and usage stats.",
                "kafka*", "uri", "routeId");
        registerStatusTool("get_inflight", "inflight",
                "Show currently in-flight exchanges (messages being processed).");
        registerStatusTool("get_blocked", "blocked",
                "Show blocked exchanges that are stuck or waiting.");
        registerStatusTool("get_consumers", "consumers",
                "Show consumer statistics (polling and event-driven consumers).");
        registerListStatusTool("get_properties", "properties", true,
                "Show configuration properties of the running Camel application.",
                "camel.component.*", "key", "value");
        // get_memory combines memory, gc, and threads sections for a complete JVM resource view
        register(tool("get_memory",
                "Show JVM memory usage (heap/non-heap), garbage collection stats, and thread counts.")
                .executor((ctx, args) -> {
                    JsonObject root = ctx.readFullStatus();
                    if (root == null) {
                        return "{}";
                    }
                    JsonObject result = new JsonObject();
                    if (root.containsKey("memory")) {
                        result.put("memory", root.get("memory"));
                    }
                    if (root.containsKey("gc")) {
                        result.put("gc", root.get("gc"));
                    }
                    if (root.containsKey("threads")) {
                        result.put("threads", root.get("threads"));
                    }
                    return result.toJson();
                }));
        registerStatusTool("get_variables", "variables",
                "Show exchange variables in the Camel context.");
        registerListStatusTool("get_services", "services", false,
                "Show services registered in the Camel service registry.",
                "kafka*", "component", "endpointUri", "serviceUrl", "routeId");
        registerStatusTool("get_sql_trace", "sqlTrace",
                "Get traced SQL query executions flowing through camel-sql and camel-jdbc components. "
                                                        + "Returns per-query timing, row counts, category (SELECT/INSERT/UPDATE/DELETE), "
                                                        + "route ID, and failure status. Includes summary statistics.");
    }

    private static void registerStatusTool(String name, String section, String description) {
        register(tool(name, description)
                .executor((ctx, args) -> ctx.readStatus(section)));
    }

    /**
     * A status tool of the core subset: {@code camel ask} gives a local model these and the other core runtime tools
     * (the integration's context, routes, health, endpoints and properties), not the rest (CAMEL-25676).
     */
    private static void registerCoreStatusTool(String name, String section, String description) {
        register(tool(name, description)
                .core(true)
                .executor((ctx, args) -> ctx.readStatus(section)));
    }

    /**
     * A status tool whose section holds a list of the same name, which can be long: a filter on the given keys of its
     * entries, and a limit.
     */
    private static void registerListStatusTool(
            String name, String section, boolean core, String description, String prefix, String... keys) {
        register(tool(name, description)
                .param("filter", "string",
                        "Only the " + section + " with this text anywhere in " + String.join(" or ", keys)
                                           + " (any case); with a * it must match from the start, such as " + prefix,
                        false)
                .param("limit", "string",
                        "Maximum number of " + section + " to return, the first ones (default, or 0 or less: all)", false)
                .core(core)
                .executor((ctx, args) -> {
                    String filter = args.get("filter");
                    int limit = ToolLimits.limit("limit", args.get("limit"), 0);
                    String status = ctx.readStatus(section);
                    return hasBound(filter, limit)
                            ? changeJson(status, jo -> boundEntries(ctx, jo, section, section, filter, limit, false, keys))
                            : status;
                }));
    }

    // ---- Runtime action tools (with parameters) ----

    private static void registerRuntimeActionTools() {
        register(tool("get_history",
                "Get the message history trace of the last completed exchange: every step with the message as it was"
                                     + " there. With summary=true only the steps, each with route, node, elapsed, and the"
                                     + " body's type and size as it reached the step (what to read to see where the body"
                                     + " changed from text into a Map or bytes).")
                .param("summary", "boolean", "Only the steps with route, node, elapsed, body type and size", false)
                .core(true)
                .executor((ctx, args) -> {
                    JsonObject history = ctx.readHistoryFile();
                    if (history == null) {
                        return "No message history available.";
                    }
                    if ("true".equalsIgnoreCase(args.get("summary"))) {
                        return historySummary(history).toJson();
                    }
                    return history.toJson();
                }));

        register(tool("get_route_source",
                "Get the source code of routes. Use filter to limit by filename (supports wildcards).")
                .param("filter", "string",
                        "Filter source files by name (supports wildcards). Use * for all.", false)
                .param("limit", "string",
                        "Maximum number of routes to return (default, or 0 or less: all)", false)
                .param("maxChars", "string",
                        "Maximum number of characters of source code in all (default, or 0 or less: "
                                             + ROUTE_SOURCE_MAX_CHARS + "); what is cut is said in the answer",
                        false)
                .executor((ctx, args) -> {
                    String filter = args.get("filter");
                    int limit = routeLimit(args);
                    int maxChars = ToolLimits.limit("maxChars", args.get("maxChars"), ROUTE_SOURCE_MAX_CHARS);
                    String source = ctx.executeAction("source", root -> {
                        root.put("filter", filter != null ? filter : "*");
                        putRouteLimit(root, limit);
                    });
                    return capRouteSource(source, maxChars);
                }));

        register(tool("get_route_dump",
                "Dump route definitions in XML, YAML or Java DSL format.")
                .param("routeId", "string", "Route ID or pattern such as orders* to dump (use * for all routes)", false)
                .param("format", "string", "Output format: xml, yaml or java (default: yaml)", false)
                .param("limit", "string",
                        "Maximum number of routes to return (default, or 0 or less: all)", false)
                .executor((ctx, args) -> {
                    String routeId = args.get("routeId");
                    String format = args.get("format");
                    int limit = routeLimit(args);
                    // the route-dump action reads the routes from "filter", as camel cmd route-dump sends it
                    return ctx.executeAction("route-dump", root -> {
                        root.put("filter", routeFilter(routeId));
                        root.put("format", format != null ? format : "yaml");
                        putRouteLimit(root, limit);
                    });
                }));

        register(tool("get_route_structure",
                "Show the route structure as a tree of processors. With the message history on (camel run --dev), a"
                                             + " processor has bodyTypes: the body types it has been reached with, across"
                                             + " the messages, and bodyKinds: null, payload, data or collection. More than one"
                                             + " kind needs attention: a step that writes fails for data, one that reads"
                                             + " fields fails for a payload. bodyFormats: the format of the payload from"
                                             + " its Content-Type (json, xml, csv, yaml, text, binary or the media type), to"
                                             + " compare with the format the catalog says a step takes. kameletInput:"
                                             + " the data type a Kamelet the step calls turns the body into, such as"
                                             + " json for postgresql-sink, which writes a Map as JSON; takesBody false"
                                             + " when its transformer does not take the body.")
                .param("routeId", "string", "Route ID or pattern such as orders* to inspect (use * for all routes)",
                        false)
                .param("brief", "boolean", "Only the overall structure, without the options and expressions", false)
                .param("varied", "boolean", "Only the steps reached with more than one body type or format", false)
                .param("limit", "string",
                        "Maximum number of routes to return, counted before the varied filter (default, or 0 or less: all)",
                        false)
                .executor((ctx, args) -> {
                    String routeId = args.get("routeId");
                    boolean brief = "true".equalsIgnoreCase(args.get("brief"));
                    int limit = routeLimit(args);
                    String result = ctx.executeAction("route-structure", root -> {
                        root.put("filter", routeFilter(routeId));
                        root.put("brief", String.valueOf(brief));
                        putRouteLimit(root, limit);
                    });
                    result = withKameletInputs(result, ctx);
                    if ("true".equalsIgnoreCase(args.get("varied"))) {
                        result = onlyVaried(result);
                    }
                    return result;
                }));

        register(tool("get_processor_detail",
                "Show configured options for all processors in a route. "
                                              + "Returns each processor's type, id, and configured options (attributes, expressions). "
                                              + "Use includeDocs=true to enrich the response with documentation from the Camel catalog "
                                              + "for each EIP option and component endpoint option.")
                .param("routeId", "string", "Route ID to inspect (use * for all routes)", false)
                .param("includeDocs", "boolean",
                        "If true, enrich each processor's options with documentation from the Camel catalog", false)
                .core(true)
                .executor((ctx, args) -> {
                    String routeId = args.get("routeId");
                    String result = ctx.executeAction("processor-detail",
                            root -> root.put("routeId", routeId != null ? routeId : "*"));
                    String includeDocs = args.get("includeDocs");
                    if ("true".equalsIgnoreCase(includeDocs)) {
                        try {
                            Object parsed = Jsoner.deserialize(result);
                            if (parsed instanceof JsonObject jo) {
                                enrichWithDocs(jo, ctx);
                                return jo.toJson();
                            }
                        } catch (Exception e) {
                            LOG.debug("Failed to enrich processor detail with docs: {}", e.getMessage(), e);
                        }
                    }
                    return result;
                }));

        register(tool("get_timeline",
                "Get what happened per second in the last minutes (up to 5): per route the exchanges completed,"
                                      + " recovered by a redelivery, handled by the error handler and failed, the mean, p95"
                                      + " and max time, the exchanges in flight and the redelivery attempts; the errors per"
                                      + " second by route and exception (chaosRule names the camel-chaos rule that made"
                                      + " one); with camel-chaos the faults per second of each chaos rule (chaos) and the"
                                      + " seconds a rule had a route down (down of the route); the seconds a circuit breaker"
                                      + " was open (2) or half open (1) (circuitBreakers); and per second the failed,"
                                      + " handled and recovered exchanges and the 3 slowest with the remote calls they made. Each series is"
                                      + " oldest first and ends at the epoch second end. Use it to tell when something went wrong and what it did to which route.")
                .param("seconds", "integer", "The number of seconds (default 60, at most what the integration records)",
                        false)
                .param("routeId", "string", "Route ID or pattern such as orders* (default all routes)", false)
                .param("exchanges", "boolean", "Include the kept exchanges (default true)", false)
                .executor((ctx, args) -> ctx.executeAction("timeline", root -> {
                    String seconds = args.get("seconds");
                    root.put("seconds", seconds != null ? seconds : "60");
                    if (args.get("routeId") != null) {
                        root.put("routeId", args.get("routeId"));
                    }
                    if (args.get("exchanges") != null) {
                        root.put("exchanges", args.get("exchanges"));
                    }
                })));

        register(tool("get_top_processors",
                "Show top processor statistics: which processors are slowest and most active.")
                .executor((ctx, args) -> ctx.executeAction("top-processors", null)));

        register(tool("get_route_topology",
                "Get the inter-route topology showing how routes connect to each other and to external endpoints.")
                .param("metric", "string", "Include live metrics on nodes and edges (default: true)", false)
                .param("external", "string", "Include external systems as nodes (default: true)", false)
                .core(true)
                .executor((ctx, args) -> ctx.executeAction("route-topology", root -> {
                    root.put("metric", args.getOrDefault("metric", "true"));
                    root.put("external", args.getOrDefault("external", "true"));
                })));

        register(tool("trace_control",
                "Enable, disable, or dump message tracing.")
                .param("action", "string", "Action: enable, disable, or dump", true)
                .param("limit", "string",
                        "For dump: maximum number of traced steps to return, the latest ones (default, or 0 or less: all that are kept)",
                        false)
                .param("bodyMaxChars", "string",
                        "For dump: maximum number of characters of each message body, to shorten what was traced (default, or 0 or less: as traced)",
                        false)
                .readOnly(false)
                .executor((ctx, args) -> {
                    String action = args.get("action");
                    if (action == null) {
                        throw new ToolExecutionException("action is required (enable, disable, dump)");
                    }
                    int limit = ToolLimits.limit("limit", args.get("limit"), 0);
                    int bodyMaxChars = ToolLimits.limit("bodyMaxChars", args.get("bodyMaxChars"), 0);
                    String answer = ctx.executeAction("trace", root -> {
                        switch (action.toLowerCase()) {
                            case "enable" -> root.put("enabled", "true");
                            case "disable" -> root.put("enabled", "false");
                            case "dump" -> root.put("dump", "true");
                            default -> throw new ToolExecutionException(
                                    "Unknown trace action: " + action + ". Use 'enable', 'disable', or 'dump'.");
                        }
                    });
                    if (!"dump".equalsIgnoreCase(action) || limit <= 0 && bodyMaxChars <= 0) {
                        return answer;
                    }
                    return changeJson(answer, jo -> {
                        boundEntries(ctx, jo, "traces", "traced steps", null, limit, true);
                        if (bodyMaxChars > 0) {
                            clipBodies(ctx, jo, bodyMaxChars);
                        }
                    });
                }));

        register(tool("send_message",
                "Send a test message to a Camel endpoint in the running application. With repeat, or a body of"
                                      + " file:<folder> (one message per file, in name order; 001.properties has the"
                                      + " headers of 001.json), it sends several messages with interval millis between"
                                      + " them, and answers with a summary: sent, failed and the errors.")
                .param("endpoint", "string",
                        "Endpoint URI to send to (e.g., direct:myRoute, seda:queue)", true)
                .param("body", "string", "Message body to send (file:<path> for a file, file:<folder> for its files)",
                        false)
                .param("headers", "string",
                        HeaderText.DESC, false)
                .param("repeat", "string",
                        "How many messages to send in all (at most 10000), going round the files of a folder", false)
                .param("interval", "string",
                        "The pause between two messages in millis, or a range such as 100..500 to draw each pause at"
                                             + " random (at most 60000)",
                        false)
                // the message runs through the routes and whatever they call, so it can change data
                .readOnly(false).destructive(true)
                .core(true)
                .executor((ctx, args) -> {
                    String endpoint = args.get("endpoint");
                    if (endpoint == null || endpoint.isBlank()) {
                        throw new ToolExecutionException("endpoint is required");
                    }
                    int repeat = intArg(args, "repeat", 0);
                    try {
                        RepeatedSend.interval(args.get("interval"));
                    } catch (IllegalArgumentException e) {
                        // an interval that is not a time or a range
                        throw new ToolExecutionException(e.getMessage());
                    }
                    return ctx.sendMessage(endpoint, args.get("body"), args.get("headers"), repeat,
                            args.get("interval")).toJson();
                }));

        register(tool("browse_endpoint",
                "Browse messages in a Camel endpoint (e.g., browse messages queued in a SEDA endpoint).")
                .param("endpoint", "string", "Endpoint URI to browse (e.g., seda:queue)", true)
                .param("limit", "string",
                        "Maximum number of messages to return (default: 50)", false)
                .param("bodyMaxChars", "string",
                        "Maximum number of characters of each message body (default, or 0 or less: 32768)", false)
                .executor((ctx, args) -> {
                    String endpoint = args.get("endpoint");
                    if (endpoint == null || endpoint.isBlank()) {
                        throw new ToolExecutionException("endpoint is required");
                    }
                    int browseLimit = ToolLimits.limit("limit", args.get("limit"), 50);
                    int bodyMaxChars = ToolLimits.limit("bodyMaxChars", args.get("bodyMaxChars"), 0);
                    return ctx.executeAction("browse", root -> {
                        root.put("filter", endpoint);
                        root.put("limit", browseLimit);
                        if (bodyMaxChars > 0) {
                            root.put("bodyMaxChars", bodyMaxChars);
                        }
                    });
                }));

        register(tool("get_thread_dump",
                "Get a JVM thread dump showing thread names, states, and stack traces.")
                .param("filter", "string",
                        "Only the threads with this text anywhere in the name (any case); with a * it must match from the start, such as Camel*",
                        false)
                .param("limit", "string", "Maximum number of threads to return, the first ones (default, or 0 or less: all)",
                        false)
                .param("stackTrace", "boolean", "Include the stack traces (default: true)", false)
                .executor((ctx, args) -> {
                    String filter = args.get("filter");
                    int limit = ToolLimits.limit("limit", args.get("limit"), 0);
                    boolean stackTrace = !"false".equalsIgnoreCase(args.get("stackTrace"));
                    String dump = ctx.executeAction("thread-dump", null);
                    if (stackTrace && !hasBound(filter, limit)) {
                        return dump;
                    }
                    return changeJson(dump, jo -> {
                        boundEntries(ctx, jo, "threads", "threads", filter, limit, false, "name");
                        if (!stackTrace && jo.get("threads") instanceof JsonArray threads) {
                            threads.forEach(thread -> ((JsonObject) thread).remove("stackTrace"));
                        }
                    });
                }));

        register(tool("get_heap_histogram",
                "Get a class-level heap histogram showing instance counts and byte usage per class. "
                                            + "Useful for diagnosing memory leaks and understanding which classes dominate heap usage.")
                .executor((ctx, args) -> ctx.executeAction("heap-histogram", null)));

        register(tool("write_heap_dump",
                "Write a heap dump (.hprof) file for deep memory analysis with tools like Eclipse MAT or VisualVM. "
                                         + "Returns the absolute file path and size of the dump.")
                .param("name", "string",
                        "File name for the heap dump (without .hprof extension). Defaults to heap-dump-<timestamp>", false)
                .param("live", "string",
                        "Whether to dump only live objects (default true). Live dumps trigger a GC first", false)
                .readOnly(false)
                .executor((ctx, args) -> {
                    String name = args.get("name");
                    String live = args.get("live");
                    if (name != null && !isPlainFileName(name)) {
                        throw new ToolExecutionException(
                                "name must be a file name without a directory (the dump is written to the process"
                                                         + " working directory): " + name);
                    }
                    return ctx.executeAction("heap-dump", root -> {
                        if (name != null && !name.isBlank()) {
                            root.put("name", name);
                        }
                        if (live != null && !live.isBlank()) {
                            root.put("live", live);
                        }
                    });
                }));

        register(tool("execute_sql",
                "Execute a SQL query against a DataSource in the running Camel application. "
                                     + "Returns structured JSON with columns, rows, and metadata for SELECT queries, "
                                     + "or an update count for INSERT/UPDATE/DELETE.")
                .param("query", "string", "The SQL query to execute", true)
                .param("datasource", "string",
                        "Name of the DataSource bean (auto-detected if only one exists)", false)
                .param("maxRows", "string", "Maximum number of rows to return (default: 100)", false)
                .readOnly(false).destructive(true)
                .executor((ctx, args) -> {
                    String sql = args.get("query");
                    if (sql == null || sql.isBlank()) {
                        throw new ToolExecutionException("'query' parameter is required");
                    }
                    String datasource = args.get("datasource");
                    int maxRows = 100;
                    String maxRowsStr = args.get("maxRows");
                    if (maxRowsStr != null && !maxRowsStr.isBlank()) {
                        try {
                            maxRows = Integer.parseInt(maxRowsStr);
                        } catch (NumberFormatException e) {
                            // use default
                        }
                    }
                    JsonObject result = ctx.executeSqlQuery(sql, datasource, maxRows, 30);
                    return result.toJson();
                }));

        register(tool("get_tool_groups",
                "Which runtime tool groups (sql, tracing, resilience, http, chaos) the integration needs, from what it "
                                         + "has: datasources and SQL endpoints, OpenTelemetry, message tracing, "
                                         + "Micrometer, circuit breakers, HTTP endpoints, camel-chaos. Returns the tools of "
                                         + "each group with one line of guidance, "
                                         + "and a fingerprint that changes only when the groups do.")
                .param("name", "string", "Name or PID of the integration (default: the selected or only one)", false)
                .executor((ctx, args) -> {
                    selectNamedProcess(ctx, args);
                    return toolGroups(ctx, ctx.readFullStatus()).toJson();
                }));

        // CAMEL-25307: what the integration serves over HTTP, and a request to it
        register(tool("get_http_endpoints",
                "List the HTTP endpoints the integration serves (Rest DSL and platform-http): method, path, "
                                            + "consumes/produces, route and OpenAPI operation, the server's base URL "
                                            + "and the contract. includeSpec=true adds the OpenAPI contract itself.")
                .param("name", "string", "Name or PID of the integration (default: the selected or only one)", false)
                .param("includeSpec", "boolean", "Add the OpenAPI contract of a contract-first service", false)
                .executor((ctx, args) -> {
                    selectNamedProcess(ctx, args);
                    JsonObject answer = HttpEndpoints.toJson(HttpEndpoints.fromStatus(ctx.readFullStatus()));
                    if ("true".equalsIgnoreCase(args.get("includeSpec"))) {
                        answer.put("spec", HttpEndpoints.capSpecs(ctx.executeAction("rest-spec", null)));
                    }
                    return answer.toJson();
                }));

        register(tool("http_request",
                "Send an HTTP request to the integration's own server (localhost and its port) and return the "
                                      + "status, headers and body. Pass the path, e.g. /api/orders/1; other hosts are "
                                      + "refused.")
                .param("method", "string", "GET (default), POST, PUT, PATCH, DELETE, HEAD or OPTIONS", false)
                .param("path", "string", "The path with query, e.g. /api/orders?status=open", true)
                .param("headers", "string", HeaderText.DESC, false)
                .param("body", "string", "The request body", false)
                .param("timeoutSeconds", "integer", "How long to wait for the answer (default 30)", false)
                .param("name", "string", "Name or PID of the integration (default: the selected or only one)", false)
                .readOnly(false).destructive(false)
                .executor((ctx, args) -> {
                    selectNamedProcess(ctx, args);
                    HttpEndpoints.Served served = HttpEndpoints.fromStatus(ctx.readFullStatus());
                    int timeout = 30;
                    try {
                        String t = args.get("timeoutSeconds");
                        if (t != null && !t.isBlank()) {
                            timeout = (int) Double.parseDouble(t);
                        }
                    } catch (NumberFormatException e) {
                        // use default
                    }
                    return HttpEndpoints.request(served != null ? served.port() : 0, args.get("method"),
                            args.get("path"), args.get("headers"), args.get("body"), timeout).toJson();
                }));

        // Route control
        registerRouteControlTool("stop_route", "stop",
                "Gracefully stop a route. The route will finish processing in-flight exchanges before stopping.");
        registerRouteControlTool("start_route", "start", "Start a stopped route.");
        registerRouteControlTool("suspend_route", "suspend",
                "Suspend a route (pauses the consumer but keeps the route loaded).");
        registerRouteControlTool("resume_route", "resume", "Resume a suspended route.");

        register(tool("stop_application",
                "Gracefully stop the Camel application. Finishes in-flight exchanges then shuts down cleanly.")
                .readOnly(false).destructive(true)
                .executor((ctx, args) -> ctx.stopApplication()));
    }

    /** Selects the process the call names, else keeps the selected one, else the only one running. */
    private static void selectNamedProcess(ToolContext ctx, Map<String, String> args) {
        String name = args.get("name");
        if (name != null && !name.isBlank()) {
            ctx.selectProcess(name);
        } else {
            ctx.selectSingleProcessIfNone();
        }
    }

    /**
     * The answer of get_tool_groups: the integration, the core tools every client has, the groups its status calls for
     * and the status keys that called for them.
     */
    static JsonObject toolGroups(ToolContext ctx, JsonObject status) {
        AppFeatures features = AppFeatures.fromStatus(status);
        ToolGroups.Selection selection = ToolGroups.select(features);
        JsonObject answer = new JsonObject();
        String app = null;
        for (RuntimeHelper.ProcessInfo p : ctx.discoverProcesses()) {
            if (p.pid() == ctx.pid()) {
                app = p.name();
            }
        }
        if (app == null && status != null && status.get("context") instanceof Map<?, ?> context
                && context.get("name") != null) {
            app = context.get("name").toString();
        }
        answer.put("app", app);
        answer.put("pid", ctx.pid());
        answer.put("fingerprint", selection.fingerprint());
        JsonArray core = new JsonArray();
        authoringTools().stream().filter(ToolDescriptor::isCore).map(ToolDescriptor::name).forEach(core::add);
        answer.put("core", core);
        JsonArray groups = new JsonArray();
        for (ToolGroups.Group g : selection.groups()) {
            JsonObject group = new JsonObject();
            group.put("id", g.group().id());
            group.put("tools", new JsonArray(g.tools()));
            group.put("guidance", g.guidance());
            groups.add(group);
        }
        answer.put("groups", groups);
        answer.put("signals", new JsonObject(features.signals()));
        return answer;
    }

    private static void registerRouteControlTool(String name, String command, String description) {
        register(tool(name, description)
                .param("routeId", "string", "The ID of the route", true)
                // stop and suspend take the consumer of the route offline
                .readOnly(false).destructive(command.equals("stop") || command.equals("suspend"))
                .executor((ctx, args) -> {
                    String routeId = args.get("routeId");
                    if (routeId == null || routeId.isBlank()) {
                        throw new ToolExecutionException("routeId is required");
                    }
                    // a route that does not exist, or fails to stop or start, is an error of the tool
                    ctx.sendAction("route", root -> {
                        root.put("id", routeId);
                        root.put("command", command);
                    });
                    return "Route " + routeId + ": " + command + " done";
                }));
    }

    // ---- DevConsole tools (data available in TUI, now surfaced for AI) ----

    private static void registerDevConsoleTools() {
        register(tool("get_circuit_breakers",
                "Get circuit breaker status from the running Camel application. Shows state (CLOSED/OPEN/HALF_OPEN), "
                                              + "call counts, failure rates, and not-permitted calls for each breaker. "
                                              + "Supports Resilience4j and MicroProfile Fault Tolerance implementations.")
                .executor((ctx, args) -> {
                    JsonObject root = ctx.readFullStatus();
                    if (root == null) {
                        return "No status available.";
                    }
                    // Circuit breaker data can be under resilience4j, fault-tolerance, or circuit-breaker sections
                    JsonArray allBreakers = new JsonArray();
                    collectCircuitBreakers(root, "resilience4j", allBreakers);
                    collectCircuitBreakers(root, "fault-tolerance", allBreakers);
                    collectCircuitBreakers(root, "circuit-breaker", allBreakers);

                    JsonObject response = new JsonObject();
                    response.put("count", allBreakers.size());
                    response.put("circuitBreakers", allBreakers);
                    if (allBreakers.isEmpty()) {
                        response.put("hint",
                                "No circuit breakers found. Add camel-resilience4j or camel-microprofile-fault-tolerance to use circuit breakers.");
                    }
                    return response.toJson();
                }));

        register(tool("get_startup_steps",
                "Get startup recorder steps showing component initialization timing. "
                                           + "Shows each startup step with duration, level, and type. "
                                           + "Useful for diagnosing slow application startup. "
                                           + "Requires startup recording to be enabled (camel.main.startup-recorder=backlog).")
                .executor((ctx, args) -> ctx.executeAction("startup-recorder", null)));

        register(tool("get_datasources",
                "Get datasource connection pool status. Shows active, idle, and total connections, "
                                         + "max pool size, and waiting threads for each datasource. "
                                         + "Supports HikariCP and Agroal connection pools.")
                .executor((ctx, args) -> ctx.readStatus("dataSources")));

        register(tool("get_spans",
                "Get OpenTelemetry trace spans from the running Camel application. "
                                   + "Shows trace IDs, span names, durations, route IDs, and status. "
                                   + "Requires OpenTelemetry tracing to be enabled (run with --observe).")
                .param("limit", "string", "Maximum number of spans to return (default: 100)", false)
                .executor((ctx, args) -> {
                    int spanLimit = ToolLimits.limit("limit", args.get("limit"), 100);
                    return ctx.executeAction("span", root -> {
                        root.put("dump", "true");
                        root.put("limit", String.valueOf(spanLimit));
                    });
                }));

        register(tool("get_genai",
                "Get the GenAI calls of the running Camel application from the genai dev console "
                                   + "(camel-ai-observability): the model calls per model with their tokens, and the "
                                   + "newest agent runs with their model calls and tool calls in order. Agent runs "
                                   + "and tool calls need camel.aiObservability.level=detailed, the messages full.")
                .param("limit", "string", "The number of the newest agent runs and model calls to list (default: 20)",
                        false)
                .param("id", "string", "The id of one call to show with its messages", false)
                .param("content", "string", "true to add the messages of the listed calls (level full only)", false)
                .executor((ctx, args) -> ctx.executeAction("genai", root -> {
                    for (String key : new String[] { "limit", "id", "content" }) {
                        String value = args.get(key);
                        if (value != null && !value.isBlank()) {
                            root.put(key, value);
                        }
                    }
                })));

        register(tool("get_metrics",
                "Get Micrometer metrics from the running Camel application. "
                                     + "Shows counters, gauges, timers, long-task timers, and distributions. "
                                     + "Useful for monitoring throughput, latency, and resource usage. "
                                     + "Requires micrometer to be enabled (run with --observe or add camel-micrometer).")
                .executor((ctx, args) -> ctx.readStatus("micrometer")));
    }

    // ---- camel-chaos: the rules, the report and the chaos action of the CLI connector (design/chaos.adoc) ----

    private static final String CHAOS_NAME
            = "Name or PID of the integration (default: the selected one, else the only one running, else the only one"
              + " with chaos switched on)";

    /**
     * The chaos tools, the nine operations of camel cmd chaos-add [--dry-run], chaos-change, chaos-remove, chaos-clear,
     * chaos-load, chaos-suggest and camel get chaos [--report]. The list and the report read the chaos console in the
     * status of the integration; the others send the chaos action of the CLI connector, which works only when chaos is
     * switched on and answers a rule that is not valid with the reason of the parser of camel.chaos.rules. Adding and
     * changing a rule, and loading a scenario, are destructive: a rule makes messages fail, wait or get lost, and
     * exception= can name any exception class. Removing and clearing only take faults away, and the report keeps the
     * removed rules. What to try (suggest) only reads the routes.
     */
    private static void registerChaosTools() {
        register(tool("chaos_list",
                "List the chaos rules of the integration (camel-chaos, development only): id, version, the rule, the "
                                    + "rule in plain words (description), state, where it can fire now (hooks), "
                                    + "matches, faults fired, time left, the expectation, and the live "
                                    + "state: observed rate next to the rate of the rule, when it last fired, faults "
                                    + "per second over the last minute, and the effect of its faults (exchanges "
                                    + "completed, recovered by redelivery, handled by the error handler, failed, in "
                                    + "flight); or why chaos is off.")
                .param("name", "string", CHAOS_NAME, false)
                .executor((ctx, args) -> {
                    selectChaosProcess(ctx, args);
                    return chaosSection(ctx, "rules").toJson();
                }));

        register(tool("chaos_report",
                "Get the chaos report of the integration (camel-chaos): the verdict (PASS or FAIL) and whether it is "
                                      + "final, the seed, every version of every rule with what it fired and its live "
                                      + "state, the expectations, the counts per route and the last 20 faults (rule, "
                                      + "fault, route, endpoint or step, exchange id); or why chaos is off.")
                .param("name", "string", CHAOS_NAME, false)
                .executor((ctx, args) -> {
                    selectChaosProcess(ctx, args);
                    return chaosSection(ctx, "report").toJson();
                }));

        register(tool("chaos_add",
                "Add a chaos rule to the integration, in the one-line form of camel.chaos.rules, e.g. "
                                   + "'endpoint=kafka:orders* error rate=0.1 until=5m'; several rules separated by ; "
                                   + "are added together (all or none). Returns the ids of the rules, each rule in "
                                   + "plain words (description, or descriptions for several), and warnings for "
                                   + "a rule that matches nothing in the integration now (often a typo: fix it with "
                                   + "chaos_change). Chaos must be on in the integration; a rule that is not valid is "
                                   + "refused with the reason.")
                .param("rule", "string",
                        "The rule in its one-line text form, as an entry of camel.chaos.rules; several rules separated by ;",
                        true)
                .param("name", "string", CHAOS_NAME, false)
                .readOnly(false).destructive(true)
                .executor((ctx, args) -> {
                    String rule = AuthoringTools.required(args, "rule");
                    selectChaosProcess(ctx, args);
                    return chaos(ctx, "add", null, rule);
                }));

        register(tool("chaos_check",
                "Check chaos rules without adding them (as camel cmd chaos-add --dry-run): each rule in plain words, "
                                     + "where it can fire, warnings, and what it would hit now (hits: the sends, polls, "
                                     + "routes or steps, each with its route). A rule that is not valid is refused "
                                     + "with the reason, as chaos_add would; nothing changes.")
                .param("rule", "string",
                        "The rule in its one-line text form, as an entry of camel.chaos.rules; several rules separated by ;",
                        true)
                .param("name", "string", CHAOS_NAME, false)
                .readOnly(true).destructive(false)
                .executor((ctx, args) -> {
                    String rule = AuthoringTools.required(args, "rule");
                    selectChaosProcess(ctx, args);
                    return chaos(ctx, "check", null, rule);
                }));

        register(tool("chaos_suggest",
                "What to try (as camel cmd chaos-suggest): chaos rules suggested per route from what the routes do, "
                                       + "the most worth trying first, such as an HTTP call without a circuit breaker, "
                                       + "a dead letter channel or a hand-off to another route over seda. Each has the "
                                       + "route, the kind of fault, the rule, why to try it, and tried=true when a rule "
                                       + "of that kind has already faulted the route, and feed: how to send messages "
                                       + "into the route (kind self, http, file or send, a hint such as the command, and "
                                       + "real=true when that goes to the real system rather than a stub). Two faults "
                                       + "at once (kind combined, after the single ones) have rules: all the rules to "
                                       + "add together (chaos_add with them separated by ;). Nothing is added: check a "
                                       + "rule with chaos_check and add it with chaos_add.")
                .param("name", "string", CHAOS_NAME, false)
                .readOnly(true).destructive(false)
                .executor((ctx, args) -> {
                    selectChaosProcess(ctx, args);
                    return chaos(ctx, "suggest", null, null);
                }));

        register(tool("chaos_load",
                "Load a chaos scenario into the integration (as camel cmd chaos-load): the rules there are now are "
                                    + "removed and the report starts again, then the rules of the scenario are added, "
                                    + "all or none (a line that is not valid is refused with the reason, and nothing "
                                    + "changes). Returns the ids and each rule in plain words, and warnings for a rule "
                                    + "that matches nothing in the integration now.")
                .param("scenario", "string",
                        "The scenario, the text of a .chaos file: one rule per line, # comments, and optionally a "
                                             + "seed=<number> line for the same sequence of faults each run",
                        true)
                .param("scenarioName", "string",
                        "The name of the scenario in the report, such as outage (default scenario)", false)
                .param("name", "string", CHAOS_NAME, false)
                .readOnly(false).destructive(true)
                .executor((ctx, args) -> {
                    String scenario = AuthoringTools.required(args, "scenario");
                    String scenarioName = args.get("scenarioName");
                    selectChaosProcess(ctx, args);
                    return ctx.executeAction("chaos", root -> {
                        root.put("command", "load");
                        root.put("text", scenario);
                        if (scenarioName != null && !scenarioName.isBlank()) {
                            root.put("name", scenarioName);
                        }
                    });
                }));

        register(tool("chaos_change",
                "Change a chaos rule of the integration: the rule with the id gets the new one-line rule and one more "
                                      + "version; the report keeps the version it replaces. Returns the id, the new "
                                      + "version and the new rule in plain words (description), and warnings when the "
                                      + "new rule matches nothing in the integration now.")
                .param("id", "string", "The id of the rule, such as r1 (chaos_list shows them)", true)
                .param("rule", "string", "The new rule in its one-line text form", true)
                .param("name", "string", CHAOS_NAME, false)
                .readOnly(false).destructive(true)
                .executor((ctx, args) -> {
                    String id = AuthoringTools.required(args, "id");
                    String rule = AuthoringTools.required(args, "rule");
                    selectChaosProcess(ctx, args);
                    return chaos(ctx, "change", id, rule);
                }));

        register(tool("chaos_remove",
                "Remove a chaos rule of the integration: its faults stop, and the report keeps what it did.")
                .param("id", "string", "The id of the rule, such as r1 (chaos_list shows them)", true)
                .param("name", "string", CHAOS_NAME, false)
                .readOnly(false).destructive(false)
                .executor((ctx, args) -> {
                    String id = AuthoringTools.required(args, "id");
                    selectChaosProcess(ctx, args);
                    return chaos(ctx, "remove", id, null);
                }));

        register(tool("chaos_clear",
                "Remove all chaos rules of the integration: no more faults, and the report keeps what they did "
                                     + "(with reset=true the report starts again, for a new experiment). Returns how "
                                     + "many were removed.")
                .param("name", "string", CHAOS_NAME, false)
                .param("reset", "boolean",
                        "Also start a new report: the removed rules, the counts per route and the verdict are gone",
                        false)
                .readOnly(false).destructive(false)
                .executor((ctx, args) -> {
                    selectChaosProcess(ctx, args);
                    boolean reset = "true".equalsIgnoreCase(args.get("reset"));
                    return ctx.executeAction("chaos", root -> {
                        root.put("command", "clear");
                        if (reset) {
                            root.put("reset", true);
                        }
                    });
                }));
        // an exploration (CAMEL-26773, CAMEL-26786): camel-chaos keeps its journal and ends its rules at the deadline,
        // so starting one is the consent to the experiments in it, which need no confirm of their own
        register(tool("chaos_explore_start",
                "Start a chaos exploration in the integration (as camel cmd chaos-explore-start): a time to try chaos "
                                             + "rules in, that camel-chaos enforces. While it runs, a rule ends at the "
                                             + "deadline at the latest, and at the deadline the rules are removed, "
                                             + "whatever happens. Its journal (the baseline, the rules tried and the "
                                             + "experiments) is in chaos_report. Run experiments in it with "
                                             + "chaos_experiment, and finish it with chaos_explore_finish. One runs at a "
                                             + "time.")
                .param("budget", "string", "How long it runs, between 10s and 2h (default 10m)", false)
                .param("focus", "string", "What it is about, such as a route (optional)", false)
                .param("name", "string", CHAOS_NAME, false)
                .readOnly(false).destructive(false)
                .executor((ctx, args) -> {
                    selectChaosProcess(ctx, args);
                    return ctx.executeAction("chaos", root -> {
                        root.put("command", "explore-start");
                        putIfSet(root, "budget", args.get("budget"));
                        putIfSet(root, "focus", args.get("focus"));
                    });
                }));

        register(tool("chaos_experiment",
                "Run one chaos experiment in the running exploration (as camel cmd chaos-experiment), in one call: it "
                                          + "adds the rules (one of them with an expectation, expect=, that decides the "
                                          + "hypothesis), sends the messages of feed when given (as send_message, with "
                                          + "body, headers, repeat and interval), waits until the expectations are "
                                          + "decided or wait is up, and ends the experiment, which removes its rules. "
                                          + "Returns the verdict (FAIL: an expectation is unmet; PASS: all are met; "
                                          + "INCONCLUSIVE: the wait was up before one was decided, so wait longer than "
                                          + "its within=), the expectations with their actual values, the faults per "
                                          + "rule, what the routes did meanwhile, the traffic sent, and the time left "
                                          + "of the exploration (timeLeft, millis), and warnings for a rule that matched "
                                          + "nothing (fix it and run again). chaos_suggest has rules to try and "
                                          + "the feed of each route.")
                .param("rule", "string",
                        "The rules in their one-line text form, separated by ;, one of them with expect=, such as"
                                         + " 'route=refunds error rate=every:5 expect=refunds:failed<=0 within=30s'",
                        true)
                .param("hypothesis", "string", "What the experiment tests, in a few words", false)
                .param("feed", "string",
                        "The endpoint, or the id of the route, to send the messages to (as the feed of chaos_suggest);"
                                         + " a route that serves HTTP gets HTTP requests, or give the path to call"
                                         + " (POST /orders/42); leave it out when the route feeds itself (a timer)",
                        false)
                .param("body", "string", "The body of the messages (file:<path>, or file:<folder> for a message per file)",
                        false)
                .param("headers", "string", HeaderText.DESC, false)
                .param("repeat", "string", "How many messages to send in all (at most 10000)", false)
                .param("interval", "string",
                        "The pause between two messages in millis, or a range such as 100..500 (at most 60000)", false)
                .param("wait", "string",
                        "The longest wait for the verdict after the messages were sent, such as 90s (default 2m, at most"
                                         + " 10m); it is at least the within= of the expectations",
                        false)
                .param("note", "string", "What to note with the experiment in the journal", false)
                .param("name", "string", CHAOS_NAME, false)
                // its rules make messages fail, wait or get lost, within the exploration the user started
                .readOnly(false).destructive(true)
                .executor((ctx, args) -> {
                    String rule = AuthoringTools.required(args, "rule");
                    String feed = args.get("feed");
                    long wait;
                    try {
                        RepeatedSend.interval(args.get("interval"));
                        wait = ChaosExperimentRun.waitMillis(args.get("wait"));
                    } catch (IllegalArgumentException e) {
                        throw new ToolExecutionException(e.getMessage());
                    }
                    int repeat = intArg(args, "repeat", 0);
                    selectChaosProcess(ctx, args);
                    ChaosExperimentRun.Feed traffic = feed != null && !feed.isBlank()
                            ? new ChaosExperimentRun.Feed(
                                    feed, args.get("body"), args.get("headers"), repeat,
                                    args.get("interval"))
                            : null;
                    // the run checks the feed first: an experiment without messages says nothing, so the AI gets the
                    // routes to feed instead, as a tool error (and the status is read once for it)
                    try {
                        return ChaosExperimentRun.run(new ChaosExperimentRun.Integration() {
                            @Override
                            public JsonObject chaos(String command, Consumer<JsonObject> options) {
                                String answer = ctx.executeAction("chaos", root -> {
                                    root.put("command", command);
                                    options.accept(root);
                                });
                                return Jsoner.deserialize(answer, new JsonObject());
                            }

                            @Override
                            public JsonObject send(ChaosExperimentRun.Feed f) {
                                return ctx.sendMessage(f.endpoint(), f.body(), f.headers(), f.repeat(), f.interval());
                            }

                            @Override
                            public JsonObject status() {
                                return ctx.readFullStatus();
                            }
                        }, args.get("hypothesis"), rule, traffic, wait, args.get("note")).toJson();
                    } catch (IllegalArgumentException e) {
                        throw new ToolExecutionException(e.getMessage(), e);
                    }
                }));

        register(tool("chaos_explore_finish",
                "Finish the chaos exploration of the integration before its deadline (as camel cmd chaos-explore-finish):"
                                              + " the rules are removed (an open experiment is ended), and the journal "
                                              + "stays in chaos_report. Returns the journal: the rules tried, the "
                                              + "experiments with their verdicts, and the baseline.")
                .param("name", "string", CHAOS_NAME, false)
                .readOnly(false).destructive(false)
                .executor((ctx, args) -> {
                    selectChaosProcess(ctx, args);
                    return chaos(ctx, "explore-finish", null, null);
                }));
    }

    private static void putIfSet(JsonObject root, String key, String value) {
        if (value != null && !value.isBlank()) {
            root.put(key, value);
        }
    }

    /**
     * Selects the integration of a chaos tool, as camel cmd chaos-add picks it: the one the call names, else the
     * selected one, else the only one running, else the only one with chaos switched on. When none of them is clear,
     * the error lists the running integrations, so the agent can name one.
     */
    private static void selectChaosProcess(ToolContext ctx, Map<String, String> args) {
        String name = args.get("name");
        if (name != null && !name.isBlank()) {
            ctx.selectProcess(name);
        } else if (!ctx.hasProcess() && ctx.isAutoSelectSingleProcess()) {
            try {
                ctx.selectProcess(ProcessFinder.requireOneForChaos(null).pid());
            } catch (CliException e) {
                throw new ToolExecutionException(e.getMessage());
            }
        }
    }

    /** Sends the chaos action, and returns the answer of the integration; a refusal is an error with its reason. */
    private static String chaos(ToolContext ctx, String command, String id, String rule) {
        return ctx.executeAction("chaos", root -> {
            root.put("command", command);
            if (id != null) {
                root.put("id", id);
            }
            if (rule != null) {
                root.put("rule", rule);
            }
        });
    }

    /**
     * Whether chaos is on, and the rules or the report from the chaos console in the status of the integration; or why
     * chaos is off.
     */
    static JsonObject chaosSection(ToolContext ctx, String key) {
        JsonObject status = ctx.readFullStatus();
        if (status == null) {
            throw new ToolExecutionException("No status from the integration with pid " + ctx.pid() + " yet");
        }
        if (!(status.get("chaos") instanceof Map<?, ?> chaos)) {
            throw new ToolExecutionException(
                    "camel-chaos is not on the classpath of the integration with pid " + ctx.pid()
                                             + ": run it with camel run --chaos, or add the camel-chaos dependency");
        }
        JsonObject answer = new JsonObject();
        boolean on = Boolean.TRUE.equals(chaos.get("enabled")) || "true".equals(String.valueOf(chaos.get("enabled")));
        answer.put("enabled", on);
        if (on) {
            Object value = chaos.get(key);
            answer.put(key, value != null ? value : "rules".equals(key) ? new JsonArray() : new JsonObject());
        } else {
            answer.put("reason", chaos.get("reason"));
        }
        return answer;
    }

    @SuppressWarnings("unchecked")
    private static void collectCircuitBreakers(JsonObject root, String sectionKey, JsonArray target) {
        Object section = root.get(sectionKey);
        if (!(section instanceof JsonObject sectionObj)) {
            return;
        }
        Object breakers = sectionObj.get("circuitBreakers");
        if (!(breakers instanceof List<?> breakerList)) {
            return;
        }
        String component = switch (sectionKey) {
            case "resilience4j" -> "resilience4j";
            case "fault-tolerance" -> "fault-tolerance";
            default -> "core";
        };
        for (Object b : breakerList) {
            if (b instanceof JsonObject bj) {
                JsonObject entry = new JsonObject();
                entry.put("component", component);
                entry.put("routeId", bj.get("routeId"));
                entry.put("id", bj.get("id"));
                entry.put("state", bj.get("state"));
                entry.put("bufferedCalls", bj.get("bufferedCalls"));
                entry.put("successfulCalls", bj.get("successfulCalls"));
                entry.put("failedCalls", bj.get("failedCalls"));
                entry.put("notPermittedCalls", bj.get("notPermittedCalls"));
                entry.put("failureRate", bj.get("failureRate"));
                // as camel get circuit-breaker shows them, when the breaker counts them
                for (String key : new String[] { "fallbackCalls", "timedOutCalls", "bulkheadRejectedCalls" }) {
                    if (bj.get(key) != null) {
                        entry.put(key, bj.get(key));
                    }
                }
                target.add(entry);
            }
        }
    }

    /** The default cap of the source code of get_route_source: each route repeats the whole file it came from. */
    static final int ROUTE_SOURCE_MAX_CHARS = 20_000;

    /**
     * The route source with at most {@code maxChars} characters of code in all, in the order of the routes: the lines
     * that do not fit are left out, a route that lost lines says {@code codeTruncated}, and the answer says what to ask
     * for. As it is when it fits, or is not JSON.
     */
    static String capRouteSource(String source, int maxChars) {
        try {
            if (Jsoner.deserialize(source) instanceof JsonObject jo && jo.getCollection("routes") != null) {
                int budget = maxChars;
                boolean cut = false;
                for (Object r : jo.getCollection("routes")) {
                    if (!(r instanceof JsonObject route) || route.getCollection("code") == null) {
                        continue;
                    }
                    JsonArray kept = new JsonArray();
                    boolean full = true;
                    for (Object line : route.getCollection("code")) {
                        String text = line instanceof JsonObject l ? l.getString("code") : null;
                        int size = text != null ? text.length() : 0;
                        if (size > budget) {
                            full = false;
                            break;
                        }
                        budget -= size;
                        kept.add(line);
                    }
                    if (!full) {
                        cut = true;
                        route.remove("code");
                        if (!kept.isEmpty()) {
                            route.put("code", kept);
                        }
                        route.put("codeTruncated", true);
                    }
                }
                if (cut) {
                    jo.put("note", "The source code is cut at " + maxChars + " characters in all. Ask for fewer routes"
                                   + " with filter or limit, or for more code with maxChars.");
                    return jo.toJson();
                }
            }
        } catch (Exception e) {
            LOG.debug("Cannot read the route source to cap it: {}", e.getMessage(), e);
        }
        return source;
    }

    private static boolean hasBound(String filter, int limit) {
        return limit > 0 || filter != null && !filter.isBlank();
    }

    /** The answer of the integration with a change; as it is when it is not a JSON object. */
    private static String changeJson(String answer, Consumer<JsonObject> change) {
        Object json;
        try {
            json = Jsoner.deserialize(answer);
        } catch (DeserializationException e) {
            // a text, such as that there is no status
            return answer;
        }
        if (json instanceof JsonObject jo) {
            change.accept(jo);
            return jo.toJson();
        }
        return answer;
    }

    /**
     * Keeps the entries of a list that match the filter, and at most {@code limit} of them. When entries are left out
     * by the limit, or none matches, a note says how many there are and what to ask for: an empty list alone makes a
     * model try variants of the same filter.
     *
     * @param what   what the entries are, for the note
     * @param filter the text, or pattern, to look for in the keys of an entry; or null for all
     * @param limit  the most entries, or 0 for all
     * @param latest whether the limit keeps the last entries, for a list that is oldest first
     * @param keys   the keys of an entry the filter looks in; none for a list without a filter
     */
    private static void boundEntries(
            ToolContext ctx, JsonObject jo, String list, String what, String filter, int limit, boolean latest,
            String... keys) {
        if (!(jo.get(list) instanceof JsonArray all)) {
            return;
        }
        boolean filtered = filter != null && !filter.isBlank();
        List<Object> kept = filtered
                ? all.stream().filter(entry -> matchesAny(ctx, (JsonObject) entry, filter.trim(), keys)).toList() : all;
        int matches = kept.size();
        if (filtered && matches == 0 && !all.isEmpty()) {
            jo.put("note", "None of the " + all.size() + " " + what + " has '" + filter.trim() + "' in "
                           + String.join(" or ", keys) + ". Try a shorter text, or leave out filter to see them all.");
        } else if (limit > 0 && matches > limit) {
            kept = latest ? kept.subList(matches - limit, matches) : kept.subList(0, limit);
            jo.put("note", "These are the " + (latest ? "latest " : "first ") + limit + " of " + matches + " " + what
                           + (filtered ? " that match the filter" : "") + ". Ask for more with limit"
                           + (keys.length > 0 ? ", or for fewer with filter." : "."));
        }
        jo.put(list, new JsonArray(kept));
    }

    private static boolean matchesAny(ToolContext ctx, JsonObject entry, String filter, String... keys) {
        for (String key : keys) {
            if (entry.get(key) != null && matches(ctx.maskSecrets(entry.get(key).toString()), filter)) {
                return true;
            }
        }
        return false;
    }

    /**
     * Whether the filter is in the text, or is a pattern that matches it. Camel's patterns have no * at the start,
     * which would match nothing without a word about why, so it is taken here; and a uri is found as the route has it
     * (kafka:orders) and as the integration has it (kafka://orders).
     */
    private static boolean matches(String text, String filter) {
        String value = text.replace("://", ":");
        String wanted = filter.replace("://", ":");
        if (wanted.startsWith("*")) {
            String rest = wanted.substring(1);
            return rest.endsWith("*")
                    ? StringHelper.containsIgnoreCase(value, rest.substring(0, rest.length() - 1))
                    : value.toLowerCase(Locale.ROOT).endsWith(rest.toLowerCase(Locale.ROOT));
        }
        return StringHelper.containsIgnoreCase(value, wanted) || PatternHelper.matchPattern(value, wanted);
    }

    /**
     * Cuts the message bodies of the traced steps: a step has the body of its message, and those of the calls it made
     * to external systems.
     */
    private static void clipBodies(ToolContext ctx, Object json, int maxChars) {
        if (json instanceof JsonArray array) {
            array.forEach(entry -> clipBodies(ctx, entry, maxChars));
        } else if (json instanceof JsonObject jo) {
            // of a failed HTTP call
            if (jo.get("responseBody") instanceof String text) {
                jo.put("responseBody", clip(ctx, text, maxChars));
            }
            jo.forEach((key, value) -> {
                if ("body".equals(key)) {
                    clipBody(ctx, value, maxChars);
                } else {
                    clipBodies(ctx, value, maxChars);
                }
            });
        }
    }

    /**
     * Cuts the text of a body. A body that is data (a Map, a list) is there as JSON too, which is left out when it is
     * longer, as the tracer does: JSON cut short is no JSON.
     */
    private static void clipBody(ToolContext ctx, Object json, int maxChars) {
        if (json instanceof JsonObject body) {
            if (body.get("value") instanceof String text) {
                body.put("value", clip(ctx, text, maxChars));
            }
            if (body.get("json") != null && Jsoner.serialize(body.get("json")).length() > maxChars) {
                body.remove("json");
                body.remove("jsonTypes");
            }
        }
    }

    private static String clip(ToolContext ctx, String text, int maxChars) {
        if (text.length() <= maxChars) {
            return text;
        }
        // before it is cut: the start of a secret is not recognized as one
        String masked = ctx.maskSecrets(text);
        return masked.length() > maxChars
                ? masked.substring(0, maxChars) + "... [Body clipped after " + maxChars + " chars]" : masked;
    }

    /** The limit of routes of a route read: 0 (no limit, as before) when there is none or it is below 1. */
    private static int routeLimit(Map<String, String> args) {
        return ToolLimits.limit("limit", args.get("limit"), 0);
    }

    private static void putRouteLimit(JsonObject root, int limit) {
        if (limit > 0) {
            root.put("limit", limit);
        }
    }

    /** The route pattern of the route-dump and route-structure actions: all routes when none is given. */
    private static String routeFilter(String routeId) {
        return routeId != null && !routeId.isBlank() ? routeId : "*";
    }

    /**
     * The route structure with the data type each Kamelet a step calls turns the body into (kameletInput, CAMEL-27475),
     * from the Kamelets of the project directory or of the catalog the integration uses (camel run --kamelets-version);
     * as it is when it is not JSON or calls no Kamelet.
     */
    static String withKameletInputs(String routeStructure, ToolContext ctx) {
        if (routeStructure == null || !routeStructure.contains("kamelet")) {
            return routeStructure;
        }
        try {
            if (Jsoner.deserialize(routeStructure) instanceof JsonObject jo
                    && KameletInput.addTo(jo, ctx.defaultDirectory(), ctx.catalog(),
                            ctx.pid() > 0 ? ActionClient.kameletsVersionOf(ctx.pid()) : null)
                       > 0) {
                return jo.toJson();
            }
        } catch (Exception e) {
            LOG.debug("Cannot add the data types of the Kamelets to the route structure: {}", e.getMessage(), e);
        }
        return routeStructure;
    }

    /**
     * The route structure with only the steps reached with more than one body type, or a message that says there are
     * none (and why there may be none).
     */
    static String onlyVaried(String routeStructure) {
        try {
            if (Jsoner.deserialize(routeStructure) instanceof JsonObject jo) {
                JsonObject answer = CamelRouteStructureAction.onlyVaried(jo);
                JsonArray routes = answer.getCollection("routes");
                if (routes == null || routes.isEmpty()) {
                    answer.put("message", "No step has been reached with more than one body type. The message history"
                                          + " records the body types, as camel run --dev turns it on.");
                }
                return answer.toJson();
            }
        } catch (Exception e) {
            LOG.debug("Cannot read the route structure to keep the varied steps: {}", e.getMessage(), e);
        }
        return routeStructure;
    }

    /** Whether a heap dump name is only a file name, so the dump stays in the process working directory. */
    static boolean isPlainFileName(String name) {
        return !name.contains("/") && !name.contains("\\") && !".".equals(name) && !"..".equals(name);
    }

    // ---- Example tools ----

    /** Argument descriptions of the example tools, shared with the MCP server (CAMEL-25535). */
    public static final String EXAMPLE_LEVEL_DESC
            = "Only the examples of one group (level): quick-start, run, transform, route, fail-well, connect, "
              + "connect-service, contracts, ai, cloud or showcase";
    public static final String EXAMPLE_NAME_DESC
            = "Example name as listed, e.g. quick-start/timer-log or fail-well/circuit-breaker (the short name without "
              + "the group, such as timer-log, works too)";
    public static final String EXAMPLE_FILE_DESC
            = "File name within the example, as in its files, e.g. timer-log.camel.yaml, application.properties "
              + "or test/timer-log.citrus.it.yaml (its Citrus test) for quick-start/timer-log";
    /** The filter of the example list, shared with the MCP server. */
    public static final String EXAMPLE_FILTER_DESC
            = "Filter by name, description or tag (case-insensitive; every word must match); citrus finds the "
              + "examples with a Citrus test";

    private static void registerExampleTools() {
        register(tool("list_examples",
                "List the Camel CLI examples, grouped as the ladder of the examples (quick-start, run, transform, "
                                       + "route, fail-well, connect, connect-service, contracts, ai, cloud, showcase). "
                                       + "Returns the groups (level, title, intro) and the examples in reading order with "
                                       + "name, title, description, level, order, tags, what they teach, the infra "
                                       + "services they need, whether they are bundled and their files (test/ has the "
                                       + "Citrus test, run with camel test run). "
                                       + "Call it without arguments for the whole ladder, with level for one group.")
                .param("filter", "string", EXAMPLE_FILTER_DESC, false)
                .param("level", "string", EXAMPLE_LEVEL_DESC, false)
                .param("limit", "integer", "Maximum number of examples to return (default: all)", false)
                .executor((ctx, args) -> {
                    String filter = args.get("filter");
                    String level = args.get("level");
                    // no cap by default: without arguments the answer is the whole ladder, which grows with each sync
                    int limit = ToolLimits.limit("limit", args.get("limit"), Integer.MAX_VALUE);
                    List<JsonObject> catalog2 = ExampleHelper.loadCatalog();
                    if (level != null && !level.isBlank()) {
                        List<String> levels = new ArrayList<>(ExampleHelper.groupByLevel(catalog2).keySet());
                        String wanted = level.trim();
                        if (levels.stream().noneMatch(wanted::equalsIgnoreCase)) {
                            // an old level such as beginner answered 0 examples otherwise (CAMEL-25535)
                            throw new ToolExecutionException(
                                    "No example at level " + wanted + "; the levels are: " + String.join(", ", levels));
                        }
                        level = wanted;
                    }
                    List<JsonObject> filtered = ExampleHelper.filterExamples(catalog2, filter);
                    List<JsonObject> groups = new ArrayList<>();
                    List<JsonObject> results = new ArrayList<>();
                    int total = 0;
                    for (Map.Entry<String, List<JsonObject>> group : ExampleHelper.groupByLevel(filtered).entrySet()) {
                        if (level != null && !level.isBlank() && !group.getKey().equalsIgnoreCase(level)) {
                            continue;
                        }
                        total += group.getValue().size();
                        JsonObject g = new JsonObject();
                        g.put("level", group.getKey());
                        g.put("title", ExampleHelper.getGroupTitle(group.getKey()));
                        g.put("intro", ExampleHelper.getGroupIntro(group.getKey()));
                        g.put("count", group.getValue().size());
                        groups.add(g);
                        for (JsonObject entry : group.getValue()) {
                            if (results.size() >= limit) {
                                continue;
                            }
                            JsonObject jo = new JsonObject();
                            jo.put("name", entry.getString("name"));
                            jo.put("title", entry.getString("title"));
                            jo.put("description", entry.getString("description"));
                            jo.put("level", entry.getString("level"));
                            if (ExampleHelper.getOrder(entry) != Integer.MAX_VALUE) {
                                jo.put("order", ExampleHelper.getOrder(entry));
                            }
                            jo.put("tags", entry.get("tags"));
                            jo.put("teaches", ExampleHelper.getTeaches(entry));
                            jo.put("infraServices", ExampleHelper.getInfraServices(entry));
                            String needs = ExampleHelper.getNeeds(entry);
                            if (needs != null) {
                                jo.put("needs", needs);
                            }
                            jo.put("bundled", ExampleHelper.isBundled(entry));
                            jo.put("requiresDocker", ExampleHelper.requiresDocker(entry));
                            jo.put("files", exampleFiles(entry));
                            results.add(jo);
                        }
                    }
                    JsonObject response = new JsonObject();
                    response.put("count", results.size());
                    response.put("total", total);
                    response.put("groups", groups);
                    response.put("examples", results);
                    return response.toJson();
                }));

        register(tool("get_example_file",
                "Get the content of a file from a Camel CLI example: the content of a bundled example, the GitHub "
                                          + "URL of the file for the others. Returns the full name of the example.")
                .param("example", "string", EXAMPLE_NAME_DESC, true)
                .param("file", "string", EXAMPLE_FILE_DESC, true)
                .executor((ctx, args) -> exampleFile(args.get("example"), args.get("file")).toJson()));
    }

    /**
     * A file of an example: the catalog entry is found by its full or short name and the bundled resource is read from
     * the entry's name, so a short name reads the file as well (CAMEL-25535).
     */
    static JsonObject exampleFile(String example, String file) {
        if (example == null || example.isBlank()) {
            throw new ToolExecutionException("example name is required");
        }
        if (file == null || file.isBlank()) {
            throw new ToolExecutionException("file name is required");
        }
        String wanted = example.trim();
        String fileName = file.trim();
        JsonObject entry = resolveExample(ExampleHelper.loadCatalog(), wanted);
        String name = entry.getString("name");
        List<String> files = exampleFiles(entry);
        if (!files.contains(fileName)) {
            throw new ToolExecutionException(
                    "File '" + fileName + "' not found in example '" + name + "'. Available files: " + files);
        }
        JsonObject answer = new JsonObject();
        answer.put("example", name);
        answer.put("file", fileName);
        if (ExampleHelper.isBundled(entry)) {
            // the resource path comes from the catalog entry, not from the name the caller gave
            String resourcePath = "examples/" + name + "/" + fileName;
            try (InputStream is = ExampleHelper.class.getClassLoader().getResourceAsStream(resourcePath)) {
                if (is == null) {
                    throw new ToolExecutionException("Could not read bundled file: " + resourcePath);
                }
                answer.put("content", IOHelper.loadText(is));
            } catch (IOException e) {
                throw new ToolExecutionException("Could not read bundled file: " + resourcePath + ": " + e.getMessage());
            }
        } else {
            answer.put("githubUrl", ExampleHelper.getGithubUrl(entry) + "/" + fileName);
        }
        return answer;
    }

    /**
     * The files of an example as the example tools list them: the files it runs with, and its Citrus test, which the
     * catalog leaves out. A model asked to write a Citrus test had no sample to read (test-citrus-orders of the
     * benchmark).
     */
    static List<String> exampleFiles(JsonObject entry) {
        List<String> files = new ArrayList<>(ExampleHelper.getFiles(entry));
        files.addAll(ExampleHelper.getTestFiles(entry));
        return files;
    }

    /**
     * The catalog entry of an example by its full name, or by its short name when only one example has it, as camel run
     * resolves it; an ambiguous short name answers with the candidates, an unknown one with the closest names.
     */
    static JsonObject resolveExample(List<JsonObject> catalog, String example) {
        if (!example.contains("/")) {
            List<JsonObject> same = ExampleHelper.findExamplesByShortName(catalog, example);
            if (same.size() > 1) {
                throw new ToolExecutionException(
                        "Ambiguous example: " + example + ". Use one of: "
                                                 + same.stream().map(e -> e.getString("name"))
                                                         .collect(Collectors.joining(", ")));
            }
        }
        JsonObject entry = ExampleHelper.findExample(catalog, example);
        if (entry == null) {
            List<String> similar = ExampleHelper.suggestExamples(catalog, example);
            throw new ToolExecutionException(
                    "Example not found: " + example
                                             + (similar.isEmpty()
                                                     ? ". Use list_examples to see the examples."
                                                     : ". Did you mean: " + String.join(", ", similar) + "?"));
        }
        return entry;
    }

    // ---- Processor detail enrichment ----

    private static void enrichWithDocs(JsonObject json, ToolContext ctx) {
        CamelCatalog cat = ctx.catalog();
        JsonArray routes = (JsonArray) json.get("routes");
        if (routes != null) {
            for (Object routeObj : routes) {
                if (routeObj instanceof JsonObject routeJson) {
                    enrichRouteProcessors(routeJson, cat);
                }
            }
        } else {
            enrichRouteProcessors(json, cat);
        }
    }

    private static void enrichRouteProcessors(JsonObject routeJson, CamelCatalog cat) {
        JsonArray processors = (JsonArray) routeJson.get("processors");
        if (processors == null) {
            return;
        }
        for (Object obj : processors) {
            if (!(obj instanceof JsonObject processor)) {
                continue;
            }
            String type = processor.getString("type");
            if (type == null) {
                continue;
            }
            JsonObject opts = processor.getMap("options");
            if ("from".equals(type) || "to".equals(type) || "toD".equals(type) || "wireTap".equals(type)
                    || "enrich".equals(type) || "pollEnrich".equals(type)) {
                enrichComponentOptions(processor, opts, cat);
            } else {
                enrichEipOptions(processor, type, opts, cat);
            }
        }
    }

    private static void enrichComponentOptions(JsonObject processor, JsonObject opts, CamelCatalog cat) {
        String uri = processor.getString("endpointUri");
        if (uri == null) {
            uri = opts != null ? opts.getString("uri") : null;
        }
        if (uri == null) {
            return;
        }
        String scheme = uri.contains(":") ? uri.substring(0, uri.indexOf(':')) : uri;
        ComponentModel model = cat.componentModel(scheme);
        if (model == null) {
            return;
        }
        processor.put("componentDescription", model.getDescription());

        if (opts != null && model.getEndpointOptions() != null) {
            JsonObject optionDocs = new JsonObject();
            for (BaseOptionModel opt : model.getEndpointOptions()) {
                if (opts.containsKey(opt.getName())) {
                    optionDocs.put(opt.getName(), buildOptionDoc(opt));
                }
            }
            if (!optionDocs.isEmpty()) {
                processor.put("optionDocs", optionDocs);
            }
        }
    }

    private static void enrichEipOptions(JsonObject processor, String type, JsonObject opts, CamelCatalog cat) {
        EipModel model = cat.eipModel(type);
        if (model == null) {
            return;
        }
        processor.put("eipDescription", model.getDescription());

        if (opts != null && model.getOptions() != null) {
            JsonObject optionDocs = new JsonObject();
            for (BaseOptionModel opt : model.getOptions()) {
                if (opts.containsKey(opt.getName())) {
                    optionDocs.put(opt.getName(), buildOptionDoc(opt));
                }
            }
            if (!optionDocs.isEmpty()) {
                processor.put("optionDocs", optionDocs);
            }
        }
    }

    private static JsonObject buildOptionDoc(BaseOptionModel opt) {
        JsonObject doc = new JsonObject();
        doc.put("description", opt.getDescription());
        doc.put("type", opt.getType());
        if (opt.getGroup() != null && !opt.getGroup().isEmpty()) {
            doc.put("group", opt.getGroup());
        }
        if (opt.getDefaultValue() != null) {
            doc.put("defaultValue", opt.getDefaultValue().toString());
        }
        if (opt.isRequired()) {
            doc.put("required", true);
        }
        if (opt.isDeprecated()) {
            doc.put("deprecated", true);
        }
        if (opt.getEnums() != null && !opt.getEnums().isEmpty()) {
            doc.put("enum", opt.getEnums());
        }
        return doc;
    }

    // ---- Utility ----

    /**
     * The steps of the last completed exchange, one line each: route, node, elapsed, and the body's type and size as it
     * reached the step (from the message dump of the trace event), without the bodies, headers and properties.
     */
    static JsonObject historySummary(JsonObject history) {
        JsonObject answer = new JsonObject();
        if (history.get("name") != null) {
            answer.put("name", history.get("name"));
        }
        JsonArray steps = new JsonArray();
        Object traces = history.get("traces");
        if (traces instanceof List<?> list) {
            for (Object o : list) {
                if (!(o instanceof JsonObject t)) {
                    continue;
                }
                JsonObject step = new JsonObject();
                for (String key : new String[] {
                        "routeId", "nodeId", "nodeShortName", "nodeLabel", "location", "elapsed",
                        "first", "last", "failed" }) {
                    if (t.get(key) != null) {
                        step.put(key, t.get(key));
                    }
                }
                if (t.get("message") instanceof JsonObject m && m.get("body") instanceof JsonObject b) {
                    if (b.get("type") != null) {
                        step.put("bodyType", b.get("type"));
                    }
                    if (b.get("size") != null) {
                        step.put("bodySize", b.get("size"));
                    }
                }
                steps.add(step);
            }
        }
        answer.put("steps", steps);
        return answer;
    }
}
