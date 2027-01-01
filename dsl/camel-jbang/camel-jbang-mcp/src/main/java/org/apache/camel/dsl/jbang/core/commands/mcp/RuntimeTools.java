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
package org.apache.camel.dsl.jbang.core.commands.mcp;

import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.TimeUnit;
import java.util.regex.Pattern;

import jakarta.enterprise.context.ApplicationScoped;
import jakarta.inject.Inject;

import io.quarkiverse.mcp.server.Tool;
import io.quarkiverse.mcp.server.ToolArg;
import io.quarkiverse.mcp.server.ToolCallException;
import io.quarkiverse.mcp.server.ToolGuardrails;
import org.apache.camel.dsl.jbang.core.commands.ai.ToolContext;
import org.apache.camel.dsl.jbang.core.commands.ai.ToolExecutionException;
import org.apache.camel.dsl.jbang.core.commands.ai.ToolRegistry;
import org.apache.camel.dsl.jbang.core.common.HeaderText;
import org.apache.camel.util.json.JsonObject;
import org.apache.camel.util.json.Jsoner;

/**
 * MCP tools for inspecting and interacting with running Camel applications.
 * <p>
 * These tools are thin MCP wrappers that delegate to the shared {@link ToolRegistry}. Each method resolves the
 * {@code nameOrPid} parameter (an MCP-specific concern for multi-process discovery) and then delegates to the
 * corresponding {@link ToolRegistry} tool for the actual logic.
 * <p>
 * The {@code @Tool} and {@code @ToolArg} annotations are required by the Quarkus MCP server for protocol discovery but
 * all tool logic lives in {@link ToolRegistry}, ensuring a single source of truth shared with the Agent REPL.
 */
@McpSecured
@ApplicationScoped
public class RuntimeTools {

    private static final String NAME_OR_PID_DESC
            = "Name or PID of the Camel process. Leave empty to auto-detect (works when exactly one Camel process is running)";

    private static final String CHAOS_NAME_OR_PID_DESC
            = "Name or PID of the Camel process. Leave empty to auto-detect: the only Camel process running, else the"
              + " only one with chaos switched on";

    private static final String RECORDING_DIRECTORY_DESC = "Project directory (default: where the integration runs)";

    private static final Set<String> MEMORY_LEAK_COMMANDS = Set.of("start", "stop", "status", "query", "compare");
    private static final int SINGLE_DEFAULT_DURATION = 60;
    private static final int DUAL_DEFAULT_DURATION = 30;

    /** One statement that starts as a query, with no ; but at its end. */
    private static final Pattern SINGLE_SELECT
            = Pattern.compile("[\\s(]*(?:select|show|describe|desc)\\b[^;]*;?\\s*", Pattern.CASE_INSENSITIVE);
    /**
     * A word that writes: SELECT INTO, a data change inside a query, or a second statement of SQL Server. Such a
     * statement can also leave a transaction or a setting behind on the connection, which goes back to the pool of the
     * application, or keep the connection busy (WAITFOR, WHILE). It also counts right after a number, as SQL Server
     * reads 0xTRUNCATE as 0x and TRUNCATE.
     */
    private static final Pattern SQL_WRITE_WORD = Pattern.compile(
            "(?:(?<![a-z_])|(?<![a-z0-9_])[0-9][a-z0-9_.]*)(?:into|insert|update|delete|merge|drop|alter|create|truncate|exec|execute|call|grant|revoke|deny"
                                                                  + "|shutdown|kill|backup|restore|dbcc|reconfigure|disable|enable|writetext|updatetext|receive"
                                                                  + "|begin|commit|rollback|save|set|use|declare|setuser|revert|checkpoint|send|conversation|waitfor|while)"
                                                                  + "(?![a-z0-9_])",
            Pattern.CASE_INSENSITIVE);
    /** Where a comment starts in some dialect: // is one in H2, # in MySQL. */
    private static final Pattern SQL_COMMENT = Pattern.compile("--|/\\*|//|#");
    private static final String SQL_WHITESPACE = " \t\r\n\f";
    /** What can stand before a ( that calls nothing, besides a word. */
    private static final String SQL_OPERATORS = "(,=<>+-*/%|";
    /** The words that can stand before a (: keywords, types with a length, and functions that only compute a value. */
    private static final Set<String> SQL_WORDS_BEFORE_PARENTHESIS = Set.of(
            // keywords
            "select", "distinct", "from", "join", "on", "using", "where", "and", "or", "not", "in", "exists", "any", "all",
            "some", "between", "like", "case", "when", "then", "else", "by", "having", "union", "except", "intersect", "as",
            "over", "filter", "limit",
            // types
            "char", "varchar", "nvarchar", "decimal", "numeric",
            // aggregate and window functions
            "count", "sum", "min", "max", "avg", "stddev", "variance", "string_agg", "group_concat", "listagg", "array_agg",
            "row_number", "rank", "dense_rank", "ntile", "lag", "lead", "first_value", "last_value",
            // functions of a value
            "coalesce", "nullif", "ifnull", "isnull", "nvl", "greatest", "least", "cast", "convert", "lower", "upper",
            "trim", "ltrim", "rtrim", "length", "len", "char_length", "substring", "substr", "left", "right", "replace",
            "concat", "concat_ws", "abs", "round", "floor", "ceil", "ceiling", "mod", "power", "sqrt", "sign",
            // functions of a date
            "now", "current_date", "current_timestamp", "getdate", "date", "time", "timestamp", "year", "month", "day",
            "hour", "minute", "second", "extract", "date_trunc", "date_format", "datediff", "dateadd", "to_char",
            "to_date");

    @Inject
    RuntimeService runtimeService;

    @Inject
    McpSecretRedactor redactor;

    // ---- Delegation helpers ----

    /**
     * Resolve nameOrPid via {@link RuntimeService}, create a {@link ToolContext} with the resolved PID, and delegate to
     * the shared {@link ToolRegistry}.
     *
     * @param  registryToolName the tool name in ToolRegistry (e.g., "get_context")
     * @param  nameOrPid        MCP process selector (name, PID, or empty for auto-detect)
     * @param  args             tool arguments as a String map
     * @return                  the tool result as a JsonObject suitable for MCP responses
     */
    private JsonObject delegateToRegistry(String registryToolName, String nameOrPid, Map<String, String> args) {
        return delegateToRegistry(registryToolName, runtimeService.findSingleProcess(nameOrPid), args);
    }

    private JsonObject delegateToRegistry(
            String registryToolName, RuntimeService.ProcessInfo p, Map<String, String> args) {
        ToolContext ctx = new ToolContext();
        ctx.selectProcess(p.pid());
        if (redactor != null) {
            ctx.setSecretMask(redactor::redactIfEnabled);
        }
        try {
            Object result = ToolRegistry.execute(registryToolName, ctx, args);
            return McpToolNames.of(toJsonObject(result));
        } catch (ToolExecutionException e) {
            throw new ToolCallException(McpToolNames.of(e.getMessage()), e);
        }
    }

    /**
     * Convert a {@link ToolRegistry} result (typically a JSON String or JsonObject) into a {@link JsonObject} for MCP
     * serialization.
     */
    static JsonObject toJsonObject(Object result) {
        if (result instanceof JsonObject jo) {
            return jo;
        }
        if (result == null) {
            return new JsonObject();
        }
        String str = result.toString();
        try {
            Object parsed = Jsoner.deserialize(str);
            if (parsed instanceof JsonObject jo) {
                return jo;
            }
        } catch (Exception e) {
            // not a valid JSON object — wrap as plain text
        }
        JsonObject wrapper = new JsonObject();
        wrapper.put("result", str);
        return wrapper;
    }

    // ---- Process discovery (MCP-specific, not in ToolRegistry) ----

    @ToolGuardrails(input = McpArgumentGuardrail.class, output = McpArgumentGuardrail.class)
    @Tool(annotations = @Tool.Annotations(readOnlyHint = true, destructiveHint = false, openWorldHint = false),
          description = """
                  List all running Camel processes that can be inspected. \
                  Returns PID, name, and context name for each discovered process.""")
    public List<RuntimeService.ProcessInfo> camel_runtime_processes() {
        return runtimeService.discoverProcesses();
    }

    // ---- Read-only status tools ----

    @ToolGuardrails(input = McpArgumentGuardrail.class, output = McpArgumentGuardrail.class)
    @Tool(annotations = @Tool.Annotations(readOnlyHint = true, destructiveHint = false, openWorldHint = false),
          description = "Get Camel context information: name, version, state, uptime, route count, exchange statistics.")
    public JsonObject camel_runtime_context(
            @ToolArg(description = NAME_OR_PID_DESC, required = false) String nameOrPid) {
        return delegateToRegistry("get_context", nameOrPid, Map.of());
    }

    @ToolGuardrails(input = McpArgumentGuardrail.class, output = McpArgumentGuardrail.class)
    @Tool(annotations = @Tool.Annotations(readOnlyHint = true, destructiveHint = false, openWorldHint = false),
          description = "List Camel routes with their state, uptime, messages processed, last error, and throughput statistics."
                        + " A route with mixedBodyKinds has steps reached with bodies of more than one kind, which need"
                        + " attention: camel_runtime_route_structure with varied=true shows them. The checksum of a route"
                        + " is the same in every run while the route is not changed: compare it with an earlier run to"
                        + " tell whether a route changed, and match routes with generated ids by it; revision counts the"
                        + " times a reload changed the route in this run.")
    public JsonObject camel_runtime_routes(
            @ToolArg(description = NAME_OR_PID_DESC, required = false) String nameOrPid) {
        return delegateToRegistry("get_routes", nameOrPid, Map.of());
    }

