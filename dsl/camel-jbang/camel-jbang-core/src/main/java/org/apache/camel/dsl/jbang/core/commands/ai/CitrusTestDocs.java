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

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;

import org.apache.camel.dsl.jbang.core.common.CitrusCatalogVersion;
import org.apache.camel.tooling.model.CitrusCatalogItemModel;
import org.apache.camel.tooling.model.CitrusCatalogModel;
import org.apache.camel.tooling.model.CitrusCatalogOptionModel;
import org.apache.camel.util.json.JsonArray;
import org.apache.camel.util.json.JsonObject;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.json.JsonMapper;

/**
 * The Citrus YAML test DSL as the catalog tools answer it: what a test file is, its keys, its actions, a sample test,
 * and the keys of one action, all from the test schema of the Citrus catalog (the one {@link CitrusTestChecks} checks a
 * test with). A model asked to write a Citrus test searched the Camel catalog for it (camel_catalog_find citrus test
 * yaml, camel_catalog_sample citrus test) and found nothing, then read section after section of the citrus component
 * page, which is about a component of routes, until it ran out of tool calls without writing the test
 * (test-citrus-orders of the local-model benchmark, qwen4, Dec 2026: 12 of 12 runs).
 * <p/>
 * The schema is the documentation: each action and key has its description there. An action is shown as the YAML it is
 * written in, each key with its type and description as a comment, so the answer can be copied.
 */
public final class CitrusTestDocs {

    /** The name the catalog tools give the Citrus YAML test DSL (camel_catalog_doc name=citrus-test). */
    public static final String NAME = "citrus-test";

    /** What the answers are about, for the hints of other answers. */
    public static final String HINT = "A Citrus test (test/<name>.citrus.it.yaml, run with camel test run) is written in the"
                                      + " Citrus YAML test DSL, not with the citrus component: camel_catalog_doc"
                                      + " name=citrus-test describes it with a sample test, docPage=<action> (http,"
                                      + " http:sendRequest, camel:cli:run) gives the keys of an action,"
                                      + " docPage=endpoints:<type> (kafka, http:client) those of an endpoint,"
                                      + " docPage=functions and docPage=matchers the functions (citrus:randomNumber(5))"
                                      + " and validation matchers (@greaterThan(3)@), and"
                                      + " camel_catalog_sample name=citrus-test returns the sample test";

    private static final String SAMPLE_RESOURCE = "citrus-test-sample.yaml";
    /** How many actions of a group the overview names; docPage=<group> names them all. */
    private static final int MAX_SUB_ACTIONS = 8;
    /** How deep the keys under an action are shown. */
    private static final int MAX_DEPTH = 5;
    /** How many lines the YAML of an action may have; more are left out with a note. */
    private static final int MAX_LINES = 80;
    /** The method of an HTTP request that stands for the others in the YAML of an action. */
    private static final List<String> PREFERRED = List.of("POST", "GET");
    private static final Set<String> ACTION_REFS = Set.of("#/definitions/TestActions", "#/definitions/TestActionBuilder");

