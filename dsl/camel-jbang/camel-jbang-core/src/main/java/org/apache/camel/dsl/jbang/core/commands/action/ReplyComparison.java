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

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import org.apache.camel.util.json.JsonArray;
import org.apache.camel.util.json.JsonObject;
import org.apache.camel.util.json.Jsoner;

/**
 * Compares what a route answers now with the answer {@code camel trace --with-reply} recorded (CAMEL-28994).
 * <p>
 * JSON is compared by its structure, so the order of the keys and the whitespace do not matter, and anything else as
 * text. Of the headers, only those that are a part of the answer count, and only when they were recorded: the content
 * type and the status code of HTTP. Of an exception, the type and the message.
 */
final class ReplyComparison {

    private static final List<String> HEADERS = List.of("Content-Type", TraceRecorder.HTTP_CODE);
    private static final Pattern STATUS_CODE = Pattern.compile("statusCode: (\\d{3})");
    // what a value that is not there is shown as
    private static final String NONE = "(none)";

    /** Something that is not the same: where, and what it was and is. */
    record Difference(String where, String recorded, String now) {
    }

    private final List<Pattern> ignored;

    /**
     * @param  ignore                   the JSON pointers of the values to leave out, such as /createdAt; a * stands for
     *                                  any key or index, as in /items/&#42;/id
     * @throws IllegalArgumentException when one is not a JSON pointer
     */
    ReplyComparison(List<String> ignore) {
        this.ignored = ignore.stream().map(ReplyComparison::pointer).toList();
    }

    private static Pattern pointer(String pointer) {
        if (!pointer.startsWith("/") || pointer.length() == 1) {
            throw new IllegalArgumentException(
                    "--ignore takes the path of a value in the JSON of the answer, such as /createdAt or /items/*/id,"
                                               + " was: " + pointer);
        }
        StringBuilder sb = new StringBuilder();
        for (String part : pointer.substring(1).split("/", -1)) {
            sb.append('/').append("*".equals(part) ? "[^/]*" : Pattern.quote(part));
        }
        return Pattern.compile(sb.toString());
    }

    /**
     * What is not the same in the two answers of a route.
     *
     * @param http whether the message was sent over HTTP (a route of the Rest DSL): an exception of the route, and an
     *             answer with a status code of an error, come back as the status code only
     */
    List<Difference> compare(TraceRecorder.Reply recorded, TraceRecorder.Reply now, boolean http) {
        Integer code = http && now.isFailed() ? statusCode(now) : null;
        if (code != null) {
            int before = recordedCode(recorded);
            return before == code
                    ? List.of() : List.of(new Difference("status code", String.valueOf(before), String.valueOf(code)));
        }
        if (recorded.isFailed() || now.isFailed()) {
            if (recorded.isFailed() && now.isFailed() && recorded.exceptionType().equals(now.exceptionType())
                    && Objects.equals(recorded.exceptionMessage(), now.exceptionMessage())) {
                return List.of();
            }
            return List.of(new Difference("answer", describe(recorded), describe(now)));
        }
        List<Difference> answer = new ArrayList<>();
        for (String header : HEADERS) {
            String before = header(recorded.headers(), header);
            String after = header(now.headers(), header);
            if (before != null && !before.equalsIgnoreCase(after)) {
                answer.add(new Difference("header " + header, before, after != null ? after : NONE));
            }
        }
        compareBody(recorded.body(), now.body(), answer);
        return answer;
    }

    /**
     * What is not the same in the recorded answer of a route and the HTTP response the client gets now (CAMEL-29019).
     * Of an exception, only the status code was recorded, as the server makes the response of it.
     *
     * @param method the method of the request
     */
    List<Difference> compareResponse(TraceRecorder.Reply recorded, TraceRecorder.Reply response, String method) {
        int before = recordedCode(recorded);
        int after = recordedCode(response);
        boolean bodyRecorded = !recorded.isFailed() && !"HEAD".equalsIgnoreCase(method);
        boolean empty = bodyRecorded && recorded.body().isBlank();
        List<Difference> answer = new ArrayList<>();
        // the server answers 204 when the route has no body, and some servers 200
        if (before != after && !(empty && before == 200 && after == 204)) {
            answer.add(new Difference("status code", String.valueOf(before), String.valueOf(after)));
            if (bodyRecorded && !recorded.body().strip().equals(response.body().strip())) {
                // another kind of answer, such as an error: as a whole
                answer.add(new Difference("body", describe(recorded.body()), describe(response.body())));
            }
            return answer;
        }
        if (bodyRecorded) {
            String type = header(recorded.headers(), "Content-Type");
            String now = header(response.headers(), "Content-Type");
            if (!empty && type != null && !sameContentType(type, now)) {
                answer.add(new Difference("header Content-Type", type, now != null ? now : NONE));
            }
            if (!isJsonText(recorded.body(), response.body())) {
                compareBody(recorded.body(), response.body(), answer);
            }
        }
        return answer;
    }

