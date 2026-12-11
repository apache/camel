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
package org.apache.camel.dsl.jbang.assist;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.List;
import java.util.Set;

import org.apache.camel.dsl.jbang.assist.RouteOutline.EntryKind;
import org.apache.camel.dsl.jbang.assist.RouteOutline.NodeEntry;

/**
 * Scans Camel YAML route files and builds a flat tree of route headers and navigable processor/EIP nodes, each with the
 * last line of its block (the lines indented under it) for folding. {@link RouteOutline} picks the scanner of a file.
 */
public final class YamlRouteNodeScanner {

    private static final Set<String> STRUCTURAL_KEYS = Set.of(
            "steps", "uri", "parameters", "from", "expression", "routeConfiguration",
            "routeTemplate", "templatedRoute", "rest", "beans");

    private static final Set<String> BOILERPLATE_KEYS = Set.of("id", "note", "description", "disabled");

    private static final Set<String> ENDPOINT_EIPS = Set.of(
            "from", "to", "toD", "to-d", "wireTap", "wire-tap", "enrich",
            "pollEnrich", "poll-enrich", "poll", "interceptFrom", "intercept-from",
            "interceptSendToEndpoint", "intercept-send-to-endpoint");

    private YamlRouteNodeScanner() {
    }

    /** The outline of a YAML route file; empty when it cannot be read. */
    public static List<NodeEntry> scanFile(Path file) {
        List<String> lines;
        try {
            lines = Files.readAllLines(file, StandardCharsets.UTF_8);
        } catch (IOException e) {
            return List.of();
        }
        return scanLines(lines, file.toString());
    }

