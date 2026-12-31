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

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.TreeMap;

/**
 * Layered directed graph layout engine for route topology diagrams. Uses a simplified Sugiyama algorithm: layer
 * assignment, crossing minimization, and coordinate assignment.
 *
 * When external endpoint nodes are present (nodeType "external-in" or "external-out"), the layout uses a three-band
 * approach: consumers at top, routes in middle, producers at bottom.
 */
public class TopologyLayoutEngine {

    static final int SCALE = RouteDiagramLayoutEngine.SCALE;
    static final int V_GAP = 50 * SCALE;
    static final int H_GAP = 30 * SCALE;
    static final int BAND_GAP = 80 * SCALE;
    static final int PADDING = RouteDiagramLayoutEngine.PADDING;
    public static final int DEFAULT_NODE_WIDTH = 180;
    static final int DEFAULT_NODE_HEIGHT = 40;
    public static final int DEFAULT_FONT_SIZE = 12;

    private final int nodeWidth;
    private final int nodeHeight;

    public TopologyLayoutEngine() {
        this(DEFAULT_NODE_WIDTH);
    }

    public TopologyLayoutEngine(int nodeWidth) {
        this(nodeWidth, DEFAULT_NODE_HEIGHT);
    }

    /**
     * @param nodeHeight the height of the boxes, such as the {@link TopologyImageRenderer#nodeHeight} for their text
     */
    public TopologyLayoutEngine(int nodeWidth, int nodeHeight) {
        this.nodeWidth = nodeWidth * SCALE;
        this.nodeHeight = Math.max(DEFAULT_NODE_HEIGHT, nodeHeight) * SCALE;
    }

    public int getNodeWidth() {
        return nodeWidth;
    }

    public int getNodeHeight() {
        return nodeHeight;
    }

    public TopologyLayoutResult layout(List<TopologyNodeInfo> nodes, List<TopologyEdgeInfo> edges) {
        if (nodes.isEmpty()) {
            return new TopologyLayoutResult(Collections.emptyList(), Collections.emptyList(), 0, 0);
        }
        Set<String> aside = onlyOnError(nodes, edges);
        return aside.isEmpty() || aside.size() == nodes.size() ? layoutLayers(nodes, edges) : layoutAside(nodes, edges, aside);
    }

    /**
     * The routes that are only reached on an error ({@link TopologyErrorFrame#mark}), and the external systems that
     * only they send to.
     */
    private static Set<String> onlyOnError(List<TopologyNodeInfo> nodes, List<TopologyEdgeInfo> edges) {
        Set<String> answer = new HashSet<>();
        for (TopologyNodeInfo n : nodes) {
            if (n.onError != null || n.calledOnError) {
                answer.add(n.routeId);
            }
        }
        if (answer.isEmpty()) {
            return answer;
        }
        Set<String> systems = new HashSet<>();
        for (TopologyNodeInfo n : nodes) {
            if (n.nodeType != null && n.nodeType.startsWith("external")) {
                systems.add(n.routeId);
            }
        }
        Set<String> used = new HashSet<>();
        for (TopologyEdgeInfo e : edges) {
            if (!answer.contains(e.fromRouteId)) {
                used.add(e.fromRouteId);
                used.add(e.toRouteId);
            }
        }
        for (TopologyEdgeInfo e : edges) {
            if (answer.contains(e.fromRouteId) && systems.contains(e.toRouteId) && !used.contains(e.toRouteId)) {
                answer.add(e.toRouteId);
            }
        }
        return answer;
    }

