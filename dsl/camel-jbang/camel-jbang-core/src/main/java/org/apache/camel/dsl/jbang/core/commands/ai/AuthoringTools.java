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

import java.io.BufferedReader;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.FileVisitOption;
import java.nio.file.FileVisitResult;
import java.nio.file.Files;
import java.nio.file.InvalidPathException;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.nio.file.SimpleFileVisitor;
import java.nio.file.attribute.BasicFileAttributes;
import java.time.Duration;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.Comparator;
import java.util.EnumSet;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Consumer;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

import org.apache.camel.catalog.CamelCatalog;
import org.apache.camel.catalog.DefaultCamelCatalog;
import org.apache.camel.dsl.jbang.assist.DeprecationChecks;
import org.apache.camel.dsl.jbang.assist.Diagnostic;
import org.apache.camel.dsl.jbang.assist.KameletDefinitions;
import org.apache.camel.dsl.jbang.assist.RouteOutline;
import org.apache.camel.dsl.jbang.assist.YamlLines;
import org.apache.camel.dsl.jbang.core.common.HeaderText;
import org.apache.camel.dsl.jbang.core.common.RuntimeHelper;
import org.apache.camel.dsl.jbang.run.common.LogFileReader;
import org.apache.camel.dsl.jbang.run.common.PreviousRun;
import org.apache.camel.tooling.model.ComponentModel;
import org.apache.camel.tooling.model.EipModel;
import org.apache.camel.util.json.JsonArray;
import org.apache.camel.util.json.JsonObject;
import org.apache.camel.util.json.Jsoner;

import static org.apache.camel.dsl.jbang.core.commands.ai.ToolDescriptor.tool;

/**
 * The neutral set of Camel authoring tools for AI agents, defined once and exposed by every Camel MCP server
 * ({@code camel mcp} and {@code camel tui --mcp}) under the same {@code camel_} names, so an agent gets the same Camel
 * through either door: catalog documentation with the URI rules and the simple syntax, source validation, reading and
 * writing the source files of a project, running an integration in dev mode and reading its log and errors, evaluating
 * an expression and diagnosing an error.
 * <p>
 * The tools are self-contained: a file tool takes the project {@code directory} as an argument (a server that has a
 * selected integration fills it in through {@link ToolContext#setDefaultDirectory}, see {@link #fileTarget}), and a
 * runtime tool takes the integration {@code name} (or uses the selected or the only running one). Writing a file is
 * validated first and refused when the content is invalid; confirming a write with a human is the job of the client or
 * of the TUI, not of these tools.
 */
public final class AuthoringTools {

    static final String NAME_DESC = "Integration name or pid (default: the selected one, or the only one running)";
    static final String VERSION_DESC = CatalogVersion.ARG_DESC;
    public static final String STUB_DESC
            = "Components to stub, such as http,sql; or remote for all";

    public static final String STUB_ANSWERS_DESC
            = "Folder of a recording: the stubs give its answers";

    public static final String EDITS_DESC
            = "Several changes to the file in one call, applied in order and written once, so it is never reloaded"
              + " half done, e.g. a to: direct:x and the route from direct:x:"
              + " [{\"find\": \"...\", \"replace\": \"...\"}, {\"find\": \"...\", \"replace\": \"...\"}]";
    static final String DIRECTORY_DESC = "Project directory with the source files (default: the selected integration's)";
    static final String DEFAULT_SOURCE_FILE = "routes.camel.yaml";
    // the arguments of camel_eval_expression for the message it is evaluated against, and how (CAMEL-26400)
    public static final String EVAL_HEADERS_DESC = HeaderText.DESC;
    public static final String EVAL_VARIABLES_DESC = "Exchange variables: a JSON object, or key=value lines";
    public static final String EVAL_PREDICATE_DESC = "Evaluate as a predicate (default: guessed for simple, else false)";
    public static final String EVAL_RESULT_TYPE_DESC
            = "Result class as resultType in a route, e.g. java.lang.String for an XPath string() or local-name()";
    public static final String EVAL_OPTIONS_DESC
            = "Options of the language as in a route, a JSON object, e.g. {\"namespace\": {\"o\": \"urn:x\"}} for xpath";

    /** Files listed and read by the file tools; more than that and a directory is not an integration's sources. */
    static final String FILE_PATH_DESC = "File path relative to the directory, e.g. src/main/resources/camel/foo.camel.yaml";
    private static final int MAX_FILES = 99;
    /** How many files a listing looks at before it stops; the route and configuration files are found among them. */
    static final int SCAN_LIMIT = 2000;
    static final int MAX_DEPTH = 8;
    /** Build output, tooling and VCS directories: never sources. */
    static final Set<String> SKIPPED_DIRS = Set.of(
            "target", "build", "out", "node_modules", ".git", ".mvn", ".idea", ".vscode", ".gradle", ".settings",
            ".camel-jbang");
    // the top-level entries of the YAML DSL: a file with only beans (beans.yaml) is loaded with the routes too, and a
    // model that did not see it among the route files took the beans it declares for missing
    private static final Pattern YAML_ROUTE = Pattern.compile(
            "(?m)^\\s*-\\s*(route|from|rest|routeTemplate|route-template|templatedRoute|templated-route"
                                                              + "|routeConfiguration|route-configuration|kamelet|beans"
                                                              + "|errorHandler|error-handler|onException|on-exception"
                                                              + "|intercept|interceptFrom|intercept-from"
                                                              + "|interceptSendToEndpoint|intercept-send-to-endpoint"
                                                              + "|onCompletion|on-completion)\\s*:");

    private AuthoringTools() {
    }

    /** Registers the authoring tools; called once by the {@link ToolRegistry}. */
    static void register(Consumer<ToolDescriptor> registry) {
        registry.accept(tool("camel_catalog_doc",
                "Catalog documentation of a component, data format, language, EIP, Kamelet, built-in bean or the Java API: description, options, Maven coordinates, the URI rules of a component; for simple its functions and operators. endpoint validates a URI. A full key such as camel.server.port lists its application.properties group. name=citrus-test is the Citrus YAML test DSL (test/*.citrus.it.yaml), docPage one of its actions, functions or validation matchers (docPage=functions, docPage=matchers:greaterThan), docPage=examples tests that work with the route they test; name=rest-dsl the Rest DSL pages of the user manual.")
                .param("name", "string",
                        "Name, e.g. kafka, json (a data format by its YAML name or artifact), simple, timer, choice, split, Exchange, rest-dsl, citrus-test",
                        false)
                .param("endpoint", "string", "Endpoint URI to check, e.g. kafka:orders?brokers=host:9092", false)
                .param("kind", "string",
                        "component, dataformat, language, eip, kamelet, bean or api (auto-detected; a bean is a built-in class such as StringAggregationStrategy, with how to declare and use it; api is the Java API to call from a bean or script before writing it: Exchange, Message, CamelContext, Registry, ProducerTemplate, Processor, AggregationStrategy, Predicate, Expression, TypeConverter, or the variables of groovy, js, python, java scripts)",
                        false)
                .param("includeOptions", "string",
                        "common (default: no deprecated or advanced), required, all or false", false)
                .param("includeHeaders", "boolean", "Include the message headers of a component (default false)", false)
                .param("includeDoc", "boolean", "Include the full AsciiDoc page (default false)", false)
                .param("docPage", "string", CatalogDocs.DOC_PAGE_DESC, false)
                .param("optionsFilter", "string", CatalogDocs.OPTIONS_FILTER_DESC, false)
                .param("limit", "integer", CatalogDocs.OPTIONS_LIMIT_DESC, false)
                .param("camelVersion", "string", VERSION_DESC, false)
                .core(true)
                .deterministic(true)
                // r32: three doc calls were each made 10 to 21 times with the same arguments; the write checks the
                // options, so writing is the next step (CAMEL-26875)
                .repeatHint("Go on with the options the earlier answer gave: write the file with camel_write_file, which"
                            + " checks the options against the catalog. When that answer was cut, it named the sections"
                            + " it left out: docPage=<section title> returns one of them.")
                .executor((ctx, args) -> {
                    String versionNote = applyVersion(ctx, args);
                    CamelCatalog catalog = ctx.catalog();
                    String docPage = args.get("docPage");
                    boolean readsDocs = (docPage != null && !docPage.isBlank()) || bool(args, "includeDoc", false);
                    if (readsDocs && !hasDocPages(ctx, catalog)) {
                        versionNote = noDocPagesNote(ctx, versionNote);
                        catalog = new DefaultCamelCatalog();
                    }
                    // the Kamelets of the release the project runs with (CAMEL-27762)
                    return withVersionNote(CatalogDocs.catalogDoc(catalog, args.get("name"), args.get("endpoint"),
                            args.get("kind"), args.get("optionsFilter"), args.get("includeOptions"),
                            bool(args, "includeHeaders", false), bool(args, "includeDoc", false),
                            args.get("docPage"), integer(args, "limit", -1),
                            KameletDefinitions.projectVersion(ctx.projectDirectory())),
                            versionNote).toJson();
                }));

        registry.accept(tool("camel_catalog_find",
                "Finds Camel components, data formats, languages, EIPs and Kamelets by a term that is not the exact name "
                                                   + "(protocol, product, alias), best match first. camel_catalog_doc then "
                                                   + "gives its options.")
                .param("term", "string", "e.g. mqtt, s3, csv, fan-out; omit to list Kamelets", false)
                .param("kind", "string",
                        "component, dataformat, language, eip, kamelet or bean (default: all); bean + an interface such as AggregationStrategy lists implementations",
                        false)
                .param("type", "string", "Kamelets only: source, sink or action", false)
                .param("limit", "integer", "Maximum matches (default 10, listing 50)", false)
                .param("camelVersion", "string", VERSION_DESC, false)
                .core(true)
                .deterministic(true)
                .repeatHint("Use a match from the earlier answer, or ask with another term; then write the file with"
                            + " camel_write_file.")
                .executor((ctx, args) -> {
                    String versionNote = applyVersion(ctx, args);
                    return withVersionNote(CatalogDocs.find(ctx.catalog(), args.get("term"), args.get("kind"),
                            integer(args, "limit", 0), KameletDefinitions.projectVersion(ctx.projectDirectory()),
                            args.get("type")),
                            versionNote).toJson();
                }));

        registry.accept(tool("camel_catalog_sample",
                "Get a sample before writing a building block for the first time or after a 'not defined in the schema' error. "
                                                     + "For multi-step outcomes, omit name for the recipe index, then use name=recipe:<id> for the complete recipe. "
                                                     + "Use named EIP, component, data format or language samples only for explicit building-block requests. "
                                                     + "With no kind, exact recipe IDs take precedence.")
                .param("name", "string",
                        "Omit for recipe index; use recipe:<id> for detail, or a name for an explicit building-block request.",
                        false)
                .param("kind", "string", "eip, component, dataformat or language; needed only when a name is in several "
                                         + "(avro, file)",
                        false)
                .param("limit", "integer", "Maximum samples to return (default 2, max 5)", false)
                .param("camelVersion", "string", VERSION_DESC, false)
                .core(true)
                .deterministic(true)
                // r32: a sample that does not exist asked for again and again in a Citrus test step, until the calls of
                // the step were spent and no test was written; the write checks the test and names the actions Citrus
                // has (CAMEL-26875)
                .repeatHint("Write the file now with camel_write_file: when the earlier answer had no sample, asking again"
                            + " gives none either. The write checks the file, and its answer says what to change (for a"
                            + " Citrus test: which actions it takes).")
                // "no sample for" is a miss, whose note gives this instead of the hint above (r34: told 8 times to ask
                // with other arguments, the model asked for the same missing sample each time)
                .missHint("Write the file now with camel_write_file: asking again gives no sample either. The write checks"
                          + " the file, and its answer says what to change (for a Citrus test: which actions it takes).")
                .executor((ctx, args) -> {
                    String note = applyVersion(ctx, args);
                    JsonObject answer;
                    if (!hasDocPages(ctx, ctx.catalog())) {
                        note = noDocPagesNote(ctx, note);
                        answer = CatalogSamples.sample(new DefaultCamelCatalog(), args.get("kind"),
                                args.get("name"), integer(args, "limit", CatalogSamples.DEFAULT_LIMIT));
                    } else {
                        answer = CatalogSamples.sample(ctx.catalog(), args.get("kind"), args.get("name"),
                                integer(args, "limit", CatalogSamples.DEFAULT_LIMIT));
                    }
                    if (answer.get("error") != null) {
                        return withVersionNote(answer, note).toJson();
                    }
                    Object markdown = answer.get("markdown");
                    if (markdown instanceof String markdownText) {
                        // the note first, where a model reads it before the samples
                        String text = note != null ? note + "\n\n" + markdownText : markdownText;
                        // Keep the shared renderer independent of CLI, TUI and MCP tool names. Add the next-call
                        // instructions here, where the AI authoring tool knows the available tool names.
                        if (answer.get("format") instanceof String) {
                            if (answer.get("id") instanceof String) {
                                return text
                                       + "\n\nCheck options with camel_catalog_doc for the components and EIPs above, "
                                       + "then validate the completed route with camel_validate_source using file=routes.camel.yaml "
                                       + "before writing or running it.";
                            }
                            if (answer.get("hint") != null) {
                                return text
                                       + "\n\nTo retrieve a complete recipe, call camel_catalog_sample with "
                                       + "name=recipe:<id> for the recipe whose problem best matches.";
                            }
                        }
                        return text;
                    }
                    return withVersionNote(answer, note).toJson();
                }));

        registry.accept(tool("camel_validate_source",
                "Validates Camel YAML/Java/XML DSL or .properties source without writing: schema (misspelled options), "
                                                      + "endpoint URIs, simple expressions, camel.* options. Use before "
                                                      + "writing it, or on a file (no content) to explain a reload error.")
                .param("directory", "string", DIRECTORY_DESC, false)
                .param("file", "string", "File name; its extension picks the checks", true)
                .param("content", "string", "The source to validate", false)
                .param("runtime", "string", "main or spring-boot (default: pom.xml)", false)
                .param("camelVersion", "string", VERSION_DESC, false)
                .core(true)
                // the same content gets the same answer: a model that validates it again and again is stuck
                // (CAMEL-25371). Not with a directory: the checks then read the other files, which a fix can change.
                .deterministicWhen("content", "directory")
                .repeatHint("Change the line the error names, then validate the changed content, or write it with"
                            + " camel_write_file.")
                .executor(versioned((ctx, args) -> {
                    String file = required(args, "file");
                    String content = args.get("content");
                    String directory = args.get("directory");
                    if (content == null) {
                        FileTarget target = fileTarget(ctx, directory, file, FileAccess.VALIDATE);
                        if (!Files.isRegularFile(target.path())) {
                            throw new ToolExecutionException(
                                    "No such file in the directory " + target.directory() + ": " + target.file()
                                                             + elsewhere(target, "; "));
                        }
                        return validate(ctx, target.directory(), target.file(), read(target.path()), args.get("runtime"))
                                .toJson();
                    }
                    checkFileName(file, FileAccess.VALIDATE);
                    // the content is checked on its own, and with the other files of the directory when one is given
                    Path dir = directory != null && !directory.isBlank() ? ctx.resolveDirectory(directory) : null;
                    JsonObject result = validate(ctx, dir, file, content, args.get("runtime"));
                    if (sameAsOnDisk(ctx, directory, file, content)) {
                        // a model that meant to change the file validates the old version: say so (CAMEL-25371)
                        result.put("sameAsFile", true);
                        result.put("note", "This content is the same as " + file + " on disk: if you meant to change"
                                           + " the file, that change is not in this content.");
                    }
                    return result.toJson();
                })));

        registry.accept(tool("camel_get_files",
                "The source files of a project directory, subdirectories included: without file the list, with "
                                                + "the route and configuration files named first (routeFiles, configFiles) "
                                                + "and, for a running integration, which file and line each route comes "
                                                + "from; with file (a path relative to the directory, as listed) its content.")
                .param("directory", "string", DIRECTORY_DESC, false)
                .param("file", "string", FILE_PATH_DESC + " to read; omitted lists the files", false)
                .param("offset", "integer", "First line (from 1)", false)
                .param("limit", "integer", "Lines to read (default " + READ_LINES + ")", false)
                .core(true)
                .executor((ctx, args) -> {
                    String file = args.get("file");
                    if (file != null && !file.isBlank()) {
                        FileTarget target = fileTarget(ctx, args.get("directory"), file, FileAccess.READ);
                        return readFile(target.directory(), target.file(), lineArg(args, "offset"), lineArg(args, "limit"))
                                .toJson();
                    }
                    Path dir = ctx.resolveDirectory(args.get("directory"));
                    JsonObject result = listFiles(dir);
                    if (ctx.hasProcess()) {
                        // the selected integration's routes, when they come from this directory
                        JsonObject status = ctx.readFullStatus();
                        JsonArray routes = routeSources(
                                status != null && status.get("routes") instanceof Collection<?> c ? c : null, dir);
                        if (routes.stream().anyMatch(r -> !((JsonObject) r).containsKey("missing"))) {
                            result.put("routes", routes);
                        }
                    }
                    return result.toJson();
                }));

        registry.accept(tool("camel_write_file",
                "Writes the complete content of a file in the project directory. YAML and .properties content is "
                                                 + "validated first; invalid content is not written and the errors are returned. "
                                                 + "An integration running in dev mode reloads the change, otherwise restart it "
                                                 + "with camel_control.")
                .param("directory", "string", DIRECTORY_DESC, false)
                .param("file", "string", FILE_PATH_DESC + " (subdirectories are created)", true)
                .param("content", "string", "The complete new content", true)
                .param("camelVersion", "string", VERSION_DESC, false)
                // it replaces the whole file; camel_edit_file changes only the text it was given to find
                .readOnly(false)
                .destructive(true)
                .core(true)
                .executor(versioned((ctx, args) -> {
                    FileTarget target = fileTarget(ctx, args.get("directory"), required(args, "file"), FileAccess.WRITE);
                    // always validated: a model given a switch turns it off (CAMEL-24897)
                    return writeFile(ctx, target.directory(), target.file(), required(args, "content"), true).toJson();
                })));

        registry.accept(tool("camel_edit_file",
                "Changes a file by replacing a snippet: the exact text to find (it must occur once) and what to "
                                                + "put there. Validated and reloaded as a write is. Use it to change an existing file, "
                                                + "camel_write_file for a new one. A change to several places of the file is given "
                                                + "at once in edits, so the file is written and reloaded once, not half done.")
                .param("directory", "string", DIRECTORY_DESC, false)
                .param("file", "string", FILE_PATH_DESC, true)
                .param("find", "string", "The lines to replace as they stand in the file; other indentation is fine "
                                         + "when the lines name one place (or use edits)",
                        false)
                .param("replace", "string", "The text to put there; empty removes it", false)
                .arrayParam("edits", EDITS_DESC, false, "find", "The lines to replace as they stand in the file",
                        "replace", "The text to put there; empty removes it")
                .param("camelVersion", "string", VERSION_DESC, false)
                .readOnly(false)
                .core(true)
                .executor(versioned((ctx, args) -> {
                    FileTarget target = fileTarget(ctx, args.get("directory"), required(args, "file"), FileAccess.EDIT);
                    return editFile(ctx, target.directory(), target.file(), args.get("find"),
                            args.get("replace") == null ? "" : args.get("replace"), args.get("edits")).toJson();
                })));

        registry.accept(tool("camel_run",
                "Starts an integration with camel run in a separate process, in dev mode by default (a changed or added file is reloaded). Returns the pid and log file; camel_get_log and camel_control follow it.")
                .param("directory", "string", "Project directory to run in", true)
                .param("files", "string", "Source files to run, comma-separated (default: the whole directory); not a"
                                          + " Citrus test, which camel test run runs",
                        false)
                .param("name", "string", "Integration name (default: from the first file)", false)
                .param("dev", "boolean", "Dev mode (default true)", false)
                .param("stub", "string", STUB_DESC, false)
                .param("stubAnswers", "string", STUB_ANSWERS_DESC, false)
                .readOnly(false)
                .executor((ctx, args) -> {
                    Path dir = ctx.resolveDirectory(args.get("directory"));
                    List<String> stub = stubArguments(args.get("stub"), args.get("stubAnswers"), dir);
                    List<String> files = new ArrayList<>();
                    String list = args.get("files");
                    if (list != null && !list.isBlank()) {
                        for (String f : list.split(",")) {
                            if (!f.isBlank()) {
                                files.add(f.trim());
                            }
                        }
                    }
                    JsonObject result = IntegrationLauncher.run(dir, files, args.get("name"), bool(args, "dev", true),
                            stub);
                    if (!stub.isEmpty() && "running".equals(result.getString("status"))) {
                        result.put("message", result.getString("message") + " It was not started with this stub: stop it"
                                              + " with camel_control stop, then call camel_run again.");
                    }
                    if ("failed".equals(result.getString("status"))) {
                        // a tool error (MCP isError), which still has the exit code and the output that tell why
                        throw new ToolExecutionException(result.toJson());
                    }
                    if (result.get("pid") instanceof Long pid) {
                        ctx.selectProcess(pid);
                    }
                    return result.toJson();
                }));

        registry.accept(tool("camel_test_run",
                "Runs a Citrus test (camel test run): passed or failed, the failed action, its error and cause, and"
                                               + " the log tail of the integration. The app of the directory is"
                                               + " stopped during a test that starts it.")
                .param("directory", "string", "Project directory", true)
                .param("file", "string", "Test file, such as test/orders.citrus.it.yaml", true)
                .param("timeout", "integer", "Seconds before the test is stopped (default 300)", false)
                .readOnly(false)
                .executor((ctx, args) -> {
                    FileTarget target = fileTarget(ctx, args.get("directory"), required(args, "file"), FileAccess.READ);
                    int timeout = integer(args, "timeout", (int) TestLauncher.DEFAULT_TIMEOUT.toSeconds());
                    if (timeout <= 0) {
                        throw new ToolExecutionException("timeout must be a number of seconds above 0");
                    }
                    return TestLauncher.run(target.directory(), target.file(), Duration.ofSeconds(timeout)).toJson();
                }));

        registry.accept(tool("camel_control",
                "Controls a running integration: stop (graceful), kill, restart (picks up edited files without dev "
                                              + "mode), reload (loads the routes again without a restart, e.g. after a changed "
                                              + "stylesheet), stop-routes, start-routes, reset-stats (clears statistics). "
                                              + "Never stop, kill or restart unless the "
                                              + "user asked for it.")
                .param("action", "string", "stop, kill, restart, reload, stop-routes, start-routes or reset-stats", true)
                .param("name", "string", NAME_DESC, false)
                .readOnly(false)
                .destructive(true)
                .core(true)
                .executor((ctx, args) -> {
                    selectProcess(ctx, args);
                    return IntegrationLauncher.control(ctx, required(args, "action"));
                }));

        registry.accept(tool("camel_get_log",
                "Recent log records of a running integration, newest first, with optional filtering; stack traces "
                                              + "only with details. An integration that is not running gets the log of "
                                              + "its previous run, such as one that failed to start.")
                .param("name", "string", NAME_DESC, false)
                .param("limit", "integer", "Maximum records to return (default 50)", false)
                .param("filter", "string", "Case-insensitive substring filter on the message", false)
                .param("level", "string", "Only this log level (INFO, WARN, ERROR, DEBUG, TRACE)", false)
                .param("details", "boolean", "Include the stack traces (default false)", false)
                .param("previous", "boolean",
                        "The log of the previous run, the last run of the integration that ended (default false)", false)
                .core(true)
                .executor((ctx, args) -> {
                    if (bool(args, "previous", false)) {
                        return previousLog(ctx, args, null).toJson();
                    }
                    RuntimeHelper.ProcessInfo p;
                    try {
                        p = selectProcess(ctx, args);
                    } catch (ToolExecutionException e) {
                        // not running: the log of its previous run tells why (CAMEL-25784)
                        return previousLog(ctx, args, e).toJson();
                    }
                    if (p == null && hasPreviousRun(ctx.pid())) {
                        // the process selected before is gone, such as one that died at startup
                        return previousLog(ctx, args, null).toJson();
                    }
                    String name = p != null ? p.name() : null;
                    return markLogBeforeLastReload(LogFileReader.read(ctx.pid(), name, integer(args, "limit", 50),
                            args.get("filter"), args.get("level"), bool(args, "details", false)), ctx.pid(), name)
                            .toJson();
                }));

        registry.accept(tool("camel_get_errors",
                "The failed exchanges of a running integration: routeId, exchangeId, exception with stack trace, "
                                                 + "body and headers. For an integration that is not running, it says "
                                                 + "how its previous run ended.")
                .param("name", "string", NAME_DESC, false)
                .core(true)
                .executor((ctx, args) -> {
                    RuntimeHelper.ProcessInfo p;
                    try {
                        p = selectProcess(ctx, args);
                    } catch (ToolExecutionException e) {
                        // not running: how its previous run ended tells why (CAMEL-25784)
                        throw notRunning(ctx, args, e);
                    }
                    if (p == null && hasPreviousRun(ctx.pid())) {
                        throw notRunning(ctx, args, new ToolExecutionException("pid " + ctx.pid() + " is not running"));
                    }
                    JsonObject errors = ctx.readErrorFile();
                    return errors != null
                            ? markBeforeLastReload(unescapeBodies(errors), ctx.pid(), p != null ? p.name() : null).toJson()
                            : "No errors captured.";
                }));

        registry.accept(tool("camel_eval_expression",
                "Evaluates an expression: in the running integration when there is one, else locally, in any "
                                                      + "language (jsonpath, jq, xpath, groovy: downloaded when needed). "
                                                      + "Returns the value and its Java class (true/false for a predicate) or "
                                                      + "the syntax error, so check an expression before answering or writing it.")
                .param("expression", "string", "e.g. ${random(1,10)} or ${body} ?: 'none'", true)
                .param("language", "string", "simple (default), jsonpath, xpath, jq", false)
                .param("body", "string", "Message body", false)
                .param("name", "string", NAME_DESC, false)
                .param("headers", "string", EVAL_HEADERS_DESC, false)
                .param("variables", "string", EVAL_VARIABLES_DESC, false)
                .param("predicate", "boolean", EVAL_PREDICATE_DESC, false)
                .param("resultType", "string", EVAL_RESULT_TYPE_DESC, false)
                .param("options", "string", EVAL_OPTIONS_DESC, false)
                .core(true)
                // the same expression on the same message gets the same answer, unless it reads the clock, a random
                // value or the integration: a model that evaluates it again and again is stuck
                .deterministicIf(ExpressionEvaluator::sameAnswer)
                .repeatHint("Change the expression or the message (body, headers, variables) to learn something new.")
                // an evaluation that fails, counted when it fails the same way each time (CAMEL-28804)
                .missHint("Change the expression or the message (body, headers, variables) as the error says.")
                .executor((ctx, args) -> {
                    String expression = required(args, "expression");
                    Map<String, Object> headers = ExpressionEvaluator.parseValues("headers", args.get("headers"));
                    Map<String, Object> variables = ExpressionEvaluator.parseValues("variables", args.get("variables"));
                    Map<String, Object> options = ExpressionEvaluator.parseValues("options", args.get("options"));
                    Boolean predicate = booleanArgument("predicate", args.get("predicate"));
                    String name = args.get("name");
                    if (name != null && !name.isBlank()) {
                        ctx.selectProcess(name);
                    } else {
                        ctx.selectSingleProcessIfNone();
                    }
                    return ExpressionEvaluator.evaluate(ctx, new ExpressionEvaluator.Request(
                            args.get("language"),
                            expression, args.get("body"), headers, variables, predicate,
                            args.get("resultType"), options)).toJson();
                }));

        registry.accept(tool("camel_eval_dataformat",
                "Tries a data format on a sample body, as marshal or unmarshal in a route: in the running integration "
                                                      + "when there is one, else locally (downloaded when needed). Returns the "
                                                      + "output, its Java class and the shape of a Map or List, or the error. "
                                                      + "An expression or script: camel_eval_expression.")
                .param("dataFormat", "string", "Name as in a route, e.g. json, csv, jacksonXml, base64", true)
                .param("body", "string", "Sample body: text to unmarshal, or JSON of the data to marshal", true)
                .param("direction", "string", "unmarshal (default) or marshal", false)
                .param("options", "string", "Options of the data format as in a route, a JSON object", false)
                .param("name", "string", NAME_DESC, false)
                .deterministicIf(args -> true)
                .repeatHint("Change the data format, its options or the body to learn something new.")
                .missHint("Change the data format, its options or the body as the error says.")
                .executor((ctx, args) -> {
                    String dataFormat = required(args, "dataFormat");
                    String direction = args.get("direction");
                    if (direction != null && !direction.isBlank()
                            && !"marshal".equals(direction.strip()) && !"unmarshal".equals(direction.strip())) {
                        throw new ToolExecutionException("direction is marshal or unmarshal, not " + direction);
                    }
                    Map<String, Object> options = ExpressionEvaluator.parseValues("options", args.get("options"));
                    String name = args.get("name");
                    if (name != null && !name.isBlank()) {
                        ctx.selectProcess(name);
                    } else {
                        ctx.selectSingleProcessIfNone();
                    }
                    return DataFormatEvaluator.evaluate(ctx, new DataFormatEvaluator.Request(
                            dataFormat, direction != null && "marshal".equals(direction.strip()),
                            required(args, "body"), options)).toJson();
                }));

        registry.accept(tool("camel_dependency_for_class",
                "Which Maven dependency provides a class, and how to declare it: the known dependencies camel run "
                                                           + "downloads by itself (nothing to declare there), a Camel component's "
                                                           + "artifact per runtime, or with mavenCentral=true a Maven Central search "
                                                           + "by class name (a guess, marked as such). Answers camel.jbang.dependencies, "
                                                           + "--dep, and the pom.xml dependency for Camel Main, Spring Boot and Quarkus.")
                .param("className", "string", "Fully qualified class name, e.g. org.postgresql.ds.PGSimpleDataSource",
                        true)
                .param("runtime", "string", "main, spring-boot or quarkus (default: all three pom forms)", false)
                .param("mavenCentral", "boolean",
                        "Search Maven Central when the class is not in the known dependencies (default false; needs network, can take up to 40 s)",
                        false)
                .param("camelVersion", "string", VERSION_DESC, false)
                .executor(versioned((ctx, args) -> {
                    return DependencyLookup.lookup(ctx, required(args, "className"), args.get("runtime"),
                            bool(args, "mavenCentral", false));
                })));
        registry.accept(tool("camel_project_overview",
                "Overview of a project's integrations from their sources: routes, entry points, "
                                                       + "links, external systems, findings, purpose, run history (running), ai* "
                                                       + "fields from " + IntegrationSummary.FILE_NAME
                                                       + ". With content: that route's steps, components, EIPs.")
                .param("directory", "string", DIRECTORY_DESC, false)
                .param("content", "string", "Route source to describe, not the directory", false)
                .param("file", "string", "Extension picks the DSL", false)
                .param("camelVersion", "string", VERSION_DESC, false)
                .executor(versioned((ctx, args) -> {
                    String content = args.get("content");
                    if (content != null && !content.isBlank()) {
                        return describeRoute(ctx, args.get("file"), content).toJson();
                    }
                    Path dir = ctx.resolveDirectory(args.get("directory"));
                    ProjectOverview.Overview overview = ProjectOverview.analyze(dir, ctx.catalog());
                    IntegrationSummary.Summary summary = IntegrationSummary.read(dir);
                    JsonObject result = ProjectOverview.toJson(overview, summary);
                    // what it does in the words of its author, and what has happened when it runs (CAMEL-26700)
                    About.Model about = About.of(dir, overview);
                    if (about.purpose() != null) {
                        result.put("purpose", about.purpose());
                        result.put("purposeFrom", about.purposeFrom());
                    }
                    JsonObject running = AboutReport.running(dir, overview, about);
                    if (running != null) {
                        result.put("running", running);
                    }
                    if (summary == null || !overview.fingerprint().equals(summary.fingerprint())) {
                        result.put("hint", "To explain the project, write the overview, capabilities, the missing"
                                           + " descriptions and labels for the decisions with camel_save_project_summary");
                    }
                    return result.toJson();
                })));

        registry.accept(tool("camel_save_project_summary",
                "Saves your explanation of a project (call camel_project_overview first) into its "
                                                           + IntegrationSummary.FILE_NAME
                                                           + ", marked AI-assisted beside the facts. Omitted parts are kept.")
                .param("directory", "string", DIRECTORY_DESC, false)
                .param("overview", "string", "2-4 sentences on what the project does", false)
                .param("capabilities", "string", "Lines of: name: route ids | one sentence", false)
                .param("descriptions", "string", "Lines of: route id: short label | one sentence, for routes without them",
                        false)
                .param("utility", "string", "Route ids of plumbing (logging, dead letter, retries), comma separated",
                        false)
                .param("steps", "string", "Lines of: route id / decision path: short label | why, for the decisions of"
                                          + " the routes",
                        false)
                .param("model", "string", "Your model name", false)
                .param("camelVersion", "string", VERSION_DESC, false)
                .readOnly(false)
                .executor(versioned((ctx, args) -> {
                    Path dir = ctx.resolveDirectory(args.get("directory"));
                    SummaryUpdate update = summaryUpdate(dir, ctx, args);
                    Path summary = dir.resolve(IntegrationSummary.FILE_NAME);
                    // asked like any other write where a client asks (camel ask, CAMEL-25676)
                    if (ctx.confirmer() != null && !ctx.confirm(ToolConfirms.write(shownPath(ctx, summary),
                            Files.exists(summary) ? read(summary) : null, update.content()))) {
                        return rejectedWrite(IntegrationSummary.FILE_NAME).toJson();
                    }
                    try {
                        Files.writeString(summary, update.content(), StandardCharsets.UTF_8);
                    } catch (IOException e) {
                        throw new ToolExecutionException(
                                "Cannot write " + IntegrationSummary.FILE_NAME + ": " + e.getMessage());
                    }
                    return update.result().toJson();
                })));
    }

