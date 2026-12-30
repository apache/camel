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

import java.awt.Color;
import java.awt.image.BufferedImage;
import java.util.ArrayList;
import java.util.List;

import org.apache.camel.diagram.RouteDiagramRenderer.DiagramColors;
import org.apache.camel.diagram.TopologyErrorFrame.LineStyle;
import org.apache.camel.diagram.TopologyErrorFrame.Placed;
import org.apache.camel.diagram.TopologyLayoutEngine.TopologyEdgeInfo;
import org.apache.camel.diagram.TopologyLayoutEngine.TopologyLayoutNode;
import org.apache.camel.diagram.TopologyLayoutEngine.TopologyLayoutResult;
import org.apache.camel.diagram.TopologyLayoutEngine.TopologyNodeInfo;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * A route that is only reached on an error is at the side of the other routes, and says so.
 */
class TopologyErrorRouteTest {

    private final List<TopologyNodeInfo> nodes = new ArrayList<>();
    private final List<TopologyEdgeInfo> calls = new ArrayList<>();
    private final List<TopologyEdgeInfo> errors = new ArrayList<>();

    /** An api calls order, which calls pay and ship; when one of them fails, the message goes to failed. */
    private void shop() {
        node("in-api", "Web shop", "external-in");
        node("api", "Order API", "route");
        node("order", "Handle the order", "route");
        node("pay", "Pay the order", "route");
        node("ship", "Ship the order", "route");
        call("in-api", "api");
        call("api", "order");
        call("order", "pay");
        call("order", "ship");
    }

    private void failed(String... from) {
        node("failed", "Order that failed", "route");
        for (String id : from) {
            error(id, "failed");
        }
    }

    private TopologyLayoutResult layout() {
        TopologyErrorFrame.mark(nodes, calls, errors, true);
        return new TopologyLayoutEngine().layout(nodes, calls);
    }

    @Test
    void theOtherRoutesAreWhereTheyAreWithoutTheErrorRoute() {
        shop();
        TopologyLayoutResult without = layout();
        failed("api", "order", "pay", "ship");
        TopologyLayoutResult with = layout();

        for (TopologyLayoutNode n : without.nodes) {
            assertThat(find(with, n.routeId)).extracting(o -> o.x, o -> o.y, o -> o.layer).containsExactly(n.x, n.y, n.layer);
        }
        TopologyLayoutNode failed = find(with, "failed");
        TopologyLayoutNode api = find(with, "api");
        // in the first row of the routes, not in the row of the external system
        assertThat(failed.y).isEqualTo(api.y);
        assertThat(failed.layer).isEqualTo(api.layer);
        assertThat(failed.x).isGreaterThan(api.x + api.width);
    }

    @Test
    void theDiagramGetsWiderWhenThereIsNoRoom() {
        node("a", null, "route");
        node("b", null, "route");
        call("a", "b");
        TopologyLayoutResult without = layout();
        failed("a", "b");
        TopologyLayoutResult with = layout();

        assertThat(with.totalWidth).isGreaterThan(without.totalWidth);
        assertThat(with.totalHeight).isEqualTo(without.totalHeight);
    }

    @Test
    void whatOnlyTheErrorRouteUsesGoesWithIt() {
        shop();
        failed("pay", "ship");
        node("notify", "Tell the shop", "route");
        node("mail", "Mail", "external-out");
        node("bank", "Bank", "external-out");
        call("failed", "notify");
        call("notify", "mail");
        call("pay", "bank");
        TopologyLayoutResult result = layout();

        int right = find(result, "ship").x + find(result, "ship").width;
        assertThat(List.of("failed", "notify", "mail")).allSatisfy(id -> assertThat(find(result, id).x).isGreaterThan(right));
        assertThat(find(result, "bank").x).isLessThan(right);
        assertThat(find(result, "failed").y).isLessThan(find(result, "notify").y);
        assertThat(find(result, "notify").y).isLessThan(find(result, "mail").y);
        // only the route that gets the failures says so
        assertThat(find(result, "notify").onError).isNull();
        assertThat(find(result, "notify").calledOnError).isTrue();
        assertThat(find(result, "mail").calledOnError).isFalse();
        assertThat(find(result, "pay").calledOnError).isFalse();
        assertThat(result.edges).hasSameSizeAs(calls);
    }

    @Test
    void theLinkToARouteOfTheNormalFlowStays() {
        shop();
        failed("api");
        call("failed", "ship");
        TopologyLayoutResult result = layout();

        assertThat(result.edges).anyMatch(e -> "failed".equals(e.from.routeId) && "ship".equals(e.to.routeId) && !e.backEdge);
        assertThat(result.edges).hasSameSizeAs(calls);
        assertThat(find(result, "ship").y).isGreaterThan(find(result, "order").y);
    }

