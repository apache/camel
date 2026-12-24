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

import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

import org.apache.camel.CamelContextAware;
import org.apache.camel.Exchange;
import org.apache.camel.Processor;
import org.apache.camel.PropertyBindingException;
import org.apache.camel.catalog.CamelCatalog;
import org.apache.camel.dsl.jbang.core.common.ActionClient;
import org.apache.camel.dsl.jbang.core.common.ScratchContextHelper;
import org.apache.camel.impl.DefaultCamelContext;
import org.apache.camel.spi.DataFormat;
import org.apache.camel.support.BodyFacts;
import org.apache.camel.support.DefaultExchange;
import org.apache.camel.support.PropertyBindingSupport;
import org.apache.camel.support.processor.MarshalProcessor;
import org.apache.camel.support.processor.UnmarshalProcessor;
import org.apache.camel.support.service.ServiceHelper;
import org.apache.camel.tooling.model.DataFormatModel;
import org.apache.camel.util.json.JsonArray;
import org.apache.camel.util.json.JsonObject;
import org.apache.camel.util.json.Jsoner;

/**
 * Tries a data format on a sample body, as unmarshal or marshal does in a route (CAMEL-24908): a model that writes a
 * mapping could not try the data format of it, and wrote it into the route, reloaded and read the log, a cycle for each
 * mistake, such as a List where a Map was meant. The answer is the output with its Java class and its shape, in the
 * running integration when one is selected (which has the classes of an unmarshalType of the project), else in a local
 * scratch context that downloads the data format as camel run does.
 */
public final class DataFormatEvaluator {

    /** The text of an output that an answer shows. */
    static final int MAX_OUTPUT = 20_000;

    private DataFormatEvaluator() {
    }

    /**
     * @param dataFormat the data format by its name in a route, such as json, csv or jacksonXml
     * @param marshal    true to marshal (data to text or bytes), false to unmarshal (text to data)
     * @param body       the sample body: text, or for marshal the JSON text of the data
     * @param options    the options of the data format by their name in a route, or null for none
     */
    public record Request(String dataFormat, boolean marshal, String body, Map<String, Object> options) {
    }

    /**
     * @param  ctx the context; its selected process runs the data format when it has one
     * @return     dataFormat, direction, status, the output with outputClass and outputShape, or the error
     */
    public static JsonObject evaluate(ToolContext ctx, Request request) {
        Prepared prepared = prepare(ctx.catalog(), request);
        JsonObject result = prepared.result();
        Request r = prepared.request();
        Object data = prepared.data();
        String name = r.dataFormat();
        if ("error".equals(result.getString("status"))) {
            // an option the data format does not have
            return result;
        }
        if (ctx.hasProcess()) {
            String version = ActionClient.versionOf(ctx.pid());
            boolean older = version != null && !ActionClient.isAtLeast(version, 4, 25);
            if (older && request.marshal()) {
                // the transform action of an older Camel only unmarshals
                addNote(result, "the integration runs Camel " + version + ", which only unmarshals here (marshal"
                                + " from Camel 4.25 on), so this was marshalled locally");
            } else if (older && request.body() != null && request.body().startsWith("file:")) {
                // the transform action of an older Camel reads a body file:path from its disk
                addNote(result, "the integration runs Camel " + version + ", which reads a body that starts with"
                                + " file: as a file, so this ran locally with the body as text");
            } else {
                result.put("evaluatedIn", "the running integration (pid " + ctx.pid() + ")");
                inProcess(ctx, r, data, result);
                addFeatureHint(ctx, r, result);
                return result;
            }
        }
        result.put("evaluatedIn", "a local scratch context (no integration selected)");
        locally(ctx, r, data, result);
        if ("error".equals(result.getString("status")) && result.get("unknownOption") != null) {
            PropertyBindingException e = (PropertyBindingException) result.remove("unknownOption");
            result.put("error", unknownOption(ctx.catalog(), name, List.of(e.getPropertyName())));
        }
        addFeatureHint(ctx, r, result);
        return result;
    }

