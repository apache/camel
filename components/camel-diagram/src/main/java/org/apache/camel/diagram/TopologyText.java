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

import org.apache.camel.diagram.TopologyLayoutEngine.TopologyEdgeInfo;
import org.apache.camel.diagram.TopologyLayoutEngine.TopologyNodeInfo;

/**
 * Draws the route topology as a text diagram (ASCII or Unicode) at a zoom level, as the topology of the Camel CLI in
 * the terminal does: detailed (a box per route with its lines), compact (a box of one line), bare (a route is a mark
 * and its name; the overview is drawn as bare, as a route is a name there too), or fit, the most detailed level in
 * which the topology fits a number of rows. The command line, the MCP tool and the developer console draw the same
 * topology at the same level.
 */
public class TopologyText {

    /** The rows the topology should fit in with {@link RouteDensity#FIT}, when no rows are given. */
    public static final int DEFAULT_FIT_ROWS = RouteDiagramText.DEFAULT_FIT_ROWS;

    private final int boxWidth;
    private boolean unicode;
    private boolean metrics;
    private boolean description;
    private boolean errors;
    private List<TopologyEdgeInfo> errorEdges = List.of();
    private RouteDensity density = RouteDensity.DETAILED;
    private boolean fit;
    private int fitRows = DEFAULT_FIT_ROWS;
    private RouteDensity drawnDensity = RouteDensity.DETAILED;

    /**
     * @param boxWidth the width of a detailed box, in logical pixels (as {@link TopologyLayoutEngine} takes it)
     */
    public TopologyText(int boxWidth) {
        this.boxWidth = boxWidth;
    }

    /** Whether to draw with Unicode box-drawing characters instead of plain ASCII. */
    public TopologyText unicode(boolean unicode) {
        this.unicode = unicode;
        return this;
    }

    /** Whether to draw the counts of the messages of the routes. */
    public TopologyText metrics(boolean metrics) {
        this.metrics = metrics;
        return this;
    }

    /** Whether a route shows its description instead of its id and endpoint. */
    public TopologyText description(boolean description) {
        this.description = description;
        return this;
    }

    /**
     * Whether to draw the routes reached only on error in a frame below the other routes, with where their failures
     * come from, instead of at the right of them.
     *
     * @param errorEdges the error paths of the topology, also when there is no frame: they tell which routes these are
     */
    public TopologyText errors(boolean errors, List<TopologyEdgeInfo> errorEdges) {
        this.errors = errors;
        this.errorEdges = errorEdges != null ? errorEdges : List.of();
        return this;
    }

    /**
     * The zoom level.
     *
     * @param  zoom                     detailed, compact, bare, overview or fit; null or blank for detailed
     * @param  rows                     with fit, the rows the topology should fit in; 0 or less for
     *                                  {@link #DEFAULT_FIT_ROWS}
     * @throws IllegalArgumentException when the zoom is not one of the levels
     */
    public TopologyText zoom(String zoom, int rows) {
        this.fit = RouteDensity.FIT.equalsIgnoreCase(zoom);
        this.density = fit || zoom == null || zoom.isBlank()
                ? RouteDensity.DETAILED : RouteDensity.of(zoom.trim()).forTopology();
        this.fitRows = rows > 0 ? rows : DEFAULT_FIT_ROWS;
        return this;
    }

    /** The density the last {@link #render} drew the topology at: with fit, the one it chose. */
    public RouteDensity drawnDensity() {
        return drawnDensity;
    }

    /**
     * Lays out the routes and draws them.
     *
     * @param nodes the routes, and the external systems when they are shown
     * @param edges the links between them (the calls)
     * @param ansi  whether to colour the counts and the external systems with ANSI escape codes
     */
    public String render(List<TopologyNodeInfo> nodes, List<TopologyEdgeInfo> edges, boolean ansi) {
        TopologyErrorFrame.mark(nodes, edges, errorEdges, description);
        RouteDensity d = density;
        Laid laid = layout(d, nodes, edges);
        while (fit && d != RouteDensity.BARE && !TopologyZoom.fits(laid.zoomed().layout(), fitRows)) {
            d = d.zoomOut().forTopology();
            laid = layout(d, nodes, edges);
        }
        drawnDensity = d;
        TopologyAsciiRenderer renderer = new TopologyAsciiRenderer(
                laid.engine().getNodeWidth(), unicode, metrics, description).withDensity(d);
        TopologyErrorFrame frame = laid.zoomed().frame();
        return ansi
                ? renderer.renderDiagram(laid.zoomed().layout(), frame)
                : renderer.renderDiagramPlain(laid.zoomed().layout(), frame);
    }

    private record Laid(TopologyLayoutEngine engine, TopologyZoom.Zoomed zoomed) {
    }

    private Laid layout(RouteDensity d, List<TopologyNodeInfo> nodes, List<TopologyEdgeInfo> edges) {
        TopologyLayoutEngine engine = engine(d);
        if (errors) {
            TopologyErrorFrame.Placed placed = TopologyErrorFrame.layout(
                    engine, nodes, edges, errorEdges, TopologyAsciiRenderer.ROW_HEIGHT);
            return new Laid(engine, TopologyZoom.apply(d, placed.layout(), placed.frame()));
        }
        return new Laid(engine, TopologyZoom.apply(d, engine.layout(nodes, edges), null));
    }

    /** The engine of a density: a zoomed out box is narrower, as it shows only its name. */
    private TopologyLayoutEngine engine(RouteDensity d) {
        TopologyLayoutEngine detailed = new TopologyLayoutEngine(boxWidth);
        if (d == RouteDensity.DETAILED) {
            return detailed;
        }
        int columns = new TopologyAsciiRenderer(detailed.getNodeWidth(), unicode).getBoxWidth();
        return TopologyZoom.engine(TopologyZoom.columns(d, columns));
    }
}
