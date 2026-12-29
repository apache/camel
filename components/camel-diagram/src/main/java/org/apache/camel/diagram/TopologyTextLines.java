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
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Function;
import java.util.function.Predicate;

import org.apache.camel.diagram.TopologyLayoutEngine.TopologyLayoutEdge;
import org.apache.camel.diagram.TopologyLayoutEngine.TopologyLayoutNode;

/**
 * Finds the way of the lines of a topology that is drawn with characters, as {@link TopologyEdgeRouter} does for the
 * image: a line goes down from its route, sideways in the middle, and down to its target. When there is a box in that
 * way, or the target is not below the route, the line goes around the boxes, as it otherwise looks as if it belongs to
 * them (CAMEL-29006).
 * <p>
 * All is in rows and columns of the terminal. The text topology and the TUI draw their lines with this.
 */
public final class TopologyTextLines {

    private static final int UP = 1;
    private static final int DOWN = 2;
    private static final int LEFT = 4;
    private static final int RIGHT = 8;
    private static final int VERTICAL = UP | DOWN;
    private static final int HORIZONTAL = LEFT | RIGHT;
    // by the directions in which the lines go on from a cell: the sum of the above
    private static final String UNICODE = " │││─┘┐┤─└┌├─┴┬┼";

    /** The rows of the lanes, from a route or to its target, that a line around the boxes can take. */
    private static final int LANES = 3;

    /**
     * Where a route is drawn: its first and last row and column, and the column where its lines meet it.
     */
    public record Box(int top, int bottom, int left, int right, int anchor) {
    }

    /**
     * The line of an edge.
     *
     * @param cells the cells (row and column) of the line, from the route to the head
     * @param head  the cell of the arrow head, above the target
     */
    public record Line(TopologyLayoutEdge edge, List<int[]> cells, int[] head) {
    }

    private final Map<TopologyLayoutNode, Box> boxes = new LinkedHashMap<>();
    // the boxes, and the links of routes to themselves
    private final List<Box> taken = new ArrayList<>();
    private final Set<Integer> heads = new HashSet<>();
    // how many cells are taken in a row before a column, and in a column before a row
    private final int[][] takenInRow;
    private final int[][] takenInColumn;
    // the columns that a line can take
    private final int columns;
    private final List<Line> lines = new ArrayList<>();
    // the directions in which each line goes on from a cell
    private final Map<Integer, Map<TopologyLayoutEdge, Integer>> cells = new HashMap<>();
    private final Predicate<TopologyLayoutEdge> dashed;

    /**
     * @param nodes  the routes
     * @param edges  the edges between them; the link of a route to itself has no line here
     * @param box    where a route is drawn
     * @param loop   where the link of a route to itself is drawn
     * @param dashed whether the line of an edge is dashed
     */
    public TopologyTextLines(List<TopologyLayoutNode> nodes, List<TopologyLayoutEdge> edges,
                             Function<TopologyLayoutNode, Box> box, Function<TopologyLayoutNode, Box> loop,
                             Predicate<TopologyLayoutEdge> dashed) {
        this.dashed = dashed;
        for (TopologyLayoutNode node : nodes) {
            boxes.put(node, box.apply(node));
        }
        taken.addAll(boxes.values());
        for (TopologyLayoutEdge edge : edges) {
            if (edge.selfLoop) {
                taken.add(loop.apply(edge.from));
            }
        }
        columns = taken.stream().mapToInt(Box::right).max().orElse(0) + 4 + 2 * edges.size();
        int rows = taken.stream().mapToInt(Box::bottom).max().orElse(0) + 2 + LANES;
        takenInRow = new int[rows][columns + 1];
        takenInColumn = new int[columns][rows + 1];
        count(rows);

        Map<TopologyLayoutEdge, List<int[]>> corners = new LinkedHashMap<>();
        for (TopologyLayoutEdge edge : edges) {
            if (!edge.selfLoop && boxes.containsKey(edge.from) && boxes.containsKey(edge.to)) {
                List<int[]> direct = direct(edge);
                corners.put(edge, direct);
                if (direct != null) {
                    occupy(edge, direct);
                }
            }
        }
        for (Map.Entry<TopologyLayoutEdge, List<int[]>> e : corners.entrySet()) {
            if (e.getValue() == null) {
                e.setValue(around(e.getKey()));
                occupy(e.getKey(), e.getValue());
            }
        }
        corners.forEach((edge, points) -> {
            List<int[]> way = way(points);
            lines.add(new Line(edge, way.subList(0, way.size() - 1), way.get(way.size() - 1)));
        });
    }

