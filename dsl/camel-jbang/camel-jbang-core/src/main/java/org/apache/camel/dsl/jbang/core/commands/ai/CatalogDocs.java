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

import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.function.Function;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import org.apache.camel.catalog.CamelCatalog;
import org.apache.camel.catalog.DefaultCamelCatalog;
import org.apache.camel.catalog.EndpointValidationResult;
import org.apache.camel.catalog.impl.EditDistanceSuggestionStrategy;
import org.apache.camel.dsl.jbang.assist.KameletDefinitions;
import org.apache.camel.dsl.jbang.run.catalog.KameletCatalogHelper;
import org.apache.camel.dsl.jbang.run.catalog.KameletDataTypeModel;
import org.apache.camel.dsl.jbang.run.catalog.KameletModel;
import org.apache.camel.tooling.model.ApiReferenceModel;
import org.apache.camel.tooling.model.BaseModel;
import org.apache.camel.tooling.model.BaseOptionModel;
import org.apache.camel.tooling.model.BodyTypeModel;
import org.apache.camel.tooling.model.ComponentModel;
import org.apache.camel.tooling.model.DataFormatModel;
import org.apache.camel.tooling.model.DocSectionParser;
import org.apache.camel.tooling.model.DocSectionParser.Section;
import org.apache.camel.tooling.model.DstWorldModel;
import org.apache.camel.tooling.model.EipModel;
import org.apache.camel.tooling.model.JsonMapper;
import org.apache.camel.tooling.model.LanguageModel;
import org.apache.camel.tooling.model.PojoBeanModel;
import org.apache.camel.tooling.model.TransformerModel;
import org.apache.camel.util.ArtifactUtils;
import org.apache.camel.util.json.JsonArray;
import org.apache.camel.util.json.JsonObject;
import org.apache.camel.util.json.Jsoner;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * The catalog documentation an AI agent authoring an integration asks for: a component, data format, language or EIP
 * with its options, the rules of an endpoint URI spelled out, the simple language's syntax, functions and operators, an
 * endpoint URI checked against the catalog, and the Java API a route author's code touches (Exchange, Message,
 * CamelContext, ...) with the variables a script language binds. Written for what a small model gets wrong most (a path
 * option as a query parameter, an operator inside a placeholder, a bean name used as a Groovy variable), and shared by
 * the {@code camel_catalog_doc} tool of every Camel MCP server.
 */
public final class CatalogDocs {

    private static final Logger LOG = LoggerFactory.getLogger(CatalogDocs.class);

    /** The sub-pages of a language's documentation (simple has functions, operators, ognl and advanced). */
    private static final List<String> LANGUAGE_DOC_PAGES = List.of("functions", "operators", "ognl", "advanced");

    /** What the fake worlds of a component are, and what to do with them (CAMEL-27257). */
    static final String DST_WORLDS_HINT = "the fake worlds of camel-test-dst for the consumer of this component: a"
                                          + " deterministic simulation test runs the real consumer under a seeded"
                                          + " virtual-time scheduler against the fake, which injects the faults, and"
                                          + " checks the invariants; run a test with mvn test -Dtest=<test> in the"
                                          + " component, replay a failing seed with -Ddst.seed=<seed>, and to test"
                                          + " another case extend the world or copy it (the guide Writing a fake world"
                                          + " of camel_catalog_doc name=test-dst)";

    static final String BODY_TYPES_HINT = "the body with the default options: consumerOut is what a from: gives the"
                                          + " route, consumerReply what it can reply with, producerIn what a to: can"
                                          + " send, producerOut the body after the to: (and so on for marshal, unmarshal"
                                          + " and expression); for an EIP, eipIn what it needs, eipOut the body after it"
                                          + " and eipSteps what its own steps start with; a side not listed is not known";

    /**
     * The rules a small model gets wrong most: functions live inside the placeholder, operators between placeholders.
     * Sent with the simple language result so an answer's examples follow the same shape as the catalog's.
     */
    public static final String SIMPLE_SYNTAX = "Values and functions go inside ${...}: ${body}, ${header.name},"
                                               + " ${exchangeProperty.name}, ${variable.name}, ${random(1,10)},"
                                               + " ${date:now:yyyy-MM-dd}. Operators go BETWEEN placeholders, with spaces,"
                                               + " never inside one: ${header.foo} == 'bar', ${header.user} ?: 'Guest',"
                                               + " ${header.n} > 5 && ${body} != null, ${header.a} == 'x' ? 'yes' : 'no'."
                                               + " Text literals are in single quotes; text outside ${...} is kept as is:"
                                               + " Hello ${header.name}. Nesting works: ${header.${header.key}}.";

    private CatalogDocs() {
    }

    /** The docPage argument of camel_catalog_doc; the MCP server describes it the same way. */
    public static final String DOC_PAGE_DESC
            = "Returned as text: a section title from sections (e.g. SSL support), a sub-page from docPages (e.g. main),"
              + " or for simple: functions, operators, ognl, advanced; for name=citrus-test: an action such as"
              + " http:sendRequest, endpoints, configuration, functions or matchers (functions:changeDate gives one)";
    /** The optionsFilter argument of camel_catalog_doc. */
    public static final String OPTIONS_FILTER_DESC
            = "Words to match in option names or descriptions, comma-separated (logStackTrace,maximumRedeliveries),"
              + " all matches in full; for an EIP its elements' options too (nestedOptions)";
    /** The limit argument of camel_catalog_doc. */
    public static final String OPTIONS_LIMIT_DESC
            = "Options of a component listed in full (default 20, the rest by name; all with optionsFilter)";

    /** The names the YAML DSL and its users give a data format, and the catalog artifact each is (CAMEL-24898). */
    static final Map<String, String> YAML_DATAFORMAT_NAMES = Map.ofEntries(
            Map.entry("json", "jackson"), Map.entry("json-jackson", "jackson"), Map.entry("jsonjackson", "jackson"),
            Map.entry("json-gson", "gson"), Map.entry("json-fastjson", "fastjson"), Map.entry("json-jsonb", "jsonb"),
            Map.entry("yaml", "snakeYaml"), Map.entry("snakeyaml", "snakeYaml"), Map.entry("yaml-snakeyaml", "snakeYaml"),
            Map.entry("avro-jackson", "avroJackson"), Map.entry("avrojackson", "avroJackson"),
            Map.entry("protobuf-jackson", "protobufJackson"), Map.entry("protobufjackson", "protobufJackson"),
            Map.entry("xml", "jacksonXml"), Map.entry("jackson-xml", "jacksonXml"), Map.entry("jacksonxml", "jacksonXml"));

    /** The YAML DSL shape of the data formats whose key is not the artifact name. */
    static final Map<String, String> YAML_DATAFORMAT_SHAPES = Map.ofEntries(
            Map.entry("jackson", "json: {library: Jackson}"), Map.entry("gson", "json: {library: Gson}"),
            Map.entry("fastjson", "json: {library: Fastjson}"), Map.entry("jsonb", "json: {library: Jsonb}"),
            Map.entry("snakeYaml", "yaml: {library: SnakeYAML}"),
            Map.entry("avroJackson", "avro: {library: Jackson}"), Map.entry("avro", "avro: {library: ApacheAvro}"),
            Map.entry("protobufJackson", "protobuf: {library: Jackson}"),
            Map.entry("protobuf", "protobuf: {library: GoogleProtobuf}"));

    /** How much of a component's documentation prose is carried in the answer by default (CAMEL-25040). */
    static final int DOC_EXCERPT_BUDGET = 1400;
    /**
     * The same for a language or a data format (CAMEL-25235). More than a component's, because a component says most of
     * what it does through its options and these say it in prose: the semantic language's named questions, their type,
     * instructions, criteria and threshold are not options at all.
     */
    static final int DOC_EXCERPT_BUDGET_PROSE = 3600;

    /** The java type of an expression option of an EIP other than its main expression: handled, completionPredicate. */
    private static final String EXPRESSION_SUB_ELEMENT = "org.apache.camel.model.ExpressionSubElementDefinition";

    /**
     * The java type of a list of key/value properties. Today only the namespace option of xpath, xquery and xtokenize
     * has it; any other option of that type gets the generic key/value form.
     */
    private static final String PROPERTY_LIST = "java.util.List<org.apache.camel.model.PropertyDefinition>";

    private static final Pattern XREF = Pattern.compile("xref:[^\\[]*\\[([^]]*)]");
    /** An id in the heading of a section: [[_old_id]]. */
    private static final Pattern HEADING_ID = Pattern.compile("\\[\\[([^\\[\\]]+)]]");
    private static final Pattern INTERNAL_REF = Pattern.compile("<<[^,>]*,([^>]*)>>");

    /**
     * The prose of a component's documentation page, trimmed to a budget, or null when the page has none.
     * <p/>
     * The option list says what can be set, and nothing else: syntax that is not an option is invisible in it. The
     * {@code sql} component is the clearest case -- that a named parameter is written {@code :#name} appears nowhere in
     * its options, only in its page, which an author who does not already know the answer has no reason to ask for
     * (CAMEL-25040). So the page's own prose comes along, from its first section, which is where a component page
     * explains its URI and the essentials.
     * <p/>
     * Left out: the title and attribute header, the Maven dependency stanza, and the {@code include::} directives that
     * pull in the generated option tables, which the answer already carries as options. A cross-reference is reduced to
     * the words it links, so the excerpt reads as text rather than as AsciiDoc.
     */
    static String docExcerpt(String asciiDoc, int budget) {
        if (asciiDoc == null || asciiDoc.isBlank()) {
            return null;
        }
        StringBuilder sb = new StringBuilder();
        boolean started = false;
        boolean fenced = false;
        for (String line : asciiDoc.split("\n", -1)) {
            String trimmed = line.strip();
            if (!started) {
                // the page's own header, its intro and the dependency stanza come before the first section, and the
                // description and Maven coordinates of the answer already say what they say
                started = trimmed.startsWith("== ");
                if (!started) {
                    continue;
                }
            }
            if (trimmed.startsWith("include::") || trimmed.startsWith("ifdef::") || trimmed.startsWith("endif::")
                    || trimmed.startsWith("ifndef::")) {
                continue;
            }
            if (!fenced && trimmed.startsWith("//")) {
                // an asciidoc line comment, such as the "// language options: START" markers around a generated table
                continue;
            }
            if (trimmed.startsWith("----")) {
                fenced = !fenced;
            } else if (!fenced) {
                // asciidoc decoration that carries nothing on its own
                if (trimmed.equals("====") || trimmed.equals("|===") || trimmed.startsWith("[tabs]")
                        || trimmed.startsWith("[width=") || trimmed.startsWith("[cols=")
                        || trimmed.startsWith("[source,") || trimmed.startsWith("[NOTE]")
                        || trimmed.startsWith("[TIP]") || trimmed.startsWith("[IMPORTANT]")
                        || trimmed.startsWith("[WARNING]") || trimmed.startsWith("[CAUTION]")
                        || (trimmed.startsWith(":") && trimmed.indexOf(':', 1) > 0)) {
                    continue;
                }
            }
            String text = XREF.matcher(line).replaceAll("$1");
            text = INTERNAL_REF.matcher(text).replaceAll("$1");
            if (sb.length() + text.length() + 1 > budget) {
                break;
            }
            sb.append(text).append('\n');
        }
        String answer = sb.toString().strip();
        return answer.isEmpty() ? null : answer;
    }

    /**
     * The documentation of a catalog artifact, or the check of an endpoint URI when {@code endpoint} is given.
     *
     * @param  catalog        the catalog of the Camel version to answer for
     * @param  name           the artifact name (kafka, json-jackson, simple, choice); ignored when endpoint is given
     * @param  endpoint       an endpoint URI to validate instead of documenting an artifact
     * @param  kind           component, dataformat, language, eip, bean or api; null to detect
     * @param  optionsFilter  keyword to match in option names, descriptions and groups, or several separated by comma
     *                        (each term that matches nothing is said in unmatchedTerms); also picks the simple
     *                        functions and operators to list in full, and the exchange properties of an EIP (by name
     *                        and description). When no option of a component matches, its message headers are searched;
     *                        when no function of simple matches, the file: functions; when nothing matches, the answer
     *                        says where an option or header of that name is
     * @param  includeOptions which options to list: {@code common} (the default; without the deprecated and advanced
     *                        ones), {@code required}, {@code all} or {@code false}; {@code true} is {@code common}. A
     *                        filter searches all options
     * @param  includeHeaders whether to list the message headers of a component (name, constant, type, group)
     * @param  includeDoc     whether to add the full AsciiDoc page
     * @param  docPage        a language doc sub-page (simple: functions, operators, ognl, advanced) to return as text
     * @return                the JSON result, an {@code error} object when nothing matches
     */
    public static JsonObject catalogDoc(
            CamelCatalog catalog, String name, String endpoint, String kind, String optionsFilter,
            String includeOptions, boolean includeHeaders, boolean includeDoc, String docPage) {
        return catalogDoc(catalog, name, endpoint, kind, optionsFilter, includeOptions, includeHeaders, includeDoc,
                docPage, -1);
    }

    /**
     * The same, with how many options of a component are listed in full: a negative limit is the default, which is
     * {@link #DEFAULT_OPTIONS_LIMIT} without a filter and all the matches with one. The answer is cut at
     * {@link #MAX_ANSWER_LENGTH} characters, with a marker that says so (CAMEL-25541).
     */
    public static JsonObject catalogDoc(
            CamelCatalog catalog, String name, String endpoint, String kind, String optionsFilter,
            String includeOptions, boolean includeHeaders, boolean includeDoc, String docPage, int limit) {
        return catalogDoc(catalog, name, endpoint, kind, optionsFilter, includeOptions, includeHeaders, includeDoc,
                docPage, limit, null);
    }

    /**
     * The same, with the Kamelets of the catalog of a version, such as the one the project runs with
     * (camel.jbang.kameletsVersion, CAMEL-27762); null for the one of the Camel CLI.
     */
    public static JsonObject catalogDoc(
            CamelCatalog catalog, String name, String endpoint, String kind, String optionsFilter,
            String includeOptions, boolean includeHeaders, boolean includeDoc, String docPage, int limit,
            String kameletsVersion) {
        String filter = filterTerms(optionsFilter);
        JsonObject answer = answer(catalog, name, endpoint, kind, filter, includeOptions, includeHeaders, includeDoc,
                docPage, limit, kameletsVersion);
        if (kind != null && !kind.isBlank() && (endpoint == null || endpoint.isBlank()) && notFound(answer)) {
            // the name is of another kind: in the local-model benchmark (qwen4, Dec 2026) a model asked for the Rest
            // DSL with kind=bean 15 times, and each answer said only that there is no such bean
            JsonObject anyKind = answer(catalog, name, null, null, filter, includeOptions, includeHeaders, includeDoc,
                    docPage, limit, kameletsVersion);
            if (!anyKind.containsKey("error")) {
                anyKind.put("kindNote", name.trim() + " is not of kind " + kind.trim() + ": this is the answer for it without"
                                        + " kind.");
                answer = anyKind;
            }
        }
        if ((kind == null || kind.isBlank() || "bean".equalsIgnoreCase(kind.trim()))
                && (endpoint == null || endpoint.isBlank()) && notFound(answer)) {
            libraryClass(catalog, name, answer);
        }
        if (endpoint == null || endpoint.isBlank()) {
            putChoice(answer, name);
        }
        if (name != null && "citrus".equalsIgnoreCase(name.trim()) && !CitrusTestDocs.NAME.equals(answer.getString("kind"))) {
            // the citrus component is for routes; a model that wants to write a Citrus test asks for it too
            answer.put("citrusTest", CitrusTestDocs.HINT);
        }
        if (several(filter) && (endpoint == null || endpoint.isBlank()) && (docPage == null || docPage.isBlank())
                && !answer.containsKey("error")) {
            putUnmatchedTerms(catalog, name, kind, filter, includeOptions, limit, kameletsVersion, answer);
            if (splitTerms(optionsFilter).size() > MAX_FILTER_TERMS) {
                answer.put("filterNote", "only the first " + MAX_FILTER_TERMS + " terms of optionsFilter are searched");
            }
        }
        return capAnswer(answer);
    }

    /** The most terms of one optionsFilter that are searched (CAMEL-25632). */
    static final int MAX_FILTER_TERMS = 30;

    /**
     * The optionsFilter as the answer matches it: as it is when it has no comma, else its terms joined by comma. A
     * model checked each option it meant to write with a call of its own, and ran out of tool calls before it wrote the
     * route: 17 lookups on onException in one step of the local-model benchmark (CAMEL-25632). So the filter takes
     * several terms, separated by comma, each trimmed (also of the brackets and quotes of a list written as text), in
     * lower case and without duplicates, up to {@link #MAX_FILTER_TERMS}. Null when there is no filter.
     */
    static String filterTerms(String optionsFilter) {
        if (optionsFilter == null || optionsFilter.isBlank()) {
            return null;
        }
        if (optionsFilter.indexOf(',') < 0) {
            return optionsFilter;
        }
        List<String> terms = splitTerms(optionsFilter);
        return terms.isEmpty() ? null : String.join(",", terms.subList(0, Math.min(terms.size(), MAX_FILTER_TERMS)));
    }

    /** The spaces, brackets and quotes around a term of a filter: [a, "b"] is a and b. */
    private static final Pattern TERM_DECORATION = Pattern.compile("^[\\s\\[\"']+|[\\s\\]\"']+$");

    private static List<String> splitTerms(String optionsFilter) {
        Set<String> terms = new LinkedHashSet<>();
        for (String part : optionsFilter.split(",")) {
            String term = TERM_DECORATION.matcher(part).replaceAll("").toLowerCase(Locale.ROOT);
            if (!term.isEmpty()) {
                terms.add(term);
            }
        }
        return new ArrayList<>(terms);
    }

    /** Whether a filter, as {@link #filterTerms(String)} returns it, has several terms. */
    private static boolean several(String filter) {
        return filter != null && filter.indexOf(',') >= 0;
    }

    /** Whether the text, in lower case, contains the filter, or one of its terms when it has several. */
    private static boolean containsTerm(String lowerText, String filter) {
        if (!several(filter)) {
            return lowerText.contains(filter);
        }
        for (String term : filter.split(",")) {
            if (lowerText.contains(term)) {
                return true;
            }
        }
        return false;
    }

    /**
     * The terms of a filter of several that match no option, each with what the answer for that term alone says
     * instead: the message header it names, where an option of that name is, or the closest options. The answer for all
     * the terms lists what they match; what one term matches nothing would be lost in it (CAMEL-25632).
     */
    private static void putUnmatchedTerms(
            CamelCatalog catalog, String name, String kind, String filter, String includeOptions, int limit,
            String kameletsVersion, JsonObject answer) {
        JsonArray unmatched = new JsonArray();
        for (String term : filter.split(",")) {
            JsonObject one = answer(catalog, name, null, kind, term, includeOptions, false, false, null, limit,
                    kameletsVersion);
            boolean headersOnly = one.getIntegerOrDefault("matchedOptions", -1) == 0
                    && one.getIntegerOrDefault("matchedHeaders", 0) > 0;
            if (!headersOnly && !matchedNothing(one)) {
                continue;
            }
            JsonObject entry = new JsonObject();
            entry.put("term", term);
            for (String key : List.of("note", "headers", "headerNames", "closestOptions", "elsewhere")) {
                if (one.containsKey(key)) {
                    entry.put(key, one.get(key));
                }
            }
            unmatched.add(entry);
        }
        if (!unmatched.isEmpty()) {
            answer.put("unmatchedTerms", unmatched);
            answer.put("unmatchedHint", "the terms of optionsFilter that match no option here, each with what it is"
                                        + " instead (a message header, an option elsewhere) or the closest options");
        }
    }

