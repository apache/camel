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

import java.awt.Color;
import java.awt.Shape;
import java.awt.image.BufferedImage;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import org.apache.camel.diagram.RouteDiagramRenderer.DiagramColors;
import org.apache.camel.diagram.TopologyLayoutEngine.TopologyEdgeInfo;
import org.apache.camel.diagram.TopologyLayoutEngine.TopologyLayoutNode;
import org.apache.camel.diagram.TopologyLayoutEngine.TopologyLayoutResult;
import org.apache.camel.diagram.TopologyLayoutEngine.TopologyNodeInfo;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * CAMEL-29058: the box of an external system has an icon for its kind, and its protocol under a description.
 */
class TopologyExternalIconTest {

    @Test
    void theIconIsForTheKindOfSystem() {
        assertThat(systemIcon("http")).isEqualTo("globe");
        assertThat(systemIcon("rest-openapi")).isEqualTo("globe");
        assertThat(systemIcon("sql")).isEqualTo("database");
        assertThat(systemIcon("sftp")).isEqualTo("folder");
        // messages and mail are not the same
        assertThat(systemIcon("kafka")).isEqualTo("layers");
        assertThat(systemIcon("aws2-sqs")).isEqualTo("layers");
        assertThat(systemIcon("smtps")).isEqualTo("mail");
        assertThat(systemIcon("slack")).isEqualTo("message-square");
        // by the start of the scheme
        assertThat(systemIcon("aws2-s3")).isEqualTo("cloud");
        assertThat(systemIcon("aws-bedrock-agent")).isEqualTo("bot");
        assertThat(systemIcon("debezium-mysql")).isEqualTo("database");
        // neutral when there is none, or the scheme is not known
        assertThat(systemIcon("sap-netweaver")).isEqualTo("server");
        assertThat(systemIcon(null)).isEqualTo("server");
    }

    @Test
    void everySchemeHasAnIconThatExists() {
        assertThat(RouteDiagramIcons.names()).containsAll(RouteDiagramIcons.SYSTEM_ICONS.values())
                .containsAll(RouteDiagramIcons.SYSTEM_PREFIX_ICONS.values());
    }

    @Test
    void theWebComponentHasTheSameKinds() throws Exception {
        String js;
        try (InputStream is = getClass().getClassLoader()
                .getResourceAsStream("META-INF/resources/camel/diagram/camel-topology-diagram.js")) {
            js = new String(is.readAllBytes(), StandardCharsets.UTF_8);
        }
        String kinds = between(js, "const SYSTEM_ICONS = {", "\n};");
        Map<String, String> icons = new HashMap<>();
        for (String entry : kinds.split(",\n")) {
            int colon = entry.indexOf(": ");
            if (colon > 0) {
                String icon = entry.substring(0, colon).strip().replace("'", "");
                String schemes = entry.substring(colon + 2).replaceAll("'\\s*\\+\\s*'", "").replaceAll("[',]", "");
                for (String scheme : schemes.strip().split(" ")) {
                    icons.put(scheme, icon);
                }
            }
        }
        assertThat(icons).isEqualTo(RouteDiagramIcons.SYSTEM_ICONS);

        List<String> prefixes = new ArrayList<>();
        Matcher m = Pattern.compile("\\['([^']+)', '([^']+)']")
                .matcher(between(js, "const SYSTEM_PREFIX_ICONS = [", "\n];"));
        while (m.find()) {
            prefixes.add(m.group(1) + "=" + m.group(2));
        }
        assertThat(prefixes).containsExactlyElementsOf(
                RouteDiagramIcons.SYSTEM_PREFIX_ICONS.entrySet().stream().map(Object::toString).toList());
        // and all icons are in it
        String shapes = between(js, "const ICONS = {", "\n};");
        assertThat(RouteDiagramIcons.SYSTEM_ICONS.values())
                .allSatisfy(icon -> assertThat(shapes).containsPattern("\\n    '?" + icon + "'?: "));
        assertThat(shapes).contains("server:");
    }

