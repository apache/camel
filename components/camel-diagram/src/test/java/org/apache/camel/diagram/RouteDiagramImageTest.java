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
import java.util.ArrayList;
import java.util.List;

import org.apache.camel.diagram.RouteDiagramLayoutEngine.LayoutRoute;
import org.apache.camel.diagram.RouteDiagramLayoutEngine.NodeLabelMode;
import org.apache.camel.diagram.RouteDiagramLayoutEngine.RouteInfo;
import org.apache.camel.diagram.TopologyErrorFrame.LineStyle;
import org.junit.jupiter.api.Test;

import static org.apache.camel.diagram.RouteDiagramLayoutEngine.PADDING;
import static org.apache.camel.diagram.RouteDiagramLayoutEngine.SCALE;
import static org.apache.camel.diagram.RouteDiagramTextTest.orders;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * The zoom levels of an image of routes, as in the diagram of the Camel CLI.
 */
class RouteDiagramImageTest {

    private static final RouteDiagramRenderer.DiagramColors LIGHT = RouteDiagramRenderer.DiagramColors.parse("light");

    private static RouteDiagramImage image(String zoom, int height) {
        return new RouteDiagramImage(180, 12, NodeLabelMode.CODE).problems(true).bodyTypes(true).zoom(zoom, height);
    }

    /** The image as it was drawn before the zoom levels: cards, laid out by the engine and drawn by the renderer. */
    private static BufferedImage detailedAsItWas(RouteInfo route) {
        RouteDiagramLayoutEngine engine = new RouteDiagramLayoutEngine(180, 12, NodeLabelMode.CODE);
        engine.setCardStyle(true);
        LayoutRoute lr = RouteErrorFrame.layout(engine, route, PADDING, false, null, List.of(), LineStyle.TEXT,
                RouteDiagramRenderer.rowHeight(12));
        RouteDiagramRenderer renderer = new RouteDiagramRenderer(180 * SCALE, 12 * SCALE, false);
        return renderer.renderDiagram(List.of(lr), lr.maxY + RouteDiagramLayoutEngine.V_GAP, LIGHT, null, null);
    }

    private static boolean samePixels(BufferedImage a, BufferedImage b) {
        if (a.getWidth() != b.getWidth() || a.getHeight() != b.getHeight()) {
            return false;
        }
        for (int y = 0; y < a.getHeight(); y++) {
            for (int x = 0; x < a.getWidth(); x++) {
                if (a.getRGB(x, y) != b.getRGB(x, y)) {
                    return false;
                }
            }
        }
        return true;
    }

    private static LayoutRoute layout(RouteDensity density, RouteInfo route) {
        RouteDiagramLayoutEngine engine = new RouteDiagramLayoutEngine(180, 12, NodeLabelMode.CODE);
        engine.setCardStyle(true);
        engine.setDensity(density);
        engine.setBodyTypes(true);
        engine.setProblems(true);
        return engine.layoutRoute(route, PADDING);
    }

    /** A route without branches: from, a step and a step. */
    private static RouteInfo straight() {
        RouteInfo route = new RouteInfo();
        route.routeId = "straight";
        route.nodes.add(RouteDiagramTextTest.step("from", "from1", "timer:tick", 0));
        route.nodes.add(RouteDiagramTextTest.step("log", "log1", null, 1));
        route.nodes.add(RouteDiagramTextTest.step("to", "to1", "direct:next", 1));
        return route;
    }

    @Test
    void detailedIsTheImageAsItWas() {
        RouteInfo route = orders();
        BufferedImage detailed = new RouteDiagramImage(180, 12, NodeLabelMode.CODE).zoom("detailed", 0)
                .render(List.of(route), LIGHT);
        assertThat(samePixels(detailed, detailedAsItWas(route))).isTrue();
        // no zoom is detailed too
        BufferedImage none = new RouteDiagramImage(180, 12, NodeLabelMode.CODE).zoom(null, 0)
                .render(List.of(route), LIGHT);
        assertThat(samePixels(none, detailed)).isTrue();
    }

    @Test
    void eachLevelIsSmaller() {
        List<Integer> heights = new ArrayList<>();
        for (String zoom : List.of("detailed", "compact", "bare", "overview")) {
            heights.add(image(zoom, 0).render(List.of(orders()), LIGHT).getHeight());
        }
        assertThat(heights).isSortedAccordingTo((a, b) -> b - a).doesNotHaveDuplicates();
        // the overview is narrower too, but still as wide as the label of the route
        BufferedImage overview = image("overview", 0).render(List.of(orders()), LIGHT);
        BufferedImage detailed = image("detailed", 0).render(List.of(orders()), LIGHT);
        assertThat(overview.getWidth()).isLessThan(detailed.getWidth()).isGreaterThan(2 * PADDING);
    }

