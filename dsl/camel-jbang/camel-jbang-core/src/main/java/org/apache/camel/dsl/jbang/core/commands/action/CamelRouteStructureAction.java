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

import java.io.File;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.StringJoiner;

import org.aesh.command.CommandDefinition;
import org.aesh.command.option.Argument;
import org.aesh.command.option.Mixin;
import org.aesh.command.option.Option;
import org.apache.camel.catalog.DefaultCamelCatalog;
import org.apache.camel.dsl.jbang.core.commands.Run;
import org.apache.camel.dsl.jbang.core.commands.TransformJavaRoutes;
import org.apache.camel.dsl.jbang.core.commands.ai.KameletInput;
import org.apache.camel.dsl.jbang.core.common.ActionClient;
import org.apache.camel.dsl.jbang.core.common.CliException;
import org.apache.camel.dsl.jbang.core.common.CommandLineHelper;
import org.apache.camel.dsl.jbang.core.common.CompletionCandidates;
import org.apache.camel.dsl.jbang.core.common.ProcessFinder;
import org.apache.camel.dsl.jbang.core.common.ProcessFinder.CamelProcess;
import org.apache.camel.dsl.jbang.core.common.RowSort;
import org.apache.camel.dsl.jbang.run.common.CamelJBangConstants;
import org.apache.camel.dsl.jbang.run.common.PathUtils;
import org.apache.camel.main.KameletMain;
import org.apache.camel.spi.ModelToStructureDumper;
import org.apache.camel.util.FileUtil;
import org.apache.camel.util.StringHelper;
import org.apache.camel.util.json.JsonArray;
import org.apache.camel.util.json.JsonObject;
import org.apache.camel.util.json.Jsoner;

import static org.apache.camel.support.LoggerHelper.stripSourceLocationLineNumber;

@CommandDefinition(name = "route-structure", description = "Dump Camel route structure", generateHelp = true,
                   footer = {
                           "Examples:",
                           "  camel cmd route-structure",
                           "  camel cmd route-structure --filter=myRoute" })
public class CamelRouteStructureAction extends ActionBaseCommand {

    private static final RowSort<Row> ORDER = new RowSort<Row>()
            .text("name", r -> r.location)
            .text("id", r -> r.routeId);

    public static class NameIdCompletionCandidates extends CompletionCandidates {

        public NameIdCompletionCandidates() {
        }

        @Override
        public Iterator<String> iterator() {
            return List.of("name", "id").iterator();
        }

    }

    @Argument(description = "Source file name, or name/pid of a running Camel integration")
    String name = "*";

    @Option(name = "raw", hasValue = false, description = "To output raw without metadata")
    boolean raw;

    @Option(name = "brief", hasValue = false, description = "To show less detailed route structure")
    boolean brief;

    @Option(name = "description", hasValue = false, description = "To show description instead of code")
    boolean description;

    @Option(name = "filter", description = "Filter route by filename or route id (multiple names can be separated by comma)")
    String filter;

    @Option(name = "json", hasValue = false, description = "Output in JSON Format")
    boolean jsonOutput;

    @Option(name = "varied", hasValue = false,
            description = "To show only the steps that have been reached with more than one body type or format, as the"
                          + " running integration has seen them (the message history records them, such as"
                          + " with camel run --dev)")
    boolean varied;

    @Option(name = "ignore-loading-error", hasValue = false,
            description = "Whether to ignore route loading and compilation errors (use this with care!)",
            defaultValue = "false")
    boolean ignoreLoadingError;

    @Option(name = "compile", hasValue = false,
            description = "Whether to compile Java source files and load their routes. By default Java "
                          + "routes are read by the Java DSL parser, without compiling them",
            defaultValue = "false")
    boolean compile;

    @Option(name = "sort", description = "Sort route by name or id", defaultValue = "name",
            completer = NameIdCompletionCandidates.class)
    String sort;

    @Mixin
    ActionTimeoutMixin timeoutOption;

    private volatile long pid;

