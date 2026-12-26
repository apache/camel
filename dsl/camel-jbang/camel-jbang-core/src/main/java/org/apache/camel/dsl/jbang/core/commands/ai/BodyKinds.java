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
package org.apache.camel.dsl.jbang.core.commands.ai;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import org.w3c.dom.Document;
import org.w3c.dom.Element;
import org.w3c.dom.Node;
import org.w3c.dom.NodeList;

/**
 * What the body text of an evaluation is (JSON, XML, CSV, YAML, or a List or Map as Groovy or Java prints it), and one
 * rule for each kind and what reads it: a language that reads data (simple, groovy), JSON (jsonpath), or XML (xpath,
 * xquery), and the data format of camel_eval_dataformat. camel_eval_expression and camel_eval_dataformat use the same
 * check, so a body is told alike by both tools and for every language (CAMEL-28806).
 * <p>
 * The tools take the body as text, and a model often passed text that the language does not read: CSV lines read as
 * fields (${body[amount]} 17 times in a row), XML read by groovy, or a List of Maps printed by Groovy ([[id:1,
 * amount:100]]), for which the language's own answer, "unmarshal it first (unmarshal: json)", is wrong: no data format
 * reads that text (local-model benchmark, q4q to q4s, Dec 2026, about 120 calls).
 */
final class BodyKinds {

    /** The kinds of body text that have a rule. */
    enum Kind {
        JSON,
        XML,
        CSV,
        YAML,
        /** A List or a Map as Groovy or Java prints it: [[id:1, amount:100]] or [{id=1, amount=100}]. */
        PRINTED
    }

    /** What reads the body. */
    enum Reader {
        /** A language that reads the fields of data, a Map or a List: simple, groovy. */
        DATA,
        /** A language that reads JSON text: jsonpath, jq. */
        JSON,
        /** A language that reads XML text: xpath, xquery. */
        XML
    }

    /** The languages whose expressions read the fields of a body that is data, a Map or a List, and not of text. */
    static final Set<String> READS_DATA = Set.of("simple", "groovy", "mvel", "spel", "js", "javascript", "python",
            "java", "joor", "jactl", "ognl");

    private static final Map<String, Reader> READERS = Map.of(
            "jsonpath", Reader.JSON, "jq", Reader.JSON,
            "xpath", Reader.XML, "xquery", Reader.XML, "xtokenize", Reader.XML);

    /** The data formats by what they unmarshal; the others read binary or a format of their own. */
    private static final Map<String, Kind> DATA_FORMATS = Map.ofEntries(
            Map.entry("jackson", Kind.JSON), Map.entry("json", Kind.JSON), Map.entry("gson", Kind.JSON),
            Map.entry("jsonb", Kind.JSON), Map.entry("fastjson", Kind.JSON), Map.entry("johnzon", Kind.JSON),
            Map.entry("jacksonXml", Kind.XML), Map.entry("jaxb", Kind.XML), Map.entry("groovyXml", Kind.XML),
            Map.entry("xstream", Kind.XML), Map.entry("csv", Kind.CSV), Map.entry("bindyCsv", Kind.CSV),
            Map.entry("univocityCsv", Kind.CSV), Map.entry("snakeYaml", Kind.YAML), Map.entry("yaml", Kind.YAML));

    /** The data format a route unmarshals each kind with. */
    private static final Map<Kind, String> UNMARSHAL = Map.of(
            Kind.JSON, "json", Kind.XML, "jacksonXml", Kind.CSV, "csv", Kind.YAML, "yaml");

    // [[id:1, ... or [id:1, ... (Groovy), [{id=1, ... or {id=1, ... (Java): a key and : or = after the opening
    private static final Pattern PRINTED = Pattern.compile("^[\\[{]\\s*[\\[{]?\\s*['\"]?[\\w.-]+['\"]?\\s*[:=]");

    // a line of YAML: a key and a colon, or an item of a list
    private static final Pattern YAML_LINE = Pattern.compile("^\\s*(?:---|-(?:\\s.*)?|[\\w.-]+:(?:\\s.*)?)$");

    // the language's own answer that the body is text to unmarshal first, as json for text that starts with [ or {
    private static final Pattern UNMARSHAL_ADVICE
            = Pattern.compile("\\s*\\(the body is (?:empty )?text \\(a String\\)(?:[^()]|\\([^()]*\\))*unmarshal it first"
                              + "(?:[^()]|\\([^()]*\\))*\\)");

