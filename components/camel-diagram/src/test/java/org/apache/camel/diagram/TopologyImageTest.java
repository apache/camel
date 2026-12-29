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

import java.awt.image.BufferedImage;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.Set;
import java.util.stream.Collectors;

import org.apache.camel.diagram.RouteDiagramRenderer.DiagramColors;
import org.apache.camel.diagram.TopologyLayoutEngine.TopologyEdgeInfo;
import org.apache.camel.diagram.TopologyLayoutEngine.TopologyLayoutEdge;
import org.apache.camel.diagram.TopologyLayoutEngine.TopologyLayoutNode;
import org.apache.camel.diagram.TopologyLayoutEngine.TopologyLayoutResult;
import org.apache.camel.diagram.TopologyLayoutEngine.TopologyNodeInfo;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTimeoutPreemptively;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * CAMEL-28981: the text of a topology image is wrapped in its box, and its lines go around the boxes that they do not
 * belong to.
 */
class TopologyImageTest {

    private static final int FONT_SIZE = TopologyLayoutEngine.DEFAULT_FONT_SIZE;
    private static final int WIDTH = TopologyLayoutEngine.DEFAULT_NODE_WIDTH;

    @Test
    void shortTextKeepsTheHeightOfTheBox() {
        List<TopologyNodeInfo> nodes = List.of(node("a", "Main"));
        assertEquals(TopologyLayoutEngine.DEFAULT_NODE_HEIGHT,
                TopologyImageRenderer.nodeHeight(nodes, FONT_SIZE, WIDTH, true));
        assertEquals(TopologyLayoutEngine.DEFAULT_NODE_HEIGHT,
                TopologyImageRenderer.nodeHeight(nodes, FONT_SIZE, WIDTH, false));
    }

    @Test
    void longTextMakesTheBoxesHigherUpToThreeLines() {
        String text = "Charge, and release the seat if the payment is declined";
        int three = TopologyImageRenderer.nodeHeight(List.of(node("a", text)), FONT_SIZE, WIDTH, true);
        assertTrue(three > TopologyLayoutEngine.DEFAULT_NODE_HEIGHT);
        // a longer text is cut
        assertEquals(three,
                TopologyImageRenderer.nodeHeight(List.of(node("a", (text + " ").repeat(20))), FONT_SIZE, WIDTH, true));
        // the description is not in the image
        assertEquals(TopologyLayoutEngine.DEFAULT_NODE_HEIGHT,
                TopologyImageRenderer.nodeHeight(List.of(node("a", text)), FONT_SIZE, WIDTH, false));
    }

    @Test
    void theTextStaysInItsBox() {
        for (String text : List.of("Charge, and release the seat if the payment is declined", "word ".repeat(100),
                "x".repeat(300))) {
            for (boolean description : new boolean[] { true, false }) {
                List<TopologyNodeInfo> nodes = List.of(node(description ? "a" : text, text));
                int height = TopologyImageRenderer.nodeHeight(nodes, FONT_SIZE, WIDTH, description);
                TopologyLayoutResult result = new TopologyLayoutEngine(WIDTH, height).layout(nodes, List.of());
                BufferedImage image = TopologyImageRenderer.renderImage(result, DiagramColors.parse("light"), FONT_SIZE,
                        WIDTH, false, description);
                TopologyLayoutNode box = result.nodes.get(0);
                int background = image.getRGB(0, 0);
                for (int x = 0; x < image.getWidth(); x++) {
                    for (int y = 0; y < image.getHeight(); y++) {
                        // the border is drawn on the edge of the box
                        boolean inside = x >= box.x - 3 && x <= box.x + box.width + 3 && y >= box.y - 3
                                && y <= box.y + box.height + 3;
                        if (!inside) {
                            assertEquals(background, image.getRGB(x, y), "outside the box at " + x + "," + y);
                        }
                    }
                }
            }
        }
    }

    @Test
    void aLineGoesAroundABoxInItsWay() {
        // b calls two, which is two levels down: call-one is in the way
        TopologyLayoutResult result = new TopologyLayoutEngine().layout(
                nodes("main", "a", "b", "undo", "one", "two"),
                List.of(edge("main", "a"), edge("main", "b"), edge("a", "undo"), edge("a", "one"), edge("b", "two"),
                        edge("undo", "two")));
        assertNoLineBehindABox(result);
    }

