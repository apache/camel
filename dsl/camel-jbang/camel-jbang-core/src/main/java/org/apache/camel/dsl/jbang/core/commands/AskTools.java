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
package org.apache.camel.dsl.jbang.core.commands;

import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Predicate;

import org.apache.camel.dsl.jbang.core.commands.ai.AppFeatures;
import org.apache.camel.dsl.jbang.core.commands.ai.AuthoringGuidelines;
import org.apache.camel.dsl.jbang.core.commands.ai.ToolArgumentAliases;
import org.apache.camel.dsl.jbang.core.commands.ai.ToolConfirms;
import org.apache.camel.dsl.jbang.core.commands.ai.ToolContext;
import org.apache.camel.dsl.jbang.core.commands.ai.ToolDescriptor;
import org.apache.camel.dsl.jbang.core.commands.ai.ToolGroups;
import org.apache.camel.dsl.jbang.core.commands.ai.ToolRegistry;
import org.apache.camel.dsl.jbang.core.common.RuntimeHelper;
import org.apache.camel.util.IOHelper;
import org.apache.camel.util.json.JsonObject;
import org.apache.camel.util.json.Jsoner;

/**
 * The tools of {@code camel ask} and how it runs them: the shared tools of {@link ToolRegistry}/{@link ToolContext},
 * and the Camel CLI.
 * <p>
 * A local model gets the core tools and the tool groups of the integration, a hosted model the full set. A call that
 * reaches beyond the integration, may destroy data or runs code is confirmed first, by the shared rules
 * ({@link ToolConfirms}): the confirmer is asked, and a call it does not confirm does not run (CAMEL-25676).
 */
public class AskTools {

    /** The shared tools that the tool groups (by their camel-jbang-mcp names) stand for. */
    static final Map<String, String> GROUP_TOOLS = Map.ofEntries(
            Map.entry(ToolGroups.SQL_TOOL, "execute_sql"),
            // camel ask has one SQL tool: it asks the user before a statement that changes data
            Map.entry(ToolGroups.SQL_SELECT_TOOL, "execute_sql"),
            Map.entry(ToolGroups.DATASOURCES_TOOL, "get_datasources"),
            Map.entry(ToolGroups.SQL_TRACE_TOOL, "get_sql_trace"),
            Map.entry(ToolGroups.SPANS_TOOL, "get_spans"),
            Map.entry(ToolGroups.TRACE_TOOL, "trace_control"),
            Map.entry(ToolGroups.METRICS_TOOL, "get_metrics"),
            Map.entry(ToolGroups.CIRCUIT_BREAKERS_TOOL, "get_circuit_breakers"),
            Map.entry(ToolGroups.HTTP_ENDPOINTS_TOOL, "get_http_endpoints"),
            Map.entry(ToolGroups.HTTP_REQUEST_TOOL, "http_request"),
            Map.entry(ToolGroups.CHAOS_LIST_TOOL, "chaos_list"),
            Map.entry(ToolGroups.CHAOS_REPORT_TOOL, "chaos_report"),
            Map.entry(ToolGroups.CHAOS_CHECK_TOOL, "chaos_check"),
            Map.entry(ToolGroups.CHAOS_ADD_TOOL, "chaos_add"),
            Map.entry(ToolGroups.CHAOS_CHANGE_TOOL, "chaos_change"),
            Map.entry(ToolGroups.CHAOS_REMOVE_TOOL, "chaos_remove"),
            Map.entry(ToolGroups.CHAOS_CLEAR_TOOL, "chaos_clear"),
            Map.entry(ToolGroups.CHAOS_SUGGEST_TOOL, "chaos_suggest"),
            Map.entry(ToolGroups.CHAOS_LOAD_TOOL, "chaos_load"),
            Map.entry(ToolGroups.CHAOS_EXPLORE_START_TOOL, "chaos_explore_start"),
            Map.entry(ToolGroups.CHAOS_EXPERIMENT_TOOL, "chaos_experiment"),
            Map.entry(ToolGroups.CHAOS_EXPLORE_FINISH_TOOL, "chaos_explore_finish"));

