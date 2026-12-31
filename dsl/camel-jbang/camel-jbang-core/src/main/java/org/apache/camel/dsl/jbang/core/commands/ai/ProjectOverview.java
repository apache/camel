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
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.function.Supplier;

import org.apache.camel.catalog.CamelCatalog;
import org.apache.camel.dsl.jbang.assist.ProjectConstantResolver;
import org.apache.camel.dsl.jbang.assist.ProjectRoutes;
import org.apache.camel.dsl.jbang.assist.ProjectRoutes.Endpoint;
import org.apache.camel.dsl.jbang.assist.ProjectRoutes.Route;
import org.apache.camel.dsl.jbang.assist.RestContracts;
import org.apache.camel.dsl.jbang.assist.RouteDecisions;
import org.apache.camel.dsl.yaml.validator.BodyOrigin;
import org.apache.camel.dsl.yaml.validator.EndpointRules;
import org.apache.camel.tooling.model.ComponentModel;
import org.apache.camel.util.json.JsonArray;
import org.apache.camel.util.json.JsonObject;

/**
 * A high-level overview of the integrations in a project directory, read from the route sources: which routes there
 * are, how they connect (a call over direct, a hand-off over seda, an event over a broker), which external systems they
 * use, where messages enter, and what looks wrong (a direct endpoint nobody consumes, a cycle, routes without a
 * description).
 * <p/>
 * Everything here is derived from the sources, without an AI. The explanations an AI adds on top (an overview, the
 * capabilities, descriptions of routes that have none) live in the {@link IntegrationSummary} file, marked as
 * AI-assisted.
 */
public final class ProjectOverview {

    /** The most routes an overview lists; a project with more is summarized by its groups and systems. */
    static final int MAX_ROUTES = 300;
    /** The components that hand a message to another route in memory, without waiting for it. */
    private static final Set<String> IN_MEMORY = Set.of("seda", "disruptor", "disruptor-vm");
    // a folder with one of these is an application (or a module) of its own
    private static final List<String> APPLICATION_FILES
            = List.of("application.properties", "pom.xml", "build.gradle", "build.gradle.kts");

    private ProjectOverview() {
    }

    /** Two routes connected over an endpoint one sends to and the other consumes from. */
    public record Link(String from, String to, String endpoint, String kind, boolean onError) {

        public Link(String from, String to, String endpoint, String kind) {
            this(from, to, endpoint, kind, false);
        }
    }

    /** An external system a route talks to. */
    public record SystemUse(String category, String name, String uri, String direction, String route) {
    }

    /**
     * Where messages enter the project: a schedule, an HTTP endpoint or a consumer of an external system.
     *
     * @param remote whether a remote system drives it, as the catalog says of the component (a timer or scheduler is
     *               not remote: the work starts inside the integration)
     */
    public record EntryPoint(String kind, String label, String route, boolean remote) {
    }

    /** Whether work starts inside the integration rather than from a remote system. */
    public static boolean isInternal(EntryPoint e) {
        return !e.remote();
    }

    /** Something in the structure worth a look. */
    public record Finding(String level, String kind, String message, String route) {
    }

    /**
     * The overview of a project.
     *
     * @param files       the route files read, relative to the directory
     * @param bodies      where the message body of each YAML route comes from, by the key of the route, as the body
     *                    check of camel validate reads it (CAMEL-25200)
     * @param fingerprint a hash of the route files, to tell whether a summary written earlier is still up to date
     */
    public record Overview(Path directory, List<String> files, List<Route> routes, List<Link> links,
            List<SystemUse> systems, List<EntryPoint> entryPoints, List<Finding> findings,
            Map<String, BodyOrigin> bodies, String fingerprint) {

        /**
         * The routes, templates and templated routes; REST operations are entry points and error handlers are how
         * failures travel, not routes.
         */
        public List<Route> flows() {
            return routes.stream().filter(ProjectOverview::isFlow).toList();
        }

        public Route route(String key) {
            for (Route r : routes) {
                if (r.key().equals(key)) {
                    return r;
                }
            }
            return null;
        }

        /** The routes without a description in the source, which an AI may describe. */
        public List<Route> undescribed() {
            return flows().stream().filter(r -> !r.hasDescription()).toList();
        }
    }

