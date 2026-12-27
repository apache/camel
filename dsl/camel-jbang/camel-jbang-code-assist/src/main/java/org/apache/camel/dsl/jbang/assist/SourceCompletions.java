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
import java.util.function.BiFunction;
import java.util.function.Function;
import java.util.function.Predicate;

import org.apache.camel.dsl.jbang.assist.YamlContext.YamlEndpointContext;
import org.apache.camel.dsl.jbang.assist.YamlContext.YamlUriContext;

/**
 * The completions at a position of a route file or application.properties, for any editor: what can go there, and the
 * edit that puts a chosen item in. It covers what the Source tab of the Camel TUI completes:
 * <ul>
 * <li>the simple expression the cursor is in, in any route file</li>
 * <li>the endpoint uri the cursor is in: the component, the path, an option and its value</li>
 * <li>the YAML DSL: the keys and values of the tree (EIPs, expressions, route options), the options of an endpoint
 * under its parameters: and their values</li>
 * <li>the Java DSL route chain after a dot, and the elements, attributes and values of the XML DSL</li>
 * <li>the keys and values of application.properties</li>
 * <li>a Citrus test: its keys and values, the functions (citrus:) and validation matchers (@) of a value
 * (CAMEL-28887)</li>
 * </ul>
 * It reads the text around the cursor only, so it works while the file does not parse. The names come from
 * {@link Providers}, which {@link Providers#of} makes from a {@link SourceAssist}.
 */
public final class SourceCompletions {

    /** The language of a file, which says what is completed in it. */
    public enum Language {
        YAML,
        JAVA,
        XML,
        PROPERTIES,
        /** A Citrus test, such as test/orders.citrus.it.yaml: YAML, but not a route. */
        CITRUS;

        /** The language of a file by its name; null for a file of none of them. */
        public static Language of(String fileName) {
            if (fileName == null) {
                return null;
            }
            String name = fileName.toLowerCase(Locale.ROOT);
            if (CitrusYamlContext.isCitrusTest(name)) {
                return CITRUS;
            } else if (name.endsWith(".yaml") || name.endsWith(".yml")) {
                return YAML;
            } else if (name.endsWith(".java")) {
                return JAVA;
            } else if (name.endsWith(".xml")) {
                return XML;
            } else if (name.endsWith(".properties")) {
                return PROPERTIES;
            }
            return null;
        }
    }

    /** What is completed. */
    public enum Kind {
        /** The component of an endpoint uri of a Java or XML route, before its colon. */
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
        PROPERTY_VALUE,
        /** A function, name or operator of a simple expression. */
        SIMPLE,
        /** An element, attribute or value of an XML route. */
        XML,
        /** A method of the Java DSL route chain. */
        JAVA,
        /** A key of the YAML DSL: of the tree, or an option of an endpoint under its parameters:. */
        YAML_KEY,
        /** A value of the YAML DSL: of the tree, of an endpoint option, or the component of a uri. */
        YAML_VALUE,
        /** A function of a Citrus test, after citrus:. */
        CITRUS_FUNCTION,
        /** A validation matcher of a Citrus test, after @. */
        CITRUS_MATCHER
    }