    /** The lines, in the order of the edges. */
    public List<Line> lines() {
        return lines;
    }

    /** The first column right of the lines. */
    public int width() {
        return lines.stream().flatMap(l -> l.cells().stream()).mapToInt(c -> c[1] + 1).max().orElse(0);
    }

    /** The first row below the lines. */
    public int height() {
        return lines.stream().flatMap(l -> l.cells().stream()).mapToInt(c -> c[0] + 1).max().orElse(0);
    }

    /**
     * The character of a cell of a line. Where lines only cross, it is the one that goes down, so it does not look as
     * if they meet there.
     */
    public char symbol(int[] cell, boolean unicode) {
        Map<TopologyLayoutEdge, Integer> here = cells.getOrDefault(key(cell[0], cell[1]), Map.of());
        int all = here.values().stream().reduce(0, (a, b) -> a | b);
        if (all == (VERTICAL | HORIZONTAL)
                && here.values().stream().allMatch(d -> d == VERTICAL || d == HORIZONTAL)) {
            all = VERTICAL;
        }
        boolean vertical = (all & HORIZONTAL) == 0;
        boolean horizontal = (all & VERTICAL) == 0;
        if ((vertical || horizontal) && here.entrySet().stream()
                .filter(e -> vertical == ((e.getValue() & VERTICAL) != 0)).allMatch(e -> dashed.test(e.getKey()))) {
            if (vertical) {
                return unicode ? '┆' : ':';
            }
            return unicode ? '┄' : '-';
        }
        if (unicode) {
            return UNICODE.charAt(all);
        }
        return vertical ? '|' : horizontal ? '-' : '+';
    }

    private int key(int row, int col) {
        return row * columns + col;
    }

    // the corners of a line are cells: the first below its route, the last (the head) above its target

    private List<int[]> direct(TopologyLayoutEdge edge) {
        Box from = boxes.get(edge.from);
        Box to = boxes.get(edge.to);
        int start = from.bottom() + 1;
        int head = to.top() - 1;
        if (start > head) {
            return null;
        }
        if (from.anchor() == to.anchor()) {
            return isFree(start, head, from.anchor(), from.anchor()) ? points(start, from.anchor(), head, to.anchor()) : null;
        }
        int middle = Math.min(start + (to.top() - start) / 2, head - 1);
        if (middle < start || !isFree(start, middle, from.anchor(), from.anchor())
                || !isFree(middle, middle, from.anchor(), to.anchor())
                || !isFree(middle, head, to.anchor(), to.anchor())) {
            return null;
        }
        return points(start, from.anchor(), middle, from.anchor(), middle, to.anchor(), head, to.anchor());
    }

