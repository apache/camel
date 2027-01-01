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
package org.apache.camel.diagram;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.TreeMap;
import java.util.function.UnaryOperator;
import java.util.stream.Stream;

import org.apache.camel.diagram.TopologyLayoutEngine.TopologyEdgeInfo;
import org.apache.camel.diagram.TopologyLayoutEngine.TopologyLayoutEdge;
import org.apache.camel.diagram.TopologyLayoutEngine.TopologyLayoutNode;
import org.apache.camel.diagram.TopologyLayoutEngine.TopologyLayoutResult;
import org.apache.camel.diagram.TopologyLayoutEngine.TopologyNodeInfo;

/**
 * The error handling of a route topology, drawn in a frame of its own below the routes: the routes reached only when a
 * failure is handled (such as the target of a dead letter channel), and in a text diagram under each one where its
 * failures come from and how they are handled. There are no arrows into the frame: with a global error handler every
 * route would have one. The camel-jbang monitor, the diagram exports and the developer console draw it the same.
 *
 * @param topY     where the frame starts, in layout units (below the lowest route of the happy path)
 * @param routeIds the routes in the frame: reached only on error
 * @param paths    the error paths, into the routes of the frame and between routes of the happy path
 */
public record TopologyErrorFrame(int topY, Set<String> routeIds, List<ErrorPath> paths) {

    /** The title of the frame. */
    public static final String TITLE = "Error handling";

    // more routes than this that are handled the same are one line together
    private static final int MAX_SAME_LINES = 3;

    /**
     * An error path: the route sends to the target only when it handles a failure.
     *
     * @param via      what sends: errorHandler (a dead letter channel) or onException
     * @param handling what happens to the failure: handled, continued, notHandled, or null when a predicate decides
     */
    public record ErrorPath(String fromRouteId, String toRouteId, String via, String handling) {

        /** How the path reads in the frame: "dead letter, handled", "onException, not handled, ..." */
        public String label() {
            String how = "errorHandler".equals(via) ? "dead letter" : via;
            String what = handling == null
                    ? "decided at runtime"
                    : switch (handling) {
                        case "handled" -> "handled";
                        case "continued" -> "continued";
                        case "notHandled" -> "not handled, goes on to the caller";
                        default -> handling;
                    };
            return how + ", " + what;
        }
    }

    /** How the lines under a route of the frame are marked. */
    public enum LineStyle {
        /** For a terminal that draws Unicode: \u25c2 from a route, \u26a0 its own failures. */
        UNICODE,
        /** Plain ASCII: &lt; from a route, ! its own failures. */
        ASCII,
        /** For an image: in words. */
        TEXT
    }

    /**
     * The routes reached only on error: a target of an error path that is not reached in the normal flow.
     *
     * @see #reachedOnlyOnError
     */
    public static Set<String> errorOnlyRoutes(List<TopologyEdgeInfo> calls, List<TopologyEdgeInfo> errors) {
        Set<String> reached = reachedOnlyOnError(calls, errors);
        Set<String> answer = targets(errors);
        answer.retainAll(reached);
        return answer;
    }

    /**
     * All that is reached only on error: the targets of the error paths, and what these call, directly or through each
     * other, when the normal flow does not reach it. The routes for errors can call each other in a loop, such as to
     * try again later, and also send the message back to the start of the normal flow.
     *
     * @param  calls  the links that are calls, and to the external systems
     * @param  errors the error paths
     * @return        the routes, and the external systems when they are in the calls
     * @since         4.25
     */
    public static Set<String> reachedOnlyOnError(List<TopologyEdgeInfo> calls, List<TopologyEdgeInfo> errors) {
        Set<String> targets = targets(errors);
        Set<String> answer = reach(targets, calls);
        if (answer.isEmpty()) {
            return answer;
        }
        // the normal flow starts where no error leads to
        Set<String> starts = new HashSet<>();
        Stream.concat(calls.stream(), errors.stream()).map(e -> e.fromRouteId).filter(id -> !answer.contains(id))
                .forEach(starts::add);
        List<TopologyEdgeInfo> all = Stream.concat(calls.stream(), errors.stream()).toList();
        for (String target : targets) {
            if (!reach(starts, all).contains(target)) {
                // the failure comes from a route that is only seen as called from here: the message is sent back to it
                starts.addAll(sentBackTo(target, targets, calls, errors));
            }
        }
        answer.removeAll(reach(starts, calls));
        return answer;
    }

