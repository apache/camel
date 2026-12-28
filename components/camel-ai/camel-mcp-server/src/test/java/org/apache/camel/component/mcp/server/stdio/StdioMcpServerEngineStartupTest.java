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
package org.apache.camel.component.mcp.server.stdio;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.PipedInputStream;
import java.io.PipedOutputStream;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.regex.Pattern;

import org.apache.camel.CamelContext;
import org.apache.camel.Exchange;
import org.apache.camel.Processor;
import org.apache.camel.builder.RouteBuilder;
import org.apache.camel.component.ai.tool.AiToolAnnotations;
import org.apache.camel.component.ai.tool.AiToolParameterHelper.ParameterDef;
import org.apache.camel.component.mcp.server.McpPromptArgument;
import org.apache.camel.component.mcp.server.McpPromptHandler;
import org.apache.camel.component.mcp.server.McpPromptMessage;
import org.apache.camel.component.mcp.server.McpPromptResult;
import org.apache.camel.component.mcp.server.McpResourceReadHandler;
import org.apache.camel.component.mcp.server.McpResourceReadResult;
import org.apache.camel.component.mcp.server.McpResourceTemplateReadHandler;
import org.apache.camel.component.mcp.server.McpServerBridge;
import org.apache.camel.component.mcp.server.McpServerConfiguration;
import org.apache.camel.component.mcp.server.McpServerInfo;
import org.apache.camel.component.mcp.server.McpServerPrompt;
import org.apache.camel.component.mcp.server.McpServerResource;
import org.apache.camel.component.mcp.server.McpServerResourceTemplate;
import org.apache.camel.component.mcp.server.McpServerTool;
import org.apache.camel.component.mcp.server.McpToolCallHandler;
import org.apache.camel.component.mcp.server.McpToolCallResult;
import org.apache.camel.impl.DefaultCamelContext;
import org.apache.camel.support.service.ServiceSupport;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;

class StdioMcpServerEngineStartupTest {

    private static final String INITIALIZE
            = "{\"jsonrpc\":\"2.0\",\"id\":1,\"method\":\"initialize\",\"params\":{\"protocolVersion\":\"2025-06-18\","
              + "\"capabilities\":{},\"clientInfo\":{\"name\":\"test\",\"version\":\"1.0\"}}}\n";
    private static final String INITIALIZED = "{\"jsonrpc\":\"2.0\",\"method\":\"notifications/initialized\"}\n";
    private static final String LIST_TOOLS = "{\"jsonrpc\":\"2.0\",\"id\":2,\"method\":\"tools/list\",\"params\":{}}\n";
    private static final String GET_PROMPT
            = "{\"jsonrpc\":\"2.0\",\"id\":2,\"method\":\"prompts/get\",\"params\":{\"name\":\"structured_prompt\"}}\n";

    private final ByteArrayOutputStream stdout = new ByteArrayOutputStream();
    private PipedOutputStream client;
    private PipedInputStream stdin;
    private CamelContext camelContext;

    @BeforeEach
    void setUp() throws IOException {
        client = new PipedOutputStream();
        stdin = new PipedInputStream(client, 64 * 1024);
        camelContext = new DefaultCamelContext();
    }

    @AfterEach
    void tearDown() throws IOException {
        camelContext.stop();
        client.close();
    }

    @Test
    void noRequestIsAnsweredBeforeTheRoutesAreRegistered() throws Exception {
        addBridge();
        StallingProcessor stall = new StallingProcessor();
        camelContext.addRoutes(new RouteBuilder() {
            @Override
            public void configure() {
                // warmed up before the ai-tool route, it holds the warm-up while the client sends its requests
                from("direct:stall").routeId("stall").startupOrder(1).process(stall);
                from("ai-tool:say_hello?tags=stdio&description=Say hello")
                        .setBody(constant("Hello"));
            }
        });

        ExecutorService starter = Executors.newSingleThreadExecutor();
        try {
            Future<?> started = starter.submit(() -> camelContext.start());
            assertThat(stall.warmingUp.await(10, TimeUnit.SECONDS)).isTrue();
            send(INITIALIZE + INITIALIZED + LIST_TOOLS);

            await().during(Duration.ofMillis(500)).atMost(5, TimeUnit.SECONDS).until(() -> stdout.size() == 0);

            stall.release.countDown();
            started.get(10, TimeUnit.SECONDS);
            await().atMost(10, TimeUnit.SECONDS).until(() -> response(2).isPresent());
            assertThat(response(1).get()).contains("\"serverInfo\"");
            assertThat(response(2).get()).contains("\"name\":\"say_hello\"");
        } finally {
            stall.release.countDown();
            starter.shutdownNow();
        }
    }

