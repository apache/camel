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
package org.apache.camel.dsl.jbang.core.commands.mcp;

import java.io.StringReader;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

import org.apache.camel.catalog.CamelCatalog;
import org.apache.camel.dsl.jbang.assist.RouteModel;
import org.apache.camel.dsl.jbang.assist.RouteNodes;
import org.yaml.snakeyaml.LoaderOptions;
import org.yaml.snakeyaml.Yaml;
import org.yaml.snakeyaml.constructor.SafeConstructor;
import org.yaml.snakeyaml.nodes.MappingNode;
import org.yaml.snakeyaml.nodes.Node;
import org.yaml.snakeyaml.nodes.NodeTuple;
import org.yaml.snakeyaml.nodes.ScalarNode;
import org.yaml.snakeyaml.nodes.SequenceNode;

/**
 * The endpoints of a route source with their line and whether the route consumes from them, for
 * {@link SecurityScanTools}: XML and Java read into the model ({@link RouteNodes}), YAML by its structure.
 *
 * @param endpoints the endpoints that were read
 * @param unread    the lines (from 1) of the parts that could not be read, which may have endpoints too
 */
record RouteEndpoints(List<Endpoint> endpoints, Set<Integer> unread) {

    /**
     * An endpoint of a route.
     *
     * @param consumer whether it is the input of a route
     * @param uri      the uri, with the values of its YAML parameters after it
     * @param line     the line, from 1
     */
    record Endpoint(boolean consumer, String uri, int line) {

        String scheme() {
            String s = uri.strip();
            int end = 0;
            while (end < s.length() && ":? \n".indexOf(s.charAt(end)) < 0) {
                end++;
            }
            return s.substring(0, end).toLowerCase(Locale.ROOT);
        }
    }

    /** EIPs whose endpoint is the result of an expression. */
    private static final Set<String> EXPRESSION_EIPS
            = Set.of("enrich", "pollEnrich", "recipientList", "routingSlip", "dynamicRouter");
    private static final Set<String> YAML_ENDPOINT_KEYS
            = Set.of("from", "to", "toD", "to-d", "wireTap", "wire-tap", "poll", "deadLetterUri", "dead-letter-uri");
    private static final Set<String> YAML_EXPRESSION_KEYS
            = Set.of("enrich", "pollEnrich", "poll-enrich", "recipientList", "recipient-list", "routingSlip",
                    "routing-slip", "dynamicRouter", "dynamic-router");
    /** Keys with values of their own, where a key such as from or to is not an endpoint. */
    private static final Set<String> YAML_VALUE_KEYS = Set.of("parameters", "properties", "beans", "metadata");

    /** The endpoints of the source; null when it cannot be read as routes, such as a fragment of a route. */
    static RouteEndpoints of(String content, String format, CamelCatalog catalog) {
        try {
            return switch (format) {
                case "yaml", "yml" -> yaml(content);
                case "xml", "java" -> model(content, format, catalog);
                default -> null;
            };
        } catch (RuntimeException e) {
            return null;
        }
    }

    private static RouteEndpoints model(String content, String format, CamelCatalog catalog) {
        RouteModel model = RouteModel.read("route." + format, content, catalog, Map.of());
        if (model == null || model.unread().stream().anyMatch(RouteModel.Unread::error)
                || model.routes().isEmpty() && model.rests().isEmpty() && model.routeConfigurations().isEmpty()) {
            return null;
        }
        List<Endpoint> endpoints = new ArrayList<>();
        List<RouteNodes.Node> nodes = RouteNodes.of(model, catalog);
        for (RouteNodes.Node n : nodes) {
            if (n.kind() == RouteNodes.Kind.ENDPOINT) {
                endpoints.add(new Endpoint("from".equals(n.eip()), n.uri(), n.line()));
            } else if (n.kind() == RouteNodes.Kind.EXPRESSION && n.text() != null && EXPRESSION_EIPS.contains(n.eip())) {
                endpoints.add(new Endpoint(false, n.text(), n.line()));
            }
        }
        Set<Integer> unread = model.dsl() == RouteModel.Dsl.JAVA ? outsideRoutes(content, nodes, endpoints) : new HashSet<>();
        addLines(unread, model.unread());
        addLines(unread, model.notRoutes());
        addLines(unread, model.unresolvedNotRoutes());
        return new RouteEndpoints(endpoints, unread);
    }