    private static JsonObject answer(
            CamelCatalog catalog, String name, String endpoint, String kind, String optionsFilter,
            String includeOptions, boolean includeHeaders, boolean includeDoc, String docPage, int limit,
            String kameletsVersion) {
        // the Kamelet catalog is only looked up where Kamelets are needed: loading a release (and downloading it when
        // it is not in the local Maven repository) does not slow down the docs of a component or an endpoint check
        if (endpoint != null && !endpoint.isBlank()) {
            return validateEndpoint(catalog, endpoint.trim());
        }
        if (name == null || name.isBlank()) {
            return error("'name' or 'endpoint' parameter is required");
        }
        name = name.trim();
        String suffixKind = kindOfSuffix(name);
        if (suffixKind != null && (kind == null || kind.equals(suffixKind))) {
            // a page name of the catalog (wireTap-eip, jackson-dataformat) names the artifact too
            name = name.substring(0, name.length() - suffixKind.length() - 1);
            kind = suffixKind;
        }
        if (normalizeName(name).startsWith("restdsl") && (kind == null || "eip".equals(kind))) {
            // the Rest DSL pages of the user manual (rest-dsl, rest-dsl-binding, Rest DSL): the rest EIP has them
            name = "rest";
            kind = "eip";
        }
        String page = docPage != null ? docPage.trim().toLowerCase(Locale.ROOT) : null;
        if ("kamelet".equals(kind) && !KameletDefinitions.catalog(kameletsVersion).containsKey(name)
                && ("kamelet".equals(name) || page != null)) {
            // the kamelet component's own docs, such as how to write a Kamelet (docPage=custom): a model asks for
            // them with kind=kamelet, which is the kind of the catalog's Kamelets
            kind = null;
            name = "kamelet";
        }
        String lowerFilter = optionsFilter != null && !optionsFilter.isBlank() ? optionsFilter.toLowerCase() : null;
        OptionScope scope = OptionScope.parse(includeOptions);
        if (scope == null) {
            return error("includeOptions must be common, required, all, true or false, got: " + includeOptions);
        }
        // the Citrus YAML test DSL, which is not in the Camel catalog: name=citrus-test (or citrus test yaml), or an
        // action with kind=citrus-test (q4f benchmark, Dec 2026: a model asked for it this way and found nothing)
        boolean citrusKind = kind != null && (CitrusTestDocs.NAME.equalsIgnoreCase(kind) || "citrus".equalsIgnoreCase(kind)
                || CitrusTestDocs.isCitrusTest(kind));
        if (CitrusTestDocs.isCitrusTest(name) || citrusKind) {
            String action = docPage != null && !docPage.isBlank() ? docPage
                    : citrusKind && !CitrusTestDocs.isCitrusTest(name) && !"citrus".equalsIgnoreCase(name) ? name : null;
            return CitrusTestDocs.doc(action, scope == OptionScope.ALL);
        }

        if (kind == null || "component".equals(kind)) {
            ComponentModel cm = catalog.componentModel(name);
            if (cm == null) {
                String exact = ignoringCase(catalog.findComponentNames(), name);
                cm = exact != null ? catalog.componentModel(exact) : null;
            }
            if (cm != null) {
                // smtp, imap and pop3 are documented on the mail page, named after the artifact
                String docName = componentDocName(catalog, cm);
                String adoc = docName != null ? catalog.asciiDoc(docName + "-component") : null;
                List<JsonObject> pages = componentDocPages(docName, adoc);
                List<Section> sections = docSections(adoc);
                // the sections of the sub-pages too (kafka-security, kafka-commits), each with its sub-page: a big
                // page split into sub-pages keeps its sections (CAMEL-28900)
                Map<Section, String> subSections = subPageSections(catalog, docName, pages);
                List<Section> all = new ArrayList<>(sections);
                all.addAll(subSections.keySet());
                // the component answer lists the sections of its page, and those of the sub-pages that match the
                // filter, so a filter such as commit still finds the sections of kafka-commits
                List<Section> listed = new ArrayList<>(sections);
                if (lowerFilter != null) {
                    subSections.keySet().stream().filter(s -> containsTerm(s.own().toLowerCase(Locale.ROOT), lowerFilter))
                            .forEach(listed::add);
                }
                ComponentAnswer how = new ComponentAnswer(catalog, lowerFilter, limit, listed);
                if (page != null && !page.isEmpty()) {
                    // a sub-page the component page links to, such as how to write a custom Kamelet
                    String sub = pages.stream().anyMatch(p -> page.equals(p.getString("page")))
                            ? catalog.asciiDoc(docName + "-" + page) : null;
                    if (sub != null) {
                        return componentDoc(cm, how, OptionScope.NONE, false, sub, null, pages);
                    }
                    // else a section of the page or of a sub-page, by its title (CAMEL-25541)
                    Section section = findSection(all, page);
                    if (section == null && "citrus".equals(cm.getScheme()) && CitrusTestDocs.isAction(docPage)) {
                        // an action of a Citrus test (http:sendRequest), which the component page does not have
                        return CitrusTestDocs.doc(docPage, scope == OptionScope.ALL);
                    }
                    if (section == null) {
                        JsonObject err = error("No doc page or section '" + page + "' for component " + name);
                        err.put("docPages", new JsonArray(pages));
                        err.put("sections", sectionTitles(all, lowerFilter));
                        return err;
                    }
                    JsonObject answer = componentDoc(cm, how, OptionScope.NONE, false, section.text(), null, List.of());
                    answer.put("section", section.title());
                    if (subSections.containsKey(section)) {
                        answer.put("page", subSections.get(section));
                    }
                    answer.remove("sections");
                    answer.remove("sectionsHint");
                    answer.remove("moreSections");
                    return answer;
                }
                // the whole page when it was asked for, else its first section, which the options cannot say
                return componentDoc(cm, how, scope, includeHeaders, includeDoc ? adoc : null,
                        includeDoc ? null : docExcerpt(adoc, DOC_EXCERPT_BUDGET), pages);
            }
            JsonObject group = mainOptionsGroup(catalog, name);
            if (group != null) {
                // resilience4j, health, metrics: not a component but a group of camel.<name>.* main options
                return group;
            }
            if (kind != null) {
                return notFound("Component", name,
                        withNearSpelling(name, catalog.suggestComponentNames(name, 5), catalog.findComponentNames()));
            }
        }
        if (kind == null || "dataformat".equals(kind)) {
            // the YAML DSL names a data format by its key and library (json + Jackson), the catalog by artifact
            // (jackson): both are answered, with the YAML shape in the answer (CAMEL-24898)
            String artifact = YAML_DATAFORMAT_NAMES.getOrDefault(name.toLowerCase(), name);
            DataFormatModel dm = catalog.dataFormatModel(artifact);
            String anyCase = dm == null ? ignoringCase(catalog.findDataFormatNames(), artifact) : null;
            if (anyCase != null) {
                artifact = anyCase;
                dm = catalog.dataFormatModel(artifact);
            }
            if (dm != null) {
                String adoc = catalog.asciiDoc(artifact + "-dataformat");
                JsonObject result = dataFormatDoc(dm, lowerFilter, scope, includeDoc ? adoc : null,
                        includeDoc ? null : docExcerpt(adoc, DOC_EXCERPT_BUDGET_PROSE));
                String shape = YAML_DATAFORMAT_SHAPES.get(artifact);
                if (shape != null) {
                    result.put("yaml", "marshal: {" + shape + "} or unmarshal: {" + shape + "}"
                                       + " (the YAML DSL key with its library, not the artifact name " + artifact + ")");
                }
                putElsewhere(catalog, result, lowerFilter);
                return result;
            }
            if (kind != null) {
                return notFound("Data format", name,
                        withNearSpelling(name, catalog.suggestDataFormatNames(name, 5), catalog.findDataFormatNames()));
            }
        }
        if (kind == null || "language".equals(kind)) {
            LanguageModel lm = catalog.languageModel(name);
            String anyCase = lm == null ? ignoringCase(catalog.findLanguageNames(), name) : null;
            if (anyCase != null) {
                name = anyCase;
                lm = catalog.languageModel(name);
            }
            if (lm != null) {
                String doc = null;
                String sectionTitle = null;
                if (page != null && !page.isEmpty()) {
                    doc = catalog.asciiDoc(name + "-" + page);
                    if (doc == null) {
                        // a section of the page or of one of its sub-pages, by its title (CAMEL-25541)
                        List<Section> sections = new ArrayList<>(docSections(catalog.asciiDoc(name + "-language")));
                        for (String sub : languageDocPages(catalog, name)) {
                            sections.addAll(docSections(catalog.asciiDoc(name + "-" + sub)));
                        }
                        Section section = findSection(sections, page);
                        if (section == null) {
                            JsonObject err = error("No doc page or section '" + page + "' for language " + name);
                            err.put("docPages", new JsonArray(languageDocPages(catalog, name)));
                            err.put("sections", sectionTitles(sections, lowerFilter));
                            return err;
                        }
                        doc = section.text();
                        sectionTitle = section.title();
                    }
                } else if (includeDoc) {
                    doc = catalog.asciiDoc(name + "-language");
                }
                boolean docPageOnly = page != null && !page.isEmpty();
                // the start of the page unless the whole of it, or one of its sub-pages, was asked for
                String excerpt = docPageOnly || includeDoc
                        ? null : docExcerpt(catalog.asciiDoc(name + "-language"), DOC_EXCERPT_BUDGET_PROSE);
                // simple includes the file: functions, which are in the catalog entry of the file language
                LanguageModel included = "simple".equals(lm.getName()) ? catalog.languageModel("file") : null;
                JsonObject answer = languageDoc(lm, lowerFilter, scope, doc, languageDocPages(catalog, name), docPageOnly,
                        excerpt, included);
                if (sectionTitle != null) {
                    answer.put("section", sectionTitle);
                }
                putElsewhere(catalog, answer, lowerFilter);
                return answer;
            }
            if (kind != null) {
                return notFound("Language", name,
                        withNearSpelling(name, catalog.suggestLanguageNames(name, 5), catalog.findLanguageNames()));
            }
        }
        if (kind == null || "eip".equals(kind)) {
            EipModel em = catalog.eipModel(name);
            String anyCase = em == null ? ignoringCase(catalog.findModelNames(), name) : null;
            if (anyCase != null) {
                em = catalog.eipModel(anyCase);
            }
            if (em != null) {
                if (page != null && !page.isEmpty()) {
                    return eipSection(catalog, em, page, lowerFilter);
                }
                return eipDoc(catalog, em, lowerFilter, scope, includeDoc, null);
            }
            if (BEANS_ENTRY.equalsIgnoreCase(name)) {
                JsonObject beans = beansDoc(catalog, lowerFilter, scope, includeDoc);
                if (beans != null) {
                    return beans;
                }
            }
            EipModel app = appModel(catalog, name);
            if (app != null) {
                return eipDoc(catalog, app, lowerFilter, scope, includeDoc, null);
            }
            if (kind != null) {
                // an alias (fan-out, dedup, rate-limit) or the whole title names the EIP as well
                JsonObject byTerm = eipByTerm(catalog, name, lowerFilter, scope, includeDoc);
                if (byTerm != null) {
                    return byTerm;
                }
                return withErrorHandling(notFound("EIP", name,
                        withNearSpelling(name, catalog.suggestEipNames(name, 5), catalog.findModelNames())), name);
            }
        }
        if (kind == null || "api".equals(kind)) {
            // the API of a core class (Exchange, AggregationStrategy) before the beans: an exact card name is more
            // specific than a bean implementing the interface, which the card lists anyway
            JsonObject api = apiDoc(catalog, name, kind != null);
            if (api != null) {
                return api;
            }
        }
        if (kind == null || "bean".equals(kind)) {
            PojoBeanModel bm = catalog.pojoBeanModel(name);
            if (bm == null) {
                // by class name or interface: the first match
                List<PojoBeanModel> beans = findBeans(catalog, name);
                if (!beans.isEmpty() && (kind != null || name.contains(".") || name.endsWith("Strategy")
                        || name.endsWith("Repository") || name.endsWith("Policy"))) {
                    bm = beans.get(0);
                    name = bm.getName();
                }
            }
            if (bm != null) {
                return beanDoc(catalog, bm, name);
            }
            if (kind != null) {
                return notFound("Bean", name, findBeans(catalog, name).stream().map(PojoBeanModel::getName).limit(5).toList());
            }
        }
        if (kind == null || "kamelet".equals(kind)) {
            Map<String, KameletDefinitions.Definition> kamelets = KameletDefinitions.catalog(kameletsVersion);
            KameletDefinitions.Definition def = kamelets.get(name);
            if (def != null) {
                return kameletDoc(def, catalog);
            }
            if (kind != null) {
                if (kamelets.isEmpty()) {
                    return kameletCatalogNotLoaded(kameletsVersion);
                }
                JsonObject err = notFound("Kamelet", name, KameletDefinitions.suggest(name, kamelets.keySet(), 5));
                String version = KameletDefinitions.catalogVersion(kameletsVersion);
                if (version != null) {
                    // which release was looked at: a Kamelet of a newer one needs camel.jbang.kameletsVersion
                    err.put("kameletsVersion", version);
                }
                // a Kamelet of the project is not in the catalog: how to write one
                err.put("guide", AuthoringTools.KAMELET_GUIDE);
                return err;
            }
        }
        JsonObject group = mainOptionsGroup(catalog, name);
        if (group != null) {
            return group;
        }
        // nothing has the exact name: an EIP alias such as fan-out or dedup is the last thing the name can be
        JsonObject eip = eipByTerm(catalog, name, lowerFilter, scope, includeDoc);
        if (eip != null) {
            return eip;
        }
        List<String> suggestions = new ArrayList<>(catalog.suggestComponentNames(name, 5));
        suggestions.addAll(catalog.suggestDataFormatNames(name, 3));
        suggestions.addAll(catalog.suggestLanguageNames(name, 3));
        suggestions.addAll(catalog.suggestEipNames(name, 3));
        suggestions.addAll(findBeans(catalog, name).stream().map(PojoBeanModel::getName).limit(3).toList());
        suggestions.addAll(KameletDefinitions.suggest(name, KameletDefinitions.catalog(kameletsVersion).keySet(), 3));
        List<String> names = new ArrayList<>(catalog.findComponentNames());
        names.addAll(catalog.findDataFormatNames());
        names.addAll(catalog.findLanguageNames());
        names.addAll(catalog.findModelNames());
        suggestions = withNearSpelling(name, suggestions, names);
        JsonObject answer = withErrorHandling(notFound("Artifact", name, suggestions), name);
        if (kind == null && KameletDefinitions.catalog(kameletsVersion).isEmpty()) {
            // the name may be a Kamelet that could not be looked up
            answer.put("note", kameletCatalogNotLoaded(kameletsVersion).getString("error"));
        }
        if (name.toLowerCase(Locale.ROOT).contains("kamelet")) {
            // kamelet-custom, custom-kamelet: how to write one
            answer.put("guide", AuthoringTools.KAMELET_GUIDE);
        }
        return answer;
    }

    /** The words a model asks with when it wants the redelivery of the error handler, which no EIP is named after. */
    private static final Set<String> ERROR_HANDLING_TERMS = Set.of(
            "retry", "retries", "retrying", "redeliver", "redelivery", "redeliveries", "backoff");

    /**
     * The error handler entries for a not-found term that asks for retrying (CAMEL-25541): retry used to resolve to
     * optimisticLockRetryPolicy, an option of the aggregate EIP, by a word of its title. The error handler entries come
     * first in the suggestions, with how redelivery is written.
     */
    private static JsonObject withErrorHandling(JsonObject notFound, String term) {
        if (!ERROR_HANDLING_TERMS.contains(term.trim().toLowerCase(Locale.ROOT))) {
            return notFound;
        }
        List<String> suggestions = new ArrayList<>(List.of("errorHandler", "onException", "redeliveryPolicy"));
        Object others = notFound.get("suggestions");
        if (others instanceof JsonArray arr) {
            for (Object o : arr) {
                if (!suggestions.contains(String.valueOf(o))) {
                    suggestions.add(String.valueOf(o));
                }
            }
        }
        notFound.put("suggestions", new JsonArray(suggestions));
        notFound.put("errorHandling", "retrying a failed step is redelivery, configured on the error handler: "
                                      + "errorHandler: {defaultErrorHandler: {redeliveryPolicy: {maximumRedeliveries: 3,"
                                      + " redeliveryDelay: 1000}}} for all routes, or onException with redeliveryPolicy"
                                      + " for one exception; camel_catalog_doc name=redeliveryPolicy lists the options");
        return notFound;
    }

    /** The kind a page name of the catalog ends with (kafka-component, wireTap-eip), or null. */
    private static String kindOfSuffix(String name) {
        String lower = name.toLowerCase(Locale.ROOT);
        for (String kind : List.of("component", "dataformat", "language", "eip")) {
            if (lower.endsWith("-" + kind) && lower.length() > kind.length() + 1) {
                return kind;
            }
        }
        return null;
    }

    /** The name of the list that equals the given one ignoring case (wiretap for wireTap), or null. */
    private static String ignoringCase(List<String> names, String name) {
        if (names == null) {
            return null;
        }
        for (String n : names) {
            if (n.equalsIgnoreCase(name)) {
                return n;
            }
        }
        return null;
    }

    private static JsonObject kameletMatch(KameletDefinitions.Definition def) {
        JsonObject o = summary("kamelet", def.name(), def.title() != null ? def.title() : def.name(),
                def.description(), null);
        if (def.type() != null) {
            o.put("type", def.type());
        }
        if (def.supportLevel() != null) {
            o.put("supportLevel", def.supportLevel());
        }
        o.put("uri", "kamelet:" + def.name());
        return o;
    }

    /** The Kamelets of the catalog by name, of one type when given. */
    private static JsonObject listKamelets(int max, String kameletsVersion, String type) {
        List<KameletDefinitions.Definition> all = KameletDefinitions.catalog(kameletsVersion).values().stream()
                .filter(d -> type == null || type.equalsIgnoreCase(d.type()))
                .sorted((a, b) -> a.name().compareToIgnoreCase(b.name()))
                .toList();
        JsonObject result = new JsonObject();
        result.put("total", all.size());
        JsonArray matches = new JsonArray();
        all.stream().limit(max).forEach(d -> matches.add(kameletMatch(d)));
        result.put("matches", matches);
        String version = KameletDefinitions.catalogVersion(kameletsVersion);
        if (version != null) {
            result.put("kameletsVersion", version);
        }
        return result;
    }

    /**
     * As {@link #listKamelets}, from the index in the camel-kamelets JAR; null when there is none. A term keeps the
     * Kamelets as {@link #kameletsMatching} does with the catalog, so the answer is the same offline.
     */
    private static JsonObject listKameletsFromIndex(int max, String kameletsVersion, String type, String term) {
        String version = KameletDefinitions.catalogVersion(kameletsVersion);
        List<KameletModel> index = KameletCatalogHelper.loadIndex(version);
        return index != null ? listKameletsFromIndex(index, max, version, type, term) : null;
    }

    static JsonObject listKameletsFromIndex(
            List<KameletModel> index, int max, String version, String type, String term) {
        List<KameletModel> sorted = index.stream()
                .filter(k -> type == null || type.equalsIgnoreCase(k.type))
                .sorted((a, b) -> a.name.compareToIgnoreCase(b.name))
                .toList();
        List<KameletModel> all = sorted;
        if (term != null) {
            List<List<KameletModel>> found
                    = kameletsMatching(sorted, k -> k.name, k -> k.description, term.toLowerCase(Locale.ROOT));
            all = new ArrayList<>(found.get(0));
            all.addAll(found.get(1));
        }
        JsonObject result = new JsonObject();
        result.put("total", all.size());
        JsonArray matches = new JsonArray();
        all.stream().limit(max).forEach(k -> {
            JsonObject o = summary("kamelet", k.name, k.name, k.description, null);
            if (k.type != null) {
                o.put("type", k.type);
            }
            if (k.supportLevel != null) {
                o.put("supportLevel", k.supportLevel);
            }
            o.put("uri", "kamelet:" + k.name);
            matches.add(o);
        });
        result.put("matches", matches);
        result.put("kameletsVersion", version);
        return result;
    }

    private static JsonObject kameletCatalogNotLoaded(String kameletsVersion) {
        String version = KameletDefinitions.catalogVersion(kameletsVersion);
        return error("The Kamelet catalog" + (version != null ? " " + version : "") + " could not be loaded");
    }

    /**
     * The Kamelets of the catalog whose name has the term, then those whose description has it as whole words: kamelet
     * log is not the description of jira-add-comment-sink, which says the Kamelet logs in with an account.
     *
     * @return the Kamelets found by name, and those found by their description only
     */
    private static List<List<KameletDefinitions.Definition>> kameletsMatching(String lowerTerm, String kameletsVersion) {
        return kameletsMatching(KameletDefinitions.catalog(kameletsVersion).values(),
                KameletDefinitions.Definition::name, KameletDefinitions.Definition::description, lowerTerm);
    }

    /**
     * As {@link #kameletsMatching(String, String)}, over the Kamelets of the catalog or of the index of the
     * camel-kamelets JAR, so that a search finds the same Kamelets offline as online.
     */
    private static <T> List<List<T>> kameletsMatching(
            Collection<T> kamelets, Function<T, String> name, Function<T, String> description, String lowerTerm) {
        List<T> byName = new ArrayList<>();
        List<T> byDescription = new ArrayList<>();
        String trimmed = lowerTerm.trim();
        String dashed = trimmed.replace(' ', '-');
        Pattern words = Pattern.compile("(?<![\\p{L}\\p{N}])" + Pattern.quote(trimmed) + "(?![\\p{L}\\p{N}])");
        for (T kamelet : kamelets) {
            String text = description.apply(kamelet);
            if (name.apply(kamelet).toLowerCase(Locale.ROOT).contains(dashed)) {
                byName.add(kamelet);
            } else if (text != null && words.matcher(text.toLowerCase(Locale.ROOT)).find()) {
                byDescription.add(kamelet);
            }
        }
        byName.sort((a, b) -> Integer.compare(name.apply(a).length(), name.apply(b).length()));
        return List.of(byName, byDescription);
    }

    /**
     * A Kamelet of the catalog: its properties, which go under parameters of the kamelet: endpoint, and how to write
     * it. A model writes the options of the component a Kamelet wraps instead (brokers on kafka-sink, which has
     * bootstrapServers), as it knows those from years of examples.
     */
    public static JsonObject kameletDoc(KameletDefinitions.Definition def) {
        return kameletDoc(def, null);
    }

    /**
     * As {@link #kameletDoc(KameletDefinitions.Definition)}, with the body each data type of the Kamelet takes or
     * gives, as the body types of its data type transformer in the catalog say (CAMEL-25928).
     */
    public static JsonObject kameletDoc(KameletDefinitions.Definition def, CamelCatalog catalog) {
        JsonObject result = new JsonObject();
        result.put("kind", "kamelet");
        result.put("name", def.name());
        if (def.type() != null) {
            result.put("type", def.type());
        }
        if (def.description() != null) {
            result.put("description", def.description());
        }
        result.put("from", def.source());
        if (def.supportLevel() != null) {
            result.put("supportLevel", def.supportLevel());
        }
        if (!def.dependencies().isEmpty()) {
            result.put("dependencies", new JsonArray(def.dependencies()));
        }
        StringBuilder params = new StringBuilder();
        for (KameletDefinitions.Property p : def.properties()) {
            if (p.required() && p.defaultValue() == null) {
                params.append(params.isEmpty() ? "" : ", ").append(p.name()).append(": <").append(p.name()).append(">");
            }
        }
        String endpoint = "{uri: kamelet:" + def.name() + (params.isEmpty() ? "" : ", parameters: {" + params + "}") + "}";
        result.put("yaml", ("source".equals(def.type()) ? "from: " : "- to: ") + endpoint
                           + " (its properties go under parameters: they are the Kamelet's, not the options of the"
                           + " component it uses)");
        JsonArray props = new JsonArray();
        for (KameletDefinitions.Property p : def.properties()) {
            JsonObject o = new JsonObject();
            o.put("name", p.name());
            if (p.required() && p.defaultValue() == null) {
                o.put("required", true);
            }
            if (p.type() != null) {
                o.put("type", p.type());
            }
            if (p.defaultValue() != null) {
                o.put("defaultValue", p.defaultValue());
            }
            if (!p.enumValues().isEmpty()) {
                o.put("enum", new JsonArray(p.enumValues()));
            }
            if (p.description() != null) {
                o.put("description", p.description());
            }
            if (p.example() != null) {
                o.put("example", p.example());
            }
            props.add(o);
        }
        result.put("properties", props);
        if (!def.dataTypes().isEmpty()) {
            result.put("dataTypes", kameletDataTypes(def, catalog));
        }
        return result;
    }

