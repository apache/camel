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

import java.net.URI;
import java.net.URISyntaxException;
import java.nio.file.FileSystemNotFoundException;
import java.nio.file.Path;
import java.time.Duration;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Consumer;

import jakarta.enterprise.context.ApplicationScoped;
import jakarta.inject.Inject;

import io.quarkiverse.mcp.server.McpConnection;
import io.quarkiverse.mcp.server.MetaField;
import io.quarkiverse.mcp.server.Root;
import io.quarkiverse.mcp.server.Roots;
import io.quarkiverse.mcp.server.Tool;
import io.quarkiverse.mcp.server.ToolArg;
import io.quarkiverse.mcp.server.ToolCallException;
import io.quarkiverse.mcp.server.ToolGuardrails;
import org.apache.camel.catalog.CamelCatalog;
import org.apache.camel.dsl.jbang.core.commands.ai.CatalogDocs;
import org.apache.camel.dsl.jbang.core.commands.ai.CatalogVersion;
import org.apache.camel.dsl.jbang.core.commands.ai.RepeatedToolCalls;
import org.apache.camel.dsl.jbang.core.commands.ai.ToolContext;
import org.apache.camel.dsl.jbang.core.commands.ai.ToolExecutionException;
import org.apache.camel.dsl.jbang.core.commands.ai.ToolRegistry;
import org.apache.camel.util.json.JsonArray;
import org.apache.camel.util.json.JsonObject;
import org.apache.camel.util.json.Jsoner;
import org.jboss.logging.Logger;

/**
 * The neutral Camel authoring tools shared with {@code camel tui --mcp} (CAMEL-24695): thin MCP wrappers over the
 * {@link ToolRegistry}, so an AI agent gets the same tools, names and answers through either server. The logic lives in
 * camel-jbang-core ({@code AuthoringTools} there); these methods only carry the MCP annotations the access filter works
 * on and pass the arguments through. The class is {@link McpSecured}, so every call goes through the security
 * interceptor (audit, argument sanitisation, secret redaction of the answer).
 * <p>
 * Writing a file is validated first and refused when the content is invalid, but nobody is asked before the write: the
 * MCP client (Claude Code, Cursor, and the others ask before a non read-only tool runs) is where the human sits. The
 * {@code read-only} access level hides the tools that write, run and control.
 */
@McpSecured
@ApplicationScoped
public class AuthoringTools {

    private static final Logger LOG = Logger.getLogger(AuthoringTools.class);

    private static final String NAME_DESC = "Integration name or pid (default: the only one running)";
    private static final String VERSION_DESC = CatalogVersion.ARG_DESC;
    private static final String DIRECTORY_DESC = "Project directory with the source files (absolute path)";
    /**
     * How long a file tool waits for the client's roots, at most: the server's own timeout
     * ({@code quarkus.mcp.server.roots.default-timeout}) is shorter, this is the cap should it be configured off.
     */
    static final Duration ROOTS_WAIT = Duration.ofSeconds(3);

    @Inject
    RepeatedCallSessions repeatedCalls;

    @Inject
    McpSecurityConfig securityConfig;

    @Inject
    CatalogService catalogService;