    /**
     * The lines of a Java source outside the routes that were read: a route in a helper method, an onException or a
     * dead letter channel of the route builder. A constant with the uri of an endpoint that was read is not one of
     * them.
     */
    private static Set<Integer> outsideRoutes(String content, List<RouteNodes.Node> nodes, List<Endpoint> endpoints) {
        String[] lines = content.split("\n", -1);
        Set<Integer> inside = new HashSet<>();
        for (int i = 0; i < nodes.size(); i++) {
            // by line: to the next step of the route, or after its last one to the end of the statement
            int line = nodes.get(i).line();
            boolean last = i + 1 == nodes.size()
                    || nodes.get(i + 1).kind() == RouteNodes.Kind.STEP && "from".equals(nodes.get(i + 1).eip());
            inside.add(line);
            while (line > 0 && line < lines.length
                    && (last ? !lines[line - 1].contains(";") : line < nodes.get(i + 1).line())) {
                inside.add(++line);
            }
        }
        Set<Integer> answer = new HashSet<>();
        for (int i = 0; i < lines.length; i++) {
            String line = lines[i];
            if (!inside.contains(i + 1) && endpoints.stream().noneMatch(e -> line.contains("= \"" + e.uri() + '"'))) {
                answer.add(i + 1);
            }
        }
        return answer;
    }

    private static void addLines(Set<Integer> lines, List<RouteModel.Unread> parts) {
        for (RouteModel.Unread u : parts) {
            int count = u.text() != null ? u.text().split("\n", -1).length : 1;
            for (int i = 0; i < count; i++) {
                lines.add(u.line() + i);
            }
        }
    }

    private static RouteEndpoints yaml(String content) {
        List<Endpoint> endpoints = new ArrayList<>();
        boolean[] rest = { false };
        for (Node doc : new Yaml(new SafeConstructor(new LoaderOptions())).composeAll(new StringReader(content))) {
            walk(doc, endpoints, rest);
        }
        return endpoints.isEmpty() && !rest[0] ? null : new RouteEndpoints(endpoints, Set.of());
    }

    private static void walk(Node node, List<Endpoint> endpoints, boolean[] rest) {
        if (node instanceof SequenceNode seq) {
            seq.getValue().forEach(n -> walk(n, endpoints, rest));
        } else if (node instanceof MappingNode map) {
            for (NodeTuple t : map.getValue()) {
                String key = t.getKeyNode() instanceof ScalarNode k ? k.getValue() : "";
                if (YAML_VALUE_KEYS.contains(key)) {
                    continue;
                }
                if (YAML_ENDPOINT_KEYS.contains(key)) {
                    endpoint("from".equals(key), t.getValueNode(), endpoints);
                } else if (YAML_EXPRESSION_KEYS.contains(key)) {
                    scalars(t.getValueNode(), endpoints);
                } else if ("rest".equals(key)) {
                    rest[0] = true;
                }
                walk(t.getValueNode(), endpoints, rest);
            }
        }
    }

    /** The endpoint of a step: its uri as the value, or under uri with its options under parameters. */
    private static void endpoint(boolean consumer, Node value, List<Endpoint> endpoints) {
        if (value instanceof ScalarNode s) {
            endpoints.add(new Endpoint(consumer, s.getValue(), line(s)));
        } else if (value instanceof MappingNode map && child(map, "uri") instanceof ScalarNode uri) {
            StringBuilder text = new StringBuilder(uri.getValue());
            if (child(map, "parameters") instanceof MappingNode parameters) {
                for (NodeTuple t : parameters.getValue()) {
                    if (t.getValueNode() instanceof ScalarNode v) {
                        text.append('\n').append(v.getValue());
                    }
                }
            }
            endpoints.add(new Endpoint(consumer, text.toString(), line(uri)));
        }
    }

    /** Every value under an EIP whose endpoint is an expression: the language is a key, or the value of one. */
    private static void scalars(Node node, List<Endpoint> endpoints) {
        if (node instanceof ScalarNode s) {
            endpoints.add(new Endpoint(false, s.getValue(), line(s)));
        } else if (node instanceof MappingNode map) {
            map.getValue().forEach(t -> scalars(t.getValueNode(), endpoints));
        }
    }

    private static Node child(MappingNode map, String key) {
        for (NodeTuple t : map.getValue()) {
            if (t.getKeyNode() instanceof ScalarNode k && key.equals(k.getValue())) {
                return t.getValueNode();
            }
        }
        return null;
    }

    private static int line(Node node) {
        return node.getStartMark().getLine() + 1;
    }
}