    private static final String CLI_LIST_COMMANDS = "cli_list_commands";
    private static final String CLI_COMMAND_HELP = "cli_command_help";
    private static final String CLI_EXEC = "cli_exec";
    /** How long a command of cli_exec may run. */
    static final long CLI_EXEC_TIMEOUT = 60000;
    private static final int CLI_EXEC_MAX_OUTPUT = 32768;

    private long targetPid;
    private final ToolContext ctx;
    private volatile List<JsonObject> commandMetadataCache;

    public AskTools(long targetPid) {
        this(targetPid, null);
    }

    /**
     * @param confirmer asked before a call the user confirms first; null asks nobody and runs every call
     */
    public AskTools(long targetPid, Predicate<ToolConfirms.Call> confirmer) {
        this.ctx = new ToolContext();
        this.ctx.setConfirmer(confirmer);
        setTargetPid(targetPid);
    }

    public long getTargetPid() {
        return targetPid;
    }

    public void setTargetPid(long targetPid) {
        this.targetPid = targetPid;
        if (targetPid >= 0) {
            ctx.selectProcess(targetPid);
        }
        ctx.setDefaultDirectory(projectDirectory());
    }

    ToolContext context() {
        return ctx;
    }

    /**
     * The directory the file tools work in when a call names none: the one the selected integration runs from, else the
     * current directory.
     */
    private Path projectDirectory() {
        String dir = runtimeDirectory();
        if (dir != null && !dir.isBlank() && Files.isDirectory(Path.of(dir))) {
            return Path.of(dir).toAbsolutePath().normalize();
        }
        return Path.of("").toAbsolutePath().normalize();
    }

    /** The working directory of the selected integration, as its status has it, or null. */
    private String runtimeDirectory() {
        if (!ctx.hasProcess()) {
            return null;
        }
        try {
            JsonObject status = ctx.readFullStatus();
            Object runtime = status != null ? status.get("runtime") : null;
            return runtime instanceof JsonObject r ? r.getString("directory") : null;
        } catch (RuntimeException e) {
            return null;
        }
    }

    /** The endpoint URIs of the selected integration, as its status lists them. */
    private List<String> endpointUris() {
        if (!ctx.hasProcess()) {
            return List.of();
        }
        try {
            JsonObject status = ctx.readFullStatus();
            Object endpoints = status != null ? status.get("endpoints") : null;
            Object list = endpoints instanceof JsonObject e ? e.get("endpoints") : null;
            List<String> uris = new ArrayList<>();
            if (list instanceof Collection<?> c) {
                for (Object o : c) {
                    if (o instanceof JsonObject e && e.getString("uri") != null) {
                        uris.add(e.getString("uri"));
                    }
                }
            }
            return uris;
        } catch (RuntimeException e) {
            return List.of();
        }
    }

    private String processName() {
        RuntimeHelper.ProcessInfo p = ctx.hasProcess() ? RuntimeHelper.findProcess(Long.toString(ctx.pid())) : null;
        return p != null ? p.name() + " (PID " + p.pid() + ")" : null;
    }

    /** The features of the selected integration, as its status shows them. */
    private AppFeatures features() {
        if (!ctx.hasProcess()) {
            return AppFeatures.none();
        }
        try {
            return AppFeatures.fromStatus(ctx.readFullStatus());
        } catch (RuntimeException e) {
            return AppFeatures.none();
        }
    }

    // ---- Tool definitions ----

    /** The full set, as a hosted model gets it. */
    public List<LlmClient.ToolDef> buildToolDefinitions() {
        return buildToolDefinitions(false);
    }

