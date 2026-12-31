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
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.TreeMap;
import java.util.concurrent.ConcurrentHashMap;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

import org.apache.camel.catalog.CamelCatalog;
import org.apache.camel.dsl.yaml.validator.DocBlocks;
import org.apache.camel.tooling.model.ComponentModel;
import org.apache.camel.tooling.model.DataFormatModel;
import org.apache.camel.tooling.model.EipModel;
import org.apache.camel.util.json.JsonArray;
import org.apache.camel.util.json.JsonObject;
import org.apache.camel.util.json.Jsoner;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Validated Camel YAML DSL samples per EIP (and per top-level entry such as onException, rest or routeConfiguration),
 * per component, data format and language, taken from the YAML examples in the Camel documentation, with where each
 * goes in a file.
 * <p>
 * The samples are read from the catalog's documentation at lookup time, so they follow the Camel version in use: the
 * EIP page, or the component page and its sub-pages (the consumer, producer or examples pages of a component), the data
 * format page or the language page. The shipped {@code eip-samples.json} is the fallback for the EIPs and the file
 * entries (the user manual pages the catalog does not bundle, and the EIP pages when the catalog has none): the build
 * generates it from the documentation with the {@code camel-yaml-dsl-validator:generate-doc-samples} goal, which fails
 * when an example does not validate. The component, data format and language examples have no shipped fallback: they
 * come from the catalog in use only, which is the point of asking for a version.
 */
public final class CatalogSamples {

    private static final Logger LOG = LoggerFactory.getLogger(CatalogSamples.class);

    private static final String RESOURCE = "org/apache/camel/dsl/jbang/core/commands/ai/eip-samples.json";
    public static final int DEFAULT_LIMIT = 2;
    public static final int MAX_LIMIT = 5;

    /** The kinds a sample can be asked for; eip covers the file entries (onException, rest, beans) too. */
    static final List<String> KINDS = List.of("eip", "component", "dataformat", "language");

    private static final List<String> CATALOG_KINDS = List.of("component", "dataformat", "language");

    /** The suffixes of the catalog pages of the four families; the other pages are sub-pages or manual pages. */
    private static final List<String> FAMILY_SUFFIXES = List.of("-component", "-dataformat", "-language", "-eip");

    /** The entries that go at the top of a YAML file, as list items next to the route, not inside it. */
    static final Set<String> TOP_LEVEL = Set.of("beans", "dataFormats", "errorHandler", "from", "intercept",
            "interceptFrom", "interceptSendToEndpoint", "onCompletion", "onException", "rest", "restConfiguration",
            "route", "routeConfiguration", "routeTemplate", "templatedRoute", "sslContextParameters", "transformers",
            "validators");

    /** Names that are a part of another EIP, whose samples show them in place. */
    static final Map<String, String> PART_OF = Map.ofEntries(
            Map.entry("onFallback", "circuitBreaker"),
            Map.entry("doCatch", "doTry"),
            Map.entry("doFinally", "doTry"),
            Map.entry("case", "switch"),
            Map.entry("switchOtherwise", "switch"),
            Map.entry("when", "choice"),
            Map.entry("otherwise", "choice"),
            Map.entry("onWhen", "onException"),
            Map.entry("redeliveryPolicy", "onException"),
            Map.entry("deadLetterChannel", "errorHandler"),
            Map.entry("defaultErrorHandler", "errorHandler"),
            Map.entry("noErrorHandler", "errorHandler"),
            Map.entry("jtaTransactionErrorHandler", "errorHandler"),
            Map.entry("springTransactionErrorHandler", "errorHandler"),
            Map.entry("refErrorHandler", "errorHandler"),
            Map.entry("get", "rest"),
            Map.entry("post", "rest"),
            Map.entry("aggregationStrategy", "aggregate"));

    /**
     * What a request is about, in the words a person or a model uses, to the EIP that does it. The names and aliases of
     * the EIPs themselves (fan-out, dedup, rate-limit) come from the catalog's EIP models, so only what is not an alias
     * is here: a task (read file, call service), a wording of the outcome (retry, batch) or a technology (json, cron).
     * A protocol or a product (mqtt, s3) is what camel_catalog_find turns into a component, so it is not here.
     */
    private static final String[] HTTP_CALL = {
            "http", "a to: with the http component (toD: when the URI is built from the message, such as a path"
                    + " parameter); the response becomes the message body" };
    // a JMS broker without a component of its own (CAMEL-25783)
    private static final String[] JMS_BROKER = {
            "jms", "the jms component, with the ConnectionFactory of the broker's client library as a bean on the"
                   + " component (the jms page shows it under Connecting to a broker)" };
    private static final String[] OPENAPI_CALL = {
            "rest-openapi", "a to: with the rest-openapi component, its specificationUri and operationId; path and"
                            + " query parameters come from headers of the same name, the body is the request body" };

    static final Map<String, String> INTENTS = Map.ofEntries(
            Map.entry("read file", "poll"), Map.entry("readfile", "poll"), Map.entry("load file", "poll"),
            Map.entry("read a file", "poll"), Map.entry("read", "poll"), Map.entry("fetch", "poll"),
            Map.entry("consume once", "poll"), Map.entry("poll once", "poll"),
            Map.entry("lookup", "enrich"),
            Map.entry("batch", "aggregate"), Map.entry("collect", "aggregate"), Map.entry("group", "aggregate"),
            Map.entry("retry", "onException"), Map.entry("error handling", "onException"),
            Map.entry("errorhandling", "onException"), Map.entry("exception", "onException"),
            Map.entry("route by content", "choice"), Map.entry("if", "choice"),
            Map.entry("route by value", "switch"), Map.entry("switch case", "switch"),
            Map.entry("decision table", "switch"),
            Map.entry("parallel", "multicast"), Map.entry("resilience", "circuitBreaker"),
            Map.entry("rest api", "rest"), Map.entry("http server", "rest"), Map.entry("endpoint", "rest"),
            Map.entry("convert", "convertBodyTo"), Map.entry("json", "marshal"),
            Map.entry("schedule", "from"), Map.entry("cron", "from"));

