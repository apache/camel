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

import java.nio.file.Files;
import java.nio.file.Path;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import org.aesh.command.CommandDefinition;
import org.aesh.command.option.Mixin;
import org.aesh.command.option.Option;
import org.aesh.command.option.OptionList;
import org.apache.camel.catalog.CamelCatalog;
import org.apache.camel.catalog.DefaultCamelCatalog;
import org.apache.camel.dsl.jbang.core.commands.MavenResolverMixin;
import org.apache.camel.dsl.jbang.core.commands.Run;
import org.apache.camel.dsl.jbang.core.commands.ai.DataFormatEvaluator;
import org.apache.camel.dsl.jbang.core.common.ActionClient;
import org.apache.camel.dsl.jbang.core.common.ActionClient.ActionResult;
import org.apache.camel.dsl.jbang.core.common.CliException;
import org.apache.camel.dsl.jbang.core.common.CliExitCode;
import org.apache.camel.dsl.jbang.core.common.CommandLineHelper;
import org.apache.camel.dsl.jbang.core.common.CompletionCandidates;
import org.apache.camel.dsl.jbang.core.common.TerminalWidthHelper;
import org.apache.camel.dsl.jbang.core.common.TimeoutConverter;
import org.apache.camel.dsl.jbang.run.common.PathUtils;
import org.apache.camel.dsl.jbang.run.common.VersionHelper;
import org.apache.camel.dsl.jbang.run.common.XmlHelper;
import org.apache.camel.support.BodyFacts;
import org.apache.camel.util.StringHelper;
import org.apache.camel.util.TimeUtils;
import org.apache.camel.util.json.JsonArray;
import org.apache.camel.util.json.JsonObject;
import org.apache.camel.util.json.Jsoner;
import org.jline.jansi.Ansi;

@CommandDefinition(name = "message",
                   description = "Transform message from one format to another, in an empty Camel that it starts in the background",
                   generateHelp = true,
                   footer = {
                           "Examples:",
                           "  camel transform message --body='Hello World' --language=simple --template='Bye ${body}'",
                           "  camel transform message --body=file:orders.csv --dataformat=csv --option=useMaps=true --compare",
                           "  camel transform message --body='[{\"sku\": \"MUG\"}]' --dataformat=jacksonXml --direction=marshal --compare" })
public class TransformMessageAction extends ActionWatchCommand {

    public static class DirectionCompletionCandidates extends CompletionCandidates {

        public DirectionCompletionCandidates() {
        }

        @Override
        public Iterator<String> iterator() {
            return List.of("unmarshal", "marshal").iterator();
        }
    }

    @Option(name = "camel-version", description = "To run using a different Camel version than the default version.")
    String camelVersion;

    @Option(name = "body", description = "Message body to send (prefix with file: to refer to loading message body from file)",
            required = true)
    String body;

    @OptionList(name = "header", valueSeparator = OptionList.NO_SEPARATOR, description = "Message header (key=value)")
    List<String> headers;

    @Option(name = "source",
            description = "Instead of using external template file then refer to an existing Camel route source with inlined Camel language expression in a route. (use :line-number or :id to refer to the exact location of the EIP to use)")
    String source;

    @Option(name = "language", description = "The language to use for message transformation")
    String language;

    @Option(name = "component", description = "The component to use for message transformation")
    String component;

    @Option(name = "dataformat", description = "The dataformat to use for message transformation")
    String dataformat;

    @Option(name = "template",
            description = "The template to use for message transformation (prefix with file: to refer to loading template from file)")
    String template;

    @OptionList(name = "option", valueSeparator = OptionList.NO_SEPARATOR,
                description = "Option for additional configuration of the used language, component or dataformat (key=value)")
    List<String> options;

    @Option(name = "output", description = "File to store output. If none provide then output is printed to console.")
    String output;

    @Option(name = "show-exchange-properties", hasValue = false,
            description = "Show exchange properties from the output message", defaultValue = "false")
    boolean showExchangeProperties;

    @Option(name = "show-headers", hasValue = false, description = "Show message headers from the output message",
            defaultValue = "true")
    boolean showHeaders = true;

    @Option(name = "show-body", hasValue = false, description = "Show message body from the output message",
            defaultValue = "true")
    boolean showBody = true;

    @Option(name = "show-exception", hasValue = false, description = "Show exception and stacktrace for failed transformation",
            defaultValue = "true")
    boolean showException = true;

    @Option(name = "timeout",
            description = "Timeout waiting for message to be transformed, in millis or as a duration such as 30s",
            defaultValue = "20000", converter = TimeoutConverter.class)
    long timeout = 20000;

