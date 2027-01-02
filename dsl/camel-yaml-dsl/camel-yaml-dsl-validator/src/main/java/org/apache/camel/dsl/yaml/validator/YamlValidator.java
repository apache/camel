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
package org.apache.camel.dsl.yaml.validator;

import java.io.File;
import java.text.MessageFormat;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.function.Function;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import com.networknt.schema.Error;
import com.networknt.schema.Schema;
import com.networknt.schema.SchemaLocation;
import com.networknt.schema.SchemaRegistry;
import com.networknt.schema.SchemaRegistryConfig;
import com.networknt.schema.SpecificationVersion;
import com.networknt.schema.dialect.Dialect;
import com.networknt.schema.dialect.Dialects;
import com.networknt.schema.keyword.NonValidationKeyword;
import com.networknt.schema.path.NodePath;
import com.networknt.schema.path.PathType;
import org.apache.camel.catalog.CamelCatalog;
import org.apache.camel.catalog.DefaultCamelCatalog;
import org.apache.camel.dsl.yaml.common.DataFormatKeyHints;
import org.apache.camel.tooling.model.BaseOptionModel;
import org.apache.camel.tooling.model.ComponentModel;
import org.apache.camel.tooling.model.EipModel;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.snakeyaml.engine.v2.nodes.MappingNode;
import org.snakeyaml.engine.v2.nodes.Node;
import org.snakeyaml.engine.v2.nodes.NodeTuple;
import org.snakeyaml.engine.v2.nodes.ScalarNode;
import org.snakeyaml.engine.v2.nodes.SequenceNode;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.node.ObjectNode;

/**
 * YAML DSL validator that tooling can use to validate Camel source files if they can be parsed and are valid according
 * to the Camel YAML DSL spec.
 */
public class YamlValidator {

    private static final Logger LOG = LoggerFactory.getLogger(YamlValidator.class);

    private static final String LOCATION = "/schema/camelYamlDsl.json";
    private static final String LOCATION_CANONICAL = "/schema/camelYamlDsl-canonical.json";

    /**
     * A handful of "pick exactly one" EIP option groups (see {@link EipModel.EipOptionModel#getOneOfs()}) flatten their
     * alternatives directly onto a specific host node instead of appearing under a wrapper key named after the option
     * itself (that's how "expression" works). The canonical schema cannot express this "exactly one of" cardinality (it
     * has no oneOf/anyOf constructs), so {@link #checkOneOfCardinality} re-checks it here, driven by the same catalog
     * metadata the classic schema is generated from.
     */
    private static final Map<String, Set<String>> FLATTENED_HOSTS = Map.of(
            "dataFormatType", Set.of("marshal", "unmarshal"),
            "errorHandlerType", Set.of("errorHandler"),
            "tokenizerImplementation", Set.of("tokenizer"),
            "splitter", Set.of("chunker"),
            "resequencerConfig", Set.of("resequence"),
            "loadBalancerType", Set.of("loadBalance"));

    private final ObjectMapper mapper = YamlTrees.newMapper();
    private final boolean canonical;
    private final String schemaJson;
    private CamelCatalog catalog;
    /** The catalog of another Camel version than the one of the validator (CAMEL-24711), if given. */
    private final boolean otherCatalog;
    private CatalogBodyTypes bodyTypes;
    private Schema schema;
    /**
     * The schema for a Kamelet: the envelope, with its {@code spec.template} being one entry of the route schema. A
     * {@code .kamelet.yaml} is a YAML object and not the list of entries a route file is, so the route schema rejects
     * every one of them as "object found, array expected" -- and because the tools validate before they write, the file
     * cannot be written at all (CAMEL-25194).
     */
    private Schema kameletSchema;
    private Map<String, OneOfGroup> oneOfGroups;

    private record OneOfGroup(Set<String> alternatives, boolean required) {
    }

    public YamlValidator() {
        this(false);
    }

    public YamlValidator(boolean canonical) {
        this(canonical, null, null);
    }

    /**
     * A validator for a schema document other than the one on the classpath: the schema of another Camel version, read
     * from the {@code camel-yaml-dsl} jar of that version.
     *
     * @param canonical  whether the document is the canonical schema
     * @param schemaJson the schema document as JSON; null for the schema on the classpath
     * @param catalog    the catalog of the same Camel version, for the checks the schema cannot express; null for the
     *                   catalog on the classpath
     */
    public YamlValidator(boolean canonical, String schemaJson, CamelCatalog catalog) {
        this.canonical = canonical;
        this.schemaJson = schemaJson;
        this.catalog = catalog;
        this.otherCatalog = catalog != null;
    }

    public boolean isCanonical() {
        return canonical;
    }

    public List<Error> validate(File file) throws Exception {
        // the same checks as for content, so the CLI and the tools report the same
        String content;
        try {
            content = java.nio.file.Files.readString(file.toPath());
        } catch (java.io.IOException e) {
            // a missing or unreadable file is one error, not an exception (the CLI prints the report)
            return List.of(parseError(e));
        }
        return validate(content);
    }

    public List<Error> validate(String content) throws Exception {
        return validate(content, Set.of());
    }

    /**
     * The validation errors as reports print them, each with the line of the YAML content it points at in front when
     * that is known: "Line 12: /0/route/from/steps/0/log: property 'logLevel' is not defined in the schema...". The
     * content is parsed once for all of them.
     */
    public static List<String> describeAll(String content, List<Error> errors) {
        Node root = content != null && !errors.isEmpty() ? YamlPointerLines.root(content) : null;
        List<String> answer = new ArrayList<>(errors.size());
        for (Error error : errors) {
            int line = lineOf(root, error);
            answer.add(line > 0 ? "Line " + line + ": " + error : String.valueOf(error));
        }
        return answer;
    }

    /**
     * The 1-based line of the YAML content a validation error points at (the line of the key of a property that is not
     * allowed), or 0 when it has no location or the content does not parse. For several errors of one content,
     * {@link #describeAll(String, List)} parses it once.
     */
    public static int lineOf(String content, Error error) {
        return lineOf(YamlPointerLines.root(content), error);
    }

    private static int lineOf(Node root, Error error) {
        if (root == null || error == null || error.getInstanceLocation() == null) {
            return 0;
        }
        return YamlPointerLines.line(root, error.getInstanceLocation().toString(), error.getMessage());
    }

    /**
     * @param bodylessEndpoints endpoints the caller knows deliver no body, such as the {@code direct:} endpoint of a
     *                          GET operation of an OpenAPI specification the file binds to (CAMEL-24844)
     */
    public List<Error> validate(String content, Set<String> bodylessEndpoints) throws Exception {
        return validate(content, new ProjectFacts(bodylessEndpoints, Map.of(), null));
    }

    /**
     * @param facts what the caller read from the files beside the route: the endpoints of the OpenAPI operations that
     *              carry no body, the verbs of the operations the routes use, and the REST binding mode of the project
     *              (CAMEL-25762)
     */
    public List<Error> validate(String content, ProjectFacts facts) throws Exception {
        return validate(content, facts, false);
    }

    /**
     * The checks of the routes of a file whose YAML passes the schema: Simple syntax in a script, a dynamic uri, and
     * the message body through the steps (CAMEL-24844). Empty when the YAML does not pass the schema, as for a file
     * being typed: an editor says the errors of the schema when the file is saved, and these as soon as they are there
     * (CAMEL-26295).
     */
    public List<Error> validateRoutes(String content) throws Exception {
        return validate(content, ProjectFacts.NONE, true);
    }

    /**
     * Where the message body of each route of a YAML file comes from: the analysis the body check of
     * {@link #validate(String, ProjectFacts)} makes, so {@code camel overview} and {@code camel validate} give the same
     * answer (CAMEL-25200). The routes of the file only, in their order. Empty when the YAML does not pass the schema,
     * as the routes are then not checked either.
     *
     * @param facts what the caller read from the files beside the route; the body analysis uses the endpoints of the
     *              OpenAPI operations that carry no body
     */
    public List<BodyOrigin> bodyOrigins(String content, ProjectFacts facts) throws Exception {
        if (schema == null) {
            init();
        }
        if (content == null || content.isBlank() || extraDocument(content) != null || jbangDirective(content) != null) {
            return List.of();
        }
        List<BodyOrigin> answer = new ArrayList<>();
        try {
            validate(mapper.readTree(content), facts != null ? facts : ProjectFacts.NONE, true, content, answer);
        } catch (Exception e) {
            // YAML the routes cannot be read from: nothing to say of them
            return List.of();
        }
        return answer;
    }

    private List<Error> validate(String content, ProjectFacts facts, boolean routesOnly) throws Exception {
        if (schema == null) {
            init();
        }
        if (routesOnly && (content == null || content.isBlank())) {
            return List.of();
        }
        Error extra = extraDocument(content);
        if (extra != null) {
            return routesOnly ? List.of() : List.of(extra);
        }
        Error deps = jbangDirective(content);
        if (deps != null) {
            return routesOnly ? List.of() : List.of(deps);
        }
        if (content == null || content.isBlank() || content.lines().allMatch(l -> l.isBlank() || l.trim().startsWith("#"))) {
            return List.of(Error.builder().messageKey("empty").format(new MessageFormat("{0}"))
                    .arguments("the file has no YAML: a Camel YAML file is a list of entries, each starting with \"- \":"
                               + " - route:, - from:, - beans:, - rest:, - onException:")
                    .build());
        }
        try {
            var target = mapper.readTree(content);
            List<Error> errors
                    = validate(target, facts != null ? facts : ProjectFacts.NONE, routesOnly, content, null);
            if (routesOnly) {
                return errors;
            }
            // CAMEL-25560: the tree keeps the last of two equal keys, so a key given twice is only seen in the YAML nodes
            List<String> duplicates = DuplicateKeys.find(YamlPointerLines.root(content));
            if (duplicates.isEmpty()) {
                return errors;
            }
            List<Error> answer = new ArrayList<>();
            duplicates.forEach(d -> answer.add(hint(d)));
            answer.addAll(errors);
            return answer;
        } catch (Exception e) {
            return routesOnly ? List.of() : List.of(parseError(e, content, this));
        }
    }

    /**
     * What the schema says of a content that parses: its tree, its problems, each as its location and message, with the
     * keys given twice, and the locations under which it checks nothing (a node of another type, a key it does not
     * know). What the places a key can go are judged by.
     */
    record Shape(JsonNode tree, Set<String> problems, List<String> unchecked) {
    }

    /** What the schema says of a content, or null when it does not parse. */
    private Shape shapeOf(String content) {
        try {
            JsonNode tree = mapper.readTree(content);
            if (tree == null) {
                return null;
            }
            Set<String> problems = new HashSet<>();
            List<String> unchecked = new ArrayList<>();
            Schema against = isKamelet(tree) ? kameletSchema : schema;
            for (Error e : filterOneOfNoise(new ArrayList<>(against.validate(tree)))) {
                if (isRuntimeAcceptedScalar(e)) {
                    continue;
                }
                String at = String.valueOf(e.getInstanceLocation());
                problems.add(at + " " + e.getMessage());
                if ("additionalProperties".equals(e.getKeyword()) && e.getProperty() != null) {
                    unchecked.add(at + "/" + e.getProperty());
                } else if ("type".equals(e.getKeyword()) || "oneOf".equals(e.getKeyword())
                        || "anyOf".equals(e.getKeyword())) {
                    unchecked.add(at);
                }
            }
            // the tree keeps the last of two equal keys: the YAML nodes have both (without the lines, which a move
            // changes)
            DuplicateKeys.find(YamlPointerLines.root(content))
                    .forEach(d -> problems.add("twice: " + d.replaceAll("\\d+", "")));
            return new Shape(tree, problems, unchecked);
        } catch (Exception e) {
            return null;
        }
    }

    private static final Pattern LINE_COLUMN = Pattern.compile("line:? (\\d+), column:? (\\d+)");

    /** The two characters \n before a key or a list item, as a line break escaped twice writes them. */
    private static final Pattern ESCAPED_LINE_BREAK = Pattern.compile("\\\\n(?=\\s*(?:-\\s|[A-Za-z_][\\w.-]*:))");

    /** The key or the list item after the two characters \n: the - of the item, and the key up to its colon. */
    private static final Pattern AFTER_ESCAPED_LINE_BREAK = Pattern.compile("( *)(-\\s+)?[A-Za-z_][\\w.-]*:");

    /**
     * A YAML parse error whose line is a line of text at column 1 after the routes (an explanation appended to the
     * file, or a markdown fence) says so; the parser's "while scanning a simple key" does not.
     */
    static Error parseError(Exception e, String content) {
        return parseError(e, content, null);
    }