    @Override
    public Integer doCall() throws Exception {
        JsonObject jo;
        List<CamelProcess> processes = ProcessFinder.find(name);
        if (processes.size() > 1) {
            // the message says which integrations match
            ProcessFinder.requireOne(name);
        }
        if (!processes.isEmpty()) {
            CamelProcess process = processes.get(0);
            this.pid = process.pid();
            jo = executeAction(process, "route-structure", root -> {
                root.put("filter", "*");
                root.put("brief", brief);
            });
        } else if ("*".equals(name)) {
            throw CliException.notFound("No running Camel integrations, and no source file given");
        } else {
            // no running integration with the name, so it is a source file
            jo = doCallSource(name);
        }
        if (!raw && jo.toJson().contains("kamelet")) {
            // the data type each Kamelet turns the body into (CAMEL-27475), from the Kamelets of the project, which is
            // where the command runs, or of the catalog
            File source = new File(name);
            Path directory = source.isFile() ? source.getAbsoluteFile().toPath().getParent() : Path.of("");
            // and of the Kamelets the integration runs (camel run --kamelets-version), which may not be the CLI's
            String kameletsVersion = pid > 0 ? ActionClient.kameletsVersionOf(pid) : null;
            KameletInput.addTo(jo, directory.toAbsolutePath(), new DefaultCamelCatalog(true), kameletsVersion);
        }
        if (varied) {
            jo = onlyVaried(jo);
            JsonArray routes = jo.getCollection("routes");
            if (routes == null || routes.isEmpty()) {
                if (jsonOutput) {
                    addUnreadSourceParts(jo);
                    printer().println(Jsoner.prettyPrint(jo.toJson(), 2));
                } else {
                    printer().println("No step has been reached with more than one body type (the message history"
                                      + " records the body types, such as with camel run --dev)");
                }
                return 0;
            }
        }

        // the same routes for the JSON as for the text: --filter, --sort, --brief and --description were for the text
        // only, and a filter that matched nothing exited 0 with all the routes in the JSON (CAMEL-26929)
        List<Row> rows = toRows(jo);
        rows.sort(ORDER.comparator(sort));
        if (rows.isEmpty() && filter != null) {
            throw CliException.notFound("No route matching: " + filter);
        }
        if (jsonOutput) {
            JsonArray routes = new JsonArray();
            for (Row row : rows) {
                routes.add(row.json);
            }
            JsonObject answer = new JsonObject(jo);
            answer.put("routes", routes);
            addUnreadSourceParts(answer);
            printer().println(Jsoner.prettyPrint(answer.toJson(), 2));
        } else if (!rows.isEmpty()) {
            printSource(rows);
        }

        return 0;
    }

    /**
     * The routes of the dump, once each, that match the filter, with the code of their steps as --brief or
     * --description asks for. Each row keeps its route as JSON with that code, for --json.
     */
    private List<Row> toRows(JsonObject jo) {
        List<Row> rows = new ArrayList<>();
        JsonArray arr = jo.getCollection("routes");
        if (arr == null) {
            return rows;
        }
        for (Object element : arr) {
            JsonObject o = (JsonObject) element;
            Row row = new Row();
            row.location = extractSourceName(o.getString("source"));
            row.routeId = o.getString("routeId");
            row.checksum = o.getString("checksum");
            Map<String, Object> errorHandler = o.getMap("errorHandler");
            if (ModelToStructureDumper.isErrorHandlerConfigured(errorHandler)) {
                row.errorHandler = ModelToStructureDumper.errorHandlerText(errorHandler);
            }
            if (rows.contains(row) || (filter != null && !matchesFilter(filter, row.location, row.routeId))) {
                continue;
            }
            row.json = new JsonObject(o);
            List<JsonObject> lines = o.getCollection("code");
            if (lines != null) {
                JsonArray jsonLines = new JsonArray();
                for (JsonObject line : lines) {
                    Code code = new Code();
                    code.line = line.getInteger("line");
                    code.type = line.getString("type");
                    code.id = line.getString("id");
                    code.level = line.getInteger("level");
                    code.code = line.getString("code");
                    code.description = line.getString("description");
                    code.bodyTypes = line.getCollection("bodyTypes");
                    code.bodyKinds = line.getCollection("bodyKinds");
                    code.bodyFormats = line.getCollection("bodyFormats");
                    code.kameletInput = line.getMap("kameletInput");
                    if (brief) {
                        // make code brief
                        code.code = StringHelper.before(code.code, "[", code.code);
                    } else if (description) {
                        // show description
                        code.code = code.type + (code.description != null ? "[" + code.description + "]" : "");
                    }
                    row.code.add(code);
                    JsonObject jsonLine = new JsonObject(line);
                    jsonLine.put("code", code.code);
                    jsonLines.add(jsonLine);
                }
                row.json.put("code", jsonLines);
            }
            rows.add(row);
        }
        return rows;
    }