    /**
     * The tools for the model: the core set (core) for a local model, which pays for every tool definition in
     * prompt-processing time, else the full set.
     */
    public List<LlmClient.ToolDef> buildToolDefinitions(boolean core) {
        List<String> names = toolNames(core);
        List<LlmClient.ToolDef> tools = new ArrayList<>();
        for (ToolDescriptor td : ToolRegistry.allTools()) {
            if (names.contains(td.name())) {
                tools.add(new LlmClient.ToolDef(td.name(), td.description(), parameters(td)));
            }
        }
        if (names.contains(CLI_LIST_COMMANDS)) {
            tools.add(new LlmClient.ToolDef(
                    CLI_LIST_COMMANDS,
                    "List available Camel CLI commands. Returns command names and descriptions. Use filter to narrow results.",
                    objectParams(Map.of(
                            "filter", stringProp("Filter by command name or description (case-insensitive substring)")))));
        }
        if (names.contains(CLI_COMMAND_HELP)) {
            tools.add(new LlmClient.ToolDef(
                    CLI_COMMAND_HELP,
                    "Get detailed help for a specific Camel CLI command, including all options with types and defaults.",
                    objectParams(Map.of(
                            "command", stringProp("Full command name (e.g., 'get error', 'catalog component', 'run')")))));
        }
        tools.add(new LlmClient.ToolDef(
                CLI_EXEC,
                "Execute a Camel CLI command, such as 'get route' or 'ps', and return its exitCode, stdout and stderr as"
                          + " JSON (exit code 0 is success, 1 failed, 2 wrong command line, 3 not found, 66 file not"
                          + " found, 70 internal error, 124 timed out)."
                          + " A command that changes something (run, stop, cmd, infra run, ...) asks the user first; one"
                          + " that runs until it is stopped is refused with the form that returns.",
                objectParams(Map.of(
                        "command", stringProp(
                                "The command line without camel (e.g., 'get error --diagram', 'catalog component --filter=kafka')")))));
        return tools;
    }

    /** The names of the tools the model gets, in the order of the definitions. */
    List<String> toolNames(boolean core) {
        List<String> names = new ArrayList<>();
        List<String> groups = core ? groupTools() : List.of();
        for (ToolDescriptor td : ToolRegistry.allTools()) {
            if (!core || td.isCore() || groups.contains(td.name())) {
                names.add(td.name());
            }
        }
        if (!core) {
            names.add(CLI_LIST_COMMANDS);
            names.add(CLI_COMMAND_HELP);
        }
        names.add(CLI_EXEC);
        return names;
    }

    /**
     * The shared tools of the tool groups the selected integration calls for (SQL, tracing, resilience, HTTP, chaos).
     */
    private List<String> groupTools() {
        return ToolGroups.select(features()).mcpTools().stream()
                .map(GROUP_TOOLS::get)
                .filter(name -> name != null)
                .toList();
    }

    /** What the tool groups of the selected integration say about it, with the names of the shared tools. */
    public List<String> groupGuidance() {
        return ToolGroups.select(features()).guidance().stream().map(AskTools::sharedToolNames).toList();
    }

    static String sharedToolNames(String text) {
        String answer = text;
        // the longest names first: camel_runtime_sql is the start of camel_runtime_sql_trace
        List<Map.Entry<String, String>> entries = new ArrayList<>(GROUP_TOOLS.entrySet());
        entries.sort((a, b) -> b.getKey().length() - a.getKey().length());
        for (Map.Entry<String, String> e : entries) {
            answer = answer.replace(e.getKey(), e.getValue());
        }
        return answer;
    }

    private static JsonObject parameters(ToolDescriptor td) {
        if (td.params().isEmpty()) {
            return emptyParams();
        }
        Map<String, JsonObject> props = new LinkedHashMap<>();
        for (ToolDescriptor.Param p : td.params()) {
            JsonObject prop = stringProp(p.description());
            if (p.items() != null) {
                prop.put("type", "array");
                prop.put("items", p.items());
            }
            props.put(p.name(), prop);
        }
        return objectParams(props);
    }

    // ---- Tool execution ----