    /**
     * The names of the Jackson features, to the error of one the data format does not know: from the Jackson of this
     * process, or of the data format downloaded to run it here.
     */
    private static void addFeatureHint(ToolContext ctx, Request r, JsonObject result) {
        if (!"error".equals(result.getString("status")) || result.getString("error") == null
                || !result.getString("error").contains(" feature: ")) {
            return;
        }
        String error = result.getString("error");
        String gav = artifact(ctx.catalog(), r.dataFormat());
        // the data format downloaded to run it here, else this process's own, else downloaded now (it ran in the
        // integration)
        ClassLoader known = ExpressionEvaluator.downloaded(gav);
        String hint = known != null ? DataFormatNotes.features(error, known, r.marshal()) : null;
        if (hint == null) {
            hint = DataFormatNotes.features(error, DataFormatEvaluator.class.getClassLoader(), r.marshal());
        }
        if (hint == null && known == null && gav != null) {
            ClassLoader downloaded = ExpressionEvaluator.download(gav, new StringBuilder());
            hint = downloaded != null ? DataFormatNotes.features(error, downloaded, r.marshal()) : null;
        }
        if (hint != null) {
            result.put("hint", hint);
        }
    }

    /**
     * A request made ready to run: the name of the data format resolved, and for marshal the data of a JSON body.
     *
     * @param request the request with the resolved name and the options left after resolving it
     * @param data    the Map or List to marshal, or null to send the body as text
     * @param result  the answer so far: dataFormat, direction and the notes of both
     */
    public record Prepared(Request request, Object data, JsonObject result) {
    }

    /**
     * Resolves the data format by its name in a route and, for marshal, the data of a JSON body; camel_eval_dataformat
     * and camel transform message share it, so both answer the same for the same input.
     */
    public static Prepared prepare(CamelCatalog catalog, Request request) {
        JsonObject result = new JsonObject();
        Map<String, Object> options = request.options() != null
                ? new LinkedHashMap<>(request.options()) : new LinkedHashMap<>();
        String name = resolve(catalog, request.dataFormat(), options, result);
        result.put("dataFormat", name);
        result.put("direction", request.marshal() ? "marshal" : "unmarshal");
        Object data = request.marshal() ? ExpressionEvaluator.jsonData(request.body()) : null;
        if (data != null) {
            addNote(result, "the body is JSON text, so the " + (data instanceof Map ? "Map" : "List")
                            + " it parses to is marshalled, as a route has it after unmarshal: json");
        }
        for (String note : new String[] {
                DataFormatNotes.xmlOfData(name, request.marshal(), data), DataFormatNotes.csvHeader(name, options),
                BodyKinds.dataFormatNote(name, request.marshal(), request.body()) }) {
            if (note != null) {
                addNote(result, note);
            }
        }
        List<String> unknown = unknownOptions(catalog, name, options);
        if (!unknown.isEmpty()) {
            result.put("status", "error");
            result.put("error", unknownOption(catalog, name, unknown));
        }
        return new Prepared(new Request(name, request.marshal(), request.body(), options), data, result);
    }

    /**
     * The options the catalog does not have for the data format, by their name in a route, case ignored as the binding
     * does; none for a data format the catalog does not know, such as a bean of the registry. The dataformat endpoint
     * of an integration ignores an option the data format does not have (its properties are lenient), so this is the
     * one place that tells.
     */
    static List<String> unknownOptions(CamelCatalog catalog, String dataFormat, Map<String, Object> options) {
        List<String> unknown = new ArrayList<>();
        if (options.isEmpty()) {
            return unknown;
        }
        DataFormatModel model;
        try {
            model = catalog.dataFormatModel(dataFormat);
        } catch (Exception e) {
            model = null;
        }
        if (model == null || model.getOptions().isEmpty()) {
            return unknown;
        }
        List<String> known = new ArrayList<>();
        model.getOptions().forEach(o -> known.add(o.getName().toLowerCase(Locale.ROOT)));
        // id is the id of the node in a route, not an option of the data format
        known.remove("id");
        for (String name : options.keySet()) {
            if (!known.contains(name.toLowerCase(Locale.ROOT))) {
                unknown.add(name);
            }
        }
        return unknown;
    }

