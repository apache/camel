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
import java.util.stream.Stream;

import org.apache.camel.dsl.jbang.assist.ProjectRoutes;

/**
 * About an integration (CAMEL-26700): what it does at a glance and without an AI, from the analysis of its sources
 * ({@link ProjectOverview}). Its purpose in the words of its author, what comes in, its routes (a route called with
 * direct or seda under the route that calls it) and what goes out. The About screen of the TUI and {@code camel get
 * about} are built from it, so they say the same.
 */
public final class About {

    /**
     * What starts the integration.
     *
     * @param kind  the kind of entry: http, timer, rest, or for a consumer the scheme of what it consumes from
     * @param label the entry as the sources have it, such as timer:orders (period=500)
     * @param route the route it starts
     */
    public record In(String kind, String label, String route) {
    }

    /**
     * A route, in the order to show it: a route that something else in the integration calls comes after its caller,
     * one deeper.
     *
     * @param routeId the route ID (else its key in the analysis)
     * @param depth   how deep under the route that calls it (0 for a route that nothing in the integration calls)
     * @param how     call (direct: and the like, the caller waits), async (seda: and the like), or null at depth 0
     * @param from    the scheme the route consumes from
     * @param steps   the number of steps of the route
     */
    public record RouteLine(String routeId, int depth, String how, String from, int steps) {
    }

    /**
     * A system the integration talks to.
     *
     * @param category  the kind of system, as the catalog groups the component
     * @param uri       the endpoint as the sources have it
     * @param direction out, in/out for a request-reply, or {@link #POLL}
     * @param route     the route that talks to it
     */
    public record Out(String category, String uri, String direction, String route) {

        /** The route only reads from the system (pollEnrich, poll). */
        public static final String POLL = "poll";

        /** How the route uses it: from orders, or read by orders. */
        public String usedBy() {
            return usedBy(direction, route);
        }

        static String usedBy(String direction, String route) {
            return (POLL.equals(direction) ? "read by " : "from ") + route;
        }
    }

    /**
     * About an integration.
     *
     * @param purpose     what it does, in the words of its author, or null
     * @param purposeFrom where the purpose comes from, or null
     */
    public record Model(String purpose, String purposeFrom, List<In> in, List<RouteLine> routes, List<Out> out) {
    }

    /**
     * A route of the running integration.
     *
     * @param routeId its ID, the one Camel gave it (route1) when the sources give it none
     * @param source  where it was loaded from, with the line: file:Orders.java:7
     * @param from    the endpoint it consumes from
     */
    public record RunningRoute(String routeId, String source, String from) {
    }

    // the names of a README, in the order they are taken
    private static final List<String> README_NAMES = List.of("readme.md", "readme.adoc", "readme.txt", "readme");
    // shorter than this is no description (a link, a word)
    private static final int MIN_PARAGRAPH = 20;

    private About() {
    }

    /** About the integration in the directory, from the analysis of its sources. */
    public static Model of(Path dir, ProjectOverview.Overview o) {
        String[] p = purpose(dir, o);
        List<In> in = new ArrayList<>();
        for (ProjectOverview.EntryPoint e : o.entryPoints()) {
            // a consumer by the kind of system it consumes from (its scheme)
            String kind = "consumer".equals(e.kind()) && e.label().indexOf(':') > 0
                    ? e.label().substring(0, e.label().indexOf(':')) : e.kind();
            in.add(new In(kind, e.label(), e.route()));
        }

        // the routes that something else in the integration calls go under their caller
        Map<String, List<ProjectOverview.Link>> calledBy = new LinkedHashMap<>();
        Set<String> called = new LinkedHashSet<>();
        for (ProjectOverview.Link l : o.links()) {
            if (("call".equals(l.kind()) || "async".equals(l.kind())) && !l.from().equals(l.to())) {
                calledBy.computeIfAbsent(l.from(), k -> new ArrayList<>()).add(l);
                called.add(l.to());
            }
        }
        List<RouteLine> routes = new ArrayList<>();
        Set<String> shown = new LinkedHashSet<>();
        for (ProjectRoutes.Route r : o.flows()) {
            if (!called.contains(r.key())) {
                routeLines(o, r, 0, null, calledBy, shown, routes);
            }
        }
        // what is left: routes called only by routes in a cycle
        for (ProjectRoutes.Route r : o.flows()) {
            if (!shown.contains(r.key())) {
                routeLines(o, r, 0, null, calledBy, shown, routes);
            }
        }

        List<Out> out = new ArrayList<>();
        Set<String> systems = new LinkedHashSet<>();
        for (ProjectOverview.SystemUse s : o.systems()) {
            // what a route consumes comes in, unless it only reads from it on the way
            String direction = !"in".equals(s.direction()) ? s.direction() : isPolled(o, s) ? Out.POLL : null;
            if (direction != null && systems.add(s.uri() + "|" + direction)) {
                out.add(new Out(s.category(), s.uri(), direction, s.route()));
            }
        }
        return new Model(p != null ? p[0] : null, p != null ? p[1] : null, in, routes, out);
    }

