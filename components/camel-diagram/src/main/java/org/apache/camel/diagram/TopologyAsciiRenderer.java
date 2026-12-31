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
import java.util.Arrays;
import java.util.Comparator;
import java.util.List;
import java.util.function.UnaryOperator;

import org.apache.camel.diagram.TopologyLayoutEngine.TopologyLayoutEdge;
import org.apache.camel.diagram.TopologyLayoutEngine.TopologyLayoutNode;
import org.apache.camel.diagram.TopologyLayoutEngine.TopologyLayoutResult;

import static org.apache.camel.diagram.RouteDiagramHelper.wrapText;

/**
 * Renders topology diagrams as ASCII art or Unicode box-drawing text.
 */
public class TopologyAsciiRenderer {

    private static final int Y_SCALE = 20;
    /** The height of a row of text, in layout units: for {@link TopologyErrorFrame#layout}. */
    public static final int ROW_HEIGHT = Y_SCALE;
    private static final int MIN_BOX_WIDTH = 16;
    private static final int X_DIVISOR = 15;
    private static final int MAX_WRAP_LINES = RouteDiagramHelper.MAX_WRAP_LINES;

    private static final char UNI_H = '─';
    private static final char UNI_V = '│';
    private static final char UNI_TL = '┌';
    private static final char UNI_TR = '┐';
    private static final char UNI_BL = '└';
    private static final char UNI_BR = '┘';
    private static final char UNI_ARROW = '▼';
    private static final char UNI_ARROW_UP = '▲';
    private static final char UNI_DASH_V = '┆';
    private static final char UNI_DASH_H = '┄';
    private static final char UNI_MARK = '●';
    private static final char UNI_EXTERNAL_MARK = '◌';
    private static final char ERROR_MARK = '!';

    private final int nodeWidth;
    private final int boxWidth;
    private final boolean unicode;
    private final boolean metrics;
    private final boolean showDescription;
    private final List<CounterPos> counterPositions = new ArrayList<>();
    private final List<NodeBox> nodeBoxes = new ArrayList<>();
    private RouteDensity density = RouteDensity.DETAILED;
    private TopologyErrorFrame errorFrame;
    private UnaryOperator<String> names = UnaryOperator.identity();

    public enum CounterType {
        OK,
        FAIL,
        TRIGGER,
        EXTERNAL
    }

    public record CounterPos(int row, int col, int length, CounterType type) {
    }

    public record NodeBox(String routeId, int startRow, int endRow, int startCol, int endCol, int layer) {
    }

    public TopologyAsciiRenderer(int nodeWidth, boolean unicode) {
        this(nodeWidth, unicode, false, false);
    }

    public TopologyAsciiRenderer(int nodeWidth, boolean unicode, boolean metrics, boolean showDescription) {
        this.nodeWidth = nodeWidth;
        this.boxWidth = Math.max(MIN_BOX_WIDTH, nodeWidth / X_DIVISOR);
        this.unicode = unicode;
        this.metrics = metrics;
        this.showDescription = showDescription;
    }

    /**
     * How much room a route takes ({@link TopologyZoom}): a box with its lines (detailed), a box of one line with the
     * count in its border (compact), or a mark and a name on a row (bare; the overview is drawn as bare, as a route is
     * a name there too). The layout must have been placed with the same density by {@link TopologyZoom#apply}.
     */
    public TopologyAsciiRenderer withDensity(RouteDensity density) {
        this.density = density != null ? density.forTopology() : RouteDensity.DETAILED;
        return this;
    }

    public int getBoxWidth() {
        return boxWidth;
    }

    public List<CounterPos> getCounterPositions() {
        return counterPositions;
    }

    public List<NodeBox> getNodeBoxes() {
        return nodeBoxes;
    }

    public String renderDiagram(TopologyLayoutResult result) {
        String plain = renderDiagramPlain(result);
        return applyAnsiColors(plain);
    }

    /**
     * Renders the diagram with its error handling in a frame below the routes, laid out by
     * {@link TopologyErrorFrame#layout}.
     */
    public String renderDiagram(TopologyLayoutResult result, TopologyErrorFrame frame) {
        return applyAnsiColors(renderDiagramPlain(result, frame));
    }

