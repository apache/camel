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
import java.util.Comparator;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

import org.apache.camel.diagram.TopologyLayoutEngine.TopologyEdgeInfo;
import org.apache.camel.diagram.TopologyLayoutEngine.TopologyLayoutNode;
import org.apache.camel.diagram.TopologyLayoutEngine.TopologyLayoutResult;
import org.apache.camel.diagram.TopologyLayoutEngine.TopologyNodeInfo;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * CAMEL-29052: the external systems are in the order of the routes that use them, whatever row these are in.
 */
class TopologyExternalOrderTest {

    @Test
    void theSystemsAreInTheOrderOfTheirCallersInDifferentRows() {
        TopologyLayoutResult result = layout(
                "order>reserve", "order>pay", "order>book", "reserve>call-studio", "pay>call-payment", "pay>release",
                "book>call-erp", "release>call-studio",
                "call-studio>out:studio", "call-payment>out:payment", "call-erp>out:erp");

        assertThat(node(result, "call-payment").layer).isNotEqualTo(node(result, "call-studio").layer);
        assertThat(row(result, "external-out")).containsExactly("out:payment", "out:studio", "out:erp");
        for (String system : List.of("payment", "studio", "erp")) {
            assertThat(node(result, "out:" + system).x).as(system).isEqualTo(node(result, "call-" + system).x);
        }
    }

    @Test
    void theIncomingSystemsAreInTheOrderOfTheirRoutesInDifferentRows() {
        // status and ship are called by a route too, so they are not in the row next to the incoming systems
        TopologyLayoutResult result = layout(
                "a>status", "a>order", "a>ship", "order>pay", "in:ship>ship", "in:pay>pay", "in:status>status");

        assertThat(node(result, "pay").layer).isNotEqualTo(node(result, "ship").layer);
        assertThat(row(result, "external-in")).containsExactly("in:status", "in:pay", "in:ship");
    }

    @Test
    void theSystemsOfOneRouteStayInTheOrderOfTheCalls() {
        TopologyLayoutResult result = layout(
                "a>b", "a>c", "c>d", "b>out:b1", "b>out:b2", "d>out:d2", "d>out:d1", "c>out:c");

        assertThat(row(result, "external-out")).containsSubsequence("out:b1", "out:b2", "out:d2", "out:d1");
        assertThat(row(result, "external-out").indexOf("out:b2")).isEqualTo(1);
    }

    private static List<String> row(TopologyLayoutResult result, String type) {
        return result.nodes.stream().filter(n -> type.equals(n.nodeType))
                .sorted(Comparator.comparingInt(n -> n.x)).map(n -> n.routeId).toList();
    }

    private static TopologyLayoutNode node(TopologyLayoutResult result, String id) {
        return result.nodes.stream().filter(n -> id.equals(n.routeId)).findFirst().orElseThrow();
    }

    /** Lays out the links, such as a>b, where in: and out: are external systems. */
    private static TopologyLayoutResult layout(String... links) {
        List<TopologyEdgeInfo> edges = new ArrayList<>();
        Set<String> ids = new LinkedHashSet<>();
        for (String link : links) {
            TopologyEdgeInfo edge = new TopologyEdgeInfo();
            edge.fromRouteId = link.substring(0, link.indexOf('>'));
            edge.toRouteId = link.substring(link.indexOf('>') + 1);
            edges.add(edge);
            ids.add(edge.fromRouteId);
            ids.add(edge.toRouteId);
        }
        List<TopologyNodeInfo> nodes = new ArrayList<>();
        for (String id : ids) {
            TopologyNodeInfo node = new TopologyNodeInfo();
            node.routeId = id;
            node.from = id;
            node.nodeType = id.startsWith("in:") ? "external-in" : id.startsWith("out:") ? "external-out" : "route";
            nodes.add(node);
        }
        return new TopologyLayoutEngine().layout(nodes, edges);
    }
}