    /**
     * As {@link #parseError(Exception, String)}, with the validator whose schema the messages read: the places a key
     * written in the column of the dashes of a list can go, and the entries of a file. Null to say them by the columns
     * only.
     */
    static Error parseError(Exception e, String content, YamlValidator validator) {
        Error plain = parseError(e);
        String msg = e.getMessage();
        if (msg == null || content == null) {
            return plain;
        }
        String[] lines = content.split("\n", -1);
        // a tab in the indentation points at column 1, which the scan below would read as a line of prose
        Error tab = tabIndentation(msg);
        if (tab != null) {
            return tab;
        }
        // period: {{welcome.period}}: braces open a YAML map, and a map as a key fails with "Expected a field name"
        // and no line; the property placeholder must be quoted
        Error placeholder = unquotedPlaceholder(lines);
        if (placeholder != null) {
            return placeholder;
        }
        // the message names several positions (the collection being parsed, then the token that broke it); the
        // problem is at the last one
        int line = -1;
        String text = null;
        Matcher m = LINE_COLUMN.matcher(msg);
        while (m.find()) {
            int l = Integer.parseInt(m.group(1));
            if (!"1".equals(m.group(2)) || l < 2 || l > lines.length) {
                continue;
            }
            String t = lines[l - 1].trim();
            if (t.isEmpty() || t.startsWith("-") || t.startsWith("#") || t.startsWith("%")) {
                continue;
            }
            line = l;
            text = t;
        }
        if (text == null) {
            // a value that continues after its closing quote: message: ">>> " + exchange.getIn().getBody()
            Matcher any = LINE_COLUMN.matcher(msg);
            int last = -1;
            while (any.find()) {
                last = Integer.parseInt(any.group(1));
            }
            if (last >= 1 && last <= lines.length) {
                String t = lines[last - 1];
                Matcher q = Pattern.compile(":\\s*(\"(?:[^\"\\\\]|\\\\.)*\"|'[^']*')\\s*\\S").matcher(t);
                if (q.find()) {
                    String key = t.trim().contains(":") ? t.trim().substring(0, t.trim().indexOf(':')) : "the value";
                    int valueEnd = t.indexOf(q.group(1)) + q.group(1).length();
                    String tail = t.substring(valueEnd).strip();
                    // the two characters \n of a line break escaped twice, before the next key: read as a
                    // concatenation, a local model sent the same lines 15 times (r28 of the local-model benchmark,
                    // contracts-rest-code-first step 1)
                    List<String> parts = new ArrayList<>(List.of(ESCAPED_LINE_BREAK.split(t.substring(valueEnd), -1)));
                    parts.set(0, t.substring(0, valueEnd) + parts.get(0));
                    boolean escaped = tail.startsWith("\\n") && parts.size() > 1;
                    String message = escaped && ESCAPED_LINE_BREAK.matcher(t.substring(0, valueEnd)).find()
                            // a whole block on one line, its quotes escaped too
                            ? "line " + last + " has the two characters \\n where line breaks belong (and \\\" where"
                              + " quotes belong): YAML reads them as text, so the line is one value. Write each part on"
                              + " a line of its own, with real line breaks and quotes"
                            : escaped
                                    ? escapedLineBreak(last, key, parts)
                            // the value was corrected twice: it ends with two quotes, not with a concatenation
                            // (CAMEL-24906)
                            : "\"".equals(tail)
                                    ? "line " + last + ": the value of " + key + " ends with two double quotes; remove the"
                                      + " extra one and write the line as " + t.strip().substring(0, t.strip().length() - 1)
                            // a line copied with the colon of the next key: expression: "$[?(@.id == 'a')]": (r24)
                            : ":".equals(tail)
                                    ? "line " + last + ": the value of " + key + " ends with a : after its closing quote;"
                                      + " remove it and write the line as "
                                      + t.strip().substring(0, t.strip().length() - 1).stripTrailing()
                            : "line " + last + ": the value of " + key + " continues after its closing quote"
                              + " (\"...\" + ...): a YAML value is one string, there is no concatenation; a"
                              + " log message is a simple expression, write it as one quoted text such as"
                              + " \">>> ${body}\"";
                    return Error.builder()
                            .messageKey("parser")
                            .format(new MessageFormat("{0}"))
                            .arguments(message)
                            .build();
                }
            }
            // a double-quoted value that never closes: the parser swallows the next lines and gives up further down
            // (CAMEL-24888); the line that opened the quote is within the few lines above the reported one
            for (int l = last; l >= 1 && l > last - 8; l--) {
                Error unclosed = unclosedQuote(new Mark(l, 1), lines);
                if (unclosed != null) {
                    return unclosed;
                }
            }
            Error marked = indentationError(msg, lines, validator);
            return marked != null ? marked : plain;
        }
        // errorHandler: at column 1 in a file of - items is YAML, not prose: the list item marker is missing
        Matcher key = TOP_KEY.matcher(text);
        if (key.matches() && firstEntryIsListItem(lines)) {
            String name = key.group(1);
            return Error.builder()
                    .messageKey("parser")
                    .format(new MessageFormat("{0}"))
                    .arguments("line " + line + ": " + name + ": is a top-level key in a file whose entries are list"
                               + " items (- route:, ...): write it as a list item, - " + name + ":, and indent the lines"
                               + " under it two spaces more, as the - route: entries are (CAMEL-25372)")
                    .build();
        }
        String cleaned = msg.replace("\n", " ").replaceAll("\\s+", " ").trim();
        int cut = cleaned.indexOf("in reader,");
        String head = cut > 0 ? cleaned.substring(0, cut).trim() : cleaned;
        return Error.builder()
                .messageKey("parser")
                .format(new MessageFormat("{0}"))
                .arguments("line " + line + " is not YAML (\"" + (text.length() > 40 ? text.substring(0, 40) + "..." : text)
                           + "\"): a route file holds only the YAML, put explanations in a # comment or leave them out"
                           + " (" + head + ")")
                .build();
    }

    /**
     * The value of a key followed by the two characters \n of a line break escaped twice, before the next key: said
     * with the lines to write, the parts of the line between the \n (the AI write tool repairs the line with them).
     */
    private static String escapedLineBreak(int line, String key, List<String> parts) {
        return "line " + line + ": the value of " + key + " is followed by \\n, the two characters \\ and n: YAML reads"
               + " them as text, not as a line break, so what comes after them is not a key. Write line " + line
               + " as these " + parts.size() + " lines:\n"
               + String.join("\n", parts.stream().map(String::stripTrailing).toList());
    }

    /**
     * The parts of a line whose plain value is followed by the two characters \n and the next key, which the parser
     * reads as a colon in the value; null when the value holds that colon in its text: the key after the \n is not the
     * one the parser stopped at, or it is not in a column that the lines above have for a key (or a list item).
     */
    private static List<String> escapedLineBreakParts(Mark problem, String[] lines) {
        String text = lines[problem.line() - 1];
        int valueStart = text.indexOf(':') + 1;
        Matcher escaped = ESCAPED_LINE_BREAK.matcher(text);
        if (!escaped.find(valueStart) || text.substring(valueStart, escaped.start()).isBlank()) {
            return null;
        }
        Matcher next = AFTER_ESCAPED_LINE_BREAK.matcher(text).region(escaped.end(), text.length());
        if (!next.lookingAt() || next.end() != problem.column()
                || !openColumn(lines, problem.line() - 1, next.group(1).length(), next.group(2) != null)) {
            return null;
        }
        List<String> parts = new ArrayList<>(List.of(ESCAPED_LINE_BREAK.split(text.substring(escaped.start()), -1)));
        parts.set(0, text.substring(0, escaped.start()) + parts.get(0));
        return parts;
    }

    /**
     * Whether a line after the line at index can start a key (or a list item) in the column: the column of the key of
     * that line or of a mapping that holds it (of the - of that line or of a list item that holds it).
     */
    private static boolean openColumn(String[] lines, int index, int column, boolean item) {
        int limit = Integer.MAX_VALUE;
        for (int i = index; i >= 0 && limit > 0; i--) {
            String stripped = lines[i].stripLeading();
            int indent = lines[i].length() - stripped.length();
            if (stripped.isEmpty() || stripped.startsWith("#") || indent >= limit) {
                continue;
            }
            boolean dash = stripped.startsWith("- ");
            int key = dash ? indent + stripped.length() - stripped.substring(1).stripLeading().length() : indent;
            if (item ? dash && indent == column : key == column) {
                return true;
            }
            limit = indent;
        }
        return false;
    }

    /** A value (of a key or a list item) that starts with a property placeholder without quotes. */
    private static final Pattern UNQUOTED_PLACEHOLDER = Pattern.compile("^(\\s*(?:-\\s+)?(?:[\\w.-]+:\\s+)?)(\\{\\{.*)$");

    /** The first line whose value is an unquoted {{placeholder}}, said with the line to write; null when none. */
    static Error unquotedPlaceholder(String[] lines) {
        for (int i = 0; i < lines.length; i++) {
            String line = lines[i];
            if (line.strip().startsWith("#")) {
                continue;
            }
            Matcher m = UNQUOTED_PLACEHOLDER.matcher(line);
            // a line of a block scalar (a script) that starts with {{ has no key or - in front: not this
            if (m.matches() && !m.group(1).isBlank()) {
                String value = m.group(2).strip();
                String quoted = value.contains("\"") ? "'" + value + "'" : "\"" + value + "\"";
                return hint("line " + (i + 1) + ": " + value + " without quotes is read as a YAML map (braces open a"
                            + " map in YAML), not as a property placeholder: quote the value, write the line as "
                            + (m.group(1) + quoted).strip());
            }
        }
        return null;
    }

    /** A mapping key alone at column 1: errorHandler:, beans:, restConfiguration:. */
    private static final Pattern TOP_KEY = Pattern.compile("^([A-Za-z][\\w-]*):\\s*$");

    /** Whether the first entry of the file (past comments and blank lines) is a list item. */
    private static boolean firstEntryIsListItem(String[] lines) {
        for (String l : lines) {
            String t = l.strip();
            if (t.isEmpty() || t.startsWith("#") || t.equals("---")) {
                continue;
            }
            return l.startsWith("- ");
        }
        return false;
    }

    private static final Pattern SNAKE_MARK = Pattern.compile("in reader, line (\\d+), column (\\d+):");
    private static final Pattern ESCAPE_CHAR = Pattern.compile("found unknown escape character (.)\\(");
    private static final Pattern KEY_LINE = Pattern.compile("^\\s*[^-\\s#][^:]*:(\\s|$)");

    /** A position the parser reported: the line and the column it points at, both 1-based. */
    private record Mark(int line, int column) {
    }

    /**
     * CAMEL-24837: the snakeyaml messages that only say where the parser gave up, said in YAML words. Returns null for
     * the messages this does not know, so the raw one is still reported.
     */
    static Error indentationError(String msg, String[] lines) {
        return indentationError(msg, lines, null);
    }

    /**
     * As {@link #indentationError(String, String[])}, with the validator whose schema the messages read, or null.
     */
    static Error indentationError(String msg, String[] lines, YamlValidator validator) {
        List<Mark> marks = marks(msg, lines);
        if (marks.isEmpty()) {
            return null;
        }
        Mark problem = marks.get(marks.size() - 1);
        // the stray item is named '-', or '<block sequence start>' when the list it broke uses bare dashes
        if (msg.contains("expected <block end>, but found '-'")
                || msg.contains("expected <block end>, but found '<block sequence start>'")) {
            return listItemColumn(problem, lines, validator != null ? validator.entriesOnly() : Set.of());
        }
        if (msg.contains("expected <block end>, but found '<block mapping start>'")) {
            Error bare = bareLineAbove(problem.line(), lines);
            if (bare != null) {
                return bare;
            }
            return marks.size() > 1 ? mappingKeyColumn(marks.get(0), problem, lines) : null;
        }
        // a key in the column of the dashes of a list: '?' is the parser's name for a key
        if (msg.contains("expected <block end>, but found '?'")) {
            return marks.size() > 1 ? keyInListColumn(marks.get(0), problem, lines, validator) : null;
        }
        if (msg.contains("mapping values are not allowed here")) {
            return mappingValue(problem, lines);
        }
        if (msg.contains("found unknown escape character")) {
            return unknownEscape(msg, problem, lines);
        }
        if (msg.contains("expected <block end>, but found '<scalar>'") && !marks.isEmpty()) {
            return unclosedQuote(marks.get(0), lines);
        }
        // a bare line after other keys, which the parser reads as a key with no colon: an exception class of a doCatch
        if (msg.contains("could not find expected ':'")) {
            return bareLineAbove(problem.line(), lines, true);
        }
        return null;
    }

    /**
     * CAMEL-24888: {@code expression: "$[?(@.sku == '${header.sku}')]} with no closing quote: the parser swallows the
     * following lines into the value and gives up at the next key. Says which line opened the quote.
     */
    static Error unclosedQuote(Mark start, String[] lines) {
        if (start.line() < 1 || start.line() > lines.length) {
            return null;
        }
        String line = lines[start.line() - 1];
        int colon = line.indexOf(':');
        String value = colon >= 0 ? line.substring(colon + 1).trim() : line.trim();
        long quotes = value.chars().filter(c -> c == '"').count() - value.split("\\\\\"", -1).length + 1;
        if (value.startsWith("\"") && quotes % 2 == 1) {
            // the line to write, not a description of the edit: a model copies the line (CAMEL-24906); it ends the
            // message, so the write tool can apply it when the same lines come a third time (CAMEL-26758)
            String indent = line.substring(0, line.length() - line.stripLeading().length());
            String key = colon >= 0 ? line.stripLeading().substring(0, line.stripLeading().indexOf(':') + 1) : "";
            return hint("line " + start.line() + ": the value opens a double quote and never closes it (a single quote"
                        + " inside a double-quoted value needs no escape); write the line as "
                        + (indent + key + " " + value + "\"").strip());
        }
        return null;
    }

    /** {@code Do not use (TAB) for indentation}: the line is indented with a tab. */
    static Error tabIndentation(String msg) {
        if (!msg.contains("(TAB) for indentation")) {
            return null;
        }
        Matcher m = SNAKE_MARK.matcher(msg);
        int line = -1;
        while (m.find()) {
            line = Integer.parseInt(m.group(1));
        }
        return line < 1
                ? null
                : hint("line " + line + ": the indentation uses a tab; YAML indents with spaces only, replace the"
                       + " tab with spaces");
    }

    /**
     * A list item in a column of its own: the parser only says that it expected the end of what it was reading. Name
     * the list the item belongs to, which is the shallowest list still open below the item's column, or the deepest one
     * above it when the item is the over-indented one; for an entry of the file (- route:), the list of the entries.
     *
     * @param entries the keys of the entries of a file that are nowhere else an item of a list (route, rest...)
     */
    private static Error listItemColumn(Mark problem, String[] lines, Set<String> entries) {
        Mark deeper = null;
        Mark shallower = null;
        Mark top = null;
        for (Mark open : openLists(problem, lines)) {
            if (open.column() == 1) {
                top = open;
            }
            if (open.column() > problem.column() && (deeper == null || open.column() < deeper.column())) {
                deeper = open;
            } else if (open.column() < problem.column() && (shallower == null || open.column() > shallower.column())) {
                shallower = open;
            }
        }
        Mark list = deeper != null ? deeper : shallower;
        // - route: in column 3 after the steps of a top-level onException was told to line up with those steps, and a
        // local model sent the same lines 12 times (r28 of the local-model benchmark, connect-sftp-transfer step 2)
        String key = keyName(lines[problem.line() - 1].strip().substring(1));
        boolean entry = top != null && problem.column() > 1 && entries.contains(key);
        if (entry) {
            list = top;
        }
        // the two lines as written: with the columns alone, a local model sent the same indentation again up to 18 times
        String belongs = list == null
                ? ""
                : ", but the list that starts at line " + list.line() + quotedLine(lines, list.line())
                  + " has its items in column " + list.column()
                  + (entry ? " (- " + key + ": is an entry of the file, as the items of that list are)" : "");
        return hint("line " + problem.line() + quotedLine(lines, problem.line()) + ": this list item starts in column "
                    + problem.column() + belongs + "; every item of a list must start in the same column");
    }

    /**
     * The line as written, quoted after its number, or nothing when the line is not in the text. A long line (a JSON
     * body, a long expression) is cut at 120 characters, as the indentation the hint is about is at its start.
     */
    private static String quotedLine(String[] lines, int line) {
        if (line < 1 || line > lines.length || lines[line - 1].isBlank()) {
            return "";
        }
        String text = lines[line - 1].stripTrailing();
        return " (\"" + (text.length() > 120 ? text.substring(0, 120) + "..." : text) + "\")";
    }

