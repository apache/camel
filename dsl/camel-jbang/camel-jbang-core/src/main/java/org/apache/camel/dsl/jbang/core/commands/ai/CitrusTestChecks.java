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
import java.io.Reader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.InvalidPathException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Properties;
import java.util.Set;
import java.util.StringJoiner;
import java.util.TreeSet;
import java.util.function.BiConsumer;
import java.util.function.Predicate;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Stream;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;

import com.networknt.schema.Error;
import com.networknt.schema.Schema;
import com.networknt.schema.SchemaLocation;
import com.networknt.schema.SchemaRegistry;
import com.networknt.schema.SchemaRegistryConfig;
import com.networknt.schema.SpecificationVersion;
import org.apache.camel.dsl.jbang.core.commands.infra.InfraBaseCommand;
import org.apache.camel.dsl.jbang.core.common.CitrusCatalogVersion;
import org.apache.camel.dsl.yaml.validator.YamlPointerLines;
import org.apache.camel.dsl.yaml.validator.YamlTrees;
import org.apache.camel.dsl.yaml.validator.YamlValidator;
import org.apache.camel.main.download.MavenDependencyDownloader;
import org.apache.camel.tooling.maven.MavenArtifact;
import org.apache.camel.tooling.model.CitrusCatalogMapper;
import org.apache.camel.tooling.model.CitrusCatalogModel;
import org.snakeyaml.engine.v2.nodes.MappingNode;
import org.snakeyaml.engine.v2.nodes.Node;
import org.snakeyaml.engine.v2.nodes.NodeTuple;
import org.snakeyaml.engine.v2.nodes.ScalarNode;
import org.snakeyaml.engine.v2.nodes.SequenceNode;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.node.MissingNode;
import tools.jackson.databind.node.ObjectNode;
import tools.jackson.databind.node.StringNode;

/**
 * Checks a Citrus test, such as test/orders.citrus.it.yaml, against the JSON schema of a test from the Citrus catalog
 * ({@code org.citrusframework:citrus-catalog-schema}) of the Citrus version camel test run uses. A local model wrote
 * Citrus YAML of its own (an http: action with uri:, method: and expectStatus:, log: and assert-log: actions), the YAML
 * check let it through, and camel test run then failed with "Unable to find property 'http' on class:
 * org.citrusframework.yaml.TestActions" (test-citrus-orders of the local-model benchmark).
 * <p/>
 * The schema is read from the classpath, where the test plugin brings the catalog, or else from the catalog jar, which
 * is downloaded once. Without the schema, offline say, a test is checked for its YAML syntax only.
 */
public final class CitrusTestChecks {

    private static final String SCHEMA_GROUP = "org.citrusframework";
    private static final String SCHEMA_ARTIFACT = "citrus-catalog-schema";
    private static final String SCHEMA_DIR = "org/citrusframework/schema/citrus/";
    private static final String SCHEMA_FILE = "citrus-testcase.json";
    private static final String TEST_ACTIONS = "#/definitions/TestActions";
    /** The items of the action lists of a container (sequential, parallel...), which the schema takes as any object. */
    private static final String NESTED_ACTION = "#/definitions/TestActionBuilder";

    private static final ObjectMapper YAML = YamlTrees.newMapper();
    private static final ObjectMapper JSON = JsonMapper.builderWithJackson2Defaults().build();
    /** The YAML 1.1 integers of SnakeYAML, which Citrus reads a test with: 1_000, 0x1F, 0b101, 0123. */
    private static final Pattern INTEGER = Pattern.compile("[-+]?(?:0b[01_]+|0x[0-9a-fA-F_]+|[0-9][0-9_]*)");
    /** The words SnakeYAML, which Citrus reads a test with, takes as a boolean. */
    private static final Set<String> BOOLEAN_WORDS = Set.of("true", "false", "yes", "no", "on", "off");

    // the keys local models wrote under http: for the parts of a request and its response, which an http action does
    // not take (every write of test-citrus-orders step 1 in r26 and r28 of the local-model benchmark)
    private static final Set<String> URL_KEYS = Set.of("uri", "url", "endpoint", "endpointUri", "address");
    private static final Set<String> METHOD_KEYS = Set.of("method", "httpMethod", "verb", "requestMethod");
    private static final Set<String> FILE_KEYS = Set.of("requestFile", "file", "bodyFile", "payloadFile",
            "requestBodyFile", "resource");
    private static final Set<String> BODY_KEYS = Set.of("body", "payload", "requestBody", "data", "content");
    private static final Set<String> STATUS_KEYS = Set.of("status", "statusCode", "expectStatus", "expectedStatus",
            "expectedStatusCode", "expectStatusCode", "responseCode", "responseStatus", "code");
    private static final Set<String> RESPONSE_BODY_KEYS = Set.of("expectedBody", "expectBody", "responseBody",
            "expectedResponse", "expectResponse", "expectedResponseBody");
    /** The keys a model wrote under a body for a part of the text it expects (test-citrus-orders step 2). */
    private static final Set<String> CONTAINS_KEYS = Set.of("contains", "containsString", "includes", "include",
            "matches", "match", "regex", "pattern", "like", "startsWith", "endsWith");
    /** A URL: the client part (scheme, host and port), and the path. */
    private static final Pattern URL = Pattern.compile("^([A-Za-z][\\w+.-]*://[^/?#]+)(.*)$");
    /**
     * A backslash before a character of a regular expression, such as \( in line\(s\), or before a second backslash:
     * the two backslashes are taken as a pair, so the character after them is not escaped.
     */
    private static final Pattern REGEX_ESCAPE = Pattern.compile("\\\\([\\\\()\\[\\]{}.*+?^$|])");
    /** A line of a test that names Maven artifacts for camel test run, as Citrus reads it: # deps: g:a:v,g:a:v. */
    /** A variable that Citrus sets when it starts a container, by Testcontainers or as a Camel infra service. */
    private static final Pattern CONTAINER_VARIABLE
            = Pattern.compile("\\$\\{(CITRUS_(TESTCONTAINERS|CAMEL_INFRA)_[A-Za-z0-9_]+)}");
    private static final Pattern TESTCONTAINERS_START = Pattern.compile("\\btestcontainers:\\s*\\n\\s*start:");
    private static final Pattern INFRA_RUN = Pattern.compile("\\binfra:\\s*\\n\\s*run:");
    private static final Pattern DEPS_LINE = Pattern.compile("^#\\s*deps:\\s*(.+?)\\s*$");
    /** The key of the condition of each container that has one, as Citrus evaluates it (BooleanExpressionParser). */
    private static final Map<String, String> CONDITION_KEYS
            = Map.of("repeat", "until", "repeatOnError", "until", "iterate", "condition", "conditional", "when");
    /** The operators of other languages, which a Citrus condition does not have ("Unknown operator '=='"). */
    private static final Pattern FOREIGN_OPERATOR = Pattern.compile("===?|!==?|&&|\\|\\|");
    /**
     * The schemes of the endpoint URIs of Citrus, the components of its endpoint modules
     * (META-INF/citrus/endpoint/component), for those that are not an endpoint type of the test schema (https, ws...).
     */
    private static final Set<String> ENDPOINT_SCHEMES = Set.of(
            "camel", "channel", "direct", "eventbus", "ftp", "graphql", "graphqls", "grpc", "http", "https", "jms", "jmx",
            "k8s", "kafka", "mail", "message-store", "playwright", "rmi", "selenium", "sftp", "smtp", "soap", "ssh",
            "vertx", "websocket", "ws");

    /** The headers that look like the key of a Kafka record in a test, and are not: Camel's, and a short form of it. */
    private static final Set<String> KAFKA_KEY_HEADERS = Set.of("CamelKafkaKey", "KafkaKey");

    /**
     * The containers that also set a variable per service they run (CITRUS_TESTCONTAINERS_LOCALSTACK_S3_URL), which the
     * catalog does not list: of their variables only the container is checked.
     */
    private static final Set<String> SERVICE_CONTAINERS = Set.of("localstack", "floci");
    /** A variable of the test in a value: ${name}, or ${a.b}, which Citrus reads as the key b of the variable a. */
    private static final Pattern TEST_VARIABLE = Pattern.compile("\\$\\{([A-Za-z_][\\w-]*(?:\\.[\\w-]+)*)}");

    private static volatile TestSchema schema;
    private static volatile CitrusCatalogModel citrusCatalog;

    private CitrusTestChecks() {
    }

    /**
     * The test schema of a Citrus version, or why there is none.
     *
     * @param version the Citrus version
     * @param model   the schema document; null when there is no schema
     * @param test    the schema of a test
     * @param action  the schema of one action, for the actions of a container
     * @param actions the names of the actions (echo, http, camel, sequential...)
     * @param lists   the paths to the actions of a test (actions/[], finally/[]), "[]" for the items of a list
     * @param nested  the paths to the actions of each container (sequential: actions/[]; waitFor: action)
     * @param problem why there is no schema, or null
     */
    record TestSchema(String version, JsonNode model, Schema test, Schema action, Set<String> actions,
            List<List<String>> lists, Map<String, List<List<String>>> nested, String problem) {
    }

    /**
     * The problems of a Citrus test, each starting with "Line N: ": what the test schema says, and the actions that are
     * not Citrus test actions, which the schema lets through. Empty when the test is valid, when its YAML does not
     * parse (the YAML check says where), and when there is no schema.
     */
    public static List<String> validate(String content) {
        return validate(content, null, null);
    }

    /**
     * As {@link #validate(String)}, with where the test is: a file the lines to write name is given relative to the
     * test, as Citrus reads it.
     *
     * @param dir  the project directory, or null
     * @param file the test file, relative to the directory
     */
    public static List<String> validate(String content, Path dir, String file) {
        if (content == null || content.isBlank()) {
            return List.of();
        }
        TestSchema s = schema();
        if (s.model() == null) {
            return List.of();
        }
        JsonNode tree;
        try {
            tree = YAML.readTree(content);
        } catch (JacksonException e) {
            return List.of();
        }
        if (tree == null || tree.isMissingNode()) {
            return List.of();
        }
        Path project = dir != null ? dir.toAbsolutePath().normalize() : null;
        Path testDir = project != null && file != null ? project.resolve(file).normalize().getParent() : null;
        return new Check(s, content, tree, project, testDir).problems();
    }

    /** Whether a test is checked against the test schema; false when it is checked for its YAML syntax only. */
    public static boolean hasSchema() {
        return schema().model() != null;
    }

    /** The Citrus version whose test schema checks the tests. */
    public static String version() {
        return schema().version();
    }

    /** Why there is no test schema, such as a catalog that cannot be downloaded; null when there is one. */
    public static String schemaProblem() {
        return schema().problem();
    }

    /** The test schema of the Citrus version of the CLI, read once. */
    static TestSchema schema() {
        TestSchema s = schema;
        if (s == null) {
            synchronized (CitrusTestChecks.class) {
                s = schema;
                if (s == null) {
                    s = load(CitrusCatalogVersion.CITRUS_VERSION);
                    schema = s;
                }
            }
        }
        return s;
    }

    /** Uses the given schema document, or none for null, instead of the one of the catalog; for tests. */
    static void setTestSchema(String json) {
        citrusCatalog = null;
        try {
            schema = json != null
                    ? of(CitrusCatalogVersion.CITRUS_VERSION, json)
                    : new TestSchema(
                            CitrusCatalogVersion.CITRUS_VERSION, null, null, null, Set.of(), List.of(), Map.of(),
                            "no schema (test)");
        } catch (Exception e) {
            throw new IllegalArgumentException(e);
        }
    }

    /** Reads the schema of the catalog again when it is next needed; for tests. */
    static void reset() {
        schema = null;
        citrusCatalog = null;
    }

    /** The Citrus catalog aggregates for the same version as the test schema, read once. */
    static CitrusCatalogModel catalog() {
        CitrusCatalogModel model = citrusCatalog;
        if (model == null) {
            synchronized (CitrusTestChecks.class) {
                model = citrusCatalog;
                if (model == null) {
                    String version = version();
                    try {
                        String index = read(version, "index.json");
                        model = CitrusCatalogMapper.generateCitrusCatalogModel(version, index, file -> {
                            try {
                                return read(version, file);
                            } catch (Exception e) {
                                throw new IllegalStateException("Failed to read Citrus catalog file " + file, e);
                            }
                        });
                    } catch (Exception e) {
                        // Catalog documentation is optional: the test-schema documentation remains available.
                        model = new CitrusCatalogModel();
                        model.setVersion(version);
                    }
                    citrusCatalog = model;
                }
            }
        }
        return model;
    }

    /**
     * The schema of the version, or one with the problem: a test is never refused because the schema cannot be had, and
     * a download that failed is not tried again for each test.
     */
    private static TestSchema load(String version) {
        try {
            return of(version, read(version, SCHEMA_FILE));
        } catch (Exception e) {
            String msg = e.getMessage() != null ? e.getMessage().lines().findFirst().orElse("") : "";
            return new TestSchema(
                    version, null, null, null, Set.of(), List.of(), Map.of(),
                    msg.isBlank() ? e.getClass().getSimpleName() : msg);
        }
    }