    /**
     * The data types of a Kamelet: the data type transformer of each (format), whether it is the default Camel uses,
     * and the body it takes (in) or gives (out).
     */
    private static JsonArray kameletDataTypes(KameletDefinitions.Definition def, CamelCatalog catalog) {
        JsonArray answer = new JsonArray();
        for (KameletDataTypeModel dt : def.dataTypes()) {
            JsonObject o = new JsonObject();
            o.put("direction", dt.direction);
            o.put("name", dt.name);
            if (dt.defaultType) {
                o.put("default", true);
            }
            if (dt.format != null) {
                o.put("format", dt.format);
            }
            if (dt.mediaType != null) {
                o.put("mediaType", dt.mediaType);
            }
            if (dt.description != null) {
                o.put("description", dt.description);
            }
            String side = "in".equals(dt.direction) ? BodyTypeModel.TRANSFORMER_IN
                    : "out".equals(dt.direction) ? BodyTypeModel.TRANSFORMER_OUT : null;
            TransformerModel transformer = catalog != null && side != null && dt.format != null
                    ? catalog.transformerModel(transformerName(dt.format)) : null;
            BodyTypeModel body = transformer != null ? transformer.getBodyType(side) : null;
            if (body != null) {
                o.put("body", bodyTypes(Map.of(side, body)).getString(side));
            }
            answer.add(o);
        }
        return answer;
    }

    /**
     * The name of the data type transformer of a data type, as Camel resolves it (TransformerResolver): without the
     * camel scheme, and with : _ . / and \ as -, so aws2-s3:application-cloudevents is aws2-s3-application-cloudevents.
     */
    static String transformerName(String dataType) {
        String name = dataType.startsWith("camel:") ? dataType.substring("camel:".length()) : dataType;
        return name.replace(':', '-').replace('_', '-').replace('.', '-').replace('/', '-').replace('\\', '-')
                .toLowerCase(Locale.ROOT);
    }

    /**
     * The documentation of the EIP a term such as an alias (fan-out, dedup, rate-limit) or its whole title names, with
     * the term the caller used; null when no EIP matches. A single word of the title is not enough: retry named
     * optimisticLockRetryPolicy, an option of the aggregate EIP, that way (CAMEL-25541); such matches stay suggestions.
     */
    private static JsonObject eipByTerm(
            CamelCatalog catalog, String term, String filter, OptionScope scope, boolean includeDoc) {
        List<String> names = catalog.suggestEipNames(term, 1);
        if (names.isEmpty()) {
            return null;
        }
        EipModel em = catalog.eipModel(names.get(0));
        return em == null || !namesEip(em, term) ? null : eipDoc(catalog, em, filter, scope, includeDoc, term);
    }

    /** Whether the term is the name, an alias or the whole title of the EIP, ignoring case and punctuation. */
    private static boolean namesEip(EipModel em, String term) {
        String key = normalizeName(term);
        if (key.equals(normalizeName(em.getName())) || key.equals(normalizeName(em.getTitle()))) {
            return true;
        }
        return em.getAliases() != null && em.getAliases().stream().anyMatch(a -> key.equals(normalizeName(a)));
    }

    private static String normalizeName(String text) {
        return text == null ? "" : text.toLowerCase(Locale.ROOT).replaceAll("[^a-z0-9]", "");
    }

    /**
     * When the Dynamic Router is the EIP to use, and when it is not. In the local-model benchmark (qwen4, Dec 2026) a
     * model was asked to send each order "with a recipient list" to two endpoints computed from the order, in a project
     * named route-dynamic-routing: in 4 of 10 runs it asked for the sample of the Dynamic Router first, and wrote one.
     * Its routes looped, or never ended, as the expression did not return null after the last endpoint.
     */
    static final String DYNAMIC_ROUTER_CHOICE = "The Dynamic Router calls its expression again after each endpoint it"
                                                + " sent to, until the expression returns null: it is for routing that"
                                                + " decides the next endpoint step by step. "
                                                + "To send the message to endpoints computed from it: ";

    /**
     * toD or recipientList, for endpoints computed from the message: toD is the simplest, and the one to use for one
     * endpoint; recipientList is for several endpoints, or for its options (parallel processing, an
     * aggregationStrategy, ignoreInvalidEndpoints).
     */
    static final String COMPUTED_ENDPOINTS = "use toD for one endpoint, as it is the simplest; use recipientList when"
                                             + " there are several endpoints (one expression gives all of them,"
                                             + " separated by comma), or for its options such as parallelProcessing,"
                                             + " an aggregationStrategy or ignoreInvalidEndpoints.";

    /**
     * When Multicast is the EIP to use. In the local-model benchmark (qwen4, q4i night, Dec 2026) a model was asked to
     * send each order "with a recipient list" to two endpoints computed from the order: in all 5 failed runs it asked
     * only for the Multicast sample, and wrote a multicast of two toD steps. The 4 runs that passed read the recipient
     * list sample, or the Dynamic Router one with its {@link #DYNAMIC_ROUTER_CHOICE}.
     */
    static final String MULTICAST_CHOICE = "Multicast sends a copy of the message to each endpoint of a list fixed in"
                                           + " the route. To send the message to endpoints computed from it: ";

    /** The same for the Recipient List: one endpoint is simpler with toD. */
    static final String RECIPIENT_LIST_CHOICE = "The Recipient List sends the message to the endpoints its expression"
                                                + " computes from the message. ";

    /**
     * The same for the dynamic-router component, which has the name of the EIP: it routes to the subscribers of a
     * channel.
     */
    static final String DYNAMIC_ROUTER_COMPONENT_CHOICE = "This is the dynamic-router component, which routes to the"
                                                          + " subscribers of a channel. The Dynamic Router EIP is"
                                                          + " camel_catalog_doc name=dynamicRouter kind=eip. To send"
                                                          + " the message to endpoints computed from it: ";

    /**
     * The choice between the EIPs that send to other endpoints, in an answer for the Dynamic Router, Multicast or the
     * Recipient List, by its name as the call wrote it ({@link #DYNAMIC_ROUTER_COMPONENT_CHOICE} when the answer is for
     * the dynamic-router component), ending with {@link #COMPUTED_ENDPOINTS}.
     */
    static void putChoice(JsonObject answer, String name) {
        if (answer == null || answer.containsKey("error")) {
            return;
        }
        boolean component = "component".equals(answer.getString("kind"));
        String choice = switch (normalizeName(name)) {
            case "dynamicrouter" -> component ? DYNAMIC_ROUTER_COMPONENT_CHOICE : DYNAMIC_ROUTER_CHOICE;
            case "multicast" -> component ? null : MULTICAST_CHOICE;
            case "recipientlist" -> component ? null : RECIPIENT_LIST_CHOICE;
            default -> null;
        };
        if (choice != null) {
            answer.put("choice", choice + COMPUTED_ENDPOINTS);
        }
    }

    private static JsonObject eipDoc(
            CamelCatalog catalog, EipModel model, String filter, OptionScope scope, boolean includeDoc,
            String matchedTerm) {
        String doc = includeDoc ? catalog.asciiDoc(model.getName() + "-eip") : null;
        JsonObject result = eipDoc(model, filter, scope, doc);
        if (CatalogSamples.hasEipSample(catalog, model.getName())) {
            // only when there is one, else an agent spends a call that answers "no sample" (CAMEL-25539)
            result.put("sampleHint", "camel_catalog_sample name=" + model.getName() + " returns a validated YAML example");
        }
        // also when the filter matched options of the EIP itself: redelivery matches the redeliveryPolicy of
        // onException, and the redeliveryDelay a model wants is an option of that element (CAMEL-25632); but not when
        // the scope left out options of the EIP itself that matched
        if (filter != null && scope != OptionScope.NONE && result.getIntegerOrDefault("omittedOptions", 0) == 0) {
            putNestedOptions(catalog, model, filter, scope, result);
        }
        if (filter != null && !several(filter) && matchedNothing(result)) {
            // the EIP's own options first, as a component's, then where an option of that name is
            JsonArray closest = closestOptions(model, filter);
            if (!closest.isEmpty()) {
                result.put("closestOptions", closest);
            }
        }
        if (isRestDsl(model) && docSections(catalog.asciiDoc(model.getName() + "-eip")).isEmpty()
                && !restDslSections().isEmpty()) {
            result.put("restDslDoc", "camel_catalog_doc name=" + model.getName() + " docPage=<section> returns a"
                                     + " section of the Rest DSL pages of the user manual, such as: "
                                     + String.join(", ", restDslSections().stream().filter(s -> s.level() == 2)
                                             .map(Section::title).toList()));
        }
        putElsewhere(catalog, result, filter);
        putChoice(result, model.getName());
        if (matchedTerm != null) {
            result.put("matchedTerm", matchedTerm);
        }
        return result;
    }

    /**
     * A section of the doc page of an EIP, by its title (docPage), as for a component. The EIP answer used to leave
     * docPage out without a word: a model that asked for a section got the options again, and asked for another
     * section, and another. In the local-model benchmark (qwen4, Dec 2026), 29 of 61 steps that ended at 25 tool calls
     * without a write asked for sections of split, rest or onException this way. When there is no such section, the
     * answer says so, with the sections there are, or that the EIP has no doc page with sections.
     */
    private static JsonObject eipSection(CamelCatalog catalog, EipModel em, String page, String lowerFilter) {
        String adoc = catalog.asciiDoc(em.getName() + "-eip");
        List<Section> sections = docSections(adoc);
        boolean restDsl = sections.isEmpty() && isRestDsl(em);
        if (restDsl) {
            sections = restDslSections();
        }
        Section section = findSection(sections, page);
        if (section != null) {
            JsonObject answer = eipDoc(em, lowerFilter, OptionScope.NONE, section.text());
            answer.put("section", section.title());
            if (restDsl) {
                String source = restDslPage(section);
                answer.put("source", source + " (the user manual of Camel " + new DefaultCamelCatalog()
                        .getCatalogVersion() + ")");
                // the other sections of the page, as docPage values: the binding page is cut into short sections
                // (binding modes, enabling binding, the POJO type of a verb), and a model that read one asks for
                // the next
                JsonArray others = new JsonArray();
                for (Section s : sections) {
                    if (s.level() == 2 && s != section && source.equals(restDslPage(s))) {
                        others.add(s.title());
                    }
                }
                if (!others.isEmpty()) {
                    answer.put("pageSections", others);
                }
            }
            return answer;
        }
        JsonObject err;
        if (restDsl) {
            err = error("No section '" + page + "' in the Rest DSL pages of the user manual");
            err.put("sections", sectionTitles(sections, lowerFilter));
        } else if (sections.isEmpty()) {
            err = error("The EIP " + em.getName() + " has no doc page with sections in the catalog, so there is no"
                        + " section '" + page + "'. Its options are in camel_catalog_doc name=" + em.getName()
                        + " without docPage");
        } else {
            err = error("No section '" + page + "' in the doc page of the EIP " + em.getName());
            err.put("sections", sectionTitles(sections, lowerFilter));
        }
        if (catalog.componentModel(em.getName()) != null) {
            // rest is an EIP (the REST DSL) and a component: the component page has the sections
            err.put("componentDoc", "camel_catalog_doc name=" + em.getName() + " kind=component docPage=<section title>"
                                    + " returns a section of the " + em.getName() + " component page");
        }
        if (CatalogSamples.hasEipSample(catalog, em.getName())) {
            err.put("sampleHint", "camel_catalog_sample name=" + em.getName() + " returns a validated YAML example");
        }
        return err;
    }

    /** The pages of the user manual about the Rest DSL that camel-jbang-core carries, in the order they are read. */
    static final List<String> REST_DSL_PAGES
            = List.of("rest-dsl.adoc", "rest-dsl-binding.adoc", "rest-dsl-configuration.adoc",
                    "rest-dsl-validation.adoc", "rest-dsl-openapi.adoc");

    private static volatile Map<Section, String> restDslSections;

    /** Whether the EIP is a part of the Rest DSL (rest, restConfiguration, post, param...), which has no EIP page. */
    static boolean isRestDsl(EipModel em) {
        return em.getLabel() != null && Arrays.asList(em.getLabel().split(",")).contains("rest");
    }

    /**
     * The sections of the Rest DSL pages of the user manual. The rest EIP has no EIP page, and a model that asked for
     * the Rest DSL section of it was told so, and asked again with other flags until its tool calls were spent; the
     * Rest DSL section of the user manual was what it looked for (contracts-rest-code-first of the local-model
     * benchmark, qwen4, Dec 2026: 12 of 12 runs).
     */
    static List<Section> restDslSections() {
        return new ArrayList<>(restDslPages().keySet());
    }

    private static String restDslPage(Section section) {
        return restDslPages().getOrDefault(section, REST_DSL_PAGES.get(0));
    }

    private static Map<Section, String> restDslPages() {
        Map<Section, String> answer = restDslSections;
        if (answer == null) {
            answer = new LinkedHashMap<>();
            for (String page : REST_DSL_PAGES) {
                try (InputStream is = CatalogDocs.class.getResourceAsStream("user-manual/" + page)) {
                    if (is != null) {
                        for (Section s : docSections(new String(is.readAllBytes(), StandardCharsets.UTF_8))) {
                            answer.put(s, page);
                        }
                    }
                } catch (java.io.IOException e) {
                    LOG.debug("Cannot read the user manual page {}", page, e);
                }
            }
            restDslSections = answer;
        }
        return answer;
    }

    /**
     * The top-level entries of the YAML DSL whose model is an application model of the catalog (models-app), not an EIP
     * model: camel_catalog_doc and camel_catalog_find did not find sslContextParameters (CAMEL-25735).
     */
    static final List<String> APP_ENTRIES = List.of("sslContextParameters");

    /** The application model of the catalog for a top-level entry (any case), or null. */
    static EipModel appModel(CamelCatalog catalog, String name) {
        String entry = APP_ENTRIES.stream().filter(e -> e.equalsIgnoreCase(name)).findFirst().orElse(null);
        if (entry == null) {
            return null;
        }
        try (InputStream is = catalog.getVersionManager()
                .getResourceAsStream("org/apache/camel/catalog/models-app/" + entry + ".json")) {
            if (is == null) {
                return null;
            }
            EipModel model = JsonMapper.generateEipModel(new String(is.readAllBytes(), StandardCharsets.UTF_8));
            // the description comes from the javadoc, with its XML example escaped
            if (model.getDescription() != null) {
                model.setDescription(model.getDescription().replace("&lt;", "<").replace("&gt;", ">")
                        .replace("&quot;", "\"").replace("&amp;", "&"));
            }
            return model;
        } catch (Exception e) {
            LOG.debug("Cannot read the application model {} from the catalog", entry, e);
            return null;
        }
    }

    /** The top-level entry of the YAML DSL that declares beans: a list of bean factories, with no model of its own. */
    static final String BEANS_ENTRY = "beans";

    private static final String BEANS_DESCRIPTION
            = "The top-level entry of the YAML DSL that declares beans: a list of beans, each with a name and how to create"
              + " it (type, properties, constructors, a factory method or a script)";

    /**
     * The beans entry of the YAML DSL (CAMEL-25719). Each item of its list is a bean factory, so the options are those
     * of the beanFactory model, and the answer says where the entry goes and how a route uses a bean, with an example.
     * A model that looked up beans before was told "EIP not found" four times in one step, while camel_catalog_sample
     * had the example all along. Null when the catalog has no beanFactory model.
     */
    private static JsonObject beansDoc(CamelCatalog catalog, String filter, OptionScope scope, boolean includeDoc) {
        EipModel factory = catalog.eipModel("beanFactory");
        if (factory == null) {
            return null;
        }
        JsonObject result = eipDoc(catalog, factory, filter, scope, includeDoc, null);
        result.put("name", BEANS_ENTRY);
        result.put("title", "Beans");
        result.put("description", BEANS_DESCRIPTION + ". The options are those of one bean; name is required. A route uses"
                                  + " a bean as #bean:name in an option, ${bean:name.method} in Simple, or with the bean EIP"
                                  + " (ref: name). The entry goes in the file of the routes, or in a file of its own such as"
                                  + " beans.yaml next to them.");
        result.put("placement", CatalogSamples.placement(BEANS_ENTRY));
        // the example itself, short as it is, rather than a hint to fetch it with another call
        JsonArray samples = (JsonArray) CatalogSamples.sample(catalog, BEANS_ENTRY, 1).get("samples");
        // the hint of eipDoc names beanFactory, which is not the name to ask for
        result.remove("sampleHint");
        if (samples != null && !samples.isEmpty()) {
            result.put("sample", ((JsonObject) samples.get(0)).getString("yaml"));
        }
        return result;
    }

    /**
     * The options of the elements of an EIP that match the filter, when none of its own do: logStackTrace is an option
     * of the redeliveryPolicy of onException, and a filter on onException found nothing (CAMEL-25370).
     */
    private static void putNestedOptions(
            CamelCatalog catalog, EipModel model, String filter, OptionScope scope, JsonObject result) {
        JsonArray nested = new JsonArray();
        String[] example = new String[1];
        JsonObject yamlNodes = null;
        for (BaseOptionModel opt : model.getOptions()) {
            if (!"element".equals(opt.getKind())) {
                continue;
            }
            if (isWrittenAsKind(opt)) {
                // the element is written as one of its kinds, and the options are the ones of the kinds: the error
                // handler's deadLetterUri is errorHandler: {deadLetterChannel: {deadLetterUri: ...}} (CAMEL-25377).
                // An option that several kinds have is listed once, with the other kinds in alsoUnder.
                Map<String, JsonObject> byName = new LinkedHashMap<>();
                for (String kind : opt.getOneOfs()) {
                    EipModel element = catalog.eipModel(kind);
                    if (element == null || element.getOptions() == null) {
                        continue;
                    }
                    JsonArray found = new JsonArray();
                    addNestedOptions(element, kind, false, filter, scope, found, example);
                    for (Object f : found) {
                        JsonObject o = (JsonObject) f;
                        JsonObject first = byName.putIfAbsent(o.getString("name"), o);
                        if (first != null) {
                            JsonArray also = (JsonArray) first.computeIfAbsent("alsoUnder", k -> new JsonArray());
                            also.add(kind);
                        }
                    }
                }
                nested.addAll(byName.values());
                continue;
            }
            EipModel element = catalog.eipModel(opt.getName());
            // the option must hold that model, not one that only shares its name (templatedRoute.bean is a bean
            // factory, not the bean EIP)
            if (element == null || element.getOptions() == null || !holds(opt, element)) {
                continue;
            }
            if (yamlNodes == null) {
                yamlNodes = yamlDslNodes(catalog);
            }
            String key = yamlKey(yamlNodes, model.getName(), opt.getName(), element);
            addNestedOptions(element, key, "array".equals(opt.getType()), filter, scope, nested, example);
        }
        if (!nested.isEmpty()) {
            result.put("nestedOptions", nested);
            result.put("nestedHint", "options of an element of " + model.getName() + ": write them under that element,"
                                     + " for example " + example[0]);
        }
    }

    private static void addNestedOptions(
            EipModel element, String under, boolean list, String filter, OptionScope scope, JsonArray nested,
            String[] example) {
        for (BaseOptionModel inner : element.getOptions()) {
            if (matchesOptionFilter(inner, filter) && scope.accepts(inner, filter)) {
                JsonObject o = optionToJson(inner, null);
                o.put("under", under);
                nested.add(o);
                if (example[0] == null) {
                    example[0] = under + ": " + (list ? "[{" : "{") + inner.getName() + ": ..." + (list ? "}]" : "}");
                }
            }
        }
    }

    /**
     * Whether the option is a single element written as one of its kinds, not under its own name: the error handler is
     * errorHandler: {deadLetterChannel: {...}}, never errorHandlerType:. Not a list such as outputs (written under
     * steps:), nor an element whose kind is its own name (when).
     */
    private static boolean isWrittenAsKind(BaseOptionModel opt) {
        return "element".equals(opt.getKind()) && "object".equals(opt.getType()) && opt.getOneOfs() != null
                && !opt.getOneOfs().isEmpty() && !opt.getOneOfs().contains(opt.getName());
    }

    /**
     * The YAML DSL key of an element of an EIP, from the YAML DSL model of the catalog: the catalog names an element
     * after its model, which is not always its YAML key (routeTemplate's templateParameter is written as parameters:).
     * The element is the YAML child of that name, else the one whose model has the same title. Falls back to the
     * catalog name.
     */
    static String yamlKey(JsonObject yamlNodes, String eip, String name, EipModel element) {
        JsonObject node = yamlNodes != null ? (JsonObject) yamlNodes.get(eip) : null;
        JsonArray children = node != null ? (JsonArray) node.get("children") : null;
        if (children == null) {
            return name;
        }
        for (Object c : children) {
            if (name.equals(((JsonObject) c).getString("name"))) {
                return name;
            }
        }
        for (Object c : children) {
            JsonObject child = (JsonObject) c;
            String ref = child.getString("ref");
            if (ref == null) {
                continue;
            }
            JsonObject refNode = (JsonObject) yamlNodes.get(ref);
            if (ref.equals(element.getName())
                    || (refNode != null && element.getTitle() != null
                            && element.getTitle().equals(refNode.getString("title")))) {
                return child.getString("name");
            }
        }
        return name;
    }

    /** The nodes of the YAML DSL model the catalog ships (schemas/camelYamlDsl-model.json), or null if it has none. */
    private static JsonObject yamlDslNodes(CamelCatalog catalog) {
        try (InputStream is = catalog.getVersionManager()
                .getResourceAsStream("org/apache/camel/catalog/schemas/camelYamlDsl-model.json")) {
            if (is == null) {
                return null;
            }
            JsonObject root = (JsonObject) Jsoner.deserialize(new String(is.readAllBytes(), StandardCharsets.UTF_8));
            return (JsonObject) root.get("nodes");
        } catch (Exception e) {
            return null;
        }
    }