    /**
     * The error of an option the data format does not have names the ones it has, so the next call can pick one rather
     * than guess again.
     */
    static String unknownOption(CamelCatalog catalog, String dataFormat, List<String> unknown) {
        StringBuilder sb = new StringBuilder();
        sb.append("The data format ").append(dataFormat).append(unknown.size() == 1 ? " has no option " : " has no options ")
                .append(String.join(", ", unknown));
        try {
            DataFormatModel model = catalog.dataFormatModel(dataFormat);
            if (model != null && !model.getOptions().isEmpty()) {
                List<String> names = new ArrayList<>();
                model.getOptions().forEach(o -> names.add(o.getName()));
                // id is the id of the node in a route, not an option of the data format
                names.remove("id");
                sb.append("; its options are: ").append(String.join(", ", names));
            }
        } catch (Exception ex) {
            // the catalog does not know it: the error alone
        }
        return sb.toString();
    }

    /**
     * The name of the data format: as a route names it, json is a library of its own (jackson unless the library option
     * says another), which the option library then picks and is not an option of.
     */
    static String resolve(CamelCatalog catalog, String name, Map<String, Object> options, JsonObject result) {
        String given = name == null ? "" : name.strip();
        Object library = options.remove("library");
        if (catalog.dataFormatModel(given) != null) {
            return given;
        }
        List<String> named = new ArrayList<>();
        for (String candidate : catalog.findDataFormatNames()) {
            DataFormatModel model = catalog.dataFormatModel(candidate);
            if (model != null && given.equals(model.getModelName())) {
                named.add(candidate);
            }
        }
        if (named.isEmpty()) {
            return given;
        }
        String wanted = library != null ? library.toString().toLowerCase(Locale.ROOT) : "jackson";
        String answer = named.stream().filter(wanted::equals).findFirst().orElse(named.get(0));
        addNote(result, given + " is the " + answer + " data format"
                        + (library != null ? " (library " + library + ")" : " (library Jackson, the default)"));
        return answer;
    }

    private static void inProcess(ToolContext ctx, Request r, Object data, JsonObject result) {
        String raw;
        try {
            raw = ctx.executeAction("transform", root -> configureAction(root, r, data));
        } catch (ToolExecutionException e) {
            // the error of the data format in the integration, answered as a local one is
            result.put("status", "error");
            result.put("error", e.getMessage());
            return;
        }
        JsonObject reply = Jsoner.deserialize(raw, (JsonObject) null);
        if (reply == null) {
            result.put("status", "error");
            result.put("error", raw);
            return;
        }
        readAnswer(reply, result);
    }

    /**
     * The transform action of the CLI connector for the request; camel_eval_dataformat and camel transform message
     * share it.
     */
    public static void configureAction(JsonObject root, Request r, Object data) {
        root.put("dataformat", r.dataFormat());
        root.put("direction", r.marshal() ? "marshal" : "unmarshal");
        // the transform action unescapes the body, as camel transform message escapes it
        root.put("body", Jsoner.escape(r.body() != null ? r.body() : ""));
        // the sample body as it is: one that starts with file: is not a file for the integration to read
        root.put("bodyIsText", true);
        if (data != null) {
            root.put("data", data);
        }
        if (r.options() != null && !r.options().isEmpty()) {
            JsonArray list = new JsonArray();
            r.options().forEach((k, v) -> {
                JsonObject jo = new JsonObject();
                jo.put("key", k);
                jo.put("value", v instanceof String ? v : Jsoner.serialize(v));
                list.add(jo);
            });
            root.put("options", list);
        }
    }