    /** Whether a route is a route of the project, not a REST operation or an error handler. */
    static boolean isFlow(Route r) {
        return !"rest".equals(r.kind()) && !"errorHandler".equals(r.kind());
    }

    /** Reads the route files of a directory and builds the overview. */
    public static Overview analyze(Path dir, CamelCatalog catalog) {
        Map<String, String> sources = new TreeMap<>(String.CASE_INSENSITIVE_ORDER);
        // every Java file, read only when a route refers to one of its constants
        Map<String, Supplier<String>> java = new LinkedHashMap<>();
        for (Path p : AuthoringTools.projectFiles(dir)) {
            String rel = AuthoringTools.relativePath(dir, p);
            if (IntegrationSummary.FILE_NAME.equals(rel)) {
                continue;
            }
            String type = AuthoringTools.fileType(rel);
            if ("route".equals(AuthoringTools.fileKind(p, rel, type))) {
                try {
                    sources.put(rel, Files.readString(p, StandardCharsets.UTF_8));
                } catch (IOException e) {
                    // an unreadable file is left out
                }
            }
            if (rel.endsWith(".java")) {
                java.put(rel, () -> {
                    try {
                        return Files.readString(p, StandardCharsets.UTF_8);
                    } catch (IOException e) {
                        return null;
                    }
                });
            }
        }
        return analyze(dir, sources, new ProjectConstantResolver(java, catalog), catalog);
    }

    /**
     * Builds the overview from route sources already read.
     *
     * @param sources the content of each route file by its path relative to the directory
     */
    public static Overview analyze(Path dir, Map<String, String> sources, CamelCatalog catalog) {
        Map<String, Supplier<String>> java = new LinkedHashMap<>();
        sources.forEach((file, content) -> java.put(file, () -> content));
        return analyze(dir, sources, new ProjectConstantResolver(java, catalog), catalog);
    }

    private static Overview analyze(
            Path dir, Map<String, String> sources, ProjectConstantResolver constants, CamelCatalog catalog) {
        List<Route> routes = new ArrayList<>();
        for (Map.Entry<String, String> e : sources.entrySet()) {
            routes.addAll(ProjectRoutes.parse(e.getKey(), e.getValue(), catalog, constants));
        }
        // the operations of a contract the REST DSL serves, from the contract
        routes = new ArrayList<>(RestContracts.expand(dir, routes, catalog));
        if (routes.size() > MAX_ROUTES) {
            routes = new ArrayList<>(routes.subList(0, MAX_ROUTES));
        }
        Map<String, String> applications = applications(dir, routes);
        List<Link> links = links(routes, applications, catalog);
        List<SystemUse> systems = systems(routes, catalog);
        List<EntryPoint> entryPoints = entryPoints(routes, links, catalog);
        // where the body of each YAML route comes from, as camel validate reads it (CAMEL-25200)
        Map<String, BodyOrigin> bodies = ProjectBodies.analyze(dir, sources, routes, catalog);
        List<Finding> findings
                = findings(routes, applications, links, bodies, catalog, sources.size() > 0 && routes.size() == MAX_ROUTES);
        return new Overview(
                dir, List.copyOf(sources.keySet()), List.copyOf(routes), links, systems, entryPoints,
                findings, Collections.unmodifiableMap(bodies), fingerprint(sources));
    }

    // ---- categories ----

    /**
     * What kind of system a component talks to, from its catalog labels: ai, database, messaging, file, email, apps
     * (SaaS, chat, documents), http, cloud, schedule, internal (plumbing inside Camel such as direct, seda, log, bean)
     * or other.
     */
    public static String category(String scheme, CamelCatalog catalog) {
        String s = scheme.toLowerCase(Locale.ROOT);
        if ("direct".equals(s) || IN_MEMORY.contains(s) || "kamelet".equals(s) || s.startsWith("dynamic")) {
            return "internal";
        }
        ComponentModel model = componentModel(s, catalog);
        if (model == null || model.getLabel() == null) {
            return "other";
        }
        Set<String> labels = new LinkedHashSet<>();
        for (String label : model.getLabel().split(",")) {
            labels.add(label.strip().toLowerCase(Locale.ROOT));
        }
        if (labels.contains("ai")) {
            return "ai";
        }
        if (labels.contains("scheduling")) {
            return "schedule";
        }
        if (labels.contains("database") || labels.contains("sql") || labels.contains("nosql")
                || labels.contains("bigdata")) {
            return "database";
        }
        if (labels.contains("messaging")) {
            return "messaging";
        }
        if (labels.contains("file")) {
            return "file";
        }
        if (labels.contains("mail")) {
            return "email";
        }
        if (labels.contains("social") || labels.contains("chat") || labels.contains("saas")
                || labels.contains("document") || labels.contains("finance")) {
            return "apps";
        }
        if (labels.contains("http") || labels.contains("rest") || labels.contains("webservice")
                || labels.contains("api")) {
            return "http";
        }
        if (labels.contains("cloud")) {
            return "cloud";
        }
        if (labels.contains("core")) {
            return "internal";
        }
        return "other";
    }