    /** The new content of a summary file and what the tool answers about it. */
    public record SummaryUpdate(String content, JsonObject result) {
    }

    /**
     * What {@code camel_save_project_summary} writes: the AI content from the arguments merged over the file's, with
     * the facts of the project as they are now. Shared with the TUI, which writes it through its confirm dialog.
     */
    public static SummaryUpdate summaryUpdate(Path dir, ToolContext ctx, Map<String, String> args) {
        ProjectOverview.Overview overview = ProjectOverview.analyze(dir, ctx.catalog());
        String answer = "OVERVIEW:\n" + nonNull(args.get("overview")) + "\nCAPABILITIES:\n"
                        + bulleted(args.get("capabilities")) + "\nUTILITY:\n" + bulleted(commaLines(args.get("utility")))
                        + "\nDESCRIPTIONS:\n" + bulleted(args.get("descriptions"))
                        + "\nSTEPS:\n" + bulleted(args.get("steps"));
        IntegrationSummary.AiContent fresh = IntegrationSummary.parseAnswer(answer, overview);
        if (fresh.isEmpty()) {
            throw new ToolExecutionException(
                    "Nothing to save: give overview, capabilities, descriptions (of routes without one) or steps,"
                                             + " by the route ids and decision paths camel_project_overview lists");
        }
        IntegrationSummary.Summary previous = IntegrationSummary.read(dir);
        IntegrationSummary.AiContent merged
                = IntegrationSummary.merge(overview, previous != null ? previous.ai() : null, fresh);
        String model = args.get("model") != null && !args.get("model").isBlank() ? args.get("model")
                : previous != null ? previous.model() : null;
        String content = IntegrationSummary.render(overview, merged, overview.fingerprint(), model, null);
        JsonObject result = new JsonObject();
        result.put("file", IntegrationSummary.FILE_NAME);
        result.put("directory", dir.toString());
        result.put("overview", fresh.overview() != null);
        result.put("capabilities", fresh.capabilities().size());
        result.put("descriptions", fresh.descriptions().size());
        result.put("notes", fresh.notes().size());
        result.put("utility", fresh.utility().size());
        result.put("steps", fresh.steps().size());
        int given = countLines(args.get("descriptions"));
        if (given > Math.max(fresh.descriptions().size(), fresh.notes().size())) {
            result.put("message", "Some descriptions were dropped: only routes without a description or note in the"
                                  + " source, by their ids, are kept");
        }
        return new SummaryUpdate(content, result);
    }

    private static String nonNull(String s) {
        return s == null ? "" : s;
    }

    /** Lines as list items, so the answer parser reads them whether or not the model wrote the dashes. */
    private static String bulleted(String lines) {
        if (lines == null || lines.isBlank()) {
            return "";
        }
        StringBuilder sb = new StringBuilder();
        for (String line : lines.split("\\R")) {
            String t = line.strip();
            if (!t.isEmpty()) {
                sb.append(t.startsWith("-") || t.startsWith("*") ? t : "- " + t).append('\n');
            }
        }
        return sb.toString();
    }

    /** Where the shape of a Kamelet file is explained, said where an agent gets one wrong (CAMEL-25283). */
    static final String KAMELET_GUIDE = "How to write a Kamelet (the file, and the source, sink and action kinds): "
                                        + "camel_catalog_doc name=kamelet docPage=custom";

    private static void putKameletGuide(JsonObject result, String file, List<String> errors) {
        String name = file != null ? file.toLowerCase(Locale.ROOT) : "";
        if (!errors.isEmpty() && (name.endsWith(".kamelet.yaml") || name.endsWith(".kamelet.yml"))) {
            result.put("guide", KAMELET_GUIDE);
        }
    }

    private static String commaLines(String list) {
        return list == null ? null : list.replace(',', '\n');
    }

    private static int countLines(String lines) {
        return lines == null ? 0 : (int) lines.lines().filter(l -> !l.isBlank()).count();
    }

    // ---- shared logic, also used by the TUI over its own selection ----

    /** Validates source content for the context's Camel version, as {@code camel_validate_source} answers it. */
    public static JsonObject validate(ToolContext ctx, String file, String content) {
        return validate(ctx, null, file, content);
    }

    /** As {@link #validate(ToolContext, String, String)}, with the directory for the bean reference check. */
    public static JsonObject validate(ToolContext ctx, Path dir, String file, String content) {
        return validate(ctx, dir, file, content, null);
    }