    public String renderDiagramPlain(TopologyLayoutResult result) {
        return renderDiagramPlain(result, null);
    }

    /** Renders the diagram without colors, with its error handling in a frame below the routes when given. */
    public String renderDiagramPlain(TopologyLayoutResult result, TopologyErrorFrame frame) {
        counterPositions.clear();
        nodeBoxes.clear();
        errorFrame = frame;
        names = TopologyErrorFrame.namesOf(result.nodes, showDescription);

        // a bare route is a mark and its name, which can reach past the column of a box
        int gridWidth = toCol(result.totalWidth) + boxWidth + (density.boxed() ? 4 : 8);
        int gridHeight = toRow(result.totalHeight) + 10;
        // a line can go around the boxes
        TopologyTextLines lines = lines(result);
        gridWidth = Math.max(gridWidth, lines.width() + 1);
        gridHeight = Math.max(gridHeight, lines.height());
        gridWidth = Math.max(gridWidth, 40);
        gridHeight = Math.max(gridHeight, 10);
        if (frame != null && frame.routeIds().isEmpty()) {
            frame = null;
        }
        if (frame != null) {
            // the frame takes in the lines under its routes
            for (TopologyLayoutNode node : result.nodes) {
                if (frame.routeIds().contains(node.routeId)) {
                    for (String line : frame.lines(node.routeId, lineStyle(), names)) {
                        gridWidth = Math.max(gridWidth, toCol(node.x) + line.length() + 4);
                    }
                }
            }
        }

        char[][] grid = new char[gridHeight][gridWidth];
        for (char[] row : grid) {
            Arrays.fill(row, ' ');
        }
        if (frame != null) {
            drawErrorFrame(grid, result, frame);
        }

        // Draw edges first (behind nodes)
        drawEdges(grid, lines);

        // Draw self-loops
        for (TopologyLayoutEdge edge : result.edges) {
            if (edge.selfLoop) {
                drawSelfLoop(grid, edge);
            }
        }

        // Draw nodes on top
        for (TopologyLayoutNode node : result.nodes) {
            drawNode(grid, node);
        }
        if (frame != null) {
            drawErrorLines(grid, result, frame);
        }

        return gridToString(grid);
    }

    private TopologyErrorFrame.LineStyle lineStyle() {
        return unicode ? TopologyErrorFrame.LineStyle.UNICODE : TopologyErrorFrame.LineStyle.ASCII;
    }

    /** The frame of the error handling: from its top to the bottom of the diagram, as wide as the diagram. */
    private void drawErrorFrame(char[][] grid, TopologyLayoutResult result, TopologyErrorFrame frame) {
        int top = toRow(frame.topY());
        int bottom = toRow(result.totalHeight) - 1;
        int right = grid[0].length - 2;
        char h = unicode ? UNI_DASH_H : '-';
        char v = unicode ? UNI_DASH_V : ':';
        for (int c = 1; c < right; c++) {
            setChar(grid, top, c, h);
            setChar(grid, bottom, c, h);
        }
        for (int r = top + 1; r < bottom; r++) {
            setChar(grid, r, 0, v);
            setChar(grid, r, right, v);
        }
        setChar(grid, top, 0, unicode ? '\u256d' : '+');
        setChar(grid, top, right, unicode ? '\u256e' : '+');
        setChar(grid, bottom, 0, unicode ? '\u2570' : '+');
        setChar(grid, bottom, right, unicode ? '\u256f' : '+');
        drawText(grid, top, 2, " " + TopologyErrorFrame.TITLE + " ");
    }

    /** Under each route of the frame: where its failures come from and how they are handled. */
    private void drawErrorLines(char[][] grid, TopologyLayoutResult result, TopologyErrorFrame frame) {
        for (TopologyLayoutNode node : result.nodes) {
            if (frame.routeIds().contains(node.routeId)) {
                int row = toRow(node.y) + boxHeight(node);
                for (String line : frame.lines(node.routeId, lineStyle(), names)) {
                    drawText(grid, row++, toCol(node.x), line);
                }
            }
        }
    }

