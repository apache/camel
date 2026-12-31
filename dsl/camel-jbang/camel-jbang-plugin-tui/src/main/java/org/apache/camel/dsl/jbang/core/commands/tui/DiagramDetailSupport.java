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
package org.apache.camel.dsl.jbang.core.commands.tui;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Deque;
import java.util.List;

import dev.tamboui.layout.Rect;
import dev.tamboui.markdown.MarkdownView;
import dev.tamboui.style.Color;
import dev.tamboui.style.Style;
import dev.tamboui.terminal.Frame;
import dev.tamboui.text.CharWidth;
import dev.tamboui.text.Line;
import dev.tamboui.text.Span;
import dev.tamboui.text.Text;
import dev.tamboui.widgets.block.Block;
import dev.tamboui.widgets.block.BorderType;
import dev.tamboui.widgets.block.Borders;
import dev.tamboui.widgets.paragraph.Paragraph;
import org.apache.camel.catalog.CamelCatalog;
import org.apache.camel.diagram.RouteDiagramLayoutEngine;
import org.apache.camel.dsl.jbang.assist.CatalogCache;
import org.apache.camel.dsl.jbang.core.commands.tui.diagram.DiagramColors;
import org.apache.camel.util.TimeUtils;
import org.apache.camel.util.json.JsonArray;
import org.apache.camel.util.json.JsonObject;

import static org.apache.camel.dsl.jbang.core.commands.tui.EipDocSupport.*;
import static org.apache.camel.dsl.jbang.core.commands.tui.TuiHelper.*;

/**
 * The side panels that accompany a route diagram: the route / topology-node info panel, the selected EIP node info
 * panel, and the scrollable EIP detail panel backed by the catalog.
 * <p>
 * Owns the per-route processor-detail cache (fetched over IPC), the catalog cache and the detail panel scroll state so
 * that {@link RoutesTab} and {@link DiagramTab} share one implementation.
 */
final class DiagramDetailSupport {

    private final MonitorContext ctx;
    private final DiagramSupport diagram;
    private final CatalogCache catalogCache = new CatalogCache();

    private int detailScroll;
    private Rect lastDetailArea;
    private String lastDetailNodeId;
    private volatile JsonObject cachedRouteDetail;
    private volatile String cachedRouteDetailId;
    private volatile boolean detailLoading;
    private volatile String detailLoadingRouteId;

    DiagramDetailSupport(MonitorContext ctx, DiagramSupport diagram) {
        this.ctx = ctx;
        this.diagram = diagram;
    }

    /**
     * Clears the cached processor detail and scroll position, e.g. when the detail panel is toggled or the selected
     * integration or route changes.
     */
    void reset() {
        detailScroll = 0;
        lastDetailNodeId = null;
        cachedRouteDetail = null;
        cachedRouteDetailId = null;
        detailLoadingRouteId = null;
        detailLoading = false;
    }

    /**
     * Scrolls the detail panel by the given number of lines (negative scrolls up).
     */
    void scrollBy(int delta) {
        detailScroll = Math.max(0, detailScroll + delta);
    }

    /**
     * Whether the given screen coordinate is inside the most recently rendered detail panel.
     */
    boolean containsMouse(int x, int y) {
        return lastDetailArea != null && lastDetailArea.contains(x, y);
    }

    /**
     * Returns the catalog for the Camel version of the given integration, or null when unavailable.
     */
    CamelCatalog getCatalog(IntegrationInfo info) {
        return catalogCache.get(info != null ? info.camelVersion : null);
    }

    void ensureProcessorDetailLoaded(String routeId) {
        if (routeId != null && cachedRouteDetail == null
                && !"*".equals(detailLoadingRouteId)) {
            detailLoadingRouteId = "*";
            detailLoading = true;
            if (ctx.runner != null) {
                ctx.backgroundExecutor.execute(() -> {
                    JsonObject result = requestRouteProcessorDetail("*");
                    cachedRouteDetail = result;
                    cachedRouteDetailId = "*";
                    detailLoading = false;
                });
            }
        }
    }

    private JsonObject requestRouteProcessorDetail(String routeId) {
        if (ctx.selectedPid == null) {
            return null;
        }
        try {
            JsonObject root = new JsonObject();
            root.put("action", "processor-detail");
            root.put("routeId", "*");
            return ctx.executeAction(ctx.selectedPid, root, 5000);
        } catch (Exception e) {
            return null;
        }
    }