    /** As {@link #validate(ToolContext, Path, String, String)}, for the runtime given in place of that of the pom. */
    private static JsonObject validate(ToolContext ctx, Path dir, String file, String content, String runtime) {
        if (!SourceValidator.isValidatableFile(file)) {
            throw new ToolExecutionException(
                    "No validation for " + file + ": YAML routes, .properties, .java, .xsl and .xml files are validated");
        }
        // only the options of a .properties file differ by runtime: do not read the pom for the other sources
        boolean properties = file.toLowerCase(Locale.ROOT).endsWith(".properties");
        boolean springBoot = properties
                && (runtime != null && !runtime.isBlank()
                        ? "spring-boot".equalsIgnoreCase(runtime.trim()) : ctx.isSpringBoot(dir));
        // a .properties file: its problems and what the check covered, from one pass over its lines
        SourceValidator.PropertiesReport report = properties
                ? SourceValidator.propertiesReport(content, ctx.catalog(), ctx.propertyLineValidator(), springBoot)
                : null;
        List<String> errors = report != null
                ? report.problems()
                : SourceValidator.validate(file, content, ctx.catalog(), ctx.propertyLineValidator(), dir, null, true,
                        false);
        JsonObject result = new JsonObject();
        result.put("valid", errors.isEmpty());
        result.put("file", file);
        result.put("errors", new JsonArray(errors));
        putKameletGuide(result, file, errors);
        putFileNotes(result, file, content);
        putDeprecationNotes(result, dir, file, content, ctx.catalog());
        putCitrusVariableNotes(result, dir, file, content);
        // the problems whose fix is certain, as edits an agent can apply (camel_edit_file find/replace)
        JsonArray fixes = new JsonArray();
        String[] lines = content.split("\n", -1);
        List<String> problems = new ArrayList<>(errors);
        if (result.get("notes") instanceof JsonArray notes) {
            for (Object note : notes) {
                problems.add(String.valueOf(note));
            }
        }
        for (String error : problems) {
            int line = lineOf(error);
            QuickFixes.Fix fix = line > 0 && line <= lines.length ? QuickFixes.fixFor(error, lines[line - 1]) : null;
            if (fix != null) {
                JsonObject jo = new JsonObject();
                jo.put("line", line);
                String find = fix.oldText();
                if (fix.removesLine()) {
                    // the line goes with its line break, and the key above it when it was its only item
                    int[] range = QuickFixes.linesToRemove(List.of(lines), line - 1);
                    find = String.join("\n", List.of(lines).subList(range[0], range[1] + 1))
                           + (range[1] + 1 < lines.length ? "\n" : "");
                }
                jo.put("find", find);
                jo.put("replace", fix.newText());
                jo.put("fix", fix.label());
                fixes.add(jo);
            }
        }
        if (!fixes.isEmpty()) {
            result.put("fixes", fixes);
        }
        if (report != null) {
            putPropertiesReport(result, report);
        }
        if (RouteAssist.supports(file, content)) {
            // the parts of a Java or XML route the parser could not read, so the checks did not see (CAMEL-25208)
            JsonArray notChecked = new JsonArray();
            for (Diagnostic d : RouteAssist.diagnostics(file, content, ctx.catalog(), null,
                    RouteAssist.javaSources(dir), false)) {
                if (d.severity() == Diagnostic.Severity.INFO) {
                    notChecked.add(d.format());
                }
            }
            if (!notChecked.isEmpty()) {
                result.put("notChecked", notChecked);
            }
        }
        String start = startNote(dir, file, content);
        if (!errors.isEmpty()) {
            // a Citrus test with problems: the example of a test that works for a route of its kind (CAMEL-27523)
            String example = SourceValidator.isCitrusTest(file) ? CitrusTestExamples.exampleNote(content, dir, file) : "";
            result.put("message", errors.size() + " problem(s) found; fix them before writing the file"
                                  + (start.isEmpty() && example.isEmpty() ? "" : "." + start + example));
        } else if (SourceValidator.isCitrusTest(file)) {
            result.put("message", (CitrusTestChecks.hasSchema() ? "The test is valid. " : "The YAML is valid. ")
                                  + citrusTestNote(file) + start);
        } else {
            result.put("message", "The source is valid");
        }
        return result;
    }

    /** The file name of route content given without one: its extension picks the DSL. */
    private static String defaultRouteName(String content) {
        String extension = RouteComponents.extension(null, content);
        return "yaml".equals(extension) ? "route.camel.yaml" : "route." + extension;
    }

    /** The routes of a source given as content, with the components and EIPs they use. */
    private static JsonObject describeRoute(ToolContext ctx, String file, String content) {
        // a file without a known extension (file=xml, say) gives no DSL: the content does
        String name = file == null || file.isBlank() || !file.trim().toLowerCase(Locale.ROOT).matches(".*\\.(ya?ml|xml|java)")
                ? defaultRouteName(content) : file.trim();
        CamelCatalog catalog = ctx.catalog();
        JsonArray routes = new JsonArray();
        JsonArray steps = null;
        Set<String> types = new LinkedHashSet<>();
        for (RouteOutline.NodeEntry node : RouteOutline.of(name, name, content, null, catalog)) {
            if (node.indent() == 0) {
                JsonObject route = new JsonObject();
                if (node.routeId() != null) {
                    route.put("routeId", node.routeId());
                }
                route.put("from", node.label());
                steps = new JsonArray();
                route.put("steps", steps);
                routes.add(route);
            } else if (steps != null) {
                JsonObject step = new JsonObject();
                step.put("type", node.type());
                step.put("label", node.label());
                step.put("depth", node.indent());
                steps.add(step);
                types.add(node.type());
            }
        }
        if (routes.isEmpty()) {
            throw new ToolExecutionException(
                    "No route found in the content: pass YAML, XML or Java route source, with file naming its extension");
        }
        JsonArray components = new JsonArray();
        String extension = name.substring(name.lastIndexOf('.') + 1);
        for (String component : RouteComponents.of(content, extension, catalog)) {
            ComponentModel model = catalog.componentModel(component);
            if (model != null) {
                components.add(named(component, model.getTitle(), model.getDescription()));
            }
        }
        JsonArray eips = new JsonArray();
        for (String type : types) {
            EipModel model = catalog.eipModel(type);
            if (model != null) {
                eips.add(named(type, model.getTitle(), model.getDescription()));
            }
        }
        JsonObject result = new JsonObject();
        result.put("file", name);
        result.put("routes", routes);
        result.put("components", components);
        result.put("eips", eips);
        return result;
    }

    private static JsonObject named(String name, String title, String description) {
        JsonObject answer = new JsonObject();
        answer.put("name", name);
        answer.put("title", title);
        answer.put("description", description);
        return answer;
    }

    /** What of a .properties file was checked, so that "valid" is not read as "every line was checked". */
    private static void putPropertiesReport(JsonObject result, SourceValidator.PropertiesReport report) {
        if (!report.notChecked().isEmpty()) {
            result.put("notChecked", new JsonArray(report.notChecked()));
        }
        if (!report.notes().isEmpty()) {
            JsonArray notes = result.get("notes") instanceof JsonArray existing ? existing : new JsonArray();
            notes.addAll(report.notes());
            result.put("notes", notes);
        }
        JsonObject summary = new JsonObject();
        summary.put("total", report.total());
        summary.put("valid", report.valid());
        summary.put("errors", report.errors());
        summary.put("warnings", report.warnings());
        summary.put("unchecked", report.unchecked());
        result.put("summary", summary);
    }

    /**
     * What is said of a Citrus test that calls the integration but does not start it, with a space before it, or
     * nothing: no test a local model wrote for test-citrus-orders of the local-model benchmark started the integration,
     * and camel test run runs only the test. And of a test that checks nothing, which passes whatever the integration
     * does (CAMEL-27521).
     */
    private static String startNote(Path dir, String file, String content) {
        if (!SourceValidator.isCitrusTest(file)) {
            return "";
        }
        List<String> notes = new ArrayList<>();
        for (String note : List.of(CitrusTestChecks.startNote(content, dir, file),
                CitrusTestChecks.checksNothingNote(content), CitrusTestChecks.infraRunningNote(content))) {
            if (!note.isEmpty()) {
                notes.add(note);
            }
        }
        return notes.isEmpty() ? "" : " " + String.join("\n", notes);
    }

    /**
     * What the tools say of a Citrus test: it is not a route, so it is checked against the test schema of Citrus (or
     * for its YAML syntax only, when the schema cannot be had), and there is no reload to wait for or to report (camel
     * run --dev --source-dir loads no routes from it); camel test run runs it.
     */
    static String citrusTestNote(String file) {
        String checked = CitrusTestChecks.hasSchema()
                ? "it is checked against the test schema of Citrus " + CitrusTestChecks.version()
                : "only its YAML syntax is checked, as the test schema of Citrus " + CitrusTestChecks.version()
                  + " could not be loaded (" + CitrusTestChecks.schemaProblem() + ")";
        return "A Citrus test is not a route: " + checked + ", and no integration loads it. Run it with camel test run "
               + file + " in the project directory.";
    }

    /** The line of a validation message, "Line N: ...", or 0. */
    private static int lineOf(String error) {
        if (error == null || !error.startsWith("Line ")) {
            return 0;
        }
        int colon = error.indexOf(':');
        try {
            return colon > 5 ? Integer.parseInt(error.substring(5, colon).trim()) : 0;
        } catch (NumberFormatException e) {
            return 0;
        }
    }

    /** How long a write waits for the running integration's reload record before answering without it. */
    static final long RELOAD_WAIT_MILLIS = 8000;
    /** How long a write waits after the reload for the first output of the routes (CAMEL-25513). */
    static final long OUTPUT_WAIT_MILLIS = 3000;

    /** How many lines of the file are handed back on either side of the place an edit was aiming at. */
    private static final int EDIT_WINDOW_LINES = 20;

    /**
     * Replaces one snippet of a file and writes the result through {@link #writeFile}, so a change to an existing file
     * does not rewrite every line of it: a model that re-emits a whole file corrupts the lines it did not mean to touch
     * (CAMEL-24909). The snippet must occur exactly once; the answer says what was replaced.
     */
    public static JsonObject editFile(ToolContext ctx, Path dir, String file, String find, String replace) {
        return editFile(ctx, dir, file, find, replace, null);
    }

    /** As {@link #editFile(ToolContext, Path, String, String, String)} with several edits, written once. */
    public static JsonObject editFile(ToolContext ctx, Path dir, String file, String find, String replace, String edits) {
        JsonObject edit = editedContent(dir, file, find, replace, edits);
        String content = edit.getString("content");
        if (content == null) {
            return edit; // not-found or ambiguous: the answer says what to do instead
        }
        Path refusedKey = resolveFile(dir, file).toAbsolutePath().normalize();
        Refused refusedBefore = LAST_REFUSED.get(refusedKey);
        JsonObject result = writeFile(ctx, dir, file, content, true);
        if ("invalid".equals(result.getString("status")) && edit.get("matchedLines") != null) {
            // CAMEL-25532: a match to the closest lines stands only when its result is valid. After a refused edit the
            // next text to find is often the model's own replacement, which the file never got: matched to the closest
            // lines it is refused again, and the model goes on editing a file that exists only in its memory. The
            // answer of an exact match, not found with the lines the file has there, puts it back in step with the file
            JsonObject exact = editedContent(dir, file, find, replace, edits, false);
            if (exact.getString("content") == null) {
                if (refusedBefore != null) {
                    LAST_REFUSED.put(refusedKey, refusedBefore);
                } else {
                    LAST_REFUSED.remove(refusedKey);
                }
                return exact;
            }
        }
        if ("unchanged".equals(result.getString("status"))) {
            result.put("message", "The edit leaves the file as it is (the replacement gives the text the file already"
                                  + " has), so nothing was written and nothing reloads. "
                                  + (SourceValidator.isCitrusTest(file)
                                          ? citrusTestNote(file)
                                          : "To change what the route does, change the text; camel_get_log and"
                                            + " camel_get_errors show what the current version does."));
        } else if (!"invalid".equals(result.getString("status"))) {
            result.put("status", "edited");
            if (edit.get("matchedLines") instanceof JsonArray matched) {
                result.put("matchedLines", matched);
                result.put("message", "The text to find was not in the file as given; it was matched to the closest"
                                      + " lines of the file (" + String.join(", ", matched.stream().map(String::valueOf)
                                              .toList())
                                      + "), and the lines you changed were changed there. Where the file has other text"
                                      + " in lines you did not change, it was kept. " + result.getString("message"));
            }
            result.put("editedAtLine", edit.getInteger("editedAtLine"));
            result.put("replacedLines", edit.getInteger("replacedLines"));
            if (edit.get("edits") != null) {
                result.put("edits", edit.get("edits"));
                result.put("editedAtLines", edit.get("editedAtLines"));
            }
        } else if (result.get("repeated") != null) {
            result.put("message", "The file was not changed: the edit gives the same content as your last attempt,"
                                  + " refused " + result.getInteger("repeated") + " times now for the same problems."
                                  + " Change what the errors say; where an error shows the lines to write, copy them.");
        } else {
            result.put("message", "The file was not changed: the result has validation errors. Fix them and call"
                                  + " camel_edit_file again." + startNote(dir, file, content));
        }
        if ("invalid".equals(result.getString("status")) && result.get("repairable") instanceof JsonArray repairable) {
            result.put("message", result.getString("message") + " "
                                  + repairableNote(repairable.stream().map(String::valueOf).toList()));
        }
        return result;
    }

    /**
     * The content of the file with the snippet replaced, in {@code content}, with the line it changed and how many
     * lines it replaced; or the answer of a miss (not-found, with the nearest lines) or of an ambiguous snippet. The
     * TUI writes that content itself, so an edit is confirmed and replayed in the editor like a write.
     */
    public static JsonObject editedContent(Path dir, String file, String find, String replace) {
        return editedContent(dir, file, find, replace, null);
    }

    /**
     * As {@link #editedContent(Path, String, String, String)} for several snippets of one file: find/replace (when
     * given) and then each edit of {@code edits} (a JSON list of find and replace) are applied in order to the content,
     * so the file is written, and an integration in dev mode reloaded, once. A change made in two calls is reloaded
     * half done in between: a route that sends to a direct endpoint whose route the next call adds waits for it, and is
     * cut off by that reload (CAMEL-25501). All or nothing: the answer of the first edit that misses, saying which one,
     * and the file is not changed.
     */
    public static JsonObject editedContent(Path dir, String file, String find, String replace, String edits) {
        return editedContent(dir, file, find, replace, edits, true);
    }

    /**
     * As {@link #editedContent(Path, String, String, String, String)}; {@code closest} says whether a snippet that is
     * not in the file may be matched to its closest lines (CAMEL-25532).
     */
    static JsonObject editedContent(Path dir, String file, String find, String replace, String edits, boolean closest) {
        Path path = resolveFile(dir, file);
        if (!Files.isRegularFile(path)) {
            String elsewhere = elsewhere(dir, path, "");
            // a file of that name in a subdirectory is the one to change: a whole new file would be a second copy
            throw new ToolExecutionException(
                    file + " does not exist" + (!elsewhere.isEmpty()
                            ? ", but " + elsewhere + " (camel_write_file writes a new file)"
                            : ": write the whole file with camel_write_file"));
        }
        List<String[]> all = new ArrayList<>();
        if (find != null && !find.isEmpty()) {
            all.add(new String[] { find, replace == null ? "" : replace });
        }
        all.addAll(parseEdits(edits));
        if (all.isEmpty()) {
            throw new ToolExecutionException(
                    "find is required: the text to replace, as it stands in the file (or"
                                             + " edits, a list of find and replace for several places)");
        }
        String content;
        try {
            content = Files.readString(path, StandardCharsets.UTF_8);
        } catch (IOException e) {
            throw new ToolExecutionException("Failed to read " + path + ": " + e.getMessage());
        }
        String original = content;
        JsonObject result = null;
        JsonArray lines = new JsonArray();
        JsonArray matched = new JsonArray();
        int replaced = 0;
        for (int i = 0; i < all.size(); i++) {
            JsonObject one = editedSnippet(file, content, all.get(i)[0], all.get(i)[1], closest);
            if (one.getString("content") == null) {
                if (all.size() > 1) {
                    if (i > 0) {
                        // nothing is written, so the window shows the file as it is: a window with the edits before
                        // made in it was read as those edits written, and only the one that missed was sent again
                        // (r21 of the local-model benchmark)
                        JsonObject asItIs = editedSnippet(file, original, all.get(i)[0], all.get(i)[1], closest);
                        if (asItIs.getString("content") == null && asItIs.get("fileWindow") != null) {
                            one = asItIs;
                        }
                    }
                    one.put("edit", i + 1);
                    one.put("edits", all.size());
                    String earlier = i == 1 ? "edit 1, which matched" : "edits 1 to " + i + ", which matched";
                    one.put("message", "Edit " + (i + 1) + " of " + all.size() + ": " + one.getString("message")
                                       + ". None of the edits was written, so the file is unchanged"
                                       + (i > 0
                                               ? ", also not " + earlier + ": send all " + all.size() + " edits again in"
                                                 + " one call, the text to find of each copied from the file as it is"
                                                 + " (fileWindow)."
                                               : "."));
                }
                return one;
            }
            content = one.getString("content");
            lines.add(one.getInteger("editedAtLine"));
            replaced += one.getInteger("replacedLines");
            if (one.get("matchedLines") != null) {
                matched.add((all.size() > 1 ? "edit " + (i + 1) + ": " : "") + "lines " + one.getString("matchedLines"));
            }
            if (result == null) {
                result = one;
            }
        }
        if (!matched.isEmpty()) {
            result.put("matchedLines", matched);
        }
        result.put("content", content);
        result.put("replacedLines", replaced);
        if (all.size() > 1) {
            result.put("edits", all.size());
            result.put("editedAtLines", lines);
        }
        return result;
    }

    /** The edits argument: a JSON list of objects with find and replace (or that list as a JSON string). */
    static List<String[]> parseEdits(String edits) {
        List<String[]> answer = new ArrayList<>();
        if (edits == null || edits.isBlank()) {
            return answer;
        }
        Object parsed;
        try {
            parsed = Jsoner.deserialize(edits);
            if (parsed instanceof String text) {
                // the list sent as a string holding JSON
                parsed = Jsoner.deserialize(text);
            }
        } catch (Exception e) {
            parsed = null;
        }
        if (parsed instanceof Map<?, ?> single) {
            parsed = List.of(single);
        }
        if (!(parsed instanceof List<?> list)) {
            throw new ToolExecutionException(EDITS_SHAPE);
        }
        for (Object item : list) {
            if (!(item instanceof Map<?, ?> m) || !(m.get("find") instanceof String f) || f.isEmpty()) {
                throw new ToolExecutionException(EDITS_SHAPE);
            }
            answer.add(new String[] { f, m.get("replace") instanceof String r ? r : "" });
        }
        return answer;
    }

    private static final String EDITS_SHAPE
            = "edits must be a list of {\"find\": \"the text as it stands in the file\", \"replace\": \"the text to put"
              + " there\"}";