    /**
     * Whether the component talks to remote systems, as the catalog says; a component the catalog does not know is
     * taken as remote.
     */
    public static boolean isRemote(String scheme, CamelCatalog catalog) {
        ComponentModel model = componentModel(scheme.toLowerCase(Locale.ROOT), catalog);
        return model == null || model.isRemote();
    }

    /** The component's title from the catalog, e.g. Kafka or SQL, else its scheme. */
    static String systemName(String scheme, CamelCatalog catalog) {
        ComponentModel model = componentModel(scheme.toLowerCase(Locale.ROOT), catalog);
        return model != null && model.getTitle() != null ? model.getTitle() : scheme;
    }

    private static ComponentModel componentModel(String scheme, CamelCatalog catalog) {
        if (catalog == null) {
            return null;
        }
        try {
            return catalog.componentModel(scheme);
        } catch (RuntimeException e) {
            return null;
        }
    }

    // ---- links ----

    /**
     * The application of each route file: the nearest folder upwards that has an application.properties or a build
     * file, else the folder of the overview (empty). The src/main/resources of a project is not an application of its
     * own.
     */
    static Map<String, String> applications(Path dir, List<Route> routes) {
        Map<String, String> answer = new HashMap<>();
        for (Route r : routes) {
            answer.computeIfAbsent(r.file(), file -> {
                String folder = file;
                while (folder.contains("/")) {
                    folder = folder.substring(0, folder.lastIndexOf('/'));
                    Path path = dir.resolve(folder);
                    if (APPLICATION_FILES.stream().anyMatch(f -> Files.isRegularFile(path.resolve(f)))
                            || Files.isRegularFile(path.resolve("src/main/resources/application.properties"))) {
                        return folder.replaceFirst("(^|/)src/(main|test)/resources$", "");
                    }
                }
                return "";
            });
        }
        return answer;
    }

    /** An endpoint in memory (direct, seda) goes to the routes of its own application, when it has the endpoint. */
    private static List<Route> targets(
            Route from, Endpoint e, List<Route> consumers, Map<String, String> applications, CamelCatalog catalog) {
        if (!"internal".equals(category(e.scheme(), catalog))) {
            return consumers;
        }
        String application = applications.get(from.file());
        List<Route> own = consumers.stream().filter(r -> application.equals(applications.get(r.file()))).toList();
        return own.isEmpty() ? consumers : own;
    }

    private static List<Link> links(List<Route> routes, Map<String, String> applications, CamelCatalog catalog) {
        Map<String, List<Route>> consumers = new HashMap<>();
        for (Route r : routes) {
            for (Endpoint e : r.consumes()) {
                if (!e.dynamic()) {
                    consumers.computeIfAbsent(e.key(), k -> new ArrayList<>()).add(r);
                }
            }
        }
        // one link per route pair and endpoint; it is on error only when every send to it handles a failure
        Map<String, Link> links = new LinkedHashMap<>();
        for (Route r : routes) {
            for (Endpoint e : r.produces()) {
                if (e.dynamic()) {
                    continue;
                }
                for (Route target : targets(r, e, consumers.getOrDefault(e.key(), List.of()), applications, catalog)) {
                    if (target == r) {
                        continue;
                    }
                    String id = r.key() + "->" + target.key() + "@" + e.key();
                    String kind = linkKind(e.scheme(), catalog);
                    if (e.tapped() && "call".equals(kind)) {
                        // a wireTap sends a copy on another thread: the route does not wait, nor get its failures
                        kind = "async";
                    }
                    Link known = links.get(id);
                    if (known == null) {
                        links.put(id, new Link(r.key(), target.key(), e.uri(), kind, e.onError()));
                    } else if (known.onError() && !e.onError() || "call".equals(kind) && !"call".equals(known.kind())) {
                        // sent to outside failure handling too, or called as well as tapped
                        links.put(id, new Link(
                                known.from(), known.to(), known.endpoint(),
                                "call".equals(kind) ? kind : known.kind(), known.onError() && e.onError()));
                    }
                }
            }
        }
        return new ArrayList<>(links.values());
    }