    /**
     * Sideways just below the route, down (or up) where there is no box and no other line, and sideways to the target
     * just below the boxes above it: the shortest way.
     */
    private List<int[]> around(TopologyLayoutEdge edge) {
        Box from = boxes.get(edge.from);
        Box to = boxes.get(edge.to);
        int start = from.bottom() + 1;
        int head = to.top() - 1;
        List<Integer> exits = new ArrayList<>();
        for (int row = start; row < start + LANES; row++) {
            exits.add(row);
        }
        List<Integer> entries = new ArrayList<>();
        // the row above the head is where the direct lines go sideways: rather not that one
        for (int row = head - 2; row >= Math.max(0, head - 1 - LANES); row--) {
            entries.add(row);
        }
        entries.add(Math.max(0, head - 1));

        int right = columns - 1;
        int left = Math.min(from.anchor(), to.anchor());
        int between = Math.abs(from.anchor() - to.anchor());
        List<int[]> answer = null;
        // when there is no way without a line of other routes, then one that has no box in it
        for (int attempt = 0; attempt < 2 && answer == null; attempt++) {
            boolean alone = attempt == 0;
            List<int[]> ins = entries.stream().map(row -> reach(edge, row, to.anchor(), alone)).toList();
            int best = Integer.MAX_VALUE;
            for (int e = 0; e < exits.size(); e++) {
                int exit = exits.get(e);
                if (alone && !isAlone(edge, points(start, from.anchor(), exit, from.anchor()))) {
                    continue;
                }
                int[] out = reach(edge, exit, from.anchor(), alone);
                for (int n = 0; n < entries.size(); n++) {
                    int entry = entries.get(n);
                    if (alone && !isAlone(edge, points(entry, to.anchor(), head, to.anchor()))) {
                        continue;
                    }
                    int[] in = ins.get(n);
                    int first = Math.max(out[0], in[0]);
                    int last = Math.min(out[1], in[1]);
                    // the columns between the routes first, then further and further away on either side
                    for (int i = 0; i <= between + 2 * right; i++) {
                        int away = i <= between ? 0 : (i - between + 1) / 2;
                        int length = between + 2 * away + 2 * (e + n);
                        if (length >= best) {
                            break;
                        }
                        int col = i <= between ? left + i
                                : (i - between) % 2 == 1 ? left + between + away : left - away;
                        if (col < first || col > last || !isFree(exit, entry, col, col)) {
                            continue;
                        }
                        length += beside(exit, entry, col);
                        if (length >= best || alone && !canGoDown(edge, exit, entry, col, from.anchor(), to.anchor())) {
                            continue;
                        }
                        List<int[]> points = points(start, from.anchor(), exit, from.anchor(), exit, col, entry, col,
                                entry, to.anchor(), head, to.anchor());
                        if (isFree(points) && (!alone || isAlone(edge, points))) {
                            best = length;
                            answer = points;
                        }
                    }
                }
            }
        }
        if (answer == null) {
            // the boxes are too close to each other
            answer = points(start, from.anchor(), start, right, Math.max(0, head - 1), right, Math.max(0, head - 1),
                    to.anchor(), head, to.anchor());
        }
        return answer;
    }

    /** The first and the last column that a line can get to in a row, from the column of its route or its target. */
    private int[] reach(TopologyLayoutEdge edge, int row, int anchor, boolean alone) {
        int first = anchor;
        while (first > 1 && isFree(row, row, first, first) && (first == anchor || !alone || canCross(edge, row, first))) {
            first--;
        }
        int last = anchor;
        while (last < columns - 1 && isFree(row, row, last, last)
                && (last == anchor || !alone || canCross(edge, row, last))) {
            last++;
        }
        return new int[] { first, last };
    }

    private boolean canTurn(TopologyLayoutEdge edge, int row, int col) {
        return isAlone(edge, key(row, col), 0, false);
    }

    private boolean canCross(TopologyLayoutEdge edge, int row, int col) {
        return isAlone(edge, key(row, col), HORIZONTAL, false);
    }

    /**
     * Whether a line can go down (or up) between two rows, and turn there from the column of its route and to that of
     * its target: a quick look, before the one at the whole way.
     */
    private boolean canGoDown(TopologyLayoutEdge edge, int row, int toRow, int col, int fromCol, int toCol) {
        if (col != fromCol && !(canTurn(edge, row, col) && canTurn(edge, row, fromCol))
                || col != toCol && !(canTurn(edge, toRow, col) && canTurn(edge, toRow, toCol))) {
            return false;
        }
        for (int r = Math.min(row, toRow) + 1; r < Math.max(row, toRow); r++) {
            if (!isAlone(edge, key(r, col), VERTICAL, false)) {
                return false;
            }
        }
        return true;
    }

    /** A line rather has a space between it and the boxes that it passes. */
    private int beside(int top, int bottom, int col) {
        return isFree(top, bottom, col - 1, col - 1) && (col + 1 >= columns || isFree(top, bottom, col + 1, col + 1)) ? 0 : 4;
    }

    private void count(int rows) {
        boolean[][] grid = new boolean[rows][columns];
        for (Box b : taken) {
            for (int row = Math.max(0, b.top()); row <= b.bottom(); row++) {
                Arrays.fill(grid[row], Math.max(0, b.left()), b.right() + 1, true);
            }
        }
        for (int row = 0; row < rows; row++) {
            for (int col = 0; col < columns; col++) {
                int here = grid[row][col] ? 1 : 0;
                takenInRow[row][col + 1] = takenInRow[row][col] + here;
                takenInColumn[col][row + 1] = takenInColumn[col][row] + here;
            }
        }
    }