    @Option(name = "logging-color", hasValue = false, description = "Use colored logging", defaultValue = "true")
    boolean loggingColor = true;

    @Option(name = "pretty", hasValue = false, description = "Pretty print message body when using JSon or XML format")
    boolean pretty;

    @Option(name = "direction", defaultValue = "unmarshal", completer = DirectionCompletionCandidates.class,
            description = "Whether the data format unmarshals or marshals; to marshal, a body of JSON is marshalled as the Map or List it parses to, as a route has it after unmarshal: json")
    String direction = "unmarshal";

    @Option(name = "compare", hasValue = false,
            description = "Show the input and the output message body side by side (one under the other in a narrow terminal), with the Java class of each")
    boolean compare;

    @Option(name = "json", hasValue = false,
            description = "Output the answer of the data format as JSON, as the AI tool camel_eval_dataformat gives it: dataFormat, direction, status, output, outputClass, outputShape and note, or the error")
    boolean json;

    @Mixin
    MavenResolverMixin mavenResolver;

    // the Camel this command started
    volatile long pid;

    private MessageTableHelper tableHelper;
    private CamelCatalog catalog;

    @Override
    public Integer doCall() throws Exception {
        if (dataformat == null) {
            // either source or language/template is required
            if (source == null && template == null && language == null && component == null) {
                printer().printErr("Either source or template and one of language/component must be configured");
                return CliExitCode.USAGE;
            }
            if (source == null && (template == null || language == null && component == null)) {
                printer().printErr("Both template and one of language/component must be configured");
                return CliExitCode.USAGE;
            }
        }

        if (!"unmarshal".equals(direction) && !"marshal".equals(direction)) {
            printer().printErr("--direction is unmarshal or marshal, not " + direction);
            return CliExitCode.USAGE;
        }
        boolean marshal = isMarshal();
        if (marshal && dataformat == null) {
            printer().printErr("--direction=marshal is for a data format: configure --dataformat");
            return CliExitCode.USAGE;
        }
        if (marshal && camelVersion != null && !VersionHelper.isGE(camelVersion, "4.25.0")) {
            printer().printErr("--direction=marshal requires Camel version 4.25 or newer");
            return CliExitCode.USAGE;
        }
        if (json && dataformat == null) {
            printer().printErr("--json is for a data format: configure --dataformat");
            return CliExitCode.USAGE;
        }
        if (json && compare) {
            printer().printErr("--json and --compare are two outputs: configure one of them");
            return CliExitCode.USAGE;
        }

        // does files exists
        if (source != null && source.startsWith("file:")) {
            String s = source.substring(5);
            s = StringHelper.beforeLast(s, ":", s); // remove line number
            Path f = Path.of(s);
            if (!Files.exists(f)) {
                printer().printErr("Source file does not exist: " + f);
                return CliExitCode.FILE_NOT_FOUND;
            }
        }
        if (template != null && template.startsWith("file:")) {
            Path f = Path.of(template.substring(5));
            if (!Files.exists(f)) {
                printer().printErr("Template file does not exist: " + f);
                return CliExitCode.FILE_NOT_FOUND;
            }
        }

        Integer exit;
        try {
            // start a new empty camel in the background
            Run run = getMain().command(new Run());
            // requires camel 4.3 onwards
            if (camelVersion != null && VersionHelper.isLE(camelVersion, "4.2.0")) {
                printer().printErr("This requires Camel version 4.3 or newer");
                return CliExitCode.USAGE;
            }
            exit = run.runTransformMessage(camelVersion, mavenResolver);
            this.pid = run.spawnPid;
            if (exit == 0) {
                exit = super.doCall();
            }
        } finally {
            if (pid > 0) {
                // stop running camel as we are done
                Path parent = CommandLineHelper.getCamelDir();
                Path pidFile = parent.resolve(Long.toString(pid));
                if (Files.exists(pidFile)) {
                    PathUtils.deleteFile(pidFile);
                }
            }
        }

        return exit;
    }