    /**
     * Lays out the other routes as if there was no error handling, and then the routes that are only reached on an
     * error at the right, from the first row of the routes: they do not move the other routes, the diagram gets wider
     * when there is no room.
     */
    private TopologyLayoutResult layoutAside(
            List<TopologyNodeInfo> nodes, List<TopologyEdgeInfo> edges, Set<String> aside) {
        TopologyLayoutResult main = layoutLayers(
                nodes.stream().filter(n -> !aside.contains(n.routeId)).toList(),
                edges.stream().filter(e -> !aside.contains(e.fromRouteId) && !aside.contains(e.toRouteId)).toList());
        TopologyLayoutResult side = layoutLayers(
                nodes.stream().filter(n -> aside.contains(n.routeId)).toList(),
                edges.stream().filter(e -> aside.contains(e.fromRouteId) && aside.contains(e.toRouteId)).toList());

        // the rows of the diagram, by the layer
        TreeMap<Integer, Integer> rows = new TreeMap<>();
        main.nodes.forEach(n -> rows.put(n.layer, n.y));
        int first = main.nodes.stream().filter(n -> !"external-in".equals(n.nodeType)).mapToInt(n -> n.layer).min().orElse(0);
        int right = main.nodes.stream().mapToInt(n -> n.x + n.width).max().orElse(0);
        int rowRight = main.nodes.stream().filter(n -> n.layer == first).mapToInt(n -> n.x + n.width).max().orElse(0);
        int sideLeft = side.nodes.stream().mapToInt(n -> n.x).min().orElse(0);
        int sideWidth = side.nodes.stream().mapToInt(n -> n.x + n.width).max().orElse(0) - sideLeft;
        boolean oneRow = side.nodes.stream().allMatch(n -> n.layer == 0);
        int left = oneRow ? Math.max(right - sideWidth, rowRight + 2 * H_GAP) : right + 2 * H_GAP;

        List<TopologyLayoutNode> layoutNodes = new ArrayList<>(main.nodes);
        side.nodes.stream().sorted(Comparator.comparingInt(n -> n.layer)).forEach(n -> {
            n.x += left - sideLeft;
            n.layer += first;
            n.y = rows.computeIfAbsent(n.layer, l -> rows.lastEntry().getValue() + nodeHeight + V_GAP);
            layoutNodes.add(n);
        });

        List<TopologyLayoutEdge> layoutEdges = new ArrayList<>(main.edges);
        layoutEdges.addAll(side.edges);
        Map<String, TopologyLayoutNode> byId = new HashMap<>();
        layoutNodes.forEach(n -> byId.put(n.routeId, n));
        for (TopologyEdgeInfo e : edges) {
            TopologyLayoutNode from = byId.get(e.fromRouteId);
            TopologyLayoutNode to = byId.get(e.toRouteId);
            // a route for errors that sends to a route of the normal flow
            if (from != null && to != null && aside.contains(e.fromRouteId) && !aside.contains(e.toRouteId)) {
                layoutEdges.add(new TopologyLayoutEdge(
                        from, to, e.endpoint, e.connectionType, from.layer >= to.layer, false, e.reply, e.poll));
            }
        }
        int totalWidth = layoutNodes.stream().mapToInt(n -> n.x + n.width).max().orElse(0) + PADDING;
        int totalHeight = layoutNodes.stream().mapToInt(n -> n.y + n.height).max().orElse(0) + PADDING;
        return new TopologyLayoutResult(layoutNodes, layoutEdges, totalWidth, totalHeight);
    }