    @ToolGuardrails(input = McpArgumentGuardrail.class, output = McpArgumentGuardrail.class)
    @Tool(annotations = @Tool.Annotations(readOnlyHint = true, destructiveHint = false, openWorldHint = false),
          description = "Camel catalog documentation of a component, data format, language, EIP, Kamelet, built-in bean or the "
                        + "Java API (description, options, Maven coordinates), with the URI rules of a component. For "
                        + "simple also its syntax rules, functions and operators: count and names by group, or with "
                        + "optionsFilter the matching ones with parameters and examples. optionsFilter checks several "
                        + "options in one call, comma-separated (logStackTrace,maximumRedeliveries). kind=api is the "
                        + "Java API to call from a bean or script (Exchange, Message, CamelContext, AggregationStrategy, "
                        + "...) and the variables a groovy, js, python or java script sees. endpoint validates a URI: "
                        + "unknown or invalid options, missing path. An EIP alias such as fan-out or dedup finds the EIP. "
                        + "includeHeaders=true adds the message headers of a component, includeDoc=true the AsciiDoc "
                        + "page, docPage one of its sections. A component option carries its application.properties "
                        + "key (configKey); a full key (camel.server.port, camel.jbang.dependencies) lists its group. "
                        + "name=citrus-test is the Citrus YAML test DSL (test/*.citrus.it.yaml), docPage one of its "
                        + "actions or endpoints (docPage=endpoints:kafka), or its functions and validation matchers "
                        + "(docPage=functions, docPage=matchers:greaterThan), docPage=examples tests that work with "
                        + "the route they test; name=rest-dsl the Rest DSL pages of the user manual.")
    @MetaField(prefix = "camel.apache.org/", name = "deterministic", type = MetaField.Type.BOOLEAN, value = "true")
    public JsonObject camel_catalog_doc(
            McpConnection connection,
            @ToolArg(description = "Name, e.g. kafka, json (a data format by its YAML name or artifact), simple, timer, choice, split, Exchange, rest-dsl, citrus-test",
                     required = false) String name,
            @ToolArg(description = "Endpoint URI to check, e.g. kafka:orders?brokers=host:9092",
                     required = false) String endpoint,
            @ToolArg(description = "component, dataformat, language, eip, kamelet, bean or api (auto-detected; a bean is a built-in class such as StringAggregationStrategy, with how to declare and use it; api is the Java API to call from a bean or script before writing it: Exchange, Message, CamelContext, Registry, ProducerTemplate, Processor, AggregationStrategy, Predicate, Expression, TypeConverter, or the variables of groovy, js, python, java scripts)",
                     required = false) String kind,
            @ToolArg(description = "common (default: no deprecated or advanced), required, all or false",
                     required = false) String includeOptions,
            @ToolArg(description = "Include the message headers of a component (default false)",
                     required = false) Boolean includeHeaders,
            @ToolArg(description = "Include the full AsciiDoc page (default false)", required = false) Boolean includeDoc,
            @ToolArg(description = CatalogDocs.DOC_PAGE_DESC,
                     required = false) String docPage,
            @ToolArg(description = CatalogDocs.OPTIONS_FILTER_DESC,
                     required = false) String optionsFilter,
            @ToolArg(description = CatalogDocs.OPTIONS_LIMIT_DESC,
                     required = false) Integer limit,
            @ToolArg(description = VERSION_DESC, required = false) String camelVersion) {
        return callDeterministic(connection, "camel_catalog_doc", args("name", name, "endpoint", endpoint, "kind", kind,
                "includeOptions", includeOptions, "includeHeaders", includeHeaders, "includeDoc", includeDoc,
                "docPage", docPage,
                "optionsFilter", optionsFilter, "limit", limit,
                "camelVersion", camelVersion));
    }

    @ToolGuardrails(input = McpArgumentGuardrail.class, output = McpArgumentGuardrail.class)
    @Tool(annotations = @Tool.Annotations(readOnlyHint = true, destructiveHint = false, openWorldHint = false),
          description = "Finds Camel components, data formats, languages, EIPs and Kamelets by a protocol, product, alias or "
                        + "other term that is not the exact name (mqtt, s3, snowflake, csv, fan-out, dedup): best "
                        + "match first with title and description. camel_catalog_doc then gives the options of one.")
    @MetaField(prefix = "camel.apache.org/", name = "deterministic", type = MetaField.Type.BOOLEAN, value = "true")
    public JsonObject camel_catalog_find(
            McpConnection connection,
            @ToolArg(description = "What to look for, e.g. mqtt, s3, database, csv, fan-out; omit to list Kamelets",
                     required = false) String term,
            @ToolArg(description = "component, dataformat, language, eip, kamelet or bean (default: all); bean with an interface name such as AggregationStrategy lists the built-in implementations",
                     required = false) String kind,
            @ToolArg(description = "Kamelets only: source, sink or action", required = false) String type,
            @ToolArg(description = "Maximum matches per kind (default 10, listing 50)", required = false) Integer limit,
            @ToolArg(description = VERSION_DESC, required = false) String camelVersion) {
        return callDeterministic(connection, "camel_catalog_find", args("term", term, "kind", kind, "type", type,
                "limit", limit, "camelVersion", camelVersion));
    }

    @ToolGuardrails(input = McpArgumentGuardrail.class, output = McpArgumentGuardrail.class)
    @Tool(annotations = @Tool.Annotations(readOnlyHint = true, destructiveHint = false, openWorldHint = false),
          description = "For multi-step Camel outcomes, omit name for the recipe index, then use name=recipe:<id> for the full route, options and pitfalls. "
                        + "Use named EIP, component, data format or language samples only for building-block requests or after a "
                        + "'not defined in the schema' error. Check options with camel_catalog_doc and validate with camel_validate_source; "
                        + "with no kind, exact recipe IDs take precedence.")
    @MetaField(prefix = "camel.apache.org/", name = "deterministic", type = MetaField.Type.BOOLEAN, value = "true")
    public JsonObject camel_catalog_sample(
            McpConnection connection,
            @ToolArg(description = "Omit for a problem-level recipe index; pass recipe:<id> for the full recipe. Pass a "
                                   + "building-block name only for an explicit named request or a schema correction.",
                     required = false) String name,
            @ToolArg(description = "eip, component, dataformat or language; needed only when a name is in several "
                                   + "(avro, file)",
                     required = false) String kind,
            @ToolArg(description = "Maximum samples to return (default 2, max 5)", required = false) Integer limit,
            @ToolArg(description = VERSION_DESC, required = false) String camelVersion) {
        return callDeterministic(connection, "camel_catalog_sample",
                args("name", name, "kind", kind, "limit", limit, "camelVersion", camelVersion));
    }

