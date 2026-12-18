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
package org.apache.camel.component.mcp.server.vertx;

import java.time.Duration;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

import io.modelcontextprotocol.client.McpClient;
import io.modelcontextprotocol.client.McpSyncClient;
import io.modelcontextprotocol.client.transport.HttpClientStreamableHttpTransport;
import io.modelcontextprotocol.spec.McpSchema;
import org.apache.camel.CamelContext;
import org.apache.camel.component.ai.tool.AiToolParameterHelper.ParameterDef;
import org.apache.camel.component.mcp.server.McpServerInfo;
import org.apache.camel.component.mcp.server.McpServerTool;
import org.apache.camel.component.mcp.server.McpToolCallHandler;
import org.apache.camel.component.mcp.server.McpToolCallResult;
import org.apache.camel.component.platform.http.main.MainHttpServer;
import org.apache.camel.impl.DefaultCamelContext;
import org.apache.camel.test.AvailablePortFinder;
import org.apache.camel.test.AvailablePortFinder.Port;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;

/**
 * A session must not be evicted by the idle TTL while a request of that session is still being served (CAMEL-28412),
 * and the idle time counts from the end of the request.
 */
class VertxMcpInFlightRequestEvictionTest {

    // the idle TTL, and the observation time, longer than the TTL plus the eviction scan interval (1 s at most)
    private static final long IDLE_TTL_MS = 2000;
    private static final long OBSERVATION_MS = 3500;

    @Test
    void longRunningToolCallKeepsSessionAlive() throws Exception {
        CountDownLatch toolStarted = new CountDownLatch(1);
        CountDownLatch releaseTool = new CountDownLatch(1);

        withEngineAndClient(
                tool("slow", arguments -> {
                    toolStarted.countDown();
                    awaitQuietly(releaseTool);
                    return new McpToolCallResult("done", false);
                }),
                (engine, client) -> {
                    CompletableFuture<McpSchema.CallToolResult> call = CompletableFuture.supplyAsync(
                            () -> client.callTool(McpSchema.CallToolRequest.builder("slow").arguments(Map.of()).build()));
                    try {
                        assertThat(toolStarted.await(20, TimeUnit.SECONDS)).isTrue();

                        // the request is in flight for longer than the idle TTL: the session must stay
                        await().during(OBSERVATION_MS, TimeUnit.MILLISECONDS).atMost(20, TimeUnit.SECONDS)
                                .untilAsserted(() -> assertThat(engine.sessionCount()).isEqualTo(1));
                    } finally {
                        releaseTool.countDown();
                    }

                    McpSchema.CallToolResult result = call.get(20, TimeUnit.SECONDS);
                    assertThat(result.isError()).isNotEqualTo(Boolean.TRUE);
                    assertThat(engine.sessionCount()).isEqualTo(1);
                });
    }

    @Test
    void sessionIsEvictedWhenIdleAfterRequestCompleted() throws Exception {
        withEngineAndClient(
                tool("fast", arguments -> new McpToolCallResult("done", false)),
                (engine, client) -> {
                    client.callTool(McpSchema.CallToolRequest.builder("fast").arguments(Map.of()).build());

                    // the request is over: no request left in flight, so the idle TTL applies again
                    await().atMost(20, TimeUnit.SECONDS).untilAsserted(() -> assertThat(engine.sessionCount()).isZero());
                });
    }

    private static void withEngineAndClient(McpServerTool tool, ClientTest test) throws Exception {
        try (Port portHolder = AvailablePortFinder.find()) {
            int port = portHolder.getPort();
            CamelContext camelContext = new DefaultCamelContext();
            VertxMcpServerEngine engine = new VertxMcpServerEngine();
            McpSyncClient client = null;
            try {
                MainHttpServer main = new MainHttpServer();
                main.setCamelContext(camelContext);
                main.setHost("0.0.0.0");
                main.setPort(port);
                camelContext.addService(main);
                camelContext.start();

                engine.setCamelContext(camelContext);
                engine.initialize(new McpServerInfo("inflight", "1.0", "/mcp", 0, IDLE_TTL_MS));
                engine.start();
                engine.toolAdded(tool);

                client = McpClient.sync(HttpClientStreamableHttpTransport.builder("http://localhost:" + port).build())
                        .requestTimeout(Duration.ofSeconds(60))
                        .initializationTimeout(Duration.ofSeconds(20))
                        .build();
                client.initialize();

                test.run(engine, client);
            } finally {
                if (client != null) {
                    client.close();
                }
                engine.stop();
                camelContext.stop();
            }
        }
    }

    private static void awaitQuietly(CountDownLatch latch) {
        try {
            latch.await(30, TimeUnit.SECONDS);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }

    @FunctionalInterface
    private interface ClientTest {
        void run(VertxMcpServerEngine engine, McpSyncClient client) throws Exception;
    }

    private static McpServerTool tool(String name, McpToolCallHandler handler) {
        return new McpServerTool() {
            @Override
            public String name() {
                return name;
            }

            @Override
            public String description() {
                return name;
            }

            @Override
            public String inputSchemaJson() {
                return null;
            }

            @Override
            public Map<String, ParameterDef> parameters() {
                return Map.of();
            }

            @Override
            public McpToolCallHandler handler() {
                return handler;
            }
        };
    }
}
