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

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.URLDecoder;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Properties;
import java.util.Set;
import java.util.regex.Pattern;
import java.util.stream.Stream;

import org.apache.camel.cli.connector.RecordedTypes;
import org.apache.camel.util.SensitiveUtils;
import org.apache.camel.util.json.DeserializationException;
import org.apache.camel.util.json.JsonArray;
import org.apache.camel.util.json.JsonObject;
import org.apache.camel.util.json.Jsoner;

/**
 * Records the input messages of a route from the traces of the backlog tracer (CAMEL-26805), as a folder that
 * {@code camel cmd send --body=file:<folder>} sends again: {@code 001.json} (or {@code .xml}, {@code .txt}) with the
 * body, and {@code 001.properties} with its headers. Such a folder feeds a chaos experiment with messages of the real
 * shape, a Citrus test or the send of the TUI.
 * <p>
 * The tracer writes an event as an exchange enters a route ({@code first}), with the message as it came in: that is the
 * message recorded. A body the tracer cut (longer than its bodyMaxChars), or a stream or a file it did not read, is
 * refused rather than written in part. The headers of Camel ({@code Camel*}) are left out, as they would change what a
 * send does (such as CamelHttpUri, where an HTTP producer sends to). Of a message that came in over HTTP, the method,
 * the path and the query are saved apart, as {@code 001.request.properties}, for {@code camel cmd replay}
 * (CAMEL-29019). With the answers, {@code 001.source.json} has the headers of Camel and the Java types of the message,
 * so a replay through a stub gives the route what the real component gave it (CAMEL-29020), and {@code 001.calls.json}
 * has the calls the route made to external systems (see {@link RecordedCalls}).
 */
final class TraceRecorder {

    /** The value of a sensitive header with --mask. */
    static final String MASKED = "xxxxxx";

    // a body the tracer did not record in full: a placeholder of a stream, file or other body it does not read, or
    // a body it cut
    private static final Pattern PLACEHOLDER = Pattern.compile("\\[Body is (?!null\\]).*\\]", Pattern.DOTALL);
    private static final String CLIPPED = "... [Body clipped after ";
    private static final Pattern MESSAGE_FILE
            = Pattern.compile("\\d+(\\.reply|\\.request|\\.source|\\.calls)?\\.(json|xml|txt|properties)");

    /** The status code of an answer over HTTP: the one header of Camel that is a part of the answer. */
    static final String HTTP_CODE = "CamelHttpResponseCode";
    /** In the properties file of an answer: the type of the exception the route failed with. */
    static final String EXCEPTION_TYPE = "CamelExceptionCaught";
    /** In the properties file of an answer: the message of the exception the route failed with. */
    static final String EXCEPTION_MESSAGE = "CamelExceptionMessage";
    // in the message of an exception, for the id of the exchange, which is another one each time
    private static final String EXCHANGE_ID = "<exchangeId>";

    // an object without a text of its own, such as com.foo.Order@1b2c3d
    private static final Pattern OBJECT = Pattern.compile("(?:\\w+\\.)+[\\w$]+@[0-9a-f]{1,8}");

    /** The HTTP request a message came in with: the path and the query (or null) as the client sent them, encoded. */
    record Request(String method, String path, String query) {
    }

    /**
     * What the component a route starts from gave it, that the text of a message does not have.
     *
     * @param headers the headers of Camel, and those that are a Map or a List, as JSON
     * @param types   the types of the body, the values in it and the headers that are not text (see
     *                {@link RecordedTypes})
     */
    record Source(JsonObject headers, JsonObject types) {
    }

    /**
     * A message as it entered the route: its exchange, its body (null when refused) and headers, why it was refused, or
     * null, its HTTP request, or null when it did not come in over HTTP, and what more its source gave, or null.
     */
    record Message(String exchangeId, String body, Map<String, String> headers, String refused, Request request,
            Source source) {

        Message(String exchangeId, String body, Map<String, String> headers, String refused) {
            this(exchangeId, body, headers, refused, null, null);
        }
    }

    /**
     * What a route answered: a body (null when refused) and headers, or the exception it failed with; and why the body
     * was refused, or null.
     */
    record Reply(String body, Map<String, String> headers, String exceptionType, String exceptionMessage, String refused) {

        boolean isFailed() {
            return exceptionType != null;
        }
    }