    private static boolean isPolled(ProjectOverview.Overview o, ProjectOverview.SystemUse s) {
        ProjectRoutes.Route r = o.route(s.route());
        return r != null && r.from() != null && !s.uri().equals(r.from().uri());
    }

    /**
     * The model with the IDs of the running integration (CAMEL-28952). A route without an ID is named by its file and
     * line in the sources, and the runtime knows it as route1: under that name its numbers are found. The runtime has
     * where it loaded each route from, which is a line of the route but not always its first one (the from of a YAML or
     * XML route). A route the sources have once and the runtime several times (in a loop) becomes one line for each.
     */
    public static Model named(Model m, ProjectOverview.Overview o, List<RunningRoute> running) {
        Set<String> ids = new LinkedHashSet<>();
        o.flows().stream().map(ProjectRoutes.Route::id).filter(id -> id != null).forEach(ids::add);
        Map<String, List<RunningRoute>> byKey = new LinkedHashMap<>();
        for (RunningRoute r : running) {
            if (r.routeId() != null && !ids.contains(r.routeId())) {
                ProjectRoutes.Route route = routeAt(o, r.source());
                if (route != null && (route.id() == null || route.id().isBlank())) {
                    byKey.computeIfAbsent(route.key(), k -> new ArrayList<>()).add(r);
                }
            }
        }
        if (byKey.isEmpty()) {
            return m;
        }
        List<In> in = new ArrayList<>();
        for (In e : m.in()) {
            List<RunningRoute> names = byKey.getOrDefault(String.valueOf(e.route()), List.of());
            if (names.isEmpty()) {
                in.add(e);
            }
            for (RunningRoute r : names) {
                // the endpoint tells the routes of a loop apart
                String label = names.size() > 1 && r.from() != null ? AboutReport.baseUri(r.from()) : e.label();
                in.add(new In(e.kind(), label, r.routeId()));
            }
        }
        List<RouteLine> routes = new ArrayList<>();
        for (RouteLine l : m.routes()) {
            List<RunningRoute> names = byKey.getOrDefault(l.routeId(), List.of());
            if (names.isEmpty()) {
                routes.add(l);
            }
            for (RunningRoute r : names) {
                String from = names.size() > 1 && r.from() != null && r.from().indexOf(':') > 0
                        ? r.from().substring(0, r.from().indexOf(':')) : l.from();
                routes.add(new RouteLine(r.routeId(), l.depth(), l.how(), from, l.steps()));
            }
        }
        List<Out> out = new ArrayList<>();
        for (Out s : m.out()) {
            List<RunningRoute> names = byKey.getOrDefault(String.valueOf(s.route()), List.of());
            if (names.isEmpty()) {
                out.add(s);
            }
            for (RunningRoute r : names) {
                out.add(new Out(s.category(), s.uri(), s.direction(), r.routeId()));
            }
        }
        return new Model(m.purpose(), m.purposeFrom(), in, routes, out);
    }

    /** The route of the sources that has the location of the runtime (file:Orders.java:7) in it, or null. */
    private static ProjectRoutes.Route routeAt(ProjectOverview.Overview o, String source) {
        int colon = source != null ? source.lastIndexOf(':') : -1;
        if (colon <= 0 || !source.substring(colon + 1).matches("\\d{1,9}")) {
            return null;
        }
        int line = Integer.parseInt(source.substring(colon + 1));
        String path = source.substring(0, colon).replace('\\', '/');
        String file = null;
        for (ProjectRoutes.Route r : o.flows()) {
            if (r.file() == null || r.file().equals(file)) {
                continue;
            }
            // file:Orders.java, file:/work/shop/Orders.java, classpath:camel/orders.yaml of src/main/resources
            String name = r.file().replace('\\', '/');
            String bare = path.replaceFirst("^(?:file|classpath):/{0,3}", "");
            if (path.equals("file:" + name)) {
                file = r.file();
                break;
            }
            if (bare.equals(name) || bare.endsWith("/" + name) || name.endsWith("/" + bare)) {
                if (file != null) {
                    // two files it can be
                    return null;
                }
                file = r.file();
            }
        }
        ProjectRoutes.Route answer = null;
        for (ProjectRoutes.Route r : o.flows()) {
            // an operation of the REST DSL and an error handler are no routes of the runtime
            if (r.file() != null && r.file().equals(file) && r.restVerb() == null && !"errorHandler".equals(r.kind())
                    && r.line() <= line && (answer == null || r.line() > answer.line())) {
                answer = r;
            }
        }
        return answer;
    }

