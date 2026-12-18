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
package org.apache.camel.dsl.jbang.core.commands;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import org.apache.camel.util.json.JsonObject;
import org.apache.camel.util.json.Jsoner;

/**
 * The text that camel debug opens in an editor to change the body and headers of the suspended message, and the changes
 * the edited text makes (CAMEL-22358).
 * <p>
 * The text has a headers section, with a header per line as <tt>name: value</tt>, and a body section, which is all the
 * text after its marker line. Comment lines (starting with #) are only in the headers section, so a body can have lines
 * that start with #.
 */
final class DebugMessageEdit {

    static final String HEADERS = "--- headers ---";
    static final String BODY = "--- body ---";

    /**
     * A change to the suspended message, sent to the debugger as a command of the debug console.
     *
     * @param command setbody, removebody, setheader or removeheader
     * @param name    the name of the header, or null for the body
     * @param value   the new value, or null
     * @param type    the Java type to convert the value to (the type it had), or null for a String
     */
    record Change(String command, String name, String value, String type) {
    }

    private final Map<String, String> headers = new LinkedHashMap<>();
    private final Map<String, String> headerTypes = new LinkedHashMap<>();
    private final List<String> skippedHeaders = new ArrayList<>();
    private final String body;
    private final String bodyType;
    private final boolean bodyPartial;

    /**
     * @param message the suspended message as the debug console has it: headers and body
     */
    DebugMessageEdit(JsonObject message) {
        List<JsonObject> list = message.getCollection("headers");
        if (list != null) {
            for (JsonObject jo : list) {
                String key = jo.getString("key");
                Object value = jo.get("value");
                String text = value != null ? value.toString() : "";
                if (key == null) {
                    continue;
                }
                if (text.contains("\n") || text.contains("\r")) {
                    // a value of more lines does not fit on a line of its own: keep it as it is
                    skippedHeaders.add(key);
                    continue;
                }
                headers.put(key, text);
                headerTypes.put(key, jo.getString("type"));
            }
        }
        JsonObject jb = message.getMap("body");
        String text = null;
        String type = null;
        if (jb != null) {
            type = jb.getString("type");
            Object value = jb.get("value");
            if (value != null) {
                text = value.toString();
                try {
                    // the debugger escapes the body text in the JSON
                    text = Jsoner.unescape(text);
                } catch (Exception e) {
                    // keep the text as it is
                }
            }
        }
        this.body = text != null ? text : "";
        this.bodyType = "null".equals(type) ? null : type;
        // the debugger shows a placeholder for a stream or file body it does not read, and clips a long body
        this.bodyPartial = text != null
                && (text.startsWith("[Body is ") && text.endsWith("]") || text.contains("... [Body clipped after "));
    }

    /**
     * The text to edit.
     */
    String toText(String nodeId, String routeId) {
        StringBuilder sb = new StringBuilder();
        sb.append("# Edit the message suspended at node ").append(nodeId);
        if (routeId != null) {
            sb.append(" of route ").append(routeId);
        }
        sb.append(", then save and close the editor.\n");
        sb.append("# The message is not changed when the text is not changed, or when the file is empty.\n");
        sb.append("#\n");
        sb.append("# Headers: one per line, as name: value. Change a value, add a line for a new header (a String),\n");
        sb.append("# or delete the line of a header to remove it. A changed header keeps its type.\n");
        sb.append("# The body is all the text after the ").append(BODY).append(" line, and a changed body keeps its type");
        if (bodyType != null) {
            sb.append(" (").append(bodyType).append(")");
        }
        sb.append(".\n");
        if (bodyPartial) {
            sb.append("# The body below is not all of the body: a changed body replaces all of it.\n");
        }
        for (String key : skippedHeaders) {
            sb.append("# The header ").append(key).append(" has more than one line, and cannot be changed here.\n");
        }
        sb.append(HEADERS).append("\n");
        for (Map.Entry<String, String> e : headers.entrySet()) {
            sb.append(e.getKey()).append(": ").append(e.getValue()).append("\n");
        }
        sb.append(BODY).append("\n");
        sb.append(body).append("\n");
        return sb.toString();
    }

    /**
     * The changes the edited text makes to the message: removed headers first, then the new and changed headers, and
     * the body last.
     *
     * @param  text                     the edited text
     * @return                          the changes, empty when the message is not changed
     * @throws IllegalArgumentException when the text cannot be read, such as a header line without a colon
     */
    List<Change> changes(String text) {
        List<Change> answer = new ArrayList<>();
        if (text == null || text.isBlank()) {
            return answer;
        }
        text = text.replace("\r\n", "\n");
        int pos = text.indexOf("\n" + BODY + "\n");
        String head;
        String newBody;
        if (pos >= 0) {
            head = text.substring(0, pos);
            newBody = text.substring(pos + BODY.length() + 2);
        } else if (text.endsWith("\n" + BODY)) {
            head = text.substring(0, text.length() - BODY.length() - 1);
            newBody = "";
        } else {
            throw new IllegalArgumentException("The " + BODY + " line is missing");
        }
        // the editor ends the file with a line break
        if (newBody.endsWith("\n")) {
            newBody = newBody.substring(0, newBody.length() - 1);
        }

        Map<String, String> edited = new LinkedHashMap<>();
        for (String line : head.split("\n")) {
            String trimmed = line.trim();
            if (trimmed.isEmpty() || trimmed.startsWith("#") || HEADERS.equals(trimmed)) {
                continue;
            }
            int idx = line.indexOf(':');
            if (idx <= 0 || line.substring(0, idx).isBlank()) {
                throw new IllegalArgumentException("The header line is not name: value: " + line);
            }
            String key = line.substring(0, idx).trim();
            String value = line.substring(idx + 1);
            if (value.startsWith(" ")) {
                value = value.substring(1);
            }
            edited.put(key, value);
        }

        for (String key : headers.keySet()) {
            if (!edited.containsKey(key)) {
                answer.add(new Change("removeheader", key, null, null));
            }
        }
        for (Map.Entry<String, String> e : edited.entrySet()) {
            String key = e.getKey();
            if (!headers.containsKey(key)) {
                answer.add(new Change("setheader", key, e.getValue(), null));
            } else if (!headers.get(key).equals(e.getValue())) {
                String type = headerTypes.get(key);
                answer.add(new Change("setheader", key, e.getValue(), "null".equals(type) ? null : type));
            }
        }
        if (!body.equals(newBody)) {
            answer.add(new Change("setbody", null, newBody, bodyType));
        }
        return answer;
    }
}