    /**
     * The lists still open above the problem, each as the line and column of its first item. A list at column c is open
     * while every line below it is indented to at least c.
     */
    private static List<Mark> openLists(Mark problem, String[] lines) {
        Map<Integer, Integer> firstItem = new LinkedHashMap<>();
        int deepest = Integer.MAX_VALUE;
        for (int i = problem.line() - 2; i >= 0; i--) {
            String stripped = lines[i].stripLeading();
            if (stripped.isEmpty() || stripped.startsWith("#")) {
                continue;
            }
            int indent = lines[i].length() - stripped.length();
            if (listItem(stripped) && indent <= deepest) {
                firstItem.put(indent + 1, i + 1);
            }
            deepest = Math.min(deepest, indent);
        }
        List<Mark> open = new ArrayList<>();
        firstItem.forEach((column, line) -> open.add(new Mark(line, column)));
        return open;
    }

    /** A list item: the indicator followed by its value, or alone on its line with the value below it. */
    private static boolean listItem(String stripped) {
        return stripped.startsWith("-")
                && (stripped.length() == 1 || Character.isWhitespace(stripped.charAt(1)));
    }

    /** A key in a column of its own, where the parser names the mapping it was reading. */
    private static Error mappingKeyColumn(Mark mapping, Mark problem, String[] lines) {
        return hint("line " + problem.line() + ": " + keyName(lines[problem.line() - 1]) + " starts in column "
                    + problem.column() + ", but the keys of the mapping that starts at line " + mapping.line()
                    + " are in column " + mapping.column() + "; every key of a mapping must start in the same column");
    }

    /**
     * A key in the column of the dashes of the list above it, such as steps: under - simple: of a when: list, or
     * onFallback: under the - to: of the steps: of a circuitBreaker: it is part of neither the list item nor the
     * mapping that holds the list. With the schema, the one place whose result it takes, with the lines to write; else
     * the two columns, one of which was meant.
     */
    private static Error keyInListColumn(Mark item, Mark problem, String[] lines, YamlValidator validator) {
        String itemLine = lines[item.line() - 1];
        int dash = item.column() - 1;
        if (dash < 0 || dash >= itemLine.length() || itemLine.charAt(dash) != '-') {
            return null;
        }
        String afterDash = itemLine.substring(dash + 1);
        int itemKeyColumn = dash + 2 + afterDash.length() - afterDash.stripLeading().length();
        String key = keyName(lines[problem.line() - 1]);
        String start = "line " + problem.line() + ": " + key + " starts in column " + problem.column()
                       + ", the column of the - of the list item at line " + item.line() + ", so it is part of neither"
                       + " that item nor the key that holds the list.";
        List<Place> places = new ArrayList<>();
        places.add(new Place(itemKeyColumn, 0, "a key of the item, as " + keyName(afterDash) + " is"));
        // the key whose value the list is: the nearest line above that is indented less than the dashes
        for (int i = item.line() - 2; i >= 0; i--) {
            String stripped = lines[i].stripLeading();
            if (stripped.isEmpty() || stripped.startsWith("#")) {
                continue;
            }
            int indent = lines[i].length() - stripped.length();
            if (indent < dash) {
                int column = indent + 1;
                if (stripped.startsWith("-")) {
                    String rest = stripped.substring(1);
                    stripped = rest.stripLeading();
                    column += 1 + rest.length() - stripped.length();
                }
                places.add(new Place(column, 0, "a key next to " + keyName(stripped) + " (line " + (i + 1) + ")"));
                break;
            }
        }
        List<Place> fit = validator != null ? fittingPlaces(item, problem, lines, places, validator::shapeOf) : null;
        if (fit == null) {
            // the places by their columns, when the schema cannot judge them
            fit = places;
        } else if (fit.size() == 1) {
            // a model sent the same lines 16 times when told two columns, both wrong Camel (r28 of the local-model
            // benchmark, fail-well-error-handling step 2: the steps belonged to a when item further up)
            Place p = fit.get(0);
            String written = linesAt(lines, problem.line() - 1, p);
            return hint(start + " It is " + p.what() + ": "
                        + (p.after() == 0
                                ? "write it in column " + p.column()
                                : "it goes in column " + p.column() + ", after line " + p.after())
                        + "." + (written != null ? written : ""));
        } else if (fit.isEmpty()) {
            // no column is right for the key: the problem is the key itself, such as then: for steps:, which the
            // schema says once the YAML parses
            fit = places;
        }
        StringBuilder sb = new StringBuilder(start);
        for (int i = 0; i < fit.size(); i++) {
            Place p = fit.get(i);
            sb.append(i == 0 ? " Write it in column " : ", or in column ").append(p.column())
                    .append(p.after() > 0 ? " after line " + p.after() : "").append(" to make it ").append(p.what());
        }
        return hint(sb.toString());
    }

    /**
     * A place for a key written in the column of the dashes of a list: the column, the line after which its lines go (0
     * where they are), and what the key is there.
     */
    private record Place(int column, int after, String what) {
    }

    /** The most lines a key in the column of the dashes of a list is written with, for a place found for it. */
    private static final int MAX_PLACED_LINES = 40;

    /** The most places tried for a key in the column of the dashes of a list. */
    private static final int MAX_PLACES = 40;

    /**
     * The places of a key written in the column of the dashes of a list whose result the schema takes as it takes the
     * content without the key, but for what is in the lines of the key: of the places by the columns, and after each
     * step and key of the item above it, in the column of its keys (steps: of a when item further up, written after the
     * otherwise: of a choice in that item). Two places that give the same YAML tree are one. A place under a node the
     * schema checks nothing of in the content without the key (otherwise: with a list, a key it does not know) is not
     * judged. Null when the content without the key does not parse, or no place can be judged.
     */
    private static List<Place> fittingPlaces(
            Mark item, Mark problem, String[] lines, List<Place> byColumn, Function<String, Shape> shape) {
        int keyIndex = problem.line() - 1;
        int end = blockEnd(lines, keyIndex);
        List<String> without = new ArrayList<>(List.of(lines));
        without.subList(keyIndex, end).clear();
        Shape baseline = shape.apply(String.join("\n", without));
        if (baseline == null || end - keyIndex > MAX_PLACED_LINES) {
            return null;
        }
        List<Place> places = new ArrayList<>(byColumn);
        for (int i = item.line(); i < keyIndex && places.size() < MAX_PLACES; i++) {
            String stripped = lines[i].stripLeading();
            int indent = lines[i].length() - stripped.length();
            String name = keyOf(stripped);
            int after = blockEnd(lines, i);
            if (name == null || stripped.startsWith("#") || after > keyIndex) {
                continue;
            }
            if (stripped.startsWith("- ")) {
                String rest = stripped.substring(1);
                int column = indent + 2 + rest.length() - rest.stripLeading().length();
                places.add(new Place(column, after, "a key of the item at line " + (i + 1) + ", as " + name + " is"));
            } else {
                places.add(new Place(indent + 1, after, "a key next to " + name + " (line " + (i + 1) + ")"));
            }
        }
        List<Place> answer = new ArrayList<>();
        List<JsonNode> trees = new ArrayList<>();
        boolean judged = false;
        for (Place p : places) {
            List<String> moved = placed(lines, keyIndex, end, p);
            String content = moved != null ? String.join("\n", moved) : null;
            Shape placed = content != null ? shape.apply(content) : null;
            String at = placed != null
                    ? keyPointer(YamlPointerLines.root(content), p.after() == 0 ? keyIndex + 1 : p.after() + 1) : null;
            if (at == null || baseline.unchecked().stream().anyMatch(u -> at.equals(u) || at.startsWith(u + "/"))) {
                continue;
            }
            judged = true;
            // what the lines of the key have in them they have at any place: only the problems they make there count
            boolean fits = placed.problems().stream()
                    .allMatch(e -> baseline.problems().contains(e) || e.startsWith(at + "/"));
            if (fits && !trees.contains(placed.tree())) {
                answer.add(p);
                trees.add(placed.tree());
            }
        }
        return judged ? answer : null;
    }

    /** The JSON pointer of the key on the line (1-based) of the YAML, or null when no key starts there. */
    private static String keyPointer(Node node, int line) {
        return keyPointer(node, line, "");
    }

    private static String keyPointer(Node node, int line, String at) {
        if (node instanceof MappingNode map) {
            for (NodeTuple t : map.getValue()) {
                String key = t.getKeyNode() instanceof ScalarNode s ? s.getValue() : null;
                if (key == null) {
                    continue;
                }
                String here = at + "/" + key.replace("~", "~0").replace("/", "~1");
                if (t.getKeyNode().getStartMark().map(m -> m.getLine() + 1).orElse(0) == line) {
                    return here;
                }
                String found = keyPointer(t.getValueNode(), line, here);
                if (found != null) {
                    return found;
                }
            }
        } else if (node instanceof SequenceNode seq) {
            for (int i = 0; i < seq.getValue().size(); i++) {
                String found = keyPointer(seq.getValue().get(i), line, at + "/" + i);
                if (found != null) {
                    return found;
                }
            }
        }
        return null;
    }

    /**
     * The end (exclusive) of the block of a line: the lines below it that are indented more, without the blank lines at
     * its end.
     */
    private static int blockEnd(String[] lines, int start) {
        int indent = lines[start].length() - lines[start].stripLeading().length();
        int end = start + 1;
        int last = start + 1;
        while (end < lines.length) {
            String l = lines[end];
            if (!l.isBlank() && l.length() - l.stripLeading().length() <= indent) {
                break;
            }
            end++;
            if (!l.isBlank()) {
                last = end;
            }
        }
        return last;
    }

    /** The lines with the block of the key at its place; null when its lines cannot be moved to that column. */
    private static List<String> placed(String[] lines, int keyIndex, int end, Place p) {
        int delta = p.column() - 1 - (lines[keyIndex].length() - lines[keyIndex].stripLeading().length());
        List<String> block = new ArrayList<>();
        for (int i = keyIndex; i < end; i++) {
            String l = lines[i];
            if (l.isBlank()) {
                block.add(l);
            } else if (delta >= 0) {
                block.add(" ".repeat(delta) + l);
            } else if (l.length() - l.stripLeading().length() >= -delta) {
                block.add(l.substring(-delta));
            } else {
                return null;
            }
        }
        List<String> answer = new ArrayList<>(List.of(lines));
        answer.subList(keyIndex, end).clear();
        answer.addAll(p.after() == 0 ? keyIndex : p.after(), block);
        return answer;
    }

    /**
     * " Write lines 49-56 as:" and the lines with the block of the key at its place, from the first line that changes;
     * null when there are too many to copy.
     */
    private static String linesAt(String[] lines, int keyIndex, Place p) {
        int end = blockEnd(lines, keyIndex);
        List<String> moved = placed(lines, keyIndex, end, p);
        int first = p.after() == 0 ? keyIndex : p.after();
        if (moved == null || end - first > MAX_PLACED_LINES) {
            return null;
        }
        return (end == first + 1 ? " Write line " + end : " Write lines " + (first + 1) + "-" + end) + " as:\n"
               + String.join("\n", moved.subList(first, end));
    }

    /** The key of a line of a mapping or of a list item (log of - log: x), or null for a line that has none. */
    private static String keyOf(String stripped) {
        String text = stripped.startsWith("- ") ? stripped.substring(2).stripLeading() : stripped;
        return KEY_LINE.matcher(text).find() ? keyName(text) : null;
    }

    /**
     * "mapping values are not allowed here" has two causes: a key indented deeper than the keys around it, and a colon
     * inside a value that is not quoted. The parser points at the colon, so the key's own colon is the first.
     */
    private static Error mappingValue(Mark problem, String[] lines) {
        String text = lines[problem.line() - 1];
        int colon = problem.column() - 1;
        if (colon < 0 || colon >= text.length() || text.charAt(colon) != ':') {
            return null;
        }
        if (colon == text.indexOf(':')) {
            Error bare = bareLineAbove(problem.line(), lines);
            if (bare != null) {
                return bare;
            }
            String stripped = text.stripLeading();
            int indent = text.length() - stripped.length();
            Mark mapping = enclosingMapping(problem.line(), indent, lines);
            return mapping == null
                    ? null
                    : hint("line " + problem.line() + ": " + keyName(text) + " starts in column " + (indent + 1)
                           + ", but the keys of the mapping that starts at line " + mapping.line() + " are in column "
                           + mapping.column() + "; every key of a mapping must start in the same column");
        }
        // a line break escaped twice after a plain value, as after a quoted one: the next key is not text to quote
        List<String> parts = escapedLineBreakParts(problem, lines);
        if (parts != null) {
            return hint(escapedLineBreak(problem.line(), keyName(text), parts));
        }
        String value = text.substring(text.indexOf(':') + 1).trim();
        String quoted = value.contains("\"") ? "'" + value + "'" : "\"" + value + "\"";
        return hint("line " + problem.line() + ": the value of " + keyName(text) + " holds a colon (" + quoted
                    + "): a colon followed by a space starts a new key, so the value must be quoted");
    }

    /** The EIPs whose first key is name:, the name of what they set or remove. */
    private static final Set<String> NAMED_EIPS = Set.of("setHeader", "setProperty", "setVariable", "removeHeader",
            "removeProperty", "removeVariable");

    private static final Pattern BARE_WORD = Pattern.compile("[A-Za-z_][\\w.-]*");

    /** The EIPs whose exception classes are a list under exception:. */
    private static final Set<String> CATCHES = Set.of("onException", "doCatch");

    /** A Java class name, with or without its package: java.io.IOException. */
    private static final Pattern CLASS_NAME = Pattern.compile("(?:[A-Za-z_]\\w*\\.)*[A-Z]\\w*");

    /**
     * A bare word on the line above the key the parser stopped at, such as directory under - setHeader:, meant as name:
     * directory: with no colon it is not a key, and the parser reads it with the line below as one text. The column of
     * the key below then looked wrong, and a local model was told so 15 times (r24 ai-ticket-classifier step 2). Null
     * when the line above is anything else.
     */
    private static Error bareLineAbove(int line, String[] lines) {
        return bareLineAbove(line, lines, false);
    }