    private static final String ACTION_CATALOG = "citrus-catalog-aggregate-test-actions.json";
    /** The endpoint catalog of Citrus: the description and the Citrus module of each endpoint type, by its group. */
    private static final String ENDPOINT_CATALOG = "citrus-catalog-aggregate-endpoints.json";
    /** The keys of an item of endpoints: that every endpoint type has; the other keys are the endpoint types. */
    private static final Set<String> ENDPOINT_KEYS
            = Set.of("autoClose", "autoRemove", "name", "properties", "type", "uri");
    /** The words of a docPage that ask for the endpoints of a test (docPage=endpoints:kafka, kafka endpoint). */
    private static final Set<String> ENDPOINT_WORDS = Set.of("endpoints", "endpoint");
    /** An item of endpoints: and an action that uses it, checked against the test schema by the tests. */
    static final String ENDPOINT_EXAMPLE = """
            endpoints:
              - kafka:
                  name: ordersTopic
                  topic: orders
                  server: localhost:9092
            actions:
              - send:
                  endpoint: ordersTopic
                  message:
                    body:
                      data: '{"orderId": "ORD-1001"}'
            """;
    /** The words of a docPage that ask for the configuration of a test: its beans (docPage=configuration, beans). */
    private static final Set<String> CONFIGURATION_WORDS = Set.of("configuration", "beans", "bean");
    /**
     * The clients of the brokers Citrus has none of, by the package of their classes: a bean of such a class needs its
     * Maven artifact on a # deps: line of the test, or camel test run fails with a ClassNotFoundException.
     */
    static final Map<String, String> BEAN_CLIENTS = Map.of(
            "org.apache.activemq.artemis.", "org.apache.artemis:artemis-jakarta-client:"
                                            + CitrusCatalogVersion.ARTEMIS_VERSION);
    /** What connectionFactory of a jms endpoint is, for the endpoint pages and the checks. */
    static final String CONNECTION_FACTORY_NOTE
            = "connectionFactory is the name of a bean of the test, not a class or a URL: declare the bean under"
              + " configuration: beans: with its class and properties (camel_catalog_doc name=citrus-test"
              + " docPage=configuration), such as the ActiveMQConnectionFactory of an Artemis broker. Citrus has no JMS"
              + " client of its own: the test names the client of the broker with a line at its top, # deps: "
              + BEAN_CLIENTS.get("org.apache.activemq.artemis.");
    /**
     * How the openapi actions take the request: from test variables, as the action has no keys for it. A model that was
     * to check GET /orders/{id} against the API description looked 25 calls for where the id goes, and wrote no test
     * (contracts-rest-code-first step 4 of the local-model benchmark, qwen4, Dec 2026).
     */
    static final String OPENAPI_NOTE
            = "specification is the URL (or file) of the API description, client the base URL of the service, such as"
              + " http://localhost:8080, and operation the operationId. sendRequest has no keys for the request"
              + " itself: the path, query and header parameters of the operation come from test variables of the same"
              + " name (variables: - name: id, value: ORD-1002 for /orders/{id}), and a request body is generated from"
              + " the schema of the operation. receiveResponse checks the answer against the schema of the operation,"
              + " with status the expected status code. Each openapi action names its specification and its client"
              + " (server for receiveRequest and sendResponse): Citrus cannot load a receiveResponse without client."
              + " An openapi action does one thing, so the request and the check of its response are two openapi"
              + " actions, one with sendRequest and one with receiveResponse.";
    /**
     * How a receive selects a Kafka record: by key or header, within a window back in time. A model wrote an XPath
     * expression there, and Citrus failed with an ArrayIndexOutOfBoundsException (connect-service-kafka-orders step 5
     * of the local-model benchmark, qwen4, Dec 2026).
     */
    static final String KAFKA_SELECT_NOTE
            = "select of a receive from a Kafka endpoint picks a record by its key or by a header, within a window back"
              + " in time, which it needs: select: \"citrus_kafka_messageKey = 'ORD-1001' AND event-lookback-window ="
              + " 'PT1M'\", or \"header-filter-key = '<header>' AND header-filter-value = '<value>' AND"
              + " event-lookback-window = 'PT1M'\". It looks only at the records the topic has when the receive"
              + " starts, and does not wait for one: let the test wait until the record is published, such as with"
              + " camel: cli: verify of the log line the route writes for it, before the receive. Without select, a"
              + " Kafka receive takes the first record its consumer group reads, from the start of the topic, which"
              + " may be a record of an earlier run.";
    /** Where the resources of camel cli run are: the folder of the integration, not of the test. */
    static final String RESOURCES_NOTE
            = "file of the integration and of systemProperties is relative to the test (../orders.camel.yaml), but each"
              + " item of resources is given to camel run in the folder of the integration, so it is relative to that"
              + " folder: Order.java for a file beside the integration, not ../Order.java.";
    /**
     * Which log line camel cli verify can wait for. Models took a line from the log of the integration they edit, which
     * runs in dev mode, and waited for RouteWatcherReloadStrategy, which the integration of a test does not print: the
     * test failed after 60 attempts (connect-service-jms-request-reply step 6 of the local-model benchmark, qwen4, Dec
     * 2026, 2 of 7 runs).
     */
    static final String VERIFY_NOTE
            = "logMessage is a line the integration prints, such as \"Started <routeId>\" (one for each route as it"
              + " starts) or \"(<integration>) started\" (once, when all routes are started). The integration that"
              + " the camel cli run action of the test starts does not run in dev mode, so the lines of dev mode, such as"
              + " RouteWatcherReloadStrategy and the reload lines, do not come: not every line of the log of an"
              + " integration run with camel run --dev is printed in the test.";
    /** A test with the beans of a jms endpoint, checked against the test schema by the tests. */
    static final String CONFIGURATION_EXAMPLE = """
            # deps: %s
            name: stock-service-test
            configuration:
              beans:
                - name: artemisCF
                  type: org.apache.activemq.artemis.jms.client.ActiveMQConnectionFactory
                  properties:
                    brokerURL: tcp://localhost:61616
                    user: artemis
                    password: artemis
            endpoints:
              - jms:
                  synchronous:
                    name: stockService
                    destination: stock
                    connectionFactory: artemisCF
            actions:
              - send:
                  endpoint: stockService
                  message:
                    body:
                      data: '{"orderId": "ORD-1001"}'
              - receive:
                  endpoint: stockService
                  message:
                    body:
                      data: reserved
            """.formatted(BEAN_CLIENTS.get("org.apache.activemq.artemis."));
    private static final ObjectMapper JSON = JsonMapper.builderWithJackson2Defaults().build();

    private static volatile String sample;
    private static volatile Set<String> actionNames;

    private CitrusTestDocs() {
    }

    /**
     * Whether a name or kind of camel_catalog_doc or camel_catalog_sample asks for the Citrus YAML test DSL:
     * citrus-test, citrus test yaml, citrus yaml dsl, citrus-yaml; not citrus alone, which is the component.
     */
    public static boolean isCitrusTest(String name) {
        if (name == null) {
            return false;
        }
        String lower = name.trim().toLowerCase(Locale.ROOT);
        if (!lower.startsWith("citrus") || lower.equals("citrus")) {
            return false;
        }
        String rest = lower.substring("citrus".length()).replaceAll("[^a-z]+", " ").strip();
        return !rest.isEmpty() && List.of(rest.split(" ")).stream()
                .allMatch(w -> Set.of("test", "tests", "testing", "yaml", "dsl", "it", "case", "testcase", "file",
                        "action", "actions", "syntax", "sample", "example", "examples").contains(w));
    }

    /** Whether a find term is about Citrus tests: it names citrus, and is more than the component name alone. */
    public static boolean findsCitrusTest(String term) {
        if (term == null) {
            return false;
        }
        String lower = term.trim().toLowerCase(Locale.ROOT);
        return lower.contains("citrus") && (isCitrusTest(lower) || lower.contains("test") || lower.contains("yaml")
                || lower.contains("function") || lower.contains("matcher"));
    }

    /** The match camel_catalog_find adds for a term about Citrus tests. */
    public static JsonObject findMatch() {
        JsonObject o = new JsonObject();
        o.put("kind", NAME);
        o.put("name", NAME);
        o.put("title", "Citrus YAML test DSL");
        o.put("description", "How to write a Citrus test (test/<name>.citrus.it.yaml, run with camel test run): its"
                             + " keys, its actions, its functions and validation matchers, and a sample test;"
                             + " camel_catalog_doc name=citrus-test");
        return o;
    }