    /** The routes whose failures go to the target: the ones other applications can send to as well, else all. */
    private static Set<String> sentBackTo(
            String target, Set<String> targets, List<TopologyEdgeInfo> calls, List<TopologyEdgeInfo> errors) {
        Set<String> sources = new HashSet<>();
        errors.stream().filter(e -> target.equals(e.toRouteId) && !targets.contains(e.fromRouteId))
                .forEach(e -> sources.add(e.fromRouteId));
        Set<String> open = new HashSet<>();
        calls.stream().filter(e -> "external".equals(e.connectionType) && sources.contains(e.toRouteId))
                .forEach(e -> open.add(e.toRouteId));
        return open.isEmpty() ? sources : open;
    }

    private static Set<String> targets(List<TopologyEdgeInfo> errors) {
        Set<String> answer = new LinkedHashSet<>();
        errors.stream().map(e -> e.toRouteId).filter(Objects::nonNull).forEach(answer::add);
        return answer;
    }

    /** The given routes, and all that the links lead to from them. */
    private static Set<String> reach(Set<String> from, List<TopologyEdgeInfo> links) {
        Map<String, List<String>> next = new HashMap<>();
        links.forEach(e -> next.computeIfAbsent(e.fromRouteId, k -> new ArrayList<>()).add(e.toRouteId));
        Set<String> answer = new LinkedHashSet<>(from);
        Deque<String> todo = new ArrayDeque<>(from);
        while (!todo.isEmpty()) {
            for (String id : next.getOrDefault(todo.remove(), List.of())) {
                if (answer.add(id)) {
                    todo.add(id);
                }
            }
        }
        return answer;
    }

    /** The error paths of the error edges, once each. */
    public static List<ErrorPath> paths(List<TopologyEdgeInfo> errors) {
        return errors.stream().map(e -> new ErrorPath(e.fromRouteId, e.toRouteId, e.via, e.handling)).distinct()
                .toList();
    }

    /**
     * Marks the routes that are only reached on an error, for {@link TopologyLayoutEngine#layout} to place them at the
     * side, and for the diagram to draw them as such.
     *
     * @param nodes       the routes: the target of an error path gets {@link TopologyNodeInfo#onError}, and a route
     *                    that only these call {@link TopologyNodeInfo#calledOnError}
     * @param calls       the links that are calls, and to the external systems
     * @param errors      the error paths
     * @param description whether to name a route by its description
     */
    public static void mark(
            List<TopologyNodeInfo> nodes, List<TopologyEdgeInfo> calls, List<TopologyEdgeInfo> errors, boolean description) {
        Set<String> errorOnly = errorOnlyRoutes(calls, errors);
        Set<String> reached = reachedOnlyOnError(calls, errors);
        Map<String, String> names = new HashMap<>();
        if (description) {
            nodes.forEach(n -> addName(names, n.routeId, n.description));
        }
        for (TopologyNodeInfo node : nodes) {
            if (node.routeId != null && errorOnly.contains(node.routeId)) {
                // it can use the error handling that sends to it as well
                List<String> from = errors.stream().filter(e -> node.routeId.equals(e.toRouteId)).map(e -> e.fromRouteId)
                        .filter(id -> !node.routeId.equals(id)).distinct().toList();
                node.onError = switch (from.size()) {
                    case 0 -> "on error";
                    case 1 -> "on error, from " + names.getOrDefault(from.get(0), from.get(0));
                    default -> "on error, from " + from.size() + " routes";
                };
            } else {
                node.calledOnError = reached.contains(node.routeId) && !isExternal(node);
            }
        }
    }

    /** Whether a link is between routes that are only reached on an error, as {@link #mark} has marked them. */
    public static boolean isBetweenErrorRoutes(TopologyLayoutEdge edge) {
        return isErrorRoute(edge.from) && isErrorRoute(edge.to);
    }

    private static boolean isErrorRoute(TopologyLayoutNode node) {
        return node.onError != null || node.calledOnError;
    }

    /** How the {@link #lines} name a route: by its id, or with descriptions by its description when it has one. */
    public static UnaryOperator<String> namesOf(List<TopologyLayoutNode> nodes, boolean description) {
        Map<String, String> names = new HashMap<>();
        if (description) {
            nodes.forEach(n -> addName(names, n.routeId, n.description));
        }
        return id -> names.getOrDefault(id, id);
    }

    private static void addName(Map<String, String> names, String routeId, String description) {
        if (routeId != null && description != null && !description.isBlank()) {
            names.put(routeId, description);
        }
    }

