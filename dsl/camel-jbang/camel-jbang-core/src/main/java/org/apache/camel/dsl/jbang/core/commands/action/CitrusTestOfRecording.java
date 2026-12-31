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
package org.apache.camel.dsl.jbang.core.commands.action;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Stream;

import org.apache.camel.dsl.jbang.core.common.CliException;
import org.apache.camel.dsl.jbang.run.RunFiles;
import org.apache.camel.util.json.DeserializationException;
import org.apache.camel.util.json.JsonArray;
import org.apache.camel.util.json.JsonObject;
import org.apache.camel.util.json.Jsoner;

/**
 * Makes a Citrus test of a recording (CAMEL-29097): {@code camel test init --recording}. The test starts the
 * integration with the recorded answers of the external systems ({@code camel run --stub-answers}), sends each recorded
 * HTTP request, and checks the status code and the answer of the route.
 */
public final class CitrusTestOfRecording {

    // Citrus has an action for each of these
    private static final Set<String> METHODS
            = Set.of("GET", "POST", "PUT", "DELETE", "PATCH", "HEAD", "OPTIONS", "TRACE");
    // about the client that sent the recorded request
    private static final Set<String> CLIENT_HEADERS = Set.of("user-agent", "accept-language", "referer", "origin", "dnt");
    private static final Pattern HEADER_NAME = Pattern.compile("[!#$%&'*+.^_`|~0-9A-Za-z-]+");
    // a file of a recording that the test has a copy of
    private static final Pattern DATA_FILE = Pattern.compile("\\d+\\.(calls\\.json|(request|reply)\\.(json|xml|txt))");
    // ${name}, which Citrus takes for a variable of the test
    private static final Pattern VARIABLE = Pattern.compile("\\$\\{([^{}]*)}");
    private static final String IGNORE = "@ignore@";
    // longer JSON is easier to read on several lines, and a much longer body in a file of its own
    private static final int MAX_LINE = 100;
    private static final int MAX_BODY = 2000;

    private static final Set<String> SOURCES = Set.of("yaml", "yml", "xml", "java");
    private static final Pattern HTTP_SERVER = Pattern.compile("platform-http|\\brest\\b");

    /**
     * What to make a test of.
     *
     * @param folder  the folder of the recording
     * @param ignore  what is different each time: the path of a value in JSON, or header:Content-Type
     * @param name    the name of the test, such as orders for orders.citrus.it.yaml
     * @param sources the files of the integration, relative to the project directory, the route that is tested first
     * @param testDir the folder of the test, relative to the project directory
     */
    public record Options(Path folder, List<String> ignore, String name, List<String> sources, String testDir) {
    }

    /**
     * The test.
     *
     * @param files the files by their path from the folder of the test
     * @param tests how many messages it sends
     * @param notes what the user has to know, such as the messages that are left out
     */
    public record Created(Map<String, String> files, int tests, List<String> notes) {
    }

    private final Options options;
    // the values to leave out by their path, and those that no answer has
    private final Map<String, ReplyComparison> ignored = new LinkedHashMap<>();
    private final Set<String> unused = new LinkedHashSet<>();
    private final boolean ignoreContentType;
    private final Map<String, String> files = new LinkedHashMap<>();
    private final Set<String> notes = new LinkedHashSet<>();
    private final StringBuilder yaml = new StringBuilder();

    private CitrusTestOfRecording(Options options) {
        this.options = options;
        try {
            for (String ignore : options.ignore()) {
                ReplyComparison comparison = new ReplyComparison(List.of(ignore));
                if (ignore.startsWith("/")) {
                    ignored.put(ignore, comparison);
                    unused.add(ignore);
                }
            }
        } catch (IllegalArgumentException e) {
            throw CliException.usage(e.getMessage());
        }
        this.ignoreContentType = options.ignore().stream().anyMatch("header:Content-Type"::equalsIgnoreCase);
    }

    /**
     * Makes the test.
     *
     * @throws CliException when the recording has no message that a test can send
     */
    public static Created create(Options options) throws IOException {
        return new CitrusTestOfRecording(options).create();
    }