    /**
     * What a request is about, to the component that does it, with how. Calling a service is a to: (or a toD: when the
     * URI is built from the message) on the http component, not the enrich EIP, which also merges the answer into the
     * message with an aggregation strategy.
     */
    static final Map<String, String[]> COMPONENT_INTENTS = Map.ofEntries(
            Map.entry("call service", HTTP_CALL), Map.entry("call", HTTP_CALL), Map.entry("http call", HTTP_CALL),
            Map.entry("call api", HTTP_CALL), Map.entry("http client", HTTP_CALL), Map.entry("call http", HTTP_CALL),
            Map.entry("openapi client", OPENAPI_CALL), Map.entry("call by contract", OPENAPI_CALL),
            Map.entry("call operation", OPENAPI_CALL),
            Map.entry("artemis", JMS_BROKER), Map.entry("activemq artemis", JMS_BROKER), Map.entry("ibm mq", JMS_BROKER),
            Map.entry("ibmmq", JMS_BROKER), Map.entry("websphere mq", JMS_BROKER));

    private static volatile Map<String, List<Map<String, String>>> samples;

    private CatalogSamples() {
    }

    @SuppressWarnings("unchecked")
    static Map<String, List<Map<String, String>>> samples() {
        Map<String, List<Map<String, String>>> answer = samples;
        if (answer == null) {
            synchronized (CatalogSamples.class) {
                answer = samples;
                if (answer == null) {
                    answer = new TreeMap<>();
                    try (InputStream is = CatalogSamples.class.getClassLoader().getResourceAsStream(RESOURCE)) {
                        if (is != null) {
                            JsonObject root
                                    = (JsonObject) Jsoner.deserialize(new InputStreamReader(is, StandardCharsets.UTF_8));
                            for (Map.Entry<String, Object> e : root.entrySet()) {
                                List<Map<String, String>> list = new ArrayList<>();
                                for (Object o : (JsonArray) e.getValue()) {
                                    JsonObject jo = (JsonObject) o;
                                    list.add(Map.of("source", jo.getString("source"), "yaml", jo.getString("yaml")));
                                }
                                answer.put(e.getKey(), List.copyOf(list));
                            }
                        }
                    } catch (Exception e) {
                        throw new IllegalStateException("Cannot load " + RESOURCE, e);
                    }
                    samples = answer;
                }
            }
        }
        return answer;
    }

    /** The names with shipped samples (the EIPs and the file entries), sorted. */
    public static List<String> names() {
        return new ArrayList<>(samples().keySet());
    }

    /**
     * Samples for the given EIP or entry name (camelCase, kebab-case or any case), with where it goes.
     */
    public static JsonObject sample(String name, int limit) {
        return sample(null, null, name, limit);
    }

    /**
     * Samples for the given name of any kind, with where it goes; from the catalog's documentation for the Camel
     * version in use when it has the page, else the shipped set.
     */
    public static JsonObject sample(CamelCatalog catalog, String name, int limit) {
        return sample(catalog, null, name, limit);
    }

    private static final Map<String, Found> DOC_CACHE = new ConcurrentHashMap<>();

    /** The validated examples of a page family, and for a component whether any of them uses its endpoint. */
    record Found(List<Map<String, String>> samples, boolean endpoint) {
        static final Found NONE = new Found(List.of(), false);
    }

    /**
     * The validated YAML examples of the documentation of the given kind and name in the catalog, or none when the
     * catalog has no such page or none of its examples validate. For an EIP the page named after it
     * (circuitBreaker-eip, pollEnrich-eip; a few are kebab-case, and the pattern pages have no suffix:
     * dead-letter-channel, intercept); for a component its page and sub-pages, the examples using its endpoint first;
     * for a data format or a language its page. Cached per kind and name for the default catalog.
     */
    static Found fromCatalog(CamelCatalog catalog, String kind, String key) {
        if (catalog == null) {
            return Found.NONE;
        }
        boolean cacheable = catalog.getCatalogVersion() != null && catalog.getLoadedVersion() == null;
        String cacheKey = kind + ":" + key;
        if (cacheable) {
            Found cached = DOC_CACHE.get(cacheKey);
            if (cached != null) {
                return cached;
            }
        }
        Found found;
        try {
            found = switch (kind) {
                case "component" -> componentSamples(catalog, key);
                case "dataformat" -> pageSamples(catalog, dataFormatPages(catalog, key), dataFormatUse(catalog, key));
                case "language" -> pageSamples(catalog, List.of(key + "-language"), null);
                default -> eipSamples(catalog, key);
            };
        } catch (Exception e) {
            // a page that cannot be read or validated: the shipped samples are the fallback, and the answer says the
            // page has no example; the cause is in the debug log
            LOG.debug("Cannot read the {} samples of {} from the catalog documentation", kind, key, e);
            found = Found.NONE;
        }
        if (cacheable) {
            DOC_CACHE.put(cacheKey, found);
        }
        return found;
    }

    /**
     * The entries whose examples are on the page of another EIP, after the examples of that EIP: interceptFrom and
     * interceptSendToEndpoint are on the page of intercept, and had no sample (CAMEL-25735).
     */
    static final Map<String, String> SAMPLES_ON_PAGE_OF
            = Map.of("interceptFrom", "intercept", "interceptSendToEndpoint", "intercept");

    /**
     * The patterns of the book that have no page of their own, to the page that describes them and has their examples.
     */
    static final Map<String, String> PATTERNS_ON_PAGE_OF = Map.of(
            "eventMessage", "requestReply",
            "channelAdapter", "messagingConcepts", "eventDrivenConsumer", "messagingConcepts",
            "messageBus", "messagingConcepts", "messageChannel", "messagingConcepts",
            "messageEndpoint", "messagingConcepts", "messagingBridge", "messagingConcepts",
            "contentEnricher", "enrich", "messageRouter", "choice");

    /**
     * The EIPs whose own page has no example: their samples are the examples on the pages of what they belong to that
     * write them, the first of each page first (CAMEL-25774). loadBalance is on the pages of its policies, the circuit
     * breaker settings on the pages of Resilience4j and Fault Tolerance, and the resequencer settings on its page.
     */
    static final Map<String, List<String>> SAMPLES_IN_PAGES_OF = Map.of(
            "loadBalance", List.of("failoverLoadBalancer-eip", "roundRobinLoadBalancer-eip", "weightedLoadBalancer-eip",
                    "randomLoadBalancer-eip", "stickyLoadBalancer-eip", "topicLoadBalancer-eip", "customLoadBalancer-eip"),
            "resilience4jConfiguration", List.of("resilience4j-eip"),
            "faultToleranceConfiguration", List.of("fault-tolerance-eip"),
            "batchConfig", List.of("resequence-eip"),
            "streamConfig", List.of("resequence-eip"));