    void setRouteDetailForTesting(JsonObject routeDetail) {
        cachedRouteDetail = routeDetail;
    }

    JsonObject findProcessorEntry(String nodeId) {
        if (cachedRouteDetail == null || nodeId == null) {
            return null;
        }
        for (JsonObject p : getAllProcessors(cachedRouteDetail)) {
            if (nodeId.equals(p.getString("id"))) {
                return p;
            }
        }
        // the diagram names the input of a route by the route id, the app by the id of its from (from1)
        JsonArray routes = (JsonArray) cachedRouteDetail.get("routes");
        for (Object r : routes != null ? routes : List.of()) {
            JsonObject route = (JsonObject) r;
            JsonArray procs = (JsonArray) route.get("processors");
            if (nodeId.equals(route.getString("routeId")) && procs != null && !procs.isEmpty()
                    && "from".equals(((JsonObject) procs.get(0)).getString("type"))) {
                return (JsonObject) procs.get(0);
            }
        }
        return null;
    }

    static Line buildBreadcrumbTitle(Deque<String> routeNavigationStack, String drillDownRouteId) {
        Style nameStyle = Theme.label().bold();
        List<Span> spans = new ArrayList<>();
        spans.add(Span.raw(" Route ["));
        if (routeNavigationStack.isEmpty()) {
            spans.add(Span.styled(drillDownRouteId, nameStyle));
        } else {
            for (var it = routeNavigationStack.descendingIterator(); it.hasNext();) {
                spans.add(Span.styled(it.next(), nameStyle));
                spans.add(Span.raw(" → "));
            }
            spans.add(Span.styled(drillDownRouteId, nameStyle));
        }
        spans.add(Span.raw("] "));
        return Line.from(spans);
    }

    /**
     * The title of a route's diagram with what the topology box of the route shows: its label (its own description,
     * else the AI's, marked) and its group, in the group's colour, so going down a level keeps the context
     * (CAMEL-25147).
     */
    static Line withRouteContext(
            Line title, IntegrationInfo info, String routeId, Path dir, boolean groups, boolean errors) {
        List<Span> spans = new ArrayList<>(title.spans());
        String label = null;
        boolean ai = false;
        if (info != null) {
            for (RouteInfo r : info.routes) {
                if (routeId.equals(r.routeId) && r.description != null && !r.description.isBlank()) {
                    label = r.description;
                }
            }
        }
        if (label == null) {
            label = IntegrationSummaryHints.description(dir, routeId);
            ai = label != null;
        }
        if (label != null) {
            spans.add(Span.styled("\u00b7 ", Theme.muted()));
            spans.add(ai
                    ? Span.styled(IntegrationSummaryHints.MARK + label.strip() + " ", Theme.aiAssisted())
                    : Span.styled(label.strip() + " ", Style.EMPTY.fg(Theme.baseFg())));
        }
        RouteGroups.Tag tag = groups ? RouteGroups.of(dir, errors).get(routeId) : null;
        if (tag != null) {
            spans.add(Span.styled("\u00b7 ", Theme.muted()));
            spans.add(tag.ai()
                    ? Span.styled("\u25b8 " + IntegrationSummaryHints.MARK + tag.name() + " ", Theme.aiAssisted())
                    : Span.styled("\u25b8 " + tag.name() + " ", Style.EMPTY.fg(RouteGroups.colorOf(tag.index()))));
        }
        return Line.from(spans);
    }

    /**
     * The full description of the route, word-wrapped, which a topology box can only show the start of: the route's
     * own, else the one the AI project overview suggested, marked and styled as AI-assisted (CAMEL-25143).
     */
    private static void addDescription(List<Line> lines, IntegrationInfo info, RouteInfo route, int width) {
        Path dir = FilesBrowser.resolveSourceDirectory(info);
        String text = route.description;
        boolean ai = false;
        if (text == null || text.isBlank()) {
            text = IntegrationSummaryHints.description(dir, route.routeId);
            ai = text != null;
        }
        IntegrationSummaryHints.Note note = IntegrationSummaryHints.note(dir, route.routeId);
        if ((text == null || text.isBlank()) && note == null) {
            return;
        }
        lines.add(Line.from(Span.raw("")));
        if (text != null && !text.isBlank()) {
            addWrapped(lines, text, ai, width, true);
        }
        if (note != null) {
            addWrapped(lines, note.text(), note.ai(), width, false);
        }
    }