    /**
     * The Citrus YAML test DSL (no action given), or the keys of one action, such as http, http:sendRequest,
     * camel:cli:run or "camel cli verify".
     *
     * @param action the action, or null for the DSL itself
     * @param all    whether to show the advanced keys too
     */
    public static JsonObject doc(String action, boolean all) {
        if (!CitrusTestChecks.hasSchema()) {
            JsonObject err = CatalogDocs.error("The test schema of Citrus " + CitrusTestChecks.version()
                                               + " could not be loaded (" + CitrusTestChecks.schemaProblem() + ")");
            err.put("sample", sample());
            return err;
        }
        if (action == null || action.isBlank() || isCitrusTest(action) || "main".equalsIgnoreCase(action.trim())) {
            return overview();
        }
        if (isConfigurationPage(action)) {
            return configuration();
        }
        CitrusFunctionDocs.Page function = CitrusFunctionDocs.page(action, false);
        if (function != null) {
            return CitrusFunctionDocs.doc(function);
        }
        List<String> endpoint = endpointPath(action);
        if (endpoint != null) {
            return endpoint.isEmpty() ? endpoints() : endpoint(endpoint, all);
        }
        List<String> path = actionPath(action);
        if (path == null) {
            // a function or matcher by its name alone: changeDate, greaterThan
            function = CitrusFunctionDocs.page(action, true);
            if (function != null) {
                return CitrusFunctionDocs.doc(function);
            }
            JsonObject err = CatalogDocs.error("Citrus " + CitrusTestChecks.version() + " has no test action or"
                                               + " endpoint type '" + action.trim() + "'");
            err.put("actions", actionNames());
            err.put("endpoints", new JsonArray(endpointTypes()));
            err.put("hint", "docPage=<action>, with its group as http:sendRequest or camel:cli:run; docPage=endpoints"
                            + " lists the endpoint types, docPage=endpoints:<type> gives the keys of one,"
                            + " docPage=configuration the beans of a test, and docPage=functions and"
                            + " docPage=matchers the functions and validation matchers");
            return err;
        }
        JsonObject answer = action(path, all);
        if (path.size() == 1 && endpointTypes().contains(path.get(0))) {
            // http, soap, camel...: an action group and an endpoint type of the same name
            answer.put("endpointHint", "docPage=endpoints:" + path.get(0) + " gives the keys of a " + path.get(0)
                                       + " endpoint of the test (an item of endpoints:)");
        }
        return answer;
    }

    /**
     * Whether the text names an action of a Citrus test (http, http:sendRequest, camel cli run), its endpoints
     * (endpoints, endpoints:kafka, kafka endpoint), or its functions and matchers (functions, functions:changeDate).
     */
    public static boolean isAction(String text) {
        return text != null && !text.isBlank() && CitrusTestChecks.hasSchema()
                && (actionPath(text) != null || endpointPath(text) != null || isConfigurationPage(text)
                        || CitrusFunctionDocs.page(text, false) != null);
    }

    /** The Maven artifact of the client a bean of the class needs (# deps:), or null for a class of no such client. */
    static String clientOf(String type) {
        if (type == null) {
            return null;
        }
        for (Map.Entry<String, String> e : BEAN_CLIENTS.entrySet()) {
            if (type.trim().startsWith(e.getKey())) {
                return e.getValue();
            }
        }
        return null;
    }

    /** Whether a docPage asks for the configuration of a test: configuration, beans, configuration:beans. */
    static boolean isConfigurationPage(String text) {
        List<String> words = List.of(text.trim().toLowerCase(Locale.ROOT).split("[\\s:./]+"));
        return !words.isEmpty() && CONFIGURATION_WORDS.containsAll(words);
    }

    /**
     * The configuration of a test: the beans it declares, which an endpoint uses by name, as the connection factory of
     * a jms endpoint. A model that wrote a JMS test put the class and the broker URL of the connection factory in the
     * endpoint (connectionFactory.brokerURL: ..., Camel's way), and its docPage=configuration found no page
     * (connect-service-jms-request-reply step 6 of the local-model benchmark, qwen4, Dec 2026: no test written in 25
     * calls).
     */
    private static JsonObject configuration() {
        JsonNode node = deref(CitrusTestChecks.schema().model().at("/properties/configuration"));
        List<String> lines = new ArrayList<>();
        lines.add("configuration:" + comment(description(node), null));
        for (Map.Entry<String, JsonNode> e : properties(node).entrySet()) {
            lines.add("  " + e.getKey() + ":" + comment(description(e.getValue()), null));
            JsonNode item = items(e.getValue());
            String indent = "    - ";
            for (Map.Entry<String, JsonNode> k : properties(item).entrySet()) {
                lines.add(indent + k.getKey() + ": <" + type(k.getValue()) + ">"
                          + comment(describe(k.getValue()), null));
                indent = "      ";
            }
        }
        JsonObject answer = new JsonObject();
        answer.put("kind", NAME);
        answer.put("page", "configuration");
        answer.put("description", "A key of the test next to endpoints: and actions:. Each bean is made from its class"
                                  + " with the properties set by its setters, and is used by its name, such as"
                                  + " connectionFactory: artemisCF of a jms endpoint.");
        answer.put("yaml", String.join("\n", lines) + "\n");
        answer.put("example", CONFIGURATION_EXAMPLE);
        answer.put("classpathNote", "The class of a bean must be on the classpath of camel test run. The Citrus"
                                    + " module of an endpoint comes by itself, other classes do not: name their Maven"
                                    + " artifact on a line at the top of the test, # deps:"
                                    + " <groupId>:<artifactId>:<version> (several separated by commas). Citrus has no"
                                    + " JMS client of its own: a test of an Artemis broker needs # deps: "
                                    + BEAN_CLIENTS.get("org.apache.activemq.artemis."));
        return answer;
    }

    /**
     * The path of an endpoint type in the endpoints of a test, from a docPage as a model writes it: endpoints:kafka,
     * endpoints http client, kafka endpoint, or kafka alone when no action has that name. Empty for the endpoints
     * themselves (docPage=endpoints); null when the text is not about endpoints.
     */
    static List<String> endpointPath(String text) {
        List<String> words = new ArrayList<>();
        boolean named = false;
        for (String w : text.trim().split("[\\s:./]+")) {
            if (ENDPOINT_WORDS.contains(w.toLowerCase(Locale.ROOT))) {
                named = true;
            } else if (!w.isEmpty() && !w.equals("-")) {
                words.add(w);
            }
        }
        if (!named && (words.isEmpty() || actionPath(text) != null)) {
            return null;
        }
        JsonNode node = endpointItem();
        List<String> path = new ArrayList<>();
        for (String w : words) {
            String found = null;
            for (Map.Entry<String, JsonNode> e : properties(node).entrySet()) {
                if (e.getKey().equalsIgnoreCase(w) && (!path.isEmpty() || !ENDPOINT_KEYS.contains(e.getKey()))
                        && !properties(e.getValue()).isEmpty()) {
                    found = e.getKey();
                    break;
                }
            }
            if (found == null) {
                return null;
            }
            path.add(found);
            node = properties(node).get(found);
        }
        return path;
    }

    /** The schema of an item of endpoints: in a test. */
    private static JsonNode endpointItem() {
        return CitrusTestChecks.schema().model().at("/properties/endpoints/items");
    }