    @ToolGuardrails(input = McpArgumentGuardrail.class, output = McpArgumentGuardrail.class)
    @Tool(annotations = @Tool.Annotations(readOnlyHint = true, destructiveHint = false, openWorldHint = false),
          description = "Get health check status for the Camel application.")
    public JsonObject camel_runtime_health(
            @ToolArg(description = NAME_OR_PID_DESC, required = false) String nameOrPid) {
        return delegateToRegistry("get_health", nameOrPid, Map.of());
    }

    @ToolGuardrails(input = McpArgumentGuardrail.class, output = McpArgumentGuardrail.class)
    @Tool(annotations = @Tool.Annotations(readOnlyHint = true, destructiveHint = false, openWorldHint = false),
          description = "List all endpoints registered in the Camel context with their URIs and usage statistics.")
    public JsonObject camel_runtime_endpoints(
            @ToolArg(description = NAME_OR_PID_DESC, required = false) String nameOrPid,
            @ToolArg(description = "Only the endpoints with this text anywhere in uri or routeId"
                                   + " (any case); with a * it must match from the start, such as kafka*",
                     required = false) String filter,
            @ToolArg(description = "Maximum number of endpoints to return, the first ones (default, or 0 or less: all)",
                     required = false) Integer limit) {
        return delegateToRegistry("get_endpoints", nameOrPid, given("filter", filter, "limit", limit));
    }

    @ToolGuardrails(input = McpArgumentGuardrail.class, output = McpArgumentGuardrail.class)
    @Tool(annotations = @Tool.Annotations(readOnlyHint = true, destructiveHint = false, openWorldHint = false),
          description = "Show currently in-flight exchanges (messages being processed).")
    public JsonObject camel_runtime_inflight(
            @ToolArg(description = NAME_OR_PID_DESC, required = false) String nameOrPid) {
        return delegateToRegistry("get_inflight", nameOrPid, Map.of());
    }

    @ToolGuardrails(input = McpArgumentGuardrail.class, output = McpArgumentGuardrail.class)
    @Tool(annotations = @Tool.Annotations(readOnlyHint = true, destructiveHint = false, openWorldHint = false),
          description = "Show blocked exchanges that are stuck or waiting.")
    public JsonObject camel_runtime_blocked(
            @ToolArg(description = NAME_OR_PID_DESC, required = false) String nameOrPid) {
        return delegateToRegistry("get_blocked", nameOrPid, Map.of());
    }

    @ToolGuardrails(input = McpArgumentGuardrail.class, output = McpArgumentGuardrail.class)
    @Tool(annotations = @Tool.Annotations(readOnlyHint = true, destructiveHint = false, openWorldHint = false),
          description = "Show exchange variables in the Camel context.")
    public JsonObject camel_runtime_variables(
            @ToolArg(description = NAME_OR_PID_DESC, required = false) String nameOrPid) {
        return delegateToRegistry("get_variables", nameOrPid, Map.of());
    }

    @ToolGuardrails(input = McpArgumentGuardrail.class, output = McpArgumentGuardrail.class)
    @Tool(annotations = @Tool.Annotations(readOnlyHint = true, destructiveHint = false, openWorldHint = false),
          description = "Show consumer statistics (polling consumers, event-driven consumers).")
    public JsonObject camel_runtime_consumers(
            @ToolArg(description = NAME_OR_PID_DESC, required = false) String nameOrPid) {
        return delegateToRegistry("get_consumers", nameOrPid, Map.of());
    }

    @ToolGuardrails(input = McpArgumentGuardrail.class, output = McpArgumentGuardrail.class)
    @Tool(annotations = @Tool.Annotations(readOnlyHint = true, destructiveHint = false, openWorldHint = false),
          description = "Show configuration properties of the running Camel application.")
    public JsonObject camel_runtime_properties(
            @ToolArg(description = NAME_OR_PID_DESC, required = false) String nameOrPid,
            @ToolArg(description = "Only the properties with this text anywhere in key or value"
                                   + " (any case); with a * it must match from the start, such as camel.component.*",
                     required = false) String filter,
            @ToolArg(description = "Maximum number of properties to return, the first ones (default, or 0 or less: all)",
                     required = false) Integer limit) {
        return delegateToRegistry("get_properties", nameOrPid, given("filter", filter, "limit", limit));
    }

    @ToolGuardrails(input = McpArgumentGuardrail.class, output = McpArgumentGuardrail.class)
    @Tool(annotations = @Tool.Annotations(readOnlyHint = true, destructiveHint = false, openWorldHint = false),
          description = "Show services registered in the Camel service registry.")
    public JsonObject camel_runtime_services(
            @ToolArg(description = NAME_OR_PID_DESC, required = false) String nameOrPid,
            @ToolArg(description = "Only the services with this text anywhere in component or endpointUri or serviceUrl or routeId"
                                   + " (any case); with a * it must match from the start, such as kafka*",
                     required = false) String filter,
            @ToolArg(description = "Maximum number of services to return, the first ones (default, or 0 or less: all)",
                     required = false) Integer limit) {
        return delegateToRegistry("get_services", nameOrPid, given("filter", filter, "limit", limit));
    }

    @ToolGuardrails(input = McpArgumentGuardrail.class, output = McpArgumentGuardrail.class)
    @Tool(annotations = @Tool.Annotations(readOnlyHint = true, destructiveHint = false, openWorldHint = false),
          description = "Show JVM memory usage (heap/non-heap), garbage collection stats, and thread counts.")
    public JsonObject camel_runtime_memory(
            @ToolArg(description = NAME_OR_PID_DESC, required = false) String nameOrPid) {
        return delegateToRegistry("get_memory", nameOrPid, Map.of());
    }

    // ---- Interactive action tools ----

    @ToolGuardrails(input = McpArgumentGuardrail.class, output = McpArgumentGuardrail.class)
    @Tool(annotations = @Tool.Annotations(readOnlyHint = true, destructiveHint = false, openWorldHint = false),
          description = "Get the source code of routes in the running Camel application.")
    public JsonObject camel_runtime_route_source(
            @ToolArg(description = NAME_OR_PID_DESC, required = false) String nameOrPid,
            @ToolArg(description = "Filter source files by name (supports wildcards)", required = false) String filter,
            @ToolArg(description = "Maximum number of routes to return (default, or 0 or less: all)",
                     required = false) Integer limit,
            @ToolArg(description = "Maximum number of characters of source code in all (default, or 0 or less: 20000); what is cut"
                                   + " is said in the answer",
                     required = false) Integer maxChars) {
        return delegateToRegistry("get_route_source", nameOrPid, routeSourceArgs(filter, limit, maxChars));
    }

    static Map<String, String> routeSourceArgs(String filter, Integer limit, Integer maxChars) {
        Map<String, String> args = new HashMap<>();
        args.put("filter", filter != null ? filter : "*");
        putIfSet(args, "limit", limit);
        putIfSet(args, "maxChars", maxChars);
        return args;
    }

    @ToolGuardrails(input = McpArgumentGuardrail.class, output = McpArgumentGuardrail.class)
    @Tool(annotations = @Tool.Annotations(readOnlyHint = true, destructiveHint = false, openWorldHint = false),
          description = "Dump route definitions in XML, YAML, or Java DSL format.")
    public JsonObject camel_runtime_route_dump(
            @ToolArg(description = NAME_OR_PID_DESC, required = false) String nameOrPid,
            @ToolArg(description = "Route ID or pattern such as orders* to dump (default * for all routes)",
                     required = false) String routeId,
            @ToolArg(description = "Output format: xml, yaml, or java (default: yaml)", required = false) String format,
            @ToolArg(description = "Maximum number of routes to return (default, or 0 or less: all)",
                     required = false) Integer limit) {
        return delegateToRegistry("get_route_dump", nameOrPid, routeDumpArgs(routeId, format, limit));
    }

    static Map<String, String> routeDumpArgs(String routeId, String format, Integer limit) {
        Map<String, String> args = new HashMap<>();
        args.put("routeId", routeId != null ? routeId : "*");
        args.put("format", format != null ? format : "yaml");
        putIfSet(args, "limit", limit);
        return args;
    }

    @ToolGuardrails(input = McpArgumentGuardrail.class, output = McpArgumentGuardrail.class)
    @Tool(annotations = @Tool.Annotations(readOnlyHint = true, destructiveHint = false, openWorldHint = false),
          description = "Show the route structure as a tree of processors. With the message history on (camel run --dev),"
                        + " a processor has bodyTypes: the body types it has been reached with, across the messages, and"
                        + " bodyKinds: null, payload, data or collection. More than one kind needs attention: a step that"
                        + " writes fails for data, one that reads fields fails for a payload. bodyFormats: the format of"
                        + " the payload from its Content-Type (json, xml, csv, yaml, text, binary or the media type), to"
                        + " compare with the format the catalog says a step takes. kameletInput: the data type a"
                        + " Kamelet the step calls turns the body into, such as json for postgresql-sink, which writes a"
                        + " Map as JSON; takesBody false when its transformer does not take the body. The routes tool"
                        + " counts them"
                        + " per route (mixedBodyKinds). The checksum of each route says which version of the route the"
                        + " facts of its lines are of.")
    public JsonObject camel_runtime_route_structure(
            @ToolArg(description = NAME_OR_PID_DESC, required = false) String nameOrPid,
            @ToolArg(description = "Route ID or pattern such as orders* to inspect (default * for all routes)",
                     required = false) String routeId,
            @ToolArg(description = "Only the overall structure, without the options and expressions (default false)",
                     required = false) Boolean brief,
            @ToolArg(description = "Only the steps reached with more than one body type or format (default false)",
                     required = false) Boolean varied,
            @ToolArg(description = "Maximum number of routes to return, counted before the varied filter (default, or 0 or less: all)",
                     required = false) Integer limit) {
        Map<String, String> args = new HashMap<>();
        args.put("routeId", routeId != null ? routeId : "*");
        putIfSet(args, "limit", limit);
        if (Boolean.TRUE.equals(brief)) {
            args.put("brief", "true");
        }
        if (Boolean.TRUE.equals(varied)) {
            args.put("varied", "true");
        }
        return delegateToRegistry("get_route_structure", nameOrPid, args);
    }