    /**
     * A file of the Citrus catalog, such as the test schema, from the classpath (camel-launcher has the test plugin),
     * else from the catalog jar of the version in the local Maven repository (where the test plugin put it when it was
     * downloaded), or downloaded.
     */
    static String read(String version, String file) throws Exception {
        String entry = SCHEMA_DIR + version + "/" + file;
        try (InputStream is = CitrusTestChecks.class.getClassLoader().getResourceAsStream(entry)) {
            if (is != null) {
                return new String(is.readAllBytes(), StandardCharsets.UTF_8);
            }
        }
        String gav = SCHEMA_GROUP + ":" + SCHEMA_ARTIFACT + ":" + version;
        MavenDependencyDownloader downloader = new MavenDependencyDownloader();
        downloader.setDownload(true);
        try {
            downloader.start();
            MavenArtifact ma = downloader.downloadArtifact(SCHEMA_GROUP, SCHEMA_ARTIFACT, version);
            if (ma == null || ma.getFile() == null) {
                throw new IOException("cannot download " + gav);
            }
            try (ZipFile jar = new ZipFile(ma.getFile())) {
                ZipEntry ze = jar.getEntry(entry);
                if (ze == null) {
                    throw new IOException(gav + " has no " + entry);
                }
                try (InputStream is = jar.getInputStream(ze)) {
                    return new String(is.readAllBytes(), StandardCharsets.UTF_8);
                }
            }
        } finally {
            downloader.stop();
            downloader.close();
        }
    }

    /** The schemas of a test and of one action, and what the checks of the actions need, from the schema document. */
    static TestSchema of(String version, String json) throws IOException {
        JsonNode model = JSON.readTree(json);
        Set<String> actions = new LinkedHashSet<>();
        model.at("/definitions/TestActions/properties").propertyNames().forEach(actions::add);
        if (actions.isEmpty()) {
            throw new IOException("the schema has no test actions");
        }
        var config = SchemaRegistryConfig.builder().locale(Locale.ENGLISH).build();
        var registry = SchemaRegistry.withDefaultDialect(SpecificationVersion.DRAFT_7,
                builder -> builder.schemaRegistryConfig(config));
        Schema test = registry.getSchema(SchemaLocation.of(SCHEMA_FILE), model);
        // one action: the definitions of the test schema, with an action as the root
        ObjectNode one = JSON.createObjectNode();
        one.set("$schema", model.get("$schema"));
        one.set("definitions", model.get("definitions"));
        one.putArray("allOf").addObject().put("$ref", TEST_ACTIONS);
        Schema action = registry.getSchema(SchemaLocation.of("citrus-testaction.json"), one);
        List<List<String>> lists = new ArrayList<>();
        refPaths(model, new ArrayList<>(), TEST_ACTIONS::equals, lists, 0);
        Map<String, List<List<String>>> nested = new LinkedHashMap<>();
        for (String name : actions) {
            List<List<String>> paths = new ArrayList<>();
            refPaths(model.at("/definitions/TestActions/properties/" + name), new ArrayList<>(),
                    ref -> ref.startsWith(NESTED_ACTION) || TEST_ACTIONS.equals(ref), paths, 0);
            if (!paths.isEmpty()) {
                nested.put(name, paths);
            }
        }
        return new TestSchema(version, model, test, action, actions, lists, nested, null);
    }

    /**
     * The paths of keys from a node of the schema to each reference the predicate accepts, "[]" for the items of a
     * list: actions/[] for the actions of sequential, assertFault/when for the action of the assertFault of soap.
     */
    private static void refPaths(
            JsonNode node, List<String> path, Predicate<String> ref, List<List<String>> answer, int depth) {
        if (node == null || !node.isObject() || depth > 10) {
            return;
        }
        JsonNode r = node.get("$ref");
        if (r != null && r.isString() && ref.test(r.asString())) {
            if (!answer.contains(path)) {
                answer.add(List.copyOf(path));
            }
            return;
        }
        node.path("properties").properties().forEach(e -> {
            path.add(e.getKey());
            refPaths(e.getValue(), path, ref, answer, depth + 1);
            path.remove(path.size() - 1);
        });
        if (node.has("items")) {
            path.add("[]");
            refPaths(node.get("items"), path, ref, answer, depth + 1);
            path.remove(path.size() - 1);
        }
        for (String composition : new String[] { "allOf", "anyOf", "oneOf" }) {
            for (JsonNode entry : node.path(composition)) {
                refPaths(entry, path, ref, answer, depth + 1);
            }
        }
    }

    /**
     * A scalar of another type than the schema says, which Citrus converts as it reads the test: SnakeYAML sets a
     * number or a boolean as text where the property is a string (status: 201), and parses a quoted number or boolean.
     */
    static boolean convertedScalar(Error error) {
        JsonNode value = error.getInstanceNode();
        if (!"type".equals(error.getKeyword()) || value == null) {
            return false;
        }
        if (value.isNumber() || value.isBoolean()) {
            return expects(error, "string");
        }
        if (value.isString()) {
            String text = value.asString("").trim();
            if (expects(error, "integer")) {
                return INTEGER.matcher(text).matches();
            }
            if (expects(error, "number")) {
                try {
                    Double.parseDouble(text.replace("_", ""));
                    return true;
                } catch (NumberFormatException e) {
                    return false;
                }
            }
            return expects(error, "boolean") && BOOLEAN_WORDS.contains(text.toLowerCase(Locale.ROOT));
        }
        return false;
    }

    /** Whether the type error is about a value of the type: "type" may be one type or a list of them. */
    private static boolean expects(Error error, String type) {
        JsonNode node = error.getSchemaNode();
        if (node != null && node.isArray()) {
            for (JsonNode t : node) {
                if (type.equals(t.asString(""))) {
                    return true;
                }
            }
            return false;
        }
        return node != null && type.equals(node.asString(""));
    }

    /** The checks of one test: its tree for the schema, its YAML nodes for the lines and the keys of the actions. */
    private static final class Check {

        private final TestSchema schema;
        private final JsonNode tree;
        private final Node root;
        private final String[] lines;
        /** The project directory and the directory of the test, or null when they are not known. */
        private final Path project;
        private final Path testDir;
        /** The action of each action item, by its pointer (/actions/0: http), for the path a message names. */
        private final Map<String, String> items = new LinkedHashMap<>();
        /** The YAML node of each action item, by its pointer, for the lines of the item. */
        private final Map<String, Node> itemNodes = new HashMap<>();
        /** The pointers where an action is expected: the items of the action lists. */
        private final Set<String> slots = new HashSet<>();
        private final List<Problem> problems = new ArrayList<>();

        private record Problem(int line, String text) {
        }

        Check(TestSchema schema, String content, JsonNode tree, Path project, Path testDir) {
            this.schema = schema;
            this.tree = tree;
            this.root = YamlPointerLines.root(content);
            this.lines = content.split("\n", -1);
            this.project = project;
            this.testDir = testDir;
        }

        /**
         * A file as Citrus reads it, relative to the test: a file of the project named as the tools name it
         * (sample-order.json for the file beside the test directory) is ../sample-order.json from test/.
         */
        private String fromTest(String file) {
            if (testDir == null || file.isBlank() || Files.exists(testDir.resolve(file))) {
                return file;
            }
            Path inProject = project.resolve(file).normalize();
            return Files.exists(inProject) ? testDir.relativize(inProject).toString().replace('\\', '/') : file;
        }

        /**
         * The file a body written as text names, as Citrus loads it: a classpath: or file: resource as written, or a
         * file of the project, from the test; null for text, which is the body itself. Written under data:, the name of
         * the file was sent as the body (r29n-4 test-citrus-orders step 1 copied body: {data:
         * "classpath:test/sample-order.json"} from the lines of a refused write, and the service answered 500).
         */
        private String bodyFile(String text) {
            String name = text.strip();
            if (name.isEmpty() || name.chars().anyMatch(Character::isWhitespace)) {
                return null;
            }
            if (name.matches("(classpath|file):.+")) {
                return name;
            }
            try {
                return testDir != null
                        && (Files.isRegularFile(testDir.resolve(name)) || Files.isRegularFile(project.resolve(name)))
                                ? fromTest(name) : null;
            } catch (InvalidPathException e) {
                return null;
            }
        }

        /** The body loaded from a file: {resource: {file: ...}}. */
        private static ObjectNode resource(String file) {
            ObjectNode body = JSON.createObjectNode();
            body.set("resource", JSON.createObjectNode().put("file", file));
            return body;
        }

        List<String> problems() {
            // the actions first, also those of a container (sequential, parallel...), which the schema takes as any
            // object: that each item is one Citrus test action, and what the actions of a container have
            for (List<String> path : schema.lists()) {
                forEachAction(root, path, 0, "", (item, at) -> checkAction(item, at, false));
            }
            describe(schema.test().validate(tree), "");
            checkBeans();
            checkContainerVariables();
            checkTestVariables();
            checkIntegrationNames();
            List<String> answer = new ArrayList<>();
            problems.stream()
                    .sorted(Comparator.comparingInt(Problem::line))
                    .map(p -> p.line() > 0 ? "Line " + p.line() + ": " + p.text() : p.text())
                    .distinct()
                    .forEach(answer::add);
            return answer;
        }

        /** Calls the visitor for each node the path of keys leads to from the node ("[]" for each item of a list). */
        private void forEachAction(Node node, List<String> path, int index, String pointer, BiConsumer<Node, String> visitor) {
            if (index == path.size()) {
                slots.add(pointer);
                visitor.accept(node, pointer);
                return;
            }
            String key = path.get(index);
            if ("[]".equals(key)) {
                if (node instanceof SequenceNode seq) {
                    for (int i = 0; i < seq.getValue().size(); i++) {
                        forEachAction(seq.getValue().get(i), path, index + 1, pointer + "/" + i, visitor);
                    }
                }
            } else if (node instanceof MappingNode map) {
                // the last of a key given twice, as the YAML is read
                Node value = null;
                for (NodeTuple t : map.getValue()) {
                    if (key.equals(scalar(t.getKeyNode()))) {
                        value = t.getValueNode();
                    }
                }
                if (value != null) {
                    forEachAction(value, path, index + 1, pointer + "/" + escape(key), visitor);
                }
            }
        }

        /**
         * An item of an action list names one Citrus test action, as - echo: {message: "..."}. The schema lets any
         * other key through, and two actions in one item (a - left out) are one action to Citrus, which runs the last.
         */
        private void checkAction(Node item, String at, boolean nested) {
            if (!(item instanceof MappingNode map)) {
                // the schema says what it is instead of a map
                return;
            }
            List<NodeTuple> keys = map.getValue();
            if (keys.isEmpty()) {
                add(line(item), "the list item has no action: write the action as its key, such as - echo: {message:"
                                + " \"...\"}");
                return;
            }
            boolean known = true;
            for (NodeTuple t : keys) {
                String name = scalar(t.getKeyNode());
                if (name == null || !schema.actions().contains(name)) {
                    known = false;
                    add(line(t.getKeyNode()), notAnAction(String.valueOf(name)));
                }
            }
            if (!known) {
                return;
            }
            if (keys.size() > 1) {
                List<String> names = keys.stream().map(t -> scalar(t.getKeyNode())).toList();
                String what = names.stream().distinct().count() == 1
                        ? names.get(0) + " is given " + (names.size() == 2 ? "twice" : names.size() + " times")
                        : and(names) + " are " + (names.size() == 2 ? "two" : names.size()) + " actions";
                add(line(keys.get(1).getKeyNode()), what + " in one list item, and Citrus runs only one of them: start"
                                                    + " each action with - on a line of its own");
                return;
            }
            String name = scalar(keys.get(0).getKeyNode());
            items.put(at, name);
            itemNodes.put(at, item);
            if ("camel".equals(name)) {
                checkLogMessage(at);
                checkRunResources(at);
            }
            if ("openapi".equals(name)) {
                checkOpenApiEndpoint(keys.get(0));
            }
            if (CONDITION_KEYS.containsKey(name)) {
                checkCondition(keys.get(0).getValueNode(), CONDITION_KEYS.get(name));
            }
            if ("send".equals(name) || "receive".equals(name)) {
                checkEndpoint(keys.get(0).getValueNode(), "send".equals(name));
            }
            for (List<String> path : schema.nested().getOrDefault(name, List.of())) {
                forEachAction(keys.get(0).getValueNode(), path, 0, at + "/" + escape(name),
                        (n, p) -> checkAction(n, p, true));
            }
        }