    /** One snippet replaced in the content: the {@link #editedContent(Path, String, String, String)} answer. */
    private static JsonObject editedSnippet(String file, String content, String find, String replace, boolean closest) {
        String wanted = find;
        String put = replace;
        boolean trimmedMatch = false;
        int first = content.indexOf(wanted);
        int length = wanted.length();
        if (first < 0) {
            // the same lines with different indentation or trailing spaces: a model composes the snippet from the
            // shape it has in mind rather than from the file (CAMEL-24909), so match on the trimmed lines when that
            // names exactly one place
            int[] window = uniqueTrimmedWindow(content, wanted);
            if (window != null) {
                first = window[0];
                length = window[1] - window[0];
                trimmedMatch = true;
            }
        }
        if (first < 0 && hasLiteralEscapes(wanted)) {
            // the snippet was built as a JSON string and its escapes were left in it, so the text holds a literal
            // \n where the file has a newline: read it the way it was meant (CAMEL-24909)
            String unescaped = unescapeLiterals(wanted);
            int retry = content.indexOf(unescaped);
            int retryLength = unescaped.length();
            if (retry < 0) {
                int[] window = uniqueTrimmedWindow(content, unescaped);
                if (window != null) {
                    retry = window[0];
                    retryLength = window[1] - window[0];
                    trimmedMatch = true;
                }
            }
            if (retry >= 0) {
                first = retry;
                length = retryLength;
                wanted = unescaped;
                put = unescapeLiterals(put);
            }
        }
        JsonObject result = new JsonObject();
        result.put("file", file);
        if (first < 0 && closest) {
            // CAMEL-25532: the model writes the snippet from memory, and remembers a line, not the lines around it;
            // the window of the file that best matches the snippet, when it holds a distinctive line of it and no
            // other window is as good, gets the changes the model made between find and replace
            int[] window = fuzzyWindow(content, wanted);
            ClosestEdit merged = window != null ? mergeIntoWindow(content, window, wanted, put) : null;
            if (merged != null) {
                result.put("matchedLines", merged.firstLine() + "-" + merged.lastLine());
                result.put("content", content.substring(0, merged.start()) + merged.text() + content.substring(merged.end()));
                result.put("editedAtLine", merged.firstLine());
                result.put("replacedLines", merged.lastLine() - merged.firstLine() + 1);
                return result;
            }
        }
        if (first < 0) {
            result.put("status", "not-found");
            String nearest = nearestBlock(content, wanted);
            String message = "The text to find is not in the file as given; copy the lines from the file"
                             + (nearest != null ? ", which has there:\n" + nearest : "");
            if (nearest != null) {
                result.put("nearest", nearest);
            }
            // a model that misses is writing the snippet from memory, so hand back the part of the file it was
            // aiming at, rather than sending it to camel_get_files - or, as the runs showed, to a whole-file
            // rewrite, which is what corrupts the lines it did not mean to touch (CAMEL-24909)
            int[] window = aroundNearest(content, wanted);
            String[] lines = content.split("\n", -1);
            result.put("fileWindow", join(lines, window[0], window[1]));
            result.put("windowFromLine", window[0] + 1);
            result.put("windowToLine", window[1]);
            message += (nearest != null ? ". L" : ". The file's l") + "ines " + (window[0] + 1) + " to " + window[1]
                       + " are in fileWindow"
                       + (window[0] == 0 && window[1] >= (int) content.lines().count() ? " (the whole file)" : "")
                       + ": copy the text to find from there and call camel_edit_file again, rather than writing"
                       + " the whole file";
            result.put("message", message);
            return result;
        }
        if (content.indexOf(wanted, first + wanted.length()) >= 0) {
            result.put("status", "ambiguous");
            result.put("occurrences", count(content, wanted));
            result.put("message", "The text to find occurs more than once: include the lines around it so it names one"
                                  + " place, or write the whole file with camel_write_file");
            return result;
        }
        if (trimmedMatch) {
            // the snippet was written at another indentation than the file has: put the replacement in at the
            // file's indentation, or the result is valid text at the wrong depth (CAMEL-24909)
            put = reindent(put, indentOf(wanted), indentOf(content.substring(first)));
            // the window of a trimmed match ends after the newline of its last line, so that removing a block
            // removes its lines whole; a replacement that does not end in a newline must bring that one back, or
            // the line after the window is glued onto it
            if (!put.isEmpty() && !put.endsWith("\n") && content.charAt(first + length - 1) == '\n') {
                put = put + "\n";
            }
        }
        int line = (int) content.substring(0, first).lines().count()
                   + (first > 0 && content.charAt(first - 1) == '\n' ? 1 : 0);
        result.put("content", content.substring(0, first) + put + content.substring(first + length));
        result.put("editedAtLine", Math.max(1, line));
        // the lines actually replaced: with the trimmed match that is the window in the file, which can be shorter
        // than find when it ends in blank lines (CAMEL-24909)
        result.put("replacedLines", (int) content.substring(first, first + length).lines().count());
        return result;
    }

    /** The leading whitespace of the first line of the text that has something on it. */
    private static String indentOf(String text) {
        for (String line : text.split("\n", -1)) {
            if (!line.isBlank()) {
                int i = 0;
                while (i < line.length() && Character.isWhitespace(line.charAt(i))) {
                    i++;
                }
                return line.substring(0, i);
            }
        }
        return "";
    }

    /** Moves the text from the indentation it was written at to the one the file has at that place. */
    private static String reindent(String text, String from, String to) {
        int delta = to.length() - from.length();
        if (delta == 0 || text.isEmpty()) {
            return text;
        }
        StringBuilder sb = new StringBuilder(text.length() + Math.abs(delta) * 8);
        String[] lines = text.split("\n", -1);
        for (int i = 0; i < lines.length; i++) {
            String line = lines[i];
            if (!line.isBlank()) {
                if (delta > 0) {
                    line = " ".repeat(delta) + line;
                } else {
                    int strip = 0;
                    while (strip < -delta && strip < line.length() && line.charAt(strip) == ' ') {
                        strip++;
                    }
                    line = line.substring(strip);
                }
            }
            sb.append(line);
            if (i < lines.length - 1) {
                sb.append('\n');
            }
        }
        return sb.toString();
    }

    /** Whether the text carries JSON escapes that were never turned back into the characters they stand for. */
    private static boolean hasLiteralEscapes(String text) {
        return text != null && (text.contains("\\n") || text.contains("\\r\\n") || text.contains("\\t"));
    }

    /** Reads {@code \n}, {@code \r\n} and {@code \t} as the characters they stand for. */
    private static String unescapeLiterals(String text) {
        return text == null ? null : text.replace("\\r\\n", "\n").replace("\\n", "\n").replace("\\t", "\t");
    }

    /**
     * The one place where the file's lines match the wanted lines once their leading and trailing whitespace is
     * removed, as start and end offset in the content, or null when there is no such place or more than one.
     */
    private static int[] uniqueTrimmedWindow(String content, String find) {
        List<String> wanted = find.lines().map(String::strip).toList();
        while (!wanted.isEmpty() && wanted.get(wanted.size() - 1).isEmpty()) {
            wanted = wanted.subList(0, wanted.size() - 1);
        }
        if (wanted.isEmpty()) {
            return null;
        }
        String[] lines = content.split("\n", -1);
        int[] offsets = lineOffsets(content, lines);
        int[] found = null;
        for (int i = 0; i + wanted.size() <= lines.length; i++) {
            boolean match = true;
            for (int j = 0; j < wanted.size(); j++) {
                if (!lines[i + j].strip().equals(wanted.get(j))) {
                    match = false;
                    break;
                }
            }
            if (match) {
                if (found != null) {
                    return null; // more than one place: the caller must name one
                }
                int end = offsets[i + wanted.size() - 1] + lines[i + wanted.size() - 1].length();
                found = new int[] { offsets[i], Math.min(end + 1, content.length()) };
            }
        }
        return found;
    }

    /** A line that is only a key, as "steps:" or "- log:": not distinctive. */
    private static final Pattern BARE_KEY = Pattern.compile("^-?\\s*[\\w.-]+:\\s*$");

    private static String fuzzyLine(String line) {
        return line.strip().replaceAll("\\s+", " ").replace("\"", "").replace("'", "");
    }

    /**
     * The window of the content that best matches the lines of find (their longest common subsequence), as {start
     * offset, end offset, first line, last line}; null unless it holds a line of find that has a value and is unique in
     * the content, has at least two lines of find, matches at least 60%, and no window apart from it matches nearly as
     * well (CAMEL-25532).
     */
    static int[] fuzzyWindow(String content, String find) {
        String[] lines = content.split("\n", -1);
        List<String> norm = new ArrayList<>(lines.length);
        // how often each line occurs, so a line of find that is unique in the content is known without a scan per line
        Map<String, Integer> occurrences = new HashMap<>();
        for (String l : lines) {
            String n = fuzzyLine(l);
            norm.add(n);
            occurrences.merge(n, 1, Integer::sum);
        }
        List<String> want = find.lines().map(AuthoringTools::fuzzyLine).filter(l -> !l.isEmpty()).toList();
        if (want.isEmpty()) {
            return null;
        }
        Set<String> distinct = new LinkedHashSet<>();
        for (String w : want) {
            if (w.length() > 6 && !BARE_KEY.matcher(w).matches() && occurrences.getOrDefault(w, 0) == 1) {
                distinct.add(w);
            }
        }
        if (distinct.isEmpty()) {
            return null;
        }
        int n = want.size();
        double best = -1;
        int bestAt = -1;
        int bestSize = 0;
        int bestCommon = 0;
        List<double[]> scored = new ArrayList<>();
        for (int size = Math.max(1, n - 2); size <= n + 2; size++) {
            for (int i = 0; i + size <= lines.length; i++) {
                List<String> window = norm.subList(i, i + size).stream().filter(l -> !l.isEmpty()).toList();
                if (window.isEmpty() || window.stream().noneMatch(distinct::contains)) {
                    continue;
                }
                int common = commonLines(want, window);
                double ratio = 2.0 * common / (want.size() + window.size());
                scored.add(new double[] { ratio, i, size });
                if (ratio > best || (ratio == best && Math.abs(size - n) < Math.abs(bestSize - n))) {
                    best = ratio;
                    bestAt = i;
                    bestSize = size;
                    bestCommon = common;
                }
            }
        }
        if (best < 0.6 || bestCommon < 2) {
            // one line in common says where the snippet was aimed, not where the rest of it goes
            return null;
        }
        for (double[] other : scored) {
            int at = (int) other[1];
            int size = (int) other[2];
            boolean apart = at + size <= bestAt || at >= bestAt + bestSize;
            if (apart && other[0] >= best - 0.1) {
                return null; // two places match about as well: not certain
            }
        }
        int[] offsets = lineOffsets(content, lines);
        int last = bestAt + bestSize - 1;
        int end = Math.min(offsets[last] + lines[last].length() + 1, content.length());
        return new int[] { offsets[bestAt], end, bestAt + 1, last + 1 };
    }

    /**
     * A snippet merged into the closest lines of a file: the offsets it replaces, its text, and those lines (from 1).
     */
    record ClosestEdit(int start, int end, String text, int firstLine, int lastLine) {
    }

    /** A line of YAML as {@code key:} or {@code - key:}, with its key: the {@code key} group. */
    private static final Pattern YAML_KEY = Pattern.compile("^(?:-\\s+)?([\\w.$-]+):(?:\\s|$)");

    /**
     * The changes the model made between find and replace, made in the window of the file that find was matched to
     * (CAMEL-25532). find is the model's memory of those lines and can be wrong, so replace does not overwrite the
     * window. The lines of find that are in the file and that replace keeps are anchors, and stay as the file has them.
     * Each stretch between two anchors stays the file's where replace leaves the model's version of it unchanged, or
     * where the file has replace's version already, and becomes replace's version otherwise, at the file's indentation.
     * A line at either end of find that the file has just past the window (the same line, or the same key at the same
     * depth) belongs to the window, so that a line the model changed is not left there twice. Null when find and the
     * window have no line in common.
     */
    static ClosestEdit mergeIntoWindow(String content, int[] window, String find, String replace) {
        String[] lines = content.split("\n", -1);
        // the element after a final newline is not a line of the file
        int lineCount = content.endsWith("\n") ? lines.length - 1 : lines.length;
        int ws = window[2] - 1;
        int we = window[3] - 1;
        List<String> f = find.lines().filter(l -> !l.isBlank()).toList();
        List<String> r = replace.lines().toList();
        List<String> fNorm = f.stream().map(AuthoringTools::fuzzyLine).toList();
        List<String> rNorm = r.stream().map(AuthoringTools::fuzzyLine).toList();
        List<String> windowNorm = new ArrayList<>();
        for (int i = ws; i <= we; i++) {
            windowNorm.add(fuzzyLine(lines[i]));
        }
        // the line of the file each line of find is, or -1
        int[] fw = alignLines(fNorm, windowNorm);
        int firstF = -1;
        int lastF = -1;
        for (int i = 0; i < fw.length; i++) {
            if (fw[i] >= 0) {
                fw[i] += ws;
                firstF = firstF < 0 ? i : firstF;
                lastF = i;
            }
        }
        if (firstF < 0) {
            return null;
        }
        int delta = leadingSpaces(lines[fw[lastF]]) - leadingSpaces(f.get(lastF));
        for (int i = lastF + 1, at = fw[lastF] + 1; i < f.size() && at < lineCount; i++, at++) {
            if (!sameLineOrKey(f.get(i), lines[at], delta)) {
                break;
            }
            fw[i] = at;
            we = Math.max(we, at);
        }
        delta = leadingSpaces(lines[fw[firstF]]) - leadingSpaces(f.get(firstF));
        for (int i = firstF - 1, at = fw[firstF] - 1; i >= 0 && at >= 0; i--, at--) {
            if (!sameLineOrKey(f.get(i), lines[at], delta)) {
                break;
            }
            fw[i] = at;
            ws = Math.min(ws, at);
        }
        int[] fr = alignLines(fNorm, rNorm);
        // the anchors, then the end of the window: {line of find, line of the file, line of replace}
        List<int[]> anchors = new ArrayList<>();
        for (int i = 0; i < f.size(); i++) {
            if (fw[i] >= 0 && fr[i] >= 0) {
                anchors.add(new int[] { i, fw[i], fr[i] });
            }
        }
        anchors.add(new int[] { f.size(), we + 1, r.size() });
        int firstDelta = leadingSpaces(lines[fw[firstF]]) - leadingSpaces(f.get(firstF));
        List<String> out = new ArrayList<>();
        int pf = -1;
        int pw = ws - 1;
        int pr = -1;
        for (int[] a : anchors) {
            List<String> stretchF = fNorm.subList(pf + 1, a[0]);
            List<String> stretchW = new ArrayList<>();
            for (int i = pw + 1; i < a[1]; i++) {
                stretchW.add(fuzzyLine(lines[i]));
            }
            List<String> stretchR = rNorm.subList(pr + 1, a[2]);
            if (sameLines(stretchF, stretchR) || sameLines(stretchW, stretchR)) {
                for (int i = pw + 1; i < a[1]; i++) {
                    out.add(lines[i]);
                }
            } else {
                // the depth of the replacement where it goes: from the anchor before it, or after it for the first
                int d = pf >= 0 ? leadingSpaces(lines[fw[pf]]) - leadingSpaces(f.get(pf))
                        : a[0] < f.size() ? leadingSpaces(lines[a[1]]) - leadingSpaces(f.get(a[0])) : firstDelta;
                List<String> replacement = new ArrayList<>();
                for (String line : r.subList(pr + 1, a[2])) {
                    replacement.add(shiftIndent(line, d));
                }
                out.addAll(mergeStretch(f.subList(pf + 1, a[0]), lines, pw + 1, a[1], d, replacement));
            }
            if (a[0] < f.size()) {
                out.add(lines[a[1]]);
            }
            pf = a[0];
            pw = a[1];
            pr = a[2];
        }
        int[] offsets = lineOffsets(content, lines);
        int start = offsets[ws];
        int end = we + 1 < lines.length ? offsets[we + 1] : content.length();
        boolean newline = end > start && content.charAt(end - 1) == '\n';
        return new ClosestEdit(start, end, String.join("\n", out) + (newline ? "\n" : ""), ws + 1, we + 1);
    }

    /**
     * The lines of a stretch of the file that the model changed: the lines of the file that find has (the same text, or
     * the same key at the same depth) are replaced by replace's version, where the first of them stands, and the lines
     * of the file that find does not have stay, as a parameter the model did not remember (r21 of the local-model
     * benchmark: name: report of a cron endpoint was dropped). When find has lines here and none of them is in the
     * file, the model remembered the stretch wrongly, and replace takes its place.
     */
    private static List<String> mergeStretch(
            List<String> find, String[] lines, int from, int to, int delta, List<String> replacement) {
        boolean[] known = new boolean[Math.max(0, to - from)];
        boolean anyKnown = false;
        int next = 0;
        for (String line : find) {
            for (int k = next; k < known.length; k++) {
                if (sameLineOrKey(line, lines[from + k], delta)) {
                    known[k] = true;
                    anyKnown = true;
                    next = k + 1;
                    break;
                }
            }
        }
        if (!find.isEmpty() && !anyKnown) {
            return replacement;
        }
        List<String> out = new ArrayList<>();
        boolean placed = false;
        for (int k = 0; k < known.length; k++) {
            if (!known[k]) {
                out.add(lines[from + k]);
            } else if (!placed) {
                out.addAll(replacement);
                placed = true;
            }
        }
        if (!placed) {
            out.addAll(replacement);
        }
        return out;
    }

    /** Which line of b each line of a is (their longest common subsequence), or -1; empty lines match nothing. */
    static int[] alignLines(List<String> a, List<String> b) {
        int[][] t = new int[a.size() + 1][b.size() + 1];
        for (int i = a.size() - 1; i >= 0; i--) {
            for (int j = b.size() - 1; j >= 0; j--) {
                t[i][j] = !a.get(i).isEmpty() && a.get(i).equals(b.get(j))
                        ? t[i + 1][j + 1] + 1 : Math.max(t[i + 1][j], t[i][j + 1]);
            }
        }
        int[] answer = new int[a.size()];
        Arrays.fill(answer, -1);
        for (int i = 0, j = 0; i < a.size() && j < b.size();) {
            if (!a.get(i).isEmpty() && a.get(i).equals(b.get(j))) {
                answer[i++] = j++;
            } else if (t[i + 1][j] >= t[i][j + 1]) {
                i++;
            } else {
                j++;
            }
        }
        return answer;
    }

    /** Whether a line of find is a line of the file: the same text, or the same key at the depth of its neighbours. */
    private static boolean sameLineOrKey(String findLine, String fileLine, int delta) {
        String a = fuzzyLine(findLine);
        if (!a.isEmpty() && a.equals(fuzzyLine(fileLine))) {
            return true;
        }
        Matcher m1 = YAML_KEY.matcher(findLine.strip());
        Matcher m2 = YAML_KEY.matcher(fileLine.strip());
        return m1.find() && m2.find() && m1.group(1).equals(m2.group(1))
                && leadingSpaces(fileLine) - leadingSpaces(findLine) == delta;
    }

    /** Whether two lists of normalized lines are the same, blank lines aside. */
    private static boolean sameLines(List<String> a, List<String> b) {
        return a.stream().filter(l -> !l.isEmpty()).toList().equals(b.stream().filter(l -> !l.isEmpty()).toList());
    }

    private static int leadingSpaces(String line) {
        int i = 0;
        while (i < line.length() && line.charAt(i) == ' ') {
            i++;
        }
        return i;
    }

    /** The line moved right by delta spaces, or left by as many of its leading spaces as it has up to -delta. */
    private static String shiftIndent(String line, int delta) {
        if (delta == 0 || line.isBlank()) {
            return line;
        }
        if (delta > 0) {
            return " ".repeat(delta) + line;
        }
        return line.substring(Math.min(-delta, leadingSpaces(line)));
    }

    /** The length of the longest common subsequence of two lists of lines. */
    private static int commonLines(List<String> a, List<String> b) {
        int[][] t = new int[a.size() + 1][b.size() + 1];
        for (int i = 1; i <= a.size(); i++) {
            for (int j = 1; j <= b.size(); j++) {
                t[i][j] = a.get(i - 1).equals(b.get(j - 1)) ? t[i - 1][j - 1] + 1 : Math.max(t[i - 1][j], t[i][j - 1]);
            }
        }
        return t[a.size()][b.size()];
    }

    /**
     * The lines of the file that come closest to the wanted ones, so the answer of a miss shows what is there (the next
     * attempt then copies it). Null when nothing matches at all.
     */
    private static String nearestBlock(String content, String find) {
        List<String> wanted = find.lines().map(String::strip).filter(l -> !l.isEmpty()).toList();
        if (wanted.isEmpty()) {
            return null;
        }
        String[] lines = content.split("\n", -1);
        int bestAt = nearestAt(lines, wanted);
        if (bestAt < 0) {
            return null; // hardly anything matches: naming a place would mislead
        }
        return join(lines, bestAt, bestAt + Math.min(wanted.size(), lines.length));
    }

    /** Where the file comes closest to the wanted lines, or -1 when hardly anything of them matches. */
    private static int nearestAt(String[] lines, List<String> wanted) {
        if (wanted.isEmpty()) {
            return -1;
        }
        int size = Math.min(wanted.size(), lines.length);
        int bestAt = -1;
        int bestScore = 0;
        for (int i = 0; i + size <= lines.length; i++) {
            int score = 0;
            for (int j = 0; j < size; j++) {
                if (lines[i + j].strip().equals(wanted.get(j))) {
                    score++;
                }
            }
            if (score > bestScore) {
                bestScore = score;
                bestAt = i;
            }
        }
        return bestAt >= 0 && bestScore * 4 >= size ? bestAt : -1;
    }