    /** The outline of the lines of a YAML route file. */
    public static List<NodeEntry> scanLines(List<String> lines, String filePath) {
        List<NodeEntry> result = new ArrayList<>();

        String currentRouteId = null;
        String currentFromUri = null;
        int pendingFromLine = -1;
        boolean routeHeaderEmitted = false;
        int activeRouteFromLine = -1;
        int activeRouteIndent = -1;
        String pendingEndpointEip = null;
        int pendingEndpointIndent = -1;
        // the when: lists being read (a choice can be nested in a when), each as its indent and that of its items
        Deque<int[]> whens = new ArrayDeque<>();

        for (int i = 0; i < lines.size(); i++) {
            String line = lines.get(i);
            String trimmed = line.trim();
            if (trimmed.isEmpty() || trimmed.startsWith("#")) {
                continue;
            }

            int indent = lineIndent(line);

            if (routeHeaderEmitted && activeRouteIndent >= 0 && indent <= activeRouteIndent
                    && !trimmed.startsWith("uri:") && !trimmed.startsWith("from:")
                    && !trimmed.startsWith("- from:")) {
                routeHeaderEmitted = false;
                activeRouteFromLine = -1;
                activeRouteIndent = -1;
                pendingEndpointEip = null;
                pendingEndpointIndent = -1;
            }

            if (trimmed.startsWith("id:") && !trimmed.startsWith("id: \"\"")) {
                if (!routeHeaderEmitted) {
                    String val = extractYamlValue(trimmed, "id");
                    if (val != null && !val.isEmpty()) {
                        currentRouteId = val;
                    }
                }
                continue;
            }

            if (trimmed.startsWith("- route:") || trimmed.equals("route:")) {
                currentRouteId = null;
                currentFromUri = null;
                pendingFromLine = -1;
                routeHeaderEmitted = false;
                activeRouteFromLine = -1;
                activeRouteIndent = -1;
                pendingEndpointEip = null;
                pendingEndpointIndent = -1;
                continue;
            }

            if (trimmed.startsWith("from:") || trimmed.startsWith("- from:")) {
                if (trimmed.startsWith("- from:")) {
                    currentRouteId = null;
                }
                currentFromUri = null;
                routeHeaderEmitted = false;
                activeRouteFromLine = -1;
                activeRouteIndent = -1;
                pendingEndpointEip = null;
                pendingEndpointIndent = -1;
                String inlineUri = extractInlineUri(trimmed, "from");
                if (inlineUri != null) {
                    currentFromUri = stripQueryParams(inlineUri);
                    activeRouteFromLine = i;
                    activeRouteIndent = indent;
                    emitRouteHeader(result, currentRouteId, currentFromUri, filePath, i);
                    routeHeaderEmitted = true;
                    pendingFromLine = -1;
                } else {
                    pendingFromLine = i;
                    activeRouteIndent = indent;
                }
                continue;
            }

            if (pendingFromLine >= 0 && trimmed.startsWith("uri:")) {
                String uri = extractYamlValue(trimmed, "uri");
                if (uri != null) {
                    currentFromUri = stripQueryParams(uri);
                    activeRouteFromLine = pendingFromLine;
                    emitRouteHeader(result, currentRouteId, currentFromUri, filePath, pendingFromLine);
                    routeHeaderEmitted = true;
                }
                pendingFromLine = -1;
                continue;
            }

            if (pendingFromLine >= 0 && indent <= lineIndent(lines.get(pendingFromLine))) {
                pendingFromLine = -1;
            }

            if (!routeHeaderEmitted || activeRouteFromLine < 0) {
                continue;
            }

            // the when and otherwise of a choice are nodes of their own, as the diagram (and Java and XML) show them
            while (!whens.isEmpty() && indent <= whens.peek()[0]) {
                whens.pop();
            }
            if ("when:".equals(trimmed) || "otherwise:".equals(trimmed)) {
                if (trimmed.startsWith("when")) {
                    whens.push(new int[] { indent, -1 });
                } else {
                    String routeId = resolveRouteId(currentRouteId, currentFromUri);
                    result.add(new NodeEntry(
                            EntryKind.PROCESSOR, routeId, null, "otherwise", "", filePath, i,
                            Math.max(1, (indent - activeRouteIndent) / 2), activeRouteFromLine));
                }
                continue;
            }
            int[] when = whens.peek();
            if (when != null && trimmed.startsWith("- ") && (when[1] < 0 || indent == when[1])) {
                // an item of the when list (- expression: or - simple: ...): a when, at the indent of when: so it is a
                // sibling of the otherwise
                when[1] = indent;
                String routeId = resolveRouteId(currentRouteId, currentFromUri);
                result.add(new NodeEntry(
                        EntryKind.PROCESSOR, routeId, null, "when", expressionLabel(lines, i), filePath, i,
                        Math.max(1, (when[0] - activeRouteIndent) / 2), activeRouteFromLine));
                continue;
            }

            if (isBlockEndpointEipLine(trimmed)) {
                String eip = extractNodeType(line);
                if (eip != null && ENDPOINT_EIPS.contains(eip)) {
                    pendingEndpointEip = eip;
                    pendingEndpointIndent = indent;
                }
                continue;
            }

            if (isNavigableNodeLine(line)) {
                String type = extractNodeType(line);
                if (type == null || BOILERPLATE_KEYS.contains(type)) {
                    continue;
                }
                if (STRUCTURAL_KEYS.contains(type) && !isUriLine(line)) {
                    continue;
                }
                int effectiveIndent = indent;
                if ("uri".equals(type) && pendingEndpointEip != null && indent > pendingEndpointIndent) {
                    type = pendingEndpointEip;
                    effectiveIndent = pendingEndpointIndent;
                    pendingEndpointEip = null;
                    pendingEndpointIndent = -1;
                }
                String routeId = resolveRouteId(currentRouteId, currentFromUri);
                String label = buildNodeLabel(line, lines, i);
                int nodeIndent = Math.max(1, (effectiveIndent - activeRouteIndent) / 2);
                result.add(new NodeEntry(
                        EntryKind.PROCESSOR, routeId, null, type, label, filePath, i, nodeIndent,
                        activeRouteFromLine));
            }
        }

        return withEndLines(result, lines);
    }

