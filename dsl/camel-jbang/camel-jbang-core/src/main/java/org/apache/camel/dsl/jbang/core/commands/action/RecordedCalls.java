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
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.TreeSet;

import org.apache.camel.cli.connector.RecordedTypes;
import org.apache.camel.util.FileUtil;
import org.apache.camel.util.URISupport;
import org.apache.camel.util.json.DeserializationException;
import org.apache.camel.util.json.JsonArray;
import org.apache.camel.util.json.JsonObject;
import org.apache.camel.util.json.Jsoner;

/**
 * The calls to external systems that a route made for a recorded message, with their answers and the time they took
 * (CAMEL-29022): 001.calls.json, next to 001.json. {@code camel cmd replay} sends them along with the message, so the
 * stubs of these systems answer what the real ones did.
 */
final class RecordedCalls {

    private RecordedCalls() {
    }

    /**
     * The calls as they are saved.
     *
     * @param traced  the calls of the last trace of a message in the route, or null
     * @param entered the message as it entered the route, in the first trace
     * @param mask    whether to hide the values of sensitive headers
     */
    static JsonArray of(JsonArray traced, JsonObject entered, boolean mask) {
        JsonArray answer = new JsonArray();
        if (traced != null) {
            for (Object o : traced) {
                if (o instanceof JsonObject call && call.getString("endpointUri") != null) {
                    answer.add(call(call, entered, mask));
                }
            }
        }
        return answer;
    }

    private static JsonObject call(JsonObject traced, JsonObject entered, boolean mask) {
        JsonObject jo = new JsonObject();
        if (traced.getString("nodeId") != null) {
            jo.put("step", traced.getString("nodeId"));
        }
        jo.put("endpoint", URISupport.sanitizeUri(traced.getString("endpointUri")));
        JsonObject request = traced.get("request") instanceof JsonObject r ? r : new JsonObject();
        jo.put("request", request(request, entered, mask));
        if (traced.containsKey("elapsed")) {
            jo.put("elapsed", traced.get("elapsed"));
        }
        if (traced.get("exception") instanceof JsonObject exception) {
            jo.put("exception", exception);
        }
        if (traced.get("answer") instanceof JsonObject message) {
            JsonObject answer = answer(request, message, mask);
            if (!answer.isEmpty() || !jo.containsKey("exception")) {
                jo.put("answer", answer);
            }
        }
        return jo;
    }

    private static JsonObject request(JsonObject request, JsonObject entered, boolean mask) {
        JsonObject jo = new JsonObject();
        JsonObject headers = new JsonObject();
        headers(request).forEach((name, header) -> {
            Object value = TraceRecorder.value(header);
            if (value != null) {
                headers.put(name, mask ? TraceRecorder.mask(name, value) : value);
            }
        });
        if (!headers.isEmpty()) {
            jo.put("headers", headers);
        }
        // those that the route set or removed, and did not come with the message, are compared on a replay
        Map<String, JsonObject> before = headers(entered);
        Map<String, JsonObject> now = headers(request);
        Set<String> changed = new TreeSet<>(before.keySet());
        changed.addAll(now.keySet());
        changed.removeIf(name -> Objects.equals(before.get(name), now.get(name)));
        if (!changed.isEmpty()) {
            jo.put("changedHeaders", new JsonArray(changed));
        }
        if (TraceRecorder.body(request).refused() == null) {
            jo.put("body", content(request));
        }
        return jo;
    }

    /** What the answer changed in the message: its body, and the headers that are new, others or gone. */
    private static JsonObject answer(JsonObject request, JsonObject answer, boolean mask) {
        JsonObject jo = new JsonObject();
        JsonObject changed = new JsonObject();
        JsonObject types = new JsonObject();
        Map<String, JsonObject> before = headers(request);
        Map<String, JsonObject> after = headers(answer);
        after.forEach((name, header) -> {
            if (!header.equals(before.get(name))) {
                Object value = TraceRecorder.value(header);
                String type = TraceRecorder.headerType(header, value);
                if (type != null && !RecordedTypes.TEXT.equals(type)) {
                    types.put(RecordedTypes.HEADER + name, type);
                }
                changed.put(name, mask ? TraceRecorder.mask(name, value) : value);
            }
        });
        if (!changed.isEmpty()) {
            jo.put("headers", changed);
        }
        List<String> removed = new ArrayList<>(before.keySet());
        removed.removeAll(after.keySet());
        if (!removed.isEmpty()) {
            jo.put("removed", new JsonArray(removed));
        }
        if (answer.containsKey("body")) {
            String refused = TraceRecorder.body(answer).refused();
            if (refused != null) {
                jo.put("missing", refused);
            } else {
                jo.put("body", content(answer));
                TraceRecorder.bodyTypes(answer, types);
            }
        }
        if (!types.isEmpty()) {
            jo.put("types", types);
        }
        return jo;
    }

    private static Map<String, JsonObject> headers(JsonObject message) {
        Map<String, JsonObject> answer = new LinkedHashMap<>();
        if (message.get("headers") instanceof JsonArray list) {
            for (Object o : list) {
                if (o instanceof JsonObject header && header.getString("key") != null) {
                    answer.put(header.getString("key"), header);
                }
            }
        }
        return answer;
    }

    /** Whether the calls were recorded: a message without a file of them then made none. */
    static boolean isRecorded(List<Path> messages) {
        return messages.stream().map(m -> m.resolveSibling(FileUtil.stripExt(m.getFileName().toString()) + ".calls.json"))
                .anyMatch(Files::isRegularFile);
    }

    /** The body: data as JSON, and anything else as text. */
    private static Object content(JsonObject message) {
        JsonObject body = message.getMap("body");
        return body.get("json") != null ? body.get("json") : body.get("value") == null
                ? null : TraceRecorder.body(message).text();
    }

    /** The answers that were not recorded in full, each with the reason. */
    static List<String> missing(JsonArray calls) {
        List<String> answer = new ArrayList<>();
        for (Object o : calls) {
            if (o instanceof JsonObject call && call.get("answer") instanceof JsonObject jo
                    && jo.getString("missing") != null) {
                answer.add(call.getString("endpoint") + ": " + jo.getString("missing"));
            }
        }
        return answer;
    }

    /** How long the systems took together, in millis. */
    static long elapsed(JsonArray calls) {
        long answer = 0;
        for (Object o : calls) {
            answer += o instanceof JsonObject call ? call.getLongOrDefault("elapsed", 0) : 0;
        }
        return answer;
    }

    /** Writes the calls of the message with that number; none when the route made no calls. */
    static void write(Path folder, int number, JsonArray calls) throws IOException {
        if (calls != null && !calls.isEmpty()) {
            TraceRecorder.writeJson(folder.resolve(String.format("%03d.calls.json", number)), calls.toJson());
        }
    }

    /**
     * Reads the calls of the recorded message with that name, such as 001.
     *
     * @return             the calls, or null when none were recorded
     * @throws IOException when the file cannot be read, or is not a JSON list
     */
    static JsonArray read(Path folder, String name) throws IOException {
        Path file = folder.resolve(name + ".calls.json");
        if (!Files.isRegularFile(file)) {
            return null;
        }
        try {
            return (JsonArray) Jsoner.deserialize(Files.readString(file));
        } catch (DeserializationException | ClassCastException e) {
            throw new IOException("Not a JSON list: " + file, e);
        }
    }
}