    /**
     * A message that entered the route, what the route answered (null when it had not answered yet), and the calls it
     * made to external systems.
     */
    record Recorded(Message message, Reply reply, JsonArray calls) {
    }

    /** A message that entered the route and is not answered yet, and its first trace. */
    record Entered(Message message, JsonObject traced) {
    }

    private TraceRecorder() {
    }

    /**
     * The messages that entered the route, in the order of the traces, each exchange once (an exchange can enter a
     * route twice, such as a loop back over direct: the first time counts).
     *
     * @param lines the lines of a trace file: a JSON object with the traces of a batch per line
     * @param route the id of the route
     * @param mask  whether to hide the values of sensitive headers (such as a token)
     * @param seen  the exchanges recorded already, which are skipped, and to which the new ones are added
     */
    static List<Message> messages(List<String> lines, String route, boolean mask, Set<String> seen) {
        List<Message> answer = new ArrayList<>();
        for (JsonObject trace : traces(lines, route)) {
            if (trace.getBooleanOrDefault("first", false)) {
                JsonObject m = trace.getMap("message");
                String exchangeId = m.getString("exchangeId");
                if (exchangeId == null || seen.add(exchangeId)) {
                    answer.add(message(exchangeId, trace, mask));
                }
            }
        }
        return answer;
    }

    /**
     * The messages that entered the route together with what the route answered, in the order the route was done with
     * them. The tracer writes an event as an exchange leaves the route ({@code last}), with the message, or the
     * exception, at the end of the route.
     *
     * @param pending the messages that entered the route, and that it has not answered yet, by exchange: kept from one
     *                call to the next, as the answer can come in a later line
     */
    static List<Recorded> exchanges(
            List<String> lines, String route, boolean mask, Set<String> seen, Map<String, Entered> pending) {
        List<Recorded> answer = new ArrayList<>();
        for (JsonObject trace : traces(lines, route)) {
            JsonObject m = trace.getMap("message");
            String exchangeId = m.getString("exchangeId");
            if (exchangeId == null) {
                continue;
            }
            if (trace.getBooleanOrDefault("first", false)) {
                if (seen.add(exchangeId)) {
                    pending.put(exchangeId, new Entered(message(exchangeId, trace, mask), m));
                }
            } else if (trace.getBooleanOrDefault("last", false)) {
                Entered entered = pending.remove(exchangeId);
                if (entered != null) {
                    // an event written before it was complete may lack the exception
                    Reply reply = trace.getBooleanOrDefault("done", true)
                            ? reply(m, trace.getMap("exception"), mask) : null;
                    answer.add(new Recorded(
                            entered.message(), reply,
                            RecordedCalls.of(
                                    trace.get("calls") instanceof JsonArray calls ? calls : null, entered.traced(), mask)));
                }
            }
        }
        return answer;
    }

    /** The traces of the route in the lines, which have a message. */
    private static List<JsonObject> traces(List<String> lines, String route) {
        List<JsonObject> answer = new ArrayList<>();
        for (String line : lines) {
            JsonObject root;
            try {
                root = (JsonObject) Jsoner.deserialize(line);
            } catch (Exception e) {
                // a line being written, or not a batch of traces
                continue;
            }
            List<Object> traces = root.getCollection("traces");
            if (traces == null) {
                continue;
            }
            for (Object o : traces) {
                if (o instanceof JsonObject trace && route.equals(trace.getString("routeId"))
                        && trace.get("message") instanceof JsonObject) {
                    answer.add(trace);
                }
            }
        }
        return answer;
    }

    private static Message message(String exchangeId, JsonObject trace, boolean mask) {
        JsonObject message = trace.getMap("message");
        Map<String, String> headers = headers(message, mask, false);
        Request request = request(trace.getString("endpointUri"), message, mask);
        Body body = body(message);
        if (request != null && isForm(headers) && message.get("body") instanceof JsonObject b
                && b.getStringOrDefault("type", "").endsWith("Map")) {
            // the server made a Map of the form: back to what the client sent
            body = b.get("json") instanceof Map<?, ?> form
                    ? new Body(form(form, message, mask), null)
                    : new Body(null, "the trace does not have the fields of its form (it needs Camel 4.25 or newer)");
        }
        return new Message(
                exchangeId, body.text(), headers, body.refused(), request,
                // an HTTP request is sent again as it was
                request == null ? source(message, mask) : null);
    }

