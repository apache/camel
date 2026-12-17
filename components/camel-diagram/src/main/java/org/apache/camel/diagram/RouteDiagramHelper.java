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
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

import org.apache.camel.diagram.RouteDiagramLayoutEngine.NodeInfo;
import org.apache.camel.diagram.RouteDiagramLayoutEngine.RouteInfo;
import org.apache.camel.support.LoggerHelper;
import org.apache.camel.util.FileUtil;
import org.apache.camel.util.StringHelper;
import org.apache.camel.util.json.JsonArray;
import org.apache.camel.util.json.JsonObject;
import org.apache.camel.util.json.Jsoner;

/**
 * Utility class for parsing Camel route structure JSON into {@link RouteDiagramLayoutEngine.RouteInfo} objects that can
 * be rendered as diagrams.
 */
public final class RouteDiagramHelper {

    static final int MAX_WRAP_LINES = 3;

    private RouteDiagramHelper() {
    }

    /**
     * Parses a JSON object containing route structure data into a list of {@link RouteInfo} objects.
     *
     * @param  jo the JSON object with a "routes" array produced by the route-structure action
     * @return    a list of parsed routes, empty if the input contains no routes
     */
    public static List<RouteInfo> parseRoutes(JsonObject jo) {
        List<RouteInfo> routes = new ArrayList<>();
        JsonArray arr = (JsonArray) jo.get("routes");
        if (arr == null) {
            return routes;
        }

        for (Object item : arr) {
            if (!(item instanceof JsonObject o)) {
                continue;
            }
            RouteInfo route = new RouteInfo();
            route.routeId = o.getString("routeId");
            String source = o.getString("source");
            route.source = extractSourceName(source);
            if (o.get("errorHandler") instanceof Map<?, ?> errorHandler) {
                route.errorHandler = new LinkedHashMap<>();
                errorHandler.forEach((k, v) -> route.errorHandler.put(String.valueOf(k), String.valueOf(v)));
            }

            List<JsonObject> lines = o.getCollection("code");
            if (lines != null) {
                for (JsonObject line : lines) {
                    NodeInfo node = new NodeInfo();
                    node.type = line.getString("type");
                    node.id = line.getString("id");
                    node.code = Jsoner.unescape(line.getString("code"));
                    String uri = line.getString("uri");
                    if (uri != null) {
                        node.uri = Jsoner.unescape(uri);
                    }
                    node.description = line.getString("description");
                    Boolean rem = line.getBoolean("remote");
                    node.remote = rem != null && rem;
                    Integer level = line.getInteger("level");
                    node.level = level != null ? level : 0;
                    Integer lineNum = line.getInteger("line");
                    node.line = lineNum != null ? lineNum : 0;
                    node.bodyTypes = strings(line.get("bodyTypes"));
                    node.bodyKinds = strings(line.get("bodyKinds"));
                    node.bodyFormats = strings(line.get("bodyFormats"));
                    node.kameletInput = kameletInput(line.get("kameletInput"));

                    if (line.containsKey("statistics")) {
                        JsonObject ls = line.getJsonObject("statistics");
                        RouteDiagramLayoutEngine.StatInfo stat;
                        if ("route".equals(node.type)) {
                            // route has some special stats
                            var s = new RouteDiagramLayoutEngine.RouteStatInfo();
                            s.coverage = ls.getString("coverage");
                            s.load01 = ls.getString("load01");
                            s.load05 = ls.getString("load05");
                            s.load15 = ls.getString("load15");
                            stat = s;
                        } else {
                            // common stats
                            stat = new RouteDiagramLayoutEngine.StatInfo();
                        }
                        node.stat = stat;
                        stat.exchangesThroughput = ls.getString("exchangesThroughput");
                        // counters default to 0 so a partial statistics object (missing a field) does not NPE on
                        // auto-unboxing into the primitive long fields of StatInfo
                        stat.idleSince = ls.getLongOrDefault("idleSince", 0);
                        stat.exchangesTotal = ls.getLongOrDefault("exchangesTotal", 0);
                        stat.exchangesFailed = ls.getLongOrDefault("exchangesFailed", 0);
                        stat.exchangesInflight = ls.getLongOrDefault("exchangesInflight", 0);
                        stat.meanProcessingTime = ls.getLongOrDefault("meanProcessingTime", 0);
                        stat.maxProcessingTime = ls.getLongOrDefault("maxProcessingTime", 0);
                        stat.minProcessingTime = ls.getLongOrDefault("minProcessingTime", 0);
                        stat.lastProcessingTime = ls.getLongOrDefault("lastProcessingTime", -1);
                        stat.deltaProcessingTime = ls.getLongOrDefault("deltaProcessingTime", -1);
                        stat.p50ProcessingTime = ls.getLongOrDefault("p50ProcessingTime", -1);
                        stat.p95ProcessingTime = ls.getLongOrDefault("p95ProcessingTime", -1);
                        stat.p99ProcessingTime = ls.getLongOrDefault("p99ProcessingTime", -1);
                        stat.lastCreatedExchangeTimestamp = ls.getLongOrDefault("lastCreatedExchangeTimestamp", -1);
                        stat.lastCompletedExchangeTimestamp = ls.getLongOrDefault("lastCompletedExchangeTimestamp", -1);
                        stat.lastFailedExchangeTimestamp = ls.getLongOrDefault("lastFailedExchangeTimestamp", -1);
                    }
                    route.nodes.add(node);
                }
            }
            routes.add(route);
        }
        return routes;
    }