    /**
     * The route's group: its route group from the source, or where the AI project overview placed it (a capability,
     * utility), marked and styled as AI-assisted (CAMEL-25147).
     */
    private static void addGroup(List<Line> lines, IntegrationInfo info, RouteInfo route, boolean errors) {
        RouteGroups.Tag tag = RouteGroups.of(FilesBrowser.resolveSourceDirectory(info), errors).get(route.routeId);
        if (tag == null) {
            return;
        }
        lines.add(Line.from(
                Span.styled(" Group: ", Theme.muted()),
                tag.ai()
                        ? Span.styled(IntegrationSummaryHints.MARK + tag.name(), Theme.aiAssisted())
                        : Span.styled(tag.name(), Style.EMPTY.fg(RouteGroups.colorOf(tag.index())))));
    }

    /** A description (bold) or note, word-wrapped; an AI-assisted one marked and in the ai-assisted style. */
    static void addWrapped(List<Line> lines, String text, boolean ai, int width, boolean label) {
        Style style = ai ? Theme.aiAssisted() : Style.EMPTY.fg(Theme.baseFg());
        if (label) {
            style = style.bold();
        }
        for (String line : wrapWords((ai ? IntegrationSummaryHints.MARK : "") + text.strip(), Math.max(10, width))) {
            lines.add(Line.from(Span.styled(" " + line, style)));
        }
    }

    /** Words onto lines of at most the given width; a longer word gets a line of its own. */
    static List<String> wrapWords(String text, int width) {
        List<String> out = new ArrayList<>();
        StringBuilder line = new StringBuilder();
        int lineWidth = 0;
        for (String word : text.split("\\s+")) {
            int wordWidth = CharWidth.of(word);
            if (!line.isEmpty() && lineWidth + 1 + wordWidth > width) {
                out.add(line.toString());
                line.setLength(0);
                lineWidth = 0;
            }
            lineWidth += (line.isEmpty() ? 0 : 1) + wordWidth;
            line.append(line.isEmpty() ? "" : " ").append(word);
        }
        if (!line.isEmpty()) {
            out.add(line.toString());
        }
        return out;
    }