    @ToolGuardrails(input = McpArgumentGuardrail.class, output = McpArgumentGuardrail.class)
    @Tool(annotations = @Tool.Annotations(readOnlyHint = true, destructiveHint = false, openWorldHint = false),
          description = "Validates Camel YAML/Java/XML DSL or .properties source without writing: schema (misspelled options "
                        + "such as logLevel instead of loggingLevel), endpoint URIs, simple expressions, camel.* "
                        + "options, and how each bean under beans: is created (the properties a class built through "
                        + "its builder() accepts, the ways to create a class with no constructor). Use on content "
                        + "before writing it, or on an existing file (no content) to explain a reload error.")
    public JsonObject camel_validate_source(
            McpConnection connection, Roots roots,
            @ToolArg(description = DIRECTORY_DESC + "; needed when no content is given", required = false) String directory,
            @ToolArg(description = "File name; picks the checks by extension, read when no content",
                     required = true) String file,
            @ToolArg(description = "The source to validate", required = false) String content,
            @ToolArg(description = "main or spring-boot (default: pom.xml)",
                     required = false) String runtime,
            @ToolArg(description = VERSION_DESC, required = false) String camelVersion) {
        // the same content without a directory gets the same answer: the third identical call gets a short note
        // (CAMEL-25371)
        return callDeterministic(connection, "camel_validate_source", args("directory", directory, "file", file,
                "content", content, "runtime", runtime, "camelVersion", camelVersion), clientRoot(roots));
    }

    @ToolGuardrails(input = McpArgumentGuardrail.class, output = McpArgumentGuardrail.class)
    @Tool(annotations = @Tool.Annotations(readOnlyHint = true, destructiveHint = false, openWorldHint = false),
          description = "The source files of a project directory, subdirectories included: without file the list, "
                        + "with the route and configuration files named first (routeFiles, configFiles) and, for a "
                        + "running integration, which file and line each route comes from; with file (a path "
                        + "relative to the directory, as listed) its content.")
    public JsonObject camel_get_files(
            Roots roots,
            @ToolArg(description = DIRECTORY_DESC, required = false) String directory,
            @ToolArg(description = "File path relative to the directory, e.g. src/main/resources/camel/foo.camel.yaml,"
                                   + " to read; omitted lists the files",
                     required = false) String file,
            @ToolArg(description = "The first line of the file to read, from 1 (default 1). A large file comes in parts:"
                                   + " the answer says the offset of the next part",
                     required = false) Integer offset,
            @ToolArg(description = "How many lines of the file to read (default 2000)", required = false) Integer limit) {
        return call("camel_get_files", args("directory", directory, "file", file, "offset", offset, "limit", limit), null,
                clientRoot(roots));
    }

    @ToolGuardrails(input = McpArgumentGuardrail.class, output = McpArgumentGuardrail.class)
    @Tool(annotations = @Tool.Annotations(readOnlyHint = false, destructiveHint = true, idempotentHint = true,
                                          openWorldHint = false),
          description = "Writes the complete content of a file in the project directory. YAML and .properties "
                        + "content is validated first; invalid content is not written and the errors are returned. "
                        + "An integration running in dev mode reloads the change, otherwise restart it with "
                        + "camel_control.")
    public JsonObject camel_write_file(
            McpConnection connection,
            Roots roots,
            @ToolArg(description = DIRECTORY_DESC, required = false) String directory,
            @ToolArg(description = "File path relative to the directory (subdirectories are created)",
                     required = true) String file,
            @ToolArg(description = "The complete new content", required = true) String content,
            @ToolArg(description = VERSION_DESC, required = false) String camelVersion) {
        refuseRedacted(content);
        recordWrite(connection);
        return call("camel_write_file", args("directory", directory, "file", file, "content", content,
                "camelVersion", camelVersion), null, clientRoot(roots));
    }

    @ToolGuardrails(input = McpArgumentGuardrail.class, output = McpArgumentGuardrail.class)
    @Tool(annotations = @Tool.Annotations(readOnlyHint = false, destructiveHint = false, openWorldHint = false),
          description = "Changes a file by replacing a snippet: the exact text to find (it must occur once) and "
                        + "what to put there. Validated and reloaded as a write is. Use it to change an existing file, "
                        + "camel_write_file for a new one. A change to several places of the file is given at once in "
                        + "edits, so the file is written and reloaded once, not half done.")
    public JsonObject camel_edit_file(
            McpConnection connection,
            Roots roots,
            @ToolArg(description = DIRECTORY_DESC, required = false) String directory,
            @ToolArg(description = "File path relative to the directory", required = true) String file,
            @ToolArg(description = "The lines to replace as they stand in the file; other indentation is fine when "
                                   + "the lines name one place (or use edits)",
                     required = false) String find,
            @ToolArg(description = "The text to put there; empty removes it", required = false) String replace,
            @ToolArg(description = org.apache.camel.dsl.jbang.core.commands.ai.AuthoringTools.EDITS_DESC,
                     required = false) List<FileEdit> edits,
            @ToolArg(description = VERSION_DESC, required = false) String camelVersion) {
        refuseRedacted(find, replace);
        if (edits != null) {
            for (FileEdit edit : edits) {
                if (edit != null) {
                    refuseRedacted(edit.find(), edit.replace());
                }
            }
        }
        Map<String, String> arguments = args("directory", directory, "file", file, "find", find,
                "edits", editsJson(edits), "camelVersion", camelVersion);
        if (replace != null) {
            // as it is: args() leaves out a blank value, and a replace of only whitespace (a newline, the indentation
            // of a YAML line) then deleted the text it was to replace (CAMEL-26932)
            arguments.put("replace", replace);
        }
        recordWrite(connection);
        return call("camel_edit_file", arguments, null, clientRoot(roots));
    }

