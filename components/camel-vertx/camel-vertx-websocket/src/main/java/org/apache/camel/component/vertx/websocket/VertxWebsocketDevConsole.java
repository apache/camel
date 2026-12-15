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

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

import io.vertx.core.http.ServerWebSocket;
import io.vertx.core.net.SocketAddress;
import org.apache.camel.Route;
import org.apache.camel.spi.Metadata;
import org.apache.camel.spi.annotations.DevConsole;
import org.apache.camel.support.console.AbstractDevConsole;
import org.apache.camel.util.json.JsonRecordSupport;

@DevConsole(name = "vertx-websocket", displayName = "Vert.x WebSocket",
            description = "Lists the Vert.x WebSocket consumers by host and path, with their connected peers")
public class VertxWebsocketDevConsole extends AbstractDevConsole {
    /**
     * Whether to include the HTTP headers of the WebSocket handshake request of each peer
     */
    @Metadata(label = "query",
              description = "Whether to include the HTTP headers of the WebSocket handshake request of each peer",
              defaultValue = "true", javaType = "java.lang.Boolean")
    public static final String INCLUDE_HEADERS = "includeHeaders";

    public record PeerEntry(
            @Metadata(description = "The peer connection id") String id,
            @Metadata(description = "The websocket path") String path,
            @Metadata(description = "The raw websocket path") String rawPath,
            @Metadata(description = "The local address of the connection, or Unknown") String hostAddress,
            @Metadata(description = "The negotiated sub protocol (only present when known)") String subProtocol,
            @Metadata(description = "The HTTP headers of the WebSocket handshake request (only present when includeHeaders is enabled)") Map<String, String> headers) {
    }

    public record PathEntry(
            @Metadata(description = "The websocket path") String path,
            @Metadata(description = "The connected peers") List<PeerEntry> peers) {
    }

    public record HostEntry(
            @Metadata(description = "The host and port the consumers listen on") String host,
            @Metadata(description = "The websocket paths served on this host") List<PathEntry> paths) {
    }

    public record Response(@Metadata(description = "The Vert.x WebSocket consumer hosts") List<HostEntry> hosts) {
    }

    public VertxWebsocketDevConsole() {
        super("camel", "vertx-websocket", "Vert.x WebSocket",
              "Lists the Vert.x WebSocket consumers by host and path, with their connected peers");
    }

    @Override
    protected String doCallText(Map<String, Object> options) {
        boolean includeHeaders = optionBoolean(options, INCLUDE_HEADERS, true);

        StringBuilder sb = new StringBuilder();

        Map<VertxWebsocketHostKey, List<VertxWebsocketConsumer>> consumersByHost = getConsumersByHost();

        for (Map.Entry<VertxWebsocketHostKey, List<VertxWebsocketConsumer>> hostEntry : consumersByHost.entrySet()) {
            VertxWebsocketHostKey hostKey = hostEntry.getKey();
            sb.append(String.format("%n    Host: %s", hostKey.toString()));

            for (VertxWebsocketConsumer consumer : hostEntry.getValue()) {
                String path = consumer.getEndpoint().getConfiguration().getWebsocketURI().getPath();
                sb.append(String.format("%n        Path: %s", path));

                VertxWebsocketHost wsHost = consumer.getEndpoint().getVertxHostRegistry().get(hostKey);
                List<VertxWebsocketPeer> pathPeers = wsHost == null
                        ? List.of()
                        : wsHost.getConnectedPeers().stream()
                                .filter(peer -> peer.getRawPath().equals(path))
                                .toList();

                sb.append(String.format("%n            Connected Peers (%d): ", pathPeers.size()));

                for (VertxWebsocketPeer peer : pathPeers) {
                    sb.append(String.format("%n                ID: %s", peer.getConnectionKey()));
                    sb.append(String.format("%n                Path: %s", peer.getPath()));
                    sb.append(String.format("%n                Raw Path: %s", peer.getRawPath()));

                    ServerWebSocket webSocket = peer.getWebSocket();
                    SocketAddress socketAddress = webSocket.localAddress();
                    String hostAddress = socketAddress == null ? "Unknown" : socketAddress.hostAddress();
                    sb.append(String.format("%n                Host Address: %s", hostAddress));

                    if (webSocket.subProtocol() != null) {
                        sb.append(String.format("%n                Sub Protocol: %s", webSocket.subProtocol()));
                    }

                    if (includeHeaders) {
                        sb.append(String.format("%n                Headers: %s", webSocket.headers().entries().stream()
                                .map(e -> e.getKey() + "=" + e.getValue()).collect(Collectors.joining(", "))));
                    }
                }
            }
        }

        return sb.toString();
    }

    @Override
    protected Map<String, Object> doCallJson(Map<String, Object> options) {
        boolean includeHeaders = optionBoolean(options, INCLUDE_HEADERS, true);

        List<HostEntry> hosts = new ArrayList<>();

        Map<VertxWebsocketHostKey, List<VertxWebsocketConsumer>> consumersByHost = getConsumersByHost();

        for (Map.Entry<VertxWebsocketHostKey, List<VertxWebsocketConsumer>> hostEntry : consumersByHost.entrySet()) {
            VertxWebsocketHostKey hostKey = hostEntry.getKey();

            List<PathEntry> paths = new ArrayList<>();
            for (VertxWebsocketConsumer consumer : hostEntry.getValue()) {
                String path = consumer.getEndpoint().getConfiguration().getWebsocketURI().getPath();

                VertxWebsocketHost wsHost = consumer.getEndpoint().getVertxHostRegistry().get(hostKey);
                List<VertxWebsocketPeer> pathPeers = wsHost == null
                        ? List.of()
                        : wsHost.getConnectedPeers().stream()
                                .filter(peer -> peer.getRawPath().equals(path))
                                .toList();

                List<PeerEntry> peers = new ArrayList<>();
                for (VertxWebsocketPeer peer : pathPeers) {
                    ServerWebSocket webSocket = peer.getWebSocket();
                    SocketAddress socketAddress = webSocket.localAddress();
                    String hostAddress = socketAddress == null ? "Unknown" : socketAddress.hostAddress();

                    Map<String, String> headers = null;
                    if (includeHeaders) {
                        headers = new LinkedHashMap<>();
                        for (Map.Entry<String, String> e : webSocket.headers().entries()) {
                            headers.put(e.getKey(), e.getValue());
                        }
                    }

                    peers.add(new PeerEntry(
                            peer.getConnectionKey(), peer.getPath(), peer.getRawPath(), hostAddress,
                            webSocket.subProtocol(), headers));
                }

                paths.add(new PathEntry(path, peers));
            }

            hosts.add(new HostEntry(hostKey.toString(), paths));
        }

        Response response = new Response(hosts);
        return JsonRecordSupport.toJsonObject(response);
    }

    Map<VertxWebsocketHostKey, List<VertxWebsocketConsumer>> getConsumersByHost() {
        Map<VertxWebsocketHostKey, List<VertxWebsocketConsumer>> consumersByHost = new LinkedHashMap<>();
        for (Route route : getCamelContext().getRoutes()) {
            if (route.getConsumer() instanceof VertxWebsocketConsumer consumer) {
                VertxWebsocketHostKey hostKey = new VertxWebsocketHostKey(
                        consumer.getEndpoint().getConfiguration().getWebsocketURI().getHost(),
                        consumer.getEndpoint().getConfiguration().getWebsocketURI().getPort());
                consumersByHost.computeIfAbsent(hostKey, k -> new ArrayList<>()).add(consumer);
            }
        }
        return consumersByHost;
    }
}