    /**
     * Where the names come from.
     *
     * @param keys         the keys for a context: the components, the path and options of a uri, the YAML tree; the
     *                     keys of a group of properties
     * @param values       the values for a context: of an option, of the YAML tree; the values of a property; may be
     *                     null
     * @param simple       the completions of a simple expression; may be null
     * @param xml          the completions of an XML route; may be null
     * @param java         the completions of the Java DSL route chain; may be null
     * @param listItemNode whether a YAML key holds a list, whose children are inserted as list items; may be null
     */
    public record Providers(
            Function<String, List<CompletionItem>> keys,
            Function<String, List<CompletionItem>> values,
            BiFunction<SimpleCompletionContext, List<String>, List<CompletionItem>> simple,
            BiFunction<XmlCompletionContext, List<String>, List<CompletionItem>> xml,
            Function<JavaChainContext, List<CompletionItem>> java,
            Predicate<String> listItemNode) {

        /**
         * The providers of {@link SourceAssist} for a file.
         *
         * @param directory the directory of the file, for the project's own Kamelets; may be null
         */
        public static Providers of(SourceAssist assist, String fileName, Path directory) {
            Language language = Language.of(fileName);
            if (language == null) {
                return new Providers(null, null, null, null, null, null);
            }
            if (language == Language.PROPERTIES) {
                return new Providers(
                        assist::providePropertyCompletions, assist::providePropertyValueCompletions,
                        null, null, null, null);
            }
            if (language == Language.CITRUS) {
                // never the YAML DSL of Camel: nothing when the Citrus assist is not there
                return citrus(assist.getCitrusAssist());
            }
            return new Providers(
                    context -> assist.provideYamlKeyCompletions(context, directory),
                    assist::provideYamlValueCompletions,
                    assist::provideSimpleCompletions,
                    language == Language.XML ? assist::provideXmlCompletions : null,
                    language == Language.JAVA ? assist::provideJavaCompletions : null,
                    language == Language.YAML ? assist::isListChildrenNode : null);
        }

        /**
         * The providers of a Citrus test, by the contexts {@link SourceCompletions} asks with: the keys of a node
         * (citrus-keys:path|existing,keys), the functions (citrus-functions:) and the matchers (citrus-matchers:); the
         * values of a key (citrus-value:path|key); whether a node is a list of maps (its path).
         *
         * @param citrus what the test is completed with; null for no completion
         */
        public static Providers citrus(CitrusAssist citrus) {
            if (citrus == null) {
                return new Providers(null, null, null, null, null, null);
            }
            return new Providers(
                    context -> citrusKeys(citrus, context), context -> citrusValues(citrus, context),
                    null, null, null, citrus::isList);
        }

        private static List<CompletionItem> citrusKeys(CitrusAssist citrus, String context) {
            if (context == null) {
                return List.of();
            } else if (context.equals(CITRUS_FUNCTIONS)) {
                return citrus.functions();
            } else if (context.equals(CITRUS_MATCHERS)) {
                return citrus.matchers();
            } else if (!context.startsWith(CITRUS_KEYS)) {
                return List.of();
            }
            String body = context.substring(CITRUS_KEYS.length());
            int bar = body.indexOf('|');
            Set<String> existing = new LinkedHashSet<>();
            if (bar >= 0) {
                for (String key : body.substring(bar + 1).split(",")) {
                    if (!key.isEmpty()) {
                        existing.add(key);
                    }
                }
            }
            return citrus.keys(bar >= 0 ? body.substring(0, bar) : body, existing);
        }

        private static List<CompletionItem> citrusValues(CitrusAssist citrus, String context) {
            if (context == null || !context.startsWith(CITRUS_VALUE)) {
                return List.of();
            }
            String body = context.substring(CITRUS_VALUE.length());
            int bar = body.indexOf('|');
            return bar >= 0 ? citrus.values(body.substring(0, bar), body.substring(bar + 1)) : List.of();
        }
    }

    /** The context of the keys of a node of a Citrus test: citrus-keys:path|existing,keys. */
    public static final String CITRUS_KEYS = "citrus-keys:";
    /** The context of the value of a key of a Citrus test: citrus-value:path|key. */
    public static final String CITRUS_VALUE = "citrus-value:";
    /** The context of the functions of a Citrus test. */
    public static final String CITRUS_FUNCTIONS = "citrus-functions:";
    /** The context of the validation matchers of a Citrus test. */
    public static final String CITRUS_MATCHERS = "citrus-matchers:";

    /**
     * The edit that puts a chosen item in: the text that replaces a range of the line of the cursor.
     *
     * @param start  the column, from 0, the range starts at
     * @param end    the column after the range
     * @param text   the text that replaces the range; it may have several lines
     * @param caret  where the cursor goes, as an offset in the text
     * @param reopen whether to complete again where the cursor goes: the keys of a group, the names after header.
     */
    public record Edit(int start, int end, String text, int caret, boolean reopen) {

        /** The line with the range replaced by the text. */
        public String apply(String line) {
            int from = Math.max(0, Math.min(start, line.length()));
            int to = Math.max(from, Math.min(end, line.length()));
            return line.substring(0, from) + text + line.substring(to);
        }
    }

    /** The completions at a position. */
    public static final class Completions {

        private final List<CompletionItem> items;
        private final Kind kind;
        private final String prefix;
        private final String current;
        private final String title;
        private final boolean valueMode;
        private final boolean listItem;
        private final String line;
        private final int col;
        private final int start;
        private final int end;
        private final String suffix;
        private final SimpleCompletionContext simple;
        private final XmlCompletionContext xml;
        private final int yamlIndent;
        private final String nextLine;

        private Completions(Builder b) {
            this.items = b.items != null ? b.items : List.of();
            this.kind = b.kind;
            this.prefix = b.prefix != null ? b.prefix : "";
            this.current = b.current != null ? b.current : this.prefix;
            this.title = b.title;
            this.valueMode = b.valueMode;
            this.listItem = b.listItem;
            this.line = b.line;
            this.col = b.col;
            this.start = b.start;
            this.end = b.end;
            this.suffix = b.suffix != null ? b.suffix : "";
            this.simple = b.simple;
            this.xml = b.xml;
            this.yamlIndent = b.yamlIndent;
            this.nextLine = b.nextLine;
        }