    /**
     * As {@link #bareLineAbove(int, String[])}; with classOnly, only for an exception class among the keys of an
     * onException or a doCatch.
     */
    private static Error bareLineAbove(int line, String[] lines, boolean classOnly) {
        if (line < 2 || line > lines.length) {
            return null;
        }
        String key = lines[line - 1];
        int keyIndent = key.length() - key.stripLeading().length();
        for (int i = line - 2; i >= 0; i--) {
            String stripped = lines[i].strip();
            if (stripped.isEmpty() || stripped.startsWith("#")) {
                continue;
            }
            int indent = lines[i].length() - lines[i].stripLeading().length();
            if (indent + 2 == keyIndent && stripped.startsWith("- ")
                    && CLASS_NAME.matcher(stripped.substring(2).strip()).matches()
                    && "doCatch".equals(catcher(i, keyIndent, lines))) {
                // - java.io.IOException with the steps: of the doCatch below it: a list item whose key is missing
                String margin = lines[i].substring(0, indent);
                return hint("line " + (i + 1) + ": " + stripped.substring(2).strip() + " has no key, and the parser reads"
                            + " it together with the line below as one text; the exception classes of doCatch are a"
                            + " list under exception: - write line " + (i + 1) + " as these two lines:\n" + margin
                            + "- exception:\n" + margin + "    - " + stripped.substring(2).strip());
            }
            if (indent != keyIndent || !BARE_WORD.matcher(stripped).matches()) {
                return null;
            }
            String owner = null;
            for (int j = i - 1; j >= 0 && owner == null; j--) {
                String above = lines[j].stripLeading();
                if (!above.isEmpty() && !above.startsWith("#") && lines[j].length() - above.length() < indent) {
                    owner = keyName(above.startsWith("- ") ? above.substring(2) : above);
                }
            }
            String start = "line " + (i + 1) + ": " + stripped + " has no colon, so it is not a key, and the parser"
                           + " reads it together with the line below as one text; ";
            String catcher = CLASS_NAME.matcher(stripped).matches() ? catcher(i, indent, lines) : null;
            if (catcher != null) {
                // r25 openapi-server step 3: the class under onException, which was told to be a key with a value
                String margin = lines[i].substring(0, indent);
                return hint(start + "the exception classes of " + catcher + " are a list under exception: - write line "
                            + (i + 1) + " as these two lines:\n" + margin + "exception:\n" + margin + "  - " + stripped);
            }
            if (classOnly) {
                return null;
            }
            String fix = owner != null && NAMED_EIPS.contains(owner) ? "name: " + stripped : stripped + ": <value>";
            return hint(start + "every line of " + (owner != null ? owner : "a mapping") + " is a key with its value -"
                        + " here write " + fix);
        }
        return null;
    }

    /**
     * The onException or doCatch whose keys the line is among, or null: the key on the nearest line above that is
     * indented less, with nothing after its colon, or for a key of a list item, the doCatch that holds the list.
     */
    private static String catcher(int line, int indent, String[] lines) {
        for (int j = line - 1; j >= 0; j--) {
            String above = lines[j].stripLeading();
            int aboveIndent = lines[j].length() - above.length();
            if (above.isEmpty() || above.startsWith("#") || aboveIndent >= indent) {
                continue;
            }
            String item = above.startsWith("- ") ? above.substring(2) : null;
            if (item != null && aboveIndent + 2 + item.length() - item.stripLeading().length() == indent) {
                // a key of the same list item: the list is the one of doCatch
                for (int k = j - 1; k >= 0; k--) {
                    String holder = lines[k].stripLeading();
                    if (!holder.isEmpty() && !holder.startsWith("#") && lines[k].length() - holder.length() < aboveIndent) {
                        return "doCatch:".equals(holder.strip()) ? "doCatch" : null;
                    }
                }
                return null;
            }
            String name = keyName(item != null ? item : above);
            return CATCHES.contains(name) && (item != null ? item : above).strip().equals(name + ":") ? name : null;
        }
        return null;
    }

    /** The mapping an over-indented key was meant to join: the first key of the nearest shallower run of keys. */
    private static Mark enclosingMapping(int line, int indent, String[] lines) {
        for (int i = line - 2; i >= 0; i--) {
            String stripped = lines[i].stripLeading();
            if (stripped.isEmpty() || stripped.startsWith("#")) {
                continue;
            }
            int other = lines[i].length() - stripped.length();
            if (other >= indent || !KEY_LINE.matcher(lines[i]).find()) {
                continue;
            }
            int first = i;
            for (int j = i - 1; j >= 0; j--) {
                String above = lines[j].stripLeading();
                int aboveIndent = lines[j].length() - above.length();
                if (above.isEmpty() || above.startsWith("#") || aboveIndent > other) {
                    continue;
                }
                if (aboveIndent < other || !KEY_LINE.matcher(lines[j]).find()) {
                    break;
                }
                first = j;
            }
            return new Mark(first + 1, other + 1);
        }
        return null;
    }

    /** A backslash inside a double-quoted value: YAML reads it as an escape, so the value belongs in single quotes. */
    private static Error unknownEscape(String msg, Mark problem, String[] lines) {
        Matcher m = ESCAPE_CHAR.matcher(msg);
        if (!m.find()) {
            return null;
        }
        String escaped = m.group(1);
        String text = lines[problem.line() - 1];
        int open = text.indexOf('"');
        int close = text.lastIndexOf('"');
        String rewrite = "";
        if (open >= 0 && close > open) {
            String value = text.substring(open + 1, close);
            rewrite = value.contains("'") ? "" : ": '" + value + "'";
        }
        return hint("line " + problem.line() + ": \\" + escaped + " inside double quotes is an escape character and "
                    + escaped + " is not one; write the value in single quotes" + rewrite);
    }

    /** The positions the parser reported, in the order it reported them, keeping only those the file has. */
    private static List<Mark> marks(String msg, String[] lines) {
        List<Mark> marks = new ArrayList<>();
        Matcher m = SNAKE_MARK.matcher(msg);
        while (m.find()) {
            int line = Integer.parseInt(m.group(1));
            if (line >= 1 && line <= lines.length) {
                marks.add(new Mark(line, Integer.parseInt(m.group(2))));
            }
        }
        return marks;
    }

    /** The name of the key a line declares, or "the value" when the line has none. */
    private static String keyName(String line) {
        String stripped = line.strip();
        int colon = stripped.indexOf(':');
        return colon > 0 ? stripped.substring(0, colon) : "the value";
    }

    private static Error hint(String message) {
        return Error.builder()
                .messageKey("parser")
                .format(new MessageFormat("{0}"))
                .arguments(message)
                .build();
    }

    /**
     * {@code //DEPS org.apache.camel:camel-groovy} at the top of a YAML file: JBang's Java directive, which YAML reads
     * as a plain string so the whole file becomes one scalar ("string found, array expected"). Name it, and say what a
     * YAML file uses instead.
     */
    static Error jbangDirective(String content) {
        if (content == null) {
            return null;
        }
        String[] lines = content.split("\n", -1);
        for (int i = 0; i < lines.length; i++) {
            String t = lines[i].trim();
            if (t.isEmpty() || t.startsWith("#")) {
                continue;
            }
            if (t.startsWith("//")) {
                // a camel-jbang directive (//DEPS, //JAVA, //SOURCES) or any other // line: never YAML
                String directive = t.split("\\s+")[0];
                String msg = "line " + (i + 1) + ": " + directive + " is read as text by YAML, so the whole file"
                             + " becomes one string; write it as a YAML comment: # " + t
                             + " (camel-jbang reads its directives inside comments)";
                if ("//DEPS".equals(directive)) {
                    msg += ", or add the dependency with --dep or camel.jbang.dependencies in application.properties";
                }
                return Error.builder()
                        .messageKey("jbang")
                        .format(new MessageFormat("{0}"))
                        .arguments(msg)
                        .build();
            }
            break;
        }
        return null;
    }

    /**
     * A Camel YAML file is one YAML document. The YAML parser used here reads the first document and ignores what
     * follows a {@code ---} separator (often an explanation the author appended), while the runtime rejects the file
     * with "expected a single document in the stream"; so it is reported here, with the line of the separator.
     */
    static Error extraDocument(String content) {
        if (content == null) {
            return null;
        }
        String[] lines = content.split("\n", -1);
        boolean seenContent = false;
        for (int i = 0; i < lines.length; i++) {
            String t = lines[i].trim();
            // a marker starts at column 1; an indented --- or ... is text, such as a line of a block scalar
            String marker = lines[i].stripTrailing();
            if (marker.equals("---") || marker.equals("...")) {
                if (seenContent) {
                    return Error.builder()
                            .messageKey("document")
                            .format(new MessageFormat("{0}"))
                            .arguments("line " + (i + 1) + ": the file has more than one YAML document (a " + t
                                       + " separator): a Camel YAML file is one document, remove the " + t
                                       + " and everything after it")
                            .build();
                }
            } else if (!t.isEmpty() && !t.startsWith("#") && !t.startsWith("%")) {
                seenContent = true;
            }
        }
        return null;
    }

    /**
     * A schema document for a Kamelet, built from the route schema so that one is the source of truth for both. The
     * {@code items} node of the route schema is kept at {@code /items} so that the {@code #/items/definitions/...}
     * references inside it still resolve, and {@code spec.template} points at it: the template of a Kamelet is one
     * entry of a route file, which is what the loader makes of it.
     * <p/>
     * The envelope is described loosely on purpose. Camel does not own the Kamelet CRD, so the parts it does not read
     * are accepted as they come rather than failed for being unknown.
     * <p/>
     * The schema of the template is kept under {@code definitions}, where draft 4 (the dialect of the route schema)
     * keeps a schema that is only referenced: under a key of its own at the root it is no keyword, and the validator
     * warns about an unknown keyword each time a JVM loads the schema (CAMEL-25820).
     */
    JsonNode kameletModel(JsonNode routeModel) {
        ObjectNode root = mapper.createObjectNode();
        JsonNode dialect = routeModel.get("$schema");
        if (dialect != null) {
            root.set("$schema", dialect);
        }
        root.put("type", "object");
        root.put("additionalProperties", true);
        ObjectNode properties = root.putObject("properties");
        properties.putObject("apiVersion").put("type", "string");
        properties.putObject("kind").put("type", "string");
        properties.putObject("metadata").put("type", "object");
        ObjectNode spec = properties.putObject("spec");
        spec.put("type", "object");
        spec.put("additionalProperties", true);
        ObjectNode specProperties = spec.putObject("properties");
        specProperties.putObject("definition").put("type", "object");
        specProperties.putObject("types").put("type", "object");
        specProperties.putObject("dataTypes").put("type", "object");
        specProperties.putObject("dependencies").put("type", "array");
        specProperties.putObject("template").put("$ref", "#/definitions/templateEntry");
        // an entry of a route file is exactly one of route/from/beans/..., which is what maxProperties says. The
        // template of a Kamelet is not: counter-source declares its bean beside its from, and 60 of the 250 kamelets
        // of the library do the same. Everything else about an entry still holds, and the $refs inside the copy point
        // at #/items/definitions/..., which is why the items node is kept as well.
        ObjectNode template = (ObjectNode) routeModel.get("items").deepCopy();
        template.remove("maxProperties");
        root.putObject("definitions").set("templateEntry", template);
        root.set("items", routeModel.get("items"));
        return root;
    }

    /**
     * The Kamelet without the parts that are not Camel: {@code spec.definition} is the JSON schema of its properties,
     * and the type declarations are schemas too. The checks that walk the document for Camel nodes would otherwise read
     * a property of that schema as a step of the same name. Keys are only removed, so every path under
     * {@code spec.template} is unchanged and the reported lines stay right.
     */
    private static JsonNode withoutKameletMetadata(JsonNode target) {
        ObjectNode copy = ((ObjectNode) target).deepCopy();
        JsonNode spec = copy.get("spec");
        if (spec instanceof ObjectNode specNode) {
            specNode.remove("definition");
            specNode.remove("types");
            specNode.remove("dataTypes");
        }
        return copy;
    }

    /**
     * Whether the document is a Kamelet rather than a list of route entries: {@code kind: Kamelet}, which is what the
     * loader looks at too.
     */
    static boolean isKamelet(JsonNode target) {
        if (target == null || !target.isObject()) {
            return false;
        }
        JsonNode kind = target.get("kind");
        return kind != null && kind.isString() && "Kamelet".equals(kind.asString());
    }

    /**
     * @param origins where the body analysis of the routes goes (CAMEL-25200), or null; it is only made when the YAML
     *                passes the schema, as the checks of the routes
     */
    private List<Error> validate(
            JsonNode target, ProjectFacts facts, boolean routesOnly, String content, List<BodyOrigin> origins) {
        Schema against = isKamelet(target) ? kameletSchema : schema;
        // A branch only matches after scalar conversion if it has no other errors, including missing required fields.
        var errors = filterOneOfNoise(new ArrayList<>(against.validate(target)));
        // the checks below walk the document looking for Camel nodes, and spec.definition of a Kamelet is a JSON
        // schema of its properties, not Camel: a property named delay is not the Delay EIP, which is what
        // aws-s3-source and eight others were told. Removing the branch leaves every path under spec.template as it
        // was, so the locations and the lines stay right.
        JsonNode camelOnly = isKamelet(target) ? withoutKameletMetadata(target) : target;
        // Keep accepted scalar locations to remove their enclosing composition errors. Required fields remain
        // mandatory even when another field in the same object accepts placeholders or scalar conversion.
        List<String> accepted = new ArrayList<>();
        for (Error e : errors) {
            if (isRuntimeAcceptedScalar(e)) {
                accepted.add(String.valueOf(e.getInstanceLocation()));
            }
        }
        errors.removeIf(YamlValidator::isRuntimeAcceptedScalar);
        if (!accepted.isEmpty()) {
            errors.removeIf(e -> {
                String keyword = e.getKeyword();
                if (!"oneOf".equals(keyword) && !"anyOf".equals(keyword)) {
                    return false;
                }
                String at = String.valueOf(e.getInstanceLocation());
                return accepted.stream().anyMatch(a -> a.startsWith(at + "/"));
            });
        }
        if (canonical) {
            errors = SchemaHints.apply(SchemaHints.COMPACT, errors, this);
        }
        errors = SchemaHints.apply(SchemaHints.EXPRESSION, errors, this);
        // file: as a language reads the setVariable around its expression:
        errors = SchemaHints.apply(SchemaHints.PROPERTY, errors, this, target);
        errors = SchemaHints.apply(SchemaHints.LIST, errors, this);
        // before the step hints, which rewrite the error without its instance node
        errors = SchemaHints.dropMisplacedOptionRepeats(errors, this);
        errors = SchemaHints.apply(SchemaHints.STEP, errors, this);
        // CAMEL-24707: the schema requires the expression, so a node without one fails its oneOf with "0 are valid"
        // plus one "required property <language> not found" per language; replace that with one line that says
        // what to write, at the node's own location
        List<Error> missing = new ArrayList<>();
        checkRequiredExpressions(camelOnly, new NodePath(PathType.JSON_POINTER), missing);
        for (Error m : missing) {
            String at = String.valueOf(m.getInstanceLocation());
            errors.removeIf(e -> String.valueOf(e.getInstanceLocation()).equals(at)
                    && ("oneOf".equals(e.getKeyword()) || "required".equals(e.getKeyword())));
        }
        errors.addAll(missing);
        // an unknown property that got a hint (bean: as a language, a header name as the key...) is the cause; the
        // oneOf and required errors the strict schema adds at the same location only repeat it thirty times
        Set<String> hinted = new HashSet<>();
        for (Error e : errors) {
            if ("additionalProperties".equals(e.getKeyword())) {
                hinted.add(String.valueOf(e.getInstanceLocation()));
            }
        }
        if (!hinted.isEmpty()) {
            errors.removeIf(e -> hinted.contains(String.valueOf(e.getInstanceLocation()))
                    && ("oneOf".equals(e.getKeyword()) || "required".equals(e.getKeyword())));
        }
        if (routesOnly && !errors.isEmpty()) {
            // the YAML does not pass the schema, whose errors are not asked for: the routes are not checked either
            return List.of();
        }
        if (errors.isEmpty()) {
            checkSimpleSyntaxInScripts(camelOnly, new NodePath(PathType.JSON_POINTER), errors);
            checkDynamicUri(camelOnly, new NodePath(PathType.JSON_POINTER), errors);
            checkVariableSendOfAHeader(camelOnly, new NodePath(PathType.JSON_POINTER), errors);
            checkDuplicateRestVerbs(camelOnly, new NodePath(PathType.JSON_POINTER), errors);
            checkTopLevelErrorHandlers(camelOnly, new NodePath(PathType.JSON_POINTER), content, errors);
            checkJsonPathText(camelOnly, new NodePath(PathType.JSON_POINTER), errors);
            checkLiteralPathParameters(camelOnly, new NodePath(PathType.JSON_POINTER), errors, facts);
            // where the body comes from, across the routes of the file (CAMEL-24844)
            List<BodyOrigin> flow = BodyTypeFlow.analyze(camelOnly, facts.bodylessEndpoints(), bodyTypes());
            if (origins != null) {
                origins.addAll(flow);
            }
            BodyTypeFlow.report(flow, new NodePath(PathType.JSON_POINTER), errors);
            // a field read on a body that is still text (CAMEL-24844)
            TextBodyFlow.check(camelOnly, new NodePath(PathType.JSON_POINTER), errors, facts, bodyTypes());
        }
        if (canonical) {
            checkOneOfCardinality(camelOnly, new NodePath(PathType.JSON_POINTER), errors);
            // unmarshal: {jackson: {}}: the unknown key already got its hint; the list of every data format that
            // "found none" adds at the same location only buries it
            errors.removeIf(e -> "oneOf".equals(e.getKeyword())
                    && hinted.contains(String.valueOf(e.getInstanceLocation()))
                    && String.valueOf(e.getMessage()).endsWith("but found none"));
        }
        return errors;
    }