    @Override
    protected Integer doWatchCall() throws Exception {
        JsonObject root = new JsonObject();
        root.put("action", "transform");
        if (source != null) {
            root.put("source", source);
        }
        if (language != null) {
            root.put("language", language);
        }
        if (component != null) {
            root.put("component", component);
        }
        // the input as text, for the side by side view and to marshal the data of JSON
        String input = inputText();
        Object data = null;
        DataFormatEvaluator.Prepared prepared = null;
        if (dataformat != null) {
            // as the AI tool camel_eval_dataformat does, so both answer the same for the same input
            prepared = DataFormatEvaluator.prepare(catalog(),
                    new DataFormatEvaluator.Request(dataformat, isMarshal(), input, optionMap()));
            if ("error".equals(prepared.result().getString("status"))) {
                // an option the data format does not have, which the integration would ignore
                if (json) {
                    printer().println(Jsoner.prettyPrint(prepared.result().toJson(), 2));
                } else {
                    printer().printErr(prepared.result().getString("error"));
                }
                return CliExitCode.USAGE;
            }
            DataFormatEvaluator.configureAction(root, prepared.request(), prepared.data());
            data = prepared.data();
        } else {
            root.put("body", Jsoner.escape(body));
        }
        if (template != null) {
            root.put("template", Jsoner.escape(template));
        }
        if (headers != null) {
            JsonArray arr = new JsonArray();
            for (String h : headers) {
                JsonObject jo = new JsonObject();
                if (!h.contains("=")) {
                    throw CliException.usage("Header must be in key=value format, was: " + h);
                }
                jo.put("key", StringHelper.before(h, "="));
                jo.put("value", StringHelper.after(h, "="));
                arr.add(jo);
            }
            root.put("headers", arr);
        }
        if (options != null && dataformat == null) {
            JsonArray arr = new JsonArray();
            optionMap().forEach((k, v) -> {
                JsonObject jo = new JsonObject();
                jo.put("key", k);
                jo.put("value", v);
                arr.add(jo);
            });
            root.put("options", arr);
        }
        // the Camel this command started
        ActionResult result = ActionClient.execute(pid, root, timeout);
        JsonObject jo = result.reply();
        if (jo == null) {
            // an integration that stopped before it answered is not a timeout
            String error
                    = result.status() == ActionClient.Status.TIMEOUT ? "Transform timeout: " + result.error() : result.error();
            throw new CliException(result.exitCode(), error);
        }
        if (json) {
            JsonObject answer = prepared.result();
            answer.put("evaluatedIn", "an empty Camel this command started (pid " + pid + ")");
            DataFormatEvaluator.readAnswer(jo, answer);
            if (watch) {
                clearScreen();
            }
            printer().println(Jsoner.prettyPrint(answer.toJson(), 2));
            return "ok".equals(answer.getString("status")) ? CliExitCode.OK : CliExitCode.FAILURE;
        }
        printStatusLine(jo);
        String exchangeId = jo.getString("exchangeId");
        JsonObject message = jo.getMap("message");
        JsonObject cause = jo.getMap("exception");
        if (!result.isOk() && message == null && cause == null) {
            // the integration failed the action itself, so there is no message to show
            printer().printErr(result.error());
        }
        if (message != null || cause != null) {
            if (output != null) {
                Path target = Path.of(output);
                String json = jo.toJson();
                if (pretty) {
                    json = Jsoner.prettyPrint(json, 2);
                }
                Files.writeString(target, json);
            }
            if (!showExchangeProperties && message != null) {
                message.remove("exchangeProperties");
            }
            if (!showHeaders && message != null) {
                message.remove("headers");
            }
            if (!showBody && message != null) {
                message.remove("body");
            }
            if (!showException && cause != null) {
                cause = null;
            }
            if (output == null && compare && message != null && cause == null) {
                if (watch) {
                    clearScreen();
                }
                printer().println(compareView(input, data, jo, message));
            } else if (output == null) {
                if (watch) {
                    clearScreen();
                }
                tableHelper = new MessageTableHelper();
                tableHelper.setPretty(pretty);
                tableHelper.setLoggingColor(loggingColor);
                tableHelper.setShowExchangeProperties(showExchangeProperties);
                String table = tableHelper.getDataAsTable(exchangeId, "InOut", null, null, null, message, cause);
                printer().println(table);
            }
        }

        String status = jo.getString("status");
        return "failed".equals(status) || "error".equals(status) ? CliExitCode.FAILURE : CliExitCode.OK;
    }

    private boolean isMarshal() {
        return "marshal".equals(direction);
    }

    /** The options by their name, from key=value. */
    private Map<String, Object> optionMap() {
        Map<String, Object> map = new LinkedHashMap<>();
        if (options != null) {
            for (String h : options) {
                if (!h.contains("=")) {
                    throw CliException.usage("Option must be in key=value format, was: " + h);
                }
                map.put(StringHelper.before(h, "="), StringHelper.after(h, "="));
            }
        }
        return map;
    }