    /** Whether the element option holds the given model: its java type, inside List&lt;...&gt; and without generics. */
    private static boolean holds(BaseOptionModel opt, EipModel element) {
        String type = opt.getJavaType();
        if (type == null || element.getJavaType() == null) {
            return false;
        }
        if (type.startsWith("java.util.List<") && type.endsWith(">")) {
            type = type.substring("java.util.List<".length(), type.length() - 1);
        }
        int generic = type.indexOf('<');
        if (generic > 0) {
            type = type.substring(0, generic);
        }
        return type.equals(element.getJavaType());
    }

    /**
     * The main option groups of a circuit breaker implementation, with the option of the circuitBreaker EIP that
     * configures one circuit breaker in the route.
     */
    static final Map<String, String> CIRCUIT_BREAKER_CONFIGURATIONS = Map.of(
            "camel.resilience4j", "resilience4jConfiguration",
            "camel.faulttolerance", "faultToleranceConfiguration");

    /**
     * The camel.&lt;name&gt;.* main options when the name is one of their groups (resilience4j, faulttolerance, health,
     * metrics, threadpool, rest, ...), else null. A model asks for "resilience4j" as a component when it wants the
     * application.properties keys of the circuit breaker, or when it wants to configure one circuit breaker, which is
     * done in the route: the answer says so first.
     */
    static JsonObject mainOptionsGroup(CamelCatalog catalog, String name) {
        String n = name.trim().toLowerCase(Locale.ROOT);
        boolean fullKey = n.startsWith("camel.");
        if (fullKey) {
            n = n.substring("camel.".length());
        }
        if (n.endsWith(".")) {
            n = n.substring(0, n.length() - 1);
        }
        // a dotted name is a key only when written as one (camel.server.port), not a class name
        if (n.isEmpty() || (n.contains(".") && !fullKey)) {
            return null;
        }
        // camel.jbang.* are the keys of camel run and export, in the jbang model of the catalog (CAMEL-25541)
        boolean jbang = n.equals("jbang") || n.startsWith("jbang.");
        List<? extends BaseOptionModel> all;
        try {
            all = jbang
                    ? (catalog.jbangModel() != null ? catalog.jbangModel().getOptions() : null)
                    : catalog.mainModel().getOptions();
        } catch (Exception e) {
            return null;
        }
        if (all == null) {
            return null;
        }
        String key = "camel." + n;
        // a full key such as camel.server.port: its group with that key first (CAMEL-25541)
        BaseOptionModel matched = all.stream()
                .filter(o -> o.getName() != null && normalizeKey(o.getName()).equals(normalizeKey(key)))
                .findFirst().orElse(null);
        String group = matched != null ? matched.getName().substring(0, matched.getName().lastIndexOf('.')) : key;
        List<BaseOptionModel> members = optionsUnder(all, group);
        boolean unknownKey = false;
        if (members.isEmpty() && n.contains(".")) {
            // not a key, but its group is: the keys there are, with the closest ones
            group = key.substring(0, key.lastIndexOf('.'));
            members = optionsUnder(all, group);
            unknownKey = true;
        }
        if (members.isEmpty()) {
            return null;
        }
        JsonArray options = new JsonArray();
        if (matched != null) {
            options.add(mainOptionToJson(matched));
        }
        for (BaseOptionModel o : members) {
            if (o != matched) {
                options.add(mainOptionToJson(o));
            }
        }
        JsonObject result = new JsonObject();
        result.put("kind", jbang ? "jbang-options" : "main-options");
        result.put("group", group);
        if (jbang) {
            result.put("note", "the " + group + ".* keys go in application.properties and are read by camel run and"
                               + " camel export, not by the Camel application itself");
        } else if (matched != null) {
            // a reload applies the defaults of the circuit breakers (CAMEL-26320), not the other main options
            result.put("note", matched.getName() + " is a key for application.properties (camel run and Camel Main read"
                               + " it at startup" + (CIRCUIT_BREAKER_CONFIGURATIONS.containsKey(group)
                                       ? "" : ", so a reload of the running integration does not apply it")
                               + "); the other " + group + ".* keys follow it");
        } else if (CIRCUIT_BREAKER_CONFIGURATIONS.containsKey(group)) {
            // asked for "resilience4j" as a component to "add a resilience4jConfiguration", a model wrote these keys to
            // application.properties instead of configuring the circuit breaker of its route (4 of 7 runs of a step in
            // the local-model benchmark)
            String eipOption = CIRCUIT_BREAKER_CONFIGURATIONS.get(group);
            result.put("note", name + " is not a component: it runs the circuitBreaker EIP. To configure a circuit breaker,"
                               + " set its options in the route, under circuitBreaker: " + eipOption + ": (camel_catalog_doc"
                               + " name=" + eipOption + " kind=eip has them). The " + group + ".* keys below are the"
                               + " defaults of every circuit breaker, for application.properties");
            result.put("inTheRoute", "circuitBreaker: {" + eipOption + ": {...}}");
        } else {
            result.put("note", name + " is not a component: these are the " + group + ".* keys for"
                               + " application.properties (camel run reads them at startup, so a reload of the running"
                               + " integration does not apply them)");
        }
        if (matched != null) {
            result.put("matchedKey", matched.getName());
        }
        if (unknownKey) {
            result.put("error", "No key " + name.trim() + " in " + group + ".*");
            String[] closest = EditDistanceSuggestionStrategy.suggest(
                    members.stream().map(BaseOptionModel::getName).toList(), key, 5);
            if (closest.length > 0) {
                result.put("suggestions", new JsonArray(Arrays.asList(closest)));
            }
        }
        result.put("count", options.size());
        result.put("options", options);
        return result;
    }

    private static List<BaseOptionModel> optionsUnder(List<? extends BaseOptionModel> all, String group) {
        String prefix = group.toLowerCase(Locale.ROOT) + ".";
        List<BaseOptionModel> answer = new ArrayList<>();
        for (BaseOptionModel o : all) {
            if (o.getName() != null && o.getName().toLowerCase(Locale.ROOT).startsWith(prefix)) {
                answer.add(o);
            }
        }
        return answer;
    }

    /** A key without case and dashes: camel.jbang.camel-version is camel.jbang.camelVersion. */
    private static String normalizeKey(String key) {
        return key.toLowerCase(Locale.ROOT).replace("-", "");
    }

    private static JsonObject mainOptionToJson(BaseOptionModel o) {
        JsonObject jo = new JsonObject();
        jo.put("name", o.getName());
        if (o.getType() != null) {
            jo.put("type", o.getType());
        }
        if (o.getDefaultValue() != null) {
            jo.put("defaultValue", o.getDefaultValue().toString());
        }
        if (o.getDescription() != null) {
            jo.put("description", o.getDescription());
        }
        return jo;
    }

    /**
     * Finds the catalog artifacts matching a term that need not be a name: a protocol (mqtt, amqp), a product (s3,
     * snowflake), an EIP alias (fan-out, dedup) or a word of the title. Best match first, with the title and
     * description so the caller can pick.
     *
     * @param catalog the catalog
     * @param term    what to look for
     * @param kind    component, dataformat, language, eip or bean; null for all
     * @param limit   maximum matches per kind
     */
    public static JsonObject find(CamelCatalog catalog, String term, String kind, int limit) {
        return find(catalog, term, kind, limit, null);
    }

    /**
     * The same, with the Kamelets of the catalog of a version, such as the one the project runs with
     * (camel.jbang.kameletsVersion, CAMEL-27762); null for the one of the Camel CLI.
     */
    public static JsonObject find(CamelCatalog catalog, String term, String kind, int limit, String kameletsVersion) {
        return find(catalog, term, kind, limit, kameletsVersion, null);
    }

    /**
     * The same, with the Kamelets of one type only (source, sink or action). Kamelets can also be listed without a
     * term.
     */
    public static JsonObject find(
            CamelCatalog catalog, String term, String kind, int limit, String kameletsVersion, String type) {
        String kameletType = type != null && !type.isBlank() ? type.trim() : null;
        if (kameletType != null) {
            if (kind != null && !"kamelet".equals(kind)) {
                return error("'type' is for kind=kamelet, not kind=" + kind);
            }
            kind = "kamelet";
        }
        boolean kameletsOnly = "kamelet".equals(kind);
        boolean listOnly = term == null || term.isBlank();
        if (kameletsOnly && KameletDefinitions.catalog(kameletsVersion).isEmpty()) {
            // the list and the search need no download: the camel-kamelets JAR has an index of its Kamelets (CAMEL-27070)
            JsonObject indexed = listKameletsFromIndex(limit > 0 ? limit : 50, kameletsVersion, kameletType,
                    listOnly ? null : term);
            return indexed != null ? indexed : kameletCatalogNotLoaded(kameletsVersion);
        }
        if (listOnly) {
            if (kameletsOnly) {
                return listKamelets(limit > 0 ? limit : 50, kameletsVersion, kameletType);
            }
            return error("'term' parameter is required (only kind=kamelet lists without one)");
        }
        int max = limit > 0 ? limit : 10;
        JsonObject result = new JsonObject();
        result.put("term", term);
        JsonArray matches = new JsonArray();
        if (kind == null || "component".equals(kind)) {
            for (String name : catalog.suggestComponentNames(term, max)) {
                ComponentModel m = catalog.componentModel(name);
                if (m != null) {
                    JsonObject o = summary("component", m.getScheme(), m.getTitle(), m.getDescription(), m.getLabel());
                    o.put("syntax", m.getSyntax());
                    matches.add(o);
                }
            }
            // what a component does, or a broker it reaches without a component of its own, such as artemis with the
            // jms component (CAMEL-25783)
            String[] intent = CatalogSamples.COMPONENT_INTENTS.get(term.trim().toLowerCase(Locale.ROOT));
            if (intent != null && matches.stream().noneMatch(o -> intent[0].equals(((JsonObject) o).getString("name")))) {
                ComponentModel m = catalog.componentModel(intent[0]);
                if (m != null) {
                    JsonObject o = summary("component", m.getScheme(), m.getTitle(), m.getDescription(), m.getLabel());
                    o.put("syntax", m.getSyntax());
                    o.put("note", "'" + term.trim() + "' is done with " + intent[1]);
                    matches.add(0, o);
                }
            }
        }
        if (kind == null || "dataformat".equals(kind)) {
            for (String name : catalog.suggestDataFormatNames(term, max)) {
                DataFormatModel m = catalog.dataFormatModel(name);
                if (m != null) {
                    matches.add(summary("dataformat", m.getName(), m.getTitle(), m.getDescription(), m.getLabel()));
                }
            }
        }
        if (kind == null || "language".equals(kind)) {
            for (String name : catalog.suggestLanguageNames(term, max)) {
                LanguageModel m = catalog.languageModel(name);
                if (m != null) {
                    matches.add(summary("language", m.getName(), m.getTitle(), m.getDescription(), m.getLabel()));
                }
            }
        }
        if (kind == null || "eip".equals(kind)) {
            for (String name : catalog.suggestEipNames(term, max)) {
                EipModel m = catalog.eipModel(name);
                if (m != null) {
                    JsonObject o = summary("eip", m.getName(), m.getTitle(), m.getDescription(), m.getLabel());
                    if (m.getAliases() != null && !m.getAliases().isEmpty()) {
                        o.put("aliases", new JsonArray(m.getAliases()));
                    }
                    matches.add(o);
                }
            }
            // the beans entry of the YAML DSL has no model to suggest: a model that wants to declare a bean asks for
            // beans, or for bean (CAMEL-25719)
            String key = normalizeName(term);
            if (BEANS_ENTRY.equals(key) || "bean".equals(key)) {
                matches.add(summary("eip", BEANS_ENTRY, "Beans", BEANS_DESCRIPTION, "configuration"));
            }
            // and the entries of an application model, by the start of their name (ssl)
            for (String entry : APP_ENTRIES) {
                if (key.length() >= 3 && normalizeName(entry).startsWith(key)) {
                    EipModel m = appModel(catalog, entry);
                    if (m != null) {
                        matches.add(summary("eip", m.getName(), m.getTitle(), m.getDescription(), m.getLabel()));
                    }
                }
            }
        }
        if (kind == null || "bean".equals(kind)) {
            // the built-in beans: an interface name (AggregationStrategy) lists its implementations
            int n = 0;
            for (PojoBeanModel bean : findBeans(catalog, term)) {
                if (n++ >= max) {
                    break;
                }
                JsonObject o = summary("bean", bean.getName(), bean.getTitle(), bean.getDescription(), null);
                o.put("javaType", bean.getJavaType());
                if (bean.getInterfaceType() != null) {
                    o.put("interfaceType", bean.getInterfaceType());
                }
                matches.add(o);
            }
        }
        // the matches by name, not the Kamelets that only their description finds
        int named = matches.size();
        if (kind == null || "kamelet".equals(kind)) {
            // the Kamelets whose name or description has the term: a few next to the components, all when asked for
            int maxKamelets = kind == null ? Math.min(max, 5) : max;
            String lower = term.toLowerCase(Locale.ROOT);
            List<List<KameletDefinitions.Definition>> kamelets = kameletsMatching(lower, kameletsVersion);
            int byName = kamelets.get(0).size();
            List<KameletDefinitions.Definition> all = new ArrayList<>(kamelets.get(0));
            all.addAll(kamelets.get(1));
            if (kameletType != null) {
                byName = (int) kamelets.get(0).stream().filter(d -> kameletType.equalsIgnoreCase(d.type())).count();
                all.removeIf(d -> !kameletType.equalsIgnoreCase(d.type()));
            }
            if (kameletsOnly) {
                result.put("total", all.size());
            }
            for (int i = 0; i < all.size() && i < maxKamelets; i++) {
                matches.add(kameletMatch(all.get(i)));
                if (i < byName) {
                    named++;
                }
            }
        }
        if (CitrusTestDocs.findsCitrusTest(term)
                && (kind == null || CitrusTestDocs.NAME.equals(kind) || "component".equals(kind))) {
            // the Citrus YAML test DSL is not in the Camel catalog; a model looks for it by these words
            matches.add(0, CitrusTestDocs.findMatch());
            named++;
        }
        String header = null;
        if (named == 0 && (kind == null || "component".equals(kind))) {
            // a message header by its name or constant (CamelAwsS3Key, AWS2S3Constants KEY), which nothing is named
            // after: a model sent 16 finds for one header in one step, and they found nothing (CAMEL-26572). It comes
            // before the Kamelets whose description names it (aws-s3-sink names CamelAwsS3Key)
            int headers = 0;
            for (List<CatalogNameIndex.Header> same : CatalogNameIndex.of(catalog).headersNamed(term).values()) {
                if (headers >= max) {
                    break;
                }
                JsonObject o = headerMatch(same);
                matches.add(headers++, o);
                header = header != null ? header : o.getString("name");
            }
        }
        List<String> words = Arrays.stream(term.trim().split("[\\s,]+")).filter(w -> !w.isEmpty()).toList();
        List<String> moreHeaders = new ArrayList<>();
        boolean byWords = false;
        if (matches.isEmpty() && words.size() > 1) {
            // several words that name nothing together, such as aws2-s3 header KEY: what each word finds (CAMEL-26591)
            header = findByWords(catalog, words, kind, max, matches, moreHeaders, kameletsVersion);
            byWords = !matches.isEmpty();
        }
        result.put("matches", matches);
        result.put("count", matches.size());
        if (kind == null && KameletDefinitions.catalog(kameletsVersion).isEmpty()) {
            result.put("note", kameletCatalogNotLoaded(kameletsVersion).getString("error"));
        }
        if (matches.isEmpty()) {
            result.put("message", "Nothing in the catalog matches '" + term + "'");
        } else if (header != null) {
            result.put("message", "A message header, not an endpoint option: set it on the message before a to:"
                                  + " (setHeader), or read it after a from: (${header." + header + "})");
        } else if (byWords) {
            result.put("message", "No name matches '" + term.trim() + "' as a whole: each match has all its words, best"
                                  + " match first; camel_catalog_doc gives the options of one");
        } else {
            result.put("message", "Best match first; camel_catalog_doc gives the options of one");
        }
        if (!moreHeaders.isEmpty()) {
            // the headers past the limit by name, as many as a short answer has room for
            result.put("matchedHeaders", matches.size() + moreHeaders.size());
            result.put("headerNames", new JsonArray(moreHeaders.subList(0, Math.min(MAX_HEADER_NAMES, moreHeaders.size()))));
            result.put("headersHint", "camel_catalog_find term=<header name> returns one of headerNames in full; another"
                                      + " word narrows the answer");
        }
        // a header name models write for one that has another name, such as CamelHttpStatusCode
        String wrong = HeaderChecks.WRONG_NAMES.get(term.trim());
        if (wrong != null) {
            result.put("header", "Camel has no header " + term.trim() + ": " + wrong);
            result.put("message", result.getString("message") + "; " + result.getString("header"));
        }
        return result;
    }

    /** The words of a find term that name the kind of the entries, not an entry: aws2-s3 header KEY is a header. */
    private static final Map<String, String> KIND_WORDS = Map.ofEntries(
            Map.entry("header", "header"), Map.entry("headers", "header"), Map.entry("component", "component"),
            Map.entry("components", "component"), Map.entry("eip", "eip"), Map.entry("eips", "eip"),
            Map.entry("language", "language"), Map.entry("languages", "language"), Map.entry("dataformat", "dataformat"),
            Map.entry("dataformats", "dataformat"), Map.entry("kamelet", "kamelet"), Map.entry("kamelets", "kamelet"));

    /** The kinds of the entries camel_catalog_find returns, in the order of its answer. */
    private static final List<String> FIND_KINDS = List.of("component", "dataformat", "language", "eip", "bean", "kamelet");

    /** How many more message headers a find answer names when a term of several words matches many. */
    static final int MAX_HEADER_NAMES = 50;

    /**
     * A term of several words that matches nothing as a whole: the entries that each word finds on its own, best first
     * (jackson json is the jackson data format, whose title is JSON Jackson), and when no entry has all the words, the
     * message headers that have them: aws2-s3 header KEY is CamelAwsS3Key, AWS2S3Constants#KEY. A model sent such a
     * find 10 times in the local-model benchmark, and was told each time that nothing matches (CAMEL-26591). A word
     * such as header or component names the kind of the entries; the headers are looked for with the word header, or
     * without a word of a kind. The Kamelets are those of the given catalog version, as for the whole term.
     *
     * @return the name of the first header found, or null; the headers past the limit are added to moreHeaders
     */
    private static String findByWords(
            CamelCatalog catalog, List<String> words, String kind, int max, JsonArray matches, List<String> moreHeaders,
            String kameletsVersion) {
        String wanted = kind;
        boolean kindWord = false;
        List<String> rest = new ArrayList<>();
        for (String word : words) {
            String named = KIND_WORDS.get(word.toLowerCase(Locale.ROOT));
            if (named == null) {
                rest.add(word);
                continue;
            }
            kindWord = true;
            if (wanted == null || wanted.equals(named)) {
                wanted = named;
            } else if (Set.of(named, wanted).equals(Set.of("header", "component"))) {
                // a header is found with the components: aws2-s3 component header is a header
                wanted = "header";
            } else {
                return null;
            }
        }
        if (rest.isEmpty()) {
            return null;
        }
        boolean headers = "header".equals(wanted);
        // what each word finds: the entries by kind and name, with the sum of their places in the answers, and the
        // components, which a header of theirs is found by
        Map<String, JsonObject> entries = new LinkedHashMap<>();
        Map<String, Integer> found = new HashMap<>();
        Map<String, Integer> places = new HashMap<>();
        List<Set<String>> components = new ArrayList<>();
        for (String word : rest) {
            JsonArray one = (JsonArray) find(catalog, word, headers ? "component" : wanted, Integer.MAX_VALUE, kameletsVersion)
                    .get("matches");
            Set<String> schemes = new HashSet<>();
            for (int i = 0; i < one.size(); i++) {
                JsonObject o = (JsonObject) one.get(i);
                String key = o.getString("kind") + ":" + o.getString("name");
                if ("component".equals(o.getString("kind"))) {
                    schemes.add(o.getString("name"));
                } else if ("header".equals(o.getString("kind"))) {
                    continue;
                }
                found.merge(key, 1, Integer::sum);
                places.merge(key, i, Integer::sum);
                // with what a word says of it: jms for artemis has the note that a broker is reached with jms
                if (!entries.containsKey(key) || o.containsKey("note")) {
                    entries.put(key, o);
                }
            }
            components.add(schemes);
        }
        if (!headers) {
            List<String> all = new ArrayList<>(entries.keySet());
            all.removeIf(key -> found.get(key) < rest.size());
            all.sort(Comparator.comparingInt((String key) -> FIND_KINDS.indexOf(key.substring(0, key.indexOf(':'))))
                    .thenComparingInt(places::get));
            Map<String, Integer> perKind = new HashMap<>();
            for (String key : all) {
                if (perKind.merge(key.substring(0, key.indexOf(':')), 1, Integer::sum) <= max) {
                    matches.add(entries.get(key));
                }
            }
        }
        String first = null;
        if (matches.isEmpty() && (headers || !kindWord && (wanted == null || "component".equals(wanted)))) {
            for (List<CatalogNameIndex.Header> same : CatalogNameIndex.of(catalog).headersWithWords(rest, components)
                    .values()) {
                if (matches.size() < max) {
                    matches.add(headerMatch(same));
                    first = first != null ? first : same.get(0).model().getName();
                } else {
                    moreHeaders.add(same.get(0).model().getName());
                }
            }
        }
        return first;
    }

    /**
     * A message header as camel_catalog_find returns it: what the catalog says of it, and the components that have it.
     */
    private static JsonObject headerMatch(List<CatalogNameIndex.Header> same) {
        JsonObject o = new JsonObject();
        o.put("kind", "header");
        o.put("name", same.get(0).model().getName());
        o.put("components", new JsonArray(same.stream().map(CatalogNameIndex.Header::component).toList()));
        o.putAll(headerToJson(same.get(0).model()));
        return o;
    }