    private static void routeLines(
            ProjectOverview.Overview o, ProjectRoutes.Route r, int depth, String how,
            Map<String, List<ProjectOverview.Link>> calledBy, Set<String> shown, List<RouteLine> lines) {
        if (!shown.add(r.key()) || depth > 6) {
            return;
        }
        String from = r.from() != null ? r.from().scheme() : r.kind();
        lines.add(new RouteLine(r.id() != null ? r.id() : r.key(), depth, how, from, r.steps()));
        for (ProjectOverview.Link l : calledBy.getOrDefault(r.key(), List.of())) {
            ProjectRoutes.Route target = o.route(l.to());
            if (target != null) {
                routeLines(o, target, depth + 1, l.kind(), calledBy, shown, lines);
            }
        }
    }

    /**
     * What the integration does, in the words of its author: the comment at the top of a route file (the files in the
     * order of the analysis), else the first paragraph of its README, else the descriptions of the routes that
     * something outside starts, else the overview an AI wrote in its camel-summary.md. Returns the text and where it
     * comes from, or null.
     */
    public static String[] purpose(Path dir, ProjectOverview.Overview o) {
        for (String file : o.files()) {
            try {
                String text = leadingComment(file, Files.readString(dir.resolve(file), StandardCharsets.UTF_8));
                if (text != null) {
                    return new String[] { text, "from the comment at the top of " + file };
                }
            } catch (IOException e) {
                // an unreadable file has no comment
            }
        }
        Path readme = readme(dir);
        if (readme != null) {
            try {
                String text = firstParagraph(Files.readString(readme, StandardCharsets.UTF_8));
                if (text != null) {
                    return new String[] { text, "from " + readme.getFileName() };
                }
            } catch (IOException e) {
                // an unreadable README says nothing
            }
        }
        List<String> descriptions = new ArrayList<>();
        Set<String> entryRoutes = new LinkedHashSet<>();
        o.entryPoints().forEach(e -> entryRoutes.add(e.route()));
        for (ProjectRoutes.Route r : o.flows()) {
            if (r.hasDescription() && entryRoutes.contains(r.key())) {
                descriptions.add(r.description());
            }
        }
        for (ProjectRoutes.Route r : o.flows()) {
            if (r.hasDescription() && !entryRoutes.contains(r.key()) && descriptions.size() < 2) {
                descriptions.add(r.description());
            }
        }
        if (!descriptions.isEmpty()) {
            return new String[] {
                    String.join(" ", descriptions.subList(0, Math.min(2, descriptions.size()))),
                    "from the descriptions of the routes" };
        }
        IntegrationSummary.Summary summary = IntegrationSummary.read(dir);
        String overview = summary != null ? firstParagraph(summary.overview()) : null;
        if (overview != null) {
            return new String[] { overview, "from " + IntegrationSummary.FILE_NAME + " (AI-assisted)" };
        }
        return null;
    }

    /** The README of the project: README.md, README.adoc, README.txt or README, whatever their case; or null. */
    public static Path readme(Path dir) {
        if (dir == null || !Files.isDirectory(dir)) {
            return null;
        }
        try (Stream<Path> files = Files.list(dir)) {
            Map<String, Path> byName = new LinkedHashMap<>();
            files.filter(Files::isRegularFile)
                    .forEach(f -> byName.putIfAbsent(f.getFileName().toString().toLowerCase(Locale.ROOT), f));
            for (String name : README_NAMES) {
                if (byName.containsKey(name)) {
                    return byName.get(name);
                }
            }
        } catch (IOException e) {
            // no README to read
        }
        return null;
    }