    TopologyLayoutResult layoutLayers(List<TopologyNodeInfo> nodes, List<TopologyEdgeInfo> edges) {

        // Separate external nodes from route nodes
        List<TopologyNodeInfo> externalInNodes = new ArrayList<>();
        List<TopologyNodeInfo> externalOutNodes = new ArrayList<>();
        List<TopologyNodeInfo> routeNodes = new ArrayList<>();
        for (TopologyNodeInfo n : nodes) {
            if ("external-in".equals(n.nodeType)) {
                externalInNodes.add(n);
            } else if ("external-out".equals(n.nodeType)) {
                externalOutNodes.add(n);
            } else {
                routeNodes.add(n);
            }
        }

        Map<String, TopologyNodeInfo> nodeMap = new HashMap<>();
        for (TopologyNodeInfo n : nodes) {
            nodeMap.put(n.routeId, n);
        }

        Map<String, List<String>> successors = new HashMap<>();
        Map<String, List<String>> predecessors = new HashMap<>();
        for (TopologyNodeInfo n : nodes) {
            successors.put(n.routeId, new ArrayList<>());
            predecessors.put(n.routeId, new ArrayList<>());
        }
        for (TopologyEdgeInfo e : edges) {
            if (nodeMap.containsKey(e.fromRouteId) && nodeMap.containsKey(e.toRouteId)) {
                successors.get(e.fromRouteId).add(e.toRouteId);
                predecessors.get(e.toRouteId).add(e.fromRouteId);
            }
        }

        boolean hasExternalIn = !externalInNodes.isEmpty();
        boolean hasExternalOut = !externalOutNodes.isEmpty();

        // Layer assignment for route nodes only
        Map<String, Integer> layers = assignRouteLayers(routeNodes, successors, predecessors);

        // Shift route layers to make room for external-in band
        if (hasExternalIn) {
            for (Map.Entry<String, Integer> entry : layers.entrySet()) {
                entry.setValue(entry.getValue() + 1);
            }
        }

        // Place external-in nodes at layer 0
        for (TopologyNodeInfo n : externalInNodes) {
            layers.put(n.routeId, 0);
        }

        // Place external-out nodes at max route layer + 1
        int maxRouteLayer = layers.values().stream()
                .filter(l -> !externalOutNodes.stream().anyMatch(n -> layers.getOrDefault(n.routeId, -1).equals(l)))
                .mapToInt(Integer::intValue).max().orElse(0);
        int outLayer = maxRouteLayer + 1;
        for (TopologyNodeInfo n : externalOutNodes) {
            layers.put(n.routeId, outLayer);
        }

        // Group nodes by layer
        int maxLayer = layers.values().stream().mapToInt(Integer::intValue).max().orElse(0);
        List<List<String>> layerGroups = new ArrayList<>();
        for (int i = 0; i <= maxLayer; i++) {
            layerGroups.add(new ArrayList<>());
        }
        for (TopologyNodeInfo n : nodes) {
            int layer = layers.getOrDefault(n.routeId, 0);
            layerGroups.get(layer).add(n.routeId);
        }

        // Minimize crossings (barycenter heuristic), but keep the routes that a route calls in the order of the calls
        List<List<List<String>>> callOrders = new ArrayList<>();
        for (List<String> layer : layerGroups) {
            callOrders.add(callOrders(layer, nodeMap, successors, predecessors));
        }
        int externalInLayer = hasExternalIn ? 0 : -1;
        int externalOutLayer = hasExternalOut ? outLayer : -1;
        minimizeCrossings(layerGroups, callOrders, successors, predecessors, externalInLayer, externalOutLayer);

        // Assign coordinates with extra gap between bands
        Map<String, TopologyLayoutNode> layoutNodes
                = assignCoordinates(layerGroups, nodeMap, externalInLayer, externalOutLayer);

        // Build layout edges
        List<TopologyLayoutEdge> layoutEdges = new ArrayList<>();
        for (TopologyEdgeInfo e : edges) {
            TopologyLayoutNode from = layoutNodes.get(e.fromRouteId);
            TopologyLayoutNode to = layoutNodes.get(e.toRouteId);
            if (from != null && to != null) {
                boolean backEdge = layers.getOrDefault(e.fromRouteId, 0) >= layers.getOrDefault(e.toRouteId, 0)
                        && !e.fromRouteId.equals(e.toRouteId);
                boolean selfLoop = e.fromRouteId.equals(e.toRouteId);
                layoutEdges.add(new TopologyLayoutEdge(
                        from, to, e.endpoint, e.connectionType, backEdge, selfLoop, e.reply, e.poll));
            }
        }

        int totalWidth = layoutNodes.values().stream().mapToInt(n -> n.x + nodeWidth).max().orElse(0) + PADDING;
        int totalHeight = layoutNodes.values().stream().mapToInt(n -> n.y + n.height).max().orElse(0) + PADDING;

        return new TopologyLayoutResult(
                new ArrayList<>(layoutNodes.values()), layoutEdges, totalWidth, totalHeight);
    }