    @ToolGuardrails(input = McpArgumentGuardrail.class, output = McpArgumentGuardrail.class)
    @Tool(annotations = @Tool.Annotations(readOnlyHint = true, destructiveHint = false, openWorldHint = false),
          description = """
                  Show configured options for all processors in a route. \
                  Returns each processor's type, id, and configured options (attributes, expressions). \
                  Use includeDocs=true to enrich the response with documentation from the Camel catalog \
                  for each EIP option and component endpoint option.""")
    public JsonObject camel_runtime_processor_detail(
            @ToolArg(description = NAME_OR_PID_DESC, required = false) String nameOrPid,
            @ToolArg(description = "Route ID to inspect (use * for all routes)", required = false) String routeId,
            @ToolArg(description = "If true, enrich each processor's options with documentation from the Camel catalog",
                     required = false) Boolean includeDocs) {
        Map<String, String> args = new HashMap<>();
        args.put("routeId", routeId != null ? routeId : "*");
        if (includeDocs != null && includeDocs) {
            args.put("includeDocs", "true");
        }
        return delegateToRegistry("get_processor_detail", nameOrPid, args);
    }

    // one tool for the four commands, and the hint is per tool: destructive because stop and suspend take the route's
    // consumer offline; camel_runtime_route_resume has the two commands that do not
    @ToolGuardrails(input = McpArgumentGuardrail.class, output = McpArgumentGuardrail.class)
    @Tool(annotations = @Tool.Annotations(readOnlyHint = false, destructiveHint = true, idempotentHint = true,
                                          openWorldHint = false),
          description = "Control a route: start, stop, suspend, or resume it.")
    public JsonObject camel_runtime_route_control(
            @ToolArg(description = NAME_OR_PID_DESC, required = false) String nameOrPid,
            @ToolArg(description = "Route ID to control") String routeId,
            @ToolArg(description = "Command: start, stop, suspend, or resume") String command) {
        requireRouteCommand(routeId, command, "start, stop, suspend, resume");
        // Map the MCP command to the corresponding ToolRegistry tool
        String toolName = switch (command.toLowerCase()) {
            case "start" -> "start_route";
            case "stop" -> "stop_route";
            case "suspend" -> "suspend_route";
            case "resume" -> "resume_route";
            default -> throw new ToolCallException(
                    "Unknown command: " + command + ". Use start, stop, suspend, or resume.", null);
        };
        return delegateToRegistry(toolName, nameOrPid, Map.of("routeId", routeId));
    }

    @ToolGuardrails(input = McpArgumentGuardrail.class, output = McpArgumentGuardrail.class)
    @Tool(annotations = @Tool.Annotations(readOnlyHint = false, destructiveHint = false, idempotentHint = true,
                                          openWorldHint = false),
          description = """
                  Bring a route back: start a stopped route, or resume a suspended one. \
                  camel_runtime_route_control also stops and suspends.""")
    public JsonObject camel_runtime_route_resume(
            @ToolArg(description = NAME_OR_PID_DESC, required = false) String nameOrPid,
            @ToolArg(description = "Route ID to start or resume") String routeId,
            @ToolArg(description = "Command: start (a stopped route) or resume (a suspended route)") String command) {
        requireRouteCommand(routeId, command, "start, resume");
        String toolName = switch (command.toLowerCase(Locale.ROOT)) {
            case "start" -> "start_route";
            case "resume" -> "resume_route";
            default -> throw new ToolCallException(
                    "Unknown command: " + command + ". Use start or resume; camel_runtime_route_control stops and"
                                                   + " suspends a route.",
                    null);
        };
        return delegateToRegistry(toolName, nameOrPid, Map.of("routeId", routeId));
    }

    private static void requireRouteCommand(String routeId, String command, String commands) {
        if (routeId == null || routeId.isBlank()) {
            throw new ToolCallException("routeId is required", null);
        }
        if (command == null || command.isBlank()) {
            throw new ToolCallException("command is required (" + commands + ")", null);
        }
    }

    // ---- Data, resilience, metrics and analysis (CAMEL-24867: the rest of the shared runtime registry) ----

    @ToolGuardrails(input = McpArgumentGuardrail.class, output = McpArgumentGuardrail.class)
    @Tool(annotations = @Tool.Annotations(readOnlyHint = false, destructiveHint = true, openWorldHint = false),
          description = """
                  Execute a SQL statement against a DataSource of the running Camel application. \
                  Returns columns, rows and metadata for a SELECT, or the update count for INSERT/UPDATE/DELETE. \
                  Use it to look at the data a route reads or writes, or to try a statement before putting it in a route.""")
    public JsonObject camel_runtime_sql(
            @ToolArg(description = NAME_OR_PID_DESC, required = false) String nameOrPid,
            @ToolArg(description = "The SQL statement to execute") String query,
            @ToolArg(description = "Name of the DataSource bean (auto-detected if only one exists)",
                     required = false) String datasource,
            @ToolArg(description = "Maximum number of rows to return (default 100)", required = false) Integer maxRows) {
        if (query == null || query.isBlank()) {
            throw new ToolCallException("query is required", null);
        }
        return delegateToRegistry("execute_sql", nameOrPid, sqlArgs(query, datasource, maxRows));
    }

    // not read-only: a SELECT can still reach a function that writes, through a view for example
    @ToolGuardrails(input = McpArgumentGuardrail.class, output = McpArgumentGuardrail.class)
    @Tool(annotations = @Tool.Annotations(readOnlyHint = false, destructiveHint = false, openWorldHint = false),
          description = """
                  Query a DataSource of the running Camel application with a single SELECT, SHOW or DESCRIBE statement. \
                  Returns columns, rows and metadata. Only common functions (such as COUNT, COALESCE and LOWER) can be \
                  called. Any other statement is refused, also WITH: camel_runtime_sql runs those.""")
    public JsonObject camel_runtime_sql_select(
            @ToolArg(description = NAME_OR_PID_DESC, required = false) String nameOrPid,
            @ToolArg(description = "The SELECT, SHOW or DESCRIBE statement to execute") String query,
            @ToolArg(description = "Name of the DataSource bean (auto-detected if only one exists)",
                     required = false) String datasource,
            @ToolArg(description = "Maximum number of rows to return (default 100)", required = false) Integer maxRows) {
        if (query == null || query.isBlank()) {
            throw new ToolCallException("query is required", null);
        }
        if (!isSingleSelect(query)) {
            throw new ToolCallException(
                    "Only a single SELECT, SHOW or DESCRIBE is run, without a ; inside it and without INTO or a word"
                                        + " that changes data or the session (such as UPDATE, DROP or SET), also in a comment"
                                        + " or a literal,"
                                        + " and only with calls to common functions (such as COUNT or LOWER) and no"
                                        + " comment next to them."
                                        + " Use camel_runtime_sql for this statement.",
                    null);
        }
        return delegateToRegistry("execute_sql", nameOrPid, sqlArgs(query, datasource, maxRows));
    }

    /**
     * Whether the text is one SELECT, SHOW or DESCRIBE. The SQL dialects disagree on what is a comment or a literal,
     * and SQL Server runs two statements without a ; between them, so the text is checked as it stands: a harmless
     * statement with such a word in a literal is refused rather than a harmful one accepted. A function can write too
     * (FILE_WRITE of H2, lo_export of PostgreSQL), so only known functions can be called. It is no proof that nothing
     * is written, as a view of the database can call any function.
     */
    static boolean isSingleSelect(String query) {
        return SINGLE_SELECT.matcher(query).matches() && !SQL_WRITE_WORD.matcher(query).find()
                && callsOnlyKnownFunctions(query);
    }

    /**
     * Whether each ( follows an operator or a known word. What stands there and is not known, such as a quoted name or
     * a name with a schema, is taken as the call of a function that may write.
     */
    private static boolean callsOnlyKnownFunctions(String query) {
        int parenthesis = query.indexOf('(');
        if (parenthesis >= 0 && SQL_COMMENT.matcher(query).find()) {
            // a comment can stand between the name of the function and the (
            return false;
        }
        for (; parenthesis >= 0; parenthesis = query.indexOf('(', parenthesis + 1)) {
            int end = skipWhitespaceBefore(query, parenthesis);
            if (end == 0 || SQL_OPERATORS.indexOf(query.charAt(end - 1)) >= 0) {
                continue;
            }
            int start = end;
            while (start > 0 && (SQL_WHITESPACE + SQL_OPERATORS).indexOf(query.charAt(start - 1)) < 0) {
                start--;
            }
            if (!SQL_WORDS_BEFORE_PARENTHESIS.contains(query.substring(start, end).toLowerCase(Locale.ROOT))) {
                return false;
            }
            int before = skipWhitespaceBefore(query, start);
            if (before > 0 && query.charAt(before - 1) == '.') {
                // a function of a schema that has the name of a known one
                return false;
            }
        }
        return true;
    }

    private static int skipWhitespaceBefore(String text, int index) {
        int end = index;
        while (end > 0 && SQL_WHITESPACE.indexOf(text.charAt(end - 1)) >= 0) {
            end--;
        }
        return end;
    }

    static Map<String, String> sqlArgs(String query, String datasource, Integer maxRows) {
        Map<String, String> args = new HashMap<>();
        args.put("query", query);
        putIfNotBlank(args, "datasource", datasource);
        putIfSet(args, "maxRows", maxRows);
        return args;
    }