    /**
     * The part of the file the edit was aiming at, as the first and last line index (the last exclusive): the block
     * that comes closest to the wanted lines with {@link #EDIT_WINDOW_LINES} lines of room on either side, or the
     * beginning of the file when nothing comes close.
     */
    private static int[] aroundNearest(String content, String find) {
        String[] lines = content.split("\n", -1);
        // the newline that ends the last line is not a line of its own
        int count = content.endsWith("\n") ? lines.length - 1 : lines.length;
        List<String> wanted = find.lines().map(String::strip).filter(l -> !l.isEmpty()).toList();
        int at = nearestAt(lines, wanted);
        int size = Math.max(1, Math.min(wanted.size(), count));
        int from = at < 0 ? 0 : Math.max(0, at - EDIT_WINDOW_LINES);
        int to = at < 0
                ? Math.min(count, size + 2 * EDIT_WINDOW_LINES)
                : Math.min(count, at + size + EDIT_WINDOW_LINES);
        return new int[] { from, to };
    }

    /** The lines from {@code from} (inclusive) to {@code to} (exclusive), as they stand. */
    private static String join(String[] lines, int from, int to) {
        StringBuilder sb = new StringBuilder();
        for (int i = from; i < to; i++) {
            sb.append(lines[i]).append('\n');
        }
        return sb.toString();
    }

    /** The offset of each line in the content. */
    private static int[] lineOffsets(String content, String[] lines) {
        int[] offsets = new int[lines.length];
        int at = 0;
        for (int i = 0; i < lines.length; i++) {
            offsets[i] = at;
            at += lines[i].length() + 1;
        }
        return offsets;
    }

    private static int count(String content, String find) {
        int n = 0;
        for (int i = content.indexOf(find); i >= 0; i = content.indexOf(find, i + find.length())) {
            n++;
        }
        return n;
    }

    /**
     * The problems of the new content that the file did not have: a problem is the same when its message is, wherever
     * its line moved to (as many times as it was there).
     *
     * @param stillThere gets the problems of the new content the file already had
     */
    public static List<String> newProblems(List<String> before, List<String> after, List<String> stillThere) {
        Map<String, Integer> known = new HashMap<>();
        for (String b : before) {
            known.merge(withoutLine(b), 1, Integer::sum);
        }
        List<String> answer = new ArrayList<>();
        for (String a : after) {
            String key = withoutLine(a);
            Integer n = known.get(key);
            if (n != null && n > 0) {
                known.put(key, n - 1);
                stillThere.add(a);
            } else {
                answer.add(a);
            }
        }
        return answer;
    }

    private static String withoutLine(String message) {
        return message != null ? message.replaceFirst("^Line \\d+: ", "") : "";
    }

    /**
     * What a file does that works but is not right, which does not refuse a write: a camel: dependency a Kamelet's
     * template does not use (CAMEL-25403), a {expression} in the text of an XSLT element, a JMS reply header set by
     * hand in a route that sends nothing InOut, a to: that copies each file its file consumer then moves to .camel, a
     * request-reply over JMS whose reply replaces the message that was sent, a to: that appends to a file with nothing
     * between the messages, an idempotentConsumer that skips duplicates whose steps check CamelDuplicateMessage.
     */
    private static void putFileNotes(JsonObject result, String file, String content) {
        String name = file != null ? file.toLowerCase(Locale.ROOT) : "";
        if (name.endsWith(".kamelet.yaml") || name.endsWith(".kamelet.yml")) {
            List<String> notes = KameletChecks.unusedDependencies(content);
            if (!notes.isEmpty()) {
                result.put("notes", new JsonArray(notes));
            }
        } else if (name.endsWith(".xsl") || name.endsWith(".xslt")) {
            // a {expression} in element content is written out as text (CAMEL-25514)
            List<String> notes = SourceValidator.xsltNotes(content);
            if (!notes.isEmpty()) {
                result.put("notes", new JsonArray(notes));
            }
        } else if ((name.endsWith(".yaml") || name.endsWith(".yml")) && !SourceValidator.isCitrusTest(name)) {
            // a JMS reply header set by hand, with nothing sent InOut; a to: that copies the file a consumer moves; a
            // JMS reply that replaces the message that was sent; a file appended to with nothing between the messages;
            // a check of CamelDuplicateMessage that a duplicate never reaches
            List<String> notes = new ArrayList<>(HeaderChecks.replyHeaderNotes(content));
            notes.addAll(WriteNotes.fileCopyNotes(content));
            notes.addAll(WriteNotes.requestReplyNotes(content));
            notes.addAll(WriteNotes.fileAppendNotes(content));
            notes.addAll(WriteNotes.duplicateMessageNotes(content));
            if (!notes.isEmpty()) {
                result.put("notes", new JsonArray(notes));
            }
        }
    }

    /**
     * The deprecated components, endpoint options, EIPs and EIP options a route file uses, added to its notes: the
     * route works, so they do not refuse a write (CAMEL-28275).
     */
    private static void putDeprecationNotes(
            JsonObject result, Path dir, String file, String content, CamelCatalog catalog) {
        if (file == null || SourceValidator.isCitrusTest(file)) {
            return;
        }
        List<String> deprecated = DeprecationChecks.notes(file, content, catalog, RouteAssist.javaSources(dir));
        if (!deprecated.isEmpty()) {
            JsonArray notes = result.get("notes") instanceof JsonArray existing ? existing : new JsonArray();
            notes.addAll(deprecated);
            result.put("notes", notes);
        }
    }

    /**
     * The variables of a Citrus test in a properties file, added to its notes (CAMEL-28417): the test that gives the
     * file to its run action, whose variables Citrus then resolves, may be written after it, so they do not refuse a
     * write. In a route they are errors.
     */
    private static void putCitrusVariableNotes(JsonObject result, Path dir, String file, String content) {
        List<String> citrus = CitrusVariableChecks.notes(file, content, dir);
        if (!citrus.isEmpty()) {
            JsonArray notes = result.get("notes") instanceof JsonArray existing ? existing : new JsonArray();
            notes.addAll(citrus);
            result.put("notes", notes);
        }
    }

    private static final Pattern JAVA_PACKAGE = Pattern.compile("^\\s*package\\s+([\\w.]+)\\s*;", Pattern.MULTILINE);

    /** The package a Java source declares, or the empty string for none. */
    static String javaPackage(String content) {
        Matcher m = content != null ? JAVA_PACKAGE.matcher(content) : null;
        return m != null && m.find() ? m.group(1) : "";
    }

    /**
     * The other files of the project with the name of the file. Folders that hold no sources of the app are left out:
     * dot folders, build output and test sources.
     */
    private static List<Path> sameNamedFiles(Path dir, Path path) {
        Path root = dir.toAbsolutePath().normalize();
        Path self = path.toAbsolutePath().normalize();
        String name = self.getFileName().toString();
        List<Path> found = new ArrayList<>();
        try {
            Files.walkFileTree(root, EnumSet.noneOf(FileVisitOption.class), 12, new SimpleFileVisitor<>() {
                @Override
                public FileVisitResult preVisitDirectory(Path d, BasicFileAttributes attrs) {
                    String n = d.getFileName() != null ? d.getFileName().toString() : "";
                    String relative = root.relativize(d).toString().replace('\\', '/');
                    if (!d.equals(root) && (n.startsWith(".") || "target".equals(n) || "build".equals(n)
                            || "node_modules".equals(n) || "src/test".equals(relative) || relative.endsWith("/src/test"))) {
                        return FileVisitResult.SKIP_SUBTREE;
                    }
                    return FileVisitResult.CONTINUE;
                }

                @Override
                public FileVisitResult visitFile(Path f, BasicFileAttributes attrs) {
                    if (attrs.isRegularFile() && name.equals(f.getFileName().toString())
                            && !self.equals(f.toAbsolutePath().normalize())) {
                        found.add(f);
                    }
                    return FileVisitResult.CONTINUE;
                }
            });
        } catch (IOException e) {
            // best effort: without the list the write goes ahead as before
        }
        return found;
    }

    /**
     * The file of the project that already defines the class a new Java source would define (the same package and
     * name), relative to the project directory, or null. Asked to change a class of a camel run project, whose sources
     * sit next to the routes, a model wrote a second copy under src/main/java instead, 7 times out of 11 in a benchmark
     * (CAMEL-25673): two classes of the same name, of which the runtime uses one, while the change is in the other.
     */
    static String fileOfSameClass(Path dir, Path path, String content) {
        String pkg = javaPackage(content);
        Path root = dir.toAbsolutePath().normalize();
        for (Path other : sameNamedFiles(dir, path)) {
            String otherContent;
            try {
                otherContent = read(other);
            } catch (ToolExecutionException e) {
                // best effort, as the search: a file that cannot be read is no reason to refuse the write
                continue;
            }
            if (pkg.equals(javaPackage(otherContent))) {
                return root.relativize(other.toAbsolutePath().normalize()).toString().replace('\\', '/');
            }
        }
        return null;
    }

    /**
     * A note when a new beans.yaml or application.properties has the name of a file the project already has in another
     * folder: two files of that name are easy to mix up (CAMEL-25673). Null for any other file, or when there is none.
     */
    static String sameNamedConfigNote(Path dir, Path path) {
        String name = path.getFileName().toString();
        boolean config = "application.properties".equals(name)
                || (name.startsWith("application-") && name.endsWith(".properties"))
                || "beans.yaml".equals(name) || "beans.yml".equals(name);
        if (!config) {
            return null;
        }
        List<Path> others = sameNamedFiles(dir, path);
        if (others.isEmpty()) {
            return null;
        }
        String other = dir.toAbsolutePath().normalize().relativize(others.get(0).toAbsolutePath().normalize()).toString()
                .replace('\\', '/');
        return "the project already has " + name + " at " + other + ": two files of that name are easy to mix up, so"
               + " change that one unless you mean to have both";
    }

    /**
     * The file as a confirmation shows it: relative to the project directory, or the full path when the call named
     * another directory, so a write outside the project is plain to see.
     */
    static String shownPath(ToolContext ctx, Path path) {
        Path file = path.toAbsolutePath().normalize();
        Path project = ctx.defaultDirectory() != null ? ctx.defaultDirectory().toAbsolutePath().normalize() : null;
        return project != null && file.startsWith(project)
                ? project.relativize(file).toString().replace('\\', '/') : file.toString();
    }

    /** The answer to a write the user did not confirm. */
    static JsonObject rejectedWrite(String file) {
        JsonObject result = new JsonObject();
        result.put("status", "rejected");
        result.put("file", file);
        result.put("message", "The user rejected the change to " + file + "; the file is unchanged and nothing is"
                              + " pending. Do not retry unless the user asks for it: tell the user what you wanted to"
                              + " change, and why.");
        return result;
    }

    /**
     * Writes a file after validating it, as {@code camel_write_file} does. The context's confirmer, when it has one, is
     * asked first with the change ({@link ToolConfirms#write}); the TUI confirms in its own file tools.
     */
    public static JsonObject writeFile(ToolContext ctx, Path dir, String file, String content, boolean validate) {
        Path path = resolveFile(dir, file);
        boolean exists = Files.exists(path);
        if (exists && !Files.isRegularFile(path)) {
            throw new ToolExecutionException(file + " is not a regular file");
        }
        if (!exists && file.endsWith(".java")) {
            String other = fileOfSameClass(dir, path, content);
            if (other != null) {
                String simple = path.getFileName().toString();
                simple = simple.substring(0, simple.length() - ".java".length());
                String pkg = javaPackage(content);
                String fqn = pkg.isEmpty() ? simple : pkg + "." + simple;
                JsonObject result = new JsonObject();
                result.put("status", "invalid");
                result.put("file", file);
                result.put("existingFile", other);
                result.put("errors", new JsonArray(
                        List.of("the class " + fqn + " is already in " + other
                                + ": a second copy is a second class of the same name, and"
                                + " the runtime uses only one of them")));
                result.put("message", "The file was not written: change the class where it is, in " + other
                                      + " (camel_edit_file, or camel_write_file with file " + other + ").");
                return result;
            }
        }
        List<String> problemsBefore = List.of();
        List<String> repaired = List.of();
        List<String> repairable = List.of();
        boolean refusalsFixed = false;
        // a Citrus test is not a route: none of the repairs, notes and reloads of a route apply to it
        boolean citrusTest = SourceValidator.isCitrusTest(file);
        if (validate && SourceValidator.isValidatableFile(file)) {
            // a missing consumer of a direct: endpoint does not refuse the write: it is often a file not written yet
            List<String> errors = SourceValidator.validate(file, content, ctx.catalog(), ctx.propertyLineValidator(), dir,
                    null, false, ctx.isSpringBoot(dir));
            List<String> before = List.of();
            if (!errors.isEmpty() && exists) {
                // the problems the file already had do not refuse the write: an edit that fixes one problem would be
                // refused for the others, and the agent made to fix them all; only the problems the write brings are
                before = SourceValidator.validate(file, read(path), ctx.catalog(), ctx.propertyLineValidator(),
                        dir, null, false, ctx.isSpringBoot(dir));
                List<String> stillThere = new ArrayList<>();
                errors = newProblems(before, errors, stillThere);
                problemsBefore = stillThere;
            }
            if (!errors.isEmpty() && !citrusTest) {
                // CAMEL-25532: the shapes with one reading are repaired, and the write goes ahead when that leaves no
                // new problem; the answer says what was repaired
                Repaired r = repair(ctx, dir, file, content, errors, before, exists);
                List<String> hidden = hiddenProblems(r, errors);
                if (r != null && r.left().isEmpty()) {
                    content = r.content();
                    repaired = r.applied();
                    problemsBefore = r.stillThere();
                    errors = List.of();
                } else if (hidden != null) {
                    // the write repairs the shape itself: the problems to fix are the ones the shape hid
                    errors = hidden;
                    repairable = markShapeLeft(r);
                }
            }
            int times = errors.isEmpty() ? 0 : refusedAgain(path, content);
            if (times >= SAME_REFUSALS_FIXED && !citrusTest) {
                // CAMEL-26758: the same refused content a third time, also when the refusals gave the lines to write;
                // the write makes the fixes they gave as exact text, and goes ahead when that leaves no new problem
                Repaired given = refusalFixes(ctx, dir, file, content, errors, before, exists);
                if (given != null) {
                    content = given.content();
                    repaired = given.applied();
                    problemsBefore = given.stillThere();
                    errors = List.of();
                    refusalsFixed = true;
                }
            }
            if (!errors.isEmpty()) {
                JsonObject result = new JsonObject();
                result.put("status", "invalid");
                result.put("file", file);
                result.put("errors", new JsonArray(errors));
                result.put("message", "The file was not written: the content has validation errors. Fix them and"
                                      + " call camel_write_file again." + startNote(dir, file, content));
                if (times > 1) {
                    // the same content again: a model that does not see the problem in its own lines writes them
                    // again and again, sixteen times in a row in the benchmark; say so, and what to do instead
                    // (CAMEL-25556)
                    result.put("repeated", times);
                    result.put("message", "The file was not written: the content is the same as your last write of"
                                          + " it, refused " + times + " times now for the same problems. Change what"
                                          + " the errors say; where an error shows the lines to write, copy them.");
                }
                if (!repairable.isEmpty()) {
                    result.put("repairable", new JsonArray(repairable));
                    result.put("message", result.getString("message") + " " + repairableNote(repairable));
                }
                putKameletGuide(result, file, errors);
                return result;
            }
        }
        if (exists && content.equals(read(path))) {
            // the content the file has: nothing to write and no reload to wait for. Told "overwritten", a model wrote
            // one file unchanged up to 24 times in a row (r20 and r21 of the local-model benchmark)
            LAST_REFUSED.remove(path.toAbsolutePath().normalize());
            JsonObject result = new JsonObject();
            result.put("status", "unchanged");
            result.put("file", file);
            result.put("directory", dir.toString());
            result.put("message", "The file already has exactly this content, so nothing was written and nothing"
                                  + " reloads. " + (citrusTest
                                          ? citrusTestNote(file)
                                          : "To change what the route does, change the content; camel_get_log and"
                                            + " camel_get_errors show what the current version does."));
            return result;
        }
        // a client that asks before each write (camel ask, CAMEL-25676) shows the change first; the others write as
        // before
        if (ctx.confirmer() != null
                && !ctx.confirm(ToolConfirms.write(shownPath(ctx, path), exists ? read(path) : null, content))) {
            return rejectedWrite(file);
        }
        // the reload of a running integration is reported in the answer (CAMEL-24859): the reload records newer
        // than the ones before the write
        String processName = null;
        String sinceKey = null;
        long watchPid = -1;
        // not for a Citrus test: dev mode with --source-dir reloads the routes when it changes, but loads no route from
        // it, and the answer said the integration reloaded a file that it does not load (test-citrus-orders)
        if (!citrusTest && (SourceValidator.isValidatableFile(file) || reloadsWithRoutes(file))) {
            if (ctx.hasProcess()) {
                watchPid = ctx.pid();
                RuntimeHelper.ProcessInfo p = RuntimeHelper.findProcess(Long.toString(ctx.pid()));
                processName = p != null ? p.name() : null;
            } else {
                // no integration selected, as through camel-jbang-mcp where the agent passes the directory: the one
                // running from it in dev mode reloads the file (CAMEL-25513)
                RuntimeHelper.ProcessInfo p = IntegrationLauncher.devModeFrom(dir);
                if (p != null) {
                    watchPid = p.pid();
                    processName = p.name();
                }
            }
        }
        long notWatchedBy = -1;
        if (watchPid >= 0 && !SourceValidator.isValidatableFile(file) && !IntegrationLauncher.watchesFile(watchPid, file)) {
            // started with its own files, the template or script is not one it watches: waiting the whole
            // RELOAD_WAIT_MILLIS would only end in "no reload seen" (route files keep the wait: application.properties
            // is watched without being on the command line)
            notWatchedBy = watchPid;
            watchPid = -1;
        }
        boolean watch = watchPid >= 0;
        if (watch) {
            sinceKey = ReloadOutcome.latestReloadKey(ReloadOutcome.records(watchPid, processName));
        }
        // the content the write replaces: a placeholder it no longer has is said in a note
        String before = exists && validate && SourceValidator.isValidatableFile(file) ? read(path) : null;
        try {
            Files.createDirectories(path.getParent());
            Files.writeString(path, content, StandardCharsets.UTF_8);
        } catch (IOException e) {
            throw new ToolExecutionException("Failed to write " + path + ": " + e.getMessage());
        }
        LAST_REFUSED.remove(path.toAbsolutePath().normalize());
        JsonObject result = new JsonObject();
        result.put("status", exists ? "overwritten" : "created");
        result.put("file", file);
        result.put("directory", dir.toString());
        result.put("lines", content.isEmpty() ? 0 : (int) content.lines().count());
        result.put("bytes", content.getBytes(StandardCharsets.UTF_8).length);
        if (!problemsBefore.isEmpty()) {
            // written with problems the file already had: said, so they are not taken for fixed
            result.put("existingProblems", new JsonArray(problemsBefore));
        }
        UnconsumedDirect waiting = null;
        boolean replyByHand = false;
        boolean copies = false;
        boolean replyReplaces = false;
        boolean appends = false;
        boolean duplicateNeverSeen = false;
        boolean listInLog = false;
        List<WriteNotes.UnusedProperty> unusedProperties = List.of();
        if (validate && !citrusTest) {
            putFileNotes(result, file, content);
            putDeprecationNotes(result, dir, file, content, ctx.catalog());
            putCitrusVariableNotes(result, dir, file, content);
            String lower = file.toLowerCase(Locale.ROOT);
            boolean yaml = lower.endsWith(".yaml") || lower.endsWith(".yml");
            boolean kamelet = lower.endsWith(".kamelet.yaml") || lower.endsWith(".kamelet.yml");
            replyByHand = yaml && !HeaderChecks.replyHeaderNotes(content).isEmpty();
            copies = yaml && !kamelet && !WriteNotes.fileCopyNotes(content).isEmpty();
            replyReplaces = yaml && !kamelet && !WriteNotes.requestReplyNotes(content).isEmpty();
            appends = yaml && !kamelet && !WriteNotes.fileAppendNotes(content).isEmpty();
            duplicateNeverSeen = yaml && !kamelet && !WriteNotes.duplicateMessageNotes(content).isEmpty();
            // a literal written over a {{key}} that leaves the key of application.properties unused
            unusedProperties = WriteNotes.unusedProperties(dir, file, before, content);
            if (!unusedProperties.isEmpty()) {
                JsonArray notes = result.get("notes") instanceof JsonArray existing ? existing : new JsonArray();
                unusedProperties.forEach(u -> notes.add(u.note()));
                result.put("notes", notes);
            }
            waiting = unconsumedDirect(dir, file, content, ctx.catalog());
            if (waiting != null) {
                JsonArray notes = result.get("notes") instanceof JsonArray existing ? existing : new JsonArray();
                notes.add(waiting.note());
                result.put("notes", notes);
            }
            String sameNamed = exists ? null : sameNamedConfigNote(dir, path);
            if (sameNamed != null) {
                JsonArray notes = result.get("notes") instanceof JsonArray existing ? existing : new JsonArray();
                notes.add(sameNamed);
                result.put("notes", notes);
            }
        }
        if (watch) {
            JsonObject reload = ReloadOutcome.await(watchPid, processName, sinceKey, RELOAD_WAIT_MILLIS);
            result.put("reload", reload);
            String status = reload.getString("status");
            String logged = "";
            if ("reloaded".equals(status)) {
                // the result of the change, so the agent sees what its route now does (CAMEL-25513)
                JsonArray output = ReloadOutcome.awaitOutput(watchPid, processName, OUTPUT_WAIT_MILLIS);
                reload.put("output", output);
                String lower = file.toLowerCase(Locale.ROOT);
                if (validate && !citrusTest && (lower.endsWith(".yaml") || lower.endsWith(".yml"))) {
                    // what the route logged shows a list of maps where a count or a field was meant
                    List<String> listNotes = WriteNotes.listInLogNotes(content,
                            output.stream().map(String::valueOf).toList());
                    if (!listNotes.isEmpty()) {
                        JsonArray notes = result.get("notes") instanceof JsonArray existing ? existing : new JsonArray();
                        listNotes.forEach(notes::add);
                        result.put("notes", notes);
                        listInLog = true;
                    }
                }
                logged = output.isEmpty()
                        ? " It logged nothing within " + OUTPUT_WAIT_MILLIS / 1000 + "s after the reload (camel_get_log"
                          + " shows what it logs later)."
                        : " After the reload it logged: " + output.get(0)
                          + (output.size() > 1 ? " (and " + (output.size() - 1) + " more in reload.output)" : "");
            }
            final String loggedAfter = logged;
            String reloadedWhat = SourceValidator.isValidatableFile(file) ? "the file" : "its routes, which load the file";
            result.put("message", switch (status) {
                case "reloaded" -> "The running integration reloaded " + reloadedWhat + "." + loggedAfter;
                case "properties" -> "The running integration reloaded the properties.";
                case "failed" ->
                    "The running integration FAILED to reload " + reloadedWhat + ", the route is not running; fix the"
                                 + " content and write again (see reload.message).";
                default -> "Written; " + reload.getString("message");
            });
        } else if (citrusTest) {
            result.put("message", citrusTestNote(file) + startNote(dir, file, content));
        } else if (notWatchedBy >= 0) {
            result.put("message", "The running integration (pid " + notWatchedBy + ") was started with its own files"
                                  + " and does not reload when this file changes; camel_control restart picks up the"
                                  + " change.");
        } else {
            result.put("message", "An integration running the file in dev mode reloads it now; otherwise restart the"
                                  + " integration for the change to take effect.");
        }
        // the notes come before what the reload did: after "reloaded" a model takes the step for done. In the
        // local-model benchmark (qwen4, Dec 2026) 9 of 15 runs of a jms step stopped there, with the note that
        // variableReceive keeps the message at the end of the message; the 6 that acted on it passed
        List<String> notesFirst = new ArrayList<>();
        if (waiting != null) {
            notesFirst.add("Note: " + waiting.summary() + " (see notes).");
        }
        if (replyByHand) {
            notesFirst.add("Note: a JMS reply header is set by hand, and nothing"
                           + " is sent with pattern: InOut (see notes).");
        }
        if (copies) {
            notesFirst.add("Note: a to: writes a copy of each file, while the file"
                           + " consumer still moves the file to .camel (see notes).");
        }
        if (replyReplaces) {
            notesFirst.add("Note: after a request-reply (InOut) the body is the"
                           + " reply, not the message that was sent; variableReceive on the to: keeps the"
                           + " message (see notes).");
        }
        if (appends) {
            notesFirst.add("Note: fileExist Append adds the messages to the file"
                           + " with nothing between them; appendChars on the to: adds a line break after each"
                           + " (see notes).");
        }
        if (duplicateNeverSeen) {
            notesFirst.add("Note: an idempotentConsumer skips duplicates, so a"
                           + " check of CamelDuplicateMessage in its steps is never true; skipDuplicate: false"
                           + " lets a duplicate reach them (see notes).");
        }
        if (listInLog) {
            notesFirst.add("Note: a log message logs a list of maps, as the reload output shows (see notes).");
        }
        if (!notesFirst.isEmpty()) {
            result.put("message", String.join(" ", notesFirst) + " " + result.getString("message"));
        }
        if (!repaired.isEmpty()) {
            result.put("repaired", new JsonArray(repaired));
            result.put("message", "Written with these repairs of the YAML (the file has them now): "
                                  + String.join("; ", repaired) + ". "
                                  + (refusalsFixed
                                          ? "The same content came a third time, so the write made the fixes the"
                                            + " refusals gave: the file is not the text you sent, read it before you"
                                            + " edit it. "
                                          : "")
                                  + result.getString("message"));
        }
        if (!unusedProperties.isEmpty()) {
            // what to do next, first in the answer: "Use {{report.schedule}} again on line 7, and set
            // report.schedule=0 0 2 * * ? in application.properties"
            result.put("message", String.join(" ", unusedProperties.stream().map(WriteNotes.UnusedProperty::instruction)
                    .toList()) + " " + result.getString("message"));
        }
        return result;
    }

