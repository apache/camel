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
import java.util.List;
import java.util.Set;

import org.apache.camel.diagram.RouteDiagramLayoutEngine.Bounds;
import org.apache.camel.diagram.RouteDiagramLayoutEngine.LayoutNode;
import org.apache.camel.diagram.RouteDiagramLayoutEngine.LayoutRoute;
import org.apache.camel.diagram.RouteDiagramLayoutEngine.StatInfo;
import org.apache.camel.diagram.RouteDiagramLayoutEngine.TreeNode;

import static org.apache.camel.diagram.RouteDiagramLayoutEngine.BRANCH_CHILD_TYPES;
import static org.apache.camel.diagram.RouteDiagramLayoutEngine.PADDING;
import static org.apache.camel.diagram.RouteDiagramLayoutEngine.SCOPE_BOX_PAD;

/**
 * Renders route diagrams as plain ASCII art or Unicode box-drawing text.
 */
public class RouteDiagramAsciiRenderer {

    private static final int Y_SCALE = 20;
    /** The height of a row of text, in layout units: for {@link RouteErrorFrame#add}. */
    public static final int ROW_HEIGHT = Y_SCALE;
    private static final int MIN_BOX_WIDTH = 16;
    private static final int X_DIVISOR = 15;

    // Unicode box-drawing characters
    private static final char UNI_H = '─';     // ─
    private static final char UNI_V = '│';     // │
    private static final char UNI_TL = '┌';    // ┌
    private static final char UNI_TR = '┐';    // ┐
    private static final char UNI_BL = '└';    // └
    private static final char UNI_BR = '┘';    // ┘
    private static final char UNI_T_DOWN = '┬'; // ┬
    private static final char UNI_T_UP = '┴';  // ┴
    private static final char UNI_CROSS = '┼'; // ┼
    private static final char UNI_ARROW = '▼'; // ▼
    private static final char UNI_DASH_H = '╌'; // ╌
    private static final char UNI_DASH_V = '╎'; // ╎
    /** The columns of a step at the overview density: its cell, and the room to the next branch. */
    private static final int OVERVIEW_COLUMNS = 2;

    private final int nodeWidth;
    private int boxWidth;
    private RouteDensity density = RouteDensity.DETAILED;
    private final boolean unicode;
    private final boolean metrics;
    private final List<CounterPos> counterPositions = new ArrayList<>();

    public enum CounterType {
        OK,
        FAIL,
        HIGHLIGHT_SUCCESS,
        HIGHLIGHT_FAIL,
        EXTERNAL
    }

    public record CounterPos(int row, int col, int length, CounterType type) {
    }

    public RouteDiagramAsciiRenderer(int nodeWidth) {
        this(nodeWidth, false, false);
    }

    public RouteDiagramAsciiRenderer(int nodeWidth, boolean unicode) {
        this(nodeWidth, unicode, false);
    }

    public RouteDiagramAsciiRenderer(int nodeWidth, boolean unicode, boolean metrics) {
        this.nodeWidth = nodeWidth;
        this.boxWidth = Math.max(MIN_BOX_WIDTH, nodeWidth / X_DIVISOR);
        this.unicode = unicode;
        this.metrics = metrics;
    }

    public int getBoxWidth() {
        return boxWidth;
    }

    /**
     * How much room a step takes, as in the diagram of the Camel CLI: the routes must have been laid out with the same
     * density ({@link RouteDensity#apply}).
     * <ul>
     * <li>detailed: a box with up to three lines of text</li>
     * <li>compact: a box with one line of text</li>
     * <li>bare: no box, a step is a mark and its text on one row</li>
     * <li>overview: a step is a cell, to see the shape of a large route</li>
     * </ul>
     */
    public RouteDiagramAsciiRenderer withDensity(RouteDensity density) {
        this.density = density != null ? density : RouteDensity.DETAILED;
        if (this.density == RouteDensity.OVERVIEW) {
            // a step is a cell: the branches a few columns apart
            this.boxWidth = OVERVIEW_COLUMNS;
        }
        return this;
    }