    /** The endpoint types of the test schema: kafka, http, jms... */
    static List<String> endpointTypes() {
        if (!CitrusTestChecks.hasSchema()) {
            return List.of();
        }
        List<String> answer = new ArrayList<>();
        for (Map.Entry<String, JsonNode> e : properties(endpointItem()).entrySet()) {
            if (!ENDPOINT_KEYS.contains(e.getKey()) && !properties(e.getValue()).isEmpty()) {
                answer.add(e.getKey());
            }
        }
        return answer;
    }

    /** The endpoint type of a name, as the test schema writes it (kafka, webSocket), any case; null when none. */
    static String endpointType(String name) {
        for (String type : endpointTypes()) {
            if (type.equalsIgnoreCase(name)) {
                return type;
            }
        }
        return null;
    }

    /**
     * The keys an endpoint of the type takes, those of its variants (client, server, synchronous...) included: the
     * options of an endpoint URI of that type (kafka:orders?server=localhost:9092), sorted.
     */
    static List<String> endpointKeys(String type) {
        Set<String> keys = new TreeSet<>();
        JsonNode node = properties(endpointItem()).get(type);
        for (Map.Entry<String, JsonNode> e : properties(node).entrySet()) {
            Map<String, JsonNode> variant = properties(e.getValue());
            if (variant.isEmpty()) {
                keys.add(e.getKey());
            } else {
                keys.addAll(variant.keySet());
            }
        }
        return new ArrayList<>(keys);
    }

    /** The endpoints of a test: how they are declared and used, and the endpoint types with their Citrus module. */
    private static JsonObject endpoints() {
        JsonObject answer = new JsonObject();
        answer.put("kind", NAME);
        answer.put("page", "endpoints");
        answer.put("description", "The endpoints: list of a test declares named endpoints: each item has one endpoint"
                                  + " type with its keys. An action uses one by its name: endpoint: <name> in send and"
                                  + " receive, client: <name> or server: <name> in http. An action may take an endpoint"
                                  + " URI instead, such as http://localhost:8080 or kafka:<topic>.");
        answer.put("yaml", ENDPOINT_EXAMPLE);
        JsonArray types = new JsonArray();
        for (String type : endpointTypes()) {
            JsonNode node = properties(endpointItem()).get(type);
            JsonObject o = new JsonObject();
            o.put("name", type);
            String d = description(node);
            CitrusCatalogItemModel entry = catalogEntry(type);
            if (d.isEmpty() && entry != null) {
                d = entry.getDescription() != null ? entry.getDescription() : "";
            }
            if (!d.isEmpty()) {
                o.put("description", d);
            }
            if (entry != null && entry.getModule() != null) {
                o.put("module", entry.getModule());
            }
            List<String> variants = variants(node);
            if (!variants.isEmpty()) {
                o.put("variants", new JsonArray(variants));
            }
            types.add(o);
        }
        answer.put("endpoints", types);

        // The test schema lists the endpoint types a YAML test can declare. The Citrus
        // aggregate additionally lists each concrete endpoint definition (client/server,
        // synchronous/asynchronous, and so on). Return both: neither is a substitute for
        // the other, and the aggregate list covers all catalog endpoints rather than only
        // the top-level YAML endpoint groups.
        CitrusCatalogModel catalog = CitrusTestChecks.catalog();
        if (catalog.getVersion() != null) {
            answer.put("catalogVersion", catalog.getVersion());
        }
        JsonArray catalogEndpoints = new JsonArray();
        for (CitrusCatalogItemModel entry : endpointCatalogEntries()) {
            JsonObject endpoint = new JsonObject();
            endpoint.put("name", entry.getName());
            if (entry.getGroup() != null) {
                endpoint.put("group", entry.getGroup());
            }
            if (entry.getTitle() != null) {
                endpoint.put("title", entry.getTitle());
            }
            if (entry.getDescription() != null && !entry.getDescription().isBlank()) {
                endpoint.put("description", entry.getDescription());
            }
            if (entry.getModule() != null) {
                endpoint.put("module", entry.getModule());
            }
            endpoint.put("optionCount", entry.getOptions().size());
            catalogEndpoints.add(endpoint);
        }
        answer.put("catalogEndpoints", catalogEndpoints);
        answer.put("catalogEndpointCount", catalogEndpoints.size());
        answer.put("catalogAvailable", !catalogEndpoints.isEmpty());
        if (catalogEndpoints.isEmpty()) {
            answer.put("catalogNote", "The Citrus endpoint aggregate could not be loaded from citrus-catalog-schema.");
        }
        answer.put("endpointHint", "endpoints lists the endpoint types a test can declare; catalogEndpoints lists"
                                   + " every concrete endpoint definition from citrus-catalog-schema. docPage=endpoints:<type>"
                                   + " gives a YAML endpoint type and its variants, such as endpoints:kafka or"
                                   + " endpoints:http:client.");
        answer.put("moduleNote", "camel test run adds the Citrus module of an endpoint itself; a Maven project needs"
                                 + " org.citrusframework:<module>");
        return answer;
    }

