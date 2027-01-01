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
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import javax.xml.stream.XMLInputFactory;
import javax.xml.stream.XMLStreamConstants;
import javax.xml.stream.XMLStreamException;
import javax.xml.stream.XMLStreamReader;

import org.apache.camel.catalog.CamelCatalog;
import org.apache.camel.dsl.jbang.assist.RouteModel;
import org.apache.camel.dsl.jbang.assist.RouteNodes;
import org.yaml.snakeyaml.DumperOptions;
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
     * An endpoint of a route, or the uri of one that a step sets in the message for a later step.
     *
     * @param consumer whether it is the input of a route
     * @param dynamic  whether an expression makes the uri when the route runs: it may give several endpoints, and an
     *                 expression in the query of an sql endpoint is a part of the text, not a bound parameter
     * @param uri      the uri, with its YAML parameters after it
     * @param line     the line, from 1
     */
    record Endpoint(boolean consumer, boolean dynamic, String uri, int line) {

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
    /** EIPs with a uri that is a simple expression. */
    private static final Set<String> DYNAMIC_EIPS = Set.of("toD", "wireTap");
    private static final Set<String> YAML_DYNAMIC_KEYS = Set.of("toD", "to-d", "wireTap", "wire-tap");
    /** EIPs that set a value in the message, which can be the uri of a later toD or recipientList. */
    private static final Set<String> VALUE_EIPS = Set.of("setBody", "setHeader", "setProperty", "setVariable", "transform");
    private static final Set<String> YAML_VALUE_EIP_KEYS
            = Set.of("setBody", "set-body", "setHeader", "set-header", "setHeaders", "set-headers", "setProperty",
                    "set-property", "setVariable", "set-variable", "setVariables", "set-variables", "transform");
    /**
     * An sql or file uri in the value of such a step: at its start, in a list of uris or in a string of its code, as
     * other text can have the word too, such as "Read file: ${header.CamelFileName}".
     */
    private static final Pattern URI_IN_VALUE = Pattern.compile("(?i)(^|[,'\"])\\s*(sql:|file:(?!\\s))");
    private static final Set<String> XML_ROUTE_ELEMENTS = Set.of("route", "rest", "routeConfiguration");
    /** A field or variable with a text: its name and the text. */
    private static final Pattern JAVA_CONSTANT = Pattern.compile("([\\w$]+)\\s*= \"([^\"]*)\"");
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
                endpoints.add(new Endpoint("from".equals(n.eip()), DYNAMIC_EIPS.contains(n.eip()), n.uri(), n.line()));
            } else if (n.kind() == RouteNodes.Kind.EXPRESSION && n.text() != null && EXPRESSION_EIPS.contains(n.eip())
                    && !isConstantUri(n)) {
                endpoints.add(new Endpoint(false, true, n.text(), n.line()));
            } else if (n.kind() == RouteNodes.Kind.EXPRESSION && n.text() != null && VALUE_EIPS.contains(n.eip())
                    && URI_IN_VALUE.matcher(n.text()).find()) {
                endpoints.add(new Endpoint(false, !"constant".equals(n.language()), n.text(), n.line()));
            }
        }
        if (model.dsl() == RouteModel.Dsl.XML) {
            return new RouteEndpoints(endpoints, outsideXmlRoutes(content));
        }
        Set<Integer> unread = outsideRoutes(content, nodes, endpoints);
        int lineCount = content.split("\n", -1).length;
        addLines(unread, model.unread(), nodes, lineCount);
        addLines(unread, model.notRoutes(), nodes, lineCount);
        addLines(unread, model.unresolvedNotRoutes(), nodes, lineCount);
        return new RouteEndpoints(endpoints, unread);
    }

    /** Whether the expression is the fixed uri of an enrich or pollEnrich, which is an endpoint node as well. */
    private static boolean isConstantUri(RouteNodes.Node n) {
        return "constant".equals(n.language()) && ("enrich".equals(n.eip()) || "pollEnrich".equals(n.eip()));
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
            if (!inside.contains(i + 1)) {
                answer.add(i + 1);
            }
        }
        answer.removeAll(answer.stream().filter(i -> isUriOfReadEndpoint(lines, i, answer, endpoints)).toList());
        return answer;
    }

    /** Whether the line has a constant with the uri of an endpoint that was read, which no other unread line uses. */
    private static boolean isUriOfReadEndpoint(
            String[] lines, int line, Set<Integer> unread, List<Endpoint> endpoints) {
        Matcher m = JAVA_CONSTANT.matcher(lines[line - 1]);
        if (!m.find() || endpoints.stream().noneMatch(e -> e.uri().equals(m.group(2)))) {
            return false;
        }
        Pattern name = Pattern.compile("\\b" + Pattern.quote(m.group(1)) + "\\b");
        return unread.stream().noneMatch(i -> i != line && name.matcher(lines[i - 1]).find());
    }

    /**
     * The lines of an XML source outside its routes, rests and route configurations: a bean, a parameter of a route
     * template or of a route made from one, an onException for all the routes. The dead letter channel of a route is
     * one of them too, as it is not a step.
     */
    private static Set<Integer> outsideXmlRoutes(String content) {
        Set<Integer> answer = new HashSet<>();
        Set<Integer> deadLetter = new HashSet<>();
        for (int i = 1; i <= content.split("\n", -1).length; i++) {
            answer.add(i);
        }
        XMLInputFactory factory = XMLInputFactory.newInstance();
        factory.setProperty(XMLInputFactory.SUPPORT_DTD, false);
        factory.setProperty(XMLInputFactory.IS_SUPPORTING_EXTERNAL_ENTITIES, false);
        try {
            XMLStreamReader reader = factory.createXMLStreamReader(new StringReader(content));
            int depth = 0;
            // the location of an event is its end, so an element starts where the event before it ended
            int start = 1;
            while (reader.hasNext()) {
                int event = reader.next();
                int end = reader.getLocation().getLineNumber();
                boolean root = reader.hasName() && XML_ROUTE_ELEMENTS.contains(reader.getLocalName());
                if (event == XMLStreamConstants.START_ELEMENT && (depth > 0 || root)) {
                    depth++;
                }
                if (depth > 0) {
                    for (int line = start; line <= end; line++) {
                        answer.remove(line);
                    }
                }
                if (event == XMLStreamConstants.START_ELEMENT && "deadLetterChannel".equals(reader.getLocalName())) {
                    for (int line = start; line <= end; line++) {
                        deadLetter.add(line);
                    }
                }
                if (event == XMLStreamConstants.END_ELEMENT && depth > 0) {
                    depth--;
                }
                start = end;
            }
        } catch (XMLStreamException e) {
            throw new IllegalArgumentException(e);
        }
        answer.addAll(deadLetter);
        return answer;
    }

    /**
     * The lines of the parts that could not be read. The text of a part of a Java source has no line breaks, so the
     * part may go on until the next step.
     */
    private static void addLines(
            Set<Integer> lines, List<RouteModel.Unread> parts, List<RouteNodes.Node> nodes, int lineCount) {
        for (RouteModel.Unread u : parts) {
            int end = nodes.stream().mapToInt(RouteNodes.Node::line).filter(l -> l > u.line()).min().orElse(lineCount + 1);
            for (int line = u.line(); line < end; line++) {
                lines.add(line);
            }
        }
    }

    private static RouteEndpoints yaml(String content) {
        YamlReader reader = new YamlReader();
        for (Node doc : new Yaml(new SafeConstructor(new LoaderOptions())).composeAll(new StringReader(content))) {
            reader.walk(doc, false);
        }
        return reader.endpoints.isEmpty() && !reader.rest ? null : new RouteEndpoints(reader.endpoints, reader.unread);
    }

    /**
     * Collects the endpoints of a YAML source. Each node is visited once by each method: aliases can repeat a node,
     * also inside itself.
     */
    private static final class YamlReader {

        private final List<Endpoint> endpoints = new ArrayList<>();
        private final Set<Integer> unread = new HashSet<>();
        private boolean rest;
        private final Set<Node> walked = new HashSet<>();
        private final Set<Node> expressions = new HashSet<>();
        private final Set<Node> messageValues = new HashSet<>();
        private final Set<Node> values = new HashSet<>();

        /**
         * @param endpoint whether the node is an endpoint that was read, with its parameters
         */
        private void walk(Node node, boolean endpoint) {
            if (!walked.add(node)) {
                return;
            }
            if (node instanceof SequenceNode seq) {
                seq.getValue().forEach(n -> walk(n, false));
            } else if (node instanceof MappingNode map) {
                for (NodeTuple t : map.getValue()) {
                    String key = t.getKeyNode() instanceof ScalarNode k ? k.getValue() : "";
                    if (YAML_VALUE_KEYS.contains(key)) {
                        if (!endpoint || !"parameters".equals(key)) {
                            unreadValues(t.getValueNode());
                        }
                        continue;
                    }
                    boolean read = false;
                    if (YAML_ENDPOINT_KEYS.contains(key)) {
                        read = endpoint(key, t.getValueNode());
                    } else if (YAML_EXPRESSION_KEYS.contains(key)) {
                        expression(t.getValueNode());
                    } else if (YAML_VALUE_EIP_KEYS.contains(key)) {
                        messageValue(t.getValueNode(), true);
                    } else if ("rest".equals(key)) {
                        rest = true;
                    }
                    walk(t.getValueNode(), read);
                }
            }
        }

        /**
         * Adds the endpoint of a step: its uri as the value, or under uri with its options under parameters.
         *
         * @return whether there was one
         */
        private boolean endpoint(String key, Node value) {
            boolean consumer = "from".equals(key);
            boolean dynamic = YAML_DYNAMIC_KEYS.contains(key);
            if (value instanceof ScalarNode s) {
                endpoints.add(new Endpoint(consumer, dynamic, s.getValue(), line(s)));
                return true;
            } else if (value instanceof MappingNode map && child(map, "uri") instanceof ScalarNode uri) {
                StringBuilder text = new StringBuilder(uri.getValue());
                if (child(map, "parameters") instanceof MappingNode parameters) {
                    for (NodeTuple t : parameters.getValue()) {
                        if (t.getKeyNode() instanceof ScalarNode k && t.getValueNode() instanceof ScalarNode v) {
                            text.append('\n').append(k.getValue()).append('=').append(v.getValue());
                        }
                    }
                }
                endpoints.add(new Endpoint(consumer, dynamic, text.toString(), line(uri)));
                return true;
            }
            return false;
        }

        /** Every value under an EIP whose endpoint is an expression: the language is a key, or the value of one. */
        private void expression(Node node) {
            if (!expressions.add(node)) {
                return;
            }
            if (node instanceof ScalarNode s) {
                endpoints.add(new Endpoint(false, true, s.getValue(), line(s)));
            } else if (node instanceof MappingNode map) {
                map.getValue().forEach(t -> expression(t.getValueNode()));
            }
        }

        /** The uris under an EIP that sets a value in the message; one of the constant language is not dynamic. */
        private void messageValue(Node node, boolean dynamic) {
            if (!messageValues.add(node)) {
                return;
            }
            if (node instanceof ScalarNode s) {
                if (URI_IN_VALUE.matcher(s.getValue()).find()) {
                    endpoints.add(new Endpoint(false, dynamic, s.getValue(), line(s)));
                }
            } else if (node instanceof SequenceNode seq) {
                seq.getValue().forEach(n -> messageValue(n, dynamic));
            } else if (node instanceof MappingNode map) {
                for (NodeTuple t : map.getValue()) {
                    boolean constant = t.getKeyNode() instanceof ScalarNode k && "constant".equals(k.getValue());
                    messageValue(t.getValueNode(), dynamic && !constant);
                }
            }
        }

        /** The lines of the values under the node are not read. */
        private void unreadValues(Node node) {
            if (!values.add(node)) {
                return;
            }
            if (node instanceof ScalarNode s) {
                // a block scalar (| or >) ends at the start of the line after it
                boolean block = s.getScalarStyle() == DumperOptions.ScalarStyle.LITERAL
                        || s.getScalarStyle() == DumperOptions.ScalarStyle.FOLDED;
                int end = s.getEndMark().getLine() + (block ? 0 : 1);
                for (int line = line(s); line <= end; line++) {
                    unread.add(line);
                }
            } else if (node instanceof SequenceNode seq) {
                seq.getValue().forEach(this::unreadValues);
            } else if (node instanceof MappingNode map) {
                map.getValue().forEach(t -> unreadValues(t.getValueNode()));
            }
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