    private static Source source(JsonObject message, boolean mask) {
        JsonObject headers = new JsonObject();
        JsonObject types = new JsonObject();
        bodyTypes(message, types);
        if (message.get("headers") instanceof JsonArray list) {
            for (Object o : list) {
                if (o instanceof JsonObject h && h.getString("key") != null) {
                    source(h, mask, headers, types);
                }
            }
        }
        return new Source(headers, types);
    }

    /** Adds the types of the body and of the values in it. */
    static void bodyTypes(JsonObject message, JsonObject types) {
        if (message.get("body") instanceof JsonObject body) {
            Object json = body.get("json");
            String type = json != null ? dataType(json, body.getString("type")) : body.getString("type");
            if (type != null) {
                types.put(RecordedTypes.BODY, type);
            }
            if (json != null && body.get("jsonTypes") instanceof JsonObject values) {
                values.forEach((path, t) -> types.put(RecordedTypes.BODY + path, t));
            }
        }
    }

    /** The type of a header with that value. */
    static String headerType(JsonObject header, Object value) {
        boolean data = value instanceof JsonObject || value instanceof JsonArray;
        return value == null
                ? RecordedTypes.NULL : data ? dataType(value, header.getString("type")) : header.getString("type");
    }

    private static void source(JsonObject header, boolean mask, JsonObject headers, JsonObject types) {
        String key = header.getString("key");
        Object value = value(header);
        boolean data = value instanceof JsonObject || value instanceof JsonArray;
        String type = headerType(header, value);
        if (type != null && !RecordedTypes.TEXT.equals(type)) {
            types.put(RecordedTypes.HEADER + key, type);
        }
        // any other header is in the properties file
        if (value != null && (data || isCamel(key)) && !(value instanceof String text && isNoText(text))) {
            headers.put(key, mask ? mask(key, value) : value);
        }
    }

    /** The value of a header; bytes that are text, as the headers of Kafka are, as that text. */
    static Object value(JsonObject header) {
        Object value = header.get("value");
        if (value instanceof JsonArray array && RecordedTypes.BYTES.equals(header.getString("type"))) {
            byte[] bytes = new byte[array.size()];
            for (int i = 0; i < bytes.length; i++) {
                bytes[i] = array.get(i) instanceof Number number ? number.byteValue() : 0;
            }
            String text = new String(bytes, StandardCharsets.UTF_8);
            return Arrays.equals(bytes, text.getBytes(StandardCharsets.UTF_8)) ? text : value;
        }
        return value;
    }

    /** What JSON was made of. */
    private static String dataType(Object json, String type) {
        String name = type != null ? type : "";
        if (json instanceof JsonObject) {
            return name.contains("CaseInsensitive") ? RecordedTypes.CASE_INSENSITIVE_MAP : RecordedTypes.MAP;
        }
        if (RecordedTypes.BYTES.equals(name)) {
            return name;
        }
        return name.endsWith("[]") ? RecordedTypes.ARRAY : name.endsWith("Set") ? RecordedTypes.SET : RecordedTypes.LIST;
    }

    /** Whether the tracer wrote something else than the value, such as com.foo.Order@1b2c3d. */
    private static boolean isNoText(String text) {
        return text.contains(CLIPPED) || PLACEHOLDER.matcher(text).matches() || OBJECT.matcher(text).matches();
    }

    static Object mask(String key, Object value) {
        if (SensitiveUtils.isSensitiveHeader(key)) {
            return MASKED;
        }
        if (value instanceof JsonObject object) {
            JsonObject answer = new JsonObject();
            object.forEach((k, v) -> answer.put(k, mask(k, v)));
            return answer;
        }
        if (value instanceof JsonArray array) {
            JsonArray answer = new JsonArray();
            array.forEach(v -> answer.add(mask(key, v)));
            return answer;
        }
        return value;
    }

    private static boolean isCamel(String header) {
        return header.toLowerCase(Locale.ROOT).startsWith("camel");
    }