    /**
     * The route structure of a source file, without a running integration.
     */
    private JsonObject doCallSource(String name) throws Exception {
        File f = new File(name);
        if (!f.isFile() || !f.exists()) {
            throw CliException.fileNotFound("File does not exist: " + name);
        }

        Path parent = CommandLineHelper.getWorkDir();
        Files.createDirectories(parent);
        Path workDir = Files.createTempDirectory(parent, "route-structure-source-" + ProcessHandle.current().pid() + "-");
        Path output = workDir.resolve("structure-output.json");
        final String target = output.toString();
        try {
            if (!compile && TransformJavaRoutes.applies(List.of(name))) {
                if (!dumpJavaRoutes(List.of(name), target)) {
                    throw CliException.failure("Cannot read the routes of " + name);
                }
            } else {
                Run run = new Run() {
                    @Override
                    protected void doAddInitialProperty(KameletMain main) {
                        main.addInitialProperty("camel.main.dumpRoutes", "json");
                        main.addInitialProperty("camel.main.dumpRoutesLog", "false");
                        main.addInitialProperty("camel.main.dumpRoutesOutput", target);
                        // turn debug off as this can otherwise include source location in dump
                        main.addInitialProperty("camel.debug.enabled", "false");
                        main.addInitialProperty(CamelJBangConstants.TRANSFORM, "true");
                        main.addInitialProperty("camel.component.properties.ignoreMissingProperty", "true");
                        if (ignoreLoadingError) {
                            // turn off bean method validator if ignore loading error
                            main.addInitialProperty("camel.language.bean.validate", "false");
                        }
                    }
                };
                run.setCamelMain(getMain());
                run.files = List.of(name);
                run.setWorkDir(workDir);
                run.executionLimitOptions.maxSeconds = 1;
                int exit = run.runTransform(ignoreLoadingError);
                if (exit != 0) {
                    throw new CliException(exit, "Cannot load the routes of " + name);
                }
            }
            JsonObject jo = getJsonObject(output);
            if (jo == null) {
                throw CliException.failure("No routes dumped from " + name);
            }
            return jo;
        } finally {
            PathUtils.deleteDirectory(workDir);
        }
    }

    protected void printSource(List<Row> rows) {
        for (Row row : rows) {
            printer().println();
            if (!raw) {
                printer().printf("Source: %s%n", row.location);
                if (row.checksum != null) {
                    // the same as the checksum of the running route while the route is not changed
                    printer().printf("Checksum: %s%n", row.checksum);
                }
                if (row.errorHandler != null) {
                    // where the failures of the route go, and how often they are retried first (CAMEL-28482)
                    printer().printf("Error handler: %s%n", row.errorHandler);
                }
                printer().println("--------------------------------------------------------------------------------");
            }
            // the body types each step was reached with, as the running app has seen them, line up in a column after
            // the code (the message history records them, such as with camel run --dev)
            int width = 0;
            if (!raw && row.code.stream().anyMatch(code -> !bodyText(code).isEmpty())) {
                for (Code code : row.code) {
                    width = Math.max(width, StringHelper.padString(code.level).length() + clippedCode(code).length());
                }
            }
            for (int i = 0; i < row.code.size(); i++) {
                Code code = row.code.get(i);
                String c = clippedCode(code);
                String pad = StringHelper.padString(code.level);
                if (raw) {
                    printer().printf("%s%s%n", pad, c);
                } else {
                    String text = pad + c;
                    String body = width > 0 ? bodyText(code) : "";
                    if (!body.isEmpty()) {
                        text = String.format("%-" + width + "s   body: %s", text, body);
                    }
                    if (code.line != -1) {
                        printer().printf("%4d: %s%n", code.line, text);
                    } else {
                        printer().printf("      %s%n", text);
                    }
                }
            }
            printer().println();
        }
    }

    private static String clippedCode(Code code) {
        return StringHelper.limitLength(Jsoner.unescape(code.code), 90, " (clipped)");
    }

