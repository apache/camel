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

import java.io.IOException;
import java.io.InputStream;
import java.io.StringWriter;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Properties;
import java.util.Set;
import java.util.regex.Pattern;
import java.util.stream.Stream;

import org.apache.camel.util.SensitiveUtils;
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
 * send does (such as CamelHttpUri, where an HTTP producer sends to).
 */
final class TraceRecorder {

    /** The value of a sensitive header with --mask. */
    static final String MASKED = "xxxxxx";

    // a body the tracer did not record in full: a placeholder of a stream, file or other body it does not read, or
    // a body it cut
    private static final Pattern PLACEHOLDER = Pattern.compile("\\[Body is (?!null\\]).*\\]", Pattern.DOTALL);
    private static final String CLIPPED = "... [Body clipped after ";
    private static final Pattern MESSAGE_FILE = Pattern.compile("\\d+(\\.reply)?\\.(json|xml|txt|properties)");

    /** The status code of an answer over HTTP: the one header of Camel that is a part of the answer. */
    static final String HTTP_CODE = "CamelHttpResponseCode";
    /** In the properties file of an answer: the type of the exception the route failed with. */
    static final String EXCEPTION_TYPE = "CamelExceptionCaught";
    /** In the properties file of an answer: the message of the exception the route failed with. */
    static final String EXCEPTION_MESSAGE = "CamelExceptionMessage";
    // in the message of an exception, for the id of the exchange, which is another one each time
    private static final String EXCHANGE_ID = "<exchangeId>";

    /**
     * A message as it entered the route: its exchange, its body (null when refused) and headers, and why it was
     * refused, or null.
     */
    record Message(String exchangeId, String body, Map<String, String> headers, String refused) {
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

    /** A message that entered the route, and what the route answered (null when it had not answered yet). */
    record Recorded(Message message, Reply reply) {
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
                    answer.add(message(exchangeId, m, mask));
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
            List<String> lines, String route, boolean mask, Set<String> seen, Map<String, Message> pending) {
        List<Recorded> answer = new ArrayList<>();
        for (JsonObject trace : traces(lines, route)) {
            JsonObject m = trace.getMap("message");
            String exchangeId = m.getString("exchangeId");
            if (exchangeId == null) {
                continue;
            }
            if (trace.getBooleanOrDefault("first", false)) {
                if (seen.add(exchangeId)) {
                    pending.put(exchangeId, message(exchangeId, m, mask));
                }
            } else if (trace.getBooleanOrDefault("last", false)) {
                Message message = pending.remove(exchangeId);
                if (message != null) {
                    // an event written before it was complete may lack the exception
                    Reply reply = trace.getBooleanOrDefault("done", true)
                            ? reply(m, trace.getMap("exception"), mask) : null;
                    answer.add(new Recorded(message, reply));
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

    private static Message message(String exchangeId, JsonObject message, boolean mask) {
        Body body = body(message, false);
        return new Message(exchangeId, body.text(), headers(message, mask, false), body.refused());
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
            return new Reply(null, Map.of(), type != null ? type : "Exception", text, null);
        }
        if (message == null) {
            return new Reply(null, Map.of(), null, null, "there is no message");
        }
        Body body = body(message, true);
        return new Reply(body.text(), headers(message, mask, true), null, null, body.refused());
    }

    private static Map<String, String> headers(JsonObject message, boolean mask, boolean reply) {
        Map<String, String> headers = new LinkedHashMap<>();
        if (message.get("headers") instanceof JsonArray list) {
            for (Object o : list) {
                if (o instanceof JsonObject h && h.getString("key") != null) {
                    String key = h.getString("key");
                    if (key.toLowerCase(Locale.ROOT).startsWith("camel") && !(reply && HTTP_CODE.equals(key))) {
                        continue;
                    }
                    Object value = h.get("value");
                    headers.put(key, mask && SensitiveUtils.isSensitiveHeader(key)
                            ? MASKED : value != null ? value.toString() : "");
                }
            }
        }
        return headers;
    }

    /** The text of a body, or why it was refused. */
    private record Body(String text, String refused) {
    }

    /** The body of a message; a Map or a List as JSON when asked for, rather than as its text. */
    private static Body body(JsonObject message, boolean json) {
        String body = null;
        String refused = null;
        if (message.get("body") instanceof JsonObject b) {
            Object value = b.get("value");
            if (json && b.get("json") != null) {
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
     * headers).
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
        return file;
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
        Map<String, String> properties = new LinkedHashMap<>();
        Path file = folder.resolve(name + ".reply.properties");
        if (Files.isRegularFile(file)) {
            Properties props = new Properties();
            try (InputStream is = Files.newInputStream(file)) {
                props.load(is);
            }
            props.stringPropertyNames().stream().sorted().forEach(k -> properties.put(k, props.getProperty(k)));
        }
        String type = properties.get(EXCEPTION_TYPE);
        if (type != null) {
            return new Reply(null, Map.of(), type, properties.get(EXCEPTION_MESSAGE), null);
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
            StringWriter sw = new StringWriter();
            props.store(sw, null);
            // without the date line that store writes, so a recording does not change by the time it was made
            String text = sw.toString().lines().filter(l -> !l.startsWith("#")).reduce("", (a, l) -> a + l + "\n");
            Files.writeString(file, text);
        }
    }
}