    /** The canonical body of a language: its expression property, or token for tokenize, as key: "...". */
    String languageForm(String language) {
        JsonNode ref = model.at("/items/definitions/org.apache.camel.model.language.ExpressionDefinition/properties/"
                                + language + "/$ref");
        JsonNode properties = ref.isString() ? model.at(ref.asString().substring(1) + "/properties") : null;
        String property = properties != null && properties.has("expression") ? "expression"
                : properties != null && properties.has("token") ? "token" : "expression";
        return property + ": \"...\"";
    }

    /** The options of a language (resultType, suppressExceptions...) as the schema lists them, or empty. */
    Set<String> languageOptions(String language) {
        // the language's definition is referenced from an anyOf entry of ExpressionDefinition (the entry under its
        // properties can be an empty placeholder)
        JsonNode ref = null;
        for (JsonNode value : model.at("/items/definitions/org.apache.camel.model.language.ExpressionDefinition")
                .findValues(language)) {
            if (value.path("$ref").isString()) {
                ref = value.path("$ref");
                break;
            }
        }
        JsonNode definition = ref != null ? model.at(ref.asString("").substring(1)) : null;
        Set<String> answer = new LinkedHashSet<>();
        if (definition == null || definition.isMissingNode()) {
            return answer;
        }
        // the definition is an object, or a oneOf of the short form (a string) and an object
        List<JsonNode> shapes = new ArrayList<>();
        shapes.add(definition);
        definition.path("oneOf").forEach(shapes::add);
        for (JsonNode shape : shapes) {
            shape.path("properties").propertyNames().forEach(answer::add);
        }
        answer.remove("expression");
        return answer;
    }

    /**
     * The EIPs whose expression the runtime needs: the schema leaves it optional for every expression node, and a split
     * written with only delimiter: "," (or a filter, setBody, when... with only options) fails when the route is
     * created with "Unsupported definition: null".
     */
    static final Set<String> EXPRESSION_REQUIRED = Set.of(
            "split", "filter", "when", "setBody", "setHeader", "setProperty", "setVariable", "transform", "loop",
            "delay", "recipientList", "routingSlip", "dynamicRouter", "validate", "script", "throttle", "resequence",
            "idempotentConsumer");

    private static final Map<String, String> EXPRESSION_EXAMPLES = Map.of(
            "split", "split: {expression: {tokenize: {token: \",\"}}} or split: {expression: {simple: {expression:"
                     + " \"${body}\"}}} (delimiter only applies to the result of the expression)",
            "filter", "filter: {expression: {simple: {expression: \"${header.type} == 'urgent'\"}}}",
            "when", "when: {expression: {simple: {expression: \"${body} contains 'x'\"}}}",
            "setBody", "setBody: {expression: {simple: {expression: \"Hello ${body}\"}}} or setBody: {expression:"
                       + " {constant: {expression: \"Hello\"}}}",
            "setHeader", "setHeader: {name: id, expression: {simple: {expression: \"${exchangeId}\"}}}",
            "loop", "loop: {expression: {constant: {expression: \"3\"}}}",
            "recipientList", "recipientList: {expression: {simple: {expression: \"${header.to}\"}}}",
            "script", "script: {expression: {groovy: {expression: \"...\"}}}",
            "delay", "delay: {expression: {constant: {expression: \"1000\"}}}");

    private static final Set<String> SCRIPT_LANGUAGES = Set.of("groovy", "js", "python", "python3", "mvel",
            "jq", "jsonpath", "xpath", "xquery", "spel", "jactl", "java", "joor", "quickjs", "datasonnet");

    /**
     * ${body.value} < 1 written as a groovy expression: Simple syntax inside another language, which groovy reads as a
     * call to a method named $ and jsonpath as an invalid path. Says which language it is and how to write it there.
     */
    void checkSimpleSyntaxInScripts(JsonNode node, NodePath path, List<Error> errors) {
        checkSimpleSyntaxInScripts(node, path, errors, false);
    }

    /**
     * @param template inside a step that sets a template, such as setHeader CamelVelocityTemplate: its constant is
     *                 template text with the template engine's own ${...}, not simple
     */
    private void checkSimpleSyntaxInScripts(JsonNode node, NodePath path, List<Error> errors, boolean template) {
        if (node == null) {
            return;
        }
        if (node.isArray()) {
            for (int i = 0; i < node.size(); i++) {
                checkSimpleSyntaxInScripts(node.get(i), path.append(i), errors, template);
            }
            return;
        }
        if (!node.isObject()) {
            return;
        }
        if (node.has("name") && node.get("name").isString()
                && node.get("name").asString("").toLowerCase(Locale.ROOT).contains("template")) {
            template = true;
        }
        var fields = node.propertyNames().iterator();
        while (fields.hasNext()) {
            String name = fields.next();
            JsonNode value = node.get(name);
            String text = null;
            if (SCRIPT_LANGUAGES.contains(name)) {
                if (value.isString()) {
                    text = value.asString("");
                } else if (value.isObject() && value.has("expression") && value.get("expression").isString()) {
                    text = value.get("expression").asString("");
                }
            }
            String outsideQuotes
                    = text != null ? text.replaceAll("\"(?:\\\\.|[^\"\\\\])*\"|'(?:\\\\.|[^'\\\\])*'", "\"\"") : null;
            if (outsideQuotes != null && outsideQuotes.contains("${") && !name.equals("js") && !name.equals("quickjs")
                    && !jsonPathWithInlineSimple(name, value, outsideQuotes)) {
                // "${x}" inside quotes is a groovy GString (or a JS template) and is fine; ${...} outside quotes is simple
                String example;
                if (name.equals("groovy") || name.equals("mvel") || name.equals("jactl")) {
                    example = "body.value < 1, headers.foo, exchange.getIn().getBody()";
                } else if (name.equals("jsonpath") || name.equals("jq")) {
                    example = "$.value for a JSON body";
                } else if (name.equals("xpath") || name.equals("xquery")) {
                    example = "/order/value for an XML body";
                } else {
                    example = "the language's own syntax";
                }
                errors.add(Error.builder()
                        .keyword("type")
                        .instanceLocation(path.append(name))
                        .messageKey("type")
                        .format(new MessageFormat("{0}"))
                        .arguments(name + ": ${...} is simple syntax, not " + name + ": write the expression in " + name
                                   + " (" + example + "), or use simple: {expression: " + yamlQuoted(text) + "}")
                        .build());
            }
            if ("constant".equals(name) && !template) {
                checkConstantWithSimple(value, path.append(name), errors);
            }
            checkSimpleSyntaxInScripts(value, path.append(name), errors, template);
        }
    }

    /**
     * The text as a quoted YAML value, as written: in single quotes when it holds a double quote, as a JSON text does,
     * so a hint does not turn {"error": ...} into {'error': ...}, which is not JSON.
     */
    static String yamlQuoted(String text) {
        return text.contains("\"") || text.contains("\\") ? "'" + text.replace("'", "''") + "'" : "\"" + text + "\"";
    }

    /** A simple function in a constant: ${header.sku}, ${body}, ${exchangeProperty.x}, ${date:now:...}. */
    private static final Pattern SIMPLE_FUNCTION = Pattern.compile("\\$\\{[a-z][^}]*}");

    /**
     * A constant is used as written, so ${header.sku} in it stays the literal text ${header.sku}. Only simple evaluates
     * it (the error message in an otherwise right route reads "unknown sku ${header.sku}").
     */
    private static void checkConstantWithSimple(JsonNode value, NodePath path, List<Error> errors) {
        String text = null;
        if (value.isString()) {
            text = value.asString("");
        } else if (value.isObject() && value.has("expression") && value.get("expression").isString()) {
            text = value.get("expression").asString("");
        }
        if (text == null || text.startsWith("resource:")) {
            return;
        }
        Matcher m = SIMPLE_FUNCTION.matcher(text);
        if (m.find()) {
            errors.add(Error.builder()
                    .keyword("type")
                    .instanceLocation(path)
                    .messageKey("type")
                    .format(new MessageFormat("{0}"))
                    .arguments(m.group() + " is not evaluated, a constant is used as written: use simple:"
                               + " {expression: " + yamlQuoted(text) + "} for a value with expressions")
                    .build());
        }
    }

    /**
     * A JsonPath with Simple inlined, such as $.store.book[?(@.price < ${header.max})]: the jsonpath language evaluates
     * the ${...} first (allowSimple, on by default), so it is valid when the expression has a JsonPath root of its own.
     * A whole ${...} (jsonpath: ${body.x}) has none and is simple syntax.
     */
    private static boolean jsonPathWithInlineSimple(String name, JsonNode value, String outsideQuotes) {
        if (!name.equals("jsonpath")) {
            return false;
        }
        if (value.isObject() && value.has("allowSimple") && "false".equals(value.get("allowSimple").asString(""))) {
            return false;
        }
        return outsideQuotes.replaceAll("\\$\\{[^}]*}", "").contains("$");
    }

    /**
     * A variableSend of a variable that no step sets, where the route sets a header of that name: the request is sent
     * empty. r23 (ai-ticket-classifier step 1): the model set a header prompt and sent variableSend: prompt to the chat
     * model. Only reported when the file has no step that may set variables unseen (a bean, a processor, a script).
     */
    void checkVariableSendOfAHeader(JsonNode target, NodePath path, List<Error> errors) {
        if (target == null || !target.isArray()) {
            return;
        }
        String text = target.toString();
        if (text.contains("\"process\"") || text.contains("\"bean\"") || text.contains("\"script\"")
                || text.contains("setVariable(") || text.contains("\"setVariables\"")) {
            return;
        }
        Set<String> variables = new HashSet<>();
        collectNames(target, "setVariable", "name", variables);
        collectValues(target, "variableReceive", variables);
        for (int i = 0; i < target.size(); i++) {
            JsonNode entry = target.get(i);
            Set<String> headers = new HashSet<>();
            collectNames(entry, "setHeader", "name", headers);
            String routeId = entry.has("route") && entry.get("route").has("id")
                    ? entry.get("route").get("id").asString("")
                    : null;
            reportVariableSend(entry, path.append(i), headers, variables, routeId, errors);
        }
    }

    /**
     * A second top-level errorHandler. A YAML file has one for all its routes without their own, so a second one
     * replaces the first for every route of the file, without a word. r22 to r25 of the local-model benchmark: a
     * noErrorHandler meant for the route below it was written as a second top-level item, and the dead letter channel
     * was lost.
     */
    void checkTopLevelErrorHandlers(JsonNode target, NodePath path, String content, List<Error> errors) {
        if (target == null || !target.isArray()) {
            return;
        }
        int first = -1;
        Node root = null;
        for (int i = 0; i < target.size(); i++) {
            JsonNode handler = target.get(i).get("errorHandler");
            if (handler == null) {
                continue;
            }
            if (first < 0) {
                first = i;
                continue;
            }
            if (root == null) {
                root = YamlPointerLines.root(content);
            }
            int line = YamlPointerLines.line(root, "/" + first, null);
            // the route below it is the one it was meant for
            JsonNode next = i + 1 < target.size() ? target.get(i + 1).get("route") : null;
            String id = next != null && next.path("id").isString() ? next.get("id").asString() : null;
            errors.add(Error.builder()
                    .keyword("type")
                    .instanceLocation(path.append(i))
                    .messageKey("type")
                    .format(new MessageFormat("{0}"))
                    .arguments(
                            "a second top-level errorHandler: Camel uses one top-level errorHandler for all routes of a file,"
                               + " and " + (line > 0 ? "line " + line : "the errorHandler above") + " already sets one,"
                               + " so this one replaces it for every route"
                               + (id != null ? ", not only for the route " + id + " below it" : "") + ". For "
                               + (id != null ? "the route " + id : "one route") + " only, write errorHandler: under that"
                               + " route at the same level as from:, as in route: {" + (id != null ? "id: " + id + ", " : "")
                               + "errorHandler: " + SchemaHints.errorHandlerText(handler)
                               + ", from: {uri: ..., steps: [...]}}")
                    .build());
        }
    }

    /** The verbs of the rest DSL, each a list of operations under rest:. */
    private static final List<String> REST_VERBS = List.of("get", "post", "put", "delete", "patch", "head");

