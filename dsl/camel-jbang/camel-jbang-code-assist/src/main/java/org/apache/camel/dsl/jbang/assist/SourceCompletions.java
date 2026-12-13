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

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.function.Function;

/**
 * The completions at a position of a route file or application.properties, for an editor: what can go there, and the
 * part of the line it replaces. It covers the endpoint uri the cursor is in, in a YAML, Java or XML route (the
 * component, the path, an option and its value), and the keys and values of application.properties. The line is read on
 * its own, so it works while the file does not parse. The knowledge is in {@link SourceAssist}.
 */
public final class SourceCompletions {

    /** What is completed. */
    public enum Kind {
        /** The component of an endpoint uri, before its colon. */
        COMPONENT,
        /** The path of an endpoint uri: the Kamelet of kamelet:, the api and method of an API component. */
        PATH,
        /** An option of an endpoint uri, after ? or &. */
        OPTION,
        /** The value of an option of an endpoint uri, after =. */
        OPTION_VALUE,
        /** The key of a property. */
        PROPERTY_KEY,
        /** The value of a property, after =. */
        PROPERTY_VALUE
    }

    /**
     * The completions at a position.
     *
     * @param items  what can go there, in the order to show them
     * @param kind   what is completed
     * @param prefix what is typed of it before the cursor
     * @param start  the column, from 0, the text to replace starts at
     * @param end    the column after the text to replace: the rest of the word after the cursor is replaced too
     * @param suffix what follows the inserted text (: after a component, = after an option)
     * @param rest   the rest of the line after the text to replace
     */
    public record Completions(
            List<CompletionItem> items, Kind kind, String prefix, int start, int end, String suffix, String rest) {

        /** The items that start with what is typed, ignoring case, each key once. */
        public List<CompletionItem> matching() {
            String typed = prefix.toLowerCase(Locale.ROOT);
            Set<String> keys = new LinkedHashSet<>();
            List<CompletionItem> answer = new ArrayList<>();
            for (CompletionItem item : items) {
                if (item.key().toLowerCase(Locale.ROOT).startsWith(typed) && keys.add(item.key())) {
                    answer.add(item);
                }
            }
            return answer;
        }

        /**
         * The text that replaces the range for the item: its text, then the suffix unless the line has it already (a
         * group of property keys has none, as its keys come next).
         */
        public String textFor(CompletionItem item) {
            String text = item.insertText();
            if (kind == Kind.PROPERTY_KEY && text.endsWith(".")) {
                return text;
            }
            if (kind == Kind.PATH && text.endsWith("/") && rest.startsWith("/")) {
                // the / after an api name is there already
                return text.substring(0, text.length() - 1);
            }
            return suffix.isEmpty() || rest.startsWith(suffix) ? text : text + suffix;
        }
    }

    private SourceCompletions() {
    }

    /**
     * The completions at a position.
     *
     * @param  assist    the assist of the project
     * @param  fileName  the name of the file, whose extension says what it is
     * @param  lines     the lines of the file
     * @param  row       the line of the cursor, from 0
     * @param  col       the column of the cursor, from 0
     * @param  directory the directory of the file, for the project's own Kamelets; may be null
     * @return           the completions, or null when nothing is completed there
     */
    public static Completions at(
            SourceAssist assist, String fileName, List<String> lines, int row, int col, Path directory) {
        if (assist == null || fileName == null || lines == null || row < 0 || row >= lines.size()) {
            return null;
        }
        String line = lines.get(row);
        int at = Math.max(0, Math.min(col, line.length()));
        String name = fileName.toLowerCase(Locale.ROOT);
        if (name.endsWith(".properties")) {
            return property(line, at, assist::providePropertyCompletions, assist::providePropertyValueCompletions);
        }
        EndpointUriContext uri;
        if (name.endsWith(".java")) {
            uri = EndpointUriContext.inJava(line, at);
        } else if (name.endsWith(".xml")) {
            uri = EndpointUriContext.inXml(line, at);
        } else if (name.endsWith(".yaml") || name.endsWith(".yml")) {
            uri = inYaml(lines, row, at);
        } else {
            uri = null;
        }
        if (uri == null || !uri.isEndpoint()) {
            return null;
        }
        return uri(uri, line, at, context -> assist.provideYamlKeyCompletions(context, directory),
                assist::provideYamlValueCompletions);
    }

    /**
     * The endpoint uri the cursor is in on a YAML line: the value of an endpoint EIP ({@code - to: kafka:x}), or of a
     * {@code uri:} under one; null when the cursor is not in one.
     */
    static EndpointUriContext inYaml(List<String> lines, int row, int col) {
        String text = lines.get(row).substring(0, col).stripLeading();
        if (text.startsWith("- ")) {
            text = text.substring(2).stripLeading();
        }
        int colon = text.indexOf(':');
        if (colon <= 0) {
            return null;
        }
        String key = text.substring(0, colon).trim();
        String value = text.substring(colon + 1).stripLeading();
        if (value.startsWith("\"") || value.startsWith("'")) {
            value = value.substring(1);
        }
        if (value.indexOf('"') >= 0 || value.indexOf('\'') >= 0 || value.indexOf(' ') >= 0) {
            // the cursor is after the value
            return null;
        }
        String call = "uri".equals(key) ? parentKey(lines, row) : key;
        return call != null ? new EndpointUriContext(call, value) : null;
    }

