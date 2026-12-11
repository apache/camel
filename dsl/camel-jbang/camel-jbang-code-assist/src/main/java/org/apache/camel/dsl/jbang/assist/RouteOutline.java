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

import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.function.Supplier;

import org.apache.camel.catalog.CamelCatalog;

/**
 * The outline of the routes of a file: each route and its steps (EIPs and endpoints), with the line a node starts on
 * and the line it ends on. It is what Go to Node and the route tree of an editor list, and what an editor folds.
 * <p/>
 * YAML is read line by line, so a file being edited still has an outline. Java and XML are read into the Camel model as
 * the route checks read them: a Java source by the Java DSL parser, without compiling or running it.
 */
public final class RouteOutline {

    /** A route, or a step of a route. */
    public enum EntryKind {
        ROUTE,
        PROCESSOR
    }

    /**
     * A route or a step of the outline. The lines are from 0.
     *
     * @param kind          a route, or a step of one
     * @param routeId       the id of the route, else the one derived from its from endpoint
     * @param fromUri       the from endpoint of a route without its query; null for a step
     * @param type          the EIP or endpoint of a step (to, filter, when...); route for a route
     * @param label         what the step does: its endpoint, expression or message; the from endpoint for a route
     * @param filePath      the file
     * @param lineIndex     the line the route or step starts on: where Go to Node goes (the from of a route)
     * @param indent        the depth of a step in its route, from 1; 0 for a route
     * @param routeFromLine the line of the from of the route
     * @param endLine       the last line of the route or step, with the steps under it; lineIndex when it has one line
     */
    public record NodeEntry(
            EntryKind kind,
            String routeId,
            String fromUri,
            String type,
            String label,
            String filePath,
            int lineIndex,
            int indent,
            int routeFromLine,
            int endLine) {

        /** A node of a single line. */
        public NodeEntry(EntryKind kind, String routeId, String fromUri, String type, String label, String filePath,
                         int lineIndex, int indent, int routeFromLine) {
            this(kind, routeId, fromUri, type, label, filePath, lineIndex, indent, routeFromLine, lineIndex);
        }

        /** Whether the node spans more lines than its first one, so an editor can fold it. */
        public boolean foldable() {
            return endLine > lineIndex;
        }

        /** The node ending on the given line. */
        public NodeEntry withEndLine(int line) {
            return new NodeEntry(
                    kind, routeId, fromUri, type, label, filePath, lineIndex, indent, routeFromLine,
                    Math.max(lineIndex, line));
        }
    }

    private RouteOutline() {
    }

    /**
     * The outline of a route file: a YAML, XML or Java DSL file.
     *
     * @param  filePath    the path the nodes carry
     * @param  fileName    the name of the file, whose extension says the DSL
     * @param  content     the content of the file
     * @param  javaSources the Java sources of the project by path, for the constants of other classes; may be null
     * @param  catalog     the catalog, for the endpoint DSL of a Java route; may be null
     * @return             the routes, each followed by its steps in the order of the file; empty for another file
     */
    public static List<NodeEntry> of(
            String filePath, String fileName, String content, Map<String, Supplier<String>> javaSources,
            CamelCatalog catalog) {
        if (fileName == null || content == null) {
            return List.of();
        }
        String name = fileName.toLowerCase(Locale.ROOT);
        if (name.endsWith(".yaml") || name.endsWith(".yml")) {
            return YamlRouteNodeScanner.scanLines(content.lines().toList(), filePath);
        }
        if (name.endsWith(".xml") || name.endsWith(".java")) {
            return ModelRouteNodeScanner.scan(
                    filePath, fileName, content, javaSources != null ? javaSources : Map.of(), catalog);
        }
        return List.of();
    }
}