    void renderRouteInfoPanel(Frame frame, Rect area, IntegrationInfo info, String routeId) {
        RouteInfo route = null;
        for (RouteInfo r : info.routes) {
            if (routeId.equals(r.routeId)) {
                route = r;
                break;
            }
        }

        List<Line> lines = new ArrayList<>();
        if (route != null) {
            lines.add(Line.from(
                    Span.styled(" Route: ", Theme.muted()),
                    Span.styled(route.routeId, Style.EMPTY.fg(Theme.baseFg()).bold())));
            lines.add(Line.from(
                    Span.styled(" From:  ", Theme.muted()),
                    Span.raw(route.from != null ? route.from : "")));
            String stateLabel = route.state != null ? route.state : "";
            Style stateStyle = "Started".equals(route.state) ? Theme.success() : Theme.error();
            lines.add(Line.from(
                    Span.styled(" State: ", Theme.muted()),
                    Span.styled(stateLabel, stateStyle)));
            addGroup(lines, info, route, diagram.isShowErrorPaths());
            addDescription(lines, info, route, area.width() - 3);
            if (route.variedBodyTypes > 0) {
                // the steps reached with more than one body type (CAMEL-25750): the route diagram shows which, with y
                lines.add(Line.from(Span.styled(" Body:  ", Theme.muted()), Span.styled(RoutesTab.bodyTypesLabel(route),
                        route.mixedBodyKinds > 0 ? Theme.warning() : Style.EMPTY.fg(Theme.baseFg()))));
            }

            lines.add(Line.from(Span.raw("")));
            lines.add(Line.from(
                    Span.styled(" Uptime:     ", Theme.muted()),
                    Span.raw(route.uptime != null ? route.uptime : "")));
            String tpUnit = ctx.ratePerMinute ? " msg/m" : " msg/s";
            String tpValue = route.throughput != null
                    ? (ctx.ratePerMinute ? TuiHelper.throughputPerMinute(route.throughput) : route.throughput)
                    : "";
            lines.add(Line.from(
                    Span.styled(" Rate:       ", Theme.muted()),
                    Span.raw(tpValue),
                    Span.styled(tpUnit, Theme.muted())));
            if (route.coverage != null) {
                lines.add(Line.from(
                        Span.styled(" Coverage:   ", Theme.muted()),
                        Span.raw(route.coverage)));
            }
            addRevision(lines, route);

            lines.add(Line.from(Span.raw("")));
            int w = numWidth(route.total, route.failed, route.inflight);
            lines.add(Line.from(
                    Span.styled(" Total:    ", Theme.muted()),
                    Span.raw(String.format("%" + w + "d", route.total))));
            Style failStyle = route.failed > 0 ? Theme.error().bold() : Style.EMPTY;
            lines.add(Line.from(
                    Span.styled(" Failed:   ", Theme.muted()),
                    Span.styled(String.format("%" + w + "d", route.failed), failStyle)));
            lines.add(Line.from(
                    Span.styled(" Inflight: ", Theme.muted()),
                    Span.raw(String.format("%" + w + "d", route.inflight))));

            lines.add(Line.from(Span.raw("")));
            if (route.total > 0) {
                lines.add(Line.from(
                        Span.styled(" Mean: ", Theme.muted()),
                        Span.raw(formatDurationMs(route.meanTime))));
                lines.add(Line.from(
                        Span.styled(" Max:  ", Theme.muted()),
                        Span.raw(formatDurationMs(route.maxTime))));
                lines.add(Line.from(
                        Span.styled(" Min:  ", Theme.muted()),
                        Span.raw(formatDurationMs(route.minTime))));
                if (route.p50Time >= 0) {
                    lines.add(Line.from(Span.raw("")));
                    lines.add(Line.from(
                            Span.styled(" p50:  ", Theme.muted()),
                            Span.raw(formatDurationMs(route.p50Time))));
                    lines.add(Line.from(
                            Span.styled(" p95:  ", Theme.muted()),
                            Span.raw(formatDurationMs(route.p95Time))));
                    lines.add(Line.from(
                            Span.styled(" p99:  ", Theme.muted()),
                            Span.raw(formatDurationMs(route.p99Time))));
                    lines.add(buildPercentileBarLine(
                            route.p50Time, route.p95Time, route.p99Time, area.width() - 3));
                }
            }

            if (route.sinceLastCompleted != null || route.sinceLastFailed != null) {
                lines.add(Line.from(Span.raw("")));
                lines.add(Line.from(
                        Span.styled(" Since last:", Theme.muted())));
                if (route.sinceLastCompleted != null) {
                    lines.add(Line.from(
                            Span.styled("   ok:   ", Theme.muted()),
                            Span.raw(route.sinceLastCompleted)));
                }
                if (route.sinceLastFailed != null) {
                    lines.add(Line.from(
                            Span.styled("   fail: ", Theme.muted()),
                            Span.styled(route.sinceLastFailed,
                                    Theme.error())));
                }
            }

        } else {
            addExternalEndpoint(lines, routeId);
        }

        Paragraph paragraph = Paragraph.builder()
                .text(Text.from(lines))
                .block(Block.builder().borderType(BorderType.ROUNDED).borders(Borders.ALL).borderStyle(ctx.paneBorder(false))
                        .title(" Info ").build())
                .build();
        frame.renderWidget(paragraph, area);
    }

    /**
     * The checksum of the route as written, to compare with the checksum camel cmd route-structure gives for the routes
     * of a file, and its revision when it was added again changed in this run, such as by a reload (CAMEL-25771).
     */
    static void addRevision(List<Line> lines, RouteInfo route) {
        if (route.checksum == null) {
            return;
        }
        lines.add(Line.from(
                Span.styled(" Checksum:   ", Theme.muted()),
                Span.raw(route.checksum)));
        if (route.revision > 1) {
            int changes = route.revision - 1;
            lines.add(Line.from(
                    Span.styled(" Revision:   ", Theme.muted()),
                    Span.raw(String.valueOf(route.revision)),
                    Span.styled(changes == 1 ? " · 1 change" : " · " + changes + " changes", Theme.muted())));
        }
    }