    @ToolGuardrails(input = McpArgumentGuardrail.class, output = McpArgumentGuardrail.class)
    @Tool(annotations = @Tool.Annotations(readOnlyHint = true, destructiveHint = false, openWorldHint = false),
          description = """
                  Which runtime tool groups the Camel application needs, from what it has: sql (datasources, \
                  SQL endpoints), tracing (OpenTelemetry, message tracing, Micrometer), resilience (circuit \
                  breakers), http (the endpoints it serves) and chaos (camel-chaos). Returns the core tools, each \
                  group's tools with one line of guidance, and a fingerprint that changes only when the groups do. \
                  A client for a small model offers the core tools plus these.""")
    public JsonObject camel_runtime_tool_groups(
            @ToolArg(description = NAME_OR_PID_DESC, required = false) String nameOrPid) {
        return delegateToRegistry("get_tool_groups", nameOrPid, Map.of());
    }

    @ToolGuardrails(input = McpArgumentGuardrail.class, output = McpArgumentGuardrail.class)
    @Tool(annotations = @Tool.Annotations(readOnlyHint = true, destructiveHint = false, openWorldHint = false),
          description = """
                  List the HTTP endpoints the running Camel application serves (Rest DSL and platform-http): \
                  method, path, consumes/produces, route and OpenAPI operation, the server's base URL and the \
                  contract. includeSpec=true adds the OpenAPI contract itself.""")
    public JsonObject camel_runtime_http_endpoints(
            @ToolArg(description = NAME_OR_PID_DESC, required = false) String nameOrPid,
            @ToolArg(description = "Add the OpenAPI contract of a contract-first service (default false)",
                     required = false) Boolean includeSpec) {
        Map<String, String> args = new HashMap<>();
        if (includeSpec != null && includeSpec) {
            args.put("includeSpec", "true");
        }
        return delegateToRegistry("get_http_endpoints", nameOrPid, args);
    }

    @ToolGuardrails(input = McpArgumentGuardrail.class, output = McpArgumentGuardrail.class)
    @Tool(annotations = @Tool.Annotations(readOnlyHint = false, destructiveHint = false, openWorldHint = false),
          description = """
                  Send an HTTP request to the running Camel application's own server (localhost and its port) and \
                  return the status, headers and body (cut at 6000 characters). Pass the path, e.g. /api/orders/1; \
                  other hosts are refused. Use camel_runtime_http_endpoints for the paths it serves.""")
    public JsonObject camel_runtime_http_request(
            @ToolArg(description = NAME_OR_PID_DESC, required = false) String nameOrPid,
            @ToolArg(description = "GET (default), POST, PUT, PATCH, DELETE, HEAD or OPTIONS",
                     required = false) String method,
            @ToolArg(description = "The path with query, e.g. /api/orders?status=open") String path,
            @ToolArg(description = HeaderText.DESC,
                     required = false) String headers,
            @ToolArg(description = "The request body", required = false) String body,
            @ToolArg(description = "How long to wait for the answer in seconds (default 30, at most 120)",
                     required = false) Integer timeoutSeconds) {
        if (path == null || path.isBlank()) {
            throw new ToolCallException("path is required, e.g. /api/orders/1", null);
        }
        Map<String, String> args = new HashMap<>();
        args.put("path", path);
        putIfNotBlank(args, "method", method);
        putIfNotBlank(args, "headers", headers);
        if (body != null) {
            args.put("body", body);
        }
        if (timeoutSeconds != null) {
            args.put("timeoutSeconds", timeoutSeconds.toString());
        }
        return delegateToRegistry("http_request", nameOrPid, args);
    }

    @ToolGuardrails(input = McpArgumentGuardrail.class, output = McpArgumentGuardrail.class)
    @Tool(annotations = @Tool.Annotations(readOnlyHint = true, destructiveHint = false, openWorldHint = false),
          description = """
                  Get the datasources of the running Camel application with their connection pool status: \
                  active, idle and total connections, max pool size and waiting threads (HikariCP and Agroal).""")
    public JsonObject camel_runtime_datasources(
            @ToolArg(description = NAME_OR_PID_DESC, required = false) String nameOrPid) {
        return delegateToRegistry("get_datasources", nameOrPid, Map.of());
    }

    @ToolGuardrails(input = McpArgumentGuardrail.class, output = McpArgumentGuardrail.class)
    @Tool(annotations = @Tool.Annotations(readOnlyHint = true, destructiveHint = false, openWorldHint = false),
          description = """
                  Get the traced SQL executions of the camel-sql and camel-jdbc components: per statement timing, \
                  row counts, category (SELECT/INSERT/UPDATE/DELETE), route ID and failure status, with summary statistics.""")
    public JsonObject camel_runtime_sql_trace(
            @ToolArg(description = NAME_OR_PID_DESC, required = false) String nameOrPid) {
        return delegateToRegistry("get_sql_trace", nameOrPid, Map.of());
    }

    @ToolGuardrails(input = McpArgumentGuardrail.class, output = McpArgumentGuardrail.class)
    @Tool(annotations = @Tool.Annotations(readOnlyHint = true, destructiveHint = false, openWorldHint = false),
          description = """
                  Get the circuit breakers of the running Camel application: state (CLOSED/OPEN/HALF_OPEN), \
                  call counts, failure rates and not-permitted calls (Resilience4j and MicroProfile Fault Tolerance).""")
    public JsonObject camel_runtime_circuit_breakers(
            @ToolArg(description = NAME_OR_PID_DESC, required = false) String nameOrPid) {
        return delegateToRegistry("get_circuit_breakers", nameOrPid, Map.of());
    }

    @ToolGuardrails(input = McpArgumentGuardrail.class, output = McpArgumentGuardrail.class)
    @Tool(annotations = @Tool.Annotations(readOnlyHint = true, destructiveHint = false, openWorldHint = false),
          description = """
                  Get the Micrometer metrics of the running Camel application: counters, gauges, timers and \
                  distributions. Requires micrometer (run with --observe or add camel-micrometer).""")
    public JsonObject camel_runtime_metrics(
            @ToolArg(description = NAME_OR_PID_DESC, required = false) String nameOrPid) {
        return delegateToRegistry("get_metrics", nameOrPid, Map.of());
    }

    @ToolGuardrails(input = McpArgumentGuardrail.class, output = McpArgumentGuardrail.class)
    @Tool(annotations = @Tool.Annotations(readOnlyHint = true, destructiveHint = false, openWorldHint = false),
          description = """
                  Get the OpenTelemetry spans of the running Camel application: trace IDs, span names, durations, \
                  route IDs and status. Requires tracing (run with --observe).""")
    public JsonObject camel_runtime_spans(
            @ToolArg(description = NAME_OR_PID_DESC, required = false) String nameOrPid,
            @ToolArg(description = "Maximum number of spans to return (default 100)", required = false) Integer limit) {
        return delegateToRegistry("get_spans", nameOrPid, spansArgs(limit));
    }

    static Map<String, String> spansArgs(Integer limit) {
        Map<String, String> args = new HashMap<>();
        putIfSet(args, "limit", limit);
        return args;
    }

    @ToolGuardrails(input = McpArgumentGuardrail.class, output = McpArgumentGuardrail.class)
    @Tool(annotations = @Tool.Annotations(readOnlyHint = true, destructiveHint = false, openWorldHint = false),
          description = """
                  Get the startup recorder steps of the running Camel application: each step with duration, level \
                  and type, for diagnosing a slow startup. Requires camel.main.startup-recorder=backlog.""")
    public JsonObject camel_runtime_startup_steps(
            @ToolArg(description = NAME_OR_PID_DESC, required = false) String nameOrPid) {
        return delegateToRegistry("get_startup_steps", nameOrPid, Map.of());
    }

    private static void putIfNotBlank(Map<String, String> args, String key, String value) {
        if (value != null && !value.isBlank()) {
            args.put(key, value);
        }
    }

    @ToolGuardrails(input = McpArgumentGuardrail.class, output = McpArgumentGuardrail.class)
    @Tool(annotations = @Tool.Annotations(readOnlyHint = false, destructiveHint = true, openWorldHint = false),
          description = """
                  Send a test message to a Camel endpoint in the running application. With repeat, or a body of \
                  file:<folder> (one message per file, in name order; 001.properties has the headers of 001.json), it \
                  sends several messages with interval millis between them, and answers with a summary: sent, failed \
                  and the errors. A broker consumer stubbed with camel run --stub=remote is fed this way.""")
    public JsonObject camel_runtime_send(
            @ToolArg(description = NAME_OR_PID_DESC, required = false) String nameOrPid,
            @ToolArg(description = "Endpoint URI to send to (e.g., direct:myRoute, seda:queue)") String endpoint,
            @ToolArg(description = "Message body to send (file:<path> for a file, file:<folder> for its files)",
                     required = false) String body,
            @ToolArg(description = HeaderText.DESC,
                     required = false) String headers,
            @ToolArg(description = "How many messages to send in all (at most 10000), going round the files of a folder",
                     required = false) Integer repeat,
            @ToolArg(description = "The pause between two messages in millis, or a range such as 100..500 to draw"
                                   + " each pause at random (at most 60000)",
                     required = false) String interval) {
        if (endpoint == null || endpoint.isBlank()) {
            throw new ToolCallException("endpoint is required", null);
        }
        Map<String, String> args = new HashMap<>();
        args.put("endpoint", endpoint);
        if (body != null) {
            args.put("body", body);
        }
        if (headers != null) {
            args.put("headers", headers);
        }
        if (repeat != null) {
            args.put("repeat", String.valueOf(repeat));
        }
        if (interval != null) {
            args.put("interval", interval);
        }
        return delegateToRegistry("send_message", nameOrPid, args);
    }

