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
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.function.Function;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Stream;

import org.apache.camel.catalog.CamelCatalog;
import org.apache.camel.catalog.DefaultCamelCatalog;
import org.apache.camel.dsl.yaml.validator.DocBlocks;
import org.apache.camel.util.json.JsonArray;
import org.apache.camel.util.json.JsonObject;
import org.apache.camel.util.json.Jsoner;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

/**
 * The examples of the documentation that no other test reads, in the pages of the source tree: the endpoints and the
 * Simple expressions of the Java and XML tabs, the {@code camel.*} properties, the commands of the Camel CLI and the
 * YAML of the user manual. They are checked as {@link CatalogDocExamplesTest} checks the YAML of the catalog pages: an
 * option that does not exist, a Simple function that is misspelled or a CLI option that was renamed fails the build
 * here instead of at the reader.
 * <p/>
 * A block that shows what to avoid, or that only the runtime can judge, carries {@value #SKIP_MARKER} on a line before
 * it. The upgrade and migration guides show older releases and are left out.
 */
class DocPagesExamplesTest {

    static final String SKIP_MARKER = "// doc-examples: skip";

    private static final Path MANUAL = Path.of("docs", "user-manual", "modules", "ROOT", "pages");
    private static final Pattern BLOCK = Pattern.compile(
            "^\\[source,\\s*(?<kind>java|xml|properties|bash|shell|sh)(?=[\\],])[^\\]]*\\]\\s*\\n(?<fence>-{4,})\\n(?<code>.*?)\\n\\k<fence>(?=\\n|$)",
            Pattern.DOTALL | Pattern.MULTILINE);

    private static final String STRING = "\"((?:[^\"\\\\\\n]|\\\\.)*)\"";
    private static final Pattern JAVA_ENDPOINT = Pattern.compile(
            "(?<![\\w])(from|to|toD|wireTap|enrich|pollEnrich|interceptFrom|sendBody|requestBody)\\(\\s*" + STRING
                                                                 + "\\s*(?=[,)])");
    private static final Pattern XML_ENDPOINT
            = Pattern.compile("<(?:\\w+:)?(from|to|toD|wireTap)\\s[^>]*?\\buri=\"([^\"]*)\"", Pattern.DOTALL);
    private static final Pattern JAVA_SIMPLE = Pattern.compile("(?<![\\w.])simple\\(\\s*" + STRING + "\\s*[,)]");
    private static final Pattern XML_SIMPLE = Pattern.compile("<simple(?:\\s[^>/]*)?>(.*?)</simple>", Pattern.DOTALL);

    /** Pages whose endpoints the component metadata cannot describe, as in {@link CatalogDocExamplesTest}. */
    private static final Set<String> PAGES_SKIPPED = Set.of("olingo2-component.adoc", "olingo4-component.adoc");

    /**
     * What the catalog cannot know, by page and a text in it: a function registered by the example itself, the wss://
     * address of the websocket component, the nested SSL options that only Camel Spring Boot has, and the commands that
     * are in the launcher and not in the metadata of the commands.
     */
    private static final Map<String, List<String>> TEXTS_SKIPPED = Map.of(
            "simple-advanced.adoc", List.of("${cleanUp(", "${foo}"),
            "vertx-websocket-component.adoc", List.of("wss://example.com"),
            "camel-configuration-utilities.adoc",
            List.of("camel.ssl.key-managers.key-store.", "camel.ssl.trust-managers.key-store."),
            "camel-jbang-launcher-install.adoc", List.of("camel self-update"),
            // an option of the Spring Boot starter only
            "google-secret-manager-component.adoc", List.of("early-resolve-properties"),
            // the expression is in a file of the reader
            "openai-component.adoc", List.of("resource:classpath:prompts/reply.txt"),
            // an argument file
            "camel-jbang-tips.adoc", List.of("camel @run.txt"));

    /** The first entry of a YAML DSL file; the other lists are steps on their own, or the YAML of another tool. */
    private static final Pattern YAML_ROOT = Pattern.compile(
            "\\A(?:\\s*#.*\\n|\\s*\\n)*- (route|from|beans|rest|restConfiguration|routeConfiguration|routeTemplate|templatedRoute"
                                                             + "|onException|errorHandler|intercept\\w*|onCompletion|dataFormats):");

    private static CamelCatalog catalog;
    private static Path root;
    private static Map<String, String> pages;

    private record Examples(int count, List<String> failures) {
    }

    /** One example: the language of the block and its text. */
    private record Example(String kind, String code) {
    }

    @BeforeAll
    static void setup() throws Exception {
        catalog = new DefaultCamelCatalog(true);
        root = repositoryRoot();
        pages = root != null ? pagesOfTheSourceTree(root) : Map.of();
    }