    /**
     * A system outside the integration, selected in the topology: where it is, the route it is linked to, its counts.
     */
    private void addExternalEndpoint(List<Line> lines, String routeId) {
        // External endpoint — show topology node data
        var topoNode = diagram.getSelectedTopologyNode();
        if (topoNode != null && TopologyGroupFolds.groupOf(routeId) != null) {
            // a folded group of routes
            lines.add(Line.from(Span.styled(" Group: ", Theme.muted()),
                    Span.styled(String.valueOf(topoNode.description), Style.EMPTY.fg(Theme.baseFg()).bold())));
            lines.add(Line.from(Span.raw("")));
            lines.add(Line.from(Span.styled(" Routes folded:", Theme.muted())));
            for (String folded : String.valueOf(topoNode.from).split(", ")) {
                lines.add(Line.from(Span.raw("  " + folded)));
            }
            lines.add(Line.from(Span.raw("")));
            lines.add(Line.from(Span.styled(" Space or Enter unfolds it", Theme.muted())));
            return;
        }
        if (topoNode != null) {
            boolean isInbound = "external-in".equals(topoNode.nodeType);
            boolean isBridge = "external".equals(topoNode.nodeType);
            String label = isBridge ? " External" : isInbound ? " Inbound" : " Outbound";
            lines.add(Line.from(
                    Span.styled(label, Style.EMPTY.fg(Theme.accent()).bold())));
            lines.add(Line.from(Span.raw("")));
            lines.add(Line.from(
                    Span.styled(" URI: ", Theme.muted()),
                    Span.raw(topoNode.from != null ? topoNode.from : "")));
            if (!isBridge && topoNode.description != null && !topoNode.description.isBlank()) {
                lines.add(Line.from(
                        Span.styled(" Description: ", Theme.muted()),
                        Span.raw(topoNode.description)));
            }
            if (!isBridge) {
                String connectedRoute = diagram.getConnectedRouteId(routeId);
                if (connectedRoute != null) {
                    lines.add(Line.from(Span.raw("")));
                    lines.add(Line.from(
                            Span.styled(isInbound ? " To route: " : " From route: ", Theme.muted()),
                            Span.styled(connectedRoute, Style.EMPTY.fg(Theme.baseFg()))));
                }
            }
            if (topoNode.exchangesTotal > 0 || topoNode.exchangesFailed > 0) {
                lines.add(Line.from(Span.raw("")));
                lines.add(Line.from(
                        Span.styled(" Total:  ", Theme.muted()),
                        Span.raw(String.valueOf(topoNode.exchangesTotal))));
                if (topoNode.exchangesFailed > 0) {
                    lines.add(Line.from(
                            Span.styled(" Failed: ", Theme.muted()),
                            Span.styled(String.valueOf(topoNode.exchangesFailed),
                                    Theme.error().bold())));
                }
            }
        } else {
            lines.add(Line.from(
                    Span.styled(" " + routeId, Style.EMPTY.fg(Theme.accent()).bold())));
            lines.add(Line.from(
                    Span.styled(" (external endpoint)", Style.EMPTY.dim())));
        }
    }