    /**
     * The first paragraph of a Markdown or AsciiDoc text, as plain text: after its title, without badges, images,
     * attributes and comments, and with the markup of code, emphasis and links taken out; null when it has none.
     */
    public static String firstParagraph(String text) {
        if (text == null) {
            return null;
        }
        StringBuilder sb = new StringBuilder();
        boolean comment = false;
        for (String line : text.lines().toList()) {
            String l = line.strip();
            if (comment || l.startsWith("<!--")) {
                comment = !l.contains("-->");
                continue;
            }
            if (l.isEmpty() || l.startsWith("#") || l.startsWith("=") || l.startsWith("```") || l.startsWith("----")
                    || l.startsWith("- ") || l.startsWith("* ") || l.startsWith("|") || l.startsWith(">")) {
                if (!sb.isEmpty()) {
                    break;
                }
                continue;
            }
            if (l.startsWith("[!") || l.startsWith("[[") || l.matches("\\[[^]]*]") || l.startsWith("![")
                    || l.startsWith(":") || l.startsWith("//") || l.startsWith("image:") || l.startsWith("<")) {
                // badges, images, attributes, anchors and comments of AsciiDoc, HTML
                continue;
            }
            sb.append(l).append(' ');
        }
        String p = sb.toString()
                .replaceAll("\\[([^\\]]*)]\\([^)]*\\)", "$1") // [text](url)
                .replaceAll("(?:https?|link):[^\\s\\[]*\\[([^\\]]*)]", "$1") // link:url[text] and url[text]
                .replaceAll("[`*]+|(?<!\\w)_+|_+(?!\\w)", "")
                .replaceAll("\\s+", " ").strip();
        if (p.length() < MIN_PARAGRAPH) {
            return null;
        }
        return p.length() > 300 ? p.substring(0, 297) + "…" : p;
    }

    /**
     * The comment a file starts with: the {@code #} lines of YAML, the Javadoc or {@code //} lines before the class of
     * Java, the {@code <!-- -->} of XML before its first element. A license header is no description: the comment after
     * it is.
     */
    public static String leadingComment(String file, String content) {
        if (file == null || content == null) {
            return null;
        }
        String text = null;
        if (file.endsWith(".yaml") || file.endsWith(".yml")) {
            // the blocks of # lines before the first line that is not a comment, the license header first
            StringBuilder sb = new StringBuilder();
            for (String line : content.lines().toList()) {
                String l = line.strip();
                if (l.startsWith("#")) {
                    sb.append(l.replaceFirst("^#+\\s?", "")).append(' ');
                } else if (!l.isEmpty()) {
                    break;
                } else if (!sb.isEmpty()) {
                    if (!isLicense(sb.toString())) {
                        break;
                    }
                    sb.setLength(0);
                }
            }
            text = sb.toString();
        } else if (file.endsWith(".java")) {
            int cls = content.indexOf(" class ");
            String before = cls > 0 ? content.substring(0, cls) : content;
            int doc = before.lastIndexOf("/**");
            if (doc >= 0) {
                int end = before.indexOf("*/", doc);
                text = end > 0 ? before.substring(doc + 3, end).replaceAll("(?m)^\\s*\\*\\s?", " ") : null;
            } else {
                StringBuilder sb = new StringBuilder();
                for (String line : before.lines().toList()) {
                    String l = line.strip();
                    if (l.startsWith("//") && !l.startsWith("///") && !l.startsWith("//DEPS")
                            && !l.startsWith("//JAVA")) {
                        sb.append(l.substring(2).strip()).append(' ');
                    }
                }
                text = sb.toString();
            }
        } else if (file.endsWith(".xml")) {
            // the comments before the first element, the license header first
            int pos = 0;
            while (text == null || isLicense(text)) {
                text = null;
                while (pos < content.length() && Character.isWhitespace(content.charAt(pos))) {
                    pos++;
                }
                int end = content.startsWith("<?", pos) ? content.indexOf("?>", pos)
                        : content.startsWith("<!--", pos) ? content.indexOf("-->", pos) : -1;
                if (end < 0) {
                    break;
                }
                if (content.startsWith("<!--", pos)) {
                    text = content.substring(pos + 4, end);
                }
                pos = end + (content.startsWith("<?", pos) ? 2 : 3);
            }
        }
        if (text == null) {
            return null;
        }
        // a Javadoc tag ends the description
        int tag = text.indexOf(" @");
        if (tag > 0) {
            text = text.substring(0, tag);
        }
        text = text.replaceAll("\\s+", " ").strip();
        if (text.isEmpty() || isLicense(text)) {
            return null;
        }
        return text.length() > 300 ? text.substring(0, 297) + "…" : text;
    }

    private static boolean isLicense(String text) {
        return text.contains("Licensed to the Apache") || text.contains("SPDX-License");
    }
}
