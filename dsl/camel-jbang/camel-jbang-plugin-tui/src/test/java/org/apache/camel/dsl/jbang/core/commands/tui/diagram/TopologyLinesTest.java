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
package org.apache.camel.dsl.jbang.core.commands.tui.diagram;

import java.util.ArrayList;
import java.util.List;

import dev.tamboui.buffer.Buffer;
import dev.tamboui.layout.Rect;
import org.apache.camel.diagram.RouteDensity;
import org.apache.camel.diagram.TopologyLayoutEngine;
import org.apache.camel.diagram.TopologyLayoutEngine.TopologyEdgeInfo;
import org.apache.camel.diagram.TopologyLayoutEngine.TopologyLayoutResult;
import org.apache.camel.diagram.TopologyLayoutEngine.TopologyNodeInfo;
import org.apache.camel.diagram.TopologyZoom;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * CAMEL-29006: the lines of the topology go around the boxes that are in their way, at every zoom level.
 */
class TopologyLinesTest {

    @ParameterizedTest
    @EnumSource(value = RouteDensity.class, names = { "DETAILED", "COMPACT", "BARE" })
    void aLineGoesAroundTheBoxesInItsWay(RouteDensity density) {
        // api calls audit also, which is below reserve and pay
        String[] rows = render(density, "api>reserve", "reserve>pay", "pay>audit", "api>audit");

        // below reserve and pay: their own line, and that of api beside the boxes
        int reserve = rowOf(rows, "reserve");
        int pay = rowOf(rows, "pay");
        for (int row = reserve; row <= pay; row++) {
            assertThat(rows[row]).as("row %s of%n%s", row, String.join("\n", rows))
                    .containsPattern(density == RouteDensity.BARE ? "^ *│ +[│▼●]" : "[│┘┐▼] *│$");
        }
        assertThat(rows).filteredOn(r -> r.contains("▼")).hasSize(3);
        assertThat(String.join("\n", rows)).containsPattern(density == RouteDensity.BARE ? "└─+┤" : "├─+┘");
    }

    @Test
    void aLineToARouteAboveIsDrawn() {
        String[] rows = render(RouteDensity.COMPACT, "poll>fetch", "fetch>store", "store>fetch");

        String text = String.join("\n", rows);
        assertThat(rows).filteredOn(r -> r.contains("▼")).hasSize(2);
        // from below store, up beside the boxes, to the line into fetch
        assertThat(rows[rowOf(rows, "store") + 2]).as(text).containsPattern("└─+┘");
        assertThat(rows[rowOf(rows, "store")]).as(text).containsPattern("│ │$");
        assertThat(rows[rowOf(rows, "poll") + 2]).as(text).containsPattern("├─+┐");
    }

    private static int rowOf(String[] rows, String routeId) {
        for (int i = 0; i < rows.length; i++) {
            if (rows[i].contains(" " + routeId)) {
                return i;
            }
        }
        throw new AssertionError(routeId + " is not in\n" + String.join("\n", rows));
    }

    private static String[] render(RouteDensity density, String... calls) {
        List<TopologyNodeInfo> nodes = new ArrayList<>();
        List<TopologyEdgeInfo> edges = new ArrayList<>();
        for (String call : calls) {
            String[] ids = call.split(">");
            TopologyEdgeInfo e = new TopologyEdgeInfo();
            e.fromRouteId = ids[0];
            e.toRouteId = ids[1];
            e.endpoint = "seda:" + ids[1];
            e.connectionType = "internal";
            edges.add(e);
            for (String id : ids) {
                if (nodes.stream().noneMatch(n -> n.routeId.equals(id))) {
                    nodes.add(route(id));
                }
            }
        }
        TopologyLayoutEngine engine = TopologyZoom.engine(TopologyZoom.columns(density, 24));
        TopologyLayoutResult layout = TopologyZoom.apply(density, engine.layout(nodes, edges), null).layout();
        TopologyDiagramWidget widget = new TopologyDiagramWidget(layout, engine.getNodeWidth(), -1, 0, 0, false, false)
                .withDensity(density);
        Rect area = new Rect(0, 0, widget.getTotalCols(), widget.getTotalRows());
        Buffer buffer = Buffer.empty(area);
        widget.render(area, buffer);

        String[] rows = new String[area.height()];
        for (int y = 0; y < rows.length; y++) {
            StringBuilder sb = new StringBuilder();
            for (int x = 0; x < area.width(); x++) {
                sb.append(buffer.get(x, y).symbol());
            }
            rows[y] = sb.toString().stripTrailing();
        }
        return rows;
    }

    private static TopologyNodeInfo route(String id) {
        TopologyNodeInfo n = new TopologyNodeInfo();
        n.routeId = id;
        n.from = "seda:" + id;
        n.nodeType = "route";
        return n;
    }
}