    private static final int MAX_NAMES = 10;

    private BodyKinds() {
    }

    /** The kind of the body text, or null for none of them (plain text, or no body). */
    static Kind of(String body) {
        String text = body != null ? body.strip() : "";
        if (text.isEmpty()) {
            return null;
        }
        char first = text.charAt(0);
        if (first == '{' || first == '[') {
            if (ExpressionEvaluator.jsonData(text) != null) {
                return Kind.JSON;
            }
            return PRINTED.matcher(text).find() ? Kind.PRINTED : null;
        }
        if (first == '<') {
            return XmlPaths.parse(text) != null ? Kind.XML : null;
        }
        if (looksLikeCsv(text)) {
            return Kind.CSV;
        }
        List<String> lines = text.lines().filter(l -> !l.isBlank() && !l.stripLeading().startsWith("#")).toList();
        return lines.size() > 1 && lines.stream().allMatch(l -> YAML_LINE.matcher(l).matches()) ? Kind.YAML : null;
    }

    /** What reads the body for the language, or null for a language that reads neither. */
    static Reader reader(String language) {
        return READS_DATA.contains(language) ? Reader.DATA : READERS.get(language);
    }

    /**
     * Whether the text is lines of values with the same separator (a comma, a semicolon or a tab) between them: at
     * least two on a single line, or the same number on each of several lines.
     */
    static boolean looksLikeCsv(String body) {
        String text = body != null ? body.strip() : "";
        // JSON, a List or Map as Java or Groovy prints it, or XML: not CSV
        if (text.isEmpty() || "{[<".indexOf(text.charAt(0)) >= 0) {
            return false;
        }
        List<String> lines = text.lines().filter(l -> !l.isBlank()).toList();
        for (char separator : new char[] { ',', ';', '\t' }) {
            long first = separators(lines.get(0), separator);
            if (first == 0 || lines.size() == 1 && first < 2) {
                continue;
            }
            if (lines.stream().allMatch(l -> separators(l, separator) == first)) {
                return true;
            }
        }
        return false;
    }

    private static long separators(String line, char separator) {
        return line.chars().filter(c -> c == separator).count();
    }

    /**
     * That the body is text the language does not read, and how a route reads it: one rule for each kind and reader.
     * Null when the language reads it (JSON for a language that reads data is evaluated again on the parsed body
     * instead), or the kind or the reader is not known.
     */
    static String readerNote(String language, String expression, String body) {
        Reader reader = reader(language);
        Kind kind = of(body);
        if (reader == null || kind == null
                || reader == Reader.DATA && (expression == null || !expression.contains("body"))) {
            return null;
        }
        return switch (reader) {
            case DATA -> switch (kind) {
                case CSV -> "the body is CSV text, not data: in a route, unmarshal: csv gives a List of rows, each a List"
                            + " of values, and with useMaps: true and the column names (the header option, or"
                            + " captureHeaderRecord: true when the first line has them) a Map per row, whose fields a"
                            + " split over the rows reads by column name; camel_eval_dataformat with dataFormat csv shows"
                            + " what the unmarshal gives for this body";
                case XML -> "the body is XML text, not data: read it with language xpath, or in a route unmarshal:"
                            + " jacksonXml gives a Map (camel_eval_dataformat with dataFormat jacksonXml shows it)";
                case YAML -> "the body is YAML text, not data: in a route, unmarshal: yaml gives a Map or a List; or pass"
                             + " the body as JSON text, which this tool parses as a route has it after unmarshal: json";
                case PRINTED -> printedNote(body);
                case JSON -> null;
            };
            case JSON -> kind == Kind.JSON
                    ? null : language + " reads JSON, and the body is " + described(kind) + ": "
                             + (kind == Kind.XML ? "read it with xpath"
                                     : kind == Kind.PRINTED ? "pass it as JSON text"
                                     : "unmarshal: " + UNMARSHAL.get(kind)
                                       + " in a route, then read it with simple or groovy");
            case XML -> kind == Kind.XML
                    ? null : language + " reads XML, and the body is " + described(kind) + ": "
                             + (kind == Kind.JSON
                                     ? "read it with jsonpath, or with simple or groovy, which this"
                                       + " tool runs on the JSON parsed as after unmarshal: json"
                                     : kind == Kind.PRINTED
                                             ? "pass it as JSON text, and read it with"
                                               + " jsonpath, simple or groovy"
                                     : "unmarshal: " + UNMARSHAL.get(kind)
                                       + " in a route, then read it with simple or groovy");
        };
    }