    @Test
    void itSaysWhereTheFailuresComeFrom() {
        shop();
        failed("pay", "ship", "failed");
        assertThat(find(layout(), "failed").onError).isEqualTo("on error, from 2 routes");

        errors.clear();
        error("pay", "failed");
        error("failed", "failed");
        assertThat(find(layout(), "failed").onError).isEqualTo("on error, from Pay the order");
        TopologyErrorFrame.mark(nodes, calls, errors, false);
        assertThat(nodes).filteredOn(n -> n.onError != null).singleElement()
                .satisfies(n -> assertThat(n.onError).isEqualTo("on error, from pay"));
    }

    @Test
    void aRouteThatIsAlsoCalledIsANormalRoute() {
        shop();
        failed("pay");
        call("order", "failed");

        assertThat(layout().nodes).allMatch(n -> n.onError == null);
    }

    @Test
    void theRoutesForErrorsCanCallEachOtherInALoop() {
        shop();
        failed("pay");
        node("retry", "Retry later", "route");
        node("wait", "Wait and try", "route");
        call("failed", "retry");
        call("retry", "wait");
        call("wait", "retry");
        assertOnlyOnError("failed", "retry", "wait");

        // and to the first one
        call("wait", "failed");
        assertOnlyOnError("failed", "retry", "wait");
        assertThat(find(layout(), "failed").onError).isEqualTo("on error, from Pay the order");
    }

    @Test
    void theLineOfALoopStaysInTheFrame() {
        shop();
        failed("pay");
        node("wait", "Wait and try", "route");
        call("failed", "wait");
        List<String> before = frameBorders();
        call("wait", "failed");
        // the line back to the first route goes through neither the title nor the bottom of the frame
        assertThat(frameBorders()).isEqualTo(before);
    }

    private List<String> frameBorders() {
        List<String> lines = text(true).render(nodes, calls, false).lines().filter(l -> !l.isBlank())
                .dropWhile(l -> !l.contains(TopologyErrorFrame.TITLE)).toList();
        return List.of(lines.get(0), lines.get(lines.size() - 1));
    }

    @Test
    void theMessageCanBeSentBackToTheStart() {
        // no route calls orders, and without the external systems nothing says that others send to it
        node("orders", "Orders", "route");
        node("store", "Store the order", "route");
        call("orders", "store");
        failed("orders", "store");
        node("notify", "Tell the shop", "route");
        call("failed", "notify");
        error("notify", "failed");
        call("failed", "orders");
        calls.get(calls.size() - 1).connectionType = "external";
        assertOnlyOnError("failed", "notify");

        // over a direct endpoint: the failure has to come from one of them
        calls.get(calls.size() - 1).connectionType = "internal";
        errors.removeIf(e -> "notify".equals(e.fromRouteId));
        assertOnlyOnError("failed", "notify");
    }

    @Test
    void aFailureOfARouteForErrorsCanGoToAnother() {
        shop();
        failed("pay");
        node("parked", "Parked orders", "route");
        error("failed", "parked");
        assertOnlyOnError("failed", "parked");
    }

    private void assertOnlyOnError(String... routeIds) {
        assertThat(layout().nodes).filteredOn(n -> n.onError != null || n.calledOnError).extracting(n -> n.routeId)
                .containsExactlyInAnyOrder(routeIds);
        for (boolean withLines : new boolean[] { true, false }) {
            Placed placed = TopologyErrorFrame.layout(new TopologyLayoutEngine(), nodes, calls, errors, 20, withLines);
            assertThat(placed.frame().routeIds()).containsExactlyInAnyOrder(routeIds);
        }
    }

    @Test
    void theImageDrawsItInTheWarningColours() {
        shop();
        failed("pay", "ship");
        TopologyLayoutResult result = layout();
        DiagramColors colors = DiagramColors.parse("light");
        BufferedImage image = TopologyImageRenderer.renderImage(result, colors, 12, 180, false, true);

        int scale = image.getWidth() / result.totalWidth;
        assertThat(colorIn(image, find(result, "failed"), scale)).isEqualTo(colors.getWarningBg());
        assertThat(colorIn(image, find(result, "api"), scale)).isNotEqualTo(colors.getWarningBg());
    }

    @Test
    void theTextHasAMark() {
        shop();
        failed("pay", "ship");

        String text = text(false).render(nodes, calls, true);
        assertThat(text).contains("Order that failed").contains("! on error, from 2").doesNotContain(TopologyErrorFrame.TITLE);
        assertThat(text(false).zoom("compact", 0).render(nodes, calls, true)).contains("! Order that failed")
                .doesNotContain("on error");
        assertThat(text(false).zoom("bare", 0).render(nodes, calls, true)).contains("! Order that failed");
        // the frame says it
        assertThat(text(true).render(nodes, calls, true)).contains(TopologyErrorFrame.TITLE).doesNotContain("! on error")
                .contains("< Pay the order: onException, handled");
    }