    /**
     * The answer of the transform action as camel_eval_dataformat gives it: the output with outputClass and
     * outputShape, or the error.
     *
     * @param reply  the reply of the transform action, a failed one too
     * @param result the answer, from {@link #prepare}, which this completes
     */
    public static void readAnswer(JsonObject reply, JsonObject result) {
        String status = reply.getString("status");
        if ("failed".equals(status) || "error".equals(status)) {
            result.put("status", "error");
            result.put("error", ActionClient.result(reply).error());
            return;
        }
        JsonObject message = reply.getMap("message");
        JsonObject body = message != null ? message.getMap("body") : null;
        if (body == null) {
            result.put("status", "error");
            result.put("error", reply.toJson());
            return;
        }
        result.put("status", "ok");
        Object value = body.get("value");
        if (reply.get("bodyJson") != null) {
            result.put("output", cut(json(reply.getString("bodyJson")), result));
            addNote(result, "the output is shown as JSON");
        } else {
            result.put("output", value != null ? cut(Jsoner.unescape(value.toString()), result) : null);
        }
        if (body.get("type") != null && !"null".equals(body.getString("type"))) {
            result.put("outputClass", body.getString("type"));
        }
        if (reply.get("bodyShape") != null) {
            result.put("outputShape", reply.getString("bodyShape"));
        }
    }

    private static void locally(ToolContext ctx, Request r, Object data, JsonObject result) {
        String gav = artifact(ctx.catalog(), r.dataFormat());
        ClassLoader tccl = Thread.currentThread().getContextClassLoader();
        try {
            ClassLoader known = ExpressionEvaluator.downloaded(gav);
            if (runWith(known, r, data, result)) {
                if (known != null) {
                    result.put("downloaded", gav);
                }
                return;
            }
            StringBuilder failure = new StringBuilder();
            ClassLoader downloaded = ExpressionEvaluator.download(gav, failure);
            if (downloaded == null || !runWith(downloaded, r, data, result)) {
                result.put("status", "error");
                result.put("error", "The data format '" + r.dataFormat() + "' is not on the classpath of this process"
                                    + (gav != null ? " and " + gav + " could not be downloaded" : "")
                                    + (failure.isEmpty() ? "" : " (" + failure + ")")
                                    + "; select a running integration that has it (camel_run, then its name)");
                return;
            }
            result.put("downloaded", gav);
        } finally {
            Thread.currentThread().setContextClassLoader(tccl);
        }
    }