    /**
     * Two operations of one rest with the same verb and the same path: Camel stops loading the routes with "Duplicate
     * verb detected in rest-dsl" (RestDefinition.validateUniquePaths), which the schema cannot see. r24 rest-code-first
     * step 1: a second get with no path: was added for one order, and the reload failed.
     */
    void checkDuplicateRestVerbs(JsonNode target, NodePath path, List<Error> errors) {
        if (target == null || !target.isArray()) {
            return;
        }
        for (int i = 0; i < target.size(); i++) {
            JsonNode rest = target.get(i).get("rest");
            if (rest == null || !rest.isObject()) {
                continue;
            }
            for (String verb : REST_VERBS) {
                JsonNode operations = rest.get(verb);
                if (operations == null || !operations.isArray()) {
                    continue;
                }
                Set<String> paths = new HashSet<>();
                for (int j = 0; j < operations.size(); j++) {
                    JsonNode p = operations.get(j).get("path");
                    // as RestDefinition: the verb alone when there is no path
                    String key = p != null && p.isValueNode() ? ":" + p.asString() : "";
                    if (!paths.add(key)) {
                        String what = key.isEmpty() ? "no path:" : "the path " + p.asString("");
                        errors.add(Error.builder()
                                .keyword("type")
                                .instanceLocation(path.append(i).append("rest").append(verb).append(j))
                                .messageKey("type")
                                .format(new MessageFormat("{0}"))
                                .arguments("rest: a second " + verb + " with " + what + ", like one before it -"
                                           + " Camel stops loading the routes with \"Duplicate verb detected in"
                                           + " rest-dsl\"; give each " + verb + " its own path, such as path: /{id}"
                                           + " for one element (its value is then in ${header.id})")
                                .build());
                    }
                }
            }
        }
    }

    /**
     * The text of a jsonpath expression that is not a path, which the runtime refuses with InvalidPathException on
     * every message: text after the path, a bracket or a quote that is not closed, or a JSON text
     * ({@link JsonPathText}).
     */
    void checkJsonPathText(JsonNode node, NodePath path, List<Error> errors) {
        if (node == null || !node.isContainer()) {
            return;
        }
        if (node.isArray()) {
            for (int i = 0; i < node.size(); i++) {
                checkJsonPathText(node.get(i), path.append(i), errors);
            }
            return;
        }
        for (var it = node.propertyNames().iterator(); it.hasNext();) {
            String name = it.next();
            JsonNode value = node.get(name);
            if ("jsonpath".equals(name)) {
                JsonNode text = value.isString() ? value : value.path("expression");
                String problem = text.isString()
                        ? JsonPathText.problem(text.asString(), value.isString() ? name : "expression") : null;
                if (problem != null) {
                    errors.add(Error.builder()
                            .keyword("type")
                            .instanceLocation(path.append(name))
                            .messageKey("type")
                            .format(new MessageFormat("{0}"))
                            .arguments(problem)
                            .build());
                }
            }
            checkJsonPathText(value, path.append(name), errors);
        }
    }

    /** The languages in which {id} means nothing but the text {id}. */
    private static final Set<String> TEXT_LANGUAGES = Set.of("simple", "constant", "jsonpath");

    /**
     * {id}, not part of a {{...}} property placeholder or of ${...}, and not after a / (a path told in a log message).
     */
    private static final Pattern BRACED_NAME = Pattern.compile("(?<![{$/])\\{([A-Za-z_][\\w.-]*)}(?!})");

    /**
     * {id} in an expression of a route that a REST operation with the path parameter id reaches: it is the text {id} as
     * written, as the path parameter is the header id. r25 rest-code-first step 1: jsonpath $[?(@.orderId == '{id}')]
     * matched no order, and every id was answered with 404 "unknown order {id}". Only the texts of simple, constant and
     * jsonpath, and log messages, are read: in Groovy or jq, {id} is code.
     */
    void checkLiteralPathParameters(JsonNode target, NodePath path, List<Error> errors, ProjectFacts facts) {
        if (target == null || !target.isArray()) {
            return;
        }
        Map<String, Set<String>> parameters = RouteGraph.pathParameters(target, facts.pathParameters());
        if (parameters.isEmpty()) {
            return;
        }
        for (int i = 0; i < target.size(); i++) {
            JsonNode from = RouteGraph.from(target.get(i));
            Set<String> names = from != null ? parameters.get(RouteGraph.normalize(RouteGraph.endpointOf(from))) : null;
            if (names != null) {
                literalPathParameters(target.get(i), path.append(i), names, errors);
            }
        }
    }

    private static void literalPathParameters(JsonNode node, NodePath path, Set<String> names, List<Error> errors) {
        if (node == null || !node.isContainer()) {
            return;
        }
        if (node.isArray()) {
            for (int i = 0; i < node.size(); i++) {
                literalPathParameters(node.get(i), path.append(i), names, errors);
            }
            return;
        }
        for (var it = node.propertyNames().iterator(); it.hasNext();) {
            String name = it.next();
            JsonNode value = node.get(name);
            boolean language = TEXT_LANGUAGES.contains(name);
            if (language || "log".equals(name)) {
                // the short form holds the text itself, the long form under expression: (message: for a log)
                String key = value.isString() ? name : language ? "expression" : "message";
                JsonNode text = value.isString() ? value : value.path(key);
                String message = text.isString() ? literalPathParameter(name, key, text.asString(), names) : null;
                if (message != null) {
                    errors.add(Error.builder()
                            .keyword("type")
                            .instanceLocation(path.append(name))
                            .messageKey("type")
                            .format(new MessageFormat("{0}"))
                            .arguments(message)
                            .build());
                }
            }
            literalPathParameters(value, path.append(name), names, errors);
        }
    }

    /**
     * The message for a text with {id} where id is one of the path parameters, with the line to write: each such {id}
     * as ${header.id}, and a constant as simple, which evaluates it. Null when the text has none.
     */
    private static String literalPathParameter(String language, String key, String text, Set<String> names) {
        Matcher m = BRACED_NAME.matcher(text);
        StringBuilder fixed = new StringBuilder();
        String first = null;
        int last = 0;
        while (m.find()) {
            if (names.contains(m.group(1))) {
                first = first != null ? first : m.group(1);
                fixed.append(text, last, m.start()).append("${header.").append(m.group(1)).append('}');
                last = m.end();
            }
        }
        if (first == null) {
            return null;
        }
        fixed.append(text.substring(last));
        String said = "{" + first + "} is the literal text; the path parameter is the header ${header." + first + "}";
        if ("constant".equals(language)) {
            return said + ", and constant does not evaluate it, simple does. Write "
                   + (key.equals("expression")
                           ? "the lines as:\nsimple:\n  expression: " : "the line as:\nsimple: ")
                   + yamlQuoted(fixed.toString());
        }
        return said + ". Write the line as:\n" + key + ": " + yamlQuoted(fixed.toString());
    }

    private static void reportVariableSend(
            JsonNode node, NodePath path, Set<String> headers, Set<String> variables, String routeId, List<Error> errors) {
        if (node == null || !node.isContainer()) {
            return;
        }
        if (node.isArray()) {
            for (int i = 0; i < node.size(); i++) {
                reportVariableSend(node.get(i), path.append(i), headers, variables, routeId, errors);
            }
            return;
        }
        JsonNode send = node.get("variableSend");
        String name = send != null && send.isString() ? send.asString().trim() : null;
        if (name != null && headers.contains(name) && !variables.contains(name)) {
            errors.add(Error.builder()
                    .keyword("type")
                    .instanceLocation(path.append("variableSend"))
                    .messageKey("type")
                    .format(new MessageFormat("{0}"))
                    .arguments((routeId != null ? "route " + routeId + ": " : "") + "variableSend: " + name
                               + " sends the variable " + name + ", but no step sets a variable " + name
                               + " - the route sets a header " + name + ", and a header is not a variable: set it with"
                               + " setVariable and name " + name + " instead (a header also travels with the message"
                               + " to the endpoint), or leave variableSend out to send the body")
                    .build());
        }
        for (var it = node.propertyNames().iterator(); it.hasNext();) {
            String key = it.next();
            reportVariableSend(node.get(key), path.append(key), headers, variables, routeId, errors);
        }
    }

    /** The fixed names under a key such as setVariable: name: x, anywhere in the node. */
    private static void collectNames(JsonNode node, String key, String nameKey, Set<String> names) {
        if (node == null || !node.isContainer()) {
            return;
        }
        for (JsonNode child : node) {
            collectNames(child, key, nameKey, names);
        }
        JsonNode value = node.isObject() ? node.get(key) : null;
        if (value != null && value.isObject() && value.get(nameKey) != null && value.get(nameKey).isString()) {
            names.add(value.get(nameKey).asString("").trim());
        }
    }

    /** The values of a key such as variableReceive: x, anywhere in the node. */
    private static void collectValues(JsonNode node, String key, Set<String> values) {
        if (node == null || !node.isContainer()) {
            return;
        }
        for (JsonNode child : node) {
            collectValues(child, key, values);
        }
        JsonNode value = node.isObject() ? node.get(key) : null;
        if (value != null && value.isString()) {
            values.add(value.asString("").trim());
        }
    }

    /**
     * to: http://host/stock/${header.sku}: the endpoint of a to: is resolved once when the route starts, so an
     * expression in its path is never evaluated - it is sent as the text it is, url-encoded. That is what toD: is for
     * (CAMEL-24917).
     * <p/>
     * An option after the {@code ?} is reported only when the component does not evaluate it
     * (staticOptionWithExpression): the file component's {@code fileName=${date:now:yyyyMMdd}} is evaluated by the
     * producer and is correct on a plain to:.
     */
    void checkDynamicUri(JsonNode node, NodePath path, List<Error> errors) {
        if (node == null) {
            return;
        }
        if (node.isArray()) {
            for (int i = 0; i < node.size(); i++) {
                checkDynamicUri(node.get(i), path.append(i), errors);
            }
            return;
        }
        if (!node.isObject()) {
            return;
        }
        var fields = node.propertyNames().iterator();
        while (fields.hasNext()) {
            String name = fields.next();
            JsonNode value = node.get(name);
            if ("to".equals(name)) {
                String uri = null;
                NodePath at = path.append(name);
                if (value.isString()) {
                    uri = value.asString("");
                } else if (value.isObject() && value.has("uri") && value.get("uri").isString()) {
                    uri = value.get("uri").asString("");
                    at = at.append("uri");
                }
                String expression = expressionInPath(uri);
                if (expression != null) {
                    errors.add(Error.builder()
                            .keyword("type")
                            .instanceLocation(at)
                            .messageKey("type")
                            .format(new MessageFormat("{0}"))
                            .arguments("to: the uri holds an expression (" + expression + ") but the endpoint of a to:"
                                       + " is fixed when the route starts, so it is sent as text: write toD: to build"
                                       + " the uri for each message")
                            .build());
                } else {
                    String option = staticOptionWithExpression(uri, value);
                    if (option != null) {
                        errors.add(Error.builder()
                                .keyword("type")
                                .instanceLocation(at)
                                .messageKey("type")
                                .format(new MessageFormat("{0}"))
                                .arguments("to: " + option)
                                .build());
                    }
                }
            }
            checkDynamicUri(value, path.append(name), errors);
        }
    }

    /**
     * An option of a to: with a simple expression that the component does not evaluate, said with the header to set
     * instead; null when there is none. The options of a to: are fixed when the route starts: r24
     * connect-service-kafka-orders step 3 wrote key: "${header.orderId}" on a to: kafka, and every record got that text
     * as its key. Only an option with a header of its own for each message (CamelKafkaKey for the key of kafka) is
     * reported: some components evaluate their options themselves (openfga, the method of bean), and the catalog marks
     * only some of them (the fileName of file), or says so in the description.
     */
    private String staticOptionWithExpression(String uri, JsonNode to) {
        if (uri == null) {
            return null;
        }
        int colon = uri.indexOf(':');
        int question = uri.indexOf('?');
        String component = colon > 0 && (question < 0 || colon < question) ? uri.substring(0, colon)
                : question > 0 ? uri.substring(0, question) : uri;
        Map<String, String> options = new LinkedHashMap<>();
        if (question > 0) {
            for (String pair : uri.substring(question + 1).split("&")) {
                int eq = pair.indexOf('=');
                if (eq > 0) {
                    options.put(pair.substring(0, eq), pair.substring(eq + 1));
                }
            }
        }
        JsonNode parameters = to != null && to.isObject() ? to.get("parameters") : null;
        if (parameters != null && parameters.isObject()) {
            for (var it = parameters.propertyNames().iterator(); it.hasNext();) {
                String name = it.next();
                if (parameters.get(name).isValueNode()) {
                    options.put(name, parameters.get(name).asString(""));
                }
            }
        }
        ComponentModel model;
        try {
            model = catalog().componentModel(component);
        } catch (Exception e) {
            LOG.debug("Cannot read the catalog model of component {}: its options are left alone", component, e);
            return null;
        }
        if (model == null) {
            return null;
        }
        Set<String> prefixes = headerPrefixes(component, model);
        for (Map.Entry<String, String> option : options.entrySet()) {
            String text = option.getValue();
            int start = text.indexOf("${");
            if (start < 0 || start >= 2 && text.startsWith(":#", start - 2)) {
                continue;
            }
            var known = model.getEndpointParameterOptions().stream()
                    .filter(o -> o.getName().equals(option.getKey()))
                    .findFirst();
            String description = known.map(o -> String.valueOf(o.getDescription()).toLowerCase(Locale.ROOT)).orElse("");
            if (known.isEmpty() || known.get().isSupportSimpleExpression() || description.contains("expression")
                    || description.contains("simple")) {
                continue;
            }
            // the header the producer reads for each message, such as CamelKafkaKey for the key of kafka, or
            // CamelAwsSqsDelaySeconds for the delaySeconds of aws2-sqs (a header only the consumer sets is left alone)
            String header = model.getEndpointHeaders().stream()
                    .filter(h -> !"consumer".equals(h.getLabel()))
                    .map(BaseOptionModel::getName)
                    .filter(h -> h.equalsIgnoreCase(component + "." + option.getKey())
                            || prefixes.stream().anyMatch(p -> h.equalsIgnoreCase(p + option.getKey())))
                    .findFirst()
                    .orElse(null);
            if (header == null) {
                continue;
            }
            String expression = text.indexOf('}', start) > 0 ? text.substring(start, text.indexOf('}', start) + 1) : text;
            return "the option " + option.getKey() + " holds an expression (" + expression + "), but the options of"
                   + " a to: are fixed when the route starts, so it is sent as the text it is - remove the option and"
                   + " set the header " + header + " before this step (setHeader with simple: " + expression
                   + "), which the producer reads for each message";
        }
        return null;
    }

    /**
     * How the headers of a component start: Camel and the scheme with no dashes, with and without its digits
     * (CamelInfluxDB2 for influxdb2, CamelAwsSqs for aws2-sqs), and the start that all its Camel headers share
     * (CamelKubernetes for kubernetes-pods, CamelOpenAI for llm).
     */
    static Set<String> headerPrefixes(String component, ComponentModel model) {
        Set<String> prefixes = new LinkedHashSet<>();
        prefixes.add("Camel" + component.replace("-", ""));
        prefixes.add("Camel" + component.replaceAll("[^A-Za-z]", ""));
        List<String> names = model.getEndpointHeaders().stream()
                .map(BaseOptionModel::getName)
                .filter(n -> n.startsWith("Camel"))
                .toList();
        if (names.size() > 1) {
            String shared = names.get(0);
            for (String name : names) {
                int i = 0;
                while (i < shared.length() && i < name.length() && shared.charAt(i) == name.charAt(i)) {
                    i++;
                }
                shared = shared.substring(0, i);
            }
            // back to where a word starts in every header: CamelAwsS3 and not CamelAwsS3B when they all start with B
            while (shared.length() > "Camel".length() && !atWordStart(names, shared.length())) {
                shared = shared.substring(0, shared.length() - 1);
            }
            if (shared.length() > "Camel".length()) {
                prefixes.add(shared);
            }
        }
        return prefixes;
    }