    private boolean isFree(List<int[]> points) {
        for (int i = 1; i < points.size(); i++) {
            int[] a = points.get(i - 1);
            int[] b = points.get(i);
            if (!isFree(a[0], b[0], a[1], b[1])) {
                return false;
            }
        }
        return true;
    }

    /** Whether there is no box between two corners, which are in the same row or column. */
    private boolean isFree(int row, int toRow, int col, int toCol) {
        if (row == toRow) {
            return takenInRow[row][Math.max(col, toCol) + 1] == takenInRow[row][Math.min(col, toCol)];
        }
        return takenInColumn[col][Math.max(row, toRow) + 1] == takenInColumn[col][Math.min(row, toRow)];
    }

    /**
     * Whether a line is not on a line between other routes: they can cross, but not share a part or a corner, nor go
     * over an arrow head.
     */
    private boolean isAlone(TopologyLayoutEdge edge, List<int[]> points) {
        List<int[]> way = way(points);
        for (int i = 0; i < way.size(); i++) {
            if (!isAlone(edge, key(way.get(i)[0], way.get(i)[1]), directions(way, i), i == way.size() - 1)) {
                return false;
            }
        }
        return true;
    }

    private boolean isAlone(TopologyLayoutEdge edge, int cell, int directions, boolean head) {
        Map<TopologyLayoutEdge, Integer> here = cells.get(cell);
        if (here == null) {
            return true;
        }
        if (!head && heads.contains(cell)) {
            return false;
        }
        for (Map.Entry<TopologyLayoutEdge, Integer> other : here.entrySet()) {
            boolean related = other.getKey().from == edge.from || other.getKey().to == edge.to;
            boolean crossing = directions == VERTICAL && other.getValue() == HORIZONTAL
                    || directions == HORIZONTAL && other.getValue() == VERTICAL;
            if (!related && !crossing) {
                return false;
            }
        }
        return true;
    }

    private void occupy(TopologyLayoutEdge edge, List<int[]> points) {
        List<int[]> way = way(points);
        for (int i = 0; i < way.size(); i++) {
            cells.computeIfAbsent(key(way.get(i)[0], way.get(i)[1]), k -> new LinkedHashMap<>())
                    .merge(edge, directions(way, i), (a, b) -> a | b);
        }
        int[] head = way.get(way.size() - 1);
        heads.add(key(head[0], head[1]));
    }

    /**
     * The directions in which a line goes on from a cell: up to its route at the first, down to its target at the last.
     */
    private static int directions(List<int[]> way, int i) {
        int[] cell = way.get(i);
        int answer = i == 0 ? UP : direction(cell, way.get(i - 1));
        return answer | (i == way.size() - 1 ? DOWN : direction(cell, way.get(i + 1)));
    }

    private static int direction(int[] from, int[] to) {
        if (from[0] != to[0]) {
            return to[0] < from[0] ? UP : DOWN;
        }
        return to[1] < from[1] ? LEFT : RIGHT;
    }

    /** The corners, given as row and column, without one that is the same as the one before it. */
    private static List<int[]> points(int... rowCol) {
        List<int[]> answer = new ArrayList<>();
        for (int i = 0; i < rowCol.length; i += 2) {
            int[] last = answer.isEmpty() ? null : answer.get(answer.size() - 1);
            if (last == null || last[0] != rowCol[i] || last[1] != rowCol[i + 1]) {
                answer.add(new int[] { rowCol[i], rowCol[i + 1] });
            }
        }
        return answer;
    }

    /** All the cells from the first corner to the last. */
    private static List<int[]> way(List<int[]> points) {
        List<int[]> answer = new ArrayList<>();
        answer.add(points.get(0));
        for (int[] p : points) {
            int[] c = answer.get(answer.size() - 1);
            while (c[0] != p[0] || c[1] != p[1]) {
                c = new int[] { c[0] + Integer.signum(p[0] - c[0]), c[1] + Integer.signum(p[1] - c[1]) };
                answer.add(c);
            }
        }
        return answer;
    }
}