    public List<CounterPos> getCounterPositions() {
        return counterPositions;
    }

    public String renderDiagramAnsi(
            List<LayoutRoute> layoutRoutes, int totalHeight,
            Set<String> highlightedNodeIds, RouteDiagramHelper.HighlightStyle highlightStyle) {
        String plain = renderDiagram(layoutRoutes, totalHeight, highlightedNodeIds, highlightStyle);
        return applyAnsiColors(plain);
    }

    public String renderDiagramAnsi(List<LayoutRoute> layoutRoutes, int totalHeight) {
        String plain = renderDiagram(layoutRoutes, totalHeight);
        return applyAnsiColors(plain);
    }

    private String applyAnsiColors(String plain) {
        if (counterPositions.isEmpty()) {
            return plain;
        }
        String[] lines = plain.split("\n", -1);
        for (CounterPos cp : counterPositions) {
            if (cp.row >= 0 && cp.row < lines.length) {
                String line = lines[cp.row];
                if (cp.col >= 0 && cp.col + cp.length <= line.length()) {
                    String before = line.substring(0, cp.col);
                    String counter = line.substring(cp.col, cp.col + cp.length);
                    String after = line.substring(cp.col + cp.length);
                    String color;
                    switch (cp.type) {
                        case OK, HIGHLIGHT_SUCCESS -> color = "\033[32m";
                        default -> color = "\033[31m";
                    }
                    lines[cp.row] = before + color + counter + "\033[0m" + after;
                }
            }
        }
        return String.join("\n", lines);
    }

    public String renderDiagram(
            List<LayoutRoute> layoutRoutes, int totalHeight,
            Set<String> highlightedNodeIds, RouteDiagramHelper.HighlightStyle highlightStyle) {
        counterPositions.clear();
        int maxPixelX = layoutRoutes.stream()
                .mapToInt(lr -> lr.maxX).max().orElse(nodeWidth) + PADDING;
        int gridWidth = Math.max(toCol(maxPixelX) + textWidth() + 4,
                Math.max(errorLinesWidth(layoutRoutes), labelsWidth(layoutRoutes)));
        int gridHeight = totalHeight / Y_SCALE + 20;

        char[][] grid = new char[gridHeight][gridWidth];
        for (char[] row : grid) {
            Arrays.fill(row, ' ');
        }

        for (LayoutRoute lr : layoutRoutes) {
            drawErrorFrame(grid, lr);
            drawRoute(grid, lr, highlightedNodeIds, highlightStyle);
        }

        return gridToString(grid);
    }

    public String renderDiagram(List<LayoutRoute> layoutRoutes, int totalHeight) {
        counterPositions.clear();
        int maxPixelX = layoutRoutes.stream()
                .mapToInt(lr -> lr.maxX).max().orElse(nodeWidth) + PADDING;
        int gridWidth = Math.max(toCol(maxPixelX) + textWidth() + 4,
                Math.max(errorLinesWidth(layoutRoutes), labelsWidth(layoutRoutes)));
        int gridHeight = totalHeight / Y_SCALE + 20;

        char[][] grid = new char[gridHeight][gridWidth];
        for (char[] row : grid) {
            Arrays.fill(row, ' ');
        }

        for (LayoutRoute lr : layoutRoutes) {
            drawErrorFrame(grid, lr);
            drawRoute(grid, lr);
        }

        return gridToString(grid);
    }

    /** The columns the widest step takes: a bare step's text goes on up to half way to the next branch. */
    private int textWidth() {
        return density == RouteDensity.BARE ? boxWidth + boxWidth / 2 : boxWidth;
    }

    /** How wide the grid must be for the labels of the routes: wider than the cells of an overview. */
    private int labelsWidth(List<LayoutRoute> layoutRoutes) {
        int width = 0;
        for (LayoutRoute lr : layoutRoutes) {
            width = Math.max(width, toCol(PADDING) + label(lr).length() + 1);
        }
        return width;
    }

    private static String label(LayoutRoute lr) {
        String label = lr.routeId;
        if (lr.source != null && !lr.source.isEmpty()) {
            label += " (" + lr.source + ")";
        }
        return label;
    }