        /**
         * The endpoint of a send or receive: the options of an endpoint URI are keys of the endpoint type, not the
         * options of the Camel component of the same name (q4k benchmark, qwen4, Dec 2026: kafka:orders?brokers=...
         * failed at run time with "Unable to find parameter field on endpoint configuration 'brokers'"); and a send to
         * Kafka sets the record key with citrus_kafka_messageKey (CamelKafkaKey reached the route as an empty key).
         */
        private void checkEndpoint(Node action, boolean send) {
            if (!(action instanceof MappingNode map)) {
                return;
            }
            Node endpoint = null;
            Node message = null;
            for (NodeTuple t : map.getValue()) {
                String key = scalar(t.getKeyNode());
                if ("endpoint".equals(key)) {
                    endpoint = t.getValueNode();
                } else if ("message".equals(key)) {
                    message = t.getValueNode();
                }
            }
            String uri = endpoint != null ? scalar(endpoint) : null;
            if (uri == null || uri.isBlank()) {
                return;
            }
            String type = null;
            int colon = uri.indexOf(':');
            if (colon > 0 && !uri.contains("${")) {
                type = CitrusTestDocs.endpointType(uri.substring(0, colon).trim());
                if (type == null) {
                    checkEndpointScheme(endpoint, uri, uri.substring(0, colon).trim());
                }
                int query = uri.indexOf('?');
                // http://host: the URL of a request; camel:direct:x: a Camel endpoint URI, whose options are Camel's
                if (type != null && query > colon && !"http".equals(type) && !"camel".equals(type)) {
                    List<String> keys = CitrusTestDocs.endpointKeys(type);
                    for (String pair : uri.substring(query + 1).split("&")) {
                        String option = pair.contains("=") ? pair.substring(0, pair.indexOf('=')) : pair;
                        if (!option.isBlank() && !keys.contains(option)) {
                            String closest = QuickFixes.closest(option, keys);
                            add(line(endpoint), option + (closest != null ? " (did you mean " + closest + "?)" : "")
                                                + " is not an option of a Citrus " + type + " endpoint URI, which"
                                                + " takes " + String.join(", ", keys) + ". The options of the Camel "
                                                + type + " component do not apply here; camel_catalog_doc"
                                                + " name=citrus-test docPage=endpoints:" + type + " describes them");
                        }
                    }
                }
            } else if (!uri.contains(":")) {
                type = namedEndpointType(uri.trim());
            }
            Node select = valueOf(map, "select");
            String selectKey = "select: ";
            // selector: value: takes the same text as select: (qwen4 wrote a JSONPath there, and Citrus failed the
            // same way at run time: the local-model benchmark, Dec 2026)
            if (select == null && valueOf(map, "selector") instanceof MappingNode selector) {
                select = valueOf(selector, "value");
                selectKey = "selector: value: ";
            }
            String selected = select != null ? scalar(select) : null;
            if (!send && "kafka".equals(type) && selected != null && !isKafkaSelect(selected)) {
                add(line(select), selectKey + selected + " is not a selector of a Kafka record. "
                                  + CitrusTestDocs.KAFKA_SELECT_NOTE);
            }
            if (send && "kafka".equals(type) && message instanceof MappingNode m) {
                for (NodeTuple t : m.getValue()) {
                    if ("headers".equals(scalar(t.getKeyNode())) && t.getValueNode() instanceof SequenceNode headers) {
                        checkKafkaKey(headers);
                    }
                }
            }
        }

        /**
         * The headers of a message to Kafka that name the record key as Camel does, in a message that does not set the
         * key: Citrus sends them as record headers, and the route gets a record without a key.
         */
        private void checkKafkaKey(SequenceNode headers) {
            List<Node> names = new ArrayList<>();
            for (Node h : headers.getValue()) {
                Node name = h instanceof MappingNode hm ? valueOf(hm, "name") : null;
                if (name != null && "citrus_kafka_messageKey".equals(scalar(name))) {
                    return;
                }
                if (name != null && KAFKA_KEY_HEADERS.contains(String.valueOf(scalar(name)))) {
                    names.add(name);
                }
            }
            for (Node name : names) {
                add(line(name), "Citrus sends " + scalar(name) + " as a Kafka record header, not as the record key: the"
                                + " key of the record is the header citrus_kafka_messageKey");
            }
        }

        /**
         * The beans of the endpoints: a connectionFactory names a bean of configuration: beans: (a model put a #class:
         * value and connectionFactory.brokerURL keys in the jms endpoint, Camel's way, and found no way on: the
         * local-model benchmark, qwen4, Dec 2026); and a bean of a broker client Citrus has none of needs the client on
         * a # deps: line, as camel test run otherwise fails with a ClassNotFoundException, after the write.
         */
        private void checkBeans() {
            Set<String> beans = new HashSet<>();
            JsonNode declared = tree.path("configuration").path("beans");
            for (int i = 0; i < declared.size(); i++) {
                JsonNode bean = declared.get(i);
                beans.add(bean.path("name").asString(""));
                String client = CitrusTestDocs.clientOf(bean.path("type").asString(null));
                if (client != null && !hasDependency(client)) {
                    String name = bean.path("name").asString("");
                    String pointer = "/configuration/beans/" + i + "/type";
                    add(YamlPointerLines.line(root, pointer, null),
                            "Citrus has no JMS client of its own: camel test run cannot make the bean " + name
                                                                    + " of " + bean.path("type").asString("")
                                                                    + " (ClassNotFoundException) unless the test"
                                                                    + " names its client on a line at its top:"
                                                                    + " # deps: " + client);
                }
            }
            JsonNode endpoints = tree.path("endpoints");
            for (int i = 0; i < endpoints.size(); i++) {
                for (Map.Entry<String, JsonNode> type : endpoints.get(i).properties()) {
                    String at = "/endpoints/" + i + "/" + escape(type.getKey());
                    checkConnectionFactory(type.getValue(), at, beans);
                    for (Map.Entry<String, JsonNode> variant : type.getValue().properties()) {
                        if (variant.getValue().isObject()) {
                            checkConnectionFactory(variant.getValue(), at + "/" + escape(variant.getKey()), beans);
                        }
                    }
                }
            }
        }

        private void checkConnectionFactory(JsonNode endpoint, String at, Set<String> beans) {
            JsonNode value = endpoint.path("connectionFactory");
            if (value.isString() && !beans.contains(value.asString())) {
                String text = "connectionFactory: " + value.asString() + " is not a bean of the test. "
                              + CitrusTestDocs.CONNECTION_FACTORY_NOTE;
                add(YamlPointerLines.line(root, at + "/connectionFactory", null), text);
            }
        }

        /** Whether a # deps: line of the test names the artifact, any version. */
        private boolean hasDependency(String gav) {
            String artifact = gav.substring(0, gav.lastIndexOf(':') + 1);
            for (String line : lines) {
                Matcher m = DEPS_LINE.matcher(line);
                if (m.matches() && List.of(m.group(1).split(",")).stream()
                        .anyMatch(d -> d.trim().startsWith(artifact))) {
                    return true;
                }
            }
            return false;
        }

        /** The keys of an openapi action that say what it does: one of them per action. */
        private static final Set<String> OPENAPI_ACTIONS
                = Set.of("sendRequest", "receiveResponse", "receiveRequest", "sendResponse");

        /**
         * An openapi action that sends a request or receives a response as a client names its client, and one of a
         * server its server: the schema has both as optional, and Citrus cannot load the test without them ("Cannot
         * create property=receiveResponse", qwen4 in the local-model benchmark, Dec 2026).
         */
        private void checkOpenApiEndpoint(NodeTuple action) {
            if (!(action.getValueNode() instanceof MappingNode map)) {
                return;
            }
            // sendRequest and receiveResponse in one openapi action: Citrus keeps one builder per action, and the
            // second key failed to load ("Failed to convert 'OpenApiClientRequestActionBuilder' to openapi client action
            // builder", qwen4 in the local-model benchmark, Dec 2026)
            List<NodeTuple> kinds = map.getValue().stream()
                    .filter(t -> OPENAPI_ACTIONS.contains(scalar(t.getKeyNode()))).toList();
            if (kinds.size() > 1) {
                add(line(kinds.get(1).getKeyNode()), "an openapi action does one thing: "
                                                     + and(kinds.stream().map(t -> scalar(t.getKeyNode())).toList())
                                                     + " are each an openapi action of its own, with its own"
                                                     + " specification and client, such as - openapi: {specification:"
                                                     + " ..., client: ..., sendRequest: {operation: getOrder}} and then"
                                                     + " - openapi: {specification: ..., client: ..., receiveResponse:"
                                                     + " {operation: getOrder, status: 200}}");
            }
            for (NodeTuple t : map.getValue()) {
                String key = scalar(t.getKeyNode());
                String needs = "sendRequest".equals(key) || "receiveResponse".equals(key) ? "client"
                        : "receiveRequest".equals(key) || "sendResponse".equals(key) ? "server" : null;
                if (needs != null && valueOf(map, needs) == null) {
                    add(line(t.getKeyNode()), "an openapi action with " + key + " needs " + needs + ": next to"
                                              + " specification, as each openapi action names its own; Citrus cannot"
                                              + " load the test without it");
                }
            }
        }

        /**
         * Whether a select can pick a Kafka record: a key or a header, with the window back in time Citrus needs for it
         * (an XPath expression failed with an ArrayIndexOutOfBoundsException, a key without the window with "Cannot
         * find Kafka messages without offset limitation").
         */
        private static boolean isKafkaSelect(String select) {
            return select.contains("event-lookback-window") && (select.contains("citrus_kafka_messageKey")
                    || select.contains("key-filter-value") || select.contains("header-filter-key"));
        }

        /**
         * The resources of camel cli run are given to camel run in the folder of the integration, while its file is
         * relative to the test: ../Order.java, written as the file is, failed with "File does not exist".
         */
        private void checkRunResources(String at) {
            String run = at + "/camel/cli/run";
            JsonNode resources = tree.at(run + "/resources");
            String file = tree.at(run + "/integration/file").asString("");
            if (testDir == null || !resources.isArray() || file.isBlank()) {
                return;
            }
            Path folder = testDir.resolve(file).normalize().getParent();
            for (int i = 0; i < resources.size(); i++) {
                String resource = resources.get(i).asString("");
                try {
                    if (resource.isBlank() || folder == null || Files.exists(folder.resolve(resource))) {
                        continue;
                    }
                    Path fromTest = testDir.resolve(resource).normalize();
                    String fix = Files.exists(fromTest)
                            ? " Write " + folder.relativize(fromTest).toString().replace('\\', '/') + "." : "";
                    add(YamlPointerLines.line(root, run + "/resources/" + i, null),
                            "resources: " + resource + " is not a file of the folder of the integration. "
                                                                                    + CitrusTestDocs.RESOURCES_NOTE
                                                                                    + fix);
                } catch (InvalidPathException e) {
                    // not a path: camel run says so
                }
            }
        }

        /**
         * The endpoint type of an endpoint the test declares by name, or null: in endpoints: (- kafka: name: orders),
         * or with a createEndpoint action (type: kafka, uri: kafka:orders, or kafka: as in endpoints:).
         */
        private String namedEndpointType(String name) {
            for (JsonNode item : tree.path("endpoints")) {
                String type = endpointTypeOf(item, name);
                if (type != null) {
                    return type;
                }
            }
            for (JsonNode created : tree.findValues("createEndpoint")) {
                String type = endpointTypeOf(created, name);
                if (type == null && name.equals(created.path("name").asString(null))) {
                    String uri = created.path("uri").asString("");
                    type = CitrusTestDocs.endpointType(uri.contains(":")
                            ? uri.substring(0, uri.indexOf(':')).trim() : created.path("type").asString(null));
                }
                if (type != null) {
                    return type;
                }
            }
            return null;
        }

        /**
         * The type of the endpoint of that name in kafka: name: orders, or kafka: synchronous: name: orders; or null.
         */
        private static String endpointTypeOf(JsonNode item, String name) {
            for (Map.Entry<String, JsonNode> e : item.properties()) {
                String type = e.getValue().isObject() ? CitrusTestDocs.endpointType(e.getKey()) : null;
                if (type == null) {
                    continue;
                }
                if (name.equals(e.getValue().path("name").asString(null))) {
                    return type;
                }
                for (Map.Entry<String, JsonNode> variant : e.getValue().properties()) {
                    if (name.equals(variant.getValue().path("name").asString(null))) {
                        return type;
                    }
                }
            }
            return null;
        }

        /**
         * The condition of a repeat, iterate or conditional, which Citrus evaluates with operators of its own: == (and
         * &&, ||, !=) failed at run time with "Unknown operator '=='" (a test a local model wrote for the ftp Kamelet,
         * CAMEL-27521).
         */
        private void checkCondition(Node container, String key) {
            if (!(container instanceof MappingNode map) || !(valueOf(map, key) instanceof ScalarNode value)) {
                return;
            }
            String condition = value.getValue();
            // @greaterThan(3)@: a validation matcher, which has operators of its own
            if (condition == null || condition.contains("@")) {
                return;
            }
            Matcher m = FOREIGN_OPERATOR.matcher(condition);
            Set<String> found = new LinkedHashSet<>();
            while (m.find()) {
                found.add(m.group());
            }
            if (found.isEmpty()) {
                return;
            }
            String fixed = condition.replaceAll("===?", "=").replace("&&", "and").replace("||", "or");
            add(line(value), key + ": " + condition + " uses " + and(new ArrayList<>(found)) + ", which a Citrus"
                             + " condition does not have (Unknown operator when the test runs): it takes lt, lt=, gt,"
                             + " gt=, <, <=, >, >=, = (equal), and, or"
                             + (fixed.contains("!=")
                                     ? "; for not equal, write lt or gt" : ", such as " + key + ": \""
                                                                           + fixed + "\""));
        }