    /** The settings written inside an EIP as one of its options, not as a step (CAMEL-25774). */
    static final Map<String, String> SETTINGS_OF = Map.of(
            "resilience4jConfiguration", "circuitBreaker", "faultToleranceConfiguration", "circuitBreaker",
            "batchConfig", "resequence", "streamConfig", "resequence");

    private static Found eipSamples(CamelCatalog catalog, String key) {
        List<String> pages = SAMPLES_IN_PAGES_OF.get(key);
        if (pages != null) {
            Pattern writes = Pattern.compile("(?m)^\\s*(- )?" + Pattern.quote(key) + ":");
            List<List<Map<String, String>>> perPage = new ArrayList<>();
            for (String page : pages) {
                perPage.add(pageSamples(catalog, List.of(page), null).samples().stream()
                        .filter(s -> writes.matcher(s.get("yaml")).find()).toList());
            }
            List<Map<String, String>> all = interleave(perPage);
            return all.isEmpty() ? Found.NONE : new Found(all, false);
        }
        String patternPage = PATTERNS_ON_PAGE_OF.get(key);
        if (patternPage != null) {
            return eipSamples(catalog, patternPage);
        }
        String host = SAMPLES_ON_PAGE_OF.get(key);
        if (host != null) {
            // the examples of the page that start with the entry, not those of the EIP the page is about
            String start = "- " + key + ":";
            List<Map<String, String>> own = eipSamples(catalog, host).samples().stream()
                    .filter(s -> s.get("yaml").stripLeading().startsWith(start)).toList();
            return own.isEmpty() ? Found.NONE : new Found(own, false);
        }
        for (String candidate : List.of(key + "-eip", kebab(key) + "-eip", kebab(key), key)) {
            if (catalog.asciiDoc(candidate) != null) {
                return pageSamples(catalog, List.of(candidate), null);
            }
        }
        return Found.NONE;
    }

    /** The samples of each page in turn: the first of every page, then the second, and so on. */
    private static List<Map<String, String>> interleave(List<List<Map<String, String>>> perPage) {
        List<Map<String, String>> answer = new ArrayList<>();
        int longest = perPage.stream().mapToInt(List::size).max().orElse(0);
        for (int i = 0; i < longest; i++) {
            for (List<Map<String, String>> page : perPage) {
                if (i < page.size()) {
                    answer.add(page.get(i));
                }
            }
        }
        return answer;
    }

    private static Found componentSamples(CamelCatalog catalog, String name) {
        String page = componentPage(catalog, name);
        if (page == null) {
            return Found.NONE;
        }
        List<String> pages = new ArrayList<>();
        pages.add(page + "-component");
        pages.addAll(subPages(catalog, page));
        return pageSamples(catalog, pages, schemePattern(schemesOf(catalog, name, page)));
    }

    /**
     * The validated route examples of the pages, in page order; with a scheme pattern the examples that use the
     * endpoint come first.
     */
    private static Found pageSamples(CamelCatalog catalog, List<String> pages, Pattern scheme) {
        List<Map<String, String>> uses = new ArrayList<>();
        List<Map<String, String>> others = new ArrayList<>();
        for (String page : pages) {
            String doc = catalog.asciiDoc(page);
            if (doc == null) {
                continue;
            }
            // the route examples as the doc-samples plugin and the documentation tests read them (CAMEL-25736): a
            // longer delimiter and a leading comment are fine, callout markers are left out, and a block marked as
            // what to avoid is no sample; the fragments (an option list, a manifest) are not route files
            for (String yaml : DocBlocks.examples(doc)) {
                if (!SourceValidator.validateYamlSchema(yaml, catalog).isEmpty()) {
                    continue;
                }
                Map<String, String> sample
                        = Map.of("source", page + ".adoc (Camel " + catalog.getCatalogVersion() + ")", "yaml", yaml);
                if (scheme != null && scheme.matcher(yaml).find()) {
                    uses.add(sample);
                } else {
                    others.add(sample);
                }
            }
        }
        List<Map<String, String>> all = new ArrayList<>(uses);
        all.addAll(others);
        return new Found(List.copyOf(all), !uses.isEmpty());
    }

    /**
     * The base name of the documentation page of a component: its own name, or the page of its artifact when the
     * component shares a page with its siblings (smtp, imap and pop3 are on the mail page, https on the http page).
     */
    static String componentPage(CamelCatalog catalog, String name) {
        if (catalog.asciiDoc(name + "-component") != null) {
            return name;
        }
        ComponentModel model = componentModel(catalog, name);
        String artifactId = model != null ? model.getArtifactId() : null;
        if (artifactId != null && artifactId.startsWith("camel-")) {
            String page = artifactId.substring("camel-".length());
            if (catalog.asciiDoc(page + "-component") != null) {
                return page;
            }
        }
        return null;
    }

    /**
     * The sub-pages of a component page (aws2-s3-consumer-examples, salesforce-streaming, platform-http-vertx): the
     * catalog pages named with the component's prefix that are not a page of one of the four families, nor of another
     * component with a longer name (mina-sftp-authentication is not a page of mina).
     */
    static List<String> subPages(CamelCatalog catalog, String page) {
        List<String> out = new ArrayList<>();
        String prefix = page + "-";
        List<String> components = catalog.findComponentNames();
        for (String doc : catalog.findDocNames()) {
            if (!doc.startsWith(prefix) || FAMILY_SUFFIXES.stream().anyMatch(doc::endsWith)) {
                continue;
            }
            boolean other = false;
            for (String c : components) {
                if (c.length() > page.length() && c.startsWith(prefix) && (doc.equals(c) || doc.startsWith(c + "-"))) {
                    other = true;
                    break;
                }
            }
            if (!other) {
                out.add(doc);
            }
        }
        Collections.sort(out);
        return out;
    }