    /** The script and template files that routes load, such as resource:file:mapping.groovy. */
    private static final List<String> ROUTE_RESOURCES
            = List.of(".groovy", ".js", ".py", ".ftl", ".vm", ".mustache", ".jslt", ".jsonata");

    /**
     * A file the routes load, such as the Groovy script of a setBody (resource:file:mapping.groovy) or a template: dev
     * mode reloads the routes when it changes, so its write waits for that reload and reports what the routes then do,
     * as the write of a route file does. Answered at once, an agent read the errors before the reload, and saw none.
     */
    static boolean reloadsWithRoutes(String fileName) {
        String name = fileName == null ? "" : fileName.toLowerCase(Locale.ROOT);
        return ROUTE_RESOURCES.stream().anyMatch(name::endsWith);
    }

    /** The content of the last refused write of each file, and how many times in a row it was refused. */
    private record Refused(String content, int times) {
    }

    private static final Map<Path, Refused> LAST_REFUSED = new ConcurrentHashMap<>();

    /** How many times in a row this content of the file has been refused, this time included. */
    static int refusedAgain(Path path, String content) {
        return LAST_REFUSED.merge(path.toAbsolutePath().normalize(), new Refused(content, 1),
                (last, now) -> last.content().equals(content) ? new Refused(content, last.times() + 1) : now)
                .times();
    }

    /** How many times the repairs are applied and the content validated again (a repair can reveal the next one). */
    private static final int REPAIR_ROUNDS = 8;

    /**
     * The content with the shapes that have one reading repaired; left has the problems it still has (none: the write
     * goes ahead with the repairs), and moved says an entry moved to other lines.
     */
    private record Repaired(
            String content, List<String> applied, List<String> stillThere, List<String> left, boolean moved) {
    }

    /**
     * The content with the shapes that have one reading repaired, with the problems it still has once repaired; null
     * when nothing could be repaired (the write is refused with the problems of the content as written).
     */
    private static Repaired repair(
            ToolContext ctx, Path dir, String file, String content, List<String> errors, List<String> before,
            boolean exists) {
        String current = content;
        List<String> applied = new ArrayList<>();
        List<String> left = errors;
        List<String> stillThere = new ArrayList<>();
        boolean moved = false;
        for (int round = 0; round < REPAIR_ROUNDS && !left.isEmpty(); round++) {
            LenientRepairs.Result r = LenientRepairs.repair(current, left);
            if (r == null) {
                break;
            }
            current = r.content();
            applied.addAll(r.applied());
            moved |= r.moved();
            left = SourceValidator.validate(file, current, ctx.catalog(), ctx.propertyLineValidator(), dir, null, false,
                    ctx.isSpringBoot(dir));
            stillThere = new ArrayList<>();
            if (!left.isEmpty() && exists) {
                left = newProblems(before, left, stillThere);
            }
        }
        return applied.isEmpty() ? null : new Repaired(current, applied, stillThere, left, moved);
    }

    /**
     * How many times in a row the same content of a file is refused before the write makes the fixes the refusals gave
     * (CAMEL-26758): twice the model had the choice of its own fix. In the benchmark, of the loops that stopped at the
     * third refusal most passed after it, while 13 of the 14 that went on to a fourth failed.
     */
    private static final int SAME_REFUSALS_FIXED = 3;

    /**
     * CAMEL-26758: the content with the fixes the refusals gave as exact text ({@link RefusalFixes}), and then the
     * shapes with one reading repaired; null when no problem gives exact text, or a problem is still left after the
     * fixes (a problem without text often came from a line a fix rewrote, and goes with it).
     */
    private static Repaired refusalFixes(
            ToolContext ctx, Path dir, String file, String content, List<String> errors, List<String> before,
            boolean exists) {
        LenientRepairs.Result given = RefusalFixes.apply(content, errors);
        if (given == null) {
            return null;
        }
        List<String> applied = new ArrayList<>(given.applied());
        String fixed = given.content();
        List<String> left = SourceValidator.validate(file, fixed, ctx.catalog(), ctx.propertyLineValidator(), dir, null,
                false, ctx.isSpringBoot(dir));
        List<String> stillThere = new ArrayList<>();
        if (!left.isEmpty() && exists) {
            left = newProblems(before, left, stillThere);
        }
        if (!left.isEmpty()) {
            // a fix can leave a shape with one reading, such as a list item one column off
            Repaired r = repair(ctx, dir, file, fixed, left, before, exists);
            if (r == null || !r.left().isEmpty()) {
                return null;
            }
            fixed = r.content();
            applied.addAll(r.applied());
            stillThere = r.stillThere();
        }
        return new Repaired(fixed, applied, stillThere, List.of(), given.moved());
    }

    /**
     * The problems a repairable shape hid: the YAML parser stops at a list item two columns off, so the checks of the
     * content never ran. Told only of the column, a local model sent the same lines up to 22 times in a row (r23 and
     * r24 of the benchmark), while with the column repaired the validator had the real problem: a steps: at the route
     * level, a field read on a variable that holds a file. Null when a problem of the content as written is still there
     * (the write cannot repair it), or the repairs moved lines, so the line numbers would not be the model's.
     */
    private static List<String> hiddenProblems(Repaired r, List<String> errors) {
        if (r == null || r.left().isEmpty() || r.moved()) {
            return null;
        }
        Set<String> written = new HashSet<>();
        errors.forEach(e -> written.add(withoutLine(e)));
        return r.left().stream().anyMatch(e -> written.contains(withoutLine(e))) ? null : r.left();
    }

    /**
     * A schema problem of the shape of the YAML: a key where none goes, two EIPs in one step, a node of another type.
     */
    private static final Pattern SHAPE_PROBLEM = Pattern.compile(
            "is not defined in the schema|must have at most \\d+ propert|found, \\w+ expected|starts in column"
                                                                 + "|required property");

    /**
     * The line a repair or a problem names: "line 101: otherwise: its steps put under steps:", "Line 102: ...", or the
     * lines: "lines 45-46: the two characters \n after the value of expression written as a line break".
     */
    private static final Pattern NAMED_LINE = Pattern.compile("^[Ll]ines? (\\d+)(?:-(\\d+))?\\b");

    /** What a repair says when a problem of the shape is left in the lines it changed. */
    static final String SHAPE_LEFT = " (these lines still have errors)";

    /**
     * The repairs of a refused write, each marked with {@link #SHAPE_LEFT} when a problem of the shape is left in the
     * lines it changed: then the YAML shape does need a change there. r27l-4 connect-http-client step 3: the items of
     * an otherwise: list were conditions, which the repair put under steps:, where they were still not steps; told that
     * the shape needed no change from it, the model sent the same lines 16 times.
     */
    private static List<String> markShapeLeft(Repaired r) {
        String[] lines = r.content().split("\n", -1);
        List<Integer> shapeLines = new ArrayList<>();
        for (String problem : r.left()) {
            Matcher m = NAMED_LINE.matcher(problem);
            if (m.find() && SHAPE_PROBLEM.matcher(problem).find()) {
                shapeLines.add(Integer.parseInt(m.group(1)));
            }
        }
        List<String> answer = new ArrayList<>();
        for (String applied : r.applied()) {
            Matcher m = NAMED_LINE.matcher(applied);
            boolean left = false;
            if (m.find()) {
                int start = Integer.parseInt(m.group(1));
                // a line split in two has its second line beside the first, not in its block
                int end = Math.max(blockEnd(lines, start), m.group(2) != null ? Integer.parseInt(m.group(2)) : start);
                left = shapeLines.stream().anyMatch(l -> l >= start && l <= end);
            }
            answer.add(left ? applied + SHAPE_LEFT : applied);
        }
        return answer;
    }

    /** The last line (1-based) of the block of a line: the lines after it that are indented more, or blank. */
    private static int blockEnd(String[] lines, int line) {
        if (line < 1 || line > lines.length) {
            return line;
        }
        int indent = YamlLines.countLeadingSpaces(lines[line - 1]);
        int end = line;
        for (int i = line; i < lines.length; i++) {
            if (lines[i].isBlank()) {
                continue;
            }
            if (YamlLines.countLeadingSpaces(lines[i]) <= indent) {
                break;
            }
            end = i + 1;
        }
        return end;
    }

    /**
     * What the write repairs by itself, said with the problems it still refuses: not that the shape needs no change
     * when the lines of a repair still have a problem of their shape.
     */
    static String repairableNote(List<String> repairable) {
        if (repairable.stream().anyMatch(r -> r.endsWith(SHAPE_LEFT))) {
            return "The write repairs part of the YAML shape by itself (" + String.join("; ", repairable) + "), and the"
                   + " lines marked still have errors of their shape: change them as the errors say. The errors are what"
                   + " the content has with that repaired.";
        }
        return "The YAML shape needs no change from you: the write repairs it by itself (" + String.join("; ", repairable)
               + "). The errors are what the content has with that repaired.";
    }

    private static final Pattern UNCONSUMED_DIRECT = Pattern.compile("sends to (direct:[^,\\s]+), and no route consumes it");

    /**
     * The direct: endpoints a YAML route file just written sends to and no route consumes yet, as a note: not an error,
     * the route is often a file or an edit still to come (CAMEL-24955), but until it is there the exchanges sent to it
     * wait for it, and the reload that adds it cuts them off. Said at the write, the next change goes in one call with
     * camel_edit_file edits (CAMEL-25501). Null when there is none.
     */
    public static UnconsumedDirect unconsumedDirect(Path dir, String file, String content, CamelCatalog catalog) {
        String name = file != null ? file.toLowerCase(Locale.ROOT) : "";
        if (!(name.endsWith(".yaml") || name.endsWith(".yml")) || name.endsWith(".kamelet.yaml")
                || name.endsWith(".kamelet.yml")) {
            return null;
        }
        Set<String> endpoints = new LinkedHashSet<>();
        try {
            for (String msg : EndpointConsumerChecks.validateYamlConsumers(content, dir, file, catalog)) {
                Matcher m = UNCONSUMED_DIRECT.matcher(msg);
                if (m.find()) {
                    endpoints.add(m.group(1));
                }
            }
        } catch (RuntimeException e) {
            // a note only: a content the check cannot read has no note
            return null;
        }
        if (endpoints.isEmpty()) {
            return null;
        }
        String summary = String.join(", ", endpoints) + (endpoints.size() == 1 ? " has" : " have")
                         + " no route consuming " + (endpoints.size() == 1 ? "it" : "them") + " yet";
        return new UnconsumedDirect(
                summary, summary + " (not in this file, nor in the other route files):"
                         + " in dev mode the messages sent there wait for one, and are cut off when a later save reloads this"
                         + " route. If the route goes in this file, add it together with the change that sends to it, in one"
                         + " camel_edit_file call with edits; if it goes in another file, write that file next.");
    }

    /**
     * The direct: endpoints no route consumes yet: the short summary for the message, and the whole note.
     */
    public record UnconsumedDirect(String summary, String note) {
    }

    /**
     * The files of a project directory, subdirectories included, as {@code camel_get_files} lists them. A human answers
     * "which file has the route" with one {@code ls -R}; this gives a model the same in one call: the layout
     * ({@code maven} when the directory is a Maven project, else {@code flat}), the route files and the configuration
     * files named up front, then every file with its path relative to the directory (build output and tooling
     * directories skipped), capped at {@value #MAX_FILES} entries.
     */
    public static JsonObject listFiles(Path dir) {
        List<Path> all = projectFiles(dir);
        boolean maven = Files.isRegularFile(dir.resolve("pom.xml")) && Files.isDirectory(dir.resolve("src/main"));
        JsonArray routeFiles = new JsonArray();
        JsonArray configFiles = new JsonArray();
        JsonArray files = new JsonArray();
        for (Path p : all) {
            String rel = relativePath(dir, p);
            String type = fileType(rel);
            String kind = fileKind(p, rel, type);
            if ("route".equals(kind)) {
                routeFiles.add(rel);
            } else if ("config".equals(kind)) {
                configFiles.add(rel);
            }
            if (files.size() < MAX_FILES) {
                JsonObject entry = new JsonObject();
                entry.put("name", rel);
                entry.put("size", formatSize(size(p)));
                entry.put("type", type);
                if (kind != null) {
                    entry.put("kind", kind);
                }
                files.add(entry);
            }
        }
        JsonObject result = new JsonObject();
        result.put("directory", dir.toString());
        result.put("layout", maven ? "maven" : "flat");
        result.put("routeFiles", routeFiles);
        result.put("configFiles", configFiles);
        result.put("files", files);
        result.put("totalFiles", all.size());
        // a file consumer moves a file it read into .camel (without noop=true), which the listing skips
        Map<String, Integer> consumed = consumedFolders(dir);
        String moved = null;
        if (!consumed.isEmpty()) {
            JsonObject folders = new JsonObject();
            folders.putAll(consumed);
            result.put("consumedFiles", folders);
            moved = String.join(", ", consumed.entrySet().stream().map(e -> e.getKey() + " holds " + e.getValue()
                                                                            + (e.getValue() == 1 ? " file" : " files"))
                    .toList())
                    + " that a file consumer moved there after reading (noop=true leaves the files where they are)";
        }
        if (all.isEmpty()) {
            result.put("message", moved != null ? "The directory has no files, but " + moved : "The directory has no files");
        } else if (moved != null) {
            result.put("note", moved);
        }
        if (all.size() > MAX_FILES) {
            result.put("message", "Listing the first " + MAX_FILES + " of " + all.size()
                                  + " files; routeFiles and configFiles name every route and configuration file");
        }
        if (maven) {
            result.put("hint", "Maven project: routes live under src/main/resources/camel or src/main/java and the"
                               + " configuration under src/main/resources; pass file as the path listed here");
        }
        return result;
    }