    /** The strings of a JSON array, such as the body types of a step; empty when there are none. */
    private static List<String> strings(Object array) {
        if (!(array instanceof List<?> list) || list.isEmpty()) {
            return List.of();
        }
        List<String> answer = new ArrayList<>(list.size());
        for (Object o : list) {
            if (o != null) {
                answer.add(o.toString());
            }
        }
        return List.copyOf(answer);
    }

    /**
     * The data type the Kamelet a step calls turns the body into, from the kameletInput of the route structure that the
     * Camel CLI adds (CAMEL-27475); null when the line has none.
     */
    private static RouteDiagramLayoutEngine.KameletInputInfo kameletInput(Object value) {
        if (!(value instanceof Map<?, ?> m) || !(m.get("dataType") instanceof String dataType)) {
            return null;
        }
        return new RouteDiagramLayoutEngine.KameletInputInfo(
                m.get("kamelet") instanceof String k ? k : null, dataType,
                m.get("transformer") instanceof String t ? t : null,
                m.get("description") instanceof String d ? d : null,
                m.get("takesBody") instanceof Boolean b ? b : null);
    }

    static List<String> wrapText(String text, int maxWidth) {
        if (maxWidth <= 0 || text.length() <= maxWidth) {
            return List.of(text);
        }

        List<String> lines = new ArrayList<>();
        String remaining = text;

        while (!remaining.isEmpty() && lines.size() < MAX_WRAP_LINES) {
            if (remaining.length() <= maxWidth) {
                lines.add(remaining);
                remaining = "";
                break;
            }

            int breakAt = -1;
            for (int i = 0; i < maxWidth && i < remaining.length(); i++) {
                char c = remaining.charAt(i);
                if (c == ' ' || c == ':' || c == '/' || c == '.' || c == ',' || c == '&' || c == '?') {
                    breakAt = i + 1;
                }
            }
            if (breakAt <= 0) {
                breakAt = maxWidth;
            }

            lines.add(remaining.substring(0, breakAt).stripTrailing());
            remaining = remaining.substring(breakAt).stripLeading();
        }

        if (!remaining.isEmpty()) {
            int lastIdx = lines.size() - 1;
            String lastLine = lines.get(lastIdx);
            if (lastLine.length() + remaining.length() <= maxWidth) {
                lines.set(lastIdx, lastLine + remaining);
            } else {
                String combined = lastLine + remaining;
                lines.set(lastIdx, combined.substring(0, Math.max(1, maxWidth - 3)) + "...");
            }
        }

        return lines;
    }