    /** call (waits for the answer), async (hands off in memory), event (over a broker) or shared (e.g. a folder). */
    static String linkKind(String scheme, CamelCatalog catalog) {
        String s = scheme.toLowerCase(Locale.ROOT);
        if (isCall(s)) {
            return "call";
        }
        if (IN_MEMORY.contains(s)) {
            return "async";
        }
        return "messaging".equals(category(scheme, catalog)) ? "event" : "shared";
    }

    /** Whether a route consuming from the scheme is called: its caller waits, and gets its failures back. */
    static boolean isCall(String scheme) {
        String s = scheme.toLowerCase(Locale.ROOT);
        return "direct".equals(s) || "kamelet".equals(s);
    }

    // ---- systems and entry points ----

    private static List<SystemUse> systems(List<Route> routes, CamelCatalog catalog) {
        List<SystemUse> answer = new ArrayList<>();
        Set<String> seen = new LinkedHashSet<>();
        for (Route r : routes) {
            for (Endpoint e : r.consumes()) {
                addSystem(answer, seen, e, "in", r, catalog);
            }
            for (Endpoint e : r.produces()) {
                addSystem(answer, seen, e, "out", r, catalog);
            }
        }
        return answer;
    }

    private static void addSystem(
            List<SystemUse> answer, Set<String> seen, Endpoint e, String direction, Route r, CamelCatalog catalog) {
        if (!e.isKnownSystem()) {
            return;
        }
        String category = category(e.scheme(), catalog);
        if ("internal".equals(category) || "schedule".equals(category)) {
            return;
        }
        if (seen.add(e.uri() + "|" + direction + "|" + r.key())) {
            answer.add(new SystemUse(category, systemName(e.scheme(), catalog), e.uri(), direction, r.key()));
        }
    }

    private static List<EntryPoint> entryPoints(List<Route> routes, List<Link> links, CamelCatalog catalog) {
        List<EntryPoint> answer = new ArrayList<>();
        for (Route r : routes) {
            if ("rest".equals(r.kind())) {
                String target = links.stream().filter(l -> l.from().equals(r.key())).map(Link::to).findFirst()
                        .orElse(null);
                answer.add(new EntryPoint("http", r.restVerb() + " " + r.restPath(), target, true));
                continue;
            }
            Endpoint from = r.from();
            if (from == null || !"route".equals(r.kind())) {
                continue;
            }
            String category = category(from.scheme(), catalog);
            if ("internal".equals(category)) {
                continue;
            }
            String kind = switch (category) {
                case "schedule" -> "schedule";
                case "http" -> "http";
                default -> "consumer";
            };
            String label = from.label() != null ? from.uri() + " (" + from.label() + ")" : from.uri();
            answer.add(new EntryPoint(kind, label, r.key(), isRemote(from.scheme(), catalog)));
        }
        return answer;
    }

    // ---- findings ----

    /**
     * Whether the endpoint is a fixed one of a component whose consumer is a route of the application, by the
     * {@link EndpointRules} camel validate uses too.
     */
    private static boolean isChecked(Endpoint e) {
        return EndpointRules.endpoint(e.key()) != null;
    }