    /**
     * A write or change of a file, also one the checks refuse: the model is working on the content, so its catalog
     * reads are counted from zero again.
     */
    private void recordWrite(McpConnection connection) {
        if (repeatedCalls != null) {
            repeatedCalls.recordWrite(connection);
        }
    }

    /**
     * The project directory of a file tool call that names none (CAMEL-26398): the client's only {@code file:} root,
     * asked for only when a call needs it, and only of a client that declares roots. The file stays inside it, as
     * inside a directory the call names.
     */
    static Consumer<ToolContext> clientRoot(Roots roots) {
        return ctx -> {
            if (roots != null && roots.isSupported() && roots.isServerInitiatedRequestSupported()) {
                ctx.setRootDirectory(() -> singleRoot(listRoots(roots)));
            }
        };
    }

    /** The client's roots; none when it does not answer in time or answers with an error. */
    static List<Root> listRoots(Roots roots) {
        try {
            List<Root> list = roots.list().await().atMost(ROOTS_WAIT);
            return list != null ? list : List.of();
        } catch (RuntimeException e) {
            LOG.debugf("The client did not list its roots (%s): file tools take no default directory", e.getMessage());
            return List.of();
        }
    }

    /** The directory of the only {@code file:} root, or null when there is none or more than one. */
    static Path singleRoot(List<Root> roots) {
        Path only = null;
        for (Root root : roots) {
            Path dir = root != null ? fileRoot(root.uri()) : null;
            if (dir == null) {
                continue;
            }
            if (only != null) {
                return null;
            }
            only = dir;
        }
        return only;
    }

    private static Path fileRoot(String uri) {
        if (uri == null) {
            return null;
        }
        try {
            URI parsed = new URI(uri);
            return "file".equalsIgnoreCase(parsed.getScheme()) ? Path.of(parsed).toAbsolutePath().normalize() : null;
        } catch (URISyntaxException | IllegalArgumentException | FileSystemNotFoundException e) {
            return null;
        }
    }

    /**
     * With secret redaction on, camel_get_files answers a secret as the redaction mask; written back, the mask would
     * replace the real secret in the file. So a write or an edit that carries the mask is refused.
     */
    private void refuseRedacted(String... texts) {
        if (securityConfig == null || !securityConfig.isEnabled() || !securityConfig.isRedactionEnabled()) {
            return;
        }
        for (String text : texts) {
            if (text != null && text.contains(McpSecretRedactor.REDACTED)) {
                throw new ToolCallException(
                        "The content contains " + McpSecretRedactor.REDACTED + ", the mask secret redaction "
                                            + "(camel.mcp.security.redaction.enabled) shows in place of a secret; "
                                            + "written back it would replace the real secret, so nothing was "
                                            + "written. Change only the lines without the mask with "
                                            + "camel_edit_file, and leave the secret itself to a human.");
            }
        }
    }

    /** One change of camel_edit_file's edits: the text to find as it stands in the file, and what to put there. */
    public record FileEdit(String find, String replace) {
    }

    /** The edits as the JSON list the shared tool reads, or null when there are none. */
    static String editsJson(List<FileEdit> edits) {
        if (edits == null || edits.isEmpty()) {
            return null;
        }
        JsonArray list = new JsonArray();
        for (FileEdit edit : edits) {
            // a null element stays in the list as {}, on purpose: the shared tool then answers with the shape edits
            // must have, so a malformed call is told rather than half applied
            JsonObject jo = new JsonObject();
            if (edit != null) {
                jo.put("find", edit.find());
                jo.put("replace", edit.replace());
            }
            list.add(jo);
        }
        return list.toJson();
    }

