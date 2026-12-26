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
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

import org.apache.camel.util.json.JsonArray;
import org.apache.camel.util.json.JsonObject;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.json.JsonMapper;

/**
 * The functions (citrus:randomNumber(5)) and validation matchers (@greaterThan(3)@) of a Citrus test as the catalog
 * tools answer them: camel_catalog_doc name=citrus-test docPage=functions lists the functions,
 * docPage=functions:changeDate gives one, and the same with matchers. The descriptions, modules and argument types come
 * from the function and matcher catalogs of Citrus.
 * <p/>
 * A function or matcher takes its arguments by position, but the catalogs of Citrus 5.2.1 list them by name, so the
 * order of an entry with more than one argument comes from {@link #FUNCTION_ARGUMENTS} and {@link #MATCHER_ARGUMENTS},
 * taken from the configure method of each Citrus class (citrusframework/citrus#2445 asks for the order in the catalog;
 * drop the tables when it has it).
 */
final class CitrusFunctionDocs {

    /** The catalog of the functions of Citrus: description, module and arguments of each, by its name. */
    static final String FUNCTION_CATALOG = "citrus-catalog-aggregate-functions.json";
    /** The catalog of the validation matchers of Citrus, as the one of the functions. */
    static final String MATCHER_CATALOG = "citrus-catalog-aggregate-validation-matcher.json";

    /**
     * The arguments of the functions with more than one, in the order a call takes them. The catalog lists them by
     * name: citrus:changeDate('01.01.2025', '+1d', 'dd.MM.yyyy') is value, offset, dateFormat, which the catalog lists
     * as dateFormat, offset, value.
     */
    static final Map<String, List<String>> FUNCTION_ARGUMENTS = Map.ofEntries(
            Map.entry("changeDate", List.of("value", "offset", "dateFormat")),
            Map.entry("currentDate", List.of("dateFormat", "offset", "timeZone")),
            Map.entry("decodeBase64", List.of("value", "charset")),
            Map.entry("digestAuthHeader",
                    List.of("username", "password", "realm", "noncekey", "method", "uri", "opaque", "algorithm")),
            Map.entry("encodeBase64", List.of("value", "charset")),
            Map.entry("env", List.of("propertyName", "defaultValue")),
            Map.entry("envVar", List.of("propertyName", "defaultValue")),
            Map.entry("jsonPatch", List.of("source", "operations")),
            Map.entry("jsonPath", List.of("source", "expression")),
            Map.entry("randomNumber", List.of("length", "paddingOn")),
            Map.entry("randomNumberGenerator",
                    List.of("decimalPlaces", "minValue", "maxValue", "excludeMin", "excludeMax", "multiple",
                            "formatPattern")),
            Map.entry("randomString", List.of("length", "notationMethod", "includeNumbers", "minNumberOfLetters")),
            Map.entry("readFile", List.of("filePath", "base64", "useCharset")),
            Map.entry("resolveExternalServiceUrl", List.of("serviceName", "namespace")),
            Map.entry("resolveServiceUrl", List.of("serviceName", "servicePort", "secure")),
            Map.entry("serviceClusterIp", List.of("serviceName", "namespace")),
            Map.entry("substring", List.of("value", "beginIndex", "endIndex")),
            Map.entry("substringAfter", List.of("value", "searchString")),
            Map.entry("substringBefore", List.of("value", "searchString")),
            Map.entry("systemProperty", List.of("propertyName", "defaultValue")),
            Map.entry("translate", List.of("value", "regex", "replacement")),
            Map.entry("urlDecode", List.of("value", "charset")),
            Map.entry("urlEncode", List.of("value", "charset")),
            Map.entry("xpath", List.of("source", "expression")));

    /** The arguments of the matchers with more than one, in the order a call takes them. */
    static final Map<String, List<String>> MATCHER_ARGUMENTS = Map.of(
            "assertThat", List.of("value", "expression"),
            "assertj", List.of("value", "expression"),
            "dateRange", List.of("dateFrom", "dateTo", "dateFormat"),
            "isWeekday", List.of("weekday", "dateFormat"));