    /**
     * The files of a project that {@code camel run} starts, without the Citrus tests; the ones with an HTTP server
     * first.
     */
    public static List<String> sources(Path project) throws IOException {
        List<String> answer = new ArrayList<>();
        int servers = 0;
        try (Stream<Path> found = Files.list(project)) {
            for (Path file : found.filter(CitrusTestOfRecording::isSource).sorted().toList()) {
                String name = file.getFileName().toString();
                if (HTTP_SERVER.matcher(Files.readString(file)).find()) {
                    answer.add(servers++, name);
                } else {
                    answer.add(name);
                }
            }
        }
        return answer;
    }

    private static boolean isSource(Path file) {
        String name = file.getFileName().toString();
        return Files.isRegularFile(file) && !name.startsWith(".") && !"pom.xml".equals(name)
                && SOURCES.contains(name.substring(name.lastIndexOf('.') + 1)) && !RunFiles.isCitrusTest(file);
    }

    /** Whether a file in the folder of the data of a test is one that an earlier test of a recording left. */
    public static boolean isDataFile(String name) {
        return DATA_FILE.matcher(name).matches();
    }

    private Created create() throws IOException {
        List<Path> messages = MessageReplay.messages(options.folder());
        start();
        int tests = 0;
        int others = 0;
        for (Path message : messages) {
            String number = MessageReplay.name(message);
            TraceRecorder.Reply reply = TraceRecorder.readReply(options.folder(), number);
            TraceRecorder.Request request = TraceRecorder.readRequest(options.folder(), number);
            Map<String, String> headers = TraceRecorder.readProperties(options.folder().resolve(number + ".properties"));
            if (request == null) {
                others++;
            } else if (reply == null) {
                notes.add("Message " + number + " is left out: no answer was recorded");
            } else if (TraceRecorder.hasContentType(headers, "multipart/")) {
                notes.add("Message " + number
                          + " is left out: a multipart form is not recorded as the client sent it");
            } else if (!METHODS.contains(request.method().toUpperCase(Locale.ROOT))) {
                notes.add("Message " + number + " is left out: a test cannot send " + request.method());
            } else {
                send(number, request, headers, Files.readString(message));
                receive(number, request, reply);
                copyCalls(number);
                tests++;
            }
        }
        if (tests == 0) {
            throw CliException.usage(others > 0
                    ? "The messages of " + options.folder() + " did not come in over HTTP, and a test can only send HTTP"
                      + " requests. Replay them with camel cmd replay"
                    : "No test can be made of " + options.folder() + ": " + String.join(". ", notes));
        }
        if (others > 0) {
            notes.add(others + (others == 1 ? " message that" : " messages that") + " did not come in over HTTP, left out");
        }
        unused.forEach(i -> notes.add("--ignore=" + i + " is in none of the answers"));
        boolean calls = files.keySet().stream().anyMatch(f -> f.endsWith(".calls.json"));
        // known at the end only
        String text = yaml.toString().replace(ANSWERS, calls
                ? "--stub-answers=" + options.testDir() + "/" + options.name() : "--stub=remote")
                .replace(DELAY, calls ? "            - \"--stub-delay=none\"\n" : "");
        Map<String, String> all = new LinkedHashMap<>();
        all.put(options.name() + ".citrus.it.yaml", text);
        all.putAll(files);
        return new Created(all, tests, List.copyOf(notes));
    }

    private static final String ANSWERS = "<answers>";
    private static final String DELAY = "<delay>";