    @ToolGuardrails(input = McpArgumentGuardrail.class, output = McpArgumentGuardrail.class)
    @Tool(annotations = @Tool.Annotations(readOnlyHint = false, destructiveHint = false, openWorldHint = true),
          description = "Starts an integration with camel run in a separate process, in dev mode by default (files reload when written). Returns the pid and log file; camel_get_log, camel_get_errors and camel_control follow it.")
    public JsonObject camel_run(
            @ToolArg(description = "Project directory to run in (absolute path)", required = true) String directory,
            @ToolArg(description = "Source files to run, comma-separated (default: every route file in the"
                                   + " directory); not a Citrus test, which camel test run runs",
                     required = false) String files,
            @ToolArg(description = "Integration name (default: from the first file)", required = false) String name,
            @ToolArg(description = "Dev mode with reload on file change (default true)", required = false) Boolean dev,
            @ToolArg(description = org.apache.camel.dsl.jbang.core.commands.ai.AuthoringTools.STUB_DESC,
                     required = false) String stub,
            @ToolArg(description = org.apache.camel.dsl.jbang.core.commands.ai.AuthoringTools.STUB_ANSWERS_DESC,
                     required = false) String stubAnswers) {
        return call("camel_run", args("directory", directory, "files", files, "name", name, "dev", dev, "stub", stub,
                "stubAnswers", stubAnswers));
    }

    @ToolGuardrails(input = McpArgumentGuardrail.class, output = McpArgumentGuardrail.class)
    @Tool(annotations = @Tool.Annotations(readOnlyHint = false, destructiveHint = false, openWorldHint = true),
          description = "Runs a Citrus test with camel test run, and answers whether it passed: for a failed test the"
                        + " action that failed, its error and first cause, and the last log lines of the integration"
                        + " the test started. The app that runs from the directory is stopped for a test that starts"
                        + " the integration itself, and started again after it.")
    public JsonObject camel_test_run(
            @ToolArg(description = "Project directory to run the test in (absolute path)", required = true) String directory,
            @ToolArg(description = "The test file, relative to the directory, such as test/orders.citrus.it.yaml",
                     required = true) String file,
            @ToolArg(description = "Seconds the test may run before it is stopped (default 300)",
                     required = false) Integer timeout) {
        return call("camel_test_run", args("directory", directory, "file", file, "timeout", timeout));
    }

    @ToolGuardrails(input = McpArgumentGuardrail.class, output = McpArgumentGuardrail.class)
    @Tool(annotations = @Tool.Annotations(readOnlyHint = false, destructiveHint = true, openWorldHint = false),
          description = "Controls a running integration: stop (graceful), kill, restart (picks up edited files "
                        + "without dev mode), stop-routes, start-routes, reset-stats (clears statistics, routes "
                        + "untouched). Never stop, kill or restart unless the user asked for it.")
    public JsonObject camel_control(
            @ToolArg(description = "stop, kill, restart, stop-routes, start-routes or reset-stats",
                     required = true) String action,
            @ToolArg(description = NAME_DESC, required = false) String name) {
        return call("camel_control", args("action", action, "name", name));
    }

    @ToolGuardrails(input = McpArgumentGuardrail.class, output = McpArgumentGuardrail.class)
    @Tool(annotations = @Tool.Annotations(readOnlyHint = true, destructiveHint = false, openWorldHint = false),
          description = "Recent log records of a running integration, newest first, with optional filtering; stack "
                        + "traces only with details. An integration that is not running gets the log of its previous "
                        + "run, such as one that failed to start.")
    public JsonObject camel_get_log(
            @ToolArg(description = NAME_DESC, required = false) String name,
            @ToolArg(description = "Maximum records to return (default 50)", required = false) Integer limit,
            @ToolArg(description = "Case-insensitive substring filter on the message", required = false) String filter,
            @ToolArg(description = "Only this log level (INFO, WARN, ERROR, DEBUG, TRACE)", required = false) String level,
            @ToolArg(description = "Include the stack traces (default false)", required = false) Boolean details,
            @ToolArg(description = "The log of the previous run, the last run of the integration that ended (default false)",
                     required = false) Boolean previous) {
        return call("camel_get_log", args("name", name, "limit", limit, "filter", filter, "level", level,
                "details", details, "previous", previous));
    }

    @ToolGuardrails(input = McpArgumentGuardrail.class, output = McpArgumentGuardrail.class)
    @Tool(annotations = @Tool.Annotations(readOnlyHint = true, destructiveHint = false, openWorldHint = false),
          description = "The failed exchanges of a running integration: routeId, exchangeId, exception with stack "
                        + "trace, body and headers. For an integration that is not running, it says how its previous "
                        + "run ended.")
    public JsonObject camel_get_errors(
            @ToolArg(description = NAME_DESC, required = false) String name) {
        return call("camel_get_errors", args("name", name));
    }