    private static List<Finding> findings(
            List<Route> routes, Map<String, String> applications, List<Link> links, Map<String, BodyOrigin> bodies,
            CamelCatalog catalog,
            boolean truncated) {
        List<Finding> answer = new ArrayList<>();
        Map<List<String>, List<Route>> byId = new LinkedHashMap<>();
        Set<String> consumed = new LinkedHashSet<>();
        Set<String> produced = new LinkedHashSet<>();
        for (Route r : routes) {
            if (r.id() != null) {
                // two applications can have a route of the same id
                byId.computeIfAbsent(List.of(applications.get(r.file()), r.id()), k -> new ArrayList<>()).add(r);
            }
            r.consumes().forEach(e -> consumed.add(e.key()));
            r.produces().forEach(e -> produced.add(e.key()));
        }
        byId.values().forEach(list -> {
            String id = list.get(0).id();
            if (list.size() > 1 && list.stream().noneMatch(r -> "rest".equals(r.kind()))) {
                answer.add(new Finding(
                        "error", "duplicate-id", "Route id " + id + " is used " + list.size()
                                                 + " times: " + String.join(", ",
                                                         list.stream().map(r -> r.file() + ":" + r.line())
                                                                 .toList()),
                        id));
            }
        });
        // as camel validate: a route that consumes an endpoint only known at runtime could consume any of them
        boolean consumersKnown = routes.stream().flatMap(r -> r.consumes().stream())
                .noneMatch(e -> EndpointRules.isDynamic(e.key()) && EndpointRules.mayBeChecked(e.key()));
        for (Route r : routes) {
            for (Endpoint e : r.produces()) {
                if (consumersKnown && !e.dynamic() && isChecked(e) && !consumed.contains(e.key())) {
                    // sent to while handling a failure: by an error handler, or a route's own error handling
                    String lost = isErrorHandler(r) || e.onError() ? ": the failed messages it handles are lost" : "";
                    answer.add(new Finding(
                            "warning", "missing-route",
                            who(r) + " sends to " + e.uri() + " but no route in the project consumes from it" + lost,
                            r.key()));
                }
            }
        }
        for (Route r : routes) {
            Endpoint from = r.from();
            if (from != null && "route".equals(r.kind())) {
                if (isChecked(from) && !produced.contains(from.key())) {
                    answer.add(new Finding(
                            "info", "unreferenced", r.key() + " consumes from " + from.uri()
                                                    + " but no route in the project sends there (it may be called from code)",
                            r.key()));
                }
            }
        }
        // a step that reads a body the route cannot have, with the message of camel validate
        bodies.forEach((key, origin) -> {
            if (origin.problem() != null) {
                answer.add(new Finding("warning", "body-never-set", origin.problem(), key));
            }
        });
        errorRouteLoops(routes, links, answer);
        unhandledFailures(routes, links, catalog, answer);
        for (List<String> cycle : cycles(links)) {
            answer.add(new Finding(
                    "warning", "cycle", "Routes call each other in a cycle: " + String.join(" -> ", cycle),
                    cycle.get(0)));
        }
        List<Route> flows = routes.stream().filter(ProjectOverview::isFlow).toList();
        List<String> undescribed = flows.stream().filter(r -> !r.hasDescription()).map(Route::key).toList();
        if (!undescribed.isEmpty()) {
            answer.add(new Finding(
                    "info", "no-description", undescribed.size() + " of " + flows.size()
                                              + " routes have no description: "
                                              + String.join(", ", undescribed.stream().limit(10).toList())
                                              + (undescribed.size() > 10 ? ", ..." : ""),
                    null));
        }
        for (Route r : flows) {
            if ("route".equals(r.kind()) && r.steps() == 1 && r.produces().size() == 1 && r.from() != null
                    && !r.produces().get(0).dynamic() && isInMemory(r.produces().get(0))) {
                answer.add(new Finding(
                        "info", "pass-through", r.key() + " only forwards from " + r.from().uri() + " to "
                                                + r.produces().get(0).uri(),
                        r.key()));
            }
        }
        long heuristic = flows.stream().filter(Route::heuristic).count();
        if (heuristic > 0) {
            answer.add(new Finding(
                    "info", "java-dsl", heuristic + " Java DSL routes have parts that are only known at runtime"
                                        + " (a lambda, a value from a helper method): their endpoints may be incomplete",
                    null));
        }
        if (truncated) {
            answer.add(new Finding("info", "truncated", "Only the first " + MAX_ROUTES + " routes are included", null));
        }
        return answer;
    }

