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

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import org.apache.camel.catalog.CamelCatalog;
import org.apache.camel.support.PatternHelper;
import org.apache.camel.tooling.model.ComponentModel;
import org.apache.camel.util.URISupport;
import org.apache.camel.util.json.JsonObject;
import org.apache.camel.util.json.Jsoner;

/**
 * The external systems a route of a running integration calls for real: the endpoints of its steps, and of the routes
 * and Kamelets it calls, that are remote and not stubbed (CAMEL-28994). A replay runs the route, so it would insert the
 * order, or send the mail, once more.
 * <p>
 * It reads the steps of the routes (the route-structure console) and the endpoints of the status. A step that computes
 * its endpoint while the route runs counts as an external call, unless everything remote is stubbed. What the code of a
 * bean or a processor calls cannot be seen.
 */
final class ExternalCalls {

    /** A call: the scheme (null when it is computed), and the endpoint or the step to show. */
    record Call(String scheme, String text) {
    }

    // steps whose endpoint is an expression, or can have one
    private static final Set<String> DYNAMIC_STEPS
            = Set.of("toD", "wireTap", "enrich", "pollEnrich", "recipientList", "routingSlip", "dynamicRouter");
    private static final Set<String> LIST_STEPS = Set.of("recipientList", "routingSlip");
    // not an endpoint of another system in the catalog, but it runs a program
    private static final Set<String> RUNS_PROGRAMS = Set.of("exec");
    private static final Pattern EXPRESSION = Pattern.compile("(\\w+)\\{(.*)}", Pattern.DOTALL);
    private static final Pattern PLACEHOLDER = Pattern.compile("\\{\\{\\??([^:}]+)(?::([^}]*))?}}");
    private static final Pattern SCHEME = Pattern.compile("[a-zA-Z][\\w+.-]*");

    private final CamelCatalog catalog;
    private final Map<String, JsonObject> routes = new LinkedHashMap<>();
    private final Map<String, String> properties = new LinkedHashMap<>();
    private final Set<String> stubbed = new HashSet<>();
    private final Set<String> real = new HashSet<>();
    private final Map<String, Boolean> remote = new LinkedHashMap<>();
    private final List<String> stubPatterns = new ArrayList<>();

    /**
     * @param structure the answer of the route-structure console, for all routes
     * @param status    the status of the integration
     */
    ExternalCalls(CamelCatalog catalog, JsonObject structure, JsonObject status) {
        this.catalog = catalog;
        for (JsonObject route : objects(structure, "routes")) {
            routes.put(route.getString("routeId"), route);
        }
        for (JsonObject endpoint : objects(map(status, "endpoints"), "endpoints")) {
            String scheme = scheme(endpoint.getString("uri"));
            if (scheme != null) {
                (endpoint.getBooleanOrDefault("stub", false) ? stubbed : real).add(scheme);
                remote.merge(scheme, endpoint.getBooleanOrDefault("remote", true), Boolean::logicalOr);
            }
        }
        for (JsonObject property : objects(map(status, "properties"), "properties")) {
            if (property.getString("key") != null && property.get("value") != null) {
                properties.put(property.getString("key"), property.get("value").toString());
            }
        }
        for (String pattern : properties.getOrDefault("camel.jbang.stub", "").split(",")) {
            if (pattern.startsWith("component:")) {
                stubPatterns.add(pattern.substring(10).strip());
            }
        }
    }

    static JsonObject map(JsonObject parent, String key) {
        return parent != null && parent.get(key) instanceof JsonObject child ? child : null;
    }

    static List<JsonObject> objects(JsonObject parent, String key) {
        List<JsonObject> answer = new ArrayList<>();
        if (parent != null && parent.get(key) instanceof List<?> list) {
            for (Object o : list) {
                if (o instanceof JsonObject jo) {
                    answer.add(jo);
                }
            }
        }
        return answer;
    }

    /** The ids of the routes, without those of the Kamelets. */
    List<String> routeIds() {
        return routes.keySet().stream().filter(id -> !from(id).startsWith("kamelet:")).toList();
    }

    /** The route with that id, or that starts from that endpoint; null when there is none. */
    String findRoute(String endpoint) {
        if (routes.containsKey(endpoint)) {
            return endpoint;
        }
        String uri = normalize(endpoint);
        return routes.keySet().stream().filter(id -> normalize(from(id)).equals(uri)).findFirst().orElse(null);
    }

    /** The endpoint a route starts from. */
    String from(String routeId) {
        return unescape(routes.get(routeId).getString("from"));
    }

    /**
     * Why a message cannot be sent to a route so that it answers, or null when it can: the consumer is in memory, is
     * stubbed, or is one of the Rest DSL, which is called over HTTP.
     */
    String cannotSendTo(String routeId) {
        String from = from(routeId);
        String scheme = scheme(from);
        if (scheme == null || "rest".equals(scheme) || isStubbed(scheme)) {
            return null;
        }
        ComponentModel model = catalog.componentModel(scheme);
        String start = "Route " + routeId + " starts from " + show(from);
        if (model != null && model.isConsumerOnly()) {
            boolean http = model.getLabel() != null && model.getLabel().contains("http");
            return start + (http
                    ? ", which only takes HTTP requests, so a message cannot be sent to it: replay to a route that it"
                      + " calls, or to a route of the Rest DSL"
                    : ", which makes its own messages, so there is nothing to replay to it");
        }
        if (isRemote(scheme)) {
            return start + ", so the message would go to that system, which does not give the answer of the route."
                   + " Start the integration with --stub=" + scheme;
        }
        return null;
    }

