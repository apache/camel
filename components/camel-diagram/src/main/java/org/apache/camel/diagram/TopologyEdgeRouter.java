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
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import org.apache.camel.diagram.TopologyLayoutEngine.TopologyLayoutEdge;
import org.apache.camel.diagram.TopologyLayoutEngine.TopologyLayoutNode;

/**
 * Finds the way of the lines of a topology image. A line goes down from its route, sideways in the middle, and down to
 * its target. When that way passes behind another box, it looks as if the line belongs to that box, so the line goes
 * around: sideways just below its own route, down (or up, to a route above) where there is no box and no line between
 * other routes, and to its target from above (CAMEL-28981).
 */
final class TopologyEdgeRouter {

    // the space between two lines next to each other
    private static final int STEP = 6 * TopologyLayoutEngine.SCALE;
    // how close a line can get to a box
    private static final int CLEARANCE = TopologyLayoutEngine.H_GAP / 10;

    private final List<TopologyLayoutNode> nodes;
    private final Map<TopologyLayoutEdge, List<int[]>> lines = new LinkedHashMap<>();
    // the routes with a line that goes around from (or to) a height, each of them has a lane of its own
    private final Map<Integer, List<TopologyLayoutNode>> lanes = new HashMap<>();

    TopologyEdgeRouter(List<TopologyLayoutNode> nodes, List<TopologyLayoutEdge> edges) {
        this.nodes = nodes;
        List<TopologyLayoutEdge> around = new ArrayList<>();
        for (TopologyLayoutEdge edge : edges) {
            if (edge.selfLoop) {
                continue;
            }
            List<int[]> direct = direct(edge);
            if (direct != null) {
                lines.put(edge, direct);
            } else {
                around.add(edge);
            }
        }
        for (TopologyLayoutEdge edge : around) {
            lines.put(edge, around(edge));
        }
    }

    /**
     * The corners of each line, from the bottom of its route to the top of its target. A link of a route to itself has
     * none.
     */
    Map<TopologyLayoutEdge, List<int[]>> lines() {
        return lines;
    }

    private List<int[]> direct(TopologyLayoutEdge edge) {
        int fromX = edge.from.x + edge.from.width / 2;
        int fromY = edge.from.y + edge.from.height;
        int toX = edge.to.x + edge.to.width / 2;
        int toY = edge.to.y;
        if (fromY >= toY) {
            return null;
        }
        int midY = fromY + (toY - fromY) / 2;
        List<int[]> line = points(fromX, fromY, fromX, midY, toX, midY, toX, toY);
        return isFree(line, edge) ? line : null;
    }

    private List<int[]> around(TopologyLayoutEdge edge) {
        int fromX = edge.from.x + edge.from.width / 2;
        int fromY = edge.from.y + edge.from.height;
        int toX = edge.to.x + edge.to.width / 2;
        int toY = edge.to.y;
        // the lines that do not go around are in the middle of the gap: stay above it, and below it at the target
        int firstLane = fromY + STEP * (1 + lane(fromY, edge.from));
        int lastLane = toY - STEP * (2 + lane(toY, edge.to));
        int x = channel(edge, fromX, toX, Math.min(firstLane, lastLane), Math.max(firstLane, lastLane));
        return points(fromX, fromY, fromX, firstLane, x, firstLane, x, lastLane, toX, lastLane, toX, toY);
    }

    /** The lane of the route at a height: there is room for two in half a gap. */
    private int lane(int y, TopologyLayoutNode node) {
        List<TopologyLayoutNode> users = lanes.computeIfAbsent(y, k -> new ArrayList<>());
        if (!users.contains(node)) {
            users.add(node);
        }
        return users.indexOf(node) % 2;
    }

    /** Where the line passes the boxes from top to bottom: the free position with the shortest way. */
    private int channel(TopologyLayoutEdge edge, int fromX, int toX, int top, int bottom) {
        List<TopologyLayoutNode> between
                = nodes.stream().filter(n -> n.y < bottom && n.y + n.height > top).toList();
        List<Integer> candidates = new ArrayList<>(List.of(toX, fromX));
        int right = 0;
        for (TopologyLayoutNode n : between) {
            right = Math.max(right, n.x + n.width);
            for (int i = -2; i <= 2; i++) {
                candidates.add(n.x - TopologyLayoutEngine.H_GAP / 2 + i * STEP);
                candidates.add(n.x + n.width + TopologyLayoutEngine.H_GAP / 2 + i * STEP);
            }
        }
        // many lines go around when none is free: they share the space on the right
        int best = right + TopologyLayoutEngine.H_GAP / 2;
        int length = Integer.MAX_VALUE;
        for (int x : candidates) {
            // a short way, but rather in the middle between two boxes than close to one of them
            int way = Math.abs(x - fromX) + Math.abs(x - toX);
            for (TopologyLayoutNode n : between) {
                int distance = Math.min(Math.abs(x - n.x), Math.abs(x - n.x - n.width));
                way += 3 * Math.max(0, TopologyLayoutEngine.H_GAP / 2 - distance);
            }
            if (x > 0 && way < length
                    && between.stream().noneMatch(n -> x > n.x - CLEARANCE && x < n.x + n.width + CLEARANCE)
                    && !hasLine(edge, x, top, bottom)) {
                best = x;
                length = way;
            }
        }
        return best;
    }

    /** Whether a line between other routes goes down here. Lines from the same route, or to it, can share their way. */
    private boolean hasLine(TopologyLayoutEdge edge, int x, int top, int bottom) {
        for (Map.Entry<TopologyLayoutEdge, List<int[]>> entry : lines.entrySet()) {
            if (entry.getKey().from == edge.from || entry.getKey().to == edge.to) {
                continue;
            }
            List<int[]> line = entry.getValue();
            for (int i = 1; i < line.size(); i++) {
                int[] a = line.get(i - 1);
                int[] b = line.get(i);
                if (a[0] == b[0] && Math.abs(a[0] - x) < STEP
                        && Math.min(a[1], b[1]) < bottom && Math.max(a[1], b[1]) > top) {
                    return true;
                }
            }
        }
        return false;
    }

    private boolean isFree(List<int[]> line, TopologyLayoutEdge edge) {
        for (int i = 1; i < line.size(); i++) {
            int[] a = line.get(i - 1);
            int[] b = line.get(i);
            for (TopologyLayoutNode n : nodes) {
                if (n != edge.from && n != edge.to
                        && Math.max(a[0], b[0]) >= n.x && Math.min(a[0], b[0]) <= n.x + n.width
                        && Math.max(a[1], b[1]) >= n.y && Math.min(a[1], b[1]) <= n.y + n.height) {
                    return false;
                }
            }
        }
        return true;
    }

    /** The corners, without those where the line goes straight on. */
    private static List<int[]> points(int... xy) {
        List<int[]> answer = new ArrayList<>();
        for (int i = 0; i < xy.length; i += 2) {
            int[] p = { xy[i], xy[i + 1] };
            int size = answer.size();
            if (size > 1 && answer.get(size - 1)[0] == p[0] && answer.get(size - 2)[0] == p[0]) {
                answer.set(size - 1, p);
            } else if (size == 0 || answer.get(size - 1)[0] != p[0] || answer.get(size - 1)[1] != p[1]) {
                answer.add(p);
            }
        }
        return answer;
    }
}
