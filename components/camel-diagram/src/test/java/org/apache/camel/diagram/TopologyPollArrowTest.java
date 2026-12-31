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

import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;

import org.apache.camel.diagram.TopologyLayoutEngine.TopologyEdgeInfo;
import org.apache.camel.diagram.TopologyLayoutEngine.TopologyNodeInfo;
import org.apache.camel.util.json.JsonObject;
import org.apache.camel.util.json.Jsoner;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * CAMEL-29093: the arrow of a system that the route reads from (poll, pollEnrich) points up, to the route.
 */
class TopologyPollArrowTest {

    @Test
    void theArrowPointsUpWhenTheRouteReads() throws Exception {
        String text = render(true, "detailed");
        assertThat(text).contains("▲").containsOnlyOnce("▼");
        // the systems are in the order of the calls: the one that is read is at the left
        assertThat(text.indexOf('▲')).isLessThan(text.indexOf('▼'));

        assertThat(render(true, "compact")).contains("▲").containsOnlyOnce("▼");
    }

    @Test
    void theArrowPointsUpInAscii() throws Exception {
        assertThat(render(false, "detailed").lines()).anyMatch(l -> l.matches("\\s*\\^\\s+v\\s*"));
    }

    @Test
    void theWebComponentHasTheArrow() throws Exception {
        try (InputStream is = getClass().getClassLoader()
                .getResourceAsStream("META-INF/resources/camel/diagram/camel-topology-diagram.js")) {
            assertThat(new String(is.readAllBytes(), StandardCharsets.UTF_8))
                    .contains("poll: ep.poll === true", "edge.poll ? [toTy, toTy - ARROW_SIZE]")
                    // both layouts keep it
                    .contains("selfLoop: false, poll: e.poll }", "selfLoop, poll: e.poll }");
        }
    }

    private static String render(boolean unicode, String zoom) throws Exception {
        JsonObject json = (JsonObject) Jsoner.deserialize("""
                {
                  "nodes": [ {"routeId": "report", "from": "timer:report", "fromScheme": "timer", "nodeType": "trigger"} ],
                  "edges": [],
                  "externalEndpoints": [
                    {"id": "out-0", "uri": "file:rates", "scheme": "file", "direction": "out", "routeId": "report",
                     "poll": true},
                    {"id": "out-1", "uri": "smtp:mail", "scheme": "smtp", "direction": "out", "routeId": "report"}
                  ]
                }
                """);
        List<TopologyEdgeInfo> edges = new ArrayList<>();
        List<TopologyNodeInfo> nodes = TopologyHelper.parseNodes(json);
        TopologyHelper.addExternalEndpoints(nodes, edges, json);
        return new TopologyText(180).unicode(unicode).zoom(zoom, 0).render(nodes, edges, false);
    }
}