        /**
         * The scheme of an endpoint URI: the type of endpoint Citrus creates for it. One it does not have failed at run
         * time with "Unable to create endpoint component with name 'httpClient'" (a test a local model wrote for the
         * solr Kamelet, CAMEL-27521).
         */
        private void checkEndpointScheme(Node endpoint, String uri, String scheme) {
            String lower = scheme.toLowerCase(Locale.ROOT);
            if (!scheme.matches("[A-Za-z][\\w.+-]*") || ENDPOINT_SCHEMES.contains(lower)) {
                return;
            }
            Set<String> known = new TreeSet<>(ENDPOINT_SCHEMES);
            CitrusTestDocs.endpointTypes().forEach(t -> known.add(t.toLowerCase(Locale.ROOT)));
            // httpClient: the type the model meant is the start of the word
            String closest = known.stream().filter(lower::startsWith).max(Comparator.comparingInt(String::length))
                    .orElseGet(() -> QuickFixes.closest(scheme, new ArrayList<>(known)));
            add(line(endpoint), scheme + " is not an endpoint type of Citrus"
                                + (closest != null ? " (did you mean " + closest + "?)" : "") + ", so Citrus cannot"
                                + " create the endpoint " + uri + " (Unable to create endpoint component with name '"
                                + scheme + "' when the test runs): an endpoint URI starts with its type, such as"
                                + " http://localhost:8080/orders, kafka:orders or jms:queue:orders, or is the name of"
                                + " an endpoint of endpoints:. The types are " + String.join(", ", known));
        }

        /**
         * A variable of a container, such as ${CITRUS_TESTCONTAINERS_KAFKA_BOOTSTRAP_SERVERS}, in an action before any
         * action starts a container (CAMEL-28417): Citrus sets the variable when the container starts, so the run
         * action of a test that starts the integration first does not know it yet.
         */
        private void checkContainerVariables() {
            if (!(root instanceof MappingNode map) || !(valueOf(map, "actions") instanceof SequenceNode actions)) {
                return;
            }
            boolean testcontainers = false;
            boolean infra = false;
            // the containers started so far: the prefix of their variables, and the variables (null: not checked)
            Map<String, StartedContainer> started = new LinkedHashMap<>();
            List<Node> items = actions.getValue();
            for (int i = 0; i < items.size(); i++) {
                Node item = items.get(i);
                int first = line(item);
                // the end of a block item is where the next one starts
                int last = i + 1 < items.size()
                        ? line(items.get(i + 1)) - 1 : item.getEndMark().map(mark -> mark.getLine() + 1).orElse(first);
                if (first <= 0) {
                    continue;
                }
                StringBuilder text = new StringBuilder();
                for (int n = first; n <= Math.min(last, lines.length); n++) {
                    String line = lines[n - 1];
                    text.append(line).append('\n');
                    Matcher m = CONTAINER_VARIABLE.matcher(line);
                    while (m.find()) {
                        boolean tc = "TESTCONTAINERS".equals(m.group(2));
                        if (tc ? !testcontainers : !infra) {
                            add(n, "${" + m.group(1) + "} is set when the container starts, and no action before this"
                                   + " one starts it, so Citrus does not know the variable here: start the container"
                                   + " with an action before this one ("
                                   + (tc ? "testcontainers: start:" : "camel: infra: run:") + ")");
                        } else if (tc) {
                            checkContainerVariable(n, m.group(1), started);
                        }
                    }
                }
                testcontainers |= TESTCONTAINERS_START.matcher(text).find();
                infra |= INFRA_RUN.matcher(text).find();
                for (JsonNode tcs : tree.path("actions").path(i).findValues("testcontainers")) {
                    for (Map.Entry<String, JsonNode> e : tcs.path("start").properties()) {
                        StartedContainer c = StartedContainer.of(e.getKey(), e.getValue());
                        if (c != null) {
                            started.putIfAbsent(c.prefix(), c);
                        }
                    }
                }
            }
        }

        /**
         * A container the test starts with testcontainers: start:, and the variables it sets, as the action catalog of
         * Citrus lists them. The variables of a container: start are named by its name (CITRUS_TESTCONTAINERS_MY_DB_
         * for my-db); the others by their type, whatever their name.
         *
         * @param type      the type (kafka, postgresql, container...)
         * @param prefix    CITRUS_TESTCONTAINERS_KAFKA_
         * @param variables the variables it sets, or null when they are not checked (not in the catalog, or a container
         *                  with a variable per service)
         */
        private record StartedContainer(String type, String prefix, List<String> variables) {

            static StartedContainer of(String type, JsonNode config) {
                List<String> catalog = CitrusTestDocs.containerVariables(type);
                String generic = "CITRUS_TESTCONTAINERS_{containerType}_";
                if ("container".equals(type)) {
                    String name = config.path("name").asString(null);
                    if (name == null || catalog == null) {
                        // a container without a name sets no variables
                        return null;
                    }
                    String prefix = "CITRUS_TESTCONTAINERS_" + name.toUpperCase(Locale.ROOT).replaceAll("[-.]", "_")
                                    + "_";
                    return new StartedContainer(
                            name, prefix, catalog.stream()
                                    .map(v -> v.startsWith(generic) ? prefix + v.substring(generic.length()) : v).toList());
                }
                String prefix = "CITRUS_TESTCONTAINERS_" + type.toUpperCase(Locale.ROOT).replaceAll("[-.]", "_") + "_";
                return new StartedContainer(type, prefix, SERVICE_CONTAINERS.contains(type) ? null : catalog);
            }
        }

        /**
         * A variable of a container the test started: one the container sets. A model wrote variables Citrus does not
         * set, and the test failed at run time with "Unknown variable" (CAMEL-27521).
         */
        private void checkContainerVariable(int line, String variable, Map<String, StartedContainer> started) {
            for (StartedContainer c : started.values()) {
                if (variable.startsWith(c.prefix())) {
                    if (c.variables() != null && !c.variables().isEmpty() && !c.variables().contains(variable)) {
                        List<String> suffixes = c.variables().stream()
                                .map(v -> v.startsWith(c.prefix()) ? v.substring(c.prefix().length()) : v).toList();
                        String closest = QuickFixes.closest(variable.substring(c.prefix().length()), suffixes);
                        add(line, "${" + variable + "} is not a variable of the " + c.type() + " container"
                                  + (closest != null ? " (did you mean ${" + c.prefix() + closest + "}?)" : "")
                                  + ", so Citrus does not know it when the test runs (Unknown variable): it sets "
                                  + c.prefix() + " with " + String.join(", ", suffixes));
                    }
                    return;
                }
            }
            if (started.values().stream().anyMatch(c -> c.variables() == null && !SERVICE_CONTAINERS.contains(c.type()))
                    || started.isEmpty()) {
                // a container type the catalog does not have: its variables are not known
                return;
            }
            add(line, "${" + variable + "} is not a variable of a container the test starts before this action, so"
                      + " Citrus does not know it when the test runs (Unknown variable): the containers started set "
                      + String.join(", ", started.values().stream().map(c -> c.prefix() + "*").toList())
                      + (started.values().stream().anyMatch(c -> "container".equals(c.type()))
                              ? ""
                              : "; the variables of a container are named by its type, not by its name"));
        }

        /**
         * The name a camel cli (or jbang) action other than run gives the integration, such as verify or stop, against
         * the names the run actions of the test start it under: a run takes its name from name:, else from the file
         * name without its last extension (kafka-orders.camel for ../kafka-orders.camel.yaml), and Citrus finds the
         * integration by that name only. Two q4v runs of kafka-orders step 4 started it from the file and verified
         * kafka-orders.camel.yaml, and the test failed with "Camel integration 'kafka-orders.camel.yaml' not found".
         * Only a name that stands for the file of a run is a mistake: another name can be an integration the test does
         * not start.
         */
        private void checkIntegrationNames() {
            Set<String> started = new LinkedHashSet<>();
            Map<String, String> byFile = new LinkedHashMap<>();
            List<Map.Entry<String, JsonNode>> clis = new ArrayList<>();
            for (JsonNode camel : tree.findValues("camel")) {
                for (String cli : List.of("cli", "jbang")) {
                    JsonNode c = camel.path(cli);
                    if (!c.isObject()) {
                        continue;
                    }
                    clis.add(Map.entry(cli, c));
                    if (c.has("custom")) {
                        // a customized run names its process in its own way
                        return;
                    }
                    JsonNode integration = c.path("run").path("integration");
                    if (!integration.isObject()) {
                        continue;
                    }
                    String file = integration.path("file").asString("");
                    String name = integration.path("name").asString("");
                    if (name.isBlank() && !file.isBlank()) {
                        // as Citrus names it: the file name without its last extension
                        String fileName = file.substring(Math.max(file.lastIndexOf('/'), file.lastIndexOf(':')) + 1);
                        name = fileName.indexOf('.') > 0 ? fileName.substring(0, fileName.lastIndexOf('.')) : fileName;
                    }
                    if (name.isBlank() || name.contains("${")) {
                        // a run with inline source and no name, or a name from a variable: not known here
                        return;
                    }
                    started.add(name);
                    if (!file.isBlank()) {
                        byFile.putIfAbsent(baseName(file.substring(file.lastIndexOf('/') + 1)), name);
                    }
                }
            }
            if (started.isEmpty()) {
                return;
            }
            Set<String> told = new HashSet<>();
            for (Map.Entry<String, JsonNode> c : clis) {
                for (Map.Entry<String, JsonNode> action : c.getValue().properties()) {
                    String name = action.getValue().path("integration").asString("");
                    if ("run".equals(action.getKey()) || name.isBlank() || started.contains(name) || !told.add(name)) {
                        continue;
                    }
                    String runName = byFile.get(baseName(name));
                    if (runName == null) {
                        continue;
                    }
                    String suggested = baseName(runName);
                    String fix = suggested.equals(runName)
                            ? "use " + runName + " in each action that names the integration"
                            : "give the run action name: " + suggested + " and use " + suggested + " in each action that"
                              + " names the integration (or " + runName + ", the name the run takes from the file)";
                    String text = "integration: " + name + " is not an integration the test starts: the run action"
                                  + " starts it as " + runName + ", as a run takes its name from name:, else from the file"
                                  + " name without its last extension, and Citrus finds the integration by that name only"
                                  + " (Camel integration '" + name + "' not found when the test runs): " + fix;
                    List<Integer> at = linesOfIntegration(name);
                    if (at.isEmpty()) {
                        add(0, "camel: " + c.getKey() + ": " + action.getKey() + ": " + text);
                    }
                    at.forEach(n -> add(n, text));
                }
            }
        }

        /** The lines that give an action the integration name, as integration: name. */
        private List<Integer> linesOfIntegration(String name) {
            Pattern p = Pattern.compile("^\\s*integration:\\s*[\"']?" + Pattern.quote(name) + "[\"']?\\s*(#.*)?$");
            List<Integer> answer = new ArrayList<>();
            for (int i = 0; i < lines.length; i++) {
                if (p.matcher(lines[i]).matches()) {
                    answer.add(i + 1);
                }
            }
            return answer;
        }

        /**
         * The variables of the test: Citrus resolves variables: when the test starts, before any action, so a value
         * there that names a variable an action sets (a container, createVariables, an extract) or one given later in
         * the list is not known yet; and ${a.b} is the key b of the variable a, not a property of the integration (a
         * test a local model wrote for the header Kamelets failed at run time with "Unknown segment-value for segment
         * 'http' of variable expression 'http.server.port'", CAMEL-27521).
         */
        private void checkTestVariables() {
            Set<String> defined = definedVariables();
            if (root instanceof MappingNode map && valueOf(map, "variables") instanceof SequenceNode variables) {
                Set<String> before = new HashSet<>();
                for (Node item : variables.getValue()) {
                    if (!(item instanceof MappingNode entry)) {
                        continue;
                    }
                    Node value = valueOf(entry, "value");
                    String text = value instanceof ScalarNode sv ? sv.getValue() : null;
                    if (text != null) {
                        Matcher m = TEST_VARIABLE.matcher(text);
                        while (m.find()) {
                            String name = m.group(1);
                            String first = name.contains(".") ? name.substring(0, name.indexOf('.')) : name;
                            if (CONTAINER_VARIABLE.matcher(m.group()).matches()) {
                                add(line(value), "${" + name + "} is set when the container starts, and Citrus resolves"
                                                 + " the variables: of the test when the test starts, before any"
                                                 + " action: use ${" + name + "} in the actions after the one that"
                                                 + " starts the container, not in variables:");
                            } else if (!before.contains(first) && defined.contains(first)) {
                                add(line(value), "${" + name + "} is set only later in the test, and Citrus resolves"
                                                 + " the variables: of the test in order when the test starts, before"
                                                 + " any action: give " + first + " before this variable, or use ${"
                                                 + name + "} in the actions after the one that sets it");
                            }
                        }
                    }
                    if (valueOf(entry, "name") instanceof ScalarNode n) {
                        before.add(n.getValue());
                    }
                }
            }
            // ${a.b} anywhere: the key b of a variable a the test does not have
            for (int n = 1; n <= lines.length; n++) {
                String line = lines[n - 1];
                if (line.stripLeading().startsWith("#")) {
                    continue;
                }
                Matcher m = TEST_VARIABLE.matcher(line);
                while (m.find()) {
                    String name = m.group(1);
                    if (!name.contains(".")) {
                        continue;
                    }
                    String first = name.substring(0, name.indexOf('.'));
                    // citrus.test.name: a variable Citrus sets for each test
                    if ("citrus".equals(first) || defined.contains(first)) {
                        continue;
                    }
                    String property = propertyValue(name);
                    add(n, "${" + name + "} is not a variable of the test: Citrus reads it as the key "
                           + name.substring(first.length() + 1) + " of a variable " + first + ", which the test does not"
                           + " have (Unknown segment-value when the test runs). ${...} in a test names a variable of"
                           + " the test (variables:, createVariables), not a property of the integration"
                           + (property != null
                                   ? "; " + name + " is " + property + " in application.properties: write the value, or"
                                     + " give it as a variable of the test in variables:"
                                   : ": write the value, or give it as a variable of the test in variables:"));
                }
            }
        }

