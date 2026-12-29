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
import java.util.Collection;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.Set;
import java.util.stream.Collectors;

import org.apache.camel.diagram.TopologyLayoutEngine.TopologyEdgeInfo;
import org.apache.camel.diagram.TopologyLayoutEngine.TopologyLayoutEdge;
import org.apache.camel.diagram.TopologyLayoutEngine.TopologyNodeInfo;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * CAMEL-29006, CAMEL-29008: the lines of the text topology go around the boxes that are in their way, and the calls of
 * different routes cross without joining.
 */
class TopologyTextLinesTest {

    @Test
    void aLineGoesAroundTheBoxesInItsWay() {
        assertThat(render("detailed", true, "api", "api>reserve", "reserve>pay", "pay>audit", "api>audit"))
                .isEqualTo("""
                        ┌──────────────────────┐
                        │         api          │
                        │     (direct:api)     │
                        │                      │
                        └──────────────────────┘
                                    ├────────────┐
                                    │            │
                                    │            │
                                    ▼            │
                        ┌──────────────────────┐ │
                        │       reserve        │ │
                        │   (direct:reserve)   │ │
                        │                      │ │
                        └──────────────────────┘ │
                                    │            │
                                    │            │
                                    │            │
                                    ▼            │
                        ┌──────────────────────┐ │
                        │         pay          │ │
                        │     (direct:pay)     │ │
                        │                      │ │
                        └──────────────────────┘ │
                                    │            │
                                    ├────────────┘
                                    │
                                    ▼
                        ┌──────────────────────┐
                        │        audit         │
                        │    (direct:audit)    │
                        │                      │
                        └──────────────────────┘""");
    }

    @Test
    void aLineGoesAroundTheBoxesInAscii() {
        String text = render("compact", false, "api", "api>reserve", "reserve>pay", "pay>audit", "api>audit");

        assertThat(text).contains("+------------+", "| |").doesNotContain("│", "┌", "├");
    }

    @Test
    void aLineToARouteAboveIsDrawn() {
        assertThat(render("bare", true, "poll", "poll>fetch", "fetch>store", "store>fetch"))
                .isEqualTo("""
                           ● poll
                        ┌──┤
                        │  │
                        │  ▼
                        │  ● fetch
                        │  │
                        │  │
                        │  ▼
                        │  ● store
                        └──┘""");
    }

    @Test
    void theLinesOfARouteBranchWithCorners() {
        String text = render("compact", true, "api", "api>a", "api>b");

        // a corner above each of the two, and the line of the route in between
        assertThat(text).containsPattern("┌─+┴─+┐");
        assertThat(text.lines().filter(l -> l.contains("▼"))).singleElement().asString()
                .containsPattern("▼ +▼");
    }

    @Test
    void aRouteIsBelowTheRouteThatCallsIt() {
        String text = render("bare", true, "api", "api>validate", "api>reserve", "validate>validate2",
                "reserve>reserve2", "reserve2>audit");

        assertThat(text).isEqualTo("""
                          ● api
                          │
                ┌─────────┴─────────┐
                ▼                   ▼
                ● validate          ● reserve
                │                   │
                │                   │
                ▼                   ▼
                ● validate2         ● reserve2
                                    │
                          ┌─────────┘
                          ▼
                          ● audit""");
    }

    @Test
    void theCallsOfDifferentRoutesCrossWithoutJoining() {
        // the routes that main calls are in the order of the calls, so the calls of a and b have to cross
        String text = render("bare", true, "main", "main>a", "main>b", "a>d", "b>c", "other>c", "other>d");

        assertThat(text).as(text).contains("│─");
    }

    @Test
    void aBareRouteThatCallsItselfHasAMarkAfterItsName() {
        String name = "a-route-with-a-very-long-name-that-calls-itself";
        String text = render("bare", true, name, name + ">" + name, name + ">next", "next>next");

        assertThat(text.lines()).as(text).filteredOn(l -> l.contains("●"))
                .hasSize(2).allMatch(l -> l.endsWith(" ↺"));
    }

    @Test
    void theLinesShareOneWhenThereAreTooMany() {
        List<String> calls = new ArrayList<>();
        for (int i = 0; i < 9; i++) {
            calls.add("a" + i + ">b" + (i + 2) % 9);
            calls.add("a" + i + ">b" + (i + 5) % 9);
        }
        String text = render("bare", true, "a0", calls.toArray(String[]::new));

        // the names, and between them the three rows that there always are
        assertThat(text.lines()).as(text).hasSize(5);
        assertThat(text.lines().toList().get(2)).as(text).contains("┼");
    }

