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
package org.apache.camel.component.springai.chat.mcp;

import java.io.IOException;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;

import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import io.modelcontextprotocol.json.McpJsonDefaults;
import io.modelcontextprotocol.json.McpJsonMapper;
import io.modelcontextprotocol.json.TypeRef;
import org.apache.camel.CamelContext;
import org.apache.camel.impl.DefaultCamelContext;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * The protocolVersion of an MCP server, with a server that refuses a request with a newer version in the
 * MCP-Protocol-Version header, as the older servers of the TypeScript SDK do.
 */
class SpringAiChatMcpProtocolVersionTest {

    private static final List<String> SERVER_VERSIONS = List.of("2025-03-26", "2024-11-05");

    private final McpJsonMapper mapper = McpJsonDefaults.getMapper();
    private final List<String> askedVersions = new CopyOnWriteArrayList<>();
    private final BlockingQueue<String> refusedVersions = new LinkedBlockingQueue<>();
    private final SpringAiChatMcpManager manager = new SpringAiChatMcpManager();
    private final CamelContext context = new DefaultCamelContext();
    private ExecutorService executor;
    private HttpServer server;

    @BeforeEach
    void startServer() throws Exception {
        executor = Executors.newCachedThreadPool();
        server = HttpServer.create(new InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0);
        server.createContext("/mcp", this::handle);
        server.setExecutor(executor);
        server.start();
    }

    @AfterEach
    void stopServer() {
        manager.close();
        server.stop(0);
        executor.shutdownNow();
        context.stop();
    }

    @Test
    void olderServerRefusesTheNewestVersion() throws Exception {
        try {
            initialize(null);
        } catch (Exception e) {
            // the client is told in the background, so where (and if) it fails depends on the timing
        }
        assertThat(askedVersions).contains("2025-11-25");
        assertThat(refusedVersions.poll(10, TimeUnit.SECONDS)).isEqualTo("2025-11-25");
    }

    @Test
    void usesTheVersionThatIsSet() throws Exception {
        initialize("2025-03-26");

        assertThat(askedVersions).containsExactly("2025-03-26");
        assertThat(refusedVersions).isEmpty();
        assertThat(manager.getToolCallbackProvider().getToolCallbacks()).singleElement()
                .satisfies(tool -> assertThat(tool.getToolDefinition().name()).isEqualTo("echo"));
    }

    @Test
    void versionsUpToTheOneThatIsSet() {
        assertThat(SpringAiChatMcpManager.protocolVersionsUpTo("2025-06-18"))
                .containsExactly("2024-11-05", "2025-03-26", "2025-06-18");
        // not a version of the SDK
        assertThat(SpringAiChatMcpManager.protocolVersionsUpTo("2025-07-01"))
                .containsExactly("2024-11-05", "2025-03-26", "2025-06-18", "2025-07-01");
        assertThat(SpringAiChatMcpManager.protocolVersionsUpTo("2024-10-07")).containsExactly("2024-10-07");
    }

    private void initialize(String protocolVersion) throws Exception {
        Map<String, Object> config = new HashMap<>();
        config.put("old.transportType", "streamableHttp");
        config.put("old.url", "http://" + server.getAddress().getAddress().getHostAddress() + ":"
                              + server.getAddress().getPort() + "/mcp");
        if (protocolVersion != null) {
            config.put("old.protocolVersion", protocolVersion);
        }
        manager.initialize(config, 10, context);
    }

    private void handle(HttpExchange exchange) throws IOException {
        try (exchange) {
            String body = new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8);
            Map<String, Object> message = body.isEmpty()
                    ? Map.of() : mapper.readValue(body, new TypeRef<Map<String, Object>>() {
                    });
            Object method = message.get("method");
            String version = exchange.getRequestHeaders().getFirst("MCP-Protocol-Version");
            if (!"initialize".equals(method) && version != null && !SERVER_VERSIONS.contains(version)) {
                refusedVersions.add(version);
                reply(exchange, 400, Map.of("jsonrpc", "2.0", "error",
                        Map.of("code", -32000, "message", "Bad Request: Unsupported protocol version")));
            } else if (!"POST".equals(exchange.getRequestMethod())) {
                exchange.sendResponseHeaders(405, -1);
            } else if (message.get("id") == null) {
                exchange.sendResponseHeaders(202, -1);
            } else if ("initialize".equals(method)) {
                askedVersions.add(String.valueOf(((Map<?, ?>) message.get("params")).get("protocolVersion")));
                exchange.getResponseHeaders().set("Mcp-Session-Id", "session-1");
                // the newest version that the server knows, as the client asks for that one or a newer one
                reply(exchange, 200, Map.of("jsonrpc", "2.0", "id", message.get("id"), "result",
                        Map.of("protocolVersion", SERVER_VERSIONS.get(0), "capabilities", Map.of("tools", Map.of()),
                                "serverInfo", Map.of("name", "old-server", "version", "1.0"))));
            } else {
                reply(exchange, 200, Map.of("jsonrpc", "2.0", "id", message.get("id"), "result",
                        Map.of("tools", List.of(Map.of("name", "echo", "description", "Echoes the message",
                                "inputSchema", Map.of("type", "object"))))));
            }
        }
    }

    private void reply(HttpExchange exchange, int status, Map<String, Object> message) throws IOException {
        byte[] json = mapper.writeValueAsString(message).getBytes(StandardCharsets.UTF_8);
        exchange.getResponseHeaders().set("Content-Type", "application/json");
        exchange.sendResponseHeaders(status, json.length);
        exchange.getResponseBody().write(json);
    }
}