    /**
     * The keys of an endpoint type (endpoints:kafka) or of one of its variants (endpoints:http:client) as the YAML of
     * an item of endpoints:, each key with its type and description. A variant, such as the client and the server of
     * http, is named with {...} and asked for on its own.
     */
    private static JsonObject endpoint(List<String> path, boolean all) {
        List<String> lines = new ArrayList<>();
        List<String> advanced = new ArrayList<>();
        lines.add("endpoints:");
        JsonNode node = endpointItem();
        String indent = "  - ";
        for (String step : path) {
            node = properties(node).get(step);
            lines.add(indent + step + ":" + comment(description(node), null));
            indent = " ".repeat(indent.length() + 2);
        }
        List<String> variants = variants(node);
        Map<String, JsonNode> props = properties(node);
        for (Map.Entry<String, JsonNode> e : props.entrySet()) {
            if (variants.contains(e.getKey())) {
                lines.add(indent + e.getKey() + ": {...}" + comment(description(e.getValue()), null));
            } else if (all || !isAdvanced(e.getValue())) {
                lines.add(indent + e.getKey() + ": <" + type(e.getValue()) + ">"
                          + comment(describe(e.getValue()), null));
            } else {
                advanced.add("endpoints." + String.join(".", path) + "." + e.getKey());
            }
        }
        JsonObject answer = new JsonObject();
        answer.put("kind", NAME);
        answer.put("endpoint", String.join(":", path));
        String d = description(node);
        CitrusCatalogItemModel entry = catalogEntry(path.get(0));
        if (d.isEmpty() && entry != null) {
            d = entry.getDescription() != null ? entry.getDescription() : "";
        }
        if (!d.isEmpty()) {
            answer.put("description", d);
        }
        answer.put("yaml", String.join("\n", lines) + "\n");
        answer.put("note", "An item of endpoints:, a key of the test next to actions:. Each key with its type and"
                           + " description; write the values, not the <type>. An action uses the endpoint by its name"
                           + " (endpoint: <name>, or client: <name> in http).");
        if (entry != null && entry.getModule() != null) {
            answer.put("module", entry.getModule());
        }
        if (endpointKeys(path.get(0)).contains("connectionFactory")) {
            answer.put("connectionFactoryNote", CONNECTION_FACTORY_NOTE);
        }
        if ("kafka".equals(path.get(0))) {
            answer.put("selectNote", KAFKA_SELECT_NOTE);
        }
        if (!advanced.isEmpty()) {
            answer.put("advancedKeys", new JsonArray(advanced));
            answer.put("advancedHint", "includeOptions=all shows the advanced keys too");
        }
        if (!variants.isEmpty()) {
            answer.put("variants", new JsonArray(variants));
            answer.put("variantHint", "docPage=endpoints:" + String.join(":", path) + ":" + variants.get(0)
                                      + " gives the keys of one");
        }
        return answer;
    }

    /**
     * The keys of an endpoint type that are endpoints of their own: client and server, synchronous and asynchronous.
     */
    private static List<String> variants(JsonNode node) {
        List<String> answer = new ArrayList<>();
        for (Map.Entry<String, JsonNode> e : properties(node).entrySet()) {
            if (!properties(e.getValue()).isEmpty()) {
                answer.add(e.getKey());
            }
        }
        return answer;
    }

    /** The endpoint group record for a YAML endpoint type, or a matching child record for older catalogs. */
    private static CitrusCatalogItemModel catalogEntry(String type) {
        Map<String, CitrusCatalogItemModel> endpoints = CitrusTestChecks.catalog().getEndpoints();
        for (CitrusCatalogItemModel entry : endpoints.values()) {
            if (type.equalsIgnoreCase(entry.getName()) && isEndpointGroup(entry)) {
                return entry;
            }
        }
        // Older catalog versions may not have an explicit group record. Keep the
        // previous group-name fallback for those versions.
        for (CitrusCatalogItemModel entry : endpoints.values()) {
            if (type.equalsIgnoreCase(entry.getGroup())) {
                return entry;
            }
        }
        return null;
    }

    private static boolean isEndpointGroup(CitrusCatalogItemModel entry) {
        return entry.getKind() != null && entry.getKind().toLowerCase(Locale.ROOT).contains("group");
    }

    /** Concrete endpoint records from the aggregate, excluding the synthetic group rows. */
    static List<CitrusCatalogItemModel> endpointCatalogEntries() {
        List<CitrusCatalogItemModel> answer = new ArrayList<>();
        for (CitrusCatalogItemModel entry : CitrusTestChecks.catalog().getEndpoints().values()) {
            if (!isEndpointGroup(entry)) {
                answer.add(entry);
            }
        }
        return answer;
    }

    /** The sample test, which the tests check against the test schema. */
    public static String sample() {
        String s = sample;
        if (s == null) {
            try (InputStream is = CitrusTestDocs.class.getResourceAsStream(SAMPLE_RESOURCE)) {
                s = is != null ? new String(is.readAllBytes(), StandardCharsets.UTF_8) : "";
            } catch (IOException e) {
                s = "";
            }
            sample = s;
        }
        return s;
    }

    /** The answer of camel_catalog_sample name=citrus-test. */
    public static JsonObject sampleAnswer(String name) {
        JsonObject answer = new JsonObject();
        answer.put("name", name != null ? name.trim() : NAME);
        answer.put("kind", NAME);
        answer.put("placement", placement());
        JsonObject one = new JsonObject();
        one.put("source", "Camel CLI, checked against the test schema of Citrus " + CitrusTestChecks.version());
        one.put("yaml", sample());
        answer.put("samples", new JsonArray(List.of(one)));
        answer.put("count", 1);
        answer.put("docHint", "camel_catalog_doc name=citrus-test lists the actions; docPage=<action> gives the keys of"
                              + " one");
        return answer;
    }

    private static String placement() {
        return "a file of its own, test/<name>.citrus.it.yaml in the project directory (camel test init <file> makes"
               + " one); run it with camel test run test/<name>.citrus.it.yaml from the project directory. The paths in"
               + " the test are relative to the test file: ../orders.camel.yaml, ../sample.json";
    }