    private Map<String, Integer> assignRouteLayers(
            List<TopologyNodeInfo> routeNodes,
            Map<String, List<String>> successors,
            Map<String, List<String>> predecessors) {

        Map<String, Integer> layers = new HashMap<>();
        Set<String> routeIds = new HashSet<>();
        for (TopologyNodeInfo n : routeNodes) {
            routeIds.add(n.routeId);
        }

        // Triggers and nodes with no route predecessors go to layer 0
        Set<String> assigned = new HashSet<>();
        for (TopologyNodeInfo n : routeNodes) {
            boolean hasRoutePredecessor = predecessors.get(n.routeId).stream().anyMatch(routeIds::contains);
            if ("trigger".equals(n.nodeType) || !hasRoutePredecessor) {
                layers.put(n.routeId, 0);
                assigned.add(n.routeId);
            }
        }

        // If nothing assigned (all cycles), pick first node
        if (assigned.isEmpty() && !routeNodes.isEmpty()) {
            layers.put(routeNodes.get(0).routeId, 0);
            assigned.add(routeNodes.get(0).routeId);
        }

        // a link that closes a loop does not move its target down, as the routes of the loop would move down forever
        Map<String, Set<String>> loops = new HashMap<>();
        Set<String> visited = new HashSet<>();
        for (TopologyNodeInfo n : routeNodes) {
            if (assigned.contains(n.routeId)) {
                findLoops(n.routeId, successors, visited, new HashSet<>(), loops);
            }
        }

        // BFS-style layer assignment (only follow edges to other route nodes)
        boolean changed = true;
        while (changed) {
            changed = false;
            for (TopologyNodeInfo n : routeNodes) {
                if (assigned.contains(n.routeId)) {
                    for (String succ : successors.get(n.routeId)) {
                        if (succ.equals(n.routeId) || !routeIds.contains(succ)
                                || loops.getOrDefault(n.routeId, Set.of()).contains(succ)) {
                            continue;
                        }
                        int newLayer = layers.get(n.routeId) + 1;
                        if (!assigned.contains(succ) || layers.get(succ) < newLayer) {
                            layers.put(succ, newLayer);
                            assigned.add(succ);
                            changed = true;
                        }
                    }
                }
            }
        }

        // Handle any unassigned route nodes (isolated or in pure cycles)
        for (TopologyNodeInfo n : routeNodes) {
            layers.putIfAbsent(n.routeId, 0);
        }

        return layers;
    }

    /** Finds the links back to a route on the way from the start (depth-first). */
    private static void findLoops(
            String routeId, Map<String, List<String>> successors, Set<String> visited, Set<String> way,
            Map<String, Set<String>> loops) {
        if (!visited.add(routeId)) {
            return;
        }
        way.add(routeId);
        for (String succ : successors.get(routeId)) {
            if (way.contains(succ)) {
                loops.computeIfAbsent(routeId, k -> new HashSet<>()).add(succ);
            } else {
                findLoops(succ, successors, visited, way, loops);
            }
        }
        way.remove(routeId);
    }

    /**
     * The nodes of a layer that are called by the same routes, in the order these are called. A node that no other node
     * of the layer has its callers in common with is not included.
     */
    private static List<List<String>> callOrders(
            List<String> layer, Map<String, TopologyNodeInfo> nodeMap,
            Map<String, List<String>> successors, Map<String, List<String>> predecessors) {

        Map<Set<String>, List<String>> byCallers = new LinkedHashMap<>();
        for (String nodeId : layer) {
            Set<String> callers = new LinkedHashSet<>(predecessors.get(nodeId));
            callers.removeIf(c -> c.equals(nodeId) || "external-in".equals(nodeMap.get(c).nodeType));
            if (!callers.isEmpty()) {
                byCallers.computeIfAbsent(callers, k -> new ArrayList<>()).add(nodeId);
            }
        }
        List<List<String>> answer = new ArrayList<>();
        byCallers.forEach((callers, called) -> {
            if (called.size() > 1) {
                List<String> calls = successors.get(callers.iterator().next());
                called.sort(Comparator.comparingInt(calls::indexOf));
                answer.add(called);
            }
        });
        return answer;
    }

