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
package org.apache.camel.dsl.jbang.assist;

import java.io.StringReader;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Deque;
import java.util.HashMap;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.function.Supplier;

import javax.xml.stream.XMLInputFactory;
import javax.xml.stream.XMLStreamConstants;
import javax.xml.stream.XMLStreamException;
import javax.xml.stream.XMLStreamReader;

import org.apache.camel.LineNumberAware;
import org.apache.camel.NamedNode;
import org.apache.camel.catalog.CamelCatalog;
import org.apache.camel.dsl.jbang.assist.RouteOutline.EntryKind;
import org.apache.camel.dsl.jbang.assist.RouteOutline.NodeEntry;
import org.apache.camel.model.ChoiceDefinition;
import org.apache.camel.model.OtherwiseDefinition;
import org.apache.camel.model.ProcessorDefinition;
import org.apache.camel.model.RouteDefinition;
import org.apache.camel.model.TryDefinition;
import org.apache.camel.model.WhenDefinition;

/**
 * The nodes of the Java and XML DSL routes of a file, as the YAML scanner gives them for a YAML file. The file is read
 * into the Camel model as the route checks read it: a Java source by the Java DSL parser, without compiling or running
 * it.
 * <p/>
 * The model knows the line a node starts on, not where it ends. An XML node ends on the line of its end tag, which the
 * XML is read again for. A Java node with steps under it ends on the line before the next node that is not under it
 * (its next sibling, or the next step of an outer EIP), so a choice keeps its .end(); a step with no steps under it
 * ends on its own line, and a route on its last node.
 */
public final class ModelRouteNodeScanner {

    private static final int MAX_DEPTH = 50;

    private ModelRouteNodeScanner() {
    }

    /**
     * The nodes of the routes of a Java or XML DSL file; empty when the file is neither or cannot be read.
     *
     * @param javaSources the Java sources of the project by path, for the constants of other classes
     */
    public static List<NodeEntry> scan(
            String filePath, String fileName, String content, Map<String, Supplier<String>> javaSources,
            CamelCatalog catalog) {
        RouteModel model;
        try {
            model = RouteModel.read(fileName, content, catalog, javaSources);
        } catch (RuntimeException e) {
            return List.of();
        }
        if (model == null) {
            return List.of();
        }
        Map<Integer, Integer> xmlEnds = fileName.toLowerCase(Locale.ROOT).endsWith(".xml") ? xmlEndLines(content) : Map.of();
        List<NodeEntry> answer = new ArrayList<>();
        for (RouteDefinition r : model.routes()) {
            if (r.getInput() == null || r.getInput().getUri() == null) {
                continue;
            }
            int first = answer.size();
            String fromUri = YamlRouteNodeScanner.stripQueryParams(JavaRouteScanner.uri(r.getInput().getUri()));
            int fromLine = line(r.getInput(), line(r, 0));
            String routeId = YamlRouteNodeScanner.resolveRouteId(r.getRouteId(), fromUri);
            answer.add(new NodeEntry(EntryKind.ROUTE, routeId, fromUri, "route", fromUri, filePath, fromLine, 0, fromLine));
            Set<Object> seen = Collections.newSetFromMap(new IdentityHashMap<>());
            for (ProcessorDefinition<?> p : r.getOutputs()) {
                walk(p, routeId, filePath, fromLine, 1, answer, seen);
            }
            endLines(answer, first, xmlEnds, line(r, fromLine));
        }
        return answer;
    }

    /** The last line of the route and each of its nodes, from the given index of the list. */
    private static void endLines(List<NodeEntry> nodes, int first, Map<Integer, Integer> xmlEnds, int routeLine) {
        int routeEnd = 0;
        for (int i = first; i < nodes.size(); i++) {
            routeEnd = Math.max(routeEnd, nodes.get(i).lineIndex());
        }
        routeEnd = Math.max(routeEnd, xmlEnds.getOrDefault(routeLine, routeEnd));
        for (int i = first; i < nodes.size(); i++) {
            NodeEntry n = nodes.get(i);
            Integer xml = xmlEnds.get(n.lineIndex());
            int end;
            if (n.kind() == EntryKind.ROUTE) {
                end = routeEnd;
            } else if (xml != null) {
                end = xml;
            } else if (i + 1 < nodes.size() && nodes.get(i + 1).indent() > n.indent()) {
                // a node with steps under it: up to the next node that is not under it
                end = routeEnd;
                int deepest = n.lineIndex();
                for (int j = i + 1; j < nodes.size(); j++) {
                    NodeEntry m = nodes.get(j);
                    if (m.indent() <= n.indent()) {
                        end = m.lineIndex() - 1;
                        break;
                    }
                    deepest = Math.max(deepest, m.lineIndex());
                }
                end = Math.max(end, deepest);
            } else {
                end = n.lineIndex();
            }
            nodes.set(i, n.withEndLine(end));
        }
    }