    /** The HTTP request of a message that came in over platform-http, which the Rest DSL uses too. */
    private static Request request(String endpointUri, JsonObject message, boolean mask) {
        if (endpointUri == null || !endpointUri.startsWith("platform-http:")) {
            return null;
        }
        String method = text(header(message, "CamelHttpMethod"));
        String path = text(header(message, "CamelHttpUri"));
        if (method == null || path == null) {
            return null;
        }
        String query = text(header(message, "CamelHttpRawQuery"));
        if (query == null) {
            query = text(header(message, "CamelHttpQuery"));
        }
        // the URI has the query with Vert.x, and does not have it with a servlet
        int pos = path.indexOf('?');
        path = pos >= 0 ? path.substring(0, pos) : path;
        return new Request(method, path, mask && query != null ? maskQuery(query) : query);
    }

    private static String text(Object value) {
        return value != null ? value.toString() : null;
    }

    private static Object header(JsonObject message, String name) {
        if (message.get("headers") instanceof JsonArray list) {
            for (Object o : list) {
                if (o instanceof JsonObject h && name.equals(h.getString("key"))) {
                    return h.get("value");
                }
            }
        }
        return null;
    }

    private static String maskQuery(String query) {
        List<String> answer = new ArrayList<>();
        for (String parameter : query.split("&")) {
            int eq = parameter.indexOf('=');
            answer.add(eq > 0 && SensitiveUtils.isSensitiveHeader(decode(parameter.substring(0, eq)))
                    ? parameter.substring(0, eq + 1) + MASKED : parameter);
        }
        return String.join("&", answer);
    }

    private static String decode(String text) {
        try {
            return URLDecoder.decode(text, StandardCharsets.UTF_8);
        } catch (IllegalArgumentException e) {
            return text;
        }
    }

    /** Whether the body is an HTML form with its fields as name=value. */
    static boolean isForm(Map<String, String> headers) {
        return hasContentType(headers, "application/x-www-form-urlencoded");
    }

    /** Whether the content type starts with that text. */
    static boolean hasContentType(Map<String, String> headers, String type) {
        return headers.entrySet().stream().anyMatch(e -> "Content-Type".equalsIgnoreCase(e.getKey())
                && e.getValue().strip().toLowerCase(Locale.ROOT).startsWith(type));
    }

    private static String form(Map<?, ?> fields, JsonObject message, boolean mask) {
        List<String> answer = new ArrayList<>();
        fields.forEach((key, field) -> {
            // Spring Boot does not decode the fields in the body, but every server does in the headers
            String name = key.toString();
            Object value = header(message, name);
            if (value == null && header(message, decode(name)) != null) {
                name = decode(name);
                value = header(message, name);
            }
            if (value == null) {
                value = field != null ? field : "";
            }
            for (Object v : value instanceof List<?> list ? list : List.of(value)) {
                answer.add(URLEncoder.encode(name, StandardCharsets.UTF_8) + "="
                           + (mask && SensitiveUtils.isSensitiveHeader(name)
                                   ? MASKED : URLEncoder.encode(String.valueOf(v), StandardCharsets.UTF_8)));
            }
        });
        return String.join("&", answer);
    }

    /**
     * What a route answered.
     *
     * @param message   the message at the end of the route, as the tracer or the send console dumps it
     * @param exception the exception the route failed with, or null
     */
    static Reply reply(JsonObject message, JsonObject exception, boolean mask) {
        if (exception != null) {
            String type = exception.getString("type");
            String text = exception.getString("message");
            String exchangeId = message != null ? message.getString("exchangeId") : null;
            if (text != null && exchangeId != null) {
                text = text.replace(exchangeId, EXCHANGE_ID);
            }
            // a route can set the status code of its error
            String code = message != null ? text(header(message, HTTP_CODE)) : null;
            return new Reply(
                    null, code != null ? Map.of(HTTP_CODE, code) : Map.of(), type != null ? type : "Exception", text, null);
        }
        if (message == null) {
            return new Reply(null, Map.of(), null, null, "there is no message");
        }
        Body body = body(message);
        return new Reply(body.text(), headers(message, mask, true), null, null, body.refused());
    }

    private static Map<String, String> headers(JsonObject message, boolean mask, boolean reply) {
        Map<String, String> headers = new LinkedHashMap<>();
        if (message.get("headers") instanceof JsonArray list) {
            for (Object o : list) {
                if (o instanceof JsonObject h && h.getString("key") != null) {
                    String key = h.getString("key");
                    if (isCamel(key) && !(reply && HTTP_CODE.equals(key))) {
                        continue;
                    }
                    Object value = value(h);
                    headers.put(key, mask && SensitiveUtils.isSensitiveHeader(key)
                            ? MASKED : value != null ? value.toString() : "");
                }
            }
        }
        return headers;
    }