    public enum HighlightStyle {
        SUCCESS,
        FAIL
    }

    public static class HighlightInfo {
        private final Set<String> nodeIds;
        private final List<String> routeOrder;
        private final HighlightStyle style;

        public HighlightInfo(Set<String> nodeIds, List<String> routeOrder, HighlightStyle style) {
            this.nodeIds = nodeIds;
            this.routeOrder = routeOrder;
            this.style = style;
        }

        public Set<String> getNodeIds() {
            return nodeIds;
        }

        public List<String> getRouteOrder() {
            return routeOrder;
        }

        public HighlightStyle getStyle() {
            return style;
        }
    }

    /**
     * Parses message history entries into a {@link HighlightInfo} containing the node IDs to highlight and the route
     * ordering (by first visit).
     *
     * @param  messageHistory array of history entries in the format {@code "routeId[nodeId] (elapsed ms)"}
     * @param  style          the highlight style to use
     * @return                highlight info with node IDs and route ordering
     */
    public static HighlightInfo parseMessageHistory(String[] messageHistory, HighlightStyle style) {
        Set<String> nodeIds = new LinkedHashSet<>();
        Set<String> routeOrderSet = new LinkedHashSet<>();
        if (messageHistory != null) {
            for (String h : messageHistory) {
                int bracket = h.indexOf('[');
                int end = h.indexOf(']');
                if (bracket >= 0 && end > bracket) {
                    routeOrderSet.add(h.substring(0, bracket));
                    nodeIds.add(h.substring(bracket + 1, end));
                }
            }
        }
        return new HighlightInfo(nodeIds, new ArrayList<>(routeOrderSet), style);
    }

    /**
     * Filters and orders routes based on the highlight info. Only routes that contain at least one highlighted node are
     * included, and they are ordered by the sequence in which the message first visited each route.
     *
     * @param  routes    the full list of parsed routes
     * @param  highlight the highlight info containing route ordering
     * @return           filtered and ordered list of routes
     */
    public static List<RouteInfo> filterAndOrderRoutes(List<RouteInfo> routes, HighlightInfo highlight) {
        if (highlight == null || highlight.routeOrder.isEmpty()) {
            return routes;
        }
        Set<String> nodeIds = highlight.nodeIds;
        List<String> order = highlight.routeOrder;

        List<RouteInfo> result = new ArrayList<>();
        for (RouteInfo route : routes) {
            boolean hasHighlightedNode = route.nodes.stream()
                    .anyMatch(n -> n.id != null && nodeIds.contains(n.id));
            if (hasHighlightedNode) {
                result.add(route);
            }
        }
        result.sort((a, b) -> {
            int ia = order.indexOf(a.routeId);
            int ib = order.indexOf(b.routeId);
            if (ia < 0) {
                ia = Integer.MAX_VALUE;
            }
            if (ib < 0) {
                ib = Integer.MAX_VALUE;
            }
            return Integer.compare(ia, ib);
        });
        return result;
    }

    /**
     * Extracts a short display name from a source path. For example, {@code "file:/path/to/my-route.yaml"} becomes
     * {@code "my-route.yaml"}.
     *
     * @param  source the full source string, may be null
     * @return        the extracted file name, or null if source is null or blank
     */
    static String extractSourceName(String source) {
        if (source == null || source.isBlank()) {
            return null;
        }
        source = source.replace(' ', '-');
        if (source.startsWith("source:")) {
            source = source.substring(7);
            // skip middle packages
            if (source.contains(".")) {
                source = StringHelper.afterLast(source, ".");
            }
        }
        source = LoggerHelper.sourceNameOnly(source);
        source = LoggerHelper.stripScheme(source);
        source = FileUtil.stripPath(source);
        return source;
    }
}
