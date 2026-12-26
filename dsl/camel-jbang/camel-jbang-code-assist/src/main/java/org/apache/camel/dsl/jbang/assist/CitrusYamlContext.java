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
package org.apache.camel.dsl.jbang.assist;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Where the cursor is in a Citrus test (test/orders.citrus.it.yaml): the keys it is nested under, the keys beside it,
 * whether it starts an item of a list; and the function (citrus:name) or validation matcher (@name@) it is on. It reads
 * the lines only, so it works while the test does not parse. Unlike {@link YamlContext}, which knows the YAML DSL of
 * Camel, it knows no key: a Citrus test is a map with lists of maps (actions, variables, endpoints), and the first key
 * of an item is on the line of its "- ".
 */
public final class CitrusYamlContext {

    /**
     * The names Citrus runs as a YAML test, lower case: name.citrus.yaml, name.citrus.it.yaml, name.citrus-test.yaml...
     */
    private static final Pattern CITRUS_TEST = Pattern.compile(".+\\.citrus(?:[.-][^/\\\\]+)?\\.ya?ml");
    /** A function being typed: citrus: and what is typed of its name, up to the cursor. */
    private static final Pattern FUNCTION_TYPED = Pattern.compile("citrus:([A-Za-z0-9_]*)$");
    /**
     * A validation matcher being typed: @ and what is typed of its name, up to the cursor. The @ does not follow a
     * letter (a mail address), a dot, another @ or the ) of a matcher it closes.
     */
    private static final Pattern MATCHER_TYPED = Pattern.compile("(?<![A-Za-z0-9_.@)])@([A-Za-z0-9_]*)$");
    private static final Pattern FUNCTION = Pattern.compile("citrus:([A-Za-z0-9_]+)");
    private static final Pattern MATCHER = Pattern.compile("(?<![A-Za-z0-9_.@)])@([A-Za-z0-9_]+)");

    /** A function or a validation matcher. */
    public enum TokenKind {
        FUNCTION,
        MATCHER
    }

    /**
     * A function or validation matcher on a line.
     *
     * @param kind  function or matcher
     * @param name  its name, or what is typed of it
     * @param start the column, from 0, its name starts at
     * @param end   the column after its name
     */
    public record Token(TokenKind kind, String name, int start, int end) {
    }

    /**
     * Where the cursor is in the keys of the test.
     *
     * @param path     the keys from the top of the test to the node the cursor is in, the items of a list going by the
     *                 key of the list
     * @param existing the keys the node has already, besides the one of the line of the cursor
     * @param key      the key whose value the cursor is in, or null when the cursor is where a key goes
     * @param typed    what is typed of the key, or of the value, up to the cursor
     * @param dashed   whether the line of the cursor starts with the "- " of an item
     * @param inItem   whether the cursor is in an item of a list that has keys above it
     */
    public record Position(
            List<String> path, Set<String> existing, String key, String typed, boolean dashed, boolean inItem) {

        /** The path, the keys joined by /; empty at the top of the test. */
        public String pathText() {
            return String.join("/", path);
        }

        /** Whether a key goes here as the first key of a new item ("- key:") of a list of maps. */
        public boolean startsItem(boolean list) {
            return dashed || list && !inItem;
        }
    }

    private CitrusYamlContext() {
    }

    /**
     * Whether a file is a Citrus test, by its name: orders.citrus.yaml, orders.citrus.it.yaml, orders.citrus-it.yml.
     */
    public static boolean isCitrusTest(String fileName) {
        return fileName != null && CITRUS_TEST.matcher(fileName.toLowerCase(Locale.ROOT)).matches();
    }

    /**
     * Where the cursor is in the keys of the test.
     *
     * @param  lines the lines of the test
     * @param  row   the line of the cursor, from 0
     * @param  col   the column of the cursor, from 0; on a line of whitespace only, the indent it is at
     * @return       the position, or null in a comment, in the text of a block scalar (key: |), or below a key that has
     *               a value
     */
    public static Position at(List<String> lines, int row, int col) {
        if (lines == null || row < 0 || row >= lines.size()) {
            return null;
        }
        String line = lines.get(row);
        String trimmed = line.trim();
        if (trimmed.startsWith("#")) {
            return null;
        }
        boolean dashed = isDashed(trimmed);
        String content = content(trimmed);
        int at = Math.max(0, Math.min(col, line.length()));
        int indent = line.isBlank() ? Math.max(0, col) : keyColumn(line);
        String key = null;
        String typed;
        int sep = keySeparator(content);
        if (sep > 0 && at > indent + sep) {
            key = content.substring(0, sep).trim();
            typed = line.substring(Math.min(indent + sep + 1, at), at).stripLeading();
        } else {
            typed = at > indent ? line.substring(indent, at) : "";
        }
        // the keys it is nested under, from the lines above with less indentation
        List<String> path = new ArrayList<>();
        boolean inItem = false;
        // past the "- " of an item: the key of its list may be at the same indent as the dash
        boolean afterDash = false;
        int level = indent;
        boolean first = true;
        for (int i = row - 1; i >= 0; i--) {
            String above = lines.get(i);
            String t = above.trim();
            if (t.isEmpty() || t.startsWith("#")) {
                continue;
            }
            int lead = leadingSpaces(above);
            boolean itemLine = isDashed(t);
            int keyCol = keyColumn(above);
            if (itemLine && keyCol == level) {
                // the first key of the item the cursor is in
                if (first && !dashed) {
                    inItem = true;
                }
                level = lead;
                afterDash = true;
                first = false;
                continue;
            }
            if (keyCol < level || afterDash && !itemLine && lead == level) {
                String c = content(t);
                int s = keySeparator(c);
                if (s <= 0) {
                    break;
                }
                String value = c.substring(s + 1).trim();
                if (value.startsWith("|") || value.startsWith(">")) {
                    // the text of a block scalar
                    return null;
                }
                if (!value.isEmpty() && !value.startsWith("#")) {
                    // below a key that has a value: nothing goes there
                    return null;
                }
                path.add(c.substring(0, s).trim());
                level = lead;
                afterDash = itemLine;
                first = false;
            }
        }
        Collections.reverse(path);
        return new Position(path, siblings(lines, row, indent, dashed), key, typed, dashed, inItem);
    }