    /** How wide the grid must be for the lines of the error frames. */
    private int errorLinesWidth(List<LayoutRoute> layoutRoutes) {
        int width = 0;
        for (LayoutRoute lr : layoutRoutes) {
            if (lr.errorFrame != null) {
                for (String line : lr.errorFrame.lines()) {
                    width = Math.max(width, toCol(PADDING) + line.length() + 6);
                }
            }
        }
        return width;
    }

    /** The frame of the error handling of a route, below its steps, with the lines at its top. */
    private void drawErrorFrame(char[][] grid, LayoutRoute lr) {
        RouteErrorFrame frame = lr.errorFrame;
        if (frame == null) {
            return;
        }
        int top = toRow(frame.topY());
        int bottom = toRow(frame.bottomY());
        int left = Math.max(0, toCol(PADDING) - 2);
        int right = grid[0].length - 2;
        char h = unicode ? UNI_DASH_H : '-';
        char v = unicode ? UNI_DASH_V : ':';
        for (int c = left + 1; c < right; c++) {
            setChar(grid, top, c, h);
            setChar(grid, bottom, c, h);
        }
        for (int r = top + 1; r < bottom; r++) {
            setChar(grid, r, left, v);
            setChar(grid, r, right, v);
        }
        setChar(grid, top, left, unicode ? '\u256d' : '+');
        setChar(grid, top, right, unicode ? '\u256e' : '+');
        setChar(grid, bottom, left, unicode ? '\u2570' : '+');
        setChar(grid, bottom, right, unicode ? '\u256f' : '+');
        drawText(grid, top, left + 2, " " + TopologyErrorFrame.TITLE + " ");
        int row = top + 1;
        for (String line : frame.lines()) {
            drawText(grid, row++, left + 2, line);
        }
    }

    private void drawRoute(
            char[][] grid, LayoutRoute lr,
            Set<String> highlightedNodeIds, RouteDiagramHelper.HighlightStyle highlightStyle) {
        int labelRow = toRow(lr.labelY);
        drawText(grid, labelRow, toCol(PADDING), label(lr));

        // find the last highlighted node (for FAIL mode box highlighting)
        LayoutNode lastHighlightedNode = null;
        if (highlightedNodeIds != null && highlightStyle == RouteDiagramHelper.HighlightStyle.FAIL) {
            for (LayoutNode ln : lr.nodes) {
                if (isHighlighted(ln, highlightedNodeIds)) {
                    lastHighlightedNode = ln;
                }
            }
        }

        for (LayoutNode ln : lr.nodes) {
            // the blocks of bare and overview steps have no frame
            if (density.boxed() && ln.treeNode != null && RouteDiagramLayoutEngine.hasScope(ln.treeNode)) {
                drawScopeBox(grid, ln);
            }
        }

        for (LayoutNode ln : lr.nodes) {
            if (ln.parentNode != null) {
                boolean highlightArrow = highlightedNodeIds != null
                        && isHighlighted(ln, highlightedNodeIds)
                        && isHighlighted(ln.parentNode, highlightedNodeIds);
                if (ln.connectFromMerge) {
                    drawMergeArrow(grid, ln, highlightArrow, highlightStyle);
                } else {
                    drawArrow(grid, ln.parentNode, ln, highlightArrow, highlightStyle);
                }
            }
        }

        for (LayoutNode ln : lr.nodes) {
            drawNode(grid, ln);
            if (ln == lastHighlightedNode) {
                recordNodeHighlight(grid, ln);
            }
        }
    }

    private void recordNodeHighlight(char[][] grid, LayoutNode node) {
        int row = toRow(node.y);
        if (!density.boxed()) {
            // the mark of a bare step, the cell of an overview step
            counterPositions.add(new CounterPos(row, centerCol(node), 1, CounterType.HIGHLIGHT_FAIL));
            return;
        }
        int col = toCol(node.x);
        int height = boxHeight(node);
        // highlight the entire box (top border, sides, bottom border)
        for (int r = row; r < row + height && r < grid.length; r++) {
            counterPositions.add(new CounterPos(r, col, boxWidth, CounterType.HIGHLIGHT_FAIL));
        }
    }