    @Test
    void supervisedRoutesAreRegisteredBeforeTheFirstRequestIsAnswered() throws Exception {
        camelContext.getRouteController().supervising();
        addBridge();
        StallingProcessor stall = new StallingProcessor();
        camelContext.addRoutes(new RouteBuilder() {
            @Override
            public void configure() {
                // the supervising route controller calls onCamelContextStarted after each route it starts
                from("direct:first").routeId("first").startupOrder(1).log("first");
                from("direct:stall").routeId("stall").startupOrder(2).process(stall);
                from("ai-tool:say_hello?tags=stdio&description=Say hello").routeId("say_hello").startupOrder(3)
                        .setBody(constant("Hello"));
            }
        });

        ExecutorService starter = Executors.newSingleThreadExecutor();
        try {
            Future<?> started = starter.submit(() -> camelContext.start());
            assertThat(stall.warmingUp.await(10, TimeUnit.SECONDS)).isTrue();
            send(INITIALIZE + INITIALIZED + LIST_TOOLS);

            await().during(Duration.ofMillis(500)).atMost(5, TimeUnit.SECONDS).until(() -> stdout.size() == 0);

            stall.release.countDown();
            started.get(10, TimeUnit.SECONDS);
            await().atMost(10, TimeUnit.SECONDS).until(() -> response(2).isPresent());
            assertThat(response(2).get()).contains("\"name\":\"say_hello\"");
        } finally {
            stall.release.countDown();
            starter.shutdownNow();
        }
    }

    @Test
    void supervisedContextWithoutRoutesServes() throws Exception {
        camelContext.getRouteController().supervising();
        addBridge();

        camelContext.start();
        send(INITIALIZE);

        await().atMost(10, TimeUnit.SECONDS).until(() -> response(1).isPresent());
    }

    @Test
    void serverIsBuiltOnceWhenBothStartupCallbacksAreCalled() throws Exception {
        addBridge();
        camelContext.addRoutes(new RouteBuilder() {
            @Override
            public void configure() {
                from("ai-tool:say_hello?tags=stdio&description=Say hello")
                        .setBody(constant("Hello"));
            }
        });

        camelContext.start();
        send(INITIALIZE + INITIALIZED);
        await().atMost(10, TimeUnit.SECONDS).until(() -> response(1).isPresent());

        // a second server would read stdin too and take about half of the requests, without the tool
        for (int id = 2; id < 22; id++) {
            int requestId = id;
            send("{\"jsonrpc\":\"2.0\",\"id\":" + requestId + ",\"method\":\"tools/list\",\"params\":{}}\n");
            await().atMost(10, TimeUnit.SECONDS).until(() -> response(requestId).isPresent());
            assertThat(response(requestId).get()).contains("\"name\":\"say_hello\"");
        }
    }

    @Test
    void requestsSentBeforeTheStartAreAnsweredAfterAllQueuedToolsAreAdded() throws Exception {
        int tools = 5000;
        StdioMcpServerEngine engine = newEngine();
        engine.start();
        try {
            for (int i = 0; i < tools; i++) {
                engine.toolAdded(sampleTool("tool_" + i));
            }
            // already in stdin when the server is built, so they are read while the queued tools are added
            send(INITIALIZE + INITIALIZED + LIST_TOOLS);

            camelContext.start();

            await().atMost(10, TimeUnit.SECONDS).until(() -> response(2).isPresent());
            assertThat(Pattern.compile("\"name\":\"tool_\\d+\"").matcher(response(2).get()).results().count())
                    .isEqualTo(tools);
        } finally {
            engine.stop();
        }
    }