    void renderEipInfoPanel(Frame frame, Rect area, String drillDownRouteId) {
        List<Line> lines = new ArrayList<>();
        var selected = diagram.getSelectedEipNodeBox();
        if (selected != null && selected.layoutNode() != null) {
            var ln = selected.layoutNode();

            String typeLabel = ln.type != null ? ln.type : "unknown";
            Color eipColor = DiagramColors.getEipColor(typeLabel);
            lines.add(Line.from(
                    Span.styled(" [" + typeLabel + "]", Style.EMPTY.fg(eipColor).bold())));

            String label = String.join("", ln.wrappedLines);
            if (!label.isBlank()) {
                lines.add(Line.from(
                        Span.styled(" ", Style.EMPTY.dim()),
                        Span.raw(label)));
            }

            if (ln.id != null) {
                lines.add(Line.from(
                        Span.styled(" ID: ", Theme.muted()),
                        Span.raw(ln.id)));
            }

            // a decision point with an AI label: the label, why, and what it decides on (CAMEL-25161)
            var step = diagram.stepLabel(drillDownRouteId, ln.id);
            if (step != null) {
                lines.add(Line.from(Span.raw("")));
                if (step.label() != null) {
                    addWrapped(lines, step.label(), true, area.width() - 3, true);
                }
                if (step.why() != null) {
                    addWrapped(lines, step.why(), true, area.width() - 3, false);
                }
                String code = ln.treeNode != null ? ln.treeNode.info.code : null;
                if (code != null && !code.isBlank() && !label.equals(code)) {
                    lines.add(Line.from(
                            Span.styled(" Code: ", Theme.muted()),
                            Span.raw(code)));
                }
            }

            String linkedRoute = diagram.findLinkedRouteId(drillDownRouteId);
            if (linkedRoute != null && diagram.getRouteLayout(linkedRoute) != null) {
                lines.add(Line.from(Span.raw("")));
                String linkedLabel = diagram.routeLabel(linkedRoute);
                if (linkedLabel != null) {
                    // the route in words, and its id, which the breadcrumb and the other views use
                    lines.add(Line.from(
                            Span.styled(" ↵ ", Theme.label().bold()),
                            Span.styled(linkedLabel, Style.EMPTY.fg(Theme.baseFg())),
                            Span.styled("  " + linkedRoute, Theme.muted())));
                } else {
                    lines.add(Line.from(
                            Span.styled(" ↵ ", Theme.label().bold()),
                            Span.styled(linkedRoute, Style.EMPTY.fg(Theme.baseFg()))));
                }
            }
            if (ln.treeNode != null && ln.treeNode.info.remote) {
                if (linkedRoute == null || diagram.getRouteLayout(linkedRoute) == null) {
                    lines.add(Line.from(Span.raw("")));
                }
                // the direction in words, so it is not read the wrong way: the system comes in to Camel, or Camel
                // sends to it
                String system = BusinessEndpointLabels.systemName(ln.treeNode.info);
                String external = system != null ? "external " + system : "external";
                String arrow = "from".equals(ln.type) ? " " + external + " → Camel" : " Camel → " + external;
                lines.add(Line.from(
                        Span.styled(arrow, Theme.muted())));
            }

            if (ln.treeNode != null) {
                addBodyTypes(lines, ln.treeNode.info, area.width() - 3);
            }
            if (ln.treeNode != null && ln.treeNode.info.stat != null) {
                addStepStatistics(lines, ln.treeNode.info.stat, area.width() - 3);
            }
        } else {
            lines.add(Line.from(Span.styled(" (no node selected)", Style.EMPTY.dim())));
        }

        Paragraph paragraph = Paragraph.builder()
                .text(Text.from(lines))
                .block(Block.builder().borderType(BorderType.ROUNDED).borders(Borders.ALL).borderStyle(ctx.paneBorder(false))
                        .title(" Info ").build())
                .build();
        frame.renderWidget(paragraph, area);
    }

    /**
     * The body types the step has been reached with, across the messages (CAMEL-25750), one per line, with their kind,
     * and the formats of the payloads (CAMEL-27468); a step reached with bodies of more than one kind needs attention,
     * and one reached with more than one format is marked too. The diagram shows them cut, and with y only.
     */
    static void addBodyTypes(List<Line> lines, RouteDiagramLayoutEngine.NodeInfo info, int width) {
        addKameletInput(lines, info, width);
        if (info.bodyTypes.isEmpty()) {
            return;
        }
        boolean mixed = BodyTypes.mixed(info.bodyKinds);
        lines.add(Line.from(Span.raw("")));
        lines.add(Line.from(Span.styled(
                mixed || info.bodyKinds.isEmpty() ? " Body types:" : " Body types (" + info.bodyKinds.get(0) + "):",
                Theme.muted())));
        for (String type : info.bodyTypes) {
            lines.add(Line.from(Span.raw("   " + truncate(BodyTypes.simpleName(type), Math.max(4, width - 2)))));
        }
        // the formats of the payloads, from their Content-Type (CAMEL-27468)
        if (!info.bodyFormats.isEmpty()) {
            boolean formats = BodyTypes.mixedFormats(info.bodyFormats);
            lines.add(Line.from(Span.styled(formats ? " Formats:" : " Format:", Theme.muted()),
                    Span.raw(" " + truncate(BodyTypes.formats(info.bodyFormats), Math.max(4, width - 10)))));
            if (formats) {
                List<String> warning = wrapWords(
                        BodyTypes.and(info.bodyFormats) + ": the format here depends on the message",
                        Math.max(10, width - 2));
                for (int i = 0; i < warning.size(); i++) {
                    lines.add(Line.from(Span.styled((i == 0 ? " " + BodyTypes.MARK + " " : "   ") + warning.get(i),
                            Theme.warning())));
                }
            }
        }
        if (mixed) {
            List<String> warning = wrapWords(
                    BodyTypes.kinds(info.bodyKinds) + ": the body here depends on the path a message takes",
                    Math.max(10, width - 2));
            for (int i = 0; i < warning.size(); i++) {
                lines.add(Line.from(Span.styled((i == 0 ? " " + BodyTypes.MARK + " " : "   ") + warning.get(i),
                        Theme.warning())));
            }
        }
    }