    private static boolean atWordStart(List<String> names, int index) {
        return names.stream().allMatch(n -> n.length() == index || !Character.isLowerCase(n.charAt(index)));
    }

    /**
     * The first simple expression in the path of the uri (what comes before the options), or null when there is none.
     */
    private String expressionInPath(String uri) {
        if (uri == null) {
            return null;
        }
        int scheme = uri.indexOf(':');
        String component = scheme > 0 ? uri.substring(0, scheme) : null;
        if (component != null && (SCRIPT_PATH.contains(component) || pathTakesAnExpression(component))) {
            return null;
        }
        String head = uri.indexOf('?') > 0 ? uri.substring(0, uri.indexOf('?')) : uri;
        if (PARAMETERS_IN_PATH.equals(component) && head.indexOf('(') > 0) {
            head = head.substring(0, head.indexOf('('));
        }
        int start = head.indexOf("${");
        if (start < 0) {
            return null;
        }
        if (start >= 2 && head.startsWith(":#", start - 2)) {
            return null; // :#${...} is a parameter the component binds per message, not part of the address
        }
        int end = head.indexOf('}', start);
        return end > 0 ? head.substring(start, end + 1) : head.substring(start);
    }

    /**
     * The one component whose path is a script written in another language, so what is in it is not the catalog's to
     * say: language:simple:Hello ${body} is the script, not an address. Everything else is read from the catalog
     * (CAMEL-24918).
     */
    private static final Set<String> SCRIPT_PATH = Set.of("language");

    /**
     * The one component with the parameters of a method in its path, which it evaluates for each message:
     * mybatis-bean:OrderMapper:rename(${header.id}, ${body}). The name of the method is not evaluated, so the path
     * option cannot have supportSimpleExpression in the catalog: toD would leave it alone too.
     */
    private static final String PARAMETERS_IN_PATH = "mybatis-bean";

    /**
     * Whether the component evaluates its path for each message, which its catalog metadata says: an expression is then
     * what the path is for, as in micrometer:counter:orders.${header.region} (CAMEL-24918).
     */
    private boolean pathTakesAnExpression(String component) {
        try {
            ComponentModel model = catalog().componentModel(component);
            if (model == null) {
                return true; // a component the catalog does not know: say nothing rather than the wrong thing
            }
            return model.getEndpointPathOptions().stream().anyMatch(BaseOptionModel::isSupportSimpleExpression);
        } catch (Exception e) {
            LOG.debug("Cannot read the catalog model of component {}: the path is left alone", component, e);
            return true;
        }
    }

    /** Adds an error for every expression node in the tree that has neither expression: nor a language key. */
    void checkRequiredExpressions(JsonNode node, NodePath path, List<Error> errors) {
        if (node == null) {
            return;
        }
        if (node.isArray()) {
            for (int i = 0; i < node.size(); i++) {
                checkRequiredExpressions(node.get(i), path.append(i), errors);
            }
            return;
        }
        if (!node.isObject()) {
            return;
        }
        var fields = node.propertyNames().iterator();
        while (fields.hasNext()) {
            String name = fields.next();
            JsonNode value = node.get(name);
            if ("when".equals(name) && value != null && value.isArray()) {
                // choice: {when: [...]}: each item is an expression node
                for (int i = 0; i < value.size(); i++) {
                    JsonNode item = value.get(i);
                    if (item != null && item.isObject() && !hasExpression(item)) {
                        errors.add(Error.builder()
                                .keyword("required")
                                .instanceLocation(path.append(name).append(i))
                                .messageKey("required")
                                .format(new MessageFormat("{0}"))
                                .arguments("when has no expression: write the language as a key, for example "
                                           + EXPRESSION_EXAMPLES.get("when"))
                                .build());
                    }
                }
            }
            if (EXPRESSION_REQUIRED.contains(name) && (value == null || value.isNull() || value.isObject())
                    && !hasExpression(value)) {
                String example = EXPRESSION_EXAMPLES.getOrDefault(name,
                        name + ": {expression: {simple: {expression: \"...\"}}} or " + name
                                                                        + ": {expression: {constant: {expression: \"...\"}}}");
                errors.add(Error.builder()
                        .keyword("required")
                        .instanceLocation(path.append(name))
                        .messageKey("required")
                        .format(new MessageFormat("{0}"))
                        .arguments(name + " has no expression: write the language as a key, for example " + example)
                        .build());
            }
            checkRequiredExpressions(value, path.append(name), errors);
        }
    }

    private boolean hasExpression(JsonNode value) {
        if (value == null || value.isNull() || !value.isObject()) {
            return true;
        }
        if (value.has("expression")) {
            return true;
        }
        for (String language : languageKeys) {
            if (value.has(language)) {
                return true;
            }
        }
        return false;
    }

    /**
     * Filters noise from {@code oneOf} validation. When a {@code oneOf} has N branches and none match, the validator
     * reports errors from ALL branches — producing dozens of "required property 'X' not found" messages for branches
     * the user never intended. This method keeps only the errors from the branch that matched the user's YAML most
     * closely (deepest structural match) and drops the rest. Public for the validation of other YAML against its
     * schema, such as a Citrus test.
     */
    public static List<Error> filterOneOfNoise(List<Error> errors) {
        if (errors.size() <= 1) {
            return errors;
        }

        List<Error> oneOfMetas = errors.stream()
                .filter(e -> "oneOf".equals(e.getKeyword()))
                .sorted(Comparator.comparingInt(
                        (Error e) -> e.getEvaluationPath().toString().length()).reversed())
                .toList();

        if (oneOfMetas.isEmpty()) {
            return errors;
        }

        Set<Error> toRemove = new LinkedHashSet<>();

        for (Error meta : oneOfMetas) {
            if (toRemove.contains(meta)) {
                continue;
            }

            String prefix = meta.getEvaluationPath().toString();
            String instance = meta.getInstanceLocation().toString();

            Map<String, List<Error>> branches = new LinkedHashMap<>();
            for (Error e : errors) {
                if (toRemove.contains(e) || e == meta) {
                    continue;
                }
                String path = e.getEvaluationPath().toString();
                String location = e.getInstanceLocation().toString();
                if (path.startsWith(prefix + "/")
                        && (location.equals(instance) || location.startsWith(instance + "/"))) {
                    String rest = path.substring(prefix.length() + 1);
                    String branchIndex = rest.contains("/") ? rest.substring(0, rest.indexOf('/')) : rest;
                    branches.computeIfAbsent(branchIndex, k -> new ArrayList<>()).add(e);
                }
            }

            if (branches.isEmpty()) {
                continue;
            }

            // find the best-matching branch using a four-tier priority:
            //   1. only runtime-accepted scalar errors — a matching branch once placeholders/conversions are allowed
            //   2. property-level errors (additionalProperties, enum, pattern, etc.) — "right branch, wrong value/property"
            //   3. type errors only — "wrong branch entirely" (less informative)
            //   4. structural errors only (required, oneOf, not) — wrong-branch noise
            // within the same tier, prefer the deepest instance location
            String bestBranch = null;
            int bestDepth = -1;
            int bestTier = 0;

            for (Map.Entry<String, List<Error>> entry : branches.entrySet()) {
                int tier = entry.getValue().stream().allMatch(YamlValidator::isRuntimeAcceptedScalar)
                        ? 3 : branchTier(entry.getValue());
                int maxDepth = entry.getValue().stream()
                        .mapToInt(e -> e.getInstanceLocation().toString().length())
                        .max().orElse(0);

                if (tier > bestTier) {
                    bestBranch = entry.getKey();
                    bestDepth = maxDepth;
                    bestTier = tier;
                } else if (tier == bestTier && maxDepth > bestDepth) {
                    bestBranch = entry.getKey();
                    bestDepth = maxDepth;
                }
            }

            for (Map.Entry<String, List<Error>> entry : branches.entrySet()) {
                if (!entry.getKey().equals(bestBranch)) {
                    toRemove.addAll(entry.getValue());
                }
            }

            if (bestTier > 0) {
                toRemove.add(meta);
            }
        }

        if (toRemove.isEmpty()) {
            return errors;
        }

        List<Error> result = new ArrayList<>(errors.size() - toRemove.size());
        for (Error e : errors) {
            if (!toRemove.contains(e)) {
                result.add(e);
            }
        }
        return result;
    }

    private static int branchTier(List<Error> branchErrors) {
        boolean hasPropertyLevel = false;
        boolean hasType = false;
        for (Error e : branchErrors) {
            String kw = e.getKeyword();
            if (isPropertyLevelError(kw)) {
                hasPropertyLevel = true;
            } else if ("type".equals(kw)) {
                hasType = true;
            }
        }
        if (hasPropertyLevel) {
            return 2;
        }
        if (hasType) {
            return 1;
        }
        return 0;
    }

    private static boolean isPropertyLevelError(String keyword) {
        return keyword != null
                && ("additionalProperties".equals(keyword)
                        || "enum".equals(keyword)
                        || "pattern".equals(keyword)
                        || "minimum".equals(keyword)
                        || "maximum".equals(keyword)
                        || "minLength".equals(keyword)
                        || "maxLength".equals(keyword)
                        || "format".equals(keyword)
                        || "const".equals(keyword)
                        || "minItems".equals(keyword)
                        || "maxItems".equals(keyword));
    }

    /**
     * Recursively walks the parsed YAML tree looking for the host nodes/wrapper keys of a "pick exactly one" option
     * group, and reports a synthetic error when zero (for a required group) or more than one alternative is present.
     */
    private void checkOneOfCardinality(JsonNode node, NodePath path, List<Error> errors) {
        if (node.isObject()) {
            Iterator<Map.Entry<String, JsonNode>> it = node.properties().iterator();
            while (it.hasNext()) {
                Map.Entry<String, JsonNode> entry = it.next();
                String key = entry.getKey();
                JsonNode value = entry.getValue();
                NodePath childPath = path.append(key);
                if (value.isObject()) {
                    for (Map.Entry<String, Set<String>> hostEntry : FLATTENED_HOSTS.entrySet()) {
                        if (hostEntry.getValue().contains(key)) {
                            reportIfInvalidCardinality(value, oneOfGroups.get(hostEntry.getKey()), childPath, errors);
                        }
                    }
                    if (!FLATTENED_HOSTS.containsKey(key)) {
                        reportIfInvalidCardinality(value, oneOfGroups.get(key), childPath, errors);
                    }
                }
                checkOneOfCardinality(value, childPath, errors);
            }
        } else if (node.isArray()) {
            for (int i = 0; i < node.size(); i++) {
                checkOneOfCardinality(node.get(i), path.append(i), errors);
            }
        }
    }

    private static void reportIfInvalidCardinality(JsonNode container, OneOfGroup group, NodePath path, List<Error> errors) {
        if (group == null) {
            return;
        }
        List<String> found = new ArrayList<>();
        Iterator<String> names = container.propertyNames().iterator();
        while (names.hasNext()) {
            String name = names.next();
            if (group.alternatives().contains(name)) {
                found.add(name);
            }
        }
        if (found.isEmpty() && group.required()) {
            errors.add(Error.builder()
                    .keyword("oneOf")
                    .instanceLocation(path)
                    .message("must have exactly one of " + group.alternatives() + " but found none")
                    .build());
        } else if (found.size() > 1) {
            errors.add(Error.builder()
                    .keyword("oneOf")
                    .instanceLocation(path)
                    .message("must have exactly one of " + group.alternatives() + " but found: " + found)
                    .build());
        }
    }

    /**
     * Builds the "pick exactly one" option groups from the Camel catalog's EIP model metadata - the same metadata the
     * classic (non-canonical) schema's oneOf groups are generated from. Only object-typed options are considered;
     * array-typed options (e.g. "outputs") use "oneOf" to mean "each element is one of these types", not "exactly one
     * of these sibling keys must be present".
     */
    private Map<String, OneOfGroup> loadOneOfGroups() {
        Map<String, OneOfGroup> groups = new HashMap<>();
        CamelCatalog catalog = catalog();
        for (String name : catalog.findModelNames()) {
            EipModel model = catalog.eipModel(name);
            if (model == null) {
                continue;
            }
            for (EipModel.EipOptionModel option : model.getOptions()) {
                List<String> oneOfs = option.getOneOfs();
                // one alternative is nothing to pick from: the input of a route is only a from, and an input key elsewhere,
                // such as in the audit of semantic, is something else
                if (oneOfs != null && oneOfs.size() > 1 && "object".equals(option.getType())) {
                    groups.putIfAbsent(option.getName(), new OneOfGroup(new LinkedHashSet<>(oneOfs), option.isRequired()));
                }
            }
        }
        return groups;
    }

    /**
     * Whether the schema rejected a scalar that the Camel runtime accepts, in which case the error is dropped.
     * <p>
     * Camel's model declares nearly every scalar attribute as a {@code String} field carrying the real type in
     * {@code @Metadata(javaType = ...)}, so that property placeholders can be used and the text is converted when the
     * route starts. The generated schema keeps the real type because tooling (Kaoto forms, TUI completion, catalog
     * docs) relies on it, which makes the schema stricter than the runtime in two ways:
     * <ul>
     * <li>a property placeholder at a typed attribute - the runtime resolves it before converting;</li>
     * <li>a number or boolean at a string-typed attribute (e.g. a {@code duration}) - the runtime converts any scalar
     * to text;</li>
     * <li>a quoted scalar that parses as the expected type (e.g. {@code parallelProcessing: "true"}) - the runtime
     * converts the text.</li>
     * </ul>
     * Everything else stays strict: unknown properties, structure (a map where a list is expected), enums, and strings
     * that do not parse as the expected type.
     * <p>
     * This assumes the runtime defers the conversion for every scalar attribute the schema exposes. The only model
     * attribute that is still converted while deserializing (so a placeholder is never resolved for it) is
     * {@code BeanConstructorDefinition.index}, which is a map key and is not reachable from the schema - see
     * CAMEL-24696 before exposing it.
     */
    static boolean isRuntimeAcceptedScalar(Error error) {
        String keyword = error.getKeyword();
        if (!"type".equals(keyword) && !"enum".equals(keyword)) {
            return false;
        }
        JsonNode instance = error.getInstanceNode();
        if (instance == null) {
            return false;
        }
        if (instance.isString() && hasPropertyPlaceholder(instance.asString())) {
            // the runtime resolves the placeholder before it looks at the value, so neither its type nor its
            // membership of an enumeration can be told from here. A Kamelet template is made of them:
            // fhir-source has fhirVersion: "{{fhirVersion}}" where the schema lists the six versions
            return true;
        }
        if (!"type".equals(keyword)) {
            // what follows is the leniency of a converted scalar, which is about types only
            return false;
        }
        if (instance.isString()) {
            String text = instance.asString("");
            if (isExpectedType(error, "boolean")) {
                return isBooleanText(text);
            }
            if (isExpectedType(error, "integer") || isExpectedType(error, "number")) {
                return isNumberText(text);
            }
            return false;
        }
        // the runtime converts any scalar to text, so a number or boolean is fine wherever a string is expected
        return (instance.isNumber() || instance.isBoolean()) && isExpectedType(error, "string");
    }