    private static JsonObject overview() {
        JsonNode model = CitrusTestChecks.schema().model();
        JsonObject answer = new JsonObject();
        answer.put("kind", NAME);
        answer.put("name", NAME);
        answer.put("title", "Citrus YAML test DSL (Citrus " + CitrusTestChecks.version() + ")");
        answer.put("description", "A Citrus test is a YAML file with a name and a list of actions that run in order:"
                                  + " start the integration (camel: cli: run), send a request (http: sendRequest),"
                                  + " check the response (http: receiveResponse), check the log (camel: cli: verify).");
        answer.put("placement", placement());
        JsonObject keys = new JsonObject();
        JsonNode props = model.path("properties");
        for (String key : props.propertyNames()) {
            keys.put(key, description(props.get(key)));
        }
        answer.put("testKeys", keys);
        JsonArray actions = new JsonArray();
        JsonNode top = model.at("/definitions/TestActions/properties");
        for (String name : top.propertyNames()) {
            JsonObject o = new JsonObject();
            o.put("name", name);
            String d = description(top.get(name));
            if (!d.isEmpty()) {
                o.put("description", d);
            }
            List<String> subs = subActions(List.of(name));
            if (subs.size() > MAX_SUB_ACTIONS) {
                // playwright, selenium and kubernetes have dozens: docPage=<group> lists them all
                o.put("actions", new JsonArray(subs.subList(0, MAX_SUB_ACTIONS)));
                o.put("moreActions", subs.size() - MAX_SUB_ACTIONS);
            } else if (!subs.isEmpty()) {
                o.put("actions", new JsonArray(subs));
            }
            actions.add(o);
        }
        answer.put("actions", actions);
        answer.put("sample", sample());
        answer.put("actionHint", "camel_catalog_doc name=citrus-test docPage=<action> gives the keys of an action as"
                                 + " YAML: http:sendRequest, http:receiveResponse, camel:cli:run, camel:cli:verify");
        answer.put("endpointsHint", "camel_catalog_doc name=citrus-test docPage=endpoints lists the endpoint types a"
                                    + " test can declare and catalogEndpoints from the full Citrus endpoint catalog;"
                                    + " docPage=endpoints:kafka gives the YAML keys of one");
        answer.put("configurationHint", "camel_catalog_doc name=citrus-test docPage=configuration gives the beans of a"
                                        + " test, such as the connection factory of a jms endpoint");
        answer.put("functionsHint", "camel_catalog_doc name=citrus-test docPage=functions lists the functions of a"
                                    + " value (citrus:randomNumber(5)), docPage=matchers the validation matchers of an"
                                    + " expected value (@greaterThan(3)@); docPage=functions:<name> gives the arguments"
                                    + " of one");
        answer.put("examplesHint", "camel_catalog_examples filter=citrus lists the example projects with a Citrus test"
                                   + " (test/ has it)");
        answer.put("catalogHint", "docPage=actions lists the Citrus test actions; docPage=containers, functions and"
                                  + " validationMatchers list their catalog entries. Each action detail includes"
                                  + " its required/advanced options and a short YAML sample.");
        return answer;
    }

    /** A catalog listing requested through the existing camel_catalog_doc Citrus page. */
    private static JsonObject catalogPage(String page) {
        String category = catalogCategory(page);
        if (category == null) {
            return null;
        }
        CitrusCatalogModel model = CitrusTestChecks.catalog();
        Map<String, CitrusCatalogItemModel> entries = model.getCatalog(category);
        JsonObject answer = new JsonObject();
        answer.put("kind", NAME);
        answer.put("page", category);
        answer.put("catalogVersion", model.getVersion() != null ? model.getVersion() : CitrusTestChecks.version());
        answer.put("count", entries.size());
        answer.put("names", new JsonArray(new ArrayList<>(entries.keySet())));
        answer.put("hint", "Use camel_catalog_doc name=citrus-test docPage=<action> for a test action's keys, "
                           + "required and advanced options, and YAML sample; action names with groups use ':' (for example "
                           + "http:sendRequest or camel:cli:verify).");
        if (model.isEmpty()) {
            answer.put("catalogAvailable", false);
            answer.put("note", "The Citrus catalog aggregate could not be loaded from citrus-catalog-schema.");
        }
        return answer;
    }

    private static String catalogCategory(String page) {
        if (page == null || page.isBlank()) {
            return null;
        }
        String key = page.trim().toLowerCase(Locale.ROOT).replace("-", "").replace("_", "");
        return switch (key) {
            case "action", "actions", "testactions" -> "actions";
            case "container", "containers" -> "containers";
            case "function", "functions" -> "functions";
            case "validationmatcher", "validationmatchers", "matcher", "matchers" -> "validationMatchers";
            case "validator", "validators" -> "validators";
            case "infraservice", "infraservices" -> "infraServices";
            default -> null;
        };
    }

    private static void addCatalogDetails(JsonObject answer, List<String> path) {
        String name = String.join(":", path);
        CitrusCatalogItemModel item = CitrusTestChecks.catalog().getActions().get(name);
        if (item == null) {
            return;
        }
        answer.put("catalogVersion", item.getVersion());
        if (item.getTitle() != null) {
            answer.put("catalogTitle", item.getTitle());
        }
        if (item.getModule() != null) {
            answer.put("module", item.getModule());
        }
        if (item.getDescription() != null && !item.getDescription().isBlank()) {
            answer.put("catalogDescription", item.getDescription());
        }
        answer.put("sampleYaml", answer.get("yaml"));
        answer.put("sampleNote",
                "A schema-derived YAML shape with type placeholders; replace each placeholder with a real value.");
        JsonArray options = new JsonArray();
        for (CitrusCatalogOptionModel option : item.getOptions()) {
            options.add(catalogOption(option));
        }
        answer.put("catalogOptions", options);
    }

    private static JsonObject catalogOption(CitrusCatalogOptionModel option) {
        JsonObject answer = new JsonObject();
        answer.put("name", option.getName());
        answer.put("type", option.getType());
        if (option.getDescription() != null && !option.getDescription().isBlank()) {
            answer.put("description", option.getDescription());
        }
        answer.put("required", option.isRequired());
        answer.put("advanced", option.isAdvanced());
        if (option.getDefaultValue() != null) {
            answer.put("default", option.getDefaultValue());
        }
        if (!option.getEnums().isEmpty()) {
            answer.put("enum", new JsonArray(option.getEnums()));
        }
        if (!option.getOptions().isEmpty()) {
            JsonArray nested = new JsonArray();
            for (CitrusCatalogOptionModel child : option.getOptions()) {
                nested.add(catalogOption(child));
            }
            answer.put("options", nested);
        }
        return answer;
    }