    @Test
    void everyEndpointOfTheJavaAndXmlExamplesIsInTheCatalog() {
        assumeTrue(root != null, "the pages are only checked inside the Camel source tree");
        Examples result = check(pages, DocPagesExamplesTest::endpoints);
        assertThat(result.count()).as("endpoints found in the documentation").isGreaterThan(8000);
        assertThat(result.failures()).as("Endpoints that are not in the catalog").isEmpty();
    }

    @Test
    void everySimpleExpressionOfTheJavaAndXmlExamplesParses() {
        assumeTrue(root != null, "the pages are only checked inside the Camel source tree");
        Examples result = check(pages, DocPagesExamplesTest::simple);
        assertThat(result.count()).as("Simple expressions found in the documentation").isGreaterThan(400);
        assertThat(result.failures()).as("Simple expressions that do not parse").isEmpty();
    }

    @Test
    void everyCamelPropertyIsInTheCatalog() {
        assumeTrue(root != null, "the pages are only checked inside the Camel source tree");
        Examples result = check(pages, DocPagesExamplesTest::properties);
        assertThat(result.count()).as("camel.* properties found in the documentation").isGreaterThan(900);
        assertThat(result.failures()).as("Properties that are not in the catalog").isEmpty();
    }

    @Test
    void everyCliCommandExists() throws Exception {
        assumeTrue(root != null, "the pages are only checked inside the Camel source tree");
        Map<String, JsonObject> commands = commands(root);
        Examples result = check(pages, e -> commands(e, commands));
        assertThat(result.count()).as("commands of the CLI found in the documentation").isGreaterThan(1200);
        assertThat(result.failures()).as("Commands the CLI does not have").isEmpty();
    }

    @Test
    void everyYamlExampleOfTheUserManualPassesTheCatalogChecks() {
        assumeTrue(root != null, "the pages are only checked inside the Camel source tree");
        int count = 0;
        List<String> failures = new ArrayList<>();
        for (Map.Entry<String, String> page : pages.entrySet()) {
            if (!page.getKey().startsWith("docs/user-manual/")) {
                continue;
            }
            for (DocBlocks.Example example : DocBlocks.examplesAt(page.getValue())) {
                if (!YAML_ROOT.matcher(example.yaml()).find()) {
                    continue;
                }
                count++;
                for (String msg : SourceValidator.validateCamelYaml(example.yaml(), catalog)) {
                    failures.add(at(page.getKey(), page.getValue(), example.start()) + msg);
                }
            }
        }
        Examples result = new Examples(count, failures);
        assertThat(result.count()).as("YAML route examples of the user manual found in the documentation").isGreaterThan(100);
        assertThat(result.failures()).as("User manual examples that fail the catalog checks").isEmpty();
    }

    @Test
    void theChecksSeeWhatTheyAreFor() throws Exception {
        assumeTrue(root != null, "the commands are only known inside the Camel source tree");
        Map<String, JsonObject> commands = commands(root);

        assertThat(problems("java", "from(\"timer:a?perod=1\").to(\"log:a\");", DocPagesExamplesTest::endpoints))
                .singleElement().asString().contains("perod");
        assertThat(problems("xml", "<to uri=\"log:a?showAll=true&amp;multline=true\"/>", DocPagesExamplesTest::endpoints))
                .singleElement().asString().contains("multline");
        assertThat(problems("java", ".setBody(simple(\"${bodi}\"))", DocPagesExamplesTest::simple)).hasSize(1);
        assertThat(problems("xml", "<simple>${body} &gt; 5</simple>", DocPagesExamplesTest::simple)).isEmpty();
        assertThat(problems("properties", "camel.main.nme=a\ncamel.main.name=a", DocPagesExamplesTest::properties)).hasSize(1);
        assertThat(problems("bash", "camel run a.yaml --devv\ncamel rnu\ncamel get route --watch | grep a",
                e -> commands(e, commands))).hasSize(2);
        assertThat(BLOCK.matcher("[source,javascript]\n----\na\n----\n").find()).isFalse();
    }

    private static List<String> problems(String kind, String code, Function<Example, List<String>> checker) {
        return checker.apply(new Example(kind, code)).stream().filter(s -> !s.isEmpty()).toList();
    }

    private static Examples check(Map<String, String> pages, Function<Example, List<String>> checker) {
        int[] count = new int[1];
        List<String> failures = new ArrayList<>();
        pages.forEach((page, doc) -> {
            String file = page.substring(page.lastIndexOf('/') + 1);
            if (PAGES_SKIPPED.contains(file)) {
                return;
            }
            List<String> skipped = TEXTS_SKIPPED.getOrDefault(file, List.of());
            Matcher m = BLOCK.matcher(doc);
            while (m.find()) {
                if (doc.substring(Math.max(0, m.start() - 200), m.start()).contains(SKIP_MARKER)) {
                    continue;
                }
                for (String msg : checker.apply(new Example(m.group("kind"), m.group("code")))) {
                    if (msg.isEmpty()) {
                        count[0]++;
                    } else if (skipped.stream().noneMatch(msg::contains)) {
                        int colon = msg.indexOf(':');
                        failures.add(at(page, doc, m.start("code") + Integer.parseInt(msg.substring(0, colon)))
                                     + msg.substring(colon + 1));
                    }
                }
            }
        });
        return new Examples(count[0], failures);
    }

