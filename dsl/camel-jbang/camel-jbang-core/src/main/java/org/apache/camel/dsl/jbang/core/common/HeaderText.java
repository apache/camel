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
package org.apache.camel.dsl.jbang.core.common;

import java.util.LinkedHashMap;
import java.util.Map;

import org.apache.camel.util.json.DeserializationException;
import org.apache.camel.util.json.Jsoner;

/**
 * The one format of the headers (and variables) the tools take: a JSON object, or one {@code name=value} or
 * {@code name: value} per line.
 */
public final class HeaderText {

    /** The description of a headers argument, the same for every tool. */
    public static final String DESC
            = "Headers: a JSON object, or one name=value or name: value per line (the first = or : splits the line).";

    private HeaderText() {
    }

    /**
     * @param  what                     the argument, for the error, such as headers
     * @param  text                     the argument, or null
     * @return                          the values by name in order (a JSON value keeps its type), or null when there
     *                                  are none
     * @throws IllegalArgumentException when the text is not valid JSON that starts with a brace, or a line has no
     *                                  separator
     */
    public static Map<String, Object> parse(String what, String text) {
        if (text == null || text.isBlank()) {
            return null;
        }
        String trimmed = text.strip();
        Map<String, Object> answer = new LinkedHashMap<>();
        if (trimmed.startsWith("{")) {
            Object json;
            try {
                json = Jsoner.deserialize(trimmed);
            } catch (DeserializationException e) {
                throw new IllegalArgumentException(what + " is not a valid JSON object: " + e.getMessage());
            }
            if (json instanceof Map<?, ?> map) {
                map.forEach((k, v) -> answer.put(String.valueOf(k), v));
                return answer.isEmpty() ? null : answer;
            }
        }
        for (String line : trimmed.split("\\R")) {
            String entry = line.strip();
            if (entry.isEmpty()) {
                continue;
            }
            int eq = entry.indexOf('=');
            int colon = entry.indexOf(':');
            int pos = eq < 0 ? colon : colon < 0 ? eq : Math.min(eq, colon);
            if (pos <= 0) {
                throw new IllegalArgumentException(
                        "A line of " + what + " must be in key=value format, was: " + entry
                                                   + " (or pass a JSON object)");
            }
            answer.put(entry.substring(0, pos).strip(), entry.substring(pos + 1).strip());
        }
        return answer.isEmpty() ? null : answer;
    }
}
