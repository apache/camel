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
import java.util.LinkedHashSet;
import java.util.LinkedList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Function;
import java.util.function.Predicate;
import java.util.stream.Collectors;

import org.apache.camel.diagram.TopologyLayoutEngine.TopologyLayoutEdge;
import org.apache.camel.diagram.TopologyLayoutEngine.TopologyLayoutNode;

/**
 * Finds the way of the lines of a topology. A line goes down from its route, sideways between the layers, and down to
 * its target. When there is a box in that way, or the target is not below the route, the line goes around the boxes, as
 * it otherwise looks as if it belongs to them (CAMEL-29006). The calls of different routes cross without joining
 * ({@link TopologyTracks}).
 * <p>
 * All is in rows and columns of cells: those of the terminal for the text topology and the TUI, and the space of a line
 * for the image ({@link TopologyEdgeRouter}).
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

    /** The least rows above the first layer that a line around the boxes can take. */
    private static final int LANES = 3;

    /** How often the lines that go around are drawn, in another order, until each has a way of its own. */
    private static final int MAX_TRIES = 8;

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

    /** Lines that are joined, and the cells in which they go sideways. */
    private record Joined(Set<TopologyLayoutEdge> edges, List<Integer> cells) {
        private static final Joined NONE = new Joined(Set.of(), List.of());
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
    // the lines that are joined with those that go sideways in a cell
    private final Map<Integer, Joined> joined = new HashMap<>();
    // the lines that found no way without a part of the lines of other routes
    private final Set<TopologyLayoutEdge> withOthers = new LinkedHashSet<>();
    private final TopologyTracks tracks;
    private final Predicate<TopologyLayoutEdge> dashed;

    /**
     * @param nodes  the routes
     * @param edges  the edges between them; the link of a route to itself has no line here
     * @param box    where a route is drawn
     * @param loop   where the link of a route to itself is drawn, or null when it is not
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
                Box drawn = loop.apply(edge.from);
                if (drawn != null) {
                    taken.add(drawn);
                }
            }
        }
        columns = taken.stream().mapToInt(Box::right).max().orElse(0) + 4 + 2 * edges.size();
        tracks = new TopologyTracks(nodes, edges);
        int below = tracks.gaps().stream().mapToInt(TopologyTracks.Gap::exits).max().orElse(0);
        int rows = taken.stream().mapToInt(Box::bottom).max().orElse(0) + 4 + below;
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
        goAround(corners);
        corners.forEach((edge, points) -> {
            List<int[]> way = way(points);
            lines.add(new Line(edge, way.subList(0, way.size() - 1), way.get(way.size() - 1)));
        });
    }

    /**
     * Finds the way of the lines that go around. A line that finds none for itself, as others took it, goes first in
     * the next try.
     */
    private void goAround(Map<TopologyLayoutEdge, List<int[]>> corners) {
        List<TopologyLayoutEdge> direct = corners.keySet().stream().filter(e -> corners.get(e) != null).toList();
        LinkedList<TopologyLayoutEdge> order
                = corners.keySet().stream().filter(e -> corners.get(e) == null)
                        .collect(Collectors.toCollection(LinkedList::new));
        List<TopologyLayoutEdge> best = null;
        int least = Integer.MAX_VALUE;
        // a large topology is drawn often in the TUI, so there are fewer tries
        int tries = Math.max(1, Math.min(MAX_TRIES, 150 / Math.max(1, order.size())));
        for (int i = 0; i < tries; i++) {
            goAround(corners, direct, order);
            List<TopologyLayoutEdge> stuck = withOthers.stream().filter(e -> !tracks.isCrowded(e)).toList();
            if (stuck.isEmpty()) {
                return;
            }
            if (stuck.size() < least) {
                least = stuck.size();
                best = List.copyOf(order);
            }
            order.removeAll(stuck);
            order.addAll(0, stuck);
        }
        if (tries > 1) {
            goAround(corners, direct, best);
        }
    }

    private void goAround(
            Map<TopologyLayoutEdge, List<int[]>> corners, List<TopologyLayoutEdge> direct, List<TopologyLayoutEdge> order) {
        if (order.stream().anyMatch(e -> corners.get(e) != null)) {
            // not the first try
            cells.clear();
            joined.clear();
            heads.clear();
            withOthers.clear();
            direct.forEach(e -> occupy(e, corners.get(e)));
        }
        for (TopologyLayoutEdge edge : order) {
            List<int[]> way = around(edge);
            corners.put(edge, way);
            occupy(edge, way);
        }
    }

    /** The lines, in the order of the edges. */
    public List<Line> lines() {
        return lines;
    }

    /** Whether the line shares its way, as there are too many for each to have its own. */
    boolean isShared(TopologyLayoutEdge edge) {
        return tracks.isShared(edge) || withOthers.contains(edge) && tracks.isCrowded(edge);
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

    /** The line on its track, or null when it goes around. */
    private List<int[]> direct(TopologyLayoutEdge edge) {
        Box from = boxes.get(edge.from);
        Box to = boxes.get(edge.to);
        int start = from.bottom() + 1;
        int head = to.top() - 1;
        List<int[]> line = null;
        if (tracks.isStraight(edge) && start <= head) {
            line = points(start, from.anchor(), head, to.anchor());
        } else if (tracks.track(edge) != null) {
            int row = row(tracks.track(edge));
            if (row >= start && row < head) {
                line = points(start, from.anchor(), row, from.anchor(), row, to.anchor(), head, to.anchor());
            }
        }
        return line != null && isFree(line) && (tracks.isShared(edge) || isAlone(edge, line)) ? line : null;
    }

    /** The row of a track: around the middle of the gap, with room for the lines that go around when there is. */
    private int row(TopologyTracks.Track track) {
        TopologyTracks.Gap gap = track.gap();
        int top = 0;
        int bottom = Integer.MAX_VALUE;
        for (Map.Entry<TopologyLayoutNode, Box> e : boxes.entrySet()) {
            if (e.getKey().y == gap.upperY()) {
                top = Math.max(top, e.getValue().bottom() + 1);
            } else if (e.getKey().y > gap.upperY()) {
                bottom = Math.min(bottom, e.getValue().top());
            }
        }
        // without the row of the heads
        int rows = bottom - top - 1;
        int free = rows - gap.exits() - gap.entries();
        // with a row in between when there is room
        int step = gap.tracks() > 1 && 2 * gap.tracks() - 1 <= free - 1 ? 2 : 1;
        int height = step * (gap.tracks() - 1) + 1;
        int first = (rows + 1) / 2 - (height - 1) / 2;
        first = Math.min(first, rows - gap.entries() - height);
        first = Math.max(first, Math.min(gap.exits(), rows - height));
        return top + Math.max(0, first) + step * track.index();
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
        // the rows between the layers, as the names of the bare routes are not boxes to go around
        int below = boxes.entrySet().stream().filter(e -> e.getKey().y > edge.from.y)
                .mapToInt(e -> e.getValue().top() - 1).min().orElse(start + tracks.below(edge.from).exits() + 1);
        int above = boxes.entrySet().stream().filter(e -> e.getKey().y < edge.to.y)
                .mapToInt(e -> e.getValue().bottom() + 1).max()
                .orElse(Math.max(0, head - 1 - Math.max(LANES, tracks.entriesAtTheTop())));
        List<Integer> exits = new ArrayList<>();
        for (int row = start; row < Math.max(start + 1, below); row++) {
            exits.add(row);
        }
        List<Integer> entries = new ArrayList<>();
        // the row above the head is where the direct lines go sideways when there are few: rather not that one
        for (int row = head - 2; row >= above; row--) {
            entries.add(row);
        }
        // but below the lines that leave there
        entries.add(tracks.above(edge.to).exits() > 0 ? 0 : entries.size(), Math.max(0, head - 1));

        int right = columns - 1;
        int between = Math.abs(from.anchor() - to.anchor());
        List<int[]> answer = null;
        // when there is no way without a line of other routes, then one that has no box in it
        for (int attempt = 0; attempt < 2 && answer == null; attempt++) {
            boolean alone = attempt == 0;
            if (!alone) {
                withOthers.add(edge);
            }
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
                        int col = column(i, from.anchor(), to.anchor());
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

    /**
     * The columns in the order in which a line looks for its way down: that of the route and of its target, those
     * between them from the middle on, and then further and further away on either side.
     */
    private static int column(int i, int from, int to) {
        int left = Math.min(from, to);
        int between = Math.abs(from - to);
        if (i > between) {
            int away = (i - between + 1) / 2;
            return (i - between) % 2 == 1 ? left + between + away : left - away;
        }
        if (i < 2) {
            return i == 0 ? from : to;
        }
        return left + between / 2 + (i % 2 == 0 ? i / 2 - 1 : -(i / 2));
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

    /** A line rather has a space between it and the boxes that it passes, and other lines. */
    private int beside(int top, int bottom, int col) {
        if (!isFree(top, bottom, col - 1, col - 1) || col + 1 < columns && !isFree(top, bottom, col + 1, col + 1)) {
            return 4;
        }
        for (int row = Math.min(top, bottom); row <= Math.max(top, bottom); row++) {
            if (goesDown(row, col - 1) || goesDown(row, col + 1)) {
                return 2;
            }
        }
        return 0;
    }

    private boolean goesDown(int row, int col) {
        return cells.getOrDefault(key(row, col), Map.of()).values().stream().anyMatch(d -> (d & VERTICAL) != 0);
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
     * over an arrow head. It can only be joined with lines when it does not look as if a route calls what it does not
     * call ({@link TopologyTracks#canJoin}).
     */
    private boolean isAlone(TopologyLayoutEdge edge, List<int[]> points) {
        List<int[]> way = way(points);
        for (int i = 0; i < way.size(); i++) {
            if (!isAlone(edge, key(way.get(i)[0], way.get(i)[1]), directions(way, i), i == way.size() - 1)) {
                return false;
            }
        }
        for (List<Integer> row : rows(way)) {
            Set<TopologyLayoutEdge> all = joinedInRow(edge, way, row);
            for (TopologyLayoutEdge a : all) {
                if (!all.stream().allMatch(b -> tracks.canJoin(a, b))) {
                    return false;
                }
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
        if (isCrossing(directions) && here.values().stream().allMatch(TopologyTextLines::isCrossing)) {
            return here.entrySet().stream()
                    .allMatch(other -> other.getValue() != directions || tracks.canJoin(edge, other.getKey()));
        }
        return here.keySet().stream().allMatch(other -> tracks.canJoin(edge, other)
                && here.keySet().stream().allMatch(o -> tracks.canJoin(other, o)))
                && joined.getOrDefault(cell, Joined.NONE).edges().stream().allMatch(other -> tracks.canJoin(edge, other));
    }

    /** Whether a line goes straight on in a cell, so others can cross it. */
    private static boolean isCrossing(int directions) {
        return directions == VERTICAL || directions == HORIZONTAL;
    }

    /** The parts of a way that go sideways, as the positions of their cells in it. */
    private static List<List<Integer>> rows(List<int[]> way) {
        List<List<Integer>> answer = new ArrayList<>();
        for (int i = 0; i < way.size(); i++) {
            if ((directions(way, i) & HORIZONTAL) != 0) {
                if (i == 0 || answer.isEmpty() || way.get(i - 1)[0] != way.get(i)[0]) {
                    answer.add(new ArrayList<>());
                }
                answer.get(answer.size() - 1).add(i);
            }
        }
        return answer;
    }

    /** The lines that a part of a way that goes sideways is joined with, and itself. */
    private Set<TopologyLayoutEdge> joinedInRow(TopologyLayoutEdge edge, List<int[]> way, List<Integer> row) {
        Set<TopologyLayoutEdge> answer = new LinkedHashSet<>();
        answer.add(edge);
        for (int i : row) {
            int cell = key(way.get(i)[0], way.get(i)[1]);
            answer.addAll(joined.getOrDefault(cell, Joined.NONE).edges());
            Map<TopologyLayoutEdge, Integer> here = cells.getOrDefault(cell, Map.of());
            if (!isCrossing(directions(way, i)) || !here.values().stream().allMatch(TopologyTextLines::isCrossing)) {
                answer.addAll(here.keySet());
            }
        }
        return answer;
    }

    private void occupy(TopologyLayoutEdge edge, List<int[]> points) {
        List<int[]> way = way(points);
        for (List<Integer> row : rows(way)) {
            Joined all = new Joined(joinedInRow(edge, way, row), new ArrayList<>());
            for (int i : row) {
                int cell = key(way.get(i)[0], way.get(i)[1]);
                Joined before = joined.get(cell);
                if (before == null) {
                    joined.put(cell, all);
                    all.cells().add(cell);
                } else if (before != all) {
                    before.cells().forEach(c -> joined.put(c, all));
                    all.cells().addAll(before.cells());
                }
            }
        }
        for (int i = 0; i < way.size(); i++) {
            int cell = key(way.get(i)[0], way.get(i)[1]);
            cells.computeIfAbsent(cell, k -> new LinkedHashMap<>()).merge(edge, directions(way, i), (a, b) -> a | b);
            // a line that goes down through one that goes sideways, and is joined with it
            if (joined.containsKey(cell) && !cells.get(cell).values().stream().allMatch(TopologyTextLines::isCrossing)) {
                joined.get(cell).edges().addAll(cells.get(cell).keySet());
            }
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