    /**
     * The arguments the catalogs do not have, with their type and description (citrusframework/citrus#2445):
     * randomNumberGenerator is not a parameterized function, includeNumbers of randomString has no schema property, and
     * allOf, anyOf and not take other matchers.
     */
    static final Map<String, Map<String, String[]>> MISSING_ARGUMENTS = Map.of(
            "randomNumberGenerator", orderedOf(
                    "decimalPlaces", "integer", "The number of decimal places; 0 gives an integer. Default 2.",
                    "minValue", "number", "The lowest number. Default -1000000.",
                    "maxValue", "number", "The highest number. Default 1000000.",
                    "excludeMin", "boolean", "Whether minValue itself is left out. Default false.",
                    "excludeMax", "boolean", "Whether maxValue itself is left out. Default false.",
                    "multiple", "number", "The number is a multiple of this value.",
                    "formatPattern", "string", "The format of the number, such as 000.00."),
            "randomString", orderedOf(
                    "includeNumbers", "boolean", "Whether the string may have digits too. Default false."),
            "allOf", orderedOf(
                    "matchers", "array", "Two or more matchers without their @ signs, such as startsWith('hello')."),
            "anyOf", orderedOf(
                    "matchers", "array", "Two or more matchers without their @ signs, such as startsWith('hello')."),
            "not", orderedOf(
                    "matcher", "string", "One matcher without its @ signs, such as contains('error')."));

    /** How the arguments of an entry go when it is not one value per argument, or an optional one comes first. */
    static final Map<String, String> ARGUMENT_NOTES = Map.of(
            "jsonPatch", "Each operation is three arguments: operation, path and value, so a remove has a value too:"
                         + " citrus:jsonPatch('${body}', 'replace', '$.status', 'shipped', 'remove', '$.note', '').",
            "assertThat", "With one argument it is the expression, which checks the received value; with two, the"
                          + " first is a value to check instead and the second the expression.",
            "assertj", "With one argument it is the expression, which checks the received value; with two, the first"
                       + " is a value to check instead and the second the expression.");

    private static final Set<String> FUNCTION_WORDS = Set.of("functions", "function");
    private static final Set<String> MATCHER_WORDS = Set.of("matchers", "matcher", "validation", "validationmatchers",
            "validationmatcher", "validation-matchers", "validation-matcher");
    /** Words a docPage may have around the name, such as citrus:changeDate or the changeDate function of a test. */
    private static final Set<String> FILLER_WORDS = Set.of("citrus", "test", "the", "a", "of");
    private static final String QUOTE_NOTE
            = "Quote a text argument with single quotes ('dd.MM.yyyy'); a number, true or false, or a test variable"
              + " (${orderId}) needs none.";
    private static final String ARGUMENTS_NOTE
            = "The arguments go by position, separated by commas: write them in this order. " + QUOTE_NOTE
              + " Optional arguments at the end may be left out, but not one in the middle.";
    private static final ObjectMapper JSON = JsonMapper.builderWithJackson2Defaults().build();

    private static volatile JsonNode functionCatalog;
    private static volatile JsonNode matcherCatalog;

    /** Functions or validation matchers. */
    enum Kind {
        FUNCTION("functions", "function"),
        MATCHER("matchers", "matcher");

        private final String page;
        private final String one;

        Kind(String page, String one) {
            this.page = page;
            this.one = one;
        }
    }

    /** A page of the docs: the list of a kind (name null), or one function or matcher. */
    record Page(Kind kind, String name) {
    }

    private CitrusFunctionDocs() {
    }

    /**
     * The page a docPage asks for: functions, functions:changeDate, function changeDate, citrus:changeDate(...),
     * matchers, validation-matchers, matchers:greaterThan, @greaterThan(3)@; null when it is not about functions or
     * matchers.
     *
     * @param text      the docPage
     * @param bareNames whether a name alone (changeDate, greaterThan) counts, when no action or endpoint has it
     */
    static Page page(String text, boolean bareNames) {
        if (text == null || text.isBlank()) {
            return null;
        }
        String t = text.trim();
        if (t.length() > 1 && t.startsWith("@") && t.endsWith("@")) {
            // @greaterThan(3)@, @ignore@
            String name = callName(t.substring(1, t.length() - 1));
            return name.isEmpty() ? new Page(Kind.MATCHER, null) : new Page(Kind.MATCHER, name);
        }
        if (t.toLowerCase(Locale.ROOT).startsWith("citrus:")
                && (t.contains("(") || entry(Kind.FUNCTION, callName(t.substring("citrus:".length()))) != null)) {
            // citrus:randomNumber(5), citrus:randomNumber
            return new Page(Kind.FUNCTION, callName(t.substring("citrus:".length())));
        }
        Kind kind = null;
        List<String> rest = new ArrayList<>();
        for (String w : callName(t).split("[\\s:./]+")) {
            String lower = w.toLowerCase(Locale.ROOT);
            if (FUNCTION_WORDS.contains(lower)) {
                kind = Kind.FUNCTION;
            } else if (MATCHER_WORDS.contains(lower)) {
                kind = Kind.MATCHER;
            } else if (!w.isEmpty() && !FILLER_WORDS.contains(lower)) {
                rest.add(w);
            }
        }
        if (kind != null) {
            return rest.size() > 1
                    ? new Page(kind, String.join(" ", rest)) : new Page(kind, rest.isEmpty() ? null : rest.get(0));
        }
        if (!bareNames || rest.size() != 1) {
            return null;
        }
        String name = rest.get(0);
        if (entry(Kind.FUNCTION, name) != null) {
            return new Page(Kind.FUNCTION, name);
        }
        if (entry(Kind.MATCHER, name) != null) {
            return new Page(Kind.MATCHER, name);
        }
        return null;
    }