    /**
     * The schemes an example of the component would use in an endpoint uri: the component's own and its alternatives
     * (smtp, smtps, imap...), or for a page that groups components the schemes of the components of its artifact.
     */
    private static Set<String> schemesOf(CamelCatalog catalog, String name, String page) {
        Set<String> schemes = new LinkedHashSet<>();
        ComponentModel model = componentModel(catalog, name);
        if (model != null) {
            addSchemes(schemes, model);
        } else {
            for (String c : catalog.findComponentNames()) {
                ComponentModel m = catalog.componentModel(c);
                if (m != null && ("camel-" + page).equals(m.getArtifactId())) {
                    addSchemes(schemes, m);
                }
            }
        }
        if (schemes.isEmpty()) {
            schemes.add(name);
        }
        return schemes;
    }

    private static void addSchemes(Set<String> schemes, ComponentModel model) {
        if (model.getScheme() != null) {
            schemes.add(model.getScheme());
        }
        String alternatives = model.getAlternativeSchemes();
        if (alternatives != null) {
            for (String s : alternatives.split(",")) {
                if (!s.isBlank()) {
                    schemes.add(s.trim());
                }
            }
        }
    }

    /**
     * Examples that use a component without naming its scheme: the contract-first Rest DSL ({@code rest: openApi:})
     * runs on rest-openapi and is the form its page recommends for serving an API, so it ranks with the examples that
     * use the endpoint instead of after them (where an example of a rest-openapi consumer pushed it out of the first
     * two).
     */
    private static final Map<String, String> ALSO_USED_BY = Map.of("rest-openapi", "^\\s+openApi:");

    /** Matches an endpoint uri of one of the schemes: {@code uri: kafka:...}, {@code uri: "kafka:..."}. */
    private static Pattern schemePattern(Set<String> schemes) {
        String any = schemes.stream().map(Pattern::quote).collect(Collectors.joining("|"));
        String also = schemes.stream().map(ALSO_USED_BY::get).filter(Objects::nonNull).map(p -> "|" + p)
                .collect(Collectors.joining());
        return Pattern.compile("(uri:\\s*[\"']?|[\"'])(" + any + "):" + also, Pattern.MULTILINE);
    }

    private static ComponentModel componentModel(CamelCatalog catalog, String name) {
        return catalog.findComponentNames().contains(name) ? catalog.componentModel(name) : null;
    }

    static String kebab(String camel) {
        StringBuilder sb = new StringBuilder();
        for (char ch : camel.toCharArray()) {
            if (Character.isUpperCase(ch)) {
                sb.append('-').append(Character.toLowerCase(ch));
            } else {
                sb.append(ch);
            }
        }
        return sb.toString();
    }

    /**
     * Samples for the given name, with where it goes: an EIP or entry name (camelCase, kebab-case, any case, or what to
     * do), a component, a data format or a language. Without a kind the EIPs and file entries are looked up first, then
     * the catalog's components, data formats and languages, then the aliases of the EIPs; a name that is in several
     * kinds with samples returns the kinds to choose from. The samples come from the catalog's documentation for the
     * Camel version in use when it has the page, else (EIPs and file entries) the shipped set.
     *
     * @param catalog the catalog of the Camel version to answer for, or null for the shipped samples only
     * @param kind    eip, component, dataformat or language, or null to resolve the name across the kinds
     * @param name    the name, or what to do
     * @param limit   the maximum number of samples, at most {@link #MAX_LIMIT}
     */
    public static JsonObject sample(CamelCatalog catalog, String kind, String name, int limit) {
        String lower = name != null ? name.trim().toLowerCase(Locale.ROOT) : "";
        if (CitrusTestDocs.isCitrusTest(name) || CitrusTestDocs.isCitrusTest(kind)
                || CitrusTestDocs.NAME.equalsIgnoreCase(kind) || CitrusTestExamples.isSampleName(name)) {
            // a Citrus test, which is not a route (q4f benchmark, Dec 2026: camel_catalog_sample name="citrus test");
            // an example of one by its kind in the name or as the kind: citrus-test kafka (CAMEL-27523)
            boolean kindIsExample = CitrusTestDocs.isCitrusTest(name) && CitrusTestExamples.find(kind) != null;
            return CitrusTestDocs.sampleAnswer(kindIsExample ? name.trim() + " " + kind.trim() : name);
        }
        if (lower.isEmpty()) {
            return PatternRecipes.find(catalog, null, null, 10, "markdown");
        }
        if (lower.startsWith("recipe:")) {
            String id = name.trim().substring("recipe:".length()).trim();
            return id.isEmpty()
                    ? PatternRecipes.find(catalog, null, null, 10, "markdown")
                    : PatternRecipes.find(catalog, id, null, 1, "markdown");
        }
        // Accept an exact recipe ID without the recipe: prefix only when no kind was requested.
        // An explicit kind=eip must continue to resolve the named EIP sample.
        if (catalog != null && (kind == null || kind.isBlank())) {
            try {
                JsonObject recipe = PatternRecipes.find(catalog, name, null, 1, "markdown");
                if (recipe.get("count") instanceof Number count && count.intValue() > 0) {
                    return recipe;
                }
            } catch (ToolExecutionException ignored) {
                // Older/custom catalogs may not package pattern recipes; continue with normal sample resolution.
            }
        }

        boolean kameletKind = "kamelet".equalsIgnoreCase(kind) || "kamelet file".equalsIgnoreCase(kind);
        if (kameletKind || lower.contains("kamelet") && !lower.equals("kamelet") && kind == null) {
            // kamelet-custom, custom-kamelet, kamelet-action: how to write a Kamelet file
            List<Map<String, String>> files = kameletFileSamples(catalog);
            if (!files.isEmpty()) {
                JsonObject answer = new JsonObject();
                answer.put("name", name.trim());
                answer.put("kind", "kamelet file");
                answer.put("placement", KAMELET_FILE_PLACEMENT);
                putSamples(answer, files, Math.max(1, Math.min(MAX_LIMIT, limit <= 0 ? DEFAULT_LIMIT : limit)));
                answer.put("guide", AuthoringTools.KAMELET_GUIDE);
                return answer;
            }
        }
        JsonObject answer = doSample(catalog, kind, name, limit);
        CatalogDocs.putChoice(answer, answer.get("name") instanceof String resolved ? resolved : name);
        if (lower.equals("citrus")) {
            answer.put("citrusTest", CitrusTestDocs.HINT);
        }
        if (lower.equals("kamelet") && !answer.containsKey("error")) {
            // the samples show a route that uses a Kamelet; a model asking for kamelet often wants to write one
            List<Map<String, String>> files = kameletFileSamples(catalog);
            if (!files.isEmpty()) {
                JsonObject file = new JsonObject();
                file.put("source", files.get(0).get("source"));
                file.put("placement", KAMELET_FILE_PLACEMENT);
                file.put("yaml", files.get(0).get("yaml"));
                answer.put("kameletFile", file);
            }
            answer.put("guide", AuthoringTools.KAMELET_GUIDE);
        }
        return answer;
    }