    /**
     * The lines under a route of the frame: where its failures come from and how they are handled, one line per route
     * that sends there; its own failures coming back to it are on a line of their own.
     */
    public List<String> lines(String routeId, LineStyle style) {
        return lines(routeId, style, UnaryOperator.identity());
    }

    /**
     * The lines under a route of the frame: where its failures come from and how they are handled, one line per route
     * that sends there, or one line for them together when many are handled the same; its own failures coming back to
     * it are on a line of their own.
     *
     * @param names the name of a route by its id, such as its description
     */
    public List<String> lines(String routeId, LineStyle style, UnaryOperator<String> names) {
        Map<String, List<String>> bySource = new LinkedHashMap<>();
        for (ErrorPath p : paths) {
            if (routeId.equals(p.toRouteId())) {
                bySource.computeIfAbsent(p.fromRouteId(), k -> new ArrayList<>()).add(p.label());
            }
        }
        String and = style == LineStyle.ASCII ? "; " : " \u00b7 ";
        // how the failures are handled, and the routes that do it so
        Map<String, List<String>> byHandling = new LinkedHashMap<>();
        bySource.forEach((from, labels) -> {
            if (!from.equals(routeId)) {
                byHandling.computeIfAbsent(String.join(and, labels), k -> new ArrayList<>()).add(from);
            }
        });
        List<String> lines = new ArrayList<>();
        for (Map.Entry<String, List<String>> e : bySource.entrySet()) {
            String how = String.join(and, e.getValue());
            if (e.getKey().equals(routeId)) {
                lines.add(switch (style) {
                    case UNICODE -> "\u26a0 own failures: ";
                    case ASCII -> "! own failures: ";
                    case TEXT -> "own failures: ";
                } + how);
                continue;
            }
            List<String> same = byHandling.get(how);
            boolean together = same.size() > MAX_SAME_LINES;
            if (together && !same.get(0).equals(e.getKey())) {
                continue;
            }
            String from = together ? same.size() + " routes" : names.apply(e.getKey());
            lines.add(switch (style) {
                case UNICODE -> "\u25c2 ";
                case ASCII -> "< ";
                case TEXT -> "from ";
            } + from + ": " + how);
        }
        return lines;
    }

    /** The most lines under any route of the frame. */
    public int maxLines() {
        return routeIds.stream().mapToInt(id -> lines(id, LineStyle.TEXT).size()).max().orElse(0);
    }

    /** A layout with the routes of the frame in it, and the frame. */
    public record Placed(TopologyLayoutResult layout, TopologyErrorFrame frame) {
    }

    /**
     * The external systems only the routes in the frame use (such as where a dead letter channel parks the failed
     * messages), each under the first route that uses it, and the links in the frame: to them, and between its routes.
     */
    public record Externals(Map<String, List<TopologyNodeInfo>> byRoute, List<TopologyEdgeInfo> links) {

        /** No external systems in the frame. */
        public static final Externals NONE = new Externals(Map.of(), List.of());
    }

    /**
     * The external systems only the routes in the frame link to: they go into the frame, below their route.
     *
     * @param nodes     the routes and the external systems
     * @param calls     the links that are calls, and to the external systems
     * @param errorOnly the routes in the frame
     */
    public static Externals externals(List<TopologyNodeInfo> nodes, List<TopologyEdgeInfo> calls, Set<String> errorOnly) {
        Set<String> linked = new HashSet<>();
        for (TopologyEdgeInfo e : calls) {
            if (!errorOnly.contains(e.fromRouteId) && !errorOnly.contains(e.toRouteId)) {
                linked.add(e.fromRouteId);
                linked.add(e.toRouteId);
            }
        }
        Map<String, TopologyNodeInfo> byId = new HashMap<>();
        for (TopologyNodeInfo n : nodes) {
            byId.put(n.routeId, n);
        }
        Map<String, List<TopologyNodeInfo>> byRoute = new LinkedHashMap<>();
        Set<String> placed = new HashSet<>();
        List<TopologyEdgeInfo> links = new ArrayList<>();
        for (TopologyEdgeInfo e : calls) {
            TopologyNodeInfo target = byId.get(e.toRouteId);
            if (errorOnly.contains(e.fromRouteId) && errorOnly.contains(e.toRouteId)) {
                links.add(e);
            } else if (errorOnly.contains(e.fromRouteId) && target != null && isExternal(target)
                    && !linked.contains(e.toRouteId)) {
                if (placed.add(target.routeId)) {
                    byRoute.computeIfAbsent(e.fromRouteId, k -> new ArrayList<>()).add(target);
                }
                links.add(e);
            }
        }
        return new Externals(byRoute, links);
    }