    /**
     * The body column of a step: its body types, and the data type the Kamelet it calls turns the body into
     * ({@code LinkedHashMap → json}, or {@code → json} before a message has reached it); empty when it has neither.
     */
    private static String bodyText(Code code) {
        return bodyText(code.bodyTypes, code.bodyKinds, code.bodyFormats, code.kameletInput);
    }

    static String bodyText(
            List<String> bodyTypes, List<String> bodyKinds, List<String> bodyFormats,
            Map<String, Object> in) {
        String types = bodyTypes != null && !bodyTypes.isEmpty() ? bodyTypes(bodyTypes, bodyKinds, bodyFormats) : "";
        if (in == null || in.get("dataType") == null) {
            return types;
        }
        Object takes = in.get("takesBody");
        String arrow = KameletInput.arrowText((String) in.get("dataType"), takes instanceof Boolean b ? b : null,
                (String) in.get("transformer"));
        return types.isEmpty() ? arrow : types + " " + arrow;
    }

    /**
     * The body types by their simple class names, such as {@code String | LinkedHashMap} for a step reached with a text
     * by some messages and with a Map by others, followed by the formats of the payloads from their Content-Type
     * ({@code byte[] · json}), and by the kinds when there is more than one:
     * {@code String | LinkedHashMap (payload and data)}, a step that needs attention.
     */
    static String bodyTypes(List<String> types, List<String> kinds, List<String> formats) {
        StringJoiner sj = new StringJoiner(" | ");
        for (String type : types) {
            sj.add(StringHelper.afterLast(type, ".", type));
        }
        String answer = sj.toString();
        if (formats != null && !formats.isEmpty()) {
            answer += " · " + String.join(" | ", formats);
        }
        if (kinds != null && kinds.size() > 1) {
            answer += " (" + String.join(", ", kinds.subList(0, kinds.size() - 1)) + " and " + kinds.get(kinds.size() - 1)
                      + ")";
        }
        return answer;
    }

    /**
     * Only the steps that have been reached with more than one body type or more than one format, and the routes that
     * have such steps: what is dynamic in the routes, or needs attention when the kinds differ (bodyKinds).
     */
    public static JsonObject onlyVaried(JsonObject jo) {
        JsonArray routes = new JsonArray();
        JsonArray all = jo.getCollection("routes");
        if (all != null) {
            for (Object o : all) {
                JsonObject route = (JsonObject) o;
                JsonArray code = new JsonArray();
                List<JsonObject> lines = route.getCollection("code");
                if (lines != null) {
                    for (JsonObject line : lines) {
                        List<String> types = line.getCollection("bodyTypes");
                        List<String> formats = line.getCollection("bodyFormats");
                        if (types != null && types.size() > 1 || formats != null && formats.size() > 1) {
                            code.add(line);
                        }
                    }
                }
                if (!code.isEmpty()) {
                    JsonObject copy = new JsonObject(route);
                    copy.put("code", code);
                    routes.add(copy);
                }
            }
        }
        JsonObject answer = new JsonObject(jo);
        answer.put("routes", routes);
        return answer;
    }

    public static String extractSourceName(String loc) {
        loc = stripSourceLocationLineNumber(loc);
        if (loc != null) {
            if (loc.contains(":")) {
                // strip prefix
                loc = loc.substring(loc.indexOf(':') + 1);
                // file based such as xml and yaml
                loc = FileUtil.stripPath(loc);
            }
        }
        return loc;
    }

    private static class Row {
        String location;
        String routeId;
        String checksum;
        String errorHandler;
        List<Code> code = new ArrayList<>();
        // the route as JSON, with the code of its steps as the text shows it
        JsonObject json;

        @Override
        public boolean equals(Object o) {
            if (this == o)
                return true;
            if (o == null || getClass() != o.getClass())
                return false;

            Row row = (Row) o;

            if (!Objects.equals(location, row.location))
                return false;
            return routeId.equals(row.routeId);
        }

        @Override
        public int hashCode() {
            return routeId.hashCode();
        }
    }

    private static class Code {
        int line;
        String type;
        String id;
        int level;
        String code;
        String description;
        List<String> bodyTypes;
        List<String> bodyKinds;
        List<String> bodyFormats;
        Map<String, Object> kameletInput;
    }
}