    static final String KAMELET_FILE_PLACEMENT = "a file of its own, <name>.kamelet.yaml, beside the routes; a route"
                                                 + " uses it as kamelet:<name>";

    private static final Pattern KAMELET_FILE_BLOCK = Pattern.compile(
            "(?m)^\\.([\\w.-]+\\.kamelet\\.yaml)\\s*\\n\\[source,yaml\\]\\s*\\n----\\n(.*?)\\n----", Pattern.DOTALL);

    /** The Kamelet files of the guide on writing a Kamelet (kamelet-custom.adoc), the action first. */
    static List<Map<String, String>> kameletFileSamples(CamelCatalog catalog) {
        String adoc = null;
        try {
            adoc = catalog != null ? catalog.asciiDoc("kamelet-custom") : null;
        } catch (Exception e) {
            // no guide in this catalog
        }
        List<Map<String, String>> answer = new ArrayList<>();
        if (adoc != null) {
            Matcher m = KAMELET_FILE_BLOCK.matcher(adoc);
            while (m.find()) {
                Map<String, String> sample = Map.of("source", "kamelet-custom.adoc: " + m.group(1), "yaml", m.group(2) + "\n");
                // the action first: the building block a project writes most
                if (m.group(2).contains("kamelet.type: action")) {
                    answer.add(0, sample);
                } else {
                    answer.add(sample);
                }
            }
        }
        return answer;
    }

    private static JsonObject doSample(CamelCatalog catalog, String kind, String name, int limit) {
        JsonObject answer = new JsonObject();
        String given = name != null ? name.trim() : "";
        if (given.isEmpty()) {
            answer.put("error", "name is required, e.g. onException, aggregate, circuitBreaker, split, rest, kafka, csv, jq");
            return answer;
        }
        String wanted = normalizeKind(kind);
        if (wanted != null && !KINDS.contains(wanted)) {
            answer.put("error", "kind must be one of " + String.join(", ", KINDS) + ", got '" + kind + "'");
            return answer;
        }
        int max = Math.max(1, Math.min(MAX_LIMIT, limit <= 0 ? DEFAULT_LIMIT : limit));
        boolean eips = wanted == null || wanted.equals("eip");

        // what to do that a component does (call service)
        String[] componentIntent = COMPONENT_INTENTS.get(given.toLowerCase(Locale.ROOT));
        if (componentIntent != null && catalog != null && (wanted == null || wanted.equals("component"))) {
            JsonObject found = catalogAnswer(catalog, "component", componentIntent[0], max);
            found.put("note", "'" + given + "' is done with " + componentIntent[1]);
            return found;
        }
        // an EIP or a file entry by its name, a part of it, or what to do
        if (eips) {
            String key = resolveExact(given);
            if (key != null) {
                return eipAnswer(catalog, given, key, max, wanted == null ? alsoKinds(catalog, given) : List.of());
            }
        }
        // a component, data format or language by its name
        if (catalog != null && !"eip".equals(wanted)) {
            Map<String, String> kinds = new TreeMap<>();
            for (String k : wanted != null ? List.of(wanted) : CATALOG_KINDS) {
                String canonical = canonical(catalog, k, given);
                if (canonical != null) {
                    kinds.put(k, canonical);
                }
            }
            if (kinds.size() > 1) {
                // the kinds with samples decide (file is a component with examples and a language without)
                Map<String, String> withSamples = new TreeMap<>();
                kinds.forEach((k, canonical) -> {
                    if (!fromCatalog(catalog, k, canonical).samples().isEmpty()) {
                        withSamples.put(k, canonical);
                    }
                });
                if (!withSamples.isEmpty()) {
                    kinds = withSamples;
                }
            }
            if (kinds.size() > 1) {
                answer.put("name", given);
                answer.put("kinds", new JsonArray(new ArrayList<>(kinds.keySet())));
                answer.put("hint", "'" + given + "' is a " + String.join(" and a ", kinds.keySet())
                                   + "; ask again with kind");
                return answer;
            }
            if (kinds.size() == 1) {
                Map.Entry<String, String> only = kinds.entrySet().iterator().next();
                return catalogAnswer(catalog, only.getKey(), only.getValue(), max);
            }
        }
        // an alias of an EIP model (fan-out, dedup, rate-limit) or a word of its title
        if (eips) {
            String key = resolveAlias(catalog, given);
            if (key != null) {
                return eipAnswer(catalog, given, key, max, List.of());
            }
        }
        answer.put("error", "No sample for '" + given + "'" + (wanted != null ? " as a " + wanted : ""));
        answer.put("suggestions", new JsonArray(suggestions(catalog, wanted, given)));
        // the name may still be an EIP (dedup is idempotentConsumer) whose page has no YAML example
        List<String> eipNames = catalog != null && eips ? catalog.suggestEipNames(given, 1) : List.of();
        if (!eipNames.isEmpty()) {
            answer.put("eip", eipNames.get(0));
            answer.put("hint", "'" + given + "' is the " + eipNames.get(0) + " EIP, which has no YAML sample; "
                               + "camel_catalog_doc gives its options");
        } else {
            answer.put("hint", "camel_catalog_doc gives the options of an EIP, component, data format or language; "
                               + "the sample tool covers what the documentation shows with YAML examples");
        }
        return answer;
    }