    @Test
    void aLineToTheNextLevelIsNotChanged() {
        TopologyLayoutResult result = new TopologyLayoutEngine().layout(
                nodes("main", "a", "b"), List.of(edge("main", "a"), edge("main", "b")));
        Map<TopologyLayoutEdge, List<int[]>> lines = new TopologyEdgeRouter(result.nodes, result.edges).lines();
        for (TopologyLayoutEdge edge : result.edges) {
            List<int[]> line = lines.get(edge);
            int middle = (edge.from.y + edge.from.height + edge.to.y) / 2;
            assertEquals(4, line.size());
            // on the grid of the lines
            assertEquals(middle, line.get(1)[1], 6 * TopologyLayoutEngine.SCALE);
            assertEquals(line.get(1)[1], line.get(2)[1]);
        }
    }

    @Test
    void routesThatCallEachOtherAreLaidOut() {
        TopologyLayoutResult result = assertTimeoutPreemptively(Duration.ofSeconds(20),
                () -> new TopologyLayoutEngine().layout(nodes("main", "a", "b", "c"),
                        List.of(edge("main", "a"), edge("a", "b"), edge("b", "c"), edge("c", "a"), edge("b", "b"))));
        for (TopologyLayoutNode node : result.nodes) {
            assertEquals(List.of("main", "a", "b", "c").indexOf(node.routeId), node.layer, node.routeId);
        }
        assertNoLineBehindABox(result);
    }

    @Test
    void noLineIsBehindABoxInAnyTopology() {
        for (int seed = 0; seed < 300; seed++) {
            Random random = new Random(seed);
            int count = 3 + random.nextInt(12);
            String[] ids = new String[count];
            for (int i = 0; i < count; i++) {
                ids[i] = "r" + i;
            }
            List<TopologyEdgeInfo> edges = new ArrayList<>();
            for (int i = 0; i < count * 3 / 2; i++) {
                edges.add(edge(ids[random.nextInt(count)], ids[random.nextInt(count)]));
            }
            TopologyLayoutResult result = assertTimeoutPreemptively(Duration.ofSeconds(20),
                    () -> new TopologyLayoutEngine().layout(nodes(ids), edges), "seed " + seed);
            assertNoLineBehindABox(result);
        }
    }

    @Test
    void calledRoutesAreInTheOrderOfTheCalls() {
        // CAMEL-28998: ship was before charge, as it calls the same route as validate and reserve
        List<TopologyEdgeInfo> edges = List.of(
                edge("order", "validate"), edge("order", "reserve"), edge("order", "charge"), edge("order", "ship"),
                edge("validate", "stock"), edge("reserve", "stock"), edge("charge", "payments"), edge("ship", "stock"));
        TopologyLayoutResult result = new TopologyLayoutEngine().layout(
                nodes("order", "validate", "reserve", "charge", "ship", "payments", "stock"), edges);
        assertEquals(List.of("validate", "reserve", "charge", "ship"), layer(result, 1));
        assertNoLineBehindABox(result);

        // and not in the order they are declared
        result = new TopologyLayoutEngine().layout(
                nodes("order", "ship", "stock", "reserve", "charge", "payments", "validate"), edges);
        assertEquals(List.of("validate", "reserve", "charge", "ship"), layer(result, 1));
    }

    @Test
    void routesCalledByTheSameRoutesAreInTheOrderOfTheCalls() {
        TopologyLayoutResult result = new TopologyLayoutEngine().layout(
                nodes("orders", "returns", "audit", "ship", "check"),
                List.of(edge("orders", "check"), edge("orders", "ship"), edge("returns", "check"), edge("returns", "ship"),
                        edge("returns", "audit")));
        List<String> called = layer(result, 1);
        assertTrue(called.indexOf("check") < called.indexOf("ship"), called.toString());
    }