        /**
         * The names of the variables the test gives or sets: variables:, createVariables, the variable of an extract,
         * the index of a repeat or iterate (i when not given).
         */
        private Set<String> definedVariables() {
            Set<String> answer = new HashSet<>();
            answer.add("i");
            for (JsonNode list : tree.findValues("variables")) {
                for (JsonNode v : list) {
                    if (v.path("name").isString()) {
                        answer.add(v.path("name").asString());
                    }
                }
            }
            for (String key : List.of("variable", "index")) {
                for (JsonNode v : tree.findValues(key)) {
                    if (v.isString()) {
                        answer.add(v.asString());
                    }
                }
            }
            return answer;
        }

        /** The value of a property in the application.properties of the project, or null. */
        private String propertyValue(String key) {
            for (Path dir : new Path[] { testDir, project }) {
                Path file = dir != null ? dir.resolve("application.properties") : null;
                if (file != null && Files.isRegularFile(file)) {
                    Properties p = new Properties();
                    try (Reader r = Files.newBufferedReader(file)) {
                        p.load(r);
                    } catch (IOException e) {
                        continue;
                    }
                    if (p.getProperty(key) != null) {
                        return p.getProperty(key);
                    }
                }
            }
            return null;
        }

        private static Node valueOf(MappingNode map, String key) {
            for (NodeTuple t : map.getValue()) {
                if (key.equals(scalar(t.getKeyNode()))) {
                    return t.getValueNode();
                }
            }
            return null;
        }

        /** What is said of a key that is not a Citrus test action. */
        private String notAnAction(String name) {
            String answer = name + " is not a Citrus test action";
            // assert-log, create-variables: the actions are written in camel case
            String camel = camelCase(name);
            String closest = schema.actions().contains(camel)
                    ? camel : QuickFixes.closest(camel, new ArrayList<>(schema.actions()));
            if (closest != null && !closest.equals(name)) {
                return answer + " (did you mean " + closest + "?)";
            }
            if (camelCaseWords(name).contains("log") && schema.actions().contains("echo")
                    && schema.actions().contains("camel")) {
                // log:, assert-log: or assertLog: in 8 of the 11 tests a local model wrote (test-citrus-orders); a
                // model that wrote assert-log: {pattern: ...} kept the escapes of the pattern in logMessage (r32)
                String cli = schema.model().at("/definitions/TestActions/properties/camel/properties/cli").isMissingNode()
                        ? "jbang" : "cli";
                return answer + ": echo: {message: \"...\"} writes a message to the test log, and camel: {" + cli
                       + ": {verify: {integration: \"<name>\", logMessage: \"...\"}}} checks that the integration"
                       + " logged a line that contains that text as written (plain text, not a pattern)";
            }
            return answer + "; the actions are " + String.join(", ", schema.actions());
        }

        /**
         * The logMessage of a camel cli (or jbang) verify action is plain text: Citrus checks that the integration
         * logged a line that contains it as written. In r32 of the local-model benchmark, three of seven runs of
         * test-citrus-orders step 1 wrote it as a regular expression, line\(s\) for line(s), and camel test run waited
         * 60 attempts for a line with the backslashes in it (the model had first written assert-log: {pattern: ...},
         * which is not a Citrus action, and kept the escapes). The line to write has the text without the backslash of
         * each escape. A backslash before another character, as in a Windows path or an escaped quote, is left alone.
         */
        private void checkLogMessage(String at) {
            JsonNode camel = schema.model().at("/definitions/TestActions/properties/camel");
            for (String cli : List.of("cli", "jbang")) {
                String pointer = at + "/camel/" + cli + "/verify/logMessage";
                JsonNode value = tree.at(pointer);
                if (!value.isString() || !hasPath(camel, cli, "verify", "logMessage")) {
                    continue;
                }
                List<String> escapes = new ArrayList<>();
                String text = REGEX_ESCAPE.matcher(value.asString()).replaceAll(m -> {
                    boolean pair = "\\".equals(m.group(1));
                    if (!pair) {
                        escapes.add(m.group());
                    }
                    return Matcher.quoteReplacement(pair ? m.group() : m.group(1));
                });
                if (escapes.isEmpty()) {
                    continue;
                }
                String answer = where(pointer) + " is plain text, not a regular expression: Citrus checks that the"
                                + " integration logged a line that contains it as written, so the backslash"
                                + (escapes.size() == 1 ? "" : "es") + " in " + and(escapes.stream().distinct().toList())
                                + " would have to be in the log too.";
                String written = keyLines(pointer, StringNode.valueOf(text));
                Node key = keyNode(pointer);
                add(key != null ? line(key) : YamlPointerLines.line(root, pointer, null),
                        answer + (written != null ? written : " Write logMessage: " + quoted(text)));
            }
        }

        /**
         * The schema errors in words: what the noise of the branches of a oneOf leaves, without the type errors of the
         * values Citrus converts, and the keys an object does not take in one message, with the keys it takes.
         *
         * @param raw    the errors of the validation
         * @param prefix the pointer of the node the validation was of, "" for the test
         */
        private void describe(List<Error> raw, String prefix) {
            List<Error> errors = new ArrayList<>(YamlValidator.filterOneOfNoise(new ArrayList<>(raw)));
            errors.removeIf(CitrusTestChecks::convertedScalar);
            // a oneOf that fails for an error in the branch of its key (sendRequest for its POST): that error says it
            List<Error> all = List.copyOf(errors);
            errors.removeIf(e -> isComposition(e)
                    && all.stream().anyMatch(o -> location(o).startsWith(location(e) + "/")));
            // a value of the wrong type fails the object and each branch of it (http: in a oneOf of sendRequest,
            // receiveResponse... since Citrus 5.2.1): the type error of the object says it with all its keys
            List<Error> types = List.copyOf(errors);
            errors.removeIf(e -> "type".equals(e.getKeyword())
                    && types.stream().anyMatch(o -> o != e && "type".equals(o.getKeyword())
                            && location(o).equals(location(e)) && isBranchOf(e, o)));
            Map<String, List<Error>> unknown = new LinkedHashMap<>();
            for (Error e : errors) {
                if ("additionalProperties".equals(e.getKeyword()) && e.getProperty() != null) {
                    String at = prefix + location(e);
                    if (!slots.contains(at)) {
                        unknown.computeIfAbsent(at, k -> new ArrayList<>()).add(e);
                    }
                }
            }
            for (Error e : errors) {
                String at = prefix + location(e);
                if ("additionalProperties".equals(e.getKeyword()) && e.getProperty() != null) {
                    continue;
                }
                if ("required".equals(e.getKeyword()) && unknown.containsKey(at)) {
                    // a key misspelled: the unknown key says it, the missing one would only repeat it
                    continue;
                }
                add(YamlPointerLines.line(root, at, e.getMessage()), describe(e, at));
            }
            unknown.forEach((at, list) -> {
                List<String> keys = list.stream().map(Error::getProperty).distinct().toList();
                add(YamlPointerLines.line(root, at, "property '" + keys.get(0) + "'"), unknownKeys(at, keys, list.get(0)));
            });
        }

        private String describe(Error e, String at) {
            String what = where(at);
            String message = e.getMessage();
            if ("type".equals(e.getKeyword()) && slots.contains(at)) {
                return message + ": an action is a map with the action as its key, such as - echo: {message: \"...\"}";
            }
            if ("type".equals(e.getKeyword()) && expects(e, "object")) {
                Set<String> keys = keysAt(e);
                if (!keys.isEmpty() && what.isEmpty()) {
                    // a list, as a Camel route file is
                    return message + ": a Citrus test is a map with the keys " + String.join(", ", keys);
                }
                if (!keys.isEmpty()) {
                    String answer = what + ": " + message + "; " + name(what) + " takes " + String.join(", ", keys);
                    return isBody(keys) && tree.at(at).isValueNode() ? answer + bodyText(at, tree.at(at).asString()) : answer;
                }
            }
            if ("enum".equals(e.getKeyword()) && e.getSchemaNode() != null && e.getInstanceNode() != null) {
                List<String> choices = new ArrayList<>();
                e.getSchemaNode().forEach(c -> choices.add(c.asString("")));
                String value = e.getInstanceNode().asString("");
                String closest = QuickFixes.closest(value, choices);
                return (what.isEmpty() ? "" : what + ": ") + value + " is not one of " + String.join(", ", choices)
                       + (closest != null ? " (did you mean " + closest + "?)" : "");
            }
            if ("oneOf".equals(e.getKeyword()) && e.getSchemaNode() != null && e.getInstanceNode() != null) {
                // the keys of which an object takes one (body: data, resource or script), given together
                List<String> keys = new ArrayList<>();
                e.getSchemaNode().forEach(branch -> {
                    if (branch.path("required").size() == 1) {
                        keys.add(branch.path("required").get(0).asString(""));
                    }
                });
                List<String> given = keys.stream().filter(e.getInstanceNode()::has).toList();
                if (given.size() > 1) {
                    return (what.isEmpty() ? "" : what + ": ") + and(given) + " are given together, and "
                           + name(what) + " takes only one of " + String.join(", ", keys);
                }
            }
            return what.isEmpty() ? message : what + ": " + message;
        }

        /** The keys an object does not take, with the keys it takes, and the closest one of each when it is clear. */
        private String unknownKeys(String at, List<String> keys, Error error) {
            Set<String> takes = keysAt(error);
            List<String> named = new ArrayList<>();
            for (String key : keys) {
                String closest = QuickFixes.closest(key, new ArrayList<>(takes));
                named.add(closest != null ? key + " (did you mean " + closest + "?)" : key);
            }
            String what = where(at);
            // the keys of the action itself (http: {uri: ...}), or of a node in it (http.sendRequest)
            boolean action = items.containsKey(parent(at));
            String of = what.isEmpty() ? "a Citrus test" : action ? "the " + what + " action" : what;
            String answer = and(named) + (keys.size() == 1 ? " is not a key of " : " are not keys of ") + of
                            + (takes.isEmpty() ? "" : ", which takes " + String.join(", ", takes));
            if (action && "http".equals(what)) {
                return answer + requestAndResponse(at, keys);
            }
            if (isBody(takes)) {
                return answer + bodyKeys(at, at, keys);
            }
            if (takes.contains("connectionFactory")
                    && keys.stream().anyMatch(k -> k.startsWith("connectionFactory."))) {
                // connectionFactory.brokerURL: ...: the bean set up in the endpoint, as a Camel property would
                return answer + ". " + CitrusTestDocs.CONNECTION_FACTORY_NOTE;
            }
            if (takes.contains("body") && takes.contains("status")) {
                // a check of the body as a key of the response: bodyContains (r26 of the local-model benchmark)
                List<String> body = keys.stream().filter(k -> k.toLowerCase(Locale.ROOT).contains("body")).toList();
                return body.isEmpty() ? answer : answer + bodyKeys(at, at + "/body", body);
            }
            return answer;
        }

        /**
         * The request and its expected response written straight under http: (uri, method, requestFile, contentType and
         * expectStatus in every write of test-citrus-orders step 1 of the local-model benchmark), or as request: and
         * response: maps. An http action of a client sends the request or receives the response, so they are two
         * actions: the lines to write with the values as written, when they pass the schema; else the shape of the two.
         */
        private String requestAndResponse(String at, List<String> keys) {
            JsonNode http = schema.model().at("/definitions/TestActions/properties/http");
            if (!hasPath(http, "sendRequest") || !hasPath(http, "receiveResponse", "response")
                    || keys.stream().noneMatch(k -> isCallKey(k, http))) {
                return "";
            }
            String shape = ". An http action of a client either sends the request (sendRequest) or receives the response"
                           + " (receiveResponse)";
            HttpCall call = new HttpCall(http);
            tree.at(at).properties().forEach(e -> call.add(e.getKey(), e.getValue(), null));
            List<JsonNode> actions = call.actions();
            String written = actions != null ? itemLines(parent(at), actions) : null;
            String left = call.left.isEmpty()
                    ? ""
                    : " (" + and(call.left) + (call.left.size() == 1 ? " has" : " have") + " no place in them and "
                      + (call.left.size() == 1 ? "is" : "are") + " left out)";
            if (written != null && actions.size() == 2) {
                return shape + ", so the request and the response it expects are two http actions" + left + "." + written;
            }
            if (written != null) {
                return shape + ", so the request is an action of its own, and a second http action checks the response"
                       + " with receiveResponse: {response: {status: \"200\"}}" + left + "." + written;
            }
            return shape + ", so the request and the response it expects are two http actions, such as - http: {client:"
                   + " \"http://localhost:8080\", sendRequest: {POST: {path: \"/...\", body: {data: \"...\"}}}} and"
                   + " - http: {client: \"http://localhost:8080\", receiveResponse: {response: {status: \"200\"}}}";
        }

