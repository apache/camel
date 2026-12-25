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
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

import org.apache.camel.diagram.RouteDiagramLayoutEngine.LayoutRoute;
import org.apache.camel.diagram.RouteDiagramLayoutEngine.NodeLabelMode;
import org.apache.camel.diagram.RouteDiagramLayoutEngine.RouteInfo;
import org.apache.camel.diagram.TopologyErrorFrame.ErrorPath;
import org.apache.camel.diagram.TopologyErrorFrame.LineStyle;

/**
 * Draws routes as a text diagram (ASCII or Unicode) at a zoom level, as the diagram of the Camel CLI in the terminal
 * does: detailed, compact, bare or overview ({@link RouteDensity}), or fit, the most detailed level in which each route
 * fits a number of rows. The command line, the MCP tool and the developer console draw the same diagram at the same
 * level.
 */
public class RouteDiagramText {

    /** The rows a route should fit in with {@link RouteDensity#FIT}, when no rows are given. */
    public static final int DEFAULT_FIT_ROWS = 40;

    private final int boxWidth;
    private final int fontSize;
    private final NodeLabelMode labelMode;
    private boolean unicode;
    private boolean metrics;
    private boolean errors;
    private List<ErrorPath> errorPaths = List.of();
    private Set<String> highlighted;
    private RouteDiagramHelper.HighlightStyle highlightStyle;
    private RouteDensity density = RouteDensity.DETAILED;
    private boolean fit;
    private int fitRows = DEFAULT_FIT_ROWS;

    /**
     * @param boxWidth  the width of a detailed step, in logical pixels
     * @param fontSize  the font size the layout engine measures the text with
     * @param labelMode what the steps show
     */
    public RouteDiagramText(int boxWidth, int fontSize, NodeLabelMode labelMode) {
        this.boxWidth = boxWidth;
        this.fontSize = fontSize;
        this.labelMode = labelMode;
    }

    /** Whether to draw with Unicode box-drawing characters instead of plain ASCII. */
    public RouteDiagramText unicode(boolean unicode) {
        this.unicode = unicode;
        return this;
    }

    /** Whether to draw the counts of the messages at the heads of the arrows. */
    public RouteDiagramText metrics(boolean metrics) {
        this.metrics = metrics;
        return this;
    }

    /**
     * Whether to draw the error handling of each route in a frame below its steps.
     *
     * @param paths the error paths of the topology, for the lines of the frames
     */
    public RouteDiagramText errors(boolean errors, List<ErrorPath> paths) {
        this.errors = errors;
        this.errorPaths = paths != null ? paths : List.of();
        return this;
    }

    /** The steps to highlight, and how; null for none. */
    public RouteDiagramText highlight(Set<String> nodeIds, RouteDiagramHelper.HighlightStyle style) {
        this.highlighted = nodeIds;
        this.highlightStyle = style;
        return this;
    }

    /**
     * The zoom level.
     *
     * @param  zoom                     detailed, compact, bare, overview or fit; null or blank for detailed
     * @param  rows                     with fit, the rows each route should fit in; 0 or less for
     *                                  {@link #DEFAULT_FIT_ROWS}
     * @throws IllegalArgumentException when the zoom is not one of the levels
     */
    public RouteDiagramText zoom(String zoom, int rows) {
        this.fit = RouteDensity.FIT.equalsIgnoreCase(zoom);
        this.density = fit || zoom == null || zoom.isBlank() ? RouteDensity.DETAILED : RouteDensity.of(zoom);
        this.fitRows = rows > 0 ? rows : DEFAULT_FIT_ROWS;
        return this;
    }

    /**
     * Lays out the routes and draws them.
     *
     * @param ansi whether to colour the counts and the highlighted steps with ANSI escape codes
     */
    public String render(List<RouteInfo> routes, boolean ansi) {
        Map<RouteDensity, RouteDiagramLayoutEngine> engines = new EnumMap<>(RouteDensity.class);
        if (!fit) {
            // the routes under one another, all at the same level
            RouteDiagramLayoutEngine engine = engine(engines, density);
            List<LayoutRoute> layoutRoutes = new ArrayList<>();
            int currentY = RouteDiagramLayoutEngine.PADDING;
            for (RouteInfo route : routes) {
                LayoutRoute lr = layout(engine, route, currentY, density);
                layoutRoutes.add(lr);
                currentY = lr.maxY + RouteDiagramLayoutEngine.V_GAP;
            }
            return draw(engine, density, layoutRoutes, currentY, ansi);
        }
        // each route at its own level: a level lays its steps out with its own width, so each route is drawn apart
        StringBuilder sb = new StringBuilder();
        for (RouteInfo route : routes) {
            RouteDensity.Fitted fitted
                    = RouteDensity.fit(d -> layout(engine(engines, d), route, 0, d), fitRows);
            LayoutRoute lr = fitted.layout();
            if (!sb.isEmpty()) {
                sb.append('\n');
            }
            sb.append(draw(engine(engines, fitted.density()), fitted.density(), List.of(lr), lr.maxY, ansi));
        }
        return sb.toString();
    }

    private LayoutRoute layout(RouteDiagramLayoutEngine engine, RouteInfo route, int startY, RouteDensity d) {
        return RouteErrorFrame.layout(engine, route, startY, errors, highlighted, errorPaths,
                unicode ? LineStyle.UNICODE : LineStyle.ASCII, RouteDiagramAsciiRenderer.ROW_HEIGHT, d);
    }

    private String draw(
            RouteDiagramLayoutEngine engine, RouteDensity d, List<LayoutRoute> layoutRoutes, int totalHeight,
            boolean ansi) {
        RouteDiagramAsciiRenderer renderer
                = new RouteDiagramAsciiRenderer(engine.getNodeWidth(), unicode, metrics).withDensity(d);
        return ansi
                ? renderer.renderDiagramAnsi(layoutRoutes, totalHeight, highlighted, highlightStyle)
                : renderer.renderDiagram(layoutRoutes, totalHeight, highlighted, highlightStyle);
    }

    private RouteDiagramLayoutEngine engine(Map<RouteDensity, RouteDiagramLayoutEngine> engines, RouteDensity d) {
        return engines.computeIfAbsent(d, k -> new RouteDiagramLayoutEngine(k.boxWidth(boxWidth), fontSize, labelMode));
    }
}
