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
import java.util.Collection;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;

import org.apache.camel.diagram.TopologyLayoutEngine.TopologyLayoutEdge;
import org.apache.camel.diagram.TopologyLayoutEngine.TopologyLayoutNode;

/**
 * Gives the lines of a topology that go sideways between two layers a height of their own (a track), so the calls of
 * different routes cross without joining (CAMEL-29008). Lines are only joined when each of their routes calls all the
 * routes that they go to, such as the calls of one route, or the calls to one route: it would else look as if a route
 * calls what another one calls.
 * <p>
 * Where that takes more than {@link #MAX_LINES} heights between two layers, the lines there share one: the diagram
 * would be high, and the many lines hard to follow.
 * <p>
 * The image and the text topology both place their lines with this.
 */
final class TopologyTracks {

    /** The most heights that the lines between two layers have. */
    static final int MAX_LINES = 6;

    /**
     * Where a line goes sideways.
     *
     * @param gap   the gap between two layers
     * @param index the track, from the top
     */
    record Track(Gap gap, int index) {
    }

    /** The space below a layer. */
    static final class Gap {
        private final int upperY;
        private final List<Net> nets = new ArrayList<>();
        // the lines that can go from one layer to the next here
        private final List<TopologyLayoutEdge> direct = new ArrayList<>();
        private boolean shared;
        // the routes with a line that goes around the boxes from here, and to here
        private final List<TopologyLayoutNode> exits = new ArrayList<>();
        private final List<TopologyLayoutNode> entries = new ArrayList<>();
        private int tracks;

        private Gap(int upperY) {
            this.upperY = upperY;
        }

        /** How many lines go sideways, each at a height of its own. */
        int lines() {
            return exits.size() + tracks + entries.size();
        }

        /** The position of the layer above the gap. */
        int upperY() {
            return upperY;
        }

        int tracks() {
            return tracks;
        }

        /** How many routes above have a line that goes around the boxes. */
        int exits() {
            return exits.size();
        }

        /** How many routes below have a line to them that goes around the boxes. */
        int entries() {
            return entries.size();
        }
    }

    /** The lines that are joined. */
    private static final class Net {
        private final Set<TopologyLayoutEdge> edges = new LinkedHashSet<>();
        private final Set<Integer> sources = new HashSet<>();
        private final Set<Integer> targets = new HashSet<>();
        private int left;
        private int right;
        private int track = -1;

        private void refresh() {
            sources.clear();
            targets.clear();
            for (TopologyLayoutEdge edge : edges) {
                sources.add(center(edge.from));
                targets.add(center(edge.to));
            }
            left = Integer.MAX_VALUE;
            right = Integer.MIN_VALUE;
            for (Collection<Integer> columns : List.of(sources, targets)) {
                for (int x : columns) {
                    left = Math.min(left, x);
                    right = Math.max(right, x);
                }
            }
        }

        private boolean overlaps(Net other) {
            return left <= other.right && right >= other.left;
        }

        /** How many lines cross when this one is above the other. */
        private long crossingsAbove(Net other) {
            return targets.stream().filter(x -> x > other.left && x < other.right).count()
                   + other.sources.stream().filter(x -> x > left && x < right).count();
        }
    }

    private final List<TopologyLayoutNode> nodes;
    private final Map<TopologyLayoutNode, Set<TopologyLayoutNode>> called = new HashMap<>();
    private final Map<TopologyLayoutNode, List<TopologyLayoutEdge>> linesFrom = new HashMap<>();
    private final Map<TopologyLayoutNode, List<TopologyLayoutEdge>> linesTo = new HashMap<>();
    private final Map<TopologyLayoutEdge, Gap> gapOf = new HashMap<>();
    private final Set<TopologyLayoutEdge> straight = new HashSet<>();
    private final Set<TopologyLayoutEdge> around = new LinkedHashSet<>();
    private final Map<TopologyLayoutEdge, Track> tracks = new HashMap<>();
    private final TreeMap<Integer, Gap> gaps = new TreeMap<>();
    // above the first layer
    private final Gap top = new Gap(Integer.MIN_VALUE);