    @ToolGuardrails(input = McpArgumentGuardrail.class, output = McpArgumentGuardrail.class)
    @Tool(annotations = @Tool.Annotations(readOnlyHint = true, destructiveHint = false, openWorldHint = false),
          description = "Evaluates an expression: in the running integration when there is one, else locally, in any "
                        + "language (jsonpath, jq, xpath, groovy: its component is downloaded when needed). Returns "
                        + "the value and its Java class (true/false for a predicate), with the shape of a Map or List, "
                        + "or the syntax error, so check an expression before answering or writing it.")
    public JsonObject camel_eval_expression(
            McpConnection connection,
            @ToolArg(description = "e.g. ${random(1,10)} or ${body} ?: 'none'", required = true) String expression,
            @ToolArg(description = "simple (default), jsonpath, xpath, jq", required = false) String language,
            @ToolArg(description = "Message body", required = false) String body,
            @ToolArg(description = NAME_DESC, required = false) String name,
            // Object, so the schema takes any JSON: a client sends a JSON object, or the text of key=value lines
            @ToolArg(description = org.apache.camel.dsl.jbang.core.commands.ai.AuthoringTools.EVAL_HEADERS_DESC,
                     required = false) Object headers,
            @ToolArg(description = org.apache.camel.dsl.jbang.core.commands.ai.AuthoringTools.EVAL_VARIABLES_DESC,
                     required = false) Object variables,
            @ToolArg(description = org.apache.camel.dsl.jbang.core.commands.ai.AuthoringTools.EVAL_PREDICATE_DESC,
                     required = false) Boolean predicate,
            @ToolArg(description = org.apache.camel.dsl.jbang.core.commands.ai.AuthoringTools.EVAL_RESULT_TYPE_DESC,
                     required = false) String resultType,
            @ToolArg(description = org.apache.camel.dsl.jbang.core.commands.ai.AuthoringTools.EVAL_OPTIONS_DESC,
                     required = false) Object options) {
        // the same expression on the same message gets the same answer: the third identical call gets a short note
        return callDeterministic(connection, "camel_eval_expression", args("expression", expression, "language",
                language, "body", body, "name", name, "headers", limited("headers", jsonText(headers)), "variables",
                limited("variables", jsonText(variables)), "predicate", predicate, "resultType", resultType, "options",
                limited("options", jsonText(options))));
    }

    @ToolGuardrails(input = McpArgumentGuardrail.class, output = McpArgumentGuardrail.class)
    @Tool(annotations = @Tool.Annotations(readOnlyHint = true, destructiveHint = false, openWorldHint = false),
          description = "Tries a data format on a sample body, as marshal or unmarshal in a route: in the running "
                        + "integration when there is one, else locally (downloaded when needed). Returns the output, "
                        + "its Java class and the shape of a Map or List, or the error. An expression or script: "
                        + "camel_eval_expression.")
    public JsonObject camel_eval_dataformat(
            McpConnection connection,
            @ToolArg(description = "Name as in a route, e.g. json, csv, jacksonXml, base64", required = true) String dataFormat,
            @ToolArg(description = "Sample body: text to unmarshal, or JSON of the data to marshal",
                     required = true) String body,
            @ToolArg(description = "unmarshal (default) or marshal", required = false) String direction,
            // Object, so the schema takes any JSON: a client sends a JSON object
            @ToolArg(description = "Options of the data format as in a route, a JSON object",
                     required = false) Object options,
            @ToolArg(description = NAME_DESC, required = false) String name) {
        // the same data format on the same body gets the same answer: the third identical call gets a short note
        return callDeterministic(connection, "camel_eval_dataformat", args("dataFormat", dataFormat, "body", body,
                "direction", direction, "options", limited("options", jsonText(options)), "name", name));
    }

    /**
     * The text of an argument held to the length limit of the string arguments: McpSecurityInterceptor checks the
     * arguments that are strings, and a JSON object is not one.
     */
    String limited(String argument, String text) {
        int max = securityConfig != null
                ? securityConfig.getMaxArgumentLength() : McpSecurityConfig.DEFAULT_MAX_ARGUMENT_LENGTH;
        if (text != null && text.length() > max) {
            throw new ToolCallException(
                    "Argument '" + argument + "' is " + text.length() + " characters long as JSON, over the limit of "
                                        + max + "; nothing was done. Pass fewer or shorter values, or raise"
                                        + " camel.mcp.security.max-argument-length");
        }
        return text;
    }

    /**
     * An argument that is a JSON object or text, as the text the shared tool reads. The server hands a JSON object over
     * as a Map of Maps, Lists, strings, numbers and booleans, which is the JSON of the object for Jsoner.
     */
    static String jsonText(Object value) {
        if (value == null || value instanceof String) {
            return (String) value;
        }
        try {
            return Jsoner.serialize(value);
        } catch (IllegalArgumentException e) {
            // not a value Jsoner knows: its own text, which the shared tool reads or refuses with the reason
            LOG.debug("jsonText: Jsoner cannot serialize {}, falling back to toString()", value.getClass().getSimpleName(), e);
            return value.toString();
        }
    }