    @Test
    void theIconIsAtTheLeftInTheBox() {
        List<TopologyNodeInfo> nodes = nodes("http", "Payment provider");
        BufferedImage image = render(nodes, true);
        BufferedImage other = render(nodes("kafka", "Payment provider"), true);

        TopologyLayoutNode box = layout(nodes, true).nodes.stream().filter(n -> "out-0".equals(n.routeId)).findFirst()
                .orElseThrow();
        int middle = box.y + box.height / 2;
        // the globe has a line across its middle, and the stack of messages has none at that place
        int left = box.x + 10 * TopologyLayoutEngine.SCALE;
        assertThat(textPixels(image, left, middle, 20 * TopologyLayoutEngine.SCALE))
                .isGreaterThan(textPixels(other, left, middle, 20 * TopologyLayoutEngine.SCALE));
        // a route has no icon
        TopologyLayoutNode route = layout(nodes, true).nodes.stream().filter(n -> "pay".equals(n.routeId)).findFirst()
                .orElseThrow();
        assertThat(textPixels(image, route.x + 10 * TopologyLayoutEngine.SCALE, route.y + route.height / 2,
                20 * TopologyLayoutEngine.SCALE)).isZero();
    }

    @Test
    void thereIsRoomForTheProtocolBelowALongDescription() {
        String description = "The payment provider that we use for all countries";
        int withProtocol = TopologyImageRenderer.nodeHeight(nodes("http", description), 12, 180, true);
        int withoutProtocol = TopologyImageRenderer.nodeHeight(nodes(null, description), 12, 180, true);

        assertThat(withProtocol).isGreaterThan(withoutProtocol);
        // the uri has the protocol already
        assertThat(TopologyImageRenderer.nodeHeight(nodes("http", description), 12, 180, false))
                .isEqualTo(TopologyImageRenderer.nodeHeight(nodes(null, description), 12, 180, false));
    }

    @Test
    void aSharedSystemHasTheSchemeOfItsConsumer() {
        List<TopologyNodeInfo> nodes = new ArrayList<>(
                List.of(node("order", "timer:order", "timer", "trigger"),
                        node("ship", "{{queue}}", "jms", "route")));
        TopologyEdgeInfo edge = edge("order", "ship", "{{queue}}");
        List<TopologyEdgeInfo> edges = new ArrayList<>(List.of(edge));

        TopologyHelper.expandExternalEdges(nodes, edges);

        assertThat(nodes).hasSize(3);
        assertThat(nodes.get(2).nodeType).isEqualTo("external");
        assertThat(nodes.get(2).fromScheme).isEqualTo("jms");
        // it is drawn as an external system, and not as a route with a made up id
        String text = new TopologyText(180).unicode(true).render(nodes, edges, false);
        assertThat(text).contains("{{queue}}").doesNotContain("ext-0");
    }

    private static String systemIcon(String scheme) {
        Shape icon = RouteDiagramIcons.systemIcon(scheme);
        return RouteDiagramIcons.names().stream().filter(n -> RouteDiagramIcons.icon(n) == icon).findFirst().orElse(null);
    }

    private static String between(String text, String start, String end) {
        int from = text.indexOf(start);
        assertThat(from).as(start).isNotNegative();
        return text.substring(from + start.length(), text.indexOf(end, from));
    }

    /** The pixels with the color of the text in a row of the image. */
    private static int textPixels(BufferedImage image, int x, int y, int width) {
        int text = new Color(DiagramColors.parse("dark").getText().getRGB()).getRGB();
        int answer = 0;
        for (int i = x; i < x + width; i++) {
            if (image.getRGB(i, y) == text) {
                answer++;
            }
        }
        return answer;
    }

    private static BufferedImage render(List<TopologyNodeInfo> nodes, boolean description) {
        return TopologyImageRenderer.renderImage(
                layout(nodes, description), DiagramColors.parse("dark"), 12, 180, false, description);
    }

    private static TopologyLayoutResult layout(List<TopologyNodeInfo> nodes, boolean description) {
        return new TopologyLayoutEngine(180, TopologyImageRenderer.nodeHeight(nodes, 12, 180, description))
                .layout(nodes, List.of(edge("pay", "out-0", "{{payment.url}}")));
    }

    private static List<TopologyNodeInfo> nodes(String scheme, String description) {
        TopologyNodeInfo system = node("out-0", "{{payment.url}}", scheme, "external-out");
        system.description = description;
        return List.of(node("pay", "direct:pay", "direct", "route"), system);
    }

    private static TopologyNodeInfo node(String id, String from, String scheme, String type) {
        TopologyNodeInfo node = new TopologyNodeInfo();
        node.routeId = id;
        node.from = from;
        node.fromScheme = scheme;
        node.nodeType = type;
        return node;
    }

    private static TopologyEdgeInfo edge(String from, String to, String endpoint) {
        TopologyEdgeInfo edge = new TopologyEdgeInfo();
        edge.fromRouteId = from;
        edge.toRouteId = to;
        edge.endpoint = endpoint;
        edge.connectionType = "external";
        return edge;
    }
}
