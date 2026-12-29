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
 * Finds the way of the lines of a topology image: that of the lines of the text topology ({@link TopologyTextLines}),
 * on a grid with cells as large as the space between two lines next to each other. So a line does not pass behind a box
 * (CAMEL-28981), and the calls of different routes cross without joining (CAMEL-29008).
 */
final class TopologyEdgeRouter {

    // the space between two lines next to each other
    private static final int STEP = 6 * TopologyLayoutEngine.SCALE;

    private final TopologyTextLines grid;
    // the rows of the grid above the image, for lines that go around above the first layer
    private final int above;
    private final Map<TopologyLayoutEdge, List<int[]>> lines = new LinkedHashMap<>();
    // the exact middle of the boxes in their column
    private final Map<Integer, Integer> anchors = new HashMap<>();

    TopologyEdgeRouter(List<TopologyLayoutNode> nodes, List<TopologyLayoutEdge> edges) {
        for (TopologyLayoutNode node : nodes) {
            anchors.put(center(node) / STEP, center(node));
        }
        int first = nodes.stream().mapToInt(n -> n.y).min().orElse(0) / STEP;
        // without the row of the heads and an empty one
        above = Math.max(0, Math.min(TopologyTracks.MAX_LINES, new TopologyTracks(nodes, edges).entriesAtTheTop()) + 2 - first);
        // the link of a route to itself is not drawn
        grid = new TopologyTextLines(nodes, edges, this::box, node -> null, edge -> false);
        for (TopologyTextLines.Line line : grid.lines()) {
            lines.put(line.edge(), corners(line));
        }
    }

    /**
     * The corners of each line, from the bottom of its route to the top of its target. A link of a route to itself has
     * none. A line above the first layer can be above the image, at a negative position.
     */
    Map<TopologyLayoutEdge, List<int[]>> lines() {
        return lines;
    }

    /** Whether the line shares its way, as there are too many for each to have its own. */
    boolean isShared(TopologyLayoutEdge edge) {
        return grid.isShared(edge);
    }

    private static int center(TopologyLayoutNode node) {
        return node.x + node.width / 2;
    }

    private TopologyTextLines.Box box(TopologyLayoutNode node) {
        return new TopologyTextLines.Box(
                above + node.y / STEP, above + (node.y + node.height - 1) / STEP, node.x / STEP,
                (node.x + node.width - 1) / STEP,
                center(node) / STEP);
    }

    private List<int[]> corners(TopologyTextLines.Line line) {
        List<int[]> cells = new ArrayList<>(line.cells());
        cells.add(line.head());
        TopologyLayoutNode from = line.edge().from;
        TopologyLayoutNode to = line.edge().to;
        List<int[]> answer = new ArrayList<>();
        answer.add(new int[] { center(from), from.y + from.height });
        for (int i = 0; i < cells.size(); i++) {
            // it goes down into the first, and out of the last
            boolean sidewaysBefore = i > 0 && cells.get(i - 1)[0] == cells.get(i)[0];
            boolean sidewaysAfter = i < cells.size() - 1 && cells.get(i + 1)[0] == cells.get(i)[0];
            if (sidewaysBefore != sidewaysAfter) {
                int col = cells.get(i)[1];
                answer.add(new int[] {
                        anchors.getOrDefault(col, col * STEP + STEP / 2), (cells.get(i)[0] - above) * STEP + STEP / 2 });
            }
        }
        answer.add(new int[] { center(to), to.y });
        return answer;
    }
}