    /**
     * Follows the lines of all kinds of topologies as a reader does: from the bottom of a route to the arrow heads.
     */
    @ParameterizedTest
    @ValueSource(strings = { "detailed", "compact", "bare" })
    void everyLineGoesToItsRouteAndNotBehindAnother(String zoom) {
        for (int seed = 0; seed < 300; seed++) {
            Random random = new Random(seed);
            int routes = 2 + random.nextInt(9);
            Set<String> calls = new HashSet<>();
            for (int i = 0; i < routes + random.nextInt(4); i++) {
                calls.add("r" + random.nextInt(routes) + ">r" + random.nextInt(routes));
            }
            List<TopologyNodeInfo> nodes = new ArrayList<>();
            for (int i = 0; i < routes; i++) {
                nodes.add(node("r" + i));
            }
            List<TopologyEdgeInfo> edges = new ArrayList<>();
            calls.stream().sorted().forEach(c -> edges.add(edge(c)));

            RouteDensity density = RouteDensity.of(zoom);
            TopologyLayoutEngine engine = density == RouteDensity.DETAILED
                    ? new TopologyLayoutEngine(180) : TopologyZoom.engine(TopologyZoom.columns(density, 24));
            var layout = TopologyZoom.apply(density, engine.layout(nodes, edges), null).layout();
            TopologyAsciiRenderer renderer
                    = new TopologyAsciiRenderer(engine.getNodeWidth(), true).withDensity(density);
            String[] drawn = renderer.renderDiagramPlain(layout).split("\n");
            TopologyTextLines lines = renderer.lines(layout);
            String topology = "seed " + seed + ": " + calls + "\n" + String.join("\n", drawn);

            assertNoSharedLines(lines.lines().stream().filter(l -> !lines.isShared(l.edge()))
                    .collect(Collectors.toMap(TopologyTextLines.Line::edge, l -> {
                        List<int[]> way = new ArrayList<>(l.cells());
                        way.add(l.head());
                        return way;
                    })), calls, topology);
            assertThat(lines.lines()).as(topology).hasSize((int) edges.stream()
                    .filter(e -> !e.fromRouteId.equals(e.toRouteId)).count());
            for (TopologyTextLines.Line line : lines.lines()) {
                var from = box(renderer, line.edge().from.routeId);
                var to = box(renderer, line.edge().to.routeId);
                List<int[]> cells = new ArrayList<>(line.cells());
                cells.add(line.head());
                assertThat(cells.get(0)[0]).as(topology).isEqualTo(from.endRow() + 1);
                assertThat(cells.get(0)[1]).as(topology).isBetween(from.startCol(), from.endCol());
                assertThat(line.head()[0]).as(topology).isEqualTo(to.startRow() - 1);
                assertThat(line.head()[1]).as(topology).isBetween(to.startCol(), to.endCol());
                assertThat(drawn[line.head()[0]].charAt(line.head()[1])).as(topology).isEqualTo('▼');
                for (int i = 0; i < cells.size(); i++) {
                    int[] cell = cells.get(i);
                    if (i > 0) {
                        int steps = Math.abs(cell[0] - cells.get(i - 1)[0]) + Math.abs(cell[1] - cells.get(i - 1)[1]);
                        assertThat(steps).as(topology).isOne();
                    }
                    assertThat(renderer.getNodeBoxes()).as(topology).noneMatch(b -> cell[0] >= b.startRow()
                            && cell[0] <= b.endRow() && cell[1] >= b.startCol() && cell[1] <= b.endCol());
                    char ch = drawn[cell[0]].charAt(cell[1]);
                    assertThat("│─┌┐└┘├┤┬┴┼▼".indexOf(ch)).as("%s at %s,%s of %s", ch, cell[0], cell[1], topology)
                            .isNotNegative();
                }
            }
        }
    }