    /** Puts the nodes in the order they are called, in the places that they have together. */
    private static void keepCallOrders(List<String> layer, List<List<String>> callOrders) {
        for (List<String> called : callOrders) {
            Set<String> ids = new HashSet<>(called);
            Iterator<String> next = called.iterator();
            layer.replaceAll(id -> ids.contains(id) ? next.next() : id);
        }
    }

    private void minimizeCrossings(
            List<List<String>> layerGroups,
            List<List<List<String>>> callOrders,
            Map<String, List<String>> successors,
            Map<String, List<String>> predecessors,
            int externalInLayer, int externalOutLayer) {

        // Barycenter heuristic: order nodes by average position of neighbors in adjacent layer, and take the best order
        // on the way: the last one is not always, as each pass looks at the layer on one side only
        List<List<String>> best = null;
        long[] fewest = null;
        for (int pass = 0; pass < 8; pass++) {
            boolean forward = pass % 2 == 0;
            for (int n = 1; n < layerGroups.size(); n++) {
                int i = forward ? n : layerGroups.size() - 1 - n;
                if (i != externalInLayer && i != externalOutLayer) {
                    orderByBarycenter(layerGroups.get(i), List.of(layerGroups.get(forward ? i - 1 : i + 1)),
                            forward ? predecessors : successors);
                    keepCallOrders(layerGroups.get(i), callOrders.get(i));
                }
            }
            // the routes that use the external systems can be in any layer
            if (externalInLayer >= 0) {
                orderByBarycenter(layerGroups.get(externalInLayer), layerGroups, successors);
            }
            if (externalOutLayer >= 0) {
                orderByBarycenter(layerGroups.get(externalOutLayer), layerGroups, predecessors);
                keepCallOrders(layerGroups.get(externalOutLayer), callOrders.get(externalOutLayer));
            }
            long[] crossings = crossings(layerGroups, successors, predecessors, externalInLayer, externalOutLayer);
            if (best == null || Arrays.compare(crossings, fewest) < 0) {
                fewest = crossings;
                best = layerGroups.stream().map(l -> (List<String>) new ArrayList<>(l)).toList();
            }
        }
        for (int i = 0; i < layerGroups.size(); i++) {
            Collections.copy(layerGroups.get(i), best.get(i));
        }
    }

    /**
     * How many lines cross, and then how far they go sideways: the lines between the layers next to each other, and all
     * lines of the external systems.
     */
    private static long[] crossings(
            List<List<String>> layerGroups, Map<String, List<String>> successors, Map<String, List<String>> predecessors,
            int externalInLayer, int externalOutLayer) {
        long[] answer = new long[2];
        if (externalInLayer >= 0) {
            addCrossings(answer, layerGroups, layerGroups.get(externalInLayer), predecessors);
        }
        for (int i = 1; i < layerGroups.size(); i++) {
            if (i == externalOutLayer) {
                addCrossings(answer, layerGroups, layerGroups.get(i), successors);
            } else if (i - 1 != externalInLayer) {
                addCrossings(answer, List.of(layerGroups.get(i - 1)), layerGroups.get(i), successors);
            }
        }
        return answer;
    }