    /**
     * An error route that uses the error handling that sends to it (CAMEL-25467): a failure in it goes back to it. When
     * the dead letter channel's own route fails, the failure is retried, then sent to that route again with its own
     * exception in place of the first, and when it fails again the dead letter channel gives up and only logs it.
     */
    private static void errorRouteLoops(List<Route> routes, List<Link> links, List<Finding> answer) {
        Map<String, Route> byKey = new HashMap<>();
        routes.forEach(r -> byKey.putIfAbsent(r.key(), r));
        Map<Route, List<Route>> loops = new LinkedHashMap<>();
        for (Link l : links) {
            Route handler = byKey.get(l.from());
            Route target = byKey.get(l.to());
            if (handler != null && target != null && isErrorHandler(handler) && usesHandler(target, handler)) {
                loops.computeIfAbsent(target, k -> new ArrayList<>()).add(handler);
            }
        }
        loops.forEach((target, handlers) -> answer.add(new Finding(
                "warning", "error-route-loop",
                target.key() + " (" + target.file() + ":" + target.line() + ") receives the failures of "
                                               + String.join(" and ", handlers.stream().map(ProjectOverview::who).toList())
                                               + " and uses " + (handlers.size() == 1 ? "it" : "them") + " too: a failure in "
                                               + target.key() + " goes back to " + target.key()
                                               + ", with its own exception in place of the first; give " + target.key()
                                               + " an error handler of its own, such as a dead letter channel to a log",
                target.key())));
    }

    /**
     * Whether a route uses an error handler written outside routes: one of its own file (as the routes of a YAML file
     * or a RouteBuilder share their errorHandler and onException). A route with noErrorHandler uses none; one with an
     * error handler of its own does not use the file's, but the file's onException clauses still act on its failures.
     */
    public static boolean usesHandler(Route route, Route handler) {
        if (route.noErrorHandler() || !"route".equals(route.kind()) || route.file() == null
                || !route.file().equals(handler.file())) {
            return false;
        }
        String label = handler.description() != null ? handler.description() : "";
        boolean onExceptionOnly = label.startsWith("onException") && !label.contains(";");
        return route.errorHandler() == null || onExceptionOnly;
    }

    /**
     * A route with noErrorHandler whose messages do not come from a calling route (CAMEL-25467): its failures go back
     * to its own consumer (a timer only logs them), and no error handler or onException acts on them. An HTTP entry
     * point is left out: its caller gets the failure as the answer.
     */
    private static void unhandledFailures(List<Route> routes, List<Link> links, CamelCatalog catalog, List<Finding> answer) {
        for (Route r : routes) {
            Endpoint from = r.from();
            if (!r.noErrorHandler() || !"route".equals(r.kind()) || from == null || from.dynamic()
                    || isCall(from.scheme()) || "http".equals(category(from.scheme(), catalog))) {
                continue;
            }
            List<String> senders = links.stream().filter(l -> l.to().equals(r.key()) && !l.onError())
                    .map(l -> l.from() + " hands off to it over " + l.endpoint()).distinct().toList();
            String reached = senders.isEmpty()
                    ? "no route calls it"
                    : "no route waits for it (" + String.join(", ", senders) + ")";
            answer.add(new Finding(
                    "warning", "unhandled-failures",
                    r.key() + " (" + r.file() + ":" + r.line() + ") has noErrorHandler and " + reached
                                                     + ": its failures go back to the consumer of " + from.uri()
                                                     + ", and no error handler or onException acts on them",
                    r.key()));
        }
    }

    /** An errorHandler, onException or route configuration written outside routes. */
    public static boolean isErrorHandler(Route r) {
        return "errorHandler".equals(r.kind());
    }

    /** A route by its key, an error handler by what it is and where it is written (it has no id). */
    static String who(Route r) {
        if (!isErrorHandler(r)) {
            return r.key();
        }
        String label = r.description() != null ? r.description() : "error handling";
        return (label.startsWith("onException") ? "" : "the ") + label + " (" + r.file() + ":" + r.line() + ")";
    }

    /** A direct or seda endpoint: a hop inside Camel that a route could make itself. */
    private static boolean isInMemory(Endpoint e) {
        return e.key().startsWith("direct:") || e.key().startsWith("seda:");
    }