    @ToolGuardrails(input = McpArgumentGuardrail.class, output = McpArgumentGuardrail.class)
    @Tool(annotations = @Tool.Annotations(readOnlyHint = false, destructiveHint = false, idempotentHint = true,
                                          openWorldHint = false),
          description = """
                  Enable, disable, or dump message tracing for the running Camel application. \
                  camel_runtime_trace_dump returns the traced messages too, and is offered to read-only clients.""")
    public JsonObject camel_runtime_trace(
            @ToolArg(description = NAME_OR_PID_DESC, required = false) String nameOrPid,
            @ToolArg(description = "Action: enable, disable, or dump") String action,
            @ToolArg(description = "For dump: maximum number of traced steps to return, the latest ones (default, or 0 or less: all that are kept)",
                     required = false) Integer limit,
            @ToolArg(description = "For dump: maximum number of characters of each message body, to shorten what was traced (default, or 0 or less: as traced)",
                     required = false) Integer bodyMaxChars) {
        if (action == null || action.isBlank()) {
            throw new ToolCallException("action is required (enable, disable, dump)", null);
        }
        return delegateToRegistry("trace_control", nameOrPid,
                given("action", action, "limit", limit, "bodyMaxChars", bodyMaxChars));
    }

    @ToolGuardrails(input = McpArgumentGuardrail.class, output = McpArgumentGuardrail.class)
    @Tool(annotations = @Tool.Annotations(readOnlyHint = true, destructiveHint = false, openWorldHint = false),
          description = """
                  Dump the messages traced in the running Camel application (tracing must be enabled, \
                  see camel_runtime_trace). Same answer as camel_runtime_trace with action dump.""")
    public JsonObject camel_runtime_trace_dump(
            @ToolArg(description = NAME_OR_PID_DESC, required = false) String nameOrPid,
            @ToolArg(description = "Maximum number of traced steps to return, the latest ones (default, or 0 or less: all that are kept)",
                     required = false) Integer limit,
            @ToolArg(description = "Maximum number of characters of each message body, to shorten what was traced (default, or 0 or less: as traced)",
                     required = false) Integer bodyMaxChars) {
        return delegateToRegistry("trace_control", nameOrPid,
                given("action", "dump", "limit", limit, "bodyMaxChars", bodyMaxChars));
    }

    @ToolGuardrails(input = McpArgumentGuardrail.class, output = McpArgumentGuardrail.class)
    @Tool(annotations = @Tool.Annotations(readOnlyHint = false, destructiveHint = false, openWorldHint = false),
          description = """
                  Record the messages of a route of the running Camel application to a new folder (as camel trace --save \
                  --with-reply), with what the route answered, and what it sent to external systems and got back. Replay \
                  them after a change with camel_runtime_replay. It takes the messages traced so far, oldest first: turn \
                  tracing on (camel_runtime_trace) and send the messages first. Or give seconds to record the messages \
                  that come in from outside in that time. The files have real data: do not commit them.""")
    public JsonObject camel_runtime_record(
            @ToolArg(description = NAME_OR_PID_DESC, required = false) String nameOrPid,
            @ToolArg(description = "The id of the route") String routeId,
            @ToolArg(description = "The folder to write to, relative to the directory, without messages (default: a new"
                                   + " one, such as recordings/orders)",
                     required = false) String folder,
            @ToolArg(description = RECORDING_DIRECTORY_DESC, required = false) String directory,
            @ToolArg(description = "The most messages to record (default 20, at most 999)", required = false) Integer count,
            @ToolArg(description = "How long to wait for messages (default 0, at most 120). Tracing is turned on for that"
                                   + " time",
                     required = false) Integer seconds,
            @ToolArg(description = "Hide the values of sensitive headers, such as Authorization (default true). Give false"
                                   + " only when the user agrees: the files then have the secrets",
                     required = false) Boolean mask) {
        return delegateToRegistry("record_messages", nameOrPid,
                given("routeId", routeId, "folder", folder, "directory", directory, "count", count, "seconds", seconds,
                        "mask", mask));
    }

    @ToolGuardrails(input = McpArgumentGuardrail.class, output = McpArgumentGuardrail.class)
    @Tool(annotations = @Tool.Annotations(readOnlyHint = false, destructiveHint = true, openWorldHint = false),
          description = """
                  Send recorded messages to a route of the running Camel application again, one after the other, and \
                  compare what the route answers and sends to external systems with the recording (as camel cmd replay): \
                  how many are the same or different, and the differences. Use it after a change of the route. The \
                  external systems must be stubbed (camel_run with stub), and then answer what was recorded; else it \
                  refuses and says what to stub.""")
    public JsonObject camel_runtime_replay(
            @ToolArg(description = NAME_OR_PID_DESC, required = false) String nameOrPid,
            @ToolArg(description = "The route to send to: its id, or the endpoint it starts from") String routeId,
            @ToolArg(description = "The folder with the recording, relative to the directory") String folder,
            @ToolArg(description = RECORDING_DIRECTORY_DESC, required = false) String directory,
            @ToolArg(description = "Which messages, such as 003, or 001,021-040 (default all). One message gives its"
                                   + " differences in full",
                     required = false) String messages,
            @ToolArg(description = "What is different each time, comma-separated: the path of a value in JSON such as"
                                   + " /createdAt or /items/*/id, a header such as header:orderTime, or calls to compare"
                                   + " the answers only",
                     required = false) String ignore,
            @ToolArg(description = "How long a stub waits before it answers: recorded (default, as long as the real system"
                                   + " took), none for a faster replay, or a factor such as 0.5",
                     required = false) String delay,
            @ToolArg(description = "How long to wait for the answer to a message, in millis (default 20000)",
                     required = false) Integer timeout) {
        return delegateToRegistry("replay_messages", nameOrPid,
                given("routeId", routeId, "folder", folder, "directory", directory, "messages", messages,
                        "ignore", ignore, "delay", delay, "timeout", timeout));
    }

    /** The arguments the call gave, by name, as the shared tools take them. */
    static Map<String, String> given(Object... namesAndValues) {
        Map<String, String> args = new HashMap<>();
        for (int i = 0; i + 1 < namesAndValues.length; i += 2) {
            Object value = namesAndValues[i + 1];
            if (value != null && !value.toString().isBlank()) {
                args.put(namesAndValues[i].toString(), value.toString());
            }
        }
        return args;
    }

    @ToolGuardrails(input = McpArgumentGuardrail.class, output = McpArgumentGuardrail.class)
    @Tool(annotations = @Tool.Annotations(readOnlyHint = true, destructiveHint = false, openWorldHint = false),
          description = """
                  What happened per second in the last minutes (up to 5) of the running application: per route the \
                  exchanges completed, recovered by a redelivery, handled by the error handler and failed, the mean, \
                  p95 and max time, the exchanges in flight and the redelivery attempts; the errors per second by \
                  route and exception (chaosRule names the camel-chaos rule that made one); with camel-chaos the faults \
                  per second of each chaos rule (chaos) and the seconds a rule had a route down (down of the route); \
                  the seconds a circuit breaker was open (2) or half open (1) (circuitBreakers); \
                  and per second the failed, handled and recovered exchanges (a recovered one with the failure it was \
                  redelivered for) and the 3 slowest with the remote calls they made. Each series is oldest first and ends at \
                  the epoch second end. Use it to tell when something went wrong and what it did to which route; \
                  camel_runtime_chaos_report has the chaos rules.""")
    public JsonObject camel_runtime_timeline(
            @ToolArg(description = NAME_OR_PID_DESC, required = false) String nameOrPid,
            @ToolArg(description = "The number of seconds (default 60, at most what the application records)",
                     required = false) Integer seconds,
            @ToolArg(description = "Route ID or pattern such as orders* (default all routes)",
                     required = false) String routeId,
            @ToolArg(description = "Include the failed, handled, recovered and slowest exchanges (default true)",
                     required = false) Boolean exchanges) {
        Map<String, String> args = new HashMap<>();
        if (seconds != null) {
            args.put("seconds", seconds.toString());
        }
        if (routeId != null && !routeId.isBlank()) {
            args.put("routeId", routeId);
        }
        if (exchanges != null) {
            args.put("exchanges", exchanges.toString());
        }
        return delegateToRegistry("get_timeline", nameOrPid, args);
    }

    @ToolGuardrails(input = McpArgumentGuardrail.class, output = McpArgumentGuardrail.class)
    @Tool(annotations = @Tool.Annotations(readOnlyHint = true, destructiveHint = false, openWorldHint = false),
          description = "Show top processor statistics: which processors are slowest and most active.")
    public JsonObject camel_runtime_top(
            @ToolArg(description = NAME_OR_PID_DESC, required = false) String nameOrPid) {
        return delegateToRegistry("get_top_processors", nameOrPid, Map.of());
    }

    @ToolGuardrails(input = McpArgumentGuardrail.class, output = McpArgumentGuardrail.class)
    @Tool(annotations = @Tool.Annotations(readOnlyHint = true, destructiveHint = false, openWorldHint = false),
          description = """
                  Get the inter-route topology showing how routes connect to each other \
                  and to external endpoints. Returns nodes and edges describing the route graph.""")
    public JsonObject camel_runtime_route_topology(
            @ToolArg(description = NAME_OR_PID_DESC, required = false) String nameOrPid,
            @ToolArg(description = "Include live metrics (message counts, throughput) on nodes and edges",
                     required = false) Boolean metric,
            @ToolArg(description = "Include external systems (databases, messaging brokers, etc.) as nodes",
                     required = false) Boolean external) {
        Map<String, String> args = new HashMap<>();
        args.put("metric", metric == null || metric ? "true" : "false");
        args.put("external", external == null || external ? "true" : "false");
        return delegateToRegistry("get_route_topology", nameOrPid, args);
    }