    @ToolGuardrails(input = McpArgumentGuardrail.class, output = McpArgumentGuardrail.class)
    @Tool(annotations = @Tool.Annotations(readOnlyHint = true, destructiveHint = false, openWorldHint = true),
          description = "Which Maven dependency provides a class, and how to declare it: the known dependencies "
                        + "camel run downloads by itself (nothing to declare there), a Camel component's artifact per "
                        + "runtime, or with mavenCentral=true a Maven Central search by class name (a guess, marked as "
                        + "such). Answers camel.jbang.dependencies, --dep, and the pom.xml dependency for Camel Main, "
                        + "Spring Boot and Quarkus.")
    public JsonObject camel_dependency_for_class(
            @ToolArg(description = "Fully qualified class name, e.g. org.postgresql.ds.PGSimpleDataSource",
                     required = true) String className,
            @ToolArg(description = "main, spring-boot or quarkus (default: all three pom forms)",
                     required = false) String runtime,
            @ToolArg(description = "Search Maven Central when the class is not in the known dependencies (default "
                                   + "false; needs network, can take up to 40 s)",
                     required = false) Boolean mavenCentral,
            @ToolArg(description = VERSION_DESC, required = false) String camelVersion) {
        return call("camel_dependency_for_class", args("className", className, "runtime", runtime, "mavenCentral",
                mavenCentral, "camelVersion", camelVersion));
    }

    @ToolGuardrails(input = McpArgumentGuardrail.class, output = McpArgumentGuardrail.class)
    @Tool(annotations = @Tool.Annotations(readOnlyHint = true, destructiveHint = false, openWorldHint = false),
          description = "A high-level overview of a project's integrations from its route sources (no running "
                        + "integration needed): routes, entry points, how routes connect (call, hand-off, event), "
                        + "external systems by category, findings (missing routes, cycles, routes without a "
                        + "description), the purpose (the comment at the top of the main file), and the "
                        + "AI-assisted parts of its camel-summary.md (fields starting with ai). When the project "
                        + "runs, running has what happened: the exchanges per route and endpoint since the start, "
                        + "and the last minutes (lastMinutes). Use it to explain a project, then "
                        + "camel_save_project_summary to keep the explanation. "
                        + "With content, describes that route: its steps, components and EIPs.")
    public JsonObject camel_project_overview(
            @ToolArg(description = DIRECTORY_DESC, required = false) String directory,
            @ToolArg(description = "Route source to describe instead of the directory", required = false) String content,
            @ToolArg(description = "File name of content; its extension picks the DSL", required = false) String file,
            @ToolArg(description = VERSION_DESC, required = false) String camelVersion) {
        return call("camel_project_overview",
                args("directory", directory, "content", content, "file", file, "camelVersion", camelVersion));
    }

    @ToolGuardrails(input = McpArgumentGuardrail.class, output = McpArgumentGuardrail.class)
    @Tool(annotations = @Tool.Annotations(readOnlyHint = false, destructiveHint = false, idempotentHint = true,
                                          openWorldHint = false),
          description = "Saves what you wrote about a project into its camel-summary.md, marked as "
                        + "AI-assisted, beside the facts derived from the sources, so people and tools can tell them "
                        + "apart. Call camel_project_overview first. Omitted parts keep what the file has. Route "
                        + "sources are not changed; to put a description into a route, edit the route.")
    public JsonObject camel_save_project_summary(
            @ToolArg(description = DIRECTORY_DESC, required = false) String directory,
            @ToolArg(description = "Two to four sentences on what the project does as a whole",
                     required = false) String overview,
            @ToolArg(description = "One line per capability: name: route ids comma separated | one sentence",
                     required = false) String capabilities,
            @ToolArg(description = "One line per route without a description: route id: short label (two to six words) |"
                                   + " one sentence on what it does and why",
                     required = false) String descriptions,
            @ToolArg(description = "Route ids of plumbing with little business meaning (logging, dead letter, retries),"
                                   + " comma separated",
                     required = false) String utility,
            @ToolArg(description = "One line per decision point of a route (the decisions camel_project_overview"
                                   + " lists): route id / path: short label (two to five words) | one sentence on why"
                                   + " the route decides there",
                     required = false) String steps,
            @ToolArg(description = "The model writing this, recorded in the file", required = false) String model,
            @ToolArg(description = VERSION_DESC, required = false) String camelVersion) {
        return call("camel_save_project_summary", args("directory", directory, "overview", overview,
                "capabilities", capabilities, "descriptions", descriptions, "utility", utility, "steps", steps,
                "model", model, "camelVersion", camelVersion));
    }

    /**
     * As {@link #call(String, Map, CatalogService)} for a deterministic tool: from the third identical call of the
     * connection the answer is a short note that it was already answered (CAMEL-25075). Only successful answers count
     * against the repeat budget; a call that throws does not (CAMEL-25640).
     */
    JsonObject callDeterministic(McpConnection connection, String tool, Map<String, String> args) {
        return callDeterministic(connection, tool, args, null);
    }