    /** The same media type, and charset when both have one: a server can add the charset. */
    private static boolean sameContentType(String recorded, String now) {
        if (now == null) {
            return false;
        }
        String before = recorded.toLowerCase(Locale.ROOT).replaceAll("[\\s\"]", "");
        String after = now.toLowerCase(Locale.ROOT).replaceAll("[\\s\"]", "");
        boolean charsets = before.contains("charset=") && after.contains("charset=");
        return charsets ? before.equals(after) : before.replaceFirst(";.*", "").equals(after.replaceFirst(";.*", ""));
    }

    /** Whether the binding of the Rest DSL, which runs after the route, wrote the recorded text as a JSON text. */
    private static boolean isJsonText(String recorded, String now) {
        if (!now.strip().startsWith("\"")) {
            return false;
        }
        try {
            return recorded.equals(Jsoner.deserialize(now.strip()));
        } catch (Exception e) {
            return false;
        }
    }

    /** The status code of an HTTP call that failed, or null when it failed before there was an answer. */
    static Integer statusCode(TraceRecorder.Reply reply) {
        if (reply.exceptionType().endsWith("HttpOperationFailedException") && reply.exceptionMessage() != null) {
            Matcher m = STATUS_CODE.matcher(reply.exceptionMessage());
            if (m.find()) {
                return Integer.valueOf(m.group(1));
            }
        }
        return null;
    }

    /** The status code an HTTP client got for the recorded answer. */
    private static int recordedCode(TraceRecorder.Reply recorded) {
        String code = header(recorded.headers(), TraceRecorder.HTTP_CODE);
        if (code != null && code.matches("\\d{3}")) {
            return Integer.parseInt(code);
        }
        return recorded.isFailed() ? 500 : 200;
    }

    private static String header(Map<String, String> headers, String name) {
        for (Map.Entry<String, String> e : headers.entrySet()) {
            if (name.equalsIgnoreCase(e.getKey())) {
                return e.getValue();
            }
        }
        return null;
    }

    private static String describe(TraceRecorder.Reply reply) {
        if (reply.isFailed()) {
            String type = reply.exceptionType().substring(reply.exceptionType().lastIndexOf('.') + 1);
            return reply.exceptionMessage() != null ? type + ": " + reply.exceptionMessage() : type;
        }
        return reply.body().isBlank() ? "(an empty body)" : reply.body();
    }

    private void compareBody(String recorded, String now, List<Difference> answer) {
        String before = recorded.replace("\r\n", "\n").strip();
        String after = now.replace("\r\n", "\n").strip();
        if (before.equals(after)) {
            return;
        }
        if ("json".equals(TraceRecorder.extension(before)) && "json".equals(TraceRecorder.extension(after))) {
            try {
                compareJson("", Jsoner.deserialize(before), Jsoner.deserialize(after), answer);
                return;
            } catch (Exception e) {
                // compare it as text
            }
        }
        answer.add(new Difference("body", describe(before), describe(after)));
    }

    private static String describe(String body) {
        return body.isBlank() ? "(an empty body)" : body;
    }

    private void compareJson(String path, Object recorded, Object now, List<Difference> answer) {
        if (!path.isEmpty() && ignored.stream().anyMatch(p -> p.matcher(path).matches())) {
            return;
        }
        if (recorded instanceof JsonObject before && now instanceof JsonObject after) {
            Set<String> keys = new LinkedHashSet<>(before.keySet());
            keys.addAll(after.keySet());
            for (String key : keys) {
                // a / or ~ in a key is escaped in a JSON pointer
                String child = path + "/" + key.replace("~", "~0").replace("/", "~1");
                compareChild(child, before.containsKey(key), before.get(key), after.containsKey(key), after.get(key),
                        answer);
            }
        } else if (recorded instanceof JsonArray before && now instanceof JsonArray after) {
            for (int i = 0; i < Math.max(before.size(), after.size()); i++) {
                compareChild(path + "/" + i, i < before.size(), i < before.size() ? before.get(i) : null,
                        i < after.size(), i < after.size() ? after.get(i) : null, answer);
            }
        } else if (!sameValue(recorded, now)) {
            answer.add(new Difference("body " + (path.isEmpty() ? "/" : path), text(recorded), text(now)));
        }
    }

    private void compareChild(
            String path, boolean inRecorded, Object recorded, boolean inNow, Object now, List<Difference> answer) {
        if (inRecorded && inNow) {
            compareJson(path, recorded, now, answer);
        } else if (ignored.stream().noneMatch(p -> p.matcher(path).matches())) {
            answer.add(new Difference("body " + path, inRecorded ? text(recorded) : NONE, inNow ? text(now) : NONE));
        }
    }

    private static boolean sameValue(Object a, Object b) {
        if (a instanceof Number && b instanceof Number) {
            // 1 and 1.0 are the same number in JSON
            return new BigDecimal(a.toString()).compareTo(new BigDecimal(b.toString())) == 0;
        }
        return Objects.equals(a, b);
    }

    private static String text(Object value) {
        return Jsoner.serialize(value);
    }
}