    private void start() {
        yaml.append("name: ").append(quote(options.name() + "-test")).append('\n');
        yaml.append("description: \"Sends recorded requests, and checks that the answers are as they were recorded\"\n");
        yaml.append("""
                variables:
                  # a port of its own, so the test does not fail when 8080 is in use
                  - name: "port"
                    value: "citrus:randomNumberGenerator(0, 20000, 40000)"
                actions:
                  # the stubs of the external systems give the recorded answers
                  - camel:
                      cli:
                        run:
                          integration:
                """);
        String route = options.sources().isEmpty() ? options.name() + ".camel.yaml" : options.sources().get(0);
        if (options.sources().isEmpty()) {
            notes.add("There is no route in the project folder: set the file of the integration in the test");
        }
        yaml.append("            name: ").append(quote(options.name())).append('\n');
        yaml.append("            file: ").append(quote("../" + route)).append('\n');
        yaml.append("""
                            systemProperties:
                              properties:
                                - name: "camel.server.port"
                                  value: "${port}"
                """);
        if (options.sources().size() > 1) {
            yaml.append("          resources:\n");
            options.sources().stream().skip(1)
                    .forEach(s -> yaml.append("            - ").append(quote(s)).append('\n'));
        }
        yaml.append("          args:\n            - \"").append(ANSWERS).append("\"\n").append(DELAY);
    }

    private void send(String number, TraceRecorder.Request request, Map<String, String> headers, String body)
            throws IOException {
        yaml.append("  # ").append(number).append('\n');
        yaml.append("""
                  - http:
                      client: "http://localhost:${port}"
                      sendRequest:
                """);
        yaml.append("        ").append(request.method().toUpperCase(Locale.ROOT)).append(":\n");
        yaml.append("          path: ").append(quote(HttpRoute.address(request))).append('\n');
        Map<String, String> sent = HttpRoute.requestHeaders(request, headers, body.getBytes(StandardCharsets.UTF_8),
                pathParameters(request, headers));
        String contentType = remove(sent, "Content-Type");
        if (contentType != null) {
            yaml.append("          contentType: ").append(quote(escape(contentType))).append('\n');
        }
        sent.entrySet().removeIf(h -> !HEADER_NAME.matcher(h.getKey()).matches()
                || CLIENT_HEADERS.contains(h.getKey().toLowerCase(Locale.ROOT))
                || "accept".equalsIgnoreCase(h.getKey()) && "*/*".equals(h.getValue()));
        if (!sent.isEmpty()) {
            yaml.append("          headers:\n");
            sent.forEach((name, value) -> {
                value("            ", name, value);
                if (value.contains(TraceRecorder.MASKED)) {
                    notes.add("The recording hides the value of the header " + name + ": set it in the test");
                }
            });
        }
        if (!body.isEmpty()) {
            body("          ", number + ".request", escape(body));
        }
    }

    private void receive(String number, TraceRecorder.Request request, TraceRecorder.Reply reply) throws IOException {
        boolean body = !reply.isFailed() && !"HEAD".equalsIgnoreCase(request.method());
        int code = ReplyComparison.recordedCode(reply);
        if (code == 200 && !reply.isFailed() && reply.body().isBlank()) {
            // no content, as the HTTP server says
            code = 204;
        }
        yaml.append("""
                  - http:
                      client: "http://localhost:${port}"
                      receiveResponse:
                        response:
                """);
        yaml.append("          status: ").append(code).append('\n');
        if (!body || reply.body().isBlank()) {
            return;
        }
        String contentType = ReplyComparison.header(reply.headers(), "Content-Type");
        if (contentType != null && !ignoreContentType) {
            yaml.append("          headers:\n");
            // the server can add a charset
            yaml.append("            - name: \"Content-Type\"\n              value: ")
                    .append(quote("@startsWith('" + contentType.replaceFirst("\\s*;.*", "") + "')@")).append('\n');
        }
        String text = escape(reply.body().strip());
        String type = TraceRecorder.extension(text);
        if (!"xml".equals(type)) {
            // Citrus resolves the variables of these twice
            text = escape(text);
        }
        if ("json".equals(type)) {
            text = json(text);
        }
        body("          ", number + ".reply", text);
    }

    /** The JSON with @ignore@ in the place of the values to leave out, on several lines when it is long. */
    private String json(String text) {
        Object marked;
        try {
            marked = mark("", Jsoner.deserialize(text));
        } catch (DeserializationException e) {
            // not JSON after all
            return text;
        }
        String answer = marked != null ? Jsoner.serialize(marked).replace("\\/", "/") : text;
        return answer.length() > MAX_LINE && !answer.contains("\n")
                ? Jsoner.prettyPrint(answer, 2).replace("\\/", "/").strip() : answer;
    }

