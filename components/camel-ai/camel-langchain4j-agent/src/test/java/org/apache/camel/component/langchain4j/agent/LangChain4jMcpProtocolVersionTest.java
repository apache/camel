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
package org.apache.camel.component.langchain4j.agent;

import java.io.IOException;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import org.apache.camel.component.langchain4j.agent.api.Agent;
import org.apache.camel.impl.DefaultCamelContext;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * The protocolVersion property of an MCP server: with it, the client does not send the request that detects the
 * version, which an older server may not survive.
 */
class LangChain4jMcpProtocolVersionTest {

    private static final ObjectMapper MAPPER = new ObjectMapper();

    private final List<String> methods = new CopyOnWriteArrayList<>();
    private final List<String> initializeVersions = new CopyOnWriteArrayList<>();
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
        server.stop(0);
        executor.shutdownNow();
    }

    @Test
    void detectsTheVersionByDefault() throws Exception {
        startProducer("");

        assertThat(methods.get(0)).isNotEqualTo("initialize");
        assertThat(initializeVersions).containsExactly("2025-11-25");
    }

    @Test
    void doesNotDetectTheVersionThatIsSet() throws Exception {
        startProducer("&mcpServer.old.protocolVersion=2025-11-25");

        assertThat(methods.get(0)).isEqualTo("initialize");
        assertThat(initializeVersions).containsExactly("2025-11-25");
    }

    @Test
    void usesTheVersionThatIsSet() throws Exception {
        startProducer("&mcpServer.old.protocolVersion=2024-11-05");

        assertThat(methods.get(0)).isEqualTo("initialize");
        assertThat(initializeVersions).containsExactly("2024-11-05");
    }

    private void startProducer(String options) throws Exception {
        try (DefaultCamelContext context = new DefaultCamelContext()) {
            Agent agent = (body, toolProvider) -> null;
            context.getRegistry().bind("myAgent", agent);
            context.start();
            // the producer creates the MCP clients when it starts
            context.getEndpoint(
                    "langchain4j-agent:test?agent=#myAgent&mcpServer.old.transportType=http&mcpServer.old.url=http://"
                                + server.getAddress().getAddress().getHostAddress() + ":" + server.getAddress().getPort()
                                + "/mcp" + options)
                    .createProducer().start();
        }
    }

    /**
     * An MCP server that only knows the protocol with the initialize request.
     */
    private void handle(HttpExchange exchange) throws IOException {
        try (exchange) {
            if (!"POST".equals(exchange.getRequestMethod())) {
                exchange.sendResponseHeaders(405, -1);
                return;
            }
            JsonNode message = MAPPER.readTree(exchange.getRequestBody());
            String method = message.path("method").asText();
            methods.add(method);
            if (!message.has("id")) {
                exchange.sendResponseHeaders(202, -1);
                return;
            }
            ObjectNode response = MAPPER.createObjectNode().put("jsonrpc", "2.0");
            response.set("id", message.get("id"));
            if ("initialize".equals(method)) {
                String version = message.at("/params/protocolVersion").asText();
                initializeVersions.add(version);
                ObjectNode result = response.putObject("result").put("protocolVersion", version);
                result.putObject("capabilities").putObject("tools");
                result.putObject("serverInfo").put("name", "old-server").put("version", "1.0");
            } else {
                response.putObject("error").put("code", -32601).put("message", "Method not found: " + method);
            }
            byte[] json = MAPPER.writeValueAsString(response).getBytes(StandardCharsets.UTF_8);
            exchange.getResponseHeaders().set("Content-Type", "application/json");
            exchange.sendResponseHeaders(200, json.length);
            exchange.getResponseBody().write(json);
        }
    }
}