    @ToolGuardrails(input = McpArgumentGuardrail.class, output = McpArgumentGuardrail.class)
    @Tool(annotations = @Tool.Annotations(readOnlyHint = true, destructiveHint = false, openWorldHint = false),
          description = "Get a JVM thread dump showing thread names, states, and stack traces.")
    public JsonObject camel_runtime_thread_dump(
            @ToolArg(description = NAME_OR_PID_DESC, required = false) String nameOrPid,
            @ToolArg(description = "Only the threads with this text anywhere in the name (any case);"
                                   + " with a * it must match from the start, such as Camel*",
                     required = false) String filter,
            @ToolArg(description = "Maximum number of threads to return, the first ones (default, or 0 or less: all)",
                     required = false) Integer limit,
            @ToolArg(description = "Include the stack traces (default: true)", required = false) Boolean stackTrace) {
        return delegateToRegistry("get_thread_dump", nameOrPid,
                given("filter", filter, "limit", limit, "stackTrace", stackTrace));
    }

    @ToolGuardrails(input = McpArgumentGuardrail.class, output = McpArgumentGuardrail.class)
    @Tool(annotations = @Tool.Annotations(readOnlyHint = true, destructiveHint = false, openWorldHint = false),
          description = """
                  Get a class-level heap histogram showing instance counts and byte usage per class. \
                  Useful for diagnosing memory leaks and understanding which classes dominate heap usage.""")
    public JsonObject camel_runtime_heap_histogram(
            @ToolArg(description = NAME_OR_PID_DESC, required = false) String nameOrPid) {
        return delegateToRegistry("get_heap_histogram", nameOrPid, Map.of());
    }

    @ToolGuardrails(input = McpArgumentGuardrail.class, output = McpArgumentGuardrail.class)
    @Tool(annotations = @Tool.Annotations(readOnlyHint = false, destructiveHint = false, openWorldHint = false),
          description = """
                  Write a heap dump of a running Camel integration, or diagnose a memory leak in it with Java Flight \
                  Recorder (JFR). For the instance counts and bytes per class, use camel_runtime_heap_histogram. \
                  view 'dump' writes a heap dump (.hprof) file to the process working directory, for deep analysis with \
                  tools like Eclipse MAT, VisualVM, or jhat. \
                  view 'leak' samples objects that survive multiple GC cycles and captures their reference chains back \
                  to GC roots. This is lightweight and safe for production, but shows sampled sizes not total heap: \
                  use values to compare classes relative to each other and spot trends, not as absolute numbers. \
                  It needs a command: 'start' to begin a recording (it stops by itself after the duration), 'status' to \
                  check it, 'query' (or 'stop' to end it early) to get the results, and 'compare' to compare the last two \
                  recordings: growth ratios and trends (growing, stable, shrinking, new, gone). \
                  For a trend, start a recording of X seconds, then one of 2X seconds, then compare. \
                  mode 'dual' with 'start' does all of this in one call, which blocks for about three times the \
                  duration (90 s with the default 30): use it only when the client waits that long. \
                  Entries with lowConfidence=true have unreliable growth percentages due to low sample counts or \
                  sample counts that diverge significantly between runs: recommend a longer recording duration.""")
    public JsonObject camel_runtime_heap(
            @ToolArg(description = NAME_OR_PID_DESC, required = false) String nameOrPid,
            @ToolArg(description = "What to do: dump or leak") String view,
            @ToolArg(description = "For dump: file name for the heap dump, without a directory and without the .hprof "
                                   + "extension. Defaults to heap-dump-<timestamp>",
                     required = false) String file,
            @ToolArg(description = "For dump: whether to dump only live objects (default true). Live dumps trigger a GC first",
                     required = false) Boolean live,
            @ToolArg(description = "For leak, required: start, stop, status, query, or compare",
                     required = false) String command,
            @ToolArg(description = "For leak: recording duration in seconds, for start (default 60, use 0 to stop it "
                                   + "manually; in dual mode default 30, the second recording takes twice as long)",
                     required = false) Integer duration,
            @ToolArg(description = "For leak: recording mode: single (default, start returns at once) or dual "
                                   + "(two recordings at Xs and 2Xs with trend comparison, the call blocks until done)",
                     required = false) String mode,
            @ToolArg(description = "For leak: include allocation stack traces in results (default false, set true for detailed analysis)",
                     required = false) Boolean stacktrace,
            @ToolArg(description = "For leak: minimum total size in bytes to include a sample (e.g. 1024 for 1KB). Filters out small allocations to reduce noise. Default 1024 (1KB) in dual mode",
                     required = false) Long minSize) {
        String selected = view != null ? view.trim().toLowerCase(Locale.ROOT) : "";
        switch (selected) {
            case "dump" -> {
                refuseArgsOfOtherView("dump", "leak", "command", command, "duration", duration, "mode", mode,
                        "stacktrace", stacktrace, "minSize", minSize);
                return delegateToRegistry("write_heap_dump", nameOrPid, heapDumpArgs(file, live));
            }
            case "leak" -> {
                refuseArgsOfOtherView("leak", "dump", "file", file, "live", live);
                return memoryLeak(nameOrPid, command, duration, mode, stacktrace, minSize);
            }
            default -> throw new ToolCallException(
                    "view is required: dump or leak (camel_runtime_heap_histogram has the histogram)", null);
        }
    }

    /** Refuses an argument that only the other view reads, as leaving it out silently would mislead the caller. */
    private static void refuseArgsOfOtherView(String view, String otherView, Object... namesAndValues) {
        for (int i = 0; i < namesAndValues.length; i += 2) {
            Object value = namesAndValues[i + 1];
            if (value != null && !(value instanceof String text && text.isBlank())) {
                throw new ToolCallException(
                        namesAndValues[i] + " is an argument of view=" + otherView + ", not of view=" + view, null);
            }
        }
    }

    static Map<String, String> heapDumpArgs(String file, Boolean live) {
        Map<String, String> args = new HashMap<>();
        putIfNotBlank(args, "name", file);
        putIfSet(args, "live", live);
        return args;
    }

    private JsonObject memoryLeak(
            String nameOrPid, String command, Integer duration, String mode, Boolean stacktrace, Long minSize) {
        String cmd = command != null ? command.trim().toLowerCase(Locale.ROOT) : "";
        if (!MEMORY_LEAK_COMMANDS.contains(cmd)) {
            throw new ToolCallException("command is required for view=leak: start, stop, status, query, or compare", null);
        }
        boolean dual = mode != null && "dual".equalsIgnoreCase(mode.trim());
        if (!dual && mode != null && !mode.isBlank() && !"single".equalsIgnoreCase(mode.trim())) {
            throw new ToolCallException("mode must be single or dual, got: " + mode, null);
        }
        Integer seconds = parseDuration(duration);
        RuntimeService.ProcessInfo p = runtimeService.findSingleProcess(nameOrPid);

        if ("start".equals(cmd) && dual) {
            return doDualJfrRecording(p.pid(), seconds == null || seconds <= 0 ? DUAL_DEFAULT_DURATION : seconds,
                    stacktrace, minSize);
        }

        return runtimeService.executeAction(p.pid(), "jfr-memory-leak", root -> {
            root.put("command", cmd);
            if ("start".equals(cmd)) {
                root.put("duration", String.valueOf(seconds != null ? seconds : SINGLE_DEFAULT_DURATION));
            }
            putJfrOptions(root, stacktrace, minSize);
        });
    }

    static Integer parseDuration(Integer duration) {
        if (duration != null && duration < 0) {
            throw new ToolCallException(
                    "duration must be a whole number of seconds (0 or more), got: " + duration,
                    null);
        }
        return duration;
    }

    private JsonObject doDualJfrRecording(long pid, int dur1, Boolean stacktrace, Long minSize) {
        int dur2 = dur1 * 2;

        // run 1
        JsonObject r1 = runtimeService.executeAction(pid, "jfr-memory-leak", root -> {
            root.put("command", "start");
            root.put("duration", String.valueOf(dur1));
            putJfrOptions(root, stacktrace, minSize);
        });
        if (r1 == null || !"recording".equals(r1.getString("status"))) {
            throw new ToolCallException("Failed to start recording 1", null);
        }

        waitForJfrRecordingComplete(pid, dur1);

        JsonObject s1 = runtimeService.executeAction(pid, "jfr-memory-leak", root -> {
            root.put("command", "stop");
            putJfrOptions(root, stacktrace, minSize);
        });
        if (s1 == null || !"completed".equals(s1.getString("status"))) {
            throw new ToolCallException("Recording 1 did not complete", null);
        }

        // run 2
        JsonObject r2 = runtimeService.executeAction(pid, "jfr-memory-leak", root -> {
            root.put("command", "start");
            root.put("duration", String.valueOf(dur2));
            putJfrOptions(root, stacktrace, minSize);
        });
        if (r2 == null || !"recording".equals(r2.getString("status"))) {
            throw new ToolCallException("Failed to start recording 2", null);
        }

        waitForJfrRecordingComplete(pid, dur2);

        JsonObject s2 = runtimeService.executeAction(pid, "jfr-memory-leak", root -> {
            root.put("command", "stop");
            putJfrOptions(root, stacktrace, minSize);
        });
        if (s2 == null || !"completed".equals(s2.getString("status"))) {
            throw new ToolCallException("Recording 2 did not complete", null);
        }

        // compare
        return runtimeService.executeAction(pid, "jfr-memory-leak", root -> {
            root.put("command", "compare");
            putJfrOptions(root, stacktrace, minSize);
        });
    }