    public String executeTool(String name, JsonObject args) {
        try {
            ToolDescriptor td = ToolRegistry.findTool(name);
            if (td != null) {
                // Convert JsonObject args to Map<String, String> for the registry
                Map<String, String> argMap = new LinkedHashMap<>();
                if (args != null) {
                    for (String key : args.keySet()) {
                        Object val = args.get(key);
                        if (val instanceof Map<?, ?> || val instanceof List<?>) {
                            // e.g. the edits of camel_edit_file: the shared tools read JSON
                            argMap.put(key, Jsoner.serialize(val));
                        } else if (val != null) {
                            argMap.put(key, val.toString());
                        }
                    }
                }
                // the argument names a model carries over from another tool, such as query for term (CAMEL-26399)
                ToolArgumentAliases.Resolved<String> named
                        = ToolArgumentAliases.resolve(name, ToolArgumentAliases.arguments(td), argMap);
                ToolConfirms.Call call = confirmation(name, named.arguments());
                if (!ctx.confirm(call)) {
                    return rejected(call);
                }
                Object result = ToolRegistry.execute(name, ctx, named.arguments());
                if ("select_process".equals(name) && ctx.hasProcess()) {
                    // the file tools follow the integration
                    setTargetPid(ctx.pid());
                }
                return ToolArgumentAliases.withNote(result != null ? result.toString() : "", named.note());
            }
            return switch (name) {
                case CLI_LIST_COMMANDS -> executeCliListCommands(args);
                case CLI_COMMAND_HELP -> executeCliCommandHelp(args);
                case CLI_EXEC -> executeCliExec(args);
                default -> "Unknown tool: " + name;
            };
        } catch (Exception e) {
            return "Error executing " + name + ": " + e.getMessage();
        }
    }

    /**
     * The call of a shared tool the user confirms first, or null. A file write is asked by the write tools themselves,
     * with the change (the context's confirmer).
     */
    ToolConfirms.Call confirmation(String name, Map<String, String> args) {
        return switch (name) {
            case "send_message" -> ToolConfirms.sendMessage(args.getOrDefault("endpoint", ""), endpointUris(),
                    ToolConfirms.fileOutsideProject(args.get("body"), runtimeDirectory(), ctx.defaultDirectory()));
            case "browse_endpoint" -> ToolConfirms.browse(args.get("endpoint"), endpointUris());
            case "execute_sql" -> ToolConfirms.sql(args.get("query"));
            case "camel_eval_expression" ->
                ToolConfirms.evalExpression(args.get("language"), args.get("expression"));
            case "stop_application" -> ToolConfirms.stopApplication(processName());
            case "camel_control" -> ToolConfirms.control(args.get("action"),
                    args.get("name") != null ? args.get("name") : processName());
            case "camel_run" -> ToolConfirms.run(args.get("files") != null
                    ? args.get("files") : args.getOrDefault("directory", ctx.defaultDirectory().toString()));
            case "record_messages" -> ToolConfirms.record(args.get("routeId"), folder(args), args.get("mask"));
            // it stays inside the integration, unless the messages are from elsewhere
            case "replay_messages" -> ToolConfirms.sendMessage(args.getOrDefault("routeId", ""), endpointUris(),
                    ToolConfirms.fileOutsideProject("file:" + folder(args), runtimeDirectory(), ctx.defaultDirectory()));
            case "camel_test_run" -> ToolConfirms.testRun(args.get("file"));
            case "write_heap_dump" -> ToolConfirms.heapDump(
                    args.get("name") != null ? args.get("name") : processName());
            case "chaos_add", "chaos_change" -> ToolConfirms.chaos(name.substring("chaos_".length()),
                    args.get("name") != null ? args.get("name") : processName(), args.get("id"), args.get("rule"));
            case "chaos_load" -> ToolConfirms.chaosLoad(args.get("name") != null ? args.get("name") : processName(),
                    args.get("scenarioName"), args.get("scenario"));
            // the consent to the experiments of the exploration, which camel-chaos ends at its deadline
            case "chaos_explore_start" -> ToolConfirms.chaosExplore(
                    args.get("name") != null ? args.get("name") : processName(), args.get("budget"), args.get("focus"));
            // its rules are covered by the exploration; its messages are confirmed as send_message confirms them
            case "chaos_experiment" -> args.get("feed") == null || args.get("feed").isBlank()
                    ? null
                    : ToolConfirms.sendMessage(args.get("feed"), endpointUris(),
                            ToolConfirms.fileOutsideProject(args.get("body"), runtimeDirectory(), ctx.defaultDirectory()));
            default -> null;
        };
    }