    /** The nodes, each ending on the last line of its block. */
    private static List<NodeEntry> withEndLines(List<NodeEntry> nodes, List<String> lines) {
        List<NodeEntry> answer = new ArrayList<>(nodes.size());
        for (NodeEntry n : nodes) {
            answer.add(n.withEndLine(blockEnd(lines, blockStart(lines, n.lineIndex()))));
        }
        return answer;
    }

    /** The line the block of a node starts on: the - to: above the uri: of an endpoint written as a block. */
    static int blockStart(List<String> lines, int line) {
        if (!lines.get(line).trim().startsWith("uri:")) {
            return line;
        }
        int indent = lineIndent(lines.get(line));
        for (int j = line - 1; j >= 0; j--) {
            String l = lines.get(j);
            if (!l.isBlank() && !l.trim().startsWith("#") && lineIndent(l) < indent) {
                return j;
            }
        }
        return line;
    }

    /** The last line of the block that starts on the given line: the lines under it that are indented deeper. */
    static int blockEnd(List<String> lines, int start) {
        int indent = lineIndent(lines.get(start));
        int end = start;
        for (int j = start + 1; j < lines.size(); j++) {
            String l = lines.get(j);
            if (l.isBlank() || l.trim().startsWith("#")) {
                continue;
            }
            if (lineIndent(l) <= indent) {
                break;
            }
            end = j;
        }
        return end;
    }

    private static void emitRouteHeader(
            List<NodeEntry> result, String routeId, String fromUri, String filePath, int fromLine) {
        String resolvedId = resolveRouteId(routeId, fromUri);
        result.add(new NodeEntry(
                EntryKind.ROUTE, resolvedId, fromUri, "route", fromUri, filePath, fromLine, 0, fromLine));
    }

    static String resolveRouteId(String routeId, String fromUri) {
        if (routeId != null && !routeId.isEmpty()) {
            return routeId;
        }
        if (fromUri == null || fromUri.isEmpty()) {
            return "route";
        }
        int colon = fromUri.indexOf(':');
        String derived = colon >= 0 ? fromUri.substring(colon + 1) : fromUri;
        if (derived.startsWith("//")) {
            derived = derived.substring(2);
        }
        return derived.isEmpty() ? "route" : derived;
    }

    static boolean isNavigableNodeLine(String line) {
        String trimmed = line.trim();
        if (trimmed.isEmpty() || trimmed.startsWith("#")) {
            return false;
        }

        if (isUriLine(line)) {
            return true;
        }

        String content = trimmed.startsWith("- ") ? trimmed.substring(2).trim() : trimmed;
        int colonIdx = content.indexOf(':');
        if (colonIdx <= 0) {
            return false;
        }

        String key = content.substring(0, colonIdx).trim();
        if (BOILERPLATE_KEYS.contains(key) || STRUCTURAL_KEYS.contains(key)) {
            return false;
        }

        String after = content.substring(colonIdx + 1).trim();
        if (ENDPOINT_EIPS.contains(key)) {
            return !after.isEmpty() && !after.equals("{");
        }

        if (trimmed.startsWith("- ")) {
            return !after.startsWith("#");
        }

        return false;
    }

    private static boolean isBlockEndpointEipLine(String trimmed) {
        if (!trimmed.startsWith("- ")) {
            return false;
        }
        String content = trimmed.substring(2).trim();
        int colonIdx = content.indexOf(':');
        if (colonIdx <= 0) {
            return false;
        }
        String key = content.substring(0, colonIdx).trim();
        if (!ENDPOINT_EIPS.contains(key)) {
            return false;
        }
        String after = content.substring(colonIdx + 1).trim();
        return after.isEmpty() || after.equals("{");
    }

    private static boolean isUriLine(String line) {
        String content = line.trim();
        if (content.startsWith("- ")) {
            content = content.substring(2).trim();
        }
        return content.startsWith("uri:");
    }

    static String extractNodeType(String line) {
        String trimmed = line.trim();
        String content = trimmed.startsWith("- ") ? trimmed.substring(2).trim() : trimmed;
        if (content.startsWith("uri:")) {
            return "uri";
        }
        int colonIdx = content.indexOf(':');
        if (colonIdx > 0) {
            return content.substring(0, colonIdx).trim();
        }
        return null;
    }