        /**
         * A body written with a key of its own, text, equal, contains or equalTo (five of seven runs of
         * test-citrus-orders step 2 had the whole case right but this key): the text goes under data:, as the body to
         * send or the body the test expects; a part of the expected text is checked with jsonPath.
         */
        private String bodyKeys(String at, String bodyAt, List<String> keys) {
            JsonNode node = tree.at(at);
            String key = keys.stream().filter(k -> node.path(k).isValueNode() && !node.path(k).isNull()).findFirst()
                    .orElse(null);
            if (key == null) {
                return "";
            }
            String text = node.get(key).asString("");
            boolean contains = CONTAINS_KEYS.contains(key) || key.toLowerCase(Locale.ROOT).contains("contain");
            if (contains && isReceived(bodyAt)) {
                String jsonPath = jsonPathCheck(bodyAt, Map.of("<field>", text));
                return "; data is the whole body the test expects, compared as a whole"
                       + (jsonPath != null
                               ? ". To check that one field holds this text, leave out " + (at.equals(bodyAt) ? "body" : key)
                                 + ": and validate the field next to response: " + jsonPath
                               : "");
            }
            if (!at.equals(bodyAt)) {
                String file = bodyFile(text);
                return "; the body the test expects goes under body: "
                       + (file != null ? "{resource: {file: " + quoted(file) + "}}" : "{data: " + quoted(text) + "}");
            }
            return bodyText(at, text);
        }

        /**
         * The lines of a body written as text, under data:, and what data is; for an expected JSON body, jsonPath too.
         * The name of a file goes under resource:, which loads the body from the file.
         */
        private String bodyText(String at, String text) {
            boolean expected = isReceived(at);
            String file = bodyFile(text);
            if (file != null) {
                String written = keyLines(at, resource(file));
                return "; " + quoted(text.strip()) + " names a file: it goes under resource: {file: ...}, and the body "
                       + (expected ? "the test expects" : "to send") + " is read from that file (under data:, the name"
                       + " itself would be the body)."
                       + (written != null ? written : " Write body: {resource: {file: " + quoted(file) + "}}");
            }
            Map<String, String> fields = expected ? jsonFields(text) : Map.of();
            String jsonPath = fields.isEmpty() ? null : jsonPathCheck(at, fields);
            String written = keyLines(at, JSON.createObjectNode().put("data", text));
            return "; the text goes under data:, which is the body "
                   + (expected ? "the test expects (Citrus compares a JSON body as JSON)" : "to send")
                   + (jsonPath != null
                           ? ". To check fields instead of the whole body, validate them next to response: " + jsonPath
                           : "")
                   + "." + (written != null ? written : " Write body: {data: " + quoted(text) + "}");
        }

        /**
         * The jsonPath check of the fields, as validate: [...] in one line, when the body is the one of the response of
         * an http action, whose receiveResponse takes it; null otherwise.
         */
        private String jsonPathCheck(String at, Map<String, String> fields) {
            JsonNode http = schema.model().at("/definitions/TestActions/properties/http");
            if (!at.endsWith("/receiveResponse/response/body")
                    || !hasPath(http, "receiveResponse", "validate", "jsonPath", "expression")
                    || !hasPath(http, "receiveResponse", "validate", "jsonPath", "value")) {
                return null;
            }
            StringJoiner checks = new StringJoiner(", ");
            fields.forEach((field, value) -> checks.add("{expression: " + quoted("$." + field) + ", value: " + quoted(value)
                                                        + "}"));
            return "validate: [{jsonPath: [" + checks + "]}]";
        }

        /**
         * " Write lines 14-19 as:" and the actions in place of the list item at the pointer, when they pass the schema;
         * null when the item is not in block style.
         */
        private String itemLines(String pointer, List<JsonNode> actions) {
            Node item = itemNodes.get(pointer);
            int first = item != null ? line(item) - 1 : -1;
            if (first < 0 || first >= lines.length) {
                return null;
            }
            int dash = indent(lines[first]);
            if (!lines[first].startsWith("- ", dash)) {
                return null;
            }
            List<String> written = new ArrayList<>();
            for (JsonNode a : actions) {
                List<String> one = new ArrayList<>();
                yaml(a, dash + 2, one);
                one.set(0, " ".repeat(dash) + "- " + one.get(0).substring(dash + 2));
                written.addAll(one);
            }
            if (!validActions(written)) {
                return null;
            }
            return writeLines(first + 1, blockEnd(first), written);
        }

        /** " Write lines 14-19 as:" or " Write line 43 as:", and the lines. */
        private static String writeLines(int first, int last, List<String> written) {
            return (first == last ? " Write line " + first : " Write lines " + first + "-" + last) + " as:\n"
                   + String.join("\n", written);
        }

        /** " Write lines 52-53 as:" and the key at the pointer with the value given; null when it is not found. */
        private String keyLines(String pointer, JsonNode value) {
            Node key = keyNode(pointer);
            int first = key != null ? line(key) - 1 : -1;
            if (first < 0 || first >= lines.length) {
                return null;
            }
            int column = indent(lines[first]);
            if (!lines[first].startsWith(scalar(key) + ":", column)) {
                return null;
            }
            List<String> written = new ArrayList<>();
            yaml(JSON.createObjectNode().set(scalar(key), value), column, written);
            return writeLines(first + 1, blockEnd(first), written);
        }

        /** Whether the lines are YAML of actions that the schema takes, each. */
        private boolean validActions(List<String> written) {
            try {
                JsonNode list = YAML.readTree(String.join("\n", written));
                if (list == null || !list.isArray() || list.isEmpty()) {
                    return false;
                }
                for (JsonNode a : list) {
                    List<Error> errors = new ArrayList<>(
                            YamlValidator.filterOneOfNoise(
                                    new ArrayList<>(schema.action().validate(a))));
                    errors.removeIf(CitrusTestChecks::convertedScalar);
                    if (!errors.isEmpty()) {
                        return false;
                    }
                }
                return true;
            } catch (RuntimeException e) {
                return false;
            }
        }

        /**
         * The 1-based last line of the block of a line: the lines below it indented more, without blank lines and
         * comments at its end.
         */
        private int blockEnd(int first) {
            int column = indent(lines[first]);
            int end = first + 1;
            int last = first + 1;
            while (end < lines.length) {
                String l = lines[end];
                if (!l.isBlank() && indent(l) <= column) {
                    break;
                }
                end++;
                if (!l.isBlank() && !l.strip().startsWith("#")) {
                    last = end;
                }
            }
            return last;
        }

        /** The YAML node of the key of the last segment of a pointer, or null. */
        private Node keyNode(String pointer) {
            Node node = root;
            Node key = null;
            for (String segment : pointer.split("/")) {
                if (segment.isEmpty()) {
                    continue;
                }
                String name = segment.replace("~1", "/").replace("~0", "~");
                key = null;
                if (node instanceof SequenceNode seq && INTEGER.matcher(name).matches()) {
                    int index = Integer.parseInt(name);
                    node = index < seq.getValue().size() ? seq.getValue().get(index) : null;
                } else if (node instanceof MappingNode map) {
                    Node value = null;
                    for (NodeTuple t : map.getValue()) {
                        if (name.equals(scalar(t.getKeyNode()))) {
                            key = t.getKeyNode();
                            value = t.getValueNode();
                        }
                    }
                    node = value;
                } else {
                    return null;
                }
                if (node == null) {
                    return null;
                }
            }
            return key;
        }

        /**
         * The keys the object takes that the schema location of an error is at (the location of the
         * additionalProperties or the type of the object): its properties and those of its branches.
         */
        private Set<String> keysAt(Error error) {
            String location = String.valueOf(error.getSchemaLocation());
            int hash = location.indexOf('#');
            String pointer = hash >= 0 ? location.substring(hash + 1) : "";
            pointer = pointer.substring(0, Math.max(0, pointer.lastIndexOf('/')));
            Set<String> answer = new LinkedHashSet<>();
            collectKeys(schema.model().at(pointer), answer, 0);
            return answer;
        }

        /** The keys a node of the schema takes: its properties and those of its references and branches. */
        private Set<String> keysOf(JsonNode node) {
            Set<String> answer = new LinkedHashSet<>();
            collectKeys(node, answer, 0);
            return answer;
        }

        /**
         * The schema of a property of a node of the schema, through its references, branches and the items of a list
         * (the methods of sendRequest are declared {} and have their schema in a branch); missing when there is none.
         */
        private JsonNode property(JsonNode node, String name) {
            return property(node, name, 0);
        }

        private JsonNode property(JsonNode node, String name, int depth) {
            if (node == null || node.isMissingNode() || depth > 6) {
                return MissingNode.getInstance();
            }
            JsonNode p = node.path("properties").path(name);
            if (!p.isMissingNode() && !p.isEmpty()) {
                return p;
            }
            List<JsonNode> more = new ArrayList<>();
            JsonNode ref = node.get("$ref");
            if (ref != null && ref.isString() && ref.asString().startsWith("#")) {
                more.add(schema.model().at(ref.asString("").substring(1)));
            }
            for (String composition : new String[] { "allOf", "anyOf", "oneOf" }) {
                node.path(composition).forEach(more::add);
            }
            if (node.has("items")) {
                more.add(node.get("items"));
            }
            for (JsonNode n : more) {
                JsonNode r = property(n, name, depth + 1);
                if (!r.isMissingNode()) {
                    return r;
                }
            }
            return p;
        }

        /** Whether the schema has the properties one under the other from the node: receiveResponse, response. */
        private boolean hasPath(JsonNode node, String... names) {
            JsonNode n = node;
            for (String name : names) {
                n = property(n, name);
                if (n.isMissingNode()) {
                    return false;
                }
            }
            return true;
        }

        /** Whether a key the http action does not take is a part of a request or its response. */
        private boolean isCallKey(String key, JsonNode http) {
            return URL_KEYS.contains(key) || METHOD_KEYS.contains(key) || FILE_KEYS.contains(key)
                    || BODY_KEYS.contains(key) || STATUS_KEYS.contains(key) || RESPONSE_BODY_KEYS.contains(key)
                    || "request".equals(key) || "response".equals(key) || new HttpCall(http).isRequestOrResponseKey(key);
        }

        /**
         * A call written as one http action, put in the two actions of a client: the request that sendRequest sends,
         * with its method, and the response that receiveResponse expects. The keys of the request and of the response
         * are the ones of the schema; the names models write for them are mapped.
         */
        private final class HttpCall {

            private final Set<String> methods = new LinkedHashSet<>();
            private final Set<String> requestKeys;
            private final Set<String> responseKeys;
            private final ObjectNode request = JSON.createObjectNode();
            private final ObjectNode response = JSON.createObjectNode();
            /** The keys as written that have no place in the two actions. */
            private final List<String> left = new ArrayList<>();
            private String client;
            private String method;
            private String description;

            HttpCall(JsonNode http) {
                JsonNode send = property(http, "sendRequest");
                // the methods are the keys of sendRequest in upper case: GET, POST...
                keysOf(send).stream().filter(k -> k.equals(k.toUpperCase(Locale.ROOT))).forEach(methods::add);
                requestKeys = methods.isEmpty() ? Set.of() : plainKeys(property(send, methods.iterator().next()));
                responseKeys = plainKeys(property(property(http, "receiveResponse"), "response"));
            }

            /**
             * The keys of a request or a response that are not of a group (advanced, schema...): a key of a model's own
             * with the name of one of those, such as type: Async, is not meant as it.
             */
            private Set<String> plainKeys(JsonNode node) {
                Set<String> answer = new LinkedHashSet<>();
                keysOf(node).stream().filter(k -> !property(node, k).has("$comment")).forEach(answer::add);
                return answer;
            }

            boolean isRequestOrResponseKey(String key) {
                return requestKeys.contains(key) || responseKeys.contains(key);
            }

            /**
             * Puts a key as written in the request or the response, or among the keys left out: side is request or
             * response for the keys of a request: or response: map, null for a key of the action.
             */
            void add(String key, JsonNode value, String side) {
                if (!place(key, value, side)) {
                    left.add(key);
                }
            }