    /** The checkers give an empty text for each thing they looked at, and offset:message for what is wrong. */
    private static List<String> endpoints(Example example) {
        List<String> answer = new ArrayList<>();
        boolean java = "java".equals(example.kind());
        if (!java && !"xml".equals(example.kind())) {
            return answer;
        }
        Matcher m = (java ? JAVA_ENDPOINT : XML_ENDPOINT).matcher(example.code());
        while (m.find()) {
            String uri = java ? unescapeJava(m.group(2)) : unescapeXml(m.group(2));
            if (!uri.contains(":") || uri.contains("...") || uri.contains("[") || uri.startsWith("{{") || uri.startsWith("$")
                    || uri.startsWith("ref:")) {
                // a placeholder or the URI syntax
                continue;
            }
            answer.add("");
            boolean from = m.group(1).equals("from") || m.group(1).equals("pollEnrich") || m.group(1).equals("interceptFrom");
            String quoted = Jsoner.serialize(uri);
            String yaml = from
                    ? "- route:\n    from:\n      uri: " + quoted + "\n      steps:\n        - to:\n            uri: mock:a\n"
                    : "- route:\n    from:\n      uri: direct:a\n      steps:\n        - " + (uri.contains("${") ? "toD" : "to")
                      + ":\n            uri: " + quoted + "\n";
            for (String msg : SourceValidator.validateYamlEndpoints(yaml, catalog)) {
                answer.add(m.start(2) + ":" + uri + " " + msg);
            }
        }
        return answer;
    }

    private static List<String> simple(Example example) {
        List<String> answer = new ArrayList<>();
        boolean java = "java".equals(example.kind());
        if (!java && !"xml".equals(example.kind())) {
            return answer;
        }
        Matcher m = (java ? JAVA_SIMPLE : XML_SIMPLE).matcher(example.code());
        while (m.find()) {
            String text = java ? unescapeJava(m.group(1)) : unescapeXml(m.group(1));
            if (text.contains("...")) {
                continue;
            }
            answer.add("");
            ClassLoader loader = DocPagesExamplesTest.class.getClassLoader();
            // the function of a language or a component that is not on the classpath of this module cannot be judged
            var expression = catalog.validateLanguageExpression(loader, "simple", text);
            var predicate = catalog.validateLanguagePredicate(loader, "simple", text);
            String error = String.valueOf(expression.getError());
            boolean missing = error.contains("No language could be found")
                    || error.matches("(?s).*No simple-function-factory/\\S+ service could be found in the classpath.*")
                    || error.matches("(?s).*function requires camel-\\S+ on the classpath.*");
            if (!expression.isSuccess() && !predicate.isSuccess() && !missing) {
                answer.add(m.start(1) + ":" + text + " " + expression.getShortError());
            }
        }
        return answer;
    }

    private static List<String> properties(Example example) {
        List<String> answer = new ArrayList<>();
        if (!"properties".equals(example.kind())) {
            return answer;
        }
        int offset = 0;
        for (String line : example.code().split("\n", -1)) {
            String text = line.strip().replaceAll("\\s*<\\d+>$", "");
            if (text.startsWith("camel.") && text.contains("=") && !text.contains("<")) {
                answer.add("");
                String msg = SourceValidator.validatePropertyLine(text, catalog, null, true);
                if (msg != null) {
                    answer.add(offset + ":" + text + " " + msg);
                }
            }
            offset += line.length() + 1;
        }
        return answer;
    }

    private static List<String> commands(Example example, Map<String, JsonObject> commands) {
        List<String> answer = new ArrayList<>();
        if (!Set.of("bash", "shell", "sh").contains(example.kind())) {
            return answer;
        }
        int offset = 0;
        String continued = "";
        int start = 0;
        for (String line : example.code().split("\n", -1)) {
            if (continued.isEmpty()) {
                start = offset;
            }
            offset += line.length() + 1;
            if (line.endsWith("\\")) {
                continued += line.substring(0, line.length() - 1) + " ";
                continue;
            }
            String text = (continued + line).strip().replaceAll("^\\$ ", "").replaceAll("\\s+#.*$|\\s*<\\d+>$", "");
            continued = "";
            text = text.replaceAll("^jbang (?:-\\S+ )*camel@apache/camel ", "camel ");
            if (!text.startsWith("camel ") || text.contains("...")) {
                continue;
            }
            answer.add("");
            String msg = command(text, commands);
            if (msg != null) {
                answer.add(start + ":" + text + " " + msg);
            }
        }
        return answer;
    }