    /**
     * The built-in beans whose name, type, interface, title or description contains the term, exact interface and name
     * matches first.
     */
    static List<PojoBeanModel> findBeans(CamelCatalog catalog, String term) {
        String t = term.toLowerCase(Locale.ROOT).trim();
        List<PojoBeanModel> exact = new ArrayList<>();
        List<PojoBeanModel> partial = new ArrayList<>();
        for (String name : catalog.findBeansNames()) {
            PojoBeanModel bean = catalog.pojoBeanModel(name);
            if (bean == null) {
                continue;
            }
            String iface = bean.getInterfaceType() != null ? bean.getInterfaceType() : "";
            String ifaceSimple = iface.substring(iface.lastIndexOf('.') + 1).toLowerCase(Locale.ROOT);
            if (name.equalsIgnoreCase(t) || ifaceSimple.equals(t) || iface.equalsIgnoreCase(t)
                    || String.valueOf(bean.getJavaType()).equalsIgnoreCase(t)) {
                exact.add(bean);
            } else if ((name + " " + bean.getJavaType() + " " + iface + " " + bean.getTitle() + " "
                        + bean.getDescription())
                    .toLowerCase(Locale.ROOT).contains(t)) {
                partial.add(bean);
            }
        }
        exact.addAll(partial);
        return exact;
    }

    /** The built-in beans of an interface (by simple or full name), as "Name (javaType)" strings. */
    public static List<String> beansOfInterface(CamelCatalog catalog, String interfaceName) {
        List<String> answer = new ArrayList<>();
        if (catalog == null || interfaceName == null) {
            return answer;
        }
        String simple = interfaceName.substring(interfaceName.lastIndexOf('.') + 1);
        try {
            for (PojoBeanModel bean : findBeans(catalog, simple)) {
                String iface = bean.getInterfaceType() != null ? bean.getInterfaceType() : "";
                if (iface.equals(interfaceName) || iface.endsWith("." + simple)) {
                    answer.add(bean.getName() + " (" + bean.getJavaType() + ")");
                }
            }
        } catch (Exception e) {
            // an older catalog without bean metadata
        }
        return answer;
    }

    /** The languages whose script variables are documented, by their catalog name (js is javascript, java is joor). */
    private static final List<String> SCRIPT_LANGUAGES
            = List.of("groovy", "js", "python", "python3", "quickjs", "java", "template");

    /** The template components that bind the same variable map, answered by the template card. */
    private static final List<String> TEMPLATE_COMPONENTS
            = List.of("velocity", "freemarker", "mvel", "mustache", "chunk", "stringtemplate", "thymeleaf", "jslt");

    /**
     * The compact API reference of a core Camel class (Exchange, Message, CamelContext, Registry, ProducerTemplate,
     * Processor, AggregationStrategy, Predicate, Expression, TypeConverter) from the catalog, or the variables a script
     * language binds; null when the name is neither. An older catalog that has no API reference answers from the CLI's
     * own, the API is the same.
     *
     * @param catalog  the catalog
     * @param name     a simple or qualified class name, or a script language (groovy, javascript, python, java)
     * @param explicit whether kind=api was asked for, which makes a miss an error with the names that exist
     */
    static JsonObject apiDoc(CamelCatalog catalog, String name, boolean explicit) {
        String n = name.trim();
        String simple = n.substring(n.lastIndexOf('.') + 1);
        CamelCatalog source = catalog.findApiReferenceNames().isEmpty() ? ownCatalog() : catalog;
        List<String> names = source.findApiReferenceNames();
        String match = names.stream().filter(c -> c.equalsIgnoreCase(simple)).findFirst().orElse(null);
        if (match != null) {
            ApiReferenceModel model = source.apiReferenceModel(match);
            if (model != null && (n.equals(simple) || model.getJavaType().equalsIgnoreCase(n))) {
                return apiReferenceDoc(catalog, model, names);
            }
        }
        String lang = n.toLowerCase(Locale.ROOT);
        if ("joor".equals(lang)) {
            lang = "java";
        } else if ("javascript".equals(lang)) {
            lang = "js";
        } else if (TEMPLATE_COMPONENTS.contains(lang)) {
            // the mvel component is a template; the mvel language is asked for without kind and answers as a language
            lang = "template";
        }
        JsonObject script = scriptVariables(lang);
        if (script != null) {
            script.put("apis", new JsonArray(apiNames(names)));
            return script;
        }
        if (explicit) {
            JsonObject err = error("No API reference for '" + name + "'");
            err.put("apis", new JsonArray(apiNames(names)));
            return err;
        }
        return null;
    }

    /** The names an api lookup answers: the class cards and the script languages. */
    private static List<String> apiNames(List<String> classNames) {
        List<String> answer = new ArrayList<>(classNames);
        answer.addAll(SCRIPT_LANGUAGES);
        return answer;
    }

    /** The catalog of the CLI's own Camel version, created on first use (the holder idiom, no locking needed). */
    private static final class OwnCatalog {
        static final CamelCatalog CATALOG = new DefaultCamelCatalog();
    }

    /** The catalog of the CLI's own Camel version, for the API reference an older catalog does not carry. */
    private static CamelCatalog ownCatalog() {
        return OwnCatalog.CATALOG;
    }

    /**
     * The card of a core class: the class description with its common mistakes, then the methods, the important ones
     * first, each with the signatures of its overloads, a one-line description and examples. For an interface the
     * built-in implementations of the catalog come along, so AggregationStrategy also says which strategies exist.
     */
    private static JsonObject apiReferenceDoc(CamelCatalog catalog, ApiReferenceModel model, List<String> names) {
        JsonObject result = new JsonObject();
        result.put("kind", "api");
        result.put("name", model.getName());
        result.put("javaType", model.getJavaType());
        if (model.getDescription() != null) {
            result.put("description", model.getDescription());
        }
        JsonArray methods = new JsonArray();
        List<ApiReferenceModel.ApiMethodOptionModel> sorted = new ArrayList<>(model.getOptions());
        sorted.sort(Comparator.comparing((ApiReferenceModel.ApiMethodOptionModel m) -> !m.isImportant())
                .thenComparing(ApiReferenceModel.ApiMethodOptionModel::getName));
        for (ApiReferenceModel.ApiMethodOptionModel m : sorted) {
            JsonObject o = new JsonObject();
            o.put("name", m.getName());
            o.put("signatures", new JsonArray(m.getSignatures()));
            if (m.getDescription() != null) {
                o.put("description", m.getDescription());
            }
            if (!m.getExamples().isEmpty()) {
                o.put("examples", new JsonArray(m.getExamples()));
            }
            if (m.isDeprecated()) {
                o.put("deprecated", true);
            }
            methods.add(o);
        }
        result.put("methods", methods);
        List<String> implementations = beansOfInterface(catalog, model.getJavaType());
        if (!implementations.isEmpty()) {
            result.put("implementations", new JsonArray(implementations));
            result.put("implementationsHint", "built-in beans to declare and use instead of writing one; camel_catalog_doc"
                                              + " kind=bean gives the options of each");
        }
        result.put("apis", new JsonArray(apiNames(names)));
        return result;
    }

    /**
     * The variables a script language binds, hand-written because each language binds its own set with its own names
     * (the CamelContext is camelContext in groovy and context in javascript, the exchange properties exchangeProperties
     * and properties), and how a script reaches the Camel API and a registry bean from them; null for a language that
     * is not a script.
     */
    static JsonObject scriptVariables(String language) {
        JsonObject variables = new JsonObject();
        String note;
        switch (language) {
            case "groovy" -> {
                variables.put("exchange", "the Exchange");
                variables.put("message",
                        "the message (exchange.getMessage()); request is an alias, in is an alias (older names)");
                variables.put("body", "the message body");
                variables.put("headers", "the message headers (Map); header is an alias");
                variables.put("variables", "the exchange variables (Map); variable is an alias");
                variables.put("exchangeProperties", "the exchange properties (Map); exchangeProperty is an alias");
                variables.put("exception", "the exception when the exchange failed, else null");
                variables.put("camelContext", "the CamelContext");
                variables.put("attachments", "the message attachments (Map)");
                variables.put("log", "an SLF4J logger");
                variables.put("response", "the out message, only when one exists; out is an alias");
                note = "The value of the last statement is the result. A registry bean is not a variable: use"
                       + " camelContext.registry.lookupByName('myBean'). Setting body or headers in the script"
                       + " does not change the message: use message.body = ... or message.setHeader(name, value)."
                       + " Groovy property syntax works on the Camel API: message.body, exchange.context.registry.";
            }
            case "js", "python" -> {
                variables.put("exchange", "the Exchange");
                variables.put("context", "the CamelContext (not camelContext)");
                variables.put("exchangeId", "the exchange id");
                variables.put("message", "the message (exchange.getMessage())");
                variables.put("headers", "the message headers (Map)");
                variables.put("properties", "the exchange properties (Map)");
                variables.put("body", "the message body");
                note = "The value of the last expression is the result, converted to the expected type. A registry"
                       + " bean is context.getRegistry().lookupByName('myBean'). To change the message call"
                       + " message.setBody(...) or message.setHeader(name, value), not body = ...";
            }
            case "python3" -> {
                variables.put("exchangeId", "the exchange id");
                variables.put("headers", "the message headers (dict)");
                variables.put("properties", "the exchange properties (dict)");
                variables.put("body", "the message body");
                variables.put("exchange", "the Exchange, only when the language was created with host access");
                variables.put("message", "the message, only with host access");
                variables.put("context", "the CamelContext, only with host access");
                note = "The value of the last expression is the result. Without host access there are no Java"
                       + " objects: work with body, headers and properties as values.";
            }
            case "quickjs" -> {
                variables.put("body", "the message body as a JSON value");
                variables.put("headers", "the message headers as a JSON object");
                variables.put("properties", "the exchange properties as a JSON object");
                variables.put("exchangeId", "the exchange id");
                variables.put("variables", "the exchange variables as a JSON object");
                variables.put("exception", "{type, message} when the exchange failed, else null");
                note = "A sandboxed JavaScript: the values are JSON copies, there is no exchange, message or"
                       + " context object and no Java API; the result of the script is the value.";
            }
            case "java" -> {
                variables.put("context", "the CamelContext");
                variables.put("exchange", "the Exchange");
                variables.put("message", "the message (exchange.getMessage())");
                variables.put("body", "the message body (Object)");
                variables.put("optionalBody", "the body as Optional");
                note = "The java (joor) language compiles the script as the body of a method with these parameters;"
                       + " bodyAs(String.class) converts the body, #bean:myBean is replaced by the registry bean, and a"
                       + " script without return returns its last expression.";
            }
            case "template" -> {
                variables.put("body", "the message body");
                variables.put("headers", "the message headers (Map); header is an alias");
                variables.put("variables", "the exchange variables (Map); variable is an alias");
                variables.put("exception", "the exception when the exchange failed, else null");
                variables.put("exchange", "the Exchange, only with allowContextMapAll=true");
                variables.put("request", "the message, only with allowContextMapAll=true; in is an alias");
                variables.put("exchangeProperties", "the exchange properties (Map), only with allowContextMapAll=true;"
                                                    + " exchangeProperty is an alias");
                variables.put("camelContext", "the CamelContext, only with allowContextMapAll=true");
                variables.put("response", "the out message, only with allowContextMapAll=true and when one exists;"
                                          + " out is an alias");
                note = "The variables of the template components (" + String.join(", ", TEMPLATE_COMPONENTS)
                       + "): by default only"
                       + " body, headers, variables and exception; allowContextMapAll=true on the endpoint adds the"
                       + " exchange, the message, the properties and the CamelContext.";
            }
            default -> {
                return null;
            }
        }
        JsonObject result = new JsonObject();
        result.put("kind", "api");
        result.put("name", language);
        result.put("title", "template".equals(language)
                ? "Template variables" : ("js".equals(language) ? "javascript" : language) + " script variables");
        result.put("variables", variables);
        result.put("note", note);
        return result;
    }

    /** The documentation of a built-in bean: type, interface, options, and how it is declared and used in YAML. */
    static JsonObject beanDoc(CamelCatalog catalog, PojoBeanModel bm, String name) {
        JsonObject result = new JsonObject();
        result.put("kind", "bean");
        result.put("name", bm.getName());
        result.put("title", bm.getTitle());
        result.put("description", bm.getDescription());
        result.put("javaType", bm.getJavaType());
        String iface = bm.getInterfaceType();
        if (iface != null) {
            result.put("interfaceType", iface);
        }
        if (bm.getArtifactId() != null) {
            result.put("artifactId", bm.getArtifactId());
        }
        JsonArray options = new JsonArray();
        for (var opt : bm.getOptions()) {
            JsonObject o = new JsonObject();
            o.put("name", opt.getName());
            o.put("type", opt.getType());
            if (opt.getDescription() != null) {
                o.put("description", opt.getDescription());
            }
            if (opt.getDefaultValue() != null) {
                o.put("defaultValue", String.valueOf(opt.getDefaultValue()));
            }
            options.add(o);
        }
        result.put("options", options);
        String beanName = Character.toLowerCase(bm.getName().charAt(0)) + bm.getName().substring(1);
        String declare = "- beans:\n    - name: " + beanName + "\n      type: \"#class:" + bm.getJavaType() + "\""
                         + (options.isEmpty()
                                 ? "" : "\n      properties:\n        " + ((JsonObject) options.get(0)).getString("name")
                                        + ": ...");
        String use;
        String ifaceSimple = iface != null ? iface.substring(iface.lastIndexOf('.') + 1) : "";
        switch (ifaceSimple) {
            case "AggregationStrategy" -> use = "aggregate: {aggregationStrategy: " + beanName
                                                + ", ...} (also split, multicast, recipientList, enrich, pollEnrich)";
            case "AggregationRepository" -> use = "aggregate: {aggregationRepository: " + beanName + ", ...}";
            case "IdempotentRepository" -> use = "idempotentConsumer: {idempotentRepository: " + beanName + ", ...}";
            case "Processor" -> use = "- process: {ref: " + beanName + "}";
            case "LoadBalancer" -> use = "loadBalance: {customLoadBalancer: {ref: " + beanName + "}}";
            case "ExceptionPolicyStrategy", "RedeliveryPolicy" -> use = "errorHandler / onException options";
            default -> use = "the option that takes a " + (iface != null ? iface : "bean") + ", by the bean name " + beanName;
        }
        result.put("declare", declare);
        result.put("use", use);
        return result;
    }

    private static JsonObject summary(String kind, String name, String title, String description, String label) {
        JsonObject o = new JsonObject();
        o.put("kind", kind);
        o.put("name", name);
        o.put("title", title);
        if (description != null) {
            o.put("description", description);
        }
        if (label != null) {
            o.put("label", label);
        }
        return o;
    }

    /**
     * Checks an endpoint URI against the catalog the way the YAML validator does on a write: the component is taken
     * from the scheme, the path is parsed against the component's syntax and every option is checked. The problems come
     * back in words, with the closest real option name or the allowed values, and the options the URI uses come with
     * their documentation so a follow-up needs no second call.
     */
    public static JsonObject validateEndpoint(CamelCatalog catalog, String endpoint) {
        int colon = endpoint.indexOf(':');
        if (colon <= 0) {
            return error("Not an endpoint URI (scheme:path?options expected): " + endpoint);
        }
        String scheme = endpoint.substring(0, colon).toLowerCase(Locale.ROOT);
        ComponentModel cm = catalog.componentModel(scheme);
        if (cm == null) {
            JsonObject err = error("Camel has no component named '" + scheme + "'");
            List<String> similar = catalog.suggestComponentNames(scheme, 5);
            if (!similar.isEmpty()) {
                err.put("suggestions", new JsonArray(similar));
                err.put("hint", "Check again with one of those schemes, e.g. '" + similar.get(0)
                                + endpoint.substring(colon) + "'.");
            }
            return err;
        }
        JsonObject result = new JsonObject();
        result.put("kind", "component");
        result.put("name", scheme);
        result.put("title", cm.getTitle());
        result.put("endpoint", endpoint);
        if (cm.getSyntax() != null) {
            result.put("syntax", cm.getSyntax());
            result.put("uriSyntax", uriSyntax(cm));
        }
        EndpointValidationResult validation;
        try {
            validation = catalog.validateEndpointProperties(endpoint, false, false, false);
        } catch (Exception e) {
            result.put("valid", false);
            result.put("problems", new JsonArray(List.of("Cannot parse the URI: " + e.getMessage())));
            return result;
        }
        List<String> problems = endpointProblems(validation);
        List<String> warnings = new ArrayList<>();
        if (validation.getDeprecated() != null) {
            for (String name : validation.getDeprecated()) {
                warnings.add("Option '" + name + "' is deprecated");
            }
        }
        if (validation.getDefaultValues() != null) {
            for (Map.Entry<String, String> entry : validation.getDefaultValues().entrySet()) {
                warnings.add("Option '" + entry.getKey() + "' is set to its default value " + entry.getValue());
            }
        }
        result.put("valid", problems.isEmpty());
        result.put("problems", new JsonArray(problems));
        if (!warnings.isEmpty()) {
            result.put("warnings", new JsonArray(warnings));
        }
        // the options the URI uses (path parts included), with their catalog documentation
        Map<String, String> used;
        try {
            used = catalog.endpointProperties(endpoint);
        } catch (Exception e) {
            used = Map.of();
        }
        JsonArray options = new JsonArray();
        if (cm.getEndpointOptions() != null) {
            for (BaseOptionModel opt : cm.getEndpointOptions()) {
                if (used.containsKey(opt.getName())) {
                    JsonObject o = optionToJson(opt, "endpoint");
                    o.put("value", used.get(opt.getName()));
                    options.add(o);
                }
            }
        }
        result.put("usedOptions", options);
        result.put("message", problems.isEmpty()
                ? "The URI is valid for the " + scheme + " component"
                : problems.size() + " problem(s); fix them before using the URI");
        return result;
    }

    /** The problems of an endpoint validation in words, one per entry, with suggestions and allowed values. */
    public static List<String> endpointProblems(EndpointValidationResult r) {
        List<String> problems = new ArrayList<>();
        if (r.getSyntaxError() != null) {
            problems.add("Syntax error: " + r.getSyntaxError());
        }
        if (r.getUnknownComponent() != null) {
            problems.add("Unknown component: " + r.getUnknownComponent());
        }
        if (r.getIncapable() != null) {
            problems.add("Cannot validate: " + r.getIncapable());
        }
        if (r.getUnknown() != null) {
            for (String name : r.getUnknown()) {
                StringBuilder sb = new StringBuilder("Unknown option '").append(name).append("'");
                // the catalog suggests the closest names itself (edit distance, CAMEL-24666)
                String[] suggestions = r.getUnknownSuggestions() != null ? r.getUnknownSuggestions().get(name) : null;
                if (suggestions != null && suggestions.length > 0) {
                    sb.append(". Did you mean: ").append(Arrays.asList(suggestions));
                }
                problems.add(sb.toString());
            }
        }
        if (r.getRequired() != null) {
            for (String name : r.getRequired()) {
                problems.add("Missing required option '" + name + "'");
            }
        }
        if (r.getInvalidEnum() != null) {
            for (Map.Entry<String, String> entry : r.getInvalidEnum().entrySet()) {
                StringBuilder sb = new StringBuilder("Invalid value '").append(entry.getValue())
                        .append("' for option '").append(entry.getKey()).append("'");
                String[] choices = r.getInvalidEnumChoices() != null ? r.getInvalidEnumChoices().get(entry.getKey()) : null;
                if (choices != null) {
                    sb.append(". Possible values: ").append(Arrays.asList(choices));
                }
                problems.add(sb.toString());
            }
        }
        addInvalid(problems, r.getInvalidBoolean(), "boolean");
        addInvalid(problems, r.getInvalidInteger(), "integer");
        addInvalid(problems, r.getInvalidNumber(), "number");
        addInvalid(problems, r.getInvalidDuration(), "duration");
        addInvalid(problems, r.getInvalidReference(), "reference (#bean)");
        addInvalid(problems, r.getInvalidMap(), "map");
        addInvalid(problems, r.getInvalidArray(), "array");
        if (r.getNotConsumerOnly() != null) {
            for (String name : r.getNotConsumerOnly()) {
                problems.add("Option '" + name + "' is a producer option; not for a from (consumer) endpoint");
            }
        }
        if (r.getNotProducerOnly() != null) {
            for (String name : r.getNotProducerOnly()) {
                problems.add("Option '" + name + "' is a consumer option; not for a to (producer) endpoint");
            }
        }
        return problems;
    }

    private static void addInvalid(List<String> problems, Map<String, String> invalid, String type) {
        if (invalid != null) {
            for (Map.Entry<String, String> entry : invalid.entrySet()) {
                problems.add("Invalid " + type + " value '" + entry.getValue() + "' for option '" + entry.getKey() + "'");
            }
        }
    }

    /**
     * The hint naming each doc page with the call that returns it: a model given docPage=<page> asked for the page by
     * another name instead (kamelet-custom for how to write a Kamelet).
     */
    private static String pagesHint(List<JsonObject> docPages, String key) {
        // key is the field of a page with its name
        StringBuilder sb = new StringBuilder();
        for (JsonObject p : docPages) {
            String page = p.getString(key);
            if (page == null) {
                continue;
            }
            sb.append(sb.isEmpty() ? "" : "; ").append("docPage=").append(page);
            if (p.getString("title") != null) {
                sb.append(": ").append(p.getString("title"));
            }
        }
        return sb.isEmpty()
                ? "docPage=<" + key + "> returns that documentation page as text"
                : sb + " (each returned as text)";
    }

    static JsonObject error(String message) {
        JsonObject err = new JsonObject();
        err.put("error", message);
        return err;
    }

    /**
     * The suggestions, or the name that is a typo away from the given one when the catalog suggests nothing: kafak is
     * kafka (CAMEL-26932). The suggestions match by name, alias and title, which a misspelled name has none of.
     */
    static List<String> withNearSpelling(String name, List<String> suggestions, Collection<String> names) {
        if (!suggestions.isEmpty()) {
            return suggestions;
        }
        String closest = ArtifactUtils.closest(name, names);
        return closest != null ? List.of(closest) : suggestions;
    }

    /** A Java class name, simple or with its package: OllamaChatModel, dev.langchain4j.model.ollama.OllamaChatModel. */
    private static final Pattern CLASS_NAME = Pattern.compile("(?:[a-z][a-z0-9_]*\\.)*([A-Z][a-z0-9]+[A-Z][A-Za-z0-9]*)");
    /** A model class of LangChain4j: the components take its provider and options instead of a bean of it. */
    private static final Pattern LANGCHAIN4J_MODEL = Pattern.compile("[A-Za-z0-9]*?(Chat|Embedding)Model");
    static final String PROVIDER_SECTION = "Configuring the model by provider";
    /** The most components named by {@link #libraryClass}. */
    private static final int MAX_MENTIONS = 3;