    /** The text of a body, or why it was refused. */
    record Body(String text, String refused) {
    }

    /** The body of a message; a Map or a List as JSON, rather than as its text. */
    static Body body(JsonObject message) {
        String body = null;
        String refused = null;
        if (message.get("body") instanceof JsonObject b) {
            Object value = b.get("value");
            if (b.get("json") != null) {
                body = Jsoner.serialize(b.get("json"));
            } else if (value == null) {
                // a null body: an empty message
                body = "";
            } else {
                String text = value.toString();
                try {
                    // the tracer escapes the body text in the JSON
                    text = Jsoner.unescape(text);
                } catch (RuntimeException e) {
                    // keep the text as it is
                }
                if (text.contains(CLIPPED)) {
                    refused = "the tracer cut its body (raise camel.trace.bodyMaxChars)";
                } else if (PLACEHOLDER.matcher(text).matches()) {
                    refused = "the tracer did not read its body (" + text.substring(1, text.length() - 1)
                              + "; see camel.trace.bodyIncludeStreams, bodyIncludeFiles and bodyMaxChars)";
                } else if (OBJECT.matcher(text).matches()) {
                    refused = "its body is an object that has no text (" + text.substring(0, text.indexOf('@')) + ")";
                } else {
                    body = text;
                }
            }
        } else {
            refused = "the trace has no body";
        }
        return new Body(refused == null ? body : null, refused);
    }

    /** The extension of a body: json for JSON, xml for XML, txt for anything else. */
    static String extension(String body) {
        String s = body.strip();
        if (s.startsWith("{") || s.startsWith("[")) {
            try {
                Jsoner.deserialize(s);
                return "json";
            } catch (Exception e) {
                // not JSON after all
            }
        }
        return s.startsWith("<") && s.endsWith(">") ? "xml" : "txt";
    }

    /** Whether the folder holds no messages, so a recording does not mix with older ones. */
    static boolean hasMessages(Path folder) throws IOException {
        if (!Files.isDirectory(folder)) {
            return false;
        }
        try (Stream<Path> files = Files.list(folder)) {
            return files.anyMatch(f -> MESSAGE_FILE.matcher(f.getFileName().toString()).matches());
        }
    }

    /**
     * Writes a message as the next file of the folder: 001.json and its headers in 001.properties (none when it has no
     * headers), and its HTTP request in 001.request.properties.
     *
     * @param  number the number of the message, from 1
     * @return        the file of the body
     */
    static Path write(Path folder, int number, Message message) throws IOException {
        Files.createDirectories(folder);
        String name = String.format("%03d", number);
        Path file = folder.resolve(name + "." + extension(message.body()));
        Files.writeString(file, message.body());
        writeProperties(folder.resolve(name + ".properties"), message.headers());
        Request request = message.request();
        if (request != null) {
            Map<String, String> properties = new LinkedHashMap<>();
            properties.put("method", request.method());
            properties.put("path", request.path());
            if (request.query() != null) {
                properties.put("query", request.query());
            }
            writeProperties(folder.resolve(name + ".request.properties"), properties);
        }
        return file;
    }

    /**
     * Reads the HTTP request of the recorded message with that name, such as 001.
     *
     * @return the request, or null when none was recorded
     */
    static Request readRequest(Path folder, String name) throws IOException {
        Map<String, String> properties = readProperties(folder.resolve(name + ".request.properties"));
        String path = properties.get("path");
        return path != null ? new Request(properties.getOrDefault("method", "GET"), path, properties.get("query")) : null;
    }

    /** Reads a properties file, sorted by key; empty when there is no such file. */
    static Map<String, String> readProperties(Path file) throws IOException {
        Map<String, String> answer = new LinkedHashMap<>();
        if (Files.isRegularFile(file)) {
            Properties properties = new Properties();
            try (InputStream is = Files.newInputStream(file)) {
                properties.load(is);
            }
            properties.stringPropertyNames().stream().sorted()
                    .forEach(key -> answer.put(key, properties.getProperty(key)));
        }
        return answer;
    }