    /** The key of the mapping a YAML line is in: the first line above with less indentation. */
    private static String parentKey(List<String> lines, int row) {
        int indent = YamlLines.countLeadingSpaces(lines.get(row));
        for (int i = row - 1; i >= 0; i--) {
            String prev = lines.get(i);
            if (prev.isBlank() || prev.trim().startsWith("#")) {
                continue;
            }
            if (YamlLines.countLeadingSpaces(prev) < indent) {
                return DeprecationChecks.key(prev);
            }
        }
        return null;
    }

    /**
     * The completions of the endpoint uri the cursor is in: the component before the colon, the path, an option, its
     * value. The names come from the providers, with the contexts of {@link SourceAssist#provideYamlKeyCompletions} and
     * {@link SourceAssist#provideYamlValueCompletions}.
     *
     * @param  c      the uri the cursor is in, and the call it is given to
     * @param  line   the line
     * @param  col    the column of the cursor, from 0
     * @param  keys   the names for a context: the components, the path, the options
     * @param  values the values of an option; may be null
     * @return        the completions, or null when there are none
     */
    public static Completions uri(
            EndpointUriContext c, String line, int col, Function<String, List<CompletionItem>> keys,
            Function<String, List<CompletionItem>> values) {
        String before = c.before();
        String role = c.role();
        int colon = before.indexOf(':');
        if (colon < 0) {
            return completions(keys.apply("yaml-uri:" + role), Kind.COMPONENT, before, line, col, ":");
        }
        String scheme = before.substring(0, colon);
        int q = before.indexOf('?');
        if (q < 0) {
            return path(role, before, line, col, keys);
        }
        int sep = Math.max(before.lastIndexOf('?'), before.lastIndexOf('&'));
        String segment = before.substring(sep + 1);
        int eq = segment.indexOf('=');
        if (eq >= 0) {
            if (values == null) {
                return null;
            }
            List<CompletionItem> items = values.apply("yaml:" + scheme + ":" + segment.substring(0, eq));
            return completions(items, Kind.OPTION_VALUE, segment.substring(eq + 1), line, col, "");
        }
        List<String> given = new ArrayList<>();
        for (String pair : (sep > q ? before.substring(q + 1, sep) : "").split("&")) {
            if (!pair.isEmpty()) {
                given.add(pair.contains("=") ? pair.substring(0, pair.indexOf('=')) : pair);
            }
        }
        List<CompletionItem> items = keys.apply(
                "yaml:" + scheme + ":" + role + ":" + String.join(",", given) + "|" + before.substring(0, sep));
        return completions(items, Kind.OPTION, segment, line, col, "=");
    }

    /**
     * The completions of the path segment at the cursor of an endpoint uri: the Kamelet of kamelet:, the api name and
     * method name of an API component (CAMEL-28275).
     *
     * @param role   consumer or producer
     * @param before the uri up to the cursor
     */
    public static Completions path(
            String role, String before, String line, int col, Function<String, List<CompletionItem>> keys) {
        List<CompletionItem> items = keys.apply("yaml-path:" + role + "|" + before);
        return completions(items, Kind.PATH, EndpointPathCompletions.prefix(before), line, col, "");
    }

    /**
     * The completions of a line of application.properties: the key, or its value after =.
     *
     * @param keys   the keys of a group, given what is typed up to its last dot
     * @param values the values of a key; may be null
     */
    public static Completions property(
            String line, int col, Function<String, List<CompletionItem>> keys,
            Function<String, List<CompletionItem>> values) {
        int eq = line.indexOf('=');
        if (eq >= 0 && col > eq) {
            if (values == null) {
                return null;
            }
            String prefix = line.substring(eq + 1, col).stripLeading();
            List<CompletionItem> items = values.apply(line.substring(0, eq).trim());
            int start = col - prefix.length();
            return items == null || items.isEmpty()
                    ? null : new Completions(items, Kind.PROPERTY_VALUE, prefix, start, line.length(), "", "");
        }
        String prefix = line.substring(0, col).stripLeading();
        if (prefix.startsWith("#") || prefix.startsWith("!")) {
            return null;
        }
        // all the keys of the group (up to the last dot), so the list is there while typing
        int lastDot = prefix.lastIndexOf('.');
        List<CompletionItem> items = keys.apply(lastDot >= 0 ? prefix.substring(0, lastDot + 1) : prefix);
        if (items == null || items.isEmpty()) {
            return null;
        }
        int end = eq >= 0 ? eq : line.length();
        while (end > col && Character.isWhitespace(line.charAt(end - 1))) {
            end--;
        }
        return new Completions(items, Kind.PROPERTY_KEY, prefix, col - prefix.length(), end, "=", line.substring(end));
    }

    private static Completions completions(
            List<CompletionItem> items, Kind kind, String prefix, String line, int col, String suffix) {
        if (items == null || items.isEmpty()) {
            return null;
        }
        int end = col;
        while (end < line.length() && isWordChar(line.charAt(end), kind)) {
            end++;
        }
        return new Completions(items, kind, prefix, col - prefix.length(), end, suffix, line.substring(end));
    }

    /** A character of the name or value being completed, which the completion replaces with it. */
    private static boolean isWordChar(char c, Kind kind) {
        if (kind == Kind.OPTION_VALUE) {
            return c != '&' && c != '"' && c != '\'' && c != '\\';
        }
        return Character.isLetterOrDigit(c) || c == '-' || c == '_' || c == '.';
    }
}