    @Test
    void manyRoutesThatAreHandledTheSameAreOneLine() {
        shop();
        failed("api", "order", "pay", "failed");
        assertThat(lines()).containsExactly("from api: onException, handled", "from order: onException, handled",
                "from pay: onException, handled", "own failures: onException, handled");

        error("ship", "failed");
        assertThat(lines()).containsExactly("from 4 routes: onException, handled", "own failures: onException, handled");
    }

    @Test
    void theRoutesThatOnlyAnErrorRouteCallsAreInTheFrameBelowIt() {
        shop();
        failed("pay", "ship");
        node("notify", "Tell the shop", "route");
        node("mail", "Mail", "external-out");
        node("parked", "Parked orders", "external-out");
        call("failed", "notify");
        call("notify", "mail");
        call("failed", "parked");
        for (boolean withLines : new boolean[] { true, false }) {
            Placed placed = TopologyErrorFrame.layout(new TopologyLayoutEngine(), nodes, calls, errors, 20, withLines);
            TopologyLayoutResult result = placed.layout();

            assertThat(placed.frame().routeIds()).containsExactlyInAnyOrder("failed", "notify");
            assertThat(find(result, "failed").y).isGreaterThan(placed.frame().topY());
            assertThat(find(result, "notify").y).isGreaterThan(find(result, "failed").y + find(result, "failed").height);
            assertThat(find(result, "mail").y).isGreaterThan(find(result, "notify").y + find(result, "notify").height);
            // next to each other, and not one below the other
            assertThat(find(result, "parked").y).isEqualTo(find(result, "mail").y);
            assertThat(find(result, "parked").x).isNotEqualTo(find(result, "mail").x);
            // all links are drawn
            assertThat(result.edges).hasSameSizeAs(calls);
            assertThat(result.totalHeight).isGreaterThan(find(result, "mail").y + find(result, "mail").height);
        }
    }

    @Test
    void aRouteThatOnlyAnErrorRouteCallsHasTheWarningColourOnItsBorder() {
        shop();
        failed("pay", "ship");
        node("notify", "Tell the shop", "route");
        call("failed", "notify");
        TopologyLayoutResult result = layout();
        DiagramColors colors = DiagramColors.parse("light");
        BufferedImage image = TopologyImageRenderer.renderImage(result, colors, 12, 180, false, true);

        int scale = image.getWidth() / result.totalWidth;
        TopologyLayoutNode notify = find(result, "notify");
        assertThat(borderOf(image, notify, scale)).isEqualTo(colors.getWarning());
        assertThat(borderOf(image, find(result, "order"), scale)).isNotEqualTo(colors.getWarning());
        assertThat(colorIn(image, notify, scale)).isEqualTo(colorIn(image, find(result, "order"), scale));
        // the line to it as well, and not the other lines
        assertThat(new Color(image.getRGB((notify.x + notify.width / 2) * scale, (notify.y - 6) * scale)))
                .isEqualTo(colors.getWarning());
        assertThat(result.edges).filteredOn(TopologyErrorFrame::isBetweenErrorRoutes).singleElement()
                .satisfies(e -> assertThat(e.to).isSameAs(notify));
    }

    private List<String> lines() {
        Placed placed = TopologyErrorFrame.layout(new TopologyLayoutEngine(), nodes, calls, errors, 20);
        List<String> lines = placed.frame().lines("failed", LineStyle.TEXT);
        assertThat(placed.frame().maxLines()).isEqualTo(lines.size());
        return lines;
    }

    private TopologyText text(boolean frame) {
        return new TopologyText(new TopologyLayoutEngine().getNodeWidth()).unicode(false).description(true)
                .errors(frame, errors);
    }

    private static Color borderOf(BufferedImage image, TopologyLayoutNode node, int scale) {
        return new Color(image.getRGB(node.x * scale, (node.y + node.height / 2) * scale));
    }

    private static Color colorIn(BufferedImage image, TopologyLayoutNode node, int scale) {
        // near the right border, where there is no text
        return new Color(image.getRGB((node.x + node.width - 6) * scale, (node.y + node.height / 2) * scale));
    }

    private static TopologyLayoutNode find(TopologyLayoutResult result, String routeId) {
        return result.nodes.stream().filter(n -> routeId.equals(n.routeId)).findFirst().orElseThrow();
    }

    private void node(String routeId, String description, String type) {
        TopologyNodeInfo n = new TopologyNodeInfo();
        n.routeId = routeId;
        n.description = description;
        n.from = "direct:" + routeId;
        n.fromScheme = "direct";
        n.nodeType = type;
        nodes.add(n);
    }

    private void call(String from, String to) {
        TopologyEdgeInfo e = new TopologyEdgeInfo();
        e.fromRouteId = from;
        e.toRouteId = to;
        e.connectionType = "internal";
        calls.add(e);
    }

    private void error(String from, String to) {
        TopologyEdgeInfo e = new TopologyEdgeInfo();
        e.fromRouteId = from;
        e.toRouteId = to;
        e.kind = "error";
        e.via = "onException";
        e.handling = "handled";
        errors.add(e);
    }
}