    /** The function or validation matcher being typed before the cursor, or null. */
    public static Token typing(String line, int col) {
        if (line == null) {
            return null;
        }
        int at = Math.max(0, Math.min(col, line.length()));
        String before = line.substring(0, at);
        Matcher m = FUNCTION_TYPED.matcher(before);
        TokenKind kind = TokenKind.FUNCTION;
        if (!m.find()) {
            m = MATCHER_TYPED.matcher(before);
            kind = TokenKind.MATCHER;
            if (!m.find()) {
                return null;
            }
        }
        int end = at;
        while (end < line.length() && isNameChar(line.charAt(end))) {
            end++;
        }
        return new Token(kind, m.group(1), m.start(1), end);
    }

    /**
     * The functions and validation matchers of a line: the one the column is on, or all of them for a column of -1 (a
     * view with no cursor).
     */
    public static List<Token> tokens(String line, int col) {
        List<Token> answer = new ArrayList<>();
        if (line == null) {
            return answer;
        }
        for (TokenKind kind : TokenKind.values()) {
            Matcher m = (kind == TokenKind.FUNCTION ? FUNCTION : MATCHER).matcher(line);
            while (m.find()) {
                if (col < 0 || col >= m.start() && col <= m.end(1)) {
                    answer.add(new Token(kind, m.group(1), m.start(1), m.end(1)));
                }
            }
        }
        answer.sort((a, b) -> Integer.compare(a.start(), b.start()));
        return answer;
    }

    /** The keys beside the line in its map: at the same key column, up to the start of its item or map. */
    private static Set<String> siblings(List<String> lines, int row, int indent, boolean dashed) {
        Set<String> keys = new LinkedHashSet<>();
        if (!dashed) {
            for (int i = row - 1; i >= 0; i--) {
                String line = lines.get(i);
                String t = line.trim();
                if (t.isEmpty() || t.startsWith("#")) {
                    continue;
                }
                int keyCol = keyColumn(line);
                if (keyCol < indent) {
                    break;
                }
                if (keyCol == indent) {
                    addKey(keys, t);
                    if (isDashed(t)) {
                        // the first key of the item
                        break;
                    }
                }
            }
        }
        for (int i = row + 1; i < lines.size(); i++) {
            String line = lines.get(i);
            String t = line.trim();
            if (t.isEmpty() || t.startsWith("#")) {
                continue;
            }
            int keyCol = keyColumn(line);
            if (keyCol < indent || keyCol == indent && isDashed(t)) {
                // the end of the map, or the next item
                break;
            }
            if (keyCol == indent) {
                addKey(keys, t);
            }
        }
        return keys;
    }

    private static void addKey(Set<String> keys, String trimmed) {
        String c = content(trimmed);
        int s = keySeparator(c);
        if (s > 0) {
            keys.add(c.substring(0, s).trim());
        }
    }

    /** Whether a trimmed line starts an item of a list. */
    private static boolean isDashed(String trimmed) {
        return trimmed.equals("-") || trimmed.startsWith("- ");
    }

    /** A trimmed line without the "- " of an item. */
    private static String content(String trimmed) {
        return isDashed(trimmed) ? trimmed.substring(1).stripLeading() : trimmed;
    }

    /** The column the key of a line starts at: after the "- " of an item. */
    private static int keyColumn(String line) {
        int lead = leadingSpaces(line);
        String t = line.trim();
        if (!isDashed(t)) {
            return lead;
        }
        String c = content(t);
        return c.isEmpty() ? lead + 2 : line.indexOf(c, lead + 1);
    }

    /** The colon that ends the key of a line: followed by a space or the end of the line; -1 when there is none. */
    static int keySeparator(String content) {
        if (content.startsWith("\"") || content.startsWith("'")) {
            // a quoted key: the colon after its closing quote
            int close = content.indexOf(content.charAt(0), 1);
            if (close < 0) {
                return -1;
            }
            int s = content.indexOf(':', close);
            return s > 0 && (s + 1 == content.length() || content.charAt(s + 1) == ' ') ? s : -1;
        }
        for (int i = 0; i < content.length(); i++) {
            char c = content.charAt(i);
            if (c == ':' && (i + 1 == content.length() || content.charAt(i + 1) == ' ')) {
                return i;
            }
            if (c == ' ' && i + 1 < content.length() && content.charAt(i + 1) == '#') {
                return -1;
            }
        }
        return -1;
    }

    private static int leadingSpaces(String line) {
        int n = 0;
        while (n < line.length() && line.charAt(n) == ' ') {
            n++;
        }
        return n;
    }

    private static boolean isNameChar(char c) {
        return Character.isLetterOrDigit(c) || c == '_';
    }
}