    private static boolean isHighlighted(LayoutNode node, Set<String> highlightedNodeIds) {
        return node.id != null && highlightedNodeIds.contains(node.id);
    }

    private void drawRoute(char[][] grid, LayoutRoute lr) {
        drawRoute(grid, lr, null, null);
    }

    private void drawNode(char[][] grid, LayoutNode node) {
        if (density == RouteDensity.OVERVIEW) {
            drawOverviewNode(grid, node);
            return;
        }
        if (density == RouteDensity.BARE) {
            drawBareNode(grid, node);
            return;
        }
        int col = toCol(node.x);
        int row = toRow(node.y);
        int innerWidth = boxWidth - 4;
        List<String> lines = density == RouteDensity.COMPACT ? List.of(labelText(node)) : rewrapText(node, innerWidth);
        int height = 2 + lines.size();

        if (row + height >= grid.length) {
            return;
        }

        char h = unicode ? UNI_H : '-';
        char v = unicode ? UNI_V : '|';

        setChar(grid, row, col, unicode ? UNI_TL : '+');
        for (int c = col + 1; c < col + boxWidth - 1; c++) {
            setChar(grid, row, c, h);
        }
        setChar(grid, row, col + boxWidth - 1, unicode ? UNI_TR : '+');

        int bottom = row + height - 1;
        setChar(grid, bottom, col, unicode ? UNI_BL : '+');
        for (int c = col + 1; c < col + boxWidth - 1; c++) {
            setChar(grid, bottom, c, h);
        }
        setChar(grid, bottom, col + boxWidth - 1, unicode ? UNI_BR : '+');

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
        }
    }

    /**
     * A step at the bare density: a mark of its kind and its text on one row, with no box; the arrows meet at the mark.
     * Its text goes on up to half way to the next branch.
     */
    private void drawBareNode(char[][] grid, LayoutNode node) {
        int col = toCol(node.x);
        int row = toRow(node.y);
        if (row >= grid.length) {
            return;
        }
        setChar(grid, row, col + 1, bareMark(node));
        drawText(grid, row, col + 3, fit(labelText(node), boxWidth + boxWidth / 2 - 4));
    }

    /**
     * A step at the overview density: a cell where the arrows meet, so the shape of a large route shows. A step with
     * steps in it has a cell of its own.
     */
    private void drawOverviewNode(char[][] grid, LayoutNode node) {
        char cell;
        if ("from".equals(node.type)) {
            cell = unicode ? '\u25b6' : '>';
        } else if (node.treeNode != null && !node.treeNode.children.isEmpty()) {
            cell = unicode ? '\u25c6' : '#';
        } else {
            cell = unicode ? '\u25a0' : '*';
        }
        setChar(grid, toRow(node.y), centerCol(node), cell);
    }

    /** The mark of a bare step: where the route starts, a branch, a step that has steps in it, a step. */
    private char bareMark(LayoutNode node) {
        if ("from".equals(node.type)) {
            return unicode ? '\u25b6' : '>';
        }
        if (node.treeNode != null && BRANCH_CHILD_TYPES.contains(node.type)) {
            return unicode ? '\u25c7' : '?';
        }
        if (node.treeNode != null && !node.treeNode.children.isEmpty()) {
            return unicode ? '\u25c6' : '#';
        }
        return unicode ? '\u25cf' : '*';
    }

    /** The text cut with an ellipsis to the given width. */
    private static String fit(String text, int width) {
        if (text.length() <= width) {
            return text;
        }
        return text.substring(0, Math.max(1, width - 3)) + "...";
    }

    private void drawArrow(
            char[][] grid, LayoutNode from, LayoutNode to,
            boolean highlighted, RouteDiagramHelper.HighlightStyle highlightStyle) {
        int fromCx = centerCol(from);
        int fromBottom = toRow(from.y) + boxHeight(from);
        int toCx = centerCol(to);
        int toTop = getTopRow(to);

        StatInfo stat = resolveStatInfo(to);
        long total = stat != null ? stat.exchangesTotal : 0;
        boolean dashed = metrics && total == 0;

        drawArrowPath(grid, fromCx, fromBottom, toCx, toTop, dashed);
        if (highlighted) {
            recordArrowHighlight(fromCx, fromBottom, toCx, toTop, highlightStyle);
        }
        if (density != RouteDensity.OVERVIEW) {
            // the steps of the overview are next to each other: no room for a count
            drawCounters(grid, toCx, toTop, stat);
        }
    }

    private void drawMergeArrow(
            char[][] grid, LayoutNode to,
            boolean highlighted, RouteDiagramHelper.HighlightStyle highlightStyle) {
        // a block of bare steps has no frame: from the step it is in
        int fromCx = !density.boxed() && to.parentNode != null ? centerCol(to.parentNode) : toCol(to.mergeCx);
        int fromRow = toRow(to.mergeY);
        int toCx = centerCol(to);
        int toTop = getTopRow(to);

        StatInfo stat = metrics ? to.treeNode.info.stat : null;
        long total = stat != null ? stat.exchangesTotal : 0;
        boolean dashed = metrics && total == 0;

        drawArrowPath(grid, fromCx, fromRow, toCx, toTop, dashed);
        if (highlighted) {
            recordArrowHighlight(fromCx, fromRow, toCx, toTop, highlightStyle);
        }
        if (density != RouteDensity.OVERVIEW) {
            // the steps of the overview are next to each other: no room for a count
            drawCounters(grid, toCx, toTop, stat);
        }
    }

    private void recordArrowHighlight(
            int fromCx, int fromRow, int toCx, int toRow,
            RouteDiagramHelper.HighlightStyle style) {
        CounterType ct = style == RouteDiagramHelper.HighlightStyle.FAIL
                ? CounterType.HIGHLIGHT_FAIL
                : CounterType.HIGHLIGHT_SUCCESS;

        if (fromCx == toCx) {
            for (int r = fromRow; r < toRow; r++) {
                counterPositions.add(new CounterPos(r, fromCx, 1, ct));
            }
        } else {
            int midRow = fromRow + (toRow - fromRow) / 2;
            for (int r = fromRow; r <= midRow; r++) {
                counterPositions.add(new CounterPos(r, fromCx, 1, ct));
            }
            int minC = Math.min(fromCx, toCx);
            int maxC = Math.max(fromCx, toCx);
            counterPositions.add(new CounterPos(midRow, minC, maxC - minC + 1, ct));
            for (int r = midRow; r < toRow; r++) {
                counterPositions.add(new CounterPos(r, toCx, 1, ct));
            }
        }
    }

    private StatInfo resolveStatInfo(LayoutNode to) {
        if (!metrics) {
            return null;
        }
        StatInfo stat = to.treeNode.info.stat;
        if (BRANCH_CHILD_TYPES.contains(to.type) && !to.treeNode.children.isEmpty()) {
            stat = to.treeNode.children.get(0).info.stat;
        }
        return stat;
    }

    private void drawCounters(char[][] grid, int toCx, int toTop, StatInfo stat) {
        if (!metrics || stat == null) {
            return;
        }
        long total = stat.exchangesTotal;
        long failed = stat.exchangesFailed;
        long ok = total - failed;
        if (ok > 0) {
            String okStr = "" + ok;
            int col = toCx + 2;
            drawText(grid, toTop - 1, col, okStr);
            counterPositions.add(new CounterPos(toTop - 1, col, okStr.length(), CounterType.OK));
        }
        if (failed > 0) {
            String failStr = "" + failed;
            int col = toCx - 1 - failStr.length();
            drawText(grid, toTop - 1, col, failStr);
            counterPositions.add(new CounterPos(toTop - 1, col, failStr.length(), CounterType.FAIL));
        }
    }

    private void drawArrowPath(char[][] grid, int fromCx, int fromRow, int toCx, int toRow, boolean dashed) {
        if (fromRow >= toRow) {
            return;
        }

        char v = dashed ? (unicode ? UNI_DASH_V : ':') : (unicode ? UNI_V : '|');
        char h = dashed ? (unicode ? UNI_DASH_H : '.') : (unicode ? UNI_H : '-');
        char arrow = unicode ? UNI_ARROW : 'v';

        if (fromCx == toCx) {
            for (int r = fromRow; r < toRow - 1; r++) {
                plotLine(grid, r, fromCx, v);
            }
            if (density.boxed()) {
                setChar(grid, toRow - 1, toCx, arrow);
            } else {
                // a branch straight below: through the line to the other branches
                joinChar(grid, toRow - 1, toCx, v);
            }
        } else if (density == RouteDensity.DETAILED) {
            int midRow = fromRow + (toRow - fromRow) / 2;

            for (int r = fromRow; r < midRow; r++) {
                plotLine(grid, r, fromCx, v);
            }

            int minC = Math.min(fromCx, toCx);
            int maxC = Math.max(fromCx, toCx);
            for (int c = minC; c <= maxC; c++) {
                plotLine(grid, midRow, c, h);
            }

            if (unicode) {
                setChar(grid, midRow, fromCx, UNI_T_UP);
                setChar(grid, midRow, toCx, UNI_T_DOWN);
            } else {
                setChar(grid, midRow, fromCx, '+');
                setChar(grid, midRow, toCx, '+');
            }

            for (int r = midRow + 1; r < toRow - 1; r++) {
                plotLine(grid, r, toCx, v);
            }
            setChar(grid, toRow - 1, toCx, arrow);
        } else {
            int midRow = fromRow + (toRow - fromRow) / 2;
            for (int r = fromRow; r < midRow; r++) {
                plotLine(grid, r, fromCx, v);
            }
            // the heads of the branches are on this row too: an arrow joins the lines already there
            int minC = Math.min(fromCx, toCx);
            int maxC = Math.max(fromCx, toCx);
            for (int c = minC; c <= maxC; c++) {
                if (c != toCx) {
                    joinChar(grid, midRow, c, h);
                }
            }
            joinChar(grid, midRow, fromCx, unicode ? UNI_T_UP : '+');
            joinChar(grid, midRow, toCx, unicode ? (toCx > fromCx ? UNI_TR : UNI_TL) : '+');
            for (int r = midRow + 1; r < toRow - 1; r++) {
                plotLine(grid, r, toCx, v);
            }
            if (density.boxed()) {
                setChar(grid, toRow - 1, toCx, arrow);
            } else if (toRow - 1 > midRow) {
                plotLine(grid, toRow - 1, toCx, v);
            }
        }
    }

    /**
     * Draws a line character where the lines of other arrows may be: a junction, a corner turned into a junction, a
     * head and a count stay.
     */
    private void joinChar(char[][] grid, int row, int col, char ch) {
        char e = getChar(grid, row, col);
        char joined = ch;
        if (!unicode) {
            if (Character.isDigit(e) || e == 'v') {
                joined = e;
            } else if ("-|.:+".indexOf(e) >= 0 && e != ch) {
                joined = '+';
            }
        } else if (Character.isDigit(e) || e == UNI_ARROW || e == UNI_CROSS) {
            joined = e;
        } else if (ch == UNI_H || ch == UNI_DASH_H) {
            joined = e == UNI_TL || e == UNI_TR ? UNI_T_DOWN : e == UNI_T_DOWN || e == UNI_T_UP ? e : ch;
        } else if (ch == UNI_V || ch == UNI_DASH_V) {
            joined = e == UNI_H || e == UNI_DASH_H || e == UNI_T_UP || e == UNI_T_DOWN ? UNI_CROSS : ch;
        } else if (ch == UNI_T_UP) {
            joined = e == UNI_T_DOWN || e == UNI_V || e == UNI_DASH_V ? UNI_CROSS : UNI_T_UP;
        } else if (ch == UNI_TL || ch == UNI_TR) {
            joined = e == UNI_H || e == UNI_DASH_H || e == UNI_T_DOWN || (e == UNI_TL || e == UNI_TR) && e != ch
                    ? UNI_T_DOWN
                    : e == UNI_T_UP ? UNI_CROSS : ch;
        }
        setChar(grid, row, col, joined);
    }

    private void drawScopeBox(char[][] grid, LayoutNode scopeNode) {
        TreeNode tn = scopeNode.treeNode;
        Bounds bounds = new Bounds(
                scopeNode.x, scopeNode.y,
                scopeNode.x + nodeWidth, scopeNode.y + scopeNode.height);
        for (TreeNode child : tn.children) {
            RouteDiagramLayoutEngine.expandBoundsForBox(child, bounds, nodeWidth);
        }

        int col1 = toCol(bounds.minX - SCOPE_BOX_PAD);
        int row1 = toRow(bounds.minY - SCOPE_BOX_PAD);
        int col2 = toCol(bounds.maxX + SCOPE_BOX_PAD);
        int row2 = toRow(bounds.maxY + SCOPE_BOX_PAD);
        if (density == RouteDensity.COMPACT) {
            // a row above the block and a row below it
            row1 = toRow(scopeNode.y) - 1;
            row2 = toRow(density.blockBottom(tn));
        }

        if (unicode) {
            for (int c = col1; c <= col2; c++) {
                setChar(grid, row1, c, UNI_DASH_H);
                setChar(grid, row2, c, UNI_DASH_H);
            }
            for (int r = row1 + 1; r < row2; r++) {
                setChar(grid, r, col1, UNI_DASH_V);
                setChar(grid, r, col2, UNI_DASH_V);
            }
        } else {
            drawDashedHLine(grid, row1, col1, col2);
            drawDashedHLine(grid, row2, col1, col2);
            for (int r = row1 + 1; r < row2; r++) {
                setChar(grid, r, col1, ':');
                setChar(grid, r, col2, ':');
            }
        }
    }

    private void drawDashedHLine(char[][] grid, int row, int col1, int col2) {
        for (int c = col1; c <= col2; c++) {
            if (c == col1 || c == col2) {
                setChar(grid, row, c, '+');
            } else if ((c - col1) % 2 == 0) {
                setChar(grid, row, c, '-');
            }
        }
    }

    private int getTopRow(LayoutNode node) {
        if (density.boxed() && node.treeNode != null && RouteDiagramLayoutEngine.hasScope(node.treeNode)) {
            return density == RouteDensity.COMPACT ? toRow(node.y) - 1 : toRow(node.y - SCOPE_BOX_PAD);
        }
        return toRow(node.y);
    }

    private int centerCol(LayoutNode node) {
        if (!density.boxed()) {
            // a bare step: its mark, at the left; an overview step: its cell
            return toCol(node.x) + 1;
        }
        return toCol(node.x + nodeWidth / 2);
    }

    private int boxHeight(LayoutNode node) {
        return switch (density) {
            case BARE, OVERVIEW -> 1;
            case COMPACT -> 3;
            default -> 2 + rewrapText(node, boxWidth - 4).size();
        };
    }

    private List<String> rewrapText(LayoutNode node, int maxWidth) {
        return RouteDiagramHelper.wrapText(labelText(node), maxWidth);
    }

    /** The text of a step on one line. */
    private static String labelText(LayoutNode node) {
        return String.join("", node.wrappedLines);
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

    private char getChar(char[][] grid, int row, int col) {
        if (row >= 0 && row < grid.length && col >= 0 && col < grid[0].length) {
            return grid[row][col];
        }
        return ' ';
    }

    private boolean isVertical(char ch) {
        return ch == '|' || ch == UNI_V;
    }

    private boolean isHorizontal(char ch) {
        return ch == '-' || ch == UNI_H;
    }

    private void plotLine(char[][] grid, int row, int col, char ch) {
        char current = getChar(grid, row, col);
        if ((isVertical(current) && isHorizontal(ch)) || (isHorizontal(current) && isVertical(ch))) {
            setChar(grid, row, col, unicode ? UNI_CROSS : '+');
        } else {
            setChar(grid, row, col, ch);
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