    private static boolean isExternalNode(TopologyLayoutNode node) {
        return node.nodeType != null && node.nodeType.startsWith("external");
    }

    /**
     * The line of a route that is only reached on an error, or null; the frame of the error handling says it already.
     */
    private String onError(TopologyLayoutNode node) {
        return node.onError == null || errorFrame != null ? null : ERROR_MARK + " " + node.onError;
    }

    /** The first line of a box: the description, else the uri of an external system or the id of a route. */
    private String label(TopologyLayoutNode node) {
        if (showDescription && node.description != null && !node.description.isBlank()) {
            return node.description;
        }
        return isExternalNode(node) ? node.from : node.routeId;
    }

    /** The messages of a route: ok, and failed after a slash with a !, or empty without metrics. */
    private String count(TopologyLayoutNode node) {
        if (!metrics || node.exchangesTotal <= 0 && node.exchangesFailed <= 0) {
            return "";
        }
        long ok = node.exchangesTotal - node.exchangesFailed;
        StringBuilder sb = new StringBuilder();
        if (ok > 0) {
            sb.append(ok);
        }
        if (node.exchangesFailed > 0) {
            if (!sb.isEmpty()) {
                sb.append("/");
            }
            sb.append(node.exchangesFailed).append("!");
        }
        return sb.toString();
    }

    /** The positions of the ok and the failed parts of a count drawn at the given row and column, for the colours. */
    private void addCounterPositions(TopologyLayoutNode node, String count, int row, int col) {
        long ok = node.exchangesTotal - node.exchangesFailed;
        if (ok > 0) {
            counterPositions.add(new CounterPos(row, col, String.valueOf(ok).length(), CounterType.OK));
        }
        if (node.exchangesFailed > 0) {
            String failStr = node.exchangesFailed + "!";
            counterPositions.add(
                    new CounterPos(row, col + count.length() - failStr.length(), failStr.length(), CounterType.FAIL));
        }
    }