    /** The answer for a page: the list of a kind, one entry, or an error with the names there are. */
    static JsonObject doc(Page page) {
        JsonNode catalog = catalog(page.kind());
        if (catalog.isEmpty()) {
            return CatalogDocs.error("The " + page.kind().one + " catalog of Citrus " + CitrusTestChecks.version()
                                     + " could not be loaded");
        }
        if (page.name() == null) {
            return list(page.kind());
        }
        JsonNode entry = entry(page.kind(), page.name());
        if (entry == null) {
            JsonObject err = CatalogDocs.error("Citrus " + CitrusTestChecks.version() + " has no " + page.kind().one
                                               + " '" + page.name() + "'");
            err.put(page.kind().page, new JsonArray(names(page.kind())));
            Kind other = page.kind() == Kind.FUNCTION ? Kind.MATCHER : Kind.FUNCTION;
            if (entry(other, page.name()) != null) {
                err.put("hint", page.name() + " is a " + other.one + ": docPage=" + other.page + ":" + page.name());
            } else {
                err.put("hint", "docPage=" + page.kind().page + " lists them with a description");
            }
            return err;
        }
        return one(page.kind(), entry);
    }

    /** The names of the functions or matchers of the catalog, sorted. */
    static List<String> names(Kind kind) {
        List<String> answer = new ArrayList<>();
        catalog(kind).propertyNames().forEach(answer::add);
        answer.sort(String.CASE_INSENSITIVE_ORDER);
        return answer;
    }

    /** The entry of a function or matcher by its name (any case), or null. */
    static JsonNode entry(Kind kind, String name) {
        JsonNode catalog = catalog(kind);
        JsonNode e = catalog.get(name);
        if (e != null) {
            return e;
        }
        for (String n : catalog.propertyNames()) {
            if (n.equalsIgnoreCase(name)) {
                return catalog.get(n);
            }
        }
        return null;
    }

    /**
     * The arguments of a function or matcher in the order a call takes them: name, then type and description, from the
     * catalog, the order tables and the arguments the catalog lacks.
     */
    static Map<String, String[]> arguments(Kind kind, JsonNode entry) {
        String name = entry.path("name").asString("");
        JsonNode props = entry.path("propertiesSchema").path("properties");
        Map<String, String[]> missing = MISSING_ARGUMENTS.getOrDefault(name, Map.of());
        List<String> order = (kind == Kind.FUNCTION ? FUNCTION_ARGUMENTS : MATCHER_ARGUMENTS).get(name);
        if (order == null) {
            order = new ArrayList<>();
            props.propertyNames().forEach(order::add);
            order.addAll(missing.keySet());
        }
        Map<String, String[]> answer = new LinkedHashMap<>();
        for (String arg : order) {
            JsonNode p = props.get(arg);
            if (p != null) {
                answer.put(arg, new String[] { p.path("type").asString("string"), describe(p) });
            } else if (missing.containsKey(arg)) {
                answer.put(arg, missing.get(arg));
            }
        }
        return answer;
    }

    /** How a call of the function or matcher is written: citrus:changeDate(value, offset, dateFormat). */
    static String call(Kind kind, String name, Map<String, String[]> arguments) {
        List<String> args = new ArrayList<>();
        for (Map.Entry<String, String[]> a : arguments.entrySet()) {
            args.add("array".equals(a.getValue()[0]) ? a.getKey() + "..." : a.getKey());
        }
        String list = String.join(", ", args);
        if (kind == Kind.FUNCTION) {
            return "citrus:" + name + "(" + list + ")";
        }
        return "ignore".equals(name) ? "@ignore@" : "@" + name + "(" + list + ")@";
    }

    private static JsonObject list(Kind kind) {
        JsonObject answer = new JsonObject();
        answer.put("kind", CitrusTestDocs.NAME);
        answer.put("page", kind.page);
        answer.put("description", usage(kind));
        JsonArray entries = new JsonArray();
        for (String name : names(kind)) {
            JsonNode entry = entry(kind, name);
            JsonObject o = new JsonObject();
            o.put("name", name);
            o.put("call", call(kind, name, arguments(kind, entry)));
            o.put("description", entry.path("description").asString(""));
            String module = entry.path("module").asString("");
            if (!module.isEmpty() && !"citrus-base".equals(module)) {
                o.put("module", module);
            }
            entries.add(o);
        }
        answer.put(kind.page, entries);
        answer.put("docHint", "docPage=" + kind.page + ":<name> gives the arguments of one, such as " + kind.page + ":"
                              + (kind == Kind.FUNCTION ? "changeDate" : "dateRange"));
        answer.put("moduleNote", "The ones without a module are in citrus-base. camel test run has the modules of the"
                                 + " endpoints and actions the test uses; one of another module may need it on a"
                                 + " # deps: line at the top of the test (org.citrusframework:<module>)");
        return answer;
    }

