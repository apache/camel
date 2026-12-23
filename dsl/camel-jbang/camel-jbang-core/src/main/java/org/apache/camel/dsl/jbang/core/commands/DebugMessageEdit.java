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
 * The text that camel debug opens in an editor to change the headers, variables, exchange properties and body of the
 * suspended message, and the changes the edited text makes (CAMEL-22358).
 * <p>
 * The text has a section for the headers, the variables and the exchange properties, with one per line as
 * <tt>name: value</tt>, and then the body, which is all the text after its marker line. Comment lines (starting with #)
 * are only before the body, so a body can have lines that start with #.
 */
final class DebugMessageEdit {

    static final String BODY = "--- body ---";

    /**
     * The parts of the message that have a name and a value.
     *
     * @param marker  the line the section starts with
     * @param key     the key of the section in the message JSON of the debugger
     * @param command the suffix of the debug console commands, such as header for setheader and removeheader
     * @param label   what one of them is called, for the messages
     */
    private record Section(String marker, String key, String command, String label) {
    }

    private static final List<Section> SECTIONS = List.of(
            new Section("--- headers ---", "headers", "header", "header"),
            new Section("--- variables ---", "exchangeVariables", "variable", "variable"),
            new Section("--- properties ---", "exchangeProperties", "property", "exchange property"));

    /**
     * A change to the suspended message, sent to the debugger as a command of the debug console.
     *
     * @param command setbody, setheader, removeheader, setvariable, removevariable, setproperty or removeproperty
     * @param name    the name of the header, variable or exchange property, or null for the body
     * @param value   the new value, or null
     * @param type    the Java type to convert the value to (the type it had), or null for a String
     */
    record Change(String command, String name, String value, String type) {

        /**
         * What the change is about, such as header foo, for the messages.
         */
        String what() {
            if (name == null) {
                return "body";
            }
            for (Section s : SECTIONS) {
                if (command.endsWith(s.command())) {
                    return s.label() + " " + name;
                }
            }
            return name;
        }
    }

    // per section: the editable values (as text) and their types, and the names that cannot be edited
    private final Map<Section, Map<String, String>> values = new LinkedHashMap<>();
    private final Map<Section, Map<String, String>> types = new LinkedHashMap<>();
    private final List<String> skipped = new ArrayList<>();
    private final String body;
    private final String bodyType;
    private final boolean bodyPartial;

    /**
     * @param message the suspended message as the debug console has it: headers, variables, exchange properties and
     *                body
     */
    DebugMessageEdit(JsonObject message) {
        for (Section s : SECTIONS) {
            Map<String, String> map = new LinkedHashMap<>();
            Map<String, String> typeMap = new LinkedHashMap<>();
            List<JsonObject> list = message.getCollection(s.key());
            if (list != null) {
                for (JsonObject jo : list) {
                    String key = jo.getString("key");
                    if (key == null) {
                        continue;
                    }
                    Object value = jo.get("value");
                    String text = value != null ? value.toString() : "";
                    if (text.contains("\n") || text.contains("\r")) {
                        // a value of more lines does not fit on a line of its own: keep it as it is
                        skipped.add("The " + s.label() + " " + key + " has more than one line, and cannot be changed here.");
                        continue;
                    }
                    map.put(key, text);
                    String type = jo.getString("type");
                    typeMap.put(key, "null".equals(type) ? null : type);
                }
            }
            values.put(s, map);
            types.put(s, typeMap);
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
        sb.append("# Headers, variables and exchange properties: one per line, as name: value. Change a value, add a\n");
        sb.append("# line for a new one (a String), or delete a line to remove it. A changed value keeps its type.\n");
        sb.append("# The body is all the text after the ").append(BODY).append(" line, and a changed body keeps its type");
        if (bodyType != null) {
            sb.append(" (").append(bodyType).append(")");
        }
        sb.append(".\n");
        if (bodyPartial) {
            sb.append("# The body below is not all of the body: a changed body replaces all of it.\n");
        }
        for (String line : skipped) {
            sb.append("# ").append(line).append("\n");
        }
        for (Section s : SECTIONS) {
            sb.append(s.marker()).append("\n");
            for (Map.Entry<String, String> e : values.get(s).entrySet()) {
                sb.append(e.getKey()).append(": ").append(e.getValue()).append("\n");
            }
        }
        sb.append(BODY).append("\n");
        sb.append(body).append("\n");
        return sb.toString();
    }

    /**
     * The changes the edited text makes to the message: per section (headers, variables, exchange properties) the
     * removed ones first and then the new and changed ones, and the body last.
     *
     * @param  text                     the edited text
     * @return                          the changes, empty when the message is not changed
     * @throws IllegalArgumentException when the text cannot be read, such as a line without a colon or a missing
     *                                  section line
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

        Map<Section, Map<String, String>> edited = new LinkedHashMap<>();
        Section current = null;
        for (String line : head.split("\n")) {
            String trimmed = line.trim();
            if (trimmed.isEmpty() || trimmed.startsWith("#")) {
                continue;
            }
            Section marker = SECTIONS.stream().filter(s -> s.marker().equals(trimmed)).findFirst().orElse(null);
            if (marker != null) {
                current = marker;
                edited.put(current, new LinkedHashMap<>());
                continue;
            }
            if (current == null) {
                throw new IllegalArgumentException("The line is not in a section: " + line);
            }
            int idx = line.indexOf(':');
            if (idx <= 0 || line.substring(0, idx).isBlank()) {
                throw new IllegalArgumentException("The line is not name: value: " + line);
            }
            String key = line.substring(0, idx).trim();
            String value = line.substring(idx + 1);
            if (value.startsWith(" ")) {
                value = value.substring(1);
            }
            edited.get(current).put(key, value);
        }

        for (Section s : SECTIONS) {
            Map<String, String> after = edited.get(s);
            if (after == null) {
                throw new IllegalArgumentException("The " + s.marker() + " line is missing");
            }
            Map<String, String> before = values.get(s);
            for (String key : before.keySet()) {
                if (!after.containsKey(key)) {
                    answer.add(new Change("remove" + s.command(), key, null, null));
                }
            }
            for (Map.Entry<String, String> e : after.entrySet()) {
                String key = e.getKey();
                if (!before.containsKey(key)) {
                    answer.add(new Change("set" + s.command(), key, e.getValue(), null));
                } else if (!before.get(key).equals(e.getValue())) {
                    answer.add(new Change("set" + s.command(), key, e.getValue(), types.get(s).get(key)));
                }
            }
        }
        if (!body.equals(newBody)) {
            answer.add(new Change("setbody", null, newBody, bodyType));
        }
        return answer;
    }
}