    /** The folder of a recording: in the directory that the call names, if any. */
    private static String folder(Map<String, String> args) {
        String folder = args.getOrDefault("folder", "");
        String directory = args.get("directory");
        return directory == null || directory.isBlank() ? folder : directory + "/" + folder;
    }

    /** The answer to a call the user did not confirm. */
    static String rejected(ToolConfirms.Call call) {
        JsonObject result = new JsonObject();
        result.put("status", "rejected");
        result.put("message", "It did not run (" + call.title() + "): camel ask asks the user first, and the user"
                              + " did not confirm it. Do not retry it unless the user asks for it: tell the user what"
                              + " you wanted to do, and why.");
        return result.toJson();
    }

    // ---- System prompt ----

    public static String buildSystemPrompt(long targetPid, String processName) {
        return buildSystemPrompt(targetPid, processName, false, List.of());
    }

    /**
     * The system prompt: the integration, the tools (the core set for a local model), the calls the user confirms, and
     * the guidelines the shared tools are written for ({@link AuthoringGuidelines}).
     *
     * @param groupGuidance what the tool groups of the integration say, see {@link #groupGuidance()}
     */
    public static String buildSystemPrompt(long targetPid, String processName, boolean core, List<String> groupGuidance) {
        StringBuilder sb = new StringBuilder();
        sb.append("You are an Apache Camel assistant in a terminal (camel ask). ");
        sb.append("You help users understand, troubleshoot and change their Camel integrations.\n\n");

        if (targetPid >= 0 && processName != null) {
            sb.append("You are connected to a running Camel integration: ");
            sb.append(processName).append(" (PID ").append(targetPid).append("). ");
            sb.append("Look at it with the tools before you answer.\n\n");
        } else {
            List<RuntimeHelper.ProcessInfo> available = RuntimeHelper.discoverProcesses();
            if (!available.isEmpty()) {
                sb.append("No Camel process is currently selected. ");
                sb.append("Use list_processes to see available processes, then select_process to connect to one. ");
                sb.append("Runtime inspection tools will not work until a process is selected.\n\n");
            }
        }

        if (core) {
            sb.append("You have camel_* tools for the project's files, the catalog and the integration's log, errors");
            sb.append(" and control; get_* tools for its state (context, routes, health, endpoints, properties,");
            sb.append(" history, topology, processors); send_message for a test message; and cli_exec for the other");
            sb.append(" camel commands, such as get or ps.\n\n");
        } else {
            sb.append("You have camel_* tools for the project's files, the catalog and the integration's log, errors");
            sb.append(" and control; get_* and other tools for its runtime state; and the Camel CLI: cli_list_commands");
            sb.append(" and cli_command_help find a command, cli_exec runs it.\n\n");
        }
        sb.append("Some calls ask the user first: a file write (the user sees the change), a recording of messages, a");
        sb.append(" message to an endpoint the");
        sb.append(" integration does not have, SQL that changes data, an expression that runs code, adding or changing");
        sb.append(" a chaos rule, stopping or restarting the integration, and a camel command that changes something.");
        sb.append(" A call the user did not confirm did not run.\n\n");

        sb.append("Guidelines:\n");
        AuthoringGuidelines.lines().forEach(line -> sb.append("- ").append(line).append('\n'));
        sb.append("- The answer is shown in a terminal: keep it short\n");
        if (groupGuidance != null && !groupGuidance.isEmpty()) {
            sb.append("\nThe integration:\n");
            groupGuidance.forEach(line -> sb.append("- ").append(line).append('\n'));
        }
        return sb.toString();
    }

    // ---- CLI tools (AskTools-specific) ----

