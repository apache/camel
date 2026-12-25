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

import java.util.List;

import org.apache.camel.diagram.RouteDiagramLayoutEngine.LayoutRoute;
import org.apache.camel.diagram.RouteDiagramLayoutEngine.NodeInfo;
import org.apache.camel.diagram.RouteDiagramLayoutEngine.NodeLabelMode;
import org.apache.camel.diagram.RouteDiagramLayoutEngine.RouteInfo;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * The zoom levels of a text route diagram, as in the diagram of the Camel CLI.
 */
class RouteDiagramTextTest {

    /** orders: from, a choice of two branches, a split with a step in it, and a step after it. */
    static RouteInfo orders() {
        RouteInfo route = new RouteInfo();
        route.routeId = "orders";
        route.source = "orders.yaml";
        route.nodes.add(step("from", "from1", "file:inbox", 0));
        route.nodes.add(step("choice", "choice1", null, 1));
        route.nodes.add(step("when", "when1", null, 2));
        route.nodes.add(step("to", "to1", "kafka:big", 3));
        route.nodes.add(step("otherwise", "otherwise1", null, 2));
        route.nodes.add(step("to", "to2", "kafka:small", 3));
        route.nodes.add(step("split", "split1", null, 1));
        route.nodes.add(step("log", "log1", null, 2));
        route.nodes.add(step("to", "to3", "direct:archive", 1));
        return route;
    }

    private static String text(String zoom, boolean unicode, RouteInfo... routes) {
        return new RouteDiagramText(180, 12, NodeLabelMode.CODE).unicode(unicode).zoom(zoom, 0)
                .render(List.of(routes), false);
    }

    private static String fit(int rows, RouteInfo... routes) {
        return new RouteDiagramText(180, 12, NodeLabelMode.CODE).unicode(true).zoom("fit", rows)
                .render(List.of(routes), false);
    }

    /** The diagram without the blank rows above it. */
    private static String top(String text) {
        return text.replaceFirst("^\\n+", "");
    }

    @Test
    void detailedIsTheTextDiagramAsItWas() {
        // as the route-diagram command and the dumper drew a text diagram before the zoom levels
        RouteDiagramLayoutEngine engine = new RouteDiagramLayoutEngine(180, 12, NodeLabelMode.CODE);
        LayoutRoute lr = engine.layoutRoute(orders(), RouteDiagramLayoutEngine.PADDING);
        String before = new RouteDiagramAsciiRenderer(engine.getNodeWidth(), true)
                .renderDiagram(List.of(lr), lr.maxY + RouteDiagramLayoutEngine.V_GAP);

        assertThat(text("detailed", true, orders())).isEqualTo(before);
        assertThat(text(null, true, orders())).isEqualTo(before);
    }

    @Test
    void compactBoxesHaveOneLineOfText() {
        String detailed = text("detailed", true, orders());
        String compact = text("compact", true, orders());

        assertThat(compact).contains("from[file:inbox]", "to[kafka:big]", "to[kafka:small]", "to[direct:archive]");
        // a box is its top, one line of text and its bottom
        assertThat(compact.lines().filter(l -> l.contains("from[file:inbox]"))).singleElement()
                .satisfies(l -> assertThat(l.strip()).startsWith("\u2502").endsWith("\u2502"));
        assertThat(compact.lines().count()).isLessThan(detailed.lines().count());
    }

    @Test
    void bareStepsAreAMarkAndTheirText() {
        String bare = text("bare", true, orders());

        assertThat(bare).contains(
                "\u25b6 from[file:inbox]", "\u25c6 choice", "\u25c6 split", "\u25cf log", "\u25cf to[direct:archive]");
        // the branches side by side, on one row
        assertThat(bare.lines().filter(l -> l.contains("\u25c7 when") && l.contains("\u25c7 otherwise"))).hasSize(1);
        // no boxes
        assertThat(bare).doesNotContain("\u2514", "\u2518");
        assertThat(bare.lines().count()).isLessThan(text("compact", true, orders()).lines().count());
    }

    @Test
    void bareInAscii() {
        String bare = text("bare", false, orders());

        assertThat(bare).contains("> from[file:inbox]", "# choice", "? when", "? otherwise", "* to[kafka:big]", "* log");
    }

    @Test
    void overviewStepsAreCells() {
        String overview = text("overview", true, orders());

        assertThat(overview).contains("orders (orders.yaml)", "\u25b6", "\u25c6", "\u25a0");
        assertThat(overview).doesNotContain("from[file:inbox]", "log");
        assertThat(overview.lines().count()).isLessThan(text("bare", true, orders()).lines().count());
        // the label of the route is whole, though the cells take a few columns
        assertThat(text("overview", false, orders())).contains("orders (orders.yaml)", ">", "#", "*");
    }

    @Test
    void fitPicksTheMostDetailedLevelThatFits() {
        assertThat(top(fit(100, orders()))).isEqualTo(top(text("detailed", true, orders())));
        assertThat(top(fit(40, orders()))).isEqualTo(top(text("compact", true, orders())));
        assertThat(top(fit(25, orders()))).isEqualTo(top(text("bare", true, orders())));
        // none fits: the overview
        assertThat(top(fit(5, orders()))).isEqualTo(top(text("overview", true, orders())));
    }

    @Test
    void fitPicksALevelForEachRoute() {
        RouteInfo small = new RouteInfo();
        small.routeId = "small";
        small.nodes.add(step("from", "from9", "timer:tick", 0));
        small.nodes.add(step("to", "to9", "log:tick", 1));

        String text = fit(25, small, orders());

        // the small route fits detailed, in boxes; the large one only bare
        assertThat(text.lines().filter(l -> l.contains("from[timer:tick]"))).singleElement()
                .satisfies(l -> assertThat(l.strip()).startsWith("\u2502"));
        assertThat(text).contains("\u25b6 from[file:inbox]");
        assertThat(text.indexOf("small")).isLessThan(text.indexOf("orders (orders.yaml)"));
    }

    @Test
    void theErrorHandlingZoomsWithTheRoute() {
        RouteInfo route = orders();
        route.nodes.add(1, step("onException", "onException1", null, 1));
        route.nodes.add(2, step("log", "log9", null, 2));
        route.nodes.add(3, step("to", "to9", "direct:parked", 2));

        String bare = new RouteDiagramText(180, 12, NodeLabelMode.CODE).unicode(true).errors(true, List.of())
                .zoom("bare", 0).render(List.of(route), false);

        assertThat(bare).contains(TopologyErrorFrame.TITLE, "\u25c6 onException", "\u25cf to[direct:parked]");
        assertThat(bare.indexOf("to[direct:archive]")).isLessThan(bare.indexOf(TopologyErrorFrame.TITLE));
    }

    @Test
    void anUnknownZoom() {
        RouteDiagramText text = new RouteDiagramText(180, 12, NodeLabelMode.CODE);

        assertThatThrownBy(() -> text.zoom("tiny", 0))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("Unknown zoom: tiny (use detailed, compact, bare, overview or fit)");
        assertThat(RouteDensity.of("Bare")).isEqualTo(RouteDensity.BARE);
    }

    static NodeInfo step(String type, String id, String uri, int level) {
        NodeInfo n = new NodeInfo();
        n.type = type;
        n.id = id;
        n.uri = uri;
        n.code = uri != null ? type + "[" + uri + "]" : type;
        n.level = level;
        return n;
    }
}
