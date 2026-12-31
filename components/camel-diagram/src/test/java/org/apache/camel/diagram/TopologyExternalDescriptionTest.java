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
import java.util.List;

import org.apache.camel.diagram.TopologyLayoutEngine.TopologyEdgeInfo;
import org.apache.camel.diagram.TopologyLayoutEngine.TopologyNodeInfo;
import org.apache.camel.util.json.JsonObject;
import org.apache.camel.util.json.Jsoner;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * CAMEL-29051: with descriptions, the box of an external system has its description instead of its uri.
 */
class TopologyExternalDescriptionTest {

    private static final String LONG = "The payment provider that we use for all countries";

    @Test
    void theBoxHasTheDescription() throws Exception {
        assertThat(render("Payment provider", true, "detailed"))
                .contains("Payment provider", "http:plain").doesNotContain("{{payment.url}}");
        assertThat(render("Payment provider", true, "bare"))
                .contains("◌ Payment provider", "◌ http:plain").doesNotContain("{{payment.url}}");
    }

    @Test
    void theBoxHasTheUriWithoutDescriptions() throws Exception {
        assertThat(render("Payment provider", false, "detailed"))
                .contains("{{payment.url}}", "http:plain").doesNotContain("Payment provider");
        assertThat(render(null, true, "detailed")).contains("{{payment.url}}", "http:plain");
    }

    @Test
    void theLineStartsBelowABoxOfMoreLines() throws Exception {
        List<String> rows = render(LONG, true, "detailed").lines().toList();

        // the incoming system is at the top, with the same description
        int bottom = 0;
        while (!rows.get(bottom).contains("└")) {
            bottom++;
        }
        assertThat(rows.subList(0, bottom)).anyMatch(r -> r.contains("The payment"));
        assertThat(bottom).isGreaterThan(2);
        assertThat(rows.get(bottom)).doesNotContain("┆");
        assertThat(rows.get(bottom + 1)).contains("┆");
    }

    @Test
    void theImageHasRoomForTheDescription() throws Exception {
        List<TopologyNodeInfo> nodes = nodes(LONG, new ArrayList<>());

        assertThat(TopologyImageRenderer.nodeHeight(nodes, 12, 120, true))
                .isGreaterThan(TopologyImageRenderer.nodeHeight(nodes, 12, 120, false));
    }

    private static String render(String description, boolean showDescription, String zoom) throws Exception {
        List<TopologyEdgeInfo> edges = new ArrayList<>();
        List<TopologyNodeInfo> nodes = nodes(description, edges);
        return new TopologyText(180).unicode(true).description(showDescription).zoom(zoom, 0).render(nodes, edges, false);
    }

    private static List<TopologyNodeInfo> nodes(String description, List<TopologyEdgeInfo> edges) throws Exception {
        String field = description != null ? ", \"description\": \"" + description + "\"" : "";
        JsonObject json = (JsonObject) Jsoner.deserialize("""
                {
                  "nodes": [ {"routeId": "pay", "from": "http:in", "fromScheme": "http", "nodeType": "route"} ],
                  "edges": [],
                  "externalEndpoints": [
                    {"id": "in-pay", "uri": "http:in", "scheme": "http", "direction": "in", "routeId": "pay"%s},
                    {"id": "out-0", "uri": "{{payment.url}}", "scheme": "http", "direction": "out", "routeId": "pay"%s},
                    {"id": "out-1", "uri": "http:plain", "scheme": "http", "direction": "out", "routeId": "pay"}
                  ]
                }
                """.formatted(field, field));
        List<TopologyNodeInfo> nodes = TopologyHelper.parseNodes(json);
        TopologyHelper.addExternalEndpoints(nodes, edges, json);
        return nodes;
    }
}