    /** The lines camel_get_files reads of a file by default. */
    static final int READ_LINES = 2000;

    /**
     * The most characters of a file in one answer of camel_get_files: a 3.6 MB file was an answer of 4.5 MB, about a
     * million tokens (CAMEL-26932).
     */
    static final int READ_CHARS = 256 * 1024;

    private static int lineArg(Map<String, String> args, String name) {
        String value = args.get(name);
        if (value == null || value.isBlank()) {
            return 0;
        }
        try {
            return Integer.parseInt(value.trim());
        } catch (NumberFormatException e) {
            throw new ToolExecutionException(name + " must be a number of lines: " + value);
        }
    }

    /** One file of a project directory with its content, as {@code camel_get_files} reads it. */
    public static JsonObject readFile(Path dir, String file) {
        return readFile(dir, file, 0, 0);
    }

    /**
     * One file of a project directory with its content, as {@code camel_get_files} reads it: the whole file when it is
     * small, else the lines from the offset (from 1), at most the limit ({@value #READ_LINES} by default) and
     * {@value #READ_CHARS} characters, with what was left out and the offset to read on from.
     *
     * @param offset the first line, from 1; 0 for the first
     * @param limit  how many lines; 0 for {@value #READ_LINES}
     */
    public static JsonObject readFile(Path dir, String file, int offset, int limit) {
        Path path = resolveFile(dir, file);
        if (!Files.isRegularFile(path)) {
            String elsewhere = elsewhere(dir, path, "; ");
            throw new ToolExecutionException(
                    "No such file: " + file + " in " + dir
                                             + (!elsewhere.isEmpty()
                                                     ? elsewhere
                                                     : "; call camel_get_files without file to list them (routeFiles"
                                                       + " names the routes)"));
        }
        JsonObject result = new JsonObject();
        result.put("file", file);
        result.put("directory", dir.toString());
        result.put("size", formatSize(size(path)));
        result.put("type", fileType(file));
        int from = Math.max(1, offset);
        int max = limit > 0 ? limit : READ_LINES;
        StringBuilder window = new StringBuilder();
        int lines = 0;
        int to = from - 1;
        boolean cutLine = false;
        boolean full = false;
        try (BufferedReader reader = Files.newBufferedReader(path, StandardCharsets.UTF_8)) {
            String line;
            while ((line = reader.readLine()) != null) {
                lines++;
                if (lines < from || full) {
                    continue;
                }
                if (lines - from >= max || window.length() + line.length() + 1 > READ_CHARS) {
                    if (window.isEmpty()) {
                        // one line longer than an answer may be
                        window.append(line, 0, Math.min(line.length(), READ_CHARS)).append('\n');
                        to = lines;
                        cutLine = line.length() > READ_CHARS;
                    }
                    full = true;
                    continue;
                }
                window.append(line).append('\n');
                to = lines;
            }
        } catch (IOException e) {
            throw new ToolExecutionException("Cannot read " + path + ": " + e.getMessage());
        }
        if (from == 1 && to == lines && !cutLine) {
            // all of it, as it is in the file (its line endings, and the end without a newline)
            result.put("content", read(path));
            return result;
        }
        result.put("content", window.toString());
        result.put("lines", lines);
        if (to < from) {
            result.put("message", "The file has " + lines + " lines, so there are none from line " + from);
            return result;
        }
        result.put("from", from);
        result.put("to", to);
        StringBuilder message = new StringBuilder("The content is lines " + from + " to " + to + " of " + lines);
        if (cutLine) {
            message.append(" (line ").append(to).append(" is cut after ").append(READ_CHARS).append(" characters)");
        }
        if (to < lines) {
            message.append("; call camel_get_files with offset=").append(to + 1).append(" for the next lines");
        }
        result.put("message", message.toString());
        return result;
    }

    /**
     * Where each route of a running integration comes from, mapped onto the files of the project directory. The status
     * document's {@code routes[].source} names what the runtime loaded: a jar entry for an exported project
     * ({@code nested:.../target/app.jar/!BOOT-INF/classes/!/camel/foo.camel.yaml:4}), a {@code classpath:} or
     * {@code file:} resource, or a Java class; the answer is the path a model can read and edit
     * ({@code src/main/resources/camel/foo.camel.yaml}) with the line, or the location as given with {@code missing}
     * when no such file exists under the directory.
     *
     * @param routes the status document's routes (maps with {@code routeId} and {@code source}), may be null
     */
    public static JsonArray routeSources(Collection<?> routes, Path dir) {
        JsonArray out = new JsonArray();
        if (routes == null) {
            return out;
        }
        for (Object o : routes) {
            if (!(o instanceof Map<?, ?> r) || !(r.get("source") instanceof String source) || source.isBlank()) {
                continue;
            }
            SourceLocation loc = sourceLocation(source, dir);
            JsonObject e = new JsonObject();
            if (r.get("routeId") != null) {
                e.put("routeId", String.valueOf(r.get("routeId")));
            }
            e.put("file", loc.file());
            if (loc.line() > 0) {
                e.put("line", loc.line());
            }
            if (!loc.exists()) {
                e.put("missing", true);
            }
            out.add(e);
        }
        return out;
    }

    record SourceLocation(String file, int line, boolean exists) {
    }

    /** Maps one route source location onto a file under the directory; see {@link #routeSources}. */
    static SourceLocation sourceLocation(String source, Path dir) {
        String s = source.trim();
        int line = 0;
        int colon = s.lastIndexOf(':');
        if (colon > 0 && colon < s.length() - 1) {
            String suffix = s.substring(colon + 1);
            if (suffix.chars().allMatch(Character::isDigit)) {
                try {
                    line = Integer.parseInt(suffix);
                    s = s.substring(0, colon);
                } catch (NumberFormatException e) {
                    // too many digits for a line number: leave the location as it is
                }
            }
        }
        String rel;
        int bang = s.lastIndexOf("!/");
        if (bang >= 0) {
            rel = s.substring(bang + 2);
        } else if (s.startsWith("classpath:")) {
            rel = s.substring("classpath:".length());
        } else if (s.startsWith("file:")) {
            rel = s.substring("file:".length());
        } else {
            rel = s;
        }
        rel = rel.replace('\\', '/');
        try {
            Path abs = Path.of(rel);
            if (abs.isAbsolute() && Files.isRegularFile(abs)) {
                return new SourceLocation(abs.startsWith(dir) ? relativePath(dir, abs) : abs.toString(), line, true);
            }
        } catch (InvalidPathException e) {
            // not a path on this system; try it as a relative location below
        }
        while (rel.startsWith("/")) {
            rel = rel.substring(1);
        }
        List<String> candidates = new ArrayList<>();
        candidates.add("src/main/resources/" + rel);
        candidates.add("src/main/java/" + rel);
        if (!rel.contains("/") && !rel.contains(".java") && rel.contains(".")) {
            // a Java route named by its class: org.acme.MyRoute
            candidates.add("src/main/java/" + rel.replace('.', '/') + ".java");
        }
        candidates.add(rel);
        for (String c : candidates) {
            try {
                Path p = dir.resolve(c).normalize();
                if (p.startsWith(dir) && Files.isRegularFile(p)) {
                    return new SourceLocation(c, line, true);
                }
            } catch (InvalidPathException e) {
                // skip
            }
        }
        // last resort: a file of that name anywhere in the project (a flat layout, a file that moved)
        String leaf = rel.substring(rel.lastIndexOf('/') + 1);
        if (!leaf.isEmpty()) {
            for (Path p : projectFiles(dir)) {
                if (p.getFileName().toString().equals(leaf)) {
                    return new SourceLocation(relativePath(dir, p), line, true);
                }
            }
        }
        return new SourceLocation(rel, line, false);
    }

    /** The regular files under the directory, sorted by path, build and tooling directories skipped. */
    static List<Path> projectFiles(Path dir) {
        List<Path> files = new ArrayList<>();
        try {
            Files.walkFileTree(dir, EnumSet.noneOf(FileVisitOption.class), MAX_DEPTH, new SimpleFileVisitor<>() {
                @Override
                public FileVisitResult preVisitDirectory(Path d, BasicFileAttributes attrs) {
                    if (d.equals(dir)) {
                        return FileVisitResult.CONTINUE;
                    }
                    String name = d.getFileName().toString();
                    return SKIPPED_DIRS.contains(name) || name.startsWith(".")
                            ? FileVisitResult.SKIP_SUBTREE : FileVisitResult.CONTINUE;
                }

                @Override
                public FileVisitResult visitFile(Path f, BasicFileAttributes attrs) {
                    if (attrs.isRegularFile() && !f.getFileName().toString().startsWith(".")) {
                        files.add(f);
                    }
                    return files.size() >= SCAN_LIMIT ? FileVisitResult.TERMINATE : FileVisitResult.CONTINUE;
                }

                @Override
                public FileVisitResult visitFileFailed(Path f, IOException e) {
                    return FileVisitResult.CONTINUE;
                }
            });
        } catch (IOException e) {
            throw new ToolExecutionException("Cannot list " + dir + ": " + e.getMessage());
        }
        files.sort(Comparator.comparing((Path p) -> relativePath(dir, p), String.CASE_INSENSITIVE_ORDER));
        return files;
    }

    static String relativePath(Path dir, Path p) {
        return dir.relativize(p).toString().replace('\\', '/');
    }

    /**
     * What a file is to Camel: {@code route} (a YAML, XML or Java file that defines routes, judged by its first lines),
     * {@code config} ({@code application*.properties} or {@code .yaml}), {@code pom}, or null for anything else.
     */
    static String fileKind(Path p, String rel, String type) {
        String leaf = rel.substring(rel.lastIndexOf('/') + 1).toLowerCase(Locale.ROOT);
        if (leaf.equals("pom.xml")) {
            return "pom";
        }
        if (leaf.startsWith("application") && ("properties".equals(type) || "yaml".equals(type))) {
            return "config";
        }
        if (leaf.endsWith(".camel.yaml") || leaf.endsWith(".camel.xml")) {
            return "route";
        }
        if ("yaml".equals(type) || "xml".equals(type) || "java".equals(type)) {
            String head = head(p);
            if (head != null && isRouteSource(type, head)) {
                return "route";
            }
        }
        return null;
    }

    static boolean isRouteSource(String type, String head) {
        return switch (type) {
            case "yaml" -> YAML_ROUTE.matcher(head).find();
            case "xml" -> head.contains("<routes") || head.contains("<route ") || head.contains("<route>")
                    || head.contains("<camelContext") || head.contains("<routeTemplates") || head.contains("<rests")
                    || head.contains("<routeConfigurations");
            case "java" -> head.contains("RouteBuilder");
            default -> false;
        };
    }

    /** The first bytes of a file, enough to tell what it defines; null when it cannot be read. */
    private static String head(Path p) {
        try (var in = Files.newInputStream(p)) {
            return new String(in.readNBytes(8192), StandardCharsets.UTF_8);
        } catch (IOException e) {
            return null;
        }
    }

    /**
     * What a file tool does with its file, which decides whether a missing directory is created, and which argument the
     * source goes in.
     */
    public enum FileAccess {
        /** Reads the file ({@code camel_get_files}). */
        READ(null),
        /** Reads the file, or validates the content given for it ({@code camel_validate_source}). */
        VALIDATE("content"),
        /** Changes the file ({@code camel_edit_file}). */
        EDIT(null),
        /** Writes the file ({@code camel_write_file}): the only one to create a missing directory. */
        WRITE("content");

        private final String sourceArgument;

        FileAccess(String sourceArgument) {
            this.sourceArgument = sourceArgument;
        }
    }

    /**
     * The file of a file tool call: the project directory it is in, the path relative to it as the answers name it, and
     * the path itself.
     */
    public record FileTarget(Path directory, String file, Path path) {
    }

    /**
     * Where the file of a file tool call is, the same way for {@code camel_validate_source}, {@code camel_get_files},
     * {@code camel_edit_file} and {@code camel_write_file} (CAMEL-26398):
     * <ul>
     * <li>the directory is the {@code directory} argument, else the default directory (the TUI's selection,
     * {@code camel ask}'s project), else the root directory (the only root of an MCP client); without any of them the
     * answer says what to pass;</li>
     * <li>the file is a path relative to the directory, or an absolute path inside it, which is made relative;</li>
     * <li>only {@code camel_write_file} creates a missing {@code directory}, and only inside the default or root
     * directory; elsewhere the answer names the existing directory to pass, with the subdirectory in the file.</li>
     * </ul>
     * The file always stays inside the directory, with symbolic links resolved: an absolute path, or a link in the
     * project, is never a way to read or write another file of the disk, and an absolute file never names the
     * directory.
     *
     * @throws ToolExecutionException when the call does not say where the file is, or the file is not inside the
     *                                directory
     */
    public static FileTarget fileTarget(ToolContext ctx, String directory, String file, FileAccess access) {
        Path given = checkFileName(file, access);
        Path dir;
        if (directory != null && !directory.isBlank()) {
            try {
                dir = Path.of(directory).toAbsolutePath().normalize();
            } catch (InvalidPathException e) {
                throw new ToolExecutionException("Not a valid directory: " + directory);
            }
            if (!Files.isDirectory(dir)) {
                missingDirectory(ctx, dir, file, access);
            }
        } else {
            Path project = ctx.projectDirectory();
            if (project == null) {
                throw new ToolExecutionException(
                        "directory is required: pass directory, the absolute project directory with the source files,"
                                                 + " and file relative to it"
                                                 + (given.isAbsolute() ? " (an absolute file must be inside it)" : ""));
            }
            dir = project.toAbsolutePath().normalize();
            if (!Files.isDirectory(dir)) {
                throw new ToolExecutionException("No such directory: " + dir);
            }
        }
        Path path = resolveFile(dir, file);
        return new FileTarget(dir, relativePath(dir, path), path);
    }

    /**
     * The file name of a call, refused when it is missing, not a path, or the source itself: a model that put the YAML
     * of a route in {@code file} was answered with the whole YAML as a file it could not find.
     */
    static Path checkFileName(String file, FileAccess access) {
        if (file == null || file.isBlank()) {
            throw new ToolExecutionException("file is required");
        }
        if (file.indexOf('\n') >= 0) {
            throw new ToolExecutionException(
                    "file has several lines, so it is not a file name: file names the file, e.g. "
                                             + DEFAULT_SOURCE_FILE
                                             + (access.sourceArgument != null
                                                     ? ", and the source goes in " + access.sourceArgument : ""));
        }
        try {
            return Path.of(file);
        } catch (InvalidPathException e) {
            throw new ToolExecutionException("Not a valid file path: " + file);
        }
    }

    /**
     * Checks a directory the call names that is not there: a write creates it when it is inside the default or root
     * directory, an existing project directory. Otherwise it is refused, and a write is told the existing directory to
     * pass, with the subdirectory in the file, whose directories the write creates.
     */
    private static void missingDirectory(ToolContext ctx, Path dir, String file, FileAccess access) {
        if (Files.exists(dir, LinkOption.NOFOLLOW_LINKS)) {
            throw new ToolExecutionException(dir + " is not a directory");
        }
        if (access == FileAccess.WRITE) {
            Path project = ctx.projectDirectory();
            Path realProject = project != null && Files.isDirectory(project)
                    ? realPath(project.toAbsolutePath().normalize()) : null;
            Path realDir = realPath(dir);
            if (realProject != null && realDir != null && realDir.startsWith(realProject)) {
                return;
            }
            // the nearest directory that is there, not a link that may lead out of the project
            Path existing = dir.getParent();
            while (existing != null && !Files.isDirectory(existing, LinkOption.NOFOLLOW_LINKS)) {
                existing = existing.getParent();
            }
            Path target = existing != null ? dir.resolve(file).normalize() : null;
            if (target != null && target.startsWith(existing) && !target.equals(existing)) {
                // the arguments of the call to make, as the model writes them (no escaped slashes)
                throw new ToolExecutionException(
                        "No such directory: " + dir + "; pass the existing project directory as directory and the"
                                                 + " subdirectory in file, which is created: {\"directory\":\""
                                                 + existing.toString().replace('\\', '/') + "\",\"file\":\""
                                                 + relativePath(existing, target) + "\"}");
            }
        }
        throw new ToolExecutionException("No such directory: " + dir);
    }

    /** As {@link #elsewhere(Path, Path, String)} for the file of a call. */
    private static String elsewhere(FileTarget target, String prefix) {
        return elsewhere(target.directory(), target.path(), prefix);
    }

    /**
     * Where a file that is not at the path is under the directory: the files of that name in its subdirectories, as
     * {@code camel/order-intake.yaml exists: pass file camel/order-intake.yaml} after the prefix, or an empty string
     * when there is none. A model that knew the name passed it relative to the wrong directory.
     */
    static String elsewhere(Path dir, Path path, String prefix) {
        if (path == null || path.getFileName() == null || !Files.isDirectory(dir)) {
            return "";
        }
        String name = path.getFileName().toString();
        List<String> found;
        try {
            // the walk of the listing: bounded, without build output, VCS and hidden directories, and links not followed
            found = projectFiles(dir).stream().filter(p -> p.getFileName().toString().equals(name) && !p.equals(path))
                    .map(p -> relativePath(dir, p)).limit(3).toList();
        } catch (ToolExecutionException e) {
            return "";
        }
        if (found.isEmpty()) {
            return "";
        }
        return prefix + (found.size() == 1
                ? found.get(0) + " exists: pass file " + found.get(0)
                : String.join(", ", found) + " exist: pass file as the one you mean");
    }

    /** The --stub and --stub-answers options of camel run, for the arguments that are given. */
    static List<String> stubArguments(String stub, String stubAnswers, Path dir) {
        List<String> answer = new ArrayList<>(stubArguments(stub));
        if (stubAnswers != null && !stubAnswers.isBlank()) {
            answer.add("--stub-answers=" + resolveFile(dir, stubAnswers));
        }
        return answer;
    }

    /** The --stub option of camel run for the stub argument; none without it. */
    static List<String> stubArguments(String stub) {
        if (stub == null || stub.isBlank()) {
            return List.of();
        }
        String value = stub.replaceAll("\\s+", "");
        if (!value.matches("[\\w*,.+-]+")) {
            throw new ToolExecutionException(
                    "stub must be the names of components, comma-separated, such as http,sql; or remote or all, was: " + stub);
        }
        return List.of("--stub=" + value);
    }

    /**
     * A file path relative to the directory (subdirectories allowed, as {@code camel_get_files} lists them), or an
     * absolute path inside the directory. The file must stay inside the directory with symbolic links resolved: a path
     * that leaves it, or that a link in it leads out of, is refused (CAMEL-26398).
     */
    public static Path resolveFile(Path dir, String file) {
        if (file == null || file.isBlank()) {
            throw new ToolExecutionException("file is required");
        }
        Path base = dir.toAbsolutePath().normalize();
        Path given;
        try {
            given = Path.of(file);
        } catch (InvalidPathException e) {
            throw new ToolExecutionException("Not a valid file path: " + file);
        }
        Path path = base.resolve(given).normalize();
        boolean lexicallyInside = path.startsWith(base) && !path.equals(base);
        if (!given.isAbsolute() && !lexicallyInside) {
            throw new ToolExecutionException("file must stay inside the directory " + base + ": " + file);
        }
        Path realBase = realPath(base);
        Path realFile = realPath(path);
        if (realBase == null || realFile == null || !realFile.startsWith(realBase) || realFile.equals(realBase)) {
            throw new ToolExecutionException(
                    given.isAbsolute()
                            ? "file " + file + " is not inside the directory " + base
                              + ": pass file relative to the directory, or the absolute path of a file inside it"
                            : "file must stay inside the directory " + base + ": " + file
                              + " (a symbolic link leads out of it)");
        }
        if (!lexicallyInside) {
            // inside only through a link of the path: on macOS /tmp is /private/tmp, and a client may name either
            path = base.resolve(realBase.relativize(realFile));
        }
        return path;
    }