    /**
     * A name the catalog has not got, that is a Java class of a library: the error says so, and where the docs of the
     * components name it. The text is in the error, so the note for a repeated call and its refusal say it too. In the
     * local-model benchmark (qwen4, Dec 2026) the model asked for a bean OllamaChatModel up to 15 times in a step,
     * although the doc section it had read said that langchain4j-chat needs no bean of the model class.
     */
    static void libraryClass(CamelCatalog catalog, String name, JsonObject answer) {
        Matcher m = name != null ? CLASS_NAME.matcher(name.trim()) : null;
        if (m == null || !m.matches()) {
            return;
        }
        String simple = m.group(1);
        // a catalog of an old Camel version has no doc pages: those of the Camel CLI name the class too
        CamelCatalog docs = catalog.asciiDoc("log-component") != null ? catalog : new DefaultCamelCatalog();
        String note = null;
        Matcher model = LANGCHAIN4J_MODEL.matcher(simple);
        if (model.matches()) {
            String component = "Chat".equals(model.group(1)) ? "langchain4j-chat" : "langchain4j-embeddings";
            if (docSections(docs.asciiDoc(component + "-component")).stream()
                    .anyMatch(s -> PROVIDER_SECTION.equals(s.title()))) {
                note = simple + " is a model class of LangChain4j, not a bean of the Camel catalog. " + component
                       + " needs no bean of it: it takes the provider and the model options, in application.properties"
                       + " or on the endpoint. Read camel_catalog_doc name=" + component + " docPage=\"" + PROVIDER_SECTION
                       + "\"";
            }
        }
        if (note == null) {
            List<String> where = mentionedIn(docs, simple);
            if (!where.isEmpty()) {
                note = simple + " is not a bean of the Camel catalog: it is a class of a library. The docs that name it: "
                       + String.join("; ", where);
            }
        }
        if (note != null) {
            answer.put("error", answer.getString("error") + ". " + note);
        }
    }

    /** The components whose doc names the class, each with the sections that do: name=x docPage="Section". */
    private static List<String> mentionedIn(CamelCatalog catalog, String simple) {
        Pattern word = Pattern.compile("\\b" + Pattern.quote(simple) + "\\b");
        List<String> answer = new ArrayList<>();
        for (String component : catalog.findComponentNames()) {
            String adoc = catalog.asciiDoc(component + "-component");
            if (adoc == null || !adoc.contains(simple) || !word.matcher(adoc).find()) {
                continue;
            }
            List<String> titles = docSections(adoc).stream().filter(s -> word.matcher(s.own()).find())
                    .map(s -> "\"" + s.title() + "\"").limit(MAX_MENTIONS).toList();
            answer.add("camel_catalog_doc name=" + component
                       + (titles.isEmpty() ? "" : " docPage=" + String.join(" or ", titles)));
            if (answer.size() == MAX_MENTIONS) {
                break;
            }
        }
        return answer;
    }

    /** Whether the answer is a {@link #notFound(String, String, List)} error: the name is not one of that kind. */
    private static boolean notFound(JsonObject answer) {
        return answer.get("error") instanceof String error && error.contains(" not found: ");
    }

    /**
     * Error for a catalog lookup that found nothing, with the names the catalog suggests for the term (a protocol or
     * product name such as mqtt or s3) so the next call can use one of them.
     */
    private static JsonObject notFound(String kind, String name, List<String> suggestions) {
        JsonObject err = error(kind + " not found: " + name);
        if (!suggestions.isEmpty()) {
            err.put("suggestions", new JsonArray(suggestions));
        }
        return err;
    }

    private static void addCommonModelFields(JsonObject result, BaseModel<?> model) {
        if (model.getFirstVersion() != null) {
            result.put("since", model.getFirstVersion());
        }
        if (model.getSupportLevel() != null) {
            result.put("supportLevel", model.getSupportLevel().name());
        }
        if (model.isNativeSupported()) {
            result.put("nativeSupported", true);
        }
        if (model.isDeprecated()) {
            result.put("deprecated", true);
            if (model.getDeprecatedSince() != null) {
                result.put("deprecatedSince", model.getDeprecatedSince());
            }
            if (model.getDeprecationNote() != null) {
                result.put("deprecationNote", model.getDeprecationNote());
            }
        }
        if (!model.getBodyTypes().isEmpty()) {
            // what the body is after the step and what it needs, which the options do not say (CAMEL-24961)
            result.put("bodyTypes", bodyTypes(model.getBodyTypes()));
            result.put("bodyTypesHint", BODY_TYPES_HINT);
        }
    }

    /**
     * The fake worlds of camel-test-dst of a component, as the catalog has them (@DstWorld): the class, the fake, what
     * it covers, the faults it injects, the invariants the tests check, the issues it reproduces and its tests
     * (CAMEL-27257). Empty lists are left out.
     */
    public static JsonArray dstWorlds(List<DstWorldModel> worlds) {
        JsonArray answer = new JsonArray();
        for (DstWorldModel w : worlds) {
            JsonObject o = new JsonObject();
            o.put("name", w.getName());
            o.put("javaType", w.getJavaType());
            o.put("fake", w.getFake());
            putList(o, "covers", w.getCovers());
            putList(o, "faults", w.getFaults());
            putList(o, "invariants", w.getInvariants());
            putList(o, "issues", w.getIssues());
            putList(o, "tests", w.getTests());
            answer.add(o);
        }
        return answer;
    }

    private static void putList(JsonObject o, String key, List<String> values) {
        if (values != null && !values.isEmpty()) {
            o.put(key, new JsonArray(values));
        }
    }

    /**
     * The body types a line per side, as compact as the options are: the carriers, the Java type, the format, the
     * description, the option that names its class, the body for other option values, and the options that make it not
     * known (CAMEL-24961).
     */
    public static JsonObject bodyTypes(Map<String, BodyTypeModel> bodyTypes) {
        JsonObject answer = new JsonObject();
        for (Map.Entry<String, BodyTypeModel> entry : bodyTypes.entrySet()) {
            BodyTypeModel side = entry.getValue();
            StringBuilder line = new StringBuilder(
                    side.getFrom() != null ? from(side.getFrom()) : carriers(side.getCarriers(), side.getJavaType()));
            if (side.getFormat() != null) {
                line.append(", as ").append(side.getFormat());
            }
            if (side.getDescription() != null) {
                line.append(". ").append(side.getDescription());
            }
            if (side.getJavaTypeOption() != null) {
                // the option names the class of the body, whatever the other options say (CAMEL-25928)
                line.append(". With ").append(side.getJavaTypeOption())
                        .append(" set: an object of the class it names, or null");
            }
            if (!side.getByOption().isEmpty()) {
                List<String> values = new ArrayList<>();
                for (BodyTypeModel.OptionBodyTypeModel option : side.getByOption()) {
                    // * is any value of the option, as variableReceive (CAMEL-25928)
                    String value = option.getOption()
                                   + (BodyTypeModel.ANY_VALUE.equals(option.getValue()) ? " set" : "=" + option.getValue())
                                   + ": " + carriers(option.getCarriers(), option.getJavaType());
                    if (option.getJavaTypeOption() != null) {
                        value += ", or an object of the class " + option.getJavaTypeOption() + " names when it is set";
                    }
                    values.add(value);
                }
                line.append(". With ").append(String.join("; ", values));
            }
            if (!side.getDependsOn().isEmpty()) {
                line.append(". Not known when ").append(orList(side.getDependsOn())).append(" is set");
            }
            answer.put(entry.getKey(), line.toString());
        }
        return answer;
    }

    /** The body of an EIP that is the body of another model: the side of the model it comes from (CAMEL-25928). */
    private static String from(String side) {
        return switch (side) {
            case BodyTypeModel.EXPRESSION_IN -> "what its expression reads";
            case BodyTypeModel.EXPRESSION_OUT -> "the result of its expression";
            case BodyTypeModel.MARSHAL_IN -> "what its data format marshals";
            case BodyTypeModel.MARSHAL_OUT -> "what its data format marshals to";
            case BodyTypeModel.UNMARSHAL_IN -> "what its data format unmarshals";
            case BodyTypeModel.UNMARSHAL_OUT -> "what its data format unmarshals to";
            case BodyTypeModel.PRODUCER_IN -> "what the producer of its endpoint sends";
            case BodyTypeModel.PRODUCER_OUT -> "what the producer of its endpoint leaves";
            case BodyTypeModel.CONSUMER_OUT -> "what the consumer of its endpoint receives";
            case BodyTypeModel.TRANSFORMER_IN -> "what its data type transformer transforms";
            case BodyTypeModel.TRANSFORMER_OUT -> "what its data type transformer makes";
            case BodyTypeModel.FROM_STEPS -> "what its steps end with";
            default -> "the " + side + " of another model";
        };
    }

    private static String carriers(List<String> carriers, String javaType) {
        if (carriers.isEmpty()) {
            // the build rejects a side without carriers, but a catalog read from elsewhere may have one
            return "unknown";
        }
        String answer = orList(carriers);
        return javaType != null ? answer + " (" + javaType + ")" : answer;
    }

    private static String orList(List<String> values) {
        return values.size() == 1
                ? values.get(0)
                : String.join(", ", values.subList(0, values.size() - 1)) + " or " + values.get(values.size() - 1);
    }

    /**
     * The rules of an endpoint URI for this component, spelled out with its own path parts: what a small model gets
     * wrong most is a path option written as a query parameter or the other way round, and the YAML form.
     */
    public static String uriSyntax(ComponentModel model) {
        List<String> path = new ArrayList<>();
        if (model.getEndpointOptions() != null) {
            for (BaseOptionModel opt : model.getEndpointOptions()) {
                if ("path".equals(opt.getKind())) {
                    path.add(opt.getName());
                }
            }
        }
        StringBuilder sb = new StringBuilder();
        sb.append("URI: ").append(model.getSyntax()).append("?option=value&option=value. ");
        if (path.isEmpty()) {
            sb.append("The path has no options; ");
        } else {
            sb.append("The path options (").append(String.join(", ", path))
                    .append(") go in the path, never as ?name=value; ");
        }
        sb.append("every other endpoint option is a query parameter after ?, separated by &.")
                .append(" In YAML DSL: uri: ").append(model.getScheme()).append(":<path> plus a parameters: map of the")
                .append(" query options (or the full URI in uri). Values may use {{property.placeholders}};")
                .append(" wrap a value containing & or + in RAW(value). Component options (scope component) are")
                .append(" set in application.properties as camel.component.").append(model.getScheme())
                .append(".<option>=value, not on the URI.");
        return sb.toString();
    }

    /**
     * Where the component goes in a route, which a description such as "Read and write files" does not say: a consumer
     * is a from:, a producer is a to:, and reading once in the middle of a route is the poll EIP.
     */
    static String usage(ComponentModel model) {
        if (model.isConsumerOnly()) {
            return "consumer only: use it as from: (a route starts from it); it cannot be used as a to:";
        }
        if (model.isProducerOnly()) {
            return "producer only: use it as a to: (send to it); it cannot start a route";
        }
        String answer = "from: consumes (reads or receives, starts a route); to: produces (writes or sends); to consume one"
                        + " message in the middle of a route use the poll EIP (poll: {uri: ...}), or pollEnrich";
        if ("file".equals(model.getScheme())) {
            // a lookup table the route needs is read, not consumed: the poll EIP moves the file when it has no noop
            answer += "; to read a data file the route needs, such as a lookup table, use the constant language with"
                      + " resource:file: (such as setVariable with constant: resource:file:stock.json)";
        }
        return answer;
    }

    /**
     * How to pick the one element of a JSON list by a field: the answer of camel_catalog_doc jsonpath says it first.
     */
    static final String JSONPATH_ONE_ELEMENT = "to pick the one element of a list by a field, write a filter with"
                                               + " resultType: java.util.Map, such as expression: \"$[?(@.orderId =="
                                               + " '${header.id}')]\" and resultType: java.util.Map: the element when one"
                                               + " matches, null when none or several do (an index after the filter gives"
                                               + " an empty list); camel_catalog_sample jsonpath shows it in a route";

    /** How many options of a component are listed in full when no filter is given (CAMEL-25541). */
    static final int DEFAULT_OPTIONS_LIMIT = 20;

    /**
     * The longest answer, in characters: activemq listed 88 options in 38 K characters, which a client rejected or
     * spilled to a file instead of showing it to the model (CAMEL-25541). Raised from 16000 for the body types
     * (CAMEL-24961), which the jms components have on four sides. The AI panel of the TUI hands tool results of this
     * length to its model uncut.
     */
    public static final int MAX_ANSWER_LENGTH = 18000;

    /** How much of the text of a page a cut answer keeps at least, before its lists are cut. */
    static final int MIN_DOC_KEPT = 8000;

    /**
     * The main option group that configures what a component uses under camel run or Camel Main: platform-http listens
     * on the camel.server.* port, which none of its own options sets.
     */
    private static final Map<String, String> MAIN_CONFIG_GROUPS = Map.of("platform-http", "camel.server");

    /** What a component answer needs besides the model: the catalog, the filter, the option limit and the page. */
    private record ComponentAnswer(CamelCatalog catalog, String filter, int limit, List<Section> sections) {
    }

    private static JsonObject componentDoc(
            ComponentModel model, ComponentAnswer how, OptionScope scope, boolean includeHeaders, String doc,
            String docExcerpt, List<JsonObject> docPages) {
        String filter = how.filter();
        JsonObject result = new JsonObject();
        result.put("kind", "component");
        result.put("name", model.getScheme());
        result.put("title", model.getTitle());
        result.put("description", model.getDescription());
        if (model.getLabel() != null) {
            result.put("label", model.getLabel());
        }
        if (model.getSyntax() != null) {
            result.put("syntax", model.getSyntax());
            result.put("uriSyntax", uriSyntax(model));
        }
        result.put("consumerOnly", model.isConsumerOnly());
        result.put("producerOnly", model.isProducerOnly());
        result.put("usage", usage(model));
        result.put("remote", model.isRemote());
        result.put("groupId", model.getGroupId());
        result.put("artifactId", model.getArtifactId());
        result.put("version", model.getVersion());
        addCommonModelFields(result, model);
        if (!model.getDstWorlds().isEmpty()) {
            result.put("dstWorlds", dstWorlds(model.getDstWorlds()));
            result.put("dstWorldsHint", DST_WORLDS_HINT);
        }

        if (scope != OptionScope.NONE) {
            putComponentOptions(result, model, how, scope);
        }
        if (includeHeaders && model.getEndpointHeaders() != null && !result.containsKey("matchedHeaders")) {
            // the CamelXxx headers the component reads and sets, with the constant to use from Java (unless the
            // filter matched no option and the headers it matches are listed already)
            JsonArray headers = new JsonArray();
            for (ComponentModel.EndpointHeaderModel h : model.getEndpointHeaders()) {
                headers.add(headerToJson(h));
            }
            result.put("headers", headers);
        }
        if (doc != null) {
            result.put("doc", doc);
        }
        if (docExcerpt != null) {
            // what the options cannot say: the syntax and the essentials, from the component's own page
            result.put("documentation", docExcerpt);
            result.put("documentationHint", "the start of the component's documentation page; includeDoc=true for all of it");
        }
        if (!docPages.isEmpty()) {
            // named with their titles, so a model can tell which one answers its question
            result.put("docPages", new JsonArray(docPages));
            result.put("docPagesHint", pagesHint(docPages, "page"));
        }
        if (!how.sections().isEmpty()) {
            // what the excerpt leaves out is often what decides correctness (the mail useHeader* options, the xslt
            // header parameters), so the page says what else it has, the sections with the filter term first, and
            // what the first ones hold: a title such as Usage says little (CAMEL-25714)
            int matching = DocSectionList.put(result, how.sections(), filter);
            String more = result.containsKey("moreSections") ? "; moreSections by title" : "";
            result.put("sectionsHint", "docPage=<section title> returns that section of the page as text (size in"
                                       + " characters)" + more
                                       + (matching > 0
                                               ? "; the first " + matching + " contain "
                                                 + (several(filter) ? "one of " : "") + "'" + filter + "'"
                                               : ""));
        }
        String mainGroup = MAIN_CONFIG_GROUPS.get(model.getScheme());
        if (mainGroup != null) {
            putMainConfig(result, how, mainGroup);
        }
        return result;
    }

    /**
     * The options of a component: those the scope accepts and the filter matches, the required ones first, then the
     * endpoint options (what a URI takes) and the component options, with their application.properties key. Without a
     * filter only the first {@link #DEFAULT_OPTIONS_LIMIT} are listed in full and the rest by name. A filter that
     * matches nothing gets a note and the closest option names, and the prefix options are always said, as they take
     * keys no option list names (CAMEL-25541).
     */
    private static void putComponentOptions(
            JsonObject result, ComponentModel model, ComponentAnswer how, OptionScope scope) {
        String filter = how.filter();
        List<JsonObject> required = new ArrayList<>();
        List<JsonObject> byName = new ArrayList<>();
        List<JsonObject> others = new ArrayList<>();
        int omitted = 0;
        // most options of a component are also endpoint options of the same name (112 of the 116 common ones of
        // kafka): such an option is listed once, with both scopes and its key, so the key is not past the limit and
        // matchedOptions counts names
        Set<String> componentNames = new HashSet<>();
        if (model.getComponentOptions() != null) {
            model.getComponentOptions().forEach(opt -> componentNames.add(opt.getName()));
        }
        Set<String> endpointListed = new HashSet<>();
        Set<String> endpointOmitted = new HashSet<>();
        // a filter that is (part of) the name of a message header asks for headers: an option that matches it only where
        // its description names such a header (keyName and deleteAfterRead of aws2-s3 name CamelAwsS3Key) is no match,
        // else the headers would never be returned, and the note names such options (CAMEL-27979)
        List<String> headerNames
                = filter != null && !several(filter) ? headerNamesContaining(model, filter) : List.of();
        Set<String> mentionedBy = new LinkedHashSet<>();
        for (String optionScope : List.of("endpoint", "component")) {
            List<? extends BaseOptionModel> options
                    = "endpoint".equals(optionScope) ? model.getEndpointOptions() : model.getComponentOptions();
            if (options == null) {
                continue;
            }
            for (BaseOptionModel opt : options) {
                if (!matchesOptionFilter(opt, filter)) {
                    continue;
                }
                if (!headerNames.isEmpty() && onlyNamesHeaders(opt, filter, headerNames)) {
                    mentionedBy.add(opt.getName());
                    continue;
                }
                boolean endpoint = "endpoint".equals(optionScope);
                if (!endpoint && endpointListed.contains(opt.getName())) {
                    // already listed with its endpoint twin
                    continue;
                }
                if (!scope.accepts(opt, filter)) {
                    // an option of both scopes is counted once (bridgeErrorHandler of timer is advanced on the
                    // endpoint only, so it is listed as a component option)
                    if (endpoint) {
                        endpointOmitted.add(opt.getName());
                        omitted++;
                    } else if (!endpointOmitted.contains(opt.getName())) {
                        omitted++;
                    }
                    continue;
                }
                if (endpoint) {
                    endpointListed.add(opt.getName());
                } else if (endpointOmitted.contains(opt.getName())) {
                    // listed as a component option after all, so not omitted
                    omitted--;
                }
                boolean both = endpoint && componentNames.contains(opt.getName());
                JsonObject o = optionToJson(opt, both ? "endpoint,component" : optionScope);
                if (both || !endpoint) {
                    // the only valid application.properties key of an option: camel.component.<scheme>.* sets a
                    // component option, never an endpoint one
                    o.put("configKey", "camel.component." + model.getScheme() + "." + opt.getName());
                }
                if (opt.isRequired()) {
                    required.add(o);
                } else if (filter != null && containsTerm(opt.getName().toLowerCase(Locale.ROOT), filter)) {
                    // a name match before a match in a description
                    byName.add(o);
                } else {
                    others.add(o);
                }
            }
        }
        List<JsonObject> ordered = new ArrayList<>(required);
        ordered.addAll(byName);
        ordered.addAll(others);
        int max = how.limit() >= 0 ? how.limit() : filter == null ? DEFAULT_OPTIONS_LIMIT : Integer.MAX_VALUE;
        // the required options are always listed
        int listed = Math.min(ordered.size(), Math.max(max, required.size()));
        putOptions(result, new JsonArray(ordered.subList(0, listed)), omitted, scope);
        result.put("matchedOptions", ordered.size());
        if (listed < ordered.size()) {
            Set<String> rest = new LinkedHashSet<>();
            for (JsonObject o : ordered.subList(listed, ordered.size())) {
                rest.add(o.getString("name"));
            }
            result.put("truncated", true);
            result.put("listedOptions", listed);
            result.put("moreOptions", new JsonArray(new ArrayList<>(rest)));
            String omittedHint = result.getString("optionsHint");
            result.put("optionsHint", optionsHint(listed, ordered.size(), omittedHint));
        }
        // a filter of several terms says this for each term that matches nothing, in unmatchedTerms
        if (filter != null && !several(filter) && ordered.isEmpty() && omitted == 0) {
            List<ComponentModel.EndpointHeaderModel> headers = headersMatching(model, filter);
            if (!headers.isEmpty()) {
                putMatchedHeaders(result, headers, filter, mentionedBy);
            } else {
                // an empty list read as "not supported" (smtp + tls, xslt + param): say that nothing matched, and
                // where else to look
                result.put("note", "no option matches '" + filter + "': see closestOptions, prefixOptions and the"
                                   + " sections of the page below (docPage=<section title> returns one)");
                String mainGroup = MAIN_CONFIG_GROUPS.get(model.getScheme());
                if (mainGroup == null || mainKeys(how, mainGroup).isEmpty()) {
                    putElsewhere(how.catalog(), result, filter);
                }
                JsonArray closest = closestOptions(model, filter);
                if (!closest.isEmpty()) {
                    result.put("closestOptions", closest);
                }
            }
        }
        JsonArray prefixOptions = prefixOptions(model);
        if (!prefixOptions.isEmpty()) {
            result.put("prefixOptions", prefixOptions);
        }
    }