    static String buildNodeLabel(String line, List<String> lines, int lineIndex) {
        String trimmed = line.trim();
        String content = trimmed.startsWith("- ") ? trimmed.substring(2).trim() : trimmed;

        if (content.startsWith("uri:")) {
            String uri = extractYamlValue(content, "uri");
            return uri != null ? uri : "";
        }

        int colonIdx = content.indexOf(':');
        if (colonIdx > 0) {
            String after = content.substring(colonIdx + 1).trim();
            if (!after.isEmpty() && !after.equals("{") && !after.startsWith("#")) {
                return unquote(after);
            }
        }

        int baseIndent = lineIndent(line);
        for (int j = lineIndex + 1; j < lines.size(); j++) {
            String next = lines.get(j);
            if (next.isBlank()) {
                continue;
            }
            int nextIndent = lineIndent(next);
            if (nextIndent <= baseIndent) {
                break;
            }
            String nt = next.trim();
            for (String prop : List.of("message:", "name:", "simple:", "constant:", "language:")) {
                if (nt.startsWith(prop)) {
                    String val = nt.substring(prop.length()).trim();
                    return unquote(val);
                }
            }
        }
        return "";
    }

    /**
     * The expression of a when item as language{text}, as the model labels it: from {@code - simple: "${body} > 6"}, or
     * {@code - expression:} with the language and its expression on the lines under it. Empty when not found.
     */
    static String expressionLabel(List<String> lines, int itemLine) {
        int base = lineIndent(lines.get(itemLine));
        String language = null;
        for (int j = itemLine; j < lines.size(); j++) {
            String next = lines.get(j);
            if (next.isBlank() || next.trim().startsWith("#")) {
                continue;
            }
            if (j > itemLine && lineIndent(next) <= base) {
                break;
            }
            String content = next.trim();
            if (content.startsWith("- ")) {
                content = content.substring(2).trim();
            }
            int colon = content.indexOf(':');
            if (colon <= 0) {
                continue;
            }
            String key = content.substring(0, colon).trim();
            String value = unquote(content.substring(colon + 1).trim());
            if ("steps".equals(key)) {
                break;
            }
            if (BOILERPLATE_KEYS.contains(key)) {
                continue;
            }
            if ("expression".equals(key)) {
                if (!value.isEmpty()) {
                    return language != null ? language + "{" + value + "}" : value;
                }
                continue;
            }
            language = key;
            if (!value.isEmpty()) {
                return language + "{" + value + "}";
            }
        }
        return "";
    }

    private static String extractYamlValue(String trimmed, String key) {
        String prefix = key + ":";
        if (!trimmed.startsWith(prefix)) {
            return null;
        }
        return unquote(trimmed.substring(prefix.length()).trim());
    }

    private static String extractInlineUri(String trimmed, String key) {
        String prefix = trimmed.startsWith("- ") ? "- " + key + ":" : key + ":";
        if (!trimmed.startsWith(prefix)) {
            return null;
        }
        String val = trimmed.substring(prefix.length()).trim();
        if (val.isEmpty() || val.equals("{") || val.startsWith("#")) {
            return null;
        }
        return unquote(val);
    }

    private static String unquote(String val) {
        if (val.length() >= 2 && val.startsWith("\"") && val.endsWith("\"")) {
            return val.substring(1, val.length() - 1);
        }
        if (val.length() >= 2 && val.startsWith("'") && val.endsWith("'")) {
            return val.substring(1, val.length() - 1);
        }
        return val;
    }

    static String stripQueryParams(String uri) {
        if (uri == null) {
            return null;
        }
        int q = uri.indexOf('?');
        return q >= 0 ? uri.substring(0, q) : uri;
    }

    private static int lineIndent(String line) {
        int indent = 0;
        for (int i = 0; i < line.length(); i++) {
            if (line.charAt(i) == ' ') {
                indent++;
            } else {
                break;
            }
        }
        return indent;
    }
}