    private static JsonObject action(List<String> path, boolean all) {
        JsonNode top = CitrusTestChecks.schema().model().at("/definitions/TestActions/properties");
        // the keys of each group on the way (http: client, server), then the action with its keys
        List<String> lines = new ArrayList<>();
        List<String> advanced = new ArrayList<>();
        JsonNode node = top.get(path.get(0));
        String indent = "  ";
        lines.add("- " + path.get(0) + ":" + comment(description(node), null));
        for (int i = 1; i < path.size(); i++) {
            Map<String, JsonNode> props = properties(node);
            List<String> siblings = subActions(path.subList(0, i));
            for (Map.Entry<String, JsonNode> e : props.entrySet()) {
                if (!e.getKey().equals(path.get(i)) && !siblings.contains(e.getKey()) && !isAdvanced(e.getValue())
                        && properties(e.getValue()).isEmpty()) {
                    lines.add(indent + e.getKey() + ": <" + type(e.getValue()) + ">"
                              + comment(description(e.getValue()), null));
                }
            }
            node = props.get(path.get(i));
            lines.add(indent + path.get(i) + ":" + comment(description(node), null));
            indent += "  ";
        }
        List<String> subs = subActions(path);
        if (subs.isEmpty()) {
            shape(node, indent, MAX_DEPTH, lines, advanced, String.join(".", path), all);
        } else {
            // a group: its own keys, and its actions by name, each asked for on its own
            Map<String, JsonNode> props = properties(node);
            for (Map.Entry<String, JsonNode> e : props.entrySet()) {
                if (!subs.contains(e.getKey()) && (all || !isAdvanced(e.getValue()))) {
                    lines.add(indent + e.getKey() + ": <" + type(e.getValue()) + ">"
                              + comment(describe(e.getValue()), null));
                } else if (!subs.contains(e.getKey())) {
                    advanced.add(String.join(".", path) + "." + e.getKey());
                }
            }
            for (String sub : subs) {
                lines.add(indent + sub + ": {...}" + comment(description(props.get(sub)), null));
            }
        }
        JsonObject answer = new JsonObject();
        answer.put("kind", NAME);
        answer.put("action", String.join(":", path));
        String d = description(node);
        if (!d.isEmpty()) {
            answer.put("description", d);
        }
        boolean cut = lines.size() > MAX_LINES;
        StringBuilder yaml = new StringBuilder();
        for (String line : cut ? lines.subList(0, MAX_LINES) : lines) {
            yaml.append(line).append('\n');
        }
        answer.put("yaml", yaml.toString());
        answer.put("note", "An item of actions: (or of finally:). Each key with its type and description; write the"
                           + " values, not the <type>. Text values in quotes.");
        if ("openapi".equals(path.get(0))) {
            answer.put("openapiNote", OPENAPI_NOTE);
        } else if ("receive".equals(path.get(0))) {
            answer.put("selectNote", KAFKA_SELECT_NOTE);
        } else if (path.size() >= 3 && path.subList(0, 3).equals(List.of("camel", "cli", "run"))) {
            answer.put("resourcesNote", RESOURCES_NOTE);
        } else if (path.size() >= 3 && path.subList(0, 3).equals(List.of("camel", "cli", "verify"))) {
            answer.put("verifyNote", VERIFY_NOTE);
        }
        if (cut) {
            answer.put("cut", "the YAML is cut at " + MAX_LINES + " lines");
        }
        if (!advanced.isEmpty()) {
            answer.put("advancedKeys", new JsonArray(advanced));
            answer.put("advancedHint", "includeOptions=all shows the advanced keys too");
        }
        if (!subs.isEmpty()) {
            answer.put("actions", new JsonArray(subs));
            answer.put("actionHint", "docPage=" + String.join(":", path) + ":" + subs.get(0) + " gives the keys of one");
        }
        addCatalogDetails(answer, path);
        return answer;
    }

    /** The YAML of the keys of a node, each with its type and description, the advanced ones left out unless all. */
    private static void shape(
            JsonNode node, String indent, int depth, List<String> lines, List<String> advanced, String path,
            boolean all) {
        Map<String, JsonNode> props = properties(node);
        // the keys with the same schema, such as the methods of an HTTP request, are shown once
        Map<String, List<String>> same = new LinkedHashMap<>();
        for (Map.Entry<String, JsonNode> e : props.entrySet()) {
            String ref = refOf(e.getValue());
            String key = ref != null && !isActionRef(ref) ? ref : "key:" + e.getKey();
            same.computeIfAbsent(key, k -> new ArrayList<>()).add(e.getKey());
        }
        for (List<String> keys : same.values()) {
            String key = keys.get(0);
            for (String p : PREFERRED) {
                if (keys.contains(p)) {
                    key = p;
                    break;
                }
            }
            JsonNode value = props.get(key);
            if (!all && isAdvanced(value)) {
                advanced.add(path + "." + key);
                continue;
            }
            String others = null;
            if (keys.size() > 1) {
                List<String> rest = new ArrayList<>(keys);
                rest.remove(key);
                others = "or " + String.join(", ", rest);
            }
            String comment = comment(describe(value), others);
            if (isActions(value)) {
                lines.add(indent + key + ": [<test actions, as under actions:>]" + comment);
                continue;
            }
            JsonNode items = items(value);
            if (items != null) {
                Map<String, JsonNode> itemProps = properties(items);
                if (!itemProps.isEmpty() && depth > 0) {
                    lines.add(indent + key + ":" + comment);
                    int first = lines.size();
                    shape(items, indent + "    ", depth - 1, lines, advanced, path + "." + key + "[]", all);
                    if (lines.size() > first) {
                        String line = lines.get(first);
                        lines.set(first, indent + "  - " + line.substring(indent.length() + 4));
                    }
                } else {
                    lines.add(indent + key + ": [<" + type(items) + ">]" + comment);
                }
                continue;
            }
            if (!properties(value).isEmpty() && depth > 0) {
                lines.add(indent + key + ":" + comment);
                shape(value, indent + "  ", depth - 1, lines, advanced, path + "." + key, all);
            } else {
                lines.add(indent + key + ": <" + type(value) + ">" + comment);
            }
        }
    }

    /**
     * The path of an action in the schema, from its name as a model writes it (http:sendRequest, http sendRequest,
     * http.sendRequest, camel: cli: run, "camel cli verify"), any case; null when there is no such action.
     */
    static List<String> actionPath(String action) {
        String[] words = action.trim().split("[\\s:./]+");
        JsonNode node = CitrusTestChecks.schema().model().at("/definitions/TestActions");
        List<String> path = new ArrayList<>();
        for (String w : words) {
            if (w.isEmpty() || w.equals("-")) {
                continue;
            }
            String found = null;
            for (String key : properties(node).keySet()) {
                if (key.equalsIgnoreCase(w)) {
                    found = key;
                    break;
                }
            }
            if (found == null) {
                return null;
            }
            path.add(found);
            node = properties(node).get(found);
        }
        return path.isEmpty() ? null : path;
    }

    private static JsonArray actionNames() {
        JsonArray names = new JsonArray();
        CitrusTestChecks.schema().model().at("/definitions/TestActions/properties").propertyNames().forEach(names::add);
        return names;
    }