    /** A copy with the values to leave out marked, or null when it has none. */
    private Object mark(String path, Object value) {
        for (Map.Entry<String, ReplyComparison> e : ignored.entrySet()) {
            if (e.getValue().isIgnored(path)) {
                unused.remove(e.getKey());
                return IGNORE;
            }
        }
        boolean marked = false;
        if (value instanceof JsonObject object) {
            JsonObject answer = new JsonObject(object);
            for (String key : object.keySet()) {
                Object child = mark(path + "/" + ReplyComparison.escape(key), object.get(key));
                if (child != null) {
                    answer.put(key, child);
                    marked = true;
                }
            }
            return marked ? answer : null;
        }
        if (value instanceof JsonArray array) {
            JsonArray answer = new JsonArray(array);
            for (int i = 0; i < array.size(); i++) {
                Object child = mark(path + "/" + i, array.get(i));
                if (child != null) {
                    answer.set(i, child);
                    marked = true;
                }
            }
            return marked ? answer : null;
        }
        return null;
    }

    private void copyCalls(String number) throws IOException {
        Path calls = options.folder().resolve(number + ".calls.json");
        if (Files.isRegularFile(calls)) {
            files.put(options.name() + "/" + calls.getFileName(), Files.readString(calls));
        }
    }

    private void body(String indent, String file, String body) {
        yaml.append(indent).append("body:\n");
        if (body.length() > MAX_BODY) {
            String path = options.name() + "/" + file + "." + TraceRecorder.extension(body);
            files.put(path, body);
            yaml.append(indent).append("  resource:\n");
            yaml.append(indent).append("    file: ").append(quote(path)).append('\n');
        } else if (isBlock(body)) {
            // as it is, on lines of its own
            yaml.append(indent).append("  data: |-\n");
            body.lines().forEach(l -> yaml.append(l.isEmpty() ? "" : indent + "    " + l).append('\n'));
        } else {
            yaml.append(indent).append("  data: ").append(quote(body)).append('\n');
        }
    }

    /** Whether a block of YAML gives back the same text: several lines, and no spaces that it would take away. */
    private static boolean isBlock(String body) {
        return body.contains("\n") && !Character.isWhitespace(body.charAt(0)) && !body.endsWith("\n")
                && body.chars().allMatch(c -> c == '\n' || c == '\t' || c >= ' ' && c != 0x7f && c != 0x85
                        && c != 0x2028 && c != 0x2029);
    }

    private void value(String indent, String name, String value) {
        yaml.append(indent).append("- name: ").append(quote(name)).append('\n');
        yaml.append(indent).append("  value: ").append(quote(escape(value))).append('\n');
    }

    /** The headers the server made of the path, as in /orders/{id}: those with the value of a part of the path. */
    private static Collection<String> pathParameters(TraceRecorder.Request request, Map<String, String> headers) {
        List<String> parts = Stream.of(request.path().split("/")).filter(s -> !s.isEmpty()).map(HttpRoute::decode).toList();
        return headers.entrySet().stream().filter(h -> parts.contains(h.getValue())).map(Map.Entry::getKey).toList();
    }

    private static String remove(Map<String, String> headers, String name) {
        for (String key : headers.keySet()) {
            if (name.equalsIgnoreCase(key)) {
                return headers.remove(key);
            }
        }
        return null;
    }

    /** The text with each ${name} as ${//name//}, of which Citrus makes ${name} again. */
    private static String escape(String text) {
        return VARIABLE.matcher(text).replaceAll(m -> Matcher.quoteReplacement("${//" + m.group(1) + "//}"));
    }

    /** A text in quotes: JSON with many double quotes reads better in single quotes. */
    private static String quote(String text) {
        boolean plain = text.chars().allMatch(c -> c >= ' ' && c < 0x7f || c >= 0xa0 && c < 0x2028);
        if (plain && text.contains("\"")) {
            return "'" + text.replace("'", "''") + "'";
        }
        // a JSON text is one in YAML as well
        return Jsoner.serialize(text).replace("\\/", "/");
    }
}