    /** Runs the data format with the class loader (null for this process's own); false when it is not found. */
    private static boolean runWith(ClassLoader loader, Request r, Object data, JsonObject result) {
        // without the CLI connector, which would make this process, such as the MCP server, a running integration
        try (DefaultCamelContext context = ScratchContextHelper.withoutCliConnector(new DefaultCamelContext(false))) {
            if (loader != null) {
                context.setApplicationContextClassLoader(loader);
                Thread.currentThread().setContextClassLoader(loader);
            }
            context.start();
            DataFormat format;
            try {
                format = context.createDataFormat(r.dataFormat());
            } catch (Exception e) {
                return false;
            }
            if (format == null) {
                return false;
            }
            try {
                if (!r.options().isEmpty()) {
                    // by their name in a route; one the data format does not have is an error that names it
                    PropertyBindingSupport.build().withCamelContext(context).withTarget(format)
                            .withProperties(new LinkedHashMap<>(r.options())).withMandatory(true).withIgnoreCase(true)
                            .withRemoveParameters(false).bind();
                }
                CamelContextAware.trySetCamelContext(format, context);
                Processor processor = r.marshal() ? new MarshalProcessor(format) : new UnmarshalProcessor(format);
                CamelContextAware.trySetCamelContext(processor, context);
                ServiceHelper.startService(format, processor);
                Exchange exchange = new DefaultExchange(context);
                exchange.getMessage().setBody(data != null ? data : r.body() != null ? r.body() : "");
                processor.process(exchange);
                if (exchange.getException() != null) {
                    throw exchange.getException();
                }
                Object output = exchange.getMessage().getBody();
                result.put("status", "ok");
                result.put("output", text(exchange, output, result));
                if (output != null) {
                    result.put("outputClass", output.getClass().getName());
                    String shape = BodyFacts.shape(output);
                    if (shape != null) {
                        result.put("outputShape", shape);
                    }
                }
                ServiceHelper.stopService(processor, format);
            } catch (PropertyBindingException e) {
                result.put("status", "error");
                if (e.getCause() == null) {
                    // not bound: the data format has no such option, named with the options of the catalog by the
                    // caller, which has the catalog
                    result.put("error", rootCause(e));
                    result.put("unknownOption", e);
                } else {
                    // the data format has the option, but not this value, such as a class that is not found: the
                    // reason, not that the option does not exist, which a model or user read to drop the option
                    // (CAMEL-28823)
                    result.put("error", invalidValue(r.dataFormat(), e));
                    if (e.getValue() instanceof String text && text.startsWith("#")) {
                        addNote(result, "a local scratch context has no beans of the integration, so " + text
                                        + " is not found here");
                    }
                }
            } catch (Exception e) {
                result.put("status", "error");
                result.put("error", rootCause(e));
            }
        } catch (Exception e) {
            // the scratch context did not start or stop
            result.put("status", "error");
            result.put("error", rootCause(e));
        }
        return true;
    }

    /**
     * The output as text: data (a Map or a List) as JSON, which reads better than its toString, else as the context
     * converts it (the bytes of a marshalled body as text); a long one is cut.
     */
    private static String text(Exchange exchange, Object output, JsonObject result) {
        if (output == null) {
            return null;
        }
        String text = null;
        if (output instanceof Map || output instanceof Collection) {
            try {
                text = json(Jsoner.serialize(output));
                addNote(result, "the output is shown as JSON");
            } catch (RuntimeException e) {
                // a value JSON does not have: as the context converts it
            }
        }
        if (text == null) {
            text = exchange.getContext().getTypeConverter().tryConvertTo(String.class, exchange, output);
        }
        if (text == null) {
            text = output.toString();
        }
        return cut(text, result);
    }

    /**
     * JSON as Jsoner writes it, without the escape of a slash, which JSON allows but a reader of a path or a URL in the
     * output does not expect; a backslash of the value stays escaped as two.
     */
    static String json(String serialized) {
        return serialized.replace("\\/", "/");
    }

    /** A long output is cut, and the answer says so. */
    private static String cut(String text, JsonObject result) {
        if (text.length() > MAX_OUTPUT) {
            addNote(result, "the output is " + text.length() + " characters, cut to " + MAX_OUTPUT);
            return text.substring(0, MAX_OUTPUT);
        }
        return text;
    }

    private static String artifact(CamelCatalog catalog, String name) {
        try {
            DataFormatModel model = catalog.dataFormatModel(name);
            if (model != null && model.getArtifactId() != null) {
                return model.getGroupId() + ":" + model.getArtifactId() + ":" + model.getVersion();
            }
        } catch (Exception e) {
            // the catalog does not know it
        }
        return null;
    }

    /** The error of an option of the data format that cannot have the value given, with the reason. */
    static String invalidValue(String dataFormat, PropertyBindingException e) {
        return "The option " + e.getPropertyName() + " of the data format " + dataFormat + " cannot be set to "
               + e.getValue() + ": " + rootCause(e);
    }

    private static String rootCause(Throwable e) {
        Throwable cause = e;
        while (cause.getCause() != null && cause.getCause() != cause) {
            cause = cause.getCause();
        }
        return cause.getMessage() != null ? cause.getMessage() : cause.toString();
    }

    private static void addNote(JsonObject result, String note) {
        result.put("note", result.containsKey("note") ? result.getString("note") + "; " + note : note);
    }
}