    @Test
    void toolsAddedFromAnotherThreadWhileTheServerIsBuiltAreAllServed() throws Exception {
        int queued = 2000;
        StdioMcpServerEngine engine = newEngine();
        engine.start();
        ExecutorService executor = Executors.newSingleThreadExecutor();
        try {
            for (int i = 0; i < queued; i++) {
                engine.toolAdded(sampleTool("queued_" + i));
            }
            // a route of the supervising route controller registers on its own thread, while the context start
            // builds the server and adds the queued tools: keep adding until the start is over, so the two overlap
            CountDownLatch adding = new CountDownLatch(1);
            Future<Integer> registrations = executor.submit(() -> {
                int added = 0;
                adding.countDown();
                while (!camelContext.isStarted() || added == 0) {
                    engine.toolAdded(sampleTool("concurrent_" + added++));
                }
                return added;
            });
            assertThat(adding.await(10, TimeUnit.SECONDS)).isTrue();
            camelContext.start();
            int concurrent = registrations.get(30, TimeUnit.SECONDS);

            send(INITIALIZE + INITIALIZED + LIST_TOOLS);
            await().atMost(10, TimeUnit.SECONDS).until(() -> response(2).isPresent());
            assertThat(Pattern.compile("\"name\":\"(queued|concurrent)_\\d+\"").matcher(response(2).get()).results()
                    .count()).isEqualTo(queued + concurrent);
        } finally {
            executor.shutdownNow();
            engine.stop();
        }
    }

    @Test
    void promptAddedBeforeTheServerIsBuiltReturnsStructuredContent() throws Exception {
        StdioMcpServerEngine engine = newEngine();
        engine.start();
        try {
            engine.promptAdded(structuredPrompt());
            camelContext.start();
            send(INITIALIZE + INITIALIZED + GET_PROMPT);

            await().atMost(10, TimeUnit.SECONDS).until(() -> response(2).isPresent());
            assertThat(response(2).get()).contains("\"text\":\"structured\"").doesNotContain("\"error\"");
        } finally {
            engine.stop();
        }
    }

    @Test
    void listsQueuedBeforeTheStartAreServedWithoutNotifyingListChanges() throws Exception {
        StdioMcpServerEngine engine = newEngine();
        engine.start();
        try {
            engine.toolAdded(sampleTool("queued_tool"));
            engine.resourceAdded(sampleResource());
            engine.resourceTemplateAdded(sampleResourceTemplate());
            engine.promptAdded(structuredPrompt());
            send(INITIALIZE);

            camelContext.start();

            // MCP allows no notification (but ping and logging) before the initialization: the first message is the
            // answer to initialize
            await().atMost(10, TimeUnit.SECONDS).until(() -> response(1).isPresent());
            assertThat(stdout.toString(StandardCharsets.UTF_8).split("\n")[0]).contains("\"id\":1,")
                    .contains("\"serverInfo\"");

            send(INITIALIZED + LIST_TOOLS
                 + "{\"jsonrpc\":\"2.0\",\"id\":3,\"method\":\"resources/list\",\"params\":{}}\n"
                 + "{\"jsonrpc\":\"2.0\",\"id\":4,\"method\":\"resources/templates/list\",\"params\":{}}\n"
                 + "{\"jsonrpc\":\"2.0\",\"id\":5,\"method\":\"prompts/list\",\"params\":{}}\n");
            await().atMost(10, TimeUnit.SECONDS).until(() -> response(5).isPresent());
            assertThat(response(2).get()).contains("\"name\":\"queued_tool\"");
            assertThat(response(3).get()).contains("\"uri\":\"test://queued\"");
            assertThat(response(4).get()).contains("\"uriTemplate\":\"test://queued/{id}\"");
            assertThat(response(5).get()).contains("\"name\":\"structured_prompt\"");
            assertThat(stdout.toString(StandardCharsets.UTF_8)).doesNotContain("list_changed");
        } finally {
            engine.stop();
        }
    }

    @Test
    void toolQueuedTwiceIsServedOnce() throws Exception {
        StdioMcpServerEngine engine = newEngine();
        engine.start();
        try {
            engine.toolAdded(sampleTool("twice"));
            engine.toolAdded(sampleTool("twice"));
            camelContext.start();
            send(INITIALIZE + INITIALIZED + LIST_TOOLS);

            await().atMost(10, TimeUnit.SECONDS).until(() -> response(2).isPresent());
            assertThat(Pattern.compile("\"name\":\"twice\"").matcher(response(2).get()).results().count()).isOne();
        } finally {
            engine.stop();
        }
    }

