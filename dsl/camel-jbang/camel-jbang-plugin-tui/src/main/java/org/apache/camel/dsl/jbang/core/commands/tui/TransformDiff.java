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
package org.apache.camel.dsl.jbang.core.commands.tui;

import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;

import org.apache.camel.util.json.JsonObject;
import org.apache.camel.util.json.Jsoner;

/**
 * F7 on the Transform screen: what a step changed, as the diff of its input and its output, both as the panes show them
 * (JSON pretty printed), so a mapping that changes a few fields of a large body shows just those.
 */
final class TransformDiff {

    /** Lines of the same text around a change, as a unified diff has them. */
    static final int CONTEXT = 3;

    static final EditDiff.DiffEntry NOTHING_IN_COMMON = new EditDiff.DiffEntry(
            '~', "no line in common: the step changes the whole text, such as JSON to XML", -1);

    private TransformDiff() {
    }

    /**
     * @param  input  the input of the step, as text
     * @param  answer the answer of the step
     * @return        the diff of the input and the output, or null when the step has no output (not run, or it failed)
     */
    static List<EditDiff.DiffEntry> of(String input, JsonObject answer) {
        if (input == null || answer == null || !"ok".equals(answer.getString("status"))) {
            return null;
        }
        Object value = answer.containsKey("output") ? answer.get("output") : answer.get("result");
        List<String> before = lines(input);
        List<String> after = lines(value);
        List<EditDiff.DiffEntry> entries = new ArrayList<>(EditDiff.unifiedDiff(before, after, CONTEXT));
        boolean common = entries.isEmpty() || entries.stream().anyMatch(e -> e.type() == ' ');
        if (!common && !before.isEmpty() && !after.isEmpty()) {
            entries.add(0, NOTHING_IN_COMMON);
        }
        return entries;
    }

    /**
     * The lines of a value for the diff; JSON without the comma at the end of a line, so a key added after another does
     * not show that one as changed too.
     */
    static List<String> lines(Object value) {
        String text = text(value);
        String trimmed = text.strip();
        boolean json = trimmed.startsWith("{") && trimmed.endsWith("}") || trimmed.startsWith("[") && trimmed.endsWith("]");
        return text.lines().map(l -> json && l.endsWith(",") ? l.substring(0, l.length() - 1) : l).toList();
    }

    /**
     * A value as the panes show it, JSON pretty printed, with the keys of each object sorted: a mapping that builds the
     * same keys in another order changes no line, and a changed value is one line.
     */
    static String text(Object value) {
        Object data = value instanceof Map<?, ?> || value instanceof Collection<?> ? value : null;
        String trimmed = value instanceof String s ? s.strip() : "";
        if (data == null && (trimmed.startsWith("{") || trimmed.startsWith("["))) {
            try {
                data = Jsoner.deserialize(trimmed);
            } catch (Exception e) {
                // not JSON: as text
            }
        }
        if (data instanceof Map<?, ?> || data instanceof Collection<?>) {
            return Jsoner.prettyPrint(Jsoner.serialize(sorted(data)), 2).stripTrailing();
        }
        return TransformRun.output(value);
    }

    private static Object sorted(Object value) {
        if (value instanceof Map<?, ?> map) {
            Map<String, Object> answer = new TreeMap<>();
            map.forEach((k, v) -> answer.put(String.valueOf(k), sorted(v)));
            // a JsonObject keeps the order it is given, and Jsoner writes a Map in its order
            return new JsonObject(answer);
        }
        if (value instanceof Collection<?> list) {
            List<Object> answer = new ArrayList<>();
            list.forEach(v -> answer.add(sorted(v)));
            return answer;
        }
        return value;
    }
}