    /**
     * The line of the end tag of each element of an XML document, by the line its start tag is on, from 0. Of the
     * elements that start on the same line, the outer one. Empty when the XML is not well-formed.
     */
    static Map<Integer, Integer> xmlEndLines(String content) {
        Map<Integer, Integer> answer = new HashMap<>();
        XMLInputFactory factory = XMLInputFactory.newFactory();
        factory.setProperty(XMLInputFactory.SUPPORT_DTD, false);
        factory.setProperty(XMLInputFactory.IS_SUPPORTING_EXTERNAL_ENTITIES, false);
        XMLStreamReader xml = null;
        try {
            xml = factory.createXMLStreamReader(new StringReader(content));
            Deque<Integer> open = new ArrayDeque<>();
            while (xml.hasNext()) {
                int event = xml.next();
                int line = Math.max(0, xml.getLocation().getLineNumber() - 1);
                if (event == XMLStreamConstants.START_ELEMENT) {
                    open.push(line);
                } else if (event == XMLStreamConstants.END_ELEMENT && !open.isEmpty()) {
                    answer.merge(open.pop(), line, Math::max);
                }
            }
        } catch (XMLStreamException | RuntimeException e) {
            // a file being edited may not be well-formed: its nodes end as Java nodes do
            return Map.of();
        } finally {
            if (xml != null) {
                try {
                    xml.close();
                } catch (XMLStreamException e) {
                    // ignore
                }
            }
        }
        return answer;
    }

    private static void walk(
            NamedNode p, String routeId, String filePath, int fromLine, int depth, List<NodeEntry> answer,
            Set<Object> seen) {
        if (p == null || depth > MAX_DEPTH || !seen.add(p)) {
            return;
        }
        answer.add(new NodeEntry(
                EntryKind.PROCESSOR, routeId, null, p.getShortName(), label(p), filePath, line(p, fromLine), depth,
                fromLine));
        for (NamedNode child : children(p)) {
            walk(child, routeId, filePath, fromLine, depth + 1, answer, seen);
        }
    }

    /** The nodes under a node: the when and otherwise of a choice are nodes of their own, as the diagram shows them. */
    private static List<NamedNode> children(NamedNode p) {
        List<NamedNode> answer = new ArrayList<>();
        if (p instanceof ChoiceDefinition choice) {
            answer.addAll(choice.getWhenClauses());
            if (choice.getOtherwise() != null) {
                answer.add(choice.getOtherwise());
            }
        } else if (p instanceof WhenDefinition when) {
            answer.addAll(when.getOutputs());
        } else if (p instanceof OtherwiseDefinition otherwise) {
            answer.addAll(otherwise.getOutputs());
        } else if (p instanceof ProcessorDefinition<?> pd) {
            answer.addAll(pd.getOutputs());
            if (pd instanceof TryDefinition t) {
                answer.addAll(t.getCatchClauses());
                if (t.getFinallyClause() != null) {
                    answer.add(t.getFinallyClause());
                }
            }
        }
        return answer;
    }

    /** The label of a node without its EIP name: filter[simple{...}] gives simple{...}. */
    static String label(NamedNode p) {
        if (p instanceof OtherwiseDefinition || p instanceof ChoiceDefinition) {
            // the when and otherwise of a choice are listed under it
            return "";
        }
        String label;
        try {
            label = p.getLabel();
        } catch (RuntimeException e) {
            return "";
        }
        if (label == null) {
            return "";
        }
        String name = p.getShortName();
        if (label.startsWith(name + "[") && label.endsWith("]")) {
            label = label.substring(name.length() + 1, label.length() - 1);
        }
        return label.replace('\n', ' ');
    }

    /** The line of a node from 0, or the fallback when the model does not know it. */
    private static int line(Object node, int fallback) {
        if (node instanceof LineNumberAware n && n.getLineNumber() > 0) {
            return n.getLineNumber() - 1;
        }
        return fallback;
    }
}