        /** What can go there, in the order to show them. */
        public List<CompletionItem> items() {
            return items;
        }

        /** What is completed. */
        public Kind kind() {
            return kind;
        }

        /** What is typed of it before the cursor, which the items are matched against. */
        public String prefix() {
            return prefix;
        }

        /** What the line has there now: the whole key or value, for the cursor keys of a list. */
        public String current() {
            return current;
        }

        /** The heading of the list (Components, Headers, the options of a component...), or null. */
        public String title() {
            return title;
        }

        /** Whether a value is completed, rather than a key or name. */
        public boolean valueMode() {
            return valueMode;
        }

        /** Whether a YAML key is inserted as a list item ({@code - log:}). */
        public boolean listItem() {
            return listItem;
        }

        /** The column, from 0, the range of a uri or properties completion starts at. */
        public int start() {
            return start;
        }

        /** The column after the range of a uri or properties completion. */
        public int end() {
            return end;
        }

        /**
         * What follows the inserted text of a uri or properties completion (: after a component, = after an option).
         */
        public String suffix() {
            return suffix;
        }

        /** The rest of the line after the range of a uri or properties completion. */
        public String rest() {
            return line.substring(Math.min(end, line.length()));
        }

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

        /** The text that replaces the range for the item. */
        public String textFor(CompletionItem item) {
            return editFor(item).text();
        }

        /** The edit that puts the item in. */
        public Edit editFor(CompletionItem item) {
            return switch (kind) {
                case SIMPLE -> simpleEdit(item);
                case XML -> xmlEdit(item);
                case JAVA -> javaEdit(item);
                case CITRUS_FUNCTION, CITRUS_MATCHER -> citrusEdit(item);
                case YAML_KEY, YAML_VALUE -> yamlEdit(item, valueMode, listItem, line, col, yamlIndent, nextLine);
                default -> rangeEdit(item);
            };
        }

        /** The name or value replaces the range; the : or = after it is not doubled when it is there already. */
        private Edit rangeEdit(CompletionItem item) {
            String text = item.insertText();
            String rest = rest();
            boolean group = kind == Kind.PROPERTY_KEY && text.endsWith(".");
            if (kind == Kind.PATH && text.endsWith("/") && rest.startsWith("/")) {
                // the / after an api name is there already
                text = text.substring(0, text.length() - 1);
            } else if (!group && !suffix.isEmpty() && !rest.startsWith(suffix)) {
                text = text + suffix;
            }
            // a group of property keys: its keys next
            return new Edit(start, end, text, text.length(), group);
        }

        /**
         * The function, name or operator replaces what is typed of it and the rest of the word, with what closes it
         * (the } of a function or name, the space after an operator) unless that is there already. A chosen header. or
         * exchangeProperty. opens the names right away.
         */
        private Edit simpleEdit(CompletionItem item) {
            SimpleCompletionContext.Kind k = simple.kind();
            int to = col;
            while (to < line.length() && isSimpleWordChar(line.charAt(to), k)) {
                to++;
            }
            String text = item.insertText();
            String closing = simple.closing();
            if (k == SimpleCompletionContext.Kind.FUNCTION && text.endsWith("}")) {
                text = text.substring(0, text.length() - 1);
                closing = "}";
            }
            boolean stem = k == SimpleCompletionContext.Kind.FUNCTION
                    && (text.endsWith(".") || text.endsWith("[") || text.endsWith(":") || text.endsWith("("));
            boolean hasClosing = !closing.isEmpty() && line.startsWith(closing, to);
            String all = text + (hasClosing ? "" : closing);
            return new Edit(
                    col - prefix.length(), to, all, all.length(),
                    stem || k == SimpleCompletionContext.Kind.TIME_ZONE);
        }

        /**
         * The element, attribute or value replaces what is typed of it and the rest of the name; the cursor goes where
         * the snippet says (in the first required attribute, inside the new element, in the quotes of the new
         * attribute, whose values open right away).
         */
        private Edit xmlEdit(CompletionItem item) {
            boolean value = xml.kind() == XmlCompletionContext.Kind.VALUE;
            int to = col;
            while (to < line.length() && (value
                    ? line.charAt(to) != '"' && line.charAt(to) != '\''
                    : Character.isLetterOrDigit(line.charAt(to)) || line.charAt(to) == '-')) {
                to++;
            }
            String text = item.insertText();
            int caret = text.indexOf(XmlCompletions.CARET);
            if (caret >= 0) {
                text = text.substring(0, caret) + text.substring(caret + 1);
            }
            return new Edit(
                    col - prefix.length(), to, text, caret >= 0 ? caret : text.length(),
                    xml.kind() == XmlCompletionContext.Kind.ATTRIBUTE);
        }