    /** Adds the lines from the other layers to a layer. */
    private static void addCrossings(
            long[] answer, List<List<String>> others, List<String> layer, Map<String, List<String>> neighbors) {
        Map<String, Integer> indexes = new HashMap<>();
        for (int i = 0; i < layer.size(); i++) {
            indexes.put(layer.get(i), i);
        }
        // the lines from left to right, together when they start at the same position in different layers
        Map<Integer, List<Integer>> lines = new TreeMap<>();
        positions(others).forEach((nodeId, position) -> neighbors.get(nodeId).stream().distinct()
                .map(indexes::get).filter(Objects::nonNull)
                .forEach(target -> lines.computeIfAbsent(position, k -> new ArrayList<>()).add(target)));
        // how many lines end at each position, of the nodes left of this one
        long[] ends = new long[layer.size()];
        lines.forEach((position, targets) -> {
            for (int target : targets) {
                for (int t = target + 1; t < ends.length; t++) {
                    answer[0] += ends[t];
                }
                answer[1] += Math.abs(position(target, layer.size()) - position);
            }
            targets.forEach(target -> ends[target]++);
        });
    }

    /** The positions of the nodes from left to right, that can be compared between the layers. */
    private static Map<String, Integer> positions(List<List<String>> layers) {
        Map<String, Integer> answer = new HashMap<>();
        for (List<String> layer : layers) {
            for (int i = 0; i < layer.size(); i++) {
                answer.put(layer.get(i), position(i, layer.size()));
            }
        }
        return answer;
    }

    /** The position from the middle, in half boxes, as the layers are centered. */
    private static int position(int index, int size) {
        return 2 * index - size + 1;
    }

    private static void orderByBarycenter(
            List<String> layer, List<List<String>> referenceLayers, Map<String, List<String>> neighbors) {

        Map<String, Integer> positions = positions(referenceLayers);
        Map<String, Double> barycenters = new HashMap<>();
        for (String nodeId : layer) {
            barycenters.put(nodeId, neighbors.get(nodeId).stream()
                    .map(positions::get).filter(Objects::nonNull)
                    .mapToInt(Integer::intValue).average().orElse(Double.MAX_VALUE));
        }
        layer.sort(Comparator.comparingDouble(barycenters::get));
    }

    private Map<String, TopologyLayoutNode> assignCoordinates(
            List<List<String>> layerGroups,
            Map<String, TopologyNodeInfo> nodeMap,
            int externalInLayer,
            int externalOutLayer) {

        Map<String, TopologyLayoutNode> layoutNodes = new HashMap<>();

        // Find widest layer for centering
        int maxLayerWidth = 0;
        for (List<String> layer : layerGroups) {
            int width = layer.size() * (nodeWidth + H_GAP) - H_GAP;
            maxLayerWidth = Math.max(maxLayerWidth, width);
        }

        int cumulativeY = PADDING;
        for (int layerIdx = 0; layerIdx < layerGroups.size(); layerIdx++) {
            List<String> layer = layerGroups.get(layerIdx);
            int layerWidth = layer.size() * (nodeWidth + H_GAP) - H_GAP;
            int startX = PADDING + (maxLayerWidth - layerWidth) / 2;

            for (int i = 0; i < layer.size(); i++) {
                String routeId = layer.get(i);
                TopologyNodeInfo info = nodeMap.get(routeId);
                int x = startX + i * (nodeWidth + H_GAP);
                TopologyLayoutNode ln = new TopologyLayoutNode(
                        routeId, info.description, info.from, info.nodeType, info.connectionType,
                        x, cumulativeY, nodeWidth, nodeHeight, layerIdx);
                ln.fromScheme = info.fromScheme;
                ln.onError = info.onError;
                ln.calledOnError = info.calledOnError;
                ln.exchangesTotal = info.exchangesTotal;
                ln.exchangesFailed = info.exchangesFailed;
                layoutNodes.put(routeId, ln);
            }

            // Add vertical gap; use larger gap at band boundaries
            int gap = V_GAP;
            if (layerIdx == externalInLayer || (externalOutLayer >= 0 && layerIdx == externalOutLayer - 1)) {
                gap = BAND_GAP;
            }
            cumulativeY += nodeHeight + gap;
        }

        return layoutNodes;
    }