    /** The routes reached only on error and the external systems only they use, taken out of a topology. */
    public record Taken(List<TopologyNodeInfo> routes, Externals externals) {
    }

    /**
     * Takes the routes reached only on error, and the external systems only they use, out of a topology that is laid
     * out on its own, for {@link #place}: they are removed from the nodes, and their links from the calls.
     *
     * @param nodes     the routes and the external systems
     * @param calls     the links that are calls, and to the external systems
     * @param errorOnly the routes reached only on error ({@link #reachedOnlyOnError})
     */
    public static Taken take(List<TopologyNodeInfo> nodes, List<TopologyEdgeInfo> calls, Set<String> errorOnly) {
        List<TopologyNodeInfo> routes = nodes.stream()
                .filter(n -> n.routeId != null && errorOnly.contains(n.routeId) && !isExternal(n)).toList();
        Set<String> taken = new HashSet<>();
        routes.forEach(n -> taken.add(n.routeId));
        Externals externals = externals(nodes, calls, Set.copyOf(taken));
        externals.byRoute().values().forEach(list -> list.forEach(n -> taken.add(n.routeId)));
        nodes.removeIf(n -> n.routeId != null && taken.contains(n.routeId));
        calls.removeIf(e -> taken.contains(e.fromRouteId) || taken.contains(e.toRouteId));
        return new Taken(routes, externals);
    }

    private static boolean isExternal(TopologyNodeInfo n) {
        return n.nodeType != null && n.nodeType.startsWith("external");
    }

    /**
     * Places the routes reached only on error in a row below the happy path, under the title of the frame, with room
     * below them for their lines.
     *
     * @param rowHeight the height of a line of text, in layout units
     */
    public static Placed place(
            TopologyLayoutResult happy, List<TopologyNodeInfo> errorNodes, List<ErrorPath> paths, int nodeW, int nodeH,
            int rowHeight) {
        return place(happy, errorNodes, Externals.NONE, paths, nodeW, nodeH, rowHeight);
    }

    /**
     * Places the routes reached only on error in a row below the happy path, under the title of the frame, with room
     * below them for their lines, and below that the routes and the external systems that only they reach.
     *
     * @param externals the external systems of the frame ({@link #externals})
     * @param rowHeight the height of a line of text, in layout units
     */
    public static Placed place(
            TopologyLayoutResult happy, List<TopologyNodeInfo> errorNodes, Externals externals, List<ErrorPath> paths,
            int nodeW, int nodeH, int rowHeight) {
        return place(happy, errorNodes, externals, paths, nodeW, nodeH, rowHeight, true);
    }