        /**
         * The method replaces the name typed after the dot, with its parentheses (the cursor inside them when it takes
         * arguments) unless they follow already.
         */
        private Edit javaEdit(CompletionItem item) {
            int to = col;
            while (to < line.length() && Character.isJavaIdentifierPart(line.charAt(to))) {
                to++;
            }
            String text = item.insertText();
            int caret = text.indexOf(XmlCompletions.CARET);
            if (caret >= 0) {
                text = text.substring(0, caret) + text.substring(caret + 1);
            }
            if (to < line.length() && line.charAt(to) == '(') {
                // the arguments are there already: only the name changes
                text = item.key();
                caret = -1;
            }
            return new Edit(col - prefix.length(), to, text, caret >= 0 ? caret : text.length(), false);
        }

        /**
         * The function or matcher replaces its name typed after citrus: or @, with its parentheses (the cursor inside
         * them when it takes arguments) and the closing @ of a matcher; only the name changes when the parentheses, or
         * the @ of @ignore@, follow already.
         */
        private Edit citrusEdit(CompletionItem item) {
            String text = item.insertText();
            int caret = text.indexOf(XmlCompletions.CARET);
            if (caret >= 0) {
                text = text.substring(0, caret) + text.substring(caret + 1);
            }
            if (end < line.length() && (line.charAt(end) == '(' || line.charAt(end) == '@')) {
                text = item.key();
                caret = -1;
            }
            return new Edit(start, end, text, caret >= 0 ? caret : text.length(), false);
        }
    }

    private static final class Builder {
        private List<CompletionItem> items;
        private Kind kind;
        private String prefix;
        private String current;
        private String title;
        private boolean valueMode;
        private boolean listItem;
        private String line;
        private int col;
        private int start;
        private int end;
        private String suffix;
        private SimpleCompletionContext simple;
        private XmlCompletionContext xml;
        private int yamlIndent;
        private String nextLine;

        private Builder(Kind kind, List<CompletionItem> items, String line, int col) {
            this.kind = kind;
            this.items = items;
            this.line = line;
            this.col = col;
        }

        private Completions build() {
            return new Completions(this);
        }
    }

    private SourceCompletions() {
    }

    /**
     * The completions at a position of a file, with the providers of a {@link SourceAssist}.
     *
     * @param  directory the directory of the file, for the project's own Kamelets; may be null
     * @return           the completions, or null when nothing is completed there
     */
    public static Completions at(
            SourceAssist assist, String fileName, List<String> lines, int row, int col, Path directory) {
        if (assist == null) {
            return null;
        }
        return at(Language.of(fileName), lines, row, col, Providers.of(assist, fileName, directory));
    }

    /**
     * The completions at a position.
     *
     * @param  language  the language of the file
     * @param  lines     the lines of the file
     * @param  row       the line of the cursor, from 0
     * @param  col       the column of the cursor, from 0
     * @param  providers where the names come from
     * @return           the completions, which may have no items; null when the cursor is in nothing that completes
     */
    public static Completions at(Language language, List<String> lines, int row, int col, Providers providers) {
        if (language == null || lines == null || row < 0 || row >= lines.size() || providers == null) {
            return null;
        }
        String line = lines.get(row);
        int at = Math.max(0, Math.min(col, line.length()));
        // a simple expression, in a file with simple expressions: nothing else is completed in one
        if (providers.simple() != null) {
            SimpleCompletionContext c = SimpleCompletionContext.at(lines, row, at);
            if (c != null) {
                return simple(c, lines, row, at, providers.simple());
            }
        }
        if (language == Language.PROPERTIES) {
            return providers.keys() != null ? property(line, at, providers.keys(), providers.values()) : null;
        }
        if (language == Language.YAML) {
            return yaml(lines, row, at, providers);
        }
        if (language == Language.CITRUS) {
            return citrus(lines, row, at, providers);
        }
        EndpointUriContext uri = language == Language.XML
                ? EndpointUriContext.inXml(line, at) : EndpointUriContext.inJava(line, at);
        if (uri != null && uri.isEndpoint() && providers.keys() != null) {
            return uri(uri, line, at, providers.keys(), providers.values());
        }
        if (language == Language.XML && providers.xml() != null) {
            XmlCompletionContext c = XmlCompletionContext.at(lines, row, at);
            if (c == null) {
                return null;
            }
            Builder b = new Builder(Kind.XML, providers.xml().apply(c, lines), line, at);
            b.prefix = c.prefix();
            b.xml = c;
            b.title = switch (c.kind()) {
                case ELEMENT -> c.parent() != null ? "Inside " + c.parent() : "Elements";
                case ATTRIBUTE -> c.element() + " attributes";
                case VALUE -> c.attribute();
            };
            return b.build();
        }
        if (language == Language.JAVA && providers.java() != null) {
            JavaChainContext c = JavaChainContext.at(lines, row, at);
            if (c == null) {
                return null;
            }
            Builder b = new Builder(Kind.JAVA, providers.java().apply(c), line, at);
            b.prefix = c.prefix();
            b.title = "Java DSL";
            return b.build();
        }
        return null;
    }