    // Input data structures
    public static class TopologyNodeInfo {
        public String routeId;
        public String description;
        public String from;
        public String fromScheme;
        public String nodeType;
        public String connectionType;
        // for a route that is only reached on an error: from which routes, else null (see TopologyErrorFrame.mark)
        public String onError;
        // whether only the routes that are reached on an error call it (see TopologyErrorFrame.mark)
        public boolean calledOnError;
        public long exchangesTotal;
        public long exchangesFailed;
    }

    public static class TopologyEdgeInfo {
        public String fromRouteId;
        public String toRouteId;
        public String endpoint;
        public String connectionType;
        // call, or error for an error path (sent to only when the route handles a failure)
        public String kind = "call";
        // for an error path: errorHandler or onException
        public String via;
        // for an error path: handled, continued or notHandled (null when a predicate decides)
        public String handling;
        // whether the source route waits for the answer of the target route (a direct call, a request-reply over a
        // broker) rather than handing the message off
        public boolean reply;
        // whether the route reads from the external system (poll, pollEnrich), and does not send to it
        public boolean poll;

        public boolean isErrorPath() {
            return "error".equals(kind);
        }
    }

    // Layout output
    public static class TopologyLayoutNode {
        public final String routeId;
        public final String description;
        public final String from;
        public final String nodeType;
        public final String connectionType;
        // the scheme of from, also when that is a property placeholder; null when it is not known
        public String fromScheme;
        // for a route that is only reached on an error: from which routes, else null
        public String onError;
        // whether only the routes that are reached on an error call it
        public boolean calledOnError;
        public int x;
        public int y;
        public int width;
        public int height;
        public int layer;
        public long exchangesTotal;
        public long exchangesFailed;

        public TopologyLayoutNode(
                                  String routeId, String description, String from, String nodeType, String connectionType,
                                  int x, int y, int width, int height, int layer) {
            this.routeId = routeId;
            this.description = description;
            this.from = from;
            this.nodeType = nodeType;
            this.connectionType = connectionType;
            this.x = x;
            this.y = y;
            this.width = width;
            this.height = height;
            this.layer = layer;
        }
    }

    public static class TopologyLayoutEdge {
        public final TopologyLayoutNode from;
        public final TopologyLayoutNode to;
        public final String endpoint;
        public final String connectionType;
        public final boolean backEdge;
        public final boolean selfLoop;
        // whether the source route waits for the answer of the target route
        public final boolean reply;
        // whether the source route reads from the target, an external system: the arrow points up, to the route
        public final boolean poll;

        public TopologyLayoutEdge(
                                  TopologyLayoutNode from, TopologyLayoutNode to,
                                  String endpoint, String connectionType,
                                  boolean backEdge, boolean selfLoop) {
            this(from, to, endpoint, connectionType, backEdge, selfLoop, false);
        }

        public TopologyLayoutEdge(
                                  TopologyLayoutNode from, TopologyLayoutNode to,
                                  String endpoint, String connectionType,
                                  boolean backEdge, boolean selfLoop, boolean reply) {
            this(from, to, endpoint, connectionType, backEdge, selfLoop, reply, false);
        }

        public TopologyLayoutEdge(
                                  TopologyLayoutNode from, TopologyLayoutNode to,
                                  String endpoint, String connectionType,
                                  boolean backEdge, boolean selfLoop, boolean reply, boolean poll) {
            this.from = from;
            this.to = to;
            this.endpoint = endpoint;
            this.connectionType = connectionType;
            this.backEdge = backEdge;
            this.selfLoop = selfLoop;
            this.reply = reply;
            this.poll = poll;
        }
    }

    public static class TopologyLayoutResult {
        public final List<TopologyLayoutNode> nodes;
        public final List<TopologyLayoutEdge> edges;
        public final int totalWidth;
        public final int totalHeight;

        public TopologyLayoutResult(
                                    List<TopologyLayoutNode> nodes, List<TopologyLayoutEdge> edges,
                                    int totalWidth, int totalHeight) {
            this.nodes = nodes;
            this.edges = edges;
            this.totalWidth = totalWidth;
            this.totalHeight = totalHeight;
        }
    }

}
