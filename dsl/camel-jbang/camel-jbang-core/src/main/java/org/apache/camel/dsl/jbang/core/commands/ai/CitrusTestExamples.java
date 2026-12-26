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
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import org.apache.camel.util.json.JsonArray;
import org.apache.camel.util.json.JsonObject;

/**
 * Citrus tests that work, each with the route it tests: one of a route that serves HTTP, one of a route that logs, one
 * of a Kafka route and one of a SQL route, with Kafka and the database in a container. Each is checked by the tests of
 * this module and was run with camel test run. They are what a person or a model copies from for a test of the same
 * kind, rather than from a sample of the test DSL alone: the start of the integration, the port, the address of a
 * container and the files beside the test are where a new test goes wrong (CAMEL-27523).
 */
public final class CitrusTestExamples {

    /** An example: its kind, what it shows, and its files, relative to the project directory. */
    public record Example(String kind, String title, String description, String requires, List<String> files,
            Set<String> words) {

        /** The test of the example, test/<name>.citrus.it.yaml. */
        public String test() {
            return files.stream().filter(f -> f.endsWith(".citrus.it.yaml")).findFirst().orElseThrow();
        }

        /** The route of the example, beside the test directory. */
        public String route() {
            return files.stream().filter(f -> f.endsWith(".camel.yaml")).findFirst().orElseThrow();
        }
    }

    static final String RESOURCES = "examples/citrus/";

    private static final List<Example> EXAMPLES = List.of(
            new Example(
                    "http-server", "HTTP server",
                    "A route that serves HTTP (platform-http, rest): the test starts the integration on a port of its"
                                                  + " own, sends a request and checks the response",
                    null, List.of("orders.camel.yaml", "test/orders.citrus.it.yaml"),
                    Set.of("http", "server", "http-server", "rest", "platform-http", "web", "api")),
            new Example(
                    "log", "Log",
                    "A route that logs (timer, log): the test starts the integration and waits for a line of its log",
                    null, List.of("heartbeat.camel.yaml", "test/heartbeat.citrus.it.yaml"),
                    Set.of("log", "logs", "timer", "verify")),
            new Example(
                    "kafka", "Kafka",
                    "A route that consumes a Kafka topic: the test starts Kafka in a container (camel infra run),"
                                      + " gives its address to the integration, sends to the topic and waits for the"
                                      + " log of the route",
                    "Docker, for the Kafka container",
                    List.of("orders.camel.yaml", "test/orders.citrus.it.yaml"), Set.of("kafka")),
            new Example(
                    "sql", "SQL database",
                    "A route that reads a table (sql): the test starts PostgreSQL in a container with the table and a"
                                           + " row of init.sql, gives its address to the integration and waits for the"
                                           + " log of the route; test/jbang.properties adds the JDBC driver that runs"
                                           + " the init script to the test",
                    "Docker, for the PostgreSQL container",
                    List.of("orders.camel.yaml", "test/orders.citrus.it.yaml", "test/init.sql", "test/jbang.properties"),
                    Set.of("sql", "jdbc", "database", "db", "postgres", "postgresql")));

    /** The components of a route by which a test is of a kind; any other route is of the log kind. */
    private static final Map<String, String> KIND_OF_COMPONENT = Map.ofEntries(
            Map.entry("kafka", "kafka"),
            Map.entry("sql", "sql"),
            Map.entry("sql-stored", "sql"),
            Map.entry("jdbc", "sql"),
            Map.entry("spring-jdbc", "sql"),
            Map.entry("platform-http", "http-server"),
            Map.entry("rest", "http-server"),
            Map.entry("rest-openapi", "http-server"),
            Map.entry("jetty", "http-server"),
            Map.entry("netty-http", "http-server"),
            Map.entry("undertow", "http-server"),
            Map.entry("servlet", "http-server"),
            Map.entry("vertx-http", "http-server"));

    // the scheme of an endpoint of a route: uri: kafka:orders, from("sql:..."), <to uri="jdbc:...">, - rest:
    private static final Pattern SCHEME = Pattern.compile(
            "(?:\\buri|\\bfrom|\\bto|\\btoD|\\benrich|\\bpollEnrich|\\bwireTap)[ \\t]*[:=(][ \\t]*[\"']?([a-z][a-z0-9+-]*)(?=[:\"'?\\s)]|$)",
            Pattern.MULTILINE);
    private static final Pattern REST_DSL = Pattern.compile("(?m)^\\s*-?\\s*rest\\s*:|\\brest\\s*\\(|<rest[\\s>]");
    // the route files a test starts: camel: cli: run: integration: file: ../orders.camel.yaml
    private static final Pattern RUN_FILE = Pattern.compile(
            "\\bfile\\s*:\\s*[\"']?([^\"'\\s]+\\.(?:camel\\.yaml|ya?ml|java|xml))");
    private static final Pattern DEPENDENCY = Pattern.compile("\\{\\{dependency:([^}]+)}}");

    private CitrusTestExamples() {
    }

    /** The examples. */
    public static List<Example> examples() {
        return EXAMPLES;
    }

