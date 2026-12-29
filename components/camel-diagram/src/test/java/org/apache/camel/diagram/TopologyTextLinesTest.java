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
import java.util.HashSet;
import java.util.List;
import java.util.Random;
import java.util.Set;
import java.util.stream.Collectors;

import org.apache.camel.diagram.TopologyLayoutEngine.TopologyEdgeInfo;
import org.apache.camel.diagram.TopologyLayoutEngine.TopologyNodeInfo;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * CAMEL-29006: the lines of the text topology go around the boxes that are in their way.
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