    /** The cycles among call and hand-off links, each once, starting at its smallest route key. */
    static List<List<String>> cycles(List<Link> links) {
        Map<String, List<String>> graph = new TreeMap<>();
        for (Link l : links) {
            if ("call".equals(l.kind()) || "async".equals(l.kind())) {
                graph.computeIfAbsent(l.from(), k -> new ArrayList<>()).add(l.to());
            }
        }
        List<List<String>> answer = new ArrayList<>();
        Set<String> reported = new LinkedHashSet<>();
        for (String start : graph.keySet()) {
            findCycles(graph, start, start, new ArrayList<>(List.of(start)), answer, reported);
            if (answer.size() >= 10) {
                break;
            }
        }
        return answer;
    }

    private static void findCycles(
            Map<String, List<String>> graph, String start, String node, List<String> path, List<List<String>> answer,
            Set<String> reported) {
        if (path.size() > 20 || answer.size() >= 10) {
            return;
        }
        for (String next : graph.getOrDefault(node, List.of())) {
            if (next.equals(start)) {
                List<String> cycle = new ArrayList<>(path);
                cycle.add(start);
                String id = String.join(",", new TreeSet<>(path));
                if (path.stream().allMatch(p -> p.compareTo(start) >= 0) && reported.add(id)) {
                    answer.add(cycle);
                }
            } else if (!path.contains(next) && next.compareTo(start) > 0) {
                path.add(next);
                findCycles(graph, start, next, path, answer, reported);
                path.remove(path.size() - 1);
            }
        }
    }

    // ---- fingerprint ----