    /**
     * Writes what the source of the message with that number gave, for a replay: 001.source.json. None when the text of
     * the message has it all.
     */
    static void writeSource(Path folder, int number, Source source) throws IOException {
        if (source == null || source.headers().isEmpty() && source.types().isEmpty()) {
            return;
        }
        JsonObject jo = new JsonObject();
        if (!source.headers().isEmpty()) {
            jo.put("headers", source.headers());
        }
        if (!source.types().isEmpty()) {
            jo.put("types", source.types());
        }
        writeJson(folder.resolve(String.format("%03d.source.json", number)), jo.toJson());
    }

    static void writeJson(Path file, String json) throws IOException {
        // a / needs no escape in JSON, and reads better without
        Files.writeString(file, Jsoner.prettyPrint(json, 2).replace("\\/", "/").strip() + "\n");
    }

    /**
     * Reads what the source of the recorded message with that name gave, such as 001.
     *
     * @return             what it gave, or null when it was not recorded
     * @throws IOException when the file cannot be read, or is not JSON
     */
    static Source readSource(Path folder, String name) throws IOException {
        Path file = folder.resolve(name + ".source.json");
        if (!Files.isRegularFile(file)) {
            return null;
        }
        try {
            JsonObject jo = (JsonObject) Jsoner.deserialize(Files.readString(file));
            return new Source(
                    jo.get("headers") instanceof JsonObject headers ? headers : new JsonObject(),
                    jo.get("types") instanceof JsonObject types ? types : new JsonObject());
        } catch (DeserializationException | ClassCastException e) {
            throw new IOException("Not a JSON object: " + file, e);
        }
    }

    /**
     * Writes what the route answered to the message with that number: 001.reply.json and its headers in
     * 001.reply.properties, which has the exception when the route failed.
     */
    static void writeReply(Path folder, int number, Reply reply) throws IOException {
        String name = String.format("%03d.reply", number);
        Map<String, String> properties = new LinkedHashMap<>();
        if (reply.isFailed()) {
            properties.put(EXCEPTION_TYPE, reply.exceptionType());
            if (reply.exceptionMessage() != null) {
                properties.put(EXCEPTION_MESSAGE, reply.exceptionMessage());
            }
            properties.putAll(reply.headers());
        } else {
            Files.writeString(folder.resolve(name + "." + extension(reply.body())), reply.body());
            properties.putAll(reply.headers());
        }
        writeProperties(folder.resolve(name + ".properties"), properties);
    }

    /**
     * Reads the recorded answer to the message with that name, such as 001.
     *
     * @return the answer, or null when none was recorded
     */
    static Reply readReply(Path folder, String name) throws IOException {
        Map<String, String> properties = readProperties(folder.resolve(name + ".reply.properties"));
        String type = properties.get(EXCEPTION_TYPE);
        if (type != null) {
            String message = properties.get(EXCEPTION_MESSAGE);
            properties.keySet().retainAll(Set.of(HTTP_CODE));
            return new Reply(null, properties, type, message, null);
        }
        for (String extension : List.of("json", "xml", "txt")) {
            Path body = folder.resolve(name + ".reply." + extension);
            if (Files.isRegularFile(body)) {
                return new Reply(Files.readString(body), properties, null, null, null);
            }
        }
        return null;
    }

    private static void writeProperties(Path file, Map<String, String> properties) throws IOException {
        if (!properties.isEmpty()) {
            Properties props = new Properties() {
                // in the order of the headers, as Properties sorts nothing
                @Override
                public synchronized Set<Map.Entry<Object, Object>> entrySet() {
                    Set<Map.Entry<Object, Object>> answer = new LinkedHashSet<>();
                    properties.forEach((k, v) -> answer.add(Map.entry(k, v)));
                    return answer;
                }
            };
            props.putAll(properties);
            // to a stream, which escapes the letters that load would not read back
            ByteArrayOutputStream os = new ByteArrayOutputStream();
            props.store(os, null);
            // without the date line that store writes, so a recording does not change by the time it was made
            String text = os.toString(StandardCharsets.ISO_8859_1).lines().filter(l -> !l.startsWith("#")).reduce("",
                    (a, l) -> a + l + "\n");
            Files.writeString(file, text);
        }
    }
}