    /** The completions of the simple expression the cursor is in. */
    public static Completions simple(
            SimpleCompletionContext c, List<String> lines, int row, int col,
            BiFunction<SimpleCompletionContext, List<String>, List<CompletionItem>> provider) {
        Builder b = new Builder(Kind.SIMPLE, provider.apply(c, lines), lines.get(row), col);
        b.prefix = c.prefix();
        b.simple = c;
        b.title = switch (c.kind()) {
            case FUNCTION -> "Simple functions";
            case HEADER -> "Headers";
            case PROPERTY -> "Exchange properties";
            case VARIABLE -> "Variables";
            case OPERATOR -> "Operators";
            case DATE_COMMAND -> "Date commands";
            case DATE_PATTERN -> "Date patterns";
            case TIME_ZONE -> "Time zones";
            case BEAN -> "Beans";
            case PROPERTY_KEY -> "Properties";
        };
        return b.build();
    }

    /** The completions of the simple expression at a position, or null when the cursor is not in one. */
    public static Completions simple(
            List<String> lines, int row, int col,
            BiFunction<SimpleCompletionContext, List<String>, List<CompletionItem>> provider) {
        SimpleCompletionContext c = SimpleCompletionContext.at(lines, row, col);
        return c != null ? simple(c, lines, row, col, provider) : null;
    }

    /**
     * The completions of the YAML DSL: the path of a uri, the component of a uri, the options of an endpoint under its
     * parameters: and their values, else the keys and values of the tree.
     */
    private static Completions yaml(List<String> lines, int row, int col, Providers providers) {
        YamlContext yaml = YamlContext.of(lines, row, col);
        if (yaml.findScopeLineRow(row) < 0) {
            return null;
        }
        String lineText = lines.get(row);
        String trimmed = lineText.trim();
        if (trimmed.startsWith("- ")) {
            trimmed = trimmed.substring(2).trim();
        } else if (trimmed.equals("-")) {
            trimmed = "";
        }
        Function<String, List<CompletionItem>> keys = providers.keys();
        Function<String, List<CompletionItem>> values = providers.values();
        if (keys == null) {
            return null;
        }
        // the path of a uri whose scheme is typed: the Kamelet of kamelet:, the api and method of an API component
        YamlUriContext pathCtx = yaml.findUriPathContext(row, col);
        if (pathCtx != null) {
            Completions path = path(pathCtx.consumer() ? "consumer" : "producer", pathCtx.prefix(), lineText, col, keys);
            if (!path.items().isEmpty()) {
                return path;
            }
        }
        // the component of a uri
        YamlUriContext uriCtx = yaml.findUriContext(row);
        if (uriCtx != null) {
            Builder b = yamlBuilder(Kind.YAML_VALUE, keys.apply("yaml-uri:" + (uriCtx.consumer() ? "consumer" : "producer")),
                    lines, row, col, yaml);
            b.prefix = uriCtx.prefix();
            b.valueMode = true;
            b.title = "Components";
            return b.build();
        }
        // an option of a uri written with its query, and its value
        EndpointUriContext inline = inYaml(lines, row, col);
        if (inline != null && inline.isEndpoint() && inline.before().indexOf('?') >= 0) {
            return uri(inline, lineText, col, keys, values);
        }
        int colonIdx = trimmed.indexOf(':');
        YamlEndpointContext ctx = yaml.findEnclosingComponent(row);
        if (ctx != null) {
            if (colonIdx > 0) {
                // the value of an option of the endpoint
                Builder b = yamlBuilder(Kind.YAML_VALUE,
                        values != null
                                ? values.apply("yaml:" + ctx.component() + ":" + trimmed.substring(0, colonIdx).trim())
                                : List.of(),
                        lines, row, col, yaml);
                b.prefix = "";
                b.current = valueText(trimmed, colonIdx);
                b.valueMode = true;
                return b.build();
            }
            // the options of the endpoint that are not set yet
            Set<String> existing = yaml.collectExistingParameters(row);
            String context = "yaml:" + ctx.component() + ":" + (ctx.consumer() ? "consumer" : "producer");
            if (!existing.isEmpty()) {
                context += ":" + String.join(",", existing);
            }
            if (ctx.uri() != null) {
                context += "|" + ctx.uri();
            }
            Builder b = yamlBuilder(Kind.YAML_KEY, keys.apply(context), lines, row, col, yaml);
            b.prefix = trimmed;
            b.title = optionsTitle(ctx.component(), ctx.uri());
            return b.build();
        }
        // the tree, by the full YAML path, so named map entries keep their schema context
        String parentKey = yaml.findParentYamlKey(row);
        String parentPath = yaml.findParentYamlPath(row);
        if (colonIdx > 0) {
            Builder b = yamlBuilder(Kind.YAML_VALUE,
                    values != null
                            ? values.apply("yaml-tree-value:" + parentPath + ":" + trimmed.substring(0, colonIdx).trim())
                            : List.of(),
                    lines, row, col, yaml);
            b.prefix = "";
            b.current = valueText(trimmed, colonIdx);
            b.valueMode = true;
            return b.build();
        }
        Set<String> existing = yaml.collectExistingSiblingKeys(row);
        String context = "yaml-tree:" + parentPath;
        if (!existing.isEmpty()) {
            context += ":" + String.join(",", existing);
        }
        Builder b = yamlBuilder(Kind.YAML_KEY, keys.apply(context), lines, row, col, yaml);
        b.prefix = trimmed;
        b.title = parentKey;
        b.listItem = providers.listItemNode() != null && providers.listItemNode().test(parentKey);
        return b.build();
    }