    /** The external calls of a route, and of the routes it calls, each once. */
    List<Call> of(String routeId) {
        Map<String, Call> answer = new LinkedHashMap<>();
        Set<String> seen = new HashSet<>();
        Deque<String> todo = new ArrayDeque<>(List.of(routeId));
        while (!todo.isEmpty()) {
            String id = todo.poll();
            if (!seen.add(id)) {
                continue;
            }
            for (JsonObject step : objects(routes.get(id), "code")) {
                collect(step, answer, todo);
            }
            JsonObject errorHandler = map(routes.get(id), "errorHandler");
            if (errorHandler != null && errorHandler.getString("deadLetterUri") != null) {
                collect(unescape(errorHandler.getString("deadLetterUri")), null, answer, todo);
            }
        }
        return new ArrayList<>(answer.values());
    }

    private void collect(JsonObject step, Map<String, Call> answer, Deque<String> todo) {
        String type = step.getString("type");
        if ("from".equals(type) || "route".equals(type)) {
            return;
        }
        String code = unescape(step.getString("code"));
        String uri = unescape(step.getString("uri"));
        if (uri != null) {
            collect(uri, null, answer, todo);
        } else if (DYNAMIC_STEPS.contains(type) && code != null) {
            // such as toD[http:host/${header.id}] and enrich[constant{http:host}]
            String text = code.contains("[") ? code.substring(code.indexOf('[') + 1, code.lastIndexOf(']')) : code;
            Matcher m = EXPRESSION.matcher(text);
            if (m.matches() && !text.startsWith("${")) {
                boolean literal = "constant".equals(m.group(1)) || "simple".equals(m.group(1));
                text = literal ? m.group(2) : "";
            }
            String[] uris = LIST_STEPS.contains(type) ? text.split(",") : new String[] { text };
            for (String u : uris) {
                collect(u.strip(), code, answer, todo);
            }
        }
    }

    /**
     * @param step the step when its endpoint can have an expression, which is shown when its scheme is not known
     */
    private void collect(String uri, String step, Map<String, Call> answer, Deque<String> todo) {
        String scheme = scheme(uri);
        if (scheme == null) {
            if (stubPatterns.stream().noneMatch(p -> "*".equals(p) || "remote".equals(p))) {
                String text = show(step != null ? step : uri) + " (computed while the route runs)";
                answer.putIfAbsent(text, new Call(null, text));
            }
            return;
        }
        if ("kamelet".equals(scheme)) {
            List<String> kamelet = kameletRoutes(uri);
            if (kamelet != null) {
                todo.addAll(kamelet);
                return;
            }
        }
        String target = normalize(uri);
        for (String id : routes.keySet()) {
            if (normalize(from(id)).equals(target)) {
                todo.add(id);
            }
        }
        if (isRemote(scheme) && !isStubbed(scheme)) {
            String text = show(uri);
            answer.putIfAbsent(text, new Call(scheme, text));
        }
    }

    /**
     * The routes of the Kamelet (their ids are its name and a number, unless the URI gives the id), which has the
     * calls; empty for the source and sink of the Kamelet itself, and null when they are not known.
     */
    private List<String> kameletRoutes(String uri) {
        String path = normalize(uri).substring("kamelet:".length());
        if ("sink".equals(path) || "source".equals(path)) {
            return List.of();
        }
        int slash = path.indexOf('/');
        Pattern id = Pattern.compile(slash > 0
                ? Pattern.quote(path.substring(slash + 1)) : Pattern.quote(path) + "-\\d+");
        List<String> answer = routes.keySet().stream()
                .filter(r -> from(r).startsWith("kamelet:") && id.matcher(r).matches()).toList();
        return answer.isEmpty() ? null : answer;
    }

    /** Whether the component is one of an external system, or runs a program. */
    boolean isExternal(String scheme) {
        return isRemote(scheme) || RUNS_PROGRAMS.contains(scheme);
    }

    private boolean isRemote(String scheme) {
        if (RUNS_PROGRAMS.contains(scheme)) {
            return true;
        }
        ComponentModel model = catalog.componentModel(scheme);
        // a component that is not in the catalog is remote when the integration says so, or does not know
        return model != null ? model.isRemote() : real.contains(scheme) ? remote.get(scheme) : true;
    }

    private boolean isStubbed(String scheme) {
        if (real.contains(scheme)) {
            return false;
        }
        return stubbed.contains(scheme)
                || stubPatterns.stream().anyMatch(p -> "remote".equals(p)
                        ? isRemote(scheme) && !RUNS_PROGRAMS.contains(scheme) : PatternHelper.matchPattern(scheme, p));
    }

    /** The scheme of a URI, also when it is a property placeholder; null when it is not known. */
    private String scheme(String uri) {
        if (uri == null) {
            return null;
        }
        String text = uri;
        Matcher m = PLACEHOLDER.matcher(text);
        if (m.lookingAt()) {
            String value = properties.getOrDefault(m.group(1), m.group(2));
            if (value == null) {
                return null;
            }
            text = value + text.substring(m.end());
        }
        int colon = text.indexOf(':');
        String scheme = colon > 0 ? text.substring(0, colon) : text;
        return SCHEME.matcher(scheme).matches() ? scheme : null;
    }

    // the same endpoint with and without // and options
    private static String normalize(String uri) {
        int query = uri.indexOf('?');
        return (query > 0 ? uri.substring(0, query) : uri).replaceFirst(":/{2,}", ":").strip();
    }

    private static String show(String uri) {
        String text = URISupport.sanitizeUri(uri).replaceAll("\\s+", " ");
        return text.length() > 100 ? text.substring(0, 100) + "..." : text;
    }

    private static String unescape(String text) {
        try {
            // the route-structure console escapes the text in the JSON
            return text != null ? Jsoner.unescape(text) : null;
        } catch (RuntimeException e) {
            return text;
        }
    }
}