    private void drawNode(char[][] grid, TopologyLayoutNode node) {
        if (!density.boxed()) {
            drawBareNode(grid, node);
            return;
        }
        int col = toCol(node.x);
        int row = toRow(node.y);

        String line1 = label(node);
        if (density == RouteDensity.COMPACT) {
            drawCompactNode(grid, node, onError(node) != null ? ERROR_MARK + " " + line1 : line1, col, row);
            return;
        }

        List<String> lines = new ArrayList<>(wrapText(line1, boxWidth - 4));
        String onError = onError(node);
        if (onError != null) {
            lines.addAll(wrapText(onError, boxWidth - 4));
        } else if (!isExternalNode(node) && !showDescription) {
            String line2 = "(" + node.from + ")";
            List<String> fromLines = wrapText(line2, boxWidth - 4);
            lines.addAll(fromLines);
            // Always reserve 2 lines for from so all boxes have the same height
            if (fromLines.size() < 2) {
                lines.add("");
            }
        }

        if (metrics) {
            if (node.exchangesTotal > 0 || node.exchangesFailed > 0) {
                long ok = node.exchangesTotal - node.exchangesFailed;
                StringBuilder sb = new StringBuilder();
                if (ok > 0) {
                    sb.append(ok);
                }
                if (node.exchangesFailed > 0) {
                    if (!sb.isEmpty()) {
                        sb.append("/");
                    }
                    sb.append(node.exchangesFailed).append("!");
                }
                lines.add(sb.toString());
            } else if (!isExternalNode(node)) {
                lines.add("");
            }
        }

        // Trim to MAX_WRAP_LINES
        while (lines.size() > MAX_WRAP_LINES + 1) {
            lines.remove(lines.size() - 1);
        }

        int height = 2 + lines.size();
        if (row + height >= grid.length) {
            return;
        }

        boolean ext = isExternalNode(node);
        char h = ext ? (unicode ? UNI_DASH_H : '-') : (unicode ? UNI_H : '-');
        char v = ext ? (unicode ? UNI_DASH_V : ':') : (unicode ? UNI_V : '|');

        // Top border
        setChar(grid, row, col, unicode ? UNI_TL : '+');
        for (int c = col + 1; c < col + boxWidth - 1; c++) {
            setChar(grid, row, c, h);
        }
        setChar(grid, row, col + boxWidth - 1, unicode ? UNI_TR : '+');

        // Bottom border
        int bottom = row + height - 1;
        setChar(grid, bottom, col, unicode ? UNI_BL : '+');
        for (int c = col + 1; c < col + boxWidth - 1; c++) {
            setChar(grid, bottom, c, h);
        }
        setChar(grid, bottom, col + boxWidth - 1, unicode ? UNI_BR : '+');

        // Content
        int innerWidth = boxWidth - 4;
        for (int i = 0; i < lines.size(); i++) {
            int r = row + 1 + i;
            setChar(grid, r, col, v);
            setChar(grid, r, col + boxWidth - 1, v);
            for (int c = col + 1; c < col + boxWidth - 1; c++) {
                setChar(grid, r, c, ' ');
            }
            String text = lines.get(i);
            if (text.length() > innerWidth) {
                text = text.substring(0, Math.max(1, innerWidth - 3)) + "...";
            }
            int textCol = col + 2 + Math.max(0, (innerWidth - text.length()) / 2);
            drawText(grid, r, textCol, text);

            // Track counter positions for ANSI coloring
            if (isExternalNode(node) && i == 0) {
                counterPositions.add(new CounterPos(r, textCol, text.length(), CounterType.EXTERNAL));
            }
            if (metrics && i == lines.size() - 1 && node.exchangesTotal > 0) {
                long ok = node.exchangesTotal - node.exchangesFailed;
                if (ok > 0) {
                    String okStr = "" + ok;
                    counterPositions.add(new CounterPos(r, textCol, okStr.length(), CounterType.OK));
                }
                if (node.exchangesFailed > 0) {
                    String failStr = node.exchangesFailed + "!";
                    int failCol = textCol + text.length() - failStr.length();
                    counterPositions.add(new CounterPos(r, failCol, failStr.length(), CounterType.FAIL));
                }
            }
        }

        nodeBoxes.add(new NodeBox(node.routeId, row, row + height - 1, col, col + boxWidth - 1, node.layer));
    }

    /** A route at the compact density: a box of one line, its label, with the count of its messages in its border. */
    private void drawCompactNode(char[][] grid, TopologyLayoutNode node, String label, int col, int row) {
        if (row + 3 >= grid.length) {
            return;
        }
        boolean ext = isExternalNode(node);
        char h = ext ? (unicode ? UNI_DASH_H : '-') : (unicode ? UNI_H : '-');
        char v = ext ? (unicode ? UNI_DASH_V : ':') : (unicode ? UNI_V : '|');
        int right = col + boxWidth - 1;
        int bottom = row + 2;
        for (int c = col + 1; c < right; c++) {
            setChar(grid, row, c, h);
            setChar(grid, row + 1, c, ' ');
            setChar(grid, bottom, c, h);
        }
        setChar(grid, row, col, unicode ? UNI_TL : '+');
        setChar(grid, row, right, unicode ? UNI_TR : '+');
        setChar(grid, bottom, col, unicode ? UNI_BL : '+');
        setChar(grid, bottom, right, unicode ? UNI_BR : '+');
        setChar(grid, row + 1, col, v);
        setChar(grid, row + 1, right, v);

        int innerWidth = boxWidth - 4;
        String text = fit(label, innerWidth);
        int textCol = col + 2 + Math.max(0, (innerWidth - text.length()) / 2);
        drawText(grid, row + 1, textCol, text);
        if (ext) {
            counterPositions.add(new CounterPos(row + 1, textCol, text.length(), CounterType.EXTERNAL));
        }

        String count = count(node);
        if (!count.isEmpty() && count.length() + 4 < innerWidth) {
            // in the bottom border, a space either side
            int countCol = right - 2 - count.length();
            drawText(grid, bottom, countCol - 1, " " + count + " ");
            addCounterPositions(node, count, bottom, countCol);
        }
        nodeBoxes.add(new NodeBox(node.routeId, row, bottom, col, right, node.layer));
    }