    /**
     * The completions of a Citrus test: the function or validation matcher typed in a value, else the keys of the node
     * the cursor is in and the values of a key, by the paths of {@link CitrusYamlContext}.
     */
    private static Completions citrus(List<String> lines, int row, int col, Providers providers) {
        Function<String, List<CompletionItem>> keys = providers.keys();
        if (keys == null) {
            return null;
        }
        String line = lines.get(row);
        CitrusYamlContext.Token token = CitrusYamlContext.typing(line, col);
        if (token != null) {
            boolean function = token.kind() == CitrusYamlContext.TokenKind.FUNCTION;
            Builder b = new Builder(
                    function ? Kind.CITRUS_FUNCTION : Kind.CITRUS_MATCHER,
                    keys.apply(function ? CITRUS_FUNCTIONS : CITRUS_MATCHERS), line, col);
            b.prefix = token.name();
            b.valueMode = true;
            b.start = token.start();
            b.end = token.end();
            b.title = function ? "Citrus functions" : "Citrus validation matchers";
            return b.build();
        }
        CitrusYamlContext.Position p = CitrusYamlContext.at(lines, row, col);
        if (p == null) {
            return null;
        }
        YamlContext yaml = YamlContext.of(lines, row, col);
        if (p.key() != null) {
            Function<String, List<CompletionItem>> values = providers.values();
            Builder b = yamlBuilder(Kind.YAML_VALUE,
                    values != null ? values.apply(CITRUS_VALUE + p.pathText() + "|" + p.key()) : List.of(),
                    lines, row, col, yaml);
            b.prefix = "";
            String trimmed = line.trim();
            if (trimmed.startsWith("- ")) {
                trimmed = trimmed.substring(2).trim();
            }
            b.current = valueText(trimmed, CitrusYamlContext.keySeparator(trimmed));
            b.valueMode = true;
            b.title = p.key();
            return b.build();
        }
        String context = CITRUS_KEYS + p.pathText();
        if (!p.existing().isEmpty()) {
            context += "|" + String.join(",", p.existing());
        }
        Builder b = yamlBuilder(Kind.YAML_KEY, keys.apply(context), lines, row, col, yaml);
        b.prefix = p.typed();
        b.title = p.path().isEmpty() ? "Citrus test" : p.path().get(p.path().size() - 1);
        b.listItem = p.startsItem(providers.listItemNode() != null && providers.listItemNode().test(p.pathText()));
        return b.build();
    }