    private static JsonObject eipAnswer(CamelCatalog catalog, String given, String key, int max, List<String> also) {
        JsonObject answer = new JsonObject();
        String partOf = PART_OF.get(normalize(given));
        answer.put("name", key);
        answer.put("kind", "eip");
        boolean pattern = isPatternPage(catalog, key);
        if (partOf != null) {
            answer.put("partOf", partOf);
        } else if (!pattern && !key.equalsIgnoreCase(normalize(given))) {
            answer.put("note", "'" + given + "' is done with the " + key + " EIP");
        }
        if (pattern) {
            // the q4p night (qwen4, Dec 2026): the answer for request-reply was named requestReply and placed as a
            // step, and the model wrote a requestReply: step, which the validator refused
            String writtenAs = PATTERN_WRITTEN_AS.get(key);
            answer.put("placement", PATTERN_PLACEMENT.formatted(key)
                                    + (writtenAs != null ? "; it is written as " + writtenAs : ""));
        } else {
            answer.put("placement", placement(key));
        }
        // the kind of error handler asked for, not the errorHandler it is a part of: noErrorHandler handles nothing
        // (r25: the note showed on 7 noErrorHandler answers)
        String kind = ERROR_HANDLERS.stream().filter(h -> h.equalsIgnoreCase(normalize(given))).findFirst().orElse(key);
        if (actsOnExceptions(kind)) {
            answer.put("trigger", ON_EXCEPTION_ONLY);
        }
        List<Map<String, String>> list = fromCatalog(catalog, "eip", key).samples();
        if (list.isEmpty()) {
            list = samples().getOrDefault(PATTERNS_ON_PAGE_OF.getOrDefault(key, key), List.of());
        }
        if (partOf != null) {
            answer.put("note", given + " is a part of " + partOf + "; " + (shows(list, given)
                    ? "the sample shows it in place"
                    : "the samples show another kind in the same place: write " + given + " where they write theirs,"
                      + " and camel_catalog_doc " + given + " gives its options"));
        }
        putSamples(answer, list, max);
        if (!also.isEmpty()) {
            answer.put("also", new JsonArray(also));
            answer.put("hint", "'" + given + "' is also a " + String.join(" and a ", also)
                               + "; ask with kind for that sample");
        }
        List<String> recipeIds = PatternRecipes.idsForEip(catalog, key);
        if (!recipeIds.isEmpty()) {
            answer.put("recipeAvailable", new JsonArray(recipeIds));
            answer.put("recipeHint", "Recipe available: " + String.join(", ", recipeIds)
                                     + ". For the complete problem-level route, call camel_catalog_sample with "
                                     + "name=recipe:<id> to get the Markdown route, options and pitfalls.");
        }
        return answer;
    }

    /** Whether one of the samples writes the given key, such as refErrorHandler: under errorHandler:. */
    private static boolean shows(List<Map<String, String>> samples, String key) {
        String k = key.toLowerCase(Locale.ROOT) + ":";
        return samples.stream().anyMatch(s -> s.get("yaml") != null && s.get("yaml").toLowerCase(Locale.ROOT).contains(k));
    }

    private static JsonObject catalogAnswer(CamelCatalog catalog, String kind, String name, int max) {
        JsonObject answer = new JsonObject();
        answer.put("name", name);
        answer.put("kind", kind);
        answer.put("placement", placement(catalog, kind, name));
        Found found = fromCatalog(catalog, kind, name);
        putSamples(answer, found.samples(), max);
        if (found.samples().isEmpty()) {
            answer.put("hint", "the documentation of " + name + " has no YAML route example; camel_catalog_doc gives "
                               + "its options" + ("component".equals(kind) ? " and the uri syntax" : ""));
        } else if ("component".equals(kind) && !found.endpoint()) {
            answer.put("note", "none of the examples of the documentation uses a " + name + " endpoint; they show the "
                               + "component in another way (a properties function, a policy, a converter)");
        }
        if ("component".equals(kind) && "kamelet".equals(name)) {
            // the samples show how a route uses a Kamelet; writing the .kamelet.yaml file is on its own page
            answer.put("guide", AuthoringTools.KAMELET_GUIDE);
        }
        return answer;
    }

    private static void putSamples(JsonObject answer, List<Map<String, String>> list, int max) {
        JsonArray arr = new JsonArray();
        for (Map<String, String> s : list.subList(0, Math.min(max, list.size()))) {
            JsonObject jo = new JsonObject();
            jo.put("source", s.get("source"));
            jo.put("yaml", s.get("yaml"));
            arr.add(jo);
        }
        answer.put("samples", arr);
        answer.put("count", list.size());
    }

    /** The catalog kinds, other than the EIPs, the name has samples in. */
    private static List<String> alsoKinds(CamelCatalog catalog, String given) {
        List<String> also = new ArrayList<>();
        if (catalog != null) {
            for (String k : CATALOG_KINDS) {
                String canonical = canonical(catalog, k, given);
                if (canonical != null && !fromCatalog(catalog, k, canonical).samples().isEmpty()) {
                    also.add(k);
                }
            }
        }
        return also;
    }

    /**
     * The catalog name of the given kind the name stands for, when it has a documentation page: the name itself, or the
     * name in another case; for a component also a page that groups components (mail).
     */
    static String canonical(CamelCatalog catalog, String kind, String given) {
        List<String> names = switch (kind) {
            case "component" -> catalog.findComponentNames();
            case "dataformat" -> catalog.findDataFormatNames();
            case "language" -> catalog.findLanguageNames();
            default -> List.of();
        };
        String name = names.contains(given) ? given : null;
        if (name == null) {
            for (String n : names) {
                if (n.equalsIgnoreCase(given)) {
                    name = n;
                    break;
                }
            }
        }
        if ("component".equals(kind)) {
            if (name != null) {
                return componentPage(catalog, name) != null ? name : null;
            }
            String page = given.toLowerCase(Locale.ROOT);
            return catalog.asciiDoc(page + "-component") != null ? page : null;
        }
        if ("dataformat".equals(kind)) {
            return name != null && !dataFormatPages(catalog, name).isEmpty() ? name : null;
        }
        return name != null && catalog.asciiDoc(name + "-" + kind) != null ? name : null;
    }