    /**
     * What the Kamelet the step calls takes (CAMEL-27475): its data type, which Camel turns the body into before the
     * Kamelet sees it, so a Map that reaches a Kamelet that takes json is fine; a warning when its transformer does not
     * take the body.
     */
    private static void addKameletInput(List<Line> lines, RouteDiagramLayoutEngine.NodeInfo info, int width) {
        var in = info.kameletInput;
        if (in == null) {
            return;
        }
        lines.add(Line.from(Span.raw("")));
        lines.add(Line.from(Span.styled(" Kamelet takes:", Theme.muted()), Span.raw(" " + in.dataType())));
        String text = (in.description() != null ? in.description() + " " : "")
                      + "Camel turns the body into it" + (in.transformer() != null ? " (" + in.transformer() + ")" : "")
                      + " before the Kamelet sees it.";
        for (String line : wrapWords(text, Math.max(10, width - 2))) {
            lines.add(Line.from(Span.styled("   " + line, Theme.muted())));
        }
        if (Boolean.FALSE.equals(in.takesBody())) {
            List<String> warning = wrapWords(
                    (in.transformer() != null ? in.transformer() : in.dataType()) + " does not take this body: convert"
                                             + " it first",
                    Math.max(10, width - 2));
            for (int i = 0; i < warning.size(); i++) {
                lines.add(Line.from(Span.styled((i == 0 ? " " + BodyTypes.MARK + " " : "   ") + warning.get(i),
                        Theme.warning())));
            }
        }
    }

    /** The statistics of a step: its counts, its rate, its times, and how long since its last message. */
    private void addStepStatistics(List<Line> lines, RouteDiagramLayoutEngine.StatInfo stat, int width) {
        lines.add(Line.from(Span.raw("")));
        int w = numWidth(stat.exchangesTotal, stat.exchangesFailed, stat.exchangesInflight);
        lines.add(Line.from(
                Span.styled(" Total:    ", Theme.muted()),
                Span.raw(String.format("%" + w + "d", stat.exchangesTotal))));
        Style failStyle = stat.exchangesFailed > 0
                ? Theme.error().bold() : Style.EMPTY;
        lines.add(Line.from(
                Span.styled(" Failed:   ", Theme.muted()),
                Span.styled(String.format("%" + w + "d", stat.exchangesFailed), failStyle)));
        lines.add(Line.from(
                Span.styled(" Inflight: ", Theme.muted()),
                Span.raw(String.format("%" + w + "d", stat.exchangesInflight))));
        if (stat.exchangesThroughput != null && !stat.exchangesThroughput.isEmpty()) {
            String tpUnit = ctx.ratePerMinute ? " msg/m" : " msg/s";
            String tpValue = ctx.ratePerMinute
                    ? TuiHelper.throughputPerMinute(stat.exchangesThroughput)
                    : stat.exchangesThroughput;
            lines.add(Line.from(
                    Span.styled(" Rate:     ", Theme.muted()),
                    Span.raw(tpValue),
                    Span.styled(tpUnit, Theme.muted())));
        }

        if (stat.exchangesTotal > 0) {
            lines.add(Line.from(Span.raw("")));
            lines.add(Line.from(
                    Span.styled(" Mean: ", Theme.muted()),
                    Span.raw(formatDurationMs(stat.meanProcessingTime))));
            lines.add(Line.from(
                    Span.styled(" Max:  ", Theme.muted()),
                    Span.raw(formatDurationMs(stat.maxProcessingTime))));
            lines.add(Line.from(
                    Span.styled(" Min:  ", Theme.muted()),
                    Span.raw(formatDurationMs(stat.minProcessingTime))));
            lines.add(Line.from(
                    Span.styled(" Last: ", Theme.muted()),
                    Span.raw(formatDurationMs(stat.lastProcessingTime))));
            if (stat.p50ProcessingTime >= 0) {
                lines.add(Line.from(Span.raw("")));
                lines.add(Line.from(
                        Span.styled(" p50:  ", Theme.muted()),
                        Span.raw(formatDurationMs(stat.p50ProcessingTime))));
                lines.add(Line.from(
                        Span.styled(" p95:  ", Theme.muted()),
                        Span.raw(formatDurationMs(stat.p95ProcessingTime))));
                lines.add(Line.from(
                        Span.styled(" p99:  ", Theme.muted()),
                        Span.raw(formatDurationMs(stat.p99ProcessingTime))));
                lines.add(buildPercentileBarLine(
                        stat.p50ProcessingTime, stat.p95ProcessingTime,
                        stat.p99ProcessingTime, width));
            }

            if (stat.lastCompletedExchangeTimestamp > 0 || stat.lastFailedExchangeTimestamp > 0) {
                long now = System.currentTimeMillis();
                lines.add(Line.from(Span.raw("")));
                lines.add(Line.from(
                        Span.styled(" Since last:", Theme.muted())));
                if (stat.lastCompletedExchangeTimestamp > 0) {
                    long ago = now - stat.lastCompletedExchangeTimestamp;
                    lines.add(Line.from(
                            Span.styled("   ok:   ", Theme.muted()),
                            Span.raw(TimeUtils.printDuration(ago, false))));
                }
                if (stat.lastFailedExchangeTimestamp > 0) {
                    long ago = now - stat.lastFailedExchangeTimestamp;
                    lines.add(Line.from(
                            Span.styled("   fail: ", Theme.muted()),
                            Span.styled(TimeUtils.printDuration(ago, false),
                                    Theme.error())));
                }
            }
        }
    }