    /** The kind in a few words. */
    private static String described(Kind kind) {
        return switch (kind) {
            case JSON -> "JSON";
            case XML -> "XML";
            case CSV -> "CSV text";
            case YAML -> "YAML text";
            case PRINTED -> "a List or Map as Groovy or Java prints it, not JSON";
        };
    }

    private static String printedNote(String body) {
        String text = body.strip();
        String what = text.startsWith("[[") || text.startsWith("[{") ? "List of Maps"
                : text.startsWith("[") && text.indexOf(':') > 0 ? "Map" : text.startsWith("{") ? "Map" : "List";
        return "the body is a " + what + " as Groovy or Java prints it, which is not JSON, and no data format reads"
               + " it: pass the body as JSON text (" + (what.startsWith("List") ? "[{\"id\": 1}, {\"id\": 2}]" : "{\"id\": 1}")
               + "), which this tool parses as a route has it after unmarshal: json";
    }

    /**
     * The error without the language's own answer that the body is text to unmarshal first, when the body is of a kind
     * the note says how to read: for text that starts with [ it says json, which is wrong for a List printed by Groovy,
     * and the note says it right (q4s connect-sftp-transfer step 2: 635 characters of error and note together).
     */
    static String withoutUnmarshalAdvice(String error, String body) {
        Kind kind = of(body);
        if (error == null || kind == null || kind == Kind.JSON) {
            return error;
        }
        return UNMARSHAL_ADVICE.matcher(error).replaceFirst("");
    }

    /** The error without the language's own answer that the body is text to unmarshal first. */
    static String withoutUnmarshalAdvice(String error) {
        return error != null ? UNMARSHAL_ADVICE.matcher(error).replaceFirst("") : null;
    }

    /**
     * That the data format reads another kind of text than the body is, for an unmarshal: json on XML or CSV text, and
     * so on. Null when it matches, or the kind of either is not known.
     */
    static String dataFormatNote(String dataFormat, boolean marshal, String body) {
        Kind reads = dataFormat != null ? DATA_FORMATS.get(dataFormat) : null;
        Kind kind = of(body);
        if (marshal || reads == null || kind == null || kind == reads) {
            return null;
        }
        return dataFormat + " unmarshals " + described(reads) + ", and the body is " + described(kind) + ": "
               + (kind == Kind.PRINTED
                       ? "pass it as JSON text, and unmarshal it with json"
                       : "unmarshal it with " + UNMARSHAL.get(kind));
    }

    /**
     * What the body has, for an evaluation that gave nothing: the keys of a JSON object (of the elements of an array),
     * the root element of XML and its namespace, the lines and columns of CSV. Null for a body of no known kind.
     *
     * @param expression the expression, which says whether an XPath has a step that needs a prefix, or null
     */
    static String facts(String language, String expression, String body) {
        Kind kind = of(body);
        if (kind == null) {
            return null;
        }
        return switch (kind) {
            case JSON -> jsonFacts(ExpressionEvaluator.jsonData(body));
            case XML -> xmlFacts(language, expression, XmlPaths.parse(body.strip()));
            case CSV -> csvFacts(body);
            case YAML -> "the body is YAML text";
            case PRINTED -> printedNote(body);
        };
    }

    private static String jsonFacts(Object data) {
        if (data instanceof Map<?, ?> map) {
            return "the body is a JSON object with the keys " + names(map.keySet());
        }
        List<?> list = (List<?>) data;
        String size = "the body is a JSON array of " + list.size() + (list.size() == 1 ? " element" : " elements");
        if (!list.isEmpty() && list.get(0) instanceof Map<?, ?> first) {
            return size + ", each an object with the keys " + names(first.keySet())
                   + " (read one with an index: [0])";
        }
        return size;
    }

    private static String xmlFacts(String language, String expression, Document doc) {
        Element root = doc != null ? doc.getDocumentElement() : null;
        if (root == null) {
            return null;
        }
        List<String> children = new ArrayList<>();
        NodeList list = root.getChildNodes();
        for (int i = 0; i < list.getLength() && children.size() < MAX_NAMES; i++) {
            Node n = list.item(i);
            if (n.getNodeType() == Node.ELEMENT_NODE && !children.contains(n.getNodeName())) {
                children.add(n.getNodeName());
            }
        }
        String ns = root.getNamespaceURI();
        return "the body is XML with the root element " + root.getNodeName()
               + (ns != null ? " in the namespace " + ns + namespaceHint(language, expression, root.getPrefix(), ns) : "")
               + (children.isEmpty() ? "" : ", whose child elements are " + String.join(", ", children));
    }