    /**
     * The catalog of this CLI, which names the options of a data format; one of another --camel-version would be
     * downloaded for each call, and the options of a data format seldom change.
     */
    private CamelCatalog catalog() {
        if (catalog == null) {
            catalog = new DefaultCamelCatalog();
        }
        return catalog;
    }

    /** The body as text, read from the file of a body that starts with file:. */
    private String inputText() throws Exception {
        if (body != null && body.startsWith("file:")) {
            Path f = Path.of(body.substring(5));
            if (!Files.exists(f)) {
                throw new CliException(CliExitCode.FILE_NOT_FOUND, "Body file does not exist: " + f);
            }
            return Files.readString(f);
        }
        return body;
    }

    /**
     * The input and the output side by side, each under its Java class (and the shape of a Map or List), so the change
     * of shape is seen by eye: a JSON text in, a Map out.
     */
    private String compareView(String input, Object data, JsonObject jo, JsonObject message) {
        String inTitle;
        String inText;
        if (data != null) {
            String shape = BodyFacts.shape(data);
            inTitle = "Input: " + data.getClass().getName() + (shape != null ? "\n" + shape : "");
            inText = Jsoner.serialize(data).replace("\\/", "/");
        } else {
            inTitle = "Input: java.lang.String";
            inText = input;
        }
        JsonObject out = message.getMap("body");
        String type = out != null ? out.getString("type") : null;
        String shape = jo.getString("bodyShape");
        String outTitle = "Output: " + (type != null ? type : "null") + (shape != null ? "\n" + shape : "");
        String outText;
        if (jo.getString("bodyJson") != null) {
            outText = jo.getString("bodyJson").replace("\\/", "/");
        } else {
            Object value = out != null ? out.get("value") : null;
            outText = value != null ? Jsoner.unescape(value.toString()) : "null";
        }
        if (pretty) {
            inText = prettyText(inText);
            outText = prettyText(outText);
        }
        return SideBySideView.render(inTitle, inText, outTitle, outText, TerminalWidthHelper.getTerminalWidth(),
                loggingColor);
    }

    /**
     * JSON or XML pretty printed, without color, as a column of the view has a width to keep; other text, such as CSV,
     * as it is.
     */
    static String prettyText(String text) {
        if (text == null) {
            return null;
        }
        String t = text.strip();
        try {
            if (t.startsWith("{") || t.startsWith("[")) {
                return Jsoner.prettyPrint(t, 2).stripTrailing();
            } else if (t.startsWith("<")) {
                return XmlHelper.prettyPrint(t, 2).stripTrailing();
            }
        } catch (Exception e) {
            // not JSON or XML after all: as it is
        }
        return text;
    }

    private void printStatusLine(JsonObject jo) {
        // timestamp
        SimpleDateFormat sdf = new SimpleDateFormat("yyyy-MM-dd HH:mm:ss.SSS");
        // an action the integration failed has no timestamp nor elapsed time
        String ts = sdf.format(new Date(jo.getLongOrDefault("timestamp", System.currentTimeMillis())));
        if (loggingColor) {
            printColored(Ansi.ansi().fgBrightDefault().a(Ansi.Attribute.INTENSITY_FAINT).a(ts).reset());
        } else {
            printer().print(ts);
        }
        // pid
        printer().print("  ");
        String p = String.format("%5.5s", this.pid);
        if (loggingColor) {
            printColored(Ansi.ansi().fgMagenta().a(p).reset());
            printColored(Ansi.ansi().fgBrightDefault().a(Ansi.Attribute.INTENSITY_FAINT).a(" --- ").reset());
        } else {
            printer().print(p);
            printer().print(" --- ");
        }
        // status
        printer().print(getStatus(jo));
        // elapsed
        String e = TimeUtils.printDuration(jo.getLongOrDefault("elapsed", 0), true);
        if (loggingColor) {
            printColored(Ansi.ansi().fgBrightDefault().a(" (" + e + ")").reset());
        } else {
            printer().print(" (" + e + ")");
        }
        printer().println();
    }

    private String getStatus(JsonObject r) {
        boolean failed = "failed".equals(r.getString("status")) || "error".equals(r.getString("status"));
        String status;
        if (failed) {
            status = "Failed (exception)";
        } else if (output != null) {
            status = "Output saved to file (success)";
        } else {
            status = "Message transformed (success)";
        }
        if (loggingColor) {
            return Ansi.ansi().fg(failed ? Ansi.Color.RED : Ansi.Color.GREEN).a(status).reset().toString();
        } else {
            return status;
        }
    }

}