    /**
     * Waits until the recording stopped by itself: sleeps for the time the console says is left, then checks again (a
     * recording ends a little after its duration, as it is parsed).
     */
    private void waitForJfrRecordingComplete(long pid, int dur) {
        long deadline = System.currentTimeMillis() + (dur + 30) * 1000L;
        while (System.currentTimeMillis() < deadline) {
            JsonObject status = runtimeService.executeAction(pid, "jfr-memory-leak", root -> {
                root.put("command", "status");
            });
            if (status == null || !"recording".equals(status.getString("status"))) {
                return;
            }
            long remaining = status.getLongOrDefault("remainingMs", 1000L);
            long wait = Math.min(Math.max(remaining, 500L), Math.max(1L, deadline - System.currentTimeMillis()));
            try {
                TimeUnit.MILLISECONDS.sleep(wait);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                throw new ToolCallException("Interrupted while waiting for recording", null);
            }
        }
    }

    @ToolGuardrails(input = McpArgumentGuardrail.class, output = McpArgumentGuardrail.class)
    @Tool(annotations = @Tool.Annotations(readOnlyHint = true, destructiveHint = false, openWorldHint = false),
          description = """
                  Get the message history trace of the last completed exchange, with its route path, processors \
                  visited, headers, body, and timing. Recorded when message history is on and the tracer is \
                  enabled or on standby: the default of camel run (dev profile); otherwise set \
                  camel.main.message-history=true and camel.trace.standby=true. With summary=true only the steps, \
                  each with route, node, elapsed, and the body's type and size.""")
    public JsonObject camel_runtime_history(
            @ToolArg(description = NAME_OR_PID_DESC, required = false) String nameOrPid,
            @ToolArg(description = "Only the steps with route, node, elapsed, body type and size (default false)",
                     required = false) Boolean summary) {
        return delegateToRegistry("get_history", nameOrPid, historyArgs(summary));
    }

    static Map<String, String> historyArgs(Boolean summary) {
        Map<String, String> args = new HashMap<>();
        if (Boolean.TRUE.equals(summary)) {
            args.put("summary", "true");
        }
        return args;
    }

    @ToolGuardrails(input = McpArgumentGuardrail.class, output = McpArgumentGuardrail.class)
    @Tool(annotations = @Tool.Annotations(readOnlyHint = true, destructiveHint = false, openWorldHint = false),
          description = "Browse messages in a Camel endpoint (e.g., browse messages queued in a SEDA endpoint).")
    public JsonObject camel_runtime_browse(
            @ToolArg(description = NAME_OR_PID_DESC, required = false) String nameOrPid,
            @ToolArg(description = "Endpoint URI to browse") String endpoint,
            @ToolArg(description = "Maximum number of messages to return (default: 50)", required = false) Integer limit,
            @ToolArg(description = "Maximum number of characters of each message body (default, or 0 or less: 32768)",
                     required = false) Integer bodyMaxChars) {
        if (endpoint == null || endpoint.isBlank()) {
            throw new ToolCallException("endpoint is required", null);
        }
        return delegateToRegistry("browse_endpoint", nameOrPid, browseArgs(endpoint, limit, bodyMaxChars));
    }

    static Map<String, String> browseArgs(String endpoint, Integer limit, Integer bodyMaxChars) {
        Map<String, String> args = new HashMap<>();
        args.put("endpoint", endpoint);
        putIfSet(args, "limit", limit);
        putIfSet(args, "bodyMaxChars", bodyMaxChars);
        return args;
    }

    // ---- camel-chaos (the chaos tool group): the rules and the report, and the chaos action of the CLI connector ----
    // add, change and load are destructive (a rule makes messages fail, wait or get lost) and the clients ask first
    // (ToolConfirms.chaos and chaosLoad); suggest only reads the routes; remove and clear change the integration only back towards normal, and the report keeps
    // the removed rules, so they are not destructive, as trace start and stop are not

    @ToolGuardrails(input = McpArgumentGuardrail.class, output = McpArgumentGuardrail.class)
    @Tool(annotations = @Tool.Annotations(readOnlyHint = true, destructiveHint = false, openWorldHint = false),
          description = """
                  List the chaos rules of the Camel application (camel-chaos, development only): id, version, the \
                  rule and the rule in plain words (description), state (active, waiting for its start, or ended), \
                  where it can fire in the application now (hooks), matches, faults fired, time left, the \
                  expectation, and the live state: observed rate next to the rate of the rule, when it last fired, \
                  faults per second over the last minute, and the effect of its faults (exchanges completed, \
                  recovered by redelivery, handled by the error handler, failed, in flight); or why chaos is off. The rules come from the status of the application, written every second.""")
    public JsonObject camel_runtime_chaos_list(
            @ToolArg(description = CHAOS_NAME_OR_PID_DESC, required = false) String nameOrPid) {
        return delegateChaos("chaos_list", nameOrPid, Map.of());
    }

    @ToolGuardrails(input = McpArgumentGuardrail.class, output = McpArgumentGuardrail.class)
    @Tool(annotations = @Tool.Annotations(readOnlyHint = true, destructiveHint = false, openWorldHint = false),
          description = """
                  Get the chaos report of the Camel application: the verdict (PASS or FAIL) and whether it is final, \
                  the seed, every version of every rule with what it fired and its live state, the expectations (a \
                  pending one is not decided yet), the counts per route and the last 20 faults (rule, fault, route, \
                  endpoint or step, exchange id); or why chaos is off.""")
    public JsonObject camel_runtime_chaos_report(
            @ToolArg(description = CHAOS_NAME_OR_PID_DESC, required = false) String nameOrPid) {
        return delegateChaos("chaos_report", nameOrPid, Map.of());
    }

    @ToolGuardrails(input = McpArgumentGuardrail.class, output = McpArgumentGuardrail.class)
    @Tool(annotations = @Tool.Annotations(readOnlyHint = true, destructiveHint = false, openWorldHint = false),
          description = """
                  Check chaos rules without adding them (as camel cmd chaos-add --dry-run): each rule in plain words, \
                  where it can fire, warnings, and what it would hit now (hits: the sends, polls, routes or steps, \
                  each with its route). A rule that is not valid is refused with the reason; nothing changes.""")
    public JsonObject camel_runtime_chaos_check(
            @ToolArg(description = CHAOS_NAME_OR_PID_DESC, required = false) String nameOrPid,
            @ToolArg(description = "The rule in its one-line text form, as an entry of camel.chaos.rules; several"
                                   + " rules separated by ;") String rule) {
        requireArg("rule", rule);
        return delegateChaos("chaos_check", nameOrPid, Map.of("rule", rule));
    }

    @ToolGuardrails(input = McpArgumentGuardrail.class, output = McpArgumentGuardrail.class)
    @Tool(annotations = @Tool.Annotations(readOnlyHint = true, destructiveHint = false, openWorldHint = false),
          description = """
                  What to try (as camel cmd chaos-suggest): chaos rules suggested per route of the Camel application \
                  from what the routes do, the most worth trying first, such as an HTTP call without a circuit \
                  breaker, a dead letter channel or a hand-off to another route over seda. Each has the route, the \
                  kind of fault, the rule, why to try it, tried=true when a rule of that kind has already faulted \
                  the route, and feed: how to send messages into the route (kind self, http, file or send, a hint \
                  such as the command, and real=true when that goes to the real system rather than a stub). Two \
                  faults at once (kind combined, after the single ones) have rules: all the rules to add together \
                  (camel_runtime_chaos_add with them separated by ;). \
                  Nothing is added: check a rule with camel_runtime_chaos_check and add it with \
                  camel_runtime_chaos_add.""")
    public JsonObject camel_runtime_chaos_suggest(
            @ToolArg(description = CHAOS_NAME_OR_PID_DESC, required = false) String nameOrPid) {
        return delegateChaos("chaos_suggest", nameOrPid, Map.of());
    }

    @ToolGuardrails(input = McpArgumentGuardrail.class, output = McpArgumentGuardrail.class)
    @Tool(annotations = @Tool.Annotations(readOnlyHint = false, destructiveHint = true, openWorldHint = false),
          description = """
                  Load a chaos scenario into the Camel application (as camel cmd chaos-load): the rules there are \
                  now are removed and the report starts again, then the rules of the scenario are added, all or \
                  none (a line that is not valid is refused with the reason, and nothing changes). Returns the ids \
                  and each rule in plain words, and warnings for a rule that matches nothing in the application \
                  now.""")
    public JsonObject camel_runtime_chaos_load(
            @ToolArg(description = CHAOS_NAME_OR_PID_DESC, required = false) String nameOrPid,
            @ToolArg(description = "The scenario, the text of a .chaos file: one rule per line, # comments, and"
                                   + " optionally a seed=<number> line for the same sequence of faults each run") String scenario,
            @ToolArg(description = "The name of the scenario in the report, such as outage (default scenario)",
                     required = false) String scenarioName) {
        requireArg("scenario", scenario);
        Map<String, String> args = new HashMap<>();
        args.put("scenario", scenario);
        if (scenarioName != null) {
            args.put("scenarioName", scenarioName);
        }
        return delegateChaos("chaos_load", nameOrPid, args);
    }