    private static JsonObject one(Kind kind, JsonNode entry) {
        String name = entry.path("name").asString("");
        Map<String, String[]> args = arguments(kind, entry);
        Set<String> required = requiredOf(entry);
        JsonObject answer = new JsonObject();
        answer.put("kind", CitrusTestDocs.NAME);
        answer.put(kind.one, name);
        answer.put("description", entry.path("description").asString(""));
        answer.put("module", entry.path("module").asString(""));
        answer.put("call", call(kind, name, args));
        JsonArray list = new JsonArray();
        for (Map.Entry<String, String[]> a : args.entrySet()) {
            JsonObject o = new JsonObject();
            o.put("name", a.getKey());
            o.put("type", a.getValue()[0]);
            o.put("required", required.contains(a.getKey()));
            if (!a.getValue()[1].isEmpty()) {
                o.put("description", a.getValue()[1]);
            }
            list.add(o);
        }
        answer.put("arguments", list);
        if (!args.isEmpty()) {
            answer.put("argumentsNote", ARGUMENT_NOTES.containsKey(name)
                    ? ARGUMENT_NOTES.get(name) + " " + QUOTE_NOTE : ARGUMENTS_NOTE);
        }
        answer.put("usage", usage(kind));
        return answer;
    }

    private static String usage(Kind kind) {
        if (kind == Kind.FUNCTION) {
            return "A function computes a value where the test has one: the value of a variable, a body, a header,"
                   + " a key of an action. It is written citrus:<name>(<arguments>), such as value:"
                   + " \"citrus:randomNumber(5)\" of a variable.";
        }
        return "A validation matcher checks a value of a received message instead of an exact value: in the body, a"
               + " header or the expected value of a JSON path or XPath, written @<name>(<arguments>)@, such as"
               + " \"@greaterThan(3)@\" or \"@ignore@\" for a value that is not checked.";
    }

    private static Set<String> requiredOf(JsonNode entry) {
        Set<String> answer = new HashSet<>();
        for (JsonNode r : entry.path("propertiesSchema").path("required")) {
            answer.add(r.asString(""));
        }
        String name = entry.path("name").asString("");
        if (Set.of("allOf", "anyOf", "not").contains(name)) {
            answer.addAll(MISSING_ARGUMENTS.get(name).keySet());
        }
        return answer;
    }

    /** The description with the values it takes and its default. */
    private static String describe(JsonNode p) {
        StringBuilder sb = new StringBuilder(p.path("description").asString("").strip());
        JsonNode e = p.get("enum");
        if (e != null && e.isArray()) {
            List<String> values = new ArrayList<>();
            e.forEach(v -> values.add(v.asString("")));
            sb.append(sb.isEmpty() ? "" : " ").append("One of ").append(String.join(", ", values)).append('.');
        }
        JsonNode def = p.get("default");
        if (def != null && !def.isNull()) {
            sb.append(sb.isEmpty() ? "" : " ").append("Default ").append(def.asString("")).append('.');
        }
        return sb.toString();
    }

    /** The name of a call without its arguments: randomNumber(5) gives randomNumber. */
    private static String callName(String text) {
        int i = text.indexOf('(');
        return (i >= 0 ? text.substring(0, i) : text).trim();
    }

    private static JsonNode catalog(Kind kind) {
        JsonNode c = kind == Kind.FUNCTION ? functionCatalog : matcherCatalog;
        if (c == null) {
            try {
                c = JSON.readTree(CitrusTestChecks.read(CitrusTestChecks.version(),
                        kind == Kind.FUNCTION ? FUNCTION_CATALOG : MATCHER_CATALOG));
            } catch (Exception e) {
                // without it, there are no answers about functions or matchers
                c = JSON.createObjectNode();
            }
            if (kind == Kind.FUNCTION) {
                functionCatalog = c;
            } else {
                matcherCatalog = c;
            }
        }
        return c;
    }

    /** A map in the order of its entries, from name, type and description triples. */
    private static Map<String, String[]> orderedOf(String... triples) {
        Map<String, String[]> answer = new LinkedHashMap<>();
        for (int i = 0; i + 2 < triples.length; i += 3) {
            answer.put(triples[i], new String[] { triples[i + 1], triples[i + 2] });
        }
        return answer;
    }
}