    @SuppressWarnings("unchecked")
    private List<JsonObject> loadCommandMetadata() {
        if (commandMetadataCache != null) {
            return commandMetadataCache;
        }
        try (InputStream is = getClass().getClassLoader()
                .getResourceAsStream("META-INF/camel-jbang-commands-metadata.json")) {
            if (is == null) {
                return List.of();
            }
            String json = IOHelper.loadText(is);
            JsonObject root = (JsonObject) Jsoner.deserialize(json);
            Object commands = root.get("commands");
            if (commands instanceof Collection<?>) {
                commandMetadataCache = ((Collection<Object>) commands).stream()
                        .filter(JsonObject.class::isInstance)
                        .map(JsonObject.class::cast)
                        .toList();
                return commandMetadataCache;
            }
        } catch (Exception e) {
            // ignore
        }
        return List.of();
    }

    private String executeCliListCommands(JsonObject args) {
        String filter = args.getString("filter");
        List<JsonObject> commands = loadCommandMetadata();
        List<JsonObject> result = new ArrayList<>();
        Ask.collectCommands(commands, result, filter);

        JsonObject response = new JsonObject();
        response.put("count", result.size());
        response.put("commands", result);
        return response.toJson();
    }

    @SuppressWarnings("unchecked")
    private String executeCliCommandHelp(JsonObject args) {
        String command = args.getString("command");
        if (command == null || command.isBlank()) {
            return "Error: command name is required";
        }

        List<JsonObject> commands = loadCommandMetadata();
        JsonObject cmd = Ask.findCommand(commands, command);
        if (cmd == null) {
            return "Command not found: " + command + ". Use cli_list_commands to see available commands.";
        }

        JsonObject response = new JsonObject();
        response.put("command", cmd.getString("fullName"));
        response.put("description", cmd.getString("description"));

        for (String key : List.of("arguments", "notes", "examples")) {
            if (cmd.get(key) != null) {
                response.put(key, cmd.get(key));
            }
        }

        Object options = cmd.get("options");
        if (options instanceof Collection<?>) {
            List<JsonObject> opts = ((Collection<Object>) options).stream()
                    .filter(JsonObject.class::isInstance)
                    .map(JsonObject.class::cast)
                    .map(opt -> {
                        JsonObject o = new JsonObject();
                        o.put("names", opt.getString("names"));
                        o.put("description", opt.getString("description"));
                        o.put("type", opt.getString("type"));
                        String dv = opt.getString("defaultValue");
                        if (dv != null) {
                            o.put("defaultValue", dv);
                        }
                        return o;
                    })
                    .toList();
            response.put("options", opts);
        }

        Object subs = cmd.get("subcommands");
        if (subs instanceof Collection<?> subList && !subList.isEmpty()) {
            List<JsonObject> subSummaries = ((Collection<Object>) subList).stream()
                    .filter(JsonObject.class::isInstance)
                    .map(JsonObject.class::cast)
                    .map(sub -> {
                        JsonObject s = new JsonObject();
                        s.put("command", sub.getString("fullName"));
                        s.put("description", sub.getString("description"));
                        return s;
                    })
                    .toList();
            response.put("subcommands", subSummaries);
        }

        return response.toJson();
    }

    private String executeCliExec(JsonObject args) {
        String command = args.getString("command");
        if (command == null || command.isBlank()) {
            return "Error: command is required";
        }

        String[] cmdArgs = Ask.tokenizeCommand(command.trim());
        if (cmdArgs.length > 0 && "camel".equals(cmdArgs[0])) {
            // the command line without camel, as the description says; a model often writes it anyway
            cmdArgs = Arrays.copyOfRange(cmdArgs, 1, cmdArgs.length);
        }
        String blocking = blockingHint(cmdArgs);
        if (blocking != null) {
            JsonObject refused = new JsonObject();
            refused.put("status", "refused");
            refused.put("message", blocking);
            return refused.toJson();
        }
        ToolConfirms.Call call = ToolConfirms.cliCommand(cmdArgs);
        if (!ctx.confirm(call)) {
            return rejected(call);
        }
        if (CamelJBangMain.getCommandLine() == null) {
            return "Error: CLI not available";
        }
        return CliRunner.run(List.of(cmdArgs), CLI_EXEC_TIMEOUT).toJson(CLI_EXEC_MAX_OUTPUT).toJson();
    }