    private static Placed place(
            TopologyLayoutResult happy, List<TopologyNodeInfo> errorNodes, Externals externals, List<ErrorPath> paths,
            int nodeW, int nodeH, int rowHeight, boolean withLines) {
        if (errorNodes.isEmpty()) {
            // no route is reached only on error: no frame
            return new Placed(happy, new TopologyErrorFrame(happy.totalHeight, Set.of(), paths));
        }
        int bottom = 0;
        int minX = Integer.MAX_VALUE;
        int maxLayer = -1;
        for (TopologyLayoutNode n : happy.nodes) {
            bottom = Math.max(bottom, n.y + n.height);
            minX = Math.min(minX, n.x);
            maxLayer = Math.max(maxLayer, n.layer);
        }
        if (minX == Integer.MAX_VALUE) {
            minX = 0;
        }
        int frameTopY = happy.nodes.isEmpty() ? 2 * rowHeight : bottom + 3 * rowHeight;
        Set<String> ids = new LinkedHashSet<>();
        errorNodes.forEach(n -> ids.add(n.routeId));
        TopologyErrorFrame frame = new TopologyErrorFrame(frameTopY, ids, paths);

        // what is in the frame is laid out as a topology of its own, and then moved into it
        List<TopologyNodeInfo> content = new ArrayList<>(errorNodes);
        externals.byRoute().values().forEach(content::addAll);
        int scale = RouteDiagramLayoutEngine.SCALE;
        TopologyLayoutResult inner
                = new TopologyLayoutEngine(nodeW / scale, nodeH / scale).layoutLayers(content, externals.links());
        int left = inner.nodes.stream().mapToInt(n -> n.x).min().orElse(0);
        // the frame title, then the routes, with room for the line of a loop back to the first ones
        boolean loop = withLines && inner.edges.stream().anyMatch(e -> !e.selfLoop && e.to.layer == 0);
        int boxesY = frameTopY + (loop ? 4 : 2) * rowHeight;
        TreeMap<Integer, Integer> lines = new TreeMap<>();
        for (TopologyLayoutNode n : inner.nodes) {
            lines.merge(n.layer, withLines ? frame.lines(n.routeId, LineStyle.TEXT).size() : 0, Math::max);
        }
        Map<Integer, Integer> rows = new HashMap<>();
        int y = boxesY;
        int frameBottom = boxesY;
        for (Map.Entry<Integer, Integer> row : lines.entrySet()) {
            rows.put(row.getKey(), y);
            int below = row.getValue() > 0 ? (row.getValue() + 3) * rowHeight : 0;
            frameBottom = y + nodeH + Math.max(below, rowHeight);
            y += nodeH + Math.max(below, TopologyLayoutEngine.V_GAP);
        }
        if (withLines && inner.edges.stream().anyMatch(e -> e.backEdge && e.from.layer == lines.lastKey())) {
            // and the line of a loop that starts at the last ones
            frameBottom += 2 * rowHeight;
        }
        // room for the lines, which are wider than a box
        int step = withLines ? nodeW + nodeW / 2 : nodeW + TopologyLayoutEngine.H_GAP;
        int right = 0;
        for (TopologyLayoutNode n : inner.nodes) {
            n.x = minX + (int) ((long) (n.x - left) * step / (nodeW + TopologyLayoutEngine.H_GAP));
            n.y = rows.get(n.layer);
            n.layer += maxLayer + 1;
            right = Math.max(right, n.x + step);
        }

        List<TopologyLayoutNode> nodes = new ArrayList<>(happy.nodes);
        nodes.addAll(inner.nodes);
        List<TopologyLayoutEdge> edges = new ArrayList<>(happy.edges);
        edges.addAll(inner.edges);
        int totalHeight = Math.max(happy.totalHeight, frameBottom);
        int totalWidth = Math.max(happy.totalWidth, right);
        return new Placed(new TopologyLayoutResult(nodes, edges, totalWidth, totalHeight), frame);
    }

    /**
     * Lays out a topology with its error handling shown: the routes reached only on error go into the frame, with the
     * routes and the external systems that only they reach, and the other routes are laid out as usual above it.
     *
     * @param nodes     the routes, and the external systems when shown
     * @param calls     the links that are calls (and to the external systems)
     * @param errors    the error paths
     * @param rowHeight the height of a line of text, in layout units
     */
    public static Placed layout(
            TopologyLayoutEngine engine, List<TopologyNodeInfo> nodes, List<TopologyEdgeInfo> calls,
            List<TopologyEdgeInfo> errors, int rowHeight) {
        return layout(engine, nodes, calls, errors, rowHeight, true);
    }

    /**
     * Lays out a topology with its error handling shown, as
     * {@link #layout(TopologyLayoutEngine, List, List, List, int)}.
     *
     * @param withLines whether there is room for the {@link #lines} under the routes of the frame; an image has none,
     *                  as the boxes say it ({@link #mark})
     */
    public static Placed layout(
            TopologyLayoutEngine engine, List<TopologyNodeInfo> nodes, List<TopologyEdgeInfo> calls,
            List<TopologyEdgeInfo> errors, int rowHeight, boolean withLines) {
        Set<String> errorOnly = reachedOnlyOnError(calls, errors);
        nodes.stream().filter(TopologyErrorFrame::isExternal).forEach(n -> errorOnly.remove(n.routeId));
        List<TopologyNodeInfo> errorNodes = nodes.stream().filter(n -> errorOnly.contains(n.routeId)).toList();
        List<TopologyEdgeInfo> edges = calls.stream()
                .filter(e -> !errorOnly.contains(e.fromRouteId) && !errorOnly.contains(e.toRouteId)).toList();
        Set<String> linked = new HashSet<>();
        for (TopologyEdgeInfo e : edges) {
            linked.add(e.fromRouteId);
            linked.add(e.toRouteId);
        }
        List<TopologyNodeInfo> happy = nodes.stream()
                .filter(n -> !errorOnly.contains(n.routeId))
                .filter(n -> n.nodeType == null || !n.nodeType.startsWith("external") || linked.contains(n.routeId))
                .toList();
        TopologyLayoutResult layout = engine.layout(happy, edges);
        return place(layout, errorNodes, externals(nodes, calls, errorOnly), paths(errors), engine.getNodeWidth(),
                engine.getNodeHeight(), rowHeight, withLines);
    }
}