    /**
     * Each of the routes that lines are joined for calls all the routes that these lines go to.
     */
    static void assertNoSharedLines(Map<TopologyLayoutEdge, List<int[]>> ways, Set<String> calls, String topology) {
        Map<List<Integer>, Map<TopologyLayoutEdge, Set<Boolean>>> cells = new HashMap<>();
        ways.forEach((edge, way) -> {
            for (int i = 0; i < way.size(); i++) {
                Set<Boolean> sideways = cells.computeIfAbsent(List.of(way.get(i)[0], way.get(i)[1]), k -> new HashMap<>())
                        .computeIfAbsent(edge, k -> new HashSet<>());
                // up to its route from the first, and down to its target from the last
                sideways.add(i > 0 && way.get(i - 1)[0] == way.get(i)[0]);
                sideways.add(i < way.size() - 1 && way.get(i + 1)[0] == way.get(i)[0]);
            }
        });
        // the lines that are joined sideways, by the first of them
        Map<List<Integer>, Set<TopologyLayoutEdge>> joined = new HashMap<>();
        cells.keySet().stream().sorted(Comparator.comparing((List<Integer> c) -> c.get(0)).thenComparing(c -> c.get(1)))
                .forEach(cell -> {
                    Map<TopologyLayoutEdge, Set<Boolean>> here = cells.get(cell);
                    boolean crossing = here.values().stream().noneMatch(d -> d.size() > 1);
                    Set<TopologyLayoutEdge> all = new HashSet<>();
                    here.forEach((edge, d) -> {
                        if (!crossing || d.contains(true)) {
                            all.add(edge);
                        }
                    });
                    if (crossing) {
                        assertEachCallsAll(here.entrySet().stream().filter(e -> e.getValue().contains(false))
                                .map(Map.Entry::getKey).toList(), calls, topology);
                    }
                    Set<TopologyLayoutEdge> before = joined.get(List.of(cell.get(0), cell.get(1) - 1));
                    if (before != null && all.stream().anyMatch(
                            e -> before.contains(e) && here.get(e).contains(true))) {
                        all.addAll(before);
                    }
                    if (all.stream().anyMatch(e -> here.containsKey(e) && here.get(e).contains(true))) {
                        joined.put(cell, all);
                    }
                    assertEachCallsAll(all, calls, topology);
                });
    }

    private static void assertEachCallsAll(
            Collection<TopologyLayoutEdge> joined, Set<String> calls, String topology) {
        for (TopologyLayoutEdge from : joined) {
            for (TopologyLayoutEdge to : joined) {
                assertThat(calls).as(() -> joined.stream().map(e -> e.from.routeId + ">" + e.to.routeId).toList()
                                           + " are joined in " + topology)
                        .contains(from.from.routeId + ">" + to.to.routeId);
            }
        }
    }

    private static TopologyAsciiRenderer.NodeBox box(TopologyAsciiRenderer renderer, String routeId) {
        return renderer.getNodeBoxes().stream().filter(b -> routeId.equals(b.routeId())).findFirst().orElseThrow();
    }

    /** Draws the routes that the calls (from>to) are between, without the margin around the diagram. */
    private static String render(String zoom, boolean unicode, String first, String... calls) {
        List<TopologyNodeInfo> nodes = new ArrayList<>();
        nodes.add(node(first));
        List<TopologyEdgeInfo> edges = new ArrayList<>();
        for (String call : calls) {
            TopologyEdgeInfo edge = edge(call);
            edges.add(edge);
            for (String id : List.of(edge.fromRouteId, edge.toRouteId)) {
                if (nodes.stream().noneMatch(n -> n.routeId.equals(id))) {
                    nodes.add(node(id));
                }
            }
        }
        String text = new TopologyText(180).unicode(unicode).zoom(zoom, 0).render(nodes, edges, false);
        return text.lines().filter(l -> !l.isBlank()).collect(Collectors.joining("\n")).stripIndent();
    }

    private static TopologyNodeInfo node(String routeId) {
        TopologyNodeInfo n = new TopologyNodeInfo();
        n.routeId = routeId;
        n.from = "direct:" + routeId;
        n.fromScheme = "direct";
        n.nodeType = "route";
        return n;
    }

    private static TopologyEdgeInfo edge(String call) {
        String[] ids = call.split(">");
        TopologyEdgeInfo e = new TopologyEdgeInfo();
        e.fromRouteId = ids[0];
        e.toRouteId = ids[1];
        e.endpoint = "direct:" + ids[1];
        e.connectionType = "internal";
        return e;
    }
}