    /**
     * Why a command cannot run from camel ask, with the form of it that can, or <tt>null</tt> when it can. The command
     * runs in this JVM with the terminal of camel ask, where nobody presses Enter or Ctrl+C to stop it, and nobody
     * answers its prompts.
     */
    static String blockingHint(String[] args) {
        if (args.length == 0) {
            return null;
        }
        List<String> list = List.of(args);
        String command = args[0] + (args.length > 1 && !args[1].startsWith("-") ? " " + args[1] : "");
        boolean limited = list.stream().anyMatch(a -> a.startsWith("--duration"));
        switch (args[0]) {
            case "debug", "shell", "tui", "nano", "edit", "ask" -> {
                return "camel " + args[0] + " needs a terminal of its own, so it cannot run from camel ask";
            }
            case "hawtio" -> {
                return "camel hawtio runs the web console until it is stopped, so it cannot run from camel ask";
            }
            case "run", "dev" -> {
                if (!isOn(list, "--background") && list.stream().noneMatch(a -> a.startsWith("--max-"))) {
                    return "camel " + args[0] + " runs until it is stopped: add --background (then camel get, camel log"
                           + " --follow=false and camel stop work with it), or a limit such as --max-seconds=30";
                }
            }
            default -> {
                // the commands below
            }
        }
        if ("infra run".equals(command) && !isOn(list, "--background")) {
            return "camel infra run runs the service until it is stopped: add --background (then camel infra stop)";
        }
        boolean follows = "log".equals(args[0]) || "infra log".equals(command)
                || ("trace".equals(args[0]) || "cmd receive".equals(command)) && isDump(list);
        if (follows && isOn(list, "--follow") && !limited) {
            return "camel " + command + " follows until it is stopped: add --follow=false, or --duration=10s";
        }
        if (list.contains("--watch") && !limited) {
            return "--watch repeats until it is stopped: leave it out, or add --duration=10s";
        }
        if ("export".equals(args[0]) && list.contains("--clean-dir") && !list.contains("--yes") && !list.contains("-y")) {
            return "camel export --clean-dir asks before it deletes the files in the directory: add --yes";
        }
        return null;
    }

    /**
     * Whether a boolean option is on: <tt>--follow</tt> is on unless it is given as false.
     */
    private static boolean isOn(List<String> args, String option) {
        for (int i = 0; i < args.size(); i++) {
            String arg = args.get(i);
            if (arg.equals(option + "=false") || arg.equals(option) && i + 1 < args.size()
                    && "false".equals(args.get(i + 1))) {
                return false;
            }
            if (arg.equals(option) || arg.equals(option + "=true")) {
                return true;
            }
        }
        // --follow is on by default, --background is not
        return "--follow".equals(option);
    }

    private static boolean isDump(List<String> args) {
        int pos = args.indexOf("--action");
        return args.contains("--action=dump") || pos >= 0 && pos + 1 < args.size() && "dump".equals(args.get(pos + 1));
    }

    // ---- JSON schema helpers ----

    public static JsonObject emptyParams() {
        JsonObject schema = new JsonObject();
        schema.put("type", "object");
        schema.put("properties", new JsonObject());
        return schema;
    }

    public static JsonObject objectParams(Map<String, JsonObject> properties) {
        JsonObject props = new JsonObject();
        Map<String, JsonObject> ordered = new LinkedHashMap<>(properties);
        for (Map.Entry<String, JsonObject> entry : ordered.entrySet()) {
            props.put(entry.getKey(), entry.getValue());
        }
        JsonObject schema = new JsonObject();
        schema.put("type", "object");
        schema.put("properties", props);
        return schema;
    }

    public static JsonObject stringProp(String description) {
        JsonObject prop = new JsonObject();
        prop.put("type", "string");
        prop.put("description", description);
        return prop;
    }
}