    TopologyTracks(List<TopologyLayoutNode> nodes, List<TopologyLayoutEdge> edges) {
        this.nodes = nodes;
        for (TopologyLayoutNode node : nodes) {
            gaps.computeIfAbsent(node.y, Gap::new);
        }
        Set<TopologyLayoutNode> known = new HashSet<>(nodes);
        List<TopologyLayoutEdge> lines = new ArrayList<>();
        for (TopologyLayoutEdge edge : edges) {
            if (!edge.selfLoop && known.contains(edge.from) && known.contains(edge.to)) {
                lines.add(edge);
                called.computeIfAbsent(edge.from, k -> new HashSet<>()).add(edge.to);
                linesFrom.computeIfAbsent(edge.from, k -> new ArrayList<>()).add(edge);
                linesTo.computeIfAbsent(edge.to, k -> new ArrayList<>()).add(edge);
            }
        }

        // the lines by their gap, and there by the routes that are called
        Map<Gap, Map<Set<TopologyLayoutNode>, Net>> nets = new LinkedHashMap<>();
        for (TopologyLayoutEdge edge : lines) {
            Gap gap = null;
            if (edge.from.y < edge.to.y) {
                if (center(edge.from) == center(edge.to) && isFree(edge, center(edge.to))) {
                    straight.add(edge);
                    continue;
                }
                Gap first = gaps.get(edge.from.y);
                Gap last = above(edge.to);
                boolean down = isFree(edge, center(edge.to));
                boolean downLater = isFree(edge, center(edge.from));
                if (down && (first == last || !downLater || !isUsed(edge.from, center(edge.to)))) {
                    gap = first;
                } else if (downLater) {
                    gap = last;
                }
            }
            if (gap == null) {
                goAround(edge);
            } else {
                nets.computeIfAbsent(gap, k -> new LinkedHashMap<>())
                        .computeIfAbsent(called.get(edge.from), k -> new Net()).edges.add(edge);
                gapOf.put(edge, gap);
                gap.direct.add(edge);
            }
        }
        nets.forEach((gap, byCalled) -> {
            gap.nets.addAll(byCalled.values());
            gap.nets.forEach(Net::refresh);
        });
        takeOutBelowOthers();
        gaps.values().forEach(this::assign);
        countLinesAround();
        for (Gap gap : gaps.values()) {
            if (gap.lines() > MAX_LINES && !gap.direct.isEmpty()) {
                share(gap);
                countLinesAround();
            }
        }
    }

    /** Gives all the lines of the gap the same track. */
    private void share(Gap gap) {
        gap.shared = true;
        gap.tracks = 1;
        for (TopologyLayoutEdge edge : gap.direct) {
            around.remove(edge);
            tracks.put(edge, new Track(gap, 0));
        }
    }

    /** Whether there are more lines than have a height of their own where the line starts or ends. */
    boolean isCrowded(TopologyLayoutEdge edge) {
        return gaps.get(edge.from.y).lines() > MAX_LINES || above(edge.to).lines() > MAX_LINES;
    }

    /** Whether the line is, or ends, where all lines share one. */
    boolean isShared(TopologyLayoutEdge edge) {
        Track track = tracks.get(edge);
        return track != null && track.gap().shared || above(edge.to).shared;
    }

    /** Whether the lines can be joined: each of the two routes calls both targets. */
    boolean canJoin(TopologyLayoutEdge edge, TopologyLayoutEdge other) {
        return called.get(edge.from).contains(other.to) && called.get(other.from).contains(edge.to);
    }