    private JsonNode model;
    private Set<String> topLevelEntries = Set.of();
    private Set<String> languageKeys = Set.of();
    private Set<String> stepNames = Set.of();
    private Set<String> resilienceProperties = Set.of();
    private Set<String> redeliveryPolicyProperties = Set.of();

    /** The keys of the file's entries (route, from, beans, rest, onException...), from the schema. */
    Set<String> topLevelEntries() {
        return topLevelEntries;
    }

    /**
     * The keys of the file's entries that are nowhere else an item of a list (route, rest, beans...): not onException
     * or intercept, which are items of a routeConfiguration too; from the schema.
     */
    Set<String> entriesOnly() {
        Set<String> answer = new LinkedHashSet<>(topLevelEntries);
        model.at("/items/definitions/org.apache.camel.model.RouteConfigurationDefinition/properties").propertyNames().iterator()
                .forEachRemaining(answer::remove);
        return answer;
    }

    /** The language keys of an expression (simple, constant, groovy...), from the schema. */
    Set<String> languageKeys() {
        return languageKeys;
    }

    /** The names of the EIP steps, from the schema. */
    Set<String> stepNames() {
        return stepNames;
    }

    /** The options of an EIP as the YAML DSL schema lists them, or empty when the EIP is not known (CAMEL-25372). */
    Set<String> optionsOf(String eip) {
        Set<String> answer = new LinkedHashSet<>();
        for (JsonNode shape : shapesOf(eip)) {
            shape.path("properties").propertyNames().forEach(answer::add);
        }
        return answer;
    }

    /**
     * The type the YAML DSL schema gives an option of an EIP: array, object, string, boolean...; for an option that
     * refers to a definition, the type of the definition; null when the EIP, the option or its type is not known. Three
     * options are named as EIPs too, and their type says which one a key is: doCatch (an array) and doFinally (an
     * object) of doTry, filter (a string) of claimCheck (CAMEL-26874).
     */
    String optionType(String eip, String option) {
        for (JsonNode shape : shapesOf(eip)) {
            JsonNode property = shape.path("properties").path(option);
            if (property.isMissingNode()) {
                continue;
            }
            JsonNode ref = property.path("$ref");
            if (ref.isString() && ref.asString().startsWith("#")) {
                property = model.at(ref.asString().substring(1));
            }
            JsonNode type = property.path("type");
            return type.isString() ? type.asString() : null;
        }
        return null;
    }

    /** The definition of an EIP in the schema, and the shapes of its oneOf; empty when the EIP is not known. */
    private List<JsonNode> shapesOf(String eip) {
        JsonNode ref = model.at("/items/definitions/org.apache.camel.model.ProcessorDefinition/properties/" + eip + "/$ref");
        JsonNode definition = ref.isString() ? model.at(ref.asString().substring(1)) : null;
        if (definition == null || definition.isMissingNode()) {
            return List.of();
        }
        // the definition is an object, or a oneOf of a short form and an object
        List<JsonNode> shapes = new ArrayList<>();
        shapes.add(definition);
        definition.path("oneOf").forEach(shapes::add);
        return shapes;
    }

    /**
     * The options of a kind of error handler (deadLetterChannel: deadLetterUri, redeliveryPolicy...), from the schema;
     * empty for a kind it does not have.
     */
    Set<String> errorHandlerOptions(String kind) {
        Set<String> answer = new LinkedHashSet<>();
        if (model != null) {
            collectKindOptions(model.at("/items/definitions/org.apache.camel.model.ErrorHandlerDefinition"), kind, answer,
                    0);
        }
        return answer;
    }

    /** The kinds are branches of the definition of errorHandler: {required: [kind], properties: {kind: {$ref}}}. */
    private void collectKindOptions(JsonNode node, String kind, Set<String> answer, int depth) {
        if (node == null || node.isMissingNode() || depth > 4) {
            return;
        }
        JsonNode ref = node.path("properties").path(kind).path("$ref");
        if (ref.isString() && ref.asString().startsWith("#")) {
            model.at(ref.asString("").substring(1)).path("properties").propertyNames().forEach(answer::add);
            return;
        }
        for (String composition : new String[] { "anyOf", "oneOf", "allOf" }) {
            node.path(composition).forEach(n -> collectKindOptions(n, kind, answer, depth + 1));
        }
    }

    /** The properties of redeliveryPolicy (maximumRedeliveries, redeliveryDelay...), from the schema. */
    Set<String> redeliveryPolicyProperties() {
        return redeliveryPolicyProperties;
    }

    /** The properties of resilience4jConfiguration, from the schema. */
    Set<String> resilienceProperties() {
        return resilienceProperties;
    }

    /** The property names the schema allows at the definition an additionalProperties error points to. */
    Set<String> knownProperties(String schemaLocation) {
        Set<String> answer = new LinkedHashSet<>();
        if (model == null) {
            return answer;
        }
        int hash = schemaLocation.indexOf('#');
        String pointer = hash >= 0 ? schemaLocation.substring(hash + 1) : schemaLocation;
        if (pointer.endsWith("/additionalProperties")) {
            pointer = pointer.substring(0, pointer.length() - "/additionalProperties".length());
        }
        collectProperties(model.at(pointer), answer, 0);
        return answer;
    }

    /**
     * The hint for a marshal/unmarshal key that is not a data format key: the key spelled as the schema has it
     * (jackson-xml: jacksonXml), the data format named as its artifact or catalog entry (jackson, json-jackson: json
     * with library Jackson), the catalog's suggestions for a word of a name (xml: jacksonXml, fhirXml, groovyXml), the
     * closest key for a typo (jsn: json), and failing all that, what the key is.
     */
    String dataFormatHint(String unknown, String eip, String schemaLocation) {
        Set<String> keys = knownProperties(schemaLocation);
        String hint = DataFormatKeyHints.hint(unknown, keys);
        if (hint != null) {
            return hint;
        }
        List<String> names = catalog().suggestDataFormatNames(unknown, 3);
        List<String> forms = names.stream().map(DataFormatKeyHints::form).distinct().toList();
        if (forms.size() == 1) {
            hint = DataFormatKeyHints.hint(names.get(0), keys);
            return hint != null ? hint : "did you mean '" + forms.get(0) + "'?";
        }
        if (forms.size() > 1) {
            return "did you mean " + String.join(", ", forms.subList(0, forms.size() - 1)) + " or "
                   + forms.get(forms.size() - 1) + "?";
        }
        String closest = closest(unknown, keys);
        if (closest != null) {
            return "did you mean '" + closest + "'?";
        }
        return "the key of " + eip + " is the data format: json, jacksonXml, csv, yaml, jaxb, avro, protobuf...;"
               + " camel catalog dataformat lists them";
    }

    private CamelCatalog catalog() {
        if (catalog == null) {
            catalog = new DefaultCamelCatalog();
        }
        return catalog;
    }

    /**
     * The body types of the catalog (CAMEL-24961). The catalog of an older Camel version has none, so the body types of
     * the validator's own catalog stand in for a model that has none.
     */
    private CatalogBodyTypes bodyTypes() {
        if (bodyTypes == null) {
            bodyTypes = new CatalogBodyTypes(catalog(), otherCatalog ? new DefaultCamelCatalog() : null);
        }
        return bodyTypes;
    }

    private void collectProperties(JsonNode node, Set<String> answer, int depth) {
        if (node == null || node.isMissingNode() || depth > 3) {
            return;
        }
        JsonNode props = node.get("properties");
        if (props != null) {
            props.propertyNames().forEach(answer::add);
        }
        JsonNode ref = node.get("$ref");
        if (ref != null && ref.isString() && ref.asString().startsWith("#")) {
            collectProperties(model.at(ref.asString("").substring(1)), answer, depth + 1);
        }
        for (String composition : new String[] { "anyOf", "oneOf", "allOf" }) {
            JsonNode entries = node.get(composition);
            if (entries != null && entries.isArray()) {
                for (JsonNode entry : entries) {
                    if (!entry.has("not")) {
                        collectProperties(entry, answer, depth + 1);
                    }
                }
            }
        }
    }

    static String closest(String unknown, Set<String> known) {
        String best = null;
        int bestDistance = Integer.MAX_VALUE;
        int threshold = Math.max(2, unknown.length() / 3);
        String u = unknown.toLowerCase(Locale.ROOT);
        for (String k : known) {
            int d = distance(u, k.toLowerCase(Locale.ROOT));
            if (d <= threshold && (d < bestDistance || d == bestDistance && k.length() < best.length())) {
                best = k;
                bestDistance = d;
            }
        }
        if (best == null) {
            // propertyName, headerName, variableName: the schema property is the last word (name)
            for (String k : known) {
                String kl = k.toLowerCase(Locale.ROOT);
                if (kl.length() >= 3 && u.length() > kl.length() && u.endsWith(kl)
                        && (best == null || k.length() > best.length())) {
                    best = k;
                }
            }
        }
        return best;
    }

    static int distance(String a, String b) {
        int[] prev = new int[b.length() + 1];
        int[] cur = new int[b.length() + 1];
        for (int j = 0; j <= b.length(); j++) {
            prev[j] = j;
        }
        for (int i = 1; i <= a.length(); i++) {
            cur[0] = i;
            for (int j = 1; j <= b.length(); j++) {
                int cost = a.charAt(i - 1) == b.charAt(j - 1) ? 0 : 1;
                cur[j] = Math.min(Math.min(cur[j - 1] + 1, prev[j] + 1), prev[j - 1] + cost);
            }
            int[] t = prev;
            prev = cur;
            cur = t;
        }
        return prev[b.length()];
    }

    private static boolean isBooleanText(String text) {
        String s = text.trim();
        return "true".equalsIgnoreCase(s) || "false".equalsIgnoreCase(s);
    }

    private static boolean isNumberText(String text) {
        try {
            Double.parseDouble(text.trim());
            return true;
        } catch (NumberFormatException e) {
            return false;
        }
    }

    private static boolean hasPropertyPlaceholder(String text) {
        int start = text.indexOf("{{");
        return start >= 0 && text.indexOf("}}", start + 2) > start;
    }

    private static boolean isExpectedType(Error error, String type) {
        JsonNode schemaNode = error.getSchemaNode();
        if (schemaNode == null) {
            return false;
        }
        if (schemaNode.isString()) {
            return type.equals(schemaNode.asString(""));
        }
        // "type" may also be declared as an array of accepted types
        if (schemaNode.isArray()) {
            for (JsonNode t : schemaNode) {
                if (type.equals(t.asString(""))) {
                    return true;
                }
            }
        }
        return false;
    }

    private static Error parseError(Exception e) {
        String msg = e.getClass().getName() + ": " + e.getMessage();
        return Error.builder()
                .messageKey("parser")
                .format(new MessageFormat("{0}"))
                .arguments(msg)
                .build();
    }

    public void init() throws Exception {
        String location = canonical ? LOCATION_CANONICAL : LOCATION;
        var model = schemaJson != null
                ? mapper.readTree(schemaJson) : mapper.readTree(YamlValidator.class.getResourceAsStream(location));
        this.model = model;
        this.topLevelEntries = new LinkedHashSet<>();
        model.at("/items/properties").propertyNames().forEach(topLevelEntries::add);
        this.stepNames = new LinkedHashSet<>();
        model.at("/items/definitions/org.apache.camel.model.ProcessorDefinition/properties").propertyNames().iterator()
                .forEachRemaining(stepNames::add);
        this.resilienceProperties = new LinkedHashSet<>();
        model.at("/items/definitions/org.apache.camel.model.Resilience4jConfigurationDefinition/properties").propertyNames()
                .iterator()
                .forEachRemaining(resilienceProperties::add);
        this.redeliveryPolicyProperties = new LinkedHashSet<>();
        model.at("/items/definitions/org.apache.camel.model.RedeliveryPolicyDefinition/properties").propertyNames().iterator()
                .forEachRemaining(redeliveryPolicyProperties::add);
        this.languageKeys = new LinkedHashSet<>();
        model.at("/items/definitions/org.apache.camel.model.language.ExpressionDefinition/properties").propertyNames()
                .iterator()
                .forEachRemaining(languageKeys::add);
        var version = getSpecificationVersion(model).orElse(SpecificationVersion.DRAFT_4);
        // no typeLoose: besides accepting quoted scalars it also accepts a single value where the schema expects a
        // list (steps: written as a map), which the runtime rejects. The scalar leniency the runtime has is done as
        // a filter on the reported errors instead, see isRuntimeAcceptedScalar.
        var config = SchemaRegistryConfig.builder().locale(Locale.ENGLISH).build();

        // Register "deprecated" as a known non-validation keyword to suppress warnings
        Dialect base = getBaseDialect(version);
        Dialect dialect = Dialect.builder(base)
                .keyword(new NonValidationKeyword("deprecated"))
                .build();

        var schemaRegistry = SchemaRegistry.withDefaultDialect(dialect,
                builder -> builder.schemaRegistryConfig(config));

        // Use a proper URI for the schema location to ensure $ref resolution works
        var schemaLocation = SchemaLocation.of(location);
        schema = schemaRegistry.getSchema(schemaLocation, model);
        kameletSchema = schemaRegistry.getSchema(SchemaLocation.of(location + "-kamelet"), kameletModel(model));

        if (canonical) {
            oneOfGroups = loadOneOfGroups();
        }
    }

    private static Dialect getBaseDialect(SpecificationVersion version) {
        return switch (version) {
            case DRAFT_4 -> Dialects.getDraft4();
            case DRAFT_6 -> Dialects.getDraft6();
            case DRAFT_7 -> Dialects.getDraft7();
            case DRAFT_2019_09 -> Dialects.getDraft201909();
            case DRAFT_2020_12 -> Dialects.getDraft202012();
        };
    }

    private static Optional<SpecificationVersion> getSpecificationVersion(JsonNode schemaNode) {
        var schemaField = schemaNode.get("$schema");
        if (schemaField != null && schemaField.isString()) {
            return SpecificationVersion.fromDialectId(schemaField.asString(""));
        }
        return Optional.empty();
    }

}