    /** Says how many options are listed in full and how to get the others, before the hint about omitted ones. */
    private static String optionsHint(int listed, int matched, String omittedHint) {
        String hint = listed + " of " + matched + " options listed in full (required first, then the endpoint"
                      + " options), the others by name in moreOptions; optionsFilter=<word or option name> returns the"
                      + " matching ones in full, includeOptions=all with limit=<n> lists more";
        return omittedHint != null ? hint + "; " + omittedHint : hint;
    }

    /** Up to this many message headers that a filter matches are listed in full; more are listed by name. */
    static final int MATCHED_HEADERS_LIMIT = 10;

    /** The names of the message headers of a component that contain the filter, in lower case and the longest first. */
    private static List<String> headerNamesContaining(ComponentModel model, String filter) {
        List<String> answer = new ArrayList<>();
        if (model.getEndpointHeaders() != null) {
            for (ComponentModel.EndpointHeaderModel h : model.getEndpointHeaders()) {
                String name = h.getName() != null ? h.getName().toLowerCase(Locale.ROOT) : "";
                if (name.contains(filter)) {
                    answer.add(name);
                }
            }
        }
        // CamelAwsS3KeysToDelete is taken out of a description before CamelAwsS3Key
        answer.sort(Comparator.comparingInt(String::length).reversed());
        return answer;
    }

    /** Whether an option matches the filter only where its description names one of these headers. */
    private static boolean onlyNamesHeaders(BaseOptionModel opt, String filter, List<String> headerNames) {
        if (opt.getDescription() == null || containsLower(opt.getName(), filter) || containsLower(opt.getGroup(), filter)
                || containsLower(opt.getLabel(), filter)) {
            return false;
        }
        String text = opt.getDescription().toLowerCase(Locale.ROOT);
        for (String name : headerNames) {
            text = text.replace(name, " ");
        }
        return !text.contains(filter);
    }

    private static boolean containsLower(String text, String filter) {
        return text != null && text.toLowerCase(Locale.ROOT).contains(filter);
    }

    /**
     * The message headers of a component that a filter matches, by name before by description. A header is not an
     * option, and the filter searched the options only: a model sent optionsFilter=CamelAwsS3Key on aws2-s3 17 times in
     * one step (CAMEL-26572).
     */
    private static List<ComponentModel.EndpointHeaderModel> headersMatching(ComponentModel model, String filter) {
        List<ComponentModel.EndpointHeaderModel> byName = new ArrayList<>();
        List<ComponentModel.EndpointHeaderModel> byDescription = new ArrayList<>();
        if (model.getEndpointHeaders() == null) {
            return byName;
        }
        for (ComponentModel.EndpointHeaderModel h : model.getEndpointHeaders()) {
            String name = h.getName() != null ? h.getName().toLowerCase(Locale.ROOT) : "";
            if (name.equals(filter)) {
                // the header the filter names comes first
                byName.add(0, h);
            } else if (name.contains(filter)) {
                byName.add(h);
            } else if (h.getDescription() != null && h.getDescription().toLowerCase(Locale.ROOT).contains(filter)) {
                byDescription.add(h);
            }
        }
        byName.addAll(byDescription);
        return byName;
    }

    /**
     * The message headers a filter matched when it matched no option, in full. A filter that matches more than
     * {@link #MATCHED_HEADERS_LIMIT}, such as the start of their names (CamelKeycloak matches 67), is a search among
     * them: their names, and the header the filter names in full, so the answer stays as short as one with a few
     * options.
     */
    private static void putMatchedHeaders(
            JsonObject result, List<ComponentModel.EndpointHeaderModel> headers, String filter,
            Set<String> mentionedBy) {
        boolean many = headers.size() > MATCHED_HEADERS_LIMIT;
        JsonArray full = new JsonArray();
        JsonArray names = new JsonArray();
        for (ComponentModel.EndpointHeaderModel h : headers) {
            if (!many || h.getName().equalsIgnoreCase(filter)) {
                full.add(headerToJson(h));
            } else {
                names.add(h.getName());
            }
        }
        String see = full.isEmpty() ? "headerNames" : names.isEmpty() ? "headers" : "headers and headerNames";
        String note = "no option matches '" + filter + "', but " + (headers.size() == 1
                ? "a message header does" : headers.size() + " message headers do")
                      + ": see " + see + ". A header is not set on the URI: set it on the message before a to:"
                      + " (setHeader), or read it after a from: (${header." + headers.get(0).getName() + "})";
        if (!mentionedBy.isEmpty()) {
            note += ". " + (mentionedBy.size() == 1 ? "The option " : "The options ") + String.join(", ", mentionedBy)
                    + (mentionedBy.size() == 1 ? " names " : " name ")
                    + (headers.get(0).getName().equalsIgnoreCase(filter) ? headers.get(0).getName() : "such a header")
                    + " in the description (optionsFilter=<option name> returns an option)";
        }
        result.put("note", note);
        if (!full.isEmpty()) {
            result.put("headers", full);
        }
        result.put("matchedHeaders", headers.size());
        if (!names.isEmpty()) {
            result.put("headerNames", names);
            result.put("headersHint", "optionsFilter=<header name> returns that header in full");
        }
    }

    /** One message header as the tools return it: the name, the constant to use from Java, the type and the group. */
    static JsonObject headerToJson(ComponentModel.EndpointHeaderModel h) {
        JsonObject jo = new JsonObject();
        jo.put("name", h.getName());
        if (h.getConstantName() != null) {
            jo.put("constantName", h.getConstantName());
        }
        if (h.getJavaType() != null) {
            jo.put("javaType", h.getJavaType());
        }
        if (h.getGroup() != null) {
            jo.put("group", h.getGroup());
        }
        if (h.isRequired()) {
            jo.put("required", true);
        }
        if (h.getDescription() != null) {
            jo.put("description", h.getDescription());
        }
        return jo;
    }

    /**
     * Says where an option or message header of the filter's name is, when the filter matched nothing in the answer:
     * apiContextPath was looked for on the rest component 23 times in one step, and it is an option of
     * restConfiguration (CAMEL-26572). Nothing when no option or header has that name.
     */
    private static void putElsewhere(CamelCatalog catalog, JsonObject result, String filter) {
        if (filter == null || several(filter) || !matchedNothing(result)) {
            return;
        }
        String where = CatalogNameIndex.of(catalog).where(filter);
        if (where != null) {
            result.put("elsewhere", where);
        }
    }

    /**
     * Whether a filter matched nothing in the answer: no option, nested option, header, exchange property, function or
     * operator.
     */
    private static boolean matchedNothing(JsonObject answer) {
        return answer.getIntegerOrDefault("matchedOptions", -1) == 0
                && answer.getIntegerOrDefault("omittedOptions", 0) == 0
                && answer.getIntegerOrDefault("matchedHeaders", 0) == 0
                && answer.getIntegerOrDefault("matchedFunctions", 0) == 0
                && answer.getIntegerOrDefault("matchedOperators", 0) == 0
                && !answer.containsKey("nestedOptions") && !answer.containsKey("mainOptions")
                && !answer.containsKey("exchangeProperties");
    }

    /**
     * The options whose name, or a word of it, is closest to the filter by edit distance, with their group: ssl for a
     * mistyped tsl.
     */
    private static JsonArray closestOptions(ComponentModel model, String filter) {
        Map<BaseOptionModel, String> scopes = new LinkedHashMap<>();
        for (String optionScope : List.of("endpoint", "component")) {
            List<? extends BaseOptionModel> options
                    = "endpoint".equals(optionScope) ? model.getEndpointOptions() : model.getComponentOptions();
            if (options != null) {
                options.forEach(opt -> scopes.putIfAbsent(opt, optionScope));
            }
        }
        return closestOptions(scopes, filter);
    }

    /**
     * The options of an EIP closest to the filter: restConfiguration's own component for optionsFilter=componentName,
     * which only rest-openapi and rest-postman have (CAMEL-26591).
     */
    private static JsonArray closestOptions(EipModel model, String filter) {
        Map<BaseOptionModel, String> scopes = new LinkedHashMap<>();
        if (model.getOptions() != null) {
            // an option of an EIP has no scope
            model.getOptions().forEach(opt -> scopes.put(opt, null));
        }
        return closestOptions(scopes, filter);
    }

    /** The options closest to the filter, each with its scope when it has one. */
    private static JsonArray closestOptions(Map<BaseOptionModel, String> scopes, String filter) {
        Map<String, List<BaseOptionModel>> byWord = new LinkedHashMap<>();
        for (BaseOptionModel opt : scopes.keySet()) {
            byWord.computeIfAbsent(opt.getName().toLowerCase(Locale.ROOT), k -> new ArrayList<>()).add(opt);
            for (String word : opt.getName().split("(?<=[a-z0-9])(?=[A-Z])")) {
                if (word.length() > 1) {
                    byWord.computeIfAbsent(word.toLowerCase(Locale.ROOT), k -> new ArrayList<>()).add(opt);
                }
            }
        }
        JsonArray answer = new JsonArray();
        Set<String> seen = new HashSet<>();
        for (String word : EditDistanceSuggestionStrategy.suggest(byWord.keySet(), filter, 5)) {
            for (BaseOptionModel opt : byWord.get(word)) {
                if (answer.size() < 5 && seen.add(opt.getName())) {
                    JsonObject o = new JsonObject();
                    o.put("name", opt.getName());
                    if (opt.getGroup() != null) {
                        o.put("group", opt.getGroup());
                    }
                    if (scopes.get(opt) != null) {
                        o.put("scope", scopes.get(opt));
                    }
                    answer.add(o);
                }
            }
        }
        return answer;
    }

    /**
     * The multi-value options of a component, which take every URI parameter with their prefix: any mail.* parameter of
     * smtp goes to JavaMail (mail.smtp.starttls.enable=true), which no option is named after.
     */
    private static JsonArray prefixOptions(ComponentModel model) {
        JsonArray answer = new JsonArray();
        Set<String> seen = new HashSet<>();
        if (model.getEndpointOptions() == null) {
            return answer;
        }
        for (BaseOptionModel opt : model.getEndpointOptions()) {
            if (opt.isMultiValue() && opt.getPrefix() != null && seen.add(opt.getName())) {
                JsonObject o = new JsonObject();
                o.put("name", opt.getName());
                o.put("prefix", opt.getPrefix());
                o.put("usage", "any " + opt.getPrefix() + "* URI parameter is passed on as " + opt.getName() + ": ?"
                               + opt.getPrefix() + "<key>=<value>");
                answer.add(o);
            }
        }
        return answer;
    }

    /**
     * Where a component that runs on a server of camel run or Camel Main gets its settings: the HTTP port of
     * platform-http is camel.server.port, which an agent searched the component's options for (CAMEL-25541).
     */
    private static void putMainConfig(JsonObject result, ComponentAnswer how, String group) {
        result.put("mainConfig", "the HTTP server is configured by the " + group + ".* keys of"
                                 + " application.properties, not by an option of this component: with camel run it"
                                 + " starts when a route uses platform-http, on port 8080 (camel.server.port or camel"
                                 + " run --port changes it); with Camel Main set camel.server.enabled=true and"
                                 + " camel.server.port; camel_catalog_doc name=" + group + " lists the keys");
        if (how.filter() == null) {
            return;
        }
        JsonArray keys = mainKeys(how, group);
        if (!keys.isEmpty()) {
            result.put("mainOptions", keys);
        }
    }

    /** The keys of the main option group that match the filter; empty when none does or the catalog has none. */
    private static JsonArray mainKeys(ComponentAnswer how, String group) {
        JsonArray keys = new JsonArray();
        try {
            for (BaseOptionModel o : optionsUnder(how.catalog().mainModel().getOptions(), group)) {
                if (matchesOptionFilter(o, how.filter())) {
                    keys.add(mainOptionToJson(o));
                }
            }
        } catch (Exception e) {
            return new JsonArray();
        }
        return keys;
    }

    /**
     * The name the documentation page of a component has: its scheme, else the artifact (smtp, imap and pop3 are on the
     * mail page of camel-mail); null when there is none.
     */
    private static String componentDocName(CamelCatalog catalog, ComponentModel model) {
        if (catalog.asciiDoc(model.getScheme() + "-component") != null) {
            return model.getScheme();
        }
        String artifact = model.getArtifactId();
        if (artifact != null && artifact.startsWith("camel-")) {
            String name = artifact.substring("camel-".length());
            if (catalog.asciiDoc(name + "-component") != null) {
                return name;
            }
        }
        return null;
    }

    private static String titleWords(String text) {
        return text.toLowerCase(Locale.ROOT).replaceAll("[^a-z0-9]+", " ").strip();
    }

    /**
     * The sections of a page, from == to ====, in the order of the page, each with its parent and the summary it may
     * have (CAMEL-25714); empty when there is no page.
     */
    static List<Section> docSections(String adoc) {
        return DocSectionParser.parse(adoc);
    }

    /**
     * The titles of the sections, those that match the filter first (SSL support before the Usage section it is part
     * of), ranked as in the component answer.
     */
    static JsonArray sectionTitles(List<Section> sections, String filter) {
        JsonArray answer = new JsonArray();
        for (Section s : DocSectionList.rank(sections, filter)) {
            answer.add(s.title());
        }
        return answer;
    }

    /**
     * The section a docPage names: by its title ignoring case and punctuation (also the AsciiDoc id, such as
     * _ssl_support), else by an earlier title, else the first whose title contains it; null when none does.
     */
    static Section findSection(List<Section> sections, String page) {
        String key = normalizeName(page);
        if (key.isEmpty()) {
            return null;
        }
        for (Section s : sections) {
            if (key.equals(normalizeName(s.title()))) {
                return s;
            }
        }
        // else an earlier title: a section that got another title keeps the ids of the old ones in its heading
        for (Section s : sections) {
            if (oldIds(s).contains(key)) {
                return s;
            }
        }
        // else the words of the title from one of them on (usable parameters), not a run of letters across words
        String words = " " + titleWords(page);
        for (Section s : sections) {
            if ((" " + titleWords(s.title())).contains(words)) {
                return s;
            }
        }
        return null;
    }

    /**
     * The ids in the heading of a section, normalized as a title: == [[_binding_to_pojo_classes]]Java Objects. A model
     * asks for the title it knows, also when the section got another one since.
     */
    private static Set<String> oldIds(Section section) {
        Set<String> answer = new HashSet<>();
        Matcher m = HEADING_ID.matcher(section.text().lines().findFirst().orElse(""));
        while (m.find()) {
            answer.add(normalizeName(m.group(1)));
        }
        return answer;
    }

    /** How many of the entries a cut answer leaves out it names in its note. */
    private static final int MAX_CUT_NAMES = 30;

    /**
     * Cuts an answer longer than {@link #MAX_ANSWER_LENGTH} characters, with a marker that says what was cut and how to
     * ask for it: first the text of a page, at a line and down to {@link #MIN_DOC_KEPT} characters, with the titles of
     * the sections left out; then the summaries of the sections, from the last; then the longest list, from its end
     * (the options left out are named in moreOptions, the message headers in moreHeaders, the entries of another list
     * in the note).
     */
    static JsonObject capAnswer(JsonObject answer) {
        String doc = answer.getString("doc");
        int excess = answer.toJson().length() - MAX_ANSWER_LENGTH;
        if (excess > 0 && doc != null && doc.length() > MIN_DOC_KEPT) {
            // the text is escaped in the JSON, so cut by the share of the escaped length that has to go
            int escaped = Jsoner.serialize(doc).length();
            int keep = (int) ((long) doc.length() * Math.max(0, escaped - excess - 600) / escaped);
            keep = Math.max(MIN_DOC_KEPT, keep);
            int at = doc.lastIndexOf('\n', keep);
            at = at > keep / 2 ? at : keep;
            List<String> left = new ArrayList<>();
            for (Section s : docSections(doc.substring(at))) {
                if (left.size() < 30) {
                    left.add(s.title());
                }
            }
            answer.put("doc", doc.substring(0, at) + "\n\n[cut at " + MAX_ANSWER_LENGTH + " characters"
                              + (left.isEmpty() ? "" : "; the page goes on with: " + String.join(" | ", left))
                              + "; docPage=<section title> returns one section]");
            answer.put("truncated", true);
        }
        // the summaries of the sections go before an option: the options are what was asked for (CAMEL-25714)
        DocSectionList.shrink(answer, answer.toJson().length() - MAX_ANSWER_LENGTH);
        Map<String, Integer> cut = new LinkedHashMap<>();
        Map<String, List<String>> cutNames = new LinkedHashMap<>();
        for (int round = 0; round < 10; round++) {
            excess = answer.toJson().length() - MAX_ANSWER_LENGTH;
            if (excess <= 0) {
                return answer;
            }
            String longest = null;
            int longestSize = 0;
            for (Map.Entry<String, Object> e : answer.entrySet()) {
                // the names of the headers cut are kept, they are what to ask for
                if (e.getValue() instanceof JsonArray arr && arr.size() > 1 && !"moreHeaders".equals(e.getKey())) {
                    int size = arr.toJson().length();
                    if (size > longestSize) {
                        longest = e.getKey();
                        longestSize = size;
                    }
                }
            }
            if (longest == null) {
                // no list left to shorten: the last resort is the longest text, the page below MIN_DOC_KEPT
                // included, so the answer never goes over MAX_ANSWER_LENGTH
                if (!cutLongestText(answer, excess)) {
                    return answer;
                }
                continue;
            }
            JsonArray arr = (JsonArray) answer.get(longest);
            List<String> removedNames = new ArrayList<>();
            int removed = 0;
            int freed = 0;
            while (arr.size() > 1 && freed < excess + 300) {
                Object last = arr.remove(arr.size() - 1);
                freed += Jsoner.serialize(last).length() + 1;
                removed++;
                if (last instanceof JsonObject o && o.getString("name") != null) {
                    removedNames.add(0, o.getString("name"));
                } else if (last instanceof JsonObject o && o.getString("title") != null) {
                    // a section of the page, by the title docPage takes
                    removedNames.add(0, o.getString("title"));
                }
            }
            answer.put("truncated", true);
            if ("options".equals(longest) && answer.containsKey("listedOptions")) {
                // the options cut are named with the others not listed in full, and the hint says how many are left
                String prefix = answer.getInteger("listedOptions") + " of ";
                String hint = answer.getString("optionsHint");
                if (hint != null && hint.startsWith(prefix)) {
                    answer.put("optionsHint", arr.size() + " of " + hint.substring(prefix.length()));
                }
                answer.put("listedOptions", arr.size());
                JsonArray names = new JsonArray(removedNames);
                Object more = answer.get("moreOptions");
                if (more instanceof JsonArray m) {
                    names.addAll(m);
                }
                answer.put("moreOptions", names);
                continue;
            }
            int total = cut.merge(longest, removed, Integer::sum);
            if ("headers".equals(longest)) {
                // the headers cut are named, so that the model can ask for one: aws2-s3 has 54, the answer had room for
                // 3, and CamelAwsS3Key was not among them (CAMEL-26591)
                JsonArray names = new JsonArray(removedNames);
                if (answer.get("moreHeaders") instanceof JsonArray more) {
                    names.addAll(more);
                }
                answer.put("moreHeaders", names);
                answer.put("truncatedNote", "the answer is cut at " + MAX_ANSWER_LENGTH + " characters: the last " + total
                                            + " entries of headers are left out, by name in moreHeaders;"
                                            + " optionsFilter=<header name> returns one in full");
                continue;
            }
            // the options cut are named, so that a model that asked for several by name knows which ones to ask
            // again for (CAMEL-25632)
            List<String> names = cutNames.computeIfAbsent(longest, k -> new ArrayList<>());
            names.addAll(0, removedNames);
            String named = names.isEmpty()
                    ? ""
                    : " (" + String.join(", ", names.subList(0, Math.min(names.size(), MAX_CUT_NAMES)))
                      + (names.size() > MAX_CUT_NAMES ? ", ..." : "") + ")";
            answer.put("truncatedNote", "the answer is cut at " + MAX_ANSWER_LENGTH + " characters: the last " + total
                                        + " entries of " + longest + " are left out" + named
                                        + "; optionsFilter=<word> or a smaller limit narrows the answer");
        }
        return answer;
    }

    /**
     * Cuts the longest text of an answer by what it is over, with a marker; false when no text is long enough to free
     * that much.
     */
    private static boolean cutLongestText(JsonObject answer, int excess) {
        String key = null;
        int length = 0;
        for (Map.Entry<String, Object> e : answer.entrySet()) {
            if (e.getValue() instanceof String text && text.length() > length) {
                key = e.getKey();
                length = text.length();
            }
        }
        if (key == null) {
            return false;
        }
        String marker = "\n[cut at " + MAX_ANSWER_LENGTH + " characters]";
        String text = (String) answer.get(key);
        // the text is escaped in the JSON, so cut by the share of the escaped length that has to go
        int escaped = Jsoner.serialize(text).length();
        int keep = (int) ((long) text.length() * (escaped - excess - marker.length() - 50) / escaped);
        if (keep <= 0) {
            return false;
        }
        answer.put(key, text.substring(0, keep) + marker);
        answer.put("truncated", true);
        return true;
    }

    /**
     * The sub-pages of a component's documentation, found from the links of its page to them
     * ({@code xref:others:kamelet-custom.adoc[Writing a custom Kamelet]}): the page name to ask for with
     * {@code docPage}, and its title.
     */
    static List<JsonObject> componentDocPages(String scheme, String adoc) {
        List<JsonObject> pages = new ArrayList<>();
        if (adoc == null || scheme == null) {
            return pages;
        }
        Matcher m = Pattern.compile("xref:others:" + Pattern.quote(scheme) + "-([a-z0-9][a-z0-9-]*)\\.adoc\\[([^\\]]+)]")
                .matcher(adoc);
        Set<String> seen = new HashSet<>();
        while (m.find()) {
            if (seen.add(m.group(1))) {
                JsonObject jo = new JsonObject();
                jo.put("page", m.group(1));
                jo.put("title", m.group(2));
                pages.add(jo);
            }
        }
        return pages;
    }