    /**
     * A line that comes from a gap further up, or straight down, goes through the nets of the gap above its target. The
     * line of a net to that target goes around when they cannot be joined.
     */
    private void takeOutBelowOthers() {
        for (Gap gap : gaps.values()) {
            for (Net net : new ArrayList<>(gap.nets)) {
                Set<TopologyLayoutEdge> reached = reached(gap, net);
                List<TopologyLayoutEdge> out = net.edges.stream()
                        .filter(edge -> goesOnAbove(gap, edge) || linesTo.get(edge.to).stream()
                                .filter(e -> straight.contains(e) || gapOf.containsKey(e) && gapOf.get(e).upperY < gap.upperY)
                                .anyMatch(e -> !reached.stream().allMatch(n -> canJoin(e, n))))
                        .toList();
                remove(gap, net, out);
            }
        }
    }

    /** Whether the line goes straight down. */
    boolean isStraight(TopologyLayoutEdge edge) {
        return straight.contains(edge);
    }

    /** Where the line goes sideways, or null when it goes straight down or around the boxes. */
    Track track(TopologyLayoutEdge edge) {
        return tracks.get(edge);
    }

    /** How many routes of the first layer have a line to them that goes around the boxes. */
    int entriesAtTheTop() {
        return top.entries();
    }

    /** The gaps from top to bottom. */
    Collection<Gap> gaps() {
        return gaps.values();
    }

    private void goAround(TopologyLayoutEdge edge) {
        around.add(edge);
    }

    private void countLinesAround() {
        top.entries.clear();
        for (Gap gap : gaps.values()) {
            gap.exits.clear();
            gap.entries.clear();
        }
        for (TopologyLayoutEdge edge : around) {
            addOnce(gaps.get(edge.from.y).exits, edge.from);
            addOnce(above(edge.to).entries, edge.to);
        }
    }

    private static void addOnce(List<TopologyLayoutNode> nodes, TopologyLayoutNode node) {
        if (!nodes.contains(node)) {
            nodes.add(node);
        }
    }

    /** The gap below a route. */
    Gap below(TopologyLayoutNode node) {
        return gaps.get(node.y);
    }

    /** The gap above a route. */
    Gap above(TopologyLayoutNode node) {
        Map.Entry<Integer, Gap> above = gaps.lowerEntry(node.y);
        return above != null ? above.getValue() : top;
    }

    /** The lines that a net leads to: also those that go on below it from the same routes, to a target further down. */
    private Set<TopologyLayoutEdge> reached(Gap gap, Net net) {
        Set<TopologyLayoutEdge> answer = new LinkedHashSet<>(net.edges);
        for (TopologyLayoutEdge edge : net.edges) {
            for (TopologyLayoutEdge other : linesFrom.get(edge.from)) {
                if (straight.contains(other) || gapOf.containsKey(other) && gapOf.get(other).upperY > gap.upperY) {
                    answer.add(other);
                }
            }
        }
        return answer;
    }

    /** Gives each net of the gap a track, where they do not touch each other. */
    private void assign(Gap gap) {
        List<Net> left = new ArrayList<>(gap.nets);
        while (!left.isEmpty()) {
            Net best = null;
            long fewest = Long.MAX_VALUE;
            for (Net net : left) {
                if (left.stream().noneMatch(n -> isAbove(gap, n, net))) {
                    long crossings = 0;
                    for (Net other : left) {
                        if (other != net) {
                            crossings += net.crossingsAbove(other) - other.crossingsAbove(net);
                        }
                    }
                    if (crossings < fewest) {
                        fewest = crossings;
                        best = net;
                    }
                }
            }
            if (best == null) {
                // each of them has to be above another one: a line of these goes around
                takeOut(gap, left);
                continue;
            }
            left.remove(best);
            int track = 0;
            for (Net other : gap.nets) {
                if (other.track >= track && (other.overlaps(best) || isAbove(gap, other, best))) {
                    track = other.track + 1;
                }
            }
            best.track = track;
            gap.tracks = Math.max(gap.tracks, track + 1);
            for (TopologyLayoutEdge edge : best.edges) {
                tracks.put(edge, new Track(gap, track));
            }
        }
    }