    void renderDetail(Frame frame, Rect area, IntegrationInfo info, String drillDownRouteId) {
        lastDetailArea = area;
        var selected = diagram.getSelectedEipNodeBox();
        if (selected == null || selected.layoutNode() == null) {
            frame.renderWidget(
                    MarkdownView.builder()
                            .source("*Select an EIP node*")
                            .block(Block.builder().borderType(BorderType.ROUNDED).borders(Borders.ALL)
                                    .borderStyle(ctx.paneBorder(false))
                                    .title(" EIP Detail ").build())
                            .styles(Theme.markdownStyles())
                            .syntaxTheme(Theme.syntaxTheme())
                            .build(),
                    area);
            return;
        }

        String nodeId = selected.layoutNode().id;
        String eipType = selected.layoutNode().type;
        if (nodeId == null || eipType == null) {
            frame.renderWidget(
                    MarkdownView.builder()
                            .source("*No detail available*")
                            .block(Block.builder().borderType(BorderType.ROUNDED).borders(Borders.ALL)
                                    .borderStyle(ctx.paneBorder(false))
                                    .title(" EIP Detail ").build())
                            .styles(Theme.markdownStyles())
                            .syntaxTheme(Theme.syntaxTheme())
                            .build(),
                    area);
            return;
        }

        // reset scroll when navigating to a different node
        if (!nodeId.equals(lastDetailNodeId)) {
            lastDetailNodeId = nodeId;
            detailScroll = 0;
        }

        // load route detail once (covers all routes and processors)
        ensureProcessorDetailLoaded(drillDownRouteId);

        // find the selected processor in the cached route data
        JsonObject processorEntry = findProcessorEntry(nodeId);

        StringBuilder md = new StringBuilder();
        CamelCatalog catalog = getCatalog(info);

        if (processorEntry != null) {
            String type = processorEntry.getString("type");
            String endpointUri = processorEntry.getString("endpointUri");

            if ("from".equals(type) && endpointUri != null && catalog != null) {
                renderEndpointDetail(md, catalog, endpointUri);
            } else if (type != null) {
                renderEipDetail(md, catalog, type, processorEntry.getMap("options"));
            } else {
                md.append("*No detail available*\n");
            }
        } else if (detailLoading) {
            md.append("*Loading...*\n");
        } else {
            md.append("*No detail available*\n");
        }

        String title = " " + eipType + " [" + nodeId + "] ";
        if (CharWidth.of(title) > area.width() - 4) {
            title = " " + CharWidth.truncateWithEllipsis(
                    eipType + " [" + nodeId + "]", area.width() - 6, CharWidth.TruncatePosition.MIDDLE) + " ";
        }

        frame.renderWidget(
                MarkdownView.builder()
                        .source(md.toString())
                        .scroll(detailScroll)
                        .block(Block.builder().borderType(BorderType.ROUNDED).borders(Borders.ALL)
                                .borderStyle(ctx.paneBorder(false))
                                .title(title).build())
                        .styles(Theme.markdownStyles())
                        .syntaxTheme(Theme.syntaxTheme())
                        .build(),
                area);
    }
}