    private static Builder yamlBuilder(
            Kind kind, List<CompletionItem> items, List<String> lines, int row, int col, YamlContext yaml) {
        Builder b = new Builder(kind, items, lines.get(row), col);
        b.yamlIndent = yaml.deriveInsertionIndent(row);
        b.nextLine = row + 1 < lines.size() ? lines.get(row + 1) : null;
        return b;
    }

    /** The value of a key: value line, without its quotes. */
    private static String valueText(String trimmed, int colonIdx) {
        String valueText = trimmed.substring(colonIdx + 1).trim();
        if (valueText.startsWith("\"") || valueText.startsWith("'")) {
            valueText = valueText.substring(1);
        }
        if (valueText.endsWith("\"") || valueText.endsWith("'")) {
            valueText = valueText.substring(0, valueText.length() - 1);
        }
        return valueText;
    }

    /**
     * The title of the options of an endpoint: the component, or for a kamelet: endpoint the Kamelet it names, whose
     * properties the list starts with (CAMEL-25411).
     */
    public static String optionsTitle(String component, String uri) {
        if ("kamelet".equals(component) && uri != null && uri.startsWith("kamelet:")) {
            String name = uri.substring("kamelet:".length()).split("[?/]", 2)[0].trim();
            if (!name.isEmpty()) {
                return name + " options";
            }
        }
        return component + " options";
    }

