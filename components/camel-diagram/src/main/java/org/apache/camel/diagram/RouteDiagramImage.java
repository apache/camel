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
import java.util.Set;

import org.apache.camel.diagram.RouteDiagramLayoutEngine.LayoutRoute;
import org.apache.camel.diagram.RouteDiagramLayoutEngine.NodeLabelMode;
import org.apache.camel.diagram.RouteDiagramLayoutEngine.RouteInfo;
import org.apache.camel.diagram.TopologyErrorFrame.ErrorPath;
import org.apache.camel.diagram.TopologyErrorFrame.LineStyle;

import static org.apache.camel.diagram.RouteDiagramLayoutEngine.PADDING;
import static org.apache.camel.diagram.RouteDiagramLayoutEngine.SCALE;

/**
 * Draws routes as an image (PNG) at a zoom level, as the diagram of the Camel CLI does: detailed (cards with the title
 * and the detail below it), compact (cards of one line), bare (a mark and the text on one row) or overview (a cell per
 * step), or fit, the most detailed level in which the image is not taller than a height. The command line, the MCP tool
 * and the developer console draw the same image at the same level.
 */
public class RouteDiagramImage {

    /**
     * The tallest an image can be with {@link RouteDensity#FIT} when no height is given: the size limit of an image.
     */
    public static final int DEFAULT_FIT_HEIGHT = RouteDiagramRenderer.MAX_IMAGE_DIMENSION / SCALE;

    private final int boxWidth;
    private final int fontSize;
    private final NodeLabelMode labelMode;
    private boolean metrics;
    private boolean bodyTypes;
    private boolean problems;
    private boolean errors;
    private List<ErrorPath> errorPaths = List.of();
    private Set<String> highlighted;
    private RouteDiagramHelper.HighlightStyle highlightStyle;
    private RouteDensity density = RouteDensity.DETAILED;
    private boolean fit;
    private int fitHeight = DEFAULT_FIT_HEIGHT;

    /**
     * @param boxWidth  the width of a detailed step, in logical pixels
     * @param fontSize  the font size of the text of the steps, in logical pixels
     * @param labelMode what the steps show
     */
    public RouteDiagramImage(int boxWidth, int fontSize, NodeLabelMode labelMode) {
        this.boxWidth = boxWidth;
        this.fontSize = fontSize;
        this.labelMode = labelMode;
    }

    /** Whether to draw the counts of the messages at the heads of the arrows. */
    public RouteDiagramImage metrics(boolean metrics) {
        this.metrics = metrics;
        return this;
    }

    /**
     * Whether to show the body types the steps have been reached with ({@link RouteDiagramLayoutEngine#setBodyTypes}).
     */
    public RouteDiagramImage bodyTypes(boolean bodyTypes) {
        this.bodyTypes = bodyTypes;
        return this;
    }

    /** Whether to show the problems of the steps ({@link RouteDiagramLayoutEngine#setProblems}). */
    public RouteDiagramImage problems(boolean problems) {
        this.problems = problems;
        return this;
    }

    /**
     * Whether to draw the error handling of each route in a frame below its steps.
     *
     * @param paths the error paths of the topology, for the lines of the frames
     */
    public RouteDiagramImage errors(boolean errors, List<ErrorPath> paths) {
        this.errors = errors;
        this.errorPaths = paths != null ? paths : List.of();
        return this;
    }

    /** The steps to highlight, and how; null for none. */
    public RouteDiagramImage highlight(Set<String> nodeIds, RouteDiagramHelper.HighlightStyle style) {
        this.highlighted = nodeIds;
        this.highlightStyle = style;
        return this;
    }

    /**
     * The zoom level.
     *
     * @param  zoom                     detailed, compact, bare, overview or fit; null or blank for detailed
     * @param  height                   with fit, the tallest the image can be, in logical pixels; 0 or less for
     *                                  {@link #DEFAULT_FIT_HEIGHT}
     * @throws IllegalArgumentException when the zoom is not one of the levels
     */
    public RouteDiagramImage zoom(String zoom, int height) {
        this.fit = RouteDensity.FIT.equalsIgnoreCase(zoom);
        this.density = fit || zoom == null || zoom.isBlank() ? RouteDensity.DETAILED : RouteDensity.of(zoom);
        this.fitHeight = height > 0 ? Math.min(height, DEFAULT_FIT_HEIGHT) : DEFAULT_FIT_HEIGHT;
        return this;
    }

    /**
     * Lays out the routes and draws them.
     *
     * @throws IllegalStateException when the image is too large, also at the overview
     */
    public BufferedImage render(List<RouteInfo> routes, RouteDiagramRenderer.DiagramColors colors) {
        Laid laid = laid(routes);
        return laid.renderer().renderDiagram(laid.routes(), laid.height(), colors, highlighted, highlightStyle);
    }

    /** The density {@link #render} draws the routes at: with fit, the one the image fits at. */
    public RouteDensity densityOf(List<RouteInfo> routes) {
        return laid(routes).density();
    }

    private record Laid(List<LayoutRoute> routes, int height, RouteDiagramRenderer renderer, RouteDensity density) {
    }

    private Laid laid(List<RouteInfo> routes) {
        if (!fit) {
            return layout(routes, density);
        }
        // the whole image at one level: the most detailed one that is not too tall
        RouteDensity d = RouteDensity.DETAILED;
        Laid laid = layout(routes, d);
        while (d != RouteDensity.OVERVIEW && laid.height() + PADDING > fitHeight * SCALE) {
            d = d.zoomOut();
            laid = layout(routes, d);
        }
        return laid;
    }

    private Laid layout(List<RouteInfo> routes, RouteDensity d) {
        RouteDiagramLayoutEngine engine = new RouteDiagramLayoutEngine(d.boxWidth(boxWidth), fontSize, labelMode);
        // an image draws the steps as cards, or at a lower level as marks or cells
        engine.setCardStyle(true);
        engine.setDensity(d);
        engine.setBodyTypes(bodyTypes);
        engine.setProblems(problems);
        int rowHeight = RouteDiagramRenderer.rowHeight(fontSize);
        List<LayoutRoute> layoutRoutes = new ArrayList<>();
        int currentY = PADDING;
        for (RouteInfo route : routes) {
            // the engine lays out at its density: the steps are not placed on rows of text afterwards
            LayoutRoute lr = RouteErrorFrame.layout(engine, route, currentY, errors, highlighted, errorPaths,
                    LineStyle.TEXT, rowHeight, RouteDensity.DETAILED);
            layoutRoutes.add(lr);
            // the routes are as far apart as two steps: the space of a detailed diagram, smaller when zoomed out
            currentY = lr.maxY + RouteDiagramLayoutEngine.gap(d);
        }
        RouteDiagramRenderer renderer = new RouteDiagramRenderer(
                engine.getNodeWidth(), fontSize * SCALE, metrics).withDensity(d);
        return new Laid(layoutRoutes, currentY, renderer, d);
    }
}