    /** The kinds of the examples, comma separated. */
    public static String kinds() {
        return String.join(", ", EXAMPLES.stream().map(Example::kind).toList());
    }

    /** The example of a kind, or of a word for it (http, timer, postgres), or null. */
    public static Example find(String text) {
        if (text == null || text.isBlank()) {
            return null;
        }
        String lower = text.trim().toLowerCase(Locale.ROOT);
        for (Example e : EXAMPLES) {
            if (e.kind().equals(lower) || e.words().contains(lower)) {
                return e;
            }
        }
        return null;
    }

    /** Whether the page of camel_catalog_doc name=citrus-test lists the examples: examples, example. */
    static boolean isListPage(String page) {
        String lower = page != null ? page.trim().toLowerCase(Locale.ROOT) : "";
        return lower.equals("examples") || lower.equals("example");
    }

    /** The kind a page asks for, example:kafka or examples:kafka, or null when the page is not one of an example. */
    static String pageKind(String page) {
        String lower = page != null ? page.trim().toLowerCase(Locale.ROOT) : "";
        Matcher m = Pattern.compile("^examples?\\s*[: ]\\s*(.+)$").matcher(lower);
        return m.matches() ? m.group(1).trim() : null;
    }

    /**
     * The example a sample name asks for: citrus-test kafka, citrus test:sql, or the kind alone when the kind of the
     * sample is citrus-test; null when it names none.
     */
    static Example fromSampleName(String name) {
        if (name == null) {
            return null;
        }
        List<String> words = new ArrayList<>();
        for (String w : name.toLowerCase(Locale.ROOT).split("[^a-z0-9-]+|(?<=citrus)-(?=test)")) {
            if (!w.isBlank() && !Set.of("citrus", "test", "tests", "it", "yaml", "dsl", "example", "examples",
                    "sample", "samples", "of", "a", "for", "route").contains(w)) {
                words.add(w);
            }
        }
        if (words.isEmpty()) {
            return null;
        }
        Example e = find(String.join("-", words));
        return e != null ? e : find(words.get(0));
    }

    /** Whether a sample name names a Citrus test example: citrus-test kafka, citrus test sql. */
    public static boolean isSampleName(String name) {
        return name != null && name.trim().toLowerCase(Locale.ROOT).startsWith("citrus") && fromSampleName(name) != null;
    }

    /**
     * The example of the kind of a route: by the components it uses (kafka, sql, platform-http or rest), else the one
     * of a route that logs.
     */
    public static Example pick(String routes) {
        Set<String> schemes = schemes(routes);
        for (String kind : List.of("kafka", "sql", "http-server")) {
            for (String scheme : schemes) {
                if (kind.equals(KIND_OF_COMPONENT.get(scheme))) {
                    return find(kind);
                }
            }
        }
        return find("log");
    }

    /** The components of the endpoints of route text, as their schemes. */
    static Set<String> schemes(String routes) {
        Set<String> answer = new LinkedHashSet<>();
        if (routes == null) {
            return answer;
        }
        Matcher m = SCHEME.matcher(routes);
        while (m.find()) {
            answer.add(m.group(1));
        }
        if (REST_DSL.matcher(routes).find()) {
            answer.add("rest");
        }
        return answer;
    }

    /** The files of an example, by their path from the project directory, as they are written to the project. */
    public static Map<String, String> files(Example e) {
        Map<String, String> answer = new LinkedHashMap<>();
        for (String f : e.files()) {
            answer.put(f, content(e, f));
        }
        return answer;
    }

    /** A file of an example, with the dependencies of the build filled in (the JDBC driver of the sql example). */
    static String content(Example e, String file) {
        String text;
        try (InputStream is = CitrusTestExamples.class.getResourceAsStream(RESOURCES + e.kind() + "/" + file)) {
            if (is == null) {
                throw new IllegalStateException("The example " + e.kind() + " has no file " + file);
            }
            text = new String(is.readAllBytes(), StandardCharsets.UTF_8);
        } catch (IOException ex) {
            throw new IllegalStateException("Cannot read " + file + " of the example " + e.kind(), ex);
        }
        Matcher m = DEPENDENCY.matcher(text);
        StringBuilder sb = new StringBuilder();
        while (m.find()) {
            String gav = BeanRefChecks.knownDependency(m.group(1), CitrusTestExamples.class.getClassLoader());
            if (gav == null) {
                throw new IllegalStateException("No known dependency of " + m.group(1));
            }
            m.appendReplacement(sb, Matcher.quoteReplacement(gav));
        }
        m.appendTail(sb);
        return sb.toString();
    }

    /** How to run the test of an example, from the project directory. */
    static String run(Example e) {
        return "camel test run " + e.test() + " from the project directory"
               + (e.requires() != null ? " (it needs " + e.requires() + ")" : "");
    }