    @Test
    void fitPicksTheMostDetailedLevelThatFits() {
        List<RouteInfo> routes = List.of(orders());
        // the smallest height each level fits in: the font of the machine may make an image of an odd pixel height
        int detailed = logicalHeight(image("detailed", 0).render(routes, LIGHT));
        BufferedImage compactImage = image("compact", 0).render(routes, LIGHT);
        int compact = logicalHeight(compactImage);
        int bare = logicalHeight(image("bare", 0).render(routes, LIGHT));

        assertThat(image("fit", 0).densityOf(routes)).isEqualTo(RouteDensity.DETAILED);
        assertThat(image("fit", detailed).densityOf(routes)).isEqualTo(RouteDensity.DETAILED);
        assertThat(image("fit", detailed - 1).densityOf(routes)).isEqualTo(RouteDensity.COMPACT);
        assertThat(image("fit", compact - 1).densityOf(routes)).isEqualTo(RouteDensity.BARE);
        assertThat(image("fit", bare - 1).densityOf(routes)).isEqualTo(RouteDensity.OVERVIEW);
        // the overview when nothing fits
        assertThat(image("fit", 10).densityOf(routes)).isEqualTo(RouteDensity.OVERVIEW);
        assertThat(image("fit", compact).render(routes, LIGHT).getHeight()).isEqualTo(compactImage.getHeight());
    }

    private static int logicalHeight(BufferedImage image) {
        return (image.getHeight() + SCALE - 1) / SCALE;
    }

    @Test
    void compactKeepsTheCalloutsAndTheBodyTypes() {
        RouteInfo route = straight();
        route.nodes.get(1).problems = List.of("log has no message");
        route.nodes.get(2).bodyTypes = List.of("java.lang.String", "java.util.Map");
        LayoutRoute lr = layout(RouteDensity.COMPACT, route);
        assertThat(lr.problemList).isFalse();
        assertThat(lr.callouts).hasSize(1);
        assertThat(lr.bodyTypes).isTrue();
        assertThat(lr.bodyMarks).isFalse();
        // a card of one line
        assertThat(lr.nodes.get(1).height).isLessThan(layout(RouteDensity.DETAILED, route).nodes.get(1).height);
    }

    @Test
    void bareAndOverviewListTheProblemsAndMarkTheBodyTypes() {
        for (RouteDensity density : List.of(RouteDensity.BARE, RouteDensity.OVERVIEW)) {
            RouteInfo route = straight();
            route.nodes.get(1).problems = List.of("log has no message");
            route.nodes.get(2).bodyTypes = List.of("java.lang.String", "java.util.Map");
            LayoutRoute lr = layout(density, route);
            // no room beside a mark for a callout: a numbered list below the route, also without branches
            assertThat(lr.problemList).as(density.name()).isTrue();
            assertThat(lr.callouts).hasSize(1);
            assertThat(lr.callouts.get(0).number).isEqualTo(1);
            // a warning mark at the step, no room on the arrows for the labels
            assertThat(lr.bodyTypes).as(density.name()).isFalse();
            assertThat(lr.bodyMarks).as(density.name()).isTrue();
            assertThat(lr.gap).isEqualTo(RouteDiagramLayoutEngine.gap(density));
        }
    }

    @Test
    void overviewStepsAreCells() {
        LayoutRoute lr = layout(RouteDensity.OVERVIEW, orders());
        assertThat(lr.nodes).allSatisfy(n -> assertThat(n.height).isEqualTo(RouteDiagramLayoutEngine.OVERVIEW_CELL));
        // the two branches are a cell and a gap apart
        int when = lr.nodes.get(2).x;
        int otherwise = lr.nodes.get(4).x;
        assertThat(otherwise - when).isEqualTo(RouteDiagramLayoutEngine.OVERVIEW_CELL
                                               + RouteDiagramLayoutEngine.OVERVIEW_GAP);
    }

    @Test
    void theErrorFrameIsAsCloseAsTheSteps() {
        RouteInfo route = straight();
        route.nodes.add(RouteDiagramTextTest.step("onException", "onException1", null, 1));
        route.nodes.add(RouteDiagramTextTest.step("log", "log2", null, 2));
        int rowHeight = RouteDiagramRenderer.rowHeight(12);
        for (RouteDensity density : List.of(RouteDensity.COMPACT, RouteDensity.BARE, RouteDensity.OVERVIEW)) {
            RouteDiagramLayoutEngine engine = new RouteDiagramLayoutEngine(180, 12, NodeLabelMode.CODE);
            engine.setCardStyle(true);
            engine.setDensity(density);
            LayoutRoute lr = RouteErrorFrame.layout(engine, route, PADDING, true, null, List.of(), LineStyle.TEXT,
                    rowHeight, RouteDensity.DETAILED);
            int stepsBottom = lr.nodes.stream().filter(n -> "to1".equals(n.id)).mapToInt(n -> n.y + n.height)
                    .findFirst().orElseThrow();
            int onException = lr.nodes.stream().filter(n -> "onException1".equals(n.id)).mapToInt(n -> n.y)
                    .findFirst().orElseThrow();
            // the gap of the steps above the frame, and the steps of the block a row below its lines (none here)
            int space = Math.max(RouteDiagramLayoutEngine.gap(density), rowHeight);
            assertThat(lr.errorFrame.topY() - stepsBottom).as(density.name()).isEqualTo(space);
            assertThat(onException - lr.errorFrame.topY()).as(density.name()).isEqualTo(rowHeight);
        }
    }

    @Test
    void anUnknownZoom() {
        assertThatThrownBy(() -> image("tiny", 0))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("Unknown zoom: tiny");
    }
}