    /**
     * A route at the bare density: a mark, its label and the count of its messages on one row, with no box; the arrows
     * meet at the mark.
     */
    private void drawBareNode(char[][] grid, TopologyLayoutNode node) {
        int col = toCol(node.x);
        int row = toRow(node.y);
        if (row >= grid.length) {
            return;
        }
        boolean ext = isExternalNode(node);
        String count = count(node);
        String label = bareLabel(node, count);
        char mark = ext ? (unicode ? UNI_EXTERNAL_MARK : 'o') : (unicode ? UNI_MARK : '*');
        setChar(grid, row, col + 1, onError(node) != null ? ERROR_MARK : mark);
        drawText(grid, row, col + 3, label);
        if (ext) {
            counterPositions.add(new CounterPos(row, col + 3, label.length(), CounterType.EXTERNAL));
        }
        int end = col + 3 + label.length();
        if (!count.isEmpty()) {
            drawText(grid, row, end + 1, count);
            addCounterPositions(node, count, row, end + 1);
            end += count.length() + 1;
        }
        nodeBoxes.add(new NodeBox(node.routeId, row, row, col, end - 1, node.layer));
    }

    /** The label of a bare route: up to half way to the next route of the layer, with its count. */
    private String bareLabel(TopologyLayoutNode node, String count) {
        return fit(label(node), Math.max(4, boxWidth + 4 - 3 - (count.isEmpty() ? 0 : count.length() + 1)));
    }

    /** The text cut to the given width, with ... at the end when it is cut. */
    private static String fit(String text, int width) {
        if (text == null) {
            return "";
        }
        if (text.length() <= width) {
            return text;
        }
        return text.substring(0, Math.max(1, width - 3)) + "...";
    }

    /** Where the arrows meet a route: the middle of its box, or the mark of a bare route. */
    private int anchorCol(TopologyLayoutNode node) {
        return density.boxed() ? toCol(node.x + node.width / 2) : toCol(node.x) + 1;
    }

    /** The lines between the routes, around the boxes that are in their way. */
    TopologyTextLines lines(TopologyLayoutResult result) {
        return new TopologyTextLines(result.nodes, result.edges, this::box, this::loop, this::isDashed);
    }

    /** Where a route is drawn. */
    private TopologyTextLines.Box box(TopologyLayoutNode node) {
        int col = toCol(node.x);
        int row = toRow(node.y);
        int right = col + boxWidth - 1;
        if (!density.boxed()) {
            String count = count(node);
            right = col + 2 + bareLabel(node, count).length() + (count.isEmpty() ? 0 : count.length() + 1);
        }
        return new TopologyTextLines.Box(row, row + boxHeight(node) - 1, col, right, anchorCol(node));
    }

    /** The first row of the link of a route to itself: a compact box is only three rows high, as the link is. */
    private int loopRow(TopologyLayoutNode node) {
        return toRow(node.y) + (density == RouteDensity.DETAILED ? 1 : 0);
    }

    /** Where the link of a route to itself is drawn: right of its box, or a mark after the name of a bare route. */
    private TopologyTextLines.Box loop(TopologyLayoutNode node) {
        int row = loopRow(node);
        if (!density.boxed()) {
            int mark = box(node).right() + 2;
            return new TopologyTextLines.Box(row, row, mark, mark, mark);
        }
        int col = toCol(node.x) + boxWidth;
        return new TopologyTextLines.Box(row, row + 2, col, col + 2, col);
    }

    private boolean isDashed(TopologyLayoutEdge edge) {
        return isExternalNode(edge.from) || isExternalNode(edge.to);
    }

    private void drawEdges(char[][] grid, TopologyTextLines lines) {
        for (TopologyTextLines.Line line : lines.lines()) {
            for (int[] cell : line.cells()) {
                setChar(grid, cell[0], cell[1], lines.symbol(cell, unicode));
            }
        }
        // the heads last, so no line is drawn over them
        for (TopologyTextLines.Line line : lines.lines()) {
            // up when the route reads from the system
            char head = line.edge().poll ? unicode ? UNI_ARROW_UP : '^' : unicode ? UNI_ARROW : 'v';
            setChar(grid, line.head()[0], line.head()[1], head);
        }
    }