    /** The sub-actions of an action group (http: sendRequest, receiveResponse...; camel: cli...), from the catalog. */
    private static List<String> subActions(List<String> path) {
        String prefix = String.join(":", path) + ":";
        List<String> answer = new ArrayList<>();
        for (String name : actionCatalog()) {
            if (name.startsWith(prefix) && name.indexOf(':', prefix.length()) < 0) {
                answer.add(name.substring(prefix.length()));
            }
        }
        return answer;
    }

    /**
     * The names of the test actions in the action catalog of Citrus (http, http:sendRequest, camel:cli:run), which says
     * which keys of an action are actions of their own; the schema does not. Empty when it cannot be read.
     */
    static Set<String> actionCatalog() {
        Set<String> names = actionNames;
        if (names == null) {
            names = new LinkedHashSet<>(CitrusTestChecks.catalog().getActions().keySet());
            actionNames = names;
        }
        return names;
    }

    /**
     * The test variables a testcontainers start action sets, as the action catalog of Citrus lists them
     * (CITRUS_TESTCONTAINERS_KAFKA_BOOTSTRAP_SERVERS for kafka; CITRUS_TESTCONTAINERS_{containerType}_HOST for
     * container, whose name gives the type); null when the catalog does not have the action or cannot be read.
     */
    static List<String> containerVariables(String type) {
        CitrusCatalogItemModel action = CitrusTestChecks.catalog().getActions().get("testcontainers:start:" + type);
        if (action == null || !action.isTestVariablesDefined()) {
            return null;
        }
        return action.getTestVariables().stream()
                .map(variable -> variable.getName())
                .filter(name -> name != null && !name.isBlank())
                .toList();
    }

    /** The properties of a node, through its references and branches (the methods of sendRequest are in a branch). */
    private static Map<String, JsonNode> properties(JsonNode node) {
        Map<String, JsonNode> answer = new LinkedHashMap<>();
        collect(node, answer, 0);
        return answer;
    }

    private static void collect(JsonNode node, Map<String, JsonNode> answer, int depth) {
        node = deref(node);
        if (node == null || !node.isObject() || depth > 8) {
            return;
        }
        JsonNode props = node.path("properties");
        for (String key : props.propertyNames()) {
            JsonNode v = props.get(key);
            JsonNode had = answer.get(key);
            if (had == null || !substantive(had) && substantive(v)) {
                answer.put(key, v);
            }
        }
        for (String composition : new String[] { "allOf", "anyOf", "oneOf" }) {
            for (JsonNode branch : node.path(composition)) {
                collect(branch, answer, depth + 1);
            }
        }
    }

    private static boolean substantive(JsonNode node) {
        return node != null && node.isObject() && !node.isEmpty();
    }

    /** The node a reference leads to; a reference to the test actions is kept, as they are not shown. */
    private static JsonNode deref(JsonNode node) {
        for (int i = 0; i < 20 && node != null && node.has("$ref"); i++) {
            String ref = node.get("$ref").asString("");
            if (isActionRef(ref) || !ref.startsWith("#")) {
                return node;
            }
            node = CitrusTestChecks.schema().model().at(ref.substring(1));
        }
        return node;
    }

    /** The reference of a node, directly or as the first part of an allOf. */
    private static String refOf(JsonNode node) {
        if (node == null) {
            return null;
        }
        if (node.has("$ref")) {
            return node.get("$ref").asString("");
        }
        for (JsonNode part : node.path("allOf")) {
            if (part.has("$ref")) {
                return part.get("$ref").asString("");
            }
        }
        return null;
    }

    private static boolean isActions(JsonNode node) {
        if (isActionRef(refOf(node))) {
            return true;
        }
        JsonNode items = node != null ? deref(node).path("items") : null;
        return items != null && !items.isMissingNode() && isActionRef(refOf(items));
    }

    /** Whether a reference is to the test actions (Set.of does not take null). */
    private static boolean isActionRef(String ref) {
        return ref != null && ACTION_REFS.contains(ref);
    }

    /** The items of a list, or null when the node is not a list. */
    private static JsonNode items(JsonNode node) {
        if (node == null) {
            return null;
        }
        for (JsonNode n : List.of(node, deref(node))) {
            if (n.has("items")) {
                return n.get("items");
            }
            for (JsonNode part : n.path("allOf")) {
                JsonNode d = deref(part);
                if (d.has("items")) {
                    return d.get("items");
                }
            }
        }
        return null;
    }

    /** A value of a node of the schema, from the node, its reference or the parts of an allOf. */
    private static JsonNode value(JsonNode node, String key) {
        if (node == null) {
            return null;
        }
        for (JsonNode n : List.of(node, deref(node))) {
            if (n.has(key)) {
                return n.get(key);
            }
            for (JsonNode part : n.path("allOf")) {
                JsonNode v = part.has(key) ? part.get(key) : deref(part).get(key);
                if (v != null) {
                    return v;
                }
            }
        }
        return null;
    }

    private static String description(JsonNode node) {
        JsonNode d = value(node, "description");
        return d != null ? d.asString("").strip() : "";
    }

    /** The description with the values it takes and its default. */
    private static String describe(JsonNode node) {
        StringBuilder sb = new StringBuilder(description(node));
        JsonNode e = value(node, "enum");
        if (e != null && e.isArray()) {
            List<String> values = new ArrayList<>();
            e.forEach(v -> values.add(v.asString("")));
            sb.append(sb.isEmpty() ? "" : " ").append("One of ").append(String.join(", ", values)).append('.');
        }
        JsonNode def = value(node, "default");
        if (def != null && !def.isNull()) {
            sb.append(sb.isEmpty() ? "" : " ").append("Default ").append(def.asString("")).append('.');
        }
        return sb.toString();
    }

    private static String type(JsonNode node) {
        JsonNode t = value(node, "type");
        return t != null && t.isString() ? t.asString("") : "value";
    }

    private static boolean isAdvanced(JsonNode node) {
        JsonNode c = value(node, "$comment");
        return c != null && c.asString("").contains("group:advanced");
    }

    private static String comment(String description, String more) {
        String text = description == null ? "" : description;
        if (more != null) {
            text = text.isEmpty() ? more : text + " (" + more + ")";
        }
        return text.isEmpty() ? "" : " # " + text.replace('\n', ' ');
    }
}