    /**
     * The edit that puts a chosen YAML key or value in: the line is written again at its indent, as key: value, or as
     * the key with what its type starts (the - of a list, the indent of an object). A component gets the parameters:
     * block of its options when the next line has none.
     *
     * @param valueMode       whether a value is inserted, rather than a key
     * @param listItem        whether a key is inserted as a list item
     * @param currentLine     the line
     * @param cursorCol       the column of the cursor, the indent of a line of whitespace only
     * @param emptyLineIndent the indent of an empty line, from the lines above it
     * @param nextLine        the line after it, or null
     */
    public static Edit yamlEdit(
            CompletionItem item, boolean valueMode, boolean listItem, String currentLine, int cursorCol,
            int emptyLineIndent, String nextLine) {
        int indent;
        if (currentLine.isEmpty()) {
            // truly empty line (no auto-inserted whitespace yet): derived from the enclosing EIP
            indent = emptyLineIndent;
        } else if (currentLine.isBlank()) {
            // whitespace-only line: the cursor's column is the real, intended nesting depth (an editor can dedent it
            // within the existing whitespace without trimming the line, so the line's own length would be stale)
            indent = Math.min(cursorCol, currentLine.length());
        } else {
            indent = YamlContext.countLeadingSpaces(currentLine);
        }
        String indentStr = " ".repeat(indent);
        StringBuilder text = new StringBuilder(indentStr);
        if (valueMode) {
            String trimmed = currentLine.trim();
            if (trimmed.startsWith("- ")) {
                // the line stays an item of its list
                text.append("- ");
                trimmed = trimmed.substring(2).trim();
            }
            int colonIdx = trimmed.indexOf(':');
            String value = item.key();
            if (value.contains("{{")) {
                value = "\"" + value + "\"";
            }
            if (colonIdx > 0) {
                text.append(trimmed, 0, colonIdx).append(": ").append(value);
            } else {
                text.append(value);
            }
            // a component gets the parameters: block of its options, when it has none
            if ("component".equals(item.type())
                    && (nextLine == null || !nextLine.trim().startsWith("parameters:"))) {
                text.append('\n').append(indentStr).append("parameters:").append('\n').append(indentStr).append("  ");
            }
        } else {
            text.append(listItem ? "- " : "").append(item.key()).append(':');
            if ("array".equals(item.type())) {
                text.append('\n').append(" ".repeat(indent + (listItem ? 4 : 2))).append("- ");
            } else if ("object".equals(item.type())) {
                text.append('\n').append(indentStr).append(listItem ? "    " : "  ");
            } else {
                text.append(' ');
            }
        }
        return new Edit(0, currentLine.length(), text.toString(), text.length(), false);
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
     * @return        the completions
     */
    public static Completions uri(
            EndpointUriContext c, String line, int col, Function<String, List<CompletionItem>> keys,
            Function<String, List<CompletionItem>> values) {
        String before = c.before();
        String role = c.role();
        int colon = before.indexOf(':');
        if (colon < 0) {
            return range(keys.apply("yaml-uri:" + role), Kind.COMPONENT, before, line, col, ":", "Components");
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
            List<CompletionItem> items
                    = values != null ? values.apply("yaml:" + scheme + ":" + segment.substring(0, eq)) : List.of();
            return range(items, Kind.OPTION_VALUE, segment.substring(eq + 1), line, col, "", null);
        }
        List<String> given = new ArrayList<>();
        for (String pair : (sep > q ? before.substring(q + 1, sep) : "").split("&")) {
            if (!pair.isEmpty()) {
                given.add(pair.contains("=") ? pair.substring(0, pair.indexOf('=')) : pair);
            }
        }
        List<CompletionItem> items = keys.apply(
                "yaml:" + scheme + ":" + role + ":" + String.join(",", given) + "|" + before.substring(0, sep));
        return range(items, Kind.OPTION, segment, line, col, "=", null);
    }

    /**
     * The completions of the path segment at the cursor of an endpoint uri: the Kamelet of kamelet:, the api name and
     * method name of an API component (CAMEL-28275).
     *
     * @param  role   consumer or producer
     * @param  before the uri up to the cursor
     * @param  line   the line
     * @param  col    the column of the cursor, from 0
     * @param  keys   the names for a context
     * @return        the completions
     */
    public static Completions path(
            String role, String before, String line, int col, Function<String, List<CompletionItem>> keys) {
        List<CompletionItem> items = keys.apply("yaml-path:" + role + "|" + before);
        String title = before.startsWith("kamelet:") ? "Kamelets" : before.substring(0, Math.max(0, before.indexOf(':')));
        return range(items, Kind.PATH, EndpointPathCompletions.prefix(before), line, col, "", title);
    }

    /**
     * The completions of a line of application.properties: the key, or its value after =.
     *
     * @param  line   the line
     * @param  col    the column of the cursor, from 0
     * @param  keys   the keys of a group, given what is typed up to its last dot
     * @param  values the values of a key; may be null
     * @return        the completions, or null in a comment, or after the = when there is no value provider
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
            Builder b = new Builder(Kind.PROPERTY_VALUE, values.apply(line.substring(0, eq).trim()), line, col);
            b.prefix = prefix;
            b.valueMode = true;
            b.start = col - prefix.length();
            b.end = line.length();
            return b.build();
        }
        String prefix = line.substring(0, col).stripLeading();
        if (prefix.startsWith("#") || prefix.startsWith("!")) {
            return null;
        }
        // all the keys of the group (up to the last dot), so the list is there while typing
        int lastDot = prefix.lastIndexOf('.');
        int end = eq >= 0 ? eq : line.length();
        while (end > col && Character.isWhitespace(line.charAt(end - 1))) {
            end--;
        }
        Builder b = new Builder(
                Kind.PROPERTY_KEY,
                keys.apply(lastDot >= 0 ? prefix.substring(0, lastDot + 1) : prefix), line, col);
        b.prefix = prefix;
        b.current = (eq >= 0 ? line.substring(0, eq) : line).trim();
        b.start = col - prefix.length();
        b.end = end;
        b.suffix = "=";
        return b.build();
    }

    private static Completions range(
            List<CompletionItem> items, Kind kind, String prefix, String line, int col, String suffix, String title) {
        int end = col;
        while (end < line.length() && isWordChar(line.charAt(end), kind)) {
            end++;
        }
        Builder b = new Builder(kind, items, line, col);
        b.prefix = prefix;
        b.valueMode = true;
        b.start = col - prefix.length();
        b.end = end;
        b.suffix = suffix;
        b.title = title;
        return b.build();
    }

    /** A character of the name or value being completed, which the completion replaces with it. */
    private static boolean isWordChar(char c, Kind kind) {
        if (kind == Kind.OPTION_VALUE) {
            return c != '&' && c != '"' && c != '\'' && c != '\\';
        }
        return Character.isLetterOrDigit(c) || c == '-' || c == '_' || c == '.';
    }

    /** A character of the function, name or operator being completed. */
    private static boolean isSimpleWordChar(char c, SimpleCompletionContext.Kind kind) {
        return switch (kind) {
            case OPERATOR -> !Character.isWhitespace(c) && c != '$' && c != '\'' && c != '"';
            case FUNCTION, HEADER, PROPERTY, VARIABLE ->
                Character.isLetterOrDigit(c) || c == '-' || c == '_' || c == '.' || c == ':';
            // the argument only: the .method after a bean, the :pattern after a date command stay
            case PROPERTY_KEY -> Character.isLetterOrDigit(c) || c == '-' || c == '_' || c == '.';
            case DATE_PATTERN -> c != '}' && c != ')' && c != '"' && c != '\'';
            default -> Character.isLetterOrDigit(c) || c == '-' || c == '_' || c == '/';
        };
    }
}