    /**
     * Whether a net must be above another one: it starts in the column where the other one ends, and these two parts
     * would else be on top of each other; or both go to the same route, and it would else look as if the routes of the
     * other one call all that this one goes to.
     */
    private boolean isAbove(Gap gap, Net net, Net other) {
        return net != other && (net.sources.stream().anyMatch(other.targets::contains) || !canGoThrough(gap, other, net));
    }

    /** Whether the lines of a net to the targets that it has in common with another one can go through that. */
    private boolean canGoThrough(Gap gap, Net net, Net other) {
        Set<TopologyLayoutEdge> reached = null;
        for (TopologyLayoutEdge edge : net.edges) {
            if (other.targets.contains(center(edge.to))) {
                reached = reached != null ? reached : reached(gap, other);
                if (!reached.stream().allMatch(e -> canJoin(edge, e))) {
                    return false;
                }
            }
        }
        return true;
    }

    private void takeOut(Gap gap, List<Net> left) {
        Net smallest = null;
        for (Net net : left) {
            if ((smallest == null || net.edges.size() < smallest.edges.size()) && isAboveItself(gap, net, left)) {
                smallest = net;
            }
        }
        // the lines for which the others have to be above this one
        Net net = smallest;
        List<TopologyLayoutEdge> out = net.edges.stream().filter(e -> left.stream()
                .anyMatch(n -> n != net && isAbove(gap, n, net)
                        && (n.sources.contains(center(e.to)) || n.targets.contains(center(e.to)))))
                .toList();
        remove(gap, net, out);
        if (net.edges.isEmpty()) {
            left.remove(net);
        }
    }

    private void remove(Gap gap, Net net, List<TopologyLayoutEdge> out) {
        if (!out.isEmpty()) {
            out.forEach(net.edges::remove);
            out.forEach(gapOf::remove);
            out.forEach(this::goAround);
            net.refresh();
            if (net.edges.isEmpty()) {
                gap.nets.remove(net);
            }
        }
    }

    private boolean isAboveItself(Gap gap, Net start, List<Net> nets) {
        Set<Net> seen = new HashSet<>();
        List<Net> next = new ArrayList<>(List.of(start));
        while (!next.isEmpty()) {
            Net net = next.remove(next.size() - 1);
            for (Net other : nets) {
                if (isAbove(gap, net, other)) {
                    if (other == start) {
                        return true;
                    }
                    if (seen.add(other)) {
                        next.add(other);
                    }
                }
            }
        }
        return false;
    }

    /** Whether a line of another route of the layer goes down in the column, further than the next layer. */
    private boolean isUsed(TopologyLayoutNode route, int x) {
        return nodes.stream().anyMatch(n -> n != route && n.y == route.y && center(n) == x
                && linesFrom.getOrDefault(n, List.of()).stream().anyMatch(e -> above(e.to) != gaps.get(n.y)));
    }

    /** Whether the line ends in the column in which a line of another route goes on to the layers below the gap. */
    private boolean goesOnAbove(Gap gap, TopologyLayoutEdge edge) {
        return linesFrom.entrySet().stream()
                .filter(e -> e.getKey() != edge.from && e.getKey().y <= gap.upperY
                        && center(e.getKey()) == center(edge.to))
                .flatMap(e -> e.getValue().stream())
                .anyMatch(e -> (straight.contains(e)
                        ? e.to.y > gap.upperY
                        : gapOf.containsKey(e) && gapOf.get(e).upperY > gap.upperY) && !canJoin(edge, e));
    }

    /** Whether there is no box in the column on the layers between the two routes. */
    private boolean isFree(TopologyLayoutEdge edge, int x) {
        for (TopologyLayoutNode node : nodes) {
            if (node.y > edge.from.y && node.y < edge.to.y && x >= node.x && x <= node.x + node.width) {
                return false;
            }
        }
        return true;
    }

    private static int center(TopologyLayoutNode node) {
        return node.x + node.width / 2;
    }
}
