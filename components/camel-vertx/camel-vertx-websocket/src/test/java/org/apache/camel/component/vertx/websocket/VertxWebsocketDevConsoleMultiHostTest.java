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
package org.apache.camel.component.vertx.websocket;

import java.util.List;
import java.util.Map;

import org.apache.camel.RoutesBuilder;
import org.apache.camel.builder.RouteBuilder;
import org.apache.camel.console.DevConsole;
import org.apache.camel.support.PluginHelper;
import org.apache.camel.util.json.JsonArray;
import org.apache.camel.util.json.JsonObject;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;

/**
 * Verifies that the dev console lists peers only for their own host, not across all hosts (CAMEL-27999).
 */
class VertxWebsocketDevConsoleMultiHostTest extends VertxWebSocketTestSupport {

    @Test
    void testDevConsoleDoesNotLeakPeersAcrossHosts() throws Exception {
        // Open one connection to port1/chat and one to port2/chat
        openWebSocketConnection("localhost", port.getPort(), "/chat", msg -> {
        });
        openWebSocketConnection("localhost", port2.getPort(), "/chat", msg -> {
        });

        // Retrieve the endpoint for each host and wait for the peers to be registered
        VertxWebsocketEndpoint ep1 = (VertxWebsocketEndpoint) context
                .getEndpoint("vertx-websocket:localhost:" + port.getPort() + "/chat");
        VertxWebsocketEndpoint ep2 = (VertxWebsocketEndpoint) context
                .getEndpoint("vertx-websocket:localhost:" + port2.getPort() + "/chat");
        awaitConnectedPeers(ep1, 1);
        awaitConnectedPeers(ep2, 1);

        DevConsole con = PluginHelper.getDevConsoleResolver(context).resolveDevConsole("vertx-websocket");
        assertNotNull(con);

        // --- JSON output ---
        JsonObject out
                = (JsonObject) con.call(DevConsole.MediaType.JSON, Map.of(VertxWebsocketDevConsole.INCLUDE_HEADERS, "false"));
        assertNotNull(out);

        JsonArray hosts = out.getCollection("hosts");
        assertNotNull(hosts);
        assertEquals(2, hosts.size(), "Expected two host entries");

        for (Object hostObj : hosts) {
            JsonObject hostEntry = (JsonObject) hostObj;
            String hostLabel = hostEntry.getString("host");
            JsonArray paths = hostEntry.getCollection("paths");
            assertNotNull(paths);
            assertEquals(1, paths.size(), "Expected one path per host");

            JsonObject pathEntry = (JsonObject) paths.get(0);
            JsonArray peers = pathEntry.getCollection("peers");
            assertNotNull(peers);
            assertEquals(1, peers.size(),
                    "Host " + hostLabel + " should have exactly 1 peer, not peers from other hosts");
        }

        // --- Text output ---
        String text = (String) con.call(DevConsole.MediaType.TEXT, Map.of(VertxWebsocketDevConsole.INCLUDE_HEADERS, "false"));
        assertNotNull(text);

        // Each host block must show "Connected Peers (1)" — not 2
        List<String> peerCounts = text.lines()
                .filter(l -> l.contains("Connected Peers"))
                .toList();
        assertEquals(2, peerCounts.size(), "Expected two 'Connected Peers' lines");
        for (String line : peerCounts) {
            assertEquals(1, countPeers(line),
                    "Each host should report exactly 1 peer, not peers from other hosts. Line: " + line);
        }
    }

    private static int countPeers(String line) {
        // Line format: "            Connected Peers (N): "
        int open = line.indexOf('(');
        int close = line.indexOf(')');
        if (open < 0 || close < 0) {
            return -1;
        }
        return Integer.parseInt(line.substring(open + 1, close).trim());
    }

    @Override
    protected RoutesBuilder createRouteBuilder() {
        return new RouteBuilder() {
            @Override
            public void configure() {
                fromF("vertx-websocket:localhost:%d/chat", port.getPort())
                        .to("mock:result1");

                fromF("vertx-websocket:localhost:%d/chat", port2.getPort())
                        .to("mock:result2");
            }
        };
    }
}