    /** A short hash of the route files: their paths and content. */
    static String fingerprint(Map<String, String> sources) {
        try {
            MessageDigest md = MessageDigest.getInstance("SHA-256");
            new TreeMap<>(sources).forEach((file, content) -> {
                md.update(file.getBytes(StandardCharsets.UTF_8));
                md.update((byte) 0);
                // line endings do not change what the routes do
                md.update(content.replace("\r\n", "\n").getBytes(StandardCharsets.UTF_8));
                md.update((byte) 0);
            });
            return HexFormat.of().formatHex(md.digest()).substring(0, 16);
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }

    // ---- JSON ----

    /** Where the body of a route comes from, as the JSON of the overview has it (CAMEL-25200). */
    static JsonObject bodyJson(BodyOrigin body) {
        JsonObject jo = new JsonObject();
        jo.put("origin", body.origin());
        if (body.via() != null) {
            jo.put("via", body.via());
        }
        if (!body.callers().isEmpty()) {
            jo.put("callers", new JsonArray(body.callers()));
        }
        jo.put("noBody", body.noBody());
        if (body.setBy() != null) {
            jo.put("setBy", body.setBy());
            jo.put("setAt", body.setAt());
        }
        return jo;
    }

    /** The overview as the tools answer it, with what an existing summary file adds. */
    public static JsonObject toJson(Overview overview, IntegrationSummary.Summary summary) {
        JsonObject out = new JsonObject();
        out.put("directory", overview.directory() != null ? overview.directory().toString() : null);
        out.put("routeFiles", new JsonArray(overview.files()));
        out.put("fingerprint", overview.fingerprint());
        JsonArray routes = new JsonArray();
        for (Route r : overview.flows()) {
            JsonObject jo = new JsonObject();
            jo.put("route", r.key());
            if (!"route".equals(r.kind())) {
                jo.put("kind", r.kind());
            }
            jo.put("file", r.file() + ":" + r.line());
            if (r.group() != null) {
                jo.put("group", r.group());
            }
            if (r.from() != null) {
                jo.put("from", r.from().uri());
            }
            BodyOrigin body = overview.bodies().get(r.key());
            if (body != null) {
                jo.put("bodyFrom", bodyJson(body));
            }
            JsonArray to = new JsonArray();
            r.produces().forEach(e -> to.add(e.uri()));
            if (!to.isEmpty()) {
                jo.put("to", to);
            }
            if (r.hasDescription()) {
                jo.put("description", r.description());
            } else if (summary != null && summary.descriptions().containsKey(r.key())) {
                jo.put("aiDescription", summary.descriptions().get(r.key()));
            }
            if (r.hasNote()) {
                jo.put("note", r.note());
            } else if (summary != null && summary.notes().containsKey(r.key())) {
                jo.put("aiNote", summary.notes().get(r.key()));
            }
            if (r.heuristic()) {
                jo.put("heuristic", true);
            }
            if (!r.decisions().isEmpty()) {
                // the decision points, by their path in the route; aiLabel/aiWhy from the summary (CAMEL-25161)
                JsonArray decisions = new JsonArray();
                for (RouteDecisions.DecisionPoint d : r.decisions()) {
                    JsonObject dj = new JsonObject();
                    dj.put("path", d.path());
                    dj.put("type", d.type());
                    if (d.expression() != null) {
                        dj.put("expression", d.expression());
                    }
                    IntegrationSummary.StepLabel st = summary != null ? summary.step(r.key(), d.path()) : null;
                    if (st != null && st.label() != null) {
                        dj.put("aiLabel", st.label());
                    }
                    if (st != null && st.why() != null) {
                        dj.put("aiWhy", st.why());
                    }
                    decisions.add(dj);
                }
                jo.put("decisions", decisions);
            }
            routes.add(jo);
        }
        out.put("routes", routes);
        JsonArray entry = new JsonArray();
        for (EntryPoint e : overview.entryPoints()) {
            JsonObject jo = new JsonObject();
            jo.put("kind", e.kind());
            jo.put("origin", isInternal(e) ? "internal" : "remote");
            jo.put("label", e.label());
            if (e.route() != null) {
                jo.put("route", e.route());
            }
            entry.add(jo);
        }
        out.put("entryPoints", entry);
        JsonArray links = new JsonArray();
        for (Link l : overview.links()) {
            JsonObject jo = new JsonObject();
            jo.put("from", l.from());
            jo.put("to", l.to());
            jo.put("endpoint", l.endpoint());
            jo.put("kind", l.kind());
            links.add(jo);
        }
        out.put("links", links);
        out.put("systems", systemsJson(overview.systems()));
        JsonArray findings = new JsonArray();
        for (Finding f : overview.findings()) {
            JsonObject jo = new JsonObject();
            jo.put("level", f.level());
            jo.put("kind", f.kind());
            jo.put("message", f.message());
            Route r = f.route() != null ? overview.route(f.route()) : null;
            if (r != null) {
                jo.put("route", f.route());
                jo.put("source", r.file() + ":" + r.line());
            }
            findings.add(jo);
        }
        out.put("findings", findings);
        out.put("architecture", ProjectCapabilities.toJson(
                ProjectCapabilities.build(overview, summary != null ? summary.ai() : null)));
        JsonObject s = new JsonObject();
        s.put("file", IntegrationSummary.FILE_NAME);
        if (summary == null) {
            s.put("exists", false);
        } else {
            s.put("exists", true);
            s.put("upToDate", overview.fingerprint().equals(summary.fingerprint()));
            if (summary.model() != null) {
                s.put("model", summary.model());
            }
            if (summary.date() != null) {
                s.put("date", summary.date());
            }
            if (summary.overview() != null) {
                s.put("aiOverview", summary.overview());
            }
            if (!summary.capabilities().isEmpty()) {
                JsonArray caps = new JsonArray();
                for (IntegrationSummary.Capability c : summary.capabilities()) {
                    JsonObject jo = new JsonObject();
                    jo.put("name", c.name());
                    jo.put("routes", new JsonArray(c.routes()));
                    jo.put("text", c.text());
                    caps.add(jo);
                }
                s.put("aiCapabilities", caps);
            }
        }
        s.put("note", "Fields starting with ai were written by an AI and are not from the sources: say so when you"
                      + " repeat them");
        out.put("summary", s);
        return out;
    }

    /** The systems grouped by endpoint: which routes read from it and which write to it. */
    static JsonArray systemsJson(List<SystemUse> systems) {
        Map<String, JsonObject> byUri = new LinkedHashMap<>();
        for (SystemUse s : systems) {
            JsonObject jo = byUri.computeIfAbsent(s.uri(), k -> {
                JsonObject o = new JsonObject();
                o.put("category", s.category());
                o.put("name", s.name());
                o.put("uri", s.uri());
                return o;
            });
            String key = "in".equals(s.direction()) ? "readBy" : "writtenBy";
            JsonArray list = jo.containsKey(key) ? (JsonArray) jo.get(key) : new JsonArray();
            if (!list.contains(s.route())) {
                list.add(s.route());
            }
            jo.put(key, list);
        }
        return new JsonArray(byUri.values());
    }
}
