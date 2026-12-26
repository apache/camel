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
    private static final Pattern MESSAGE_FILE = Pattern.compile("\\d+\\.(json|xml|txt|properties)");

    /**
     * A message as it entered the route: its exchange, its body (null when refused) and headers, and why it was
     * refused, or null.
     */
    record Message(String exchangeId, String body, Map<String, String> headers, String refused) {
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
                if (o instanceof JsonObject trace && trace.getBooleanOrDefault("first", false)
                        && route.equals(trace.getString("routeId")) && trace.get("message") instanceof JsonObject m) {
                    String exchangeId = m.getString("exchangeId");
                    if (exchangeId == null || seen.add(exchangeId)) {
                        answer.add(message(exchangeId, m, mask));
                    }
                }
            }
        }
        return answer;
    }

    private static Message message(String exchangeId, JsonObject message, boolean mask) {
        Map<String, String> headers = new LinkedHashMap<>();
        if (message.get("headers") instanceof JsonArray list) {
            for (Object o : list) {
                if (o instanceof JsonObject h && h.getString("key") != null) {
                    String key = h.getString("key");
                    if (key.toLowerCase(Locale.ROOT).startsWith("camel")) {
                        continue;
                    }
                    Object value = h.get("value");
                    headers.put(key, mask && SensitiveUtils.containsSensitive(key)
                            ? MASKED : value != null ? value.toString() : "");
                }
            }
        }
        String body = null;
        String refused = null;
        if (message.get("body") instanceof JsonObject b) {
            Object value = b.get("value");
            if (value == null) {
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
        return new Message(exchangeId, refused == null ? body : null, headers, refused);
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
        if (!message.headers().isEmpty()) {
            Properties props = new Properties() {
                // in the order of the headers, as Properties sorts nothing
                @Override
                public synchronized Set<Map.Entry<Object, Object>> entrySet() {
                    Set<Map.Entry<Object, Object>> answer = new LinkedHashSet<>();
                    message.headers().forEach((k, v) -> answer.add(Map.entry(k, v)));
                    return answer;
                }
            };
            props.putAll(message.headers());
            StringWriter sw = new StringWriter();
            props.store(sw, null);
            // without the date line that store writes, so a recording does not change by the time it was made
            String text = sw.toString().lines().filter(l -> !l.startsWith("#")).reduce("", (a, l) -> a + l + "\n");
            Files.writeString(folder.resolve(name + ".properties"), text);
        }
        return file;
    }
}