    /** What is wrong with the command, or null when its name and its options are known. */
    private static String command(String text, Map<String, JsonObject> commands) {
        List<String> words = new ArrayList<>();
        Matcher m = Pattern.compile("(?:[^\\s\"']|\"[^\"]*\"|'[^']*')+").matcher(text);
        while (m.find()) {
            if (m.group().matches("[|>&;]+.*|2>.*")) {
                break;
            }
            words.add(m.group());
        }
        int i = 1;
        String name = "";
        JsonObject command = null;
        while (i < words.size()) {
            JsonObject next = commands.get((name + " " + words.get(i)).strip());
            if (next == null) {
                break;
            }
            name = (name + " " + words.get(i)).strip();
            command = next;
            i++;
        }
        if (command == null) {
            return words.size() < 2 || words.get(1).startsWith("-") || words.get(1).startsWith("<")
                    || words.get(1).startsWith("[")
                            ? null : "no such command";
        }
        Set<String> names = new HashSet<>(Set.of("-h", "--help"));
        for (Object o : (JsonArray) command.getOrDefault("options", new JsonArray())) {
            names.addAll(List.of(((JsonObject) o).getString("names").split(",")));
        }
        for (; i < words.size(); i++) {
            String word = words.get(i);
            if (word.equals("--")) {
                break;
            }
            if (word.matches("--?[a-zA-Z].*")) {
                String option = word.replaceAll("=.*", "");
                if (!names.contains(option) && !names.contains(option.replaceFirst("^--no-", "--"))
                        && !names.contains(option.replaceFirst("^--", "--no-")) && !names.contains(word.substring(0, 2))) {
                    return "no option " + option + " in camel " + name;
                }
            }
        }
        return null;
    }

    /** The commands of the CLI and of its plugins by full name, from the metadata the build generates. */
    private static Map<String, JsonObject> commands(Path root) throws Exception {
        Map<String, JsonObject> answer = new HashMap<>();
        try (Stream<Path> modules = Files.list(root.resolve("dsl/camel-jbang"))) {
            for (Path module : modules.toList()) {
                Path dir = module.resolve("src/generated/resources/META-INF");
                for (String file : List.of("camel-jbang-commands-metadata.json", "camel-jbang-plugin-commands-metadata.json")) {
                    if (Files.exists(dir.resolve(file))) {
                        JsonObject json = (JsonObject) Jsoner.deserialize(Files.readString(dir.resolve(file)));
                        add(answer, (JsonArray) json.get("commands"), "");
                    }
                }
            }
        }
        return answer;
    }

    private static void add(Map<String, JsonObject> answer, JsonArray commands, String parent) {
        if (commands != null) {
            for (Object o : commands) {
                JsonObject command = (JsonObject) o;
                String name = (parent + " " + command.getString("name")).strip();
                answer.merge(name, command, (a, b) -> a);
                add(answer, (JsonArray) command.get("subcommands"), name);
            }
        }
    }

    private static String unescapeJava(String text) {
        return text.translateEscapes();
    }

    private static String unescapeXml(String text) {
        return text.replaceAll("\\s*\\n\\s*", "").replace("&lt;", "<").replace("&gt;", ">").replace("&quot;", "\"")
                .replace("&apos;", "'").replace("&amp;", "&");
    }

    private static String at(String page, String doc, int offset) {
        return page + ":" + (1 + doc.substring(0, offset).chars().filter(c -> c == '\n').count()) + " ";
    }

    private static Map<String, String> pagesOfTheSourceTree(Path root) throws IOException {
        Map<String, String> answer = new TreeMap<>();
        for (String dir : List.of("components", "core", "dsl", "docs", "catalog")) {
            try (Stream<Path> files = Files.walk(root.resolve(dir))) {
                for (Path file : files.filter(f -> f.toString().endsWith(".adoc")).toList()) {
                    String name = root.relativize(file).toString().replace('\\', '/');
                    if (!Files.isSymbolicLink(file) && !name.contains("/generated/") && !name.contains("/target/")
                            && !name.contains("archetype") && !name.contains("upgrade-guide") && !name.contains("migration")) {
                        answer.put(name, Files.readString(file));
                    }
                }
            }
        }
        return answer;
    }

    private static Path repositoryRoot() {
        Path dir = Path.of("").toAbsolutePath();
        while (dir != null && !(Files.isDirectory(dir.resolve(MANUAL)) && Files.isDirectory(dir.resolve("components")))) {
            dir = dir.getParent();
        }
        return dir;
    }
}