    @Test
    void stoppedBeforeTheRoutesAreWarmedUpDoesNotServe() throws Exception {
        StdioMcpServerEngine engine = newEngine();
        engine.start();
        engine.stop();
        send(INITIALIZE);

        camelContext.start();

        await().during(Duration.ofMillis(500)).atMost(2, TimeUnit.SECONDS).until(() -> stdout.size() == 0);
    }

    @Test
    void startedAfterTheContextServesImmediately() throws Exception {
        camelContext.start();
        StdioMcpServerEngine engine = newEngine();
        engine.start();
        try {
            send(INITIALIZE);
            await().atMost(10, TimeUnit.SECONDS).until(() -> response(1).isPresent());
        } finally {
            engine.stop();
        }
    }

    private void addBridge() throws Exception {
        StdioMcpServerEngine engine = new StdioMcpServerEngine();
        engine.setTransportStreams(stdin, stdout);
        camelContext.getRegistry().bind("mcpServerEngine", engine);
        McpServerConfiguration configuration = new McpServerConfiguration();
        configuration.setTags("stdio");
        // started early, before the routes, as Camel Main does
        camelContext.addService(new McpServerBridge(configuration), true, true);
    }

    private static McpServerTool sampleTool(String name) {
        McpToolCallHandler handler = arguments -> new McpToolCallResult("ok", false);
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

            @Override
            public AiToolAnnotations annotations() {
                return null;
            }

            @Override
            public String outputSchemaJson() {
                return null;
            }
        };
    }

    private static McpServerResource sampleResource() {
        return new McpServerResource() {
            @Override
            public String uri() {
                return "test://queued";
            }

            @Override
            public String name() {
                return "queued_resource";
            }

            @Override
            public String description() {
                return "Queued resource";
            }

            @Override
            public String mimeType() {
                return "text/plain";
            }

            @Override
            public McpResourceReadHandler handler() {
                return () -> McpResourceReadResult.text("queued");
            }
        };
    }

    private static McpServerResourceTemplate sampleResourceTemplate() {
        return new McpServerResourceTemplate() {
            @Override
            public String uriTemplate() {
                return "test://queued/{id}";
            }

            @Override
            public String name() {
                return "queued_template";
            }

            @Override
            public String description() {
                return "Queued resource template";
            }

            @Override
            public String mimeType() {
                return "text/plain";
            }

            @Override
            public McpResourceTemplateReadHandler handler() {
                return uri -> McpResourceReadResult.text(uri);
            }
        };
    }

    private static McpServerPrompt structuredPrompt() {
        return new McpServerPrompt() {
            @Override
            public String name() {
                return "structured_prompt";
            }

            @Override
            public String description() {
                return "Structured content";
            }

            @Override
            public String title() {
                return null;
            }

            @Override
            public List<McpPromptArgument> arguments() {
                return List.of();
            }

            @Override
            public McpPromptHandler handler() {
                return arguments -> McpPromptResult.success("Structured content",
                        List.of(new McpPromptMessage("user", Map.of("type", "text", "text", "structured"))));
            }
        };
    }

    private StdioMcpServerEngine newEngine() {
        StdioMcpServerEngine engine = new StdioMcpServerEngine();
        engine.setCamelContext(camelContext);
        engine.initialize(new McpServerInfo(
                "test", "1.0", "/mcp", 0, 0, null, null, null, null, null));
        engine.setTransportStreams(stdin, stdout);
        return engine;
    }

    private void send(String lines) throws IOException {
        client.write(lines.getBytes(StandardCharsets.UTF_8));
        client.flush();
    }

    private Optional<String> response(int id) {
        return Arrays.stream(stdout.toString(StandardCharsets.UTF_8).split("\n"))
                .filter(line -> line.contains("\"id\":" + id + ","))
                .findFirst();
    }

    private static final class StallingProcessor extends ServiceSupport implements Processor {

        private final CountDownLatch warmingUp = new CountDownLatch(1);
        private final CountDownLatch release = new CountDownLatch(1);

        @Override
        protected void doStart() throws Exception {
            warmingUp.countDown();
            release.await(30, TimeUnit.SECONDS);
        }

        @Override
        public void process(Exchange exchange) {
            // not called
        }
    }
}