    /** The page example:<kind> of camel_catalog_doc name=citrus-test: the files of the example, and how to run it. */
    public static JsonObject doc(Example e) {
        JsonObject answer = new JsonObject();
        answer.put("kind", CitrusTestDocs.NAME);
        answer.put("name", CitrusTestDocs.NAME);
        answer.put("page", "example:" + e.kind());
        answer.put("title", "Citrus test example: " + e.title());
        answer.put("description", e.description() + ". The test is checked against the test schema of Citrus "
                                  + CitrusTestChecks.version() + " and was run with camel test run.");
        JsonArray files = new JsonArray();
        files(e).forEach((path, content) -> {
            JsonObject f = new JsonObject();
            f.put("name", path);
            f.put("content", content);
            files.add(f);
        });
        answer.put("files", files);
        answer.put("placement", "the files go in the project directory by their path: the route beside test/, the"
                                + " test and the files it reads in test/ (the paths in a test are relative to the test"
                                + " file); camel test init test/" + e.test().substring("test/".length())
                                + " --example=" + e.kind() + " writes them");
        answer.put("run", run(e));
        answer.put("otherExamples", "camel_catalog_doc name=citrus-test docPage=examples lists the examples: "
                                    + kinds());
        return answer;
    }

    /** The page examples of camel_catalog_doc name=citrus-test. */
    public static JsonObject list() {
        JsonObject answer = new JsonObject();
        answer.put("kind", CitrusTestDocs.NAME);
        answer.put("name", CitrusTestDocs.NAME);
        answer.put("page", "examples");
        answer.put("title", "Citrus test examples");
        answer.put("description", "Citrus tests that work, each with the route it tests: copy the one of the kind of"
                                  + " your route. Each is checked against the test schema of Citrus "
                                  + CitrusTestChecks.version() + " and was run with camel test run.");
        JsonArray list = new JsonArray();
        for (Example e : EXAMPLES) {
            JsonObject o = new JsonObject();
            o.put("name", e.kind());
            o.put("description", e.description());
            o.put("files", new JsonArray(e.files()));
            if (e.requires() != null) {
                o.put("requires", e.requires());
            }
            list.add(o);
        }
        answer.put("examples", list);
        answer.put("exampleHint", "camel_catalog_doc name=citrus-test docPage=example:<kind> gives the files of one;"
                                  + " camel test init test/<name>.citrus.it.yaml --example=<kind> writes them");
        return answer;
    }

    /** The answer of a page example:<kind> of a kind there is no example of. */
    static JsonObject unknown(String kind) {
        JsonObject err = CatalogDocs.error("There is no Citrus test example '" + kind + "'");
        err.put("examples", new JsonArray(EXAMPLES.stream().map(Example::kind).toList()));
        err.put("hint", "camel_catalog_doc name=citrus-test docPage=example:<kind>, with a kind of the examples");
        return err;
    }

    /**
     * What a check says of a Citrus test with problems: the example of the kind of the route the test starts (by the
     * file it runs, else the route files of the project), with a space before it.
     *
     * @param content the test
     * @param dir     the project directory, or null
     * @param file    the test file, relative to the directory
     */
    static String exampleNote(String content, Path dir, String file) {
        StringBuilder routes = new StringBuilder();
        Path project = dir != null ? dir.toAbsolutePath().normalize() : null;
        Path test = project != null && file != null ? project.resolve(file).normalize() : null;
        Path testDir = test != null ? test.getParent() : null;
        List<Path> files = new ArrayList<>();
        if (testDir != null && content != null) {
            Matcher m = RUN_FILE.matcher(content);
            while (m.find()) {
                Path p = testDir.resolve(m.group(1)).normalize();
                if (Files.isRegularFile(p) && !p.equals(test)) {
                    files.add(p);
                }
            }
            if (files.isEmpty()) {
                files.addAll(CitrusTestChecks.routeFiles(test, project));
            }
        }
        for (Path p : files) {
            try {
                routes.append('\n').append(Files.readString(p));
            } catch (IOException e) {
                // the example is a pointer: the test alone picks one too
            }
        }
        Example e = files.isEmpty() ? null : pick(routes.toString());
        if ((e == null || "log".equals(e.kind())) && content != null) {
            // no route, or one of no kind: the container the test starts, or what it calls
            Example byTest = byTest(content);
            e = byTest != null ? byTest : e;
        }
        if (e == null) {
            return " Citrus tests that work, each with the route it tests (" + kinds()
                   + "): camel_catalog_doc name=citrus-test docPage=examples.";
        }
        return " A Citrus test that works for a route of this kind (" + e.title()
               + "), with the route it tests: camel_catalog_doc name=citrus-test docPage=example:" + e.kind() + ".";
    }

    /** The example of the kind of a test by its own text: the container it starts, or the HTTP requests it sends. */
    private static Example byTest(String content) {
        String lower = content.toLowerCase(Locale.ROOT);
        if (lower.contains("kafka")) {
            return find("kafka");
        }
        if (lower.contains("postgres") || lower.contains("jdbc")) {
            return find("sql");
        }
        if (Pattern.compile("(?m)^\\s*(?:-\\s*)?http\\s*:").matcher(content).find() && lower.contains("client")) {
            return find("http-server");
        }
        return null;
    }
}