    /**
     * The documentation pages of a data format: its own, the page of its artifact (bindyCsv, bindyFixed and bindyKvp
     * are on the bindy page), or the pages of its variants by major version (jackson2 and jackson3 for jackson).
     */
    static List<String> dataFormatPages(CamelCatalog catalog, String name) {
        if (catalog.asciiDoc(name + "-dataformat") != null) {
            return List.of(name + "-dataformat");
        }
        // a data format with a page per variant (jackson2 and jackson3) is on all of them, whichever artifact the
        // catalog names for it
        List<String> variants = new ArrayList<>();
        Pattern variant = Pattern.compile(Pattern.quote(name) + "\\d+-dataformat");
        for (String doc : catalog.findDocNames()) {
            if (variant.matcher(doc).matches()) {
                variants.add(doc);
            }
        }
        if (!variants.isEmpty()) {
            Collections.sort(variants);
            return variants;
        }
        DataFormatModel model = catalog.findDataFormatNames().contains(name) ? catalog.dataFormatModel(name) : null;
        String artifactId = model != null ? model.getArtifactId() : null;
        if (artifactId != null && artifactId.startsWith("camel-")) {
            String page = artifactId.substring("camel-".length()) + "-dataformat";
            if (catalog.asciiDoc(page) != null) {
                return List.of(page);
            }
        }
        return variants;
    }

    /**
     * What the samples that use the data format itself write, to put them first: a page can show its siblings too (the
     * univocity pages show the csv, fixed and tsv formats), and bindyCsv, bindyFixed and bindyKvp are all bindy, with
     * the type Csv, Fixed or KeyValue.
     */
    static Pattern dataFormatUse(CamelCatalog catalog, String name) {
        DataFormatModel model = catalog.findDataFormatNames().contains(name) ? catalog.dataFormatModel(name) : null;
        if (model == null) {
            return null;
        }
        if (name.equals(model.getModelName())) {
            return Pattern.compile("^[\\s-]*" + Pattern.quote(name) + ":", Pattern.MULTILINE);
        }
        return model.getOptions().stream()
                .filter(o -> "type".equals(o.getName()) && o.getDefaultValue() != null)
                .findFirst()
                .map(o -> Pattern.compile(
                        "^\\s*type:\\s*[\"']?" + Pattern.quote(o.getDefaultValue().toString()) + "[\"']?\\s*$",
                        Pattern.MULTILINE))
                .orElse(null);
    }

    static String normalizeKind(String kind) {
        if (kind == null || kind.isBlank()) {
            return null;
        }
        String k = kind.trim().toLowerCase(Locale.ROOT).replace("-", "").replace(" ", "").replace("_", "");
        if (k.endsWith("s")) {
            k = k.substring(0, k.length() - 1);
        }
        return k;
    }

    /** The kinds of error handler, each the one key under errorHandler:. */
    static final Set<String> ERROR_HANDLERS = Set.of("errorHandler", "deadLetterChannel", "defaultErrorHandler",
            "noErrorHandler", "jtaTransactionErrorHandler", "springTransactionErrorHandler", "refErrorHandler");

    /**
     * When the error handler and onException act, for their sample and doc answers. r24 jms step 3: told to move an
     * order the stock service cannot reserve to a dead letter queue, the model added the dead letter channel and no
     * throw, in 7 runs of 7, so the answer "not enough" never reached it. The first sample throws, but nothing said
     * why.
     */
    static final String ON_EXCEPTION_ONLY = "the error handler and onException act only when a step fails with an"
                                            + " exception. A reply or a value that means no, such as \"not enough\" or"
                                            + " \"declined\", is a normal message to them: test it (filter or choice) and"
                                            + " throw an exception there (throwException), so the redelivery and the"
                                            + " dead letter channel apply to it";

    /** Whether the answer for this EIP says when it acts: the error handlers that handle, and onException. */
    static boolean actsOnExceptions(String name) {
        return "onException".equals(name) || ERROR_HANDLERS.contains(name) && !"noErrorHandler".equals(name);
    }

    /**
     * Where a pattern page of the Enterprise Integration Patterns book goes: its name (requestReply, eventMessage,
     * scatterGather) is the name of the page, not a step (two are options: messageHistory of route, keyValueRepository
     * of cache).
     */
    static final String PATTERN_PLACEMENT = "a pattern of the Enterprise Integration Patterns book, not a step:"
                                            + " there is no %s: step in a route; write it as the samples do, with"
                                            + " the steps and options they use";

    /** How the pattern pages whose name invites a step of its own are written in a route. */
    static final Map<String, String> PATTERN_WRITTEN_AS = Map.of(
            "requestReply", "a to: with pattern: InOut (or the endpoint parameter exchangePattern: InOut): after the"
                            + " to: the body is the reply; variableReceive: <name> on the to: keeps the sent message"
                            + " as the body and puts the reply in ${variable.<name>}",
            "eventMessage", "a to: with pattern: InOnly (or the endpoint parameter exchangePattern: InOnly): the route"
                            + " sends the message and does not wait for a reply",
            "resilience4j", "circuitBreaker:, with resilience4jConfiguration: inside it for its settings",
            "faultTolerance", "circuitBreaker:, with faultToleranceConfiguration: inside it for its settings");

    /**
     * Whether the name of a shipped sample is a pattern page of the book (requestReply, eventMessage), which the
     * catalog has no EIP model for, so no route writes it as a step. The top-level entries (beans) have no model
     * either.
     */
    static boolean isPatternPage(CamelCatalog catalog, String key) {
        return catalog != null && !TOP_LEVEL.contains(key) && catalog.eipModel(key) == null;
    }

    static String placement(String key) {
        if (ERROR_HANDLERS.contains(key)) {
            // a step it is not, and it has two places (CAMEL-25370)
            return "errorHandler: with the kind (deadLetterChannel, defaultErrorHandler, noErrorHandler) as its one key,"
                   + " either as a top-level list item - errorHandler: for every route of the file, or under one route, next to from:,"
                   + " for that route only, or inside a routeConfiguration for the routes that use it; never a step";
        }
        if (TOP_LEVEL.contains(key)) {
            return "top-level entry: a list item at the same level as route or from, not a step inside a route";
        }
        String owner = SETTINGS_OF.get(key);
        if (owner != null) {
            return "the settings of " + owner + ": written inside " + owner + " as " + key + ":, not as a step";
        }
        // a part whose page has examples of its own, such as onFallback, is still not a step
        String partOf = PART_OF.get(key);
        if (partOf != null) {
            return partOfPlacement(partOf);
        }
        return "a step inside the steps of a route (or of another EIP)";
    }