    private void drawSelfLoop(char[][] grid, TopologyLayoutEdge edge) {
        int col = toCol(edge.from.x) + boxWidth;
        int topRow = loopRow(edge.from);
        if (!density.boxed()) {
            // no box to go around: a mark
            setChar(grid, topRow, loop(edge.from).anchor(), unicode ? '\u21ba' : '@');
            return;
        }
        int botRow = topRow + 2;

        char h = unicode ? UNI_H : '-';
        char v = unicode ? UNI_V : '|';

        // Small loop on right side
        for (int c = col; c < col + 3; c++) {
            setChar(grid, topRow, c, h);
            setChar(grid, botRow, c, h);
        }
        setChar(grid, topRow + 1, col + 2, v);
        setChar(grid, topRow, col + 2, unicode ? UNI_TR : '+');
        setChar(grid, botRow, col + 2, unicode ? UNI_BR : '+');

    }

    private int boxHeight(TopologyLayoutNode node) {
        if (density != RouteDensity.DETAILED) {
            return TopologyZoom.boxRows(density);
        }
        if (isExternalNode(node)) {
            int lines = wrapText(label(node), boxWidth - 4).size();
            if (metrics && node.exchangesTotal > 0) {
                lines++;
            }
            return 2 + Math.min(lines, MAX_WRAP_LINES + 1);
        }
        String onError = onError(node);
        int lines = onError == null
                ? 3 // routeId + from (2 lines reserved)
                : wrapText(label(node), boxWidth - 4).size() + wrapText(onError, boxWidth - 4).size();
        if (metrics) {
            lines++;
        }
        return 2 + Math.min(lines, MAX_WRAP_LINES + 1);
    }

    private String applyAnsiColors(String plain) {
        if (counterPositions.isEmpty()) {
            return plain;
        }
        String[] lines = plain.split("\n", -1);
        List<CounterPos> sorted = new ArrayList<>(counterPositions);
        sorted.sort(
                Comparator.comparingInt(CounterPos::row).thenComparing(Comparator.comparingInt(CounterPos::col).reversed()));
        for (CounterPos cp : sorted) {
            if (cp.row >= 0 && cp.row < lines.length) {
                String line = lines[cp.row];
                if (cp.col >= 0 && cp.col + cp.length <= line.length()) {
                    String before = line.substring(0, cp.col);
                    String counter = line.substring(cp.col, cp.col + cp.length);
                    String after = line.substring(cp.col + cp.length);
                    String color = switch (cp.type) {
                        case OK -> "\033[32m";
                        case FAIL -> "\033[31m";
                        case TRIGGER -> "\033[33m";
                        case EXTERNAL -> "\033[36m";
                    };
                    lines[cp.row] = before + color + counter + "\033[0m" + after;
                }
            }
        }
        return String.join("\n", lines);
    }

    private int toCol(int pixelX) {
        if (nodeWidth == 0) {
            return 0;
        }
        return pixelX * boxWidth / nodeWidth;
    }

    private int toRow(int pixelY) {
        return pixelY / Y_SCALE;
    }

    private void setChar(char[][] grid, int row, int col, char ch) {
        if (row >= 0 && row < grid.length && col >= 0 && col < grid[0].length) {
            grid[row][col] = ch;
        }
    }

    private void drawText(char[][] grid, int row, int col, String text) {
        for (int i = 0; i < text.length(); i++) {
            setChar(grid, row, col + i, text.charAt(i));
        }
    }

    private String gridToString(char[][] grid) {
        int lastRow = 0;
        for (int r = 0; r < grid.length; r++) {
            if (!new String(grid[r]).isBlank()) {
                lastRow = r;
            }
        }
        StringBuilder sb = new StringBuilder();
        for (int r = 0; r <= lastRow; r++) {
            sb.append(new String(grid[r]).stripTrailing());
            sb.append('\n');
        }
        return sb.toString();
    }

}