    @Test
    void aBrokerBetweenTwoRoutesKeepsItsPlaceAmongTheCalls() {
        List<TopologyNodeInfo> nodes = nodes("order", "first", "second", "third");
        TopologyEdgeInfo broker = edge("order", "second");
        broker.connectionType = "external";
        broker.endpoint = "kafka:second";
        List<TopologyEdgeInfo> edges = new ArrayList<>(List.of(edge("order", "first"), broker, edge("order", "third")));
        TopologyHelper.expandExternalEdges(nodes, edges);

        TopologyLayoutResult result = new TopologyLayoutEngine().layout(nodes, edges);
        assertEquals(List.of("first", "ext-0", "third"), layer(result, 1));
        assertEquals(List.of("second"), layer(result, 2));
    }

    private static List<String> layer(TopologyLayoutResult result, int layer) {
        return result.nodes.stream().filter(n -> n.layer == layer).sorted(Comparator.comparingInt(n -> n.x))
                .map(n -> n.routeId).toList();
    }

    /** The corners of the lines in rows and columns, where a row or column is a position that one of the lines has. */
    private static Map<TopologyLayoutEdge, List<int[]>> cells(Map<TopologyLayoutEdge, List<int[]>> lines) {
        List<Integer> xs = lines.values().stream().flatMap(List::stream).map(p -> p[0]).distinct().sorted().toList();
        List<Integer> ys = lines.values().stream().flatMap(List::stream).map(p -> p[1]).distinct().sorted().toList();
        Map<TopologyLayoutEdge, List<int[]>> answer = new HashMap<>();
        lines.forEach((edge, line) -> {
            List<int[]> way = new ArrayList<>();
            for (int[] p : line) {
                int[] to = { ys.indexOf(p[1]), xs.indexOf(p[0]) };
                int[] c = way.isEmpty() ? to : way.get(way.size() - 1);
                if (way.isEmpty()) {
                    way.add(to);
                }
                while (c[0] != to[0] || c[1] != to[1]) {
                    c = new int[] { c[0] + Integer.signum(to[0] - c[0]), c[1] + Integer.signum(to[1] - c[1]) };
                    way.add(c);
                }
            }
            answer.put(edge, way);
        });
        return answer;
    }

    private static void assertNoLineBehindABox(TopologyLayoutResult result) {
        TopologyEdgeRouter router = new TopologyEdgeRouter(result.nodes, result.edges);
        Map<TopologyLayoutEdge, List<int[]>> lines = router.lines();
        Map<TopologyLayoutEdge, List<int[]>> own = new HashMap<>(lines);
        own.keySet().removeIf(router::isShared);
        Set<String> calls = result.edges.stream().map(e -> e.from.routeId + ">" + e.to.routeId).collect(Collectors.toSet());
        TopologyTextLinesTest.assertNoSharedLines(cells(own), calls, calls.toString());
        for (TopologyLayoutEdge edge : result.edges) {
            if (edge.selfLoop) {
                continue;
            }
            List<int[]> line = lines.get(edge);
            for (int i = 1; i < line.size(); i++) {
                int[] a = line.get(i - 1);
                int[] b = line.get(i);
                assertTrue(a[0] == b[0] || a[1] == b[1], "a line goes down or sideways");
                for (TopologyLayoutNode n : result.nodes) {
                    boolean behind = Math.max(a[0], b[0]) > n.x && Math.min(a[0], b[0]) < n.x + n.width
                            && Math.max(a[1], b[1]) > n.y && Math.min(a[1], b[1]) < n.y + n.height;
                    assertTrue(!behind, () -> edge.from.routeId + " -> " + edge.to.routeId + " is behind " + n.routeId);
                }
            }
        }
    }

    private static TopologyNodeInfo node(String id, String description) {
        TopologyNodeInfo node = new TopologyNodeInfo();
        node.routeId = id;
        node.description = description;
        node.from = "direct:" + id;
        node.nodeType = "route";
        return node;
    }

    private static List<TopologyNodeInfo> nodes(String... ids) {
        List<TopologyNodeInfo> nodes = new ArrayList<>();
        for (String id : ids) {
            nodes.add(node(id, null));
        }
        nodes.get(0).nodeType = "trigger";
        return nodes;
    }

    private static TopologyEdgeInfo edge(String from, String to) {
        TopologyEdgeInfo edge = new TopologyEdgeInfo();
        edge.fromRouteId = from;
        edge.toRouteId = to;
        edge.endpoint = "direct:" + to;
        edge.connectionType = "internal";
        return edge;
    }
}