    /** As {@link #callDeterministic(McpConnection, String, Map)}, with what the tool's context gets beside the args. */
    JsonObject callDeterministic(
            McpConnection connection, String tool, Map<String, String> args, Consumer<ToolContext> configure) {
        // many catalog reads in a row without a write: the answer also says to write the file (the note of a
        // repeated call says so already)
        String readNote = repeatedCalls != null ? repeatedCalls.readNote(connection, tool) : null;
        JsonObject repeat = repeatedCalls != null ? repeatedCalls.repeatOf(connection, tool, args) : null;
        if (repeat != null) {
            // a catalog read asked again after its note: a tool error, which looks different from every answer before
            // it (a note that is the same text each time did not stop a small model)
            if (Boolean.TRUE.equals(repeat.get(RepeatedToolCalls.REFUSED))) {
                throw new ToolCallException(repeat.getString("note"));
            }
            return repeat;
        }
        JsonObject result;
        try {
            result = call(tool, args, catalogService, configure);
        } catch (ToolCallException e) {
            // a failure that is the answer to the arguments, such as an expression that does not evaluate on the
            // message, counts as an answer, so the third identical call gets a note and the next is refused; a failure
            // to reach the integration does not count (CAMEL-25640, CAMEL-28804)
            if (repeatedCalls != null && isSameEachTime(e)) {
                repeatedCalls.recordFailedAnswer(connection, tool, args, e.getMessage());
            }
            throw e;
        }
        if (repeatedCalls != null) {
            // the same answer as an earlier call with other arguments counts as that call
            JsonObject same = repeatedCalls.sameAnswerOf(connection, tool, args, result);
            if (same != null) {
                if (Boolean.TRUE.equals(same.get(RepeatedToolCalls.REFUSED))) {
                    throw new ToolCallException(same.getString("note"));
                }
                return same;
            }
            repeatedCalls.recordSuccessfulAnswer(connection, tool, args, result);
        }
        if (readNote != null) {
            result.put("nextStep", readNote);
        }
        return result;
    }

    /**
     * Whether a tool error is the answer of the tool to its arguments, so the same call fails the same way each time
     * ({@link ToolExecutionException#isSameEachTime()}).
     */
    static boolean isSameEachTime(ToolCallException e) {
        return e.getCause() instanceof ToolExecutionException te && te.isSameEachTime();
    }

    /** Runs the registry tool of the same name and hands its JSON back; a tool error becomes an MCP tool error. */
    static JsonObject call(String tool, Map<String, String> args) {
        return call(tool, args, null);
    }

    /**
     * Runs the registry tool of the same name and hands its JSON back; a tool error becomes an MCP tool error. When
     * {@code catalogService} is provided, the {@link ToolContext} reuses the shared catalog cache instead of creating a
     * new one per call (CAMEL-25640).
     */
    static JsonObject call(String tool, Map<String, String> args, CatalogService catalogService) {
        return call(tool, args, catalogService, null);
    }

    /**
     * As {@link #call(String, Map, CatalogService)}; {@code configure}, when given, sets up the context of the call,
     * such as where the file tools look for a file the call names without a directory.
     */
    static JsonObject call(
            String tool, Map<String, String> args, CatalogService catalogService, Consumer<ToolContext> configure) {
        try {
            ToolContext ctx = new ToolContext();
            if (configure != null) {
                configure.accept(ctx);
            }
            if (catalogService != null) {
                // the camelVersion of the call applies only when a running integration or the project uses it: a
                // version a model made up is not downloaded, and the tool says so in its answer
                CatalogVersion.Decision decision = args != null
                        ? CatalogVersion.decide(ctx, args.get("camelVersion"), args.get("directory")) : null;
                String camelVersion = decision != null && decision.applied() ? decision.version() : null;
                try {
                    // Set the version first: setCamelVersion() on a fresh context nulls out any previously set catalog,
                    // so the catalog must be set after (or the version set before, so it is a no-op when they match).
                    if (camelVersion != null) {
                        ctx.setCamelVersionOfCall(camelVersion);
                    }
                    CamelCatalog catalog = catalogService.loadCatalog(null, camelVersion, null);
                    ctx.setCatalog(catalog);
                } catch (Exception e) {
                    // catalog load failed: fall through to ToolContext's own lazy-load, which handles the error
                    LOG.debugf("CatalogService.loadCatalog() failed (%s), falling back to ToolContext lazy-load",
                            e.getMessage());
                }
            }
            return McpToolNames.of(RuntimeTools.toJsonObject(ToolRegistry.execute(tool, ctx, args)));
        } catch (ToolExecutionException e) {
            throw new ToolCallException(McpToolNames.of(e.getMessage()), e);
        }
    }

    /**
     * Name and value pairs into the string arguments of the registry. A null or blank value is left out, so an argument
     * the client did not provide, or sent as an empty string, gets the tool's default.
     */
    static Map<String, String> args(Object... pairs) {
        Map<String, String> map = new LinkedHashMap<>();
        for (int i = 0; i + 1 < pairs.length; i += 2) {
            Object value = pairs[i + 1];
            if (value != null && !(value instanceof String str && str.isBlank())) {
                map.put(String.valueOf(pairs[i]), String.valueOf(value));
            }
        }
        return map;
    }
}
