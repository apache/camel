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
import java.util.List;

import org.apache.camel.diagram.TopologyLayoutEngine.TopologyEdgeInfo;
import org.apache.camel.diagram.TopologyLayoutEngine.TopologyNodeInfo;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class TopologyTextTest {

    private static final List<TopologyNodeInfo> NODES = List.of(
            node("generator", "timer:tick", "trigger"),
            node("orders", "direct:orders", "route"),
            node("billing", "direct:billing", "route"),
            node("shipping", "direct:shipping", "route"));
    private static final List<TopologyEdgeInfo> EDGES = List.of(
            edge("generator", "orders", "direct:orders"),
            edge("orders", "billing", "direct:billing"),
            edge("orders", "shipping", "direct:shipping"));

    private static String render(String zoom, int rows, boolean unicode) {
        return new TopologyText(180).unicode(unicode).zoom(zoom, rows).render(NODES, EDGES, false);
    }

    private static int rows(String text) {
        return text.split("\n").length;
    }

    @Test
    void detailedIsTheTopologyAsItWas() {
        TopologyLayoutEngine engine = new TopologyLayoutEngine(180);
        String before = new TopologyAsciiRenderer(engine.getNodeWidth(), true)
                .renderDiagramPlain(engine.layout(NODES, EDGES));

        assertThat(render(null, 0, true)).isEqualTo(before);
        assertThat(render("detailed", 0, true)).isEqualTo(before);
    }

    @Test
    void compactIsABoxOfOneLine() {
        String detailed = render("detailed", 0, true);
        String compact = render("compact", 0, true);

        assertThat(compact).contains("generator", "orders", "billing", "shipping", "┌", "▼");
        // the endpoint is the second line of a detailed box only
        assertThat(detailed).contains("(direct:orders)");
        assertThat(compact).doesNotContain("(direct:orders)");
        assertThat(rows(compact)).isLessThan(rows(detailed));
    }

    @Test
    void bareIsAMarkAndAName() {
        String compact = render("compact", 0, true);
        String bare = render("bare", 0, true);

        assertThat(bare).contains("● generator", "● orders", "● billing", "● shipping", "▼");
        // the lines have corners at the top only, a box has them at the bottom also
        assertThat(bare).doesNotContain("└", "┘");
        assertThat(rows(bare)).isLessThan(rows(compact));
    }

    @Test
    void bareInAscii() {
        String bare = render("bare", 0, false);

        assertThat(bare).contains("* generator", "* orders", "v");
        assertThat(bare).doesNotContain("●", "▼");
    }

    @Test
    void overviewIsDrawnAsBare() {
        assertThat(render("overview", 0, true)).isEqualTo(render("bare", 0, true));
    }

    @Test
    void fitPicksTheMostDetailedLevelThatFits() {
        TopologyText text = new TopologyText(180).unicode(true);
        List<RouteDensity> chosen = new ArrayList<>();
        for (int rows = 60; rows >= 1; rows--) {
            String drawn = text.zoom("fit", rows).render(NODES, EDGES, false);
            RouteDensity d = text.drawnDensity();
            assertThat(drawn).isEqualTo(render(d.label(), 0, true));
            if (chosen.isEmpty() || chosen.get(chosen.size() - 1) != d) {
                chosen.add(d);
            }
        }
        // less detail as the rows get fewer, bare when nothing fits
        assertThat(chosen).containsExactly(RouteDensity.DETAILED, RouteDensity.COMPACT, RouteDensity.BARE);
        assertThat(rows(render("bare", 0, true))).isGreaterThan(1);
    }

    @Test
    void metricsInTheBorderOfACompactBoxAndAfterABareName() {
        List<TopologyNodeInfo> nodes = List.of(node("orders", "direct:orders", "route"));
        nodes.get(0).exchangesTotal = 12;
        nodes.get(0).exchangesFailed = 2;
        TopologyText text = new TopologyText(180).unicode(true).metrics(true);

        String compact = text.zoom("compact", 0).render(nodes, List.of(), false);
        assertThat(compact).contains("─ 10/2! ─");
        String bare = text.zoom("bare", 0).render(nodes, List.of(), false);
        assertThat(bare).contains("● orders 10/2!");
        // coloured with ANSI
        assertThat(text.zoom("bare", 0).render(nodes, List.of(), true)).contains("\033[32m10\033[0m");
    }

    @Test
    void theErrorFrameZoomsWithTheTopology() {
        List<TopologyNodeInfo> nodes = List.of(
                node("orders", "direct:orders", "route"),
                node("billing", "direct:billing", "route"),
                node("dead", "direct:dead", "route"));
        List<TopologyEdgeInfo> calls = List.of(edge("orders", "billing", "direct:billing"));
        TopologyEdgeInfo error = edge("orders", "dead", "direct:dead");
        error.kind = "error";
        error.via = "deadLetterChannel";

        TopologyText text = new TopologyText(180).unicode(true).errors(true, List.of(error));
        String detailed = text.zoom("detailed", 0).render(nodes, calls, false);
        String bare = text.zoom("bare", 0).render(nodes, calls, false);

        assertThat(bare).contains(TopologyErrorFrame.TITLE, "● dead", "deadLetterChannel");
        assertThat(rows(bare)).isLessThan(rows(detailed));
    }

    @Test
    void unknownZoom() {
        assertThatThrownBy(() -> new TopologyText(180).zoom("tiny", 0))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("Unknown zoom: tiny");
    }

    private static TopologyNodeInfo node(String routeId, String from, String nodeType) {
        TopologyNodeInfo n = new TopologyNodeInfo();
        n.routeId = routeId;
        n.from = from;
        n.fromScheme = from.substring(0, from.indexOf(':'));
        n.nodeType = nodeType;
        return n;
    }

    private static TopologyEdgeInfo edge(String from, String to, String endpoint) {
        TopologyEdgeInfo e = new TopologyEdgeInfo();
        e.fromRouteId = from;
        e.toRouteId = to;
        e.endpoint = endpoint;
        e.connectionType = "internal";
        return e;
    }
}