    /**
     * How the language binds a prefix to the namespace of the elements. Not for an XPath whose element steps all have a
     * prefix, or that has none, such as @sku: an attribute without a prefix is in no namespace (CAMEL-28886).
     */
    private static String namespaceHint(String language, String expression, String prefix, String ns) {
        String p = prefix != null ? prefix : "p";
        if ("xquery".equals(language)) {
            return " (declare namespace " + p + "='" + ns + "'; in the query binds the prefix " + p
                   + ", which every step needs)";
        }
        return "xpath".equals(language) && (expression == null || hasUnprefixedStep(expression))
                ? " (every step of an XPath needs a prefix for it)" : "";
    }

    // a quoted literal of an XPath, and a name in it: not after @ (an attribute), $ (a variable), or one : (a prefix),
    // but after :: (an axis)
    private static final Pattern XPATH_LITERAL = Pattern.compile("'[^']*'|\"[^\"]*\"");
    private static final Pattern XPATH_NAME = Pattern.compile("(?<![@$\\w.-])(?<!(?<!:):)[A-Za-z_][\\w.-]*(?![\\w.-])");
    private static final Set<String> XPATH_OPERATORS = Set.of("and", "or", "div", "mod");

    /**
     * Whether the XPath has an element step without a prefix: a name that is not an attribute, a prefix, a function, an
     * axis, a variable or an operator.
     */
    static boolean hasUnprefixedStep(String expression) {
        String text = XPATH_LITERAL.matcher(expression).replaceAll("''");
        Matcher m = XPATH_NAME.matcher(text);
        while (m.find()) {
            String rest = text.substring(m.end()).stripLeading();
            if (!rest.startsWith("(") && !rest.startsWith(":") && !XPATH_OPERATORS.contains(m.group())) {
                return true;
            }
        }
        return false;
    }

    private static String csvFacts(String body) {
        List<String> lines = body.strip().lines().filter(l -> !l.isBlank()).toList();
        String line = lines.get(0);
        char separator = separators(line, ',') > 0 ? ',' : separators(line, ';') > 0 ? ';' : '\t';
        return "the body is CSV text: " + lines.size() + (lines.size() == 1 ? " line" : " lines") + " of "
               + (separators(line, separator) + 1) + " values";
    }

    private static String names(Iterable<?> keys) {
        List<String> names = new ArrayList<>();
        for (Object k : keys) {
            if (names.size() == MAX_NAMES) {
                names.add("...");
                break;
            }
            names.add(String.valueOf(k));
        }
        return String.join(", ", names);
    }

    // a field read from the body as a whole: body.orderId, body[orderId], body['orderId']
    private static final Pattern BODY_FIELD = Pattern.compile("\\bbody(?:\\.|\\[\\s*['\"]?)([A-Za-z_]\\w*)");

    /**
     * That the body is a JSON array and the expression reads a field of its elements as if it were one object: Groovy
     * then gives the field of each element as a List (body.orderId is [ORD-1001]), and simple fails. In the benchmark
     * (q4r transform-order-mapping step 2) a body of one order in an array gave each field as a List of one, and the
     * model tried 8 options the language does not have to unwrap it. Null otherwise.
     */
    static String arrayNote(String language, String expression, String body) {
        if (reader(language) != Reader.DATA || expression == null
                || !(ExpressionEvaluator.jsonData(body) instanceof List<?> list)
                || list.isEmpty() || !(list.get(0) instanceof Map<?, ?> first)) {
            return null;
        }
        Matcher m = BODY_FIELD.matcher(expression);
        while (m.find()) {
            String field = m.group(1);
            if (first.containsKey(field)) {
                return "the body is a JSON array of " + list.size() + (list.size() == 1 ? " element" : " elements")
                       + ", not one object: body." + field + " reads " + field + " of each element"
                       + ("groovy".equals(language) ? " and gives a List" : "") + "; body[0]." + field
                       + " reads the first, and a split over the body gives one element at a time";
            }
        }
        return null;
    }
}