            private boolean place(String key, JsonNode value, String side) {
                boolean forRequest = !"response".equals(side);
                if (side == null && "client".equals(key) && value.isString()) {
                    client = value.asString("").strip();
                } else if (side == null && "description".equals(key) && value.isString()) {
                    description = value.asString("");
                } else if (side == null && ("request".equals(key) || "response".equals(key)) && value.isObject()) {
                    value.properties().forEach(e -> add(e.getKey(), e.getValue(), key));
                } else if (side == null && "sendRequest".equals(key) && value.isObject() && value.size() == 1
                        && methods.contains(value.propertyNames().iterator().next())
                        && value.values().iterator().next().isObject()) {
                    method = value.propertyNames().iterator().next();
                    value.get(method).properties().forEach(e -> request.set(e.getKey(), e.getValue()));
                } else if (side == null && "receiveResponse".equals(key) && value.path("response").isObject()
                        && value.size() == 1) {
                    value.get("response").properties().forEach(e -> response.set(e.getKey(), e.getValue()));
                } else if (forRequest && URL_KEYS.contains(key) && value.isString()) {
                    Matcher m = URL.matcher(value.asString("").strip());
                    if (m.matches()) {
                        client = m.group(1);
                        if (!m.group(2).isEmpty()) {
                            request.put("path", m.group(2));
                        }
                    } else {
                        request.put("path", value.asString("").strip());
                    }
                } else if (forRequest && METHOD_KEYS.contains(key) && value.isString()) {
                    method = value.asString("").strip().toUpperCase(Locale.ROOT);
                } else if (forRequest && FILE_KEYS.contains(key) && value.isString()) {
                    request.set("body", resource(fromTest(value.asString("").strip())));
                } else if (!"request".equals(side) && STATUS_KEYS.contains(key) && value.isValueNode()) {
                    response.put("status", value.asString(""));
                } else if (side == null && RESPONSE_BODY_KEYS.contains(key) && value.isString()) {
                    response.set("body", body(value));
                } else if ("body".equals(key) || forRequest && BODY_KEYS.contains(key)) {
                    JsonNode body = body(value);
                    if (body == null) {
                        return false;
                    }
                    (forRequest ? request : response).set("body", body);
                } else if (value.isValueNode() && !value.isNull()
                        && (forRequest ? requestKeys : responseKeys).contains(key)) {
                    // contentType and path of the request, contentType of the response
                    (forRequest ? request : response).put(key, value.asString(""));
                } else {
                    return false;
                }
                return true;
            }

            /**
             * The body of a request or a response: the name of a file as a resource to load, other text as data, or a
             * map of one of data, resource or script.
             */
            private JsonNode body(JsonNode value) {
                String file = value.isString() ? bodyFile(value.asString()) : null;
                if (file != null) {
                    return resource(file);
                }
                if (value.isValueNode() && !value.isNull()) {
                    return JSON.createObjectNode().put("data", value.asString(""));
                }
                return value.isObject() && value.size() == 1
                        && (value.has("data") || value.has("resource") || value.has("script")) ? value : null;
            }

            /**
             * The action that sends the request, and the one that receives the response when a part of it is given;
             * null without a client, or with a method the schema does not have.
             */
            List<JsonNode> actions() {
                String m = method != null ? method : request.has("body") ? "POST" : "GET";
                if (client == null || client.isBlank() || !methods.contains(m)) {
                    return null;
                }
                List<JsonNode> answer = new ArrayList<>();
                ObjectNode send = JSON.createObjectNode();
                send.set(m, ordered(request, "path"));
                answer.add(http("sendRequest", send));
                if (description != null) {
                    ((ObjectNode) answer.get(0).get("http")).put("description", description);
                }
                if (!response.isEmpty()) {
                    ObjectNode receive = JSON.createObjectNode();
                    receive.set("response", ordered(response, "status"));
                    answer.add(http("receiveResponse", receive));
                }
                return answer;
            }

            private ObjectNode http(String key, ObjectNode value) {
                ObjectNode http = JSON.createObjectNode().put("client", client);
                http.set(key, value);
                ObjectNode action = JSON.createObjectNode();
                action.set("http", http);
                return action;
            }

            /** The keys with the given one first and the body last, as the tests of the examples write them. */
            private static ObjectNode ordered(ObjectNode node, String first) {
                ObjectNode answer = JSON.createObjectNode();
                if (node.has(first)) {
                    answer.set(first, node.get(first));
                }
                node.properties().forEach(e -> {
                    if (!first.equals(e.getKey()) && !"body".equals(e.getKey())) {
                        answer.set(e.getKey(), e.getValue());
                    }
                });
                if (node.has("body")) {
                    answer.set("body", node.get("body"));
                }
                return answer;
            }
        }

        private void collectKeys(JsonNode node, Set<String> answer, int depth) {
            if (node == null || node.isMissingNode() || depth > 4) {
                return;
            }
            node.path("properties").propertyNames().forEach(answer::add);
            JsonNode ref = node.get("$ref");
            if (ref != null && ref.isString() && ref.asString().startsWith("#")) {
                collectKeys(schema.model().at(ref.asString("").substring(1)), answer, depth + 1);
            }
            for (String composition : new String[] { "allOf", "anyOf", "oneOf" }) {
                for (JsonNode entry : node.path(composition)) {
                    if (!entry.has("not")) {
                        collectKeys(entry, answer, depth + 1);
                    }
                }
            }
        }

        /**
         * The keys from the action down to the node, such as http.sendRequest.POST.body, or from the top of the test
         * for a node that is in no action (variables); empty for the test itself.
         */
        private String where(String pointer) {
            String base = "";
            for (String item : items.keySet()) {
                if ((pointer.equals(item) || pointer.startsWith(item + "/")) && item.length() > base.length()) {
                    base = item;
                }
            }
            StringJoiner sj = new StringJoiner(".");
            for (String segment : pointer.substring(base.length()).split("/")) {
                if (!segment.isEmpty() && !INTEGER.matcher(segment).matches()) {
                    sj.add(segment.replace("~1", "/").replace("~0", "~"));
                }
            }
            return sj.toString();
        }

        private void add(int line, String text) {
            problems.add(new Problem(line, text));
        }
    }

    /** The last key of a path such as http.sendRequest.POST, or what the test itself is called. */
    private static String name(String what) {
        return what.isEmpty() ? "a Citrus test" : what.substring(what.lastIndexOf('.') + 1);
    }

    /** Whether the keys an object takes are the ones of a message body: data, resource and script. */
    private static boolean isBody(Set<String> keys) {
        return keys.contains("data") && keys.contains("resource");
    }

    /** Whether the node at the pointer is in a message the test receives, such as the response of an http request. */
    private static boolean isReceived(String pointer) {
        return List.of(pointer.split("/")).stream()
                .anyMatch(s -> "receiveResponse".equals(s) || "receiveRequest".equals(s) || "receive".equals(s));
    }

    /** The pointer of the node that holds the node at the pointer. */
    private static String parent(String pointer) {
        return pointer.substring(0, Math.max(0, pointer.lastIndexOf('/')));
    }

    /** The fields of a JSON object with a text, number or boolean value, by name; empty for any other text. */
    private static Map<String, String> jsonFields(String text) {
        Map<String, String> answer = new LinkedHashMap<>();
        try {
            JsonNode json = text != null && text.strip().startsWith("{") ? JSON.readTree(text) : null;
            if (json != null && json.isObject()) {
                json.properties().forEach(e -> {
                    if (e.getValue().isValueNode() && !e.getValue().isNull() && e.getKey().matches("[A-Za-z_]\\w*")) {
                        answer.put(e.getKey(), e.getValue().asString(""));
                    }
                });
            }
        } catch (JacksonException e) {
            // not JSON: no fields
        }
        return answer;
    }

    /** The actions that check nothing: they write to the test log, wait, set variables or start a container. */
    private static final Set<String> SILENT_ACTIONS = Set.of(
            "echo", "print", "sleep", "delay", "createVariables", "traceVariables", "testcontainers", "send", "purge",
            "stopTime", "stopTimer", "load");
    /** The containers that only group actions; the others (assert, waitFor...) check something of their own. */
    private static final Set<String> GROUPING_CONTAINERS = Set.of(
            "sequential", "parallel", "async", "repeat", "repeatOnError", "iterate", "conditional", "doFinally",
            "catch");

    /**
     * What is said of a test that checks nothing: all its actions write to the log, wait, start something or send, so
     * it passes whatever the integration does (an echo-only test a local model wrote passed, CAMEL-27521). Empty for a
     * test with an action that checks a result, or one that cannot be read.
     */
    static String checksNothingNote(String content) {
        TestSchema s = schema();
        JsonNode tree;
        try {
            tree = s.model() != null && content != null && !content.isBlank() ? YAML.readTree(content) : null;
        } catch (JacksonException e) {
            tree = null;
        }
        if (tree == null || !tree.isObject() || !tree.path("actions").isArray() || tree.path("actions").isEmpty()) {
            return "";
        }
        for (List<String> path : s.lists()) {
            if (checksSomething(s, tree, path, 0)) {
                return "";
            }
        }
        String cli = s.model().at("/definitions/TestActions/properties/camel/properties/cli").isMissingNode()
                ? "jbang" : "cli";
        return "The test checks nothing: its actions only write to the log, wait, start or send, so it passes whatever"
               + " the integration does. Add an action that checks a result, such as camel: {" + cli + ": {verify:"
               + " {integration: \"<name>\", logMessage: \"...\"}}} (a line the integration logs), receive: (a"
               + " message the integration sends) or http: receiveResponse: (the answer to a call)";
    }

    /** Whether an action of the lists the path leads to checks a result, also in a container. */
    private static boolean checksSomething(TestSchema s, JsonNode node, List<String> path, int index) {
        if (index == path.size()) {
            if (!node.isObject()) {
                return false;
            }
            for (Map.Entry<String, JsonNode> e : node.properties()) {
                String name = e.getKey();
                JsonNode value = e.getValue();
                List<List<String>> nested = s.nested().get(name);
                if (nested != null && !GROUPING_CONTAINERS.contains(name)) {
                    return true;
                } else if (nested != null) {
                    for (List<String> p : nested) {
                        if (checksSomething(s, value, p, 0)) {
                            return true;
                        }
                    }
                } else if (!silent(name, value)) {
                    return true;
                }
            }
            return false;
        }
        String key = path.get(index);
        if ("[]".equals(key)) {
            for (JsonNode item : node) {
                if (checksSomething(s, item, path, index + 1)) {
                    return true;
                }
            }
            return false;
        }
        return node.has(key) && checksSomething(s, node.get(key), path, index + 1);
    }

    /** Whether an action checks nothing: a silent one, a camel run, stop or infra, or an http request alone. */
    private static boolean silent(String name, JsonNode value) {
        if (SILENT_ACTIONS.contains(name)) {
            return true;
        }
        if ("camel".equals(name)) {
            for (Map.Entry<String, JsonNode> e : value.properties()) {
                boolean cli = "cli".equals(e.getKey()) || "jbang".equals(e.getKey());
                if (!cli && !"infra".equals(e.getKey())) {
                    return false;
                }
                for (String op : e.getValue().propertyNames()) {
                    if (!"run".equals(op) && !"stop".equals(op)) {
                        return false;
                    }
                }
            }
            return true;
        }
        if ("http".equals(name)) {
            return !value.has("receiveResponse") && !value.has("receiveRequest");
        }
        return false;
    }