    /**
     * Where an EIP of the catalog goes in a YAML file, for its camel_catalog_doc answer (CAMEL-25539): a top-level
     * entry, the error handler, a part of another EIP, or a step. Null for an element written under the EIP or the
     * configuration that holds it (resilience4jConfiguration, a load balancer) and for a verb of rest, whose place the
     * doc of that EIP gives.
     */
    static String placement(EipModel model) {
        String name = model.getName();
        if (ERROR_HANDLERS.contains(name) || TOP_LEVEL.contains(name)) {
            return placement(name);
        }
        String partOf = PART_OF.get(name);
        if (partOf != null) {
            return partOfPlacement(partOf);
        }
        String label = model.getLabel() != null ? model.getLabel() : "";
        if (model.isInput() && !List.of(label.split(",")).contains("rest")) {
            return placement(name);
        }
        return null;
    }

    private static String partOfPlacement(String partOf) {
        return "a part of " + partOf + ": written inside " + partOf + ", not as a step of its own";
    }

    /**
     * Whether camel_catalog_sample answers the EIP with at least one sample: one validated from its documentation page,
     * or a shipped one (also the sample of the EIP it is a part of, which shows it in place).
     */
    static boolean hasEipSample(CamelCatalog catalog, String name) {
        JsonArray samples = (JsonArray) sample(catalog, "eip", name, 1).get("samples");
        return samples != null && !samples.isEmpty();
    }

    /**
     * Where a building block of the kind goes in a route file.
     *
     * @param catalog the catalog
     * @param kind    eip, component, dataformat or language
     * @param name    the name
     */
    public static String placement(CamelCatalog catalog, String kind, String name) {
        switch (kind) {
            case "component": {
                ComponentModel model = componentModel(catalog, name);
                if (model != null && model.isConsumerOnly()) {
                    return "an endpoint uri in from: only (a consumer; it cannot be used in to:)";
                }
                if (model != null && model.isProducerOnly()) {
                    return "an endpoint uri in to: only (a producer; it cannot be used in from:)";
                }
                return "an endpoint uri in from: (consumer) or to: (producer)";
            }
            case "dataformat":
                return "a marshal or unmarshal step inside the steps of a route, with the data format and its options"
                       + " under it";
            case "language":
                return "the expression of a step (setBody, setHeader, filter, when, split, ...), under expression:";
            default:
                return placement(name);
        }
    }

    /**
     * Resolves a user given name to a shipped sample key: exact, an intent, a part of another EIP, or case-insensitive.
     */
    static String resolveExact(String given) {
        String n = normalize(given);
        if (samples().containsKey(n)) {
            return n;
        }
        String intent = INTENTS.get(given.trim().toLowerCase(Locale.ROOT));
        if (intent != null && samples().containsKey(intent)) {
            return intent;
        }
        String partOf = PART_OF.get(n);
        if (partOf != null && samples().containsKey(partOf)) {
            return partOf;
        }
        for (String k : samples().keySet()) {
            if (k.equalsIgnoreCase(n)) {
                return k;
            }
        }
        // an entry whose examples are on the page of another EIP, which the shipped set does not have: they come from
        // the catalog's documentation (CAMEL-25735)
        for (String k : SAMPLES_ON_PAGE_OF.keySet()) {
            if (k.equalsIgnoreCase(n)) {
                return k;
            }
        }
        // an EIP whose examples are on the pages of what it belongs to (CAMEL-25774)
        for (String k : SAMPLES_IN_PAGES_OF.keySet()) {
            if (k.equalsIgnoreCase(n)) {
                return k;
            }
        }
        // a pattern of the book that is described on the page of another one
        for (String k : PATTERNS_ON_PAGE_OF.keySet()) {
            if (k.equalsIgnoreCase(n)) {
                return k;
            }
        }
        return null;
    }

    /**
     * Resolves a user given name through the catalog's EIP models: an alias (fan-out, dedup, rate-limit) or a word of
     * the title, then the EIP an aliased part without samples belongs to.
     */
    static String resolveAlias(CamelCatalog catalog, String given) {
        if (catalog == null) {
            return null;
        }
        for (String eip : catalog.suggestEipNames(given, 3)) {
            if (samples().containsKey(eip)) {
                return eip;
            }
            String whole = PART_OF.get(eip);
            if (whole != null && samples().containsKey(whole)) {
                return whole;
            }
        }
        return null;
    }

    static String normalize(String given) {
        String n = given.trim();
        if (n.endsWith("-eip")) {
            n = n.substring(0, n.length() - 4);
        }
        if (n.contains("-")) {
            String[] parts = n.split("-");
            StringBuilder sb = new StringBuilder(parts[0].toLowerCase(Locale.ROOT));
            for (int i = 1; i < parts.length; i++) {
                if (!parts[i].isEmpty()) {
                    sb.append(Character.toUpperCase(parts[i].charAt(0))).append(parts[i].substring(1));
                }
            }
            n = sb.toString();
        }
        return n;
    }

    /**
     * Names close to the given one: the shipped keys, and with a catalog its components, data formats and languages.
     */
    private static List<String> suggestions(CamelCatalog catalog, String wanted, String given) {
        List<String> out = wanted == null || wanted.equals("eip") ? suggest(normalize(given)) : new ArrayList<>();
        if (catalog != null) {
            for (String kind : CATALOG_KINDS) {
                if (wanted == null || wanted.equals(kind)) {
                    suggestCatalog(out, catalog, kind, given, kind.equals("component") ? 3 : 2);
                }
            }
        }
        return out;
    }

    /** Adds the catalog names of the kind close to the given one, only those with a page to come back for. */
    private static void suggestCatalog(List<String> out, CamelCatalog catalog, String kind, String given, int max) {
        List<String> found = switch (kind) {
            case "component" -> catalog.suggestComponentNames(given, max * 3);
            case "dataformat" -> catalog.suggestDataFormatNames(given, max * 3);
            default -> catalog.suggestLanguageNames(given, max * 3);
        };
        int n = 0;
        for (String s : found) {
            if (n < max && canonical(catalog, kind, s) != null) {
                out.add(s + " (" + kind + ")");
                n++;
            }
        }
    }

    static List<String> suggest(String n) {
        List<String> out = new ArrayList<>();
        String lower = n.toLowerCase(Locale.ROOT);
        for (String k : samples().keySet()) {
            String kl = k.toLowerCase(Locale.ROOT);
            if (kl.contains(lower) || lower.contains(kl) || distance(kl, lower) <= Math.max(2, lower.length() / 3)) {
                out.add(k);
            }
            if (out.size() >= 8) {
                break;
            }
        }
        return out;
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
}