    @ToolGuardrails(input = McpArgumentGuardrail.class, output = McpArgumentGuardrail.class)
    @Tool(annotations = @Tool.Annotations(readOnlyHint = false, destructiveHint = true, openWorldHint = false),
          description = """
                  Add a chaos rule to the Camel application, in the one-line form of camel.chaos.rules, e.g. \
                  'endpoint=kafka:orders* error rate=0.1 until=5m'; several rules separated by ; are added together \
                  (all or none). Returns the ids of the rules, each rule in plain words (description for one \
                  rule, descriptions for several) to check it does what was meant, and warnings for a rule that \
                  matches nothing in the application now (often a typo: fix it with camel_runtime_chaos_change). \
                  Chaos must be on in the \
                  application; a rule that is not valid is refused with the reason.""")
    public JsonObject camel_runtime_chaos_add(
            @ToolArg(description = CHAOS_NAME_OR_PID_DESC, required = false) String nameOrPid,
            @ToolArg(description = "The rule in its one-line text form, as an entry of camel.chaos.rules; several"
                                   + " rules separated by ;") String rule) {
        requireArg("rule", rule);
        return delegateChaos("chaos_add", nameOrPid, Map.of("rule", rule));
    }

    @ToolGuardrails(input = McpArgumentGuardrail.class, output = McpArgumentGuardrail.class)
    @Tool(annotations = @Tool.Annotations(readOnlyHint = false, destructiveHint = true, openWorldHint = false),
          description = """
                  Change a chaos rule of the Camel application: the rule with the id gets the new one-line rule and \
                  one more version; the report keeps the version it replaces. Returns the id, the new version and \
                  the new rule in plain words (description), and warnings when the new rule matches nothing in the \
                  application now.""")
    public JsonObject camel_runtime_chaos_change(
            @ToolArg(description = CHAOS_NAME_OR_PID_DESC, required = false) String nameOrPid,
            @ToolArg(description = "The id of the rule, such as r1 (camel_runtime_chaos_list shows them)") String id,
            @ToolArg(description = "The new rule in its one-line text form") String rule) {
        requireArg("id", id);
        requireArg("rule", rule);
        return delegateChaos("chaos_change", nameOrPid, Map.of("id", id, "rule", rule));
    }

    @ToolGuardrails(input = McpArgumentGuardrail.class, output = McpArgumentGuardrail.class)
    @Tool(annotations = @Tool.Annotations(readOnlyHint = false, destructiveHint = false, idempotentHint = true,
                                          openWorldHint = false),
          description = """
                  Remove a chaos rule of the Camel application: its faults stop, and the report keeps what it did. \
                  A rule that is already removed answers removed=0 and alreadyRemoved=true.""")
    public JsonObject camel_runtime_chaos_remove(
            @ToolArg(description = CHAOS_NAME_OR_PID_DESC, required = false) String nameOrPid,
            @ToolArg(description = "The id of the rule, such as r1 (camel_runtime_chaos_list shows them)") String id) {
        requireArg("id", id);
        return delegateChaos("chaos_remove", nameOrPid, Map.of("id", id));
    }

    @ToolGuardrails(input = McpArgumentGuardrail.class, output = McpArgumentGuardrail.class)
    @Tool(annotations = @Tool.Annotations(readOnlyHint = false, destructiveHint = false, openWorldHint = false),
          description = """
                  Remove all chaos rules of the Camel application: no more faults, and the report keeps what they \
                  did (with reset=true the report starts again, for a new experiment). Returns how many were \
                  removed.""")
    public JsonObject camel_runtime_chaos_clear(
            @ToolArg(description = CHAOS_NAME_OR_PID_DESC, required = false) String nameOrPid,
            @ToolArg(description = "Also start a new report: the removed rules, the counts per route and the verdict"
                                   + " are gone (default false)",
                     required = false) Boolean reset) {
        return delegateChaos("chaos_clear", nameOrPid,
                Boolean.TRUE.equals(reset) ? Map.of("reset", "true") : Map.of());
    }

    @ToolGuardrails(input = McpArgumentGuardrail.class, output = McpArgumentGuardrail.class)
    @Tool(annotations = @Tool.Annotations(readOnlyHint = false, destructiveHint = false, openWorldHint = false),
          description = """
                  Start a chaos exploration in the Camel application (as camel cmd chaos-explore-start): a time to \
                  try chaos rules in, that camel-chaos enforces. While it runs, a rule ends at the deadline at the \
                  latest, and at the deadline the rules are removed, whatever happens. Its journal (the baseline, \
                  the rules tried and the experiments) is in camel_runtime_chaos_report. Run experiments in it with \
                  camel_runtime_chaos_experiment, and finish it with camel_runtime_chaos_explore_finish. One runs \
                  at a time.""")
    public JsonObject camel_runtime_chaos_explore_start(
            @ToolArg(description = CHAOS_NAME_OR_PID_DESC, required = false) String nameOrPid,
            @ToolArg(description = "How long it runs, between 10s and 2h (default 10m)", required = false) String budget,
            @ToolArg(description = "What it is about, such as a route", required = false) String focus) {
        Map<String, String> args = new HashMap<>();
        putIfSet(args, "budget", budget);
        putIfSet(args, "focus", focus);
        return delegateChaos("chaos_explore_start", nameOrPid, args);
    }

    @ToolGuardrails(input = McpArgumentGuardrail.class, output = McpArgumentGuardrail.class)
    @Tool(annotations = @Tool.Annotations(readOnlyHint = false, destructiveHint = true, openWorldHint = false),
          description = """
                  Run one chaos experiment in the running exploration of the Camel application (as camel cmd \
                  chaos-experiment), in one call: it adds the rules (one of them with an expectation, expect=, that \
                  decides the hypothesis), sends the messages of feed when given (as camel_runtime_send, with body, \
                  headers, repeat and interval), waits until the expectations are decided or wait is up, and ends \
                  the experiment, which removes its rules. Returns the verdict (FAIL: an expectation is unmet; PASS: \
                  all are met; INCONCLUSIVE: the wait was up before one was decided, so wait longer than its \
                  within=), the expectations with their actual values, the faults per rule, what the routes did \
                  meanwhile, the traffic sent, the time left of the exploration (timeLeft, millis), and warnings \
                  for a rule that matched nothing (fix it and run again). camel_runtime_chaos_suggest has rules to \
                  try and the feed of each route.""")
    public JsonObject camel_runtime_chaos_experiment(
            @ToolArg(description = CHAOS_NAME_OR_PID_DESC, required = false) String nameOrPid,
            @ToolArg(description = "The rules in their one-line text form, separated by ;, one of them with expect=,"
                                   + " such as 'route=refunds error rate=every:5 expect=refunds:failed<=0 within=30s'") String rule,
            @ToolArg(description = "What the experiment tests, in a few words", required = false) String hypothesis,
            @ToolArg(description = "The endpoint, or the id of the route, to send the messages to (as the feed of"
                                   + " camel_runtime_chaos_suggest); a route that serves HTTP gets HTTP requests, or"
                                   + " give the path to call (POST /orders/42); leave it out when the route feeds itself",
                     required = false) String feed,
            @ToolArg(description = "The body of the messages (file:<path>, or file:<folder> for a message per file)",
                     required = false) String body,
            @ToolArg(description = HeaderText.DESC,
                     required = false) String headers,
            @ToolArg(description = "How many messages to send in all (at most 10000)", required = false) Integer repeat,
            @ToolArg(description = "The pause between two messages in millis, or a range such as 100..500",
                     required = false) String interval,
            @ToolArg(description = "The longest wait for the verdict after the messages were sent, such as 90s"
                                   + " (default 2m, at most 10m); it is at least the within= of the expectations",
                     required = false) String wait,
            @ToolArg(description = "What to note with the experiment in the journal", required = false) String note) {
        requireArg("rule", rule);
        Map<String, String> args = new HashMap<>();
        args.put("rule", rule);
        putIfSet(args, "hypothesis", hypothesis);
        putIfSet(args, "feed", feed);
        putIfSet(args, "body", body);
        putIfSet(args, "headers", headers);
        if (repeat != null) {
            args.put("repeat", repeat.toString());
        }
        putIfSet(args, "interval", interval);
        putIfSet(args, "wait", wait);
        putIfSet(args, "note", note);
        return delegateChaos("chaos_experiment", nameOrPid, args);
    }

    @ToolGuardrails(input = McpArgumentGuardrail.class, output = McpArgumentGuardrail.class)
    @Tool(annotations = @Tool.Annotations(readOnlyHint = false, destructiveHint = false, openWorldHint = false),
          description = """
                  Finish the chaos exploration of the Camel application before its deadline (as camel cmd \
                  chaos-explore-finish): the rules are removed (an open experiment is ended), and the journal stays \
                  in camel_runtime_chaos_report. Returns the journal: the rules tried, the experiments with their \
                  verdicts, and the baseline.""")
    public JsonObject camel_runtime_chaos_explore_finish(
            @ToolArg(description = CHAOS_NAME_OR_PID_DESC, required = false) String nameOrPid) {
        return delegateChaos("chaos_explore_finish", nameOrPid, Map.of());
    }

    private static void putIfSet(Map<String, String> args, String key, Object value) {
        if (value != null && !(value instanceof String text && text.isBlank())) {
            args.put(key, String.valueOf(value));
        }
    }

    private static void putJfrOptions(JsonObject root, Boolean stacktrace, Long minSize) {
        if (stacktrace != null) {
            root.put("stacktrace", String.valueOf(stacktrace));
        }
        if (minSize != null) {
            root.put("minSize", String.valueOf(minSize));
        }
    }

    /**
     * As {@link #delegateToRegistry(String, String, Map)}, for a chaos tool: without a name, the only integration
     * running, else the only one with chaos switched on ({@link RuntimeService#findChaosProcess(String)}).
     */
    private JsonObject delegateChaos(String registryToolName, String nameOrPid, Map<String, String> args) {
        return delegateToRegistry(registryToolName, runtimeService.findChaosProcess(nameOrPid), args);
    }

    private static void requireArg(String name, String value) {
        if (value == null || value.isBlank()) {
            throw new ToolCallException(name + " is required", null);
        }
    }
}