    /**
     * What is said of a test that does not start an integration: camel test run runs only the test. The action that
     * starts it, with the route file of the project when there is one, and the name the checks of the test give the
     * integration (no test a local model wrote for test-citrus-orders step 1 started the integration). Empty when the
     * test starts one, or neither calls one (an action other than echo, sleep, a container...) nor has a route file of
     * the project to start.
     * <p>
     * CAMEL-27520: the route file is any YAML route beside the test or in the project, such as the
     * kafka-sink-route.yaml of a Kamelet test, with the name of the test first; and a test below src/test/resources,
     * which a Maven project loads from the classpath (packageScan), names its files from the root of the resources
     * (kafka/kafka-sink-route.yaml), not from the test.
     *
     * @param content the test
     * @param dir     the project directory, or null
     * @param file    the test file, relative to the directory
     */
    static String startNote(String content, Path dir, String file) {
        TestSchema s = schema();
        JsonNode tree;
        try {
            tree = s.model() != null && content != null && !content.isBlank() ? YAML.readTree(content) : null;
        } catch (JacksonException e) {
            tree = null;
        }
        if (tree == null || !tree.isObject()) {
            return "";
        }
        String cli = s.model().at("/definitions/TestActions/properties/camel/properties/cli").isMissingNode()
                ? "jbang" : "cli";
        List<JsonNode> camel = tree.findValues("camel");
        if (camel.stream().anyMatch(c -> c.path("cli").has("run") || c.path("jbang").has("run"))) {
            return "";
        }
        String name = camel.stream().map(c -> c.path(cli).path("verify").path("integration"))
                .filter(JsonNode::isString).map(JsonNode::asString).findFirst().orElse(null);
        boolean calls = name != null || !tree.findValues("http").isEmpty() || callsSomething(tree.path("actions"), s.actions());
        Path project = dir != null ? dir.toAbsolutePath().normalize() : null;
        Path test = project != null && file != null ? project.resolve(file).normalize() : null;
        Path testDir = test != null ? test.getParent() : null;
        List<Path> routes = testDir != null ? routeFiles(test, project) : List.of();
        if (!calls && routes.isEmpty()) {
            return "";
        }
        String start = (calls
                ? "The test calls the integration but does not start it"
                : "The test does not start the integration of the project")
                       + ", and camel test run runs only the test: start it with the first action of the test (or have it"
                       + " running when the test runs)";
        if (routes.isEmpty()) {
            String example = name != null ? name : "my-app";
            return start + ", such as - camel: {" + cli + ": {run: {integration: {name: " + example + ", file: ../"
                   + example + ".camel.yaml}}}} for the route file " + example + ".camel.yaml in the directory above the"
                   + " test (a file is relative to the test)";
        }
        // the files as Citrus finds them: from the root of the resources for a test loaded from the classpath, else
        // from the test
        Path resources = resourcesRoot(testDir);
        Path base = resources != null ? resources : testDir;
        Path route = routes.get(0);
        String routeName = route.getFileName().toString().replaceFirst("(\\.camel)?\\.ya?ml$", "");
        ObjectNode integration = JSON.createObjectNode();
        integration.put("name", name != null ? name : routeName);
        integration.put("file", relative(base, route));
        Path properties = route.getParent().resolve("application.properties");
        if (!Files.isRegularFile(properties)) {
            properties = project.resolve("application.properties");
        }
        if (Files.isRegularFile(properties)) {
            integration.set("systemProperties", JSON.createObjectNode().put("file", relative(base, properties)));
        }
        ObjectNode run = JSON.createObjectNode();
        run.set("integration", integration);
        ObjectNode action = JSON.createObjectNode();
        action.set("camel", JSON.createObjectNode().set(cli, JSON.createObjectNode().set("run", run)));
        List<Error> errors = new ArrayList<>(YamlValidator.filterOneOfNoise(new ArrayList<>(s.action().validate(action))));
        if (!errors.isEmpty()) {
            return "";
        }
        List<String> lines = new ArrayList<>();
        yaml(action, 4, lines);
        lines.set(0, "  - " + lines.get(0).substring(4));
        String where = resources != null
                ? " (a file is relative to " + relative(project, resources) + ", as the test is loaded from the classpath)"
                : "";
        String others = routes.size() > 1
                ? " The project has other route files too: "
                  + String.join(", ", routes.subList(1, routes.size()).stream().map(r -> relative(base, r)).toList())
                  + "; start the one the test is for."
                : "";
        return start + where + ":\n" + String.join("\n", lines) + (others.isEmpty() ? "" : "\n" + others.strip());
    }

    /**
     * What is said of a test that starts a service of camel infra on its fixed ports (fixedPort: true, or a port) while
     * camel infra run runs that service on this machine already, or nothing. Both use the same container name (such as
     * camel-kafka) and the same ports, so camel test run fails here at camel: infra: run with a Docker conflict. The
     * Citrus Kafka example starts Kafka this way, and two q4v runs of kafka-orders step 4 copied it while camel infra
     * run kafka was running: "Conflict. The container name "/camel-kafka" is already in use". The test is right on a
     * machine without that service, so this is a note, not a problem.
     */
    static String infraRunningNote(String content) {
        return infraRunningNote(content, InfraBaseCommand.runningServiceNames());
    }

    static String infraRunningNote(String content, Set<String> running) {
        if (running.isEmpty() || content == null || content.isBlank()) {
            return "";
        }
        JsonNode tree;
        try {
            tree = YAML.readTree(content);
        } catch (JacksonException e) {
            return "";
        }
        if (tree == null || !tree.isObject()) {
            return "";
        }
        List<String> notes = new ArrayList<>();
        for (JsonNode camel : tree.findValues("camel")) {
            JsonNode run = camel.path("infra").path("run");
            String service = run.path("service").asString("");
            if (service.isBlank() || service.contains("${")) {
                continue;
            }
            String implementation = run.path("implementation").asString("");
            String full = implementation.isBlank() ? service : service + "-" + implementation;
            boolean fixed = run.path("fixedPort").asBoolean(false) || run.path("port").asInt(0) > 0;
            if (!fixed || !(running.contains(full) || implementation.isBlank() && running.contains(service))) {
                continue;
            }
            String how = run.path("fixedPort").asBoolean(false) ? "fixedPort: true" : "a fixed port";
            notes.add("camel infra run " + service + " is running on this machine already, and this test starts "
                      + service + " too, with " + how + ". Both use the container name camel-" + full + " and the same"
                      + " ports, so camel test run fails here at camel: infra: run (Docker: Conflict. The container"
                      + " name \"/camel-" + full + "\" is already in use). To run the test here, use the running "
                      + service + " and leave out the camel: infra: run action, or stop it first with camel infra stop "
                      + service + ".");
        }
        return String.join("\n", notes.stream().distinct().toList());
    }

    /** The actions that call no integration: they write to the test log, wait, set variables or start a container. */
    private static final Set<String> LOCAL_ACTIONS = Set.of(
            "echo", "print", "sleep", "delay", "createVariables", "fail", "testcontainers", "traceVariables");

    /**
     * Whether one of the actions calls something: a Citrus test action other than the local ones, also a container. An
     * action Citrus does not have is a problem of its own.
     */
    private static boolean callsSomething(JsonNode actions, Set<String> known) {
        if (!actions.isArray()) {
            return false;
        }
        for (JsonNode item : actions) {
            for (String key : item.propertyNames()) {
                JsonNode value = item.get(key);
                if (LOCAL_ACTIONS.contains(key) || !known.contains(key)) {
                    continue;
                }
                // a Camel infra service is a container of the test
                if ("camel".equals(key) && value.isObject() && value.size() == 1 && value.has("infra")) {
                    continue;
                }
                return true;
            }
        }
        return false;
    }

    /**
     * The route files of the integration a test is for: the YAML routes beside the test and in the project directory,
     * the one named as the test first (kafka-sink-route.yaml for kafka-sink-route.citrus.it.yaml).
     */
    static List<Path> routeFiles(Path test, Path project) {
        Set<Path> found = new LinkedHashSet<>();
        for (Path folder : List.of(test.getParent(), project)) {
            if (folder == null || !Files.isDirectory(folder)) {
                continue;
            }
            try (Stream<Path> files = Files.list(folder)) {
                files.filter(CitrusTestChecks::isYamlRoute).map(Path::normalize).sorted().forEach(found::add);
            } catch (IOException e) {
                // a folder that cannot be read has none
            }
        }
        String testName = test.getFileName().toString().replaceFirst("\\.citrus([.-][^/\\\\]+)?\\.ya?ml$", "");
        List<Path> answer = new ArrayList<>(found);
        answer.sort(Comparator.comparing(
                (Path p) -> !p.getFileName().toString().replaceFirst("(\\.camel)?\\.ya?ml$", "").equals(testName)));
        return answer;
    }

    /** The top-level keys of a YAML route file: a list of these. */
    private static final Set<String> ROUTE_KEYS = Set.of(
            "from", "route", "rest", "routeConfiguration", "routeTemplate", "templatedRoute", "beans", "errorHandler",
            "onException", "intercept", "interceptFrom", "interceptSendToEndpoint", "onCompletion");

    /** Whether the file is a YAML route: a *.camel.yaml, or a YAML list of route entries, not a test or a Kamelet. */
    private static boolean isYamlRoute(Path file) {
        String name = file.getFileName().toString().toLowerCase(Locale.ROOT);
        if (!Files.isRegularFile(file) || !name.matches(".+\\.ya?ml") || SourceValidator.isCitrusTest(name)
                || name.matches(".+\\.kamelet\\.ya?ml")) {
            return false;
        }
        if (name.matches(".+\\.camel\\.ya?ml")) {
            return true;
        }
        try {
            JsonNode tree = YAML.readTree(Files.readString(file));
            return tree != null && tree.isArray() && !tree.isEmpty() && tree.get(0).isObject()
                    && tree.get(0).propertyNames().stream().anyMatch(ROUTE_KEYS::contains);
        } catch (IOException | RuntimeException e) {
            return false;
        }
    }

    /**
     * The root of the resources a test below src/test/resources (or src/main/resources) is in: a Maven project loads
     * such a test from the classpath (packageScan), and Citrus reads its files from there. Null for any other test,
     * which camel test run reads its files relative to.
     */
    static Path resourcesRoot(Path testDir) {
        for (Path p = testDir; p != null && p.getParent() != null && p.getParent().getParent() != null; p = p.getParent()) {
            Path kind = p.getParent();
            if ("resources".equals(String.valueOf(p.getFileName()))
                    && ("test".equals(String.valueOf(kind.getFileName())) || "main".equals(String.valueOf(kind.getFileName())))
                    && "src".equals(String.valueOf(kind.getParent().getFileName()))) {
                return p;
            }
        }
        return null;
    }

    private static String relative(Path base, Path file) {
        return base.relativize(file).toString().replace('\\', '/');
    }

    /**
     * A node of the schema's shape as YAML lines in block style at the indentation given: a text value quoted, a text
     * of several lines as a block, an empty map as {}.
     */
    static void yaml(JsonNode node, int indent, List<String> out) {
        String pad = " ".repeat(indent);
        node.properties().forEach(e -> {
            JsonNode v = e.getValue();
            if (v.isObject() && !v.isEmpty()) {
                out.add(pad + e.getKey() + ":");
                yaml(v, indent + 2, out);
            } else if (v.isObject()) {
                out.add(pad + e.getKey() + ": {}");
            } else if (v.isArray()) {
                out.add(pad + e.getKey() + ":");
                for (JsonNode item : v) {
                    List<String> one = new ArrayList<>();
                    yaml(item, indent + 4, one);
                    if (!one.isEmpty()) {
                        one.set(0, pad + "  - " + one.get(0).substring(indent + 4));
                        out.addAll(one);
                    }
                }
            } else if (v.asString("").contains("\n")) {
                String text = v.asString("");
                boolean newline = text.endsWith("\n");
                out.add(pad + e.getKey() + ": " + (newline ? "|" : "|-"));
                for (String l : (newline ? text.substring(0, text.length() - 1) : text).split("\n", -1)) {
                    out.add(l.isEmpty() ? "" : pad + "  " + l);
                }
            } else {
                out.add(pad + e.getKey() + ": " + quoted(v.asString("")));
            }
        });
    }

    /**
     * A text as a YAML value in quotes: double quotes, or single quotes when it holds a double quote or a backslash.
     */
    static String quoted(String text) {
        return text.contains("\"") || text.contains("\\")
                ? "'" + text.replace("'", "''") + "'"
                : "\"" + text + "\"";
    }

    private static int indent(String line) {
        int i = 0;
        while (i < line.length() && line.charAt(i) == ' ') {
            i++;
        }
        return i;
    }

    private static boolean isComposition(Error e) {
        return "oneOf".equals(e.getKeyword()) || "anyOf".equals(e.getKeyword());
    }

    /** Whether the schema of an error is in a branch of the schema of another error (both of the keyword type). */
    private static boolean isBranchOf(Error branch, Error outer) {
        String b = String.valueOf(branch.getSchemaLocation());
        String o = String.valueOf(outer.getSchemaLocation());
        String base = o.endsWith("/type") ? o.substring(0, o.length() - "/type".length()) : o;
        return b.length() > o.length() && b.startsWith(base + "/");
    }

    /** The instance location of an error as a pointer, "" for the root. */
    private static String location(Error e) {
        String at = e.getInstanceLocation() != null ? e.getInstanceLocation().toString() : "";
        return "/".equals(at) ? "" : at;
    }

    private static String escape(String key) {
        return key.replace("~", "~0").replace("/", "~1");
    }

    /**
     * The name of an integration without the extensions of a route file: kafka-orders for kafka-orders.camel.yaml,
     * kafka-orders.camel and kafka-orders.
     */
    static String baseName(String name) {
        return name.replaceFirst("\\.(ya?ml|xml|java|groovy|js|kts)$", "").replaceFirst("\\.camel$", "");
    }

    private static String scalar(Node node) {
        return node instanceof ScalarNode s ? s.getValue() : null;
    }

    private static int line(Node node) {
        return node.getStartMark().map(mark -> mark.getLine() + 1).orElse(0);
    }

    /** assert-log and assert_log as assertLog. */
    private static String camelCase(String name) {
        StringBuilder sb = new StringBuilder();
        boolean upper = false;
        for (char ch : name.toCharArray()) {
            if (ch == '-' || ch == '_') {
                upper = sb.length() > 0;
            } else {
                sb.append(upper ? Character.toUpperCase(ch) : ch);
                upper = false;
            }
        }
        return sb.toString();
    }

    /** The words of a name in lower case: assertLog, assert-log and assert_log are assert and log. */
    private static List<String> camelCaseWords(String name) {
        return List.of(camelCase(name).split("(?<=[a-z0-9])(?=[A-Z])")).stream()
                .map(w -> w.toLowerCase(Locale.ROOT)).toList();
    }

    /** a, b and c. */
    private static String and(List<String> words) {
        if (words.size() <= 1) {
            return String.join("", words);
        }
        return String.join(", ", words.subList(0, words.size() - 1)) + " and " + words.get(words.size() - 1);
    }
}