    /**
     * The path with its symbolic links resolved; for a path that is not there yet (a file or directory a write
     * creates), the real path of its nearest existing parent with the rest of the path. Null when it cannot be
     * resolved, such as a link to nothing, which a write would follow out of the directory.
     */
    static Path realPath(Path path) {
        Path existing = path;
        while (existing != null && !Files.exists(existing, LinkOption.NOFOLLOW_LINKS)) {
            existing = existing.getParent();
        }
        if (existing == null) {
            return null;
        }
        try {
            return existing.toRealPath().resolve(existing.relativize(path)).normalize();
        } catch (IOException e) {
            return null;
        }
    }

    private static String read(Path path) {
        try {
            return Files.readString(path, StandardCharsets.UTF_8);
        } catch (IOException e) {
            throw new ToolExecutionException("Cannot read " + path + ": " + e.getMessage());
        }
    }

    private static long size(Path p) {
        try {
            return Files.size(p);
        } catch (IOException e) {
            return 0;
        }
    }

    static String formatSize(long bytes) {
        if (bytes < 1024) {
            return bytes + " B";
        }
        if (bytes < 1024 * 1024) {
            return String.format(Locale.ROOT, "%.1f KB", bytes / 1024.0);
        }
        return String.format(Locale.ROOT, "%.1f MB", bytes / (1024.0 * 1024));
    }

    static String fileType(String name) {
        String lower = name.toLowerCase(Locale.ROOT);
        int dot = lower.lastIndexOf('.');
        if (dot < 0) {
            return "other";
        }
        return switch (lower.substring(dot + 1)) {
            case "yaml", "yml" -> "yaml";
            case "xml" -> "xml";
            case "java" -> "java";
            case "properties" -> "properties";
            case "groovy", "js", "kts", "py" -> "script";
            case "json" -> "json";
            case "md", "adoc", "txt" -> "text";
            default -> "other";
        };
    }

    // ---- argument helpers ----

    /** The Camel version of the CLI's own catalog: the catalog tools answer for it when no version is set. */
    private static final String OWN_VERSION = CatalogVersion.OWN;

    /**
     * Applies the camelVersion argument of the call when that version is in use ({@link CatalogVersion#decide}), and
     * returns the note for the answer, or null: when the argument was not applied, or when it was applied and the
     * answer is for another version than without it. A model added versions nobody gave it (qwen4, Dec 2026), so a
     * version no running integration or project uses is not applied.
     */
    static String applyVersion(ToolContext ctx, Map<String, String> args) {
        String asked = args.get("camelVersion");
        // the version without the argument: the integration's (the context works on one), else the CLI's own
        boolean integration = ctx.camelVersion() != null && !ctx.isCamelVersionOfCall();
        String own = integration ? ctx.camelVersion() : OWN_VERSION;
        String ownOf = integration ? "the integration" : "the Camel CLI";
        CatalogVersion.Decision decision = CatalogVersion.decide(ctx, asked, args.get("directory"));
        if (decision == null || !decision.applied()) {
            if (ctx.isCamelVersionOfCall()) {
                // the version of an earlier call (camel ask keeps its context), or one an MCP server applied that is
                // no longer in use: without the argument the answer is the CLI's
                ctx.setCamelVersionOfCall(null);
            }
            return decision != null ? decision.notAppliedNote(own, ownOf) : null;
        }
        String version = decision.version();
        if (!"the integration".equals(decision.usedBy())) {
            ctx.setCamelVersionOfCall(version);
        }
        String answerFor = version != null ? version : OWN_VERSION;
        if (own == null || CatalogVersion.sameRelease(answerFor, own)) {
            return null;
        }
        return "This answer is for Camel " + answerFor + ", the version of " + decision.usedBy()
               + ". Without camelVersion it is for Camel " + own + ", the version of " + ownOf + ".";
    }

    /** A tool that applies the camelVersion argument first, and whose answer gets the note of that, if any. */
    private static ToolDescriptor.ToolExecutor versioned(ToolDescriptor.ToolExecutor executor) {
        return (ctx, args) -> {
            String note = applyVersion(ctx, args);
            return answerWithVersionNote(executor.execute(ctx, args), note);
        };
    }

    /**
     * Whether the catalog of the version the call answers for has the doc pages: the Camel catalog has them since Camel
     * 4.22, so the catalog of an older version has the options, but no doc page, section or sample. In the local-model
     * benchmark (qwen4, Dec 2026) a model asked 176 times for camelVersion 4.10.0, which nobody gave it, in 4 runs of
     * one example: each section it asked for was not there, although the CLI's own catalog has it, and it asked again.
     */
    private static boolean hasDocPages(ToolContext ctx, CamelCatalog catalog) {
        // the CLI's own catalog has them; every catalog that has the doc pages has the one of the log component
        return ctx.camelVersion() == null || ctx.camelVersion().isBlank() || catalog.asciiDoc("log-component") != null;
    }

    /**
     * The note of an answer from the CLI's own catalog, as the catalog of the version in use has no doc pages; after
     * the note of the version argument when there is one.
     */
    private static String noDocPagesNote(ToolContext ctx, String versionNote) {
        String note = "The catalog of Camel " + ctx.camelVersion() + " has no doc pages (the catalog has them since"
                      + " Camel 4.22), so this answer is for Camel " + OWN_VERSION + ", the version of the Camel CLI.";
        return versionNote != null && versionNote.startsWith("camelVersion ") ? versionNote + " " + note : note;
    }

    /**
     * The answer with the note of {@link #applyVersion(ToolContext, Map)}, when there is one, as its first field: a
     * model reads it before the options. In the benchmark a note at the end of a long answer was ignored.
     */
    static JsonObject withVersionNote(JsonObject answer, String note) {
        if (note == null || answer == null) {
            return answer;
        }
        JsonObject first = new JsonObject();
        first.put("camelVersionNote", note);
        answer.remove("camelVersionNote");
        first.putAll(answer);
        return first;
    }

    /** As {@link #withVersionNote(JsonObject, String)}, for an answer in JSON text; other text gets the note first. */
    private static Object answerWithVersionNote(Object answer, String note) {
        if (note == null) {
            return answer;
        }
        if (answer instanceof JsonObject json) {
            return withVersionNote(json, note).toJson();
        }
        String text = String.valueOf(answer);
        try {
            if (Jsoner.deserialize(text) instanceof JsonObject json) {
                return withVersionNote(json, note).toJson();
            }
        } catch (Exception e) {
            // not JSON: the note goes in front of the text
        }
        return note + "\n\n" + text;
    }

    /**
     * The log of the previous run of the integration (CAMEL-25784): the last run of it that ended, such as one that
     * failed to start, found by the name or pid given, else by the pid selected before. Its message says how that run
     * ended.
     *
     * @param  notRunning             why the integration was not found running, or null when the previous run was asked
     *                                for
     * @throws ToolExecutionException when no previous run matches, or more than one (notRunning, when given)
     */
    private static JsonObject previousLog(ToolContext ctx, Map<String, String> args, ToolExecutionException notRunning) {
        PreviousRun.Info info = previousRun(ctx, args, notRunning);
        JsonObject answer = new JsonObject();
        answer.put("message", (notRunning != null ? info.name() + " is not running. " : "")
                              + "This is the log of its previous run" + (info.pid() > 0 ? " (pid " + info.pid() + ")" : "")
                              + ", which " + info.howItEnded());
        JsonObject previous = new JsonObject();
        previous.put("name", info.name());
        if (info.pid() > 0) {
            previous.put("pid", info.pid());
        }
        previous.put("ended", info.endedAt());
        if (info.exitCode() != null) {
            previous.put("exitCode", info.exitCode());
        }
        if (info.signal() != null) {
            previous.put("signal", info.signal());
        }
        if (info.failure() != null) {
            previous.put("failure", info.failure());
        }
        answer.put("previous", previous);
        answer.putAll(LogFileReader.read(info.log(), integer(args, "limit", 50), args.get("filter"), args.get("level"),
                bool(args, "details", false)));
        return answer;
    }

    /**
     * The error of an integration that is not running, with how its previous run ended when there is one.
     */
    private static ToolExecutionException notRunning(
            ToolContext ctx, Map<String, String> args, ToolExecutionException notRunning) {
        PreviousRun.Info info;
        try {
            info = previousRun(ctx, args, notRunning);
        } catch (ToolExecutionException e) {
            return notRunning;
        }
        return new ToolExecutionException(
                notRunning.getMessage() + ". Its previous run"
                                          + (info.pid() > 0 ? " (pid " + info.pid() + ")" : "") + " " + info.howItEnded()
                                          + ". camel_get_log shows its log.");
    }

    // the one previous run of the name or pid given, else of the pid selected before
    private static PreviousRun.Info previousRun(
            ToolContext ctx, Map<String, String> args, ToolExecutionException notRunning) {
        String name = args.get("name");
        String key = name != null && !name.isBlank() ? name : (ctx.pid() >= 0 ? Long.toString(ctx.pid()) : null);
        List<PreviousRun.Info> found = key != null ? PreviousRun.find(key) : List.of();
        if (found.size() == 1) {
            return found.get(0);
        }
        if (notRunning != null) {
            throw notRunning;
        }
        if (key == null) {
            throw new ToolExecutionException("No integration selected: pass name (an integration name or pid)");
        }
        throw new ToolExecutionException(
                found.isEmpty()
                        ? "No previous run matches '" + key + "'"
                        : "'" + key + "' matches " + found.size() + " previous runs: "
                          + found.stream().map(PreviousRun.Info::name).collect(Collectors.joining(", "))
                          + "; pass the name of one");
    }

    // whether a run of the pid has ended and kept its log
    private static boolean hasPreviousRun(long pid) {
        return pid >= 0 && ProcessHandle.of(pid).map(ph -> !ph.isAlive()).orElse(true)
                && !PreviousRun.find(Long.toString(pid)).isEmpty();
    }

    /**
     * Selects the process the call names, else keeps the selected one, else the only one running.
     *
     * @throws ToolExecutionException when no process can be selected
     */
    private static RuntimeHelper.ProcessInfo selectProcess(ToolContext ctx, Map<String, String> args) {
        String name = args.get("name");
        if (name != null && !name.isBlank()) {
            ctx.selectProcess(name);
        } else if (!ctx.selectSingleProcessIfNone()) {
            throw new ToolExecutionException(
                    "No integration selected: pass name (an integration name or pid); list_processes shows"
                                             + " what runs, camel_run starts one");
        }
        for (RuntimeHelper.ProcessInfo p : RuntimeHelper.discoverProcesses()) {
            if (p.pid() == ctx.pid()) {
                return p;
            }
        }
        return null;
    }

    static String required(Map<String, String> args, String key) {
        String value = args.get(key);
        if (value == null || value.isBlank()) {
            throw new ToolExecutionException(key + " is required");
        }
        return value;
    }

    static boolean bool(Map<String, String> args, String key, boolean defaultValue) {
        String value = args.get(key);
        return value == null || value.isBlank() ? defaultValue : Boolean.parseBoolean(value.trim());
    }

    /**
     * A boolean argument that may be left out: null when it is, and refused when it is not true or false, where
     * {@link Boolean#valueOf(String)} would take {@code yes} for false without a word.
     */
    static Boolean booleanArgument(String key, String value) {
        if (value == null || value.isBlank()) {
            return null;
        }
        String text = value.strip();
        if ("true".equalsIgnoreCase(text) || "false".equalsIgnoreCase(text)) {
            return Boolean.valueOf(text);
        }
        throw new ToolExecutionException(key + " is true or false, not " + text);
    }

    static int integer(Map<String, String> args, String key, int defaultValue) {
        String value = args.get(key);
        if (value == null || value.isBlank()) {
            return defaultValue;
        }
        try {
            return Integer.parseInt(value.trim());
        } catch (NumberFormatException e) {
            return defaultValue;
        }
    }

    /**
     * Marks the failed exchanges of an earlier version of the routes: those that failed before the newest reload of the
     * routes in the log. The errors are kept until the integration restarts, and an agent that read them after a change
     * took them for errors of its new version, and changed routes that already worked.
     */
    static JsonObject markBeforeLastReload(JsonObject errors, long pid, String name) {
        try {
            JsonObject log = LogFileReader.read(pid, name, 1, ReloadOutcome.RELOADED, null);
            if (log.get("lines") instanceof List<?> lines && !lines.isEmpty() && lines.get(0) instanceof JsonObject reload) {
                return markBefore(errors, reload.getString("time"), LocalDateTime.now());
            }
        } catch (Exception e) {
            // no log to tell: the errors as they are
        }
        return errors;
    }

    private static final long RELOAD_MARGIN_MILLIS = 1000;

    /** Marks the errors that failed before the reload at the given time of day; the log keeps the time of day only. */
    static JsonObject markBefore(JsonObject errors, String reloadTime, LocalDateTime now) {
        LocalTime time;
        try {
            time = LocalTime.parse(reloadTime);
        } catch (Exception e) {
            return errors;
        }
        LocalDateTime reload = now.toLocalDate().atTime(time);
        if (reload.isAfter(now)) {
            reload = reload.minusDays(1);
        }
        // the summary is logged after the new routes started: a margin keeps a route that fails at once unmarked
        long reloadMillis = reload.atZone(ZoneId.systemDefault()).toInstant().toEpochMilli() - RELOAD_MARGIN_MILLIS;
        int before = 0;
        if (errors.get("errors") instanceof List<?> entries) {
            for (Object o : entries) {
                if (o instanceof JsonObject e && e.get("timestamp") instanceof Number ts && ts.longValue() < reloadMillis) {
                    e.put("beforeLastReload", true);
                    before++;
                }
            }
        }
        if (before > 0) {
            int since = errors.get("errors") instanceof List<?> entries ? entries.size() - before : 0;
            // first in the answer: the errors before it carry their stack traces, and a model that reads the first
            // few thousand characters of a 60 KB answer never got to a note at the end (r21 of the local-model
            // benchmark)
            putFirst(errors, "note", before + (before == 1 ? " exchange" : " exchanges")
                                     + " failed before the routes were last reloaded (at " + reloadTime + "), so on an"
                                     + " earlier version of the routes (beforeLastReload), "
                                     + (since == 0 ? "and none since" : since + " since")
                                     + "; the errors are kept until the integration restarts");
        }
        return errors;
    }

    /** Puts a key first in an answer, in place: what is read first is the start of the answer. */
    static void putFirst(JsonObject answer, String key, Object value) {
        JsonObject rest = new JsonObject();
        rest.putAll(answer);
        rest.remove(key);
        answer.clear();
        answer.put(key, value);
        answer.putAll(rest);
    }

    /**
     * Marks the log records of an earlier version of the routes: those before the newest reload of the routes in the
     * log. A model that read the ERROR records of camel_get_log after a change took the ones from before its change for
     * errors of its new version, and changed a route that worked (r21 of the local-model benchmark).
     */
    static JsonObject markLogBeforeLastReload(JsonObject log, long pid, String name) {
        try {
            JsonObject reloads = LogFileReader.read(pid, name, 1, ReloadOutcome.RELOADED, null);
            if (reloads.get("lines") instanceof List<?> lines && !lines.isEmpty()
                    && lines.get(0) instanceof JsonObject reload) {
                return markLogBefore(log, reload.getString("time"));
            }
        } catch (Exception e) {
            // no log to tell: the records as they are
        }
        return log;
    }

    /** Marks the records before the reload at the given time of day; the log keeps the time of day only. */
    static JsonObject markLogBefore(JsonObject log, String reloadTime) {
        long reload;
        try {
            // the summary is logged after the new routes started: a margin keeps a route that fails at once unmarked
            reload = LocalTime.parse(reloadTime).toNanoOfDay() - RELOAD_MARGIN_MILLIS * 1_000_000L;
        } catch (Exception e) {
            return log;
        }
        long day = 24L * 3600 * 1_000_000_000L;
        int before = 0;
        int since = 0;
        if (log.get("lines") instanceof List<?> rows) {
            for (Object o : rows) {
                if (!(o instanceof JsonObject r)) {
                    continue;
                }
                long time;
                try {
                    time = LocalTime.parse(r.getString("time")).toNanoOfDay();
                } catch (Exception e) {
                    continue;
                }
                // a log that runs past midnight: the nearer of the two days
                long ahead = reload - time;
                if (ahead > day / 2) {
                    ahead -= day;
                } else if (ahead < -day / 2) {
                    ahead += day;
                }
                if (ahead > 0) {
                    r.put("beforeLastReload", true);
                    before++;
                } else {
                    since++;
                }
            }
        }
        if (before > 0) {
            putFirst(log, "reloadNote", before + (before == 1 ? " record is" : " records are")
                                        + " from before the routes were last reloaded (at " + reloadTime + "), so from"
                                        + " an earlier version of the routes (beforeLastReload)"
                                        + (since == 0 ? "; none is from the current version" : ""));
        }
        return log;
    }

    /**
     * The .camel folders under the directory, with the number of files in each: a file consumer moves a file it read
     * into .camel (its default, without noop=true), so a folder whose files were all read looked empty.
     */
    static Map<String, Integer> consumedFolders(Path dir) {
        Map<String, Integer> answer = new TreeMap<>();
        try {
            Files.walkFileTree(dir, EnumSet.noneOf(FileVisitOption.class), MAX_DEPTH, new SimpleFileVisitor<>() {
                @Override
                public FileVisitResult preVisitDirectory(Path d, BasicFileAttributes attrs) throws IOException {
                    String name = d.getFileName() != null ? d.getFileName().toString() : "";
                    if (".camel".equals(name) && !d.equals(Path.of(System.getProperty("user.home"), ".camel"))) {
                        try (var files = Files.list(d)) {
                            long count = files.filter(Files::isRegularFile).count();
                            if (count > 0) {
                                answer.put(dir.relativize(d).toString().replace('\\', '/'), (int) count);
                            }
                        }
                        return FileVisitResult.SKIP_SUBTREE;
                    }
                    return !d.equals(dir) && (SKIPPED_DIRS.contains(name) || name.startsWith("."))
                            ? FileVisitResult.SKIP_SUBTREE : FileVisitResult.CONTINUE;
                }

                @Override
                public FileVisitResult visitFileFailed(Path f, IOException e) {
                    return FileVisitResult.CONTINUE;
                }
            });
        } catch (IOException e) {
            // nothing to add
        }
        return answer;
    }

    /**
     * Camel JSON-escapes the body of a message dump (MessageHelper), so a JSON body would reach the AI escaped twice (a
     * body like {"orderId":1} showed as {\\"orderId\\":1}). The body values of the errors are unescaped once, as the
     * TUI shows them.
     */
    static JsonObject unescapeBodies(JsonObject errors) {
        Collection<Object> list = errors.getCollection("errors");
        if (list != null) {
            for (Object e : list) {
                if (e instanceof JsonObject error && error.get("message") instanceof JsonObject message
                        && message.get("body") instanceof JsonObject body && body.get("value") instanceof String value) {
                    try {
                        body.put("value", Jsoner.unescape(value));
                    } catch (Exception ex) {
                        // keep the value as it came
                    }
                }
            }
        }
        return errors;
    }

    /** Whether the content is exactly the file's content on disk; false when there is no such file. */
    static boolean sameAsOnDisk(ToolContext ctx, String directory, String file, String content) {
        try {
            Path path = fileTarget(ctx, directory, file, FileAccess.VALIDATE).path();
            return Files.isRegularFile(path) && read(path).strip().equals(content.strip());
        } catch (Exception e) {
            return false;
        }
    }

}