    /**
     * The sections of the sub-pages of a component page, in the order of the pages, each with the name of its sub-page
     * as docPage takes it (security for kafka-security).
     */
    static Map<Section, String> subPageSections(CamelCatalog catalog, String docName, List<JsonObject> pages) {
        Map<Section, String> answer = new LinkedHashMap<>();
        for (JsonObject p : pages) {
            String sub = p.getString("page");
            for (Section s : docSections(catalog.asciiDoc(docName + "-" + sub))) {
                answer.putIfAbsent(s, sub);
            }
        }
        return answer;
    }

    private static JsonObject dataFormatDoc(
            DataFormatModel model, String filter, OptionScope scope, String doc, String docExcerpt) {
        JsonObject result = new JsonObject();
        result.put("kind", "dataformat");
        result.put("name", model.getName());
        result.put("title", model.getTitle());
        result.put("description", model.getDescription());
        if (model.getLabel() != null) {
            result.put("label", model.getLabel());
        }
        result.put("groupId", model.getGroupId());
        result.put("artifactId", model.getArtifactId());
        addCommonModelFields(result, model);
        if (scope != OptionScope.NONE) {
            putOptions(result, model.getOptions(), filter, scope);
        }
        if (doc != null) {
            result.put("doc", doc);
        }
        if (docExcerpt != null) {
            // what the options cannot say: the syntax and the essentials, from the page itself
            result.put("documentation", docExcerpt);
            result.put("documentationHint", "the start of the documentation page; includeDoc=true for all of it");
        }
        return result;
    }

    private static List<String> languageDocPages(CamelCatalog catalog, String name) {
        List<String> pages = new ArrayList<>();
        for (String page : LANGUAGE_DOC_PAGES) {
            if (catalog.asciiDoc(name + "-" + page) != null) {
                pages.add(page);
            }
        }
        return pages;
    }

    private static JsonObject languageDoc(
            LanguageModel model, String filter, OptionScope scope, String doc, List<String> docPages,
            boolean docPageOnly, String docExcerpt, LanguageModel included) {
        JsonObject result = new JsonObject();
        result.put("kind", "language");
        result.put("name", model.getName());
        result.put("title", model.getTitle());
        result.put("description", model.getDescription());
        if (model.getLabel() != null) {
            result.put("label", model.getLabel());
        }
        result.put("groupId", model.getGroupId());
        result.put("artifactId", model.getArtifactId());
        addCommonModelFields(result, model);

        // a requested doc page is the answer; the options, functions and operators would only add tokens around it
        if (scope != OptionScope.NONE && !docPageOnly) {
            putOptions(result, model.getOptions(), filter, scope);
        }
        if (!docPageOnly) {
            addLanguageFunctions(result, model, filter, included);
        }
        if ("simple".equals(model.getName()) || "csimple".equals(model.getName())) {
            result.put("syntax", SIMPLE_SYNTAX);
        }
        if ("jsonpath".equals(model.getName())) {
            // the one element of a list by a field, which models wrote as $[?(...)][0], an empty list
            result.put("usage", JSONPATH_ONE_ELEMENT);
        }
        JsonObject script = scriptVariables(model.getName());
        if (script != null) {
            // the variables the script sees, and how to reach the Camel API from them
            result.put("scriptVariables", script.get("variables"));
            result.put("scriptNote", script.get("note"));
        }
        if (!docPages.isEmpty()) {
            result.put("docPages", new JsonArray(docPages));
            result.put("docPagesHint", "docPage=<name> returns that documentation page as text");
        }
        if (doc != null) {
            result.put("doc", doc);
        }
        if (docExcerpt != null) {
            // what the options cannot say: the syntax and the essentials, from the page itself
            result.put("documentation", docExcerpt);
            result.put("documentationHint", "the start of the documentation page; includeDoc=true for all of it");
        }
        return result;
    }

    /**
     * The functions and operators of a language that has them (simple): without a filter their count and names by
     * group, which answers "what is there" in a few hundred tokens; with a filter the matching ones in full, with
     * parameters and examples, the way the options are filtered. A filter that matches none of the language's own
     * functions searches those of the language it includes (the file: functions of simple).
     */
    private static void addLanguageFunctions(
            JsonObject result, LanguageModel model, String filter, LanguageModel included) {
        List<LanguageModel.LanguageFunctionModel> functions = model.getFunctions();
        if (functions != null && !functions.isEmpty()) {
            result.put("functionCount", functions.size());
            if (filter != null) {
                // each term of a filter of several is matched on its own, as a function name, a group or a word
                JsonArray matched = new JsonArray();
                Set<String> names = new HashSet<>();
                List<String> groups = new ArrayList<>();
                String note = null;
                for (String term : filter.split(",")) {
                    boolean group = isFunctionGroup(functions, term);
                    JsonArray found = functionsMatching(functions, term, group);
                    if (found.isEmpty() && included != null && included.getFunctions() != null) {
                        // the file: functions are in the catalog entry of the file language, not in the one of
                        // simple: a model sent optionsFilter=file:name.noext 14 times in one step (CAMEL-26572)
                        group = isFunctionGroup(included.getFunctions(), term);
                        found = functionsMatching(included.getFunctions(), term, group);
                        if (!found.isEmpty() && note == null) {
                            note = "functions of the " + included.getName() + " language, which " + model.getName()
                                   + " includes: write one inside ${...}, such as ${"
                                   + ((JsonObject) found.get(0)).getString("name") + "}; they work on a message from"
                                   + " a file, ftp or sftp consumer";
                        }
                    }
                    if (group) {
                        groups.add(term);
                    }
                    for (Object fn : found) {
                        if (names.add(((JsonObject) fn).toJson())) {
                            matched.add(fn);
                        }
                    }
                }
                result.put("functions", matched);
                result.put("matchedFunctions", matched.size());
                if (!groups.isEmpty()) {
                    result.put("functionGroup", String.join(",", groups));
                }
                if (note != null) {
                    result.put("functionsNote", note);
                }
            } else {
                Map<String, JsonArray> groups = new TreeMap<>();
                for (LanguageModel.LanguageFunctionModel fn : functions) {
                    String group = fn.getGroup() != null ? fn.getGroup() : "other";
                    groups.computeIfAbsent(group, g -> new JsonArray()).add(fn.getName());
                }
                result.put("functionGroups", new JsonObject(groups));
                result.put("functionsHint", "optionsFilter with a function name, a group above or a word from its"
                                            + " description returns the matching functions with their parameters"
                                            + " and examples");
            }
        }
        List<LanguageModel.LanguageOperatorModel> operators = model.getOperators();
        if (operators != null && !operators.isEmpty()) {
            result.put("operatorCount", operators.size());
            if (filter != null) {
                JsonArray matched = new JsonArray();
                Set<String> names = new HashSet<>();
                List<String> kinds = new ArrayList<>();
                for (String term : filter.split(",")) {
                    // an operator kind (binary, logical, unary...) is that kind only; an operator itself comes first
                    boolean kind = operators.stream().anyMatch(op -> term.equalsIgnoreCase(op.getOperatorKind()));
                    JsonArray exact = new JsonArray();
                    JsonArray arr = new JsonArray();
                    for (LanguageModel.LanguageOperatorModel op : operators) {
                        if (kind) {
                            if (term.equalsIgnoreCase(op.getOperatorKind())) {
                                arr.add(operatorToJson(op));
                            }
                        } else if (term.equalsIgnoreCase(op.getName())) {
                            exact.add(operatorToJson(op));
                        } else if (matchesOptionFilter(op, term)
                                || (op.getOperatorKind() != null && op.getOperatorKind().toLowerCase().contains(term))) {
                            arr.add(operatorToJson(op));
                        }
                    }
                    exact.addAll(arr);
                    if (kind) {
                        kinds.add(term);
                    }
                    for (Object op : exact) {
                        if (names.add(((JsonObject) op).toJson())) {
                            matched.add(op);
                        }
                    }
                }
                result.put("operators", matched);
                result.put("matchedOperators", matched.size());
                if (!kinds.isEmpty()) {
                    result.put("operatorKind", String.join(",", kinds));
                }
            } else {
                JsonArray syntaxes = new JsonArray();
                for (LanguageModel.LanguageOperatorModel op : operators) {
                    syntaxes.add(op.getOperatorSyntax() != null ? op.getOperatorSyntax() : op.getName());
                }
                result.put("operatorSyntax", syntaxes);
            }
        }
    }

    private static boolean isFunctionGroup(List<LanguageModel.LanguageFunctionModel> functions, String filter) {
        return functions.stream().anyMatch(fn -> filter.equalsIgnoreCase(fn.getGroup()));
    }

    /**
     * The functions a filter matches. A function name comes first, even when a group has the same name; a group name is
     * then that group and nothing else (date is two functions, not every function whose description mentions a date);
     * the rest is a word match.
     */
    private static JsonArray functionsMatching(
            List<LanguageModel.LanguageFunctionModel> functions, String filter, boolean group) {
        JsonArray exact = new JsonArray();
        JsonArray arr = new JsonArray();
        for (LanguageModel.LanguageFunctionModel fn : functions) {
            if (isFunctionName(fn, filter)) {
                exact.add(functionToJson(fn));
            } else if (group) {
                if (filter.equalsIgnoreCase(fn.getGroup())) {
                    arr.add(functionToJson(fn));
                }
            } else if (matchesOptionFilter(fn, filter)
                    || (fn.getDisplayName() != null && fn.getDisplayName().toLowerCase().contains(filter))) {
                arr.add(functionToJson(fn));
            }
        }
        exact.addAll(arr);
        return exact;
    }

    /**
     * Whether the filter is the function's name: {@code random} or {@code random(min,max)} for {@code random(min,max)}.
     */
    private static boolean isFunctionName(LanguageModel.LanguageFunctionModel fn, String filter) {
        String name = fn.getName();
        if (name == null) {
            return false;
        }
        int paren = name.indexOf('(');
        String bare = paren > 0 ? name.substring(0, paren) : name;
        return filter.equalsIgnoreCase(name) || filter.equalsIgnoreCase(bare);
    }

    private static JsonObject functionToJson(LanguageModel.LanguageFunctionModel fn) {
        JsonObject o = new JsonObject();
        o.put("name", fn.getName());
        if (fn.getDisplayName() != null) {
            o.put("displayName", fn.getDisplayName());
        }
        if (fn.getGroup() != null) {
            o.put("group", fn.getGroup());
        }
        if (fn.getJavaType() != null) {
            o.put("javaType", fn.getJavaType());
        }
        if (fn.getDescription() != null) {
            o.put("description", fn.getDescription());
        }
        if (fn.getParams() != null && !fn.getParams().isEmpty()) {
            JsonArray params = new JsonArray();
            for (LanguageModel.FunctionParamModel param : fn.getParams()) {
                JsonObject p = new JsonObject();
                p.put("name", param.getName());
                if (param.getJavaType() != null) {
                    p.put("javaType", param.getJavaType());
                }
                p.put("required", param.isRequired());
                if (param.getDescription() != null) {
                    p.put("description", param.getDescription());
                }
                params.add(p);
            }
            o.put("params", params);
        }
        if (fn.getExamples() != null && !fn.getExamples().isEmpty()) {
            o.put("examples", new JsonArray(fn.getExamples()));
        }
        if (fn.isOgnl()) {
            o.put("ognl", true);
        }
        if (fn.isDeprecated()) {
            o.put("deprecated", true);
        }
        return o;
    }

    private static JsonObject operatorToJson(LanguageModel.LanguageOperatorModel op) {
        JsonObject o = new JsonObject();
        o.put("name", op.getName());
        if (op.getDisplayName() != null) {
            o.put("displayName", op.getDisplayName());
        }
        if (op.getOperatorKind() != null) {
            o.put("kind", op.getOperatorKind());
        }
        if (op.getOperatorSyntax() != null) {
            o.put("syntax", op.getOperatorSyntax());
        }
        if (op.getDescription() != null) {
            o.put("description", op.getDescription());
        }
        if (op.getExamples() != null && !op.getExamples().isEmpty()) {
            o.put("examples", new JsonArray(op.getExamples()));
        }
        return o;
    }

    private static JsonObject eipDoc(EipModel model, String filter, OptionScope scope, String doc) {
        JsonObject result = new JsonObject();
        result.put("kind", "eip");
        result.put("name", model.getName());
        result.put("title", model.getTitle());
        result.put("description", model.getDescription());
        if (model.getLabel() != null) {
            result.put("label", model.getLabel());
        }
        result.put("input", model.isInput());
        result.put("output", model.isOutput());
        addCommonModelFields(result, model);
        // where it goes: onException written as a step inside a route fails the schema (CAMEL-25539)
        String placement = CatalogSamples.placement(model);
        if (placement != null) {
            result.put("placement", placement);
        }
        if (CatalogSamples.actsOnExceptions(model.getName())) {
            result.put("trigger", CatalogSamples.ON_EXCEPTION_ONLY);
        }
        if (scope != OptionScope.NONE) {
            putOptions(result, model.getOptions(), filter, scope);
        }
        putExchangeProperties(result, model, filter);
        if (doc != null) {
            result.put("doc", withExchangeProperties(doc, model));
        }
        return result;
    }

    /**
     * The exchange properties of an EIP, such as CamelSplitSize of split, listed the way the message headers of a
     * component are. A model asked for split in 3 of 7 runs of a step, also with optionsFilter=Camel and includeDoc,
     * and no answer named CamelSplitSize, which a streaming split sets on its last message only (r32 of the local-model
     * benchmark, route-batch-file step 3). They are few and short, so an EIP lists them by default. A filter matches
     * their names and descriptions, as it does for the options.
     */
    private static void putExchangeProperties(JsonObject result, EipModel model, String filter) {
        JsonArray properties = new JsonArray();
        for (EipModel.EipOptionModel p : model.getExchangeProperties()) {
            if (filter == null || containsTerm(p.getName().toLowerCase(Locale.ROOT), filter)
                    || (p.getDescription() != null && containsTerm(p.getDescription().toLowerCase(Locale.ROOT), filter))) {
                properties.add(exchangePropertyToJson(p));
            }
        }
        if (!properties.isEmpty()) {
            result.put("exchangeProperties", properties);
        }
    }

    /** One exchange property of an EIP as the tools return it, like a header: its name, type and description. */
    private static JsonObject exchangePropertyToJson(BaseOptionModel p) {
        JsonObject jo = new JsonObject();
        jo.put("name", p.getName());
        if (p.getJavaType() != null) {
            jo.put("javaType", p.getJavaType());
        }
        if (p.getDescription() != null) {
            jo.put("description", p.getDescription());
        }
        return jo;
    }

    /** The line of an EIP page that the website renders as the table of its exchange properties. */
    private static final String EXCHANGE_PROPERTIES_INCLUDE = "include::partial$eip-exchangeProperties.adoc[]";

    /**
     * The page of an EIP with its exchange properties where the website shows them. The page in the catalog has only
     * the include line there, so includeDoc=true for split returned an Exchange properties section with nothing but
     * that line in it (r32 of the local-model benchmark). The page of an EIP without exchange properties has no such
     * section; in the catalog of Camel 4.24 and older it has one, which then says so.
     */
    private static String withExchangeProperties(String doc, EipModel model) {
        if (!doc.contains(EXCHANGE_PROPERTIES_INCLUDE)) {
            return doc;
        }
        List<String> lines = new ArrayList<>();
        for (EipModel.EipOptionModel p : model.getExchangeProperties()) {
            lines.add("* " + p.getName() + (p.getJavaType() != null ? " (" + p.getJavaType() + ")" : "")
                      + (p.getDescription() != null ? ": " + p.getDescription() : ""));
        }
        String text = lines.isEmpty()
                ? "The " + model.getTitle() + " EIP has no exchange properties." : String.join("\n", lines);
        return doc.replace(EXCHANGE_PROPERTIES_INCLUDE, text);
    }

    /**
     * Which options a doc lists: the common ones by default, so the answer for a component such as kafka stays readable
     * for a small model; the deprecated and advanced ones on request. A filter searches all options, as it names what
     * it wants.
     */
    enum OptionScope {
        NONE,
        COMMON,
        REQUIRED,
        ALL;

        /** The scope a caller named: common (also true, empty or null), required, all or false; null when unknown. */
        static OptionScope parse(String value) {
            if (value == null || value.isBlank()) {
                return COMMON;
            }
            return switch (value.trim().toLowerCase(Locale.ROOT)) {
                case "common", "true" -> COMMON;
                case "required" -> REQUIRED;
                case "all" -> ALL;
                case "false", "none" -> NONE;
                default -> null;
            };
        }

        boolean accepts(BaseOptionModel opt, String filter) {
            return switch (this) {
                case NONE -> false;
                case ALL -> true;
                case REQUIRED -> opt.isRequired();
                case COMMON -> filter != null || !(opt.isDeprecated() || isAdvanced(opt));
            };
        }

        private static boolean isAdvanced(BaseOptionModel opt) {
            return opt.getLabel() != null && opt.getLabel().contains("advanced");
        }
    }

    private static void putOptions(
            JsonObject result, List<? extends BaseOptionModel> options, String filter,
            OptionScope scope) {
        JsonArray arr = new JsonArray();
        int omitted = 0;
        if (options != null) {
            for (BaseOptionModel opt : options) {
                if (matchesOptionFilter(opt, filter)) {
                    if (scope.accepts(opt, filter)) {
                        arr.add(optionToJson(opt, null));
                    } else {
                        omitted++;
                    }
                }
            }
        }
        putOptions(result, arr, omitted, scope);
    }

    /** The options with their count, and what the scope left out so the caller knows to ask for more. */
    private static void putOptions(JsonObject result, JsonArray options, int omitted, OptionScope scope) {
        result.put("options", options);
        result.put("matchedOptions", options.size());
        if (omitted > 0) {
            result.put("omittedOptions", omitted);
            result.put("optionsHint", scope == OptionScope.REQUIRED
                    ? "the required options only; includeOptions=common or all lists the others"
                    : "deprecated and advanced options left out; includeOptions=all lists them, optionsFilter finds one");
        }
    }

    private static boolean matchesOptionFilter(BaseOptionModel opt, String filter) {
        if (filter == null) {
            return true;
        }
        return (opt.getName() != null && containsTerm(opt.getName().toLowerCase(), filter))
                || (opt.getDescription() != null && containsTerm(opt.getDescription().toLowerCase(), filter))
                || (opt.getGroup() != null && containsTerm(opt.getGroup().toLowerCase(), filter))
                || (opt.getLabel() != null && containsTerm(opt.getLabel().toLowerCase(), filter));
    }

    /** One option as the tools return it; {@code scope} is component or endpoint for a component's options. */
    public static JsonObject optionToJson(BaseOptionModel opt, String scope) {
        JsonObject o = new JsonObject();
        o.put("name", opt.getName());
        o.put("description", opt.getDescription());
        o.put("type", opt.getType());
        o.put("required", opt.isRequired());
        if ("path".equals(opt.getKind()) || "parameter".equals(opt.getKind())) {
            // an endpoint option is either part of the URI path or a query parameter; a model must not mix them up
            o.put("kind", opt.getKind());
        }
        if (opt.getDefaultValue() != null) {
            o.put("defaultValue", opt.getDefaultValue().toString());
        }
        if (opt.getGroup() != null) {
            o.put("group", opt.getGroup());
        }
        if (scope != null) {
            o.put("scope", scope);
        }
        if (opt.isDeprecated()) {
            o.put("deprecated", true);
        }
        if (opt.isSecret()) {
            o.put("secret", true);
        }
        if (opt.getEnums() != null && !opt.getEnums().isEmpty()) {
            JsonArray enums = new JsonArray();
            enums.addAll(opt.getEnums());
            o.put("enumValues", enums);
            if (opt.isMultiEnum() && opt.getEnums().size() > 1) {
                // CAMEL-25739: the option takes several of its values
                o.put("multiple", "several of enumValues can be set, separated by comma, such as "
                                  + opt.getEnums().get(0) + "," + opt.getEnums().get(1));
            }
        }
        if (isWrittenAsKind(opt)) {
            // written as one of its kinds (CAMEL-25370)
            JsonArray oneOf = new JsonArray();
            oneOf.addAll(opt.getOneOfs());
            o.put("oneOf", oneOf);
            o.put("yaml", "write one of oneOf as the key, not '" + opt.getName() + "': for example "
                          + opt.getOneOfs().get(0) + ": {...}");
        } else {
            String shape = yamlShape(opt);
            if (shape != null) {
                o.put("yaml", shape);
            }
        }
        return o;
    }

    /**
     * How an option whose type says only object or array is written in YAML (CAMEL-25539): an expression has its
     * language as the key (handled: true fails the schema), and a list of properties is a list of key/value pairs
     * (namespace of xpath). The example comes first in the canonical YAML form, the explanation follows as a comment.
     * Null for any other option.
     */
    static String yamlShape(BaseOptionModel opt) {
        String name = opt.getName();
        if ("expression".equals(opt.getKind()) && EXPRESSION_SUB_ELEMENT.equals(opt.getJavaType())) {
            if (opt.isAsPredicate()) {
                return name + ": {constant: {expression: \"true\"}}  # a predicate with its language as the key, not"
                       + " a plain true/false; simple: instead of constant: for a condition";
            }
            return name + ": {header: {expression: myKey}}  # an expression with its language as the key (header,"
                   + " simple, jq, ...)";
        }
        if ("element".equals(opt.getKind()) && "object".equals(opt.getType()) && opt.isAsPredicate()
                && (opt.getOneOfs() == null || opt.getOneOfs().isEmpty())) {
            return name + ": {expression: {simple: {expression: \"${header.foo} == 'bar'\"}}}  # a predicate under"
                   + " expression:, with its language as the key (simple, jq, xpath, ...)";
        }
        if ("array".equals(opt.getType()) && PROPERTY_LIST.equals(opt.getJavaType())) {
            String desc = opt.getDescription() != null ? opt.getDescription().toLowerCase(Locale.ROOT) : "";
            if (desc.contains("namespace")) {
                return name + ": [{key: c, value: \"http://acme.com/cheese\"}]  # a list of key/value pairs: the"
                       + " prefix as key, the namespace uri as value";
            }
            return name + ": [{key: foo, value: bar}]  # a list of key/value pairs";
        }
        return null;
    }
}
